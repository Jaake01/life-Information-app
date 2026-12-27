package com.jaake.lifeapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaake.lifeapp.AppPrefs
import com.jaake.lifeapp.MonthStyle
import com.jaake.lifeapp.R
import com.jaake.lifeapp.data.Item
import com.jaake.lifeapp.data.Lunar
import com.jaake.lifeapp.data.Occurrence
import com.jaake.lifeapp.data.Repo
import com.jaake.lifeapp.data.Schedule
import com.jaake.lifeapp.data.Times
import com.jaake.lifeapp.ui.theme.LocalAppColors
import kotlinx.coroutines.flow.drop
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class CalMode(val label: String) { MONTH("月"), WEEK("週"), DAY("日") }

private const val PAGES = 4800
private const val CENTER = PAGES / 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(items: List<Item>, now: ZonedDateTime, selected: LocalDate, onSelect: (LocalDate) -> Unit, actions: AppActions, initialMode: CalMode = CalMode.MONTH) {
    val prefs by AppPrefs.flow.collectAsState()
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    val today = now.toLocalDate()
    val visible = remember(items) { items.filter { !it.isFinished && !(it.type == Item.TYPE_NOTE && it.anchor == null) } }
    val firstDow = if (prefs.sundayFirst) DayOfWeek.SUNDAY else DayOfWeek.MONDAY

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title(selected, mode, firstDow), style = MaterialTheme.typography.titleLarge)
                if (mode == CalMode.DAY && prefs.showLunar) Lunar.of(selected).let {
                    Text(listOfNotNull(it.full, it.festival).joinToString("・"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (selected != today) TextButton({ onSelect(today) }) { Text("今天") }
            SingleChoiceSegmentedButtonRow {
                CalMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(mode == m, { mode = m }, SegmentedButtonDefaults.itemShape(i, 3), Modifier.width(48.dp), icon = {}) { Text(m.label) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when (mode) {
            CalMode.MONTH -> MonthPage(visible, now, selected, firstDow, prefs.monthStyle, prefs.showLunar, onSelect, { onSelect(it); mode = CalMode.DAY }, actions)
            CalMode.WEEK -> {
                val start = selected.with(TemporalAdjusters.previousOrSame(firstDow))
                Paged(ChronoUnit.WEEKS.between(LocalDate.of(2000, 1, 3).with(TemporalAdjusters.previousOrSame(firstDow)), start), { onSelect(selected.plusWeeks(it)) }) { delta ->
                    val s = start.plusWeeks(delta)
                    TimeGrid((0L..6L).map { s.plusDays(it) }, visible, now, { onSelect(it); mode = CalMode.DAY }, actions)
                }
            }
            CalMode.DAY -> Paged(selected.toEpochDay(), { onSelect(selected.plusDays(it)) }) { delta ->
                TimeGrid(listOf(selected.plusDays(delta)), visible, now, {}, actions)
            }
        }
    }
}

/**
 * 可以左右滑的頁面。index 是「第幾個月／週／日」的絕對編號；
 * 滑到別頁時回報差幾頁，由外面改選取的日期。外面改日期時，頁面也會跟著跳。
 */
@Composable
private fun Paged(index: Long, onMove: (Long) -> Unit, modifier: Modifier = Modifier.fillMaxSize(), content: @Composable (Long) -> Unit) {
    val origin = rememberSaveable { index }
    val pager = rememberPagerState(CENTER) { PAGES }
    val target = (CENTER + (index - origin)).toInt().coerceIn(0, PAGES - 1)
    val move by rememberUpdatedState(onMove)
    val current by rememberUpdatedState(index)
    LaunchedEffect(target) {
        if (pager.currentPage != target) {
            if (kotlin.math.abs(pager.currentPage - target) <= 2) pager.animateScrollToPage(target) else pager.scrollToPage(target)
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { p ->
            val diff = origin + (p - CENTER) - current
            if (diff != 0L) move(diff)
        }
    }
    HorizontalPager(pager, modifier, beyondViewportPageCount = 0, key = { it }) { page -> content(origin + (page - CENTER) - index) }
}

// ---------------- 月 ----------------

@Composable
private fun MonthPage(
    items: List<Item>, now: ZonedDateTime, selected: LocalDate, firstDow: DayOfWeek, style: MonthStyle, lunar: Boolean,
    onSelect: (LocalDate) -> Unit, onOpenDay: (LocalDate) -> Unit, actions: AppActions,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp)) {
            (0L..6L).map { firstDow.plus(it) }.forEach { d ->
                Text(
                    "一二三四五六日"[d.value - 1].toString(), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = if (d.value >= 6) LocalAppColors.current.holiday else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val month = selected.year * 12L + selected.monthValue - 1
        val agenda = style == MonthStyle.AGENDA
        Paged(
            month, { onSelect(selected.plusMonths(it)) },
            if (agenda) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f),
        ) { delta ->
            val first = selected.withDayOfMonth(1).plusMonths(delta)
            val gridStart = first.with(TemporalAdjusters.previousOrSame(firstDow))
            // 固定 6 列，換月時下面的清單才不會上下跳
            val occ = remember(items, gridStart) { Schedule.byDay(items, gridStart, gridStart.plusDays(42)) }
            Column(Modifier.padding(horizontal = 8.dp).let { if (agenda) it else it.fillMaxHeight().padding(bottom = 8.dp) }) {
                for (w in 0 until 6) Row(if (agenda) Modifier.height(if (lunar) 52.dp else 44.dp) else Modifier.weight(1f)) {
                    for (d in 0 until 7) {
                        val day = gridStart.plusDays((w * 7 + d).toLong())
                        DayCell(day, day.month == first.month, day == now.toLocalDate(), day == selected && delta == 0L, occ[day].orEmpty(), agenda, lunar, Modifier.weight(1f).fillMaxHeight()) {
                            if (agenda && day != selected) onSelect(day) else onOpenDay(day)
                        }
                    }
                }
            }
        }
        if (agenda) {
            HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            val list = remember(items, selected) { Schedule.byDay(items, selected, selected.plusDays(1))[selected].orEmpty() }
            val info = remember(selected) { Lunar.of(selected) }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
                item {
                    Text(
                        "${selected.monthValue}/${selected.dayOfMonth} ${Times.weekday(selected)}" + if (lunar) "・${info.festival ?: info.full}" else "",
                        Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (list.isEmpty()) item { Text("這天沒有安排", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, key = { it.item.id + it.start }) { AgendaRow(it, selected, now, actions) }
            }
        }
    }
}

@Composable
private fun DayCell(day: LocalDate, inMonth: Boolean, isToday: Boolean, isSelected: Boolean, list: List<Occurrence>, dots: Boolean, lunar: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    val scheme = MaterialTheme.colorScheme
    val info = if (lunar) remember(day) { Lunar.of(day) } else null
    val numColor = when {
        isToday -> scheme.onPrimary
        info?.festival != null || day.dayOfWeek.value >= 6 -> colors.holiday
        else -> scheme.onSurface
    }
    Column(
        modifier.padding(1.dp).clip(MaterialTheme.shapes.small)
            .background(if (isSelected) scheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                selected = isSelected
                contentDescription = "${day.monthValue}月${day.dayOfMonth}日" + (if (isToday) "，今天" else "") + (info?.festival?.let { "，$it" } ?: "") + "，${list.size} 項"
            }
            .alpha(if (inMonth) 1f else 0.38f).padding(top = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(24.dp).background(if (isToday) scheme.primary else Color.Transparent, CircleShape), Alignment.Center) {
            Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleSmall, color = numColor)
        }
        if (info != null) Text(
            info.festival?.take(4) ?: info.short, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp), maxLines = 1,
            color = if (info.festival != null) colors.holiday else scheme.onSurfaceVariant,
        )
        if (dots) Row(Modifier.padding(top = 3.dp).height(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // 一種類別一個點，不是一筆一個點
            list.map { it.item.type }.distinct().take(4).forEach { Box(Modifier.size(5.dp).background(colors.of(it).strong, CircleShape)) }
        } else BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 2.dp)) {
            val fit = (maxHeight / 16.dp).toInt()
            val show = if (list.size > fit) (fit - 1).coerceAtLeast(0) else list.size
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                list.take(show).forEach { o ->
                    val a = colors.of(o.item.type)
                    Text(
                        o.item.displayTitle, Modifier.fillMaxWidth().height(15.dp).clip(MaterialTheme.shapes.extraSmall).background(a.container).padding(horizontal = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 15.sp), color = a.onContainer, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    )
                }
                if (list.size > show) Text("+${list.size - show}", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = scheme.onSurfaceVariant)
            }
        }
    }
}

// ---------------- 週／日時間軸 ----------------

private val HOUR = 56.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimeGrid(days: List<LocalDate>, items: List<Item>, now: ZonedDateTime, onDay: (LocalDate) -> Unit, actions: AppActions) {
    val occ = remember(items, days) { Schedule.byDay(items, days.first(), days.last().plusDays(1)) }
    val today = now.toLocalDate()
    val single = days.size == 1
    val scheme = MaterialTheme.colorScheme
    val colors = LocalAppColors.current
    val gutter = 48.dp

    Column(Modifier.fillMaxSize()) {
        if (!single) Row(Modifier.padding(start = gutter, end = 4.dp)) {
            days.forEach { d ->
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable { onDay(d) }.padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Times.weekday(d).drop(1), style = MaterialTheme.typography.labelSmall, color = if (d.dayOfWeek.value >= 6) colors.holiday else scheme.onSurfaceVariant)
                    Box(Modifier.size(28.dp).background(if (d == today) scheme.primary else Color.Transparent, CircleShape), Alignment.Center) {
                        Text("${d.dayOfMonth}", style = MaterialTheme.typography.titleSmall, color = if (d == today) scheme.onPrimary else scheme.onSurface)
                    }
                }
            }
        }
        // 整天的項目固定在最上面
        val whole = days.map { d -> occ[d].orEmpty().filter { Schedule.spansWholeDay(it, d) } }
        if (whole.any { it.isNotEmpty() }) Row(Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState()).padding(end = 4.dp, bottom = 4.dp)) {
            Text("整天", Modifier.width(gutter).padding(top = 4.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            whole.forEach { list ->
                Column(Modifier.weight(1f).padding(horizontal = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    list.forEach { o ->
                        val a = colors.of(o.item.type)
                        Text(
                            o.item.displayTitle,
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).background(a.container)
                                .combinedClickable(onClick = { actions.open(o.item) }, onLongClick = { actions.menu(o.item) })
                                .padding(horizontal = if (single) 10.dp else 3.dp, vertical = if (single) 7.dp else 2.dp),
                            style = if (single) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall, color = a.onContainer, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

        val density = LocalDensity.current
        // 打開時捲到第一件事（或現在）的前一小時
        val firstMin = remember(days) {
            days.flatMap { d -> Schedule.layoutDay(d, occ[d].orEmpty()).map { it.startMin } }.minOrNull()
        }
        val startMin = if (today in days) minOf(firstMin ?: 1440, now.hour * 60) else firstMin ?: (8 * 60)
        val scroll = rememberScrollState(with(density) { (HOUR * ((startMin / 60f) - 1f).coerceAtLeast(0f)).roundToPx() })
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 88.dp, end = 4.dp, top = 8.dp)) {
            Box(Modifier.width(gutter).height(HOUR * 24)) {
                for (h in 1..23) Text(
                    "%02d:00".format(h), Modifier.offset(y = HOUR * h - 8.dp).fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant,
                )
            }
            days.forEach { d ->
                val blocks = remember(occ, d) { Schedule.layoutDay(d, occ[d].orEmpty()) }
                BoxWithConstraints(
                    Modifier.weight(1f).height(HOUR * 24).semantics { contentDescription = "${d.monthValue}月${d.dayOfMonth}日時間軸" }
                        // 點空白處：在那個整點或半點新增行程
                        .pointerInput(d) {
                            detectTapGestures { p ->
                                val min = (p.y / HOUR.toPx() * 2).toInt().coerceIn(0, 47) * 30
                                val s = d.atStartOfDay(Times.zone).plusMinutes(min.toLong())
                                actions.create(Repo.newItem(Item.TYPE_EVENT).copy(startAt = Times.format(s), endAt = Times.format(s.plusHours(1)), remindAt = eventRemind(s)))
                            }
                        }
                ) {
                    for (h in 0..23) HorizontalDivider(Modifier.offset(y = HOUR * h), color = scheme.outlineVariant.copy(alpha = 0.35f))
                    if (!single) Box(Modifier.fillMaxHeight().width(0.5.dp).background(scheme.outlineVariant.copy(alpha = 0.35f)))
                    blocks.forEach { b ->
                        val a = colors.of(b.occ.item.type)
                        val w = maxWidth / b.columns
                        val hgt = HOUR * ((b.endMin - b.startMin) / 60f)
                        Row(
                            Modifier.offset(x = w * b.column, y = HOUR * (b.startMin / 60f)).width(w).height(hgt).padding(1.dp)
                                .clip(MaterialTheme.shapes.extraSmall).background(a.container)
                                .combinedClickable(onClick = { actions.open(b.occ.item) }, onLongClick = { actions.menu(b.occ.item) }),
                        ) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(a.strong))
                            Column(Modifier.padding(horizontal = if (single) 8.dp else 3.dp, vertical = if (single) 3.dp else 1.dp)) {
                                Text(
                                    b.occ.item.displayTitle, color = a.onContainer, overflow = TextOverflow.Ellipsis,
                                    style = if (single) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelSmall,
                                    maxLines = if (single) 1 else (hgt / 15.dp).toInt().coerceAtLeast(1),
                                )
                                if (single && hgt >= 44.dp) Text(
                                    Times.time(b.occ.start) + (b.occ.end?.let { "–" + Times.time(it) } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, color = a.onContainer.copy(alpha = 0.8f), maxLines = 1,
                                )
                            }
                        }
                    }
                    if (d == today) Row(Modifier.offset(y = HOUR * ((now.hour * 60 + now.minute) / 60f) - 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(scheme.primary, CircleShape))
                        Box(Modifier.weight(1f).height(1.5.dp).background(scheme.primary))
                    }
                }
            }
        }
    }
}

private fun eventRemind(s: ZonedDateTime): String =
    AppPrefs.current.eventLeadMinutes.let { if (it < 0) "" else Times.format(s.minusMinutes(it.toLong())) }

private fun title(d: LocalDate, mode: CalMode, firstDow: DayOfWeek): String = when (mode) {
    CalMode.MONTH -> "${d.year} 年 ${d.monthValue} 月"
    CalMode.WEEK -> {
        val s = d.with(TemporalAdjusters.previousOrSame(firstDow))
        val e = s.plusDays(6)
        "${s.monthValue}/${s.dayOfMonth} – ${e.monthValue}/${e.dayOfMonth}"
    }
    CalMode.DAY -> "${d.monthValue} 月 ${d.dayOfMonth} 日 ${Times.weekday(d)}"
}
