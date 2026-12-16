package com.simoneluconi.betterauto

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.update.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

/**
 * The app's updates, in the phone's settings: what the updater is doing, Automatic / Notify only / Off, a check or
 * an install on request, and the repository the releases come from (a fork's, or back to the project's).
 */
@Composable
fun PhoneUpdateSettings() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(AppUpdater.mode(context)) }
    var repository by remember { mutableStateOf(AppUpdater.customRepository(context)) }
    // A downloaded update can be installed from here whatever the state says (after a cancelled confirmation, say)
    var downloaded by remember { mutableStateOf(false) }
    LaunchedEffect(state) { downloaded = withContext(Dispatchers.IO) { AppUpdater.pending(context) != null } }

    if (!AppUpdater.releaseBuild) {
        CarLabel(stringResource(R.string.update_debug_build), 15.sp, colors.text, maxLines = 4, lineHeight = 20.sp)
        return
    }
    val version = BuildConfig.VERSION_NAME
    val line = when (val s = state) {
        AppUpdater.State.OwnBuild -> stringResource(R.string.update_own_build)
        // Nothing known in this run: when it last looked, not what it found then
        AppUpdater.State.Idle -> AppUpdater.checkedAt(context).takeIf { it > 0 }
            ?.let { stringResource(R.string.update_checked, version, ago(it)) } ?: stringResource(R.string.update_version, version)
        AppUpdater.State.Checking -> stringResource(R.string.update_checking)
        is AppUpdater.State.UpToDate -> stringResource(R.string.update_up_to_date, version, ago(s.at))
        is AppUpdater.State.Available -> stringResource(R.string.update_available_line, s.version)
        is AppUpdater.State.Downloading -> stringResource(R.string.update_downloading, s.version, s.percent)
        is AppUpdater.State.Ready -> stringResource(R.string.update_ready_line, s.version)
        is AppUpdater.State.Installing -> stringResource(R.string.update_installing, s.version)
        is AppUpdater.State.Confirm -> stringResource(R.string.update_confirm_line, s.version)
        is AppUpdater.State.Failed -> stringResource(R.string.update_failed)
    }
    CarLabel(line, 15.sp, colors.text, weight = FontWeight.Bold, maxLines = 4, lineHeight = 20.sp)

    if (state != AppUpdater.State.OwnBuild) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((choice, label) in listOf(
                AppUpdater.Mode.AUTO to R.string.update_mode_auto,
                AppUpdater.Mode.NOTIFY to R.string.update_mode_notify,
                AppUpdater.Mode.OFF to R.string.update_mode_off,
            )) {
                Chip(stringResource(label), selected = mode == choice) {
                    mode = choice
                    AppUpdater.setMode(context, choice)
                }
            }
        }
        val busy = state == AppUpdater.State.Checking || state is AppUpdater.State.Downloading || state is AppUpdater.State.Installing
        when {
            busy -> Unit
            downloaded || state is AppUpdater.State.Ready -> PillButton(stringResource(R.string.update_install_now), primary = true) {
                thread(name = "update") { AppUpdater.installWhenFree(context, userAsked = true) }
            }
            state is AppUpdater.State.Available -> PillButton(stringResource(R.string.update_install_now), primary = true) {
                thread(name = "update") { AppUpdater.check(context, download = true, userAsked = true) }
            }
            else -> PillButton(stringResource(R.string.update_check_now), primary = false) {
                // Found in Auto it downloads, and installs once the app leaves the screen (or with Install now)
                thread(name = "update") { AppUpdater.check(context, download = mode == AppUpdater.Mode.AUTO) }
            }
        }
    }
    RepositoryChoice(repository) { repository = AppUpdater.customRepository(context) }
}

/** Where the releases come from: the project's, or a fork the user names. */
@Composable
private fun RepositoryChoice(custom: String?, onChanged: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf(custom.orEmpty()) }
    var invalid by remember { mutableStateOf(false) }
    val shown = custom ?: BuildConfig.UPDATE_REPOSITORY
    CarLabel(
        stringResource(if (custom == null) R.string.update_repository_official else R.string.update_repository_custom, shown),
        14.sp, colors.text2, maxLines = 3,
    )
    if (!editing) {
        CarLabel(
            stringResource(R.string.update_repository_change), 15.sp, colors.focus,
            Modifier.clickable { editing = true; typed = custom.orEmpty() }.padding(vertical = 4.dp), weight = FontWeight.Bold,
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PhoneTextField(typed, { typed = it; invalid = false }, stringResource(R.string.update_repository_hint))
            if (invalid) CarLabel(stringResource(R.string.update_repository_invalid), 14.sp, colors.text, maxLines = 2)
            CarLabel(stringResource(R.string.update_repository_note), 14.sp, colors.text2, maxLines = 5, lineHeight = 19.sp)
        }
        PillButton(stringResource(R.string.update_repository_use), primary = true) {
            if (AppUpdater.setRepository(context, typed)) {
                editing = false
                onChanged()
            } else {
                invalid = true
            }
        }
    }
    // No dead end: back to the project's own releases
    if (custom != null) {
        PillButton(stringResource(R.string.update_repository_back), primary = false) {
            AppUpdater.setRepository(context, null)
            editing = false
            typed = ""
            onChanged()
        }
    }
}

@Composable
private fun ago(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
