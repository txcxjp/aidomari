package com.aidomari.app.core.database

import android.content.Context
import com.aidomari.app.core.database.entity.CardEntity
import com.aidomari.app.core.database.entity.CardStudyLogEntity
import com.aidomari.app.core.database.entity.DeckEntity
import com.aidomari.app.core.database.entity.SourceArticleEntity
import com.aidomari.app.core.database.entity.StudySessionEntity
import com.aidomari.app.core.database.entity.SubjectEntity
import com.aidomari.app.core.database.entity.SugorokuProgressEntity
import com.aidomari.app.domain.model.Act1TravelRoute
import com.aidomari.app.domain.model.Act1TravelRouteProgressCalculator
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DatabaseBackupSnapshot
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.HokkaidoAct1Route
import com.aidomari.app.domain.model.PastDayCardEntry
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.SugorokuProgress
import com.aidomari.app.domain.model.advanceByDistance
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.PastDayDecksCalculator
import com.aidomari.app.domain.util.SugorokuWalkingCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class WordsRepositoryImpl(
    private val dao: AidomariDao,
    private val context: Context? = null,
) : WordsRepository {

    private val sugorokuMutex = Mutex()

    override fun getAllSubjects(): Flow<List<Subject>> =
        dao.getAllSubjects().map { list -> list.map { it.toDomain() } }

    override suspend fun getSubjectById(id: String): Subject? =
        dao.getSubjectById(id)?.toDomain()

    override suspend fun saveSubject(subject: Subject) {
        dao.insertSubject(subject.toEntity())
    }

    override suspend fun deleteSubject(id: String) {
        dao.deleteSubjectById(id)
    }

    override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> =
        dao.getDecksBySubject(subjectId).map { list -> list.map { it.toDomain() } }

    override fun getPastDayDecksFlow(subjectId: String): Flow<List<Deck>> =
        dao.getPastDayDecksBySubject(subjectId).map { list -> list.map { it.toDomain() } }

    override suspend fun getDeckById(deckId: String): Deck? =
        dao.getDeckById(deckId)?.toDomain()

    override fun getDeckFlow(deckId: String): Flow<Deck?> =
        dao.getDeckFlow(deckId).map { it?.toDomain() }

    override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck {
        val id = "bookmark_$subjectId"
        val existing = dao.getDeckById(id)?.toDomain()
        if (existing != null) {
            if (existing.name == "ブックマーク") return existing
            val renamed = existing.copy(name = "ブックマーク")
            dao.insertDeck(renamed.toEntity())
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
        dao.insertDeck(newDeck.toEntity())
        return newDeck
    }

    override suspend fun getOrCreateRandomDeck(subjectId: String): Deck {
        val id = "random_$subjectId"
        val existing = dao.getDeckById(id)
        if (existing != null) {
            return existing.toDomain()
        }
        val newDeck = Deck(
            id = id,
            subjectId = subjectId,
            name = "ランダム出題",
            splitSize = 10,
            autoContinue = false,
            shuffleMode = true,
        )
        dao.insertDeck(newDeck.toEntity())
        return newDeck
    }

    override suspend fun getOrCreatePastDayDeck(subjectId: String, type: PastDayDeckType): Deck {
        val id = "${type.idPrefix}$subjectId"
        val existing = dao.getDeckById(id)?.toDomain()
        if (existing != null) {
            if (existing.name == type.title) return existing
            val renamed = existing.copy(name = type.title)
            dao.insertDeck(renamed.toEntity())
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
        dao.insertDeck(newDeck.toEntity())
        return newDeck
    }

    override suspend fun saveDeck(deck: Deck) {
        dao.insertDeck(deck.toEntity())
    }

    override suspend fun deleteDeck(deckId: String) {
        val deck = dao.getDeckById(deckId)
        if (deck != null) {
            dao.deleteDeck(deck)
        }
    }

    override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
        dao.getCardsByDeck(deckId).map { list -> list.map { it.toDomain() } }

    override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
        dao.getCardsByDeckSync(deckId).map { it.toDomain() }

    override suspend fun getCardById(cardId: String): Card? =
        dao.getCardById(cardId)?.toDomain()

    override suspend fun saveCard(card: Card) {
        dao.insertCard(card.toEntity())
    }

    override suspend fun saveCards(cards: List<Card>) {
        dao.insertCards(cards.map { it.toEntity() })
    }

    override suspend fun deleteCard(cardId: String) {
        val card = dao.getCardById(cardId)
        if (card != null) {
            dao.deleteCard(card)
        }
    }

    override suspend fun setBookmark(
        cardId: String,
        isBookmarked: Boolean,
        bookmarkedDirection: StudyDirection?,
    ) {
        val resolvedDirection = if (isBookmarked) {
            bookmarkedDirection ?: resolveParentDeckDirection(cardId)
        } else {
            null
        }
        dao.setBookmark(cardId, isBookmarked, resolvedDirection?.name)
    }

    private suspend fun resolveParentDeckDirection(cardId: String): StudyDirection {
        val card = dao.getCardById(cardId) ?: return StudyDirection.TERM_TO_DESCRIPTION
        val deck = dao.getDeckById(card.deckId) ?: return StudyDirection.TERM_TO_DESCRIPTION
        return deck.toDomain().studyDirection
    }

    override suspend fun snoozeCard(cardId: String): Card? {
        val card = dao.getCardById(cardId)?.toDomain() ?: return null
        val snoozeResult = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel)
        val updated = card.copy(
            snoozedUntil = snoozeResult.snoozedUntil,
            snoozeLevel = snoozeResult.newLevel,
        )
        dao.setCardSnooze(cardId, snoozeResult.snoozedUntil, snoozeResult.newLevel)
        return updated
    }

    override suspend fun unsnoozeCard(cardId: String): Card? {
        val card = dao.getCardById(cardId)?.toDomain() ?: return null
        val updated = card.copy(
            snoozedUntil = null,
            snoozeLevel = 0,
        )
        dao.setCardSnooze(cardId, snoozedUntil = null, snoozeLevel = 0)
        return updated
    }

    override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
        dao.getBookmarkedCardsBySubject(subjectId).map { list -> list.map { it.toDomain() } }

    override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> =
        dao.searchCardsInSubject(subjectId, query).map { it.toDomain() }

    override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? =
        dao.findCardByFrontInSubject(subjectId, frontWord)?.toDomain()

    override suspend fun getAllCardsInSubject(subjectId: String): List<Card> =
        dao.getAllCardsInSubject(subjectId).map { it.toDomain() }

    override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> =
        dao.getAllCardsInSubjectFlow(subjectId).map { list -> list.map { it.toDomain() } }

    override fun getLearnedCardsBySubject(subjectId: String): Flow<List<Card>> =
        dao.getCardsWithLatestStudyTimeBySubject(subjectId).map { list ->
            list.map { it.card.toDomain() }
        }

    override suspend fun getLearnedCardsBySubjectSync(subjectId: String): List<Card> =
        dao.getCardsWithLatestStudyTimeBySubjectSync(subjectId).map { it.card.toDomain() }

    override fun getLearnedCardsByDeck(deckId: String): Flow<List<Card>> =
        dao.getCardsWithLatestStudyTimeByDeck(deckId).map { list ->
            list.map { it.card.toDomain() }
        }

    override suspend fun getLearnedCardsByDeckSync(deckId: String): List<Card> =
        dao.getCardsWithLatestStudyTimeByDeckSync(deckId).map { it.card.toDomain() }

    override fun getPastDayCardsBySubject(subjectId: String): Flow<Map<PastDayDeckType, PastDayGroup>> {
        val today = LogicalDayBoundary.logicalToday()
        val beforeTimestamp = PastDayDecksCalculator.startOfTodayEpochMillis(today = today)
        return dao.getStudyLogsBeforeBySubjectFlow(subjectId, beforeTimestamp).map { logEntities ->
            val cards = dao.getAllCardsInSubject(subjectId).map { it.toDomain() }
            PastDayDecksCalculator.calculateFromLogs(
                cards = cards,
                studyLogsBeforeToday = logEntities.map { it.toDomain() },
                today = today,
            )
        }
    }

    override suspend fun getCardsForPastDayDeckSync(subjectId: String, type: PastDayDeckType): List<Card> =
        getPastDayEntriesSync(subjectId, type).map { it.card }

    override suspend fun getPastDayEntriesSync(
        subjectId: String,
        type: PastDayDeckType,
    ): List<PastDayCardEntry> {
        val today = LogicalDayBoundary.logicalToday()
        val beforeTimestamp = PastDayDecksCalculator.startOfTodayEpochMillis(today = today)
        val cards = dao.getAllCardsInSubject(subjectId).map { it.toDomain() }
        if (cards.isEmpty()) return emptyList()
        val logs = dao.getStudyLogsBeforeBySubjectSync(subjectId, beforeTimestamp).map { it.toDomain() }
        return PastDayDecksCalculator.calculateFromLogs(
            cards = cards,
            studyLogsBeforeToday = logs,
            today = today,
        )[type]?.entries ?: emptyList()
    }

    override suspend fun getRandomCard(bookmarkOnly: Boolean): Card? {
        val entity = if (bookmarkOnly) {
            dao.getRandomBookmarkedCard()
        } else {
            dao.getRandomCard()
        }
        return entity?.toDomain()
    }

    override suspend fun getRandomCardOverDaysAgo(cutoffTimestamp: Long): Card? =
        dao.getRandomCardOverDaysAgo(cutoffTimestamp)?.toDomain()

    override suspend fun getOldestStudiedCard(): Card? =
        dao.getOldestStudiedCard()?.toDomain()

    override suspend fun getSession(deckId: String, studyDirection: StudyDirection): StudySession? {
        val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
        return dao.getSession(deckId, canonicalDir.name)?.toDomain()
    }

    override fun getSessionFlow(deckId: String, studyDirection: StudyDirection): Flow<StudySession?> {
        val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
        return dao.getSessionFlow(deckId, canonicalDir.name).map { it?.toDomain() }
    }

    override fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> =
        dao.getSessionsBySubjectFlow(subjectId).map { list -> list.map { it.toDomain() } }

    override suspend fun saveSession(session: StudySession) {
        val canonicalDir = StudyDirection.canonicalSessionDirection(session.deckId, session.studyDirection)
        dao.insertOrUpdateSession(session.copy(studyDirection = canonicalDir).toEntity())
    }

    override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {
        if (studyDirection == null) {
            dao.deleteSession(deckId)
        } else {
            val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
            dao.deleteSessionForDirection(deckId, canonicalDir.name)
        }
    }

    override suspend fun recordStudyLog(
        cardId: String,
        isCorrect: Boolean,
        studyDirection: StudyDirection,
    ): CardStudyLog {
        val log = CardStudyLog(
            id = UUID.randomUUID().toString(),
            cardId = cardId,
            isCorrect = isCorrect,
            studiedAt = System.currentTimeMillis(),
            studyDirection = studyDirection,
        )
        dao.insertStudyLog(log.toEntity())
        return log
    }

    override suspend fun getRecentLogsForCard(cardId: String, limit: Int): List<CardStudyLog> =
        dao.getRecentLogsForCard(cardId, limit).map { it.toDomain() }

    override suspend fun getLatestLogForCard(
        cardId: String,
        studyDirection: StudyDirection,
    ): CardStudyLog? = dao.getLatestLogForCard(cardId, studyDirection.name)?.toDomain()

    override fun getLogsForCardFlow(cardId: String): Flow<List<CardStudyLog>> =
        dao.getLogsForCardFlow(cardId).map { list -> list.map { it.toDomain() } }

    override fun getLatestLogsForDeck(deckId: String): Flow<List<CardStudyLog>> =
        dao.getLatestLogsForDeck(deckId).map { list -> list.map { it.toDomain() } }

    override suspend fun getLatestLogsForDeckSync(deckId: String): List<CardStudyLog> =
        dao.getLatestLogsForDeckSync(deckId).map { it.toDomain() }

    override fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> =
        dao.getAllStudyLogsFlow().map { list -> list.map { it.toDomain() } }

    override suspend fun getAllStudyLogsSync(): List<CardStudyLog> =
        dao.getAllStudyLogsSync().map { it.toDomain() }

    // Sugoroku (北海道すごろくマップ)
    override fun getSugorokuProgress(): Flow<SugorokuProgress> =
        dao.getSugorokuProgress().map { entity ->
            entity?.toDomain() ?: SugorokuProgress()
        }

    override suspend fun getSugorokuProgressSync(): SugorokuProgress = sugorokuMutex.withLock {
        getSugorokuProgressSyncLocked()
    }

    override suspend fun saveSugorokuProgress(progress: SugorokuProgress) {
        sugorokuMutex.withLock {
            saveSugorokuProgressLocked(progress)
        }
    }

    override suspend fun recordSugorokuProgress(questionsDelta: Int): SugorokuProgress = sugorokuMutex.withLock {
        val current = getSugorokuProgressSyncLocked()
        val updated = current.advanceByQuestions(questionsDelta)
        saveSugorokuProgressLocked(updated)
        updated
    }

    override suspend fun recordStudyWalkingProgress(
        durationSeconds: Float,
        speedMultiplier: Float,
    ): SugorokuProgress {
        val distanceDelta = SugorokuWalkingCalculator.calculateDistanceMeters(
            durationSeconds = durationSeconds,
            speedMultiplier = speedMultiplier,
        )
        return applyDistanceProgress(distanceDelta, questionsAnsweredDelta = 1)
    }

    override suspend fun recordSugorokuDistance(
        distanceMetersDelta: Float,
    ): SugorokuProgress = applyDistanceProgress(distanceMetersDelta, questionsAnsweredDelta = 0)

    override suspend fun advanceToNextAnchor(): SugorokuProgress = sugorokuMutex.withLock {
        val current = getSugorokuProgressSyncLocked()
        val legs = Act1TravelRoute.getLegs(context)
        if (legs.isEmpty()) return@withLock current

        val totalRouteDistance = legs.sumOf { it.distanceMeters.toDouble() }.toFloat()
        val routeProgress = Act1TravelRouteProgressCalculator.calculateProgress(
            totalDistanceMeters = current.totalDistanceMeters,
            legs = legs,
            anchors = HokkaidoAct1Route.anchors,
        )
        if (routeProgress.isAct1Finished || current.totalDistanceMeters >= totalRouteDistance) {
            return@withLock current
        }

        val nextStepIndex = (routeProgress.currentAnchorIndex + 1).coerceAtMost(legs.size)
        var targetDistance = 0.0f
        for (i in 0 until nextStepIndex) {
            targetDistance += legs[i].distanceMeters
        }
        val neededDelta = (targetDistance - current.totalDistanceMeters).coerceAtLeast(1.0f)
        val updated = current.advanceByDistance(
            distanceMetersDelta = neededDelta,
            legs = legs,
            anchors = HokkaidoAct1Route.anchors,
            questionsAnsweredDelta = 0,
        )
        saveSugorokuProgressLocked(updated)
        updated
    }

    override suspend fun resetSugorokuProgress(): SugorokuProgress = sugorokuMutex.withLock {
        val reset = SugorokuProgress().resetProgress()
        saveSugorokuProgressLocked(reset)
        reset
    }

    override suspend fun markSugorokuAnchorCelebrated(stepIndex: Int) {
        sugorokuMutex.withLock {
            val current = getSugorokuProgressSyncLocked()
            if (stepIndex > current.lastCelebratedStepIndex) {
                saveSugorokuProgressLocked(
                    current.copy(
                        lastCelebratedStepIndex = stepIndex,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun applyDistanceProgress(
        distanceMetersDelta: Float,
        questionsAnsweredDelta: Int,
    ): SugorokuProgress = sugorokuMutex.withLock {
        val current = getSugorokuProgressSyncLocked()
        val legs = Act1TravelRoute.getLegs(context)
        val updated = current.advanceByDistance(
            distanceMetersDelta = distanceMetersDelta,
            legs = legs,
            anchors = HokkaidoAct1Route.anchors,
            questionsAnsweredDelta = questionsAnsweredDelta,
        )
        saveSugorokuProgressLocked(updated)
        updated
    }

    private suspend fun getSugorokuProgressSyncLocked(): SugorokuProgress =
        dao.getSugorokuProgressSync()?.toDomain() ?: SugorokuProgress().also {
            saveSugorokuProgressLocked(it)
        }

    private suspend fun saveSugorokuProgressLocked(progress: SugorokuProgress) {
        dao.saveSugorokuProgress(SugorokuProgressEntity.fromDomain(progress))
    }

    // --- Mappers ---
    private fun SubjectEntity.toDomain() = Subject(
        id = id,
        name = name,
        ttsLanguage = ttsLanguage,
        sortOrder = sortOrder,
        createdAt = createdAt,
        isArchived = isArchived,
        colorTheme = colorTheme,
    )

    private fun Subject.toEntity() = SubjectEntity(
        id = id,
        name = name,
        ttsLanguage = ttsLanguage,
        sortOrder = sortOrder,
        createdAt = createdAt,
        isArchived = isArchived,
        colorTheme = colorTheme,
    )

    private fun DeckEntity.toDomain() = Deck(
        id = id,
        subjectId = subjectId,
        name = name,
        splitSize = splitSize,
        autoContinue = autoContinue,
        shuffleMode = shuffleMode,
        studyDirection = if (reverseMode) StudyDirection.DESCRIPTION_TO_TERM else StudyDirection.TERM_TO_DESCRIPTION,
        autoSpeak = autoSpeak,
        speechRate = speechRate,
        sortOrder = sortOrder,
        createdAt = createdAt,
    )

    private fun Deck.toEntity() = DeckEntity(
        id = id,
        subjectId = subjectId,
        name = name,
        splitSize = splitSize,
        autoContinue = autoContinue,
        shuffleMode = shuffleMode,
        reverseMode = studyDirection == StudyDirection.DESCRIPTION_TO_TERM,
        autoSpeak = autoSpeak,
        speechRate = speechRate,
        sortOrder = sortOrder,
        createdAt = createdAt,
    )

    private fun CardEntity.toDomain() = Card(
        id = id,
        deckId = deckId,
        term = term,
        description = description,
        userQuestion = userQuestion,
        userSupplement = userSupplement,
        isBookmarked = isBookmarked,
        orderIndex = orderIndex,
        createdAt = createdAt,
        snoozedUntil = snoozedUntil,
        snoozeLevel = snoozeLevel,
        bookmarkedDirection = if (isBookmarked) StudyDirection.fromStorageOrNull(bookmarkedDirection) else null,
    )

    private fun Card.toEntity() = CardEntity(
        id = id,
        deckId = deckId,
        term = term,
        description = description,
        userQuestion = userQuestion,
        userSupplement = userSupplement,
        isBookmarked = isBookmarked,
        orderIndex = orderIndex,
        createdAt = createdAt,
        snoozedUntil = snoozedUntil,
        snoozeLevel = snoozeLevel,
        bookmarkedDirection = if (isBookmarked) bookmarkedDirection?.name else null,
    )

    private fun StudySessionEntity.toDomain() = StudySession(
        deckId = deckId,
        partIndex = partIndex,
        currentCardIndex = currentCardIndex,
        queueCardIds = StudySession.parseCardIds(queueCardIdsJson),
        retryCardIds = StudySession.parseCardIds(retryCardIdsJson),
        isCompleted = isCompleted,
        lastStudiedAt = lastStudiedAt,
        completedPartIndices = StudySession.parsePartIndices(completedPartIndicesJson),
        studyDirection = StudyDirection.canonicalSessionDirection(
            deckId = deckId,
            studyDirection = StudyDirection.fromStorage(studyDirection),
        ),
        isRetryRound = isRetryRound,
        carriedOverCardIds = StudySession.parseCardIds(carriedOverCardIdsJson),
        roundTotalCount = roundTotalCount,
        roundCompletedCount = roundCompletedCount,
    )

    private fun StudySession.toEntity() = StudySessionEntity(
        deckId = deckId,
        partIndex = partIndex,
        currentCardIndex = currentCardIndex,
        queueCardIdsJson = queueCardIdsJson(),
        retryCardIdsJson = retryCardIdsJson(),
        isCompleted = isCompleted,
        lastStudiedAt = lastStudiedAt,
        completedPartIndicesJson = completedPartIndicesJson(),
        studyDirection = StudyDirection.canonicalSessionDirection(deckId, studyDirection).name,
        isRetryRound = isRetryRound,
        carriedOverCardIdsJson = carriedOverCardIdsJson(),
        roundTotalCount = roundTotalCount,
        roundCompletedCount = roundCompletedCount,
    )

    private fun CardStudyLogEntity.toDomain() = CardStudyLog(
        id = id,
        cardId = cardId,
        isCorrect = isCorrect,
        studiedAt = studiedAt,
        studyDirection = StudyDirection.fromStorage(studyDirection),
    )

    private fun CardStudyLog.toEntity() = CardStudyLogEntity(
        id = id,
        cardId = cardId,
        isCorrect = isCorrect,
        studiedAt = studiedAt,
        studyDirection = studyDirection.name,
    )

    override val restoresSourceArticlesAtomically: Boolean
        get() = true

    override suspend fun exportSnapshot(): DatabaseBackupSnapshot = DatabaseBackupSnapshot(
        subjects = dao.getAllSubjectsSync().map { it.toDomain() },
        decks = dao.getAllDecksSync().map { it.toDomain() },
        cards = dao.getAllCardsSync().map { it.toDomain() },
        studySessions = dao.getAllSessionsSync().map { it.toDomain() },
        cardStudyLogs = dao.getAllStudyLogsSync().map { it.toDomain() },
        sugorokuProgress = dao.getSugorokuProgressSync()?.toDomain(),
    )

    override suspend fun restoreSnapshot(snapshot: DatabaseBackupSnapshot) {
        dao.replaceFullSnapshot(
            subjects = snapshot.subjects.map { it.toEntity() },
            decks = snapshot.decks.map { it.toEntity() },
            cards = snapshot.cards.map { it.toEntity() },
            sessions = snapshot.studySessions.map { it.toEntity() },
            logs = snapshot.cardStudyLogs.map { it.toEntity() },
            sugorokuProgress = snapshot.sugorokuProgress?.let { SugorokuProgressEntity.fromDomain(it) },
            sourceArticles = snapshot.sourceArticles.map { SourceArticleEntity.fromDomain(it) },
        )
    }
}
