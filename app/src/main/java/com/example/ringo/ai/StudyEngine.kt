package com.example.ringo.ai

import com.example.ringo.call.CallScheduler
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.StudyTopicEntity
import com.example.ringo.data.repo.RingoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

class StudyEngine(
    private val repo: RingoRepository,
    private val restClient: GeminiRestClient,
    private val callScheduler: CallScheduler,
    private val ttsAudioManager: TtsAudioManager? = null
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun createStudyTestCall(
        subject: String,
        material: String,
        allowOutsideMaterial: Boolean,
        scheduledAtEpochMs: Long
    ): CallPlanEntity {
        val prefs = repo.prefs.current()
        val topic = StudyTopicEntity(
            subject = subject.ifBlank { "Study Quiz" },
            sourceMaterial = material,
            allowOutsideMaterial = allowOutsideMaterial,
            nextReviewAtEpochMs = scheduledAtEpochMs
        )
        val topicId = repo.db.studyTopicDao().insert(topic)

        val boundaryRule = if (allowOutsideMaterial) {
            "You may include helpful related questions beyond the notes."
        } else {
            "STRICT RULE: Ask questions ONLY from the user's supplied material below. Do NOT introduce outside topics."
        }

        val planSchema = TaskPlanSchema(
            title = "Study Test: ${topic.subject}",
            goal = "Oral study quiz on ${topic.subject}. Ask one question at a time, judge spoken answers, explain mistakes, adapt difficulty, and give a final score out of 100.",
            language = prefs.aiLanguage,
            schedule = PlanScheduleSchema(
                dateIso = java.time.Instant.ofEpochMilli(scheduledAtEpochMs).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(),
                time24h = java.time.Instant.ofEpochMilli(scheduledAtEpochMs).atZone(java.time.ZoneId.systemDefault()).let { String.format(Locale.US, "%02d:%02d", it.hour, it.minute) },
                repeatDaily = false
            ),
            openingLine = "Hi, I'm Ringo with your ${topic.subject} oral quiz. Ready for question 1?",
            talkingPoints = listOf(boundaryRule, "Supplied material:\n${material.take(2500)}"),
            questions = listOf("Ask one question at a time from the supplied material, wait for answer, give feedback and adaptive follow-up."),
            retryPolicy = RetryPolicySchema(prefs.retryMaxAttempts, prefs.retryIntervalMinutes)
        )

        val plan = CallPlanEntity(
            title = planSchema.title,
            goal = planSchema.goal,
            language = prefs.aiLanguage,
            scheduledAtEpochMs = scheduledAtEpochMs,
            repeatDaily = false,
            status = "SCHEDULED",
            planJson = json.encodeToString(planSchema),
            fallbackScript = "Hi, I'm Ringo. It's time for your ${topic.subject} study quiz. Connect online for interactive oral grading.",
            maxRetries = prefs.retryMaxAttempts,
            retryIntervalMinutes = prefs.retryIntervalMinutes,
            isStudyPlan = true,
            studyTopicId = topicId,
            audioStatus = "GENERATING"
        )
        val planId = repo.db.callPlanDao().insert(plan)
        val saved = plan.copy(id = planId)
        callScheduler.schedulePlan(saved)
        ttsAudioManager?.let { mgr ->
            bgScope.launch {
                mgr.ensureGreetingClip(prefs.aiVoice)
                val res = mgr.generatePlanAudioOrQueueRetry(saved.id, saved.fallbackScript, prefs.aiVoice)
                val latest = repo.db.callPlanDao().getById(saved.id) ?: return@launch
                repo.db.callPlanDao().update(
                    latest.copy(
                        cachedAudioPath = res.getOrNull()?.absolutePath.orEmpty(),
                        audioStatus = if (res.isSuccess) "READY" else "RETRY_PENDING"
                    )
                )
            }
        }
        return saved
    }

    suspend fun processCompletedStudyCall(topicId: Long, transcriptText: String): Int? {
        val topic = repo.db.studyTopicDao().getById(topicId) ?: return null
        val prompt = """
            Analyze this oral study test transcript and return JSON:
            {
              "score": 85,
              "weakTopics": ["topic 1", "topic 2"],
              "recommendedDifficulty": 2
            }
            Subject: ${topic.subject}
            Transcript:
            $transcriptText
        """.trimIndent()

        val aiResp = restClient.generateText(prompt, expectJson = true).getOrNull()
        var score = topic.lastScore ?: 75
        var weakTopics = topic.weakTopicsJson
        var diff = topic.difficultyLevel

        if (aiResp != null) {
            runCatching {
                val obj = json.parseToJsonElement(aiResp).jsonObject
                score = obj["score"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(0, 100) ?: score
                obj["weakTopics"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }?.let { list ->
                    weakTopics = json.encodeToString(list)
                }
                diff = obj["recommendedDifficulty"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 3) ?: diff
            }
        }
        repo.db.studyTopicDao().update(
            topic.copy(
                lastScore = score,
                weakTopicsJson = weakTopics,
                difficultyLevel = diff,
                totalTests = topic.totalTests + 1,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        return score
    }
}
