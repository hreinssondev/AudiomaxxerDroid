package com.hreinsson.audiomaxxer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.unit.dp
import com.hreinsson.audiomaxxer.dsp.LayerKind

/** Line icons in the spirit of the SF Symbols the iOS app uses. 24 × 24, tinted by Icon(). */
object AmxIcons {
    private fun icon(name: String, width: Float = 2f, fills: List<PathBuilder.() -> Unit> = emptyList(), strokes: PathBuilder.() -> Unit): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        b.addPath(
            pathData = PathBuilder().apply(strokes).nodes,
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        for (f in fills) b.addPath(pathData = PathBuilder().apply(f).nodes, fill = SolidColor(Color.Black))
        return b.build()
    }

    private fun PathBuilder.dot(x: Float, y: Float, r: Float) {
        moveTo(x - r, y)
        arcTo(r, r, 0f, false, true, x + r, y)
        arcTo(r, r, 0f, false, true, x - r, y)
        close()
    }

    val power = icon("power", 2.4f) {
        moveTo(6.86f, 6.87f)
        arcTo(8f, 8f, 0f, true, false, 17.14f, 6.87f)
        moveTo(12f, 3f); lineTo(12f, 12f)
    }

    val headphones = icon("headphones", fills = listOf({
        moveTo(3f, 15f); lineTo(3f, 19f); arcTo(1.5f, 1.5f, 0f, false, false, 4.5f, 20.5f)
        lineTo(7f, 20.5f); lineTo(7f, 13.5f); lineTo(4.5f, 13.5f); arcTo(1.5f, 1.5f, 0f, false, false, 3f, 15f); close()
        moveTo(21f, 15f); lineTo(21f, 19f); arcTo(1.5f, 1.5f, 0f, false, true, 19.5f, 20.5f)
        lineTo(17f, 20.5f); lineTo(17f, 13.5f); lineTo(19.5f, 13.5f); arcTo(1.5f, 1.5f, 0f, false, true, 21f, 15f); close()
    })) {
        moveTo(4f, 15f); lineTo(4f, 12f); arcTo(8f, 8f, 0f, false, true, 20f, 12f); lineTo(20f, 15f)
    }

    private fun PathBuilder.shieldOutline() {
        moveTo(12f, 3f); lineTo(19f, 6f); lineTo(19f, 11f)
        curveTo(19f, 15.5f, 16f, 19f, 12f, 21f)
        curveTo(8f, 19f, 5f, 15.5f, 5f, 11f)
        lineTo(5f, 6f); close()
    }

    val shieldOn = icon("shield", fills = listOf({
        moveTo(12f, 3f); lineTo(5f, 6f); lineTo(5f, 11f); curveTo(5f, 15.5f, 8f, 19f, 12f, 21f); close()
    })) { shieldOutline() }

    val shieldOff = icon("shield.slash") {
        shieldOutline()
        moveTo(3.5f, 3.5f); lineTo(20.5f, 20.5f)
    }

    val sliders = icon("sliders", fills = listOf({ dot(6f, 9f, 2.3f); dot(12f, 15f, 2.3f); dot(18f, 7f, 2.3f) })) {
        moveTo(6f, 4f); lineTo(6f, 20f)
        moveTo(12f, 4f); lineTo(12f, 20f)
        moveTo(18f, 4f); lineTo(18f, 20f)
    }

    val curve = icon("curve", fills = listOf({ dot(7.5f, 11f, 2.2f); dot(16.5f, 12.5f, 2.2f) })) {
        moveTo(2.5f, 16f)
        curveTo(6f, 16f, 5.5f, 7f, 9f, 9f)
        curveTo(12f, 11f, 12f, 17f, 15f, 15f)
        curveTo(18f, 13f, 18f, 8f, 21.5f, 8f)
    }

    val crossfeed = icon("crossfeed") {
        moveTo(4f, 8.5f); lineTo(19f, 8.5f); moveTo(15.5f, 5f); lineTo(19f, 8.5f); lineTo(15.5f, 12f)
        moveTo(20f, 15.5f); lineTo(5f, 15.5f); moveTo(8.5f, 12f); lineTo(5f, 15.5f); lineTo(8.5f, 19f)
    }

    val save = icon("save") {
        moveTo(12f, 3.5f); lineTo(12f, 14f)
        moveTo(8f, 10f); lineTo(12f, 14f); lineTo(16f, 10f)
        moveTo(4.5f, 14.5f); lineTo(4.5f, 19.5f); lineTo(19.5f, 19.5f); lineTo(19.5f, 14.5f)
    }

    val stack = icon("stack") {
        moveTo(3.5f, 8f); lineTo(12f, 4f); lineTo(20.5f, 8f); lineTo(12f, 12f); close()
        moveTo(3.5f, 12f); lineTo(12f, 16f); lineTo(20.5f, 12f)
        moveTo(3.5f, 16f); lineTo(12f, 20f); lineTo(20.5f, 16f)
    }

    val wand = icon("wand", fills = listOf({ dot(19f, 10f, 1.2f); dot(13f, 3.5f, 1.2f) })) {
        moveTo(4f, 20f); lineTo(14.5f, 9.5f)
        moveTo(18f, 2.5f); lineTo(18f, 7.5f); moveTo(15.5f, 5f); lineTo(20.5f, 5f)
    }

    val ellipsis = icon("ellipsis", fills = listOf({ dot(5.5f, 12f, 2f); dot(12f, 12f, 2f); dot(18.5f, 12f, 2f) })) {}

    val chevronDown = icon("chevron.down", 2.6f) { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }

    val plus = icon("plus", 2.4f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }

    val minus = icon("minus", 2.4f) { moveTo(5f, 12f); lineTo(19f, 12f) }

    val check = icon("check", 2.6f) { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }

    val reset = icon("reset") {
        moveTo(5f, 12f); arcTo(7f, 7f, 0f, true, false, 7.05f, 7.05f)
        moveTo(4.5f, 4f); lineTo(4.5f, 8.5f); lineTo(9f, 8.5f)
    }

    val trash = icon("trash") {
        moveTo(4f, 6.5f); lineTo(20f, 6.5f)
        moveTo(9f, 6.5f); lineTo(9f, 4f); lineTo(15f, 4f); lineTo(15f, 6.5f)
        moveTo(6f, 6.5f); lineTo(7f, 20f); lineTo(17f, 20f); lineTo(18f, 6.5f)
        moveTo(10f, 10.5f); lineTo(10f, 16f); moveTo(14f, 10.5f); lineTo(14f, 16f)
    }

    val search = icon("search", 2.2f) {
        moveTo(4f, 10.5f); arcTo(6.5f, 6.5f, 0f, true, true, 17f, 10.5f); arcTo(6.5f, 6.5f, 0f, true, true, 4f, 10.5f)
        moveTo(15.3f, 15.3f); lineTo(20f, 20f)
    }

    val xCircle = icon("xmark.circle") {
        moveTo(3f, 12f); arcTo(9f, 9f, 0f, true, true, 21f, 12f); arcTo(9f, 9f, 0f, true, true, 3f, 12f)
        moveTo(9f, 9f); lineTo(15f, 15f); moveTo(15f, 9f); lineTo(9f, 15f)
    }

    val import = icon("import") {
        moveTo(12f, 3.5f); lineTo(12f, 13f)
        moveTo(8.5f, 9.5f); lineTo(12f, 13f); lineTo(15.5f, 9.5f)
        moveTo(8f, 6f); lineTo(5f, 6f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 6f); lineTo(16f, 6f)
    }

    val speaker = icon("speaker", fills = listOf({ dot(12f, 7.5f, 1.3f) })) {
        moveTo(7f, 3f); lineTo(17f, 3f); lineTo(17f, 21f); lineTo(7f, 21f); close()
        moveTo(9f, 15f); arcTo(3f, 3f, 0f, true, true, 15f, 15f); arcTo(3f, 3f, 0f, true, true, 9f, 15f)
    }

    val info = icon("info", fills = listOf({ dot(12f, 7.6f, 1.3f) })) {
        moveTo(3f, 12f); arcTo(9f, 9f, 0f, true, true, 21f, 12f); arcTo(9f, 9f, 0f, true, true, 3f, 12f)
        moveTo(12f, 11f); lineTo(12f, 17f)
    }

    val bolt = icon("bolt") {
        moveTo(13.5f, 2.5f); lineTo(5f, 13.5f); lineTo(11.5f, 13.5f); lineTo(10.5f, 21.5f); lineTo(19f, 10f); lineTo(12.5f, 10f); close()
    }

    val bluetooth = icon("bluetooth") {
        moveTo(6.5f, 7.5f); lineTo(17f, 16.5f); lineTo(12f, 21f); lineTo(12f, 3f); lineTo(17f, 7.5f); lineTo(6.5f, 16.5f)
    }

    val usb = icon("usb", fills = listOf({ dot(12f, 19.5f, 2f) })) {
        moveTo(12f, 3f); lineTo(12f, 18f)
        moveTo(9.5f, 5.5f); lineTo(12f, 3f); lineTo(14.5f, 5.5f)
        moveTo(12f, 14f); lineTo(7f, 11f); lineTo(7f, 8f)
        moveTo(12f, 12f); lineTo(17f, 9f); lineTo(17f, 7f)
    }

    val stop = icon("stop") {
        moveTo(6.5f, 6.5f); lineTo(17.5f, 6.5f); lineTo(17.5f, 17.5f); lineTo(6.5f, 17.5f); close()
    }

    val warning = icon("warning", fills = listOf({ dot(12f, 17f, 1.2f) })) {
        moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close()
        moveTo(12f, 9.5f); lineTo(12f, 14f)
    }

    val copy = icon("copy") {
        moveTo(8f, 8f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(8f, 20f); close()
        moveTo(16f, 8f); lineTo(16f, 4f); lineTo(4f, 4f); lineTo(4f, 16f); lineTo(8f, 16f)
    }

    val engine = icon("engine", fills = listOf({ dot(12f, 12f, 2.2f) })) {
        moveTo(12f, 3f); lineTo(12f, 6f); moveTo(12f, 18f); lineTo(12f, 21f)
        moveTo(3f, 12f); lineTo(6f, 12f); moveTo(18f, 12f); lineTo(21f, 12f)
        moveTo(5.6f, 5.6f); lineTo(7.8f, 7.8f); moveTo(16.2f, 16.2f); lineTo(18.4f, 18.4f)
        moveTo(5.6f, 18.4f); lineTo(7.8f, 16.2f); moveTo(16.2f, 7.8f); lineTo(18.4f, 5.6f)
        moveTo(7f, 12f); arcTo(5f, 5f, 0f, true, true, 17f, 12f); arcTo(5f, 5f, 0f, true, true, 7f, 12f)
    }

    fun forKind(kind: LayerKind): ImageVector = when (kind) {
        LayerKind.PARAMETRIC -> curve
        LayerKind.GRAPHIC10, LayerKind.GRAPHIC32 -> sliders
        LayerKind.AUTO_EQ -> headphones
        LayerKind.CROSSFEED -> crossfeed
    }
}
