package com.hreinsson.audiomaxxer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQCurve
import com.hreinsson.audiomaxxer.dsp.EQLayer
import com.hreinsson.audiomaxxer.dsp.LayerKind
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Maps frequency (log, 20 Hz–20 kHz) and gain (linear, ±RANGE) to the plot area, in px. */
private class GraphGeometry(val size: Size, density: Float) {
    val plot = Rect(18 * density, 16 * density, size.width - 18 * density, size.height - 22 * density)

    fun x(f: Double): Float = plot.left + (ln(f / 20) / ln(1000.0)).toFloat() * plot.width
    fun f(x: Float): Double = 20 * 1000.0.pow(((x - plot.left) / plot.width).toDouble())
    fun y(db: Double): Float = plot.top + (0.5 - db.coerceIn(-RANGE, RANGE) / (2 * RANGE)).toFloat() * plot.height
    fun db(y: Float): Double = (0.5 - ((y - plot.top) / plot.height).toDouble()) * 2 * RANGE

    fun curve(bands: List<EQBand>, sampleRate: Double, count: Int = 220): Path {
        val p = Path()
        EQCurve(bands, sampleRate).points(count).forEachIndexed { i, (f, db) ->
            if (i == 0) p.moveTo(x(f), y(db)) else p.lineTo(x(f), y(db))
        }
        return p
    }

    /** [curve] closed down to the 0 dB line, for fills. */
    fun filled(bands: List<EQBand>, sampleRate: Double, count: Int = 220): Path {
        val p = curve(bands, sampleRate, count)
        p.lineTo(plot.right, y(0.0))
        p.lineTo(plot.left, y(0.0))
        p.close()
        return p
    }

    companion object {
        const val RANGE = 18.0
        val gridF = listOf(20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 90.0, 100.0, 200.0, 300.0, 400.0, 500.0, 600.0,
            700.0, 800.0, 900.0, 1000.0, 2000.0, 3000.0, 4000.0, 5000.0, 6000.0, 7000.0, 8000.0, 9000.0, 10000.0, 20000.0)
        val majorF = setOf(100.0, 1000.0, 10000.0)
        val labelF = listOf(50.0 to "50", 100.0 to "100", 200.0 to "200", 500.0 to "500", 1000.0 to "1k",
            2000.0 to "2k", 5000.0 to "5k", 10000.0 to "10k")
    }
}

/**
 * The big frequency-response graph. Parametric: drag a numbered point to move its band
 * (left/right = frequency, up/down = gain), pinch to change its Q. Graphic and AutoEq layers are
 * shown but not edited here (graphic bands are set with the faders).
 */
@Composable
fun EQGraph(
    layer: EQLayer,
    /** All enabled EQs together; drawn as a dashed white line on top. */
    total: List<EQBand>,
    sampleRate: Double,
    bypassed: Boolean,
    selectedBand: Int,
    onSelectBand: (Int) -> Unit,
    onBandChange: (Int, EQBand) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    var readout by remember { mutableStateOf<String?>(null) }
    val haptics = LocalHapticFeedback.current
    val currentLayer by rememberUpdatedState(layer)
    val currentSelected by rememberUpdatedState(selectedBand)
    val select by rememberUpdatedState(onSelectBand)
    val change by rememberUpdatedState(onBandChange)

    fun bandReadout(l: EQLayer, i: Int): String {
        val b = l.bands.getOrNull(i) ?: return ""
        // The gain is shown in the top right corner.
        return "${i + 1}  ${b.type.shortLabel}   ${freq(b.frequency)}   Q ${fmt(b.q)}"
    }

    Box(modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val l0 = currentLayer
                        if (l0.kind != LayerKind.PARAMETRIC) return@awaitEachGesture
                        val geo = GraphGeometry(Size(size.width.toFloat(), size.height.toFloat()), density)
                        fun point(b: EQBand) = Offset(geo.x(b.frequency), geo.y(if (b.type.hasGain) b.gain else 0.0))
                        fun dist(i: Int): Float = (point(l0.bands[i]) - down.position).getDistance()
                        // The selected band wins ties, so overlapping points stay reachable.
                        val target = l0.bands.indices.minByOrNull { dist(it) - if (it == currentSelected) 6 * density else 0f }
                        var index = if (target != null && dist(target) < 40 * density) target else -1
                        if (index >= 0) {
                            if (index != currentSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            select(index)
                            readout = bandReadout(l0, index)
                            down.consume()
                        }
                        val startF = l0.bands.getOrNull(index)?.frequency ?: 0.0
                        val startG = l0.bands.getOrNull(index)?.gain ?: 0.0
                        var pinchStart: Float? = null
                        var pinchQ = 1.0
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val l = currentLayer
                            if (pressed.size >= 2) {
                                // Spread the fingers for a wider band (lower Q).
                                val sel = currentSelected
                                val b = l.bands.getOrNull(sel) ?: continue
                                val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                                if (pinchStart == null) { pinchStart = d; pinchQ = b.q; index = -1 }
                                val s = pinchStart
                                if (s > 0f) {
                                    change(sel, b.copy(q = Snap.q(pinchQ / (d / s))))
                                    readout = bandReadout(currentLayer, sel)
                                }
                                event.changes.forEach { it.consume() }
                            } else if (index >= 0 && pinchStart == null) {
                                val c = pressed[0]
                                val b = l.bands.getOrNull(index) ?: break
                                val dx = c.position.x - down.position.x
                                val dy = c.position.y - down.position.y
                                val nf = Snap.frequency(geo.f(geo.x(startF) + dx))
                                val ng = if (b.type.hasGain) Snap.gain(geo.db(geo.y(startG) + dy)) else b.gain
                                if (nf != b.frequency || ng != b.gain) change(index, b.copy(frequency = nf, gain = ng))
                                readout = bandReadout(currentLayer, index)
                                c.consume()
                            }
                        }
                        readout = null
                    }
                },
        ) {
            val geo = GraphGeometry(size, density)
            drawBackground(geo, measurer)
            val dim = if (bypassed) 0.35f else 1f
            val layerAlpha = (if (layer.enabled) 1f else 0.35f) * dim

            clipRect(geo.plot.left, geo.plot.top - 2 * density, geo.plot.right, geo.plot.bottom + 2 * density) {
                // Each band's own contribution, tinted (parametric / AutoEq).
                if (!layer.kind.isGraphic) {
                    layer.bands.forEachIndexed { i, b ->
                        if (!b.enabled || (b.type.hasGain && abs(b.gain) < 0.05)) return@forEachIndexed
                        val sel = i == selectedBand && layer.kind == LayerKind.PARAMETRIC
                        val color = if (layer.kind == LayerKind.AUTO_EQ) Theme.accent else Theme.band(i)
                        drawPath(geo.filled(listOf(b), sampleRate, 120), color.copy(alpha = (if (sel) 0.22f else 0.08f) * layerAlpha))
                    }
                }
                // Graphic bars
                if (layer.kind.isGraphic) {
                    val w = (if (layer.kind == LayerKind.GRAPHIC10) 7f else 3.5f) * density
                    layer.kind.graphicFrequencies.forEachIndexed { i, f ->
                        val g = layer.gains.getOrNull(i) ?: return@forEachIndexed
                        val y0 = geo.y(0.0); val y1 = geo.y(g)
                        drawRoundRect(Theme.accent.copy(alpha = 0.55f * layerAlpha),
                            topLeft = Offset(geo.x(f) - w / 2, min(y0, y1)),
                            size = Size(w, max(abs(y1 - y0), 1.5f * density)),
                            cornerRadius = CornerRadius(w / 2))
                    }
                }
                // Layer curve
                val filters = layer.filters
                drawPath(geo.filled(filters, sampleRate), Brush.verticalGradient(
                    listOf(Theme.accent.copy(alpha = 0.22f * layerAlpha), Theme.accent.copy(alpha = 0.02f * layerAlpha)),
                    startY = geo.plot.top, endY = geo.y(0.0)))
                drawPath(geo.curve(filters, sampleRate), Theme.accent.copy(alpha = layerAlpha),
                    style = Stroke(2.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
                // Everything together
                drawPath(geo.curve(total, sampleRate), Color.White.copy(alpha = 0.85f * dim),
                    style = Stroke(1.5f * density, cap = StrokeCap.Round, join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * density, 3 * density))))
            }

            // The selected parametric band's gain in the top right corner, in its colour.
            if (layer.kind == LayerKind.PARAMETRIC) layer.bands.getOrNull(selectedBand)?.let { b ->
                val text = if (b.type.hasGain) dbText(b.gain) else b.type.shortLabel
                val color = if (b.enabled) Theme.band(selectedBand) else Color.Gray
                val m = measurer.measure(text, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color.copy(alpha = layerAlpha), fontFeatureSettings = "tnum"))
                drawText(m, topLeft = Offset(geo.plot.right - 6 * density - m.size.width, geo.plot.top + 11 * density - m.size.height / 2))
            }

            // Points
            if (layer.kind == LayerKind.PARAMETRIC) {
                layer.bands.forEachIndexed { i, b ->
                    val c = Offset(geo.x(b.frequency), geo.y(if (b.type.hasGain) b.gain else 0.0))
                    val sel = i == selectedBand
                    val color = if (b.enabled) Theme.band(i) else Color.Gray
                    val r = (if (sel) 12f else 10f) * density
                    if (sel) drawCircle(color.copy(alpha = 0.25f * dim), 20 * density, c)
                    drawCircle(color.copy(alpha = layerAlpha), r, c)
                    if (sel) drawCircle(Color.White.copy(alpha = dim), r, c, style = Stroke(2 * density))
                    val m = measurer.measure("${i + 1}", TextStyle(fontSize = if (sel) 12.sp else 11.sp, fontWeight = FontWeight.Bold, color = Color.Black.copy(alpha = 0.8f)))
                    drawText(m, topLeft = Offset(c.x - m.size.width / 2, c.y - m.size.height / 2))
                }
            }
        }

        // Top left, clear of the gain in the top right corner.
        AnimatedVisibility(readout != null, Modifier.align(Alignment.TopStart).padding(start = 22.dp, top = 8.dp), enter = fadeIn(), exit = fadeOut()) {
            Text(readout ?: "", style = Type.footnote.merge(Digits).copy(fontWeight = FontWeight.SemiBold, color = Theme.primary),
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.75f), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp))
        }
    }
}

/** Panel, grid and axis labels. */
private fun DrawScope.drawBackground(geo: GraphGeometry, measurer: TextMeasurer) {
    val corner = CornerRadius(22 * density)
    drawRoundRect(Brush.verticalGradient(listOf(Theme.graphTop, Theme.graphBottom)), cornerRadius = corner)
    drawRoundRect(Color.White.copy(alpha = 0.06f), cornerRadius = corner, style = Stroke(1 * density))

    val p = geo.plot
    for (f in GraphGeometry.gridF) {
        val major = f in GraphGeometry.majorF
        drawLine(Color.White.copy(alpha = if (major) 0.08f else 0.035f), Offset(geo.x(f), p.top), Offset(geo.x(f), p.bottom),
            strokeWidth = (if (major) 0.6f else 0.5f) * density)
    }
    var db = -GraphGeometry.RANGE
    while (db <= GraphGeometry.RANGE) {
        if (db != 0.0) drawLine(Color.White.copy(alpha = 0.08f), Offset(p.left, geo.y(db)), Offset(p.right, geo.y(db)), strokeWidth = 0.6f * density)
        db += 6
    }
    drawLine(Color.White.copy(alpha = 0.22f), Offset(p.left, geo.y(0.0)), Offset(p.right, geo.y(0.0)), strokeWidth = 0.8f * density)

    val axis = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.35f))
    for ((f, label) in GraphGeometry.labelF) {
        val m = measurer.measure(label, axis)
        drawText(m, topLeft = Offset(geo.x(f) - m.size.width / 2, p.bottom + 10 * density - m.size.height / 2))
    }
    val dbStyle = TextStyle(fontSize = 8.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.3f))
    for (v in listOf(-12.0, -6.0, 6.0, 12.0)) {
        val m = measurer.measure(if (v > 0) "+${v.toInt()}" else "${v.toInt()}", dbStyle)
        drawText(m, topLeft = Offset(p.left + 2 * density, geo.y(v) - 6 * density - m.size.height / 2))
    }
}

/** A small drawing of a filter shape, for the type picker. */
@Composable
fun FilterShapeIcon(type: com.hreinsson.audiomaxxer.dsp.FilterType, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val band = EQBand(type = type,
            frequency = when (type) { com.hreinsson.audiomaxxer.dsp.FilterType.LOW_SHELF -> 200.0; com.hreinsson.audiomaxxer.dsp.FilterType.HIGH_SHELF -> 4000.0; else -> 1000.0 },
            gain = if (type.hasGain) 9.0 else 0.0,
            q = if (type == com.hreinsson.audiomaxxer.dsp.FilterType.PEAK) 1.4 else 0.9)
        val path = Path()
        EQCurve(listOf(band), 48000.0).points(40).forEachIndexed { i, (f, db) ->
            val x = (ln(f / 20) / ln(1000.0)).toFloat() * size.width
            val y = size.height * (0.62f - (db.coerceIn(-14.0, 12.0) / 30).toFloat())
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
