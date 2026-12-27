package com.jaake.lifeapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

/** 重複規則、完成後推到下一次、合併、清單、排版。都是純計算。 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class LogicTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 0) = ZonedDateTime.of(y, m, d, h, min, 0, 0, Times.zone)
    private fun iso(z: ZonedDateTime) = Times.format(z)
    private fun task(start: ZonedDateTime?, repeat: String = "", remind: ZonedDateTime? = null, allDay: Boolean = false) =
        Item("t", Item.TYPE_TASK, "t", startAt = start?.let(::iso).orEmpty(), remindAt = remind?.let(::iso).orEmpty(), repeat = repeat, allDay = allDay)

    // ---------- 重複規則 ----------

    @Test fun monthly_nth_weekday() {
        val second = RRule.parse("FREQ=MONTHLY;BYDAY=2TU")!!
        assertEquals(listOf(at(2026, 12, 8), at(2027, 1, 12)), second.occurrences(at(2026, 12, 1)).take(2).toList())
        val last = RRule.parse("FREQ=MONTHLY;BYDAY=-1FR")!!
        assertEquals(at(2026, 12, 25), last.next(at(2026, 12, 1), at(2026, 12, 1)))
        val workday = RRule.parse("FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1")!!
        assertEquals(at(2027, 1, 29), workday.next(at(2026, 12, 1), at(2027, 1, 1)))
        assertEquals("每月 第 2 個週二", second.label())
    }

    @Test fun monthly_31_returns_to_31() {
        val r = RRule.parse("FREQ=MONTHLY")!!
        assertEquals(listOf(at(2027, 1, 31), at(2027, 2, 28), at(2027, 3, 31)), r.occurrences(at(2027, 1, 31)).take(3).toList())
        assertEquals(at(2027, 2, 28), RRule.parse("FREQ=MONTHLY;BYMONTHDAY=-1")!!.next(at(2027, 1, 5), at(2027, 2, 1)))
    }

    @Test fun rule_edit_keeps_unknown_parts() {
        assertEquals("FREQ=WEEKLY;WKST=SU;INTERVAL=2", RRule.with("RRULE:FREQ=WEEKLY;WKST=SU", "INTERVAL", "2"))
        assertEquals("FREQ=DAILY", RRule.with("FREQ=DAILY;COUNT=3", "COUNT", null))
    }

    // ---------- 提醒 ----------

    @Test fun reminder_follows_event_rule_when_it_is_on_the_day_before() {
        // 每週一 9:00 的會議，前一天（週日）21:00 提醒
        val e = Item("e", Item.TYPE_EVENT, "會議", startAt = iso(at(2026, 12, 28)), remindAt = iso(at(2026, 12, 27, 21)), repeat = "FREQ=WEEKLY;BYDAY=MO")
        assertEquals(at(2026, 12, 27, 21), Recurrence.nextTrigger(e, at(2026, 12, 27, 10)))
        assertEquals(at(2027, 1, 3, 21), Recurrence.nextTrigger(e, at(2026, 12, 27, 21)))
    }

    @Test fun closed_alarm_does_not_ring() {
        val a = Item("a", Item.TYPE_ALARM, "起床", remindAt = iso(at(2026, 12, 1, 7)), repeat = "FREQ=DAILY")
        assertNotNull(Recurrence.nextTrigger(a, at(2026, 12, 27)))
        assertNull(Recurrence.nextTrigger(a.copy(done = true), at(2026, 12, 27)))
    }

    // ---------- 完成重複任務 ----------

    @Test fun completing_repeating_task_moves_to_next_time() {
        val t = task(at(2026, 12, 27, 20), "FREQ=DAILY", remind = at(2026, 12, 27, 19, 30))
        val next = Recurrence.complete(t, at(2026, 12, 27, 9))
        assertFalse(next.done)
        assertEquals(at(2026, 12, 28, 20), next.start)
        assertEquals(at(2026, 12, 28, 19, 30), next.remind)
    }

    @Test fun completing_long_overdue_task_skips_to_future() {
        val next = Recurrence.complete(task(at(2026, 12, 1), "FREQ=WEEKLY;BYDAY=TU"), at(2026, 12, 27))
        assertEquals(at(2026, 12, 29), next.start)
    }

    @Test fun completing_counts_down_and_finishes() {
        val t = task(at(2026, 12, 26), "FREQ=DAILY;COUNT=3")
        val a = Recurrence.complete(t, at(2026, 12, 26, 10))
        assertEquals("FREQ=DAILY;COUNT=2", a.repeat)
        val b = Recurrence.complete(a, at(2026, 12, 27, 10))
        assertEquals("FREQ=DAILY;COUNT=1", b.repeat)
        assertTrue(Recurrence.complete(b, at(2026, 12, 28, 10)).done)
    }

    @Test fun completing_monthly_31_does_not_drift() {
        val feb = Recurrence.complete(task(at(2027, 1, 31), "FREQ=MONTHLY"), at(2027, 1, 31, 10))
        assertEquals(at(2027, 2, 28), feb.start)
        assertEquals(at(2027, 3, 31), Recurrence.complete(feb, at(2027, 2, 28, 10)).start)
    }

    @Test fun postpone_past_time_becomes_all_day() {
        val now = at(2026, 12, 27, 15)
        val late = Recurrence.postpone(task(at(2026, 12, 25, 20)), LocalDate.of(2026, 12, 27), now)
        assertEquals(at(2026, 12, 27, 20), late.start)
        val passed = Recurrence.postpone(task(at(2026, 12, 25, 9), remind = at(2026, 12, 25, 9)), LocalDate.of(2026, 12, 27), now)
        assertTrue(passed.allDay); assertFalse(passed.isOverdue(now)); assertEquals("", passed.remindAt)
    }

    // ---------- 合併 ----------

    @Test fun merge_keeps_both_sides() {
        val o = Item("1", title = "會議", body = "A", startAt = "s1")
        val r = Merge.threeWay(o, o.copy(title = "週會"), o.copy(startAt = "s2", updatedAt = "later"))
        assertFalse(r.conflict)
        assertEquals("週會", r.item.title); assertEquals("s2", r.item.startAt)
        val c = Merge.threeWay(o, o.copy(body = "手機"), o.copy(body = "Claude"))
        assertTrue(c.conflict); assertEquals("手機", c.item.body)
    }

    // ---------- 清單 ----------

    @Test fun checklist_round_trip() {
        val body = "採買\n- [ ] 牛奶\n- [x] 雞蛋"
        assertEquals(body, Checklist.format(Checklist.parse(body)))
        assertEquals(1 to 2, Checklist.progress(body))
        assertEquals("採買\n- [x] 牛奶\n- [x] 雞蛋", Checklist.toggle(body, 1))
        assertEquals("採買\n牛奶\n雞蛋", Checklist.toText(body))
        assertEquals("- [ ] a\n- [ ] b", Checklist.fromText("a\n\nb"))
        assertFalse(Checklist.has("[v]ideo 清單\n- 一般項目"))
        assertEquals("牛奶", Item("1", body = "- [ ] \n- [ ] 牛奶").displayTitle)
    }

    // ---------- 今天、分組、時間軸 ----------

    @Test fun today_plan() {
        val now = at(2026, 12, 27, 10)
        val items = listOf(
            task(at(2026, 12, 26)).copy(id = "overdue"),
            task(at(2026, 12, 27, 0), allDay = true).copy(id = "today"),
            Item("daily", Item.TYPE_TASK, "吃藥", startAt = iso(at(2026, 12, 1, 22)), repeat = "FREQ=DAILY"),
            Item("trip", Item.TYPE_EVENT, "旅行", startAt = iso(at(2027, 1, 6)), pinned = true),
            Item("tomorrow", Item.TYPE_EVENT, "開會", startAt = iso(at(2026, 12, 28))),
        )
        val p = Schedule.today(items, now)
        assertEquals(setOf("overdue", "daily"), p.overdue.map { it.id }.toSet())
        assertEquals(listOf("today"), p.occurrences.map { it.item.id })
        assertEquals(listOf("tomorrow"), p.upcoming.flatMap { it.second }.map { it.item.id })
        assertEquals(10L, p.countdowns.single().second)
    }

    @Test fun event_without_date_is_still_visible() {
        val b = Schedule.buckets(listOf(Item("e", Item.TYPE_EVENT, "聚餐")), at(2026, 12, 27))
        assertEquals("e", b[Schedule.Bucket.NO_DATE]!!.single().id)
    }

    @Test fun overlapping_blocks_share_width() {
        val d = LocalDate.of(2026, 12, 27)
        fun o(id: String, s: ZonedDateTime, e: ZonedDateTime?) = Occurrence(Item(id, Item.TYPE_EVENT), s, e)
        val b = Schedule.layoutDay(d, listOf(
            o("a", at(2026, 12, 27, 9), at(2026, 12, 27, 11)), o("b", at(2026, 12, 27, 10), at(2026, 12, 27, 12)),
            o("c", at(2026, 12, 27, 11), at(2026, 12, 27, 13)), o("d", at(2026, 12, 27, 15), null),
            o("late", at(2026, 12, 27, 23, 50), null),
        )).associateBy { it.occ.item.id }
        assertEquals(2, b["a"]!!.columns); assertEquals(0, b["c"]!!.column); assertEquals(1, b["b"]!!.column)
        assertEquals(1, b["d"]!!.columns); assertEquals(30, b["d"]!!.endMin - b["d"]!!.startMin)
        assertEquals(1440, b["late"]!!.endMin)
    }

    @Test fun multi_day_event_shows_every_day_and_midnight_end_is_exclusive() {
        val e = Item("e", Item.TYPE_EVENT, startAt = iso(at(2026, 12, 20, 0)), endAt = iso(at(2026, 12, 23, 0)), allDay = true)
        val days = Schedule.byDay(listOf(e), LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 31)).keys.sorted()
        assertEquals(listOf(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 22)), days)
    }

    @Test fun search_matches_all_words_and_tags() {
        val items = listOf(Item("1", title = "牙醫回診", tags = "健康"), Item("2", body = "問牙醫矯正費用"), Item("3", title = "買菜"))
        assertEquals(listOf("1", "2"), Search.find(items, "牙醫").map { it.id })
        assertEquals(listOf("2"), Search.find(items, "牙醫 費用").map { it.id })
        assertEquals(listOf("1"), Search.find(items, "#健").map { it.id })
    }

    @Test fun unknown_type_falls_back_to_note() {
        assertEquals(Item.TYPE_NOTE, Item.fromJson(org.json.JSONObject().put("id", "1").put("type", "reminder")).type)
    }
}
