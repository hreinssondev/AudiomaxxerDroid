package com.hreinsson.audiomaxxer.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.SystemClock
import android.util.Log
import com.hreinsson.audiomaxxer.dsp.DistortionGuard
import com.hreinsson.audiomaxxer.dsp.EQBand
import com.hreinsson.audiomaxxer.dsp.EQCurve
import kotlin.math.pow

/**
 * Android's own DynamicsProcessing effect: the combined EQ curve sampled into [BANDS] bands, the
 * gain as its input gain, and the distortion guard approximated by its compressor on the bass.
 * No crossfeed (it processes each channel on its own).
 *
 * With the DUMP permission it attaches to each app's session; without, to the global output mix
 * (session 0), and if Android refuses that, to the sessions players announce themselves.
 */
class SimpleEngine(private val context: Context) : EqEngine {
    override val kind = EngineKind.SIMPLE

    private var params: EngineParams? = null
    private val perApp = SessionEffects { sid -> makeEffect(sid) }
    private val watcher = SessionWatcher(context, ::onSnapshot)
    private var global: DynamicsProcessing? = null
    private var announced = false
    private var lastCheck = 0L

    private val mode: String
        get() = when {
            watcher.tracker.hasDumpPermission -> "each app"
            global != null -> "all audio"
            else -> "players that announce themselves"
        }

    override fun start() {
        lastCheck = SystemClock.elapsedRealtime()
        if (watcher.tracker.hasDumpPermission) {
            watcher.start()
            return
        }
        global = try {
            makeEffect(0)
        } catch (e: Exception) {
            Log.w(TAG, "global effect refused: ${e.message}")
            null
        }
        if (global == null) {
            val filter = IntentFilter().apply {
                addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            }
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            announced = true
        }
    }

    override fun stop() {
        watcher.stop()
        if (announced) runCatching { context.unregisterReceiver(receiver) }
        announced = false
        perApp.releaseAll()
        global?.let { runCatching { it.release() } }
        global = null
    }

    override fun restart() {
        stop()
        start()
        perApp.update(announcedSessions, keepMs = 0)
    }

    override fun apply(params: EngineParams) {
        this.params = params
        val settings = Settings.of(params)
        global?.let { settings.applyTo(it) }
        for (e in perApp.effects) settings.applyTo(e)
    }

    override fun tick(): EngineStatus {
        // When Android's audio service restarts, its effects are gone: attach again.
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheck >= CHECK_MS) {
            lastCheck = now
            if (global?.isDead == true || perApp.isDead) {
                ConnectionLog.add("Android's audio service restarted: attaching the EQ again")
                restart()
            }
        }
        val output = Outputs.current(context)
        val attached = (if (global != null) 1 else 0) + perApp.count
        val detail = "Simple engine · ${output?.name ?: "output"}"
        return EngineStatus(running = true, active = attached > 0, output = output, detail = detail, sessions = attached)
    }

    // ---- effects ----

    private fun makeEffect(sid: Int): DynamicsProcessing {
        val cfg = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            true, BANDS,   // pre-EQ: the curve
            true, 2,       // compressor: the guard on the bass, nothing above
            false, 0,      // post-EQ
            false,         // limiter: none, as in the Full engine
        ).build()
        val dp = DynamicsProcessing(if (sid == 0) 1000 else Int.MAX_VALUE, sid, cfg)
        params?.let { Settings.of(it).applyTo(dp) }
        dp.setControlStatusListener { e, granted ->
            if (granted) params?.let { p -> runCatching { Settings.of(p).applyTo(e as DynamicsProcessing) } }
        }
        return dp
    }

    private fun onSnapshot(s: SessionSnapshot) {
        perApp.update(s.sessions.filter { it.isMediaLike }.map { it.sessionId })
    }

    private val announcedSessions = HashSet<Int>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val sid = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
            if (sid <= 0) return
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> announcedSessions += sid
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    announcedSessions -= sid
                    perApp.release(sid)
                }
            }
            perApp.update(announcedSessions, keepMs = 0)
        }
    }

    /** Everything one effect is set to. */
    private class Settings(val enabled: Boolean, val gainDB: Float, val eq: DynamicsProcessing.Eq, val mbc: DynamicsProcessing.Mbc) {
        fun applyTo(dp: DynamicsProcessing) {
            dp.setInputGainAllChannelsTo(gainDB)
            dp.setPreEqAllChannelsTo(eq)
            dp.setMbcAllChannelsTo(mbc)
            dp.enabled = enabled
        }

        companion object {
            fun of(p: EngineParams): Settings {
                val gains = DpCurve.bandGains(p.bands, BANDS)
                val eq = DynamicsProcessing.Eq(true, true, BANDS)
                for (i in 0 until BANDS) {
                    eq.setBand(i, DynamicsProcessing.EqBand(true, DpCurve.cutoff(i, BANDS).toFloat(), gains[i].toFloat()))
                }
                val guard = p.guard && !p.bypass
                val mbc = DynamicsProcessing.Mbc(true, guard, 2)
                // Bass that the gain pushes more than ALLOWED_DB past full scale is compressed 2:1,
                // slowly given back: close to the Full engine's guard, without its 4 dB cap.
                mbc.setBand(0, DynamicsProcessing.MbcBand(guard, DistortionGuard.SHELF_HZ.toFloat(), 5f, 3000f, 2f,
                    DistortionGuard.ALLOWED_DB.toFloat(), 0f, -90f, 1f, 0f, 0f))
                mbc.setBand(1, DynamicsProcessing.MbcBand(false, 24000f, 1f, 60f, 1f, 0f, 0f, -90f, 1f, 0f, 0f))
                return Settings(!p.bypass, if (p.bypass) 0f else p.gainDB.toFloat(), eq, mbc)
            }
        }
    }

    companion object {
        private const val TAG = "amx.simple"
        const val BANDS = 96
        private const val CHECK_MS = 2000L
    }
}

/** The EQ curve as DynamicsProcessing bands: log-spaced, each set to the curve at its centre. */
object DpCurve {
    private const val LO = 20.0
    private const val HI = 20000.0

    /** Upper edge of band [i]; the last one reaches past 20 kHz to the top. */
    fun cutoff(i: Int, n: Int): Double = if (i == n - 1) 24000.0 else LO * (HI / LO).pow((i + 1).toDouble() / n)

    fun centre(i: Int, n: Int): Double = LO * (HI / LO).pow((i + 0.5) / n)

    fun bandGains(bands: List<EQBand>, n: Int, sampleRate: Double = 48000.0): DoubleArray {
        val curve = EQCurve(bands, sampleRate)
        return DoubleArray(n) { curve.gainDB(centre(it, n)) }
    }
}
