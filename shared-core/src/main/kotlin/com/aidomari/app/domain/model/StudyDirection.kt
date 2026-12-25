package com.aidomari.app.domain.model

enum class StudyDirection(val label: String) {
    TERM_TO_DESCRIPTION(label = "ことば → 説明"),
    DESCRIPTION_TO_TERM(label = "説明 → ことば"),
    ;

    fun toggled(): StudyDirection = when (this) {
        TERM_TO_DESCRIPTION -> DESCRIPTION_TO_TERM
        DESCRIPTION_TO_TERM -> TERM_TO_DESCRIPTION
    }

    companion object {
        fun fromStorageOrNull(raw: String?): StudyDirection? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return entries.find { it.name.equals(trimmed, ignoreCase = true) }
        }

        fun fromStorage(raw: String?): StudyDirection =
            fromStorageOrNull(raw) ?: TERM_TO_DESCRIPTION

        fun canonicalSessionDirection(
            deckId: String,
            studyDirection: StudyDirection,
        ): StudyDirection =
            if (Deck.isVirtualDeck(deckId)) {
                TERM_TO_DESCRIPTION
            } else {
                studyDirection
            }
    }
}
