package com.example.ringo.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ApiKeyEntity::class,
        CallPlanEntity::class,
        CallHistoryEntity::class,
        StudyTopicEntity::class,
        TaskItemEntity::class,
        MemoryFactEntity::class,
        WakeCalibrationEntity::class,
        DiagnosticLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class RingoDatabase : RoomDatabase() {
    abstract fun apiKeyDao(): ApiKeyDao
    abstract fun callPlanDao(): CallPlanDao
    abstract fun callHistoryDao(): CallHistoryDao
    abstract fun studyTopicDao(): StudyTopicDao
    abstract fun taskItemDao(): TaskItemDao
    abstract fun memoryFactDao(): MemoryFactDao
    abstract fun wakeCalibrationDao(): WakeCalibrationDao
    abstract fun diagnosticLogDao(): DiagnosticLogDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE call_plans ADD COLUMN cachedAudioPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE call_plans ADD COLUMN audioStatus TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE call_history ADD COLUMN discoveredTasksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE call_history ADD COLUMN studyScore INTEGER")
            }
        }

        @Volatile
        private var INSTANCE: RingoDatabase? = null

        fun getInstance(context: Context): RingoDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RingoDatabase::class.java,
                    "ringo_database.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
