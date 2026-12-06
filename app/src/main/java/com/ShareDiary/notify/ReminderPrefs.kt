package com.ShareDiary.notify

import android.content.Context
import android.content.SharedPreferences

/** 提醒设置的本地副本。通知要在 App 没启动时也能工作，所以不能只依赖云端那份。 */
class ReminderPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("reminder", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    /** 24 小时制 "HH:mm" */
    var time: String
        get() = prefs.getString(KEY_TIME, DEFAULT_TIME) ?: DEFAULT_TIME
        set(value) = prefs.edit().putString(KEY_TIME, value).apply()

    /** 上次真正弹出通知的逻辑日，用来保证「一天最多一条」 */
    var lastShownDate: String
        get() = prefs.getString(KEY_LAST_SHOWN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_SHOWN, value).apply()

    /** 上次排程成功的时刻，供设置页展示「下次提醒」 */
    var nextTriggerAt: Long
        get() = prefs.getLong(KEY_NEXT_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_NEXT_AT, value).apply()

    companion object {
        const val DEFAULT_TIME = "21:00"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TIME = "time"
        private const val KEY_LAST_SHOWN = "last_shown_date"
        private const val KEY_NEXT_AT = "next_trigger_at"
    }
}
