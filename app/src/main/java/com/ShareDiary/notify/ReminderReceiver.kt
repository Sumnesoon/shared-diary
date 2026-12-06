package com.ShareDiary.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 闹钟到点：弹通知，并立刻排下一天。
 *
 * 这里不联网、不查数据库，所以 App 被划掉、WebView 没启动也能正常弹。
 * 「今天已经提醒过」用本地日期键判重，保证一天最多一条。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderScheduler.ACTION_REMIND) return

        val prefs = ReminderPrefs(context)
        // 到点前用户可能已经关掉了开关
        if (!prefs.enabled) return

        val today = LogicalDateKey.of()
        if (prefs.lastShownDate != today) {
            NotificationHelper.showDaily(context, today)
            prefs.lastShownDate = today
        }

        // 无论本次是否因去重跳过，都要把明天排上；否则一次异常就再也不响
        ReminderScheduler.schedule(context, prefs.time)
    }
}
