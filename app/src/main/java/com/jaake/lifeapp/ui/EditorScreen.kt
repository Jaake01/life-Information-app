package com.jaake.lifeapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.LocalAppColors
import com.jaake.lifeapp.ui.theme.noteTint
import org.json.JSONObject
import java.time.Duration
import java.time.ZonedDateTime

private val ItemSaver = Saver<Item, String>({ it.toJson().toString() }, { Item.fromJson(JSONObject(it)) })

/** 新增／編輯任何一筆。有改動時按返回會先問，不會默默丟掉。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(initial: Item, knownTags: List<String>, onClose: () -> Unit, onSave: (Item) -> Unit, onDelete: () -> Unit, onShare: (Item) -> Unit) {
    var item by rememberSaveable(initial.id, stateSaver = ItemSaver) { mutableStateOf(initial) }
    var tagDraft by rememberSaveable { mutableStateOf("") }
    // 打完標籤沒按完成就直接存檔，也要算數
    fun result(): Item = clean(cleanTag(tagDraft).let { t -> if (t.isEmpty() || t in item.tagList) item else item.copy(tags = (item.tagList + t).joinToString(",")) })
    var askLeave by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val isNew = initial.updatedAt.isBlank()
    val hasText = item.title.isNotBlank() || item.body.isNotBlank()
    val problem = validate(item)
    val changed = if (isNew) hasText else item != initial || tagDraft.isNotBlank()
    val canSave = hasText && problem == null
    val leave = { if (changed) askLeave = true else onClose() }
    BackHandler { leave() }

    val bg = if (item.type == Item.TYPE_NOTE) noteTint(item.color, MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.surface
    Scaffold(
        containerColor = bg,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IcoButton(R.drawable.ic_arrow_back, "返回", onClick = leave) },
                actions = {
                    IcoButton(if (item.pinned) R.drawable.ic_keep_fill else R.drawable.ic_keep, if (item.pinned) "取消釘選" else "釘選到通知欄", tint = if (item.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) {
                        item = item.copy(pinned = !item.pinned)
                    }
                    Box {
                        IcoButton(R.drawable.ic_more_vert, "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("分享") }, { menu = false; onShare(item) }, leadingIcon = { Ico(R.drawable.ic_share) }, enabled = hasText)
                            if (!isNew) DropdownMenuItem({ Text("刪除") }, { menu = false; askDelete = true }, leadingIcon = { Ico(R.drawable.ic_delete) })
                        }
                    }
                    Button({ onSave(result()) }, Modifier.padding(horizontal = 8.dp), enabled = canSave) { Text("儲存") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = bg, scrolledContainerColor = bg),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Item.TYPE_LABELS.forEach { (type, label) ->
                    FilterChip(item.type == type, { item = switchType(item, type) }, { Text(label) }, leadingIcon = { Ico(typeIcon(type), tint = LocalAppColors.current.of(type).strong, size = 18.dp) })
                }
            }
            PlainField(
                item.title, { item = item.copy(title = it.replace("\n", " ")) }, "標題", MaterialTheme.typography.headlineSmall,
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                KeyboardOptions(imeAction = ImeAction.Next),
            )
            if (item.type != Item.TYPE_NOTE) {
                TimeSection(item) { item = it }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
            BodySection(item.body, if (item.type == Item.TYPE_NOTE) "記點什麼……" else "備註") { item = item.copy(body = it.take(Item.MAX_BODY)) }

            EditorRow(R.drawable.ic_sell, "標籤") { TagEditor(item.tagList, knownTags, tagDraft, { tagDraft = it }) { item = item.copy(tags = it.joinToString(",")) } }
            if (item.type == Item.TYPE_NOTE) {
                EditorRow(R.drawable.ic_palette, "底色") {}
                ColorRow(item.color) { item = item.copy(color = it) }
                // 記事也可以設提醒
                RemindRow(item) { item = it }
                if (item.remindAt.isNotBlank()) RepeatRow(item) { item = it }
            }
            if (problem != null && hasText) Text(problem, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            if (!isNew) Text(
                "${sourceLabel(item.source)}・最後修改 ${Times.ago(Times.parse(item.updatedAt))}",
                Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (askLeave) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("要儲存修改嗎？") },
        text = { if (!canSave) Text(problem ?: "內容是空的，無法儲存。") },
        confirmButton = { TextButton({ askLeave = false; onSave(result()) }, enabled = canSave) { Text("儲存") } },
        dismissButton = {
            TextButton({ askLeave = false }) { Text("繼續編輯") }
            TextButton({ askLeave = false; onClose() }) { Text("不儲存", color = MaterialTheme.colorScheme.error) }
        },
    )
    if (askDelete) ConfirmDialog("刪除這一筆？", "會移到垃圾桶，之後還可以還原。", "刪除", true, { askDelete = false }, onDelete)
}

private fun sourceLabel(s: String) = when (s) { "claude" -> "由 Claude 新增"; "actions" -> "自動抓取"; else -> "在手機上新增" }

/** 回傳不能儲存的原因；null 代表沒問題 */
internal fun validate(item: Item): String? = when {
    item.type == Item.TYPE_ALARM && item.remind == null -> "請設定鬧鐘時間"
    item.type == Item.TYPE_EVENT && item.start == null -> "請設定行程的開始時間，否則不會出現在行事曆上"
    item.type == Item.TYPE_EVENT && item.start != null && item.end != null && item.end!!.isBefore(item.start) -> "結束時間早於開始時間"
    else -> null
}

/** 儲存前拿掉這個類別用不到的欄位，避免留下看不見的時間或重複規則 */
internal fun clean(item: Item): Item {
    var x = item.copy(title = item.title.trim(), body = item.body.trimEnd())
    if (x.type == Item.TYPE_ALARM) x = x.copy(startAt = "", endAt = "", allDay = false)
    if (x.type == Item.TYPE_NOTE) x = x.copy(startAt = "", endAt = "", allDay = false, done = false)
    if (x.type == Item.TYPE_TASK) x = x.copy(endAt = "")
    if (x.anchor == null && x.remind == null) x = x.copy(repeat = "")
    return x
}

/** 換類別時盡量沿用已經設好的時間 */
internal fun switchType(item: Item, type: String): Item {
    if (item.type == type) return item
    val nextHour = Times.now().plusHours(1).withMinute(0).withSecond(0)
    val s = item.start ?: item.remind
    return when (type) {
        Item.TYPE_EVENT -> {
            val start = s ?: nextHour
            val end = item.end?.takeIf { it.isAfter(start) } ?: start.plusHours(1)
            item.copy(type = type, startAt = Times.format(start), endAt = if (item.allDay) "" else Times.format(end))
        }
        Item.TYPE_ALARM -> item.copy(type = type, remindAt = Times.format(item.remind ?: s?.takeIf { !item.allDay } ?: nextHour))
        Item.TYPE_TASK -> item.copy(type = type, startAt = s?.let { Times.format(it) }.orEmpty())
        else -> item.copy(type = type)
    }
}

@Composable
internal fun PlainField(
    value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, modifier: Modifier = Modifier,
    options: KeyboardOptions = KeyboardOptions.Default, actions: KeyboardActions = KeyboardActions.Default, singleLine: Boolean = false,
) {
    BasicTextField(
        value, onChange, modifier.semantics { contentDescription = hint }, textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = options, keyboardActions = actions, singleLine = singleLine,
        decorationBox = { inner ->
            Box { if (value.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)); inner() }
        },
    )
}

@Composable
private fun EditorRow(icon: Int, label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 22.dp)
        Text(label, Modifier.width(76.dp).padding(start = 14.dp), style = MaterialTheme.typography.bodyLarge)
        Box(Modifier.weight(1f), Alignment.CenterEnd) { content() }
    }
}

// ---------------- 內容／清單 ----------------

@Composable
private fun BodySection(body: String, hint: String, onChange: (String) -> Unit) {
    val list = Checklist.has(body)
    if (list) ChecklistEditor(body, onChange)
    else PlainField(body, onChange, hint, MaterialTheme.typography.bodyLarge, Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(horizontal = 20.dp, vertical = 8.dp))
    TextButton({ onChange(if (list) Checklist.toText(body) else Checklist.fromText(body).ifBlank { "- [ ] " }) }, Modifier.padding(horizontal = 8.dp)) {
        Ico(R.drawable.ic_checklist, size = 18.dp)
        Text(if (list) "改回一般文字" else "變成可打勾的清單", Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun ChecklistEditor(body: String, onChange: (String) -> Unit) {
    val lines = Checklist.parse(body)
    var focusOn by remember { mutableIntStateOf(-1) }
    fun commit(l: List<Checklist.Line>) = onChange(Checklist.format(l))
    Column(Modifier.padding(start = 8.dp, end = 8.dp)) {
        lines.forEachIndexed { i, line ->
            val focus = remember { FocusRequester() }
            LaunchedEffect(focusOn) { if (focusOn == i) { runCatching { focus.requestFocus() }; focusOn = -1 } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (line.checked != null) Checkbox(line.checked, { commit(lines.mapIndexed { k, l -> if (k == i) l.copy(checked = it) else l }) }, Modifier.semantics { contentDescription = line.text.ifBlank { "空白項目" } })
                else Spacer(Modifier.width(12.dp))
                PlainField(
                    line.text,
                    { v ->
                        // 按 Enter 就往下新增一項
                        val parts = v.split("\n")
                        val replaced = parts.map { Checklist.Line(if (line.checked == null) null else line.checked && parts.size == 1, it) }
                        commit(lines.take(i) + replaced + lines.drop(i + 1))
                        if (parts.size > 1) focusOn = i + parts.size - 1
                    },
                    if (line.checked != null) "項目" else "",
                    MaterialTheme.typography.bodyLarge.copy(textDecoration = if (line.checked == true) TextDecoration.LineThrough else null),
                    Modifier.weight(1f).focusRequester(focus).padding(vertical = 8.dp),
                )
                if (line.checked != null) IcoButton(R.drawable.ic_close, "刪除「${line.text}」", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) {
                    commit(lines.filterIndexed { k, _ -> k != i })
                }
            }
        }
        TextButton({ commit(lines + Checklist.Line(false, "")); focusOn = lines.size }) {
            Ico(R.drawable.ic_add, size = 18.dp)
            Text("加一項", Modifier.padding(start = 8.dp))
        }
    }
}

// ---------------- 標籤 ----------------

private fun cleanTag(t: String) = t.trim { it in ",，、\n #＃" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(tags: List<String>, known: List<String>, draft: String, onDraft: (String) -> Unit, onChange: (List<String>) -> Unit) {
    fun add(t: String) { val x = cleanTag(t); if (x.isNotEmpty() && x !in tags) onChange(tags + x); onDraft("") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { t ->
            InputChip(true, { onChange(tags - t) }, { Text("#$t") }, trailingIcon = { Ico(R.drawable.ic_close, "移除標籤 $t", size = 16.dp) })
        }
        PlainField(
            draft,
            { v -> if (v.any { it in ",，、\n " }) add(v) else onDraft(v) },
            "加標籤", MaterialTheme.typography.bodyLarge, Modifier.width(120.dp).padding(vertical = 14.dp),
            KeyboardOptions(imeAction = ImeAction.Done), KeyboardActions(onDone = { add(draft) }), singleLine = true,
        )
        known.filter { it !in tags && (draft.isBlank() || it.contains(draft, true)) }.take(5).forEach { t -> SuggestionChip({ add(t) }, { Text("#$t") }) }
    }
}

// ---------------- 時間 ----------------

@Composable
private fun TimeSection(item: Item, onChange: (Item) -> Unit) {
    when (item.type) {
        Item.TYPE_ALARM -> {
            EditorRow(R.drawable.ic_schedule, "時間") { WhenButtons(item.remind, false) { onChange(item.copy(remindAt = Times.format(it))) } }
        }
        Item.TYPE_EVENT -> {
            EditorRow(R.drawable.ic_wb_sunny, "整天") {
                Switch(item.allDay, { on ->
                    val s = item.start ?: Times.now()
                    onChange(
                        if (on) item.copy(allDay = true, startAt = Times.format(s.toLocalDate().atStartOfDay(Times.zone)), endAt = item.lastDay?.takeIf { it.toLocalDate() > s.toLocalDate() }?.let { Times.format(endOfDay(it)) }.orEmpty(), remindAt = "")
                        else s.toLocalDate().atTime(9, 0).atZone(Times.zone).let { item.copy(allDay = false, startAt = Times.format(it), endAt = Times.format(it.plusHours(1))) }
                    )
                })
            }
            EditorRow(R.drawable.ic_schedule, "開始") { WhenButtons(item.start, item.allDay) { onChange(moveStart(item, it)) } }
            EditorRow(R.drawable.ic_schedule, "結束") {
                WhenButtons((if (item.allDay) item.lastDay else item.end) ?: item.start, item.allDay) { onChange(item.copy(endAt = Times.format(if (item.allDay) endOfDay(it) else it))) }
            }
        }
        else -> {
            val s = item.start
            EditorRow(R.drawable.ic_schedule, "到期") {
                if (s == null) TextButton({
                    onChange(item.copy(startAt = Times.format(Times.now().toLocalDate().atStartOfDay(Times.zone)), allDay = true))
                }) { Text("設定日期") }
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    WhenButtons(s, item.allDay, onAddTime = { onChange(moveStart(item, it).copy(allDay = false)) }) { onChange(moveStart(item, it)) }
                    IcoButton(R.drawable.ic_close, "清除到期日", tint = MaterialTheme.colorScheme.onSurfaceVariant) { onChange(item.copy(startAt = "", allDay = false)) }
                }
            }
        }
    }
    if (item.type != Item.TYPE_ALARM) RemindRow(item, onChange)
    if (item.anchor != null) RepeatRow(item, onChange)
}

private fun endOfDay(z: ZonedDateTime): ZonedDateTime = z.toLocalDate().atTime(23, 59, 59).atZone(Times.zone)

/** 改開始時間：結束與提醒跟著平移，間隔不變 */
internal fun moveStart(item: Item, to: ZonedDateTime): Item {
    val old = item.start ?: return item.copy(startAt = Times.format(to))
    val d = Duration.between(old, to)
    return item.copy(
        startAt = Times.format(to),
        endAt = item.end?.let { Times.format(it.plus(d)) } ?: item.endAt,
        remindAt = item.remind?.let { Times.format(it.plus(d)) } ?: item.remindAt,
    )
}

@Composable
private fun WhenButtons(value: ZonedDateTime?, dateOnly: Boolean, onAddTime: ((ZonedDateTime) -> Unit)? = null, onPick: (ZonedDateTime) -> Unit) {
    var date by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(false) }
    val v = value ?: Times.now().plusHours(1).withMinute(0).withSecond(0)
    Row {
        TextButton({ date = true }) { Text(if (value == null) "選日期" else Times.date(v.toLocalDate()), style = MaterialTheme.typography.bodyLarge) }
        if (!dateOnly) TextButton({ time = true }) { Text(if (value == null) "選時間" else Times.time(v), style = MaterialTheme.typography.bodyLarge) }
        else if (onAddTime != null) TextButton({ time = true }) { Text("加時間") }
    }
    if (date) DateDialog(v.toLocalDate(), { date = false }) { onPick(it.atTime(v.toLocalTime()).atZone(Times.zone)) }
    if (time) TimeDialog(if (dateOnly) java.time.LocalTime.of(9, 0) else v.toLocalTime(), { time = false }) {
        val z = v.toLocalDate().atTime(it).atZone(Times.zone)
        if (dateOnly && onAddTime != null) onAddTime(z) else onPick(z)
    }
}

@Composable
private fun RemindRow(item: Item, onChange: (Item) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    val start = item.start?.takeIf { item.type != Item.TYPE_NOTE }
    val remind = item.remind
    EditorRow(R.drawable.ic_notifications, "提醒") {
        Box {
            TextButton({ if (start == null && remind == null) custom = true else open = true }) { Text(remindLabel(start, remind, item.allDay), style = MaterialTheme.typography.bodyLarge) }
            DropdownMenu(open, { open = false }) {
                if (start != null) remindOptions(start, item.allDay).forEach { (label, at) ->
                    DropdownMenuItem({ Text(label) }, { open = false; onChange(item.copy(remindAt = Times.format(at))) }, trailingIcon = { if (at == remind) Ico(R.drawable.ic_check, size = 18.dp) })
                }
                DropdownMenuItem({ Text("自訂時間…") }, { open = false; custom = true })
                if (remind != null) DropdownMenuItem({ Text("不提醒") }, { open = false; onChange(item.copy(remindAt = "")) })
            }
        }
    }
    if (custom) DateTimePick(remind ?: start ?: Times.now().plusHours(1).withMinute(0).withSecond(0), { custom = false }) { onChange(item.copy(remindAt = Times.format(it))) }
}

/** 先選日期、再選時間 */
@Composable
private fun DateTimePick(initial: ZonedDateTime, onDismiss: () -> Unit, onPick: (ZonedDateTime) -> Unit) {
    var picked by remember { mutableStateOf<java.time.LocalDate?>(null) }
    val d = picked
    if (d == null) DateDialog(initial.toLocalDate(), { if (picked == null) onDismiss() }) { picked = it }
    else TimeDialog(initial.toLocalTime(), onDismiss) { onPick(d.atTime(it).atZone(Times.zone)) }
}

internal fun remindOptions(start: ZonedDateTime, allDay: Boolean): List<Pair<String, ZonedDateTime>> =
    if (allDay) listOf(
        "當天 9:00" to start.toLocalDate().atTime(9, 0).atZone(Times.zone),
        "前一天 20:00" to start.toLocalDate().minusDays(1).atTime(20, 0).atZone(Times.zone),
    ) else listOf(
        "準時" to start, "5 分鐘前" to start.minusMinutes(5), "10 分鐘前" to start.minusMinutes(10), "30 分鐘前" to start.minusMinutes(30),
        "1 小時前" to start.minusHours(1), "1 天前" to start.minusDays(1),
    )

private fun remindLabel(start: ZonedDateTime?, remind: ZonedDateTime?, allDay: Boolean): String {
    if (remind == null) return "不提醒"
    return start?.let { s -> remindOptions(s, allDay).firstOrNull { it.second == remind }?.first } ?: Times.display(remind)
}
