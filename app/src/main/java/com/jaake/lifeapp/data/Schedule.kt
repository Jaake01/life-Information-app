package com.jaake.lifeapp.data

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** 行事曆上的一次發生（重複項目會展開成多次）。 */
data class Occurrence(val item: Item, val start: ZonedDateTime, val end: ZonedDateTime?)

/** 「今天」頁、待辦清單、行事曆、小工具共用的整理邏輯，和畫面無關。 */
object Schedule {

    /** 把項目展開到 [from, to) 每一天。 */
    fun byDay(items: List<Item>, from: LocalDate, to: LocalDate): Map<LocalDate, List<Occurrence>> {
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
                if (d.isBefore(from)) d = from
                while (!d.isAfter(last) && d.isBefore(to)) {
                    out.getOrPut(d) { mutableListOf() }.add(Occurrence(item, s, e))
                    d = d.plusDays(1)
                }
            }
        }
        return out.mapValues { (_, v) -> v.sortedWith(compareBy<Occurrence> { !it.item.allDay }.thenBy { it.start }) }
    }

    data class Today(
        val overdue: List<Item>,
        val occurrences: List<Occurrence>,
        /** 今天打勾完成的任務數（重複任務推到下一次的不算在內） */
        val doneToday: Int,
        val upcoming: List<Pair<LocalDate, List<Occurrence>>>,
        val countdowns: List<Pair<Item, Long>>,
        val pinnedNotes: List<Item>,
    )

    fun today(items: List<Item>, now: ZonedDateTime, days: Long = 7): Today {
        val today = now.toLocalDate()
        val active = items.filter { !it.isFinished }
        val overdue = active.filter { it.isOverdue(now) }.sortedBy { it.anchor }
        val overdueIds = overdue.map { it.id }.toSet()
        val map = byDay(active, today, today.plusDays(days + 1))
        return Today(
            overdue = overdue,
            occurrences = map[today].orEmpty().filter { it.item.id !in overdueIds },
            doneToday = items.count { it.type == Item.TYPE_TASK && it.done && Times.parse(it.updatedAt)?.toLocalDate() == today },
            // 每天都有的重複項目不列在「接下來」，否則整個清單都是同一件事
            upcoming = (1..days).map { today.plusDays(it) }.mapNotNull { d ->
                map[d]?.filter { !isDaily(it.item) }?.takeIf { it.isNotEmpty() }?.let { d to it }
            },
            countdowns = active.filter { it.pinned && it.type != Item.TYPE_NOTE && it.type != Item.TYPE_ALARM }
                .mapNotNull { item -> nextDate(item, today)?.let { item to java.time.temporal.ChronoUnit.DAYS.between(today, it) } }
                .filter { it.second > 0 }.sortedBy { it.second },
            pinnedNotes = active.filter { it.pinned && it.type == Item.TYPE_NOTE }.sortedByDescending { it.updatedAt },
        )
    }

    private fun isDaily(item: Item): Boolean = RRule.parse(item.repeat)?.let { it.freq == "DAILY" && it.interval == 1 } ?: false

    private fun nextDate(item: Item, today: LocalDate): LocalDate? {
        val a = item.anchor ?: return null
        val rule = RRule.parse(item.repeat) ?: return a.toLocalDate()
        return rule.next(a, today.atStartOfDay(a.zone).minusSeconds(1))?.toLocalDate()
    }

    enum class Bucket(val label: String) {
        OVERDUE("逾期"), TODAY("今天"), TOMORROW("明天"), WEEK("未來 7 天"), LATER("之後"), NO_DATE("沒有日期")
    }

    /** 待辦清單分組。沒有日期的行程也放進來，否則它在哪裡都看不到。 */
    fun buckets(items: List<Item>, now: ZonedDateTime): Map<Bucket, List<Item>> {
        val today = now.toLocalDate()
        return items
            .filter { !it.isFinished && (it.type == Item.TYPE_TASK || (it.type == Item.TYPE_EVENT && it.anchor == null)) }
            .sortedWith(compareBy<Item, Long?>(nullsLast()) { it.anchor?.toEpochSecond() }.thenByDescending { it.updatedAt })
            .groupBy { item ->
                val d = item.anchor?.toLocalDate()
                when {
                    d == null -> Bucket.NO_DATE
                    item.isOverdue(now) -> Bucket.OVERDUE
                    !d.isAfter(today) -> Bucket.TODAY
                    d == today.plusDays(1) -> Bucket.TOMORROW
                    d.isBefore(today.plusDays(8)) -> Bucket.WEEK
                    else -> Bucket.LATER
                }
            }.toSortedMap()
    }

    /** 時間軸上的一個色塊：第幾欄、共幾欄、起訖分鐘 */
    data class Block(val occ: Occurrence, val startMin: Int, val endMin: Int, val column: Int, val columns: Int)

    /** 排時間軸：時間重疊的並排，彼此不重疊的用滿寬度。 */
    fun layoutDay(day: LocalDate, list: List<Occurrence>, minMinutes: Int = 30): List<Block> {
        class Raw(val o: Occurrence, val s: Int, val e: Int) { var col = 0 }
        val raws = list.filter { !it.item.allDay && !spansWholeDay(it, day) }.map { o ->
            val s = if (o.start.toLocalDate().isBefore(day)) 0 else o.start.hour * 60 + o.start.minute
            val e = when {
                o.end == null -> s + minMinutes
                o.end.toLocalDate().isAfter(day) -> 24 * 60
                else -> o.end.hour * 60 + o.end.minute
            }
            val end = maxOf(e, s + minMinutes).coerceAtMost(24 * 60)
            Raw(o, minOf(s, end - minMinutes), end)
        }.sortedWith(compareBy<Raw> { it.s }.thenByDescending { it.e })
        val out = ArrayList<Block>()
        var i = 0
        while (i < raws.size) {
            // 一群互相牽連的重疊項目一起分欄
            var j = i
            var until = raws[i].e
            while (j + 1 < raws.size && raws[j + 1].s < until) { j++; until = maxOf(until, raws[j].e) }
            val colEnds = ArrayList<Int>()
            for (k in i..j) {
                val c = colEnds.indexOfFirst { it <= raws[k].s }.let { if (it < 0) { colEnds += 0; colEnds.size - 1 } else it }
                colEnds[c] = raws[k].e
                raws[k].col = c
            }
            for (k in i..j) out += Block(raws[k].o, raws[k].s, raws[k].e, raws[k].col, colEnds.size)
            i = j + 1
        }
        return out
    }

    /** 整天或橫跨這一整天的行程，放在時間軸上方 */
    fun spansWholeDay(o: Occurrence, day: LocalDate): Boolean =
        o.item.allDay || (o.end != null && o.start.toLocalDate().isBefore(day) && o.end.toLocalDate().isAfter(day))
}
