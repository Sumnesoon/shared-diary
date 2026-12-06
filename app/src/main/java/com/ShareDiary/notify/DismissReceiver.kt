package com.ShareDiary.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 通知上的「今天不提醒」：收起通知，并把今天标记为已提醒，不再补发。 */
class DismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ReminderScheduler.ACTION_DISMISS) return
        val date = intent.getStringExtra(ReminderScheduler.EXTRA_DATE) ?: LogicalDateKey.of()
        ReminderPrefs(context).lastShownDate = date
        NotificationHelper.cancelDaily(context)
    }
}
