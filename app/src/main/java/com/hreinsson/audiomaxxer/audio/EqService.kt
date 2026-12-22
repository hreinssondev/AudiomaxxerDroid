package com.hreinsson.audiomaxxer.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.IntentCompat
import com.hreinsson.audiomaxxer.MainActivity
import com.hreinsson.audiomaxxer.R
import com.hreinsson.audiomaxxer.StartActivity
import com.hreinsson.audiomaxxer.ui.AppModel

/**
 * Keeps the app (and with it the engine) running while it's in the background. Started with the
 * engine to run; started again to switch engines; [ACTION_STOP] (the notification's button) stops.
 *
 * It only ends when the user stops it. If Android ends the Full engine's capture, the Simple engine
 * takes over at once; if Android ends the whole app, it starts the service again and the Simple
 * engine runs (only an activity can start the Full one: opening the app, the tile or the
 * notification does).
 */
class EqService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_FULL -> {
                val data = intent.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                // The projection may only be taken once the service is in the foreground as one.
                goForeground(EngineKind.FULL)
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val projection = data?.let { runCatching { mpm.getMediaProjection(code, it) }.getOrNull() }
                if (projection == null) {
                    Log.w(TAG, "no media projection")
                    AppModel.engineFailed(EngineKind.FULL, "Android didn't allow capturing audio")
                    startSimple()
                } else {
                    AppModel.attach(FullEngine(applicationContext, projection) {
                        ConnectionLog.add("Android ended the capture: the Simple engine takes over")
                        AppModel.engineFailed(EngineKind.FULL, "Android stopped the audio capture", ended = true)
                        startSimple()
                    })
                    // Couldn't start after all.
                    if (AppModel.runningKind == null) startSimple()
                }
            }
            ACTION_SIMPLE -> startSimple()
            ACTION_STOP -> {
                AppModel.stoppedByUser()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // Started again by Android after it ended the app.
                ConnectionLog.add("started again by Android")
                if (AppModel.runningKind == null) startSimple()
            }
        }
        return START_STICKY
    }

    private fun startSimple() {
        try {
            goForeground(EngineKind.SIMPLE)
        } catch (e: Exception) {
            // Android doesn't let it run from the background now.
            ConnectionLog.add("the Simple engine wasn't allowed to start: ${e.message}")
            AppModel.engineFailed(EngineKind.SIMPLE, "Android didn't allow starting")
            stopSelf()
            return
        }
        AppModel.attach(SimpleEngine(applicationContext))
    }

    override fun onDestroy() {
        AppModel.detach()
        super.onDestroy()
    }

    private fun goForeground(kind: EngineKind) {
        val type = when (kind) {
            EngineKind.FULL -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            EngineKind.SIMPLE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        startForeground(NOTIFICATION_ID, notification(this, kind), type)
    }

    companion object {
        private const val TAG = "amx.service"
        const val ACTION_FULL = "com.hreinsson.audiomaxxer.FULL"
        const val ACTION_SIMPLE = "com.hreinsson.audiomaxxer.SIMPLE"
        const val ACTION_STOP = "com.hreinsson.audiomaxxer.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "engine"
        private const val NOTIFICATION_ID = 1

        fun startFull(context: Context, resultCode: Int, data: Intent) {
            context.startForegroundService(Intent(context, EqService::class.java)
                .setAction(ACTION_FULL).putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data))
        }

        fun startSimple(context: Context) {
            context.startForegroundService(Intent(context, EqService::class.java).setAction(ACTION_SIMPLE))
        }

        /** Android's "allow capturing?" step for the Full engine: start it for a result. */
        fun captureIntent(context: Context): Intent {
            val mpm = context.getSystemService(MediaProjectionManager::class.java)
            return if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else mpm.createScreenCaptureIntent()
        }

        fun notification(context: Context, kind: EngineKind): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "EQ running", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while Audiomaxxer processes your audio"
                    setShowBadge(false)
                })
            }
            // Simple only stands in for the Full engine: a tap goes back to Full.
            val standIn = kind == EngineKind.SIMPLE && AppModel.buttonEngine == EngineKind.FULL
            val open = if (standIn) PendingIntent.getActivity(context, 3,
                Intent(context, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            else PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = PendingIntent.getService(context, 1, Intent(context, EqService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_eq)
                .setContentTitle("Audiomaxxer")
                .setContentText(when {
                    kind == EngineKind.FULL -> "Full engine · EQ, crossfeed and guard"
                    standIn -> "Simple engine · tap for Full again"
                    else -> "Simple engine"
                })
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
                .build()
        }
    }
}
