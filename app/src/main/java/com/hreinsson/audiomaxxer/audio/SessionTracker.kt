package com.hreinsson.audiomaxxer.audio

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.io.FileInputStream

/** One app's audio session, as Android's audio services list it. */
data class AppSession(val sessionId: Int, val uid: Int, val usage: String) {
    /** Music, games and untagged audio: what playback capture takes, and what we EQ. */
    val isMediaLike: Boolean
        get() = usage.endsWith("USAGE_MEDIA") || usage.endsWith("USAGE_GAME") || usage.endsWith("USAGE_UNKNOWN")
}

data class SessionSnapshot(
    val sessions: List<AppSession>,
    /** Packages that don't allow their audio to be captured (manifest or policy). */
    val captureBlocked: Set<String>,
)

/**
 * Finds the apps' audio sessions. Android has no public API for that, so this reads the audio
 * services' dumps, which needs the DUMP permission (granted once over ADB). Apps that announce
 * their sessions (ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) are handled in [SessionBroadcasts].
 */
class SessionTracker(private val context: Context) {

    val hasDumpPermission: Boolean
        get() = context.checkSelfPermission(DUMP) == PackageManager.PERMISSION_GRANTED

    /** Blocking (a few ms): call off the main thread. Null without the permission or on failure. */
    fun snapshot(): SessionSnapshot? {
        if (!hasDumpPermission) return null
        val me = Process.myUid()
        val policy = dump("media.audio_policy")
        var sessions = policy?.let { DumpParser.policySessions(it) }.orEmpty()
        if (sessions.isEmpty()) {
            sessions = dump("audio")?.let { DumpParser.playbackSessions(it) }.orEmpty()
        }
        val blocked = policy?.let { DumpParser.captureBlocked(it) }.orEmpty()
        if (policy == null && sessions.isEmpty()) return null
        return SessionSnapshot(sessions.filter { it.uid != me && it.sessionId > 0 }.distinctBy { it.sessionId }, blocked)
    }

    fun packagesForUid(uid: Int): List<String> =
        context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()

    /** A service's dump as text: through its binder, else by running dumpsys. */
    private fun dump(service: String): String? = dumpViaBinder(service) ?: dumpViaShell(service)

    private fun dumpViaBinder(service: String): String? = try {
        @Suppress("PrivateApi")
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, service) as? IBinder
        if (binder == null) null else {
            val pipe = ParcelFileDescriptor.createPipe()
            binder.dumpAsync(pipe[1].fileDescriptor, arrayOf())
            pipe[1].close()
            FileInputStream(pipe[0].fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }
                .also { pipe[0].close() }
        }
    } catch (e: Throwable) {
        if (!loggedBinderFailure) {
            Log.w(TAG, "binder dump of $service failed: $e")
            loggedBinderFailure = true
        }
        null
    }

    private fun dumpViaShell(service: String): String? = try {
        val p = ProcessBuilder("/system/bin/dumpsys", service).redirectErrorStream(true).start()
        val text = p.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        p.waitFor()
        text.takeIf { it.isNotBlank() && !it.contains("Permission Denial") }
    } catch (e: Throwable) {
        Log.w(TAG, "dumpsys $service failed: $e")
        null
    }

    private var loggedBinderFailure = false

    companion object {
        const val DUMP = "android.permission.DUMP"
        private const val TAG = "amx.sessions"
    }
}

/** Parsers for the dump formats (checked on Android 16; older formats kept as fallbacks). */
object DumpParser {
    // media.audio_policy, Android 13+:  "Session ID: 121; uid 10156; State: Active"
    // older:                             "Session Id: 121 UID: 10156"
    // …then, a line or two later:        "Attributes: { Content type: … Usage: AUDIO_USAGE_MEDIA …"
    private val policySession =
        Regex("""Session I[Dd]:\s*(\d+);?\s+(?:UID:|uid)\s*(\d+)[^\n]*\n(?:[^\n]*\n){0,3}?[^\n]*Usage:\s*(\w+)""")

    // audio: "AudioPlaybackConfiguration piid:127 … u/pid:10156/3960 state:started attr:AudioAttributes: usage=USAGE_MEDIA … sessionId:121"
    private val playbackConfig =
        Regex("""AudioPlaybackConfiguration[^\n]*?u/pid:(\d+)/\d+[^\n]*?usage=(\w+)[^\n]*?sessionId:(\d+)""")

    // media.audio_policy: "- uid=10156, allowPlaybackCapture=true , packageName=com.google.android.apps.youtube.music"
    private val captureLog = Regex("""allowPlaybackCapture=(\w+)\s*,\s*packageName=(\S+)""")

    fun policySessions(text: String): List<AppSession> =
        policySession.findAll(text).mapNotNull { m ->
            val sid = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val uid = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            AppSession(sid, uid, m.groupValues[3])
        }.toList()

    fun playbackSessions(text: String): List<AppSession> =
        playbackConfig.findAll(text).mapNotNull { m ->
            val uid = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val sid = m.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            AppSession(sid, uid, m.groupValues[2])
        }.toList()

    /** The newest entry per package wins (the log is in time order). */
    fun captureBlocked(text: String): Set<String> {
        val allowed = LinkedHashMap<String, Boolean>()
        captureLog.findAll(text).forEach { m ->
            allowed[m.groupValues[2].removePrefix("shared:")] = m.groupValues[1].equals("true", ignoreCase = true)
        }
        return allowed.filterValues { !it }.keys
    }
}
