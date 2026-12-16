package com.simoneluconi.betterauto.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.simoneluconi.betterauto.AapService
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Optional Shizuku support: with Shizuku installed, running and allowed, BetterAuto runs [AudioRouterService]
 * as the shell user to move media audio to the car the way the system Android Auto does. Without it,
 * audio is copied through playback capture as before.
 */
object ShizukuAudio {
    const val PACKAGE = "moe.shizuku.privileged.api"
    const val PLAY_STORE = "https://play.google.com/store/apps/details?id=$PACKAGE"

    /** Shizuku and the forks that keep its API under their own name (Shevery); also listed in the manifest's queries. */
    private val MANAGERS = listOf(PACKAGE, "com.hamondev.shevery")

    /** The Shizuku app installed (or a fork of it), the one to open; null when none is. */
    fun managerPackage(context: Context): String? =
        MANAGERS.firstOrNull { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

    /** Opens the Shizuku app (or the fork installed). */
    fun launchIntent(context: Context): Intent? =
        managerPackage(context)?.let { context.packageManager.getLaunchIntentForPackage(it) }

    enum class State { NOT_INSTALLED, NOT_RUNNING, NOT_ALLOWED, READY }

    private const val PERMISSION_REQUEST = 4242

    private val _changes = MutableStateFlow(0)
    /** Bumps when Shizuku starts, stops or answers a permission request: re-read [state]. */
    val changes: StateFlow<Int> = _changes

    private var listening = false
    @Volatile
    private var usable = false

    /** Listens to Shizuku coming and going; safe to call more than once. */
    fun init(context: Context) {
        if (listening) return
        listening = true
        val app = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky {
            EventLog.log("Shizuku: connected")
            usable = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
            AapService.cancelShizukuStopped(app)
            _changes.value++
        }
        Shizuku.addBinderDeadListener {
            EventLog.log("Shizuku: gone")
            // Only for a driver who uses it: allowed for BetterAuto when it came
            if (usable) AapService.showShizukuStopped(app)
            _changes.value++
        }
        Shizuku.addRequestPermissionResultListener { _, result ->
            EventLog.log("Shizuku: permission ${if (result == PackageManager.PERMISSION_GRANTED) "granted" else "denied"}")
            usable = result == PackageManager.PERMISSION_GRANTED
            _changes.value++
        }
    }

    fun state(context: Context): State = when {
        !installed(context) -> State.NOT_INSTALLED
        !running() -> State.NOT_RUNNING
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> State.NOT_ALLOWED
        else -> State.READY
    }

    fun requestPermission() {
        if (running()) Shizuku.requestPermission(PERMISSION_REQUEST)
    }

    // A running server counts whatever app started it: a fork we don't know by name works just the same
    private fun installed(context: Context) = managerPackage(context) != null || running()

    // Shizuku before v11 had another API: treat it as not running, the user can update it
    private fun running() = runCatching { Shizuku.pingBinder() && !Shizuku.isPreV11() }.getOrDefault(false)

    private fun serviceArgs(context: Context) = Shizuku.UserServiceArgs(ComponentName(context.packageName, AudioRouterService::class.java.name))
        .daemon(false)
        .processNameSuffix("audio")
        .debuggable(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
        .version(serviceVersion(context))

    /**
     * Shizuku keeps the service process running until its version changes: tied to when the app was
     * installed, so that an update always runs its own shell-side code, not the previous one's.
     */
    private fun serviceVersion(context: Context): Int =
        runCatching { (context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime / 1000).toInt() }.getOrDefault(1)

    /** Starts the shell-user service and waits for it; null when Shizuku is not ready or it does not come up. */
    @Synchronized
    fun connect(context: Context, route: Int, timeoutMs: Long = 5000): Connection? {
        if (state(context) != State.READY) return null
        // The music and the prompts share one binding: the last of them to close ends the service
        val bound = shared ?: bind(context, owner = true, timeoutMs) {
            EventLog.log("Shizuku: audio service gone")
            synchronized(this) { shared = null }
        }?.also {
            shared = it
            // If this process dies with routes on, the service gives the phone its sound back by itself
            runCatching { it.router.watchApp(appToken) }.onFailure { e -> EventLog.log("Shizuku: audio service not watching the app: $e") }
        }
        if (bound == null) {
            EventLog.log("Shizuku: audio service did not start")
            return null
        }
        bound.users++
        return Connection(bound.router, route) { release(bound) }
    }

    /** The binding that moves the audio, while any route uses it. */
    private var shared: Bound? = null

    /** Dies with this process: the shell service watches it ([IAudioRouter.watchApp], [ShellServiceProvider]). */
    internal val appToken = Binder()

    @Synchronized
    private fun release(bound: Bound) {
        if (--bound.users > 0) return
        bound.unbind()
        if (shared === bound) shared = null
    }

    /** Turns dual WiFi on or back to the phone's default through the shell service; false if it did not take. */
    fun setDualWifi(context: Context, on: Boolean): Boolean {
        val state = state(context)
        if (state != State.READY) {
            EventLog.log("Wireless: dual WiFi not set, Shizuku is $state")
            return false
        }
        val result = withService(context) { it.setDualWifi(on) }
        if (result == null) {
            EventLog.log("Wireless: dual WiFi not set, the Shizuku service did not start")
            return false
        }
        EventLog.log("Wireless: dual WiFi ${if (on) "on" else "back to the phone's default"} ($result)")
        return result.startsWith("exit 0")
    }

    /** Has Android bind our notification listener again, its access unchanged; null without Shizuku. */
    fun bindNotificationListener(context: Context, component: ComponentName): String? =
        if (state(context) == State.READY) withService(context) { it.bindNotificationListener(component.flattenToString()) } else null

    /** Lets our app manage ongoing calls, so Android shows it the calls; what the command said, null without Shizuku. */
    fun allowOngoingCalls(context: Context): String? =
        if (state(context) == State.READY) withService(context) { it.allowOngoingCalls() } else null

    /** Android's recent lines on refused WiFi requests (see [IAudioRouter.wifiRefusals]); null without Shizuku. */
    fun wifiRefusals(context: Context): String? =
        if (state(context) == State.READY) withService(context) { it.wifiRefusals() } else null

    /** Turns the phone's WiFi on (see [IAudioRouter.enableWifi]); what the command said, null without Shizuku. */
    fun enableWifi(context: Context): String? =
        if (state(context) == State.READY) withService(context) { it.enableWifi() } else null

    /** Installs our own update with no dialog (see [IAudioRouter.installUpdate]); what pm said, null without Shizuku. */
    fun installUpdate(context: Context, apk: java.io.File): String? =
        if (state(context) == State.READY) {
            ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
                // Our user: the uid holds it (100000 uids per user)
                withService(context) { it.installUpdate(file, apk.length(), android.os.Process.myUid() / 100_000) }
            }
        } else {
            null
        }

    /** The phone's real Bluetooth address through the shell service; null without Shizuku. */
    fun bluetoothAddress(context: Context): String? =
        if (state(context) == State.READY) withService(context) { it.bluetoothAddress() } else null

    /** Confirms the pairing in progress with [address] without Android's dialog; false without Shizuku. */
    fun confirmPairing(context: Context, address: String): Boolean =
        state(context) == State.READY && withService(context) { service ->
            service.confirmPairing(address, true).also { done ->
                if (!done) EventLog.log("Bluetooth: Shizuku could not confirm (${runCatching { service.status() }.getOrDefault("?")})")
            }
        } == true

    /** Contacts and messages for the car without Android's two dialogs; false without Shizuku. */
    fun allowCarAccess(context: Context, address: String): Boolean =
        state(context) == State.READY && withService(context) { service ->
            service.allowCarAccess(address).also { done ->
                if (!done) EventLog.log("Bluetooth: Shizuku could not allow the car's access (${runCatching { service.status() }.getOrDefault("?")})")
            }
        } == true

    /** Connects the phone to the paired car for calls, as the settings would; false without Shizuku. */
    fun connectBluetooth(context: Context, address: String): Boolean =
        state(context) == State.READY && withService(context) { service ->
            service.connectDevice(address).also { done ->
                if (!done) EventLog.log("Bluetooth: Shizuku could not connect the car (${runCatching { service.status() }.getOrDefault("?")})")
            }
        } == true

    /**
     * Runs [block] on the shell service, binding it for the call only, without touching an audio routing
     * that may be running; null when it does not come up or the call fails.
     *
     * One at a time with [connect], and on the audio's own binding when there is one: Shizuku's client keeps one
     * connection per service, so unbinding a second binding drops the first one's callbacks. A Bluetooth call
     * unbinding while the music's binding was still on its way left the music on the phone (car, 2026-11-15).
     */
    @Synchronized
    private fun <T> withService(context: Context, block: (IAudioRouter) -> T): T? {
        shared?.let { return runCatching { block(it.router) }.getOrNull() }
        val bound = bind(context, owner = false, 5000) ?: return null
        try {
            return runCatching { block(bound.router) }.getOrNull()
        } finally {
            bound.unbind()
        }
    }

    /**
     * Binds the shell service and waits for it, null if it does not come up. [owner]: the binding that moves
     * the audio, whose unbind ends the service; any other leaves it running, it may be moving the car's audio.
     *
     * As a Shizuku user service first; where Shizuku cannot start one (some ColorOS phones), in our own shell
     * process ([ShizukuShellProcess]), which is then tried first on this phone until its system or Shizuku changes.
     */
    private fun bind(context: Context, owner: Boolean, timeoutMs: Long, onGone: () -> Unit = {}): Bound? {
        val ownFirst = ShizukuShellProcess.preferred(context)
        if (!ownFirst) {
            bindUserService(context, owner, timeoutMs, onGone)?.let { return it }
            EventLog.log("Shizuku: user service did not start, trying our own shell process")
        }
        bindOwnProcess(context, owner, timeoutMs, onGone)?.let { bound ->
            if (!ownFirst) ShizukuShellProcess.remember(context)
            return bound
        }
        if (ownFirst) {
            EventLog.log("Shizuku: own shell process did not start, trying the user service")
            bindUserService(context, owner, timeoutMs, onGone)?.let { bound ->
                ShizukuShellProcess.forget(context)
                return bound
            }
        }
        return null
    }

    /** The service in [ShizukuShellProcess]; [onGone] when that process dies before this binding is let go. */
    private fun bindOwnProcess(context: Context, owner: Boolean, timeoutMs: Long, onGone: () -> Unit): Bound? {
        val router = ShizukuShellProcess.obtain(context, timeoutMs) ?: return null
        val binder = router.asBinder()
        val death = IBinder.DeathRecipient { onGone() }
        if (runCatching { binder.linkToDeath(death, 0) }.isFailure) return null
        return Bound(router) {
            runCatching { binder.unlinkToDeath(death, 0) }
            if (owner) ShizukuShellProcess.stop(router)
        }
    }

    /** The service as a Shizuku user service, as on most phones. */
    private fun bindUserService(context: Context, owner: Boolean, timeoutMs: Long, onGone: () -> Unit): Bound? {
        val ready = CountDownLatch(1)
        var router: IAudioRouter? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder != null && binder.pingBinder()) router = IAudioRouter.Stub.asInterface(binder)
                ready.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = onGone()
        }
        val args = serviceArgs(context)
        Shizuku.bindUserService(args, connection)
        val bound = (if (ready.await(timeoutMs, TimeUnit.MILLISECONDS)) router else null)?.let {
            Bound(it) { Shizuku.unbindUserService(args, connection, owner) }
        }
        if (bound == null) runCatching { Shizuku.unbindUserService(args, connection, owner) }
        return bound
    }

    /** A service bound by [bind]; [release] lets it go (and ends it, for the owner). */
    private class Bound(val router: IAudioRouter, private val release: () -> Unit) {
        /** Routes using this binding ([connect]). */
        var users = 0

        fun unbind() {
            runCatching { release() }
        }
    }

    /** One route on the shared service; [close] stops it and lets the service go once no route is left. */
    class Connection(val router: IAudioRouter, private val route: Int, private val unbind: () -> Unit) {
        private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

        /** Safe to call twice (a capture stopping while its worker gives up): the binding is counted once. */
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            runCatching { router.stop(route) }
            unbind()
        }
    }
}
