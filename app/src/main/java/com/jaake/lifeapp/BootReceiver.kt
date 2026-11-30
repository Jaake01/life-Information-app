package com.jaake.lifeapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 重開機、APP 更新、精準鬧鐘權限變更後，系統會清掉已排的鬧鐘，這裡把它排回去。
 * 小米手機要先開「自啟動」才收得到開機廣播。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val at = Store.alarmAt(context)
        val now = System.currentTimeMillis()
        val label = when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> "開機（未解鎖）"
            Intent.ACTION_BOOT_COMPLETED -> "開機"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "APP 更新"
            else -> "權限變更"
        }
        when {
            at == 0L -> Store.appendLog(context, Store.KEY_ALARM_LOG, "$label：沒有待排的鬧鐘")
            at > now -> AlarmScheduler.schedule(context, at, "$label 後重排")
            else -> {
                Store.appendLog(
                    context, Store.KEY_ALARM_LOG,
                    "❌ $label：鬧鐘 ${Store.fmt(at)} 在關機期間錯過了"
                )
                Store.setAlarmAt(context, 0L)
            }
        }
    }
}
