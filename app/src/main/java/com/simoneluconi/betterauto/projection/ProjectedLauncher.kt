package com.simoneluconi.betterauto.projection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.Edges
import com.simoneluconi.betterauto.ui.launcher.LauncherFocus
import com.simoneluconi.betterauto.ui.launcher.LauncherRoot
import kotlin.math.roundToInt

/** The launcher placed in the part of the video frame the car actually shows; the margins stay black. */
@Composable
fun ProjectedLauncher(focus: LauncherFocus) {
    val real by CarState.viewport.collectAsStateWithLifecycle()
    val simulated by CarState.simulatedScreen.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val viewport = CarState.viewportFor(constraints.maxWidth, constraints.maxHeight, real, simulated)
        val density = LocalDensity.current
        val aspect = viewport.pixelAspect
        // Laid out wider, the insets (frame pixels) widen with it
        val insets = viewport.insets.let {
            if (aspect == 1f) it else Edges((it.left * aspect).roundToInt(), it.top, (it.right * aspect).roundToInt(), it.bottom)
        }
        Box(
            Modifier
                .offset { IntOffset(viewport.left, viewport.top) }
                .size(with(density) { viewport.width.toDp() }, with(density) { viewport.height.toDp() })
        ) {
            LauncherRoot(Modifier.squeezed(aspect), focus = focus, insets = insets)
        }
    }
}

/**
 * Laid out [aspect] times wider than the space it has and squeezed back into it: a car that shows every pixel
 * [aspect] times wider than tall stretches it to the right shape again. Touches find their controls through the
 * squeeze by themselves.
 */
private fun Modifier.squeezed(aspect: Float): Modifier = if (aspect == 1f) this else layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val placeable = measurable.measure(Constraints.fixed((width * aspect).roundToInt(), height))
    layout(width, height) {
        placeable.placeWithLayer(0, 0) {
            scaleX = 1f / aspect
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}
