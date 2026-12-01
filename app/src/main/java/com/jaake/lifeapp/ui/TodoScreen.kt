package com.jaake.lifeapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.reminder.ReminderScheduler

/** 可打勾的任務（類似 Google Tasks）與鬧鐘。 */
@Composable
fun TodoScreen(all: List<Item>, modifier: Modifier, onOpen: (Item) -> Unit, onToggleDone: (Item) -> Unit) {
    val todos = all.filter { it.type == Item.TYPE_TASK || it.type == Item.TYPE_ALARM }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val filtered = todos.filter { tag == null || tag in it.tagList }
    val open = filtered.filter { !it.done }
        .sortedWith(compareBy<Item, Long?>(nullsLast()) { it.anchor?.toEpochSecond() }.thenByDescending { it.updatedAt })
    val done = filtered.filter { it.done }.sortedByDescending { it.updatedAt }

    Column(modifier.fillMaxSize()) {
        TagFilterRow(todos, tag) { tag = it }
        if (filtered.isEmpty()) {
            EmptyHint("沒有待辦，按右下角 ＋ 新增")
            return@Column
        }
        LazyColumn {
            items(open, key = { it.id }) { TodoRow(it, onOpen, onToggleDone) }
            if (done.isNotEmpty()) {
                item {
                    TextButton(onClick = { showDone = !showDone }, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(if (showDone) "隱藏已完成（${done.size}）" else "顯示已完成（${done.size}）")
                    }
                }
                if (showDone) items(done, key = { it.id }) { TodoRow(it, onOpen, onToggleDone) }
            }
        }
    }
}

@Composable
private fun TodoRow(item: Item, onOpen: (Item) -> Unit, onToggleDone: (Item) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpen(item) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.type == Item.TYPE_TASK) {
            Checkbox(checked = item.done, onCheckedChange = { onToggleDone(item) })
        } else {
            Text("⏰", Modifier.width(48.dp).padding(start = 12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
            )
            val sub = buildList {
                item.anchor?.let { add(Times.display(it, item.allDay)) }
                RRule.parse(item.repeat)?.let { add("🔁 ${it.label()}") }
                if (item.remindAt.isNotBlank() && item.type == Item.TYPE_TASK) {
                    ReminderScheduler.nextTrigger(item, Times.now())?.let { add("🔔 ${Times.display(it)}") }
                }
                if (item.tagList.isNotEmpty()) add(item.tagList.joinToString(" ") { "#$it" })
            }
            if (sub.isNotEmpty()) {
                Text(sub.joinToString("　"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (item.pinned) Text("📌")
    }
    HorizontalDivider()
}
