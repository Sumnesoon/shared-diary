package com.ShareDiary.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ShareDiary.MainActivity
import java.util.Calendar

/**
 * 每日提醒的调度器。
 *
 * 只负责一件事：把「下一个到点时刻」交给系统闹钟。
 * 到点后由 ReminderReceiver 弹通知并立刻排下一天 —— 不用 setRepeating，
 * 因为 Doze 下重复闹钟会被打散甚至丢弃。
 */
object ReminderScheduler {

    const val ACTION_REMIND = "com.ShareDiary.action.REMIND"
    const val ACTION_DISMISS = "com.ShareDiary.action.DISMISS_TODAY"
    const val EXTRA_OPEN = "open"
    const val EXTRA_DATE = "date"

    private const val REQ_ALARM = 3001
    private const val REQ_OPEN = 3002

    fun schedule(context: Context, time: String): Long {
        val prefs = ReminderPrefs(context)
        val at = nextTriggerMillis(time)
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return 0L
        val pi = alarmIntent(context)

        // Android 12+ 用户可能撤销「精确闹钟」权限；撤销后退回不精确但一定能响的窗口闹钟。
        val exact = if (Build.VERSION.SDK_INT >= 31) {
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        } else true

        runCatching {
            if (Build.VERSION.SDK_INT >= 23) {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }.onFailure { return 0L }

        prefs.nextTriggerAt = at
        return at
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(alarmIntent(context)) }
        ReminderPrefs(context).nextTriggerAt = 0L
    }

    /** 开机 / 更新 / 改时间 / 改时区后重建闹钟。 */
    fun restore(context: Context) {
        val prefs = ReminderPrefs(context)
        if (prefs.enabled) schedule(context, prefs.time) else cancel(context)
    }

    fun isExactAlarmAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
    }

    /** 今天该时刻若已过，就排到明天；保证保存设置的瞬间不会立刻弹一条。 */
    fun nextTriggerMillis(time: String): Long {
        val parsed = parseTime(time) ?: parseTime(ReminderPrefs.DEFAULT_TIME)!!
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, parsed.first)
            set(Calendar.MINUTE, parsed.second)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun parseTime(time: String): Pair<Int, Int>? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").find(time.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return h to min
    }

    fun label(millis: Long): String {
        if (millis <= 0L) return "未排程"
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val h = cal.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val m = cal.get(Calendar.MINUTE).toString().padStart(2, '0')
        val today = LogicalDateKey.of()
        val thatDay = LogicalDateKey.ofMillis(millis)
        return when (thatDay) {
            today -> "今天 $h:$m"
            LogicalDateKey.ofMillis(System.currentTimeMillis() + 86_400_000L) -> "明天 $h:$m"
            else -> "$thatDay $h:$m"
        }
    }

    fun alarmIntent(context: Context): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, REQ_ALARM, i, flags)
    }

    /** 点击通知：打开 App 并请求定位到指定日期 */
    fun openAppIntent(context: Context, date: String): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN, "write")
            putExtra(EXTRA_DATE, date)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, REQ_OPEN, i, flags)
    }

    fun dismissIntent(context: Context, date: String): PendingIntent {
        val i = Intent(context, DismissReceiver::class.java)
            .setAction(ACTION_DISMISS)
            .putExtra(EXTRA_DATE, date)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, REQ_OPEN + 1, i, flags)
    }
}

/** 只算日期键，避免调度器依赖数据层。 */
object LogicalDateKey {
    fun of(): String = ofMillis(System.currentTimeMillis())

    fun ofMillis(millis: Long): String {
        val shifted = java.util.Date(millis - 4 * 3_600_000L)
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(shifted)
    }
}
