package com.jaake.lifeapp.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * 把一句中文變成一筆資料，全部在手機上算，不用網路也不送出內容。
 *
 * 例：
 *   明天下午3點半 看牙醫 #健康      → 行程，明天 15:30
 *   每週一三 早上8點 倒垃圾         → 每週一、三 8:00
 *   30分鐘後提醒我關火              → 任務，30 分鐘後提醒
 *   12/25 聖誕節聚餐                → 12/25 整天
 *   週五 14:00-16:00 部門會議       → 行程，有結束時間
 */
object QuickParser {

    data class Result(
        val title: String,
        val type: String,
        val start: ZonedDateTime?,
        val end: ZonedDateTime?,
        val allDay: Boolean,
        val repeat: String,
        val tags: List<String>,
        /** 句子裡被認出來的位置，輸入框用來標色 */
        val spans: List<IntRange>,
        /** 句子裡有沒有講到哪一天（「3點」沒有、「明天3點」和「30分鐘後」有） */
        val mentionsDate: Boolean = false,
    ) {
        val hasTime: Boolean get() = start != null && !allDay
    }

    private const val NUM = "[0-9０-９一二兩三四五六七八九十廿]"
    private const val DOW = "[一二三四五六日天]"
    private const val PERIOD = "凌晨|清晨|早上|上午|中午|下午|傍晚|晚上|半夜|晚間"

    private val TAG = Regex("""[#＃]([^\s#＃,，]+)""")
    private val REL_MIN = Regex("""($NUM+)\s*(?:分鐘|分)\s*(?:後|之後|以後)""")
    private val REL_HALF_HOUR = Regex("""半\s*(?:個)?\s*小時\s*(?:後|之後|以後)""")
    private val REL_HOUR = Regex("""($NUM+)\s*(?:個)?\s*(半)?\s*(?:小時|鐘頭)(半)?\s*(?:後|之後|以後)""")
    private val REL_DAY = Regex("""($NUM+)\s*天\s*(?:後|之後|以後)""")
    private val REL_WEEK = Regex("""($NUM+)\s*(?:個)?\s*(?:週|周|星期|禮拜)\s*(?:後|之後|以後)""")

    private val EVERY_WORKDAY = Regex("""(?:每個|每)?(?:平日|工作日|上班日)""")
    private val EVERY_WEEKEND = Regex("""每(?:個)?(?:週末|周末)""")
    private val EVERY_DOW = Regex("""每(?:個|一)?(隔|兩|二)?(?:個)?(?:週|周|星期|禮拜)\s*($DOW(?:[、,，和跟及]?(?:週|周|星期|禮拜)?$DOW)*)?""")
    private val EVERY_N_DAY = Regex("""每(?:隔)?\s*($NUM+)\s*天""")
    private val EVERY_DAY = Regex("""每(?:天|日)|天天""")
    private val EVERY_MONTH = Regex("""每(?:個)?月\s*(?:($NUM{1,3})\s*(?:號|日)|(底))?""")
    private val EVERY_YEAR = Regex("""每年""")

    private val YMD = Regex("""(\d{4})[/\-.年](\d{1,2})[/\-.月](\d{1,2})(?:日|號)?""")
    private val MD_CN = Regex("""($NUM{1,3})月($NUM{1,3})(?:日|號)?""")
    private val MD = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})(?![\d/])""")
    private val DAY_ONLY = Regex("""(?<![\d$])($NUM{1,3})號(?![碼線館樓店桌])""")
    private val WEEKDAY = Regex("""(下下|下|這|本)?(?:個)?(?:週|周|星期|禮拜)($DOW)""")
    private val WEEKEND = Regex("""(下|這|本)?(?:個)?(?:週末|周末)""")
    private val MONTH_END = Regex("""月底""")
    private val NAMED_DAY = Regex("""大後天|後天|明天|明日|今天|今日|(?=今晚|今早)今|(?=明晚|明早)明""")

    private val TIME = Regex(
        """($PERIOD|晚|早)?\s*(?:(\d{1,2})[:：](\d{2})|($NUM{1,3})\s*(?:點|時)(?!間|候|數|\s*心)\s*(?:(半)|(\d{1,2}|$NUM{1,3})\s*分?(?!鐘|\d))?(?:鐘|整)?)"""
    )
    private val TO = Regex("""^\s*(?:到|至|~|～|-|–|—)\s*""")
    private val NOON = Regex("""中午(?!餐|休)|正午""")

    private val ALARM_WORDS = Regex("""叫我起床|起床|鬧鐘""")
    private val REMIND_WORDS = Regex("""(?:記得)?提醒我?(?:要)?|記得(?:要)?""")
    private val EVENT_WORDS = Regex("""開會|會議|聚餐|聚會|約會|看診|看醫生|牙醫|回診|面試|上課|演唱會|電影|生日|婚禮|出差|航班|班機|高鐵|火車|預約|旅行|旅遊|展覽|比賽|見面|吃飯|晚餐|午餐""")

    fun parse(input: String, now: ZonedDateTime = Times.now(), defaultType: String = Item.TYPE_TASK): Result {
        val text = input
        val spans = ArrayList<IntRange>()
        fun free(r: IntRange) = spans.none { it.first <= r.last && r.first <= it.last }
        fun take(re: Regex): MatchResult? = re.findAll(text).firstOrNull { it.value.isNotBlank() && free(it.range) }?.also { spans += it.range }

        // ---- 標籤 ----
        val tags = ArrayList<String>()
        while (true) tags += (take(TAG) ?: break).groupValues[1]

        // ---- 相對時間（30 分鐘後）直接得到時間點 ----
        var exact: ZonedDateTime? = null
        take(REL_HOUR)?.let { m ->
            val half = m.groupValues[2].isNotEmpty() || m.groupValues[3].isNotEmpty()
            exact = now.plusHours(num(m.groupValues[1]).toLong()).plusMinutes(if (half) 30 else 0)
        }
        if (exact == null) take(REL_HALF_HOUR)?.let { exact = now.plusMinutes(30) }
        if (exact == null) take(REL_MIN)?.let { m -> exact = now.plusMinutes(num(m.groupValues[1]).toLong()) }

        // ---- 重複 ----
        var repeat = ""
        val today = now.toLocalDate()
        var date: LocalDate? = null
        var repeatDays: List<DayOfWeek> = emptyList()
        var monthDay: Int? = null
        if (exact == null) {
            take(EVERY_WORKDAY)?.let { repeatDays = RRule.WORKDAYS; repeat = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR" }
                ?: take(EVERY_WEEKEND)?.let { repeatDays = listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY); repeat = "FREQ=WEEKLY;BYDAY=SA,SU" }
                ?: take(EVERY_DOW)?.let { m ->
                    val every2 = m.groupValues[1].isNotEmpty()
                    repeatDays = m.groupValues[2].mapNotNull { dow(it) }.distinct().sortedBy { it.value }
                    repeat = "FREQ=WEEKLY" + (if (every2) ";INTERVAL=2" else "") +
                        (if (repeatDays.isNotEmpty()) ";BYDAY=" + repeatDays.joinToString(",") { RRule.code(it) } else "")
                }
                ?: take(EVERY_N_DAY)?.let { m -> repeat = "FREQ=DAILY;INTERVAL=${num(m.groupValues[1]).coerceAtLeast(1)}" }
                ?: take(EVERY_DAY)?.let { repeat = "FREQ=DAILY" }
                ?: take(EVERY_MONTH)?.let { m ->
                    val d = if (m.groupValues[2].isNotEmpty()) -1 else m.groupValues[1].takeIf { it.isNotEmpty() }?.let { num(it) }?.takeIf { it in 1..31 }
                    monthDay = d
                    repeat = "FREQ=MONTHLY" + (d?.let { ";BYMONTHDAY=$it" } ?: "")
                }
                ?: take(EVERY_YEAR)?.let { repeat = "FREQ=YEARLY" }
        }

        // ---- 日期 ----
        if (exact == null && monthDay == null && repeatDays.isEmpty()) {
            date = take(YMD)?.let { m -> ymd(m.groupValues[1].toInt(), num(m.groupValues[2]), num(m.groupValues[3])) ?: undo(spans) }
                ?: take(MD_CN)?.let { m -> nextMonthDay(num(m.groupValues[1]), num(m.groupValues[2]), today) ?: undo(spans) }
                ?: take(MD)?.let { m -> nextMonthDay(num(m.groupValues[1]), num(m.groupValues[2]), today) ?: undo(spans) }
                ?: take(REL_DAY)?.let { m -> today.plusDays(num(m.groupValues[1]).toLong()) }
                ?: take(REL_WEEK)?.let { m -> today.plusWeeks(num(m.groupValues[1]).toLong()) }
                ?: take(WEEKEND)?.let { m ->
                    val sat = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                    if (m.groupValues[1] == "下") today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(12) else if (today.dayOfWeek == DayOfWeek.SUNDAY) today else sat
                }
                ?: take(WEEKDAY)?.let { m -> weekday(m.groupValues[1], dow(m.groupValues[2].first())!!, today) }
                ?: take(NAMED_DAY)?.let { m ->
                    when (m.value) {
                        "大後天" -> today.plusDays(3)
                        "後天" -> today.plusDays(2)
                        "明天", "明日", "明" -> today.plusDays(1)
                        else -> today
                    }
                }
                ?: take(MONTH_END)?.let { YearMonth.from(today).atEndOfMonth() }
                ?: take(DAY_ONLY)?.let { m ->
                    val d = num(m.groupValues[1])
                    if (d !in 1..31) undo(spans) else (0L..12L).map { YearMonth.from(today).plusMonths(it) }
                        .firstOrNull { d <= it.lengthOfMonth() && !it.atDay(d).isBefore(today) }?.atDay(d)
                }
        }

        // ---- 時間 ----
        var time: Clock? = null
        var endTime: Clock? = null
        if (exact == null) {
            val m = TIME.findAll(text).firstOrNull { free(it.range) && clock(it) != null && !isABit(text, it) }
            if (m != null) {
                spans += m.range
                time = clock(m)
                // 「3點到5點」「14:00-16:00」
                val rest = m.range.last + 1
                val to = TO.find(text.substring(rest))
                if (to != null) {
                    val m2 = TIME.find(text, rest + to.value.length)
                    if (m2 != null && m2.range.first == rest + to.value.length && free(m2.range)) clock(m2)?.let { c ->
                        spans += rest..m2.range.last
                        endTime = c
                    }
                }
            } else take(NOON)?.let { time = Clock(LocalTime.NOON, 0, true) }
        }

        // 「今晚看電影」沒說幾點：日期記今天，「今晚」留在標題裡，不要只剩一個「晚」字
        if (time == null) spans.removeAll { r -> r.first == r.last && text[r.first] in "今明" }

        // ---- 組合 ----
        var start: ZonedDateTime? = exact
        var end: ZonedDateTime? = null
        var allDay = false
        val t = time
        if (start == null && (date != null || t != null || repeat.isNotEmpty())) {
            val explicit = date != null
            var d = date ?: today
            // 重複規則：第一次落在今天或之後第一個符合的日子
            // 「每兩週五」從最近的週五開始算，所以找第一次時先不管間隔
            RRule.parse(RRule.with(repeat, "INTERVAL", null))?.takeIf { !explicit && (repeatDays.isNotEmpty() || monthDay != null) }?.let { r ->
                val from = if (monthDay != null) today.withDayOfMonth(1) else today
                r.occurrences(from.atStartOfDay(now.zone)).firstOrNull { !it.toLocalDate().isBefore(today) }?.let { d = it.toLocalDate() }
            }
            if (t == null) {
                start = d.atStartOfDay(now.zone)
                allDay = true
            } else {
                var s = d.plusDays(t.dayOffset.toLong()).atTime(t.time).atZone(now.zone)
                if (!explicit && !s.isAfter(now)) {
                    // 沒說哪一天而且時間已過：「9點」在下午說 → 今晚 9 點；其餘順延
                    val pm = s.plusHours(12)
                    s = when {
                        repeat.isNotEmpty() -> RRule.parse(repeat)!!.next(s, now) ?: s
                        t.ambiguous && s.hour in 1..11 && pm.isAfter(now) -> pm
                        else -> s.plusDays(1)
                    }
                }
                start = s
                endTime?.let { e ->
                    var x = s.toLocalDate().plusDays(e.dayOffset.toLong()).atTime(e.time).atZone(now.zone)
                    // 「下午3點到5點」的 5 點跟著是下午
                    if (!x.isAfter(s) && e.time.hour < 12 && x.plusHours(12).isAfter(s)) x = x.plusHours(12)
                    if (!x.isAfter(s)) x = x.plusDays(1)
                    end = x
                }
            }
        }

        // ---- 類別 ----
        val alarm = ALARM_WORDS.containsMatchIn(text) && start != null && !allDay
        val remind = REMIND_WORDS.findAll(text).firstOrNull { free(it.range) }
        val type = when {
            alarm -> Item.TYPE_ALARM
            end != null -> Item.TYPE_EVENT
            remind != null || exact != null -> Item.TYPE_TASK
            start != null && EVENT_WORDS.containsMatchIn(text) -> Item.TYPE_EVENT
            start == null && defaultType == Item.TYPE_EVENT -> Item.TYPE_TASK
            else -> defaultType
        }
        if (remind != null && start != null) spans += remind.range

        val title = buildString {
            text.forEachIndexed { i, c -> append(if (spans.any { i in it }) ' ' else c) }
        }.replace(Regex("""\s+"""), " ").trim().trim(',', '，', '、', '。', '的', '在').trim()

        return Result(
            title = title, type = type, start = start, end = end, allDay = allDay, repeat = repeat, tags = tags.distinct(),
            spans = spans.sortedBy { it.first },
            mentionsDate = date != null || exact != null,
        )
    }

    /** 轉成可以直接儲存的資料。eventLead：行程提前幾分鐘提醒，-1 不提醒 */
    fun toItem(r: Result, base: Item, eventLead: Int): Item {
        val s = r.start
        val remind = when {
            s == null || r.type == Item.TYPE_NOTE -> null
            r.type == Item.TYPE_ALARM -> s
            r.allDay -> null
            r.type == Item.TYPE_EVENT -> if (eventLead < 0) null else s.minusMinutes(eventLead.toLong())
            else -> s
        }
        val dated = s != null && r.type != Item.TYPE_NOTE && r.type != Item.TYPE_ALARM
        val end = when {
            r.type != Item.TYPE_EVENT || s == null -> null
            r.end != null -> r.end
            r.allDay -> null
            else -> s.plusHours(1)
        }
        return base.copy(
            type = r.type, title = r.title, tags = r.tags.joinToString(","),
            startAt = if (dated) Times.format(s!!) else "",
            endAt = end?.let { Times.format(it) }.orEmpty(),
            allDay = r.allDay && dated,
            remindAt = remind?.let { Times.format(it) }.orEmpty(),
            repeat = if (r.type == Item.TYPE_NOTE) "" else r.repeat,
        )
    }

    // ---------------- 小工具 ----------------

    /** ambiguous：沒說上午下午，也不是 24 小時制的寫法 */
    private class Clock(val time: LocalTime, val dayOffset: Int, val ambiguous: Boolean)

    private fun clock(m: MatchResult): Clock? {
        val g = m.groupValues
        val period = g[1]
        val colon = g[2].isNotEmpty()
        var h = if (colon) g[2].toInt() else num(g[4])
        val min = if (colon) g[3].toInt() else if (g[5].isNotEmpty()) 30 else g[6].takeIf { it.isNotEmpty() }?.let { num(it) } ?: 0
        if (h !in 0..24 || min !in 0..59) return null
        var offset = 0
        when (period) {
            "下午", "傍晚" -> if (h in 1..11) h += 12
            "晚上", "半夜", "晚", "晚間" -> when {
                h == 12 || h == 24 -> { h = 0; offset = 1 }
                h in 1..4 -> offset = 1 // 晚上 1 點其實是隔天凌晨
                h in 5..11 -> h += 12
            }
            "中午" -> if (h in 1..3) h += 12
            "凌晨", "清晨", "早上", "上午", "早" -> if (h == 12) h = if (period == "凌晨") 0 else 12
            // 沒講上午下午：1～6 點當下午（3 點開會不會是半夜），但 03:00 這種寫法照字面
            "" -> if (h in 1..6 && !(colon && g[2].startsWith("0"))) return Clock(LocalTime.of(h + 12, min), 0, false)
        }
        if (h == 24) { h = 0; offset = 1 }
        return Clock(LocalTime.of(h, min), offset, period.isEmpty() && h in 7..11 && !(colon && g[2].startsWith("0")))
    }

    /** 「讀一點書」「有一點累」的一點是「一些」，不是一點鐘 */
    private fun isABit(text: String, m: MatchResult): Boolean {
        if (m.value.trim() != "一點") return false
        val next = text.getOrNull(m.range.last + 1)
        val prev = text.substring(0, m.range.first).trimEnd().lastOrNull()
        return (next != null && !next.isWhitespace() && next !in "到至~-–，,") || (prev != null && prev in "有早快多少好")
    }

    private fun undo(spans: MutableList<IntRange>): LocalDate? { spans.removeAt(spans.size - 1); return null }

    private fun ymd(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

    /** 沒寫年份：今年已經過了就是明年（2/29 會找到下一個閏年） */
    private fun nextMonthDay(m: Int, d: Int, today: LocalDate): LocalDate? =
        (0..8).firstNotNullOfOrNull { ymd(today.year + it, m, d)?.takeIf { x -> !x.isBefore(today) } }

    private fun weekday(prefix: String, dow: DayOfWeek, today: LocalDate): LocalDate {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val offset = (dow.value - 1).toLong()
        return when (prefix) {
            "下" -> monday.plusWeeks(1).plusDays(offset)
            "下下" -> monday.plusWeeks(2).plusDays(offset)
            else -> today.with(TemporalAdjusters.nextOrSame(dow))
        }
    }

    private fun dow(c: Char): DayOfWeek? = when (c) {
        '一' -> DayOfWeek.MONDAY; '二' -> DayOfWeek.TUESDAY; '三' -> DayOfWeek.WEDNESDAY; '四' -> DayOfWeek.THURSDAY
        '五' -> DayOfWeek.FRIDAY; '六' -> DayOfWeek.SATURDAY; '日', '天' -> DayOfWeek.SUNDAY
        else -> null
    }

    /** 半形、全形數字與一百以內的中文數字；看不懂回傳 -1 */
    internal fun num(s: String): Int {
        val half = s.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")
        if (half.isNotEmpty() && half.all { it in '0'..'9' }) return half.toIntOrNull() ?: -1
        val digits = mapOf('一' to 1, '二' to 2, '兩' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        val t = half.replace("廿", "二十")
        val i = t.indexOf('十')
        if (i < 0) return if (t.length == 1) digits[t[0]] ?: -1 else -1
        val tens = if (i == 0) 1 else digits[t[i - 1]] ?: return -1
        val ones = if (i == t.length - 1) 0 else digits[t[i + 1]] ?: return -1
        return tens * 10 + ones
    }
}
