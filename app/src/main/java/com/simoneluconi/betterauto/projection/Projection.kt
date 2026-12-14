package com.simoneluconi.betterauto.projection

import aap_protobuf.service.inputsource.message.PointerActionOuterClass.PointerAction
import aap_protobuf.service.inputsource.message.TouchEventOuterClass.TouchEvent
import aap_protobuf.service.media.sink.message.KeyCodeOuterClass.KeyCode
import android.app.KeyguardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.CarAudio
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.TouchSpace
import com.simoneluconi.betterauto.media.KeyScrub
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.phone.CallAccess
import com.simoneluconi.betterauto.phone.CallPhase
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.TouchMapping
import com.simoneluconi.betterauto.voice.VoiceAssistant

/**
 * The car screen: a private virtual display rendering into the encoder surface,
 * with the launcher shown on it as a Presentation. All UI work runs on the main thread.
 */
class Projection(val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: LauncherPresentation? = null
    private var width = 0
    private var height = 0
    private var touchDownTime = 0L

    /** The space the car's touches are really in, for the head unit and the sizes it declared. */
    private var touchSpace: Pair<String, TouchSpace>? = null
    private var loggedTouches = 0

    /** Make, model and software of the head unit, from its service discovery: what touch spaces are remembered by. */
    @Volatile
    var headUnit = ""

    private fun touchPrefs() = context.getSharedPreferences("touch", Context.MODE_PRIVATE)

    private fun touchesInFrame(key: String) = touchPrefs().getStringSet(KEY_IN_FRAME, emptySet())!!.contains(key)

    private fun rememberTouchesInFrame(key: String) {
        val prefs = touchPrefs()
        prefs.edit().putStringSet(KEY_IN_FRAME, prefs.getStringSet(KEY_IN_FRAME, emptySet())!! + key).apply()
    }
    private val keyDownTimes = HashMap<Int, Long>()

    fun start(surface: Surface, width: Int, height: Int, densityDpi: Int) = main.post {
        active = this
        this.width = width
        this.height = height
        try {
            val display = context.getSystemService(DisplayManager::class.java)
                .createVirtualDisplay("BetterAuto", width, height, densityDpi, surface, 0)
            virtualDisplay = display
            presentation = LauncherPresentation(context, display.display).also {
                it.show()
                lastDrawAt = 0L
                it.window?.decorView?.viewTreeObserver?.addOnDrawListener { lastDrawAt = SystemClock.uptimeMillis() }
            }
            LauncherSettings.get(context).onSessionStart()
            NowPlaying.acquire(context) // released by stop(), which checks for a presentation
            CarNotifications.acquire(context)
            // Before a call comes: without it newer Android never shows us the calls
            Thread({ CallAccess.ensure(context) }, "BetterAuto-calls").start()
            EventLog.log("Projection started: ${width}x$height @ $densityDpi dpi")
        } catch (e: Exception) {
            EventLog.log("Projection failed: $e")
        }
    }

    /** The launcher's window on the car screen, for debug builds' redraw checks. Main thread. */
    internal val window get() = presentation?.window

    /** When the launcher last drew on the car screen (uptime ms), 0 if not since it was shown. */
    @Volatile
    private var lastDrawAt = 0L

    /**
     * For the log when the car screen gives no frames: whether the phone's screen is on and locked, the state of
     * our display, and whether the launcher still draws (a launcher that draws while nothing comes out points at
     * the display or the encoder, one that stopped drawing at the phone). Any thread.
     */
    fun describe(): String {
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val display = virtualDisplay?.display
        val state = when (display?.state) {
            null -> "none"
            Display.STATE_ON -> "on"
            Display.STATE_OFF -> "off"
            Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "doze"
            else -> "state ${display.state}"
        }
        val drew = lastDrawAt.takeIf { it != 0L }?.let { "${SystemClock.uptimeMillis() - it} ms ago" } ?: "not yet"
        return "phone screen ${if (power.isInteractive) "on" else "off"}${if (keyguard.isKeyguardLocked) ", locked" else ""}, " +
            "car display $state, launcher ${if (presentation?.isShowing == true) "shown" else "not shown"}, last drew $drew"
    }

    /** Draws the screen again although nothing changed: a live pipeline then hands out a frame. */
    fun redraw() = main.post {
        presentation?.window?.decorView?.invalidate()
    }

    /** False while the car shows its own screen: the launcher stops drawing; true brings it back up to date. */
    fun setActive(active: Boolean) = main.post {
        val target = presentation ?: return@post
        target.setActive(active)
        if (active) target.window?.decorView?.invalidate()
    }

    fun stop() = main.post {
        if (active === this) active = null
        if (presentation != null) {
            NowPlaying.release()
            CarNotifications.release()
        }
        presentation?.dismiss()
        presentation = null
        virtualDisplay?.release()
        virtualDisplay = null
    }

    /** Converts a head unit touch report into a MotionEvent for the launcher UI. */
    fun dispatchTouch(touch: TouchEvent, touchWidth: Int, touchHeight: Int) = main.post {
        val target = presentation ?: return@post
        val pointers = touch.pointerDataList
        if (pointers.isEmpty()) return@post // MotionEvent needs at least one pointer
        val viewport = CarState.viewportFor(width, height)
        val pointerIndex = touch.actionIndex.coerceIn(0, pointers.lastIndex) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        val action = when (touch.action) {
            PointerAction.ACTION_DOWN -> MotionEvent.ACTION_DOWN
            PointerAction.ACTION_UP -> MotionEvent.ACTION_UP
            PointerAction.ACTION_POINTER_DOWN -> MotionEvent.ACTION_POINTER_DOWN or pointerIndex
            PointerAction.ACTION_POINTER_UP -> MotionEvent.ACTION_POINTER_UP or pointerIndex
            else -> MotionEvent.ACTION_MOVE
        }
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownTime = now

        // One head unit with one touchscreen and one picture: the same firmware sends its touches the same way
        val touchKey = "$headUnit|${touchWidth}x$touchHeight|${width}x$height"
        val space = touchSpace?.takeIf { it.first == touchKey }?.second
            ?: TouchSpace(touchWidth, touchHeight, touchesInFrame(touchKey)).also {
                touchSpace = touchKey to it
                if (it.inFrame) EventLog.log("Input: touches taken in the ${width}x$height frame, as this head unit sent them last time")
            }
        val xs = IntArray(pointers.size) { pointers[it].x }
        val ys = IntArray(pointers.size) { pointers[it].y }
        val wasInFrame = space.inFrame
        val (spaceWidth, spaceHeight) = when (LauncherSettings.get(context).touchMapping.value) {
            TouchMapping.AUTO -> space.size(xs, ys, width, height)
            TouchMapping.DECLARED -> touchWidth to touchHeight
            TouchMapping.PICTURE -> width to height
        }
        if (space.inFrame && !wasInFrame) {
            EventLog.log("Input: touch at ${xs[0]},${ys[0]} beyond the ${touchWidth}x$touchHeight touchscreen declared, taken in the ${width}x$height frame from now on")
            rememberTouchesInFrame(touchKey)
        }

        val properties = Array(pointers.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = pointers[i].pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(pointers.size) { i ->
            val (frameX, frameY) = viewport.touchToFrame(pointers[i].x.toFloat(), pointers[i].y.toFloat(), spaceWidth, spaceHeight)
            MotionEvent.PointerCoords().apply {
                x = frameX
                y = frameY
                pressure = 1f
                size = 1f
            }
        }
        val event = MotionEvent.obtain(
            touchDownTime, now, action, pointers.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        // The first touches of a session as they came and where they went: a car whose taps land wrong shows why
        if (action == MotionEvent.ACTION_DOWN && loggedTouches < LOGGED_TOUCHES) {
            loggedTouches++
            EventLog.log("Input: touch ${xs[0]},${ys[0]} (touchscreen ${touchWidth}x$touchHeight) -> ${coords[0].x.toInt()},${coords[0].y.toInt()} in ${width}x$height")
        }
        target.dispatchTouch(event)
        event.recycle()
    }

    /** The car's phone key answers and hangs up: it has no keys of its own for those (set by the input channel). */
    @Volatile
    var phoneKeyHandlesCalls = true

    /** A key from the car (d-pad, knob press, back, media keys); AA keycodes below 65536 are Android's. */
    fun dispatchKey(keyCode: Int, down: Boolean, longPress: Boolean) = main.post {
        val target = presentation ?: return@post
        // Media keys (steering wheel) act on the player directly, whatever has focus
        when (keyCode) {
            // Play and pause as their own keys mean exactly that (some cars send them besides play/pause);
            // play with no player around starts the last music app, as the screen's play button does
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (down) if (NowPlaying.isPlaying) NowPlaying.pause() else NowPlaying.resume()
                return@post
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (down) NowPlaying.resume()
                return@post
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (down) {
                    CarAudio.onCarPause()
                    NowPlaying.pause()
                }
                return@post
            }
            // A short press changes track, holding runs through it (decided on release)
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (down) KeyScrub.press(forward = keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) else KeyScrub.release()
                return@post
            }
            // Steering wheel voice button
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_ASSIST -> {
                if (down) VoiceAssistant.toggle(context)
                return@post
            }
            // Steering wheel phone buttons: answer a ringing call, hang up or decline
            KeyEvent.KEYCODE_CALL -> if (Calls.current.value?.phase == CallPhase.RINGING) {
                if (down) Calls.answer()
                return@post
            }
            KeyEvent.KEYCODE_ENDCALL -> if (Calls.current.value != null) {
                if (down) Calls.end()
                return@post
            }
            KeyCode.KEYCODE_TEL_VALUE -> {
                if (down) Calls.phoneKey(context, phoneKeyHandlesCalls)
                return@post
            }
        }
        val now = SystemClock.uptimeMillis()
        if (down) keyDownTimes[keyCode] = now
        val downTime = keyDownTimes[keyCode] ?: now
        val flags = if (longPress) KeyEvent.FLAG_LONG_PRESS else 0
        target.dispatchKey(
            KeyEvent(downTime, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keyCode, 0, 0, -1, 0, flags, InputDevice.SOURCE_DPAD)
        )
        if (!down) keyDownTimes.remove(keyCode)
    }

    companion object {
        /** How many touches of a session the log keeps, raw and mapped. */
        private const val LOGGED_TOUCHES = 5

        /** The head units (see the touch key) whose touches came in the frame's space. */
        private const val KEY_IN_FRAME = "in_frame"

        /** The projection currently on the car screen, if any (used by debug tools). */
        @Volatile
        var active: Projection? = null
            private set
    }

    /**
     * A touchpad's step: an arrow key marked as the touchpad's, which the launcher takes as a Tab with a direction (the
     * next control that way) rather than the knob's nudge between zones. Through the same path as keys, so the first
     * move only reveals the focus and a panel waiting for the driver takes it.
     */
    fun dispatchStep(keyCode: Int) = main.post {
        val target = presentation ?: return@post
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            target.dispatchKey(KeyEvent(now, now, action, keyCode, 0, 0, -1, 0, 0, InputDevice.SOURCE_TOUCHPAD))
        }
    }

    /** Rotary knob: each detent moves focus to the next (clockwise) or previous control, like Tab / Shift+Tab. */
    fun dispatchRotary(delta: Int) = main.post {
        val target = presentation ?: return@post
        val meta = if (delta < 0) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        repeat(kotlin.math.abs(delta)) {
            val now = SystemClock.uptimeMillis()
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                target.dispatchKey(KeyEvent(now, now, action, KeyEvent.KEYCODE_TAB, 0, meta))
            }
        }
    }
}
