package com.example.ringo.ai

import com.example.ringo.core.diagnostics.DiagnosticsLogger
import com.example.ringo.data.db.ApiKeyEntity
import com.example.ringo.data.repo.RingoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
data class GeminiModelInfo(
    val name: String,
    val shortId: String,
    val displayName: String,
    val description: String = "",
    val supportedGenerationMethods: List<String> = emptyList(),
    val inputTokenLimit: Int = 0,
    val outputTokenLimit: Int = 0
) {
    val supportsBidiLive: Boolean get() = supportedGenerationMethods.contains("bidiGenerateContent")
    val supportsGenerateContent: Boolean get() = supportedGenerationMethods.contains("generateContent")
}

data class KeyTestResult(
    val valid: Boolean,
    val httpCode: Int,
    val message: String
)

data class FailoverNotice(
    val fromLabel: String,
    val toLabel: String,
    val reason: String,
    val timestampEpochMs: Long = System.currentTimeMillis()
)

class GeminiRestClient(
    private val repo: RingoRepository,
    private val logger: DiagnosticsLogger,
    private val onFailoverNotify: (FailoverNotice) -> Unit = {},
    private val baseUrl: String = DEFAULT_BASE_URL
) {
    val apiBaseUrl: String get() = baseUrl

    companion object {
        private const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val COOLDOWN_MS = 5 * 60 * 1000L // 5 min cooldown before retrying primary
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // Never attach HttpLoggingInterceptor with BODY/BASIC here so URL ?key= is never leaked
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val _liveModels = MutableStateFlow<List<GeminiModelInfo>>(emptyList())
    val liveModels: StateFlow<List<GeminiModelInfo>> = _liveModels.asStateFlow()

    private val _plannerModels = MutableStateFlow<List<GeminiModelInfo>>(emptyList())
    val plannerModels: StateFlow<List<GeminiModelInfo>> = _plannerModels.asStateFlow()

    private val _savedLiveModelMissingWarning = MutableStateFlow<String?>(null)
    val savedLiveModelMissingWarning: StateFlow<String?> = _savedLiveModelMissingWarning.asStateFlow()

    private val _lastFailoverNotice = MutableStateFlow<FailoverNotice?>(null)
    val lastFailoverNotice: StateFlow<FailoverNotice?> = _lastFailoverNotice.asStateFlow()

    suspend fun testApiKey(rawKey: String): KeyTestResult = withContext(Dispatchers.IO) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isBlank()) return@withContext KeyTestResult(false, 0, "Empty key")
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/models?pageSize=1&key=$cleanKey")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val code = resp.code
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    KeyTestResult(true, code, "HTTP 200 OK")
                } else {
                    val errMsg = extractApiError(body, code)
                    KeyTestResult(false, code, errMsg)
                }
            }
        }.getOrElse { ex ->
            KeyTestResult(false, -1, ex.message ?: "Network error")
        }
    }

    suspend fun testSavedKey(entity: ApiKeyEntity): KeyTestResult {
        val raw = runCatching { repo.decryptKey(entity) }.getOrElse {
            return KeyTestResult(false, -1, "Decryption failed")
        }
        val result = testApiKey(raw)
        val now = System.currentTimeMillis()
        val newStatus = when {
            result.valid -> "READY"
            result.httpCode == 429 -> "COOLDOWN"
            result.httpCode == 401 || result.httpCode == 403 -> "INVALID"
            else -> entity.status
        }
        val cooldownUntil = if (result.httpCode == 429) now + COOLDOWN_MS else 0L
        repo.db.apiKeyDao().update(
            entity.copy(
                status = newStatus,
                cooldownUntilEpochMs = cooldownUntil,
                lastTestedAtEpochMs = now,
                lastError = if (result.valid) "" else result.message
            )
        )
        return result
    }

    suspend fun fetchModelsWithFailover(): Result<List<GeminiModelInfo>> = withContext(Dispatchers.IO) {
        executeWithKeyFailover { rawKey ->
            val all = mutableListOf<GeminiModelInfo>()
            var pageToken: String? = null
            var pages = 0
            do {
                val urlBuilder = StringBuilder("$baseUrl/models?pageSize=100&key=$rawKey")
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.append("&pageToken=").append(pageToken)
                }
                val req = Request.Builder().url(urlBuilder.toString()).get().build()
                val pageResult = httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw ApiHttpException(resp.code, extractApiError(body, resp.code))
                    }
                    parseModelsPage(body)
                }
                all.addAll(pageResult.first)
                pageToken = pageResult.second
                pages++
            } while (!pageToken.isNullOrBlank() && pages < 20)

            val live = all.filter { it.supportsBidiLive }
            val planner = all.filter { it.supportsGenerateContent }
            _liveModels.value = live
            _plannerModels.value = planner

            val savedLive = repo.prefs.current().selectedLiveModel.removePrefix("models/")
            if (live.isNotEmpty() && live.none { it.shortId == savedLive }) {
                _savedLiveModelMissingWarning.value = savedLive
            } else {
                _savedLiveModelMissingWarning.value = null
            }

            logger.info("ModelsApi", "Fetched ${all.size} models (${live.size} live, ${planner.size} planner)")
            all
        }
    }

    suspend fun generateText(
        prompt: String,
        systemInstruction: String = "",
        expectJson: Boolean = false,
        modelOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val model = (modelOverride ?: repo.prefs.current().selectedPlannerModel).removePrefix("models/")
        executeWithKeyFailover { rawKey ->
            val payload = buildJsonObject {
                if (systemInstruction.isNotBlank()) {
                    put("systemInstruction", buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", systemInstruction) })
                        })
                    })
                }
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", prompt) })
                        })
                    })
                })
                if (expectJson) {
                    put("generationConfig", buildJsonObject {
                        put("responseMimeType", "application/json")
                    })
                }
            }.toString()

            val req = Request.Builder()
                .url("$baseUrl/models/$model:generateContent?key=$rawKey")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw ApiHttpException(resp.code, extractApiError(body, resp.code))
                }
                val root = json.parseToJsonElement(body).jsonObject
                val candidates = root["candidates"]?.jsonArray
                    ?: error("No candidates in Gemini response")
                val parts = candidates.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray
                parts?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
                    ?.joinToString("\n")
                    ?.ifBlank { error("Empty response text") }
                    ?: error("Missing response text")
            }
        }
    }

    suspend fun selectActiveKeyForLiveCall(): Result<Pair<ApiKeyEntity, String>> = withContext(Dispatchers.IO) {
        val candidates = getOrderedUsableKeys()
        if (candidates.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No enabled Gemini API keys available."))
        }
        val chosen = candidates.first()
        val raw = runCatching { repo.decryptKey(chosen) }.getOrElse {
            return@withContext Result.failure(it)
        }
        Result.success(chosen to raw)
    }

    suspend fun reportLiveKeyFailure(entity: ApiKeyEntity, code: Int, reason: String): ApiKeyEntity? {
        val now = System.currentTimeMillis()
        val updated = when (code) {
            429 -> entity.copy(status = "COOLDOWN", cooldownUntilEpochMs = now + COOLDOWN_MS, lastError = reason)
            401, 403 -> entity.copy(status = "INVALID", cooldownUntilEpochMs = 0L, lastError = reason)
            else -> entity.copy(lastError = reason)
        }
        repo.db.apiKeyDao().update(updated)
        val next = getOrderedUsableKeys().firstOrNull { it.id != entity.id }
        if (next != null) {
            val notice = FailoverNotice(entity.label, next.label, "HTTP $code: $reason")
            _lastFailoverNotice.value = notice
            onFailoverNotify(notice)
            logger.warn("Failover", "Switched ${entity.label} -> ${next.label} ($reason)")
        }
        return next
    }

    private suspend fun getOrderedUsableKeys(): List<ApiKeyEntity> {
        val now = System.currentTimeMillis()
        val all = repo.db.apiKeyDao().getAll().sortedBy { it.priorityOrder }
        // Automatically recover keys whose cooldown expired so Primary takes over again!
        all.forEach { key ->
            if (key.status == "COOLDOWN" && key.cooldownUntilEpochMs <= now) {
                repo.db.apiKeyDao().update(key.copy(status = "READY", cooldownUntilEpochMs = 0L, lastError = ""))
            }
        }
        return repo.db.apiKeyDao().getAll()
            .sortedBy { it.priorityOrder }
            .filter { it.enabled && it.status != "INVALID" && (it.status != "COOLDOWN" || it.cooldownUntilEpochMs <= now) }
    }

    private suspend fun <T> executeWithKeyFailover(block: suspend (String) -> T): Result<T> {
        val usable = getOrderedUsableKeys()
        if (usable.isEmpty()) {
            return Result.failure(IllegalStateException("No valid enabled Gemini API key configured."))
        }
        var lastError: Throwable? = null
        for (idx in usable.indices) {
            val keyEntity = usable[idx]
            val rawKey = runCatching { repo.decryptKey(keyEntity) }.getOrNull() ?: continue
            try {
                val res = block(rawKey)
                if (keyEntity.status != "READY" || keyEntity.lastError.isNotEmpty()) {
                    repo.db.apiKeyDao().update(keyEntity.copy(status = "READY", cooldownUntilEpochMs = 0L, lastError = ""))
                }
                return Result.success(res)
            } catch (ex: ApiHttpException) {
                lastError = ex
                if (ex.code == 429 || ex.code == 401 || ex.code == 403) {
                    val now = System.currentTimeMillis()
                    val newStatus = if (ex.code == 429) "COOLDOWN" else "INVALID"
                    val cooldown = if (ex.code == 429) now + COOLDOWN_MS else 0L
                    repo.db.apiKeyDao().update(
                        keyEntity.copy(status = newStatus, cooldownUntilEpochMs = cooldown, lastError = ex.message)
                    )
                    val nextEntity = usable.getOrNull(idx + 1)
                    if (nextEntity != null) {
                        val notice = FailoverNotice(keyEntity.label, nextEntity.label, "HTTP ${ex.code}: ${ex.message}")
                        _lastFailoverNotice.value = notice
                        onFailoverNotify(notice)
                        logger.warn("Failover", "Key ${keyEntity.label} failed (${ex.code}); failing over to ${nextEntity.label}")
                        continue
                    }
                }
                logger.error("GeminiApi", "Request error HTTP ${ex.code}: ${ex.message}")
                return Result.failure(ex)
            } catch (t: Throwable) {
                lastError = t
                logger.error("GeminiApi", "Network/parse error: ${t.message}")
                return Result.failure(t)
            }
        }
        return Result.failure(lastError ?: IllegalStateException("All API keys failed"))
    }

    private fun parseModelsPage(body: String): Pair<List<GeminiModelInfo>, String?> {
        val root = json.parseToJsonElement(body).jsonObject
        val arr = root["models"] as? JsonArray ?: JsonArray(emptyList())
        val items = arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val shortId = name.removePrefix("models/")
            val displayName = obj["displayName"]?.jsonPrimitive?.content ?: shortId
            val desc = obj["description"]?.jsonPrimitive?.content.orEmpty()
            val methods = (obj["supportedGenerationMethods"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.content } ?: emptyList()
            val inLim = obj["inputTokenLimit"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            val outLim = obj["outputTokenLimit"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
            GeminiModelInfo(name, shortId, displayName, desc, methods, inLim, outLim)
        }
        val nextToken = root["nextPageToken"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        return items to nextToken
    }

    private fun extractApiError(body: String, code: Int): String = runCatching {
        val obj = json.parseToJsonElement(body).jsonObject
        obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: "HTTP $code"
    }.getOrDefault("HTTP $code")

    class ApiHttpException(val code: Int, override val message: String) : RuntimeException(message)
}
