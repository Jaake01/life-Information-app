package com.jaake.lifeapp

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.sync.SyncScheduler
import com.jaake.lifeapp.widget.TodayWidget

/**
 * 重開機、APP 更新、精準鬧鐘權限變更後，系統會清掉已排的鬧鐘，這裡全部重排，
 * 並補發關機期間錯過的提醒。手動調時間或換時區也要重排。
 * 小米手機要先開「自啟動」才收得到開機廣播。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val label = when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> "開機（未解鎖）"
            Intent.ACTION_BOOT_COMPLETED -> "開機"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "APP 更新"
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> "系統時間變更"
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> "權限變更"
            else -> return
        }
        AppPrefs.load(context)
        val booted = action == Intent.ACTION_LOCKED_BOOT_COMPLETED || action == Intent.ACTION_BOOT_COMPLETED
        ReminderScheduler.rescheduleAll(context, afterBoot = booted)
        TodayWidget.refresh(context)
        PinNotifier.refresh(context)
        Store.appendLog(context, Store.KEY_ALARM_LOG, "$label：已重排所有提醒")
        // WorkManager 需要解鎖後的儲存空間，未解鎖時先不碰
        if (action != Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            SyncScheduler.ensurePeriodic(context)
            SyncScheduler.requestSync(context)
        }
    }
}
