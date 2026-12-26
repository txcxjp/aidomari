package com.aidomari.app.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicalDayBoundaryTest {

    private val tokyoZone = ZoneId.of("Asia/Tokyo")

    @Test
    fun logicalDateOf_splitsDayAt4Am() {
        val beforeCutoff = ZonedDateTime.of(2026, 12, 26, 3, 59, 59, 999_000_000, tokyoZone).toInstant().toEpochMilli()
        val atCutoff = ZonedDateTime.of(2026, 12, 26, 4, 0, 0, 0, tokyoZone).toInstant().toEpochMilli()

        assertEquals(LocalDate.of(2026, 12, 25), LogicalDayBoundary.logicalDateOf(beforeCutoff, tokyoZone))
        assertEquals(LocalDate.of(2026, 12, 26), LogicalDayBoundary.logicalDateOf(atCutoff, tokyoZone))
    }

    @Test
    fun logicalToday_respects4AmCutoffAcrossMonthBoundary() {
        val dec1At130Am = ZonedDateTime.of(2026, 12, 1, 1, 30, 0, 0, tokyoZone)
        val dec1At400Am = ZonedDateTime.of(2026, 12, 1, 4, 0, 0, 0, tokyoZone)

        assertEquals(LocalDate.of(2026, 11, 30), LogicalDayBoundary.logicalToday(tokyoZone, dec1At130Am))
        assertEquals(LocalDate.of(2026, 12, 1), LogicalDayBoundary.logicalToday(tokyoZone, dec1At400Am))
    }

    @Test
    fun logicalDateOf_handlesDstSpringForwardAt4Am() {
        val nyZone = ZoneId.of("America/New_York")
        val springBefore4 = ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, nyZone).toInstant().toEpochMilli()
        val springAt4 = ZonedDateTime.of(2026, 3, 8, 4, 0, 0, 0, nyZone).toInstant().toEpochMilli()

        assertEquals(LocalDate.of(2026, 3, 7), LogicalDayBoundary.logicalDateOf(springBefore4, nyZone))
        assertEquals(LocalDate.of(2026, 3, 8), LogicalDayBoundary.logicalDateOf(springAt4, nyZone))
    }
}
