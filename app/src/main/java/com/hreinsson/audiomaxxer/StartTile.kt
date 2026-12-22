package com.hreinsson.audiomaxxer

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.hreinsson.audiomaxxer.ui.AppModel

/**
 * The "Start Audiomaxxer" button in Quick Settings (the iPhone app's Control Center button): starts
 * the EQ without opening the app, or restarts its audio if it is already running.
 */
class StartTile : TileService() {

    override fun onStartListening() {
        shown = this
        AppModel.refreshSetup()
        update()
    }

    override fun onStopListening() {
        if (shown === this) shown = null
    }

    override fun onDestroy() {
        if (shown === this) shown = null
        super.onDestroy()
    }

    override fun onClick() {
        if (!AppModel.startFromButton()) openStartActivity()
        update()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openStartActivity() {
        val intent = Intent(this, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun update() {
        val tile = qsTile ?: return
        val running = AppModel.runningKind
        tile.state = if (running != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            running != null -> "Running"
            AppModel.starting != null -> "Starting…"
            else -> "Tap to start"
        }
        tile.updateTile()
    }

    companion object {
        /** The tile while Quick Settings shows it. */
        @SuppressLint("StaticFieldLeak")  // cleared when it is hidden or destroyed
        private var shown: StartTile? = null

        /** The engine started or stopped: show it. */
        fun refresh() {
            shown?.update()
        }
    }
}
