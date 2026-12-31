package com.olyx.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 100% Free 24/7 Background Service for Olyx (no paid wake-word API key required!).
 * Keeps Olyx alive with a sleek persistent notification + 1-tap "Speak" button
 * that instantly triggers voice input from any screen or app.
 */
class OlyxBackgroundService : Service() {

    private val channelId = "olyx_active_channel"
    private val serviceId = 4001

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "Olyx 24/7 Background Assistant",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(serviceId, buildNotification())
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val speakIntent = Intent(this, MainActivity::class.java).apply {
            putExtra("AUTO_LISTEN", true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val speakPi = PendingIntent.getActivity(
            this, 1, speakIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Olyx is Ready")
            .setContentText("Active 24/7 • Tap Speak from any app")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_btn_speak_now, "Speak", speakPi)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
