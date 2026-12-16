package com.hreinsson.audiomaxxer.ui

import android.media.AudioDeviceInfo
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

/** What an output is. Each kind has its own family of colors; each output of a kind its own shade. */
@Serializable
enum class OutputKind {
    SPEAKER, BLUETOOTH, WIRED, USB, OTHER;

    /** The kind's hues (0…1 around the color wheel). */
    private val hues: ClosedFloatingPointRange<Float>
        get() = when (this) {
            WIRED -> 0.05f..0.11f      // orange
            OTHER -> 0.12f..0.17f      // yellow
            USB -> 0.24f..0.36f        // green
            SPEAKER -> 0.40f..0.50f    // teal
            BLUETOOTH -> 0.53f..0.62f  // blue
        }

    /**
     * The color of the [index]th output of this kind (in the order they were first seen): the
     * first sits in the middle of the kind's hues, the next ones at its ends, then in between;
     * saturation varies too, so neighbours differ.
     */
    fun color(index: Int): Color {
        val places = listOf(0.5f, 0f, 1f, 0.25f, 0.75f)
        val place = places.getOrNull(index) ?: ((0.125f + index * 0.618034f) % 1f)
        val hue = hues.start + (hues.endInclusive - hues.start) * place
        val saturation = listOf(0.62f, 0.45f, 0.70f, 0.38f)[index % 4]
        return Color.hsv(hue * 360f, saturation, 0.95f)
    }

    companion object {
        fun ofType(type: Int): OutputKind = when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> SPEAKER
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> BLUETOOTH
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG -> WIRED
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> USB
            else -> OTHER
        }

        /** From an output's uid ("type:address"). */
        fun ofUid(uid: String): OutputKind = ofType(uid.substringBefore(':').toIntOrNull() ?: -1)
    }
}

/** An output's place among the outputs of its kind, which picks its color. */
@Serializable
data class OutputSlot(val kind: OutputKind, val index: Int) {
    val color: Color get() = kind.color(index)
}
