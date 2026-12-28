package com.aidomari.app.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class CardSnoozeCalculatorTest {

    private val zoneId = ZoneId.of("Asia/Tokyo")
    private val today = LocalDate.of(2026, 11, 7)

    @Test
    fun calculateNextSnooze_fromLevel0_returnsTomorrowEndingAtNext4AmBoundary() {
        val result = CardSnoozeCalculator.calculateNextSnooze(
            currentLevel = 0,
            today = today,
            zoneId = zoneId,
        )

        val expectedDate = today.plusDays(1)
        val expectedMillis = LogicalDayBoundary.endOfLogicalDayEpochMillis(expectedDate, zoneId)

        assertEquals(1, result.newLevel)
        assertEquals("明日まで", result.durationLabel)
        assertEquals(expectedMillis, result.snoozedUntil)

        // Remains snoozed before 04:00 AM on Nov 9 and expires right at 04:00 AM
        val before4Am = ZonedDateTime.of(2026, 11, 9, 3, 59, 59, 0, zoneId).toInstant().toEpochMilli()
        val at4Am = ZonedDateTime.of(2026, 11, 9, 4, 0, 0, 0, zoneId).toInstant().toEpochMilli()
        assertTrue(result.snoozedUntil > before4Am)
        assertFalse(result.snoozedUntil > at4Am)
    }

    @Test
    fun calculateNextSnooze_fromLevel1_returns1WeekEndingAt4AmBoundary() {
        val result = CardSnoozeCalculator.calculateNextSnooze(
            currentLevel = 1,
            today = today,
            zoneId = zoneId,
        )

        val expectedDate = today.plusDays(7)
        val expectedMillis = LogicalDayBoundary.endOfLogicalDayEpochMillis(expectedDate, zoneId)

        assertEquals(2, result.newLevel)
        assertEquals("1週間後まで", result.durationLabel)
        assertEquals(expectedMillis, result.snoozedUntil)
    }

    @Test
    fun calculateNextSnooze_fromLevel2_returns2WeeksEndingAt4AmBoundary() {
        val result = CardSnoozeCalculator.calculateNextSnooze(
            currentLevel = 2,
            today = today,
            zoneId = zoneId,
        )

        val expectedDate = today.plusDays(14)
        val expectedMillis = LogicalDayBoundary.endOfLogicalDayEpochMillis(expectedDate, zoneId)

        assertEquals(3, result.newLevel)
        assertEquals("2週間後まで", result.durationLabel)
        assertEquals(expectedMillis, result.snoozedUntil)
    }

    @Test
    fun calculateNextSnooze_fromLevel3_returns1MonthEndingAt4AmBoundary() {
        val result = CardSnoozeCalculator.calculateNextSnooze(
            currentLevel = 3,
            today = today,
            zoneId = zoneId,
        )

        val expectedDate = today.plusDays(30)
        val expectedMillis = LogicalDayBoundary.endOfLogicalDayEpochMillis(expectedDate, zoneId)

        assertEquals(4, result.newLevel)
        assertEquals("1ヶ月後まで", result.durationLabel)
        assertEquals(expectedMillis, result.snoozedUntil)
    }

    @Test
    fun formatSnoozedUntilDate_handlesBoth4AmEndOfLogicalDayAndLegacyMidnight() {
        val targetDate = LocalDate.of(2026, 11, 8)
        val logicalEnd = LogicalDayBoundary.endOfLogicalDayEpochMillis(targetDate, zoneId)
        val legacyEnd = targetDate.atTime(LocalTime.MAX).atZone(zoneId).toInstant().toEpochMilli()

        assertEquals("11月8日まで", CardSnoozeCalculator.formatSnoozedUntilDate(logicalEnd, zoneId))
        assertEquals("11月8日まで", CardSnoozeCalculator.formatSnoozedUntilDate(legacyEnd, zoneId))
    }

    @Test
    fun lateNight130AmLogicalToday_setsNextDaySnoozeForSameEvening() {
        // 2026-12-29 01:30 AM belongs to logical day 2026-12-28 -> "明日まで" = ends at Dec 30 03:59:59.999
        val dec29At130Am = ZonedDateTime.of(2026, 12, 29, 1, 30, 0, 0, zoneId)
        val logicalToday = LogicalDayBoundary.logicalToday(zoneId, dec29At130Am)
        val result = CardSnoozeCalculator.calculateNextSnooze(0, today = logicalToday, zoneId = zoneId)

        assertEquals(LocalDate.of(2026, 12, 28), logicalToday)
        assertEquals("12月29日まで", CardSnoozeCalculator.formatSnoozedUntilDate(result.snoozedUntil, zoneId))
        assertEquals(
            ZonedDateTime.of(2026, 12, 30, 4, 0, 0, 0, zoneId).toInstant().toEpochMilli() - 1L,
            result.snoozedUntil,
        )
    }
}
