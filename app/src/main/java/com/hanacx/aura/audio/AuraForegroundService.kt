package com.hanacx.aura.audio

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hanacx.aura.MainActivity

/**
 * Hands a freshly created MediaProjection to the UI. On Android 14+ the projection may only be created
 * AFTER a foreground service of type mediaProjection is running, so the service creates it, not the Activity.
 */
object ProjectionHub {
    @Volatile var listener: ((MediaProjection?, String?) -> Unit)? = null
}

class AuraForegroundService : Service() {
    companion object {
        const val CH_ID = "aura_playback_channel"
        const val NOTIF_ID = 1016
        const val EXTRA_TITLE = "title"
        const val EXTRA_SUB = "sub"
        const val EXTRA_PROJECTION = "with_projection"
        const val EXTRA_MIC = "with_mic"
        const val EXTRA_PROJ_CODE = "proj_code"
        const val EXTRA_PROJ_DATA = "proj_data"
        const val ACTION_STOP = "com.hanacx.aura.STOP"
        const val ACTION_CLEAR_CAPTURE = "com.hanacx.aura.CLEAR_CAPTURE"
    }

    private var withProj = false
    private var withMic = false

    override fun onCreate() {
        super.onCreate()
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CH_ID) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CH_ID, "AURA OS Audio Engine", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CLEAR_CAPTURE -> { withProj = false; withMic = false }
        }

        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "AURA OS // HANAC-X"
        val sub = intent?.getStringExtra(EXTRA_SUB) ?: "64-bit Float DSP Active"
        // Types accumulate: re-posting the notification for the next track must not drop an active capture type.
        if (intent?.getBooleanExtra(EXTRA_PROJECTION, false) == true) withProj = true
        if (intent?.getBooleanExtra(EXTRA_MIC, false) == true) withMic = true
        val projCode = intent?.getIntExtra(EXTRA_PROJ_CODE, 0) ?: 0
        val projData = intent?.getParcelableExtra<Intent>(EXTRA_PROJ_DATA)

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CH_ID)
            .setContentTitle(title)
            .setContentText(sub)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .build()

        val micAllowed = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (withProj) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                // The microphone type throws SecurityException unless RECORD_AUDIO is already granted.
                if (withMic && micAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIF_ID, notif, type)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            if (projData != null) deliver(null, "เริ่ม Foreground Service ไม่สำเร็จ: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }

        // Only now (service is foreground with the projection type) is it legal to create the MediaProjection.
        if (projData != null) {
            try {
                val mgr = getSystemService(MediaProjectionManager::class.java)
                val proj = mgr.getMediaProjection(projCode, projData)
                if (proj == null) deliver(null, "ไม่สามารถเปิด MediaProjection ได้") else deliver(proj, null)
            } catch (e: Exception) {
                deliver(null, "MediaProjection ผิดพลาด: ${e.message}")
            }
        }
        return START_NOT_STICKY
    }

    private fun deliver(proj: MediaProjection?, err: String?) {
        val l = ProjectionHub.listener
        ProjectionHub.listener = null
        l?.invoke(proj, err)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
