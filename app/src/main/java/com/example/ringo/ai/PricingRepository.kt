package com.example.ringo.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
data class ModelPricingEntry(
    val tier: String = "Unknown",
    val badge: String = "Unknown"
)

@Serializable
data class ModelPricingDocument(
    val lastUpdated: String = "",
    val pricingPageUrl: String = "https://ai.google.dev/gemini-api/docs/pricing",
    val models: Map<String, ModelPricingEntry> = emptyMap()
)

data class ResolvedPricing(
    val badge: String,
    val tier: String,
    val lastUpdated: String,
    val pricingPageUrl: String
)

class PricingRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun loadBundledJson(): String =
        context.assets.open("model_pricing.json").bufferedReader().use { it.readText() }

    fun parseDocument(rawJson: String): Result<ModelPricingDocument> = runCatching {
        json.decodeFromString<ModelPricingDocument>(rawJson)
    }

    suspend fun fetchRemotePricingJson(url: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(url.startsWith("https://")) { "Remote pricing URL must use HTTPS" }
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                // Validate parseable JSON before accepting
                json.decodeFromString<ModelPricingDocument>(body)
                body
            }
        }
    }

    fun resolvePricing(modelName: String, customJson: String): ResolvedPricing {
        val doc = (if (customJson.isNotBlank()) parseDocument(customJson).getOrNull() else null)
            ?: parseDocument(loadBundledJson()).getOrNull()
            ?: ModelPricingDocument()

        val shortId = modelName.removePrefix("models/")
        val match = doc.models[shortId]
            ?: doc.models.entries.firstOrNull { shortId.startsWith(it.key) }?.value

        return ResolvedPricing(
            badge = match?.badge ?: "Unknown",
            tier = match?.tier ?: "Unknown",
            lastUpdated = doc.lastUpdated.ifBlank { "Unknown" },
            pricingPageUrl = doc.pricingPageUrl.ifBlank { "https://ai.google.dev/gemini-api/docs/pricing" }
        )
    }
}
