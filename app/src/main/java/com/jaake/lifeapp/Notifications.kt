package com.jaake.lifeapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object Notifications {
    const val CHANNEL_ALARM = "alarm"
    const val CHANNEL_SYNC_TEST = "sync_test"
    const val ID_ALARM = 1001
    const val ID_SYNC_TEST = 2001

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alarm = NotificationChannel(CHANNEL_ALARM, "鬧鐘", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "準時響的鬧鐘與提醒"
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

        val syncTest = NotificationChannel(
            CHANNEL_SYNC_TEST, "同步訊號（測試用）", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "第 0 階段測試：收到 FCM 同步訊號時顯示，用來量延遲。正式版不會有。"
        }

        nm.createNotificationChannels(listOf(alarm, syncTest))
    }
}
