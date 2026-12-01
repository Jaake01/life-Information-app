package com.jaake.lifeapp.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.AlarmActivity
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.Notifications
import com.jaake.lifeapp.R
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule

/** 提醒時間到：鬧鐘類跳全螢幕並持續響鈴；其他類別跳一般提醒通知。之後排下一次。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val id = intent.getStringExtra(ReminderScheduler.EXTRA_ID) ?: intent.data?.lastPathSegment ?: return
        val scheduled = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, now)
        val item = Db.get(context).get(id)?.item
        if (item == null || item.deleted) {
            ReminderScheduler.rescheduleAll(context)
            return
        }
        val diffSec = (now - scheduled) / 1000.0
        Store.appendLog(
            context, Store.KEY_ALARM_LOG,
            "🔔 ${item.displayTitle}：排定 ${Store.fmt(scheduled)}，誤差 ${"%+.1f".format(diffSec)} 秒" +
                if (kotlin.math.abs(diffSec) > 60) "  ❌ 超過 1 分鐘" else ""
        )

        Notifications.ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val notifId = ("remind:$id").hashCode()
        val repeatLabel = RRule.parse(item.repeat)?.label()?.let { "（$it）" }.orEmpty()
        val text = item.body.ifBlank { Store.fmt(scheduled) } + repeatLabel

        val notification = if (item.type == Item.TYPE_ALARM) {
            val fullScreen = PendingIntent.getActivity(
                context, notifId,
                Intent(context, AlarmActivity::class.java)
                    .putExtra(AlarmActivity.EXTRA_TITLE, item.displayTitle)
                    .putExtra(AlarmActivity.EXTRA_NOTIFICATION_ID, notifId)
                    .putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduled)
                    .putExtra(AlarmActivity.EXTRA_FIRED_AT, now)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Builder(context, Notifications.CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("⏰ ${item.displayTitle}")
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setFullScreenIntent(fullScreen, true)
                .setContentIntent(fullScreen)
                .setOngoing(true)
                .build()
                .also { it.flags = it.flags or Notification.FLAG_INSISTENT }
        } else {
            val open = PendingIntent.getActivity(
                context, notifId,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Builder(context, Notifications.CHANNEL_REMINDER)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(item.displayTitle)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        }
        try {
            nm.notify(notifId, notification)
        } catch (e: SecurityException) {
            Store.appendLog(context, Store.KEY_ALARM_LOG, "⚠ 無法顯示通知：沒有通知權限")
        }
        ReminderScheduler.rescheduleAll(context)
    }
}
