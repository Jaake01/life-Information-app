package com.jaake.lifeapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class QuickParserTest {
    // 2026-12-27 週日 10:20
    private val now = ZonedDateTime.of(2026, 12, 27, 10, 20, 0, 0, Times.zone)

    private fun check(
        text: String, title: String, start: String?, type: String = Item.TYPE_TASK, allDay: Boolean = false,
        repeat: String = "", tags: List<String> = emptyList(), end: String? = null, at: ZonedDateTime = now, default: String = Item.TYPE_TASK,
    ) {
        val r = QuickParser.parse(text, at, default)
        fun f(z: ZonedDateTime?) = z?.toLocalDateTime()?.toString()
        assertEquals("$text 標題", title, r.title)
        assertEquals("$text 開始", start, f(r.start))
        assertEquals("$text 結束", end, f(r.end))
        assertEquals("$text 整天", allDay, r.allDay)
        assertEquals("$text 類別", type, r.type)
        assertEquals("$text 重複", repeat, r.repeat)
        assertEquals("$text 標籤", tags, r.tags)
    }

    @Test fun absolute_and_relative_days() {
        check("明天下午3點半 看牙醫 #健康", "看牙醫", "2026-12-28T15:30", Item.TYPE_EVENT, tags = listOf("健康"))
        check("後天 繳電話費", "繳電話費", "2026-12-29T00:00", allDay = true)
        check("大後天繳電話費", "繳電話費", "2026-12-30T00:00", allDay = true)
        check("12/25 交換禮物", "交換禮物", "2027-12-25T00:00", allDay = true) // 今年的已經過了
        check("1月3日 上午10點 交報告", "交報告", "2027-01-03T10:00")
        check("2027/3/5 換機油", "換機油", "2027-03-05T00:00", allDay = true)
        check("3天後 還書", "還書", "2026-12-30T00:00", allDay = true)
        check("兩週後 剪頭髮", "剪頭髮", "2027-01-10T00:00", allDay = true)
        check("31號 結算", "結算", "2026-12-31T00:00", allDay = true)
        check("月底 對帳", "對帳", "2026-12-31T00:00", allDay = true)
    }

    @Test fun weekdays() {
        check("週五 買菜", "買菜", "2027-01-01T00:00", allDay = true)
        check("星期日 洗車", "洗車", "2026-12-27T00:00", allDay = true)
        check("下週三 早上9點 送修", "送修", "2026-12-30T09:00") // 今天是週日，下週從明天開始
        check("下下週一 續約", "續約", "2027-01-04T00:00", allDay = true)
    }

    @Test fun relative_minutes_are_reminders() {
        check("30分鐘後提醒我關火", "關火", "2026-12-27T10:50")
        check("半小時後 收衣服", "收衣服", "2026-12-27T10:50")
        check("兩個小時後 吃藥", "吃藥", "2026-12-27T12:20")
        check("1個半小時後 出門", "出門", "2026-12-27T11:50")
        check("十五分鐘後 關瓦斯", "關瓦斯", "2026-12-27T10:35")
    }

    @Test fun periods_of_day() {
        check("今晚8點 倒垃圾", "倒垃圾", "2026-12-27T20:00")
        check("今晚看書", "今晚看書", "2026-12-27T00:00", allDay = true)
        check("明早7點半 量血壓", "量血壓", "2026-12-28T07:30")
        check("中午 拿包裹", "拿包裹", "2026-12-27T12:00")
        check("晚上12點 搶票", "搶票", "2026-12-28T00:00")
        check("凌晨12點半 搶票", "搶票", "2026-12-28T00:30")
        check("3點 拿包裹", "拿包裹", "2026-12-27T15:00") // 沒講上下午，1～6 點當下午
        check("9點 倒垃圾", "倒垃圾", "2026-12-27T21:00") // 早上 9 點已過 → 今晚
        check("晚上七點 倒垃圾", "倒垃圾", "2026-12-27T19:00")
        check("三點十五分 拿包裹", "拿包裹", "2026-12-27T15:15")
    }

    @Test fun ranges_become_events() {
        check("週五 14:00-16:00 部門會議", "部門會議", "2027-01-01T14:00", Item.TYPE_EVENT, end = "2027-01-01T16:00")
        check("明天下午3點到5點 大掃除", "大掃除", "2026-12-28T15:00", Item.TYPE_EVENT, end = "2026-12-28T17:00")
        check("明天晚上10點到凌晨1點 值班", "值班", "2026-12-28T22:00", Item.TYPE_EVENT, end = "2026-12-29T01:00")
    }

    @Test fun repeats() {
        check("每週一三 早上8點 倒垃圾", "倒垃圾", "2026-12-28T08:00", repeat = "FREQ=WEEKLY;BYDAY=MO,WE")
        check("每週一、週三和週五 晚上7點 跑步", "跑步", "2026-12-28T19:00", repeat = "FREQ=WEEKLY;BYDAY=MO,WE,FR")
        check("每天晚上11點 吃藥", "吃藥", "2026-12-27T23:00", repeat = "FREQ=DAILY")
        check("每天早上8點 吃藥", "吃藥", "2026-12-28T08:00", repeat = "FREQ=DAILY")
        check("每月5號 繳房租", "繳房租", "2027-01-05T00:00", allDay = true, repeat = "FREQ=MONTHLY;BYMONTHDAY=5")
        check("每月底 對帳", "對帳", "2026-12-31T00:00", allDay = true, repeat = "FREQ=MONTHLY;BYMONTHDAY=-1")
        check("平日早上7點鬧鐘", "鬧鐘", "2026-12-28T07:00", Item.TYPE_ALARM, repeat = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR")
        check("每兩週五 打掃", "打掃", "2027-01-01T00:00", allDay = true, repeat = "FREQ=WEEKLY;INTERVAL=2;BYDAY=FR")
        check("每3天 澆花", "澆花", "2026-12-27T00:00", allDay = true, repeat = "FREQ=DAILY;INTERVAL=3")
        check("每年 3/8 換濾心", "換濾心", "2027-03-08T00:00", allDay = true, repeat = "FREQ=YEARLY")
    }

    @Test fun plain_text_is_left_alone() {
        check("買牛奶", "買牛奶", null)
        check("想法：把陽台改成書房", "想法：把陽台改成書房", null, Item.TYPE_NOTE, default = Item.TYPE_NOTE)
        check("寄 10 份合約", "寄 10 份合約", null)
        check("讀一點書", "讀一點書", null)
        check("打 0912345678", "打 0912345678", null)
        check("比例 13/45", "比例 13/45", null)
    }

    @Test fun to_item_sets_reminder_and_end() {
        val base = Item(id = "x")
        val e = QuickParser.toItem(QuickParser.parse("明天下午3點 開會", now), base, 10)
        assertEquals(50, e.remind!!.minute)
        assertEquals(16, e.end!!.hour)
        val a = QuickParser.toItem(QuickParser.parse("明天早上6點叫我起床", now), base, 10)
        assertEquals(Item.TYPE_ALARM, a.type)
        assertEquals("", a.startAt)
        assertEquals(6, a.remind!!.hour)
        val d = QuickParser.toItem(QuickParser.parse("明天 還書", now), base, 10)
        assertNull(d.remind)
        assertTrue(d.allDay)
    }

    @Test fun chinese_numbers() {
        assertEquals(12, QuickParser.num("十二")); assertEquals(25, QuickParser.num("二十五")); assertEquals(20, QuickParser.num("二十"))
        assertEquals(2, QuickParser.num("兩")); assertEquals(15, QuickParser.num("１５")); assertEquals(-1, QuickParser.num("十十"))
    }

    /** 不管打什麼都不能當掉 */
    @Test fun never_throws() {
        val parts = listOf("每", "週", "一", "下", "月", "號", "99", "0", "點", "半", ":", "-", "到", "#", "晚", "今", "/", "13", "天", "後", " ", "底", "分", "25", "小時", "年", "日")
        val rnd = java.util.Random(7)
        repeat(20000) {
            val s = (0..rnd.nextInt(8)).joinToString("") { parts[rnd.nextInt(parts.size)] }
            try { QuickParser.toItem(QuickParser.parse(s, now), Item(id = "x"), 10) } catch (e: Exception) { throw AssertionError("「$s」", e) }
        }
    }
}
