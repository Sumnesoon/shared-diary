package com.ShareDiary.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 开机 / 应用更新 / 改系统时间 / 改时区后重建闹钟。
 *
 * 这些事件都会让已有的 AlarmManager 闹钟失效或错位：
 *  - 重启会清空全部闹钟
 *  - 应用更新会重置 PendingIntent
 *  - 改时间/时区会让「绝对时刻」不再对应本地 21:00
 * 所以必须重新登记，否则提醒会静默消失。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> ReminderScheduler.restore(context)
        }
    }
}
