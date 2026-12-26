package com.aidomari.app.domain.util

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.PastDayDeckType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PastDayDecksCalculatorTest {

    private val zoneId = ZoneId.of("Asia/Tokyo")
    private val today = LocalDate.of(2026, 11, 7)

    private fun createCard(id: String): Card = Card(
        id = id,
        deckId = "deck-1",
        term = "term-$id",
        description = "description-$id",
    )

    private fun epochMillisFor(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zoneId).toInstant().toEpochMilli()

    @Test
    fun calculate_emptyInput_returnsEmptyMap() {
        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = emptyList(),
            today = today,
            zoneId = zoneId,
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun calculate_todayAndIntermediateDays_ignored() {
        val input = listOf(
            createCard("card-today") to epochMillisFor(today),
            createCard("card-2days") to epochMillisFor(today.minusDays(2)),
            createCard("card-5days") to epochMillisFor(today.minusDays(5)),
            createCard("card-6days") to epochMillisFor(today.minusDays(6)),
            createCard("card-28days") to epochMillisFor(today.minusDays(28)),
            createCard("card-29days") to epochMillisFor(today.minusDays(29)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        assertTrue(result.isEmpty())
    }

    @Test
    fun calculate_yesterdayCard_extractedCorrectly() {
        val card1 = createCard("card-y1")
        val card2 = createCard("card-y2")
        val input = listOf(
            card1 to epochMillisFor(today.minusDays(1), 9),
            card2 to epochMillisFor(today.minusDays(1), 22),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        assertEquals(1, result.size)
        val yesterdayGroup = result[PastDayDeckType.YESTERDAY]
        assertNotNull(yesterdayGroup)
        assertEquals(today.minusDays(1), yesterdayGroup?.targetDate)
        assertEquals(1L, yesterdayGroup?.daysAgo)
        assertEquals(2, yesterdayGroup?.cards?.size)
    }

    @Test
    fun calculate_weekCard_exact7DaysAgo() {
        val card = createCard("card-week-7")
        val input = listOf(
            card to epochMillisFor(today.minusDays(7)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        val weekGroup = result[PastDayDeckType.WEEK]
        assertNotNull(weekGroup)
        assertEquals(today.minusDays(7), weekGroup?.targetDate)
        assertEquals(7L, weekGroup?.daysAgo)
        assertEquals(listOf(card), weekGroup?.cards)
    }

    @Test
    fun calculate_weekCard_aggregatesAllDaysWithin7To13Range() {
        // 7〜13日前は代表1日ではなく範囲全体を集約する
        val card7 = createCard("card-week-7")
        val card9 = createCard("card-week-9")
        val card13 = createCard("card-week-13")
        val card14 = createCard("card-two-weeks-14")
        val input = listOf(
            card7 to epochMillisFor(today.minusDays(7)),
            card9 to epochMillisFor(today.minusDays(9)),
            card13 to epochMillisFor(today.minusDays(13)),
            card14 to epochMillisFor(today.minusDays(14)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        val weekGroup = result[PastDayDeckType.WEEK]
        assertNotNull(weekGroup)
        assertEquals(today.minusDays(7), weekGroup?.targetDate)
        assertEquals(7L, weekGroup?.daysAgo)
        assertEquals(listOf(card7, card9, card13), weekGroup?.cards)

        val twoWeeksGroup = result[PastDayDeckType.TWO_WEEKS]
        assertNotNull(twoWeeksGroup)
        assertEquals(listOf(card14), twoWeeksGroup?.cards)
    }

    @Test
    fun calculate_twoWeeksAndThreeWeeks_aggregateRespectiveRanges() {
        val card14 = createCard("card-14")
        val card20 = createCard("card-20")
        val card21 = createCard("card-21")
        val card27 = createCard("card-27")
        val input = listOf(
            card14 to epochMillisFor(today.minusDays(14)),
            card20 to epochMillisFor(today.minusDays(20)),
            card21 to epochMillisFor(today.minusDays(21)),
            card27 to epochMillisFor(today.minusDays(27)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        assertEquals(listOf(card14, card20), result[PastDayDeckType.TWO_WEEKS]?.cards)
        assertEquals(listOf(card21, card27), result[PastDayDeckType.THREE_WEEKS]?.cards)
        assertNull(result[PastDayDeckType.WEEK])
        assertNull(result[PastDayDeckType.MONTH])
    }

    @Test
    fun calculate_monthCard_exact30DaysAgo() {
        val card = createCard("card-month-30")
        val input = listOf(
            card to epochMillisFor(today.minusDays(30)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        val monthGroup = result[PastDayDeckType.MONTH]
        assertNotNull(monthGroup)
        assertEquals(today.minusDays(30), monthGroup?.targetDate)
        assertEquals(30L, monthGroup?.daysAgo)
        assertEquals(listOf(card), monthGroup?.cards)
        assertNull(result[PastDayDeckType.WEEK])
    }

    @Test
    fun calculate_monthCard_fallbackToClosestEarlierDay() {
        // 30日前はなく、35日前と45日前がある場合、30日前に最も近い35日前が選ばれる
        val card35 = createCard("card-month-35")
        val card45 = createCard("card-month-45")
        val input = listOf(
            card35 to epochMillisFor(today.minusDays(35)),
            card45 to epochMillisFor(today.minusDays(45)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        val monthGroup = result[PastDayDeckType.MONTH]
        assertNotNull(monthGroup)
        assertEquals(today.minusDays(35), monthGroup?.targetDate)
        assertEquals(35L, monthGroup?.daysAgo)
        assertEquals(listOf(card35), monthGroup?.cards)
    }

    @Test
    fun calculate_allFivePastDayDecksPresent() {
        val cardYesterday = createCard("card-y")
        val cardWeek = createCard("card-w")
        val cardTwoWeeks = createCard("card-2w")
        val cardThreeWeeks = createCard("card-3w")
        val cardMonth = createCard("card-m")

        val input = listOf(
            cardYesterday to epochMillisFor(today.minusDays(1)),
            cardWeek to epochMillisFor(today.minusDays(8)),
            cardTwoWeeks to epochMillisFor(today.minusDays(16)),
            cardThreeWeeks to epochMillisFor(today.minusDays(24)),
            cardMonth to epochMillisFor(today.minusDays(40)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
        )

        assertEquals(5, result.size)
        assertEquals(1L, result[PastDayDeckType.YESTERDAY]?.daysAgo)
        assertEquals(8L, result[PastDayDeckType.WEEK]?.daysAgo)
        assertEquals(16L, result[PastDayDeckType.TWO_WEEKS]?.daysAgo)
        assertEquals(24L, result[PastDayDeckType.THREE_WEEKS]?.daysAgo)
        assertEquals(40L, result[PastDayDeckType.MONTH]?.daysAgo)
    }

    @Test
    fun calculate_sortsByLowestAccuracyOnLatestStudyDate_withDeterministicTieBreaks() {
        val yesterday = today.minusDays(1)
        val cZeroTwo = createCard("c-0-2") // 0/2 = 0% (2 attempts)
        val cZeroOne = createCard("c-0-1") // 0/1 = 0% (1 attempt)
        val cThird = createCard("c-1-3") // 1/3 = 33%
        val cHalf = createCard("c-1-2") // 1/2 = 50%
        val cPerfectOld = createCard("c-100-old") // 1/1 = 100%, 10:00
        val cPerfectNew = createCard("c-100-new") // 1/1 = 100%, 20:00

        val logs = listOf(
            // cZeroTwo: 2 misses yesterday
            CardStudyLog("l1", cZeroTwo.id, false, epochMillisFor(yesterday, 9)),
            CardStudyLog("l2", cZeroTwo.id, false, epochMillisFor(yesterday, 10)),
            // cZeroOne: 1 miss yesterday (plus old correct log 10 days ago that must be ignored)
            CardStudyLog("l3-old", cZeroOne.id, true, epochMillisFor(today.minusDays(10), 12)),
            CardStudyLog("l3", cZeroOne.id, false, epochMillisFor(yesterday, 11)),
            // cThird: 2 misses + 1 hit = 1/3
            CardStudyLog("l4", cThird.id, false, epochMillisFor(yesterday, 12)),
            CardStudyLog("l5", cThird.id, false, epochMillisFor(yesterday, 13)),
            CardStudyLog("l6", cThird.id, true, epochMillisFor(yesterday, 14)),
            // cHalf: 1 miss + 1 hit = 1/2
            CardStudyLog("l7", cHalf.id, false, epochMillisFor(yesterday, 15)),
            CardStudyLog("l8", cHalf.id, true, epochMillisFor(yesterday, 16)),
            // cPerfectOld & cPerfectNew: 1/1 = 100% (newer timestamp wins tie-break)
            CardStudyLog("l9", cPerfectOld.id, true, epochMillisFor(yesterday, 10)),
            CardStudyLog("l10", cPerfectNew.id, true, epochMillisFor(yesterday, 20)),
        )

        val input = listOf(
            cPerfectNew to epochMillisFor(yesterday, 20),
            cPerfectOld to epochMillisFor(yesterday, 10),
            cHalf to epochMillisFor(yesterday, 16),
            cThird to epochMillisFor(yesterday, 14),
            cZeroOne to epochMillisFor(yesterday, 11),
            cZeroTwo to epochMillisFor(yesterday, 10),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = input,
            today = today,
            zoneId = zoneId,
            studyLogsBeforeToday = logs,
        )

        assertEquals(
            listOf("c-0-2", "c-0-1", "c-1-3", "c-1-2", "c-100-new", "c-100-old"),
            result[PastDayDeckType.YESTERDAY]?.cards?.map { it.id },
        )
    }

    @Test
    fun calculate_rangeAndMonthGroups_alsoSortByLowestAccuracyOnEachCardsLatestDate() {
        val day8 = today.minusDays(8)
        val day12 = today.minusDays(12)
        val day35 = today.minusDays(35)

        val wHigh = createCard("w-high") // day8: 1/1 = 100%
        val wLow = createCard("w-low") // day12: 1/3 = 33%
        val mHigh = createCard("m-high") // day35: 1/1 = 100%
        val mLow = createCard("m-low") // day35: 0/1 = 0%

        val logs = listOf(
            CardStudyLog("lw1", wHigh.id, true, epochMillisFor(day8, 12)),
            CardStudyLog("lw2", wLow.id, false, epochMillisFor(day12, 10)),
            CardStudyLog("lw3", wLow.id, false, epochMillisFor(day12, 11)),
            CardStudyLog("lw4", wLow.id, true, epochMillisFor(day12, 12)),
            CardStudyLog("lm1", mHigh.id, true, epochMillisFor(day35, 12)),
            CardStudyLog("lm2", mLow.id, false, epochMillisFor(day35, 10)),
        )

        val result = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = listOf(
                wHigh to epochMillisFor(day8, 12),
                wLow to epochMillisFor(day12, 12),
                mHigh to epochMillisFor(day35, 12),
                mLow to epochMillisFor(day35, 10),
            ),
            today = today,
            zoneId = zoneId,
            studyLogsBeforeToday = logs,
        )

        assertEquals(listOf("w-low", "w-high"), result[PastDayDeckType.WEEK]?.cards?.map { it.id })
        assertEquals(listOf("m-low", "m-high"), result[PastDayDeckType.MONTH]?.cards?.map { it.id })
    }

    @Test
    fun isSameLocalDay_and_startOfTodayEpochMillis_respectDayBoundaries() {
        val startOfToday = PastDayDecksCalculator.startOfTodayEpochMillis(today = today, zoneId = zoneId)
        assertEquals(epochMillisFor(today, 4), startOfToday)
        assertTrue(PastDayDecksCalculator.isSameLocalDay(startOfToday, today = today, zoneId = zoneId))
        assertTrue(PastDayDecksCalculator.isSameLocalDay(epochMillisFor(today, 23), today = today, zoneId = zoneId))
        assertTrue(
            PastDayDecksCalculator.isSameLocalDay(
                today.plusDays(1).atTime(3, 59).atZone(zoneId).toInstant().toEpochMilli(),
                today = today,
                zoneId = zoneId,
            ),
        )
        assertFalse(PastDayDecksCalculator.isSameLocalDay(startOfToday - 1L, today = today, zoneId = zoneId))
        assertFalse(PastDayDecksCalculator.isSameLocalDay(0L, today = today, zoneId = zoneId))
    }

    @Test
    fun calculateFromLogs_treatsEarlyMorningBefore4AmAsPreviousLogicalDay() {
        val lateNightYesterday = today.atTime(3, 30).atZone(zoneId).toInstant().toEpochMilli()
        val earlyMorningToday = today.atTime(4, 0).atZone(zoneId).toInstant().toEpochMilli()
        val cLate = createCard("c-late")
        val cMorning = createCard("c-morning")

        val result = PastDayDecksCalculator.calculateFromLogs(
            cards = listOf(cLate, cMorning),
            studyLogsBeforeToday = listOf(
                com.aidomari.app.domain.model.CardStudyLog("l-late", cLate.id, true, lateNightYesterday),
                com.aidomari.app.domain.model.CardStudyLog("l-morning", cMorning.id, true, earlyMorningToday),
            ),
            today = today,
            zoneId = zoneId,
        )

        assertEquals(listOf("c-late"), result[PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
    }

    @Test
    fun calculateFromLogs_treatsCardAndDirectionPairsIndependently() {
        val yesterday = today.minusDays(1)
        val day8 = today.minusDays(8)
        val cardBoth = createCard("c-both")
        val cardSplitBucket = createCard("c-split")

        val logs = listOf(
            // c-both studied yesterday in BOTH directions: DESC is 0/2 (0%), TERM is 1/1 (100%)
            CardStudyLog(
                "l1",
                cardBoth.id,
                false,
                epochMillisFor(yesterday, 9),
                com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            ),
            CardStudyLog(
                "l2",
                cardBoth.id,
                false,
                epochMillisFor(yesterday, 10),
                com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            ),
            CardStudyLog(
                "l3",
                cardBoth.id,
                true,
                epochMillisFor(yesterday, 11),
                com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            ),
            // c-split studied in TERM 8 days ago (WEEK) and in DESC 1 day ago (YESTERDAY)
            CardStudyLog(
                "l4",
                cardSplitBucket.id,
                true,
                epochMillisFor(day8, 12),
                com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            ),
            CardStudyLog(
                "l5",
                cardSplitBucket.id,
                true,
                epochMillisFor(yesterday, 12),
                com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            ),
        )

        val result = PastDayDecksCalculator.calculateFromLogs(
            cards = listOf(cardBoth, cardSplitBucket),
            studyLogsBeforeToday = logs,
            today = today,
            zoneId = zoneId,
        )

        val yesterdayEntries = result[PastDayDeckType.YESTERDAY]?.entries.orEmpty()
        assertEquals(3, yesterdayEntries.size)
        // Lowest accuracy first: c-both DESC (0%) comes first, then 100% items by timestamp DESC
        assertEquals(
            cardBoth.id to com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            yesterdayEntries[0].card.id to yesterdayEntries[0].studyDirection,
        )
        assertEquals(
            cardSplitBucket.id to com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            yesterdayEntries[1].card.id to yesterdayEntries[1].studyDirection,
        )
        assertEquals(
            cardBoth.id to com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            yesterdayEntries[2].card.id to yesterdayEntries[2].studyDirection,
        )

        val weekEntries = result[PastDayDeckType.WEEK]?.entries.orEmpty()
        assertEquals(1, weekEntries.size)
        assertEquals(
            cardSplitBucket.id to com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            weekEntries[0].card.id to weekEntries[0].studyDirection,
        )
    }

    @Test
    fun calculate_and_calculateFromLogs_excludeSnoozedCards_andHideEmptyBuckets() {
        val future = System.currentTimeMillis() + 86_400_000L
        val expiredPast = System.currentTimeMillis() - 60_000L

        val yesterdaySnoozed = createCard("y-snoozed").copy(snoozedUntil = future, snoozeLevel = 1)
        val weekSnoozed = createCard("w-snoozed").copy(snoozedUntil = future, snoozeLevel = 1)
        val weekExpired = createCard("w-expired").copy(snoozedUntil = expiredPast, snoozeLevel = 1)
        val weekActive = createCard("w-active")
        val monthNewerSnoozed = createCard("m-snoozed-32").copy(snoozedUntil = future, snoozeLevel = 2)
        val monthOlderActive = createCard("m-active-40")

        val cards = listOf(
            yesterdaySnoozed,
            weekSnoozed,
            weekExpired,
            weekActive,
            monthNewerSnoozed,
            monthOlderActive,
        )

        val logs = listOf(
            CardStudyLog("l-y", yesterdaySnoozed.id, false, epochMillisFor(today.minusDays(1))),
            CardStudyLog("l-w1", weekSnoozed.id, false, epochMillisFor(today.minusDays(8))),
            CardStudyLog("l-w2", weekExpired.id, true, epochMillisFor(today.minusDays(9))),
            CardStudyLog("l-w3", weekActive.id, true, epochMillisFor(today.minusDays(10))),
            CardStudyLog("l-m1", monthNewerSnoozed.id, false, epochMillisFor(today.minusDays(32))),
            CardStudyLog("l-m2", monthOlderActive.id, true, epochMillisFor(today.minusDays(40))),
        )

        val fromLogs = PastDayDecksCalculator.calculateFromLogs(
            cards = cards,
            studyLogsBeforeToday = logs,
            today = today,
            zoneId = zoneId,
        )

        assertNull(fromLogs[PastDayDeckType.YESTERDAY])
        assertEquals(
            setOf("w-expired", "w-active"),
            fromLogs[PastDayDeckType.WEEK]?.cards?.map { it.id }?.toSet(),
        )
        assertEquals(40L, fromLogs[PastDayDeckType.MONTH]?.daysAgo)
        assertEquals(listOf("m-active-40"), fromLogs[PastDayDeckType.MONTH]?.cards?.map { it.id })

        val fromPairs = PastDayDecksCalculator.calculate(
            cardsWithLatestStudy = listOf(
                yesterdaySnoozed to epochMillisFor(today.minusDays(1)),
                weekSnoozed to epochMillisFor(today.minusDays(8)),
                weekActive to epochMillisFor(today.minusDays(10)),
            ),
            today = today,
            zoneId = zoneId,
        )
        assertNull(fromPairs[PastDayDeckType.YESTERDAY])
        assertEquals(listOf("w-active"), fromPairs[PastDayDeckType.WEEK]?.cards?.map { it.id })
    }
}
