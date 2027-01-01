package com.example.ringo.tasks

import android.app.NotificationManager
import android.content.Context
import android.location.Location
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.ringo.RingoApp
import com.example.ringo.call.CallScheduler
import java.util.concurrent.TimeUnit

class LocationReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RingoApp ?: return Result.success()
        val prefs = app.container.repo.prefs.current()
        if (!prefs.sourceLocation) return Result.success()

        val coords = app.container.taskExecutor.getLastKnownLocation() ?: return Result.success()
        val tasks = app.container.repo.db.taskItemDao().getAll()
            .filter { !it.completed && it.latitude != null && it.longitude != null }

        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        for (task in tasks) {
            val out = FloatArray(1)
            Location.distanceBetween(coords.first, coords.second, task.latitude!!, task.longitude!!, out)
            if (out[0] <= task.radiusMeters) {
                val notif = NotificationCompat.Builder(applicationContext, CallScheduler.CHANNEL_ALERTS)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Ringo Location Reminder")
                    .setContentText("${task.title} (${task.locationLabel ?: "Nearby"})")
                    .setAutoCancel(true)
                    .build()
                nm?.notify(7000 + task.id.toInt(), notif)
            }
        }
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            val req = PeriodicWorkRequestBuilder<LocationReminderWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "ringo_location_reminders",
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
