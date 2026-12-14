package com.simoneluconi.betterauto.ui.widgets

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.simoneluconi.betterauto.ui.theme.SkyKeys
import com.simoneluconi.betterauto.ui.theme.SkyMoon
import com.simoneluconi.betterauto.ui.theme.SkyStar
import com.simoneluconi.betterauto.ui.theme.SkySun
import kotlin.math.PI
import kotlin.math.sin

/** Where the stars sit at night, as fractions of the card. */
private val Stars = listOf(
    0.08f to 0.10f, 0.19f to 0.22f, 0.31f to 0.08f, 0.44f to 0.18f, 0.57f to 0.07f,
    0.68f to 0.21f, 0.79f to 0.11f, 0.90f to 0.20f, 0.95f to 0.06f, 0.37f to 0.27f,
)

/**
 * The sky for [hour] (0 to 24, minutes as a fraction) behind the clock card: a gradient from dawn to noon to sunset
 * to night, the sun or the moon on its arc across the top, stars at night. It changes with the minute the clock
 * shows, never on a timer of its own: the screen is encoded as video for the car. Its gradients are built once per
 * size and minute, not at every frame the card's contents draw.
 */
fun Modifier.skyBackdrop(hour: Float, tint: Color): Modifier = drawWithCache {
    val next = SkyKeys.indexOfFirst { it.hour >= hour }.coerceAtLeast(1)
    val a = SkyKeys[next - 1]
    val b = SkyKeys[next]
    val f = ((hour - a.hour) / (b.hour - a.hour)).coerceIn(0f, 1f)
    // Half the theme's own color and light: the hour still shows, but the card stays in tune with the rest
    val top = lerp(lerp(a.top, b.top, f), tint, 0.5f).copy(alpha = 0.28f)
    val bottom = lerp(lerp(a.bottom, b.bottom, f), tint, 0.5f).copy(alpha = 0.14f)
    val sky = Brush.verticalGradient(listOf(top, bottom))
    val day = hour in 6f..18f
    // How far along its arc the sun (6 to 18) or the moon (18 to 6) is
    val t = if (day) (hour - 6f) / 12f else (if (hour >= 18f) hour - 18f else hour + 6f) / 12f
    val body = Offset(size.width * (0.12f + 0.76f * t), size.height * (0.28f - 0.18f * sin(PI.toFloat() * t)))
    val r = size.height * 0.06f
    val color = if (day) SkySun else SkyMoon
    val halo = Brush.radialGradient(listOf(color.copy(alpha = 0.4f), Color.Transparent), center = body, radius = r * 4f)
    val star = SkyStar.copy(alpha = 0.45f)
    val starRadius = 1.6.dp.toPx()
    onDrawBehind {
        drawRect(sky)
        if (!day) for ((x, y) in Stars) drawCircle(star, radius = starRadius, center = Offset(size.width * x, size.height * y))
        drawCircle(brush = halo, radius = r * 4f, center = body)
        drawCircle(color.copy(alpha = 0.9f), radius = r, center = body)
    }
}
