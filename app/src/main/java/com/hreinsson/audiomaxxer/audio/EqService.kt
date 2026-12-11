package com.hreinsson.audiomaxxer.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.IntentCompat
import com.hreinsson.audiomaxxer.MainActivity
import com.hreinsson.audiomaxxer.R
import com.hreinsson.audiomaxxer.ui.AppModel

/**
 * Keeps the app (and with it the engine) running while it's in the background. Started with the
 * engine to run; started again to switch engines; [ACTION_STOP] (the notification's button) stops.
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
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    AppModel.attach(FullEngine(applicationContext, projection) {
                        AppModel.engineFailed(EngineKind.FULL, "Audio capture was stopped")
                    })
                }
            }
            ACTION_SIMPLE -> startSimple()
            ACTION_STOP -> {
                AppModel.stoppedByUser()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                // Restarted by the system without a command: nothing to run (the Full engine
                // can't get its projection back without the app).
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startSimple() {
        goForeground(EngineKind.SIMPLE)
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

        fun notification(context: Context, kind: EngineKind): Notification {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "EQ running", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while Audiomaxxer processes your audio"
                    setShowBadge(false)
                })
            }
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = PendingIntent.getService(context, 1, Intent(context, EqService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_eq)
                .setContentTitle("Audiomaxxer")
                .setContentText(if (kind == EngineKind.FULL) "Full engine · EQ, crossfeed and guard" else "Simple engine")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
                .build()
        }
    }
}
