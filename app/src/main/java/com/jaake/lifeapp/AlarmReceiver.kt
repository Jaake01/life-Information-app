package com.jaake.lifeapp

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/** 鬧鐘時間到：記下實際觸發時間與誤差，然後跳出全螢幕鬧鐘。 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val scheduled = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
            .takeIf { it > 0 } ?: Store.alarmAt(context)
        val diffSec = (now - scheduled) / 1000.0

        Store.appendLog(
            context, Store.KEY_ALARM_LOG,
            "🔔 響了：排定 ${Store.fmt(scheduled)}，誤差 ${"%+.1f".format(diffSec)} 秒" +
                if (kotlin.math.abs(diffSec) > 60) "  ❌ 超過 1 分鐘" else "  ✅"
        )
        Store.setAlarmAt(context, 0L)

        Notifications.ensureChannels(context)
        val fullScreen = PendingIntent.getActivity(
            context, 0,
            Intent(context, AlarmActivity::class.java)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, scheduled)
                .putExtra(AlarmActivity.EXTRA_FIRED_AT, now)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, Notifications.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("測試鬧鐘")
            .setContentText("排定 ${Store.fmt(scheduled)}，誤差 ${"%+.1f".format(diffSec)} 秒")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setOngoing(true)
            .build()
        notification.flags = notification.flags or Notification.FLAG_INSISTENT // 鈴聲持續響到按停止

        try {
            context.getSystemService(NotificationManager::class.java)
                .notify(Notifications.ID_ALARM, notification)
        } catch (e: SecurityException) {
            Store.appendLog(context, Store.KEY_ALARM_LOG, "⚠ 無法顯示通知：沒有通知權限")
        }
    }
}
