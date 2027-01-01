package com.example.ringo.wakeword

import kotlin.math.min

data class WakeMatchResult(
    val matched: Boolean,
    val score: Float,
    val matchedVariant: String
)

/**
 * Tolerant phonetic + fuzzy wake-word matcher.
 * Accepts accents and common mispronunciations such as:
 * "hey ringo", "hey ringu", "hey lingo", "ey ringo", "hi ringo", "ഹേ റിംഗോ".
 */
object WakePhraseMatcher {

    private val defaultPhoneticVariants = listOf(
        "hey ringo", "hey ringu", "hey lingo", "ey ringo", "hi ringo",
        "he ringo", "hey ring", "a ringo", "hay ringo", "ഹേ റിംഗോ", "ഏയ് റിംഗോ", "ഹായ് റിംഗോ"
    )

    fun scoreMatch(transcript: String, configuredPhrase: String, sensitivity: Float): WakeMatchResult {
        val cleanInput = normalizeText(transcript)
        if (cleanInput.isBlank()) return WakeMatchResult(false, 0f, "")

        val base = normalizeText(configuredPhrase)
        val candidates = buildSet {
            add(base)
            if (base == "hey ringo") addAll(defaultPhoneticVariants.map(::normalizeText))
            add(phoneticSkeleton(base))
        }

        val inputWords = cleanInput.split(" ").filter { it.isNotBlank() }
        val phraseWords = base.split(" ").filter { it.isNotBlank() }
        val windowSize = phraseWords.size.coerceAtLeast(1)

        var bestScore = 0f
        var bestVariant = ""

        val slices = mutableListOf(cleanInput)
        if (inputWords.size >= windowSize) {
            for (i in 0..(inputWords.size - windowSize)) {
                slices.add(inputWords.subList(i, i + windowSize).joinToString(" "))
            }
        }

        for (slice in slices) {
            val sliceSkel = phoneticSkeleton(slice)
            for (candidate in candidates) {
                val rawSim = similarity(slice, candidate)
                val skelSim = similarity(sliceSkel, phoneticSkeleton(candidate))
                val combined = maxOf(rawSim, skelSim * 0.96f)
                if (combined > bestScore) {
                    bestScore = combined
                    bestVariant = slice
                }
            }
        }

        // Higher sensitivity lowers the required threshold (range ~0.58 to 0.84)
        val threshold = (0.86f - sensitivity.coerceIn(0f, 1f) * 0.28f)
        return WakeMatchResult(
            matched = bestScore >= threshold,
            score = bestScore,
            matchedVariant = bestVariant
        )
    }

    fun normalizeText(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun phoneticSkeleton(text: String): String {
        return text.lowercase()
            .replace("hey", "ey")
            .replace("hai", "ey")
            .replace("hi", "ey")
            .replace("ey", "e")
            .replace('l', 'r')
            .replace('u', 'o')
            .replace("ph", "f")
            .replace("ringo", "rngo")
            .replace("ringu", "rngo")
            .replace("lingo", "rngo")
            .replace(Regex("\\s+"), "")
    }

    fun similarity(a: String, b: String): Float {
        if (a.isEmpty() && b.isEmpty()) return 1f
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 0f
        val dist = levenshtein(a, b)
        return (1f - dist.toFloat() / maxLen.toFloat()).coerceIn(0f, 1f)
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = min(min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost)
            }
        }
        return dp[a.length][b.length]
    }
}
