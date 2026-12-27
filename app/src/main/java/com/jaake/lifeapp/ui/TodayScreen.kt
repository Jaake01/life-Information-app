package com.jaake.lifeapp.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.MainActivity
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Lunar
import com.jaake.lifeapp.data.Schedule
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.LocalAppColors
import com.jaake.lifeapp.ui.theme.noteTint
import java.time.ZonedDateTime

/** 打開 APP 的第一眼：逾期的、今天要做的、接下來的。 */
@Composable
fun TodayScreen(items: List<Item>, now: ZonedDateTime, actions: AppActions) {
    val today = now.toLocalDate()
    val plan = remember(items, now) { Schedule.today(items, now) }
    val tasksLeft = plan.occurrences.count { it.item.type == Item.TYPE_TASK } + plan.overdue.size
    val (allDay, timed) = plan.occurrences.partition { it.item.allDay }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "date") { DateHeader(now, plan.doneToday, plan.doneToday + tasksLeft) }
        item(key = "health") { HealthBanner { actions.go(Routes.REMINDERS) } }

        if (plan.overdue.isNotEmpty()) {
            item(key = "overdue") {
                SectionTitle("逾期", count = plan.overdue.size, color = MaterialTheme.colorScheme.error) {
                    if (plan.overdue.any { it.repeat.isBlank() }) TextButton({ actions.postpone(plan.overdue, today) }) { Text("延到今天") }
                }
            }
            items(plan.overdue, key = { "o" + it.id }) { TaskRow(it, now, actions, Modifier.animateItem()) }
        }

        item(key = "today") { SectionTitle("今天的安排") }
        if (plan.occurrences.isEmpty()) item(key = "empty") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(if (plan.doneToday > 0) "今天的事都做完了。" else "今天沒有安排。", style = MaterialTheme.typography.bodyLarge)
                TextButton({ actions.quickAdd(Item.TYPE_TASK) }, contentPadding = PaddingValues(0.dp)) { Text("加一件事") }
            }
        }
        items(allDay, key = { "a" + it.item.id }) { AgendaRow(it, today, now, actions, Modifier.animateItem()) }
        val split = timed.indexOfFirst { it.start.isAfter(now) }.let { if (it < 0) timed.size else it }
        items(timed.take(split), key = { "t" + it.item.id + it.start }) { AgendaRow(it, today, now, actions, Modifier.animateItem()) }
        if (timed.isNotEmpty()) item(key = "now") { NowLine(now) }
        items(timed.drop(split), key = { "t" + it.item.id + it.start }) { AgendaRow(it, today, now, actions, Modifier.animateItem()) }

        if (plan.countdowns.isNotEmpty()) {
            item(key = "cd") { SectionTitle("倒數") }
            item(key = "cdrow") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(plan.countdowns, key = { it.first.id }) { (item, days) -> CountdownCard(item, days) { actions.open(item) } }
                }
            }
        }
        if (plan.pinnedNotes.isNotEmpty()) {
            item(key = "pin") { SectionTitle("釘選的記事") }
            item(key = "pinrow") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(plan.pinnedNotes, key = { it.id }) { note ->
                        NoteCard(note, actions, Modifier.width(200.dp), maxLines = 4)
                    }
                }
            }
        }
        if (plan.upcoming.isNotEmpty()) {
            item(key = "next") { SectionTitle("接下來 7 天") }
            plan.upcoming.forEach { (day, list) ->
                item(key = "d$day") {
                    Text(
                        "${Times.date(day)}${if (Times.date(day).length <= 2) "・${Times.weekday(day)}" else ""}",
                        Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(list, key = { "u$day" + it.item.id + it.start }) { AgendaRow(it, day, now, actions) }
            }
        }
    }
}

@Composable
private fun DateHeader(now: ZonedDateTime, done: Int, total: Int) {
    val d = now.toLocalDate()
    val prefs by AppPrefs.flow.collectAsState()
    val lunar = remember(d) { Lunar.of(d) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${d.monthValue} 月 ${d.dayOfMonth} 日", style = MaterialTheme.typography.displaySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "星期" + Times.weekday(d).drop(1) + if (prefs.showLunar) "・${lunar.full}" else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (prefs.showLunar) lunar.festival?.let {
                    val c = LocalAppColors.current.alarm
                    Pill(it, c.container, c.onContainer)
                }
            }
        }
        if (total > 0) {
            val p by animateFloatAsState(done / total.toFloat(), label = "progress")
            Box(Modifier.size(60.dp).clearAndSetSemantics { contentDescription = "今天的任務完成 $done 件，共 $total 件" }, Alignment.Center) {
                CircularProgressIndicator(
                    progress = { p }, Modifier.fillMaxSize(), strokeWidth = 5.dp, strokeCap = StrokeCap.Round,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp,
                )
                Text("$done/$total", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** 通知或精準鬧鐘沒開時，在首頁直接講明後果 */
@Composable
private fun HealthBanner(onClick: () -> Unit) {
    val context = LocalContext.current
    val tick by MainActivity.resumeTick.collectAsState()
    val problems = remember(tick) { Health.check(context).filter { it.critical && !it.ok } }
    if (problems.isEmpty()) return
    Surface(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
        shape = MaterialTheme.shapes.medium, color = LocalAppColors.current.task.container, contentColor = LocalAppColors.current.task.onContainer,
    ) {
        Row(Modifier.clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ico(R.drawable.ic_warning)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("提醒可能不會準時響", style = MaterialTheme.typography.titleSmall)
                Text("還沒開啟：" + problems.joinToString("、") { it.label }, style = MaterialTheme.typography.bodySmall)
            }
            Ico(R.drawable.ic_chevron_right)
        }
    }
}

@Composable
private fun CountdownCard(item: Item, days: Long, onClick: () -> Unit) {
    val accent = LocalAppColors.current.of(item.type)
    val bg = noteTint(item.color, accent.container)
    val fg = if (item.color.isEmpty()) accent.onContainer else MaterialTheme.colorScheme.onSurface
    Surface(onClick, Modifier.width(150.dp), shape = MaterialTheme.shapes.medium, color = bg, contentColor = fg) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$days", style = MaterialTheme.typography.displaySmall)
                Text(" 天", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Text(item.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
