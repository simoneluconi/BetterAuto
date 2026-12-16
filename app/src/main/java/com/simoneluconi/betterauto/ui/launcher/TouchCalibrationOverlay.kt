package com.simoneluconi.betterauto.ui.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.car.TouchCalibration
import com.simoneluconi.betterauto.projection.Projection
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.widgets.LocalProjected

/**
 * Whether the touch calibration waits for the driver, for the launcher: Back skips it, and a knob move while the focus
 * is elsewhere first brings it to [skip], its only control (the touches all go to the targets).
 */
object TouchCalibrationShown {
    var value by mutableStateOf(false)
        internal set

    var hasFocus = false
        internal set

    var skip: FocusRequester? = null
        internal set
}

/**
 * The touch calibration over the whole screen (see [Projection.calibrate]): two targets to tap one after the other,
 * at [TouchCalibration.Targets] of this area, which is the visible part inside its insets as the projection reckons.
 * Every touch goes to the projection meanwhile, so skipping is the knob's or Back's. Then a moment of "Done", which
 * lets the screen behind be used already. Only on the car screen; it stops if the car starts to move.
 */
@Composable
fun TouchCalibrationOverlay(modifier: Modifier = Modifier) {
    if (!LocalProjected.current) return
    val step by Projection.calibrationStep.collectAsStateWithLifecycle()
    val waiting = step?.done == false
    DisposableEffect(Unit) { onDispose { TouchCalibrationShown.value = false } }
    LaunchedEffect(waiting) { TouchCalibrationShown.value = waiting }
    // Never asked of a driver on the move
    val motion by CarMotionState.state.collectAsStateWithLifecycle()
    LaunchedEffect(waiting, motion) {
        if (waiting && motion == CarMotion.MOVING) Projection.active?.cancelCalibration("the car moves")
    }
    val colors = LocalCarColors.current
    AnimatedVisibility(visible = waiting, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        // The last step stays drawn while it fades out
        var shown by remember { mutableStateOf(step) }
        if (step?.done == false) shown = step
        val current = shown ?: return@AnimatedVisibility
        val skip = remember { FocusRequester() }
        DisposableEffect(skip) {
            TouchCalibrationShown.skip = skip
            onDispose {
                if (TouchCalibrationShown.skip === skip) TouchCalibrationShown.skip = null
                TouchCalibrationShown.hasFocus = false
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { skip.requestFocus() }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg.copy(alpha = 0.94f))) {
            TouchCalibration.Targets.forEachIndexed { i, (fx, fy) ->
                Target(
                    active = i == current.target,
                    reached = i < current.target,
                    modifier = Modifier.offset(maxWidth * fx - TARGET / 2, maxHeight * fy - TARGET / 2),
                )
            }
            val shape = RoundedCornerShape(28.dp)
            Column(
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = maxWidth * 0.46f)
                    .clip(shape)
                    .background(colors.surface)
                    .border(1.dp, colors.line, shape)
                    .focusProperties { onExit = { if (requestedFocusDirection != FocusDirection.Enter) cancelFocusChange() } }
                    .onFocusChanged { TouchCalibrationShown.hasFocus = it.hasFocus }
                    .focusGroup()
                    .padding(horizontal = 26.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CarLabel(stringResource(R.string.calibration_title), 26.sp, colors.text, weight = FontWeight.ExtraBold, shrinkToFit = true)
                CarLabel(
                    stringResource(if (current.again) R.string.calibration_again else R.string.calibration_text, current.target + 1, TouchCalibration.Targets.size),
                    18.sp, if (current.again) WarningAmber else colors.text2, maxLines = 4, textAlign = TextAlign.Center, lineHeight = 24.sp,
                )
                val skipLabel = stringResource(R.string.calibration_skip)
                Box(
                    Modifier
                        .focusRequester(skip)
                        .carClickable(CircleShape, skipLabel) { Projection.active?.skipCalibration() }
                        .background(colors.surface2, CircleShape)
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                ) {
                    CarLabel(skipLabel, 19.sp, colors.text, weight = FontWeight.Bold)
                }
                CarLabel(stringResource(R.string.calibration_skip_hint), 15.sp, colors.text2, maxLines = 3, textAlign = TextAlign.Center)
            }
        }
    }
    // The end: a short word while the screen behind already takes touches
    val done = step?.done == true
    AnimatedVisibility(visible = done, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(CircleShape).background(colors.surface).border(1.dp, colors.line, CircleShape).padding(horizontal = 26.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CarIcon(CarIcons.Check, colors.focus, Modifier.size(28.dp))
                CarLabel(stringResource(R.string.calibration_done), 21.sp, colors.text, weight = FontWeight.Bold)
            }
        }
    }
}

/** A target: rings around a dot, in the focus color while it is the one to tap; ticked once tapped. */
@Composable
private fun Target(active: Boolean, reached: Boolean, modifier: Modifier) {
    val colors = LocalCarColors.current
    val tint = if (active) colors.focus else colors.text2.copy(alpha = 0.5f)
    Box(modifier.size(TARGET), contentAlignment = Alignment.Center) {
        Box(Modifier.size(TARGET).border(3.dp, tint, CircleShape))
        Box(Modifier.size(TARGET / 2).border(3.dp, tint, CircleShape))
        if (reached) CarIcon(CarIcons.Check, colors.text2, Modifier.size(28.dp))
        else Box(Modifier.size(10.dp).background(tint, CircleShape))
    }
}

private val TARGET = 84.dp
