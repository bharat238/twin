package com.example.twin.platform.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    private const val WORK_NAME = "twin_daily_social_reminder"

    fun scheduleOrCancel(context: Context, enabled: Boolean) {
        val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        TwinNotificationHelper.ensureChannels(context)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<TwinReminderWorker>(
            24L, TimeUnit.HOURS,
            4L, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun enqueueOneTimeForDebug(context: Context) {
        val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
        TwinNotificationHelper.ensureChannels(context)
        val req = androidx.work.OneTimeWorkRequestBuilder<TwinReminderWorker>().build()
        wm.enqueue(req)
    }
}
