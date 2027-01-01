package com.example.ringo.call

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.ringo.RingoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime

class CallAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val planId = intent?.getLongExtra(CallScheduler.EXTRA_PLAN_ID, -1L) ?: -1L
        if (planId <= 0L) return
        val app = context.applicationContext as? RingoApp ?: return
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.callScheduler.ensureNotificationChannels()
                val plan = app.container.repo.db.callPlanDao().getById(planId)
                if (plan == null || plan.status == "CANCELLED" || plan.status == "COMPLETED") {
                    return@launch
                }

                // Check Quiet Hours for briefings/retries
                val prefs = app.container.repo.prefs.current()
                if (prefs.quietHoursEnabled && (plan.isBriefing || plan.retryCount > 0)) {
                    val hour = LocalTime.now().hour
                    val inQuiet = if (prefs.quietStartHour <= prefs.quietEndHour) {
                        hour in prefs.quietStartHour until prefs.quietEndHour
                    } else {
                        hour >= prefs.quietStartHour || hour < prefs.quietEndHour
                    }
                    if (inQuiet) {
                        app.container.logger.info("AlarmReceiver", "Deferred call #${plan.id} due to Quiet Hours")
                        val snoozed = plan.copy(
                            scheduledAtEpochMs = System.currentTimeMillis() + 30 * 60_000L,
                            status = "SNOOZED"
                        )
                        app.container.repo.db.callPlanDao().update(snoozed)
                        app.container.callScheduler.schedulePlan(snoozed)
                        return@launch
                    }
                }

                // Refresh adaptive script with latest context just before ringing
                runCatching { app.container.planEngine.refreshPlanBeforeCall(plan) }

                val fullScreenIntent = Intent(context, IncomingCallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(CallScheduler.EXTRA_PLAN_ID, planId)
                }
                val fullScreenPi = PendingIntent.getActivity(
                    context,
                    planId.toInt(),
                    fullScreenIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val answerPi = PendingIntent.getActivity(
                    context,
                    planId.toInt() + 10000,
                    Intent(context, IncomingCallActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(CallScheduler.EXTRA_PLAN_ID, planId)
                        putExtra(CallScheduler.EXTRA_AUTO_ANSWER, true)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val nm = context.getSystemService(NotificationManager::class.java)
                val notif = NotificationCompat.Builder(context, CallScheduler.CHANNEL_CALLS)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Ringo: ${plan.title}")
                    .setContentText(plan.goal.take(90))
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setAutoCancel(true)
                    .setFullScreenIntent(fullScreenPi, true)
                    .addAction(0, "Answer", answerPi)
                    .build()

                nm?.notify(3000 + (planId.toInt() % 500), notif)
                runCatching { context.startActivity(fullScreenIntent) }
            } finally {
                pending.finish()
            }
        }
    }
}
