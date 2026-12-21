package com.simoneluconi.betterauto.ui.cluster

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.simoneluconi.betterauto.car.Viewport
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Test pictures in the cluster's own pixels, instead of the map (debug builds: `--es clusterPattern on|ruler|off`).
 * [Mode.SHARPNESS]: 1 px and 2 px lines and checks and text from 10 to 24 px inside the free part: it tells whether a
 * blur comes from the video (smeared) or from the car resampling the picture (1 px lines merged into grey).
 * [Mode.RULER]: how the car resamples it: rows numbered over the whole height of the part it shows, a column of 1 px
 * lines whose bands give the scale (one band every 1/(s-1) rows), and a square to compare height with width.
 */
object ClusterTestPattern {
    enum class Mode { OFF, SHARPNESS, RULER }

    val mode = MutableStateFlow(Mode.OFF)
}

@Composable
internal fun ClusterTestPatternView(mode: ClusterTestPattern.Mode, viewport: Viewport, area: ClusterArea) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color.Black)
        // The part the car shows (white) and the insets' free part (yellow), 1 px, on whole pixels
        drawRect(
            Color.White, Offset(viewport.left + 0.5f, viewport.top + 0.5f), Size(viewport.width - 1f, viewport.height - 1f),
            style = Stroke(1f),
        )
        drawRect(
            Color.Yellow, Offset(area.left + 0.5f, area.top + 0.5f), Size(area.width - 1f, area.height - 1f), style = Stroke(1f),
        )
        val paint = Paint().apply { color = android.graphics.Color.WHITE; isAntiAlias = true; typeface = Typeface.DEFAULT }
        when (mode) {
            ClusterTestPattern.Mode.SHARPNESS -> sharpness(viewport, area, paint)
            ClusterTestPattern.Mode.RULER -> ruler(viewport, area, paint)
            ClusterTestPattern.Mode.OFF -> Unit
        }
    }
}

/** Everything to judge inside the free part, where a cluster's own tiles and dials leave it in view. */
private fun DrawScope.sharpness(viewport: Viewport, area: ClusterArea, paint: Paint) {
    // 1 px vertical lines, 1 px horizontal lines, then 2 px of each, and a 1 px checkerboard
    val x0 = area.left + 12f
    val y0 = area.top + 12f
    for (i in 0 until 40 step 2) drawRect(Color.White, Offset(x0 + i, y0), Size(1f, 40f))
    for (i in 0 until 40 step 2) drawRect(Color.White, Offset(x0 + 50f, y0 + i), Size(50f, 1f))
    for (i in 0 until 40 step 4) drawRect(Color.White, Offset(x0 + 110f + i, y0), Size(2f, 40f))
    for (i in 0 until 40 step 4) drawRect(Color.White, Offset(x0 + 160f, y0 + i), Size(50f, 2f))
    for (dx in 0 until 40) for (dy in 0 until 40) {
        if ((dx + dy) % 2 == 0) drawRect(Color.White, Offset(x0 + 220f + dx, y0 + dy), Size(1f, 1f))
    }
    // Text at whole pixel sizes, as a map's labels are, short enough for a small free part
    var y = y0 + 40f + 8f
    for (size in listOf(10, 12, 14, 16, 20, 24)) {
        y += size
        paint.textSize = size.toFloat()
        drawContext.canvas.nativeCanvas.drawText("$size Via Pantiere 0123", x0, y, paint)
        y += 6f
    }
    paint.textSize = 12f
    drawContext.canvas.nativeCanvas.drawText(
        "free ${area.width}x${area.height} of ${viewport.width}x${viewport.height}", x0, area.top + area.height - 10f, paint,
    )
}

/**
 * Over the whole height the car shows, in the free part's columns (between a cluster's tiles the full height is in
 * view): a ruler with a tick every 10 rows, numbered every 50, the first and last rows drawn across; a column of
 * 1 px lines every 2 rows (a resample of s shows bands every 1/(s-1) rows); a 150 x 150 px square.
 */
private fun DrawScope.ruler(viewport: Viewport, area: ClusterArea, paint: Paint) {
    val top = viewport.top.toFloat()
    val rows = viewport.height
    val x0 = area.left + 16f
    paint.textSize = 12f
    for (r in 0 until rows step 10) {
        val long = r % 50 == 0
        drawRect(Color.White, Offset(x0, top + r), Size(if (long) 24f else 12f, 1f))
        if (long) drawContext.canvas.nativeCanvas.drawText("$r", x0 + 30f, top + r + 5f, paint)
    }
    // The first and the last row, across the free part
    drawRect(Color.White, Offset(area.left.toFloat(), top), Size(area.width.toFloat(), 1f))
    drawRect(Color.White, Offset(area.left.toFloat(), top + rows - 1), Size(area.width.toFloat(), 1f))
    drawContext.canvas.nativeCanvas.drawText("${rows - 1}", x0 + 30f, top + rows - 4f, paint)
    // 1 px lines every 2 rows, the whole height
    val gx = area.left + 90f
    for (r in 0 until rows step 2) drawRect(Color.White, Offset(gx, top + r), Size(50f, 1f))
    // A square: its shape on the cluster is the vertical scale over the horizontal one
    val sx = area.left + 170f
    val sy = top + (rows - SQUARE) / 2f
    drawRect(Color.White, Offset(sx + 0.5f, sy + 0.5f), Size(SQUARE - 1f, SQUARE - 1f), style = Stroke(1f))
    drawRect(Color.White, Offset(sx + SQUARE / 2f, sy), Size(1f, SQUARE))
    drawRect(Color.White, Offset(sx, sy + SQUARE / 2f), Size(SQUARE, 1f))
    drawContext.canvas.nativeCanvas.drawText("${SQUARE.toInt()} x ${SQUARE.toInt()} px", sx + 4f, sy - 6f, paint)
}

private const val SQUARE = 150f
