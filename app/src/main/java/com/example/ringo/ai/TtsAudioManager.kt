package com.example.ringo.ai

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.ringo.RingoApp
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/**
 * Generates, caches, verifies, and cleans up Gemini TTS WAV files for:
 * 1. The "Hi, I'm Ringo" greeting clip (per selected voice).
 * 2. Every scheduled call plan script (saved as 24kHz 16-bit mono WAV, verified playable).
 * Enqueues a WorkManager retry job when TTS generation fails (offline/quota) and deletes stale audio
 * when plans are edited or deleted.
 */
class TtsAudioManager(
    private val context: Context,
    private val restClient: GeminiRestClient,
    private val logger: DiagnosticsLogger
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val audioDir: File by lazy { File(context.filesDir, "ringo_tts_audio").apply { mkdirs() } }

    fun greetingFileForVoice(voiceName: String): File =
        File(audioDir, "greeting_${voiceName.lowercase().replace(Regex("[^a-z0-9]"), "_")}.wav")

    fun planAudioFile(planId: Long): File =
        File(audioDir, "plan_${planId}.wav")

    fun deletePlanAudio(planId: Long) {
        runCatching {
            val f = planAudioFile(planId)
            if (f.exists()) f.delete()
        }
    }

    /**
     * Generates and caches the "Hi, I'm Ringo" greeting audio clip for the chosen voice.
     */
    suspend fun ensureGreetingClip(voiceName: String): File? = withContext(Dispatchers.IO) {
        val target = greetingFileForVoice(voiceName)
        if (verifyWavReadable(target)) return@withContext target
        val res = generateAndSaveWav(
            text = "Hi, I'm Ringo!",
            voiceName = voiceName,
            targetFile = target
        )
        if (res.isSuccess) target else null
    }

    /**
     * Immediately generates script audio for a call plan via Gemini TTS, verifies the WAV header & bytes,
     * and returns the saved file path (or null if generation failed, queuing WorkManager retry).
     */
    suspend fun generatePlanAudioOrQueueRetry(
        planId: Long,
        scriptText: String,
        voiceName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        val target = planAudioFile(planId)
        val cleanText = scriptText.trim().take(1800)
        if (cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Empty script"))
        }
        val res = generateAndSaveWav(cleanText, voiceName, target)
        if (res.isFailure) {
            logger.warn("TtsAudio", "TTS failed for plan #$planId (${res.exceptionOrNull()?.message}); queuing WorkManager retry")
            enqueueRetryWorker(planId)
        } else {
            logger.info("TtsAudio", "Generated & verified WAV (${target.length()} bytes) for plan #$planId")
        }
        res
    }

    suspend fun generateAndSaveWav(
        text: String,
        voiceName: String,
        targetFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        val keyResult = restClient.selectActiveKeyForLiveCall()
        if (keyResult.isFailure) {
            return@withContext Result.failure(keyResult.exceptionOrNull() ?: IllegalStateException("No API key"))
        }
        val (keyEntity, rawKey) = keyResult.getOrThrow()
        val ttsModel = pickBestTtsModel()

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", text) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseModalities", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("AUDIO")) })
                put("speechConfig", buildJsonObject {
                    put("voiceConfig", buildJsonObject {
                        put("prebuiltVoiceConfig", buildJsonObject {
                            put("voiceName", voiceName)
                        })
                    })
                })
            })
        }.toString()

        val url = "${restClient.apiBaseUrl}/models/$ttsModel:generateContent?key=$rawKey"
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        runCatching {
            restClient.httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 429 || resp.code == 401 || resp.code == 403) {
                        restClient.reportLiveKeyFailure(keyEntity, resp.code, "TTS HTTP ${resp.code}")
                    }
                    error("TTS HTTP ${resp.code}: ${body.take(180)}")
                }
                val root = json.parseToJsonElement(body).jsonObject
                val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject?.get("parts")?.jsonArray
                    ?: error("No audio parts in TTS response")

                val pcmStream = ByteArrayOutputStream()
                var sampleRate = 24_000
                for (p in parts) {
                    val inline = p.jsonObject["inlineData"]?.jsonObject ?: continue
                    val mime = inline["mimeType"]?.jsonPrimitive?.content.orEmpty()
                    val b64 = inline["data"]?.jsonPrimitive?.content.orEmpty()
                    if (mime.lowercase().startsWith("audio/") && b64.isNotBlank()) {
                        Regex("rate=(\\d+)").find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                            sampleRate = it
                        }
                        pcmStream.write(Base64.decode(b64, Base64.DEFAULT))
                    }
                }
                val pcmBytes = pcmStream.toByteArray()
                require(pcmBytes.size > 64) { "Decoded PCM audio was empty" }

                val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
                tempFile.writeBytes(wrapPcm16MonoAsWav(pcmBytes, sampleRate))
                check(verifyWavReadable(tempFile)) { "WAV verification failed" }
                if (targetFile.exists()) targetFile.delete()
                tempFile.renameTo(targetFile)
                targetFile
            }
        }
    }

    private fun pickBestTtsModel(): String {
        val dynamicTts = restClient.plannerModels.value
            .firstOrNull { it.shortId.contains("tts", ignoreCase = true) }
            ?.shortId
        return dynamicTts ?: "gemini-2.5-flash-preview-tts"
    }

    fun verifyWavReadable(file: File): Boolean {
        if (!file.exists() || file.length() <= 44L) return false
        return runCatching {
            file.inputStream().use { ins ->
                val header = ByteArray(12)
                if (ins.read(header) != 12) return false
                String(header, 0, 4) == "RIFF" && String(header, 8, 4) == "WAVE"
            }
        }.getOrDefault(false)
    }

    private fun wrapPcm16MonoAsWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(1.toShort()) // NumChannels = 1 (Mono)
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort()) // BlockAlign = 2
            putShort(16.toShort()) // BitsPerSample = 16
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    fun enqueueRetryWorker(planId: Long) {
        runCatching {
            val req = OneTimeWorkRequestBuilder<TtsRetryWorker>()
                .setInputData(workDataOf("plan_id" to planId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "ringo_tts_retry_$planId",
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}

class TtsRetryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? RingoApp ?: return Result.failure()
        val planId = inputData.getLong("plan_id", -1L)
        if (planId <= 0L) return Result.failure()
        val plan = app.container.repo.db.callPlanDao().getById(planId) ?: return Result.success()
        val prefs = app.container.repo.prefs.current()
        val res = app.container.ttsAudioManager.generatePlanAudioOrQueueRetry(plan.id, plan.fallbackScript, prefs.aiVoice)
        return if (res.isSuccess) {
            val wavFile = res.getOrThrow()
            app.container.repo.db.callPlanDao().update(
                plan.copy(cachedAudioPath = wavFile.absolutePath, audioStatus = "READY")
            )
            Result.success()
        } else {
            Result.retry()
        }
    }
}
