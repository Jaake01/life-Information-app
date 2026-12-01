package com.jaake.lifeapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class TimesTest {
    @Test fun parses_iso_with_offset() {
        assertEquals(Instant.parse("2026-12-20T06:30:00Z"), Times.parse("2026-12-20T14:30:00+08:00")!!.toInstant())
    }

    @Test fun parses_date_only_and_local() {
        assertEquals(2026, Times.parse("2026-12-20")!!.year)
        assertEquals(14, Times.parse("2026-12-20T14:30:00")!!.hour)
    }

    @Test fun blank_is_null() {
        assertNull(Times.parse(""))
        assertNull(Times.parse("not a date"))
    }

    @Test fun format_round_trip() {
        val z = Times.parse("2026-12-20T14:30:00+08:00")!!
        assertEquals(z.toInstant(), Times.parse(Times.format(z))!!.toInstant())
    }
}
