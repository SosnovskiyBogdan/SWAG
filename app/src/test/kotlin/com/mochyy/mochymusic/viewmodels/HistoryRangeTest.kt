package com.mochyy.mochymusic.viewmodels

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class HistoryRangeTest {
    private val today = LocalDate.of(2024, 3, 1)
    @Test fun oneDay() {
        val r = HistoryRange.recent(today, 1)
        assertTrue(today in r)
        assertFalse(today.minusDays(1) in r)
        assertFalse(today.plusDays(1) in r)
    }
    @Test fun leapMonth() {
        val r = HistoryRange.recent(today, 7)
        assertEquals(LocalDate.of(2024, 2, 24), r.first)
        assertTrue(today.minusDays(6) in r)
        assertFalse(today.minusDays(7) in r)
    }
    @Test fun yearBoundary() {
        assertEquals(LocalDate.of(2023, 12, 3), HistoryRange.recent(LocalDate.of(2024, 1, 1), 30).first)
    }
    @Test fun reversed() {
        val r = HistoryRange(today, today.minusDays(1))
        assertFalse(r.valid)
        assertFalse(today in r)
    }
    @Test fun unbounded() {
        assertTrue(today in HistoryRange(null, null))
        assertTrue(today in HistoryRange(today, null))
        assertTrue(today in HistoryRange(null, today))
    }
    @Test fun duration() {
        assertEquals("0:00:00", historyClock(-1))
        assertEquals("25:01:02", historyClock(90062999L))
    }
}
