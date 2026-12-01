package com.jaake.lifeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.RRule
import com.jaake.lifeapp.data.Times
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** 行事曆上的一次發生（重複項目會展開成多次）。 */
data class Occurrence(val item: Item, val start: ZonedDateTime, val end: ZonedDateTime?)

/** 把項目展開到 [from, to) 每一天。 */
fun occurrencesByDay(items: List<Item>, from: LocalDate, to: LocalDate): Map<LocalDate, List<Occurrence>> {
    val zone = Times.zone
    val fromZ = from.atStartOfDay(zone)
    val toZ = to.atStartOfDay(zone)
    val out = HashMap<LocalDate, MutableList<Occurrence>>()
    for (item in items) {
        if (item.deleted) continue
        val anchor = item.anchor ?: continue
        val duration = item.end?.takeIf { item.type == Item.TYPE_EVENT && it.isAfter(anchor) }
            ?.let { Duration.between(anchor, it) }
        val rule = RRule.parse(item.repeat)
        val starts = if (rule != null) {
            rule.between(anchor, fromZ.minus(duration ?: Duration.ZERO).minusDays(1), toZ)
        } else listOf(anchor)
        for (s in starts) {
            val e = duration?.let { s.plus(it) }
            var d = s.toLocalDate()
            // 跨日行程：每一天都顯示；結束在午夜整點的不算那一天
            val last = e?.let { if (it.toLocalTime().toSecondOfDay() == 0 && it.toLocalDate() > d) it.toLocalDate().minusDays(1) else it.toLocalDate() } ?: d
            while (!d.isAfter(last)) {
                if (!d.isBefore(from) && d.isBefore(to)) out.getOrPut(d) { mutableListOf() }.add(Occurrence(item, s, e))
                d = d.plusDays(1)
            }
        }
    }
    return out.mapValues { (_, v) -> v.sortedWith(compareBy<Occurrence> { !it.item.allDay }.thenBy { it.start }) }
}

private enum class Mode(val label: String) { MONTH("月"), WEEK("週"), DAY("日") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    items: List<Item>,
    modifier: Modifier,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    onOpen: (Item) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(Mode.MONTH) }
    val visible = items.filter { it.type != Item.TYPE_TASK || !it.done }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onSelect(step(selected, mode, -1)) }) { Text("‹", fontSize = 22.sp) }
            Text(title(selected, mode), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { onSelect(step(selected, mode, 1)) }) { Text("›", fontSize = 22.sp) }
            TextButton(onClick = { onSelect(LocalDate.now()) }) { Text("今天") }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Mode.entries.forEach { m -> FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) }) }
        }
        when (mode) {
            Mode.MONTH -> MonthView(visible, selected, onDayClick = { onSelect(it); mode = Mode.DAY })
            Mode.WEEK -> {
                val start = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val occ = remember(visible, start) { occurrencesByDay(visible, start, start.plusDays(7)) }
                LazyColumn(Modifier.fillMaxSize()) {
                    (0L until 7L).map { start.plusDays(it) }.forEach { day ->
                        item(key = day.toString()) {
                            DayHeader(day) { onSelect(day); mode = Mode.DAY }
                        }
                        val list = occ[day].orEmpty()
                        if (list.isEmpty()) item { Text("　—", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline) }
                        items(list) { OccurrenceRow(it, onOpen) }
                    }
                }
            }
            Mode.DAY -> {
                val occ = remember(visible, selected) { occurrencesByDay(visible, selected, selected.plusDays(1)) }
                val list = occ[selected].orEmpty()
                if (list.isEmpty()) EmptyHint("這天沒有行程，按 ＋ 新增")
                LazyColumn(Modifier.fillMaxSize()) { items(list) { OccurrenceRow(it, onOpen) } }
            }
        }
    }
}

@Composable
private fun MonthView(items: List<Item>, selected: LocalDate, onDayClick: (LocalDate) -> Unit) {
    val first = selected.withDayOfMonth(1)
    val gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val occ = remember(items, gridStart) { occurrencesByDay(items, gridStart, gridStart.plusDays(42)) }
    val today = LocalDate.now()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp)) {
        Row {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
            }
        }
        for (w in 0 until 6) {
            Row {
                for (d in 0 until 7) {
                    val day = gridStart.plusDays((w * 7 + d).toLong())
                    val inMonth = day.month == first.month
                    Column(
                        Modifier
                            .weight(1f)
                            .height(86.dp)
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                            .clickable { onDayClick(day) }
                            .padding(2.dp)
                    ) {
                        Text(
                            day.dayOfMonth.toString(),
                            fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                day == today -> MaterialTheme.colorScheme.primary
                                inMonth -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.outline
                            },
                            fontSize = 12.sp,
                        )
                        val list = occ[day].orEmpty()
                        list.take(3).forEach { o ->
                            Text(
                                o.item.displayTitle,
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp)
                                    .background(itemColor(o.item).copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 2.dp),
                                color = androidx.compose.ui.graphics.Color.White,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Clip,
                            )
                        }
                        if (list.size > 3) Text("+${list.size - 3}", fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            (Item.TYPE_LABELS.map { (type, label) -> typeColor(type) to label } + (dealColor to "特價")).forEach { (color, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(10.dp).height(10.dp).background(color, RoundedCornerShape(2.dp)))
                    Text(" $label", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate, onClick: () -> Unit) {
    val label = "${day.monthValue}/${day.dayOfMonth}（${"一二三四五六日"[day.dayOfWeek.value - 1]}）"
    Text(
        label + if (day == LocalDate.now()) "　今天" else "",
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = if (day == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun OccurrenceRow(o: Occurrence, onOpen: (Item) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(o.item) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(36.dp).background(itemColor(o.item), RoundedCornerShape(2.dp)))
        Column(Modifier.padding(start = 10.dp)) {
            Text(o.item.displayTitle, style = MaterialTheme.typography.bodyLarge)
            val time = if (o.item.allDay) "整天" else buildString {
                append(Times.time(o.start))
                o.end?.let { append("–").append(Times.time(it)) }
            }
            val repeat = RRule.parse(o.item.repeat)?.let { "　🔁 ${it.label()}" }.orEmpty()
            Text("${Item.TYPE_LABELS[o.item.type] ?: o.item.type}　$time$repeat", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun step(d: LocalDate, mode: Mode, n: Long): LocalDate = when (mode) {
    Mode.MONTH -> d.plusMonths(n)
    Mode.WEEK -> d.plusWeeks(n)
    Mode.DAY -> d.plusDays(n)
}

private fun title(d: LocalDate, mode: Mode): String = when (mode) {
    Mode.MONTH -> "${d.year} 年 ${d.monthValue} 月"
    Mode.WEEK -> {
        val s = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        "${s.monthValue}/${s.dayOfMonth} – ${s.plusDays(6).monthValue}/${s.plusDays(6).dayOfMonth}"
    }
    Mode.DAY -> "${d.year}/${d.monthValue}/${d.dayOfMonth}（${"一二三四五六日"[d.dayOfWeek.value - 1]}）"
}
