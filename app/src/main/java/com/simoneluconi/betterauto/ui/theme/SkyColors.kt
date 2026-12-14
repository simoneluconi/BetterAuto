package com.simoneluconi.betterauto.ui.theme

import androidx.compose.ui.graphics.Color

/** The sky behind the clock card at [hour] (0 to 24): the top and the bottom of its gradient. */
class SkyKey(val hour: Float, val top: Color, val bottom: Color)

/** Night, dawn, morning, noon, afternoon, sunset, evening, night again: the clock's sky blends between them. */
val SkyKeys = listOf(
    SkyKey(0f, Color(0xFF0B1026), Color(0xFF1B2447)),
    SkyKey(5f, Color(0xFF1E2A5A), Color(0xFF8A4A7A)),
    SkyKey(7f, Color(0xFF4A78C2), Color(0xFFFFB27A)),
    SkyKey(12f, Color(0xFF2F80ED), Color(0xFF8FD0FF)),
    SkyKey(17f, Color(0xFF3E6FB5), Color(0xFFFFC27A)),
    SkyKey(19f, Color(0xFF3A2E6B), Color(0xFFFF7A59)),
    SkyKey(21f, Color(0xFF151B3F), Color(0xFF3A2F68)),
    SkyKey(24f, Color(0xFF0B1026), Color(0xFF1B2447)),
)

val SkySun = Color(0xFFFFD36B)
val SkyMoon = Color(0xFFE8EEFF)
val SkyStar = Color(0xFFFFFFFF)
