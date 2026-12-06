package com.ShareDiary.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ShareDiary.R

/**
 * 通知的展示层：只做「建渠道 + 发一条通知」，不参与调度。
 * 文案沿用网页版现有基线，不做加压式表达。
 */
object NotificationHelper {

    const val CHANNEL_ID = "diary-reminder"
    const val NOTIF_ID_DAILY = 1001
    const val NOTIF_ID_TEST = 1002

    private const val TITLE = "该写今天的日记了"
    private const val BODY = "今天的日记还空着，用十分钟记一句也好。"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(CHANNEL_ID, "每日写作提醒", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "到点提醒你写今天的日记"
            setShowBadge(true)
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    /** 每日提醒。稳定 ID：同一天重复触发只更新这一条，不会在通知栏堆一叠。 */
    fun showDaily(context: Context, date: String) {
        ensureChannel(context)
        val open = ReminderScheduler.openAppIntent(context, date)
        val dismiss = ReminderScheduler.dismissIntent(context, date)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(TITLE)
            .setContentText(BODY)
            .setStyle(NotificationCompat.BigTextStyle().bigText(BODY))
            .setContentIntent(open)
            .addAction(0, "现在写一句", open)
            .addAction(0, "今天不提醒", dismiss)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()

        runCatching {
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                NotificationManagerCompat.from(context).notify(NOTIF_ID_DAILY, notification)
            }
        }
    }

    /** 设置页的「发送一条测试通知」：固定 ID 1002，不写「今天已提醒」标记。 */
    fun showTest(context: Context) {
        ensureChannel(context)
        val date = LogicalDateKey.of()
        val open = ReminderScheduler.openAppIntent(context, date)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(TITLE)
            .setContentText("这是一条测试通知，到点时会这样提醒你。")
            .setStyle(NotificationCompat.BigTextStyle().bigText("这是一条测试通知，到点时会这样提醒你。"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching {
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                NotificationManagerCompat.from(context).notify(NOTIF_ID_TEST, notification)
            }
        }
    }

    fun cancelDaily(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID_DAILY) }
    }

    fun notificationsEnabled(context: Context): Boolean =
        runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)
}
