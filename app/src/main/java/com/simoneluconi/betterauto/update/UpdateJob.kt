package com.simoneluconi.betterauto.update

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.ShizukuAudio
import kotlin.concurrent.thread

/** The periodic check for a new version, and the install that waited for the phone to be free. */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // On the main thread: the listeners that bring Shizuku's binder, for a silent install
        ShizukuAudio.init(applicationContext)
        thread(name = "update") {
            runCatching {
                if (params.jobId == AppUpdater.INSTALL_JOB_ID) {
                    waitForShizuku()
                    AppUpdater.installWhenFree(applicationContext)
                } else {
                    AppUpdater.check(applicationContext, download = AppUpdater.mode(applicationContext) == AppUpdater.Mode.AUTO)
                }
            }.onFailure { EventLog.log("Updates: ${it.message ?: it}") }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    /** In a process the job just started, Shizuku's binder comes a moment later: without it the install would ask. */
    private fun waitForShizuku() {
        val until = System.currentTimeMillis() + SHIZUKU_WAIT_MS
        while (ShizukuAudio.state(applicationContext) == ShizukuAudio.State.NOT_RUNNING && System.currentTimeMillis() < until) {
            Thread.sleep(250)
        }
    }

    private companion object {
        const val SHIZUKU_WAIT_MS = 5_000L
    }
}

/** Android's installer says how the install went. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val version = intent.getStringExtra(AppUpdater.EXTRA_VERSION) ?: "?"
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { AppUpdater.askToConfirm(context, version, it) }
            // Usually not heard: Android ends the app to replace it
            PackageInstaller.STATUS_SUCCESS -> EventLog.log("Updates: $version installed")
            PackageInstaller.STATUS_FAILURE_ABORTED -> thread(name = "update") { AppUpdater.installCancelled(context.applicationContext, version) }
            else -> {
                val why = "status $status${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { ", $it" }.orEmpty()}"
                thread(name = "update") { AppUpdater.installFailed(context.applicationContext, version, why) }
            }
        }
    }
}

/** The app was just updated: Android starts it to say so, which also schedules the next check. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Files and the APK's details: off the main thread
        val pending = goAsync()
        thread(name = "updated") {
            runCatching { AppUpdater.start(context.applicationContext) }.onFailure { EventLog.log("Updates: ${it.message ?: it}") }
            pending.finish()
        }
    }
}
