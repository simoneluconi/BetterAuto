package com.simoneluconi.betterauto.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import com.simoneluconi.betterauto.AapService
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.MainActivity
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.audio.ShizukuAudio
import com.simoneluconi.betterauto.transport.wireless.WirelessConnector
import com.simoneluconi.betterauto.transport.wireless.WirelessState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * The app updates itself from GitHub releases: the project's, or a fork's the user sets ([setRepository]). Every
 * 12 hours on an unmetered network it looks for a newer version, downloads it, checks that it is BetterAuto, newer
 * and signed with the same key as the installed app (Android refuses any other), and installs it when no car is
 * connected and the phone app is not on screen: with Shizuku silently, otherwise through Android's installer (silent
 * from Android 12 once the app installed itself, else one tap on a notification). The app's data, the phone
 * certificate kept there included, stays as it is.
 *
 * Debug builds never update. A release build signed with another key than ours only follows a repository the user
 * set: the project's APKs could not be installed over it.
 */
object AppUpdater {
    enum class Mode { AUTO, NOTIFY, OFF }

    sealed interface State {
        /** A debug build, or one signed with another key with no repository set: updates come from its own sources. */
        data object OwnBuild : State
        data object Idle : State
        data object Checking : State
        data class UpToDate(val at: Long) : State
        /** Found, not downloaded: the user installs it (notify-only mode). */
        data class Available(val version: String) : State
        data class Downloading(val version: String, val percent: Int) : State
        /** Downloaded and checked: installs as soon as no car is connected. */
        data class Ready(val version: String) : State
        data class Installing(val version: String) : State
        /** Android wants the user to confirm: a notification waits for the tap. */
        data class Confirm(val version: String) : State
        data class Failed(val why: String) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState

    /** The phone app is on screen: an update never closes it under the user's finger unless asked. */
    @Volatile
    var phoneAppVisible = false

    const val CHECK_JOB_ID = 4202
    const val INSTALL_JOB_ID = 4203
    const val EXTRA_VERSION = "version"
    private const val PREFS = "updates"
    private const val KEY_MODE = "mode"
    private const val KEY_REPOSITORY = "repository"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val KEY_LAST_VERSION = "last_version"
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
    /** After a session: time for a wireless car to come back before the update closes the app. */
    private const val AFTER_SESSION_MS = 3 * 60 * 1000L
    private const val AFTER_PHONE_APP_MS = 10 * 60 * 1000L
    /** Far above any APK of ours (about 20 MB): a bigger file is not one. */
    private const val MAX_APK_BYTES = 200L * 1024 * 1024
    private const val KEY_NOTIFIED = "notified_version"
    // Request codes of our notifications' taps, apart from AapService's
    private const val TAP_CONFIRM = 40
    private const val TAP_NOTES = 41
    private const val TAP_OPEN = 42
    private const val CHANNEL_ID = "updates"
    private const val NOTIFICATION_ID = 4301
    private const val USER_AGENT = "BetterAuto-updater"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Whether this app may update itself: a release build, signed with our release key or following a repository
     * the user set (a fork's releases, signed with the fork's key).
     */
    fun available(context: Context): Boolean =
        !BuildConfig.DEBUG && (customRepository(context) != null || signer(installedInfo(context)) == BuildConfig.RELEASE_KEY_SHA256)

    /** Whether this build can update at all: debug builds never do, whatever is set. */
    val releaseBuild: Boolean get() = !BuildConfig.DEBUG

    /** The GitHub repository (owner/name) the releases come from. */
    fun repository(context: Context): String = customRepository(context) ?: BuildConfig.UPDATE_REPOSITORY

    /** The repository the user set, null for the project's own. */
    fun customRepository(context: Context): String? = prefs(context).getString(KEY_REPOSITORY, null)

    /**
     * Follows another repository's releases (a fork), [repository] as "owner/name" or its GitHub address; null goes
     * back to the project's own. False when it is neither.
     */
    fun setRepository(context: Context, repository: String?): Boolean {
        val value = repository?.let { Releases.repositoryOf(it) ?: return false }?.takeIf { it != BuildConfig.UPDATE_REPOSITORY }
        prefs(context).edit {
            if (value == null) remove(KEY_REPOSITORY) else putString(KEY_REPOSITORY, value)
            // The last check and its notice were about the other repository
            remove(KEY_CHECKED_AT)
            remove(KEY_NOTIFIED)
        }
        EventLog.log("Updates: releases from ${if (value == null) "the project" else "a repository set by the user"}")
        // What was found or downloaded came from the other repository
        clearDownloads(context)
        cancelNotification(context)
        mutableState.value = State.Idle
        start(context)
        return true
    }

    fun mode(context: Context): Mode =
        prefs(context).getString(KEY_MODE, null)?.let { name -> Mode.entries.firstOrNull { it.name == name } } ?: Mode.AUTO

    fun setMode(context: Context, mode: Mode) {
        prefs(context).edit { putString(KEY_MODE, mode.name) }
        EventLog.log("Updates: ${mode.name.lowercase()}")
        schedule(context)
    }

    fun checkedAt(context: Context): Long = prefs(context).getLong(KEY_CHECKED_AT, 0)

    /** At every start (and after an update): the periodic check scheduled, the state from what is on disk. */
    fun start(context: Context) {
        if (!available(context)) {
            mutableState.value = State.OwnBuild
            schedule(context)
            return
        }
        noteInstalled(context)
        schedule(context)
        if (mutableState.value == State.Idle) pending(context)?.let { (_, version) -> mutableState.value = State.Ready(version) }
    }

    /** The periodic check, or none (Off, or a build that can't update itself). */
    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!available(context) || mode(context) == Mode.OFF) {
            scheduler.cancel(CHECK_JOB_ID)
            scheduler.cancel(INSTALL_JOB_ID)
            return
        }
        if (scheduler.getPendingJob(CHECK_JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(CHECK_JOB_ID, ComponentName(context, UpdateJob::class.java))
                .setPeriodic(CHECK_EVERY_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .build()
        )
    }

    /**
     * Looks for a newer version; with [download] (Auto, or the user asked) downloads it and installs it when the
     * phone is free ([userAsked]: even with the phone app on screen). Blocking: off the main thread.
     */
    @Synchronized
    fun check(context: Context, download: Boolean, userAsked: Boolean = false) {
        if (!available(context)) {
            mutableState.value = State.OwnBuild
            return
        }
        mutableState.value = State.Checking
        val release = try {
            latest(repository(context))
        } catch (e: Exception) {
            fail("can't look for a new version, ${e.message ?: e}")
            return
        }
        val now = System.currentTimeMillis()
        prefs(context).edit { putLong(KEY_CHECKED_AT, now) }
        if (release == null) {
            EventLog.log("Updates: ${BuildConfig.VERSION_NAME} is the newest")
            clearDownloads(context)
            mutableState.value = State.UpToDate(now)
            return
        }
        EventLog.log("Updates: ${release.version} is out")
        if (!download) {
            mutableState.value = State.Available(release.version)
            // Once per version: the check every 12 hours doesn't say it again
            if (prefs(context).getString(KEY_NOTIFIED, null) != release.version) {
                prefs(context).edit { putString(KEY_NOTIFIED, release.version) }
                notify(context, R.string.update_available_title, R.string.update_available_text, release.version, openUpdates(context))
            }
            return
        }
        if (release.apkSize > MAX_APK_BYTES) {
            fail("the file of ${release.version} is ${release.apkSize} bytes, too big to be BetterAuto: not downloaded")
            return
        }
        if (download(context, release) != null) installWhenFree(context, userAsked)
    }

    /**
     * Installs the downloaded update if the phone is free: no car connected, and the phone app not on screen
     * unless [userAsked]. Otherwise it waits: the end of the session or of the phone app tries again.
     */
    @Synchronized
    fun installWhenFree(context: Context, userAsked: Boolean = false) {
        val (apk, version) = pending(context) ?: return
        if (!userAsked && mode(context) == Mode.OFF) return
        val car = carBusy()
        if (car || (phoneAppVisible && !userAsked)) {
            mutableState.value = State.Ready(version)
            EventLog.log("Updates: $version waits (${if (car) "a car is connected or connecting" else "the app is on screen"})")
            return
        }
        mutableState.value = State.Installing(version)
        EventLog.log("Updates: installing $version")
        ShizukuAudio.installUpdate(context, apk)?.let { said ->
            // On success Android ends this process before the answer comes, so an answer is usually a refusal
            EventLog.log("Updates: Shizuku's install said $said")
            if (said.startsWith("exit 0")) return
        }
        installWithPackageInstaller(context, apk, version)
    }

    /**
     * A car is connected, or being connected: a session, a wireless car joining, the retries after a session
     * ended. Installing would close the app under it.
     */
    private fun carBusy(): Boolean =
        EventLog.status != null || AapService.running || WirelessConnector.status.value is WirelessState.Connecting

    /** A session ended: the waiting update installs a while later, if the car hasn't come back by then. */
    fun afterSession(context: Context) = installLater(context, AFTER_SESSION_MS)

    /**
     * The phone app left the screen: the waiting update installs a while later, long enough for a trip to a file
     * picker, Shizuku or the system settings and back ([phoneAppBack] then puts it off).
     */
    fun afterPhoneApp(context: Context) = installLater(context, AFTER_PHONE_APP_MS)

    /** The phone app is back on screen: an install planned for when it left waits for it to leave again. */
    fun phoneAppBack(context: Context) {
        if (mutableState.value is State.Ready) context.getSystemService(JobScheduler::class.java)?.cancel(INSTALL_JOB_ID)
    }

    private fun installLater(context: Context, delayMs: Long) {
        if (mutableState.value !is State.Ready || mode(context) == Mode.OFF) return
        context.getSystemService(JobScheduler::class.java)?.schedule(
            JobInfo.Builder(INSTALL_JOB_ID, ComponentName(context, UpdateJob::class.java))
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs * 3)
                .build()
        )
    }

    /** Android's installer needs the user's yes: in front if the app is, otherwise a notification for the tap. */
    fun askToConfirm(context: Context, version: String, confirm: Intent) {
        mutableState.value = State.Confirm(version)
        EventLog.log("Updates: Android asks to confirm $version")
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (phoneAppVisible && runCatching { context.startActivity(confirm) }.isSuccess) return
        val tap = PendingIntent.getActivity(context, TAP_CONFIRM, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notify(context, R.string.update_ready_title, R.string.update_ready_text, version, tap)
    }

    /** The user said no to Android's confirmation: the update stays downloaded, Install now asks again. */
    fun installCancelled(context: Context, version: String) {
        EventLog.log("Updates: $version not installed, cancelled by the user")
        cancelNotification(context)
        mutableState.value = pending(context)?.let { (_, downloaded) -> State.Ready(downloaded) } ?: State.Idle
    }

    /** Android's installer answered with a failure. */
    fun installFailed(context: Context, version: String, why: String) {
        fail("$version not installed, $why")
        // Still downloaded: it can be installed from the settings
        if (pending(context) != null) cancelNotification(context)
    }

    private fun fail(why: String) {
        EventLog.log("Updates: $why")
        mutableState.value = State.Failed(why)
    }

    /** The newest release above ours in [repository], from GitHub. */
    private fun latest(repository: String): Release? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repository/releases?per_page=15")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            return Releases.newest(response.body?.string().orEmpty(), BuildConfig.VERSION_NAME)
        }
    }

    /** Downloads [release]'s APK (unless it is already here) and checks it; null after a failure, said in the state. */
    private fun download(context: Context, release: Release): File? {
        val dir = downloads(context)
        val target = File(dir, "BetterAuto-${release.version}.apk")
        if (target.exists() && verify(context, target) != null) return target
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        val part = File(dir, "download.part")
        mutableState.value = State.Downloading(release.version, 0)
        EventLog.log("Updates: downloading ${release.version}")
        try {
            val request = Request.Builder().url(release.apkUrl).header("User-Agent", USER_AGENT).build()
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("the download answered ${response.code}")
                val body = response.body ?: throw IOException("the download is empty")
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var shown = -1
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            done += n
                            if (done > MAX_APK_BYTES) throw IOException("the file is bigger than any APK of ours")
                            val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                            if (percent != shown) {
                                shown = percent
                                mutableState.value = State.Downloading(release.version, percent)
                            }
                        }
                    }
                }
            }
            // The file GitHub lists, whole and unchanged: a cut or damaged download is fetched again at the next check
            if (release.apkSize > 0 && done != release.apkSize) {
                throw IOException("$done bytes arrived instead of ${release.apkSize}")
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            when (release.apkSha256) {
                null -> EventLog.log("Updates: GitHub lists no SHA-256 for ${release.version}, the signing key is checked alone")
                sha256 -> EventLog.log("Updates: ${release.version} matches the SHA-256 GitHub lists")
                else -> throw IOException("its SHA-256 is not the one GitHub lists")
            }
        } catch (e: Exception) {
            part.delete()
            fail("download of ${release.version} failed, ${e.message ?: e}")
            return null
        }
        if (!part.renameTo(target)) {
            part.delete()
            fail("download of ${release.version} could not be saved")
            return null
        }
        val version = verify(context, target)
        if (version == null) {
            target.delete()
            fail("the file of ${release.version} is not a newer BetterAuto signed with this app's key: not installed")
            return null
        }
        mutableState.value = State.Ready(version)
        return target
    }

    /** The downloaded update and its version, checked again; null when there is none. */
    fun pending(context: Context): Pair<File, String>? {
        val apk = downloads(context).listFiles()?.firstOrNull { it.name.endsWith(".apk") } ?: return null
        val version = verify(context, apk) ?: return null.also { apk.delete() }
        return apk to version
    }

    /**
     * The version in [apk] when it is BetterAuto, newer than this one and signed with the installed app's key alone
     * (the only one Android takes over it); null for anything else.
     */
    private fun verify(context: Context, apk: File): String? {
        val pm = context.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            }
        }.getOrNull() ?: return null
        val installed = installedInfo(context) ?: return null
        if (info.packageName != context.packageName) return null
        if (info.longVersionCode <= installed.longVersionCode) return null
        val key = signer(installed) ?: return null
        if (signer(info) != key) return null
        return info.versionName
    }

    private fun installWithPackageInstaller(context: Context, apk: File, version: String) {
        val installer = context.packageManager.packageInstaller
        var id = -1
        runCatching {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                // No dialog when Android allows it: from 12, once the app is the one that installed itself
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("BetterAuto.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                val answer = Intent(context, UpdateStatusReceiver::class.java).putExtra(EXTRA_VERSION, version)
                // Mutable: the installer adds its status to it
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, answer, flags).intentSender)
            }
        }.onFailure {
            // A session left open would keep its copy of the APK
            if (id != -1) runCatching { installer.abandonSession(id) }
            fail("$version not installed, ${it.message ?: it}")
        }
    }

    /** The first start of a new version: said once, the downloads cleared. */
    private fun noteInstalled(context: Context) {
        val prefs = prefs(context)
        val last = prefs.getString(KEY_LAST_VERSION, null)
        if (last == BuildConfig.VERSION_NAME) return
        prefs.edit { putString(KEY_LAST_VERSION, BuildConfig.VERSION_NAME) }
        clearDownloads(context)
        if (last == null) return
        EventLog.log("Updates: now ${BuildConfig.VERSION_NAME} (was $last)")
        val notes = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${repository(context)}/releases/tag/v${BuildConfig.VERSION_NAME}"))
        notify(
            context, R.string.update_done_title, R.string.update_done_text, BuildConfig.VERSION_NAME,
            PendingIntent.getActivity(context, TAP_NOTES, notes, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    private fun clearDownloads(context: Context) {
        downloads(context).listFiles()?.forEach { it.delete() }
    }

    private fun openUpdates(context: Context): PendingIntent = PendingIntent.getActivity(
        context, TAP_OPEN,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_UPDATES),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notify(context: Context, title: Int, text: Int, version: String, tap: PendingIntent) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val body = context.getString(text, version)
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(title, version))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(tap)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun installedInfo(context: Context): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    }.getOrNull()

    /** SHA-256 of the one certificate that signs [info]; null when there is none or more than one. */
    private fun signer(info: PackageInfo?): String? {
        val certificate = info?.signingInfo?.apkContentsSigners?.singleOrNull() ?: return null
        return MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun downloads(context: Context) = File(context.noBackupFilesDir, "update")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
