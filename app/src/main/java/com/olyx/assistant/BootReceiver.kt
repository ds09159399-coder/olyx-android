package com.olyx.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = OlyxPrefs(context)
            if (prefs.isLoggedIn && prefs.bgEnabled) {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, OlyxBackgroundService::class.java)
                )
            }
        }
    }
}
