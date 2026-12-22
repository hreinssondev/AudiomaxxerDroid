package com.hreinsson.audiomaxxer.audio

import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.DynamicsProcessing
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Reads the app sessions every 2 s, and at once whenever playback starts or stops anywhere, and
 * hands each snapshot to [onSnapshot] on the main thread.
 */
class SessionWatcher(context: Context, private val onSnapshot: (SessionSnapshot) -> Unit) {
    val tracker = SessionTracker(context)
    private val am = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var executor: ScheduledExecutorService? = null

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = poke()
    }

    fun start() {
        if (executor != null) return
        val ex = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "amx-sessions") }
        executor = ex
        am?.registerAudioPlaybackCallback(callback, main)
        ex.scheduleWithFixedDelay({ poll() }, 0, 2, TimeUnit.SECONDS)
    }

    fun stop() {
        am?.unregisterAudioPlaybackCallback(callback)
        executor?.shutdownNow()
        executor = null
    }

    fun poke() {
        try {
            executor?.execute { poll() }
        } catch (_: Exception) {
        }
    }

    private fun poll() {
        val s = try { tracker.snapshot() } catch (e: Exception) { Log.w("amx.sessions", "snapshot failed", e); null }
        if (s != null) main.post { onSnapshot(s) }
    }
}

/**
 * One audio effect per app session. Sessions that leave the dumps are kept for a while (a paused
 * player may drop out and come back), then released.
 */
class SessionEffects<E : DynamicsProcessing>(private val make: (sessionId: Int) -> E?) {
    private class Held<E>(val effect: E?, var lastSeen: Long, val failures: Int = 0) {
        private val made = lastSeen

        /** A failed attach is tried again after 2 s, then 4, 8… up to a minute. */
        fun retryDue(now: Long) = effect == null && now - made >= minOf(1000L shl minOf(failures, 6), 60_000L)
    }

    private val held = HashMap<Int, Held<E>>()

    val effects: List<E> get() = held.values.mapNotNull { it.effect }
    val count: Int get() = held.values.count { it.effect != null }

    /** Attaches to new sessions in [present], releases ones gone for longer than [keepMs]. */
    fun update(present: Collection<Int>, keepMs: Long = 30_000) {
        val now = SystemClock.elapsedRealtime()
        for (sid in present) {
            val h = held[sid]
            if (h != null && !h.retryDue(now)) {
                h.lastSeen = now
            } else {
                val e = try { make(sid) } catch (ex: Exception) {
                    if (h == null) ConnectionLog.add("can't attach to session $sid (${ex.message}): retrying")
                    null
                }
                // It may only have failed for a moment (Android's audio service was busy or restarting).
                held[sid] = Held(e, now, if (e == null) (h?.failures ?: 0) + 1 else 0)
            }
        }
        val gone = held.filter { (sid, h) -> sid !in present && now - h.lastSeen > keepMs }.keys
        for (sid in gone) release(sid)
    }

    fun release(sid: Int) {
        held.remove(sid)?.effect?.let { runCatching { it.release() } }
    }

    /** Lets sessions an effect couldn't attach to be tried again. */
    fun forgetFailed() {
        held.entries.removeAll { it.value.effect == null }
    }

    /** Android's audio service restarted: every effect it held is gone. */
    val isDead: Boolean get() = effects.firstOrNull()?.isDead == true

    /** Forgets the effects if they are gone; true if they were. */
    fun dropIfDead(): Boolean = isDead.also { if (it) releaseAll() }

    fun releaseAll() {
        for (sid in held.keys.toList()) release(sid)
    }
}

/** Its half in Android's audio service is gone (the service restarted), so it answers nothing. */
val DynamicsProcessing.isDead: Boolean get() = runCatching { getInputGainByChannelIndex(0) }.isFailure

/** An app's name, for "can't process" lists. */
fun appLabel(context: Context, pkg: String): String = try {
    val pm = context.packageManager
    @Suppress("DEPRECATION")
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (_: Exception) {
    pkg
}
