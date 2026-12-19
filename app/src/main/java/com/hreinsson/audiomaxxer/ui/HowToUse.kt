package com.hreinsson.audiomaxxer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * ⋯ → How to use: start Audiomaxxer once, each output loads its last used setup, a new output is
 * bypassed by default (nothing applied), and lower the gain so EQ boosts don't clip (volume is
 * the only thing traded). As in the iOS app, with Android's way of starting.
 */
@Composable
fun HowToUseSheet(done: () -> Unit) {
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
        SheetTitle("How to use", onTrailing = done)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Topic(1, "Start Audiomaxxer once") {
                Body("Open Audiomaxxer and let it start. That's it: the app takes care of the rest and plays every app's sound through the EQ to your headphones or speaker, running in the background.")
            }
            Topic(2, "Every output keeps its own EQ") {
                Body("Switch between the phone speaker, wired or Bluetooth headphones and USB, and Audiomaxxer changes to the EQ and settings you last used on that output, automatically.")
            }
            Topic(3, "New outputs are bypassed by default") {
                Body(buildAnnotatedString {
                    append("When a new output connects for the first time, Audiomaxxer applies nothing to it: it is ")
                    bold("bypassed by default")
                    append(". Set it up once and it's remembered.")
                })
            }
            Topic(4, "Lower the gain to avoid distortion") {
                Body("An EQ boost can push the sound past the loudest level your phone can play. The peaks get cut off (clipping), which sounds harsh and distorted.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClipSketch(1.6, "+6 dB boost", "Clips", Modifier.weight(1f))
                    ClipSketch(0.8, "+6 dB, Gain −6 dB", "Clean", Modifier.weight(1f))
                }
                Body(buildAnnotatedString {
                    append("So lower the ")
                    bold("Gain")
                    append(" above the graph by about as much as your biggest boost, the highest point of the curve: for a +6 dB bass boost, about −6 dB.")
                })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(AmxIcons.speaker, null, tint = Theme.accent, modifier = Modifier.padding(top = 1.dp).size(17.dp))
                    Text("Volume is the only thing you trade: lower gain plays quieter, so turn your volume up to make up for it.",
                        style = Type.subhead, fontWeight = FontWeight.Medium, color = Theme.accent)
                }
            }
        }
    }
}

private fun AnnotatedString.Builder.bold(text: String) =
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Theme.primary)) { append(text) }

@Composable
private fun Body(text: String) = Text(text, style = Type.subhead, color = Theme.secondary)

@Composable
private fun Body(text: AnnotatedString) = Text(text, style = Type.subhead, color = Theme.secondary)

@Composable
private fun Topic(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.card(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(26.dp).background(Theme.accent.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                Text("$n", style = Type.subhead, fontWeight = FontWeight.Bold, color = Theme.accent)
            }
            Text(title, style = Type.headline, color = Theme.primary)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/**
 * A sine wave against the loudest level the phone can play (dashed lines). Past it the peaks are
 * cut off: drawn flat in orange, with the lost part faint beyond them.
 *
 * [amplitude]: peak level; 1 is the loudest the phone can play.
 */
@Composable
private fun ClipSketch(amplitude: Double, setting: String, result: String, modifier: Modifier) {
    val clips = amplitude > 1
    Column(
        modifier
            .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(12.dp))
            .padding(10.dp)
            .clearAndSetSemantics { contentDescription = "$setting: $result" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val mid = size.height / 2
            val limit = size.height * 0.3f  // room for the cut-off peaks
            fun y(v: Double) = mid - (v * limit).toFloat()
            val lost = Path()
            val wave = Path()
            val cut = Path()
            var cutting = false
            val n = maxOf(size.width.toInt(), 2)
            for (i in 0..n) {
                val x = size.width * i / n
                val v = sin(i.toDouble() / n * 4 * PI) * amplitude  // two cycles
                val clipped = y(v.coerceIn(-1.0, 1.0))
                if (i == 0) { lost.moveTo(x, y(v)); wave.moveTo(x, clipped) } else { lost.lineTo(x, y(v)); wave.lineTo(x, clipped) }
                if (abs(v) > 1) {
                    if (cutting) cut.lineTo(x, clipped) else cut.moveTo(x, clipped)
                    cutting = true
                } else {
                    cutting = false
                }
            }
            val lines = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            for (v in listOf(1.0, -1.0)) {
                drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, y(v)), Offset(size.width, y(v)), strokeWidth = 1.dp.toPx(), pathEffect = lines)
            }
            if (clips) {
                drawPath(lost, Theme.orange.copy(alpha = 0.35f),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))))
            }
            drawPath(wave, if (clips) Color.White.copy(alpha = 0.7f) else Theme.accent, style = Stroke(2.dp.toPx()))
            drawPath(cut, Theme.orange, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
        }
        Text(setting, style = Type.caption)
        Text(result, style = Type.caption.copy(fontWeight = FontWeight.SemiBold, color = if (clips) Theme.orange else Theme.accent))
    }
}
