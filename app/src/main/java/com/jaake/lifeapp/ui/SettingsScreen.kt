package com.jaake.lifeapp.ui

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.reminder.ReminderScheduler
import com.jaake.lifeapp.sync.ApiClient
import com.jaake.lifeapp.sync.ApiConfig
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by SyncEngine.status.collectAsState()
    val conflicts by Repo.conflicts.collectAsState()
    val pending by Repo.pending.collectAsState()
    val tick by MainActivity.resumeTick.collectAsState()

    var url by remember { mutableStateOf(ApiConfig.url(context)) }
    var key by remember { mutableStateOf(ApiConfig.key(context)) }
    var logsVersion by remember { mutableStateOf(0) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---------- 同步 ----------
        Section("同步（Apps Script 網頁 API）") {
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("網頁應用程式網址（…/exec）") }, singleLine = true)
            OutlinedTextField(
                key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API 金鑰") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    ApiConfig.save(context, url, key)
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) {
                            runCatching { ApiClient(url.trim(), key.trim()).call("ping"); "連線成功" }
                                .getOrElse { "連線失敗：${it.message}" }
                        }
                        toast(context, msg)
                        if (msg == "連線成功") SyncScheduler.requestSync(context)
                    }
                }) { Text("儲存並測試連線") }
                OutlinedButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { SyncEngine.sync(context) } }
                        logsVersion++
                    }
                }, enabled = !status.running) { Text(if (status.running) "同步中…" else "立即同步") }
            }
            Text(
                "上次同步：${status.lastAt.ifBlank { "—" }}\n${status.message}" +
                    if (pending > 0) "\n待上傳：$pending 筆（有網路時會自動送出）" else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        // ---------- 衝突紀錄 ----------
        Section("衝突紀錄（${conflicts.size}）") {
            if (conflicts.isEmpty()) {
                Text("沒有衝突。兩邊同時改同一筆時，較晚的版本會留下，被蓋掉的版本會出現在這裡。", style = MaterialTheme.typography.bodySmall)
            }
            conflicts.forEach { c ->
                Column {
                    Text(c.lost.displayTitle, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        (if (c.winner == "local") "試算表的舊版本被手機版本蓋掉" else "手機的修改被試算表較新的版本蓋掉") +
                            "\n被蓋掉版本的修改時間：${c.lost.updatedAt}\n紀錄時間：${c.recordedAt}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (c.lost.body.isNotBlank()) Text("內容：" + c.lost.body.take(200), style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { Repo.restoreConflict(context, c); toast(context, "已還原，會同步到試算表") }) { Text("還原這個版本") }
                        TextButton(onClick = { Repo.dismissConflict(context, c) }) { Text("刪除紀錄") }
                    }
                    HorizontalDivider()
                }
            }
        }

        // ---------- 系統狀態 ----------
        Section("系統狀態（小米必開項目）") {
            Text(permissionStatus(context, tick), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 31) open(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg(context)))
                }) { Text("精準鬧鐘") }
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 34) open(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg(context)))
                }) { Text("全螢幕通知") }
                OutlinedButton(onClick = {
                    @Suppress("BatteryLife")
                    open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg(context)))
                }) { Text("電池不限制") }
                OutlinedButton(onClick = {
                    val miui = Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
                    if (!open(context, miui)) open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(context)))
                }) { Text("小米自啟動") }
                OutlinedButton(onClick = { open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(context))) }) { Text("APP 資訊") }
            }
            var notice by remember { mutableStateOf(Store.prefs(context).getBoolean(Store.KEY_SHOW_SYNC_NOTICE, false)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("收到同步訊號時跳測試通知", Modifier.weight(1f))
                Switch(notice, {
                    notice = it
                    Store.prefs(context).edit().putBoolean(Store.KEY_SHOW_SYNC_NOTICE, it).apply()
                })
            }
        }

        // ---------- 紀錄 ----------
        Section("紀錄") {
            val logs = remember(logsVersion, tick, status) { fullLog(context) }
            Text(logs, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("紀錄", permissionStatus(context, tick) + "\n\n" + logs))
                    toast(context, "已複製")
                }) { Text("複製全部紀錄") }
                OutlinedButton(onClick = { Store.clearLogs(context); logsVersion++ }) { Text("清除紀錄") }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Suppress("UNUSED_PARAMETER")
private fun permissionStatus(context: Context, tick: Int): String {
    val nm = context.getSystemService(NotificationManager::class.java)
    val pm = context.getSystemService(PowerManager::class.java)
    fun mark(ok: Boolean) = if (ok) "✅" else "❌"
    val topicOk = Store.prefs(context).getBoolean(Store.KEY_TOPIC_OK, false)
    return buildString {
        appendLine("${mark(nm.areNotificationsEnabled())} 通知")
        appendLine("${mark(ReminderScheduler.canScheduleExact(context))} 精準鬧鐘")
        appendLine("${mark(Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent())} 全螢幕通知")
        appendLine("${mark(pm.isIgnoringBatteryOptimizations(context.packageName))} 不受電池最佳化限制")
        appendLine("${mark(topicOk)} 已訂閱 FCM 同步訊號")
        appendLine("❔ 小米自啟動：APP 無法偵測，請手動確認")
        append("Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}），${Build.MANUFACTURER} ${Build.MODEL}")
    }
}

private fun fullLog(context: Context) = buildString {
    appendLine("== 同步 ==")
    appendLine(Store.log(context, Store.KEY_SYNC_LOG).ifEmpty { "（無）" })
    appendLine("== 提醒 ==")
    appendLine(Store.log(context, Store.KEY_ALARM_LOG).ifEmpty { "（無）" })
    appendLine("== FCM ==")
    append(Store.log(context, Store.KEY_FCM_LOG).ifEmpty { "（無）" })
}

private fun pkg(context: Context) = Uri.parse("package:${context.packageName}")

private fun open(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
} catch (e: Exception) {
    false
}

private fun toast(context: Context, msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
