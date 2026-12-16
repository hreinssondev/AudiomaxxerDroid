package com.hreinsson.audiomaxxer.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** The output the music plays on, for the status line and the setups per output. */
data class OutputInfo(val uid: String, val name: String)

/** An output the Full engine can play on (Change Output). */
data class OutputChoice(val id: Int, val uid: String, val name: String, val type: Int)

object Outputs {
    /**
     * The output with id [preferId] (the Full engine's own stream knows exactly where it plays),
     * else the one Android most likely plays media on: headphones and DACs before the speaker.
     */
    fun current(context: Context, preferId: Int = 0): OutputInfo? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val dev = outs.firstOrNull { preferId != 0 && it.id == preferId } ?: media(am, outs) ?: return null
        return OutputInfo(uid(dev), name(dev))
    }

    /** Where Android plays media now: asked on Android 13+, else the likeliest output. */
    fun mediaDeviceId(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return 0
        return media(am, am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))?.id ?: 0
    }

    private fun media(am: AudioManager, outs: Array<AudioDeviceInfo>): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= 33) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val routed = runCatching { am.getAudioDevicesForAttributes(attrs) }.getOrNull().orEmpty()
            routed.firstNotNullOfOrNull { a -> outs.firstOrNull { it.type == a.type && it.address == a.address } }?.let { return it }
        }
        return outs.filter { rank(it.type) < Int.MAX_VALUE }.minByOrNull { rank(it.type) }
    }

    /** The outputs music can play on, the likeliest first, each device once (not per Bluetooth profile). */
    fun choices(context: Context): List<OutputChoice> {
        val am = context.getSystemService(AudioManager::class.java) ?: return emptyList()
        val seen = HashSet<String>()
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { rank(it.type) < Int.MAX_VALUE }
            .sortedBy { rank(it.type) }
            .mapNotNull { d -> OutputChoice(d.id, uid(d), name(d), d.type).takeIf { seen.add(it.name) } }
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

    /** An output music can play on. */
    fun isMedia(type: Int): Boolean = rank(type) < Int.MAX_VALUE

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
