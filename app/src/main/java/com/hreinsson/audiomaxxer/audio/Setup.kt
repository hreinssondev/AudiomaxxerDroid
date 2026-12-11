package com.hreinsson.audiomaxxer.audio

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process

/** What the Full engine needs, checked live. */
data class SetupState(
    /** Granted over ADB: lets the app find (and mute) the apps' audio sessions. */
    val dump: Boolean,
    /** Granted over ADB: no "start recording?" prompt each time the Full engine starts. Optional. */
    val projectMedia: Boolean,
    /** Asked in the app: playback capture counts as recording. */
    val recordAudio: Boolean,
) {
    /** Everything the Full engine can't run without. */
    val fullReady: Boolean get() = dump && recordAudio

    companion object {
        fun read(context: Context): SetupState {
            val dump = context.checkSelfPermission(SessionTracker.DUMP) == PackageManager.PERMISSION_GRANTED
            val rec = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val project = try {
                val ops = context.getSystemService(AppOpsManager::class.java)
                ops.unsafeCheckOpNoThrow("android:project_media", Process.myUid(), context.packageName) ==
                    AppOpsManager.MODE_ALLOWED
            } catch (_: Exception) {
                false
            }
            return SetupState(dump, project, rec)
        }

        /** The one-time commands, run from a computer with the phone connected (USB debugging on). */
        fun adbCommands(pkg: String): List<String> = listOf(
            "adb shell pm grant $pkg android.permission.DUMP",
            "adb shell appops set $pkg PROJECT_MEDIA allow",
        )
    }
}
