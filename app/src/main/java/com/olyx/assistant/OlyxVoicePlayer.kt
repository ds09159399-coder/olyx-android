package com.olyx.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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

    init {
        fallbackTts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                fallbackTts?.language = Locale("en", "IN")
                fallbackTts?.setSpeechRate(1.0f)
                fallbackTts?.setPitch(0.98f)
                ttsReady = true
            }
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
                    playMp3Bytes(mp3Bytes, onStart, onDone)
                } else {
                    speakOffline(cleaned, onStart, onDone)
                }
            }
        } else {
            speakOffline(cleaned, onStart, onDone)
        }
    }

    private suspend fun playMp3Bytes(
        bytes: ByteArray,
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
            speakOffline("Response ready.", onStart, onDone)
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
                speakOffline(" ", onStart, onDone)
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            cleanupPlayer(tempFile)
            val cb = currentOnDone
            currentOnDone = null
            cb?.invoke()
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
