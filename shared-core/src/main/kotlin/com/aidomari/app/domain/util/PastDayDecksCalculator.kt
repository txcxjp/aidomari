package com.aidomari.app.domain.util

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.PastDayCardEntry
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object PastDayDecksCalculator {

    private data class StudyHistoryKey(
        val cardId: String,
        val studyDirection: StudyDirection,
    )

    private data class CardPastDayCandidate(
        val entry: PastDayCardEntry,
        val maxStudiedAt: Long,
        val latestDate: LocalDate,
        val correctOnDay: Int,
        val totalOnDay: Int,
    )

    private val candidateComparator = Comparator<CardPastDayCandidate> { a, b ->
        // ログ未指定の互換呼び出しでは全カード同率 (1/1) として時刻降順にフォールバックする
        val aTotal = if (a.totalOnDay > 0) a.totalOnDay else 1
        val aCorrect = if (a.totalOnDay > 0) a.correctOnDay else 1
        val bTotal = if (b.totalOnDay > 0) b.totalOnDay else 1
        val bCorrect = if (b.totalOnDay > 0) b.correctOnDay else 1

        val accuracyCmp = (aCorrect.toLong() * bTotal).compareTo(bCorrect.toLong() * aTotal)
        if (accuracyCmp != 0) return@Comparator accuracyCmp

        val attemptsCmp = b.totalOnDay.compareTo(a.totalOnDay)
        if (attemptsCmp != 0) return@Comparator attemptsCmp

        val timeCmp = b.maxStudiedAt.compareTo(a.maxStudiedAt)
        if (timeCmp != 0) return@Comparator timeCmp

        val idCmp = a.entry.card.id.compareTo(b.entry.card.id)
        if (idCmp != 0) return@Comparator idCmp

        a.entry.studyDirection.ordinal.compareTo(b.entry.studyDirection.ordinal)
    }

    fun startOfTodayEpochMillis(
        today: LocalDate = LogicalDayBoundary.logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long = LogicalDayBoundary.startOfLogicalDayEpochMillis(today, zoneId)

    fun isSameLocalDay(
        timestampMillis: Long,
        today: LocalDate = LogicalDayBoundary.logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (timestampMillis <= 0L) return false
        return LogicalDayBoundary.logicalDateOf(timestampMillis, zoneId) == today
    }

    fun calculateFromLogs(
        cards: List<Card>,
        studyLogsBeforeToday: List<CardStudyLog>,
        today: LocalDate = LogicalDayBoundary.logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<PastDayDeckType, PastDayGroup> {
        if (cards.isEmpty() || studyLogsBeforeToday.isEmpty()) return emptyMap()
        val cardsById = cards.filterNot { it.isSnoozed }.associateBy { it.id }
        val entriesWithLatestStudy = studyLogsBeforeToday
            .mapNotNull { log ->
                val card = cardsById[log.cardId] ?: return@mapNotNull null
                StudyHistoryKey(card.id, log.studyDirection) to (card to log.studiedAt)
            }
            .groupBy({ it.first }, { it.second })
            .map { (key, pairs) ->
                val card = pairs.first().first
                val maxStudiedAt = pairs.maxOf { it.second }
                PastDayCardEntry(card = card, studyDirection = key.studyDirection) to maxStudiedAt
            }
        return calculateByDirection(
            entriesWithLatestStudy = entriesWithLatestStudy,
            today = today,
            zoneId = zoneId,
            studyLogsBeforeToday = studyLogsBeforeToday,
        )
    }

    fun calculate(
        cardsWithLatestStudy: List<Pair<Card, Long>>,
        today: LocalDate = LogicalDayBoundary.logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        studyLogsBeforeToday: List<CardStudyLog> = emptyList(),
    ): Map<PastDayDeckType, PastDayGroup> {
        if (cardsWithLatestStudy.isEmpty()) return emptyMap()
        val entries = cardsWithLatestStudy.map { (card, studiedAt) ->
            PastDayCardEntry(card = card, studyDirection = StudyDirection.TERM_TO_DESCRIPTION) to studiedAt
        }
        return calculateByDirection(
            entriesWithLatestStudy = entries,
            today = today,
            zoneId = zoneId,
            studyLogsBeforeToday = studyLogsBeforeToday,
        )
    }

    fun calculateByDirection(
        entriesWithLatestStudy: List<Pair<PastDayCardEntry, Long>>,
        today: LocalDate = LogicalDayBoundary.logicalToday(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        studyLogsBeforeToday: List<CardStudyLog> = emptyList(),
    ): Map<PastDayDeckType, PastDayGroup> {
        if (entriesWithLatestStudy.isEmpty()) return emptyMap()

        val logsByKeyAndDate = studyLogsBeforeToday
            .groupBy { StudyHistoryKey(it.cardId, it.studyDirection) }
            .mapValues { (_, logs) ->
                logs.groupBy { log ->
                    LogicalDayBoundary.logicalDateOf(log.studiedAt, zoneId)
                }
            }

        // (カード, 出題向き) ごとの最新学習日時（当日の午前4時区切りより前）を論理日付に変換し、その日の正答率を集計する
        val candidatesByDate: Map<LocalDate, List<CardPastDayCandidate>> = entriesWithLatestStudy
            .filterNot { (entry, _) -> entry.card.isSnoozed }
            .map { (entry, maxStudiedAt) ->
                val latestDate = LogicalDayBoundary.logicalDateOf(maxStudiedAt, zoneId)
                val logsOnDay = logsByKeyAndDate[StudyHistoryKey(entry.card.id, entry.studyDirection)]
                    ?.get(latestDate)
                    .orEmpty()
                CardPastDayCandidate(
                    entry = entry,
                    maxStudiedAt = maxStudiedAt,
                    latestDate = latestDate,
                    correctOnDay = logsOnDay.count { it.isCorrect },
                    totalOnDay = logsOnDay.size,
                )
            }
            .groupBy { it.latestDate }

        val result = mutableMapOf<PastDayDeckType, PastDayGroup>()

        // 1. 昨日のカード: 1日前
        addRangeGroup(
            result = result,
            type = PastDayDeckType.YESTERDAY,
            minDaysAgo = 1L,
            maxDaysAgo = 1L,
            candidatesByDate = candidatesByDate,
            today = today,
        )

        // 2. 7日前のカード: 7〜13日前全体
        addRangeGroup(
            result = result,
            type = PastDayDeckType.WEEK,
            minDaysAgo = 7L,
            maxDaysAgo = 13L,
            candidatesByDate = candidatesByDate,
            today = today,
        )

        // 3. 14日前のカード: 14〜20日前全体
        addRangeGroup(
            result = result,
            type = PastDayDeckType.TWO_WEEKS,
            minDaysAgo = 14L,
            maxDaysAgo = 20L,
            candidatesByDate = candidatesByDate,
            today = today,
        )

        // 4. 21日前のカード: 21〜27日前全体
        addRangeGroup(
            result = result,
            type = PastDayDeckType.THREE_WEEKS,
            minDaysAgo = 21L,
            maxDaysAgo = 27L,
            candidatesByDate = candidatesByDate,
            today = today,
        )

        // 5. 先月のカード: 30日前以降で最も新しい代表1日
        val monthThreshold = today.minusDays(30)
        val monthEntry = candidatesByDate
            .filter { (date, candidates) -> date <= monthThreshold && candidates.isNotEmpty() }
            .maxByOrNull { it.key }

        if (monthEntry != null) {
            val days = ChronoUnit.DAYS.between(monthEntry.key, today)
            val sortedEntries = monthEntry.value.sortedWith(candidateComparator).map { it.entry }
            result[PastDayDeckType.MONTH] = PastDayGroup(
                type = PastDayDeckType.MONTH,
                targetDate = monthEntry.key,
                daysAgo = days,
                cards = sortedEntries.map { it.card },
                entries = sortedEntries,
            )
        }

        return result
    }

    private fun addRangeGroup(
        result: MutableMap<PastDayDeckType, PastDayGroup>,
        type: PastDayDeckType,
        minDaysAgo: Long,
        maxDaysAgo: Long,
        candidatesByDate: Map<LocalDate, List<CardPastDayCandidate>>,
        today: LocalDate,
    ) {
        val candidates = (minDaysAgo..maxDaysAgo).flatMap { days ->
            candidatesByDate[today.minusDays(days)].orEmpty()
        }
        if (candidates.isEmpty()) return

        val newestDate = candidates.maxOf { it.latestDate }
        val sortedEntries = candidates.sortedWith(candidateComparator).map { it.entry }
        result[type] = PastDayGroup(
            type = type,
            targetDate = newestDate,
            daysAgo = ChronoUnit.DAYS.between(newestDate, today),
            cards = sortedEntries.map { it.card },
            entries = sortedEntries,
        )
    }
}
