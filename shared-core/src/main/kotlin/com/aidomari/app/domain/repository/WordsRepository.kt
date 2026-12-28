package com.aidomari.app.domain.repository

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DatabaseBackupSnapshot
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayCardEntry
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.SugorokuProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import java.util.UUID

interface WordsRepository {

    // Subject
    fun getAllSubjects(): Flow<List<Subject>>
    suspend fun getSubjectById(id: String): Subject?
    suspend fun saveSubject(subject: Subject)
    suspend fun deleteSubject(id: String)

    // Deck
    fun getDecksBySubject(subjectId: String): Flow<List<Deck>>
    suspend fun getDeckById(deckId: String): Deck?
    fun getDeckFlow(deckId: String): Flow<Deck?> = flowOf(null)
    suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck {
        val id = "bookmark_$subjectId"
        val existing = getDeckById(id)
        if (existing != null) {
            if (existing.name == "ブックマーク") return existing
            val renamed = existing.copy(name = "ブックマーク")
            saveDeck(renamed)
            return renamed
        }
        val newDeck = Deck(
            id = id,
            subjectId = subjectId,
            name = "ブックマーク",
            splitSize = Deck.DEFAULT_SPLIT_SIZE,
            autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
            shuffleMode = false,
        )
        saveDeck(newDeck)
        return newDeck
    }
    suspend fun getOrCreateRandomDeck(subjectId: String): Deck {
        val id = "random_$subjectId"
        val existing = getDeckById(id)
        if (existing != null) return existing
        val newDeck = Deck(
            id = id,
            subjectId = subjectId,
            name = "ランダム出題",
            splitSize = 10,
            autoContinue = false,
            shuffleMode = true,
        )
        saveDeck(newDeck)
        return newDeck
    }
    suspend fun getOrCreatePastDayDeck(subjectId: String, type: PastDayDeckType): Deck {
        val id = "${type.idPrefix}$subjectId"
        val existing = getDeckById(id)
        if (existing != null) {
            if (existing.name == type.title) return existing
            val renamed = existing.copy(name = type.title)
            saveDeck(renamed)
            return renamed
        }
        val newDeck = Deck(
            id = id,
            subjectId = subjectId,
            name = type.title,
            splitSize = Deck.DEFAULT_SPLIT_SIZE,
            autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
            shuffleMode = false,
        )
        saveDeck(newDeck)
        return newDeck
    }
    suspend fun saveDeck(deck: Deck)
    suspend fun deleteDeck(deckId: String)

    // Card
    fun getCardsByDeck(deckId: String): Flow<List<Card>>
    suspend fun getCardsByDeckSync(deckId: String): List<Card>
    suspend fun getCardById(cardId: String): Card?
    suspend fun saveCard(card: Card)
    suspend fun saveCards(cards: List<Card>)
    suspend fun deleteCard(cardId: String)
    suspend fun setBookmark(
        cardId: String,
        isBookmarked: Boolean,
        bookmarkedDirection: StudyDirection? = null,
    )
    suspend fun snoozeCard(cardId: String): Card? = null
    suspend fun unsnoozeCard(cardId: String): Card? = null
    fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>>
    suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card>
    suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card?
    suspend fun getAllCardsInSubject(subjectId: String): List<Card>
    fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> = flow {
        emit(getAllCardsInSubject(subjectId))
    }
    fun getLearnedCardsBySubject(subjectId: String): Flow<List<Card>> = emptyFlow()
    suspend fun getLearnedCardsBySubjectSync(subjectId: String): List<Card> = emptyList()
    fun getLearnedCardsByDeck(deckId: String): Flow<List<Card>> = emptyFlow()
    suspend fun getLearnedCardsByDeckSync(deckId: String): List<Card> = emptyList()
    fun getPastDayCardsBySubject(subjectId: String): Flow<Map<PastDayDeckType, PastDayGroup>> = emptyFlow()
    suspend fun getCardsForPastDayDeckSync(subjectId: String, type: PastDayDeckType): List<Card> = emptyList()
    suspend fun getPastDayEntriesSync(subjectId: String, type: PastDayDeckType): List<PastDayCardEntry> =
        getCardsForPastDayDeckSync(subjectId, type).map {
            PastDayCardEntry(card = it, studyDirection = StudyDirection.TERM_TO_DESCRIPTION)
        }
    fun getPastDayDecksFlow(subjectId: String): Flow<List<Deck>> = flowOf(emptyList())
    suspend fun getRandomCard(bookmarkOnly: Boolean = false): Card? = null
    suspend fun getRandomCardOverDaysAgo(cutoffTimestamp: Long): Card? = null
    suspend fun getOldestStudiedCard(): Card? = null

    // Session (続きから再開)
    suspend fun getSession(
        deckId: String,
        studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    ): StudySession?
    fun getSessionFlow(
        deckId: String,
        studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    ): Flow<StudySession?>
    fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> = flowOf(emptyList())
    suspend fun saveSession(session: StudySession)
    suspend fun deleteSession(deckId: String, studyDirection: StudyDirection? = null)

    // StudyLog (出題履歴・実績)
    suspend fun recordStudyLog(
        cardId: String,
        isCorrect: Boolean,
        studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    ): CardStudyLog = CardStudyLog(
        id = UUID.randomUUID().toString(),
        cardId = cardId,
        isCorrect = isCorrect,
        studyDirection = studyDirection,
    )
    suspend fun getRecentLogsForCard(cardId: String, limit: Int = 10): List<CardStudyLog> = emptyList()
    suspend fun getLatestLogForCard(cardId: String, studyDirection: StudyDirection): CardStudyLog? =
        getRecentLogsForCard(cardId, limit = 50).firstOrNull { it.studyDirection == studyDirection }
    fun getLogsForCardFlow(cardId: String): Flow<List<CardStudyLog>> = emptyFlow()
    fun getLatestLogsForDeck(deckId: String): Flow<List<CardStudyLog>> = emptyFlow()
    suspend fun getLatestLogsForDeckSync(deckId: String): List<CardStudyLog> = emptyList()
    fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> = emptyFlow()
    suspend fun getAllStudyLogsSync(): List<CardStudyLog> = emptyList()

    // Sugoroku (北海道すごろくマップ)
    fun getSugorokuProgress(): Flow<SugorokuProgress> = flowOf(SugorokuProgress())
    suspend fun getSugorokuProgressSync(): SugorokuProgress = SugorokuProgress()
    suspend fun saveSugorokuProgress(progress: SugorokuProgress) {}
    suspend fun recordSugorokuProgress(questionsDelta: Int = 1): SugorokuProgress = SugorokuProgress()
    suspend fun recordStudyWalkingProgress(durationSeconds: Float, speedMultiplier: Float = 1.0f): SugorokuProgress = SugorokuProgress()
    suspend fun recordSugorokuDistance(distanceMetersDelta: Float): SugorokuProgress = SugorokuProgress()
    suspend fun advanceToNextAnchor(): SugorokuProgress = SugorokuProgress()
    suspend fun resetSugorokuProgress(): SugorokuProgress = SugorokuProgress()
    suspend fun markSugorokuAnchorCelebrated(stepIndex: Int) {
        val current = getSugorokuProgressSync()
        if (stepIndex > current.lastCelebratedStepIndex) {
            saveSugorokuProgress(
                current.copy(
                    lastCelebratedStepIndex = stepIndex,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    /**
     * Whether [restoreSnapshot] atomically replaces `sourceArticles` inside the same database
     * transaction. When `false` (for example in split in-memory test fakes), importers fall back
     * to [SourceArticleRepository.replaceAllArticles].
     */
    val restoresSourceArticlesAtomically: Boolean
        get() = false

    // Full DB Backup / Restore (v2)
    suspend fun exportSnapshot(): DatabaseBackupSnapshot {
        val subjects = getAllSubjects().first()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val sessions = mutableListOf<StudySession>()
        for (subject in subjects) {
            val subjectDecks = getDecksBySubject(subject.id).first()
            decks.addAll(subjectDecks)
            for (deck in subjectDecks) {
                cards.addAll(getCardsByDeckSync(deck.id))
                val sessionDirs = StudyDirection.entries
                    .map { StudyDirection.canonicalSessionDirection(deck.id, it) }
                    .distinct()
                for (dir in sessionDirs) {
                    getSession(deck.id, dir)?.let { sessions.add(it) }
                }
            }
        }
        val logs = getAllStudyLogsSync()
        val progress = getSugorokuProgressSync()
        return DatabaseBackupSnapshot(
            subjects = subjects,
            decks = decks,
            cards = cards,
            studySessions = sessions,
            cardStudyLogs = logs,
            sugorokuProgress = progress,
        )
    }

    suspend fun restoreSnapshot(snapshot: DatabaseBackupSnapshot) {
        val existingSubjects = getAllSubjects().first()
        for (subject in existingSubjects) {
            deleteSubject(subject.id)
        }
        snapshot.subjects.forEach { saveSubject(it) }
        snapshot.decks.forEach { saveDeck(it) }
        if (snapshot.cards.isNotEmpty()) {
            saveCards(snapshot.cards)
        }
        snapshot.studySessions.forEach { saveSession(it) }
        snapshot.sugorokuProgress?.let { saveSugorokuProgress(it) }
    }
}
