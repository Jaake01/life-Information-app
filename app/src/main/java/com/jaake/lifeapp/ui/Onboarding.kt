package com.jaake.lifeapp.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.R

/** 第一次打開：說明能做什麼 → 選外觀 → 開提醒需要的權限。每一步都能跳過。 */
@Composable
fun Onboarding(initialStep: Int = 0, onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(initialStep) }
    BackHandler(step > 0) { step-- }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.safeDrawingPadding().padding(vertical = 20.dp)) {
            AnimatedContent(step, Modifier.weight(1f), label = "step") { s ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (s) {
                        0 -> Welcome()
                        1 -> { StepTitle("選你喜歡的樣子", "之後在「設定 → 外觀」隨時能改。"); AppearanceOptions(compact = true) }
                        else -> { StepTitle("讓提醒準時響", "手機為了省電會限制背景 APP，開啟下面幾項才不會漏。"); PermissionList() }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton(onDone) { Text("略過") }
                Button({ if (step < 2) step++ else onDone() }) { Text(if (step < 2) "下一步" else "開始使用") }
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, text: String) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(32.dp))
    StepTitle("把每天的事，\n放在同一個地方", "記事、待辦、行程和鬧鐘，一個 APP 就夠。")
    Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Feature(R.drawable.ic_edit, "打一句話就新增", "「每週一三 早上8點 倒垃圾」會自動變成重複提醒。")
        Feature(R.drawable.ic_wb_sunny, "打開就知道今天要做什麼", "逾期的、今天的、接下來七天，一頁看完。")
        Feature(R.drawable.ic_cloud_off, "沒有網路也能用", "資料都存在手機上。需要時再連到自己的 Google 試算表同步。")
    }
}

@Composable
private fun Feature(icon: Int, title: String, text: String) {
    Row {
        Ico(icon, tint = MaterialTheme.colorScheme.primary, size = 28.dp)
        Column(Modifier.padding(start = 18.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 權限清單，說明每一項的用途；引導頁和設定頁共用 */
@Composable
fun PermissionList() {
    val context = LocalContext.current
    val tick by MainActivity.resumeTick.collectAsState()
    var asked by remember { mutableIntStateOf(0) }
    val list = remember(tick, asked) { Health.check(context) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> denied = !ok; asked++ }
    Column {
        list.forEach { h ->
            SettingRow(
                if (h.ok) R.drawable.ic_check_circle_fill else R.drawable.ic_radio_button_unchecked, h.label, h.why,
                iconTint = if (h.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                onClick = if (h.ok) null else ({
                    // 通知權限可以直接問；被拒絕過就只能到系統設定開
                    if (h.label == "通知" && Build.VERSION.SDK_INT >= 33 && !denied) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else h.fix(context)
                }),
            ) { if (!h.ok) Text("開啟", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        }
        if (Health.isXiaomi) SettingRow(R.drawable.ic_rocket_launch, "小米自啟動", "沒開的話，重開機後提醒不會恢復。APP 讀不到這個開關，請自己確認。", onClick = { Health.openAutostart(context) }) {
            Text("查看", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}
