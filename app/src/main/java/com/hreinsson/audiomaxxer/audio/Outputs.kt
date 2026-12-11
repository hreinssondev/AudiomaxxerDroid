package com.hreinsson.audiomaxxer.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** The output the music plays on, for the status line and per-output groups. */
data class OutputInfo(val uid: String, val name: String)

object Outputs {
    /**
     * The output with id [preferId] (the Full engine's own stream knows exactly where it plays),
     * else the one Android most likely plays media on: headphones and DACs before the speaker.
     */
    fun current(context: Context, preferId: Int = 0): OutputInfo? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val dev = outs.firstOrNull { preferId != 0 && it.id == preferId }
            ?: outs.filter { rank(it.type) < Int.MAX_VALUE }.minByOrNull { rank(it.type) }
            ?: return null
        return OutputInfo(uid(dev), name(dev))
    }

    private fun uid(d: AudioDeviceInfo): String {
        val key = d.address.takeIf { it.isNotBlank() } ?: d.productName?.toString().orEmpty()
        return "${d.type}:$key"
    }

    private fun name(d: AudioDeviceInfo): String = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Phone speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Headphones"
        else -> d.productName?.toString()?.takeIf { it.isNotBlank() && it != android.os.Build.MODEL } ?: typeName(d.type)
    }

    private fun typeName(t: Int): String = when (t) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth"
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        else -> "Output"
    }

    /** Lower is more likely to be where media plays. */
    private fun rank(t: Int): Int = when (t) {
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_SPEAKER -> 0
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> 1
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> 2
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> 3
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 4
        else -> Int.MAX_VALUE
    }
}
