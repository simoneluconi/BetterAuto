package com.simoneluconi.betterauto.aap

import aap_protobuf.service.control.message.UpdateUiConfigReplyOuterClass.UpdateUiConfigReply
import aap_protobuf.service.control.message.UpdateUiConfigRequestOuterClass.UpdateUiConfigRequest
import aap_protobuf.service.media.shared.message.ConfigOuterClass.Config
import aap_protobuf.service.media.shared.message.InsetsOuterClass.Insets
import aap_protobuf.service.media.shared.message.MediaCodecTypeOuterClass.MediaCodecType
import aap_protobuf.service.media.shared.message.SetupOuterClass.Setup
import aap_protobuf.service.media.shared.message.StartOuterClass.Start
import aap_protobuf.service.media.shared.message.StopOuterClass.Stop
import aap_protobuf.service.media.sink.MediaMessageIdOuterClass.MediaMessageId
import aap_protobuf.service.media.sink.message.VideoCodecResolutionTypeOuterClass.VideoCodecResolutionType
import aap_protobuf.service.media.sink.message.VideoConfigurationOuterClass.VideoConfiguration
import com.simoneluconi.betterauto.car.Edges
import com.simoneluconi.betterauto.car.Viewport
import aap_protobuf.service.media.sink.message.VideoFrameRateTypeOuterClass.VideoFrameRateType
import aap_protobuf.service.media.video.message.VideoFocusModeOuterClass.VideoFocusMode
import aap_protobuf.service.media.video.message.VideoFocusNotificationOuterClass.VideoFocusNotification
import aap_protobuf.service.media.video.message.VideoFocusRequestNotificationOuterClass.VideoFocusRequestNotification
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.VideoStats
import com.simoneluconi.betterauto.projection.CarScreen
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.video.ClusterVideoPlan
import com.simoneluconi.betterauto.video.VideoEncoder
import com.simoneluconi.betterauto.video.VideoOffer
import com.simoneluconi.betterauto.video.VideoPlan
import com.simoneluconi.betterauto.video.VideoPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Video sink of the head unit. Flow:
 *   phone -> SETUP(H.264 BP)            HU -> CONFIG(max_unacked, accepted config indices)
 *   HU -> VIDEO_FOCUS_NOTIFICATION(PROJECTED), by itself (asked with VIDEO_FOCUS_REQUEST if it does not come)
 *   phone -> START, only once the screen is ours, as Android Auto does
 *   phone -> CODEC_CONFIG (SPS/PPS), then DATA frames; HU -> ACK per frame
 *   HU -> VIDEO_FOCUS_NOTIFICATION(NATIVE): phone -> STOP; back to PROJECTED: a new START, SPS/PPS, keyframe
 * The same flow feeds the car's main screen (the launcher) and, as a second channel, its instrument cluster ([role]).
 */
class VideoChannel(
    session: AapSession,
    channelId: Int,
    private val configs: List<VideoConfiguration>,
    private val screen: CarScreen,
    /** Which of the car's screens: only the main one publishes its state ([CarState.video], the viewport) and follows the size setting. */
    private val role: VideoRole = VideoRole.MAIN,
    /**
     * Ends the connection, where a new one follows by itself (wireless): the way out when even rebuilding the
     * screen gives no picture. Null over a cable, where the screen is rebuilt again later instead.
     */
    private val endSession: (() -> Unit)? = null,
    /** Over WiFi (a dongle or a wireless head unit): a slower link, which gets a lower frame and bit rate. */
    private val wireless: Boolean = false,
) : ServiceChannel(session, channelId) {
    private val main = role == VideoRole.MAIN
    override val name = if (main) "video" else "cluster video"
    /** How the log names this stream. */
    private val label = if (main) "Video" else "Cluster video"

    private var config: VideoConfiguration? = null
    private var configIndex = 0
    /** The frame rate and bitrate chosen with the configuration. */
    private var plan: VideoPlan? = null
    /** A stream is started (START sent, no STOP since). */
    private var started = false
    /** Each START opens a new stream session. */
    private var streamSession = 0

    @Volatile
    private var focused = false
    private var encoder: VideoEncoder? = null
    /** The running encoder's SPS/PPS, sent again whenever the car gives the screen back. */
    @Volatile
    private var codecConfig: ByteArray? = null

    @Volatile
    private var closed = false
    private var watchdog: Thread? = null
    private var restarts = 0
    /** When the watchdog asked a silent screen to redraw, 0 if it has not. */
    private var redrawAskedAt = 0L
    /** When the frame now going out started waiting (window or socket), 0 when none is. */
    @Volatile
    private var sendingSince = 0L
    private var slowLinkLogged = false

    // Frames in flight, bounded by the head unit's max_unacked
    @Volatile
    private var window = Semaphore(1)
    private var statsFrames = 0
    private var statsBytes = 0L
    private var statsStart = 0L

    private val settings = LauncherSettings.get(screen.context)
    private val scope = channelScope(Dispatchers.Default)

    override fun onOpened() {
        send(
            MediaMessageId.MEDIA_MESSAGE_SETUP_VALUE,
            Setup.newBuilder().setType(MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP).build(),
        )
        // Another size: the car screen drawn again at the new density (while one is shown)
        if (main) scope.launch {
            settings.uiSize.drop(1).collect {
                EventLog.log("Video: size on the car screen ${it.name.lowercase()}, drawing it again")
                synchronized(this@VideoChannel) { if (encoder != null) restartStreaming() }
            }
        }
    }

    override fun onChannelMessage(msg: AapMessage) {
        when (msg.id) {
            MediaMessageId.MEDIA_MESSAGE_CONFIG_VALUE -> onConfig(Config.parseFrom(msg.payload))
            MediaMessageId.MEDIA_MESSAGE_VIDEO_FOCUS_NOTIFICATION_VALUE ->
                onFocus(VideoFocusNotification.parseFrom(msg.payload))
            MediaMessageId.MEDIA_MESSAGE_ACK_VALUE -> window.release(ackedMessages(msg.payload))
            MediaMessageId.MEDIA_MESSAGE_UPDATE_UI_CONFIG_REQUEST_VALUE -> onUiConfig(UpdateUiConfigRequest.parseFrom(msg.payload))
            else -> EventLog.log("$label: unhandled message ${msg.id} (${msg.payload.size} bytes)")
        }
    }

    /**
     * The car's own layout for the picture (margins, insets, light or dark), sent once the stream is set up by head
     * units on Google's receiver library (a 2025 Dacia), which expects the phone's answer with the layout it took
     * (left unanswered, its sessions ended after about 75 s: maybe the cause). The one the video configuration gave
     * is already in use, so the answer is the same layout back.
     */
    private fun onUiConfig(request: UpdateUiConfigRequest) {
        val ui = request.uiConfig
        fun Insets.text() = "$top/$bottom/$left/$right"
        EventLog.log(
            "$label: the car's layout: margins ${ui.margins.text()}, content insets ${ui.contentInsets.text()}, " +
                "stable ${ui.stableContentInsets.text()}, theme ${ui.uiTheme.name.removePrefix("UI_THEME_").lowercase()} (top/bottom/left/right)"
        )
        send(MediaMessageId.MEDIA_MESSAGE_UPDATE_UI_CONFIG_REPLY_VALUE, UpdateUiConfigReply.newBuilder().setUiConfig(ui).build())
    }

    private fun onConfig(response: Config) {
        val accepted = response.configurationIndicesList
        val offers = configs.mapIndexed { i, cfg -> cfg.offer(i) }
        val quality = settings.videoQuality.value
        // Debug: a forced configuration, when the car accepts it (or lists none, meaning any); the main screen's only
        val forced = forcedConfig?.takeIf { main && it in configs.indices && (accepted.isEmpty() || it in accepted) }
        val chosenPlan = when {
            !main -> ClusterVideoPlan.plan(offers, accepted, wireless)
            forced != null -> VideoPlanner.planFor(offers[forced], quality, wireless)
            else -> VideoPlanner.plan(offers, accepted, quality, wireless)
        }
        val index = chosenPlan?.index ?: accepted.firstOrNull() ?: 0
        EventLog.log("$label: the car accepts configurations ${accepted.ifEmpty { configs.indices.toList() }.joinToString()}${if (forced != null) ", using $forced (forced)" else ""}")
        val chosen = configs.getOrNull(index)
        if (response.status != Config.Status.STATUS_READY || chosen == null || chosenPlan == null) {
            EventLog.log("$label: configuration rejected (${response.status}, index $index)")
            return
        }
        config = chosen
        configIndex = index
        plan = chosenPlan
        window = Semaphore(response.maxUnacked.coerceAtLeast(1))
        EventLog.log(
            "$label ready: configuration $index, ${chosen.describe()}, max_unacked=${response.maxUnacked}; " +
                "${if (main) "quality ${quality.name.lowercase()}" else "cluster"}${if (wireless) " over WiFi" else ""}: " +
                "${chosenPlan.fps} fps, ${chosenPlan.bitrate / 1000} kbps"
        )
        askFocusIfNotGiven()
        maybeStartStreaming()
    }

    /**
     * The car gives the screen by itself, as it does to Android Auto, which never asks. Some head units
     * (Crankshaft) wait to be asked: the request goes out only if the screen has not come after a moment.
     */
    private fun askFocusIfNotGiven() {
        channelThread("video-focus", daemon = true) {
            Thread.sleep(FOCUS_WAIT_MS)
            if (closed || focused) return@channelThread
            EventLog.log("$label: no screen from the car after $FOCUS_WAIT_MS ms, asking for it")
            send(
                MediaMessageId.MEDIA_MESSAGE_VIDEO_FOCUS_REQUEST_VALUE,
                VideoFocusRequestNotification.newBuilder().setMode(VideoFocusMode.VIDEO_FOCUS_PROJECTED).build(),
            )
        }
    }

    @Synchronized
    private fun onFocus(notification: VideoFocusNotification) {
        EventLog.log("$label focus: ${notification.focus}")
        val wasFocused = focused
        // The car still shows our video while one of its own popups has the input (mode 4)
        focused = notification.focus == VideoFocusMode.VIDEO_FOCUS_PROJECTED ||
            notification.focus == VideoFocusMode.VIDEO_FOCUS_PROJECTED_NO_INPUT_FOCUS
        if (focused == wasFocused) return
        val running = encoder
        when {
            !focused -> {
                running?.setPaused(true)
                stopStream()
            }
            running == null -> maybeStartStreaming()
            else -> {
                // A stream the car saw stop is started again as at the beginning: an Audi MMI (Harman) that only
                // got the frames again put up "observe the warnings on your phone" a few seconds later
                startStream()
                codecConfig?.let { send(MediaMessageId.MEDIA_MESSAGE_CODEC_CONFIG_VALUE, it) }
                // The resume brings a keyframe
                running.setPaused(false)
            }
        }
        // Nobody sees the launcher meanwhile: it stops drawing too, not only the encoder
        if (running != null) screen.setActive(focused)
    }

    @Synchronized
    private fun maybeStartStreaming() {
        val cfg = config ?: return
        val rates = plan ?: return
        if (closed || !focused || encoder != null) return
        // The stream starts once the car has given the screen: a START while it still shows its own
        // (NATIVE) made an Audi MMI (Harman) put up "observe the warnings on your phone", depending on timing
        startStream()

        val (width, height) = cfg.size()
        val newEncoder = VideoEncoder(width, height, rates.fps, rates.bitrate)
        encoder = newEncoder
        statsStart = System.nanoTime()
        if (main) CarState.video.value = VideoStats(
            width = width,
            height = height,
            maxUnacked = window.availablePermits(),
            encoder = newEncoder.name,
        )
        newEncoder.start(
            onCodecConfig = {
                codecConfig = it
                send(MediaMessageId.MEDIA_MESSAGE_CODEC_CONFIG_VALUE, it)
            },
            frameHeadroom = MEDIA_TIMESTAMP_BYTES,
            onFrame = ::sendFrame,
        )
        val viewport = cfg.viewport()
        if (main) CarState.viewport.value = viewport
        // As big as the driver chose ("Size on the car screen"), from the density the car states; the cluster as stated
        val stated = if (cfg.density > 0) cfg.density else 160
        val density = if (main) (stated * settings.uiSize.value.scale).roundToInt() else stated
        screen.start(newEncoder.inputSurface, width, height, density, viewport)
        // The cluster's map smears small text while it moves: once still, a keyframe codes it sharp again
        // (on the main thread, no lock: a stopped encoder only refuses the request)
        if (!main) screen.onStill { encoder?.requestKeyframe() }
        if (main) active = this
        startWatchdog()
    }

    private fun startStream() {
        if (started) return
        started = true
        EventLog.log("$label: the screen is ours, starting the stream (session $streamSession)")
        send(
            MediaMessageId.MEDIA_MESSAGE_START_VALUE,
            Start.newBuilder().setSessionId(streamSession).setConfigurationIndex(configIndex).build(),
        )
    }

    /** The car shows its own screen: the stream ends there, as Android Auto ends it. */
    private fun stopStream() {
        if (!started) return
        started = false
        streamSession++
        EventLog.log("$label: the car took the screen, stream stopped")
        send(MediaMessageId.MEDIA_MESSAGE_STOP_VALUE, Stop.getDefaultInstance())
    }

    /**
     * A screen that sends nothing is frozen for the driver: rebuild the pipeline when it is stuck. Silence alone
     * is not proof: a still screen may give no frames (not every encoder repeats them), and over WiFi a frame
     * may be stuck on its way out. So a silent screen is first redrawn, and rebuilt only if even that brings no
     * frame; a send that blocks is a slow link, which a rebuild would not fix.
     */
    private fun startWatchdog() {
        if (watchdog != null) return
        watchdog = channelThread("video-watchdog", daemon = true) {
            try {
                while (!closed) {
                    Thread.sleep(WATCHDOG_PERIOD_MS)
                    checkStalled()
                }
            } catch (_: InterruptedException) {
            }
        }
    }

    @Synchronized
    private fun checkStalled() {
        val running = encoder ?: return
        if (closed || !focused) return
        val now = System.nanoTime()
        val sending = sendingSince
        if (sending != 0L) {
            val blockedMs = (now - sending) / 1_000_000
            if (blockedMs >= STALL_MS && !slowLinkLogged) {
                slowLinkLogged = true
                EventLog.log("$label: a frame has been waiting $blockedMs ms to go out, the link to the head unit is slow")
            }
            return
        }
        val silentMs = (now - running.lastOutputNanos) / 1_000_000
        if (silentMs < STALL_MS) {
            redrawAskedAt = 0L
            return
        }
        if (redrawAskedAt == 0L || redrawAskedAt < running.lastOutputNanos) {
            redrawAskedAt = now
            screen.redraw()
            return
        }
        if ((now - redrawAskedAt) / 1_000_000 < REDRAW_WAIT_MS) return
        if (restarts > MAX_RESTARTS) {
            // Over a cable there is no new session to ask for: a rebuild now and then, in case the cause went away
            if ((now - gaveUpAt) / 1_000_000 < RETRY_AFTER_GIVING_UP_MS) return
            restarts = MAX_RESTARTS - 1
            EventLog.log("$label: still no frames, trying again (${screen.describe()})")
        }
        redrawAskedAt = 0L
        if (restarts == MAX_RESTARTS) {
            restarts++
            gaveUpAt = now
            val end = endSession
            if (end != null) {
                // A frozen picture the driver can't leave is worse than a new connection, made by itself in seconds
                EventLog.log("$label: still no frames after $MAX_RESTARTS restarts, ending the session to connect again (${screen.describe()})")
                // Not on this thread: closing the session stops this channel, which waits for the watchdog
                Thread(end, "video-end-session").start()
            } else {
                EventLog.log("$label: still no frames after $MAX_RESTARTS restarts, trying again in ${RETRY_AFTER_GIVING_UP_MS / 1000} s (${screen.describe()})")
            }
            return
        }
        restarts++
        EventLog.log("$label: no frames from the encoder for $silentMs ms, not even after a redraw, rebuilding the car screen ($restarts/$MAX_RESTARTS; ${screen.describe()})")
        restartStreaming()
    }

    /** When the watchdog last gave up rebuilding (nanoTime). */
    private var gaveUpAt = 0L

    /** New encoder, virtual display and launcher; the car gets fresh SPS/PPS and a keyframe. */
    @Synchronized
    fun restartStreaming() {
        if (closed) return
        encoder?.stop()
        encoder = null
        screen.stop()
        maybeStartStreaming()
    }

    /** [payload]: the frame after [MEDIA_TIMESTAMP_BYTES] of room for its timestamp. */
    private fun sendFrame(payload: ByteArray, timestampUs: Long) {
        // The car is showing its own screen (reversing camera, its menus): nothing to decode there
        if (!focused) return
        sendingSince = System.nanoTime()
        try {
            // Wait for the head unit to catch up instead of flooding its decoder
            window.tryAcquire(WINDOW_TIMEOUT_MS, TimeUnit.MILLISECONDS)

            putMediaTimestamp(payload, timestampUs)
            send(MediaMessageId.MEDIA_MESSAGE_DATA_VALUE, payload)
        } finally {
            sendingSince = 0L
        }
        slowLinkLogged = false
        updateStats(payload.size - MEDIA_TIMESTAMP_BYTES)
    }

    private fun updateStats(bytes: Int) {
        statsFrames++
        statsBytes += bytes
        val elapsed = System.nanoTime() - statsStart
        if (elapsed < 5_000_000_000L) return
        val fps = statsFrames * 1_000_000_000.0 / elapsed
        val kbps = statsBytes * 8 * 1_000_000 / elapsed
        if (main) CarState.video.value = CarState.video.value.copy(sentFps = fps, kbps = kbps)
        EventLog.log("$label: %.1f fps, %d kbps".format(Locale.ROOT, fps, kbps))
        statsFrames = 0
        statsBytes = 0
        statsStart = System.nanoTime()
    }

    override fun close() {
        closed = true
        scope.cancel()
        watchdog?.interrupt()
        synchronized(this) {
            if (active === this) active = null
            encoder?.stop()
            encoder = null
        }
        screen.stop()
    }

    companion object {
        /** Debug: the car's video configuration to use from the next session on, null for the car's first choice. */
        @Volatile
        var forcedConfig: Int? = null

        /** Debug: the shape of the car's pixels (width over height) from the next picture on, null for the car's own. */
        @Volatile
        var forcedPixelAspect: Float? = null

        /** The video channel streaming to the car now, if any (used by debug tools). */
        @Volatile
        var active: VideoChannel? = null
            private set

        private const val WINDOW_TIMEOUT_MS = 500L
        private const val WATCHDOG_PERIOD_MS = 1000L
        private const val STALL_MS = 3000L
        /** After a redraw a live pipeline answers within a frame or two. */
        private const val REDRAW_WAIT_MS = 1500L
        private const val MAX_RESTARTS = 3
        /** Without a session to end (a cable), how long after giving up the screen is rebuilt again. */
        private const val RETRY_AFTER_GIVING_UP_MS = 30_000L

        /** How long the car may take to give the screen by itself before it is asked. */
        private const val FOCUS_WAIT_MS = 1500L
    }
}

/** Which of the car's screens a video channel feeds. */
enum class VideoRole { MAIN, CLUSTER }

fun VideoConfiguration.size(): Pair<Int, Int> = when (codecResolution) {
    VideoCodecResolutionType.VIDEO_1280x720 -> 1280 to 720
    VideoCodecResolutionType.VIDEO_1920x1080 -> 1920 to 1080
    VideoCodecResolutionType.VIDEO_2560x1440 -> 2560 to 1440
    VideoCodecResolutionType.VIDEO_3840x2160 -> 3840 to 2160
    VideoCodecResolutionType.VIDEO_720x1280 -> 720 to 1280
    VideoCodecResolutionType.VIDEO_1080x1920 -> 1080 to 1920
    VideoCodecResolutionType.VIDEO_1440x2560 -> 1440 to 2560
    VideoCodecResolutionType.VIDEO_2160x3840 -> 2160 to 3840
    else -> 800 to 480
}

/**
 * The part of the frame the head unit shows: per-side margins (newer units) or centered width/height margins; with
 * the shape of its pixels.
 */
fun VideoConfiguration.viewport(): Viewport = visiblePart().copy(pixelAspect = pixelAspect())

private fun VideoConfiguration.visiblePart(): Viewport {
    val (w, h) = size()
    val ui = if (hasUiConfig()) uiConfig else null
    val area = if (ui != null && ui.hasMargins()) {
        val m = ui.margins
        Viewport(w, h, m.left, m.top, w - m.left - m.right, h - m.top - m.bottom)
    } else {
        Viewport(w, h, widthMargin / 2, heightMargin / 2, w - widthMargin, h - heightMargin)
    }
    if (area.width <= 0 || area.height <= 0 || area.left < 0 || area.top < 0) return Viewport.full(w, h)
    val insets = ui?.takeIf { it.hasContentInsets() }?.contentInsets
        ?: ui?.takeIf { it.hasStableContentInsets() }?.stableContentInsets
    return if (insets == null) area else area.copy(insets = Edges(insets.left, insets.top, insets.right, insets.bottom))
}

fun VideoConfiguration.fps(): Int = if (frameRate == VideoFrameRateType.VIDEO_FPS_60) 60 else 30

/** This configuration as the video choice sees it ([VideoPlanner]), [index] being its place in the car's list. */
fun VideoConfiguration.offer(index: Int): VideoOffer {
    val (w, h) = size()
    val visible = viewport()
    return VideoOffer(index, w, h, fps(), visible.width, visible.height)
}

/**
 * Width over height of one of the car's pixels as its screen shows them, 1 for square ones: some head units
 * show a frame on a screen of another shape, so every pixel comes out wider (or narrower). A debug value wins.
 */
fun VideoConfiguration.pixelAspect(): Float {
    VideoChannel.forcedPixelAspect?.let { return it }
    if (!hasPixelAspectRatioE4() || pixelAspectRatioE4 == 0) return 1f
    val aspect = pixelAspectRatioE4 / 10_000f
    // Anything far off is a wrong value rather than a screen: ignored
    return if (aspect in 0.5f..2f && abs(aspect - 1f) >= 0.02f) aspect else 1f
}

fun VideoConfiguration.describe(): String {
    val (w, h) = size()
    val fps = fps()
    val ui = if (hasUiConfig()) ", ui margins ${uiConfig.margins.describe()} insets ${uiConfig.contentInsets.describe()}" else ""
    val pixels = if (hasPixelAspectRatioE4()) ", pixel aspect ${pixelAspectRatioE4 / 10_000f}" else ""
    return "${w}x$h $fps fps, density $density, margins ${widthMargin}x$heightMargin$ui$pixels"
}

private fun aap_protobuf.service.media.shared.message.InsetsOuterClass.Insets.describe() = "$left/$top/$right/$bottom"
