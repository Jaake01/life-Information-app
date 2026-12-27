package com.jaake.lifeapp

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.FeedEntry
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo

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
        // FCM 偶爾會重送，同一則只通知一次。用時間排序，記錄太多時先丟最舊的
        val notified = Store.longMap(context, KEY_NOTIFIED)
        if (feedId in notified) return
        Store.putLongMap(
            context, KEY_NOTIFIED,
            (notified + (feedId to System.currentTimeMillis())).entries.sortedByDescending { it.value }.take(300).associate { it.key to it.value },
        )

        val f = FeedEntry(
            id = feedId, dedupeKey = data["dedupe_key"].orEmpty(), brand = data["brand"].orEmpty(), url = data["url"].orEmpty(),
            title = data["body"].orEmpty().substringAfter('｜'), price = data["title"].orEmpty().substringAfter("特價", "").trim(),
        )
        // 剛按了沒興趣、還沒同步上去時又抓到同一則：不要再吵
        if (Db.get(context).mutes().any { it.matches(f) }) return

        Notifications.ensureChannels(context)
        val notifId = notifId(feedId)
        val itemId = data["item_id"].orEmpty()
        val body = data["body"].orEmpty()
        fun activity(slot: Int, intent: Intent) =
            PendingIntent.getActivity(context, notifId + slot, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val main = { Intent(context, MainActivity::class.java) }

        val calendar = if (itemId.isNotBlank()) "查看行程" to main().putExtra(MainActivity.EXTRA_OPEN_ID, itemId)
        // 還沒有日期：打開編輯畫面讓使用者自己選日期
        else "加入行事曆" to main().putExtra(MainActivity.EXTRA_ADD_FEED, f.toJson().toString())

        val n = NotificationCompat.Builder(context, Notifications.CHANNEL_FEED)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1F6F6B.toInt())
            .setContentTitle(data["title"].orEmpty().removePrefix("🏷").trim().ifBlank { "${f.brand} 特價" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // 公開的新聞，不受「鎖定畫面隱藏內容」影響
            .setContentIntent(activity(0, main().putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_FEED)))
            .setAutoCancel(true)
            .addAction(0, "沒興趣這則", mutePi(context, notifId, 1, Mute.SCOPE_EVENT, f.dedupeKey, feedId))
            .addAction(0, "不再通知${f.brand}", mutePi(context, notifId, 2, Mute.SCOPE_BRAND, f.brand, feedId))
            .addAction(0, calendar.first, activity(3, calendar.second.putExtra(EXTRA_NOTIF_ID, notifId)))
            .build()
        try {
            context.getSystemService(NotificationManager::class.java).notify(notifId, n)
        } catch (_: SecurityException) {
        }
    }

    fun notifId(feedId: String) = "feed:$feedId".hashCode()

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
        AppPrefs.load(context)
        context.getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra(FeedNotifier.EXTRA_NOTIF_ID, 0))
        Toast.makeText(context, if (scope == Mute.SCOPE_BRAND) "不再通知「$value」" else "已略過這則", Toast.LENGTH_SHORT).show()
        val app = context.applicationContext
        val pending = goAsync()
        Repo.background {
            try {
                FeedActions.muteNow(app, scope, value, feedId)
            } finally {
                pending.finish()
            }
        }
    }
}
