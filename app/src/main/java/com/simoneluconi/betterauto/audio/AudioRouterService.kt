package com.simoneluconi.betterauto.audio

import android.content.AttributionSource
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.view.Surface
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.media.MediaListenerService
import com.simoneluconi.betterauto.projection.AppDisplayHost
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs in a Shizuku user service (or, where Shizuku cannot start one, in our own shell process,
 * [ShizukuShellProcess]), as the shell user, which holds MODIFY_AUDIO_ROUTING: registers an
 * audio policy whose mix takes the phone's media (music, games, unknown) away from the speaker, the way
 * the system Android Auto does, and streams it to the app through a pipe. A second route does the same
 * for navigation prompts, which the car plays on their own stream. The policies die with this process,
 * and this process ends with the app ([watchApp]): after the app crashed once, Shizuku kept the service
 * running and the phone stayed silent until it was killed.
 *
 * AudioPolicy / AudioMix are system APIs, reached by reflection.
 */
class AudioRouterService(private val context: Context) : IAudioRouter.Stub() {
    /** One registered policy, its recorder and the thread copying it into the app's pipe. */
    private class Route(val policy: Any, val record: AudioRecord) {
        @Volatile
        var running = true
        var pump: Thread? = null
    }

    private val routes = HashMap<Int, Route>()
    @Volatile
    private var lastStatus = "idle"

    // Shizuku calls this when it creates the service; the no-arg form is for older Shizuku versions
    @Suppress("unused")
    constructor() : this(Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as Context)

    @Synchronized
    override fun start(route: Int, sampleRate: Int, channels: Int, encoding: Int, uids: IntArray, usages: IntArray): ParcelFileDescriptor? =
        asShell { startRouting(route, sampleRate, channels, encoding, uids, usages) }

    @Synchronized
    override fun stop(route: Int) = asShell { stopRouting(route) }

    /**
     * AudioPolicy checks MODIFY_AUDIO_ROUTING on the binder caller, which is the app: run as this
     * process (the shell user, which holds it) instead.
     */
    private inline fun <T> asShell(block: () -> T): T {
        val identity = Binder.clearCallingIdentity()
        try {
            return block()
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private fun startRouting(id: Int, sampleRate: Int, channels: Int, encoding: Int, uids: IntArray, usages: IntArray): ParcelFileDescriptor? {
        stopRouting(id)
        return try {
            val format = AudioFormat.Builder()
                .setEncoding(encoding)
                .setSampleRate(sampleRate)
                .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO)
                .build()
            val mix = buildMix(format, uids, if (usages.isEmpty()) intArrayOf(AudioAttributes.USAGE_MEDIA) else usages)
            val newPolicy = buildPolicy(mix)
            val audio = context.getSystemService(AudioManager::class.java)
            val result = AudioManager::class.java.getMethod("registerAudioPolicy", POLICY).invoke(audio, newPolicy) as Int
            if (result != 0) {
                lastStatus = "registerAudioPolicy failed: $result"
                return null
            }
            val newRecord = runCatching { buildRecord(mix, format) }.getOrElse { e ->
                unregister(newPolicy)
                throw e
            }
            val route = Route(newPolicy, newRecord)
            routes[id] = route
            val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
            newRecord.startRecording()
            route.pump = thread(name = "audio-router-$id") { pump(route, writeEnd) }
            lastStatus = "route $id: ${if (uids.isEmpty()) "any app" else "${uids.size} apps"}, $sampleRate Hz ${channels}ch ${if (encoding == AudioFormat.ENCODING_PCM_FLOAT) "float" else "16-bit"}"
            readEnd
        } catch (e: Throwable) {
            lastStatus = "route $id: start failed: ${(e.cause ?: e)}"
            stopRouting(id)
            null
        }
    }

    /** AudioRecord -> pipe until stopped or until the app closes its end. */
    private fun pump(route: Route, sink: ParcelFileDescriptor) {
        val source = route.record
        val float = source.audioFormat == AudioFormat.ENCODING_PCM_FLOAT
        // The app reads 20 ms at a time: reading the same here wakes this process half as often as 4 KiB did
        val chunk = source.sampleRate / CHUNKS_PER_SECOND * source.channelCount * (if (float) 4 else 2)
        val bytes = ByteArray(chunk)
        val samples = FloatArray(chunk / 4)
        val floatBytes = ByteBuffer.allocate(chunk).order(ByteOrder.LITTLE_ENDIAN)
        val floatView = floatBytes.asFloatBuffer()
        ParcelFileDescriptor.AutoCloseOutputStream(sink).use { out ->
            try {
                while (route.running) {
                    if (float) {
                        // Float keeps the mix untouched; the app dithers it down to the car's bit depth
                        val n = source.read(samples, 0, samples.size, AudioRecord.READ_BLOCKING)
                        if (n < 0) break
                        floatView.clear()
                        floatView.put(samples, 0, n)
                        out.write(floatBytes.array(), 0, n * 4)
                    } else {
                        val n = source.read(bytes, 0, bytes.size)
                        if (n > 0) out.write(bytes, 0, n) else if (n < 0) break
                    }
                }
            } catch (_: IOException) {
                // The app closed its end: nothing more to send
            }
        }
    }

    private fun stopRouting(id: Int) {
        val route = routes.remove(id) ?: return
        route.running = false
        runCatching { route.record.stop() }
        route.pump?.join(500)
        runCatching { route.record.release() }
        unregister(route.policy)
        lastStatus = "route $id stopped"
    }

    private fun unregister(policy: Any) {
        val audio = context.getSystemService(AudioManager::class.java)
        runCatching { AudioManager::class.java.getMethod("unregisterAudioPolicy", POLICY).invoke(audio, policy) }
    }

    override fun status(): String = lastStatus

    override fun bluetoothAddress(): String? = runCatching {
        val process = ProcessBuilder("settings", "get", "secure", "bluetooth_address").redirectErrorStream(true).start()
        process.inputStream.bufferedReader().readText().trim().also { process.waitFor() }
    }.getOrNull()?.takeIf { BluetoothAdapter.checkBluetoothAddress(it) }

    /** Needs BLUETOOTH_PRIVILEGED, which the shell user holds: called as this process, with the shell's identity. */
    override fun confirmPairing(address: String, accept: Boolean): Boolean = asShell {
        runCatching {
            shellBluetooth().getRemoteDevice(address).setPairingConfirmation(accept)
        }.onSuccess { lastStatus = "pairing answered: $it" }
            .onFailure { lastStatus = "pairing not answered: $it" }
            .getOrDefault(false)
    }

    /** System APIs (BLUETOOTH_PRIVILEGED): by reflection, like the audio policy ones. */
    override fun allowCarAccess(address: String): Boolean = asShell {
        runCatching {
            val device = shellBluetooth().getRemoteDevice(address)
            val allowed = BluetoothDevice::class.java.getField("ACCESS_ALLOWED").getInt(null)
            listOf("setPhonebookAccessPermission", "setMessageAccessPermission").map { name ->
                BluetoothDevice::class.java.getMethod(name, Int::class.javaPrimitiveType).invoke(device, allowed) == true
            }.all { it }
        }.onSuccess { lastStatus = "car access allowed: $it" }
            .onFailure { lastStatus = "car access not allowed: $it" }
            .getOrDefault(false)
    }

    /** BluetoothDevice.connect(), a system API (BLUETOOTH_PRIVILEGED): every profile the device offers. */
    override fun connectDevice(address: String): Boolean = asShell {
        runCatching {
            val device = shellBluetooth().getRemoteDevice(address)
            BluetoothDevice::class.java.getMethod("connect").invoke(device) == 0
        }.onSuccess { lastStatus = "connect asked: $it" }
            .onFailure { lastStatus = "connect not asked: ${it.cause ?: it}" }
            .getOrDefault(false)
    }

    /**
     * The Bluetooth adapter as the shell user. A process started by Shizuku skips the app startup that hooks
     * Bluetooth up ("BluetoothServiceManager is null"), so that is done here once; and the manager is built
     * on the shell's identity, which the Bluetooth service checks against the calling uid.
     */
    private fun shellBluetooth(): BluetoothAdapter {
        if (!bluetoothHooked) {
            runCatching {
                val serviceManager = Class.forName("android.os.BluetoothServiceManager")
                Class.forName("android.bluetooth.BluetoothFrameworkInitializer")
                    .getMethod("setBluetoothServiceManager", serviceManager)
                    .invoke(null, serviceManager.getDeclaredConstructor().newInstance())
            } // already hooked up by this process: fine
            bluetoothHooked = true
        }
        val manager = BluetoothManager::class.java.getDeclaredConstructor(Context::class.java).newInstance(shellContext)
        return manager.adapter ?: error("no Bluetooth adapter")
    }

    private var bluetoothHooked = false

    /** `cmd wifi` takes it from the shell user, which this process is; the phone forgets it when it restarts. */
    override fun setDualWifi(on: Boolean): String = runCatching {
        val change = if (on) arrayOf("enabled", "true") else arrayOf("disabled", "false")
        val process = ProcessBuilder("cmd", "wifi", "force-overlay-config-value", "bool", DUAL_WIFI_OVERLAY, *change)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        "exit ${process.waitFor()}${if (output.isNotEmpty()) ", $output" else ""}"
    }.getOrElse { "failed: $it" }

    /**
     * Android binds again every listener whose access is (re)stated: a Xiaomi left ours unbound after killing the
     * app. Only our own listener, and only with its access already given by the user.
     */
    override fun bindNotificationListener(component: String): String = runCatching {
        val name = ComponentName.unflattenFromString(component)
        require(name != null && name.className == MediaListenerService::class.java.name) { "not our listener: $component" }
        val granted = shell("settings", "get", "secure", "enabled_notification_listeners").second
            .split(':').mapNotNull(ComponentName::unflattenFromString)
        require(name in granted) { "access not granted" }
        val (exit, output) = shell("cmd", "notification", "allow_listener", name.flattenToString())
        "exit $exit${if (output.isNotEmpty()) ", $output" else ""}"
    }.getOrElse { "failed: $it" }

    /** Our own app only: Android then binds its in-call service for every call (see CallAccess). */
    override fun allowOngoingCalls(): String = runCatching {
        val name = context.packageName
        val (exit, output) = shell("appops", "set", name, "MANAGE_ONGOING_CALLS", "allow")
        // A uid mode wins over the package's: a Xiaomi still said "not allowed" after the package's was set
        val (uidExit, uidOutput) = shell("appops", "set", "--uid", name, "MANAGE_ONGOING_CALLS", "allow")
        val now = shell("appops", "get", name, "MANAGE_ONGOING_CALLS").second.lines().joinToString("; ") { it.trim() }
        "exit $exit${if (output.isNotEmpty()) ", $output" else ""}, uid exit $uidExit" +
            "${if (uidOutput.isNotEmpty()) ", $uidOutput" else ""}, now: ${now.take(200)}"
    }.getOrElse { "failed: $it" }

    override fun enableWifi(): String = runCatching {
        val (exit, output) = shell("cmd", "wifi", "set-wifi-enabled", "enabled")
        if (exit == 0) return@runCatching "exit 0${if (output.isNotEmpty()) ", $output" else ""}"
        // Older Android has no "cmd wifi" for it
        val (svcExit, svcOutput) = shell("svc", "wifi", "enable")
        "cmd exit $exit, svc exit $svcExit${if (svcOutput.isNotEmpty()) ", $svcOutput" else ""}"
    }.getOrElse { "failed: $it" }

    override fun wifiRefusals(): String = runCatching {
        val (_, output) = shell("logcat", "-d", "-t", "400", "-s", "WifiNetworkFactory", "WifiConfigurationUtil", "WifiService")
        output.lines().filter { WIFI_REFUSAL.containsMatchIn(it) }.takeLast(6).joinToString("\n") { line ->
            // The dumps of the request and the network name it: the reason comes before them. Date and ids dropped
            line.substringBefore("NetworkRequest").substringBefore("WifiNetworkSpecifier [").replace(LOGCAT_PREFIX, "")
                .replace(MAC, "XX:XX:XX:XX:XX:XX").trim().take(200)
        }
    }.getOrElse { "failed: $it" }

    override fun installUpdate(apk: ParcelFileDescriptor, size: Long, userId: Int): String = runCatching {
        // --pkg: only our own package, whatever the file holds (the build's id: this process's context says
        // com.android.shell); --user: only where the app runs (pm's own default is every user, a work profile included)
        val process = ProcessBuilder(
            "pm", "install", "-r", "--user", userId.toString(), "--pkg", BuildConfig.APPLICATION_ID, "-S", size.toString(),
        )
            .redirectErrorStream(true).start()
        ParcelFileDescriptor.AutoCloseInputStream(apk).use { input -> process.outputStream.use { input.copyTo(it) } }
        val output = process.inputStream.bufferedReader().readText().trim()
        "exit ${process.waitFor()}${if (output.isNotEmpty()) ", $output" else ""}"
    }.getOrElse { "failed: $it" }

    private fun shell(vararg command: String): Pair<Int, String> {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText().trim()
        return process.waitFor() to output
    }

    /** The display for phone apps in the car (Android 14+: virtual devices), made on first use. */
    private val apps by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) AppDisplayHost(context) else null
    }

    override fun createAppDisplay(width: Int, height: Int, densityDpi: Int, surface: Surface, listener: IAppDisplayListener?): Int = asShell {
        val host = apps ?: return@asShell (-1).also { lastStatus = "app display: needs Android 14" }
        host.create(width, height, densityDpi, surface, listener).also { lastStatus = host.status }
    }

    override fun launchOnAppDisplay(packageName: String): String? = asShell {
        val host = apps ?: return@asShell "needs Android 14"
        host.launch(packageName).also { lastStatus = host.status }
    }

    override fun appDisplayKey(keyCode: Int, down: Boolean, shift: Boolean) = asShell { apps?.key(keyCode, down, shift) ?: Unit }

    override fun appDisplayTouch(pointerId: Int, action: Int, x: Float, y: Float) = asShell { apps?.touch(pointerId, action, x, y) ?: Unit }

    override fun setAppDisplayOn(on: Boolean) = asShell {
        apps?.let { host -> host.setOn(on).also { lastStatus = host.status } } ?: Unit
    }

    override fun releaseAppDisplay() = asShell { apps?.release() ?: Unit }

    override fun updateAppDisplay(width: Int, height: Int, densityDpi: Int, surface: Surface?) = asShell {
        apps?.let { host -> host.update(width, height, densityDpi, surface).also { lastStatus = host.status } } ?: Unit
    }

    /** The app processes already watched: the same process' binder comes back as the same proxy. */
    private val watched = HashSet<IBinder>()

    @Synchronized
    override fun watchApp(app: IBinder) {
        if (!watched.add(app)) return
        // Already dead by the time it got here: nothing left to route for
        runCatching { app.linkToDeath({ destroy() }, 0) }.onFailure { destroy() }
    }

    override fun destroy() {
        synchronized(this) { routes.keys.toList().forEach { stop(it) } }
        runCatching { releaseAppDisplay() }
        exitProcess(0)
    }

    /**
     * A mix of the media the car should play, kept from the speaker (loop back only). Rules of one kind
     * match any of their values, and kinds combine: music usage AND one of these apps.
     */
    private fun buildMix(format: AudioFormat, uids: IntArray, usages: IntArray): Any {
        val ruleBuilder = Class.forName("android.media.audiopolicy.AudioMixingRule\$Builder").getConstructor().newInstance()
        val addRule = ruleBuilder.javaClass.getMethod("addRule", AudioAttributes::class.java, Int::class.javaPrimitiveType)
        for (usage in usages) {
            addRule.invoke(ruleBuilder, AudioAttributes.Builder().setUsage(usage).build(), RULE_MATCH_ATTRIBUTE_USAGE)
        }
        if (uids.isNotEmpty()) {
            val addMixRule = ruleBuilder.javaClass.getMethod("addMixRule", Int::class.javaPrimitiveType, Any::class.java)
            for (uid in uids) addMixRule.invoke(ruleBuilder, RULE_MATCH_UID, uid)
        }
        val rule = ruleBuilder.javaClass.getMethod("build").invoke(ruleBuilder)
        val mixBuilder = Class.forName("android.media.audiopolicy.AudioMix\$Builder").getConstructor(rule.javaClass).newInstance(rule)
        mixBuilder.javaClass.getMethod("setFormat", AudioFormat::class.java).invoke(mixBuilder, format)
        mixBuilder.javaClass.getMethod("setRouteFlags", Int::class.javaPrimitiveType).invoke(mixBuilder, ROUTE_FLAG_LOOP_BACK)
        return mixBuilder.javaClass.getMethod("build").invoke(mixBuilder) ?: error("AudioMix.Builder.build gave no mix")
    }

    /**
     * The recorder that reads the mix, as AudioPolicy.createAudioRecordSink builds it, but attributed to the
     * shell package: this process is the shell user, and recording for another package's name is refused.
     */
    private fun buildRecord(mix: Any, format: AudioFormat): AudioRecord {
        val address = MIX.getMethod("getRegistration").invoke(mix) as String
        val attributes = AudioAttributes.Builder()
        AudioAttributes.Builder::class.java.getMethod("setInternalCapturePreset", Int::class.javaPrimitiveType)
            .invoke(attributes, MediaRecorder.AudioSource.REMOTE_SUBMIX)
        val addTag = AudioAttributes.Builder::class.java.getMethod("addTag", String::class.java)
        addTag.invoke(attributes, "addr=$address")
        // AudioRecord.SUBMIX_FIXED_VOLUME: the mix is captured at full scale, whatever the phone's volume
        addTag.invoke(attributes, "fixedVolume")
        val minBuffer = AudioRecord.getMinBufferSize(format.sampleRate, format.channelMask, format.encoding)
        val builder = AudioRecord.Builder()
        AudioRecord.Builder::class.java.getMethod("setAudioAttributes", AudioAttributes::class.java).invoke(builder, attributes.build())
        val record = builder
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer, BUFFER_BYTES) * 4)
            .setContext(shellContext)
            .build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("the mix recorder did not initialize")
        }
        return record
    }

    /** This process as the audio server must see it: the shell user, with the shell package's name. */
    private val shellContext = object : ContextWrapper(context) {
        override fun getOpPackageName() = SHELL_PACKAGE

        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).setPid(Process.myPid()).build()
    }

    private fun buildPolicy(mix: Any): Any {
        val builder = Class.forName("android.media.audiopolicy.AudioPolicy\$Builder").getConstructor(Context::class.java).newInstance(context)
        builder.javaClass.getMethod("addMix", MIX).invoke(builder, mix)
        return builder.javaClass.getMethod("build").invoke(builder) ?: error("AudioPolicy.Builder.build gave no policy")
    }

    private companion object {
        /** The WiFi setting for a second connection to a local-only network (a head unit's or dongle's). */
        private const val DUAL_WIFI_OVERLAY = "config_wifiMultiStaLocalOnlyConcurrencyEnabled"
        private val WIFI_REFUSAL = Regex("(?i)reject|invalid|not from|foreground|unfulfill|not allowed|denied|fail")
        private val MAC = Regex("(?i)\\b([0-9a-f]{2}:){5}[0-9a-f]{2}\\b")
        private val LOGCAT_PREFIX = Regex("^\\S+\\s+\\S+\\s+\\d+\\s+\\d+\\s+[VDIWEF]\\s+")
        val POLICY: Class<*> = Class.forName("android.media.audiopolicy.AudioPolicy")
        val MIX: Class<*> = Class.forName("android.media.audiopolicy.AudioMix")

        /** AudioMixingRule.RULE_MATCH_ATTRIBUTE_USAGE and AudioMix.ROUTE_FLAG_LOOP_BACK (system API constants). */
        const val RULE_MATCH_ATTRIBUTE_USAGE = 0x1
        const val RULE_MATCH_UID = 0x4
        const val ROUTE_FLAG_LOOP_BACK = 0x2

        const val BUFFER_BYTES = 4096

        /** Same chunk as the app's reader (AudioCapture.CHUNKS_PER_SECOND): this class runs in the shell process. */
        const val CHUNKS_PER_SECOND = 50

        /** The package of the shell user this process runs as. */
        const val SHELL_PACKAGE = "com.android.shell"
    }
}
