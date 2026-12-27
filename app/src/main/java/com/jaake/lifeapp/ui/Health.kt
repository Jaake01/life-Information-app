package com.jaake.lifeapp.ui

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.jaake.lifeapp.reminder.ReminderScheduler

/** 提醒要準時響需要的系統設定。critical 代表沒開就真的會漏。 */
class Health(val label: String, val why: String, val ok: Boolean, val critical: Boolean, val fix: (Context) -> Unit) {
    companion object {
        @SuppressLint("BatteryLife", "InlinedApi")
        fun check(context: Context): List<Health> {
            val nm = context.getSystemService(NotificationManager::class.java)
            val pm = context.getSystemService(PowerManager::class.java)
            val pkg = Uri.parse("package:${context.packageName}")
            return listOfNotNull(
                Health("通知", "沒開就完全收不到提醒", nm.areNotificationsEnabled(), true) {
                    open(it, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, it.packageName))
                },
                Health("精準鬧鐘", "沒開的話，提醒可能晚好幾分鐘", ReminderScheduler.canScheduleExact(context), true) {
                    open(it, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
                },
                if (Build.VERSION.SDK_INT >= 34) Health("全螢幕通知", "鎖定畫面時，鬧鐘才會直接跳出來", nm.canUseFullScreenIntent(), false) {
                    open(it, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
                } else null,
                Health("電池不限制", "避免系統為了省電把 APP 關掉", pm.isIgnoringBatteryOptimizations(context.packageName), false) {
                    open(it, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
                },
            )
        }

        val isXiaomi: Boolean get() = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

        /** 小米「自啟動」：APP 讀不到開關狀態，只能帶使用者過去看 */
        fun openAutostart(context: Context) {
            val miui = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
            if (!open(context, miui)) openAppInfo(context)
        }

        fun openAppInfo(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))

        private fun open(context: Context, intent: Intent): Boolean = try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (e: Exception) {
            false
        }
    }
}
