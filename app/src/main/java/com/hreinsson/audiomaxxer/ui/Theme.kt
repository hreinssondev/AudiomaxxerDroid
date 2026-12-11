package com.hreinsson.audiomaxxer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.FilterType
import com.hreinsson.audiomaxxer.dsp.roundTo
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Theme {
    val accent = Color(0.30f, 0.86f, 0.76f)
    /** Blue-tinted near-black (RGB 10, 13, 18), as on iOS. */
    val background = Color(10, 13, 18)
    val panel = Color(0.105f, 0.105f, 0.105f)
    val panelHighlight = Color(0.16f, 0.16f, 0.16f)
    val graphTop = Color(0.075f, 0.085f, 0.10f)
    val graphBottom = Color(0.045f, 0.05f, 0.06f)
    val primary = Color(0.95f, 0.95f, 0.96f)
    val secondary = Color(0.60f, 0.62f, 0.66f)
    val tertiary = Color(0.40f, 0.42f, 0.46f)
    val orange = Color(1.0f, 0.62f, 0.04f)
    val red = Color(1.0f, 0.27f, 0.23f)
    val green = Color(0.20f, 0.84f, 0.29f)
    val yellow = Color(1.0f, 0.84f, 0.04f)

    private val bands = listOf(
        Color(1.00f, 0.58f, 0.26f),  // orange
        Color(1.00f, 0.83f, 0.30f),  // yellow
        Color(0.45f, 0.88f, 0.42f),  // green
        Color(0.33f, 0.76f, 1.00f),  // blue
        Color(0.74f, 0.52f, 1.00f),  // violet
        Color(1.00f, 0.45f, 0.68f),  // pink
    )

    fun band(i: Int): Color = bands[((i % bands.size) + bands.size) % bands.size]

    val cardShape = RoundedCornerShape(20.dp)
}

@Composable
fun AudiomaxxerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Theme.accent,
            onPrimary = Color.Black,
            secondary = Theme.accent,
            background = Theme.background,
            surface = Theme.background,
            surfaceContainer = Color(0.13f, 0.13f, 0.14f),
            surfaceContainerHigh = Color(0.15f, 0.15f, 0.16f),
            surfaceContainerHighest = Color(0.18f, 0.18f, 0.19f),
            onSurface = Theme.primary,
            onSurfaceVariant = Theme.secondary,
            error = Theme.red,
        ),
        content = content,
    )
}

/** The rounded panel every section of the main screen sits on. */
fun Modifier.card(padding: Dp = 14.dp): Modifier =
    fillMaxWidth().background(Theme.panel, Theme.cardShape).padding(padding)

/** Tabular figures, so numbers don't jiggle while they change. */
val Digits = TextStyle(fontFeatureSettings = "tnum")

object Type {
    val caption = TextStyle(fontSize = 12.sp, color = Theme.secondary)
    val caption2 = TextStyle(fontSize = 11.sp, color = Theme.secondary)
    val footnote = TextStyle(fontSize = 13.sp)
    val subhead = TextStyle(fontSize = 15.sp)
    val body = TextStyle(fontSize = 17.sp)
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val sectionLabel = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Theme.secondary, letterSpacing = 0.5.sp)
}

fun freq(f: Double): String =
    if (f >= 1000) String.format(Locale.US, if (f >= 10000) "%.1f kHz" else "%.2f kHz", f / 1000)
    else String.format(Locale.US, "%.0f Hz", f)

/** Short frequency label for axes and faders: 31, 250, 1k, 2.5k, 16k. */
fun freqShort(f: Double): String {
    if (f < 1000) return String.format(Locale.US, "%.0f", f)
    val k = f / 1000
    if (k >= 10) return String.format(Locale.US, "%.0fk", k)
    val s = String.format(Locale.US, "%.1f", k)
    return (if (s.endsWith(".0")) s.dropLast(2) else s) + "k"
}

fun dbText(v: Double): String = String.format(Locale.US, "%+.1f dB", if (abs(v) < 0.05) 0.0 else v)

fun fmt(v: Double, digits: Int = 2): String = String.format(Locale.US, "%.${digits}f", v)

/** "%g"-style: 4.5 → "4.5", 6.0 → "6". */
fun short(v: Double): String = if (v == v.roundToInt().toDouble()) v.roundToInt().toString() else v.toString()

object Snap {
    fun frequency(f: Double): Double {
        val c = f.coerceIn(EQBand.frequencyRange)
        val step = if (c < 1000) 1.0 else if (c < 10000) 10.0 else 100.0
        return c.roundTo(step)
    }

    fun gain(g: Double, range: ClosedFloatingPointRange<Double> = EQBand.gainRange, step: Double = 0.1): Double {
        val v = g.coerceIn(range).roundTo(step)
        return if (abs(v) < step / 2) 0.0 else v
    }

    fun q(q: Double): Double = q.coerceIn(EQBand.qRange).roundTo(0.01)
}

val FilterType.shortLabel: String get() = label
