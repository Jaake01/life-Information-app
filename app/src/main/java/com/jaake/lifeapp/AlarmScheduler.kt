package com.jaake.lifeapp

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * 用 AlarmManager.setAlarmClock() 排精準鬧鐘。
 * setAlarmClock 是系統認定的「使用者鬧鐘」，Doze（休眠省電模式）下也會準時觸發，
 * 狀態列會出現鬧鐘圖示。
 */
object AlarmScheduler {
    const val EXTRA_SCHEDULED_AT = "scheduled_at"
    private const val REQ_ALARM = 1
    private const val REQ_SHOW = 2

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    fun schedule(context: Context, at: Long, reason: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        val operation = operationIntent(context, at)

        if (canScheduleExact(context)) {
            val show = PendingIntent.getActivity(
                context, REQ_SHOW,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), operation)
            Store.appendLog(context, Store.KEY_ALARM_LOG, "排定 ${Store.fmt(at)}（$reason）")
        } else {
            // 沒有精準鬧鐘權限時的退路：可能延遲，紀錄裡會標出來
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
            Store.appendLog(
                context, Store.KEY_ALARM_LOG,
                "⚠ 沒有精準鬧鐘權限，改用非精準排程 ${Store.fmt(at)}（$reason）"
            )
        }
        Store.setAlarmAt(context, at)
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(operationIntent(context, 0L))
        Store.setAlarmAt(context, 0L)
        Store.appendLog(context, Store.KEY_ALARM_LOG, "已取消鬧鐘")
    }

    private fun operationIntent(context: Context, at: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_ALARM,
            Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_SCHEDULED_AT, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
