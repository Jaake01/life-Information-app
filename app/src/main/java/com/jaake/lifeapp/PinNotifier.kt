package com.jaake.lifeapp

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.data.Db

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
                .setContentTitle("📌 ${item.displayTitle}")
                .setContentText(item.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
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

    private fun notifId(id: String) = ("pin:$id").hashCode()
}

class PinRepostReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = PinNotifier.refresh(context)
}
