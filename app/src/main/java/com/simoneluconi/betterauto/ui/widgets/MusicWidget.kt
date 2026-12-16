package com.simoneluconi.betterauto.ui.widgets

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.KeyScrub
import com.simoneluconi.betterauto.media.MediaApps
import com.simoneluconi.betterauto.media.PlayerButtons
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.media.Track
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.glowBehind
import com.simoneluconi.betterauto.ui.formatTime
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.delay

/**
 * Knob nudges in the player: from the transport (previous, play, next) toward the secondary controls
 * (favorite, shuffle, repeat...) and back to play/pause, whichever side the secondary row is on.
 */
private class PlayerLinks {
    val play = FocusRequester()
    val secondary = FocusRequester()
    var secondaryAbove by mutableStateOf(true)
}

private val LocalPlayerLinks = staticCompositionLocalOf<PlayerLinks?> { null }

/** On the transport buttons. */
private fun Modifier.transportLinks(): Modifier = composed {
    val links = LocalPlayerLinks.current ?: return@composed Modifier
    focusProperties {
        if (links.secondaryAbove) up = links.secondary else down = links.secondary
    }
}

/** On every secondary control. */
private fun Modifier.secondaryLinks(): Modifier = composed {
    val links = LocalPlayerLinks.current ?: return@composed Modifier
    focusProperties {
        if (links.secondaryAbove) down = links.play else up = links.play
    }
}

/** Below this width/height ratio the player stacks its parts instead of putting the text beside the cover. */
private const val NARROW_RATIO = 1.45f

/** Progress bar refresh: as often as the knob moves a pixel, within these bounds. */
private const val MIN_PROGRESS_STEP_MS = 50L
private const val MAX_PROGRESS_STEP_MS = 500L
/**
 * The knob's halo: one breath in and out, and how often it is drawn while playing (about 6 times a second:
 * every drawing is a video frame over the car's link, and at 12 the whole drive streamed 12 fps for it).
 */
private const val PULSE_PERIOD_MS = 1600L
private const val PULSE_STEP_MS = 160L
/** The played part's halo: layers of the bar's shape, each [GLOW_ALPHA] on the others, so it fades outward. */
private const val GLOW_LAYERS = 7
private const val GLOW_ALPHA = 0.04f
/** Least contrast ratio of the progress fill against its card and its rail, for the bar to read at a glance. */
private const val MIN_FILL_CONTRAST = 2.2f

/** How long a seek is shown before the player reports it, and how close its report must be to count. */
private const val SEEK_HOLD_MS = 1500L
private const val SEEK_MATCH_MS = 1500L

/** A card at least this wide shows the player's own buttons too, not only in the music section. */
private val EXTRAS_MIN_WIDTH = 560.dp

/** Below this width/height ratio (portrait screens) the cover gets the whole width on top. */
private const val TALL_RATIO = 0.9f

/**
 * Now playing card. Wide: big cover on the left, everything else in a column beside it.
 * Narrow: cover and title on top, progress and transport below, secondary actions at the bottom.
 * Tall: a big cover on top and everything else below it, for portrait screens.
 */
@Composable
fun MusicWidget(modifier: Modifier = Modifier, extended: Boolean = false, onShowPanel: (() -> Unit)? = null) {
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    val hasAccess by NowPlaying.hasAccess.collectAsStateWithLifecycle()
    val colors = LocalCarColors.current
    val links = remember { PlayerLinks() }

    CompositionLocalProvider(LocalPlayerLinks provides links) {
    BoxWithConstraints(
        modifier
            .clip(RoundedCornerShape(32.dp))
            .background(if (track != null) colors.albumCard else colors.surface)
            .padding(28.dp)
    ) {
        val current = track
        val ratio = maxWidth / maxHeight
        // The player's own buttons (favorite...) wherever there is room for them, the home card too
        val withExtras = extended || maxWidth >= EXTRAS_MIN_WIDTH
        // Only the narrow layout has its secondary controls under the transport
        links.secondaryAbove = !(ratio >= TALL_RATIO && ratio < NARROW_RATIO)
        when {
            current == null -> EmptyPlayer(hasAccess)
            ratio < TALL_RATIO -> TallPlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
            ratio < NARROW_RATIO -> NarrowPlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
            else -> WidePlayer(current, maxWidth, maxHeight, withExtras, onShowPanel)
        }
    }
    }
}

/**
 * Cover on the left, the rest beside it. The progress and the buttons always fit: on a short card (a wide,
 * low dashboard screen) the title takes what is left, smaller, and the source row and "up next" go.
 */
@Composable
private fun WidePlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val short = height < SHORT_CARD_HEIGHT
    val gap = if (short) 24.dp else 40.dp
    // The column beside the cover keeps room for the buttons; the cover gives way, or goes when it would be a stamp
    val cover = minOf(height, width * 0.46f, width - gap - MIN_CONTROLS_WIDTH).takeIf { it >= MIN_COVER }
    val column = width - (cover?.plus(gap) ?: 0.dp)
    Row(
        Modifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        cover?.let { Cover(track, size = it, badge = short) }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (short) 10.dp else 18.dp, Alignment.CenterVertically)) {
            if (!short) SourceRow(track, extended, onShowPanel)
            BoxWithConstraints(Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterStart) {
                when {
                    maxHeight >= 150.dp -> TitleBlock(track, titleSize = 44.sp, maxLines = 2)
                    maxHeight >= 90.dp -> TitleBlock(track, titleSize = 28.sp, maxLines = 1, scale = 0.75f, album = false)
                    else -> CarLabel(
                        track.title.ifBlank { stringResource(R.string.music_unknown_title) }, 22.sp, LocalCarColors.current.text,
                        weight = FontWeight.ExtraBold, maxLines = 1,
                    )
                }
            }
            Progress(track)
            // Previous, play and next side by side within the column
            Transport(track, playSize = (height * 0.25f).coerceIn(if (short) 60.dp else 104.dp, 160.dp).coerceAtMost(column / 2.8f))
            if (!short) track.upNext?.let { UpNext(it) }
        }
    }
}

/** Lower than this, the wide card keeps only what matters: title, progress, buttons. */
private val SHORT_CARD_HEIGHT = 260.dp

/** What the column beside the cover needs for previous, play and next. */
private val MIN_CONTROLS_WIDTH = 240.dp

@Composable
private fun NarrowPlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Cover(track, size = minOf(height * 0.34f, width * 0.34f), badge = true)
            TitleBlock(track, titleSize = 40.sp, maxLines = 2, modifier = Modifier.weight(1f))
        }
        Progress(track)
        Transport(track, playSize = (height * 0.19f).coerceIn(96.dp, 124.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { track.upNext?.let { UpNext(it) } }
            Row(Modifier.focusRequester(LocalPlayerLinks.current?.secondary ?: remember { FocusRequester() }), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (extended) CustomActions(track)
                ShuffleRepeat(track)
                onShowPanel?.let { ShowPanelButton(it) }
            }
        }
    }
}

/**
 * Portrait screens, and narrow home cards (the big widget made wide beside it): the cover takes only what the
 * rest leaves, and goes where it would be a stamp; small cards get smaller text and no "up next".
 */
@Composable
private fun TallPlayer(track: Track, width: Dp, height: Dp, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val small = width < SMALL_CARD_WIDTH
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (small) 10.dp else 16.dp)) {
        SourceRow(track, extended, onShowPanel)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val size = minOf(maxWidth, maxHeight)
            if (size >= MIN_COVER) Cover(track, size = size, badge = false)
        }
        TitleBlock(track, titleSize = if (small) 28.sp else 42.sp, maxLines = 2, scale = if (small) 0.75f else 1f)
        Progress(track)
        Transport(track, playSize = (height * 0.13f).coerceIn(if (small) 76.dp else 104.dp, 150.dp))
        if (!small) track.upNext?.let { UpNext(it) }
    }
}

/** Narrower than this, the tall card shrinks its text. */
private val SMALL_CARD_WIDTH = 420.dp

/** A cover smaller than this says nothing: left out. */
private val MIN_COVER = 96.dp

@Composable
private fun EmptyPlayer(hasAccess: Boolean) {
    val colors = LocalCarColors.current
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(96.dp).background(colors.surface2, CircleShape), contentAlignment = Alignment.Center) {
            CarIcon(CarIcons.Music, colors.text2, Modifier.size(44.dp))
        }
        CarLabel(stringResource(R.string.music_nothing_playing), 34.sp, colors.text, weight = FontWeight.ExtraBold)
        CarLabel(
            stringResource(if (hasAccess) R.string.music_start_hint else R.string.music_access_hint),
            22.sp, colors.text2, maxLines = 2, textAlign = TextAlign.Center,
        )
        if (hasAccess) StartLastApp()
    }
}

/**
 * Play on the music app used last (the one picked in the bar, or that played before): with nothing playing the
 * card had nothing to press, by finger or knob. The app is started even when closed ([NowPlaying.open]).
 */
@Composable
private fun StartLastApp() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val recent by LauncherSettings.get(context).recentApps.collectAsStateWithLifecycle()
    val app = remember(recent.firstOrNull()) { recent.firstOrNull()?.let { MediaApps.info(context, it) } } ?: return
    val label = stringResource(R.string.music_play_app, app.label)
    Row(
        Modifier
            .carClickable(RoundedCornerShape(50), label) { NowPlaying.open(app.packageName) }
            .background(colors.focus, RoundedCornerShape(50))
            .padding(start = 10.dp, end = 26.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
        CarIcon(CarIcons.Play, colors.bg, Modifier.size(24.dp))
        CarLabel(label, 21.sp, colors.bg, weight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Cover(track: Track, size: Dp, badge: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(24.dp)
    Box(modifier.size(size)) {
        val art = track.art
        if (art != null) {
            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape))
        } else {
            Box(Modifier.fillMaxSize().clip(shape).background(colors.surface2), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Music, colors.text2, Modifier.size(size * 0.36f))
            }
        }
        val icon = track.appIcon
        if (badge && icon != null) {
            Image(
                icon,
                contentDescription = stringResource(R.string.music_playing_from, track.appLabel),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .border(3.dp, colors.bg, CircleShape),
            )
        }
    }
}

@Composable
private fun SourceRow(track: Track, extended: Boolean, onShowPanel: (() -> Unit)?) {
    val colors = LocalCarColors.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    // The player's own buttons only where the app's chip keeps a readable width: with all of Spotify's in a row
    // its name had shrunk to nothing
    val ours = 2 + (if (onShowPanel != null) 1 else 0)
    val room = ((maxWidth - SOURCE_MIN_WIDTH) / BUTTON_SLOT).toInt() - ours
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // The app's chip gives way to the buttons on a narrow card: its name shortens instead
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(
                Modifier
                    .background(colors.text.copy(alpha = 0.08f), RoundedCornerShape(50))
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                track.appIcon?.let { Image(it, contentDescription = null, modifier = Modifier.size(28.dp).clip(CircleShape)) }
                CarLabel(track.appLabel, 18.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
            }
        }
        Row(Modifier.focusRequester(LocalPlayerLinks.current?.secondary ?: remember { FocusRequester() }), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (extended) CustomActions(track, max = room)
            ShuffleRepeat(track)
            onShowPanel?.let { ShowPanelButton(it) }
        }
    }
    }
}

/** What the app's chip keeps on the source row before any of the player's own buttons. */
private val SOURCE_MIN_WIDTH = 180.dp

/** A round button and its gap. */
private val BUTTON_SLOT = 60.dp

/** The player's own buttons shown at most: a few apps offer a long row of them. */
private const val MAX_PLAYER_BUTTONS = 2

/** Next track in the queue: an icon instead of a label, to leave room for title and artist. */
@Composable
private fun UpNext(text: String, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CarIcon(CarIcons.UpNext, colors.text2, Modifier.size(24.dp))
        CarLabel(text, 19.sp, colors.text2)
    }
}

/** Brings back the library panel next to a full-screen player. */
@Composable
private fun ShowPanelButton(onClick: () -> Unit) {
    ToggleButton(CarIcons.List, stringResource(R.string.music_show_panel), active = false, onClick = onClick)
}

/** The player's own buttons that matter most ([PlayerButtons]: liking the song first), [max] at most. */
@Composable
private fun CustomActions(track: Track, max: Int = MAX_PLAYER_BUTTONS) {
    val colors = LocalCarColors.current
    val shown = PlayerButtons.pick(track.customActions, max.coerceAtMost(MAX_PLAYER_BUTTONS))
    for (action in shown) {
        Box(
            Modifier
                .secondaryLinks()
                .carClickable(CircleShape, action.name) { NowPlaying.sendCustomAction(action.action) }
                .background(colors.text.copy(alpha = 0.08f), CircleShape)
                .size(52.dp),
            contentAlignment = Alignment.Center,
        ) {
            val icon = action.icon
            if (icon != null) {
                Image(icon, contentDescription = null, colorFilter = ColorFilter.tint(colors.text2), modifier = Modifier.size(24.dp))
            } else {
                CarLabel(action.name.take(1), 20.sp, colors.text2, weight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ShuffleRepeat(track: Track) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleButton(
            CarIcons.Shuffle,
            stringResource(if (track.shuffle) R.string.music_shuffle_on else R.string.music_shuffle_off),
            track.shuffle,
        ) { NowPlaying.toggleShuffle() }
        ToggleButton(
            CarIcons.Repeat,
            stringResource(if (track.repeat) R.string.music_repeat_on else R.string.music_repeat_off),
            track.repeat,
        ) { NowPlaying.toggleRepeat() }
    }
}

@Composable
private fun ToggleButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier
            .secondaryLinks()
            .carClickable(CircleShape, label, onClick = onClick)
            .background(if (active) colors.album.copy(alpha = 0.3f) else colors.text.copy(alpha = 0.08f), CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(icon, if (active) colors.text else colors.text2, Modifier.size(24.dp))
    }
}

@Composable
private fun TitleBlock(track: Track, titleSize: TextUnit, maxLines: Int, modifier: Modifier = Modifier, scale: Float = 1f, album: Boolean = true) {
    val colors = LocalCarColors.current
    Column(modifier) {
        CarLabel(
            track.title.ifBlank { stringResource(R.string.music_unknown_title) }, titleSize, colors.text,
            weight = FontWeight.ExtraBold, maxLines = maxLines, lineHeight = 1.24.em,
        )
        if (track.artist.isNotBlank()) {
            Spacer(Modifier.height(16.dp * scale))
            InfoLine(CarIcons.Artist, track.artist, 26.sp * scale)
        }
        if (album && track.album.isNotBlank()) {
            Spacer(Modifier.height(8.dp * scale))
            InfoLine(CarIcons.Album, track.album, 23.sp * scale)
        }
    }
}

@Composable
private fun InfoLine(icon: ImageVector, text: String, size: TextUnit) {
    val colors = LocalCarColors.current
    val iconSize = with(LocalDensity.current) { size.toDp() } * 0.95f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CarIcon(icon, colors.text2, Modifier.size(iconSize))
        CarLabel(text, size, colors.text2, lineHeight = 1.3.em)
    }
}

@Composable
private fun Progress(track: Track) {
    val colors = LocalCarColors.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var barWidthPx by remember { mutableIntStateOf(0) }
    // Where the finger is while dragging the knob, as a fraction of the track
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    // A seek the player has not reported back yet (target, when): shown so the knob does not jump back first
    var pendingSeek by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(track.playing, track.positionUpdatedAt, track.durationMs, barWidthPx) {
        now = SystemClock.elapsedRealtime()
        // About a pixel per step: smooth, without redrawing (and re-encoding for the car) every frame
        val pixelStep = if (barWidthPx > 0 && track.durationMs > 0) (track.durationMs / barWidthPx).coerceIn(MIN_PROGRESS_STEP_MS, MAX_PROGRESS_STEP_MS) else MAX_PROGRESS_STEP_MS
        // The knob's halo breathes on the same ticks: a few a second are enough for a slow, soft pulse
        val step = minOf(pixelStep, PULSE_STEP_MS)
        while (track.playing) {
            delay(step)
            now = SystemClock.elapsedRealtime()
        }
    }
    LaunchedEffect(pendingSeek) {
        if (pendingSeek == null) return@LaunchedEffect
        delay(SEEK_HOLD_MS)
        pendingSeek = null
    }
    // Read where it is drawn, not here: a tick of the clock only redraws the bar, the time under it changes once a second
    fun position(): Long {
        val reported = track.positionAt(now)
        val pending = pendingSeek?.let { (target, at) -> target + if (track.playing) (now - at).coerceAtLeast(0) else 0 }
            ?.takeIf { kotlin.math.abs(it - reported) > SEEK_MATCH_MS }
        return dragFraction?.let { (it * track.durationMs).toLong() } ?: pending ?: reported
    }
    val shownSeconds by remember(track) { derivedStateOf { position() / 1000 } }

    // Touchscreens: a tap along the bar (or on the times under it) seeks there, dragging the knob seeks on release
    val seek = if (track.canSeek && track.durationMs > 0) {
        fun commit(f: Float) {
            val target = (f * track.durationMs).toLong()
            pendingSeek = target to SystemClock.elapsedRealtime()
            NowPlaying.seekTo(target)
        }
        Modifier
            .pointerInput(track.durationMs) {
                detectTapGestures { offset -> commit((offset.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(track.durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { dragFraction = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        dragFraction?.let(::commit)
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, _ ->
                    change.consume()
                    dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    } else {
        Modifier
    }
    val rail = colors.text.copy(alpha = 0.16f)
    // A cover's color close to the card or to the rail (a grey cover by day, a dark one at night) would
    // vanish: lifted toward the text until it stands out from both
    val railOnCard = rail.compositeOver(colors.albumCard)
    val fill = (0..10).asSequence()
        .map { androidx.compose.ui.graphics.lerp(colors.album, colors.text, it / 10f) }
        .firstOrNull { contrast(it, colors.albumCard) >= MIN_FILL_CONTRAST && contrast(it, railOnCard) >= MIN_FILL_CONTRAST }
        ?: colors.text
    Column(seek.onSizeChanged { barWidthPx = it.width }) {
        Box(
            Modifier.fillMaxWidth().height(30.dp).drawWithCache {
                val barHeight = 10.dp.toPx()
                val top = (size.height - barHeight) / 2
                val radius = CornerRadius(barHeight / 2)
                val middle = size.height / 2
                val glowStep = 1.5.dp.toPx()
                onDrawBehind {
                    drawRoundRect(rail, Offset(0f, top), Size(size.width, barHeight), radius)
                    if (track.durationMs <= 0) return@onDrawBehind
                    val x = size.width * (position().toFloat() / track.durationMs).coerceIn(0f, 1f)
                    if (x > 1f) {
                        // A halo all around the played part, its start included (a band under it looked cut off
                        // there): the bar's own shape, a few times wider and fainter each time
                        for (i in 1..GLOW_LAYERS) {
                            val e = glowStep * i
                            drawRoundRect(
                                fill.copy(alpha = GLOW_ALPHA), Offset(-e, top - e), Size(x + 2 * e, barHeight + 2 * e),
                                CornerRadius(barHeight / 2 + e),
                            )
                        }
                        // Played part fading in from the start, full where the song is now
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(fill.copy(alpha = 0.55f), fill), startX = 0f, endX = x),
                            Offset(0f, top), Size(x, barHeight), radius,
                        )
                    }
                    // Knob on the playback position, in a light ring of its color that breathes while the song
                    // plays (on the clock's ticks, no frames of its own); bigger while dragged
                    val knob = (if (dragFraction != null) 28.dp else 22.dp).toPx()
                    val breath = if (track.playing && dragFraction == null) {
                        0.5f - 0.5f * kotlin.math.cos(2f * Math.PI.toFloat() * (now % PULSE_PERIOD_MS) / PULSE_PERIOD_MS)
                    } else {
                        0f
                    }
                    drawCircle(fill.copy(alpha = 0.24f - 0.12f * breath), knob * (0.8f + 0.35f * breath), Offset(x, middle))
                    drawCircle(fill, knob / 2, Offset(x, middle))
                }
            }
        )
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            CarLabel(formatTime(shownSeconds * 1000), 19.sp, colors.text2, tabularNumbers = true)
            if (track.durationMs > 0) CarLabel(formatTime(track.durationMs), 19.sp, colors.text2, tabularNumbers = true)
        }
    }
}

/** Contrast ratio of two opaque colors, 1 (same) to 21 (black on white). */
private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** A turning arc: the player was asked to play and is still loading. Animated only while shown. */
@Composable
private fun LoadingSpinner(color: Color, modifier: Modifier) {
    val turn by rememberInfiniteTransition(label = "loading").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "loadingTurn",
    )
    androidx.compose.foundation.Canvas(modifier) {
        val stroke = size.minDimension * 0.12f
        drawArc(
            color, startAngle = turn - 90f, sweepAngle = 270f, useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

@Composable
private fun Transport(track: Track, playSize: Dp) {
    val colors = LocalCarColors.current
    val skipSize = playSize * 0.78f
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.transportLinks().carClickable(CircleShape, stringResource(R.string.music_previous)) { NowPlaying.previous() }.size(skipSize),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Previous, colors.text, Modifier.size(skipSize * 0.5f))
        }
        // While a held car key runs through the track the player pauses at each jump: show where it goes
        // instead of play and pause flickering
        val running by KeyScrub.running.collectAsStateWithLifecycle()
        // Circle while playing, rounded square while paused
        val corner by animateIntAsState(
            targetValue = if (track.playing || track.buffering || running != 0) 50 else 28,
            animationSpec = spring(dampingRatio = 0.5f, stiffness = 300f),
            label = "playCorner",
        )
        val playShape = RoundedCornerShape(corner)
        Box(
            Modifier
                .contentFocus()
                .focusRequester(LocalPlayerLinks.current?.play ?: remember { FocusRequester() })
                .transportLinks()
                .carClickable(playShape, stringResource(if (track.playing) R.string.music_pause else R.string.music_play)) {
                    NowPlaying.playPause()
                }
                .glowBehind(colors.album, spread = 1.15f, alpha = 0.38f)
                .background(colors.album, playShape)
                .size(playSize),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                running > 0 -> CarIcons.FastForward
                running < 0 -> CarIcons.FastRewind
                track.buffering -> null
                track.playing -> CarIcons.Pause
                else -> CarIcons.Play
            }
            Crossfade(icon, animationSpec = tween(180), label = "playIcon") {
                if (it == null) LoadingSpinner(colors.onAlbum, Modifier.size(playSize * 0.42f))
                else CarIcon(it, colors.onAlbum, Modifier.size(playSize * 0.4f))
            }
        }
        Box(
            Modifier.transportLinks().carClickable(CircleShape, stringResource(R.string.music_next)) { NowPlaying.next() }.size(skipSize),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Next, colors.text, Modifier.size(skipSize * 0.5f))
        }
    }
}
