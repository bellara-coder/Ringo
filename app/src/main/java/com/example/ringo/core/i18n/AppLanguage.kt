package com.example.ringo.core.i18n

import androidx.compose.runtime.staticCompositionLocalOf

enum class AppLanguage(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val aiSpeechLocale: String,
    val isRtl: Boolean = false
) {
    ENGLISH("en", "English", "English", "en-US"),
    MALAYALAM("ml", "മലയാളം", "Malayalam", "ml-IN"),
    HINDI("hi", "हिन्दी", "Hindi", "hi-IN"),
    TAMIL("ta", "தமிழ்", "Tamil", "ta-IN"),
    KANNADA("kn", "ಕನ್ನಡ", "Kannada", "kn-IN"),
    TELUGU("te", "తెలుగు", "Telugu", "te-IN"),
    ARABIC("ar", "العربية", "Arabic", "ar-SA", isRtl = true),
    SPANISH("es", "Español", "Spanish", "es-ES"),
    FRENCH("fr", "Français", "French", "fr-FR"),
    GERMAN("de", "Deutsch", "German", "de-DE");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

val LocalAppStrings = staticCompositionLocalOf { AppStrings.English }
