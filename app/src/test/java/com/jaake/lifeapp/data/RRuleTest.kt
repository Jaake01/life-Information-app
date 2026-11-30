package com.jaake.lifeapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class RRuleTest {
    private val tz = ZoneId.of("Asia/Taipei")
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 0) = ZonedDateTime.of(y, m, d, h, min, 0, 0, tz)

    @Test fun daily_next_after_now() {
        val r = RRule.parse("FREQ=DAILY")!!
        assertEquals(at(2026, 12, 3), r.next(at(2026, 12, 1), at(2026, 12, 2, 10)))
    }

    @Test fun next_is_strictly_after() {
        val r = RRule.parse("FREQ=DAILY")!!
        // 剛好在響的那一刻重排，要排到明天
        assertEquals(at(2026, 12, 2), r.next(at(2026, 12, 1), at(2026, 12, 1)))
    }

    @Test fun weekly_byday() {
        val r = RRule.parse("FREQ=WEEKLY;BYDAY=MO,WE")!!
        // 2026-12-01 是週二；之後的第一個是週三 12/2，接著週一 12/7
        val start = at(2026, 12, 1)
        val occ = r.occurrences(start).take(3).toList()
        assertEquals(listOf(at(2026, 12, 2), at(2026, 12, 7), at(2026, 12, 9)), occ)
    }

    @Test fun weekly_without_byday_keeps_weekday() {
        val r = RRule.parse("FREQ=WEEKLY;INTERVAL=2")!!
        assertEquals(at(2026, 12, 15), r.next(at(2026, 12, 1), at(2026, 12, 2)))
    }

    @Test fun monthly_and_yearly() {
        assertEquals(at(2027, 1, 15), RRule.parse("FREQ=MONTHLY")!!.next(at(2026, 11, 15), at(2026, 12, 20)))
        assertEquals(at(2027, 3, 1), RRule.parse("FREQ=YEARLY")!!.next(at(2026, 3, 1), at(2026, 3, 2)))
    }

    @Test fun count_and_until_limit() {
        val c = RRule.parse("FREQ=DAILY;COUNT=3")!!
        assertNull(c.next(at(2026, 12, 1), at(2026, 12, 3)))
        val u = RRule.parse("FREQ=DAILY;UNTIL=20261203")!!
        assertEquals(at(2026, 12, 3), u.next(at(2026, 12, 1), at(2026, 12, 2)))
        assertNull(u.next(at(2026, 12, 1), at(2026, 12, 3)))
    }

    @Test fun between_range() {
        val r = RRule.parse("FREQ=WEEKLY;BYDAY=MO")!!
        val list = r.between(at(2026, 11, 2), at(2026, 12, 1, 0), at(2027, 1, 1, 0))
        assertEquals(4, list.size) // 12/7, 12/14, 12/21, 12/28
    }

    @Test fun invalid_rules() {
        assertNull(RRule.parse(""))
        assertNull(RRule.parse("FREQ=HOURLY"))
        assertNull(RRule.parse("BYDAY=MO"))
    }

    @Test fun labels() {
        assertEquals("每週 一、三", RRule.parse("FREQ=WEEKLY;BYDAY=WE,MO")!!.label())
        assertEquals("每 2 天", RRule.parse("FREQ=DAILY;INTERVAL=2")!!.label())
    }
}
