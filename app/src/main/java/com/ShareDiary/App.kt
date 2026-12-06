package com.ShareDiary

import android.app.Application
import com.ShareDiary.notify.NotificationHelper
import com.ShareDiary.notify.ReminderScheduler
import com.ShareDiary.notify.ReminderWorker

/**
 * 应用入口：只做三件与「不打开界面也要能用」相关的事。
 *  - 建通知渠道（必须在使用前存在，否则通知会被静默丢弃）
 *  - 恢复每日闹钟（进程被重启后仍要有提醒）
 *  - 登记兜底巡检任务（AlarmManager 被系统清掉时补位）
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
        ReminderScheduler.restore(this)
        ReminderWorker.enqueue(this)
    }
}
