package com.jaake.lifeapp.data

import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * 精簡版 RRULE（iCalendar 重複規則）。支援：
 * FREQ=DAILY|WEEKLY|MONTHLY|YEARLY、INTERVAL、BYDAY（僅每週）、COUNT、UNTIL。
 * 例：FREQ=WEEKLY;BYDAY=MO,WE
 */
class RRule(
    val freq: String,
    val interval: Int = 1,
    val byDay: List<DayOfWeek> = emptyList(),
    val count: Int? = null,
    val until: ZonedDateTime? = null,
) {
    /** 從 start 開始的所有發生時間（含 start 本身，若符合規則）。 */
    fun occurrences(start: ZonedDateTime): Sequence<ZonedDateTime> {
        val raw: Sequence<ZonedDateTime> = when (freq) {
            "DAILY" -> generateSequence(0L) { it + 1 }.map { start.plusDays(it * interval) }
            "WEEKLY" -> if (byDay.isEmpty()) {
                generateSequence(0L) { it + 1 }.map { start.plusWeeks(it * interval) }
            } else {
                val weekStart = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val days = byDay.sortedBy { it.value }
                generateSequence(0L) { it + 1 }.flatMap { w ->
                    val ws = weekStart.plusWeeks(w * interval)
                    days.asSequence().map { ws.plusDays((it.value - 1).toLong()) }
                }.filter { !it.isBefore(start) }
            }
            "MONTHLY" -> generateSequence(0L) { it + 1 }.map { start.plusMonths(it * interval) }
            "YEARLY" -> generateSequence(0L) { it + 1 }.map { start.plusYears(it * interval) }
            else -> sequenceOf(start)
        }
        var s = raw
        count?.let { s = s.take(it) }
        until?.let { u -> s = s.takeWhile { !it.isAfter(u) } }
        return s.take(MAX_STEPS)
    }

    /** start 之後、嚴格晚於 after 的下一次。 */
    fun next(start: ZonedDateTime, after: ZonedDateTime): ZonedDateTime? =
        occurrences(start).firstOrNull { it.isAfter(after) }

    /** 落在 [from, to) 的所有發生時間。 */
    fun between(start: ZonedDateTime, from: ZonedDateTime, to: ZonedDateTime): List<ZonedDateTime> =
        occurrences(start).takeWhile { it.isBefore(to) }.filter { !it.isBefore(from) }.toList()

    fun label(): String {
        val unit = when (freq) {
            "DAILY" -> "天"; "WEEKLY" -> "週"; "MONTHLY" -> "個月"; "YEARLY" -> "年"; else -> freq
        }
        val base = if (interval == 1) {
            when (freq) { "DAILY" -> "每天"; "WEEKLY" -> "每週"; "MONTHLY" -> "每月"; "YEARLY" -> "每年"; else -> freq }
        } else "每 $interval $unit"
        val days = if (byDay.isNotEmpty()) byDay.sortedBy { it.value }.joinToString("、") { DAY_LABEL[it]!! } else ""
        return listOf(base, days).filter { it.isNotEmpty() }.joinToString(" ")
    }

    companion object {
        private const val MAX_STEPS = 20000
        private val DAY_CODES = mapOf(
            "MO" to DayOfWeek.MONDAY, "TU" to DayOfWeek.TUESDAY, "WE" to DayOfWeek.WEDNESDAY,
            "TH" to DayOfWeek.THURSDAY, "FR" to DayOfWeek.FRIDAY, "SA" to DayOfWeek.SATURDAY, "SU" to DayOfWeek.SUNDAY,
        )
        private val DAY_LABEL = mapOf(
            DayOfWeek.MONDAY to "一", DayOfWeek.TUESDAY to "二", DayOfWeek.WEDNESDAY to "三",
            DayOfWeek.THURSDAY to "四", DayOfWeek.FRIDAY to "五", DayOfWeek.SATURDAY to "六", DayOfWeek.SUNDAY to "日",
        )

        fun parse(s: String?): RRule? {
            if (s.isNullOrBlank()) return null
            val parts = s.trim().removePrefix("RRULE:").split(';')
                .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim().uppercase() to it[1].trim() } }
                .toMap()
            val freq = parts["FREQ"]?.uppercase() ?: return null
            if (freq !in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")) return null
            val byDay = parts["BYDAY"]?.split(',')?.mapNotNull { DAY_CODES[it.trim().takeLast(2).uppercase()] }.orEmpty()
            return RRule(
                freq = freq,
                interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                byDay = if (freq == "WEEKLY") byDay else emptyList(),
                count = parts["COUNT"]?.toIntOrNull(),
                until = parts["UNTIL"]?.let { parseUntil(it) },
            )
        }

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
            "FREQ=WEEKLY" to "每週",
            "FREQ=MONTHLY" to "每月",
            "FREQ=YEARLY" to "每年",
        )
    }
}
