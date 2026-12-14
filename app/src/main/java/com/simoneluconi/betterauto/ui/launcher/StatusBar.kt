package com.simoneluconi.betterauto.ui.launcher

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.ui.platform.LocalContext
import com.simoneluconi.betterauto.settings.ClockStyle
import com.simoneluconi.betterauto.voice.VoiceAssistant
import com.simoneluconi.betterauto.voice.VoiceState
import com.simoneluconi.betterauto.settings.DateStyle
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.phone.Calls
import com.simoneluconi.betterauto.ui.vehicle.VehicleScreenState
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.notifications.rememberVisibleNotifications
import com.simoneluconi.betterauto.ui.phone.CallPill
import com.simoneluconi.betterauto.ui.apps.PhoneAppChip
import com.simoneluconi.betterauto.ui.smarthome.ArrivalStatusButton
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.phone.rememberPhoneStatus
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.car.VehicleSnapshot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.remember
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.WidgetType
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.widgets.HomeEdit
import com.simoneluconi.betterauto.ui.widgets.NowPlayingChip
import com.simoneluconi.betterauto.ui.widgets.currentHome

@Composable
fun StatusBar(settings: LauncherSettings, showLayoutButton: Boolean) {
    val colors = LocalCarColors.current
    val phone = rememberPhoneStatus()
    val call by Calls.current.collectAsStateWithLifecycle()
    val callMinimized by Calls.minimized.collectAsStateWithLifecycle()
    val section by settings.section.collectAsStateWithLifecycle()
    val clockStyle by settings.clockStyle.collectAsStateWithLifecycle()
    val dateStyle by settings.dateStyle.collectAsStateWithLifecycle()
    val showEngine by settings.showEngineLight.collectAsStateWithLifecycle()
    val showBell by settings.showBell.collectAsStateWithLifecycle()
    val showSignal by settings.showSignal.collectAsStateWithLifecycle()
    val showBattery by settings.showBattery.collectAsStateWithLifecycle()

    val voiceEnabled by settings.voiceEnabled.collectAsStateWithLifecycle()
    val showMic by settings.showMicButton.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // A clock widget on the home screen already says the time and date: not twice on the same screen
    val home = currentHome(settings)
    val hideTime = section == Section.HOME && home.mains.any { it.type == WidgetType.CLOCK }

    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!hideTime) {
            clockText(context, phone.at, clockStyle, LocalFormatLocale.current)?.let { CarLabel(it, 32.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true) }
            dateText(phone.at, dateStyle, LocalFormatLocale.current)?.let { CarLabel(it, 20.sp, colors.text2, modifier = Modifier.padding(start = 4.dp, top = 6.dp)) }
        }
        Spacer(Modifier.weight(1f))

        // The row hangs from the right edge: what comes and goes (a call, the engine light, the layout button on
        // the home screen) sits on the left, so the buttons that are always there never move under the finger
        // While a phone app is open, wherever the driver is: back to it, or its X to close it
        // The song playing, wherever the music isn't on screen: what it is, play/pause, the way to the player
        NowPlayingChip(settings, section)
        PhoneAppChip(settings, section)
        call?.takeIf { callMinimized }?.let { CallPill(it) }
        if (showEngine) EngineLight(settings)
        ArrivalStatusButton()
        if (showLayoutButton) {
            val layoutDescription = stringResource(R.string.change_layout)
            Box(
                Modifier
                    // The widgets are arranged freely: a tap or a hold opens the home's edit mode
                    .carClickable(CircleShape, layoutDescription, onLongClick = { HomeEdit.start(settings) }) { HomeEdit.start(settings) }
                    .background(colors.surface, CircleShape)
                    .size(52.dp),
                contentAlignment = Alignment.Center,
            ) {
                CarIcon(CarIcons.Layout, colors.text, Modifier.size(24.dp))
            }
        }
        if (voiceEnabled && showMic) MicButton()
        // Stays on the notifications screen too, lit like the app bar's current section: tapped again, it goes back
        if (showBell) NotificationsButton(settings, open = section == Section.NOTIFICATIONS)
        Spacer(Modifier.width(6.dp))
        // A steady width, so Wi-Fi coming and going or the battery reaching 100% does not push the buttons
        if (showSignal || showBattery) {
            Row(
                Modifier.widthIn(min = STATUS_MIN_WIDTH),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showSignal) {
                    // Like a phone: Wi-Fi when on it, otherwise the mobile network (5G, 4G+, H+, E...), small and
                    // level with the top of the bars (higher with a second SIM, whose squares lift them)
                    val network = if (phone.onWifi) stringResource(R.string.wifi) else phone.network
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        network?.let {
                            val lift = if (phone.secondSignalLevel != null) SECOND_SIM_HEIGHT else 0f
                            Box(Modifier.height(BARS_HEIGHT.dp)) {
                                CarLabel(it, 15.sp, colors.text, Modifier.offset(y = (-LABEL_TOP_INSET - lift).dp), weight = FontWeight.Bold)
                            }
                        }
                        phone.signalLevel?.let { SignalBars(it, phone.secondSignalLevel) }
                    }
                }
                if (showBattery) phone.batteryPercent?.let { Battery(it, phone.charging) }
            }
        }
    }
}

/** Room for Wi-Fi, the signal bars and a three-digit battery. */
private val STATUS_MIN_WIDTH = 176.dp

private fun clockText(context: Context, at: LocalDateTime, style: ClockStyle, formats: Locale): String? = when (style) {
    ClockStyle.HIDDEN -> null
    ClockStyle.H24 -> at.format(Clock24)
    ClockStyle.H12 -> at.format(Clock12)
    ClockStyle.AUTO -> at.format(if (AppLocales.is24Hours(context, formats)) Clock24 else Clock12)
}

private fun dateText(at: LocalDateTime, style: DateStyle, locale: Locale): String? {
    if (style == DateStyle.HIDDEN) return null
    val format = DateFormats.getOrPut(style to locale) {
        val pattern = when (style) {
            DateStyle.SHORT -> "EEE d MMM"
            DateStyle.LONG -> "EEEE d MMMM"
            // Day and month in the order and with the separator of the phone's language
            else -> DateFormat.getBestDateTimePattern(locale, "dM")
        }
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    return at.format(format)
}

/** Built once per style and language, not on every recomposition of the status bar (main thread only). */
private val DateFormats = HashMap<Pair<DateStyle, Locale>, DateTimeFormatter>()

private val Clock24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val Clock12: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm")

private val LowBattery = Color(0xFFE5484D)

/**
 * The engine warning light, only while the car reports fault codes: the cluster lights its own, this
 * one opens the codes with their meaning.
 */
@Composable
private fun EngineLight(settings: LauncherSettings) {
    // Only the number of codes: the snapshot itself changes with every sensor reading
    val count by remember { VehicleData.snapshot.map(::faultCount).distinctUntilChanged() }
        .collectAsStateWithLifecycle(faultCount(VehicleData.snapshot.value))
    if (count == 0) return
    Box(
        Modifier
            .carClickable(CircleShape, stringResource(R.string.vehicle_faults_open, count)) {
                VehicleScreenState.showDiagnostics.value = true
                settings.setSection(Section.VEHICLE)
            }
            .background(WarningAmber.copy(alpha = 0.22f), CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(CarIcons.Engine, WarningAmber, Modifier.size(28.dp))
    }
}

/** Starts voice commands, and becomes a stop button while one runs; the steering wheel's voice button does the same. */
@Composable
private fun MicButton() {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val voice by VoiceAssistant.state.collectAsStateWithLifecycle()
    val active = voice is VoiceState.Listening || voice is VoiceState.Choosing || voice is VoiceState.Calling || voice is VoiceState.Searching
    Box(
        Modifier
            .carClickable(CircleShape, stringResource(if (active) R.string.voice_stop else R.string.voice_start)) { VoiceAssistant.toggle(context) }
            .background(if (active) colors.album else colors.surface, CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(if (active) CarIcons.Close else CarIcons.Mic, if (active) colors.onAlbum else colors.text, Modifier.size(24.dp))
    }
}

/** Bell with the number of notifications; opens the notifications section, and closes it when [open]. */
@Composable
private fun NotificationsButton(settings: LauncherSettings, open: Boolean) {
    val colors = LocalCarColors.current
    val count = rememberVisibleNotifications(settings).size
    val quiet by settings.quietMode.collectAsStateWithLifecycle()
    val label = if (open) stringResource(R.string.notif_close) else stringResource(R.string.notif_badge, count)
    Box(
        Modifier
            .carClickable(CircleShape, label) { if (open) settings.closeNotifications() else settings.setSection(Section.NOTIFICATIONS) }
            .background(if (open) colors.focus.copy(alpha = 0.2f) else colors.surface, CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(if (quiet) CarIcons.BellOff else CarIcons.Bell, colors.text, Modifier.size(24.dp))
        if (count > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .background(colors.focus, CircleShape)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                CarLabel(if (count > 9) "9+" else count.toString(), 13.sp, colors.bg, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SignalBars(level: Int, secondLevel: Int?, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    // Same size with one or two SIMs, so nothing around it moves: with a second SIM the bars are drawn
    // higher, past the top, and its squares take their place at the bottom
    Canvas(modifier.size(BARS_HEIGHT.dp)) {
        val barsBottom = if (secondLevel == null) size.height else size.height - SECOND_SIM_HEIGHT.dp.toPx()
        val bar = size.width / 7f
        for (i in 0 until 4) {
            val h = size.height * (0.3f + 0.7f * (i + 1) / 4f)
            drawRoundRect(
                color = if (i < level) colors.text else colors.text.copy(alpha = 0.3f),
                topLeft = Offset(i * bar * 1.9f, barsBottom - h),
                size = Size(bar, h),
                cornerRadius = CornerRadius(bar / 3),
            )
        }
        // The second SIM: one square under each bar, all the same height, lit like the bars
        if (secondLevel != null) {
            for (i in 0 until 4) {
                drawRoundRect(
                    color = if (i < secondLevel) colors.text else colors.text.copy(alpha = 0.3f),
                    topLeft = Offset(i * bar * 1.9f, size.height - bar),
                    size = Size(bar, bar),
                    cornerRadius = CornerRadius(bar / 3),
                )
            }
        }
    }
}

/** The bars' square, and how far they move up for a second SIM's squares (a gap and the squares), in dp. */
private const val BARS_HEIGHT = 26f
private const val SECOND_SIM_HEIGHT = 6f
/** Room the font leaves above capital letters at the network label's size: its tops then meet the bars'. */
private const val LABEL_TOP_INSET = 7f

@Composable
private fun Battery(percent: Int, charging: Boolean) {
    val colors = LocalCarColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(width = 30.dp, height = 16.dp)) {
            val stroke = 2.dp.toPx()
            val tip = 3.dp.toPx()
            val body = Size(size.width - tip - stroke, size.height - stroke)
            drawRoundRect(colors.text, Offset(stroke / 2, stroke / 2), body, CornerRadius(4.dp.toPx()), style = Stroke(stroke))
            drawRoundRect(
                color = colors.text,
                topLeft = Offset(size.width - tip, size.height * 0.3f),
                size = Size(tip, size.height * 0.4f),
                cornerRadius = CornerRadius(tip / 2),
            )
            val inset = stroke * 2
            drawRoundRect(
                color = if (percent <= 15 && !charging) LowBattery else colors.text,
                topLeft = Offset(inset, inset),
                size = Size((body.width - inset * 1.5f) * percent / 100f, size.height - inset * 2),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            // Charging: a bolt inside, as on the phone (the width stays the same). Outlined in the background color,
            // so it shows over the fill and over the empty part alike
            if (charging) {
                val left = stroke / 2
                val top = stroke / 2
                fun at(x: Float, y: Float) = Offset(left + body.width * x, top + body.height * y)
                val bolt = Path().apply {
                    BoltShape.forEachIndexed { i, (x, y) -> at(x, y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
                    close()
                }
                drawPath(bolt, colors.bg, style = Stroke(stroke * 1.5f, join = StrokeJoin.Round))
                drawPath(bolt, colors.text)
            }
        }
        CarLabel("$percent%", 19.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true)
    }
}

/** The charging bolt's corners, as fractions of the battery's body. */
private val BoltShape = listOf(
    0.58f to -0.05f, 0.28f to 0.58f, 0.48f to 0.58f, 0.40f to 1.05f, 0.72f to 0.40f, 0.52f to 0.40f,
)

private fun faultCount(snapshot: VehicleSnapshot): Int = snapshot.diagnostics?.value?.size ?: 0
