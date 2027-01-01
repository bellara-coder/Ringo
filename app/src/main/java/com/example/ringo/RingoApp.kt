package com.example.ringo

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.ringo.ai.GeminiLiveClient
import com.example.ringo.ai.GeminiRestClient
import com.example.ringo.ai.LiveModelCompatibility
import com.example.ringo.ai.PlanEngine
import com.example.ringo.ai.PricingRepository
import com.example.ringo.ai.StudyEngine
import com.example.ringo.ai.TtsAudioManager
import com.example.ringo.call.CallAudioEngine
import com.example.ringo.call.CallScheduler
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import com.example.ringo.core.security.KeystoreCrypto
import com.example.ringo.data.db.RingoDatabase
import com.example.ringo.data.prefs.UserPreferencesRepository
import com.example.ringo.data.repo.RingoRepository
import com.example.ringo.tasks.LocationReminderWorker
import com.example.ringo.tasks.SystemTaskExecutor
import com.example.ringo.wakeword.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json

class AppContainer(context: Context) {
    val db = RingoDatabase.getInstance(context)
    val prefs = UserPreferencesRepository(context)
    val crypto = KeystoreCrypto(context)
    val repo = RingoRepository(db, prefs, crypto)

    val logger = DiagnosticsLogger(db.diagnosticLogDao()) {
        runBlocking { repo.getAllPlaintextKeysForScrubbing() }
    }

    val callScheduler = CallScheduler(context, repo, logger)
    val pricingRepository = PricingRepository(context)

    val restClient = GeminiRestClient(
        repo = repo,
        logger = logger,
        onFailoverNotify = { notice ->
            callScheduler.postFailoverNotification(notice.fromLabel, notice.toLabel, notice.reason)
        }
    )

    val ttsAudioManager = TtsAudioManager(context, restClient, logger)
    val liveClient = GeminiLiveClient(logger)
    val callAudioEngine = CallAudioEngine(context, logger)
    val taskExecutor = SystemTaskExecutor(context)
    val planEngine = PlanEngine(repo, restClient, taskExecutor, ttsAudioManager, logger)
    val studyEngine = StudyEngine(repo, restClient, callScheduler, ttsAudioManager)
    val wakeWordEngine = WakeWordEngine(context, repo)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val compatRaw = prefs.current().modelCompatJson
                if (compatRaw.isNotBlank()) {
                    val map = Json { ignoreUnknownKeys = true }
                        .decodeFromString<Map<String, LiveModelCompatibility>>(compatRaw)
                    map.values.filter { it.compatible }.forEach {
                        liveClient.registerKnownWorkingOptions(it.modelId, it.workingOptions)
                    }
                }
            }
        }
    }
}

class RingoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.callScheduler.ensureNotificationChannels()
        runCatching {
            if (!WorkManager.isInitialized()) {
                WorkManager.initialize(this, Configuration.Builder().build())
            }
            LocationReminderWorker.enqueue(this)
        }
    }
}
