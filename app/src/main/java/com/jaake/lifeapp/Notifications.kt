package com.jaake.lifeapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object Notifications {
    const val CHANNEL_ALARM = "alarm"
    const val CHANNEL_REMINDER = "reminder"
    const val CHANNEL_PINNED = "pinned"
    const val CHANNEL_SYNC_TEST = "sync_test"
    const val CHANNEL_FEED = "feed"
    const val ID_SYNC_TEST = 2001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarm = NotificationChannel(CHANNEL_ALARM, "鬧鐘", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "鬧鐘類項目：全螢幕、鈴聲響到按停止"
            setSound(
                alarmSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 400, 800)
            setBypassDnd(true)
        }

        val reminder = NotificationChannel(CHANNEL_REMINDER, "提醒", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "任務、行程、記事的提醒"
            enableVibration(true)
        }

        val pinned = NotificationChannel(CHANNEL_PINNED, "釘在通知欄", NotificationManager.IMPORTANCE_LOW).apply {
            description = "釘選的記事常駐在通知欄與鎖定畫面"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }

        val syncTest = NotificationChannel(
            CHANNEL_SYNC_TEST, "同步訊號（測試用）", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "收到 FCM 同步訊號時顯示，用來量延遲；可在設定頁關閉。"
        }

        val feed = NotificationChannel(CHANNEL_FEED, "資訊通知（特價、演唱會）", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "抓到新的特價或演唱會消息時通知（開始當天的提醒走「提醒」頻道）"
            enableVibration(true)
        }

        nm.createNotificationChannels(listOf(alarm, reminder, pinned, syncTest, feed))
    }
}
