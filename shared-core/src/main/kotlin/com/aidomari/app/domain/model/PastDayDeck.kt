package com.aidomari.app.domain.model

import java.time.LocalDate

enum class PastDayDeckType(
    val idPrefix: String,
    val title: String,
) {
    YESTERDAY(
        idPrefix = "past_yesterday_",
        title = "昨日のカード",
    ),
    WEEK(
        idPrefix = "past_week_",
        title = "7日前のカード",
    ),
    TWO_WEEKS(
        idPrefix = "past_two_weeks_",
        title = "14日前のカード",
    ),
    THREE_WEEKS(
        idPrefix = "past_three_weeks_",
        title = "21日前のカード",
    ),
    MONTH(
        idPrefix = "past_month_",
        title = "先月のカード",
    ),
    ;

    companion object {
        fun fromDeckId(deckId: String): Pair<PastDayDeckType, String>? =
            entries.firstOrNull { deckId.startsWith(it.idPrefix) }?.let {
                it to deckId.removePrefix(it.idPrefix)
            }
    }
}

data class PastDayCardEntry(
    val card: Card,
    val studyDirection: StudyDirection,
)

data class PastDayGroup(
    val type: PastDayDeckType,
    val targetDate: LocalDate,
    val daysAgo: Long,
    val cards: List<Card>,
    val entries: List<PastDayCardEntry> = cards.map {
        PastDayCardEntry(card = it, studyDirection = StudyDirection.TERM_TO_DESCRIPTION)
    },
)
