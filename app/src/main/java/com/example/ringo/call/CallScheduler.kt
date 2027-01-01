package com.example.ringo.call

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.ringo.core.diagnostics.DiagnosticsLogger
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.repo.RingoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class CallScheduler(
    private val context: Context,
    private val repo: RingoRepository,
    private val logger: DiagnosticsLogger
) {
    companion object {
        const val CHANNEL_CALLS = "ringo_calls_channel"
        const val CHANNEL_SERVICE = "ringo_service_channel"
        const val CHANNEL_ALERTS = "ringo_alerts_channel"

        const val EXTRA_PLAN_ID = "extra_plan_id"
        const val EXTRA_IS_TEST_CALL = "extra_is_test_call"
        const val EXTRA_AUTO_ANSWER = "extra_auto_answer"
        const val ACTION_RING_PLAN = "com.example.ringo.ACTION_RING_PLAN"
        const val ACTION_ANSWER_CALL = "com.example.ringo.ACTION_ANSWER_CALL"
        const val ACTION_DECLINE_CALL = "com.example.ringo.ACTION_DECLINE_CALL"
        const val ACTION_SNOOZE_CALL = "com.example.ringo.ACTION_SNOOZE_CALL"

        private const val BRIEFING_REQ_OFFSET = 900_000
    }

    fun ensureNotificationChannels() {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val callChannel = NotificationChannel(
            CHANNEL_CALLS,
            context.getString(R.string.call_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.call_notification_channel_desc)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            enableVibration(true)
        }
        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            context.getString(R.string.service_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.service_notification_channel_desc)
        }
        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.alerts_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.alerts_notification_channel_desc)
        }
        nm.createNotificationChannels(listOf(callChannel, serviceChannel, alertsChannel))
    }

    fun canScheduleExactAlarms(): Boolean {
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
    }

    fun schedulePlan(plan: CallPlanEntity) {
        if (plan.status !in listOf("SCHEDULED", "SNOOZED")) return
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerMs = plan.scheduledAtEpochMs.coerceAtLeast(System.currentTimeMillis() + 2_000L)

        val pi = buildAlarmPendingIntent(plan.id)
        val showPi = PendingIntent.getActivity(
            context,
            plan.id.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (canScheduleExactAlarms()) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMs, showPi), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
            logger.info("Scheduler", "Scheduled call #${plan.id} '${plan.title}' at $triggerMs")
        } catch (se: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            logger.warn("Scheduler", "Exact alarm denied; used inexact alarm for #${plan.id}")
        }
    }

    fun cancelPlan(planId: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(buildAlarmPendingIntent(planId))
    }

    suspend fun scheduleDailyBriefingIfEnabled() {
        val prefs = repo.prefs.current()
        val existing = repo.db.callPlanDao().getUpcoming().firstOrNull { it.isBriefing }
        if (!prefs.dailyBriefingEnabled) {
            existing?.let {
                cancelPlan(it.id)
                repo.db.callPlanDao().update(it.copy(status = "CANCELLED"))
            }
            return
        }
        val zone = ZoneId.systemDefault()
        val targetTime = LocalTime.of(prefs.dailyBriefingHour.coerceIn(0, 23), prefs.dailyBriefingMinute.coerceIn(0, 59))
        var targetDateTime = LocalDate.now(zone).atTime(targetTime).atZone(zone)
        if (targetDateTime.toInstant().toEpochMilli() <= System.currentTimeMillis() + 5_000L) {
            targetDateTime = targetDateTime.plusDays(1)
        }
        val triggerMs = targetDateTime.toInstant().toEpochMilli()
        val plan = if (existing != null) {
            existing.copy(scheduledAtEpochMs = triggerMs, repeatDaily = true, status = "SCHEDULED", updatedAtEpochMs = System.currentTimeMillis())
        } else {
            CallPlanEntity(
                title = "Daily Briefing",
                goal = "Review today's tasks, calendar events, pending items, and yesterday's unfinished work.",
                language = prefs.aiLanguage,
                scheduledAtEpochMs = triggerMs,
                repeatDaily = true,
                status = "SCHEDULED",
                planJson = """{"type":"daily_briefing"}""",
                fallbackScript = "Good morning! Here is your Ringo daily briefing. Open the app to review today's tasks and calendar.",
                maxRetries = prefs.retryMaxAttempts,
                retryIntervalMinutes = prefs.retryIntervalMinutes,
                isBriefing = true
            )
        }
        val savedId = repo.db.callPlanDao().insert(plan)
        schedulePlan(plan.copy(id = savedId))
    }

    suspend fun restoreAllAfterBootOrTimeChange(): Int = withContext(Dispatchers.IO) {
        ensureNotificationChannels()
        val now = System.currentTimeMillis()
        val upcoming = repo.db.callPlanDao().getUpcoming()
        var missedCount = 0

        for (plan in upcoming) {
            if (plan.scheduledAtEpochMs < now - 90_000L) {
                missedCount++
                repo.db.callHistoryDao().insert(
                    CallHistoryEntity(
                        planId = plan.id,
                        title = plan.title,
                        startedAtEpochMs = plan.scheduledAtEpochMs,
                        durationSec = 0,
                        outcome = "MISSED",
                        summary = "Missed while device was powered off or unavailable.",
                        transcriptJson = "[]"
                    )
                )
                if (plan.repeatDaily) {
                    val nextDayMs = advanceOneDay(plan.scheduledAtEpochMs)
                    val nextPlan = plan.copy(scheduledAtEpochMs = nextDayMs, retryCount = 0, status = "SCHEDULED", updatedAtEpochMs = now)
                    repo.db.callPlanDao().update(nextPlan)
                    schedulePlan(nextPlan)
                } else {
                    repo.db.callPlanDao().update(plan.copy(status = "MISSED", updatedAtEpochMs = now))
                }
            } else {
                schedulePlan(plan)
            }
        }
        scheduleDailyBriefingIfEnabled()
        if (missedCount > 0) {
            postMissedCallsNotification(missedCount)
        }
        logger.info("Scheduler", "Restored ${upcoming.size} schedules; missed=$missedCount")
        missedCount
    }

    fun postMissedCallsNotification(count: Int) {
        ensureNotificationChannels()
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val pi = PendingIntent.getActivity(
            context,
            888,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ringo: $count missed call(s)")
            .setContentText("Tap to review calls scheduled while phone was off or missed.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(4001, notif)
    }

    fun postFailoverNotification(fromLabel: String, toLabel: String, reason: String) {
        ensureNotificationChannels()
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ringo API Failover: $fromLabel → $toLabel")
            .setContentText(reason)
            .setAutoCancel(true)
            .build()
        nm.notify(4002, notif)
    }

    private fun buildAlarmPendingIntent(planId: Long): PendingIntent {
        val intent = Intent(context, CallAlarmReceiver::class.java).apply {
            action = ACTION_RING_PLAN
            putExtra(EXTRA_PLAN_ID, planId)
        }
        return PendingIntent.getBroadcast(
            context,
            (planId.toInt() and 0x7FFFFFFF),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun advanceOneDay(epochMs: Long): Long {
        val zone = ZoneId.systemDefault()
        var zdt = Instant.ofEpochMilli(epochMs).atZone(zone).plusDays(1)
        val now = System.currentTimeMillis()
        while (zdt.toInstant().toEpochMilli() <= now + 10_000L) {
            zdt = zdt.plusDays(1)
        }
        return zdt.toInstant().toEpochMilli()
    }
}
