package com.hreinsson.audiomaxxer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hreinsson.audiomaxxer.dsp.CrossfeedPreset
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.FilterType
import com.hreinsson.audiomaxxer.dsp.LayerKind
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

// ---- small building blocks ----

/** A compact on/off switch (34 × 20) with a taller tap area. */
@Composable
fun MiniSwitch(isOn: Boolean, onChange: (Boolean) -> Unit, tint: Color = Theme.accent, height: Dp = 36.dp, enabled: Boolean = true) {
    val haptics = LocalHapticFeedback.current
    val bg by animateColorAsState(if (isOn) tint else Color.White.copy(alpha = 0.18f), label = "switch")
    val x by animateFloatAsState(if (isOn) 1f else 0f, label = "knob")
    Box(
        Modifier
            .height(height)
            .width(42.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onChange(!isOn)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp, 20.dp).background(bg, CircleShape)) {
            Box(Modifier.padding(2.dp).offset(x = 14.dp * x).size(16.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

/** A small text button with an icon, like the iOS "Reset" / "Remove" buttons. */
@Composable
fun SmallAction(text: String, icon: ImageVector?, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    val color = when {
        !enabled -> Theme.tertiary
        destructive -> Theme.red
        else -> Theme.accent
    }
    Row(
        Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Text(text, style = Type.footnote, color = color)
    }
}

/** Calls [action] at once, then repeats it while held. */
fun Modifier.repeatingClick(action: () -> Unit): Modifier = pointerInput(Unit) {
    coroutineScope {
        awaitEachGesture {
            awaitFirstDown()
            action()
            val job = launch {
                delay(400)
                while (isActive) {
                    action()
                    delay(70)
                }
            }
            waitForUpOrCancellation()
            job.cancel()
        }
    }
}

@Composable
fun ConfirmDialog(title: String, message: String, confirm: String, destructive: Boolean = true, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message, color = Theme.secondary) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm, color = if (destructive) Theme.red else Theme.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        containerColor = Color(0.13f, 0.13f, 0.14f),
    )
}

// ---- Parametric ----

@Composable
fun ParametricPanel(layer: EQLayer, selectedBand: Int, onSelect: (Int) -> Unit, update: ((EQLayer) -> EQLayer) -> Unit) {
    var confirmReset by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BandStrip(layer, selectedBand, onSelect, update)
        layer.bands.getOrNull(selectedBand)?.let { band ->
            BandCard(band, selectedBand, canDelete = layer.bands.size > 1,
                onChange = { nb -> update { l -> l.copy(bands = l.bands.mapIndexed { i, b -> if (i == selectedBand) nb else b }) } },
                onDelete = {
                    update { l -> l.copy(bands = l.bands.filterIndexed { i, _ -> i != selectedBand }) }
                    onSelect(max(0, minOf(selectedBand, layer.bands.size - 2)))
                })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.End) {
            SmallAction("Reset", AmxIcons.reset, enabled = !isDefault(layer)) { confirmReset = true }
        }
    }
    if (confirmReset) ConfirmDialog("Reset the parametric EQ?", "All bands go back to the five flat starting bands. This can't be undone.",
        "Reset", onConfirm = { update { it.reset() }; onSelect(0) }, onDismiss = { confirmReset = false })
}

private fun isDefault(layer: EQLayer): Boolean {
    val d = EQLayer.defaultParametricBands()
    return layer.bands.size == d.size && layer.bands.zip(d).all { (a, b) ->
        a.type == b.type && a.frequency == b.frequency && a.gain == b.gain && a.q == b.q && a.enabled == b.enabled
    }
}

/** A frequency for a new band, in the widest gap between the existing ones. */
private fun freeFrequency(layer: EQLayer): Double {
    val logs = (listOf(20.0, 20000.0) + layer.bands.map { it.frequency }).map { ln(it) }.sorted()
    var gap = 0.0
    var mid = ln(1000.0)
    for (i in 0 until logs.size - 1) {
        if (logs[i + 1] - logs[i] > gap) { gap = logs[i + 1] - logs[i]; mid = (logs[i] + logs[i + 1]) / 2 }
    }
    return Snap.frequency(kotlin.math.exp(mid))
}

/** Band buttons sharing the width up to the + button; scrolls once they no longer fit. */
@Composable
private fun BandStrip(layer: EQLayer, selected: Int, onSelect: (Int) -> Unit, update: ((EQLayer) -> EQLayer) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        BoxWithConstraints(Modifier.weight(1f).height(52.dp)) {
            val n = max(layer.bands.size, 1)
            val fit = (maxWidth - 6.dp * (n - 1)) / n
            val w = if (fit < 46.dp) 46.dp else fit
            val scroll = rememberScrollState()
            LaunchedEffect(layer.bands.size) { if (fit < 46.dp) scroll.animateScrollTo(scroll.maxValue) }
            Row(Modifier.horizontalScroll(scroll, enabled = fit < 46.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                layer.bands.forEachIndexed { i, b ->
                    BandChip(i, b, i == selected, w,
                        onTap = { if (i != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onSelect(i) },
                        onToggle = { on -> update { l -> l.copy(bands = l.bands.mapIndexed { j, x -> if (j == i) x.copy(enabled = on) else x }) } })
                }
            }
        }
        if (layer.bands.size < EQLayer.MAX_PARAMETRIC_BANDS) {
            Box(
                Modifier
                    .size(44.dp, 52.dp)
                    .background(Theme.panel, RoundedCornerShape(14.dp))
                    .clickable {
                        val f = freeFrequency(layer)
                        update { l -> l.copy(bands = l.bands + EQBand(type = FilterType.PEAK, frequency = f, gain = 0.0, q = 1.0)) }
                        onSelect(layer.bands.size)
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(AmxIcons.plus, "Add band", tint = Theme.primary, modifier = Modifier.size(18.dp)) }
        }
    }
}

/** Number and frequency. On the selected band the number turns into its on/off switch. */
@Composable
private fun BandChip(i: Int, b: EQBand, sel: Boolean, width: Dp, onTap: () -> Unit, onToggle: (Boolean) -> Unit) {
    val color = if (b.enabled) Theme.band(i) else Color.Gray
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .size(width, 52.dp)
            .background(if (sel) Theme.panelHighlight else Theme.panel, shape)
            .then(if (sel) Modifier.border(1.5.dp, color.copy(alpha = 0.9f), shape) else Modifier)
            .clickable(enabled = !sel, onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (sel) {
            MiniSwitch(b.enabled, onToggle, tint = Theme.band(i), height = 24.dp)
        } else {
            Box(Modifier.size(24.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black.copy(alpha = 0.8f))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(freqShort(b.frequency), style = Type.caption2.merge(Digits),
            color = if (sel) Theme.primary.copy(alpha = if (b.enabled) 1f else 0.5f) else Theme.secondary)
    }
}

@Composable
fun BandCard(band: EQBand, index: Int, canDelete: Boolean, onChange: (EQBand) -> Unit, onDelete: () -> Unit) {
    val color = Theme.band(index)
    Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FilterTypePicker(band.type, color) { onChange(band.copy(type = it)) }
        ParamSlider("Q", band.q, EQBand.qRange, logScale = true, text = fmt(band.q), tint = color,
            nudge = { v, d -> Snap.q(v * 1.05.pow(d)) }, snap = Snap::q) { onChange(band.copy(q = it)) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmallAction("Flat", AmxIcons.minus, enabled = band.type.hasGain && band.gain != 0.0) { onChange(band.copy(gain = 0.0)) }
            Spacer(Modifier.weight(1f))
            if (canDelete) SmallAction("Remove band", AmxIcons.trash, destructive = true, onClick = onDelete)
        }
    }
}

@Composable
fun FilterTypePicker(type: FilterType, tint: Color, onPick: (FilterType) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterType.entries.forEach { t ->
            val sel = t == type
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp)
                    .background(if (sel) tint.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f), shape)
                    .then(if (sel) Modifier.border(1.dp, tint.copy(alpha = 0.6f), shape) else Modifier)
                    .clickable {
                        if (!sel) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onPick(t)
                    }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                FilterShapeIcon(t, if (sel) tint else Theme.secondary, Modifier.size(34.dp, 16.dp))
                Text(t.shortLabel, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = if (sel) tint else Theme.secondary, maxLines = 1)
            }
        }
    }
}

/** Label, value, and a slider between − and + buttons (hold to repeat). */
@Composable
fun ParamSlider(
    title: String, value: Double, range: ClosedFloatingPointRange<Double>, logScale: Boolean, text: String, tint: Color,
    nudge: (Double, Int) -> Double, snap: (Double) -> Double, onChange: (Double) -> Unit,
) {
    val current by rememberUpdatedState(value)
    val set by rememberUpdatedState(onChange)
    fun step(d: Int) = set(nudge(current, d).coerceIn(range))
    val lo = range.start; val hi = range.endInclusive
    val position = value.coerceIn(range).let { v -> if (logScale) ln(v / lo) / ln(hi / lo) else (v - lo) / (hi - lo) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, style = Type.subhead, color = Theme.secondary)
            Spacer(Modifier.weight(1f))
            Text(text, style = Type.subhead.merge(Digits), fontWeight = FontWeight.SemiBold, color = Theme.primary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepButton(AmxIcons.minus) { step(-1) }
            SmallSlider(position, tint, Modifier.weight(1f)) { t ->
                val v = if (logScale) lo * (hi / lo).pow(t) else lo + t * (hi - lo)
                set(snap(v))
            }
            StepButton(AmxIcons.plus) { step(1) }
        }
    }
}

@Composable
private fun StepButton(icon: ImageVector, action: () -> Unit) {
    val act by rememberUpdatedState(action)
    Box(
        Modifier
            .size(30.dp)
            .background(Color.White.copy(alpha = 0.07f), CircleShape)
            .repeatingClick { act() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Theme.primary, modifier = Modifier.size(13.dp)) }
}

/**
 * A slider with a small round thumb. Drag anywhere on it: the value moves with the finger from
 * where it was, so a touch alone never jumps it. [value] is 0…1.
 */
@Composable
fun SmallSlider(value: Double, tint: Color, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    val current by rememberUpdatedState(value)
    val set by rememberUpdatedState(onChange)
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    BoxWithConstraints(modifier.height(30.dp)) {
        val thumb = 18.dp
        val wPx = with(density) { (maxWidth - thumb).toPx() }.coerceAtLeast(1f)
        var start by remember { mutableStateOf(0.0) }
        var acc by remember { mutableStateOf(0f) }
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { start = current; acc = 0f; dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, dx ->
                        change.consume()
                        acc += dx
                        set((start + acc / wPx).coerceIn(0.0, 1.0))
                    }
                },
        ) {
            val x = with(density) { (wPx * value.coerceIn(0.0, 1.0).toFloat()).toDp() }
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.12f), CircleShape))
            Box(Modifier.align(Alignment.CenterStart).width(x + thumb / 2).height(4.dp).background(tint, CircleShape))
            Box(Modifier.align(Alignment.CenterStart).offset(x = x).size(thumb).scale(if (dragging) 1.25f else 1f)
                .shadow(2.dp, CircleShape).background(Color.White, CircleShape))
        }
    }
}

// ---- Graphic ----

@Composable
fun GraphicPanel(layer: EQLayer, update: ((EQLayer) -> EQLayer) -> Unit) {
    var confirmReset by remember { mutableStateOf(false) }
    val n = layer.kind.graphicFrequencies.size
    val rows = if (n > 16) listOf(0 until n / 2, n / 2 until n) else listOf(0 until n)
    Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Compact, close to the card's top, so the faders sit higher: 10 dp up, 16 dp less room.
        Row(Modifier.pullUp(top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("BANDS", style = Type.sectionLabel)
            Spacer(Modifier.weight(1f))
            GraphicSizePicker(layer.kind) { k -> update { it.withGraphicKind(k) } }
        }
        rows.forEach { row ->
            Row(verticalAlignment = Alignment.Bottom) {
                row.forEach { i -> Fader(layer, i, compact = rows.size > 1, update = update, modifier = Modifier.weight(1f)) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Use the faders. ±12 dB.", style = Type.caption)
            Spacer(Modifier.weight(1f))
            SmallAction("Reset", AmxIcons.reset, enabled = !layer.isFlat) { confirmReset = true }
        }
    }
    if (confirmReset) ConfirmDialog("Reset the graphic EQ?", "All bands go back to 0 dB. This can't be undone.", "Reset",
        onConfirm = { update { it.reset() } }, onDismiss = { confirmReset = false })
}

@Composable
private fun Fader(layer: EQLayer, i: Int, compact: Boolean, update: ((EQLayer) -> EQLayer) -> Unit, modifier: Modifier) {
    val f = layer.kind.graphicFrequencies[i]
    val g = layer.gains.getOrNull(i) ?: 0.0
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!compact) Text(String.format(java.util.Locale.US, "%+.1f", g), fontSize = 9.sp, fontWeight = FontWeight.Medium,
            style = Digits, color = if (abs(g) < 0.05) Theme.secondary else Theme.primary)
        VerticalSlider(g, LayerKind.graphicRange, knob = if (compact) 14.dp else 20.dp,
            modifier = Modifier.height(if (compact) 110.dp else 150.dp).fillMaxWidth()) { v ->
            update { l -> l.copy(gains = l.gains.mapIndexed { j, x -> if (j == i) v else x }) }
        }
        Text(freqShort(f), fontSize = if (compact) 7.5.sp else 9.sp, fontWeight = FontWeight.Medium, color = Theme.secondary, maxLines = 1, softWrap = false)
    }
}

@Composable
fun VerticalSlider(value: Double, range: ClosedFloatingPointRange<Double>, knob: Dp, modifier: Modifier, onChange: (Double) -> Unit) {
    val set by rememberUpdatedState(onChange)
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val kPx = with(density) { knob.toPx() }
        val hPx = (with(density) { maxHeight.toPx() } - kPx).coerceAtLeast(1f)
        fun valueAt(y: Float): Double {
            val t = 1 - ((y - kPx / 2) / hPx).coerceIn(0f, 1f)
            return Snap.gain(range.start + t * (range.endInclusive - range.start), range, 0.5)
        }
        val t = ((value - range.start) / (range.endInclusive - range.start)).toFloat()
        val y = kPx / 2 + hPx * (1 - t)
        val mid = kPx / 2 + hPx / 2
        val track = maxHeight - knob
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        set(valueAt(down.position.y))
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            set(valueAt(c.position.y))
                        }
                    }
                },
        ) {
            with(density) {
                Box(Modifier.align(Alignment.TopCenter).padding(vertical = knob / 2).width(3.dp).height(track)
                    .background(Color.White.copy(alpha = 0.08f), CircleShape))
                Box(Modifier.align(Alignment.TopCenter).offset(y = minOf(y, mid).toDp()).width(3.dp).height(abs(y - mid).toDp())
                    .background(Theme.accent))
                Box(Modifier.align(Alignment.TopCenter).offset(y = (y - kPx / 2).toDp()).size(knob)
                    .background(Color(0.92f, 0.92f, 0.92f), CircleShape).border(2.dp, Theme.accent, CircleShape))
            }
        }
    }
}

/** "10 | 32" for the graphic EQ. */
@Composable
fun GraphicSizePicker(kind: LayerKind, onPick: (LayerKind) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(Modifier.background(Color.White.copy(alpha = 0.07f), CircleShape).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(LayerKind.GRAPHIC10, LayerKind.GRAPHIC32).forEach { k ->
            val on = kind == k
            Box(
                Modifier
                    .size(32.dp, 20.dp)
                    .background(if (on) Theme.accent else Color.Transparent, CircleShape)
                    .clickable { if (!on) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onPick(k) } },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (k == LayerKind.GRAPHIC10) "10" else "32", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    color = if (on) Color.Black else Theme.secondary, style = Digits)
            }
        }
    }
}

/** Negative padding: draws [top] higher and takes [top] + [bottom] less height. */
private fun Modifier.pullUp(top: Dp, bottom: Dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, maxOf(p.height - (top + bottom).roundToPx(), 0)) { p.place(0, -top.roundToPx()) }
}

// ---- AutoEq ----

@Composable
fun AutoEqPanel(layer: EQLayer, choose: () -> Unit, remove: () -> Unit) {
    val a = layer.autoEq
    if (a != null) {
        Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(AmxIcons.headphones, null, tint = Theme.accent, modifier = Modifier.size(28.dp))
                Column {
                    Text(a.headphone, style = Type.headline, color = Theme.primary)
                    Text("Measured by ${a.source} · file preamp ${dbText(a.filePreampDB)}", style = Type.caption)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                SmallAction("Other headphone", AmxIcons.search, onClick = choose)
                Spacer(Modifier.weight(1f))
                SmallAction("Remove", AmxIcons.xCircle, destructive = true, onClick = remove)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { layer.bands.forEach { BandSummary(it) } }
            Text("The Gain slider sets the gain for all EQs together; the file’s preamp is only shown for reference.", style = Type.caption)
        }
    } else {
        Column(Modifier.card(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(AmxIcons.headphones, null, tint = Theme.accent, modifier = Modifier.padding(top = 6.dp).size(38.dp))
            Text("Correct your headphones", style = Type.headline, color = Theme.primary)
            Text("AutoEq brings your headphone to a neutral target. More than 8,000 models, measured by oratory1990, crinacle, Rtings and others.",
                style = Type.subhead, color = Theme.secondary, textAlign = TextAlign.Center)
            Button(onClick = choose, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(top = 4.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Theme.accent, contentColor = Color.Black)) {
                Icon(AmxIcons.search, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Choose your headphone", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun BandSummary(band: EQBand) {
    Row(Modifier.alpha(if (band.enabled) 1f else 0.4f), verticalAlignment = Alignment.CenterVertically) {
        Text(band.type.shortLabel, style = Type.footnote, color = Theme.primary, modifier = Modifier.width(76.dp))
        Text(freq(band.frequency), style = Type.footnote.merge(Digits), color = Theme.primary, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
        Text(if (band.type.hasGain) dbText(band.gain) else "", style = Type.footnote.merge(Digits), color = Theme.primary, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
        Spacer(Modifier.weight(1f))
        Text("Q ${fmt(band.q)}", style = Type.footnote.merge(Digits), color = Theme.secondary)
    }
}

// ---- Crossfeed ----

/** BS2B crossfeed, set up like the Luxsin X8's in EQmaster: a switch and one of three types. */
@Composable
fun CrossfeedPanel(layer: EQLayer, available: Boolean, openEngine: () -> Unit, update: ((EQLayer) -> EQLayer) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!available) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Theme.orange.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .clickable(onClick = openEngine)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(AmxIcons.warning, null, tint = Theme.orange, modifier = Modifier.size(18.dp))
                Text("Needs the Full engine. The Simple engine can't feed one channel into the other. Tap to see the engines.",
                    style = Type.footnote, color = Theme.orange)
            }
        }
        Column(Modifier.alpha(if (available) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Crossfeed", style = Type.subhead, color = Theme.primary)
                    Text("Feeds some of each channel to the other ear, as speakers do", style = Type.caption)
                }
                Switch(layer.enabled, { on -> update { it.copy(enabled = on) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = Theme.accent, checkedThumbColor = Color.White))
            }
            Column(Modifier.alpha(if (layer.enabled) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TYPE", style = Type.sectionLabel)
                CrossfeedPreset.entries.forEach { p ->
                    val sel = p == layer.crossfeedPreset
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .background(if (sel) Theme.accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f), shape)
                            .then(if (sel) Modifier.border(BorderStroke(1.dp, Theme.accent.copy(alpha = 0.6f)), shape) else Modifier)
                            .clickable(enabled = layer.enabled) {
                                if (!sel) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                update { it.copy(crossfeed = p) }
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.label, style = Type.subhead, color = if (sel) Theme.accent else Theme.primary, modifier = Modifier.weight(1f))
                        if (sel) Icon(AmxIcons.check, null, tint = Theme.accent, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Text("BS2B: the other channel's bass reaches each ear, lowered by the level shown and rolled off above the cut-off frequency. Relax is the strongest.",
                style = Type.caption)
        }
    }
}
