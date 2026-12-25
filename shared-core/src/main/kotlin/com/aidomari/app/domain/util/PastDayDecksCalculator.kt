package com.aidomari.app.domain.util

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object PastDayDecksCalculator {

    private data class CardPastDayCandidate(
        val card: Card,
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

        a.card.id.compareTo(b.card.id)
    }

    fun startOfTodayEpochMillis(
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long = today.atStartOfDay(zoneId).toInstant().toEpochMilli()

    fun isSameLocalDay(
        timestampMillis: Long,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (timestampMillis <= 0L) return false
        return Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate() == today
    }

    fun calculate(
        cardsWithLatestStudy: List<Pair<Card, Long>>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        studyLogsBeforeToday: List<CardStudyLog> = emptyList(),
    ): Map<PastDayDeckType, PastDayGroup> {
        if (cardsWithLatestStudy.isEmpty()) return emptyMap()

        val logsByCardAndDate = studyLogsBeforeToday
            .groupBy { it.cardId }
            .mapValues { (_, logs) ->
                logs.groupBy { log ->
                    Instant.ofEpochMilli(log.studiedAt).atZone(zoneId).toLocalDate()
                }
            }

        // カードごとの最新学習日時（当日0時より前）を端末タイムゾーンの日付に変換し、その日の正答率を集計する
        val candidatesByDate: Map<LocalDate, List<CardPastDayCandidate>> = cardsWithLatestStudy
            .map { (card, maxStudiedAt) ->
                val latestDate = Instant.ofEpochMilli(maxStudiedAt).atZone(zoneId).toLocalDate()
                val logsOnDay = logsByCardAndDate[card.id]?.get(latestDate).orEmpty()
                CardPastDayCandidate(
                    card = card,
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
            result[PastDayDeckType.MONTH] = PastDayGroup(
                type = PastDayDeckType.MONTH,
                targetDate = monthEntry.key,
                daysAgo = days,
                cards = monthEntry.value.sortedWith(candidateComparator).map { it.card },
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
        result[type] = PastDayGroup(
            type = type,
            targetDate = newestDate,
            daysAgo = ChronoUnit.DAYS.between(newestDate, today),
            cards = candidates.sortedWith(candidateComparator).map { it.card },
        )
    }
}
