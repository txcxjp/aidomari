package com.aidomari.app.ui.deck

import androidx.compose.runtime.Immutable
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession

@Immutable
data class DeckPartWithSession(
    val part: DeckPart,
    val session: StudySession?,
    val activeCount: Int = part.count,
) {
    val isCompleted: Boolean
        get() = session?.isCompleted == true

    val isInProgress: Boolean
        get() = session != null && !session.isCompleted
}

@Immutable
data class DeckWithPartsUiModel(
    val deck: Deck,
    val parts: List<DeckPartWithSession>,
    val totalCardCount: Int,
    val learnedCardCount: Int = parts.filter { it.isCompleted }.sumOf { it.part.count },
    val studiedCardCount: Int = 0,
    val activeCardCount: Int = totalCardCount,
    val activeStudiedCardCount: Int = studiedCardCount,
    val activeLearnedCardCount: Int = learnedCardCount,
) {
    val completedPartsCount: Int
        get() = parts.count { it.isCompleted }

    val totalPartsCount: Int
        get() = parts.size

    val snoozedCardCount: Int
        get() = (totalCardCount - activeCardCount).coerceAtLeast(0)

    val isAllCompleted: Boolean
        get() = parts.isNotEmpty() && completedPartsCount == totalPartsCount

    val masteryRate: Float
        get() = when {
            activeCardCount > 0 -> (activeLearnedCardCount.toFloat() / activeCardCount).coerceIn(0f, 1f)
            totalCardCount > 0 && isAllCompleted -> 1f
            else -> 0f
        }
}

@Immutable
data class BookmarkDeckUiModel(
    val deck: Deck,
    val parts: List<DeckPartWithSession>,
    val totalCount: Int,
    val learnedCardCount: Int = parts.filter { it.isCompleted }.sumOf { it.part.count },
    val activeCount: Int = totalCount,
    val activeLearnedCardCount: Int = learnedCardCount,
) {
    val completedPartsCount: Int
        get() = parts.count { it.isCompleted }

    val totalPartsCount: Int
        get() = parts.size

    val snoozedCount: Int
        get() = (totalCount - activeCount).coerceAtLeast(0)

    val isAllCompleted: Boolean
        get() = parts.isNotEmpty() && completedPartsCount == totalPartsCount

    val masteryRate: Float
        get() = when {
            activeCount > 0 -> (activeLearnedCardCount.toFloat() / activeCount).coerceIn(0f, 1f)
            totalCount > 0 && isAllCompleted -> 1f
            else -> 0f
        }
}

@Immutable
data class PastDayDeckUiModel(
    val type: PastDayDeckType,
    val deck: Deck,
    val parts: List<DeckPartWithSession>,
    val totalCount: Int,
    val learnedCardCount: Int = parts.filter { it.isCompleted }.sumOf { it.part.count },
    val targetDateDescription: String? = null,
) {
    val completedPartsCount: Int
        get() = parts.count { it.isCompleted }

    val totalPartsCount: Int
        get() = parts.size

    val isAllCompleted: Boolean
        get() = parts.isNotEmpty() && completedPartsCount == totalPartsCount

    val masteryRate: Float
        get() = if (totalCount > 0) {
            (learnedCardCount.toFloat() / totalCount).coerceIn(0f, 1f)
        } else {
            0f
        }

    val startPartIndex: Int
        get() = parts.firstOrNull { it.isInProgress }?.part?.partIndex
            ?: parts.firstOrNull { !it.isCompleted && it.activeCount > 0 }?.part?.partIndex
            ?: parts.firstOrNull { !it.isCompleted }?.part?.partIndex
            ?: parts.firstOrNull { it.activeCount > 0 }?.part?.partIndex
            ?: parts.firstOrNull()?.part?.partIndex
            ?: 0

    val hasResumableSession: Boolean
        get() = parts.any { it.isInProgress } || (parts.any { it.isCompleted } && !isAllCompleted)

    val resumeProgress: Pair<Int, Int>?
        get() {
            if (!hasResumableSession) return null
            val activeTotal = parts.sumOf { it.activeCount }.takeIf { it > 0 } ?: totalCount
            if (activeTotal <= 0) return null
            val completed = parts.sumOf { partModel ->
                when {
                    partModel.isCompleted -> partModel.activeCount
                    partModel.isInProgress -> partModel.session!!.currentCardIndex.coerceIn(0, partModel.activeCount)
                    else -> 0
                }
            }.coerceIn(0, activeTotal)
            return completed to activeTotal
        }
}

/**
 * Builds [DeckPartWithSession] items for a deck's parts, attributing in-progress sessions,
 * completed part indices, active non-snoozed card counts, and valid carried-over cards.
 */
internal fun buildDeckPartModels(
    deckId: String,
    parts: List<DeckPart>,
    cards: List<Card>,
    session: StudySession?,
    cardTokens: List<String> = cards.map { it.id },
): List<DeckPartWithSession> {
    val completedParts = session?.completedPartIndices ?: emptySet()
    val cardsById = cards.associateBy { it.id }
    return parts.map { part ->
        val isActiveSessionForPart = session?.partIndex == part.partIndex && !session.isCompleted
        val hasCompletedRecord = completedParts.contains(part.partIndex) ||
            (session?.partIndex == part.partIndex && session.isCompleted)
        val isPartCompleted = !isActiveSessionForPart && hasCompletedRecord
        val matchingSession = if (session?.partIndex == part.partIndex) {
            session.copy(isCompleted = isPartCompleted)
        } else if (isPartCompleted) {
            StudySession(
                deckId = deckId,
                partIndex = part.partIndex,
                isCompleted = true,
                completedPartIndices = completedParts,
                studyDirection = session?.studyDirection ?: StudyDirection.TERM_TO_DESCRIPTION,
            )
        } else {
            null
        }
        val partCards = if (part.startIndex < cards.size) {
            cards.subList(part.startIndex, part.endIndex.coerceAtMost(cards.size))
        } else {
            emptyList()
        }
        val partCardIds = partCards.map { it.id }.toSet()
        val partTokens = if (part.startIndex < cardTokens.size) {
            cardTokens.subList(part.startIndex, part.endIndex.coerceAtMost(cardTokens.size)).toSet()
        } else {
            emptySet()
        }
        val carriedActiveCount = if (isActiveSessionForPart) {
            session!!.carriedOverCardIds.distinct().count { token ->
                val cardId = StudySession.extractCardId(token)
                val isExplicitDirection = StudySession.decodeQueueEntry(token).second != null
                val alreadyInPart = if (isExplicitDirection && cardTokens.size == cards.size) {
                    token in partTokens
                } else {
                    cardId in partCardIds
                }
                !alreadyInPart && cardsById[cardId]?.isSnoozed == false
            }
        } else {
            0
        }
        val activeCount = partCards.count { !it.isSnoozed } + carriedActiveCount
        DeckPartWithSession(
            part = part,
            session = matchingSession,
            activeCount = activeCount,
        )
    }
}
