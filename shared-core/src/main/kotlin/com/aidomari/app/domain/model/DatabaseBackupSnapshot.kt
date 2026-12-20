package com.aidomari.app.domain.model

import com.aidomari.app.domain.model.article.SourceArticle

/**
 * Full database snapshot used for schema v2 JSON backup export and complete restore.
 */
data class DatabaseBackupSnapshot(
    val subjects: List<Subject>,
    val decks: List<Deck>,
    val cards: List<Card>,
    val studySessions: List<StudySession> = emptyList(),
    val cardStudyLogs: List<CardStudyLog> = emptyList(),
    val sugorokuProgress: SugorokuProgress? = null,
    val sourceArticles: List<SourceArticle> = emptyList(),
)
