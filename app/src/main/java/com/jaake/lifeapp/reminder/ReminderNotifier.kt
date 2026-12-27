package com.jaake.lifeapp.reminder

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.AlarmActivity
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.Notifications
import com.jaake.lifeapp.R
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant

/** 一個正在響的鬧鐘 */
data class Ringing(val id: String, val title: String, val body: String, val scheduledAt: Long)

object ReminderNotifier {
    private val _ringing = MutableStateFlow<List<Ringing>>(emptyList())

    /** 正在響的鬧鐘。鬧鐘畫面看這個決定顯示什麼；從通知按停止時畫面也會跟著關。 */
    val ringing: StateFlow<List<Ringing>> = _ringing

    fun addRinging(r: Ringing) = _ringing.update { list -> list.filter { it.id != r.id } + r }

    fun notificationId(id: String) = ("remind:$id").hashCode()

    fun dismiss(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
        _ringing.update { list -> list.filter { it.id != id } }
    }

    /** @param missed 補發：關機或被系統擋住而沒響到的提醒，只跳一般通知，不響鈴 */
    fun show(context: Context, item: Item, scheduledAt: Long, missed: Boolean = false) {
        Notifications.ensureChannels(context)
        val at = Instant.ofEpochMilli(scheduledAt).atZone(Times.zone)
        val body = Checklist.parse(item.body).joinToString("\n") { l ->
            when (l.checked) { null -> l.text; true -> "☑ ${l.text}"; false -> "☐ ${l.text}" }
        }.trim()
        val info = buildList {
            if (missed) add("錯過的提醒，原定 ${Times.display(at)}")
            else if (item.type == Item.TYPE_EVENT) item.start?.let { s ->
                // 重複行程的 start 是第一次的時間，只有單次行程才顯示完整日期
                add(if (item.repeat.isBlank()) "${Times.display(s, item.allDay)} 開始" else if (item.allDay) "整天" else "${Times.time(s)} 開始")
            }
            RRule.parse(item.repeat)?.let { add(it.label()) }
        }.joinToString("・")
        val text = listOf(info, body).filter { it.isNotBlank() }.joinToString("\n").ifBlank { Times.display(at) }

        val visibility = if (AppPrefs.current.hideOnLockScreen) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC
        val ring = item.type == Item.TYPE_ALARM && !missed
        val b = NotificationCompat.Builder(context, if (ring) Notifications.CHANNEL_ALARM else Notifications.CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(BRAND)
            .setContentTitle(item.displayTitle)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(visibility)
            .setWhen(scheduledAt)
            .setShowWhen(true)

        val snoozeLabel = "${AppPrefs.current.snoozeMinutes} 分鐘後再提醒"
        if (ring) {
            addRinging(Ringing(item.id, item.displayTitle, text.takeIf { info.isNotBlank() || body.isNotBlank() }.orEmpty(), scheduledAt))
            val full = PendingIntent.getActivity(
                context, notificationId(item.id),
                AlarmActivity.intent(context, item.id, item.displayTitle, body, scheduledAt),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(full, true)
                .setContentIntent(full)
                .setOngoing(true)
                .addAction(0, "停止", action(context, item.id, ReminderActionReceiver.ACTION_STOP))
                .addAction(0, snoozeLabel, action(context, item.id, ReminderActionReceiver.ACTION_SNOOZE))
        } else {
            val open = PendingIntent.getActivity(
                context, notificationId(item.id),
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ID, item.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
            if (item.type == Item.TYPE_TASK) b.addAction(0, "完成", action(context, item.id, ReminderActionReceiver.ACTION_DONE))
            b.addAction(0, snoozeLabel, action(context, item.id, ReminderActionReceiver.ACTION_SNOOZE))
        }
        // FLAG_INSISTENT：鈴聲重複播放，直到按停止
        val n = b.build().also { if (ring) it.flags = it.flags or Notification.FLAG_INSISTENT }
        try {
            context.getSystemService(NotificationManager::class.java).notify(notificationId(item.id), n)
        } catch (e: SecurityException) {
            Store.appendLog(context, Store.KEY_ALARM_LOG, "⚠ 無法顯示通知：沒有通知權限")
        }
    }

    private fun action(context: Context, id: String, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ReminderActionReceiver::class.java).setAction(action).setData(Uri.parse("lifeapp://remind/$id")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private const val BRAND = 0xFF1F6F6B.toInt()
}
