package com.hreinsson.audiomaxxer.audio

import com.hreinsson.audiomaxxer.dsp.CrossfeedPreset
import com.hreinsson.audiomaxxer.dsp.EQBand
import java.nio.ByteBuffer
import kotlin.math.log10

/**
 * The Full engine's native half (amx_host.c): captured audio in, the DSP engine, an AAudio output
 * stream out. One host for the app's lifetime.
 */
object NativeHost {
    init {
        System.loadLibrary("amx")
    }

    /** Rate the capture runs at (AMX_CAPTURE_RATE). */
    const val CAPTURE_RATE = 48000
    const val MAX_BANDS = 256

    private val handle: Long = nCreate()
    private val meterBuf = FloatArray(9)

    /** Opens the output on the chosen device ([setDevice]), else where Android plays media. Its sample rate, or a negative AAudio error. */
    fun start(): Int = nStart(handle)
    fun stop() = nStop(handle)
    val needsRestart: Boolean get() = nNeedsRestart(handle)
    val deviceId: Int get() = nDeviceId(handle)
    /** The output device to open next (an AudioDeviceInfo id; 0: where Android plays media). */
    fun setDevice(id: Int) = nSetDevice(handle, id)
    /** 0 while stopped. */
    val rate: Int get() = nRate(handle)

    /** Capture thread: interleaved stereo floats at [CAPTURE_RATE] in a direct buffer. */
    fun push(buf: ByteBuffer, frames: Int) = nPush(handle, buf, frames)

    /** The same with 16-bit samples. */
    fun push16(buf: ByteBuffer, frames: Int) = nPush16(handle, buf, frames)

    fun setMuted(muted: Boolean) = nSetMuted(handle, muted)

    /** The filters (designed natively at the output rate), the gain and the crossfeed. */
    fun apply(bands: List<EQBand>, gainDB: Double, crossfeed: CrossfeedPreset?) {
        val n = minOf(bands.size, MAX_BANDS)
        val arr = DoubleArray(n * 4)
        for (i in 0 until n) {
            val b = bands[i]
            arr[4 * i] = b.type.ordinal.toDouble()
            arr[4 * i + 1] = b.frequency
            arr[4 * i + 2] = b.gain
            arr[4 * i + 3] = b.q
        }
        nSetParams(handle, arr, n, gainDB, crossfeed != null, crossfeed?.cutoffHz ?: 0.0, crossfeed?.levelDB ?: 0.0)
    }

    data class Meters(
        val inputPeakDB: Double,
        val eqPeakDB: Double,
        /** The bass alone (below ~120 Hz) after the EQ, before the gain. */
        val eqBassPeakDB: Double,
        val outputPeakDB: Double,
        val underruns: Int,
        val bufferedMs: Double,
        val targetMs: Double,
        val driftPPM: Double,
        val receiving: Boolean,
    )

    fun readMeters(reset: Boolean = true): Meters {
        synchronized(meterBuf) {
            nReadMeters(handle, meterBuf, reset)
            fun db(x: Float) = if (x > 1e-9f) 20 * log10(x.toDouble()) else -180.0
            val m = meterBuf
            return Meters(db(m[0]), db(m[1]), db(m[2]), db(m[3]), m[4].toInt(), m[5].toDouble(),
                m[6].toDouble(), m[7].toDouble(), m[8] != 0f)
        }
    }

    private external fun nCreate(): Long
    private external fun nDestroy(h: Long)
    private external fun nStart(h: Long): Int
    private external fun nStop(h: Long)
    private external fun nNeedsRestart(h: Long): Boolean
    private external fun nDeviceId(h: Long): Int
    private external fun nSetDevice(h: Long, deviceId: Int)
    private external fun nRate(h: Long): Int
    private external fun nPush(h: Long, buf: ByteBuffer, frames: Int)
    private external fun nPush16(h: Long, buf: ByteBuffer, frames: Int)
    private external fun nSetParams(h: Long, bands: DoubleArray, count: Int, gainDB: Double, crossfeed: Boolean, xfHz: Double, xfDB: Double)
    private external fun nSetMuted(h: Long, muted: Boolean)
    private external fun nReadMeters(h: Long, out: FloatArray, reset: Boolean)
}
