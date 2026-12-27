package com.jaake.lifeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.NOTE_TINTS
import com.jaake.lifeapp.ui.theme.noteTint
import java.time.LocalDate

/** 長按任一筆出現的快速動作 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemMenuSheet(item: Item, actions: AppActions, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(item.displayTitle, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.type == Item.TYPE_NOTE) ColorRow(item.color, Modifier.padding(vertical = 8.dp)) { c -> actions.update(item) { it.copy(color = c) } }
            @Composable fun row(icon: Int, label: String, color: Color = MaterialTheme.colorScheme.onSurface, run: () -> Unit) =
                Row(Modifier.fillMaxWidth().clickable { onDismiss(); run() }.heightIn(min = 52.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ico(icon, tint = color)
                    Text(label, Modifier.padding(start = 20.dp), style = MaterialTheme.typography.bodyLarge, color = color)
                }
            row(R.drawable.ic_keep, if (item.pinned) "取消釘選" else "釘選（同時顯示在通知欄）") {
                actions.update(item, if (item.pinned) "已取消釘選" else "已釘選") { it.copy(pinned = !it.pinned) }
            }
            if (item.type == Item.TYPE_TASK && !item.done && item.anchor != null && item.repeat.isBlank()) {
                val today = LocalDate.now(Times.zone)
                row(R.drawable.ic_schedule, "延到明天") { actions.postpone(listOf(item), today.plusDays(1)) }
                row(R.drawable.ic_schedule, "延到下週一") { actions.postpone(listOf(item), today.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))) }
            }
            if (item.type == Item.TYPE_NOTE) row(R.drawable.ic_task_alt, "轉成待辦") { actions.update(item, "已轉成待辦") { it.copy(type = Item.TYPE_TASK) } }
            row(R.drawable.ic_content_copy, "複製一份") {
                actions.create(item.copy(id = Repo.newItem(item.type).id, createdAt = "", updatedAt = "", done = false, pinned = false, source = "app"))
            }
            row(R.drawable.ic_share, "分享") { actions.share(item) }
            row(R.drawable.ic_delete, "刪除", MaterialTheme.colorScheme.error) { actions.delete(listOf(item)) }
        }
    }
}

@Composable
fun ColorRow(selected: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        NOTE_TINTS.forEach { t ->
            val on = t.id == selected
            Box(
                Modifier.size(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { onPick(t.id) }.semantics { contentDescription = "底色 ${t.label}" },
                Alignment.Center,
            ) {
                Box(
                    Modifier.size(34.dp).background(noteTint(t.id, MaterialTheme.colorScheme.surfaceContainerHighest), CircleShape)
                        .border(if (on) 2.5.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    Alignment.Center,
                ) { if (on) Ico(R.drawable.ic_check, size = 18.dp, tint = MaterialTheme.colorScheme.onSurface) }
            }
        }
    }
}
