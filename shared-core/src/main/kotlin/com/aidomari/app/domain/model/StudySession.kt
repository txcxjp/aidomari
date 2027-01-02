package com.aidomari.app.domain.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class StudySession(
    val deckId: String,
    val partIndex: Int = 0,
    val currentCardIndex: Int = 0,
    val queueCardIds: List<String> = emptyList(),
    val retryCardIds: List<String> = emptyList(),
    val isCompleted: Boolean = false,
    val lastStudiedAt: Long = System.currentTimeMillis(),
    val completedPartIndices: Set<Int> = emptySet(),
    val studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    val isRetryRound: Boolean = false,
    val carriedOverCardIds: List<String> = emptyList(),
    val roundTotalCount: Int? = null,
    val roundCompletedCount: Int? = null,
) {
    fun queueCardIdsJson(): String = Json.encodeToString(queueCardIds)
    fun retryCardIdsJson(): String = Json.encodeToString(retryCardIds)
    fun completedPartIndicesJson(): String = Json.encodeToString(completedPartIndices.toList())
    fun carriedOverCardIdsJson(): String = Json.encodeToString(carriedOverCardIds)

    companion object {
        private const val DIRECTION_SEPARATOR = "|"

        fun parseCardIds(json: String): List<String> =
            try {
                Json.decodeFromString(json)
            } catch (_: Exception) {
                emptyList()
            }

        fun parsePartIndices(json: String): Set<Int> =
            try {
                Json.decodeFromString<List<Int>>(json).toSet()
            } catch (_: Exception) {
                emptySet()
            }

        fun encodeQueueEntry(cardId: String, studyDirection: StudyDirection): String =
            "$cardId$DIRECTION_SEPARATOR${studyDirection.name}"

        fun decodeQueueEntry(token: String): Pair<String, StudyDirection?> {
            val separatorIndex = token.lastIndexOf(DIRECTION_SEPARATOR)
            if (separatorIndex <= 0) return token to null
            val direction = StudyDirection.fromStorageOrNull(token.substring(separatorIndex + 1))
                ?: return token to null
            return token.substring(0, separatorIndex) to direction
        }

        fun extractCardId(token: String): String = decodeQueueEntry(token).first
    }
}
