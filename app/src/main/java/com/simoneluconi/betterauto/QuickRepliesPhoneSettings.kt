package com.simoneluconi.betterauto

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.ReorderableColumn
import com.simoneluconi.betterauto.ui.notifications.rememberQuickReplies
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

/** How many quick replies there are, for the settings home. */
@Composable
internal fun quickRepliesSummary(): String {
    val context = LocalContext.current
    val settings = remember { LauncherSettings.get(context) }
    return stringResource(R.string.settings_quick_replies_summary, rememberQuickReplies(settings).size)
}

/**
 * The quick replies, written on the phone: each one changed by tapping it, taken out, or dragged by its handle into
 * another order (the car shows them in this order); new ones added under the list, and the defaults of the phone's
 * language put back. The texts are never logged.
 */
@Composable
internal fun QuickRepliesPhoneSettings() {
    val context = LocalContext.current
    val settings = remember { LauncherSettings.get(context) }
    val colors = LocalCarColors.current
    val replies = rememberQuickReplies(settings)
    val custom by settings.quickReplies.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    var added by rememberSaveable { mutableStateOf("") }

    fun save(list: List<String>, what: String) {
        EventLog.log("Setting quick_replies: $what, ${list.size} replies (from phone)")
        settings.setQuickReplies(list)
    }

    // From the saved order, not the one drawn: two swaps may come within one frame of a quick drag
    ReorderableColumn(replies, onMove = { from, to ->
        val now = settings.quickReplies.value ?: replies
        if (from in now.indices && to in now.indices) save(now.toMutableList().apply { add(to, removeAt(from)) }, "moved")
    }) { reply, index, handle ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surface2).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (editing == reply) {
                Box(Modifier.weight(1f)) {
                    PhoneTextField(draft, { draft = it.replace('\n', ' ').take(MAX_LENGTH) }, stringResource(R.string.quick_replies_hint), keyboard = KeyboardType.Text)
                }
                RoundIcon(CarIcons.Check, stringResource(R.string.quick_replies_save), enabled = draft.isNotBlank()) {
                    val text = draft.trim()
                    if (text != reply && text !in replies) save(replies.toMutableList().apply { set(index, text) }, "changed")
                    editing = null
                }
            } else {
                CarLabel(
                    reply, 16.sp, colors.text,
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable {
                        editing = reply
                        draft = reply
                    }.padding(vertical = 8.dp),
                    weight = FontWeight.Bold, maxLines = 2,
                )
                // One always stays: an empty row would leave the car nothing to offer
                if (replies.size > 1) RoundIcon(CarIcons.Close, stringResource(R.string.quick_replies_remove)) { save(replies - reply, "removed") }
                Box(handle.size(32.dp, 48.dp), contentAlignment = Alignment.Center) {
                    CarIcon(CarIcons.DragHandle, colors.text2, Modifier.size(24.dp))
                }
            }
        }
    }
    if (replies.size < MAX_REPLIES) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                PhoneTextField(added, { added = it.replace('\n', ' ').take(MAX_LENGTH) }, stringResource(R.string.quick_replies_new), keyboard = KeyboardType.Text)
            }
            val text = added.trim()
            RoundIcon(CarIcons.Plus, stringResource(R.string.quick_replies_add), enabled = text.isNotEmpty() && text !in replies) {
                save(replies + text, "added")
                added = ""
            }
        }
    }
    // Back to the defaults, which follow the phone's language
    if (custom != null) {
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(colors.surface2).clickable {
                EventLog.log("Setting quick_replies: defaults (from phone)")
                settings.setQuickReplies(null)
                editing = null
            }.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            CarLabel(stringResource(R.string.quick_replies_restore), 15.sp, colors.text, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.surface)
            .clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(icon, if (enabled) colors.text else colors.text2.copy(alpha = 0.5f), Modifier.size(20.dp))
    }
}

/** Enough for a row of chips in the car: more would only scroll out of sight. */
private const val MAX_REPLIES = 10

/** A reply is a short line on a chip. */
private const val MAX_LENGTH = 60
