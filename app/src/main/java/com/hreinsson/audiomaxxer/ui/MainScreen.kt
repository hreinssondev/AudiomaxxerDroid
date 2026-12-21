package com.hreinsson.audiomaxxer.ui

import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.Outputs
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.LayerKind
import kotlinx.coroutines.delay

enum class Sheet { SETUPS, HOW_TO_USE, ENGINE, AUTO_EQ, IMPORT }

/**
 * The EQ screen: Save setup | Setups for the output's setups, the gain, the selected EQ's graph
 * (with the combined curve), the EQ dropdown, and the selected EQ's controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen() {
    val m = AppModel
    var selectedLayerId by remember { mutableStateOf<String?>(null) }
    var selectedBand by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }

    val active = m.active
    val layer = active.layers.firstOrNull { it.id == selectedLayerId } ?: active.layers[0]
    val off = m.bypass

    // Another setup: back to its parametric EQ, unless it has the EQ being edited (the same
    // settings saved as a new setup keep their ids).
    LaunchedEffect(active.id, active.layers.map { it.id }) {
        if (active.layers.none { it.id == selectedLayerId }) { selectedLayerId = null; selectedBand = 0 }
    }
    LaunchedEffect(layer.bands.size) { if (selectedBand > layer.bands.size - 1) selectedBand = maxOf(layer.bands.size - 1, 0) }

    fun select(id: String) {
        if (id == layer.id) return
        selectedLayerId = id
        selectedBand = 0
    }

    // While the EQ is off, only the save, power and ⋯ buttons, Save setup | Setups, the "EQ off"
    // pill, the status line and the EQ dropdown can be touched.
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
            openSetups = { sheet = Sheet.SETUPS },
            openImport = { sheet = Sheet.IMPORT },
            openHowToUse = { sheet = Sheet.HOW_TO_USE },
        )
        ConfigButtons()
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
        // Stays usable while the EQ is off.
        LayerPicker(layer, ::select)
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

    sheet?.let { s ->
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = Theme.background,
            dragHandle = null) {
            when (s) {
                Sheet.SETUPS -> SetupsSheet { sheet = null }
                Sheet.HOW_TO_USE -> HowToUseSheet { sheet = null }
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
private fun CircleButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).background(Theme.panel, CircleShape).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Theme.primary, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun Header(off: Boolean, openEngine: () -> Unit, openSetups: () -> Unit, openImport: () -> Unit, openHowToUse: () -> Unit) {
    val m = AppModel
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { StatusLine(openEngine) }
        // Save: the Your setups page (⋯ → Setups), which saves over the checked setup or as a new one.
        CircleButton(AmxIcons.sliders, "Save", openSetups)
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
        // Usable while the EQ is off too.
        Box {
            CircleButton(AmxIcons.ellipsis, "More") { menu = true }
            DropdownMenu(menu, { menu = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(14.dp)) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("Setups")
                            outputsSubtitle().takeIf { it.isNotEmpty() }?.let { Text(it, style = Type.caption) }
                        }
                    },
                    leadingIcon = { Icon(AmxIcons.speaker, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; openSetups() })
                // Replaces Pre-made 1 (Premade and AppModel.load stay, unused).
                DropdownMenuItem(text = { Text("How to use") }, leadingIcon = { Icon(AmxIcons.info, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; openHowToUse() })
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

/** "1 · Headphones", or "Not saved for Headphones". */
private fun outputsSubtitle(): String {
    val m = AppModel
    m.currentOutput?.let { return "${it.active.name} · ${it.name}" }
    return if (m.outputUID.isEmpty()) "" else "Not saved for ${m.outputName}"
}

// ---- status ----

/**
 * What the engine is doing. Stopped: a pulsing yellow pill that starts it. Running: tap for
 * Change Output, the engine and Stop.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StatusLine(openEngine: () -> Unit) {
    val m = AppModel
    if (m.stopped) {
        StartCallout { m.startAgain() }
        return
    }
    val s = m.status
    val (color, text) = when {
        m.runningKind == null && m.starting != null -> Theme.yellow to "Starting…"
        m.runningKind == null -> Theme.red to "Not running"
        s == null -> Theme.yellow to "Starting…"
        s.active -> Theme.green to s.detail
        else -> Theme.yellow to s.detail
    }
    val running = m.runningKind != null && s != null
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (running) menu = true else openEngine()
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).shadow(if (color == Theme.green) 3.dp else 0.dp, CircleShape, spotColor = color).background(color, CircleShape))
            // A changed text starts over at its beginning.
            key(text) {
                Text(text, style = Type.caption, maxLines = 1, modifier = Modifier.weight(1f, fill = false).basicMarquee(initialDelayMillis = 1500))
            }
            if (running) Icon(AmxIcons.chevronDown, null, tint = Theme.accent, modifier = Modifier.size(10.dp))
        }
        if (running) OutputMenu(menu, { menu = false }, openEngine)
    }
}

/** The status line's menu: Change Output (the Full engine plays where it is told), the engine, Stop. */
@Composable
private fun OutputMenu(open: Boolean, close: () -> Unit, openEngine: () -> Unit) {
    val m = AppModel
    val context = LocalContext.current
    DropdownMenu(open, close, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(14.dp)) {
        if (m.choosesOutput) {
            val choices = remember(open) { Outputs.choices(context) }
            val playing = m.status?.deviceId ?: 0
            Text("CHANGE OUTPUT", style = Type.sectionLabel, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            choices.forEach { c ->
                val on = c.id == playing
                DropdownMenuItem(
                    text = { Text(c.name, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) },
                    leadingIcon = { Icon(outputIcon(c.type), null, Modifier.size(20.dp)) },
                    trailingIcon = { if (on) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(18.dp)) },
                    onClick = { close(); m.playOn(c.id) })
            }
        }
        DropdownMenuItem(
            text = {
                Column {
                    Text(if (m.choosesOutput) "Other device…" else "Change output…")
                    Text("Android's output switcher", style = Type.caption)
                }
            },
            leadingIcon = { Icon(AmxIcons.speaker, null, Modifier.size(20.dp)) },
            onClick = { close(); m.playOn(0); openOutputSwitcher(context) })
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        DropdownMenuItem(
            text = { Column { Text("Engine"); Text((m.runningKind ?: m.wantedEngine).label, style = Type.caption) } },
            leadingIcon = { Icon(AmxIcons.engine, null, Modifier.size(20.dp)) },
            onClick = { close(); openEngine() })
        DropdownMenuItem(
            text = { Column { Text("Stop Audiomaxxer"); Text("Apps play without the EQ", style = Type.caption) } },
            leadingIcon = { Icon(AmxIcons.stop, null, Modifier.size(20.dp)) },
            onClick = { close(); m.stop() })
    }
}

private fun outputIcon(type: Int): ImageVector = when (OutputKind.ofType(type)) {
    OutputKind.BLUETOOTH -> AmxIcons.bluetooth
    OutputKind.WIRED -> AmxIcons.headphones
    OutputKind.USB -> AmxIcons.usb
    OutputKind.SPEAKER, OutputKind.OTHER -> AmxIcons.speaker
}

/** Android's output switcher (Android 14+), else the Bluetooth settings. */
private fun openOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= 34 && runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)) return
    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Stopped: a pulsing yellow pill the height of the header's buttons, with a "!" and "Tap to start Audiomaxxer". */
@Composable
private fun StartCallout(onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val lit by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "lit")
    val shape = RoundedCornerShape(21.dp)
    Row(
        Modifier
            .graphicsLayer { val k = 0.98f + 0.05f * lit; scaleX = k; scaleY = k }
            .background(AlertYellow.copy(alpha = 0.12f + 0.14f * lit), shape)
            .border(1.2.dp, AlertYellow.copy(alpha = 0.6f + 0.4f * lit), shape)
            .clip(shape)
            .clickable(onClick = onClick)
            .heightIn(min = 42.dp)
            .padding(start = 8.dp, end = 11.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(20.dp).background(AlertYellow, CircleShape), contentAlignment = Alignment.Center) {
            Text("!", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Theme.background)
        }
        Text(
            buildAnnotatedString {
                append("Tap to start\n")
                withStyle(SpanStyle(color = AlertLight)) { append("Audiomaxxer") }
            },
            style = Type.footnote, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2,
        )
    }
}

private val AlertYellow = Color(0.80f, 0.60f, 0.05f)
/** For text on the dark background. */
private val AlertLight = Color(1.0f, 0.83f, 0.30f)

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

private const val TIP = "Enable one or more filters at a time! They get combined as one curve at the output."

/**
 * Which EQ is shown and edited: a dropdown with an on/off switch for each EQ, the whole row wide.
 * While the selected EQ is off, an off switch takes the place of its dot and icon. On the first
 * launch it opens by itself.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LayerPicker(current: EQLayer, select: (String) -> Unit) {
    val m = AppModel
    var open by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf<EQLayer?>(null) }
    var tip by remember { mutableStateOf(false) }
    // Screen y of the dropdown and of the open menu: the menu opens below the dropdown, or above
    // it when there isn't room below.
    var dropdownY by remember { mutableFloatStateOf(0f) }
    var menuY by remember { mutableFloatStateOf(0f) }
    val rot by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    LaunchedEffect(Unit) {
        // First launch: show what can be switched on, once.
        if (!m.firstLaunch || m.introDropdownShown) return@LaunchedEffect
        m.introDropdownShown = true
        delay(600)
        open = true
    }
    fun switched() {
        if (!m.firstLaunch || m.introTipShown) return
        m.introTipShown = true
        tip = true
    }
    Box(Modifier.padding(horizontal = 14.dp).onGloballyPositioned { dropdownY = it.positionOnScreen().y }) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
                .background(Theme.panelHighlight, CircleShape)
                .border(1.2.dp, Theme.accent.copy(alpha = 0.7f), CircleShape)
                .clip(CircleShape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!current.enabled) Box(Modifier.padding(start = 4.dp)) {
                MiniSwitch(false, { on -> m.updateLayer(current.id) { it.copy(enabled = on) } })
            }
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable { open = true }
                    .padding(start = if (current.enabled) 12.dp else 2.dp, end = 12.dp)
                    .alpha(if (current.enabled) 1f else 0.5f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (current.enabled) {
                    Box(Modifier.size(7.dp).background(Theme.accent, CircleShape))
                    Icon(AmxIcons.forKind(current.kind), null, tint = Theme.primary, modifier = Modifier.size(14.dp))
                }
                Text(current.name, style = Type.subhead, fontWeight = FontWeight.SemiBold, color = Theme.primary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(AmxIcons.chevronDown, null, tint = Theme.secondary, modifier = Modifier.size(11.dp).rotate(rot))
            }
        }
        DropdownMenu(open, { open = false }, containerColor = Color(0.15f, 0.15f, 0.16f), shape = RoundedCornerShape(16.dp)) {
            Column(
                Modifier.width(290.dp).padding(horizontal = 8.dp).onGloballyPositioned { menuY = it.positionOnScreen().y },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                        MiniSwitch(l.enabled, { on -> m.updateLayer(l.id) { it.copy(enabled = on) }; switched() }, height = 48.dp)
                    }
                }
                Text("Long-press an EQ to reset it.", style = Type.caption2.copy(color = Theme.tertiary), modifier = Modifier.padding(12.dp, 4.dp))
            }
        }
        // The first-launch tip: next to the dropdown on the side away from the menu, outside the
        // menu (as on iOS, where the menu opens below and the tip sits over the graph's bottom
        // edge). It goes when the menu closes.
        if (tip && open) {
            val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
            val below = menuY < dropdownY
            Popup(popupPositionProvider = remember(gap, below) { BesideAnchor(gap, below) }, properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
                FirstLaunchTip()
            }
        }
    }
    LaunchedEffect(open) { if (!open) tip = false }
    resetting?.let { l ->
        if (l.kind == LayerKind.AUTO_EQ) {
            if (l.autoEq != null) ConfirmDialog("Remove the headphone?", "The AutoEq correction is removed from the settings in use.", "Remove",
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

/** Places a popup [gap] px above its anchor, or below it ([below]), left edges lined up (as the menu's). */
private class BesideAnchor(private val gap: Int, private val below: Boolean) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(anchorBounds.left, if (below) anchorBounds.bottom + gap else anchorBounds.top - gap - popupContentSize.height)
}

/**
 * The first-launch tip: the EQs add up. Shown above the EQ dropdown's menu, over the graph, so it
 * is opaque; the menu's width. A tap outside the menu closes the menu, and the tip with it.
 */
@Composable
private fun FirstLaunchTip() {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .width(290.dp)
            .shadow(10.dp, shape)
            .background(Theme.background, shape)
            .background(Theme.accent.copy(alpha = 0.14f), shape)
            .border(1.dp, Theme.accent.copy(alpha = 0.5f), shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AmxIcons.info, null, tint = Theme.accent, modifier = Modifier.size(17.dp))
        Text(TIP, style = Type.footnote, color = Theme.primary)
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
