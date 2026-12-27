package com.jaake.lifeapp.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 時間一律存成 ISO 8601 加時區，例：2026-12-20T14:30:00+08:00 */
object Times {
    private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

    val zone: ZoneId get() = ZoneId.systemDefault()

    fun now(): ZonedDateTime = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.SECONDS)

    fun nowIso(): String = format(now())

    fun format(z: ZonedDateTime): String = z.withZoneSameInstant(zone).format(ISO)

    /** 容錯解析：完整 ISO、沒有時區的日期時間、只有日期都接受。 */
    fun parse(s: String?): ZonedDateTime? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        return runCatching { OffsetDateTime.parse(t).atZoneSameInstant(zone) }.getOrNull()
            ?: runCatching { ZonedDateTime.parse(t).withZoneSameInstant(zone) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(t).atZone(zone) }.getOrNull()
            ?: runCatching { LocalDate.parse(t.take(10)).atStartOfDay(zone) }.getOrNull()
    }

    // 固定用中文，不受手機語言影響
    private val dateFmt = DateTimeFormatter.ofPattern("M/d (E)", Locale.TAIWAN)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun display(z: ZonedDateTime?, allDay: Boolean = false): String {
        if (z == null) return ""
        val datePart = date(z.toLocalDate())
        return if (allDay) datePart else "$datePart ${z.format(timeFmt)}"
    }

    /** 今天／明天／昨天／12/20 (週日)／2027/1/3 */
    fun date(d: LocalDate, today: LocalDate = LocalDate.now(zone)): String = when (d) {
        today -> "今天"
        today.plusDays(1) -> "明天"
        today.plusDays(2) -> "後天"
        today.minusDays(1) -> "昨天"
        else -> if (d.year == today.year) d.format(dateFmt) else "${d.year}/${d.monthValue}/${d.dayOfMonth}"
    }

    fun time(z: ZonedDateTime): String = z.format(timeFmt)

    fun weekday(d: LocalDate): String = "週" + RRule.DAY_LABEL.getValue(d.dayOfWeek)

    /** 剛剛／5 分鐘前／3 小時前／日期 */
    fun ago(z: ZonedDateTime?, now: ZonedDateTime = now()): String {
        if (z == null) return "—"
        val min = ChronoUnit.MINUTES.between(z, now)
        return when {
            min < 1 -> "剛剛"
            min < 60 -> "$min 分鐘前"
            min < 60 * 24 && z.toLocalDate() == now.toLocalDate() -> "${min / 60} 小時前"
            else -> display(z)
        }
    }
}
