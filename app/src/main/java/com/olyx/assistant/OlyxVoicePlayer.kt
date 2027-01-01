package com.olyx.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

class OlyxVoicePlayer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaPlayer: MediaPlayer? = null
    private var fallbackTts: TextToSpeech? = null
    private var ttsReady = false
    private var currentOnDone: (() -> Unit)? = null
    var lastSourceLabel: String = "HD Voice"
        private set

    init {
        fallbackTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                pickBestNaturalVoice(fallbackTts)
                fallbackTts?.setSpeechRate(0.98f)
                fallbackTts?.setPitch(0.96f)
                ttsReady = true
            }
        }
    }

    private fun pickBestNaturalVoice(tts: TextToSpeech?) {
        if (tts == null) return
        val voices = runCatching { tts.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (voices.isEmpty()) {
            tts.language = Locale("en", "IN")
            return
        }
        // Prefer highest-quality Indian English / Hindi natural Google voices
        val scored = voices.mapNotNull { v ->
            val lang = v.locale?.language?.lowercase().orEmpty()
            val country = v.locale?.country?.uppercase().orEmpty()
            if (lang != "en" && lang != "hi") return@mapNotNull null
            var score = v.quality
            if (country == "IN") score += 250
            if (lang == "hi" && country == "IN") score += 40
            if (v.name.contains("network", ignoreCase = true)) score += 180
            if (v.name.contains("neural", ignoreCase = true)) score += 200
            if (v.name.contains("wavenet", ignoreCase = true)) score += 200
            if (v.quality >= Voice.QUALITY_HIGH) score += 120
            v to score
        }.sortedByDescending { it.second }

        val best = scored.firstOrNull()?.first
        if (best != null) {
            runCatching { tts.voice = best }
        } else {
            tts.language = Locale("en", "IN")
        }
    }

    fun speak(
        text: String,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        stop()
        val cleaned = text.trim()
            .replace(Regex("[*#`~_]+"), " ")
            .replace(Regex("\\s+"), " ")
        if (cleaned.isBlank()) {
            onDone?.invoke()
            return
        }
        currentOnDone = onDone

        if (OlyxPrefs.isServerTtsEnabled(context)) {
            scope.launch {
                val mp3Bytes = OlyxApi.fetchTtsAudio(context, cleaned)
                if (mp3Bytes != null && mp3Bytes.isNotEmpty()) {
                    lastSourceLabel = "HD Voice"
                    playMp3Bytes(mp3Bytes, cleaned, onStart, onDone)
                } else {
                    lastSourceLabel = "Local Voice"
                    speakOffline(cleaned, onStart, onDone)
                }
            }
        } else {
            lastSourceLabel = "Local Voice"
            speakOffline(cleaned, onStart, onDone)
        }
    }

    private suspend fun playMp3Bytes(
        bytes: ByteArray,
        fallbackText: String,
        onStart: (() -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        val tempFile = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(context.cacheDir, "olyx_tts_${System.currentTimeMillis()}.mp3")
                f.writeBytes(bytes)
                f
            }.getOrNull()
        }
        if (tempFile == null) {
            speakOffline(fallbackText, onStart, onDone)
            return
        }

        try {
            val mp = MediaPlayer()
            mediaPlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .build()
            )
            mp.setDataSource(tempFile.absolutePath)
            mp.setOnPreparedListener {
                onStart?.invoke()
                it.start()
            }
            mp.setOnCompletionListener {
                cleanupPlayer(tempFile)
                val cb = currentOnDone
                currentOnDone = null
                cb?.invoke()
            }
            mp.setOnErrorListener { _, _, _ ->
                cleanupPlayer(tempFile)
                speakOffline(fallbackText, onStart, onDone)
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            cleanupPlayer(tempFile)
            speakOffline(fallbackText, onStart, onDone)
        }
    }

    private fun speakOffline(
        text: String,
        onStart: (() -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        val tts = fallbackTts
        if (tts == null || !ttsReady || text.isBlank()) {
            onStart?.invoke()
            onDone?.invoke()
            return
        }
        val uid = UUID.randomUUID().toString()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                scope.launch { onStart?.invoke() }
            }

            override fun onDone(utteranceId: String?) {
                scope.launch {
                    val cb = currentOnDone
                    currentOnDone = null
                    cb?.invoke()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                scope.launch {
                    val cb = currentOnDone
                    currentOnDone = null
                    cb?.invoke()
                }
            }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, uid)
    }

    fun stop() {
        currentOnDone = null
        runCatching {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        mediaPlayer = null
        runCatching { fallbackTts?.stop() }
    }

    private fun cleanupPlayer(tempFile: File?) {
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        runCatching { tempFile?.delete() }
    }

    fun shutdown() {
        stop()
        runCatching { fallbackTts?.shutdown() }
        fallbackTts = null
    }
}
