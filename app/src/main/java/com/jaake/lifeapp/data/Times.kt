package com.jaake.lifeapp.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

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

    private val dateFmt = DateTimeFormatter.ofPattern("M/d (E)")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun display(z: ZonedDateTime?, allDay: Boolean = false): String {
        if (z == null) return ""
        val today = LocalDate.now(zone)
        val d = z.toLocalDate()
        val datePart = when (d) {
            today -> "今天"
            today.plusDays(1) -> "明天"
            today.minusDays(1) -> "昨天"
            else -> if (d.year == today.year) d.format(dateFmt) else d.toString()
        }
        return if (allDay) datePart else "$datePart ${z.format(timeFmt)}"
    }

    fun time(z: ZonedDateTime): String = z.format(timeFmt)
}
