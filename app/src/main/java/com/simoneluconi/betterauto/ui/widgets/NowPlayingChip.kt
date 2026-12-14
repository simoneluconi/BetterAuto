package com.simoneluconi.betterauto.ui.widgets

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.NowPlaying
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.settings.WidgetType
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.delay

/**
 * The song playing, small in the status bar wherever the music isn't on screen (not in the Music section, not on a
 * home with the music widget): the cover, title and artist open the Music section, and a play/pause button wrapped
 * in a ring that fills with the song. It stays a minute after a pause, so the same button plays it again. The ring
 * moves once a second, the only thing it redraws.
 */
@Composable
fun NowPlayingChip(settings: LauncherSettings, section: Section) {
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    val current = track ?: return
    val home = currentHome(settings)
    val musicShown = section == Section.MUSIC || (section == Section.HOME && home.mains.any { it.type == WidgetType.MUSIC })
    // Kept a while after a pause: the driver who paused it here finds the button to play it again
    var lastPlayed by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(current.playing, current.positionUpdatedAt) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            if (current.playing) lastPlayed = now
            else if (now - lastPlayed >= KEEP_AFTER_PAUSE_MS) break
            delay(if (current.playing) TICK_MS else KEEP_AFTER_PAUSE_MS - (now - lastPlayed))
        }
    }
    val recent = current.playing || (lastPlayed != 0L && now - lastPlayed < KEEP_AFTER_PAUSE_MS)
    if (musicShown || !recent) return

    val colors = LocalCarColors.current
    val pill = RoundedCornerShape(50)
    // The cover's color, unless it would vanish on the chip (a dark cover at night, a pale one by day)
    val ring = if (contrastOf(colors.album, colors.surface) >= MIN_RING_CONTRAST) colors.album else colors.focus
    val title = current.title.ifBlank { stringResource(R.string.music_unknown_title) }
    Row(
        Modifier.background(colors.surface, pill).height(52.dp).padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .carClickable(pill, stringResource(R.string.now_playing_open, title)) { settings.setSection(Section.MUSIC) }
                .widthIn(max = 300.dp)
                .padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val art = current.art
            if (art != null) {
                Image(art, null, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.size(38.dp).background(colors.surface2, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    CarIcon(CarIcons.Music, colors.text2, Modifier.size(20.dp))
                }
            }
            Column {
                CarLabel(title, 17.sp, colors.text, weight = FontWeight.Bold)
                if (current.artist.isNotBlank()) CarLabel(current.artist, 14.sp, colors.text2)
            }
        }
        // Play/pause, its own edge a ring that fills as the song goes on: in the marks' color, so it shows on the
        // button whatever the cover's color (in the cover's color around it, it vanished against the button)
        val marks = if (ring == colors.album) colors.onAlbum else colors.surface
        Box(
            Modifier
                .carClickable(CircleShape, stringResource(if (current.playing) R.string.music_pause else R.string.music_play)) {
                    NowPlaying.playPause()
                }
                .size(44.dp)
                .background(ring, CircleShape)
                .drawBehind {
                    val stroke = 3.dp.toPx()
                    val inset = stroke / 2 + 2.dp.toPx()
                    val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawArc(marks.copy(alpha = 0.28f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                    val duration = current.durationMs
                    if (duration > 0) {
                        val done = (current.positionAt(now).toFloat() / duration).coerceIn(0f, 1f)
                        drawArc(marks, -90f, 360f * done, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(if (current.playing) CarIcons.Pause else CarIcons.Play, marks, Modifier.size(16.dp))
        }
    }
}

/** Contrast ratio of two opaque colors, 1 (same) to 21 (black on white). */
private fun contrastOf(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

private const val KEEP_AFTER_PAUSE_MS = 60_000L
/** The ring is 44 dp round: a second moves it by about a pixel in a song of a few minutes. */
private const val TICK_MS = 1_000L
private const val MIN_RING_CONTRAST = 1.8f
