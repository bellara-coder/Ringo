package com.example.ringo.data.repo

import com.example.ringo.core.backup.BackupManager
import com.example.ringo.core.backup.RingoBackupPayload
import com.example.ringo.core.backup.toBackup
import com.example.ringo.core.security.KeystoreCrypto
import com.example.ringo.data.db.ApiKeyEntity
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.MemoryFactEntity
import com.example.ringo.data.db.RingoDatabase
import com.example.ringo.data.db.StudyTopicEntity
import com.example.ringo.data.db.TaskItemEntity
import com.example.ringo.data.db.WakeCalibrationEntity
import com.example.ringo.data.prefs.UserPreferencesRepository
import kotlinx.coroutines.flow.Flow

class RingoRepository(
    val db: RingoDatabase,
    val prefs: UserPreferencesRepository,
    val crypto: KeystoreCrypto
) {
    val apiKeysFlow: Flow<List<ApiKeyEntity>> = db.apiKeyDao().observeAll()
    val allPlansFlow: Flow<List<CallPlanEntity>> = db.callPlanDao().observeAll()
    val upcomingPlansFlow: Flow<List<CallPlanEntity>> = db.callPlanDao().observeUpcoming()
    val missedPlansFlow: Flow<List<CallPlanEntity>> = db.callPlanDao().observeMissed()
    val callHistoryFlow: Flow<List<CallHistoryEntity>> = db.callHistoryDao().observeAll()
    val studyTopicsFlow: Flow<List<StudyTopicEntity>> = db.studyTopicDao().observeAll()
    val tasksFlow: Flow<List<TaskItemEntity>> = db.taskItemDao().observeAll()
    val memoryFactsFlow: Flow<List<MemoryFactEntity>> = db.memoryFactDao().observeAll()
    val wakeCalibrationsFlow: Flow<List<WakeCalibrationEntity>> = db.wakeCalibrationDao().observeAll()

    suspend fun addApiKey(label: String, rawKey: String): Long {
        val existing = db.apiKeyDao().getAll()
        val encrypted = crypto.encrypt(rawKey.trim())
        val nextPriority = (existing.maxOfOrNull { it.priorityOrder } ?: -1) + 1
        return db.apiKeyDao().insert(
            ApiKeyEntity(
                label = label.ifBlank { if (existing.isEmpty()) "Primary" else "Backup ${existing.size}" },
                encryptedKey = encrypted,
                last4 = rawKey.trim().takeLast(4),
                priorityOrder = nextPriority,
                enabled = true
            )
        )
    }

    suspend fun replaceApiKey(entity: ApiKeyEntity, newLabel: String, newRawKey: String?) {
        val updated = if (!newRawKey.isNullOrBlank()) {
            entity.copy(
                label = newLabel.ifBlank { entity.label },
                encryptedKey = crypto.encrypt(newRawKey.trim()),
                last4 = newRawKey.trim().takeLast(4),
                status = "READY",
                cooldownUntilEpochMs = 0L,
                lastError = ""
            )
        } else {
            entity.copy(label = newLabel.ifBlank { entity.label })
        }
        db.apiKeyDao().update(updated)
    }

    suspend fun toggleApiKeyEnabled(entity: ApiKeyEntity, enabled: Boolean) {
        db.apiKeyDao().update(entity.copy(enabled = enabled))
    }

    suspend fun moveApiKeyPriority(entity: ApiKeyEntity, moveUp: Boolean) {
        val list = db.apiKeyDao().getAll().sortedBy { it.priorityOrder }
        val index = list.indexOfFirst { it.id == entity.id }
        if (index < 0) return
        val swapIndex = if (moveUp) index - 1 else index + 1
        if (swapIndex !in list.indices) return
        val other = list[swapIndex]
        db.apiKeyDao().update(entity.copy(priorityOrder = other.priorityOrder))
        db.apiKeyDao().update(other.copy(priorityOrder = entity.priorityOrder))
    }

    suspend fun deleteApiKey(id: Long) = db.apiKeyDao().deleteById(id)

    fun decryptKey(entity: ApiKeyEntity): String = crypto.decrypt(entity.encryptedKey)

    suspend fun getAllPlaintextKeysForScrubbing(): List<String> =
        db.apiKeyDao().getAll().mapNotNull { runCatching { crypto.decrypt(it.encryptedKey) }.getOrNull() }

    suspend fun saveTask(task: TaskItemEntity): Long = db.taskItemDao().insert(task)
    suspend fun updateTask(task: TaskItemEntity) = db.taskItemDao().update(task)
    suspend fun deleteTask(id: Long) = db.taskItemDao().deleteById(id)

    suspend fun saveMemoryFact(category: String, key: String, value: String, source: String = "conversation") {
        val currentPrefs = prefs.current()
        if (currentPrefs.memoryPaused) return
        // Safety filter: never store passwords, OTPs, card numbers, PINs, or bank/UPI credentials
        val combined = "$key $value".lowercase()
        val forbidden = listOf("password", "otp", "cvv", "pin", "upi", "ifsc", "bank account", "credit card", "debit card")
        if (forbidden.any { combined.contains(it) }) return

        val existing = db.memoryFactDao().getAll().firstOrNull {
            it.factKey.equals(key, ignoreCase = true) && it.category == category
        }
        if (existing != null) {
            db.memoryFactDao().update(existing.copy(factValue = value, source = source, updatedAtEpochMs = System.currentTimeMillis()))
        } else {
            db.memoryFactDao().insert(MemoryFactEntity(category = category, factKey = key, factValue = value, source = source))
        }
    }

    suspend fun exportEncryptedBackup(passphrase: String): String {
        val payload = RingoBackupPayload(
            exportedAtEpochMs = System.currentTimeMillis(),
            keysIncluded = false,
            plans = db.callPlanDao().getUpcoming().map { it.toBackup() },
            tasks = db.taskItemDao().getAll().map { it.toBackup() },
            memoryFacts = db.memoryFactDao().getAll().map { it.toBackup() },
            studyTopics = emptyList(),
            history = db.callHistoryDao().getAll().map { it.toBackup() }
        )
        return BackupManager.encryptPayload(payload, passphrase)
    }

    suspend fun importEncryptedBackup(encryptedJson: String, passphrase: String): Int {
        val payload = BackupManager.decryptPayload(encryptedJson, passphrase)
        var restored = 0
        payload.plans.forEach { p ->
            db.callPlanDao().insert(
                CallPlanEntity(
                    title = p.title,
                    goal = p.goal,
                    language = p.language,
                    scheduledAtEpochMs = p.scheduledAtEpochMs,
                    repeatDaily = p.repeatDaily,
                    status = p.status,
                    planJson = p.planJson,
                    fallbackScript = p.fallbackScript
                )
            )
            restored++
        }
        payload.tasks.forEach { t ->
            db.taskItemDao().insert(
                TaskItemEntity(
                    category = t.category,
                    title = t.title,
                    details = t.details,
                    meta = t.meta,
                    dueAtEpochMs = t.dueAtEpochMs,
                    completed = t.completed,
                    streakCount = t.streakCount
                )
            )
            restored++
        }
        payload.memoryFacts.forEach { m ->
            db.memoryFactDao().insert(
                MemoryFactEntity(category = m.category, factKey = m.factKey, factValue = m.factValue, source = m.source)
            )
            restored++
        }
        payload.history.forEach { h ->
            db.callHistoryDao().insert(
                CallHistoryEntity(
                    planId = null,
                    title = h.title,
                    startedAtEpochMs = h.startedAtEpochMs,
                    durationSec = h.durationSec,
                    outcome = h.outcome,
                    summary = h.summary,
                    transcriptJson = h.transcriptJson
                )
            )
            restored++
        }
        return restored
    }
}
