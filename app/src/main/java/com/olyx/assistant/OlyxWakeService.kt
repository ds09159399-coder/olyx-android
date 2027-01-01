package com.olyx.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener as AndroidRecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener as VoskRecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.ZipInputStream

class OlyxWakeService : Service(), VoskRecognitionListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var voskModel: Model? = null
    private var voskService: SpeechService? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var voicePlayer: OlyxVoicePlayer? = null

    private var isDownloadingModel = false
    private var isCommandMode = false
    private var lastWakeTimestamp = 0L

    private val wakeTokens = listOf(
        "hey", "hay", "olyx", "olix", "olex", "alex", "alice",
        "alix", "elix", "oliver", "felix", "suno", "sunno", "jarvis",
        "okay alex", "ok alex", "ok alice", "hey alex", "hey alice"
    )

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        voicePlayer = OlyxVoicePlayer(applicationContext)
        startForegroundCompat("Say “Hey Olyx”")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopVosk()
                stopCommandRecognizer()
                voicePlayer?.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_MANUAL_LISTEN -> {
                voicePlayer?.stop()
                enterCommandCapture(wakeScreen = false)
                return START_STICKY
            }
            ACTION_STOP_SPEAKING -> {
                voicePlayer?.stop()
                broadcastState("IDLE", "Say “Hey Olyx”")
                resumeVoskSoon()
                return START_STICKY
            }
            else -> {
                if (OlyxPrefs.isWakeEnabled(this) && OlyxPrefs.isLoggedIn(this)) {
                    ensureModelAndStartVosk()
                } else {
                    stopVosk()
                    updateNotification("Olyx ready • Tap Speak")
                    broadcastState("IDLE", "Tap to speak")
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundCompat(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureModelAndStartVosk() {
        if (voskService != null || isDownloadingModel || isCommandMode) return
        val modelDir = File(filesDir, MODEL_DIR_NAME)
        if (File(modelDir, "conf/model.conf").exists() || File(modelDir, "am/final.mdl").exists()) {
            initVosk(modelDir)
            return
        }

        isDownloadingModel = true
        updateNotification("Setting up wake model… 0%")
        broadcastState("THINKING", "Downloading wake model…")

        scope.launch {
            val ok = withContext(Dispatchers.IO) { downloadAndExtractModel(modelDir) }
            isDownloadingModel = false
            if (ok) {
                initVosk(modelDir)
            } else {
                updateNotification("Wake model unavailable • Use Mic")
                broadcastState("IDLE", "Tap orb to speak")
            }
        }
    }

    private fun downloadAndExtractModel(targetDir: File): Boolean {
        val zipFile = File(cacheDir, "vosk_en_in.zip")
        return runCatching {
            val conn = (URL(VOSK_MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30000
                readTimeout = 90000
                instanceFollowRedirects = true
            }
            val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            var lastPercent = -1

            conn.inputStream.use { input ->
                FileOutputStream(zipFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPercent && pct % 10 == 0) {
                            lastPercent = pct
                            mainHandler.post {
                                updateNotification("Wake model setup… $pct%")
                                broadcastState("THINKING", "Setup $pct%")
                            }
                        }
                    }
                }
            }
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name.replace("\\", "/")
                    val stripped = rawName.substringAfter("/", rawName)
                    if (stripped.isBlank() || stripped.contains("..")) {
                        zis.closeEntry()
                        continue
                    }
                    val outFile = File(targetDir, stripped)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                fos.write(buffer, 0, read)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            zipFile.delete()
            File(targetDir, "conf/model.conf").exists() || File(targetDir, "am/final.mdl").exists()
        }.getOrElse {
            zipFile.delete()
            false
        }
    }

    private fun initVosk(modelDir: File) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (voskModel == null) voskModel = Model(modelDir.absolutePath)
                    true
                }.getOrDefault(false)
            }
            if (!loaded || voskModel == null) {
                updateNotification("Wake engine error • Use Mic")
                broadcastState("IDLE", "Tap orb to speak")
                return@launch
            }
            startVoskListening()
        }
    }

    private fun startVoskListening() {
        if (isCommandMode || !OlyxPrefs.isWakeEnabled(this)) return
        stopVosk()
        runCatching {
            val recognizer = Recognizer(voskModel, 16000.0f)
            val svc = SpeechService(recognizer, 16000.0f)
            voskService = svc
            svc.startListening(this)
            updateNotification("Say “Hey Olyx”")
            broadcastState("IDLE", "Say “Hey Olyx”")
        }.onFailure {
            updateNotification("Mic busy • Tap orb")
        }
    }

    private fun stopVosk() {
        runCatching {
            voskService?.stop()
            voskService?.shutdown()
        }
        voskService = null
    }

    override fun onPartialResult(hypothesis: String?) = checkWakePhrase(hypothesis)
    override fun onResult(hypothesis: String?) = checkWakePhrase(hypothesis)
    override fun onFinalResult(hypothesis: String?) = checkWakePhrase(hypothesis)

    override fun onError(exception: Exception?) {
        if (!isCommandMode && OlyxPrefs.isWakeEnabled(this)) resumeVoskSoon(1800)
    }

    override fun onTimeout() {
        if (!isCommandMode && OlyxPrefs.isWakeEnabled(this)) resumeVoskSoon(700)
    }

    private fun checkWakePhrase(rawJson: String?) {
        if (rawJson.isNullOrBlank() || isCommandMode) return
        val now = System.currentTimeMillis()
        if (now - lastWakeTimestamp < 2400L) return

        val text = runCatching {
            val obj = JSONObject(rawJson)
            obj.optString("partial").ifBlank { obj.optString("text") }.lowercase().trim()
        }.getOrDefault("")
        if (text.isBlank()) return

        val words = text.split(Regex("\\s+"))
        val matched = wakeTokens.any { token ->
            if (token.contains(" ")) text.contains(token) else words.contains(token)
        }
        if (matched) {
            lastWakeTimestamp = now
            stopVosk()
            scope.launch {
                // Optional on-device Voice Match check
                if (OlyxPrefs.isVoiceMatchEnabled(this@OlyxWakeService) &&
                    OlyxPrefs.hasVoiceProfile(this@OlyxWakeService)
                ) {
                    val sample = OlyxVoiceMatch.recordSampleVector(900L)
                    if (sample != null && !OlyxVoiceMatch.matchesSavedProfile(this@OlyxWakeService, sample)) {
                        broadcastState("IDLE", "Voice not matched")
                        resumeVoskSoon(400)
                        return@launch
                    }
                }
                vibrateBrief()
                mainHandler.post { enterCommandCapture(wakeScreen = true) }
            }
        }
    }

    private fun wakeScreenAndShowUi() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "olyx:wake"
            )
            wl.acquire(4500L)
        }
        runCatching {
            val uiIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("wake_triggered", true)
            }
            startActivity(uiIntent)
        }
    }

    private fun enterCommandCapture(wakeScreen: Boolean) {
        if (isCommandMode) return
        isCommandMode = true
        stopVosk()
        voicePlayer?.stop()
        if (wakeScreen) wakeScreenAndShowUi()

        broadcastState("LISTENING", "Listening…")
        updateNotification("Listening…")

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            isCommandMode = false
            resumeVoskSoon(1200)
            return
        }

        // Clean 100ms handoff so Vosk releases mic before SpeechRecognizer grabs it
        mainHandler.postDelayed({
            stopCommandRecognizer()
            val sr = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = sr
            sr.setRecognitionListener(object : AndroidRecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    broadcastState("THINKING", "Thinking…")
                }

                override fun onError(error: Int) {
                    isCommandMode = false
                    stopCommandRecognizer()
                    broadcastState("IDLE", "Say “Hey Olyx”")
                    resumeVoskSoon(800)
                }

                override fun onResults(results: Bundle?) {
                    val candidates = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                    stopCommandRecognizer()
                    if (candidates.isEmpty()) {
                        isCommandMode = false
                        broadcastState("IDLE", "Say “Hey Olyx”")
                        resumeVoskSoon(600)
                        return
                    }
                    handleVoiceCandidates(candidates)
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN"))
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            runCatching { sr.startListening(intent) }.onFailure {
                isCommandMode = false
                resumeVoskSoon(1000)
            }
        }, 120L)
    }

    private fun handleVoiceCandidates(candidates: List<String>) {
        val primary = candidates.first()
        broadcastChat("user", primary, "")

        // 1. Instant on-device fast-path (< 0.3s, zero Render wait!)
        val local = OlyxLocalRouter.routeAny(candidates)
        if (local != null) {
            broadcastChat("assistant", local.spokenReply, "local")
            OlyxActionExecutor.execute(applicationContext, local.action)
            broadcastState("SPEAKING", "Speaking…")
            voicePlayer?.speak(
                text = local.spokenReply,
                onDone = {
                    isCommandMode = false
                    broadcastState("IDLE", "Say “Hey Olyx”")
                    resumeVoskSoon(400)
                }
            )
            return
        }

        // 2. Conversational AI fallback via Render backend
        broadcastState("THINKING", "Thinking…")
        updateNotification("Thinking…")

        scope.launch {
            val result = OlyxApi.chat(applicationContext, primary)
            result.onSuccess { res ->
                broadcastChat("assistant", res.reply, res.provider)
                if (res.actions.isNotEmpty()) {
                    OlyxActionExecutor.executeAll(applicationContext, res.actions)
                }
                broadcastState("SPEAKING", "Speaking…")
                voicePlayer?.speak(
                    text = res.reply,
                    onDone = {
                        isCommandMode = false
                        broadcastState("IDLE", "Say “Hey Olyx”")
                        resumeVoskSoon(400)
                    }
                )
            }.onFailure { err ->
                broadcastChat("assistant", err.message ?: "Connection error", "error")
                isCommandMode = false
                broadcastState("IDLE", "Say “Hey Olyx”")
                resumeVoskSoon(700)
            }
        }
    }

    private fun stopCommandRecognizer() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun resumeVoskSoon(delayMs: Long = 500L) {
        mainHandler.postDelayed({
            if (!isCommandMode && OlyxPrefs.isWakeEnabled(this) && OlyxPrefs.isLoggedIn(this)) {
                ensureModelAndStartVosk()
            }
        }, delayMs)
    }

    private fun vibrateBrief() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    private fun broadcastState(state: String, label: String) {
        sendBroadcast(
            Intent(BROADCAST_STATE).apply {
                setPackage(packageName)
                putExtra(EXTRA_STATE, state)
                putExtra(EXTRA_LABEL, label)
            }
        )
    }

    private fun broadcastChat(role: String, content: String, provider: String) {
        sendBroadcast(
            Intent(BROADCAST_CHAT).apply {
                setPackage(packageName)
                putExtra(EXTRA_ROLE, role)
                putExtra(EXTRA_CONTENT, content)
                putExtra(EXTRA_PROVIDER, provider)
            }
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Olyx Voice Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Olyx ready in background"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val speakIntent = PendingIntent.getService(
            this, 1, Intent(this, OlyxWakeService::class.java).apply { action = ACTION_MANUAL_LISTEN },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, OlyxWakeService::class.java).apply { action = ACTION_STOP_SPEAKING },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Olyx")
            .setContentText(statusText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_btn_speak_now, "Speak", speakIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopVosk()
        stopCommandRecognizer()
        voicePlayer?.shutdown()
        runCatching { voskModel?.close() }
        voskModel = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "olyx_wake_channel"
        const val NOTIFICATION_ID = 7001

        const val ACTION_START = "com.olyx.assistant.ACTION_START"
        const val ACTION_STOP_SERVICE = "com.olyx.assistant.ACTION_STOP_SERVICE"
        const val ACTION_MANUAL_LISTEN = "com.olyx.assistant.ACTION_MANUAL_LISTEN"
        const val ACTION_STOP_SPEAKING = "com.olyx.assistant.ACTION_STOP_SPEAKING"

        const val BROADCAST_STATE = "com.olyx.assistant.BROADCAST_STATE"
        const val BROADCAST_CHAT = "com.olyx.assistant.BROADCAST_CHAT"
        const val EXTRA_STATE = "state"
        const val EXTRA_LABEL = "label"
        const val EXTRA_ROLE = "role"
        const val EXTRA_CONTENT = "content"
        const val EXTRA_PROVIDER = "provider"

        private const val MODEL_DIR_NAME = "vosk_model"
        private const val VOSK_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"

        fun start(context: Context) {
            val intent = Intent(context, OlyxWakeService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OlyxWakeService::class.java).apply { action = ACTION_STOP_SERVICE }
            context.startService(intent)
        }
    }
}
