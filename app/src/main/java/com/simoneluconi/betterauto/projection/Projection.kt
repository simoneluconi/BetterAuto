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
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.TouchArea
import com.simoneluconi.betterauto.car.TouchCalibration
import com.simoneluconi.betterauto.car.TouchMap
import com.simoneluconi.betterauto.car.TouchSpace
import com.simoneluconi.betterauto.car.Viewport
import com.simoneluconi.betterauto.media.KeyScrub
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.phone.CallAccess
import com.simoneluconi.betterauto.phone.CallPhase
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.VoiceAssistant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A step of the touch calibration: the [target] to tap, [again] after taps that made no sense, [done] at the end. */
data class CalibrationStep(val target: Int, val again: Boolean = false, val done: Boolean = false)

/**
 * The car screen: a private virtual display rendering into the encoder surface,
 * with the launcher shown on it as a Presentation. All UI work runs on the main thread.
 */
class Projection(override val context: Context) : CarScreen {
    private val main = Handler(Looper.getMainLooper())
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: LauncherPresentation? = null
    private var width = 0
    private var height = 0
    private var touchDownTime = 0L

    /** How the car's touches are read, for one touch key: a calibration's map, else what the touches show. */
    private class TouchReading(val key: String, val space: TouchSpace, val calibrated: TouchMap?)

    private var touchReading: TouchReading? = null
    private var loggedTouches = 0
    private val touchMemory = TouchMemory(context)

    /** Make, model and software of the head unit, from its service discovery: what touch spaces are remembered by. */
    @Volatile
    var headUnit = ""

    /** The touchscreen the car declared (set by the session before the picture starts); 0 x 0 without one. */
    @Volatile
    var touchscreen = 0 to 0

    /** One head unit with one touchscreen and one picture: the same firmware sends its touches the same way. */
    private fun touchKey(touchWidth: Int, touchHeight: Int) = "$headUnit|${touchWidth}x$touchHeight|${width}x$height"

    /** The touch key being calibrated, and the raw points tapped so far. */
    private var calibrationKey: String? = null
    private val calibrationTaps = ArrayList<Pair<Float, Float>>()
    private var calibrationMisses = 0

    /** A finger put down during the calibration is still down: its moves and lift are the calibration's. */
    private var calibrationGesture = false
    private val calibrationTimeout = Runnable { cancelCalibration("no tap for ${CALIBRATION_TIMEOUT_MS / 1000} s") }
    private val keyDownTimes = HashMap<Int, Long>()

    /** The launcher takes the visible part from [CarState.viewport], which the main video channel sets. */
    override fun start(surface: Surface, width: Int, height: Int, densityDpi: Int, viewport: Viewport) {
        main.post { show(surface, width, height, densityDpi) }
    }

    private fun show(surface: Surface, width: Int, height: Int, densityDpi: Int) {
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
            offerCalibration()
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
    override fun describe(): String {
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
    override fun redraw() {
        main.post { presentation?.window?.decorView?.invalidate() }
    }

    /** False while the car shows its own screen: the launcher stops drawing; true brings it back up to date. */
    override fun setActive(active: Boolean) {
        main.post {
            val target = presentation ?: return@post
            target.setActive(active)
            if (active) target.window?.decorView?.invalidate()
        }
    }

    override fun stop() {
        main.post(::hide)
    }

    private fun hide() {
        cancelCalibration("the car screen closed")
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
        // A calibration takes every touch: only where each one came, never to the screen behind its targets; the
        // last tap's lift too, after the calibration ended (a new touch starts afresh)
        if (calibrationKey == null && touch.action == PointerAction.ACTION_DOWN) calibrationGesture = false
        if (calibrationKey != null || calibrationGesture) {
            when (touch.action) {
                PointerAction.ACTION_DOWN -> {
                    calibrationGesture = true
                    calibrationTap(pointers[0].x, pointers[0].y)
                }
                PointerAction.ACTION_UP -> calibrationGesture = false
                else -> Unit
            }
            return@post
        }
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) touchDownTime = now

        val touchKey = touchKey(touchWidth, touchHeight)
        val reading = touchReading?.takeIf { it.key == touchKey }
            ?: TouchReading(touchKey, TouchSpace(touchWidth, touchHeight, viewport, touchMemory.area(touchKey)), touchMemory.calibrated(touchKey)).also {
                touchReading = it
                when {
                    it.calibrated != null -> EventLog.log("Input: touches read as calibrated for this head unit (${it.calibrated.encode()})")
                    it.space.area != TouchArea.DECLARED -> EventLog.log("Input: touches taken in ${describe(it.space.area, viewport)}, as this head unit sent them last time")
                }
            }
        val space = reading.space
        val xs = IntArray(pointers.size) { pointers[it].x }
        val ys = IntArray(pointers.size) { pointers[it].y }
        // Without a calibration the touches themselves may show where they are (a calibration skipped, or not asked)
        if (reading.calibrated == null && space.observe(xs, ys)) {
            EventLog.log("Input: touch at ${xs[0]},${ys[0]} with a ${touchWidth}x$touchHeight touchscreen declared, taken in ${describe(space.area, viewport)} from now on")
            touchMemory.remember(touchKey, space.area)
        }
        val map = reading.calibrated ?: TouchMap.of(space.area, touchWidth, touchHeight, viewport)

        val properties = Array(pointers.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = pointers[i].pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(pointers.size) { i ->
            val (frameX, frameY) = map.toFrame(pointers[i].x.toFloat(), pointers[i].y.toFloat())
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

    /**
     * At the start of a session: a car whose touches leave a doubt ([TouchCalibration.needed]), never met before, is
     * asked for a calibration, unless it is driving. A touch position chosen by hand before the calibration existed
     * becomes this car's calibration instead.
     */
    private fun offerCalibration() {
        val (touchWidth, touchHeight) = touchscreen
        if (touchWidth <= 0 || touchHeight <= 0 || calibrationKey != null) return
        val key = touchKey(touchWidth, touchHeight)
        val viewport = CarState.viewportFor(width, height)
        LauncherSettings.get(context).takeOldTouchMapping()?.let { old ->
            val area = when (old) {
                "DECLARED" -> TouchArea.DECLARED
                "PICTURE" -> TouchArea.FRAME
                "VISIBLE" -> TouchArea.VISIBLE
                else -> null
            } ?: return@let
            touchMemory.calibrate(key, TouchMap.of(area, touchWidth, touchHeight, viewport))
            touchReading = null
            EventLog.log("Input: the touch position chosen by hand ($old) kept as this head unit's calibration")
        }
        if (!TouchCalibration.needed(touchWidth, touchHeight, viewport) || touchMemory.knows(key)) return
        if (CarMotionState.moving) {
            EventLog.log("Input: touch calibration not offered, the car moves (next time)")
            return
        }
        startCalibration(key, "a ${touchWidth}x$touchHeight touchscreen with ${viewport.width}x${viewport.height} of the picture shown")
    }

    /** "Calibrate touch" in the car's settings: for any car with a touchscreen. */
    fun calibrate() = main.post {
        val (touchWidth, touchHeight) = touchscreen
        if (presentation == null || touchWidth <= 0 || touchHeight <= 0) return@post
        startCalibration(touchKey(touchWidth, touchHeight), "asked")
    }

    private fun startCalibration(key: String, why: String) {
        calibrationKey = key
        calibrationTaps.clear()
        calibrationMisses = 0
        calibration.value = CalibrationStep(target = 0)
        EventLog.log("Input: touch calibration ($why)")
        main.removeCallbacks(calibrationTimeout)
        main.postDelayed(calibrationTimeout, CALIBRATION_TIMEOUT_MS)
    }

    private fun calibrationTap(x: Int, y: Int) {
        val key = calibrationKey ?: return
        calibrationTaps += x.toFloat() to y.toFloat()
        main.removeCallbacks(calibrationTimeout)
        main.postDelayed(calibrationTimeout, CALIBRATION_TIMEOUT_MS)
        if (calibrationTaps.size < TouchCalibration.Targets.size) {
            calibration.value = CalibrationStep(target = calibrationTaps.size, again = calibration.value?.again == true)
            return
        }
        val (touchWidth, touchHeight) = touchscreen
        val viewport = CarState.viewportFor(width, height)
        val result = TouchCalibration.solve(TouchCalibration.targets(viewport), calibrationTaps, touchWidth, touchHeight, viewport)
        val taps = calibrationTaps.joinToString(" ") { "${it.first.toInt()},${it.second.toInt()}" }
        if (result == null) {
            calibrationMisses++
            EventLog.log("Input: calibration taps $taps make no sense (${touchWidth}x$touchHeight touchscreen), asked again")
            if (calibrationMisses >= CALIBRATION_TRIES) {
                cancelCalibration("the taps never matched")
                return
            }
            calibrationTaps.clear()
            calibration.value = CalibrationStep(target = 0, again = true)
            return
        }
        touchMemory.calibrate(key, result.map)
        touchReading = null
        EventLog.log("Input: touch calibrated by taps $taps: ${result.area?.let { describe(it, viewport) } ?: "measured, ${result.map.encode()}"}")
        endCalibration(done = true)
    }

    /** The driver skipped it (Back, or the knob on Skip): not asked again for this car. */
    fun skipCalibration() = main.post {
        val key = calibrationKey ?: return@post
        touchMemory.skip(key)
        EventLog.log("Input: touch calibration skipped")
        endCalibration(done = false)
    }

    /** Ended without an answer ([why]): asked again next session. */
    fun cancelCalibration(why: String) = main.post {
        if (calibrationKey == null) return@post
        EventLog.log("Input: touch calibration stopped, $why")
        endCalibration(done = false)
    }

    private fun endCalibration(done: Boolean) {
        calibrationKey = null
        main.removeCallbacks(calibrationTimeout)
        if (!done) {
            calibration.value = null
            return
        }
        // "Done" for a moment, the screen usable behind it already
        val shown = CalibrationStep(target = TouchCalibration.Targets.size, done = true)
        calibration.value = shown
        main.postDelayed({ if (calibration.value === shown) calibration.value = null }, CALIBRATION_DONE_MS)
    }

    /** "Forget touch calibrations" on the phone: this session's car too is read afresh. */
    fun forgetTouches() = main.post { touchReading = null }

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

        /** A calibration with no tap for this long ends (the driver left it): offered again next session. */
        private const val CALIBRATION_TIMEOUT_MS = 60_000L

        /** Pairs of taps that make no sense before the calibration gives up for this session. */
        private const val CALIBRATION_TRIES = 3

        private const val CALIBRATION_DONE_MS = 2_000L

        private val calibration = MutableStateFlow<CalibrationStep?>(null)

        /** The touch calibration on the car screen, for the launcher to draw; null when there is none. */
        val calibrationStep: StateFlow<CalibrationStep?> = calibration

        /** The log's words for a touch area. */
        private fun describe(area: TouchArea, viewport: Viewport) = when (area) {
            TouchArea.DECLARED -> "the touchscreen declared"
            TouchArea.FRAME -> "the ${viewport.frameWidth}x${viewport.frameHeight} frame"
            TouchArea.VISIBLE -> "the ${viewport.width}x${viewport.height} visible part"
        }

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
