package com.jaake.lifeapp.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import java.time.ZonedDateTime

/** 新增／編輯任何一筆（記事、任務、行程、鬧鐘）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditor(initial: Item, onDismiss: () -> Unit, onSave: (Item) -> Unit, onDelete: (Item) -> Unit) {
    val context = LocalContext.current
    var item by remember(initial.id) { mutableStateOf(initial) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = initial.updatedAt.isBlank()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(if (isNew) "新增" else "編輯", style = MaterialTheme.typography.titleLarge)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Item.TYPE_LABELS.forEach { (type, label) ->
                        FilterChip(selected = item.type == type, onClick = { item = item.copy(type = type) }, label = { Text(label) })
                    }
                }

                OutlinedTextField(item.title, { item = item.copy(title = it) }, Modifier.fillMaxWidth(), label = { Text("標題") }, singleLine = true)
                OutlinedTextField(item.body, { item = item.copy(body = it) }, Modifier.fillMaxWidth(), label = { Text("內容") }, minLines = 3)
                OutlinedTextField(item.tags, { item = item.copy(tags = it) }, Modifier.fillMaxWidth(), label = { Text("標籤（用逗號分隔）") }, singleLine = true)

                if (item.type == Item.TYPE_EVENT || item.type == Item.TYPE_TASK) {
                    SwitchRow("整天", item.allDay) { item = item.copy(allDay = it) }
                }
                if (item.type != Item.TYPE_ALARM) {
                    TimeField(
                        label = if (item.type == Item.TYPE_TASK) "到期" else "開始",
                        value = item.start, dateOnly = item.allDay,
                        onPick = { picked ->
                            // 行程改開始時間時，結束時間跟著平移
                            val oldStart = item.start
                            val oldEnd = item.end
                            val newEnd = if (item.type == Item.TYPE_EVENT && oldStart != null && oldEnd != null)
                                picked.plus(java.time.Duration.between(oldStart, oldEnd)) else oldEnd
                            item = item.copy(startAt = Times.format(picked), endAt = newEnd?.let { Times.format(it) } ?: item.endAt)
                        },
                        onClear = { item = item.copy(startAt = "") },
                        context = context,
                    )
                }
                if (item.type == Item.TYPE_EVENT) {
                    TimeField("結束", item.end, item.allDay, { item = item.copy(endAt = Times.format(it)) }, { item = item.copy(endAt = "") }, context)
                }
                TimeField(
                    label = if (item.type == Item.TYPE_ALARM) "鬧鐘時間" else "提醒",
                    value = item.remind, dateOnly = false,
                    onPick = { item = item.copy(remindAt = Times.format(it)) },
                    onClear = { item = item.copy(remindAt = "") },
                    context = context,
                )

                Text("重複", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val presets = RRule.PRESETS
                    presets.forEach { (rule, label) ->
                        FilterChip(selected = item.repeat == rule, onClick = { item = item.copy(repeat = rule) }, label = { Text(label) })
                    }
                    if (item.repeat !in presets.keys) {
                        FilterChip(selected = true, onClick = {}, label = { Text("自訂：" + (RRule.parse(item.repeat)?.label() ?: item.repeat)) })
                    }
                }

                if (item.type == Item.TYPE_TASK) SwitchRow("已完成", item.done) { item = item.copy(done = it) }
                SwitchRow("釘在通知欄（鎖定畫面也看得到）", item.pinned) { item = item.copy(pinned = it) }

                if (!isNew) {
                    Text(
                        "來源：${item.source}　建立：${item.createdAt}\n最後修改：${item.updatedAt}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onSave(item) }, enabled = item.title.isNotBlank() || item.body.isNotBlank()) { Text("儲存") }
                    OutlinedButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.weight(1f))
                    if (!isNew) TextButton(onClick = { confirmDelete = true }) { Text("刪除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("刪除這筆？") },
            text = { Text("會標記為已刪除並同步到試算表（不會真的刪列）。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(item) }) { Text("刪除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TimeField(
    label: String,
    value: ZonedDateTime?,
    dateOnly: Boolean,
    onPick: (ZonedDateTime) -> Unit,
    onClear: () -> Unit,
    context: android.content.Context,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = { pickDateTime(context, value, dateOnly, onPick) }) {
            Text(if (value == null) "未設定" else Times.display(value, dateOnly))
        }
        if (value != null) TextButton(onClick = onClear) { Text("清除") }
    }
}
