package com.olyx.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import android.telephony.SmsManager
import android.widget.Toast
import androidx.core.content.ContextCompat

object OlyxActionExecutor {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun executeAll(context: Context, actions: List<OlyxAction>) {
        actions.forEach { execute(context, it) }
    }

    fun execute(context: Context, action: OlyxAction) {
        val type = action.type.lowercase().trim()
        val target = action.target.trim()
        val message = action.message.trim()

        runCatching {
            when (type) {
                "launch_app", "open_app" -> launchAppByName(context, target)

                "dial", "call" -> {
                    val number = OlyxContactResolver.resolvePhone(context, target)
                    if (number.isNotEmpty()) {
                        placeCall(context, number)
                    } else {
                        showToast(context, "Contact \"$target\" not found")
                    }
                }

                "whatsapp", "send_whatsapp" -> {
                    val resolved = OlyxContactResolver.resolvePhone(context, target)
                    var cleanPhone = resolved.replace(Regex("[^0-9]"), "")
                    if (cleanPhone.length == 10) cleanPhone = "91$cleanPhone"
                    val uri = if (cleanPhone.isNotEmpty()) {
                        Uri.parse("https://wa.me/$cleanPhone?text=${Uri.encode(message)}")
                    } else {
                        Uri.parse("https://api.whatsapp.com/send?text=${Uri.encode(message)}")
                    }
                    startActivitySafe(context, Intent(Intent.ACTION_VIEW, uri))
                    if (message.isNotEmpty() && OlyxAccessibilityService.isEnabled()) {
                        scheduleAutoTapSend(attempts = 3)
                    }
                }

                "sms", "send_sms", "message", "send_message" -> {
                    val number = OlyxContactResolver.resolvePhone(context, target)
                    if (number.isNotEmpty() && message.isNotEmpty()) {
                        sendSmsDirect(context, number, message)
                    } else if (number.isNotEmpty()) {
                        startActivitySafe(
                            context,
                            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                                putExtra("sms_body", message)
                            }
                        )
                    } else {
                        showToast(context, "Contact \"$target\" not found")
                    }
                }

                "adjust_volume" -> {
                    when (target.lowercase()) {
                        "up", "raise", "high" -> adjustVolume(context, AudioManager.ADJUST_RAISE)
                        "down", "lower", "low" -> adjustVolume(context, AudioManager.ADJUST_LOWER)
                        "max", "full" -> setVolumeMax(context)
                        "mute", "silent" -> adjustVolume(context, AudioManager.ADJUST_MUTE)
                        else -> Unit
                    }
                }

                "youtube" -> {
                    val q = Uri.encode(target.ifBlank { message })
                    startActivitySafe(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$q"))
                    )
                }

                "web_search", "google_search", "search" -> {
                    val q = Uri.encode(target.ifBlank { message })
                    startActivitySafe(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q"))
                    )
                }

                "maps", "navigate" -> {
                    val q = Uri.encode(target.ifBlank { message })
                    startActivitySafe(
                        context,
                        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q"))
                    )
                }

                "open_url", "url" -> {
                    val url = if (target.startsWith("http://") || target.startsWith("https://")) {
                        target
                    } else {
                        "https://$target"
                    }
                    startActivitySafe(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }

                "email" -> {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$target")).apply {
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                    startActivitySafe(context, intent)
                }

                "alarm" -> {
                    val parts = target.split(":")
                    val hour = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 7
                    val minute = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                        putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                        putExtra(AlarmClock.EXTRA_MESSAGE, message.ifBlank { "Olyx Alarm" })
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    }
                    startActivitySafe(context, intent)
                }

                "torch_on", "flashlight_on" -> setTorch(context, true)
                "torch_off", "flashlight_off" -> setTorch(context, false)
                "volume_up" -> adjustVolume(context, AudioManager.ADJUST_RAISE)
                "volume_down" -> adjustVolume(context, AudioManager.ADJUST_LOWER)
                "volume_mute" -> adjustVolume(context, AudioManager.ADJUST_MUTE)
                "volume_max" -> setVolumeMax(context)
                "wifi_settings" -> startActivitySafe(context, Intent(Settings.ACTION_WIFI_SETTINGS))
                "bt_settings", "bluetooth_settings" -> startActivitySafe(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                "accessibility_settings" -> startActivitySafe(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                "ui_back" -> OlyxAccessibilityService.instance?.goBack()
                "ui_home" -> OlyxAccessibilityService.instance?.goHome()
                "ui_recents" -> OlyxAccessibilityService.instance?.openRecents()
                "ui_notifications" -> OlyxAccessibilityService.instance?.openNotifications()
                "ui_scroll_down" -> OlyxAccessibilityService.instance?.swipe(down = true)
                "ui_scroll_up" -> OlyxAccessibilityService.instance?.swipe(down = false)
                "ui_tap_text" -> OlyxAccessibilityService.instance?.tapByText(target.ifBlank { message })
                "ui_type_text" -> OlyxAccessibilityService.instance?.typeText(target.ifBlank { message })
                else -> Unit
            }
            Unit
        }
    }

    private fun placeCall(context: Context, number: String) {
        val hasCallPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCallPermission) Intent.ACTION_CALL else Intent.ACTION_DIAL
        startActivitySafe(context, Intent(action, Uri.parse("tel:$number")))
    }

    private fun sendSmsDirect(context: Context, number: String, message: String) {
        val hasSmsPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasSmsPermission) {
            runCatching {
                val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
                smsManager.sendTextMessage(number, null, message, null, null)
                showToast(context, "SMS sent to $number")
            }.onFailure {
                startActivitySafe(
                    context,
                    Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                        putExtra("sms_body", message)
                    }
                )
            }
        } else {
            startActivitySafe(
                context,
                Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                    putExtra("sms_body", message)
                }
            )
        }
    }

    private fun scheduleAutoTapSend(attempts: Int) {
        var remaining = attempts
        fun tryTap() {
            if (remaining <= 0) return
            remaining--
            mainHandler.postDelayed({
                val svc = OlyxAccessibilityService.instance ?: return@postDelayed
                val tapped = svc.tapByText("Send")
                if (!tapped && remaining > 0) tryTap()
            }, 1400L)
        }
        tryTap()
    }

    private fun showToast(context: Context, msg: String) {
        mainHandler.post { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun startActivitySafe(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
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

    private fun setVolumeMax(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
    }

    private fun launchAppByName(context: Context, query: String) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return
        val pm = context.packageManager

        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase() == q
        }
        val contains = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString().trim().lowercase()
            label.contains(q) || it.activityInfo.packageName.lowercase().contains(q)
        }
        val pkg = contains?.activityInfo?.packageName ?: return
        val launchIntent = pm.getLaunchIntentForPackage(pkg) ?: return
        startActivitySafe(context, launchIntent)
    }
}
