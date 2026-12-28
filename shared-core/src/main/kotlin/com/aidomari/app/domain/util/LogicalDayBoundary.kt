package com.aidomari.app.domain.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Defines logical study days starting at 04:00 AM local time so late-night study (00:00-03:59)
 * stays grouped with the preceding day across past-day decks, calendar history, and daily stats.
 */
object LogicalDayBoundary {
    const val DAY_RESET_HOUR: Int = 4

    fun logicalDateOf(
        timestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LocalDate {
        val zoned = Instant.ofEpochMilli(timestampMillis).atZone(zoneId)
        return if (zoned.hour < DAY_RESET_HOUR) {
            zoned.toLocalDate().minusDays(1)
        } else {
            zoned.toLocalDate()
        }
    }

    fun logicalToday(
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: ZonedDateTime = ZonedDateTime.now(zoneId),
    ): LocalDate = if (now.hour < DAY_RESET_HOUR) {
        now.toLocalDate().minusDays(1)
    } else {
        now.toLocalDate()
    }

    fun startOfLogicalDayEpochMillis(
        today: LocalDate = logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long = today.atTime(DAY_RESET_HOUR, 0).atZone(zoneId).toInstant().toEpochMilli()

    /**
     * Last millisecond of the logical day (03:59:59.999 the following calendar morning),
     * so comparisons such as `snoozedUntil > now` expire cleanly at 04:00 AM.
     */
    fun endOfLogicalDayEpochMillis(
        day: LocalDate = logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long = startOfLogicalDayEpochMillis(day.plusDays(1), zoneId) - 1L
}
