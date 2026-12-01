package com.jaake.lifeapp

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.jaake.lifeapp.sync.SyncScheduler

/**
 * 接收 FCM 靜默訊號（data-only message，只帶資料、不自動跳通知）。
 * 收到後排一次同步，並記錄延遲與優先權有沒有被降級。
 */
class SyncMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val now = System.currentTimeMillis()
        val data = message.data
        val type = data["type"] ?: "?"
        val source = data["source"] ?: "?"
        val change = data["change"].orEmpty()
        val sentAt = data["ts"]?.toLongOrNull()
        val latency = sentAt?.let { "%.1f 秒".format((now - it) / 1000.0) } ?: "未知"
        // originalPriority 是送出時的優先權，priority 是實際送達時的；
        // 兩者不同代表 FCM 把高優先權降級了（通常是 APP 太久沒被使用或被省電限制）
        val prio = "${prioName(message.originalPriority)}→${prioName(message.priority)}"

        Store.appendLog(
            this, Store.KEY_FCM_LOG,
            "📩 $type from $source${if (change.isNotEmpty()) "($change)" else ""}，延遲 $latency，優先權 $prio"
        )

        if (Store.prefs(this).getBoolean(Store.KEY_SHOW_SYNC_NOTICE, false)) {
            showTestNotice("收到同步訊號：延遲 $latency", "來源 $source，優先權 $prio")
        }
        if (type == "sync") SyncScheduler.requestSync(this)
        if (type == "feed") {
            FeedNotifier.show(this, data)
            SyncScheduler.requestSync(this)
        }
    }

    override fun onNewToken(token: String) {
        Store.prefs(this).edit().putString(Store.KEY_FCM_TOKEN, token).apply()
        Store.appendLog(this, Store.KEY_FCM_LOG, "取得新的 FCM token")
    }

    private fun showTestNotice(title: String, text: String) {
        Notifications.ensureChannels(this)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, Notifications.CHANNEL_SYNC_TEST)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(Notifications.ID_SYNC_TEST, n)
        } catch (_: SecurityException) {
        }
    }

    private fun prioName(p: Int) = when (p) {
        RemoteMessage.PRIORITY_HIGH -> "高"
        RemoteMessage.PRIORITY_NORMAL -> "一般"
        else -> "未知"
    }
}
