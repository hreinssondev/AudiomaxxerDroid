package com.hreinsson.audiomaxxer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.EqService
import com.hreinsson.audiomaxxer.ui.AppModel

/**
 * "Start Audiomaxxer" without opening the app: invisible, gone as soon as the engine starts. Used by
 * the app icon's shortcut and the notification, and by the Quick Settings tile when the Full engine
 * has to start (Android only gives an activity the audio capture). Without PROJECT_MEDIA granted
 * over ADB, Android's capture prompt shows over whatever is on screen.
 */
class StartActivity : ComponentActivity() {

    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) {
            EqService.startFull(this, r.resultCode, data)
        } else {
            AppModel.engineFailed(EngineKind.FULL, "Capturing audio wasn't allowed.")
            if (AppModel.runningKind == null) startSimple()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppModel.init(this)
        if (savedInstanceState != null) return  // Android's prompt is already up; its answer comes to `projection`
        when {
            AppModel.startFromButton() -> finish()
            AppModel.buttonEngine == EngineKind.FULL -> {
                AppModel.beginStart(EngineKind.FULL)
                projection.launch(EqService.captureIntent(this))
            }
            else -> { startSimple(); finish() }
        }
    }

    private fun startSimple() {
        AppModel.beginStart(EngineKind.SIMPLE)
        EqService.startSimple(this)
    }
}
