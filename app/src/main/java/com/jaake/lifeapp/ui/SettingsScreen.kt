package com.jaake.lifeapp.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.DarkMode
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.MonthStyle
import com.jaake.lifeapp.NoteLayout
import com.jaake.lifeapp.PinNotifier
import com.jaake.lifeapp.R
import com.jaake.lifeapp.Store
import com.jaake.lifeapp.data.Backup
import com.jaake.lifeapp.data.Db
import com.jaake.lifeapp.data.FeedActions
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Mute
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.sync.ApiClient
import com.jaake.lifeapp.sync.ApiConfig
import com.jaake.lifeapp.sync.SyncEngine
import com.jaake.lifeapp.sync.SyncScheduler
import com.jaake.lifeapp.ui.theme.PALETTES
import com.jaake.lifeapp.ui.theme.PALETTE_DYNAMIC
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsRoute(route: String, actions: AppActions, onBack: () -> Unit, say: (String) -> Unit) = when (route) {
    Routes.APPEARANCE -> Page("外觀與習慣", onBack) { AppearanceOptions() }
    Routes.REMINDERS -> Page("提醒", onBack) { ReminderSettings() }
    Routes.SYNC -> Page("同步", onBack) { SyncSettings(actions, say) }
    Routes.CONFLICTS -> Page("衝突紀錄", onBack) { Conflicts(say) }
    Routes.TRASH -> Page("垃圾桶", onBack) { Trash(say) }
    Routes.MUTES -> Page("沒興趣清單", onBack) { Mutes(say) }
    Routes.BACKUP -> Page("備份與還原", onBack) { BackupSettings(say) }
    Routes.LOGS -> Page("診斷紀錄", onBack) { Logs(say) }
    else -> Page("設定", onBack) { SettingsHome(actions) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = {
        TopAppBar({ Text(title, style = MaterialTheme.typography.titleLarge) }, navigationIcon = { IcoButton(R.drawable.ic_arrow_back, "返回", onClick = onBack) })
    }) { p -> Column(Modifier.padding(p).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp), content = content) }
}

@Composable
fun SettingRow(icon: Int?, title: String, sub: String? = null, iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Ico(icon, tint = iconTint); Spacer(Modifier.width(20.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

@Composable
private fun ToggleRow(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(on, null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, label) -> FilterChip(v == selected, { onPick(v) }, { Text(label) }) }
        }
    }
}

@Composable
private fun SettingsHome(actions: AppActions) {
    val context = LocalContext.current
    val s by SyncEngine.status.collectAsState()
    val conflicts by Repo.conflicts.collectAsState()
    val trash by Repo.trash.collectAsState()
    val mutes by Repo.mutes.collectAsState()
    val prefs by AppPrefs.flow.collectAsState()
    val tick by MainActivity.resumeTick.collectAsState()
    val off = remember(tick) { Health.check(context).count { !it.ok } }
    val palette = PALETTES.firstOrNull { it.id == prefs.palette }?.label ?: "跟隨桌布"
    @Composable fun nav(icon: Int, title: String, sub: String, route: String, warn: Boolean = false) =
        SettingRow(icon, title, sub, if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, { actions.go(route) }) {
            Ico(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    nav(R.drawable.ic_palette, "外觀與習慣", "$palette・${prefs.darkMode.label}・${prefs.noteLayout.label}", Routes.APPEARANCE)
    nav(R.drawable.ic_notifications, "提醒", if (off > 0) "有 $off 項設定還沒開啟" else "都設定好了", Routes.REMINDERS, off > 0)
    nav(R.drawable.ic_sync, "同步", if (!s.configured) "未連接，資料只存在這支手機" else if (s.failed) "上次同步失敗" else "上次同步 ${Times.ago(Times.parse(s.lastAt))}", Routes.SYNC, s.failed)
    if (conflicts.isNotEmpty()) nav(R.drawable.ic_merge_type, "衝突紀錄", "${conflicts.size} 筆被蓋掉的版本可以還原", Routes.CONFLICTS)
    if (mutes.isNotEmpty()) nav(R.drawable.ic_block, "沒興趣清單", "${mutes.size} 項特價不再通知", Routes.MUTES)
    nav(R.drawable.ic_delete, "垃圾桶", if (trash.isEmpty()) "沒有東西" else "${trash.size} 筆", Routes.TRASH)
    nav(R.drawable.ic_save, "備份與還原", "匯出成檔案，換手機時匯入", Routes.BACKUP)
    nav(R.drawable.ic_lab_profile, "診斷紀錄", "提醒沒響或同步異常時查看", Routes.LOGS)
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
    Text("${context.getString(R.string.app_name)} $version", Modifier.padding(24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------- 外觀 ----------------

@Composable
fun AppearanceOptions(compact: Boolean = false) {
    val context = LocalContext.current
    val p by AppPrefs.flow.collectAsState()
    fun set(f: (AppPrefs) -> AppPrefs) = AppPrefs.update(context, f)
    Text("配色", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PALETTES.forEach { x -> Swatch(x.label, Brush.linearGradient(listOf(x.seed, x.seed)), p.palette == x.id) { set { it.copy(palette = x.id) } } }
        if (Build.VERSION.SDK_INT >= 31) Swatch("桌布", Brush.sweepGradient(PALETTES.map { it.seed } + PALETTES.first().seed), p.palette == PALETTE_DYNAMIC) { set { it.copy(palette = PALETTE_DYNAMIC) } }
    }
    ChoiceRow("深淺", DarkMode.entries.map { it to it.label }, p.darkMode) { v -> set { it.copy(darkMode = v) } }
    LayoutPicker("記事版面", NoteLayout.entries.map { it to it.label }, p.noteLayout, { NoteSketch(it) }) { v -> set { it.copy(noteLayout = v) } }
    LayoutPicker("月曆樣式", MonthStyle.entries.map { it to it.label }, p.monthStyle, { MonthSketch(it) }) { v -> set { it.copy(monthStyle = v) } }
    if (compact) return
    ToggleRow("顯示農曆與節日", null, p.showLunar) { v -> set { it.copy(showLunar = v) } }
    ChoiceRow("一週從哪天開始", listOf(false to "週一", true to "週日"), p.sundayFirst) { v -> set { it.copy(sundayFirst = v) } }
    ChoiceRow("打開 APP 時顯示", listOf(0 to "今天", 1 to "記事", 2 to "待辦", 3 to "行事曆", 4 to "特價"), p.startTab) { v -> set { it.copy(startTab = v) } }
}

@Composable
private fun Swatch(label: String, brush: Brush, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.medium).selectable(on, role = Role.RadioButton, onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).border(if (on) 2.5.dp else 0.dp, if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape).padding(5.dp).background(brush, CircleShape), Alignment.Center) {
            if (on) Ico(R.drawable.ic_check, tint = Color.White, size = 20.dp)
        }
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** 用小草圖選版面，不用猜名稱是什麼意思 */
@Composable
private fun <T> LayoutPicker(title: String, options: List<Pair<T, String>>, selected: T, sketch: @Composable (T) -> Unit, onPick: (T) -> Unit) {
    Text(title, Modifier.padding(start = 24.dp, top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        options.forEach { (v, label) ->
            val on = v == selected
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                    .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    .selectable(on, role = Role.RadioButton) { onPick(v) }.padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(76.dp)) { sketch(v) }
                Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Bar(modifier: Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerHighest) = Box(modifier.clip(MaterialTheme.shapes.extraSmall).background(color))

@Composable
private fun NoteSketch(l: NoteLayout) = when (l) {
    NoteLayout.GRID -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { Bar(Modifier.fillMaxWidth().weight(1.6f), MaterialTheme.colorScheme.primaryContainer); Bar(Modifier.fillMaxWidth().weight(1f)) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { Bar(Modifier.fillMaxWidth().weight(1f)); Bar(Modifier.fillMaxWidth().weight(1.9f)) }
    }
    NoteLayout.LIST -> Column(Modifier.fillMaxSize(), Arrangement.spacedBy(5.dp)) { Bar(Modifier.fillMaxWidth().weight(1.3f), MaterialTheme.colorScheme.primaryContainer); Bar(Modifier.fillMaxWidth().weight(1f)); Bar(Modifier.fillMaxWidth().weight(1f)) }
    NoteLayout.COMPACT -> Column(Modifier.fillMaxSize(), Arrangement.SpaceEvenly) { listOf(0.9f, 0.6f, 0.8f, 0.5f, 0.75f).forEachIndexed { i, w -> Bar(Modifier.fillMaxWidth(w).height(7.dp), if (i == 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest) } }
}

@Composable
private fun MonthSketch(m: MonthStyle) = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp)) {
    if (m == MonthStyle.AGENDA) {
        repeat(3) { r -> Row(Modifier.fillMaxWidth().weight(1f), Arrangement.SpaceEvenly, Alignment.CenterVertically) { repeat(7) { c -> Box(Modifier.size(6.dp).background(if ((r * 7 + c) % 5 == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)) } } }
        Bar(Modifier.fillMaxWidth().height(11.dp), MaterialTheme.colorScheme.primaryContainer); Bar(Modifier.fillMaxWidth().height(11.dp))
    } else repeat(3) { r ->
        Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(3.dp)) {
            repeat(5) { c -> Box(Modifier.weight(1f).fillMaxSize().border(0.5.dp, MaterialTheme.colorScheme.outlineVariant).padding(2.dp), Alignment.BottomCenter) { if ((r * 5 + c) % 3 == 1) Bar(Modifier.fillMaxWidth().height(6.dp), MaterialTheme.colorScheme.primary) } }
        }
    }
}

// ---------------- 提醒 ----------------

@Composable
private fun ReminderSettings() {
    val context = LocalContext.current
    val p by AppPrefs.flow.collectAsState()
    PermissionList()
    SectionTitle("習慣")
    ChoiceRow("稍後提醒的間隔", listOf(5, 10, 15, 30, 60).map { it to "$it 分鐘" }, p.snoozeMinutes) { v -> AppPrefs.update(context) { it.copy(snoozeMinutes = v) } }
    ChoiceRow("新行程預設提醒", listOf(-1 to "不提醒", 0 to "準時", 10 to "10 分鐘前", 30 to "30 分鐘前", 60 to "1 小時前"), p.eventLeadMinutes) { v -> AppPrefs.update(context) { it.copy(eventLeadMinutes = v) } }
    ToggleRow("鎖定畫面隱藏內容", "提醒照樣會響，但要解鎖才看得到寫什麼", p.hideOnLockScreen) { v ->
        AppPrefs.update(context) { it.copy(hideOnLockScreen = v) }
        val app = context.applicationContext
        Repo.background { PinNotifier.refresh(app) }
    }
}

// ---------------- 同步 ----------------

@Composable
private fun SyncSettings(actions: AppActions, say: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by SyncEngine.status.collectAsState()
    val pending by Repo.pending.collectAsState()
    val conflicts by Repo.conflicts.collectAsState()
    var url by rememberSaveable { mutableStateOf(ApiConfig.url(context)) }
    var key by remember { mutableStateOf(ApiConfig.key(context)) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), colors = CardDefaults.cardColors(if (s.failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when { !s.configured -> "資料只存在這支手機"; s.running -> "同步中…"; s.failed -> "同步失敗"; else -> "已連接 Google 試算表" },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (!s.configured) "連接自己的 Google 試算表後，可以在電腦上查看，也能讓 Claude 幫你新增行程。不連接也能使用所有功能。"
                else "上次成功 ${Times.ago(Times.parse(s.lastAt))}\n${s.message}" + if (pending > 0) "\n$pending 筆等待上傳，有網路時會自動送出" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (s.configured) TextButton({
                val app = context.applicationContext
                scope.launch(Dispatchers.IO) { runCatching { SyncEngine.sync(app) } }
            }, enabled = !s.running) { Text("立即同步") }
        }
    }
    if (conflicts.isNotEmpty()) SettingRow(R.drawable.ic_merge_type, "衝突紀錄", "${conflicts.size} 筆被蓋掉的版本可以還原", onClick = { actions.go(Routes.CONFLICTS) }) { Ico(R.drawable.ic_chevron_right) }

    SectionTitle("連線設定")
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(url, { url = it; result = null }, Modifier.fillMaxWidth(), label = { Text("網頁應用程式網址") }, placeholder = { Text("https://script.google.com/…/exec") }, singleLine = true)
        OutlinedTextField(key, { key = it; result = null }, Modifier.fillMaxWidth(), label = { Text("API 金鑰") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        result?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                val u = url.trim(); val k = key.trim()
                val hint = when {
                    !u.startsWith("https://") -> "網址要以 https:// 開頭"
                    !u.endsWith("/exec") -> "請貼「部署」後的網址，結尾是 /exec"
                    else -> null
                }
                if (hint != null) { result = hint; return@Button }
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { ApiClient(u, k).call("ping") } }
                    busy = false
                    // 測試成功才存，不會把原本能用的設定蓋掉
                    r.onSuccess {
                        ApiConfig.save(context, u, k)
                        SyncEngine.loadStatus(context)
                        SyncScheduler.requestSync(context)
                        SyncScheduler.ensurePeriodic(context)
                        result = null
                        say("連線成功，開始同步")
                    }.onFailure { result = "連線失敗：${it.message}" }
                }
            }, enabled = !busy && url.isNotBlank() && key.isNotBlank()) { Text(if (busy) "測試中…" else "測試並儲存") }
            if (s.configured) OutlinedButton({
                ApiConfig.save(context, "", ""); url = ""; key = ""
                SyncEngine.loadStatus(context)
                say("已中斷連接，手機上的資料都還在")
            }) { Text("中斷連接") }
        }
    }
}

// ---------------- 衝突、垃圾桶 ----------------

@Composable
private fun Conflicts(say: (String) -> Unit) {
    val context = LocalContext.current
    val conflicts by Repo.conflicts.collectAsState()
    if (conflicts.isEmpty()) return EmptyState(R.drawable.ic_merge_type, "沒有衝突", "手機和試算表同時改到同一筆時，較晚的版本會留下，被蓋掉的版本會放在這裡。")
    conflicts.forEach { c ->
        Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c.lost.displayTitle, style = MaterialTheme.typography.titleMedium)
                if (c.lost.anchor != null) Text(Times.display(c.lost.anchor, c.lost.allDay), style = MaterialTheme.typography.bodyMedium)
                if (c.lost.body.isNotBlank()) Text(c.lost.body.take(200), style = MaterialTheme.typography.bodyMedium)
                Text(
                    (if (c.winner == "local") "試算表的版本被手機蓋掉" else "手機的版本被試算表蓋掉") + "・${Times.ago(Times.parse(c.recordedAt))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton({ Repo.restoreConflict(context, c); say("已還原") }) { Text("還原這個版本") }
                    TextButton({ Repo.dismissConflict(context, c) }) { Text("不需要了") }
                }
            }
        }
    }
}

@Composable
private fun Trash(say: (String) -> Unit) {
    val context = LocalContext.current
    val trash by Repo.trash.collectAsState()
    if (trash.isEmpty()) return EmptyState(R.drawable.ic_delete, "垃圾桶是空的", "刪除的東西會放在這裡，隨時可以還原。")
    trash.take(200).forEach { item: Item ->
        SettingRow(typeIcon(item.type), item.displayTitle, "${Item.TYPE_LABELS[item.type]}・${Times.ago(Times.parse(item.updatedAt))}刪除") {
            TextButton({ Repo.restoreFromTrash(context, item); say("已還原「${item.displayTitle.take(16)}」") }) { Text("還原") }
        }
    }
    if (trash.size > 200) Text("只顯示最近 200 筆", Modifier.padding(24.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Mutes(say: (String) -> Unit) {
    val context = LocalContext.current
    val mutes by Repo.mutes.collectAsState()
    val feed by Repo.feed.collectAsState()
    if (mutes.isEmpty()) return EmptyState(R.drawable.ic_block, "沒有封鎖任何特價", "在特價卡片按「沒興趣」或「不再通知」的，會列在這裡，隨時可以恢復。")
    mutes.forEach { m ->
        val brand = m.scope == Mute.SCOPE_BRAND
        val name = if (brand) m.value else feed.firstOrNull { it.dedupeKey == m.value }?.title ?: m.value.removePrefix("deal|").replace('|', ' ')
        SettingRow(R.drawable.ic_sell, name, if (brand) "整個品牌" else "只有這一則") {
            TextButton({
                val app = context.applicationContext
                Repo.background { FeedActions.unmuteNow(app, m.scope, m.value) }
                say("已恢復")
            }) { Text("恢復") }
        }
    }
    Text("恢復後，已經移除的特價行程可以到垃圾桶找回來。", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------- 備份 ----------------

@Composable
private fun BackupSettings(say: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val items = Db.get(context).all().map { it.item }
                    // "wt"：覆蓋舊檔時先清空，否則新內容較短時尾巴會殘留舊資料
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export(items).toByteArray()) }
                    items.count { !it.deleted }
                }
            }
            say(r.fold({ "已匯出 $it 筆" }, { "匯出失敗：${it.message}" }))
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    Repo.importNow(context.applicationContext, Backup.parse(text))
                }
            }
            say(r.fold({ if (it == 0) "手機上的資料已經是最新的" else "已匯入 $it 筆" }, { "匯入失敗：${it.message}" }))
        }
    }
    SettingRow(R.drawable.ic_upload, "匯出備份", "把全部資料存成一個檔案，可以放到雲端硬碟", onClick = { export.launch("生活APP備份-${LocalDate.now()}.json") })
    SettingRow(R.drawable.ic_download, "從備份還原", "同一筆會保留較新的版本，不會覆蓋你後來的修改", onClick = { import.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) })
    Text("備份檔沒有加密，裡面是完整的記事與行程內容，請自行保管。", Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------- 診斷 ----------------

@Composable
private fun Logs(say: (String) -> Unit) {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val text = remember(version) { fullLog(context) }
    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("診斷紀錄", text))
            say("已複製")
        }) { Text("複製") }
        OutlinedButton({ Store.clearLogs(context); version++ }) { Text("清除") }
    }
    Text(text, Modifier.padding(20.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp)
}

private fun fullLog(context: Context) = buildString {
    appendLine("Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}），${Build.MANUFACTURER} ${Build.MODEL}")
    Health.check(context).forEach { appendLine("${if (it.ok) "✓" else "✗"} ${it.label}") }
    appendLine("${if (Store.prefs(context).getBoolean(Store.KEY_TOPIC_OK, false)) "✓" else "✗"} 即時同步訊號")
    listOf("同步" to Store.KEY_SYNC_LOG, "提醒" to Store.KEY_ALARM_LOG, "同步訊號" to Store.KEY_FCM_LOG).forEach { (name, k) ->
        appendLine("\n== $name ==")
        appendLine(Store.log(context, k).ifEmpty { "（無）" })
    }
}
