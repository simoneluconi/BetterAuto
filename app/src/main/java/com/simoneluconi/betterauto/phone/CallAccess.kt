package com.simoneluconi.betterauto.phone

import android.app.AppOpsManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.ShizukuAudio

/**
 * Whether Android shows us the phone's calls. It binds [CarInCallService] for an app that is not the phone app only
 * if that app may manage ongoing calls (the MANAGE_ONGOING_CALLS app op, Android 12+), or holds the call companion
 * role. That role is gone on newer Android (a Pixel on Android 17: "Unknown role"), so CALL_COMPANION_APP alone got
 * us nothing and calls never showed in the car. A watch's app gets the op from its pairing; we get it from the shell:
 * by ourselves through Shizuku, or with the adb command the phone app shows.
 */
object CallAccess {
    private const val OP = "android:manage_ongoing_calls"

    /** The app op is allowed (or this Android has none: before 12 the companion permission was enough). */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return runCatching {
            context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(OP, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    /** What to run once from a computer, without Shizuku. */
    fun command(context: Context) = "adb shell appops set ${context.packageName} MANAGE_ONGOING_CALLS allow"

    /** Allowed already, or allowed now through Shizuku; says in the log what happened. Blocking: not on the main thread. */
    fun ensure(context: Context): Boolean {
        if (allowed(context)) return true
        if (ShizukuAudio.state(context) != ShizukuAudio.State.READY) {
            EventLog.log("Calls: not allowed to manage ongoing calls, Android may not show us the calls (without Shizuku: ${command(context)})")
            return false
        }
        val result = ShizukuAudio.allowOngoingCalls(context)
        val done = allowed(context)
        EventLog.log("Calls: ongoing calls ${if (done) "allowed" else "still not allowed"} through Shizuku (${result ?: "service not started"})")
        return done
    }
}
