package com.aidomari.app.core.importer

import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ExportSubject(
    val id: String = "",
    val name: String,
    val ttsLanguage: String = "auto",
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val isArchived: Boolean = false,
    val colorTheme: String? = null,
    val decks: List<ExportDeck> = emptyList(),
)

@Serializable
data class ExportDeck(
    val id: String = "",
    val name: String,
    val splitSize: Int = com.aidomari.app.domain.model.Deck.DEFAULT_SPLIT_SIZE,
    val autoContinue: Boolean = com.aidomari.app.domain.model.Deck.DEFAULT_AUTO_CONTINUE,
    val shuffleMode: Boolean = false,
    val studyDirection: String = StudyDirection.TERM_TO_DESCRIPTION.name,
    val reverseMode: Boolean = false,
    val autoSpeak: Boolean = false,
    val speechRate: Float = 1.0f,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val cards: List<ExportCard> = emptyList(),
)

@Serializable
data class ExportCard(
    val id: String = "",
    val term: String,
    val description: String,
    val userQuestion: String = "",
    val userSupplement: String = "",
    val isBookmarked: Boolean = false,
    val orderIndex: Int = 0,
    val createdAt: Long = 0L,
    val snoozedUntil: Long? = null,
    val snoozeLevel: Int = 0,
    val bookmarkedDirection: String? = null,
)

@Serializable
data class ExportStudySession(
    val deckId: String,
    val partIndex: Int = 0,
    val currentCardIndex: Int = 0,
    val queueCardIds: List<String> = emptyList(),
    val retryCardIds: List<String> = emptyList(),
    val isCompleted: Boolean = false,
    val lastStudiedAt: Long = 0L,
    val completedPartIndices: List<Int> = emptyList(),
    val studyDirection: String = StudyDirection.TERM_TO_DESCRIPTION.name,
    val isRetryRound: Boolean = false,
    val carriedOverCardIds: List<String> = emptyList(),
    val roundTotalCount: Int? = null,
    val roundCompletedCount: Int? = null,
)

@Serializable
data class ExportCardStudyLog(
    val id: String,
    val cardId: String,
    val isCorrect: Boolean,
    val studiedAt: Long,
    val studyDirection: String = StudyDirection.TERM_TO_DESCRIPTION.name,
)

@Serializable
data class ExportSugorokuProgress(
    val id: String = "default_progress",
    val currentStepIndex: Int = 0,
    val currentProgressInStep: Int = 0,
    val targetQuestionsPerStep: Int = 1,
    val totalQuestionsAnswered: Int = 0,
    val totalDistanceMeters: Float = 0.0f,
    val visitedNodeIds: List<String> = emptyList(),
    val updatedAt: Long = 0L,
    val lastCelebratedStepIndex: Int = 0,
)

@Serializable
data class ExportSourceArticle(
    val id: String,
    val url: String,
    val title: String,
    val domain: String,
    val extractedText: String,
    val status: String,
    val createdAt: Long,
    val generatedCardCount: Int = 0,
    val completedSectionIndices: List<Int> = emptyList(),
    val targetDeckId: String? = null,
    val extractionMode: String? = null,
)

@Serializable
data class ExportRoot(
    val version: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val subjects: List<ExportSubject>,
    val studySessions: List<ExportStudySession> = emptyList(),
    val cardStudyLogs: List<ExportCardStudyLog> = emptyList(),
    val sugorokuProgress: ExportSugorokuProgress? = null,
    val sourceArticles: List<ExportSourceArticle> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

class WordsDataExporter(
    private val repository: WordsRepository,
    private val sourceArticleRepository: SourceArticleRepository? = null,
    private val json: Json = Json {
        prettyPrint = true
        encodeDefaults = true
    },
) {

    suspend fun exportAll(): String {
        val snapshot = repository.exportSnapshot()
        val decksBySubject = snapshot.decks.groupBy { it.subjectId }
        val cardsByDeck = snapshot.cards.groupBy { it.deckId }

        val exportSubjects = snapshot.subjects.map { subject ->
            val decks = decksBySubject[subject.id].orEmpty()
            val exportDecks = decks.map { deck ->
                val cards = cardsByDeck[deck.id].orEmpty()
                val exportCards = cards.map { card ->
                    ExportCard(
                        id = card.id,
                        term = card.term,
                        description = card.description,
                        userQuestion = card.userQuestion,
                        userSupplement = card.userSupplement,
                        isBookmarked = card.isBookmarked,
                        orderIndex = card.orderIndex,
                        createdAt = card.createdAt,
                        snoozedUntil = card.snoozedUntil,
                        snoozeLevel = card.snoozeLevel,
                        bookmarkedDirection = if (card.isBookmarked) card.bookmarkedDirection?.name else null,
                    )
                }
                ExportDeck(
                    id = deck.id,
                    name = deck.name,
                    splitSize = deck.splitSize,
                    autoContinue = deck.autoContinue,
                    shuffleMode = deck.shuffleMode,
                    studyDirection = deck.studyDirection.name,
                    reverseMode = deck.studyDirection == StudyDirection.DESCRIPTION_TO_TERM,
                    autoSpeak = deck.autoSpeak,
                    speechRate = deck.speechRate,
                    sortOrder = deck.sortOrder,
                    createdAt = deck.createdAt,
                    cards = exportCards,
                )
            }
            ExportSubject(
                id = subject.id,
                name = subject.name,
                ttsLanguage = subject.ttsLanguage,
                sortOrder = subject.sortOrder,
                createdAt = subject.createdAt,
                isArchived = subject.isArchived,
                colorTheme = subject.colorTheme,
                decks = exportDecks,
            )
        }

        val exportSessions = snapshot.studySessions.map { session ->
            ExportStudySession(
                deckId = session.deckId,
                partIndex = session.partIndex,
                currentCardIndex = session.currentCardIndex,
                queueCardIds = session.queueCardIds,
                retryCardIds = session.retryCardIds,
                isCompleted = session.isCompleted,
                lastStudiedAt = session.lastStudiedAt,
                completedPartIndices = session.completedPartIndices.sorted(),
                studyDirection = session.studyDirection.name,
                isRetryRound = session.isRetryRound,
                carriedOverCardIds = session.carriedOverCardIds,
                roundTotalCount = session.roundTotalCount,
                roundCompletedCount = session.roundCompletedCount,
            )
        }

        val exportLogs = snapshot.cardStudyLogs.map { log ->
            ExportCardStudyLog(
                id = log.id,
                cardId = log.cardId,
                isCorrect = log.isCorrect,
                studiedAt = log.studiedAt,
                studyDirection = log.studyDirection.name,
            )
        }

        val exportSugoroku = snapshot.sugorokuProgress?.let { progress ->
            ExportSugorokuProgress(
                id = progress.id,
                currentStepIndex = progress.currentStepIndex,
                currentProgressInStep = progress.currentProgressInStep,
                targetQuestionsPerStep = progress.targetQuestionsPerStep,
                totalQuestionsAnswered = progress.totalQuestionsAnswered,
                totalDistanceMeters = progress.totalDistanceMeters,
                visitedNodeIds = progress.visitedNodeIds.sorted(),
                updatedAt = progress.updatedAt,
                lastCelebratedStepIndex = progress.lastCelebratedStepIndex,
            )
        }

        val exportArticles = sourceArticleRepository?.getAllArticlesSync().orEmpty().map { article ->
            ExportSourceArticle(
                id = article.id,
                url = article.url,
                title = article.title,
                domain = article.domain,
                extractedText = article.extractedText,
                status = article.status.name,
                createdAt = article.createdAt,
                generatedCardCount = article.generatedCardCount,
                completedSectionIndices = article.completedSectionIndices.sorted(),
                targetDeckId = article.targetDeckId,
                extractionMode = article.extractionMode?.name,
            )
        }

        val root = ExportRoot(
            version = ExportRoot.CURRENT_SCHEMA_VERSION,
            subjects = exportSubjects,
            studySessions = exportSessions,
            cardStudyLogs = exportLogs,
            sugorokuProgress = exportSugoroku,
            sourceArticles = exportArticles,
        )
        return json.encodeToString(root)
    }
}
