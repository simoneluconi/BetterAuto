package com.simoneluconi.betterauto.ui.notifications

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.notifications.CarNotification
import com.simoneluconi.betterauto.notifications.CarNotifications
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.voice.Dictation
import kotlinx.coroutines.delay

/** The quick replies in the driver's order: their own list, or the defaults of the phone's language. */
@Composable
fun rememberQuickReplies(settings: LauncherSettings): List<String> {
    val custom by settings.quickReplies.collectAsStateWithLifecycle()
    val defaults = stringArrayResource(R.array.quick_replies_default)
    return custom ?: defaults.toList()
}

/** Where a quick reply is: picked and about to go (Cancel stops it), sent, or refused by the app. */
private sealed interface ReplyStep {
    data object Choose : ReplyStep
    data class Pending(val text: String) : ReplyStep
    data class Sent(val text: String) : ReplyStep
    data object Failed : ReplyStep
}

/**
 * Replies to an opened notification ([CarNotification.canReply]): a row of quick replies (and Dictate, unless turned
 * off or the phone can't recognize speech) under the messages. A quick reply waits [SEND_DELAY_MS] with Cancel, as a
 * sent message can't be taken back; a dictated one is shown and goes only with Send. Every step after the row is a
 * card of its own, the same shape for all: what happens on the left, the words in the middle, its buttons on the
 * right. Every step works with touch and with the knob: its main button takes the focus. Available while driving too.
 */
@Composable
fun ReplyBar(n: CarNotification, settings: LauncherSettings) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val replies = rememberQuickReplies(settings)
    val dictationOn by settings.replyDictation.collectAsStateWithLifecycle()
    val canDictate = dictationOn && remember { Dictation.available(context) }
    val dictation by Dictation.state.collectAsStateWithLifecycle()
    val mineDictation = dictation.takeIf { owner(it) == n.key }
    var step by remember(n.key) { mutableStateOf<ReplyStep>(ReplyStep.Choose) }

    fun send(text: String): ReplyStep = if (CarNotifications.reply(context, n, text)) ReplyStep.Sent(text) else ReplyStep.Failed

    // The time left of a pending reply, drawn as a ring that empties
    val countdown = remember(n.key) { Animatable(1f) }
    LaunchedEffect(step) {
        when (val s = step) {
            is ReplyStep.Pending -> {
                countdown.snapTo(1f)
                countdown.animateTo(0f, tween(SEND_DELAY_MS.toInt(), easing = LinearEasing))
                step = send(s.text)
            }
            is ReplyStep.Sent -> {
                delay(SENT_SHOW_MS)
                step = ReplyStep.Choose
            }
            ReplyStep.Failed -> {
                delay(FAILED_SHOW_MS)
                step = ReplyStep.Choose
            }
            ReplyStep.Choose -> Unit
        }
    }
    // A dictation of this notification ends with it (closed, read on the phone)
    DisposableEffect(n.key) { onDispose { if (owner(Dictation.state.value) == n.key) Dictation.cancel() } }

    // The main button of the step on show takes the knob, once it is drawn; not when the notification opens (Back has it)
    val lead = remember { FocusRequester() }
    val shown = mineDictation?.let { it::class.simpleName } ?: step::class.simpleName
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(shown) {
        if (!opened) {
            opened = true
            return@LaunchedEffect
        }
        withFrameNanos { }
        runCatching { lead.requestFocus() }
    }

    val pending = step as? ReplyStep.Pending
    when {
        mineDictation is Dictation.State.Listening -> ReplyCard {
            Box(
                Modifier.size(LEAD).background(colors.focus.copy(alpha = 0.2f + 0.5f * mineDictation.level), CircleShape),
                contentAlignment = Alignment.Center,
            ) { CarIcon(CarIcons.Mic, colors.text, Modifier.size(26.dp)) }
            CardText(stringResource(R.string.reply_listening_to, n.title), mineDictation.text.ifBlank { "…" })
            ReplyChip(stringResource(R.string.reply_cancel), CarIcons.Close, primary = true, modifier = Modifier.focusRequester(lead)) { Dictation.cancel() }
        }
        mineDictation is Dictation.State.Heard -> Column(Modifier.replyCard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                LeadIcon(CarIcons.Mic, colors.surface, colors.text)
                CardText(stringResource(R.string.reply_heard_for, n.title), mineDictation.text, lines = 3)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReplyChip(stringResource(R.string.reply_send), CarIcons.Send, primary = true, modifier = Modifier.focusRequester(lead)) {
                    step = send(mineDictation.text)
                    Dictation.clear()
                }
                ReplyChip(stringResource(R.string.reply_dictate_again), CarIcons.Mic) { Dictation.start(context, n.key) }
                ReplyChip(stringResource(R.string.reply_cancel), CarIcons.Close) { Dictation.clear() }
            }
        }
        mineDictation is Dictation.State.Failed -> ReplyCard {
            LeadIcon(CarIcons.MicOff, colors.surface, colors.text2)
            CardText(stringResource(R.string.reply_dictation_title), stringResource(mineDictation.message))
            ReplyChip(stringResource(R.string.reply_dictate_again), CarIcons.Mic, primary = true, modifier = Modifier.focusRequester(lead)) {
                Dictation.start(context, n.key)
            }
            ReplyChip(stringResource(R.string.reply_cancel), CarIcons.Close) { Dictation.clear() }
        }
        pending != null -> ReplyCard {
            Box(Modifier.size(LEAD), contentAlignment = Alignment.Center) {
                val track = colors.line
                val ring = colors.focus
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(track, 0f, 360f, useCenter = false, style = stroke)
                    drawArc(ring, -90f, 360f * countdown.value, useCenter = false, style = stroke)
                }
                val left = (countdown.value * SEND_DELAY_MS / 1000f).toInt() + 1
                CarLabel(left.coerceAtMost((SEND_DELAY_MS / 1000).toInt()).toString(), 20.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true)
            }
            CardText(stringResource(R.string.reply_sending_to, n.title), pending.text)
            ReplyChip(stringResource(R.string.reply_cancel), CarIcons.Close, primary = true, modifier = Modifier.focusRequester(lead)) { step = ReplyStep.Choose }
        }
        step is ReplyStep.Sent -> ReplyCard {
            LeadIcon(CarIcons.Check, colors.focus, colors.bg)
            CardText(stringResource(R.string.reply_sent_to, n.title), (step as ReplyStep.Sent).text)
        }
        step == ReplyStep.Failed -> ReplyCard {
            LeadIcon(CarIcons.Close, WarningAmber.copy(alpha = 0.2f), WarningAmber)
            CardText(stringResource(R.string.reply_not_sent), stringResource(R.string.reply_failed, n.appLabel), secondColor = WarningAmber, lines = 2)
        }
        else -> Row(
            // Room on both sides for the focus ring and zoom, which the scrolling row would otherwise cut
            Modifier.fillMaxWidth().outsideBy(ROOM).horizontalScroll(rememberScrollState()).padding(horizontal = ROOM, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (canDictate) {
                ReplyChip(stringResource(R.string.reply_dictate), CarIcons.Mic, modifier = Modifier.focusRequester(lead)) {
                    Dictation.start(context, n.key)
                }
            }
            replies.forEachIndexed { i, text ->
                ReplyChip(text, null, modifier = if (i == 0 && !canDictate) Modifier.focusRequester(lead) else Modifier) {
                    Dictation.clear()
                    step = ReplyStep.Pending(text)
                }
            }
        }
    }
}

private fun owner(state: Dictation.State): String? = when (state) {
    is Dictation.State.Listening -> state.owner
    is Dictation.State.Heard -> state.owner
    is Dictation.State.Failed -> state.owner
    Dictation.State.Idle -> null
}

/** The card every step after the row is drawn in: the color of the messages, a thin edge in the focus color. */
@Composable
private fun Modifier.replyCard(): Modifier {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(24.dp)
    return fillMaxWidth()
        .heightIn(min = 80.dp)
        .background(colors.surface2, shape)
        .border(1.dp, colors.focus.copy(alpha = 0.35f), shape)
        .padding(horizontal = 18.dp, vertical = 12.dp)
}

@Composable
private fun ReplyCard(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.replyCard(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

/** What the card says: a label (to whom, what happens) over the reply itself, larger. */
@Composable
private fun RowScope.CardText(label: String, text: String, secondColor: Color? = null, lines: Int = 1) {
    val colors = LocalCarColors.current
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CarLabel(label, 17.sp, colors.text2, weight = FontWeight.Bold)
        CarLabel(text, 23.sp, secondColor ?: colors.text, weight = FontWeight.ExtraBold, maxLines = lines, lineHeight = 29.sp, shrinkToFit = lines == 1)
    }
}

@Composable
private fun LeadIcon(icon: ImageVector, background: Color, tint: Color) {
    Box(Modifier.size(LEAD).background(background, CircleShape), contentAlignment = Alignment.Center) {
        CarIcon(icon, tint, Modifier.size(26.dp))
    }
}

/** A reply's pill: tinted with the focus color, apart from the notification's own actions; [primary] filled. */
@Composable
private fun ReplyChip(label: String, icon: ImageVector?, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .carClickable(shape, label, onClick = onClick)
            .background(if (primary) colors.focus else colors.focus.copy(alpha = 0.16f), shape)
            .border(1.dp, colors.focus.copy(alpha = if (primary) 0f else 0.45f), shape)
            .height(52.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val tint = if (primary) colors.bg else colors.text
        if (icon != null) CarIcon(icon, tint, Modifier.size(22.dp))
        CarLabel(label, 20.sp, tint, weight = FontWeight.Bold)
    }
}

/** Lays this out [by] wider on both sides than its parent gives it, so what it clips leaves room past its edges. */
private fun Modifier.outsideBy(by: Dp): Modifier = layout { measurable, constraints ->
    val room = by.roundToPx()
    val wide = if (constraints.hasBoundedWidth) constraints.copy(minWidth = constraints.minWidth + 2 * room, maxWidth = constraints.maxWidth + 2 * room) else constraints
    val placeable = measurable.measure(wide)
    layout(placeable.width - 2 * room, placeable.height) { placeable.place(-room, 0) }
}

/** Room for the focus ring and the zoom of a focused chip (a few dp each side). */
private val ROOM = 10.dp

/** The circle on a card's left. */
private val LEAD = 52.dp

/** How long a quick reply waits, with Cancel, before it goes. */
private const val SEND_DELAY_MS = 3_000L
private const val SENT_SHOW_MS = 2_500L
private const val FAILED_SHOW_MS = 4_000L
