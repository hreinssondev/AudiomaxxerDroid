package com.hreinsson.audiomaxxer

import android.Manifest
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.hreinsson.audiomaxxer.audio.EngineKind
import com.hreinsson.audiomaxxer.audio.EqService
import com.hreinsson.audiomaxxer.ui.AppModel
import com.hreinsson.audiomaxxer.ui.AudiomaxxerTheme
import com.hreinsson.audiomaxxer.ui.MainScreen

class MainActivity : ComponentActivity() {

    /** Android's "allow capturing?" step for the Full engine (skipped once PROJECT_MEDIA is granted over ADB). */
    private val projection = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) EqService.startFull(this, r.resultCode, data)
        else AppModel.engineFailed(EngineKind.FULL, "Capturing audio wasn't allowed.")
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppModel.init(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            AudiomaxxerTheme {
                MainScreen()
                EngineStarter()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AppModel.refreshSetup()
    }

    /** Starts the engine that should run whenever it isn't the one running. */
    @Composable
    private fun EngineStarter() {
        val m = AppModel
        LaunchedEffect(m.wantedEngine, m.runningKind, m.stopped, m.starting) {
            if (m.stopped || m.starting != null) return@LaunchedEffect
            val want = m.wantedEngine
            if (m.runningKind == want) return@LaunchedEffect
            m.beginStart(want)
            when (want) {
                EngineKind.FULL -> {
                    val mpm = getSystemService(MediaProjectionManager::class.java)
                    val intent = if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    else mpm.createScreenCaptureIntent()
                    projection.launch(intent)
                }
                EngineKind.SIMPLE -> EqService.startSimple(this@MainActivity)
            }
        }
    }
}
