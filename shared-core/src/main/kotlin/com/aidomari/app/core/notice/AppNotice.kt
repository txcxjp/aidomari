package com.aidomari.app.core.notice

import kotlinx.serialization.Serializable

@Serializable
enum class NoticeCategory {
    CARD_GENERATION,
    SUGOROKU,
    STUDY_GUIDE,
    SYSTEM,
}

@Serializable
enum class NoticeSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

@Serializable
sealed interface NoticeAction {
    @Serializable
    data object OpenBrowsingDigest : NoticeAction

    @Serializable
    data object OpenSugorokuMap : NoticeAction

    @Serializable
    data class OpenSubjectDecks(
        val subjectId: String,
        val subjectName: String,
    ) : NoticeAction

    @Serializable
    data class OpenStudyDeck(
        val deckId: String,
        val partIndex: Int = 0,
    ) : NoticeAction
}

@Serializable
data class AppNotice(
    val id: String,
    val category: NoticeCategory,
    val severity: NoticeSeverity,
    val title: String,
    val summary: String,
    val detailText: String? = null,
    val createdAt: Long,
    val isRead: Boolean = false,
    val action: NoticeAction? = null,
    val dedupeKey: String? = null,
)
