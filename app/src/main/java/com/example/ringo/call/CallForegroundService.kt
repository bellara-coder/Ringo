package com.example.ringo.call

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ringo.RingoApp
import com.example.ringo.ai.DiscoveredTaskSuggestion
import com.example.ringo.ai.GeminiLiveClient
import com.example.ringo.ai.LiveSessionState
import com.example.ringo.ai.LiveTurnPhase
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.TaskItemEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class ActiveCallUiState(
    val active: Boolean = false,
    val planId: Long? = null,
    val title: String = "Ringo Live",
    val isOfflineFallback: Boolean = false,
    val offlineReason: String = "",
    val offlineScriptText: String = "",
    val elapsedSeconds: Int = 0,
    val cameraSharing: Boolean = false,
    val usingFrontCamera: Boolean = true,
    val screenSharing: Boolean = false,
    val studyTopicId: Long? = null
)

data class PostCallSummaryState(
    val historyId: Long,
    val title: String,
    val durationSec: Int,
    val outcome: String,
    val summary: String,
    val studyScore: Int? = null,
    val suggestedTasks: List<DiscoveredTaskSuggestion> = emptyList()
)

class CallForegroundService : Service() {

    companion object {
        const val ACTION_START_CALL = "com.example.ringo.START_CALL"
        const val ACTION_RETRY_CALL = "com.example.ringo.RETRY_CALL"
        const val ACTION_END_CALL = "com.example.ringo.END_CALL"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_PROMPT = "extra_prompt"

        private val _uiState = MutableStateFlow(ActiveCallUiState())
        val uiState: StateFlow<ActiveCallUiState> = _uiState.asStateFlow()

        private val _postCallSummary = MutableStateFlow<PostCallSummaryState?>(null)
        val postCallSummary: StateFlow<PostCallSummaryState?> = _postCallSummary.asStateFlow()

        fun clearPostCallSummary() {
            _postCallSummary.value = null
        }

        fun setCameraSharing(active: Boolean, front: Boolean? = null) {
            _uiState.value = _uiState.value.copy(
                cameraSharing = active,
                usingFrontCamera = front ?: _uiState.value.usingFrontCamera
            )
        }

        fun setScreenSharing(active: Boolean) {
            _uiState.value = _uiState.value.copy(screenSharing = active)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var timerJob: Job? = null
    private var collectorsJob: Job? = null
    private var startedAtMs: Long = 0L
    private var currentPlan: CallPlanEntity? = null
    private var lastTitle: String = "Ringo"
    private var lastCustomPrompt: String? = null
    private var liveAudioReceivedThisCall = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as RingoApp
        app.container.callScheduler.ensureNotificationChannels()

        when (intent?.action) {
            ACTION_END_CALL -> {
                endCallAndSummarize(app)
                return START_NOT_STICKY
            }
            ACTION_RETRY_CALL -> {
                startCallSession(app, currentPlan?.id ?: -1L, lastTitle, lastCustomPrompt)
                return START_NOT_STICKY
            }
        }

        val planId = intent?.getLongExtra(CallScheduler.EXTRA_PLAN_ID, -1L) ?: -1L
        val customTitle = intent?.getStringExtra(EXTRA_TITLE) ?: "Ringo"
        val customPrompt = intent?.getStringExtra(EXTRA_PROMPT)
        lastTitle = customTitle
        lastCustomPrompt = customPrompt

        startForegroundSafely(customTitle)
        startedAtMs = System.currentTimeMillis()
        startCallSession(app, planId, customTitle, customPrompt)
        return START_NOT_STICKY
    }

    private fun startForegroundSafely(title: String) {
        val pi = PendingIntent.getActivity(
            this,
            501,
            Intent(this, com.example.MainActivity::class.java).apply {
                putExtra("open_active_call", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CallScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ringo Call Active: $title")
            .setContentText("Audio session running")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            if (hasMic) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (hasCam) fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            startForeground(2001, notif, fgsType)
        } else {
            startForeground(2001, notif)
        }
    }

    private fun startCallSession(app: RingoApp, planId: Long, customTitle: String, customPrompt: String?) {
        collectorsJob?.cancel()
        timerJob?.cancel()
        liveAudioReceivedThisCall = false
        app.container.callAudioEngine.stopOfflinePlaybackOnly()

        timerJob = scope.launch {
            var sec = 0
            while (true) {
                delay(1000)
                sec++
                _uiState.value = _uiState.value.copy(elapsedSeconds = sec)
            }
        }

        scope.launch {
            currentPlan = if (planId > 0L) app.container.repo.db.callPlanDao().getById(planId) else null
            val title = currentPlan?.title ?: customTitle
            lastTitle = title
            val prefs = app.container.repo.prefs.current()

            if (!isOnline()) {
                activateOfflinePlayback(
                    app = app,
                    title = title,
                    reason = "Offline mode — playing cached greeting & saved script audio.",
                    languageTag = prefs.uiLanguage.aiSpeechLocale,
                    voiceName = prefs.aiVoice
                )
                return@launch
            }

            val keyPairResult = app.container.restClient.selectActiveKeyForLiveCall()
            if (keyPairResult.isFailure) {
                activateOfflinePlayback(
                    app = app,
                    title = title,
                    reason = "Offline fallback — no active Gemini API key configured.",
                    languageTag = prefs.uiLanguage.aiSpeechLocale,
                    voiceName = prefs.aiVoice
                )
                return@launch
            }

            val (keyEntity, rawKey) = keyPairResult.getOrThrow()
            _uiState.value = ActiveCallUiState(
                active = true,
                planId = currentPlan?.id,
                title = title,
                isOfflineFallback = false,
                studyTopicId = currentPlan?.studyTopicId
            )

            val systemPrompt = app.container.planEngine.buildSystemInstructionForCall(currentPlan, customPrompt)
            val initialTrigger = currentPlan?.let {
                "The call was just answered. Speak FIRST right now: start by saying \"Hi, I'm Ringo\", then naturally deliver the plan script for '${it.title}' (${it.goal}) in ${it.language}, and wait for the user's reply."
            } ?: customPrompt?.let {
                "Speak FIRST right now: start with \"Hi, I'm Ringo\", then address: $it"
            } ?: "The user just tapped Talk. Speak FIRST right now: say \"Hi, I'm Ringo! How can I help you today?\" warmly."

            app.container.callAudioEngine.startAudioSession { pcm, len ->
                app.container.liveClient.sendPcmAudio(pcm, len)
            }

            app.container.liveClient.connect(
                GeminiLiveClient.SetupConfig(
                    apiKey = rawKey,
                    modelId = prefs.selectedLiveModel,
                    voiceName = prefs.aiVoice,
                    systemInstruction = systemPrompt,
                    initialHiddenTrigger = initialTrigger
                )
            )

            collectorsJob = scope.launch {
                // Consume PCM audio strictly on Dispatchers.IO so Main thread never blocks!
                launch(Dispatchers.IO) {
                    app.container.liveClient.audioOutFlow.collect { chunk ->
                        liveAudioReceivedThisCall = true
                        app.container.callAudioEngine.enqueueOutputPcm(chunk)
                    }
                }
                launch {
                    app.container.liveClient.bargeInEvent.collect {
                        app.container.callAudioEngine.flushOutputAudio()
                    }
                }
                launch {
                    app.container.liveClient.toolCalls.collect { call ->
                        handleToolCall(app, call.callId, call.name, call.argsJson)
                    }
                }
                launch {
                    app.container.liveClient.state.collect { st ->
                        if (st is LiveSessionState.Error) {
                            if (st.code == 429 || st.code == 401 || st.code == 403) {
                                val next = app.container.restClient.reportLiveKeyFailure(keyEntity, st.code, st.message)
                                if (next != null) {
                                    val nextRaw = runCatching { app.container.repo.decryptKey(next) }.getOrNull()
                                    if (nextRaw != null) {
                                        app.container.liveClient.connect(
                                            GeminiLiveClient.SetupConfig(
                                                apiKey = nextRaw,
                                                modelId = prefs.selectedLiveModel,
                                                voiceName = prefs.aiVoice,
                                                systemInstruction = systemPrompt,
                                                initialHiddenTrigger = if (!liveAudioReceivedThisCall) initialTrigger else null
                                            ),
                                            resetTranscript = false
                                        )
                                        return@collect
                                    }
                                }
                            }
                            // Only fall back to cached offline script if this was a scheduled call AND live hasn't spoken yet
                            if (currentPlan != null && !liveAudioReceivedThisCall) {
                                activateOfflinePlayback(
                                    app = app,
                                    title = title,
                                    reason = "Live error (${st.message}). Switched to offline script audio.",
                                    languageTag = prefs.uiLanguage.aiSpeechLocale,
                                    voiceName = prefs.aiVoice
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun activateOfflinePlayback(
        app: RingoApp,
        title: String,
        reason: String,
        languageTag: String,
        voiceName: String
    ) {
        app.container.liveClient.disconnect()
        app.container.liveClient.setOfflinePhase(reason)
        app.container.callAudioEngine.flushOutputAudio()

        val script = currentPlan?.fallbackScript
            ?: "No internet connection or API key available. Check your connection or open Voice Test in Settings."

        _uiState.value = _uiState.value.copy(
            active = true,
            planId = currentPlan?.id,
            title = title,
            isOfflineFallback = true,
            offlineReason = reason,
            offlineScriptText = script,
            studyTopicId = currentPlan?.studyTopicId
        )

        val greetingFile = app.container.ttsAudioManager.greetingFileForVoice(voiceName)
        val planWavFile = currentPlan?.cachedAudioPath?.takeIf { it.isNotBlank() }?.let(::File)
            ?: currentPlan?.let { app.container.ttsAudioManager.planAudioFile(it.id) }

        app.container.callAudioEngine.playOfflineCallSequence(
            greetingFile = greetingFile,
            scriptWavFile = planWavFile,
            scriptText = script,
            languageTag = languageTag
        ) { missingLangMsg ->
            _uiState.value = _uiState.value.copy(offlineReason = "$reason\n$missingLangMsg")
        }
    }

    private suspend fun handleToolCall(app: RingoApp, callId: String, name: String, argsJson: String) {
        val obj = runCatching { Json.parseToJsonElement(argsJson).jsonObject }.getOrNull()
        val resultMsg = when (name) {
            "schedule_followup_call" -> {
                val title = obj?.get("title")?.jsonPrimitive?.content ?: "Follow-up call"
                val delayMin = obj?.get("delay_minutes")?.jsonPrimitive?.content?.toIntOrNull()?.coerceAtLeast(1) ?: 30
                val goal = obj?.get("goal")?.jsonPrimitive?.content ?: title
                val created = app.container.planEngine.createQuickFollowupPlan(title, goal, delayMin)
                app.container.callScheduler.schedulePlan(created)
                """{"status":"scheduled","title":"$title","in_minutes":$delayMin}"""
            }
            "save_task_item" -> {
                val cat = obj?.get("category")?.jsonPrimitive?.content ?: "todo"
                val title = obj?.get("title")?.jsonPrimitive?.content ?: "New task"
                val details = obj?.get("details")?.jsonPrimitive?.content ?: ""
                app.container.repo.saveTask(TaskItemEntity(category = cat, title = title, details = details))
                """{"status":"saved","category":"$cat","title":"$title"}"""
            }
            "save_memory_fact" -> {
                val cat = obj?.get("category")?.jsonPrimitive?.content ?: "fact"
                val k = obj?.get("key")?.jsonPrimitive?.content ?: "note"
                val v = obj?.get("value")?.jsonPrimitive?.content ?: ""
                app.container.repo.saveMemoryFact(cat, k, v, "live_call")
                """{"status":"remembered"}"""
            }
            else -> """{"status":"unknown_tool"}"""
        }
        app.container.liveClient.sendToolResponse(callId, name, resultMsg)
    }

    private fun endCallAndSummarize(app: RingoApp) {
        val stateSnapshot = _uiState.value
        val transcript = app.container.liveClient.captions.value
        app.container.liveClient.disconnect()
        app.container.callAudioEngine.stopAudioSession()
        stopService(Intent(this, ScreenShareForegroundService::class.java))
        collectorsJob?.cancel()
        timerJob?.cancel()
        _uiState.value = ActiveCallUiState(active = false)

        scope.launch(Dispatchers.IO) {
            val plan = currentPlan
            val transcriptText = transcript.joinToString("\n") { "${it.speaker}: ${it.text}" }
            val summary = if (transcriptText.isNotBlank() && !stateSnapshot.isOfflineFallback) {
                app.container.planEngine.summarizeCallTranscript(stateSnapshot.title, transcriptText)
            } else if (stateSnapshot.isOfflineFallback) {
                "Offline mode script played (${stateSnapshot.offlineScriptText.take(100)})."
            } else {
                "Call completed (${stateSnapshot.elapsedSeconds}s)."
            }

            val suggestedTasks = if (transcriptText.isNotBlank() && !stateSnapshot.isOfflineFallback) {
                app.container.planEngine.extractPostCallTasks(transcriptText)
            } else emptyList()

            var studyScore: Int? = null
            if (plan != null) {
                if (plan.repeatDaily) {
                    val nextMs = app.container.callScheduler.advanceOneDay(plan.scheduledAtEpochMs)
                    val updated = plan.copy(scheduledAtEpochMs = nextMs, retryCount = 0, status = "SCHEDULED", updatedAtEpochMs = System.currentTimeMillis())
                    app.container.repo.db.callPlanDao().update(updated)
                    app.container.callScheduler.schedulePlan(updated)
                } else {
                    app.container.repo.db.callPlanDao().update(
                        plan.copy(status = "COMPLETED", updatedAtEpochMs = System.currentTimeMillis())
                    )
                }
                if (plan.isStudyPlan && plan.studyTopicId != null && transcriptText.isNotBlank()) {
                    studyScore = app.container.studyEngine.processCompletedStudyCall(plan.studyTopicId, transcriptText)
                }
            }

            val outcome = if (stateSnapshot.isOfflineFallback) "OFFLINE_FALLBACK" else "ANSWERED"
            val historyId = app.container.repo.db.callHistoryDao().insert(
                CallHistoryEntity(
                    planId = plan?.id,
                    title = stateSnapshot.title,
                    startedAtEpochMs = startedAtMs,
                    durationSec = stateSnapshot.elapsedSeconds,
                    outcome = outcome,
                    summary = summary,
                    transcriptJson = Json.encodeToString(transcript),
                    offlineFallbackUsed = stateSnapshot.isOfflineFallback,
                    discoveredTasksJson = Json.encodeToString(suggestedTasks),
                    studyScore = studyScore
                )
            )

            _postCallSummary.value = PostCallSummaryState(
                historyId = historyId,
                title = stateSnapshot.title,
                durationSec = stateSnapshot.elapsedSeconds,
                outcome = outcome,
                summary = summary,
                studyScore = studyScore,
                suggestedTasks = suggestedTasks
            )

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onDestroy() {
        timerJob?.cancel()
        collectorsJob?.cancel()
        super.onDestroy()
    }
}
