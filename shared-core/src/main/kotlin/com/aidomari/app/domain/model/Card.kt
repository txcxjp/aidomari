package com.aidomari.app.domain.model

data class Card(
    val id: String,
    val deckId: String,
    val term: String,
    val description: String,
    val userQuestion: String = "",
    val userSupplement: String = "",
    val isBookmarked: Boolean = false,
    val orderIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val snoozedUntil: Long? = null,
    val snoozeLevel: Int = 0,
    val bookmarkedDirection: StudyDirection? = null,
) {
    val isSnoozed: Boolean
        get() = snoozedUntil != null && snoozedUntil > System.currentTimeMillis()

    fun effectiveBookmarkedDirection(fallbackDeckDirection: StudyDirection): StudyDirection =
        bookmarkedDirection ?: fallbackDeckDirection
}
