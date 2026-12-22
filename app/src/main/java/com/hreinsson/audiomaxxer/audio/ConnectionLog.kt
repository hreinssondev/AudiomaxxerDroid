package com.hreinsson.audiomaxxer.audio

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.hreinsson.audiomaxxer.BuildConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A short on-device record of what keeps the EQ running or stops it: engines starting, stopping and
 * recovering, the output changing, and how the last run ended. So "I had to open the app again" can
 * be read afterwards instead of guessed.
 *
 * connection.log in the app's external cache, at most ~512 KB (the older half goes). It never leaves
 * the phone. To read it on a computer:
 *
 *     adb pull /sdcard/Android/data/com.hreinsson.audiomaxxer/cache/connection.log
 */
object ConnectionLog {
    private const val TAG = "amx.log"
    private const val MAX_BYTES = 512 * 1024
    private const val BEAT_MS = 15_000L
    private const val SUMMARY_MS = 30 * 60_000L

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "amx-log") }
    private val json = Json { ignoreUnknownKeys = true }
    private val started = System.currentTimeMillis()
    private val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    /** Only touched on [writer]. */
    private var dir: File? = null
    private val stampFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    /** Adds a line: the time and the text. */
    fun add(text: String) {
        Log.i(TAG, text)
        val now = System.currentTimeMillis()
        onWriter { append("${stamp(now)} $text\n") }
    }

    /** Waits (briefly) until everything added so far is written: the process may end next. */
    fun flush() {
        runCatching { writer.submit {}.get(500, TimeUnit.MILLISECONDS) }
    }

    private fun onWriter(f: () -> Unit) {
        writer.execute { runCatching(f).onFailure { Log.w(TAG, "couldn't write: $it") } }
    }

    private fun stamp(t: Long) = stampFormat.format(Date(t))

    private fun append(line: String) {
        val f = File(dir ?: return, "connection.log")
        f.appendText(line)
        if (f.length() > MAX_BYTES) f.writeBytes(newestHalf(f.readBytes(), MAX_BYTES / 2))
    }

    /** The last [keep] bytes, from a line start. */
    internal fun newestHalf(all: ByteArray, keep: Int): ByteArray {
        val from = (all.size - keep).coerceAtLeast(0)
        if (from == 0) return all
        val nl = (from until all.size).firstOrNull { all[it] == '\n'.code.toByte() } ?: return ByteArray(0)
        return all.copyOfRange(nl + 1, all.size)
    }

    // ---- still running ----

    /** What the engine was doing, noted every 15 s: the next run reads from it when the last one ended. */
    @Serializable
    internal data class Alive(
        val at: Long,
        val started: Long,
        val version: String,
        val state: String,
        /** The engine was stopped (by the user, or because it failed): nothing was cut off. */
        val ended: Boolean = false,
    )

    // Main thread only.
    private var lastBeat = 0L
    private var lastSummaryAt = 0L
    private var lastSummaryCpu = 0L

    /** First thing in a run: says how the last one ended if its engine was still running then. */
    fun appStarted(context: Context) {
        val app = context.applicationContext
        onWriter {
            dir = app.externalCacheDir ?: app.cacheDir
            val f = File(dir, "alive.json")
            val last = if (f.exists()) runCatching { json.decodeFromString<Alive>(f.readText()) }.getOrNull() else null
            if (last != null && !last.ended) {
                val booted = System.currentTimeMillis() - SystemClock.elapsedRealtime()
                append("${stamp(started)} last run: alive until ${stamp(last.at)} after ${span(last.at - last.started)}, " +
                    "${last.state}; ${howItEnded(last, booted, version, exitReason(app))}\n")
                f.delete()  // said once
            }
            append("${stamp(started)} app started, $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n")
        }
    }

    internal fun howItEnded(last: Alive, booted: Long, version: String, reason: String?): String = when {
        last.at < booted -> "the phone has restarted since"
        last.version != version -> "it was updated from ${last.version}"
        else -> reason ?: "it ended without notice"
    }

    /** Why Android says the last process ended (Android 11+). */
    private fun exitReason(context: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val am = context.getSystemService(ActivityManager::class.java) ?: return null
        val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return null
        val what = when (info.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Android closed it to free memory"
            ApplicationExitInfo.REASON_CRASH -> "it crashed"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "it crashed in native code"
            ApplicationExitInfo.REASON_ANR -> "it stopped responding"
            ApplicationExitInfo.REASON_SIGNALED -> "it was killed (signal ${info.status})"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Android closed it for using too much power"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "it was force-stopped or updated"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission was taken away"
            else -> "it ended (reason ${info.reason})"
        }
        return "$what at ${stamp(info.timestamp)}" + (info.description?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
    }

    /** Called ~10× a second while an engine runs: notes [state] every 15 s, and adds a line with the CPU used every half hour. */
    fun beat(state: () -> String) {
        val now = SystemClock.elapsedRealtime()
        if (lastBeat != 0L && now - lastBeat < BEAT_MS) return
        lastBeat = now
        val s = state()
        note(s, ended = false)
        val cpu = Process.getElapsedCpuTime()
        if (lastSummaryAt == 0L) { lastSummaryAt = now; lastSummaryCpu = cpu; return }
        if (now - lastSummaryAt < SUMMARY_MS) return
        val load = (cpu - lastSummaryCpu) * 100.0 / (now - lastSummaryAt)
        lastSummaryAt = now
        lastSummaryCpu = cpu
        add("still running after ${span(System.currentTimeMillis() - started)}, " +
            "CPU ${"%.1f".format(Locale.US, load)} % since the last such line, $s")
    }

    /** The engine was stopped on purpose, or gave up: the next run has nothing to explain. */
    fun engineStopped(state: String) {
        lastBeat = 0L
        lastSummaryAt = 0L
        note(state, ended = true)
    }

    private fun note(state: String, ended: Boolean) {
        val a = Alive(System.currentTimeMillis(), started, version, state, ended)
        onWriter { dir?.let { File(it, "alive.json").writeText(json.encodeToString(Alive.serializer(), a)) } }
    }

    internal fun span(ms: Long): String {
        val min = ms / 60_000
        return if (min < 60) "$min min" else "%.1f h".format(Locale.US, ms / 3_600_000.0)
    }
}
