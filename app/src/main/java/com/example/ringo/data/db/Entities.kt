package com.example.ringo.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "api_keys")
data class ApiKeyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val encryptedKey: String,
    val last4: String,
    val priorityOrder: Int,
    val enabled: Boolean = true,
    val status: String = "READY", // READY, COOLDOWN, INVALID
    val cooldownUntilEpochMs: Long = 0L,
    val lastTestedAtEpochMs: Long = 0L,
    val lastError: String = ""
)

@Entity(tableName = "call_plans")
data class CallPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goal: String,
    val language: String,
    val scheduledAtEpochMs: Long,
    val repeatDaily: Boolean = false,
    val status: String = "SCHEDULED", // SCHEDULED, RINGING, COMPLETED, MISSED, CANCELLED, SNOOZED
    val planJson: String,
    val fallbackScript: String,
    val collectedAnswersJson: String = "{}",
    val retryCount: Int = 0,
    val maxRetries: Int = 2,
    val retryIntervalMinutes: Int = 10,
    val isStudyPlan: Boolean = false,
    val isBriefing: Boolean = false,
    val studyTopicId: Long? = null,
    val cachedAudioPath: String = "",
    val audioStatus: String = "PENDING", // PENDING, GENERATING, READY, RETRY_PENDING, FAILED
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "call_history")
data class CallHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val planId: Long?,
    val title: String,
    val startedAtEpochMs: Long,
    val durationSec: Int,
    val outcome: String, // ANSWERED, DECLINED, SNOOZED, MISSED, OFFLINE_FALLBACK
    val summary: String,
    val transcriptJson: String,
    val offlineFallbackUsed: Boolean = false,
    val discoveredTasksJson: String = "[]",
    val studyScore: Int? = null
)

@Entity(tableName = "study_topics")
data class StudyTopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subject: String,
    val sourceMaterial: String,
    val weakTopicsJson: String = "[]",
    val difficultyLevel: Int = 1, // 1=Easy, 2=Medium, 3=Hard
    val lastScore: Int? = null,
    val totalTests: Int = 0,
    val allowOutsideMaterial: Boolean = false,
    val nextReviewAtEpochMs: Long? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_items")
data class TaskItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // todo, shopping, note, habit, expense, lending, bill, medicine, birthday, countdown, travel, meeting, focus
    val title: String,
    val details: String = "",
    val meta: String = "",
    val dueAtEpochMs: Long? = null,
    val completed: Boolean = false,
    val streakCount: Int = 0,
    val locationLabel: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Float = 250f,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // preference, routine, fact, phone_context
    val factKey: String,
    val factValue: String,
    val source: String = "conversation",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "wake_calibrations")
data class WakeCalibrationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phrase: String,
    val mfccTemplateJson: String,
    val durationMs: Long,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "diagnostic_logs")
data class DiagnosticLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val tag: String,
    val level: String, // INFO, WARN, ERROR
    val message: String
)
