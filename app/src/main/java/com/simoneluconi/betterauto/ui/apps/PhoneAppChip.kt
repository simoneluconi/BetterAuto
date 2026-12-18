package com.simoneluconi.betterauto.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.media.MediaApps
import com.simoneluconi.betterauto.projection.PhoneAppDisplay
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.LocalLeaveToBar
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.launch

/**
 * In the status bar while a phone app is open, on every screen: its icon with the phone badge and its name, so that
 * it is never taken for a screen of BetterAuto. Away from the app it takes the driver back there in one press; its X,
 * always there, closes the app (from inside it, the apps come instead).
 */
@Composable
fun PhoneAppChip(settings: LauncherSettings, section: Section) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val open by PhoneAppDisplay.open.collectAsStateWithLifecycle()
    val app = remember(open) { open?.let { MediaApps.info(context, it) } } ?: return
    val leave = LocalLeaveToBar.current
    val inApp = section == Section.PHONE_APP
    val pill = RoundedCornerShape(50)
    Row(
        Modifier.background(colors.surface, pill).height(52.dp).padding(start = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The name alone: the phone badge on the icon already says where it comes from
        val name = app.label
        // Inside the app it says only which app this is; elsewhere it is the way back to it
        val body = if (inApp) Modifier else Modifier.carClickable(pill, stringResource(R.string.phone_app_back_to, app.label)) {
            settings.setSection(Section.PHONE_APP)
        }
        Row(
            body.widthIn(max = 380.dp).padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(app.icon, phone = true, size = 34)
            CarLabel(name, 19.sp, colors.text, weight = FontWeight.Bold, shrinkToFit = true)
        }
        var closeHasKnob by remember { mutableStateOf(false) }
        Box(
            Modifier
                .onFocusChanged { closeHasKnob = it.hasFocus }
                .carClickable(CircleShape, stringResource(R.string.phone_app_close_named, app.label)) {
                    // The knob waits on the bar, not lost with the chip (a touch drops the focus first)
                    if (closeHasKnob) leave?.invoke()
                    PhoneAppPanelShown.close?.invoke()
                    PhoneAppDisplay.closeApp()
                    if (inApp) settings.setSection(Section.APPS)
                }
                .background(colors.surface2, CircleShape)
                .size(40.dp),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Close, colors.text, Modifier.size(20.dp))
        }
    }
}

/**
 * A message in the app's place, with [actions] (label to action, the first one the main control) and the way back to
 * the apps. When the knob was on the picture it replaces, or on the message before it ([knobWaiting]), it lands on
 * the first button: never left on a picture that no longer takes it. [onKnob] says whether the knob is here, kept
 * true when the message goes away with it, so that the picture coming back takes it. A change of [knobRequest] (the
 * app opened from a tile) gives it the knob too.
 */
@Composable
internal fun Message(
    icon: ImageVector,
    title: String,
    text: String,
    settings: LauncherSettings,
    knobWaiting: Boolean,
    onKnob: (Boolean) -> Unit,
    knobRequest: Int,
    actions: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val colors = LocalCarColors.current
    // Read as the message comes, before the picture (or its panel) lets the knob go
    val takeKnob = remember { knobWaiting || PhoneAppDisplay.hasKnob || PhoneAppPanelShown.hasFocus }
    val button = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (!takeKnob) return@LaunchedEffect
        withFrameNanos { }
        runCatching { button.requestFocus() }
    }
    LaunchedEffect(knobRequest) {
        if (knobRequest != 0) runCatching { button.requestFocus() }
    }
    val all = actions + (stringResource(R.string.phone_app_back) to { settings.setSection(Section.APPS) })
    Column(
        Modifier
            .fillMaxSize()
            .onFocusChanged { state ->
                if (state.hasFocus) {
                    onKnob(true)
                } else {
                    // Looked at a frame later: a message that went away with the knob cancels this (its scope ends),
                    // the knob moved elsewhere while it stays does not
                    scope.launch {
                        withFrameNanos { }
                        onKnob(false)
                    }
                }
            }
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        CarIcon(icon, colors.text2, Modifier.size(48.dp))
        CarLabel(title, 26.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 2, textAlign = TextAlign.Center)
        CarLabel(text, 19.sp, colors.text2, maxLines = 3, textAlign = TextAlign.Center)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            all.forEachIndexed { i, (label, action) ->
                MessageButton(label, if (i == 0) Modifier.focusRequester(button).contentFocus() else Modifier, action)
            }
        }
    }
}

@Composable
internal fun MessageButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val pill = RoundedCornerShape(50)
    Box(
        modifier
            .carClickable(pill, label, onClick = onClick)
            .background(colors.surface2, pill)
            .height(56.dp)
            .padding(horizontal = 26.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarLabel(label, 19.sp, colors.text, weight = FontWeight.Bold)
    }
}
