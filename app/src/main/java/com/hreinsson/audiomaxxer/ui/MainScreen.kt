package com.hreinsson.audiomaxxer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.LayerKind
import com.hreinsson.audiomaxxer.dsp.Premade

enum class Sheet { GROUPS, ENGINE, AUTO_EQ, IMPORT }

/** The EQ screen: the EQ dropdown, the gain, the selected EQ's graph (with the combined curve) and its controls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val m = AppModel
    var selectedLayerId by remember { mutableStateOf<String?>(null) }
    var selectedBand by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var loadingPremade by remember { mutableStateOf<Premade?>(null) }

    val active = m.active
    val layer = active.layers.firstOrNull { it.id == selectedLayerId } ?: active.layers[0]
    val off = m.bypass

    LaunchedEffect(m.activeId) { selectedLayerId = null; selectedBand = 0 }
    LaunchedEffect(layer.bands.size) { if (selectedBand > layer.bands.size - 1) selectedBand = maxOf(layer.bands.size - 1, 0) }

    fun select(id: String) {
        if (id == layer.id) return
        selectedLayerId = id
        selectedBand = 0
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Theme.background)
            .safeDrawingPadding()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Header(
            off = off,
            openEngine = { sheet = Sheet.ENGINE },
            openGroups = { sheet = Sheet.GROUPS },
            openImport = { sheet = Sheet.IMPORT },
            loadPremade = { loadingPremade = it },
        )
        Locked(off) {
            Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LayerPicker(layer, Modifier.weight(1f), ::select)
                if (layer.kind != LayerKind.CROSSFEED) PresetButtons(layer, Modifier.weight(1f))
            }
        }
        Locked(off) { PreGainBar() }
        Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(280.dp)) {
            Locked(off) {
                EQGraph(
                    layer = layer,
                    total = active.activeBands,
                    sampleRate = 48000.0,
                    bypassed = off,
                    selectedBand = selectedBand,
                    onSelectBand = { selectedBand = it },
                    onBandChange = { i, b -> m.updateLayer(layer.id) { l -> l.copy(bands = l.bands.mapIndexed { j, x -> if (j == i) b else x }) } },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // While the EQ is off, only the power button and this pill can be touched.
            androidx.compose.animation.AnimatedVisibility(off, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { m.turnEq(false) }
                        .padding(20.dp)
                        .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(AmxIcons.power, null, tint = Theme.primary, modifier = Modifier.size(15.dp))
                    Text("EQ off", style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.primary)
                }
            }
        }
        Locked(off, Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                EngineNotice { sheet = Sheet.ENGINE }
                val update: ((EQLayer) -> EQLayer) -> Unit = { f -> m.updateLayer(layer.id, f) }
                when (layer.kind) {
                    LayerKind.PARAMETRIC -> ParametricPanel(layer, selectedBand, { selectedBand = it }, update)
                    LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> GraphicPanel(layer, update)
                    LayerKind.AUTO_EQ -> AutoEqPanel(layer, choose = { sheet = Sheet.AUTO_EQ }, remove = { m.clearAutoEq() })
                    LayerKind.CROSSFEED -> CrossfeedPanel(layer, available = crossfeedAvailable(), openEngine = { sheet = Sheet.ENGINE }, update = update)
                }
            }
        }
    }

    loadingPremade?.let { p ->
        ConfirmDialog("Load ${p.name}?", "Replaces ${m.active.name}'s EQs, gain and crossfeed. This can't be undone.", "Load",
            destructive = false, onConfirm = { m.load(p); selectedLayerId = null; selectedBand = 0 }, onDismiss = { loadingPremade = null })
    }

    sheet?.let { s ->
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = Theme.background,
            dragHandle = null) {
            when (s) {
                Sheet.GROUPS -> GroupsSheet { sheet = null }
                Sheet.ENGINE -> EngineSheet { sheet = null }
                Sheet.AUTO_EQ -> AutoEqSearchSheet(onChoose = { m.setAutoEq(it); sheet = null }, onCancel = { sheet = null })
                Sheet.IMPORT -> ImportSheet(onImport = { bands ->
                    val id = m.active.layers[0].id
                    m.updateLayer(id) { it.copy(bands = bands) }
                    select(id)
                    selectedBand = 0
                    sheet = null
                }, onCancel = { sheet = null })
            }
        }
    }
}

/** Crossfeed runs in the Full engine only. */
fun crossfeedAvailable(): Boolean = (AppModel.runningKind ?: AppModel.wantedEngine) == EngineKind.FULL

/** Not touchable while the EQ is off. */
@Composable
private fun Locked(off: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        content()
        if (off) Box(Modifier.matchParentSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {})
    }
}

// ---- header ----

@Composable
private fun Header(off: Boolean, openEngine: () -> Unit, openGroups: () -> Unit, openImport: () -> Unit, loadPremade: (Premade) -> Unit) {
    val m = AppModel
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { StatusLine(openEngine) }
        val bg by animateColorAsState(if (off) Theme.panel else Theme.accent, label = "power")
        Box(
            Modifier
                .size(42.dp)
                .shadow(if (off) 0.dp else 8.dp, CircleShape, ambientColor = Theme.accent, spotColor = Theme.accent)
                .background(bg, CircleShape)
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    m.turnEq(!off)
                },
            contentAlignment = Alignment.Center,
        ) { Icon(AmxIcons.power, if (off) "EQ off" else "EQ on", tint = if (off) Theme.secondary else Color.Black, modifier = Modifier.size(19.dp)) }
        Box {
            Box(
                Modifier
                    .size(42.dp)
                    .background(Theme.panel, CircleShape)
                    .clickable(enabled = !off) { menu = true },
                contentAlignment = Alignment.Center,
            ) { Icon(AmxIcons.ellipsis, "More", tint = Theme.primary, modifier = Modifier.size(20.dp)) }
            DropdownMenu(menu, { menu = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(14.dp)) {
                DropdownMenuItem(
                    text = { Column { Text("Groups"); Text(m.active.name, style = Type.caption) } },
                    leadingIcon = { Icon(AmxIcons.stack, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; openGroups() })
                Premade.all.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, leadingIcon = { Icon(AmxIcons.wand, null, Modifier.size(20.dp)) },
                        onClick = { menu = false; loadPremade(p) })
                }
                DropdownMenuItem(
                    text = { Column { Text("Engine"); Text((m.runningKind ?: m.wantedEngine).label, style = Type.caption) } },
                    leadingIcon = { Icon(AmxIcons.engine, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; openEngine() })
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                // Equalizer APO / ParametricEQ.txt text, into the parametric EQ.
                DropdownMenuItem(text = { Text("Import") }, leadingIcon = { Icon(AmxIcons.import, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; openImport() })
            }
        }
    }
}

@Composable
fun StatusLine(onClick: () -> Unit) {
    val m = AppModel
    val s = m.status
    val (color, text) = when {
        m.stopped -> Theme.red to "Stopped · tap to start"
        m.runningKind == null && m.starting != null -> Theme.yellow to "Starting…"
        m.runningKind == null -> Theme.red to "Not running"
        s == null -> Theme.yellow to "Starting…"
        s.active && s.meters != null -> Theme.green to s.detail
        s.active -> Theme.green to s.detail
        else -> Theme.yellow to s.detail
    }
    Row(
        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
            if (m.stopped) m.startAgain() else onClick()
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).shadow(if (color == Theme.green) 3.dp else 0.dp, CircleShape, spotColor = color).background(color, CircleShape))
        Text(text, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Shown when the Full engine was chosen but isn't what's running. */
@Composable
private fun EngineNotice(open: () -> Unit) {
    val m = AppModel
    val why = when {
        m.engineChoice != EngineKind.FULL -> null
        m.fullFailure != null -> m.fullFailure
        !m.setup.fullReady -> "The Full engine needs a one-time setup."
        else -> null
    } ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .background(Theme.orange.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .clickable(onClick = open)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AmxIcons.warning, null, tint = Theme.orange, modifier = Modifier.size(18.dp))
        Text("$why Running the Simple engine meanwhile. Tap to set it up.", style = Type.footnote, color = Theme.orange)
    }
}

// ---- EQ dropdown ----

/** Which EQ is shown and edited: a dropdown with an on/off switch for each EQ. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LayerPicker(current: EQLayer, modifier: Modifier, select: (String) -> Unit) {
    val m = AppModel
    var open by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf<EQLayer?>(null) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(Theme.panelHighlight, CircleShape)
                .border(1.2.dp, Theme.accent.copy(alpha = 0.7f), CircleShape)
                .clickable { open = true }
                .padding(horizontal = 12.dp)
                .alpha(if (current.enabled) 1f else 0.5f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).then(if (current.enabled) Modifier.background(Theme.accent, CircleShape) else Modifier.border(1.5.dp, Theme.secondary, CircleShape)))
            Icon(AmxIcons.forKind(current.kind), null, tint = Theme.primary, modifier = Modifier.size(14.dp))
            Text(current.name, style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.primary, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(AmxIcons.chevronDown, null, tint = Theme.secondary, modifier = Modifier.size(11.dp).rotate(rot))
        }
        DropdownMenu(open, { open = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.width(290.dp).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                m.active.layers.forEach { l ->
                    val sel = l.id == current.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (sel) Theme.accent.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(12.dp))
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .combinedClickable(onLongClick = { resetting = l }) { select(l.id); open = false },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(AmxIcons.forKind(l.kind), null, tint = if (sel) Theme.accent else Theme.secondary, modifier = Modifier.size(20.dp))
                            Column {
                                Text(l.name, style = Type.body, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = Theme.primary.copy(alpha = if (l.enabled) 1f else 0.5f))
                                Text(layerDetail(l), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        MiniSwitch(l.enabled, { on -> m.updateLayer(l.id) { it.copy(enabled = on) } }, height = 48.dp)
                    }
                }
                Text("Long-press an EQ to reset it.", style = Type.caption2.copy(color = Theme.tertiary), modifier = Modifier.padding(12.dp, 4.dp))
            }
        }
    }
    resetting?.let { l ->
        if (l.kind == LayerKind.AUTO_EQ) {
            if (l.autoEq != null) ConfirmDialog("Remove the headphone?", "The AutoEq correction is removed from this group.", "Remove",
                onConfirm = { m.clearAutoEq() }, onDismiss = { resetting = null })
            else resetting = null
        } else {
            val msg = when (l.kind) {
                LayerKind.PARAMETRIC -> "All bands go back to the five flat starting bands. This can't be undone."
                LayerKind.CROSSFEED -> "Crossfeed goes back to BS2B default (700 Hz, 4.5 dB)."
                else -> "All bands go back to 0 dB. This can't be undone."
            }
            ConfirmDialog("Reset ${l.name}?", msg, "Reset", onConfirm = { m.updateLayer(l.id) { it.reset() } }, onDismiss = { resetting = null })
        }
    }
}

private fun layerDetail(l: EQLayer): String = when (l.kind) {
    LayerKind.PARAMETRIC -> "${l.bands.size} bands" + if (l.isFlat) " · flat" else ""
    LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> "${if (l.kind == LayerKind.GRAPHIC10) 10 else 32} bands" + if (l.isFlat) " · flat" else ""
    LayerKind.AUTO_EQ -> l.autoEq?.headphone ?: "No headphone chosen"
    LayerKind.CROSSFEED -> if (!crossfeedAvailable()) "Needs the Full engine"
    else "${l.crossfeedPreset.shortName} · ${l.crossfeedPreset.cutoffHz.toInt()} Hz, ${short(l.crossfeedPreset.levelDB)} dB"
}

// ---- gain ----

/** The gain slider and the distortion guard's switch. */
@Composable
private fun PreGainBar() {
    val m = AppModel
    val pre = m.active.preamp
    val haptics = LocalHapticFeedback.current
    val range = com.hreinsson.audiomaxxer.dsp.PreampSettings.gainRange
    val guarding = pre.distortionGuard && !m.bypass && m.guardDB > 0
    // The note on what the guard does, shown when it is switched on.
    var explaining by remember { mutableStateOf(false) }
    Row(
        Modifier
            .padding(horizontal = 14.dp)
            .fillMaxWidth()
            .height(48.dp)
            .background(Theme.panel, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.width(78.dp)) {
            Text("Gain", style = Type.caption)
            Text(dbText(pre.gainDB), style = Type.subhead.merge(Digits), fontWeight = FontWeight.SemiBold, color = Theme.primary)
        }
        SmallSlider((pre.gainDB - range.start) / (range.endInclusive - range.start), Theme.accent, Modifier.weight(1f)) { t ->
            val v = Snap.gain(range.start + t * (range.endInclusive - range.start), range, 0.5)
            if (v != m.active.preamp.gainDB) m.updateActive { it.copy(preamp = it.preamp.copy(gainDB = v)) }
        }
        val tint by animateColorAsState(when {
            guarding -> Theme.orange
            pre.distortionGuard -> Theme.accent
            else -> Theme.secondary
        }, label = "guard")
        Box(
            Modifier
                .size(36.dp)
                .background(Color.White.copy(alpha = 0.07f), CircleShape)
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    val on = !m.active.preamp.distortionGuard
                    m.updateActive { it.copy(preamp = it.preamp.copy(distortionGuard = on)) }
                    explaining = on
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (pre.distortionGuard) AmxIcons.shieldOn else AmxIcons.shieldOff, "Distortion guard", tint = tint, modifier = Modifier.size(17.dp))
            DropdownMenu(explaining, { explaining = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.width(280.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(AmxIcons.shieldOn, null, tint = Theme.accent, modifier = Modifier.size(16.dp))
                        Text("Distortion guard", style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.accent)
                    }
                    Text("Turns the bass down a little when it would distort badly. Your gain stays as set.",
                        style = Type.footnote, color = Theme.primary)
                }
            }
        }
    }
}
