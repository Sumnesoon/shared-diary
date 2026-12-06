package com.ShareDiary.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 兜底巡检：每 12 小时看一次「闹钟还在不在 / 今天该发但没发」。
 *
 * 精确闹钟可能被系统省电策略丢掉，国产 ROM 也会清理后台闹钟。
 * 单靠 AlarmManager 一旦丢一次就再也不响，所以用 WorkManager 做补位：
 * 如果今天已经过了设定时间且还没提醒过，就补一条，并把明天的闹钟重新排上。
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = ReminderPrefs(applicationContext)
        if (!prefs.enabled) return Result.success()

        ReminderScheduler.restore(applicationContext)

        val today = LogicalDateKey.of()
        val nowMinutes = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val target = ReminderScheduler.parseTime(prefs.time)?.let { it.first * 60 + it.second } ?: (21 * 60)

        val missed = prefs.lastShownDate != today && nowMinutes >= target
        if (missed) {
            NotificationHelper.showDaily(applicationContext, today)
            prefs.lastShownDate = today
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "diary-reminder-watchdog"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReminderWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                .build()
            runCatching {
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
            }
        }

        fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME) }
        }
    }
}
