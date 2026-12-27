package com.jaake.lifeapp.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

/** 重複項目的時間計算：下一次提醒、打勾後往後推到下一次。 */
object Recurrence {

    /**
     * 下一次要提醒的時間；沒有就回傳 null。
     *
     * 重複規則是跟著「行程／到期時間」走的，提醒只是提前（或延後）固定一段時間。
     * 例：每週一 9:00 的會議、前一天 21:00 提醒 → 每週日 21:00 響。
     */
    fun nextTrigger(item: Item, after: ZonedDateTime): ZonedDateTime? {
        if (item.deleted || item.isFinished) return null
        val remind = item.remind ?: return null
        val rule = RRule.parse(item.repeat) ?: return remind.takeIf { it.isAfter(after) }
        val anchor = if (item.type == Item.TYPE_ALARM) remind else item.start ?: remind
        val lead = Duration.between(anchor.toLocalDateTime(), remind.toLocalDateTime())
        return rule.occurrences(anchor).map { it.shift(lead) }.firstOrNull { it.isAfter(after) }
    }

    /**
     * 完成一次重複任務：把到期與提醒時間推到下一次，任務本身保持未完成。
     * 沒有下一次（次數用完或過了截止日）就真的標成完成。
     */
    fun complete(item: Item, now: ZonedDateTime): Item {
        val rule = RRule.parse(item.repeat)
        val anchor = item.anchor
        if (rule == null || anchor == null) return item.copy(done = true)
        val after = if (anchor.isAfter(now)) anchor else now
        // 整天的任務：今天完成就跳到明天以後
        var passed = 0
        val next = rule.occurrences(anchor).firstOrNull { it.isAfter(after).also { hit -> if (!hit) passed++ } }
            ?: return item.copy(done = true)
        var repeat = item.repeat
        rule.count?.let { repeat = RRule.with(repeat, "COUNT", (it - passed).toString()) }
        // 31 日的每月任務推到 2 月會變 28 日；記住原本的日期，之後才會回到 31 日
        if (rule.freq in setOf("MONTHLY", "YEARLY") && anchor.dayOfMonth > 28 && rule.byMonthDay.isEmpty() && rule.nthDays.isEmpty()) {
            repeat = RRule.with(repeat, "BYMONTHDAY", anchor.dayOfMonth.toString())
        }
        return item.moveBy(Duration.between(anchor.toLocalDateTime(), next.toLocalDateTime())).copy(repeat = repeat, done = false)
    }

    /**
     * 把逾期的任務改到指定日期。保留原本的鐘點；如果那個時間也已經過了，就改成當天整天。
     * 重複任務不動：它的日期代表整個規則，改了會連之後每一次都跑掉。
     */
    fun postpone(item: Item, to: LocalDate, now: ZonedDateTime): Item {
        val a = item.anchor ?: return item
        if (item.repeat.isNotBlank()) return item
        val target = to.atTime(a.toLocalTime()).atZone(a.zone)
        if (item.allDay || target.isAfter(now)) return item.moveBy(Duration.between(a.toLocalDateTime(), target.toLocalDateTime()))
        return item.copy(startAt = Times.format(to.atStartOfDay(a.zone)), endAt = "", remindAt = "", allDay = true)
    }

    /** 開始、結束、提醒一起平移，彼此的間隔不變。 */
    fun Item.moveBy(d: Duration): Item = copy(
        startAt = start?.let { Times.format(it.shift(d)) } ?: startAt,
        endAt = end?.let { Times.format(it.shift(d)) } ?: endAt,
        remindAt = remind?.let { Times.format(it.shift(d)) } ?: remindAt,
    )

    /** 用當地時鐘時間平移，遇到日光節約時間也維持同一個鐘點。 */
    private fun ZonedDateTime.shift(d: Duration): ZonedDateTime {
        val local: LocalDateTime = toLocalDateTime().plus(d)
        return local.atZone(zone)
    }
}
