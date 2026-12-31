package com.olyx.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings

object OlyxActionExecutor {

    fun executeAll(context: Context, actions: List<OlyxAction>) {
        actions.forEach { execute(context, it) }
    }

    fun execute(context: Context, action: OlyxAction) {
        val type = action.type.lowercase()
        val target = action.target.trim()
        val msg = action.message.trim()

        runCatching {
            when (type) {
                "launch_app" -> launchAppByName(context, target)
                "dial" -> context.startActivity(
                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:${target.replace(" ", "")}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "whatsapp" -> {
                    val phone = target.replace(Regex("[^0-9]"), "")
                    val uri = if (phone.isNotEmpty()) {
                        Uri.parse("https://wa.me/$phone?text=${Uri.encode(msg)}")
                    } else {
                        Uri.parse("https://wa.me/?text=${Uri.encode(msg)}")
                    }
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                "youtube" -> context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "web_search" -> context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "maps" -> context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(target)}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "open_url" -> {
                    val full = if (target.startsWith("http")) target else "https://$target"
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(full)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                "email" -> {
                    val parts = msg.split("|")
                    val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$target")).apply {
                        putExtra(Intent.EXTRA_SUBJECT, parts.getOrElse(0) { "" })
                        putExtra(Intent.EXTRA_TEXT, parts.getOrElse(1) { "" })
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(i)
                }
                "alarm" -> {
                    val hm = target.split(":")
                    val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, hm.getOrNull(0)?.toIntOrNull() ?: 7)
                        putExtra(AlarmClock.EXTRA_MINUTES, hm.getOrNull(1)?.toIntOrNull() ?: 0)
                        putExtra(AlarmClock.EXTRA_MESSAGE, msg.ifEmpty { "Olyx Alarm" })
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(i)
                }
                "torch_on" -> setTorch(context, true)
                "torch_off" -> setTorch(context, false)
                "volume_up" -> adjustVolume(context, AudioManager.ADJUST_RAISE)
                "volume_down" -> adjustVolume(context, AudioManager.ADJUST_LOWER)
                "volume_mute" -> adjustVolume(context, AudioManager.ADJUST_MUTE)
                "volume_max" -> {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
                }
                "wifi_settings" -> context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "bt_settings" -> context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "ui_back" -> OlyxAccessibilityService.instance?.goBack()
                "ui_home" -> OlyxAccessibilityService.instance?.goHome()
                "ui_recents" -> OlyxAccessibilityService.instance?.openRecents()
                "ui_notifications" -> OlyxAccessibilityService.instance?.openNotifications()
                "ui_scroll_down" -> OlyxAccessibilityService.instance?.swipe(down = true)
                "ui_scroll_up" -> OlyxAccessibilityService.instance?.swipe(down = false)
                "ui_tap_text" -> OlyxAccessibilityService.instance?.tapByText(target)
                "ui_type_text" -> OlyxAccessibilityService.instance?.typeText(target)
                else -> Unit
            }
        }
    }

    private fun setTorch(context: Context, on: Boolean) {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val camId = cm.cameraIdList.firstOrNull() ?: return
        cm.setTorchMode(camId, on)
    }

    private fun adjustVolume(context: Context, direction: Int) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun launchAppByName(context: Context, query: String) {
        val pm = context.packageManager
        val needle = query.lowercase().trim()
        val match = pm.getInstalledApplications(0).firstOrNull { app ->
            pm.getApplicationLabel(app).toString().lowercase().contains(needle)
        } ?: return
        val launch = pm.getLaunchIntentForPackage(match.packageName) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
    }
}
