package com.aidomari.app.ui.study

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection

data class StudyUiState(
    val isLoading: Boolean = true,
    val deck: Deck? = null,
    val subject: com.aidomari.app.domain.model.Subject? = null,
    val partIndex: Int = 0,
    val currentCard: Card? = null,
    val nextCard: Card? = null,
    val currentStudyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    val nextStudyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    val isFlipped: Boolean = false,
    val queueSize: Int = 0,
    val totalInPart: Int = 0,
    val completedCount: Int = 0,
    val roundTotalCount: Int = totalInPart,
    val roundCompletedCount: Int = completedCount,
    val retryCount: Int = 0,
    val isPartCompleted: Boolean = false,
    val hasNextPart: Boolean = false,
    val nextPartIndex: Int = partIndex + 1,
    val carriedOverCount: Int = 0,
    val subjectCards: List<Card> = emptyList(),
    val isRandomMode: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<Card> = emptyList(),
    val cardSequenceIndex: Int = 0,
    val isDeckNotFound: Boolean = false,
)
