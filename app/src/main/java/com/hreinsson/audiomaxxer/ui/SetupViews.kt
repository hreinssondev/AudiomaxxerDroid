package com.hreinsson.audiomaxxer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hreinsson.audiomaxxer.dsp.OutputConfigs
import com.hreinsson.audiomaxxer.dsp.Profile
import com.hreinsson.audiomaxxer.dsp.Setups
import com.hreinsson.audiomaxxer.dsp.summary

private val menuColor = Color(0.15f, 0.15f, 0.16f)

/** Saving and the Setups list are for an output Audiomaxxer is processing. */
private val setupsEnabled: Boolean
    get() = AppModel.outputUID.isNotEmpty() && AppModel.status?.output?.uid == AppModel.outputUID

/**
 * "Save setup for <output>" | "Setups", two capsules at the top of the EQ screen, for the current
 * output's setups, the app's only saving. Save setup keeps the settings in use as a new setup
 * (named in a dialog) and checks it; Setups lists the output's setups and loads one as saved.
 * Not touchable while Audiomaxxer isn't processing an output.
 */
@Composable
fun ConfigButtons() {
    val m = AppModel
    val haptics = LocalHapticFeedback.current
    val enabled = setupsEnabled
    var saving by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) { saving = false; loading = false } }
    val rot by animateFloatAsState(if (loading) 180f else 0f, label = "setups")

    Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Capsule(enabled, Modifier.weight(1f), onClick = { saving = true }) {
            Text(if (m.outputUID.isEmpty()) "Save setup" else "Save setup for ${m.outputName}",
                style = Type.subhead, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Icon(AmxIcons.save, null, modifier = Modifier.size(14.dp))
        }
        Box {
            Capsule(enabled, Modifier, wide = true, onClick = { loading = true }) {
                Text("Setups", style = Type.subhead, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Icon(AmxIcons.chevronDown, null, tint = Theme.secondary, modifier = Modifier.size(10.dp).rotate(rot))
            }
            DropdownMenu(loading, { loading = false }, containerColor = menuColor, shape = RoundedCornerShape(16.dp)) {
                ConfigList { loading = false }
            }
        }
    }

    if (saving) NameDialog(
        title = "Save as new setup",
        message = "For ${m.outputName}",
        initial = m.nextConfigNameForCurrentOutput,
        confirm = "Save",
        onConfirm = {
            m.saveAsNewConfig(it)
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        },
        onDismiss = { saving = false },
    )
}

/** [wide]: just its content's width, with more padding; else it takes the width it is given. */
@Composable
private fun Capsule(enabled: Boolean, modifier: Modifier, wide: Boolean = false, onClick: () -> Unit, content: @Composable () -> Unit) {
    val fg by animateColorAsState(if (enabled) Theme.primary else Theme.secondary, label = "capsule")
    val stroke by animateColorAsState(if (enabled) Theme.accent.copy(alpha = 0.7f) else Color.Transparent, label = "outline")
    Row(
        modifier
            .height(36.dp)
            .background(Theme.panelHighlight, CircleShape)
            .border(1.2.dp, stroke, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (wide) 18.dp else 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fg) { content() }
    }
}

/**
 * The current output's setups: Default, the Auto-save, the saved ones. Tap one to load it as
 * saved; long-press a saved one to rename or delete it, the Auto-save to delete it. Below, the
 * other outputs' Last used and saved setups: tap one to use it on the current output
 * ([AppModel.useOnCurrentOutput]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConfigList(done: () -> Unit) {
    val m = AppModel
    val output = m.currentOutput
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Profile?>(null) }
    Column(Modifier.width(290.dp).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (m.outputUID.isEmpty()) "SETUPS" else "SETUPS FOR ${m.outputName.uppercase()}", style = Type.sectionLabel,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp, 6.dp))
        if (output == null) {
            Text(if (m.outputUID.isEmpty()) "No output yet." else "Nothing saved for ${m.outputName} yet.",
                style = Type.subhead, color = Theme.secondary, modifier = Modifier.padding(12.dp, 0.dp, 12.dp, 8.dp))
            return@Column
        }
        // Other outputs with a Last used or saved setups, and those (not Default).
        val others = m.outputs.filter { it.uid != m.outputUID }.mapNotNull { o ->
            o.configs.filter { !o.isDefault(it.id) }.takeIf { it.isNotEmpty() }?.let { o to it }
        }
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            output.configs.forEach { p ->
                val checked = p.id == output.activeID
                val isDefault = output.isDefault(p.id)
                val isAutoSave = output.isAutoSave(p.id)
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .background(if (checked) Theme.accent.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
                            .combinedClickable(onLongClick = { if (!isDefault) menuFor = p.id }) { m.selectConfig(p.id, output.uid); done() }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(output.displayName(p), style = Type.body, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                color = Theme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.summary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (checked) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(16.dp))
                    }
                    DropdownMenu(menuFor == p.id, { menuFor = null }, containerColor = menuColor) {
                        if (!isAutoSave) DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; renaming = p })
                        DropdownMenuItem(text = { Text("Delete", color = Theme.red) }, onClick = { menuFor = null; m.deleteConfig(p.id, output.uid) })
                    }
                }
            }
            others.forEach { (o, setups) ->
                Text("FROM ${o.name.uppercase()}", style = Type.sectionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp))
                setups.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().height(52.dp)
                            .clickable { m.useOnCurrentOutput(p.id, o.uid); done() }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(o.displayName(p), style = Type.body, color = Theme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.summary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Text("The checked one loads whenever ${m.outputName} is used. Changes go into Last used; setups stay as saved. Long-press to rename or delete." +
            if (others.isEmpty()) "" else " Tap another output's setup or Last used to use it here; that output keeps its own.",
            style = Type.caption2.copy(color = Theme.tertiary), modifier = Modifier.padding(12.dp, 4.dp))
    }
    renaming?.let { p ->
        NameDialog("Rename setup", p.name, "Rename", onConfirm = { m.renameConfig(p.id, m.outputUID, it) }, onDismiss = { renaming = null })
    }
}

// ---- Your setups ----

private const val SETUPS_HELP = "Every output starts on Default: flat, everything off. Changing anything leaves your setups as they are: " +
    "the change goes into the output's “Last used”, which keeps every change from then on. Tap a setup to go back to it as saved; " +
    "changing it then replaces Last used. Tap another output's setup to use it on the output in use: a saved setup is copied there, " +
    "a Last used becomes its Last used. The other output keeps its own. When Last used sounds the same as a saved setup again, that setup is checked instead. " +
    "Whenever an output is used, the last setup used on it loads. Tap ⋯ on a setup to rename, duplicate or delete it."

/**
 * The save button and ⋯ → Saved Setups: saving the settings in use (the Auto-save over the setup
 * it started from, or as a new one), then the output in use and every output with saved setups.
 * Tap a setup of the output in use to load it as saved; tap another output's setup to use it on the
 * output in use ([AppModel.useOnCurrentOutput]).
 */
@Composable
fun SetupsSheet(done: () -> Unit) {
    val m = AppModel
    val haptics = LocalHapticFeedback.current
    var naming by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Pair<String, Profile>?>(null) }
    // Outputs with nothing but Default aren't listed, unless in use.
    val outputs = m.outputs.filter { it.uid == m.outputUID } + m.outputs.filter { it.uid != m.outputUID && it.configs.size > 1 }
    fun saved() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        done()
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
        SheetTitle("Your setups", onTrailing = done)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader("SAVE")
            Column(Modifier.fillMaxWidth().background(Theme.panel, RoundedCornerShape(14.dp))) {
                val o = m.currentOutput
                val source = o?.takeIf { it.isAutoSaveChecked }?.autoSaveSource
                if (m.outputUID.isEmpty()) {
                    Text("No output yet.", style = Type.body, color = Theme.secondary, modifier = Modifier.padding(16.dp))
                } else {
                    if (source != null) {
                        ActionRow("Overwrite “${source.name}”", AmxIcons.save, enabled = !Setups.sameSettings(m.active, source)) {
                            m.overwriteAutoSaveSource(); saved()
                        }
                        HorizontalDivider(Modifier.padding(start = 48.dp), color = Color.White.copy(alpha = 0.06f))
                    }
                    ActionRow("Save as new setup", AmxIcons.plus) { naming = true }
                }
            }
            val footer = saveFooter()
            val text = footer + if (outputs.isEmpty()) (if (footer.isEmpty()) "" else "\n\n") + SETUPS_HELP else ""
            if (text.isNotEmpty()) SectionFooter(text)

            outputs.forEach { o ->
                Spacer(Modifier.height(10.dp))
                OutputHeader(o.uid, o.name, inUse = o.uid == m.outputUID)
                ConfigRows(o, inUse = o.uid == m.outputUID, rename = { renaming = o.uid to it })
                if (o.uid == outputs.last().uid) SectionFooter(SETUPS_HELP)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (naming) NameDialog(
        title = "Save as new setup",
        message = "For ${m.outputName}. The current settings become this new setup; the others keep theirs.",
        initial = m.nextConfigNameForCurrentOutput,
        confirm = "Save",
        onConfirm = { m.saveAsNewConfig(it); saved() },
        onDismiss = { naming = false },
    )
    renaming?.let { (uid, p) ->
        NameDialog("Rename setup", p.name, "Save", onConfirm = { m.renameConfig(p.id, uid, it) }, onDismiss = { renaming = null })
    }
}

private fun saveFooter(): String {
    val m = AppModel
    if (m.outputUID.isEmpty()) return ""
    val o = m.currentOutput ?: return ""
    val checked = o.active
    if (o.isAutoSaveChecked) {
        val source = o.autoSaveSource?.let { " “${it.name}” keeps its saved version." } ?: ""
        return "Changes are saved in “${checked.name}” as you make them.$source"
    }
    return "Changing anything saves it in “${Setups.AUTO_SAVE_NAME}”; “${checked.name}” stays as saved."
}

@Composable
private fun SectionHeader(text: String) = Text(text, style = Type.sectionLabel, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp))

@Composable
private fun SectionFooter(text: String) = Text(text, style = Type.caption, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

/** An output's name, its icon in the output's color, with "In use" for the current output. */
@Composable
private fun OutputHeader(uid: String, name: String, inUse: Boolean) {
    Row(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(AmxIcons.speaker, null, tint = AppModel.color(uid) ?: Theme.secondary, modifier = Modifier.size(15.dp))
        Text(name.uppercase(), style = Type.sectionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (inUse) Text("· IN USE", style = Type.sectionLabel.copy(color = Theme.accent))
    }
}

@Composable
private fun ActionRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    val color = if (enabled) Theme.accent else Theme.tertiary
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, style = Type.body, color = color)
    }
}

/** An output's setups. Default stays as it is; the Auto-save keeps its name. */
@Composable
private fun ConfigRows(o: OutputConfigs, inUse: Boolean, rename: (Profile) -> Unit) {
    val m = AppModel
    var menuFor by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().background(Theme.panel, RoundedCornerShape(14.dp))) {
        o.configs.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = Color.White.copy(alpha = 0.06f))
            val isDefault = o.isDefault(p.id)
            Row(
                Modifier.fillMaxWidth().clickable {
                    if (inUse || m.outputUID.isEmpty()) m.selectConfig(p.id, o.uid) else m.useOnCurrentOutput(p.id, o.uid)
                }
                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = if (isDefault) 16.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(o.displayName(p), style = Type.body, color = Theme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.summary, style = Type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (p.id == o.activeID) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(18.dp))
                if (!isDefault) Box {
                    Box(Modifier.size(40.dp).clickable { menuFor = p.id }, contentAlignment = Alignment.Center) {
                        Icon(AmxIcons.ellipsis, "Setup actions", tint = Theme.secondary, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(menuFor == p.id, { menuFor = null }, containerColor = menuColor) {
                        if (!o.isAutoSave(p.id)) DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; rename(p) })
                        DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuFor = null; m.duplicateConfig(p, o.uid) })
                        DropdownMenuItem(text = { Text("Delete", color = Theme.red) }, onClick = { menuFor = null; m.deleteConfig(p.id, o.uid) })
                    }
                }
            }
        }
    }
}
