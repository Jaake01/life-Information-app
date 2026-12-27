package com.jaake.lifeapp.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * 精簡版 RRULE（iCalendar 重複規則）。支援：
 * - FREQ=DAILY|WEEKLY|MONTHLY|YEARLY、INTERVAL、COUNT、UNTIL
 * - 每週 BYDAY：FREQ=WEEKLY;BYDAY=MO,WE
 * - 每月 BYMONTHDAY：FREQ=MONTHLY;BYMONTHDAY=1,15（-1 是月底）
 * - 每月第幾個星期幾：FREQ=MONTHLY;BYDAY=2TU（-1FR 是最後一個週五），或 BYDAY 搭配 BYSETPOS
 *
 * 和標準不同的一點：指定 29～31 日而當月沒有那天時，會落在當月最後一天，不會跳過那個月。
 */
class RRule(
    val freq: String,
    val interval: Int = 1,
    val byDay: List<DayOfWeek> = emptyList(),
    val count: Int? = null,
    val until: ZonedDateTime? = null,
    val byMonthDay: List<Int> = emptyList(),
    /** 每月第幾個星期幾；序號 0 代表當月每一個 */
    val nthDays: List<Pair<Int, DayOfWeek>> = emptyList(),
    val setPos: Int? = null,
) {
    /** 從 start 開始的所有發生時間（含 start 本身，若符合規則）。 */
    fun occurrences(start: ZonedDateTime): Sequence<ZonedDateTime> {
        val steps = generateSequence(0L) { it + 1 }.take(MAX_STEPS)
        val raw: Sequence<ZonedDateTime> = when (freq) {
            "DAILY" -> steps.map { start.plusDays(it * interval) }
                .let { s -> if (byDay.isEmpty()) s else s.filter { it.dayOfWeek in byDay } }
            "WEEKLY" -> if (byDay.isEmpty()) {
                steps.map { start.plusWeeks(it * interval) }
            } else {
                val weekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val days = byDay.distinct().sortedBy { it.value }
                steps.flatMap { w ->
                    val ws = weekStart.plusWeeks(w * interval)
                    days.asSequence().map { ws.plusDays((it.value - 1).toLong()) }
                }.filter { !it.isBefore(start) }
            }
            "MONTHLY" -> {
                val first = YearMonth.from(start)
                steps.flatMap { k -> monthDates(first.plusMonths(k * interval), start.dayOfMonth).asSequence() }
                    .map { start.with(it) }
                    .filter { !it.isBefore(start) }
            }
            "YEARLY" -> {
                val first = YearMonth.from(start)
                val day = byMonthDay.firstOrNull() ?: start.dayOfMonth
                steps.map { k -> start.with(clampDay(first.plusYears(k * interval), day)) }
                    .filter { !it.isBefore(start) }
            }
            else -> sequenceOf(start)
        }
        var s = raw
        count?.let { s = s.take(it) }
        until?.let { u -> s = s.takeWhile { !it.isAfter(u) } }
        return s.take(MAX_STEPS)
    }

    private fun monthDates(ym: YearMonth, defaultDay: Int): List<LocalDate> {
        if (nthDays.isEmpty()) {
            return byMonthDay.ifEmpty { listOf(defaultDay) }.map { clampDay(ym, it) }.distinct().sorted()
        }
        val dates = nthDays.flatMap { (n, dow) ->
            val all = (1..ym.lengthOfMonth()).map { ym.atDay(it) }.filter { it.dayOfWeek == dow }
            when {
                n == 0 -> all
                n > 0 -> listOfNotNull(all.getOrNull(n - 1))
                else -> listOfNotNull(all.getOrNull(all.size + n))
            }
        }.distinct().sorted()
        val pos = setPos ?: return dates
        return listOfNotNull(if (pos > 0) dates.getOrNull(pos - 1) else dates.getOrNull(dates.size + pos))
    }

    private fun clampDay(ym: YearMonth, day: Int): LocalDate {
        val d = if (day < 0) ym.lengthOfMonth() + 1 + day else day
        return ym.atDay(d.coerceIn(1, ym.lengthOfMonth()))
    }

    /** start 之後、嚴格晚於 after 的下一次。 */
    fun next(start: ZonedDateTime, after: ZonedDateTime): ZonedDateTime? =
        occurrences(start).firstOrNull { it.isAfter(after) }

    /** 落在 [from, to) 的所有發生時間。 */
    fun between(start: ZonedDateTime, from: ZonedDateTime, to: ZonedDateTime): List<ZonedDateTime> =
        occurrences(start).takeWhile { it.isBefore(to) }.filter { !it.isBefore(from) }.toList()

    fun label(): String {
        val base = when {
            interval == 1 -> when (freq) { "DAILY" -> "每天"; "WEEKLY" -> "每週"; "MONTHLY" -> "每月"; else -> "每年" }
            else -> "每 $interval " + when (freq) { "DAILY" -> "天"; "WEEKLY" -> "週"; "MONTHLY" -> "個月"; else -> "年" }
        }
        val days = byDay.distinct().sortedBy { it.value }
        val detail = when {
            days == WORKDAYS && interval == 1 -> return "平日" + limitLabel()
            days.isNotEmpty() -> days.joinToString("、") { DAY_LABEL[it]!! }
            nthDays.isNotEmpty() && setPos == null -> nthDays.joinToString("、") { (n, d) ->
                when {
                    n == 0 -> "每個週${DAY_LABEL[d]}"
                    n == -1 -> "最後一個週${DAY_LABEL[d]}"
                    n < 0 -> "倒數第 ${-n} 個週${DAY_LABEL[d]}"
                    else -> "第 $n 個週${DAY_LABEL[d]}"
                }
            }
            nthDays.isNotEmpty() -> "（自訂）"
            freq == "MONTHLY" && byMonthDay.isNotEmpty() ->
                byMonthDay.joinToString("、") { if (it == -1) "月底" else if (it < 0) "倒數第 ${-it} 天" else "$it 日" }
            else -> ""
        }
        return listOf(base, detail).filter { it.isNotEmpty() }.joinToString(" ") + limitLabel()
    }

    private fun limitLabel(): String = buildString {
        count?.let { append("，共 $it 次") }
        until?.let { append("，到 ${it.year}/${it.monthValue}/${it.dayOfMonth}") }
    }

    companion object {
        private const val MAX_STEPS = 20000
        val WORKDAYS = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        private val DAY_CODES = linkedMapOf(
            "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY,
            "TH" to DayOfWeek.THURSDAY, "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
        )
        val DAY_LABEL = mapOf(
            DayOfWeek.MONDAY to "一", DayOfWeek.TUESDAY to "二", DayOfWeek.WEDNESDAY to "三",
            DayOfWeek.THURSDAY to "四", DayOfWeek.FRIDAY to "五", DayOfWeek.SATURDAY to "六", DayOfWeek.SUNDAY to "日",
        )

        fun code(d: DayOfWeek): String = DAY_CODES.entries.first { it.value == d }.key

        fun parse(s: String?): RRule? {
            if (s.isNullOrBlank()) return null
            val parts = parts(s)
            val freq = parts["FREQ"]?.uppercase() ?: return null
            if (freq !in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")) return null
            val days = parts["BYDAY"]?.split(',')?.mapNotNull { raw ->
                val t = raw.trim().uppercase()
                val dow = DAY_CODES[t.takeLast(2)] ?: return@mapNotNull null
                (t.dropLast(2).toIntOrNull() ?: 0) to dow
            }.orEmpty()
            return RRule(
                freq = freq,
                interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                byDay = if (freq == "WEEKLY" || freq == "DAILY") days.map { it.second } else emptyList(),
                count = parts["COUNT"]?.toIntOrNull()?.takeIf { it > 0 },
                until = parts["UNTIL"]?.let { parseUntil(it) },
                byMonthDay = if (freq == "MONTHLY" || freq == "YEARLY")
                    parts["BYMONTHDAY"]?.split(',')?.mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in -31..31 && d != 0 } }.orEmpty()
                else emptyList(),
                nthDays = if (freq == "MONTHLY") days else emptyList(),
                setPos = parts["BYSETPOS"]?.toIntOrNull()?.takeIf { it != 0 },
            )
        }

        private fun parts(s: String): Map<String, String> = s.trim().removePrefix("RRULE:").split(';')
            .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim().uppercase() to it[1].trim() } }
            .toMap(LinkedHashMap())

        /** 改掉規則裡的某一段；value 為 null 代表拿掉。其他看不懂的段落原樣保留。 */
        fun with(rule: String, key: String, value: String?): String {
            val m = LinkedHashMap(parts(rule))
            if (value == null) m.remove(key) else m[key] = value
            return m.entries.joinToString(";") { "${it.key}=${it.value}" }
        }

        fun part(rule: String, key: String): String? = parts(rule)[key]

        private fun parseUntil(v: String): ZonedDateTime? {
            // 20261231 或 20261231T235959Z 或 ISO
            val digits = v.filter { it.isDigit() }
            if (digits.length >= 8) {
                val iso = "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
                return Times.parse(iso)?.plusDays(1)?.minusSeconds(1)
            }
            return Times.parse(v)
        }

        /** 編輯畫面的快速選項 */
        val PRESETS = linkedMapOf(
            "" to "不重複",
            "FREQ=DAILY" to "每天",
            "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR" to "平日",
            "FREQ=WEEKLY" to "每週",
            "FREQ=MONTHLY" to "每月",
            "FREQ=YEARLY" to "每年",
        )
    }
}
