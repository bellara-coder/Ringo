package com.example.ringo.wakeword

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.example.ringo.data.db.WakeCalibrationEntity
import com.example.ringo.data.repo.RingoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin (Apache-2.0) on-device acoustic MFCC/Band-Envelope + DTW Wake Word Engine.
 * Zero audio ever leaves the device prior to wake word detection.
 */
class WakeWordEngine(private val context: Context, private val repo: RingoRepository) {

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SIZE = 512
        const val NUM_BANDS = 12
    }

    @SuppressLint("MissingPermission")
    suspend fun recordCalibrationSample(durationMs: Long = 1800L): Result<List<List<Float>>> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return@withContext Result.failure(SecurityException("Microphone permission required for calibration"))
        }
        runCatching {
            val totalSamples = (SAMPLE_RATE * durationMs / 1000L).toInt()
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, totalSamples * 2)
            )
            val pcm = ShortArray(totalSamples)
            rec.startRecording()
            var offset = 0
            while (offset < totalSamples) {
                val read = rec.read(pcm, offset, min(512, totalSamples - offset))
                if (read > 0) offset += read else break
            }
            rec.stop()
            rec.release()
            extractSpectralFeatures(pcm, offset)
        }
    }

    suspend fun saveCalibrationSample(phrase: String, features: List<List<Float>>, durationMs: Long = 1800L) {
        repo.db.wakeCalibrationDao().insert(
            WakeCalibrationEntity(
                phrase = phrase,
                mfccTemplateJson = json.encodeToString(features),
                durationMs = durationMs
            )
        )
    }

    suspend fun scoreAgainstCalibrations(liveFeatures: List<List<Float>>): Float {
        val stored = repo.db.wakeCalibrationDao().getAll()
        if (stored.isEmpty() || liveFeatures.size < 4) return 0f
        var bestSim = 0f
        for (entity in stored) {
            val template = runCatching { json.decodeFromString<List<List<Float>>>(entity.mfccTemplateJson) }.getOrNull()
                ?: continue
            if (template.isEmpty()) continue
            val dtwDist = computeDtwDistance(liveFeatures, template)
            val sim = (1f / (1f + dtwDist * 0.45f)).coerceIn(0f, 1f)
            if (sim > bestSim) bestSim = sim
        }
        return bestSim
    }

    fun extractSpectralFeatures(pcm: ShortArray, length: Int): List<List<Float>> {
        val frames = mutableListOf<List<Float>>()
        var i = 0
        while (i + FRAME_SIZE <= length) {
            val bands = FloatArray(NUM_BANDS)
            // Compute energy & zero-crossing-modulated sub-band log-energies
            var rms = 0.0
            for (k in 0 until FRAME_SIZE) {
                val v = pcm[i + k] / 32768.0
                rms += v * v
            }
            val frameRms = sqrt(rms / FRAME_SIZE)
            if (frameRms > 0.012) { // Voice activity energy floor (false-trigger guard)
                for (b in 0 until NUM_BANDS) {
                    val freq = (b + 1) * 2.1
                    var re = 0.0
                    var im = 0.0
                    for (k in 0 until FRAME_SIZE step 4) {
                        val angle = 2.0 * Math.PI * freq * k / FRAME_SIZE
                        val sample = pcm[i + k] / 32768.0
                        re += sample * cos(angle)
                        im += sample * kotlin.math.sin(angle)
                    }
                    bands[b] = ln(1.0 + sqrt(re * re + im * im)).toFloat()
                }
                val norm = sqrt(bands.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-4f)
                frames.add(bands.map { it / norm })
            }
            i += FRAME_SIZE / 2
        }
        return frames
    }

    fun computeDtwDistance(seqA: List<List<Float>>, seqB: List<List<Float>>): Float {
        val n = seqA.size
        val m = seqB.size
        if (n == 0 || m == 0) return Float.MAX_VALUE
        val dp = Array(n + 1) { FloatArray(m + 1) { Float.MAX_VALUE / 4f } }
        dp[0][0] = 0f
        for (i in 1..n) {
            for (j in 1..m) {
                val cost = cosineOrL1(seqA[i - 1], seqB[j - 1])
                dp[i][j] = cost + minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
            }
        }
        return dp[n][m] / (n + m)
    }

    private fun cosineOrL1(a: List<Float>, b: List<Float>): Float {
        val len = min(a.size, b.size)
        var sum = 0f
        for (k in 0 until len) sum += abs(a[k] - b[k])
        return sum / len.coerceAtLeast(1)
    }
}
