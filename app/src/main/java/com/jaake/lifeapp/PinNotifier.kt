package com.jaake.lifeapp

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Times

/**
 * 「釘在通知欄」：每筆釘選的資料一則常駐通知（ongoing），鎖定畫面也看得到。
 * Android 14 起使用者仍可滑掉常駐通知，所以滑掉時會自動再貼回去；
 * 要取消請在 APP 裡關掉釘選。
 */
object PinNotifier {
    private const val KEY_POSTED = "pinned_posted"

    fun refresh(context: Context) {
        Notifications.ensureChannels(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        val pinned = Db.get(context).all().map { it.item }.filter { it.pinned && !it.deleted }
        val posted = HashSet<String>()
        for (item in pinned) {
            val notifId = notifId(item.id)
            val text = bodyText(item)
            val open = PendingIntent.getActivity(
                context, notifId,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ID, item.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val repost = PendingIntent.getBroadcast(
                context, notifId, Intent(context, PinRepostReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, Notifications.CHANNEL_PINNED)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF1F6F6B.toInt())
                .setContentTitle(item.displayTitle)
                .setContentText(text.lineSequence().first())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setVisibility(if (AppPrefs.current.hideOnLockScreen) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setDeleteIntent(repost)
                .build()
            try {
                nm.notify(notifId, n)
                posted += item.id
            } catch (_: SecurityException) {
            }
        }
        (Store.stringSet(context, KEY_POSTED) - posted).forEach { nm.cancel(notifId(it)) }
        Store.putStringSet(context, KEY_POSTED, posted)
    }

    /** 行程、任務顯示時間；記事顯示內容，清單只列還沒勾的 */
    private fun bodyText(item: Item): String {
        val time = item.anchor?.takeIf { item.repeat.isBlank() }?.let { Times.display(it, item.allDay) }
        val body = Checklist.parse(item.body).filter { it.checked != true }
            .joinToString("\n") { if (it.checked == null) it.text else "☐ ${it.text}" }.trim()
        return listOfNotNull(time, body.takeIf { it.isNotBlank() && it != item.displayTitle }).joinToString("\n")
    }

    private fun notifId(id: String) = ("pin:$id").hashCode()
}

class PinRepostReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppPrefs.load(context)
        PinNotifier.refresh(context)
    }
}
