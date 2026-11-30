package com.jaake.lifeapp

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.google.firebase.messaging.FirebaseMessaging
import java.util.Calendar

/**
 * 第 0 階段技術驗證畫面：
 *  1. 權限狀態與設定捷徑（小米必開的項目）
 *  2. 排一個精準鬧鐘，記錄誤差
 *  3. 訂閱 FCM topic「sync」，記錄收到靜默訊號的延遲
 */
class MainActivity : Activity() {
    companion object {
        const val FCM_TOPIC = "sync"
        private const val REQ_NOTIF = 10
    }

    private lateinit var statusText: TextView
    private lateinit var alarmText: TextView
    private lateinit var tokenText: TextView
    private lateinit var alarmLogText: TextView
    private lateinit var fcmLogText: TextView

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifications.ensureChannels(this)
        setContentView(buildUi())
        initFcm()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
    }

    override fun onResume() {
        super.onResume()
        Store.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
        refresh()
    }

    override fun onPause() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onPause()
    }

    // ---------- FCM ----------

    private fun initFcm() {
        val fm = FirebaseMessaging.getInstance()
        fm.token.addOnCompleteListener { task ->
            if (task.isSuccessful) {
                Store.prefs(this).edit().putString(Store.KEY_FCM_TOKEN, task.result).apply()
            } else {
                Store.appendLog(this, Store.KEY_FCM_LOG, "⚠ 取得 token 失敗：${task.exception?.message}")
            }
        }
        fm.subscribeToTopic(FCM_TOPIC).addOnCompleteListener { task ->
            Store.prefs(this).edit().putBoolean(Store.KEY_TOPIC_OK, task.isSuccessful).apply()
            if (!task.isSuccessful) {
                Store.appendLog(this, Store.KEY_FCM_LOG, "⚠ 訂閱 topic 失敗：${task.exception?.message}")
            }
        }
    }

    // ---------- 畫面 ----------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }

        col.addView(header("1. 權限狀態"))
        statusText = body().also { col.addView(it) }
        col.addView(button("允許通知") {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            } else openAppDetails()
        })
        col.addView(button("精準鬧鐘權限設定") {
            if (Build.VERSION.SDK_INT >= 31) {
                startSafely(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                )
            } else toast("這個 Android 版本不需要另外開")
        })
        col.addView(button("全螢幕通知權限（鎖屏跳鬧鐘）") {
            if (Build.VERSION.SDK_INT >= 34) {
                startSafely(
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))
                )
            } else toast("這個 Android 版本不需要另外開")
        })
        col.addView(button("電池最佳化：設為不限制") {
            @Suppress("BatteryLife")
            startSafely(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        })
        col.addView(button("小米：自啟動設定") { openMiuiAutostart() })
        col.addView(button("APP 資訊頁（省電策略在這裡）") { openAppDetails() })

        col.addView(header("2. 精準鬧鐘"))
        alarmText = body().also { col.addView(it) }
        col.addView(button("1 分鐘後響") { scheduleIn(1) })
        col.addView(button("5 分鐘後響（可鎖螢幕測）") { scheduleIn(5) })
        col.addView(button("30 分鐘後響（可測重開機）") { scheduleIn(30) })
        col.addView(button("指定時間…") { pickTime() })
        col.addView(button("取消鬧鐘") { AlarmScheduler.cancel(this) })

        col.addView(header("3. FCM 同步訊號"))
        tokenText = body().apply { setTextIsSelectable(true) }.also { col.addView(it) }
        col.addView(button("複製 FCM token") {
            copy("FCM token", Store.prefs(this).getString(Store.KEY_FCM_TOKEN, "").orEmpty())
        })
        col.addView(Switch(this).apply {
            text = "收到訊號時跳測試通知（量延遲用）"
            isChecked = Store.prefs(this@MainActivity).getBoolean(Store.KEY_SHOW_SYNC_NOTICE, true)
            setOnCheckedChangeListener { _, on ->
                Store.prefs(this@MainActivity).edit().putBoolean(Store.KEY_SHOW_SYNC_NOTICE, on).apply()
            }
            setPadding(0, dp(8), 0, dp(8))
        })

        col.addView(header("4. 紀錄"))
        col.addView(sub("鬧鐘紀錄"))
        alarmLogText = mono().also { col.addView(it) }
        col.addView(sub("FCM 紀錄"))
        fcmLogText = mono().also { col.addView(it) }
        col.addView(button("複製全部紀錄（回報結果用）") { copy("PoC 紀錄", fullReport()) })
        col.addView(button("清除紀錄") { Store.clearLogs(this) })

        return ScrollView(this).apply { addView(col) }
    }

    private fun refresh() {
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        val notifOk = nm.areNotificationsEnabled()
        val exactOk = AlarmScheduler.canScheduleExact(this)
        val fullScreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)
        val topicOk = Store.prefs(this).getBoolean(Store.KEY_TOPIC_OK, false)

        statusText.text = buildString {
            appendLine("${mark(notifOk)} 通知")
            appendLine("${mark(exactOk)} 精準鬧鐘")
            appendLine("${mark(fullScreenOk)} 全螢幕通知")
            appendLine("${mark(batteryOk)} 不受電池最佳化限制")
            appendLine("${mark(topicOk)} 已訂閱 FCM topic「$FCM_TOPIC」")
            append("❔ 小米自啟動：APP 無法偵測，請手動確認已開啟")
            append("\nAndroid ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}），${Build.MANUFACTURER} ${Build.MODEL}")
        }

        val at = Store.alarmAt(this)
        alarmText.text = if (at > 0) "已排定：${Store.fmt(at)}" else "目前沒有排鬧鐘"

        val token = Store.prefs(this).getString(Store.KEY_FCM_TOKEN, "").orEmpty()
        tokenText.text = if (token.isEmpty()) "token：取得中…（需要網路）" else "token：$token"

        alarmLogText.text = Store.log(this, Store.KEY_ALARM_LOG).ifEmpty { "（無）" }
        fcmLogText.text = Store.log(this, Store.KEY_FCM_LOG).ifEmpty { "（無）" }
    }

    private fun fullReport() = buildString {
        appendLine(statusText.text)
        appendLine()
        appendLine("== 鬧鐘紀錄 ==")
        appendLine(Store.log(this@MainActivity, Store.KEY_ALARM_LOG))
        appendLine()
        appendLine("== FCM 紀錄 ==")
        append(Store.log(this@MainActivity, Store.KEY_FCM_LOG))
    }

    // ---------- 動作 ----------

    private fun scheduleIn(minutes: Int) {
        // 對齊到整分鐘的 0 秒，方便肉眼對時
        val cal = Calendar.getInstance().apply {
            add(Calendar.MINUTE, minutes)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis() + 5_000) cal.add(Calendar.MINUTE, 1)
        AlarmScheduler.schedule(this, cal.timeInMillis, "手動 $minutes 分鐘")
        toast("已排定 ${Store.fmt(cal.timeInMillis)}")
    }

    private fun pickTime() {
        val now = Calendar.getInstance()
        TimePickerDialog(this, { _, h, m ->
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h)
                set(Calendar.MINUTE, m)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
            }
            AlarmScheduler.schedule(this, cal.timeInMillis, "指定時間")
            toast("已排定 ${Store.fmt(cal.timeInMillis)}")
        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show()
    }

    private fun openMiuiAutostart() {
        val miui = Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        )
        if (!startSafely(miui, quiet = true)) {
            toast("找不到小米自啟動頁，改開 APP 資訊頁")
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        startSafely(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun startSafely(intent: Intent, quiet: Boolean = false): Boolean = try {
        startActivity(intent)
        true
    } catch (e: Exception) {
        if (!quiet) toast("打不開設定頁：${e.javaClass.simpleName}")
        false
    }

    private fun copy(label: String, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        toast("已複製")
    }

    // ---------- 小工具 ----------

    private fun mark(ok: Boolean) = if (ok) "✅" else "❌"
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun header(s: String) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setPadding(0, dp(20), 0, dp(8))
    }

    private fun sub(s: String) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun body() = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, 0, 0, dp(8))
    }

    private fun mono() = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = android.graphics.Typeface.MONOSPACE
        setTextIsSelectable(true)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }
}
