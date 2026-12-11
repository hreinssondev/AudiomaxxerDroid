package com.hreinsson.audiomaxxer.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.SetupState
import com.hreinsson.audiomaxxer.dsp.AutoEq
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.EQPreset
import com.hreinsson.audiomaxxer.dsp.LayerKind
import com.hreinsson.audiomaxxer.dsp.Profile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---- shared ----

@Composable
private fun SheetTitle(title: String, leading: String? = null, onLeading: () -> Unit = {}, trailing: String? = "Done", trailingEnabled: Boolean = true, onTrailing: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
        if (leading != null) TextButton(onClick = onLeading, Modifier.align(Alignment.CenterStart)) { Text(leading, color = Theme.accent) }
        Text(title, style = Type.headline, color = Theme.primary, modifier = Modifier.align(Alignment.Center))
        if (trailing != null) TextButton(onClick = onTrailing, enabled = trailingEnabled, modifier = Modifier.align(Alignment.CenterEnd)) {
            Text(trailing, fontWeight = FontWeight.SemiBold, color = if (trailingEnabled) Theme.accent else Theme.tertiary)
        }
    }
}

@Composable
private fun SectionFooter(text: String) = Text(text, style = Type.caption, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))

private val dialogColor = Color(0.13f, 0.13f, 0.14f)

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Theme.accent, unfocusedBorderColor = Color.White.copy(alpha = 0.15f), cursorColor = Theme.accent,
    focusedContainerColor = Color.White.copy(alpha = 0.06f), unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
)

@Composable
fun NameDialog(title: String, initial: String, confirm: String, note: (String) -> String? = { null }, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    val trimmed = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogColor,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Name") }, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (trimmed.isNotEmpty()) { onConfirm(trimmed); onDismiss() } }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus))
                note(trimmed)?.let { Text(it, style = Type.caption.copy(color = Theme.orange)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(trimmed); onDismiss() }, enabled = trimmed.isNotEmpty()) { Text(confirm, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("command", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

// ---- Save | Load ----

/** Save | Load, one capsule split in two, beside the EQ dropdown. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PresetButtons(layer: EQLayer, modifier: Modifier) {
    val m = AppModel
    var saving by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<EQPreset?>(null) }
    var renaming by remember { mutableStateOf<EQPreset?>(null) }
    val canSave = layer.kind != LayerKind.AUTO_EQ || layer.autoEq != null
    val group = EQPreset.Group.of(layer.kind)
    val rot by animateFloatAsState(if (loading) 180f else 0f, label = "load")

    Row(
        modifier
            .height(36.dp)
            .background(Theme.panelHighlight, CircleShape)
            .border(1.2.dp, Theme.accent.copy(alpha = 0.7f), CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(enabled = canSave) { saving = true }.alpha(if (canSave) 1f else 0.4f),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AmxIcons.save, null, tint = Theme.primary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("Save", style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.primary)
        }
        Box(Modifier.width(1.dp).height(18.dp).background(Color.White.copy(alpha = 0.14f)))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                Modifier.fillMaxSize().clickable { loading = true },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Load", style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.primary)
                Spacer(Modifier.width(6.dp))
                Icon(AmxIcons.chevronDown, null, tint = Theme.secondary, modifier = Modifier.size(10.dp).rotate(rot))
            }
            DropdownMenu(loading, { loading = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(16.dp)) {
                val list = m.presets(layer.kind)
                val current = m.matchingPreset(layer)?.id
                Column(Modifier.width(290.dp).padding(horizontal = 8.dp)) {
                    Text("SAVED ${group.label.uppercase()}", style = Type.sectionLabel, modifier = Modifier.padding(12.dp, 6.dp))
                    if (list.isEmpty()) {
                        Text("Nothing saved yet. Tap Save to keep this EQ as it is now.", style = Type.subhead, color = Theme.secondary,
                            modifier = Modifier.padding(12.dp, 0.dp, 12.dp, 8.dp))
                    } else {
                        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            list.forEach { p ->
                                val isCurrent = p.id == current
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .background(if (isCurrent) Theme.accent.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
                                        .combinedClickable(onLongClick = { options = p }) { m.loadPreset(p, layer.id); loading = false }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, style = Type.body, fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            color = Theme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(p.detail, style = Type.caption, maxLines = 1)
                                    }
                                    if (isCurrent) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Text("Long-press to rename or delete.", style = Type.caption2.copy(color = Theme.tertiary), modifier = Modifier.padding(12.dp, 4.dp))
                    }
                }
            }
        }
    }

    if (saving) NameDialog(
        title = "Save ${group.label}",
        initial = m.matchingPreset(layer)?.name ?: "",
        confirm = "Save",
        note = { n -> if (n.isNotEmpty() && m.presets(layer.kind).any { it.name.equals(n, ignoreCase = true) }) "Replaces the saved “$n”." else null },
        onConfirm = { m.savePreset(it, layer.id) },
        onDismiss = { saving = false },
    )
    options?.let { p ->
        AlertDialog(
            onDismissRequest = { options = null },
            containerColor = dialogColor,
            title = { Text(p.name) },
            text = { Text(p.detail, color = Theme.secondary) },
            confirmButton = { TextButton(onClick = { options = null; renaming = p }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { m.deletePreset(p.id); options = null }) { Text("Delete", color = Theme.red) } },
        )
    }
    renaming?.let { p ->
        NameDialog("Rename saved EQ", p.name, "Rename", onConfirm = { m.renamePreset(p.id, it) }, onDismiss = { renaming = null })
    }
}

// ---- Groups ----

@Composable
fun GroupsSheet(done: () -> Unit) {
    val m = AppModel
    var renaming by remember { mutableStateOf<Profile?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
        SheetTitle("Groups", onTrailing = done)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth().background(Theme.panel, RoundedCornerShape(14.dp))) {
                m.profiles.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = Color.White.copy(alpha = 0.06f))
                    Row(
                        Modifier.fillMaxWidth().clickable { m.setActive(p.id) }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = Type.body, color = Theme.primary)
                            Text(summary(p), style = Type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (p.id == m.activeId) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(18.dp))
                        Box {
                            Box(Modifier.size(40.dp).clickable { menuFor = p.id }, contentAlignment = Alignment.Center) {
                                Icon(AmxIcons.ellipsis, "Group actions", tint = Theme.secondary, modifier = Modifier.size(18.dp))
                            }
                            DropdownMenu(menuFor == p.id, { menuFor = null }, containerColor = Color(0.15f, 0.15f, 0.16f)) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; renaming = p })
                                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuFor = null; m.addProfile(p.name + " copy", p) })
                                if (m.profiles.size > 1) DropdownMenuItem(text = { Text("Delete", color = Theme.red) },
                                    onClick = { menuFor = null; m.deleteProfile(p.id) })
                            }
                        }
                    }
                }
            }
            SectionFooter("Tap ⋯ to rename, duplicate or delete a group.")
            Row(
                Modifier.fillMaxWidth().background(Theme.panel, RoundedCornerShape(14.dp)).clickable { m.addProfile(m.nextProfileName) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(AmxIcons.plus, null, tint = Theme.accent, modifier = Modifier.size(18.dp))
                Text("New group", style = Type.body, color = Theme.accent)
            }
            m.currentOutput?.let { o ->
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().background(Theme.panel, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(AmxIcons.speaker, null, tint = Theme.accent, modifier = Modifier.size(20.dp))
                    Text("Use ${m.active.name} for ${o.name}", style = Type.body, color = Theme.primary, modifier = Modifier.weight(1f))
                    Switch(m.isPinnedToCurrentOutput, { m.setPinnedToCurrentOutput(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Theme.accent, checkedThumbColor = Color.White))
                }
                SectionFooter("Switches to this group whenever ${o.name} connects.")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    renaming?.let { p -> NameDialog("Rename group", p.name, "Save", onConfirm = { m.renameProfile(p.id, it) }, onDismiss = { renaming = null }) }
}

private fun summary(p: Profile): String {
    val parts = p.layers.filter { !it.isFlat || (it.kind == LayerKind.CROSSFEED && it.enabled) }.map { l ->
        (l.autoEq?.let { "AutoEq: ${it.headphone}" } ?: l.name) + if (l.enabled) "" else " (off)"
    }.toMutableList()
    if (p.pinnedOutputs.isNotEmpty()) parts += "for " + p.pinnedOutputs.joinToString(", ") { it.name }
    return if (parts.isEmpty()) "Flat" else parts.joinToString(" · ")
}

// ---- Engine ----

/** The two engines, the Full engine's setup, and what's running. */
@Composable
fun EngineSheet(done: () -> Unit) {
    val m = AppModel
    val context = LocalContext.current
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { m.refreshSetup() }
    LaunchedEffect(Unit) {
        while (true) {
            m.refreshSetup()
            delay(1500)
        }
    }
    val setup = m.setup
    val s = m.status
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
        SheetTitle("Engine", onTrailing = done)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EngineOption(
                EngineKind.FULL, "Full", "Recommended",
                listOf(
                    "Your exact EQ, crossfeed and distortion guard: the same engine as the iPhone app.",
                    "Needs a one-time setup from a computer (below).",
                    "Adds about 0.1–0.3 s of delay: fine for music, video lip-sync is off.",
                ),
            )
            EngineOption(
                EngineKind.SIMPLE, "Simple", "No setup",
                listOf(
                    "Uses Android's own EQ effect: no setup and no delay.",
                    "No crossfeed. The distortion guard is approximate.",
                    "Some phones don't apply it to every app.",
                ),
            )

            // What's running
            Column(Modifier.card(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("NOW", style = Type.sectionLabel)
                Text(
                    when {
                        m.stopped -> "Stopped"
                        m.runningKind == null -> if (m.starting != null) "Starting…" else "Not running"
                        else -> "${m.runningKind!!.label} engine · ${s?.detail ?: "starting"}"
                    },
                    style = Type.subhead, color = Theme.primary,
                )
                s?.meters?.let { mt ->
                    Text("Buffer ${mt.bufferedMs.toInt()} ms · output ${if (mt.outputPeakDB > -100) fmt(mt.outputPeakDB, 1) + " dBFS" else "silent"}",
                        style = Type.caption.merge(Digits))
                }
                if (s != null && s.sessions > 0) Text(
                    if (m.runningKind == EngineKind.FULL) "${s.sessions} app session(s) routed through the EQ" else "Attached to ${s.sessions} audio session(s)",
                    style = Type.caption)
                s?.unprocessedApps?.takeIf { it.isNotEmpty() }?.let {
                    Text("Playing without EQ (they don't allow capture): ${it.joinToString(", ")}", style = Type.caption.copy(color = Theme.orange))
                }
                m.fullFailure?.let { why ->
                    Text(why, style = Type.caption.copy(color = Theme.orange))
                    SmallAction("Try the Full engine again", AmxIcons.reset) { m.retryFull() }
                }
                if (m.stopped) SmallAction("Start", AmxIcons.power) { m.startAgain() }
            }

            // Full engine setup
            Text("FULL ENGINE SETUP", style = Type.sectionLabel, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SetupRow(setup.recordAudio, "Allow capturing audio",
                    "Android counts processing other apps' sound as recording. Nothing is recorded or saved.") {
                    if (!setup.recordAudio) Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) },
                        colors = ButtonDefaults.buttonColors(containerColor = Theme.accent, contentColor = Color.Black)) { Text("Allow") }
                }
                SetupRow(setup.dump, "Find the apps' audio (once, from a computer)",
                    "Lets Audiomaxxer see which apps are playing, so their own sound can be replaced by the EQ'd sound.") {
                    if (!setup.dump) CommandLine(SetupState.adbCommands(context.packageName)[0]) { copyText(context, it) }
                }
                SetupRow(setup.projectMedia, "Skip Android's prompt (optional, from a computer)",
                    "Without it, Android asks to allow screen recording each time the Full engine starts.") {
                    if (!setup.projectMedia) CommandLine(SetupState.adbCommands(context.packageName)[1]) { copyText(context, it) }
                }
                if (!setup.dump || !setup.projectMedia) Text(
                    "On the phone: Settings › About phone › tap Build number 7 times, then Settings › System › Developer options › USB debugging. " +
                        "Connect it to a computer with adb (Android platform tools) and run the command(s). They only need running again after reinstalling the app.",
                    style = Type.caption)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EngineOption(kind: EngineKind, title: String, badge: String, lines: List<String>) {
    val m = AppModel
    val sel = m.engineChoice == kind
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (sel) Theme.accent.copy(alpha = 0.10f) else Theme.panel, shape)
            .border(1.2.dp, if (sel) Theme.accent.copy(alpha = 0.7f) else Color.Transparent, shape)
            .clickable { m.chooseEngine(kind) }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(20.dp).border(2.dp, if (sel) Theme.accent else Theme.secondary, CircleShape), contentAlignment = Alignment.Center) {
                if (sel) Box(Modifier.size(10.dp).background(Theme.accent, CircleShape))
            }
            Text(title, style = Type.headline, color = Theme.primary)
            Text(badge, style = Type.caption2.copy(color = Theme.accent, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.background(Theme.accent.copy(alpha = 0.14f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp))
            Spacer(Modifier.weight(1f))
            if (m.runningKind == kind) Text("Running", style = Type.caption2.copy(color = Theme.green))
        }
        lines.forEach { Text("• $it", style = Type.footnote, color = Theme.secondary) }
    }
}

@Composable
private fun SetupRow(ok: Boolean, title: String, detail: String, action: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(24.dp).background(if (ok) Theme.green.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f), CircleShape),
            contentAlignment = Alignment.Center) {
            if (ok) Icon(AmxIcons.check, null, tint = Theme.green, modifier = Modifier.size(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = Type.subhead, fontWeight = FontWeight.Medium, color = Theme.primary)
            Text(detail, style = Type.caption)
            action()
        }
    }
}

@Composable
private fun CommandLine(cmd: String, copy: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(10.dp)).clickable { copy(cmd) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(cmd, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Theme.primary, modifier = Modifier.weight(1f))
        Icon(AmxIcons.copy, "Copy", tint = Theme.accent, modifier = Modifier.size(16.dp))
    }
}

// ---- AutoEq search ----

/** Search AutoEq's catalogue; [onChoose] gets the chosen headphone's correction as a layer. */
@Composable
fun AutoEqSearchSheet(onChoose: (EQLayer) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { AutoEqCatalog.load(context) }
    val results = remember(query, AutoEqCatalog.entries) { AutoEq.search(AutoEqCatalog.entries, query) }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()) {
        SheetTitle("Headphones", leading = "Cancel", onLeading = onCancel, trailing = null) {}
        OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Headphone model") },
            leadingIcon = { Icon(AmxIcons.search, null, Modifier.size(18.dp)) }, colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Spacer(Modifier.height(8.dp))
        if (AutoEqCatalog.loading && AutoEqCatalog.entries.isEmpty()) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Theme.accent)
            Spacer(Modifier.width(10.dp))
            Text("Loading catalogue…", color = Theme.secondary)
        }
        (AutoEqCatalog.error ?: error)?.let { Text(it, style = Type.footnote, color = Theme.red, modifier = Modifier.padding(16.dp)) }
        LazyColumn(Modifier.fillMaxSize()) {
            items(results, key = { it.id }) { e ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = fetching == null) {
                            fetching = e.id
                            scope.launch {
                                try {
                                    onChoose(AutoEqCatalog.preset(e))
                                } catch (ex: Exception) {
                                    error = "Could not load ${e.name}: ${ex.message}"
                                } finally {
                                    fetching = null
                                }
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, style = Type.body, color = Theme.primary)
                        Text(e.source, style = Type.caption)
                    }
                    if (fetching == e.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Theme.accent)
                }
                HorizontalDivider(Modifier.padding(start = 20.dp), color = Color.White.copy(alpha = 0.06f))
            }
        }
    }
}

// ---- Import ----

@Composable
fun ImportSheet(onImport: (List<EQBand>) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var text by remember {
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
        mutableStateOf(if (clip != null && "Fc" in clip) clip else "")
    }
    val parsed = remember(text) { AutoEq.parseParametric(text).bands }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding()) {
        SheetTitle("Import", leading = "Cancel", onLeading = onCancel, trailing = "Import", trailingEnabled = parsed.isNotEmpty()) {
            onImport(parsed.take(EQLayer.MAX_PARAMETRIC_BANDS))
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, colors = fieldColors(),
                textStyle = Type.footnote.copy(fontFamily = FontFamily.Monospace, color = Theme.primary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp))
            Text("Paste Equalizer APO / AutoEq ParametricEQ.txt lines, e.g.\nFilter 1: ON PK Fc 1000 Hz Gain -2.0 dB Q 1.41\n" +
                "The filters replace the parametric EQ's bands (up to ${EQLayer.MAX_PARAMETRIC_BANDS}).", style = Type.caption)
            Text("${parsed.size} filters found", style = Type.subhead, color = Theme.secondary)
        }
    }
}
