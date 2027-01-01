package com.example.ringo.core.backup

import android.util.Base64
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.MemoryFactEntity
import com.example.ringo.data.db.StudyTopicEntity
import com.example.ringo.data.db.TaskItemEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class RingoBackupPayload(
    val version: Int = 1,
    val exportedAtEpochMs: Long,
    val keysIncluded: Boolean = false,
    val plans: List<PlanBackup> = emptyList(),
    val tasks: List<TaskBackup> = emptyList(),
    val memoryFacts: List<MemoryBackup> = emptyList(),
    val studyTopics: List<StudyBackup> = emptyList(),
    val history: List<HistoryBackup> = emptyList()
)

@Serializable
data class PlanBackup(
    val title: String,
    val goal: String,
    val language: String,
    val scheduledAtEpochMs: Long,
    val repeatDaily: Boolean,
    val status: String,
    val planJson: String,
    val fallbackScript: String
)

@Serializable
data class TaskBackup(
    val category: String,
    val title: String,
    val details: String,
    val meta: String,
    val dueAtEpochMs: Long?,
    val completed: Boolean,
    val streakCount: Int
)

@Serializable
data class MemoryBackup(
    val category: String,
    val factKey: String,
    val factValue: String,
    val source: String
)

@Serializable
data class StudyBackup(
    val subject: String,
    val sourceMaterial: String,
    val weakTopicsJson: String,
    val difficultyLevel: Int,
    val lastScore: Int?,
    val totalTests: Int
)

@Serializable
data class HistoryBackup(
    val title: String,
    val startedAtEpochMs: Long,
    val durationSec: Int,
    val outcome: String,
    val summary: String,
    val transcriptJson: String
)

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = "RINGO_ENC_V1",
    val saltB64: String,
    val ivB64: String,
    val cipherB64: String
)

object BackupManager {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun encryptPayload(payload: RingoBackupPayload, passphrase: String): String {
        require(passphrase.length >= 4) { "Passphrase must be at least 4 characters" }
        val plain = json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain)
        return json.encodeToString(
            EncryptedBackupEnvelope(
                saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                cipherB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            )
        )
    }

    fun decryptPayload(envelopeJson: String, passphrase: String): RingoBackupPayload {
        val env = json.decodeFromString<EncryptedBackupEnvelope>(envelopeJson)
        require(env.format == "RINGO_ENC_V1") { "Unsupported backup format" }
        val salt = Base64.decode(env.saltB64, Base64.NO_WRAP)
        val iv = Base64.decode(env.ivB64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(env.cipherB64, Base64.NO_WRAP)
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(cipherBytes)
        return json.decodeFromString(String(plain, StandardCharsets.UTF_8))
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65_536, 256)
        val bytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}

fun CallPlanEntity.toBackup() = PlanBackup(title, goal, language, scheduledAtEpochMs, repeatDaily, status, planJson, fallbackScript)
fun TaskItemEntity.toBackup() = TaskBackup(category, title, details, meta, dueAtEpochMs, completed, streakCount)
fun MemoryFactEntity.toBackup() = MemoryBackup(category, factKey, factValue, source)
fun StudyTopicEntity.toBackup() = StudyBackup(subject, sourceMaterial, weakTopicsJson, difficultyLevel, lastScore, totalTests)
fun CallHistoryEntity.toBackup() = HistoryBackup(title, startedAtEpochMs, durationSec, outcome, summary, transcriptJson)
