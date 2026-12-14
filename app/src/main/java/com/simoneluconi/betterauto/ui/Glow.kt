package com.simoneluconi.betterauto.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * A soft halo of [color] behind a control, reaching past its edges ([spread] times its longest side). Static:
 * the screen is encoded as video for the car, and a glow that moved all the time would cost the link for nothing.
 * The gradient is built once per size and color, not at every frame the control above it draws.
 */
fun Modifier.glowBehind(color: Color, spread: Float = 0.9f, alpha: Float = 0.45f): Modifier = drawWithCache {
    val radius = size.maxDimension * spread
    val middle = size.center
    // Where the control's own edge falls in the gradient: the halo starts there and fades out like a bell, with
    // no step a straight fade showed as a second ring around the button
    val edge = (size.minDimension / 2 / radius).coerceIn(0f, 0.9f)
    fun at(f: Float) = edge + (1f - edge) * f
    val brush = Brush.radialGradient(
        0f to color.copy(alpha = alpha),
        edge to color.copy(alpha = alpha * 0.8f),
        at(0.2f) to color.copy(alpha = alpha * 0.5f),
        at(0.45f) to color.copy(alpha = alpha * 0.22f),
        at(0.7f) to color.copy(alpha = alpha * 0.07f),
        1f to Color.Transparent,
        center = middle,
        radius = radius,
    )
    onDrawBehind { drawCircle(brush = brush, radius = radius, center = middle) }
}
