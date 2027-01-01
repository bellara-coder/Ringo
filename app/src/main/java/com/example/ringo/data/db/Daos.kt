package com.example.ringo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ApiKeyDao {
    @Query("SELECT * FROM api_keys ORDER BY priorityOrder ASC, id ASC")
    fun observeAll(): Flow<List<ApiKeyEntity>>

    @Query("SELECT * FROM api_keys ORDER BY priorityOrder ASC, id ASC")
    suspend fun getAll(): List<ApiKeyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ApiKeyEntity): Long

    @Update
    suspend fun update(entity: ApiKeyEntity)

    @Query("DELETE FROM api_keys WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CallPlanDao {
    @Query("SELECT * FROM call_plans ORDER BY scheduledAtEpochMs ASC")
    fun observeAll(): Flow<List<CallPlanEntity>>

    @Query("SELECT * FROM call_plans WHERE status IN ('SCHEDULED','SNOOZED') ORDER BY scheduledAtEpochMs ASC")
    fun observeUpcoming(): Flow<List<CallPlanEntity>>

    @Query("SELECT * FROM call_plans WHERE status IN ('SCHEDULED','SNOOZED') ORDER BY scheduledAtEpochMs ASC")
    suspend fun getUpcoming(): List<CallPlanEntity>

    @Query("SELECT * FROM call_plans WHERE status = 'MISSED' ORDER BY scheduledAtEpochMs DESC")
    fun observeMissed(): Flow<List<CallPlanEntity>>

    @Query("SELECT * FROM call_plans WHERE id = :id")
    suspend fun getById(id: Long): CallPlanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CallPlanEntity): Long

    @Update
    suspend fun update(entity: CallPlanEntity)

    @Query("DELETE FROM call_plans WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CallHistoryDao {
    @Query("SELECT * FROM call_history ORDER BY startedAtEpochMs DESC")
    fun observeAll(): Flow<List<CallHistoryEntity>>

    @Query("SELECT * FROM call_history ORDER BY startedAtEpochMs DESC")
    suspend fun getAll(): List<CallHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CallHistoryEntity): Long

    @Query("DELETE FROM call_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM call_history")
    suspend fun deleteAll()
}

@Dao
interface StudyTopicDao {
    @Query("SELECT * FROM study_topics ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<StudyTopicEntity>>

    @Query("SELECT * FROM study_topics WHERE id = :id")
    suspend fun getById(id: Long): StudyTopicEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: StudyTopicEntity): Long

    @Update
    suspend fun update(entity: StudyTopicEntity)

    @Query("DELETE FROM study_topics WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TaskItemDao {
    @Query("SELECT * FROM task_items ORDER BY completed ASC, COALESCE(dueAtEpochMs, 9223372036854775807) ASC, createdAtEpochMs DESC")
    fun observeAll(): Flow<List<TaskItemEntity>>

    @Query("SELECT * FROM task_items ORDER BY createdAtEpochMs DESC")
    suspend fun getAll(): List<TaskItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TaskItemEntity): Long

    @Update
    suspend fun update(entity: TaskItemEntity)

    @Query("DELETE FROM task_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MemoryFactDao {
    @Query("SELECT * FROM memory_facts ORDER BY updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts ORDER BY updatedAtEpochMs DESC")
    suspend fun getAll(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MemoryFactEntity): Long

    @Update
    suspend fun update(entity: MemoryFactEntity)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAll()
}

@Dao
interface WakeCalibrationDao {
    @Query("SELECT * FROM wake_calibrations ORDER BY id ASC")
    fun observeAll(): Flow<List<WakeCalibrationEntity>>

    @Query("SELECT * FROM wake_calibrations ORDER BY id ASC")
    suspend fun getAll(): List<WakeCalibrationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: WakeCalibrationEntity): Long

    @Query("DELETE FROM wake_calibrations")
    suspend fun deleteAll()
}

@Dao
interface DiagnosticLogDao {
    @Query("SELECT * FROM diagnostic_logs ORDER BY timestampEpochMs DESC LIMIT 250")
    fun observeRecent(): Flow<List<DiagnosticLogEntity>>

    @Insert
    suspend fun insert(entity: DiagnosticLogEntity)

    @Query("DELETE FROM diagnostic_logs")
    suspend fun clear()
}
