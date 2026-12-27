package com.jaake.lifeapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Checklist
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Occurrence
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Recurrence
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.LocalAppColors
import java.time.LocalDate
import java.time.ZonedDateTime

/** 行程列：左邊時間、色條、標題與附註；任務右邊可打勾。「今天」和「行事曆」共用。 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun AgendaRow(o: Occurrence, day: LocalDate, now: ZonedDateTime, actions: AppActions, modifier: Modifier = Modifier) {
    val item = o.item
    val accent = LocalAppColors.current.of(item.type)
    val over = when {
        item.allDay -> day.isBefore(now.toLocalDate())
        item.type == Item.TYPE_TASK -> false // 沒做完的任務不淡化
        else -> (o.end ?: o.start).isBefore(now)
    }
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { actions.open(item) }, onLongClick = { actions.menu(item) }, onLongClickLabel = "更多動作")
            .padding(start = 20.dp, end = 8.dp)
            .heightIn(min = 60.dp)
            .height(IntrinsicSize.Min)
            .alpha(if (over) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(52.dp), horizontalAlignment = Alignment.Start) {
            val startsToday = o.start.toLocalDate() == day
            Text(
                if (item.allDay) "整天" else if (startsToday) Times.time(o.start) else "延續",
                style = MaterialTheme.typography.titleSmall,
            )
            val end = o.end
            if (!item.allDay && end != null) {
                Text(
                    if (end.toLocalDate() == day) Times.time(end) else "隔日",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.padding(vertical = 9.dp).width(4.dp).fillMaxHeight().background(accent.strong, CircleShape))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 9.dp, bottom = 9.dp)) {
            Text(
                item.displayTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (item.isFinished) TextDecoration.LineThrough else null,
            )
            ItemMeta(item, showTime = false, now = now)
        }
        if (item.type == Item.TYPE_TASK) CheckCircle(item.done, "完成「${item.displayTitle}」", accent.strong) { actions.toggleDone(item) }
        else if (item.pinned) Ico(R.drawable.ic_keep_fill, "已釘選", Modifier.padding(end = 12.dp), MaterialTheme.colorScheme.onSurfaceVariant, 16.dp)
    }
}

/** 待辦列：左邊打勾、標題、到期與附註。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TaskRow(item: Item, now: ZonedDateTime, actions: AppActions, modifier: Modifier = Modifier) {
    val accent = LocalAppColors.current.of(item.type)
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { actions.open(item) }, onLongClick = { actions.menu(item) }, onLongClickLabel = "更多動作")
            .padding(start = 8.dp, end = 16.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.type == Item.TYPE_TASK) CheckCircle(item.done, "完成「${item.displayTitle}」", accent.strong) { actions.toggleDone(item) }
        else Box(Modifier.size(48.dp), Alignment.Center) { Ico(typeIcon(item.type), tint = accent.strong, size = 22.dp) }
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Text(
                item.displayTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            ItemMeta(item, showTime = true, now = now)
        }
        if (item.pinned) Ico(R.drawable.ic_keep_fill, "已釘選", tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
    }
}

/** 標題下面那一行：時間、重複、提醒、清單進度、標籤 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemMeta(item: Item, showTime: Boolean, now: ZonedDateTime) {
    val overdue = item.isOverdue(now)
    val rule = RRule.parse(item.repeat)
    val (checked, total) = Checklist.progress(item.body)
    val next = if (item.type != Item.TYPE_ALARM && item.remindAt.isNotBlank()) Recurrence.nextTrigger(item, now) else null
    val anchor = item.anchor
    val showsTime = showTime && anchor != null
    if (!showsTime && rule == null && next == null && total == 0 && item.tagList.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        if (showsTime) MetaText(null, Times.display(anchor, item.allDay), if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (rule != null) MetaText(R.drawable.ic_repeat, rule.label())
        // 提醒和顯示的時間相同就不重複寫
        if (next != null) MetaText(R.drawable.ic_notifications, if (next == anchor) "準時" else if (anchor?.toLocalDate() == next.toLocalDate()) Times.time(next) else Times.display(next))
        if (total > 0) MetaText(R.drawable.ic_checklist, "$checked/$total")
        if (item.tagList.isNotEmpty()) TagText(item.tagList)
    }
}

/** 鬧鐘列：大字時間＋開關 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlarmRow(item: Item, now: ZonedDateTime, actions: AppActions, modifier: Modifier = Modifier) {
    val at = item.remind
    val next = Recurrence.nextTrigger(item, now)
    val on = next != null
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { actions.open(item) }, onLongClick = { actions.menu(item) }, onLongClickLabel = "更多動作")
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).alpha(if (on) 1f else 0.55f)) {
            Text(at?.let { Times.time(it) } ?: "--:--", style = MaterialTheme.typography.displaySmall)
            Text(
                listOfNotNull(
                    item.displayTitle,
                    RRule.parse(item.repeat)?.label() ?: at?.let { if (on) Times.date(it.toLocalDate()) else null },
                    if (!on) (if (item.done) "已關閉" else "已響過") else null,
                ).joinToString("・"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(on, { actions.setAlarm(item, it) }, Modifier.semantics { contentDescription = "鬧鐘「${item.displayTitle}」" })
    }
}

/** 時間軸上的「現在」線 */
@Composable
fun NowLine(now: ZonedDateTime) {
    val c = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(Times.time(now), Modifier.width(50.dp), style = MaterialTheme.typography.labelMedium, color = c, textAlign = TextAlign.Start)
        Box(Modifier.size(8.dp).background(c, CircleShape))
        Box(Modifier.weight(1f).height(1.5.dp).background(c.copy(alpha = 0.5f)))
    }
}
