package com.jaake.lifeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Recurrence
import com.jaake.lifeapp.data.Schedule
import com.jaake.lifeapp.ui.theme.LocalAppColors
import java.time.ZonedDateTime

/** 可打勾的任務與鬧鐘。右滑完成、左滑刪除，都可以復原。 */
@Composable
fun TodoScreen(all: List<Item>, now: ZonedDateTime, actions: AppActions) {
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val mine = remember(all) { all.filter { it.type == Item.TYPE_TASK || it.type == Item.TYPE_ALARM || (it.type == Item.TYPE_EVENT && it.anchor == null) } }
    val active = tag?.takeIf { t -> mine.any { t in it.tagList } }
    val filtered = mine.filter { active == null || active in it.tagList }
    val buckets = remember(filtered, now) { Schedule.buckets(filtered, now) }
    val alarms = filtered.filter { it.type == Item.TYPE_ALARM }
        .sortedWith(compareBy({ Recurrence.nextTrigger(it, now) == null }, { it.remind?.toLocalTime() })) // 還會響的排前面
    val done = filtered.filter { it.type == Item.TYPE_TASK && it.done }.sortedByDescending { it.updatedAt }

    Column(Modifier.fillMaxSize()) {
        TagFilterRow(mine, active) { tag = it }
        if (filtered.isEmpty()) {
            EmptyState(R.drawable.ic_task_alt, "沒有待辦", "直接打一句話就能新增，例如「明天下午3點 繳電話費」。") {
                Button({ actions.quickAdd(Item.TYPE_TASK) }) { Text("新增待辦") }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            buckets.forEach { (bucket, list) ->
                val overdue = bucket == Schedule.Bucket.OVERDUE
                item(key = bucket.name) {
                    SectionTitle(bucket.label, count = list.size, color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) {
                        if (overdue && list.any { it.repeat.isBlank() }) TextButton({ actions.postpone(list, now.toLocalDate()) }) { Text("延到今天") }
                    }
                }
                items(list, key = { it.id }) { SwipeRow(it, actions, Modifier.animateItem()) { TaskRow(it, now, actions) } }
            }
            if (alarms.isNotEmpty()) {
                item(key = "alarms") { SectionTitle("鬧鐘", count = alarms.size) }
                items(alarms, key = { it.id }) { AlarmRow(it, now, actions, Modifier.animateItem()) }
            }
            if (done.isNotEmpty()) {
                item(key = "done") {
                    SectionTitle("已完成", count = done.size) {
                        if (showDone) TextButton({ confirmClear = true }) { Text("清除") }
                        TextButton({ showDone = !showDone }) { Text(if (showDone) "收合" else "展開") }
                    }
                }
                if (showDone) items(done, key = { it.id }) { SwipeRow(it, actions, Modifier.animateItem()) { TaskRow(it, now, actions) } }
            }
        }
    }
    if (confirmClear) ConfirmDialog(
        "清除 ${done.size} 筆已完成的任務？", "會移到垃圾桶，之後還可以還原。", "清除", true, { confirmClear = false },
    ) { actions.delete(done) }
}

@Composable
private fun SwipeRow(item: Item, actions: AppActions, modifier: Modifier, content: @Composable () -> Unit) {
    val current by rememberUpdatedState(item)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                SwipeToDismissBoxValue.StartToEnd -> actions.toggleDone(current)
                SwipeToDismissBoxValue.EndToStart -> actions.delete(listOf(current))
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false // 動作由資料變動反映；列彈回原位，復原時才不會卡在滑開的狀態
        },
        positionalThreshold = { it * 0.35f },
    )
    SwipeToDismissBox(
        state, modifier = modifier,
        enableDismissFromStartToEnd = item.type == Item.TYPE_TASK,
        backgroundContent = {
            val toDone = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val c = LocalAppColors.current
            val bg = if (toDone) c.task.container else MaterialTheme.colorScheme.errorContainer
            val fg = if (toDone) c.task.onContainer else MaterialTheme.colorScheme.onErrorContainer
            Box(Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp), if (toDone) Alignment.CenterStart else Alignment.CenterEnd) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Ico(if (toDone) R.drawable.ic_check else R.drawable.ic_delete, tint = fg)
                    Text(if (!toDone) "刪除" else if (item.done) "取消完成" else "完成", color = fg, style = MaterialTheme.typography.labelLarge)
                }
            }
        },
    ) { Box(Modifier.background(MaterialTheme.colorScheme.surface)) { content() } }
}
