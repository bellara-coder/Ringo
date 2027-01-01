package com.example.ringo.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ringo.core.i18n.AppLanguage
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ringoDataStore: DataStore<Preferences> by preferencesDataStore(name = "ringo_prefs")

data class UserPrefs(
    val onboardingCompleted: Boolean = false,
    val uiLanguage: AppLanguage = AppLanguage.ENGLISH,
    val aiLanguage: String = "Malayalam + English (Manglish)",
    val aiVoice: String = "Aoede",
    val aiPersonality: String = "Warm, concise, proactive companion",
    val customInstructions: String = "",
    val selectedLiveModel: String = "gemini-3.8-live",
    val selectedPlannerModel: String = "gemini-2.5-flash",
    val themePreference: ThemePreference = ThemePreference.DARK,
    val retryIntervalMinutes: Int = 10,
    val retryMaxAttempts: Int = 2,
    val snoozeMinutes: Int = 10,
    val ringtoneUri: String = "",
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val dailyBriefingEnabled: Boolean = false,
    val dailyBriefingHour: Int = 8,
    val dailyBriefingMinute: Int = 0,
    val wakeWordEnabled: Boolean = false,
    val wakePhrase: String = "Hey Ringo",
    val wakeReply: String = "Yes, I am listening!",
    val wakeSensitivity: Float = 0.65f,
    val wakeCooldownSec: Int = 4,
    val wakePowerSaverMode: Boolean = false,
    val memoryPaused: Boolean = false,
    val sourceCalendar: Boolean = false,
    val sourceContacts: Boolean = false,
    val sourceLocation: Boolean = false,
    val sourceInstalledApps: Boolean = false,
    val sourceDeviceStatus: Boolean = true,
    val customPricingJson: String = "",
    val remotePricingUrl: String = "",
    val liveCaptionsDefault: Boolean = true,
    val modelCompatJson: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING = booleanPreferencesKey("onboarding_completed")
        val UI_LANG = stringPreferencesKey("ui_language")
        val AI_LANG = stringPreferencesKey("ai_language")
        val AI_VOICE = stringPreferencesKey("ai_voice")
        val AI_PERSONALITY = stringPreferencesKey("ai_personality")
        val CUSTOM_INSTRUCTIONS = stringPreferencesKey("custom_instructions")
        val LIVE_MODEL = stringPreferencesKey("live_model")
        val PLANNER_MODEL = stringPreferencesKey("planner_model")
        val THEME = stringPreferencesKey("theme_pref")
        val RETRY_INTERVAL = intPreferencesKey("retry_interval")
        val RETRY_MAX = intPreferencesKey("retry_max")
        val SNOOZE_MIN = intPreferencesKey("snooze_minutes")
        val RINGTONE_URI = stringPreferencesKey("ringtone_uri")
        val QUIET_ENABLED = booleanPreferencesKey("quiet_enabled")
        val QUIET_START = intPreferencesKey("quiet_start")
        val QUIET_END = intPreferencesKey("quiet_end")
        val BRIEFING_ENABLED = booleanPreferencesKey("briefing_enabled")
        val BRIEFING_HOUR = intPreferencesKey("briefing_hour")
        val BRIEFING_MINUTE = intPreferencesKey("briefing_minute")
        val WAKE_ENABLED = booleanPreferencesKey("wake_enabled")
        val WAKE_PHRASE = stringPreferencesKey("wake_phrase")
        val WAKE_REPLY = stringPreferencesKey("wake_reply")
        val WAKE_SENSITIVITY = floatPreferencesKey("wake_sensitivity")
        val WAKE_COOLDOWN = intPreferencesKey("wake_cooldown")
        val WAKE_POWER_SAVER = booleanPreferencesKey("wake_power_saver")
        val MEMORY_PAUSED = booleanPreferencesKey("memory_paused")
        val SRC_CALENDAR = booleanPreferencesKey("src_calendar")
        val SRC_CONTACTS = booleanPreferencesKey("src_contacts")
        val SRC_LOCATION = booleanPreferencesKey("src_location")
        val SRC_APPS = booleanPreferencesKey("src_apps")
        val SRC_DEVICE = booleanPreferencesKey("src_device")
        val PRICING_JSON = stringPreferencesKey("pricing_json")
        val PRICING_URL = stringPreferencesKey("pricing_url")
        val CAPTIONS = booleanPreferencesKey("captions_default")
        val MODEL_COMPAT = stringPreferencesKey("model_compat_json")
    }

    private fun readPrefs(p: Preferences): UserPrefs = UserPrefs(
        onboardingCompleted = p[Keys.ONBOARDING] ?: false,
        uiLanguage = AppLanguage.fromCode(p[Keys.UI_LANG]),
        aiLanguage = p[Keys.AI_LANG] ?: "Malayalam + English (Manglish)",
        aiVoice = p[Keys.AI_VOICE] ?: "Aoede",
        aiPersonality = p[Keys.AI_PERSONALITY] ?: "Warm, concise, proactive companion",
        customInstructions = p[Keys.CUSTOM_INSTRUCTIONS] ?: "",
        selectedLiveModel = p[Keys.LIVE_MODEL] ?: "gemini-3.8-live",
        selectedPlannerModel = p[Keys.PLANNER_MODEL] ?: "gemini-2.5-flash",
        themePreference = runCatching {
            ThemePreference.valueOf(p[Keys.THEME] ?: ThemePreference.DARK.name)
        }.getOrDefault(ThemePreference.DARK),
        retryIntervalMinutes = p[Keys.RETRY_INTERVAL] ?: 10,
        retryMaxAttempts = p[Keys.RETRY_MAX] ?: 2,
        snoozeMinutes = p[Keys.SNOOZE_MIN] ?: 10,
        ringtoneUri = p[Keys.RINGTONE_URI] ?: "",
        quietHoursEnabled = p[Keys.QUIET_ENABLED] ?: false,
        quietStartHour = p[Keys.QUIET_START] ?: 23,
        quietEndHour = p[Keys.QUIET_END] ?: 7,
        dailyBriefingEnabled = p[Keys.BRIEFING_ENABLED] ?: false,
        dailyBriefingHour = p[Keys.BRIEFING_HOUR] ?: 8,
        dailyBriefingMinute = p[Keys.BRIEFING_MINUTE] ?: 0,
        wakeWordEnabled = p[Keys.WAKE_ENABLED] ?: false,
        wakePhrase = p[Keys.WAKE_PHRASE] ?: "Hey Ringo",
        wakeReply = p[Keys.WAKE_REPLY] ?: "Yes, I am listening!",
        wakeSensitivity = p[Keys.WAKE_SENSITIVITY] ?: 0.65f,
        wakeCooldownSec = p[Keys.WAKE_COOLDOWN] ?: 4,
        wakePowerSaverMode = p[Keys.WAKE_POWER_SAVER] ?: false,
        memoryPaused = p[Keys.MEMORY_PAUSED] ?: false,
        sourceCalendar = p[Keys.SRC_CALENDAR] ?: false,
        sourceContacts = p[Keys.SRC_CONTACTS] ?: false,
        sourceLocation = p[Keys.SRC_LOCATION] ?: false,
        sourceInstalledApps = p[Keys.SRC_APPS] ?: false,
        sourceDeviceStatus = p[Keys.SRC_DEVICE] ?: true,
        customPricingJson = p[Keys.PRICING_JSON] ?: "",
        remotePricingUrl = p[Keys.PRICING_URL] ?: "",
        liveCaptionsDefault = p[Keys.CAPTIONS] ?: true,
        modelCompatJson = p[Keys.MODEL_COMPAT] ?: ""
    )

    val prefsFlow: Flow<UserPrefs> = context.ringoDataStore.data.map(::readPrefs)

    suspend fun current(): UserPrefs = prefsFlow.first()

    suspend fun update(block: (UserPrefs) -> UserPrefs) {
        context.ringoDataStore.edit { mutable ->
            val current = readPrefs(mutable)
            val updated = block(current)
            mutable[Keys.ONBOARDING] = updated.onboardingCompleted
            mutable[Keys.UI_LANG] = updated.uiLanguage.code
            mutable[Keys.AI_LANG] = updated.aiLanguage
            mutable[Keys.AI_VOICE] = updated.aiVoice
            mutable[Keys.AI_PERSONALITY] = updated.aiPersonality
            mutable[Keys.CUSTOM_INSTRUCTIONS] = updated.customInstructions
            mutable[Keys.LIVE_MODEL] = updated.selectedLiveModel
            mutable[Keys.PLANNER_MODEL] = updated.selectedPlannerModel
            mutable[Keys.THEME] = updated.themePreference.name
            mutable[Keys.RETRY_INTERVAL] = updated.retryIntervalMinutes
            mutable[Keys.RETRY_MAX] = updated.retryMaxAttempts
            mutable[Keys.SNOOZE_MIN] = updated.snoozeMinutes
            mutable[Keys.RINGTONE_URI] = updated.ringtoneUri
            mutable[Keys.QUIET_ENABLED] = updated.quietHoursEnabled
            mutable[Keys.QUIET_START] = updated.quietStartHour
            mutable[Keys.QUIET_END] = updated.quietEndHour
            mutable[Keys.BRIEFING_ENABLED] = updated.dailyBriefingEnabled
            mutable[Keys.BRIEFING_HOUR] = updated.dailyBriefingHour
            mutable[Keys.BRIEFING_MINUTE] = updated.dailyBriefingMinute
            mutable[Keys.WAKE_ENABLED] = updated.wakeWordEnabled
            mutable[Keys.WAKE_PHRASE] = updated.wakePhrase
            mutable[Keys.WAKE_REPLY] = updated.wakeReply
            mutable[Keys.WAKE_SENSITIVITY] = updated.wakeSensitivity
            mutable[Keys.WAKE_COOLDOWN] = updated.wakeCooldownSec
            mutable[Keys.WAKE_POWER_SAVER] = updated.wakePowerSaverMode
            mutable[Keys.MEMORY_PAUSED] = updated.memoryPaused
            mutable[Keys.SRC_CALENDAR] = updated.sourceCalendar
            mutable[Keys.SRC_CONTACTS] = updated.sourceContacts
            mutable[Keys.SRC_LOCATION] = updated.sourceLocation
            mutable[Keys.SRC_APPS] = updated.sourceInstalledApps
            mutable[Keys.SRC_DEVICE] = updated.sourceDeviceStatus
            mutable[Keys.PRICING_JSON] = updated.customPricingJson
            mutable[Keys.PRICING_URL] = updated.remotePricingUrl
            mutable[Keys.CAPTIONS] = updated.liveCaptionsDefault
            mutable[Keys.MODEL_COMPAT] = updated.modelCompatJson
        }
    }
}
