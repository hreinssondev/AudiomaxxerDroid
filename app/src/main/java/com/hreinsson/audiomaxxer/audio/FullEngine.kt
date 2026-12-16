package com.hreinsson.audiomaxxer.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.audiofx.DynamicsProcessing
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Capture + replay, the iOS app's design on Android:
 *
 *     apps ─► playback capture (AudioRecord) ─► NativeHost: jitter buffer, resampler, EQ,
 *                                                crossfeed, gain ─► AAudio output
 *
 * The apps' own sound is muted with a −200 dB DynamicsProcessing effect on each of their sessions
 * (sessions come from the audio services' dumps: the DUMP permission). Apps that don't allow
 * capture are left alone and play without EQ.
 */
class FullEngine(
    private val context: Context,
    private val projection: MediaProjection,
    /** The projection was stopped by the system or the user. */
    private val onEnded: () -> Unit,
) : EqEngine {
    override val kind = EngineKind.FULL

    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var capturing = false
    private var outputError: String? = null
    private var unprocessed: List<String> = emptyList()

    private val mutes = SessionEffects { sid -> muteEffect(sid) }
    private val watcher = SessionWatcher(context, ::onSnapshot)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() = onEnded()
    }

    // ---- the output (Change Output) ----

    override val choosesOutput = true
    private val audioManager = context.getSystemService(AudioManager::class.java)
    /** The output chosen in Change Output; 0: where Android plays media. Not kept across starts. */
    @Volatile private var chosen = 0
    private var listedDevices = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
            // The first call lists the devices already there.
            if (!listedDevices) { listedDevices = true; return }
            // Headphones or a speaker connected: follow Android to it again, as the iPhone app does.
            if (chosen != 0 && added.any { it.isSink && Outputs.isMedia(it.type) }) choose(0)
        }

        override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) {
            if (chosen != 0 && removed.any { it.id == chosen }) choose(0)
        }
    }

    override fun playOn(deviceId: Int) {
        val target = if (deviceId == Outputs.mediaDeviceId(context)) 0 else deviceId
        if (target != chosen) choose(target)
    }

    private fun choose(deviceId: Int) {
        chosen = deviceId
        NativeHost.setDevice(deviceId)
        reopenOutput()
        Log.i(TAG, "output: ${if (deviceId == 0) "Android's choice" else "device $deviceId"}")
    }

    private fun reopenOutput() {
        NativeHost.stop()
        val rate = NativeHost.start()
        outputError = if (rate <= 0) "Couldn't open the output ($rate)" else null
    }

    override fun start() {
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
        NativeHost.setDevice(0)
        val rate = NativeHost.start()
        outputError = if (rate <= 0) "Couldn't open the output ($rate)" else null
        audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        startCapture()
        watcher.start()
    }

    override fun stop() {
        audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        watcher.stop()
        stopCapture()
        NativeHost.stop()
        NativeHost.setDevice(0)
        mutes.releaseAll()
        runCatching { projection.unregisterCallback(projectionCallback) }
        runCatching { projection.stop() }
    }

    override fun apply(params: EngineParams) {
        if (params.bypass) NativeHost.apply(emptyList(), 0.0, null)
        else NativeHost.apply(params.bands, params.gainDB, params.crossfeed)
    }

    private var lastSoundAt = 0L
    private var logTicks = 0
    private var logIn = -200.0
    private var logOut = -200.0

    override fun tick(): EngineStatus {
        if (NativeHost.needsRestart) {
            // The output went away (headphones unplugged, Bluetooth connected…): reopen on the new one.
            reopenOutput()
            Log.i(TAG, "output reopened at ${NativeHost.rate} Hz")
        }
        val m = NativeHost.readMeters(reset = true)
        logIn = maxOf(logIn, m.inputPeakDB); logOut = maxOf(logOut, m.outputPeakDB)
        if (++logTicks >= 50) {
            // Every ~5 s: enough to diagnose a phone from `adb logcat -s amx.full`.
            Log.d(TAG, "in %.1f dB, out %.1f dB, buffer %.0f/%.0f ms, drift %.0f ppm, underruns %d, muted %d".format(
                logIn, logOut, m.bufferedMs, m.targetMs, m.driftPPM, m.underruns, mutes.count))
            logTicks = 0; logIn = -200.0; logOut = -200.0
        }
        // The capture delivers silence while nothing plays: count only actual sound, held for 2 s.
        val now = android.os.SystemClock.elapsedRealtime()
        if (m.receiving && m.inputPeakDB > -90) lastSoundAt = now
        val hearing = now - lastSoundAt < 2000
        val device = NativeHost.deviceId
        val output = Outputs.current(context, device)
        val detail = when {
            outputError != null -> outputError!!
            record == null -> "Couldn't start capturing"
            hearing -> "Processing · ${output?.name ?: "output"}"
            else -> "Ready · ${output?.name ?: "output"}"
        }
        return EngineStatus(running = true, active = hearing, output = output, detail = detail, meters = m,
            unprocessedApps = unprocessed, sessions = mutes.count, deviceId = device, chosenDevice = chosen)
    }

    // ---- capture ----

    @SuppressLint("MissingPermission")  // checked before the engine is chosen (Setup.fullReady)
    private fun startCapture() {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .excludeUid(Process.myUid())
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(NativeHost.CAPTURE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val min = AudioRecord.getMinBufferSize(NativeHost.CAPTURE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(min, CHUNK_FRAMES * 4 * 4))
                .setAudioPlaybackCaptureConfig(config)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord failed", e)
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord not initialised")
            rec.release()
            return
        }
        record = rec
        capturing = true
        rec.startRecording()
        thread = Thread({ captureLoop(rec) }, "amx-capture").apply { start() }
    }

    private fun captureLoop(rec: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buf = ByteBuffer.allocateDirect(CHUNK_FRAMES * 4).order(ByteOrder.nativeOrder())
        while (capturing) {
            buf.clear()
            val n = rec.read(buf, CHUNK_FRAMES * 4, AudioRecord.READ_BLOCKING)
            if (n > 0) NativeHost.push16(buf, n / 4)
            else if (n < 0) {
                Log.w(TAG, "capture read error $n")
                Thread.sleep(20)
            }
        }
    }

    private fun stopCapture() {
        capturing = false
        record?.let { runCatching { it.stop() } }
        thread?.join(500)
        record?.release()
        record = null
        thread = null
    }

    // ---- muting the originals ----

    private fun muteEffect(sid: Int): DynamicsProcessing {
        // The default config: a config with every stage off is refused ("bad parameter value").
        val dp = DynamicsProcessing(Int.MAX_VALUE, sid, null)
        dp.setInputGainAllChannelsTo(-200f)
        dp.enabled = true
        // Another app may take the effect over for a while; mute again when it comes back.
        dp.setControlStatusListener { e, granted ->
            if (granted) runCatching { (e as DynamicsProcessing).setInputGainAllChannelsTo(-200f); e.enabled = true }
        }
        dp.setEnableStatusListener { e, enabled -> if (!enabled) runCatching { e.enabled = true } }
        return dp
    }

    private fun onSnapshot(s: SessionSnapshot) {
        val muted = ArrayList<Int>()
        val skipped = LinkedHashSet<String>()
        for (session in s.sessions) {
            if (!session.isMediaLike) continue
            val pkgs = watcher.tracker.packagesForUid(session.uid)
            val blocked = pkgs.firstOrNull { it in s.captureBlocked }
            if (blocked != null) skipped += appLabel(context, blocked) else muted += session.sessionId
        }
        mutes.update(muted)
        unprocessed = skipped.toList()
    }

    companion object {
        private const val TAG = "amx.full"
        /** 10 ms reads. */
        private const val CHUNK_FRAMES = 480
    }
}
