package com.jaake.lifeapp

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Mute

/**
 * 資訊通知的第一次通知：GitHub Actions 抓到新消息 → Apps Script 發 FCM（type=feed）→ 這裡跳通知。
 * 第二次通知（特價開始當天）是 items 裡的一般提醒，由本機鬧鐘負責。
 *
 * 通知上三個按鈕：沒興趣這則、不再通知這個品牌、加入行事曆（已建好行程時改成「查看行程」）。
 */
object FeedNotifier {
    private const val KEY_NOTIFIED = "feed_notified"
    const val EXTRA_FEED_ID = "feed_id"
    const val EXTRA_SCOPE = "scope"
    const val EXTRA_VALUE = "value"
    const val EXTRA_NOTIF_ID = "notif_id"
    const val ACTION_MUTE = "com.jaake.lifeapp.MUTE"

    fun show(context: Context, data: Map<String, String>) {
        val feedId = data["feed_id"].orEmpty()
        if (feedId.isBlank()) return
        // FCM 偶爾會重送，同一則只通知一次
        val notified = Store.stringSet(context, KEY_NOTIFIED)
        if (feedId in notified) return
        Store.putStringSet(context, KEY_NOTIFIED, (notified + feedId).toList().takeLast(300).toSet())

        Notifications.ensureChannels(context)
        val notifId = ("feed:$feedId").hashCode()
        val brand = data["brand"].orEmpty()
        val itemId = data["item_id"].orEmpty()
        val title = data["title"].orEmpty().ifBlank { "🏷 $brand 特價" }
        val body = data["body"].orEmpty()

        val openFeed = PendingIntent.getActivity(
            context, notifId,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_FEED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val calendar = if (itemId.isNotBlank()) {
            "查看行程" to Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_ID, itemId)
        } else {
            // 還沒有日期：打開編輯畫面讓使用者自己選日期
            val f = FeedEntry(id = feedId, title = body.substringAfter('｜'), brand = brand, url = data["url"].orEmpty(),
                price = title.substringAfter("特價", "").trim())
            "加入行事曆" to Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_ADD_FEED, f.toJson().toString())
        }
        val calendarPi = PendingIntent.getActivity(
            context, notifId + 3, calendar.second,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val n = NotificationCompat.Builder(context, Notifications.CHANNEL_FEED)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openFeed)
            .setAutoCancel(true)
            .addAction(0, "沒興趣這則", mutePi(context, notifId, 1, Mute.SCOPE_EVENT, data["dedupe_key"].orEmpty(), feedId))
            .addAction(0, "不再通知$brand", mutePi(context, notifId, 2, Mute.SCOPE_BRAND, brand, feedId))
            .addAction(0, calendar.first, calendarPi)
            .build()
        try {
            context.getSystemService(NotificationManager::class.java).notify(notifId, n)
        } catch (_: SecurityException) {
        }
    }

    private fun mutePi(context: Context, notifId: Int, slot: Int, scope: String, value: String, feedId: String) =
        PendingIntent.getBroadcast(
            context, notifId + slot,
            Intent(context, FeedActionReceiver::class.java)
                .setAction(ACTION_MUTE)
                .putExtra(EXTRA_SCOPE, scope)
                .putExtra(EXTRA_VALUE, value)
                .putExtra(EXTRA_FEED_ID, feedId)
                .putExtra(EXTRA_NOTIF_ID, notifId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

/** 通知上按「沒興趣」：記下來、收掉通知。真正送到試算表是在下一次同步。 */
class FeedActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FeedNotifier.ACTION_MUTE) return
        val scope = intent.getStringExtra(FeedNotifier.EXTRA_SCOPE).orEmpty()
        val value = intent.getStringExtra(FeedNotifier.EXTRA_VALUE).orEmpty()
        val feedId = intent.getStringExtra(FeedNotifier.EXTRA_FEED_ID).orEmpty()
        FeedActions.mute(context, scope, value, feedId)
        context.getSystemService(NotificationManager::class.java)
            .cancel(intent.getIntExtra(FeedNotifier.EXTRA_NOTIF_ID, 0))
        val msg = if (scope == Mute.SCOPE_BRAND) "不再通知「$value」的消息" else "已略過這則"
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
