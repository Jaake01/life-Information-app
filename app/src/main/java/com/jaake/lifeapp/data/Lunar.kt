package com.jaake.lifeapp.data

import android.icu.util.ChineseCalendar
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.Date

/** 農曆與台灣節日。用 Android 內建的農曆換算，不用網路。只標節日名稱，不代表當天放假。 */
object Lunar {
    data class Info(val month: Int, val day: Int, val leap: Boolean, val festival: String?) {
        /** 月曆格子裡的短字：初一顯示月份，其他顯示日 */
        val short: String get() = if (day == 1) (if (leap) "閏" else "") + MONTHS[month - 1] + "月" else DAYS[day - 1]
        val full: String get() = "農曆" + (if (leap) "閏" else "") + MONTHS[month - 1] + "月" + DAYS[day - 1]
    }

    private val MONTHS = listOf("正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二")
    private val DAYS = (1..30).map { d ->
        val n = "一二三四五六七八九十"
        when {
            d <= 10 -> "初${n[d - 1]}"
            d < 20 -> "十${n[d - 11]}"
            d == 20 -> "二十"
            d < 30 -> "廿${n[d - 21]}"
            else -> "三十"
        }
    }

    private val TAIPEI = ZoneId.of("Asia/Taipei")
    private val cache = ConcurrentHashMap<LocalDate, Info>()

    fun of(date: LocalDate): Info = cache.getOrPut(date) {
        val (m, d, leap) = convert(date)
        // 除夕：隔天是正月初一（臘月可能只有 29 天）
        val eve = m == 12 && convert(date.plusDays(1)).let { it.first == 1 && it.second == 1 }
        Info(m, d, leap, solar(date) ?: if (eve) "除夕" else if (leap) null else lunar(m, d))
    }

    private fun convert(date: LocalDate): Triple<Int, Int, Boolean> {
        val c = ChineseCalendar(Date.from(date.atTime(12, 0).atZone(TAIPEI).toInstant()))
        return Triple(c.get(ChineseCalendar.MONTH) + 1, c.get(ChineseCalendar.DAY_OF_MONTH), c.get(ChineseCalendar.IS_LEAP_MONTH) == 1)
    }

    private fun lunar(m: Int, d: Int): String? = when (m to d) {
        1 to 1 -> "春節"
        1 to 15 -> "元宵節"
        5 to 5 -> "端午節"
        7 to 7 -> "七夕"
        7 to 15 -> "中元節"
        8 to 15 -> "中秋節"
        9 to 9 -> "重陽節"
        12 to 16 -> "尾牙"
        else -> null
    }

    private fun solar(d: LocalDate): String? {
        if (d.monthValue == 4 && d.dayOfMonth == qingming(d.year)) return "清明節"
        if (d.monthValue == 5 && d.dayOfWeek.value == 7 && d.dayOfMonth in 8..14) return "母親節"
        return when (d.monthValue to d.dayOfMonth) {
            1 to 1 -> "元旦"
            2 to 14 -> "情人節"
            2 to 28 -> "和平紀念日"
            4 to 4 -> "兒童節"
            5 to 1 -> "勞動節"
            8 to 8 -> "父親節"
            9 to 28 -> "教師節"
            10 to 10 -> "國慶日"
            10 to 25 -> "光復節"
            10 to 31 -> "萬聖節"
            12 to 25 -> "聖誕節"
            12 to 31 -> "跨年夜"
            else -> null
        }
    }

    /** 清明日期的常用公式，適用 2000～2099 */
    private fun qingming(year: Int): Int {
        val y = year % 100
        return (y * 0.2422 + 4.81).toInt() - y / 4
    }
}
