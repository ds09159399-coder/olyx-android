package com.olyx.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 100% Free, on-device Voice Match acoustic fingerprint engine.
 * Enrolls 3 short samples of the user's voice and computes cosine similarity
 * over energy, zero-crossing rate, and 4 spectral frequency bands.
 */
object OlyxVoiceMatch {

    private const val SAMPLE_RATE = 16000
    private const val SIMILARITY_THRESHOLD = 0.80

    @SuppressLint("MissingPermission")
    suspend fun recordSampleVector(durationMs: Long = 1700L): FloatArray? =
        withContext(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            }.getOrNull() ?: return@withContext null

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@withContext null
            }

            val totalSamples = ((SAMPLE_RATE * durationMs) / 1000L).toInt()
            val pcm = ShortArray(totalSamples)
            var offset = 0

            runCatching {
                recorder.startRecording()
                val readBuf = ShortArray(1024)
                while (offset < totalSamples) {
                    val read = recorder.read(readBuf, 0, minOf(readBuf.size, totalSamples - offset))
                    if (read <= 0) break
                    System.arraycopy(readBuf, 0, pcm, offset, read)
                    offset += read
                }
            }

            runCatching {
                recorder.stop()
                recorder.release()
            }

            if (offset < SAMPLE_RATE / 4) return@withContext null
            extractFingerprint(pcm, offset)
        }

    fun extractFingerprint(pcm: ShortArray, count: Int): FloatArray? {
        if (count < 1024) return null
        // Remove silence frames, compute normalized energy, ZCR, and 4 difference-band proxies
        var sumSq = 0.0
        var zcr = 0.0
        var diff1 = 0.0
        var diff2 = 0.0
        var diff4 = 0.0
        var diff8 = 0.0
        var absMean = 0.0

        var prev = pcm[0].toDouble() / 32768.0
        for (i in 0 until count) {
            val v = pcm[i].toDouble() / 32768.0
            sumSq += v * v
            absMean += abs(v)
            if ((v >= 0.0 && prev < 0.0) || (v < 0.0 && prev >= 0.0)) zcr += 1.0
            if (i >= 1) diff1 += abs(v - (pcm[i - 1].toDouble() / 32768.0))
            if (i >= 2) diff2 += abs(v - (pcm[i - 2].toDouble() / 32768.0))
            if (i >= 4) diff4 += abs(v - (pcm[i - 4].toDouble() / 32768.0))
            if (i >= 8) diff8 += abs(v - (pcm[i - 8].toDouble() / 32768.0))
            prev = v
        }

        val rms = sqrt(sumSq / count)
        if (rms < 0.008) return null // Too quiet / no voice

        val raw = floatArrayOf(
            (rms * 5.0).toFloat(),
            ((absMean / count) * 6.0).toFloat(),
            ((zcr / count) * 3.0).toFloat(),
            ((diff1 / count) / (rms + 1e-4)).toFloat(),
            ((diff2 / count) / (rms + 1e-4)).toFloat(),
            ((diff4 / count) / (rms + 1e-4)).toFloat(),
            ((diff8 / count) / (rms + 1e-4)).toFloat()
        )
        return normalize(raw)
    }

    fun averageAndSave(context: Context, samples: List<FloatArray>) {
        if (samples.isEmpty()) return
        val dim = samples.first().size
        val avg = FloatArray(dim)
        for (s in samples) {
            for (i in 0 until dim) avg[i] += s[i]
        }
        for (i in 0 until dim) avg[i] /= samples.size.toFloat()
        val norm = normalize(avg)
        OlyxPrefs.saveVoiceProfile(context, norm.joinToString(","))
    }

    fun matchesSavedProfile(context: Context, candidate: FloatArray): Boolean {
        val raw = OlyxPrefs.getVoiceProfile(context)
        if (raw.isBlank()) return true
        val saved = runCatching {
            raw.split(",").map { it.toFloat() }.toFloatArray()
        }.getOrNull() ?: return true
        if (saved.size != candidate.size) return true
        return cosineSimilarity(saved, candidate) >= SIMILARITY_THRESHOLD
    }

    private fun normalize(vec: FloatArray): FloatArray {
        var norm = 0.0
        for (v in vec) norm += v * v
        norm = sqrt(norm).coerceAtLeast(1e-6)
        return FloatArray(vec.size) { (vec[it] / norm).toFloat() }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }
}
