package com.aidomari.app.ui.study

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.debug.SugorokuSpeedProvider
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

class StudyViewModel(
    private val repository: WordsRepository,
    private val sugorokuDebugPreferences: SugorokuSpeedProvider? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val bookmarkSnapshotStore: BookmarkStudySnapshotStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudyUiState())
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()

    private val sessionMutex = Mutex()
    private var cardShownAt: Long = clock()

    private var currentDeck: Deck? = null
    private var settingsTargetDeck: Deck? = null
    private var allCards: List<Card> = emptyList()
    private var allTokens: List<String> = emptyList()
    private var cardsMap: Map<String, Card> = emptyMap()
    private var cardDirectionsMap: Map<String, StudyDirection> = emptyMap()
    private var subjectDecksMap: Map<String, Deck> = emptyMap()

    private val queueCardIds = mutableListOf<String>()
    private val retryCardIds = mutableListOf<String>()
    private var currentPartIndex: Int = 0
    private var totalInPart: Int = 0
    private var completedCount: Int = 0
    private var roundTotalCount: Int = 0
    private var roundCompletedCount: Int = 0
    private var savedCompletedParts: Set<Int> = emptySet()
    private var cardSequenceIndex: Int = 0
    private var isRetryRound: Boolean = false
    private var carriedOverCardIds: List<String> = emptyList()
    private var loadedKey: Pair<String, Int>? = null
    private var sessionLogicalDate: LocalDate? = null
    private var hasClearedCrossDaySession: Boolean = false

    fun ensureLoaded(deckId: String, partIndex: Int) {
        if (loadedKey == (deckId to partIndex) && (currentDeck != null || !_uiState.value.isLoading)) {
            return
        }
        loadDeckAndPart(deckId, partIndex)
    }

    fun loadDeckAndPart(deckId: String, partIndex: Int) {
        loadedKey = deckId to partIndex
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isDeckNotFound = false) }

            val pastDayInfo = PastDayDeckType.fromDeckId(deckId)
            val isBookmarkMode = deckId.startsWith("bookmark_")
            val isDeckRandomMode = deckId.startsWith("random_deck_")
            val isRandomMode = deckId.startsWith("random_") && !isDeckRandomMode
            val isOnlyLearned = deckId.startsWith("random_deck_learned_") || deckId.startsWith("random_learned_")
            val isPastDayMode = pastDayInfo != null
            val initialLogicalDate = if (isPastDayMode) LogicalDayBoundary.logicalDateOf(clock()) else null
            sessionLogicalDate = initialLogicalDate
            hasClearedCrossDaySession = false
            val deck = when {
                isBookmarkMode -> {
                    val subjectId = deckId.removePrefix("bookmark_")
                    settingsTargetDeck = null
                    repository.getOrCreateBookmarkDeck(subjectId)
                }
                isDeckRandomMode -> {
                    val rest = if (isOnlyLearned) {
                        deckId.removePrefix("random_deck_learned_")
                    } else {
                        deckId.removePrefix("random_deck_")
                    }
                    val countPart = rest.substringBefore("_")
                    val actualDeckId = rest.substringAfter("_")
                    val questionCount = countPart.toIntOrNull() ?: 10
                    val baseDeck = if (Deck.isBookmarkDeck(actualDeckId)) {
                        repository.getOrCreateBookmarkDeck(actualDeckId.removePrefix("bookmark_"))
                    } else {
                        repository.getDeckById(actualDeckId)
                    }
                    if (baseDeck == null) {
                        currentDeck = null
                        settingsTargetDeck = null
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                deck = null,
                                currentCard = null,
                                nextCard = null,
                                isPartCompleted = false,
                                hasNextPart = false,
                                isRandomMode = true,
                                isDeckNotFound = true,
                            )
                        }
                        return@launch
                    }
                    settingsTargetDeck = baseDeck
                    val countLabel = if (questionCount <= 0) "全問" else "${questionCount}問"
                    val modeLabel = if (isOnlyLearned) "学習済みランダム $countLabel" else "ランダム $countLabel"
                    baseDeck.copy(
                        id = deckId,
                        name = "${baseDeck.name} ($modeLabel)",
                        shuffleMode = true,
                    )
                }
                isRandomMode -> {
                    val rest = if (isOnlyLearned) {
                        deckId.removePrefix("random_learned_")
                    } else {
                        deckId.removePrefix("random_")
                    }
                    val countPart = rest.substringBefore("_")
                    val subjectId = rest.substringAfter("_")
                    val questionCount = countPart.toIntOrNull() ?: 10
                    val baseDeck = repository.getOrCreateRandomDeck(subjectId)
                    settingsTargetDeck = baseDeck
                    val countLabel = if (questionCount <= 0) "全問" else "${questionCount}問"
                    val modeLabel = if (isOnlyLearned) "学習済みランダム ($countLabel)" else "ランダム出題 ($countLabel)"
                    baseDeck.copy(
                        id = deckId,
                        name = modeLabel,
                        shuffleMode = true,
                    )
                }
                isPastDayMode -> {
                    val (type, subjectId) = pastDayInfo!!
                    settingsTargetDeck = null
                    repository.getOrCreatePastDayDeck(subjectId, type)
                }
                else -> {
                    settingsTargetDeck = null
                    val foundDeck = repository.getDeckById(deckId)
                    if (foundDeck == null) {
                        currentDeck = null
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                deck = null,
                                currentCard = null,
                                nextCard = null,
                                isPartCompleted = false,
                                hasNextPart = false,
                                isRandomMode = false,
                                isDeckNotFound = true,
                            )
                        }
                        return@launch
                    }
                    foundDeck
                }
            }
            currentDeck = deck
            currentPartIndex = partIndex

            val subjectCards = repository.getAllCardsInSubject(deck.subjectId)
            val decksById = repository.getDecksBySubject(deck.subjectId).firstOrNull().orEmpty().associateBy { it.id }
            subjectDecksMap = decksById

            val loadedEntries: List<Pair<Card, StudyDirection>> = when {
                isBookmarkMode -> {
                    bookmarkSnapshotStore?.awaitPendingOperations(deckId)
                    val existingSnapshot = bookmarkSnapshotStore?.getSnapshot(deckId)
                    if (existingSnapshot != null) {
                        val subjectCardsById = subjectCards.associateBy { it.id }
                        existingSnapshot.entries.mapNotNull { entry ->
                            val resolvedCard = when {
                                subjectCardsById.containsKey(entry.card.id) -> {
                                    subjectCardsById.getValue(entry.card.id)
                                }
                                subjectCards.isEmpty() -> entry.card
                                else -> null
                            }
                            resolvedCard?.let { it to entry.studyDirection }
                        }
                    } else {
                        val captured = repository.getBookmarkedCardsBySubject(deck.subjectId).first().map { card ->
                            val fallbackDir = decksById[card.deckId]?.studyDirection
                                ?: StudyDirection.TERM_TO_DESCRIPTION
                            card to card.effectiveBookmarkedDirection(fallbackDir)
                        }
                        if (captured.isNotEmpty()) {
                            bookmarkSnapshotStore?.captureSnapshotIfAbsent(
                                deckId = deckId,
                                subjectId = deck.subjectId,
                                entries = captured.map { (card, dir) ->
                                    BookmarkSnapshotEntry(card = card, studyDirection = dir)
                                },
                            )
                        }
                        captured
                    }
                }
                isDeckRandomMode -> {
                    val rest = if (isOnlyLearned) {
                        deckId.removePrefix("random_deck_learned_")
                    } else {
                        deckId.removePrefix("random_deck_")
                    }
                    val countPart = rest.substringBefore("_")
                    val actualDeckId = rest.substringAfter("_")
                    val questionCount = countPart.toIntOrNull() ?: 10
                    val rawEntries: List<Pair<Card, StudyDirection>> = if (Deck.isBookmarkDeck(actualDeckId)) {
                        val targetSubjectId = actualDeckId.removePrefix("bookmark_")
                        repository.getBookmarkedCardsBySubject(targetSubjectId).first().mapNotNull { card ->
                            val fallbackDir = decksById[card.deckId]?.studyDirection
                                ?: StudyDirection.TERM_TO_DESCRIPTION
                            val targetDir = card.effectiveBookmarkedDirection(fallbackDir)
                            if (isOnlyLearned) {
                                val isLearned = repository.getLatestLogForCard(card.id, targetDir)?.isCorrect == true
                                if (!isLearned) return@mapNotNull null
                            }
                            card to targetDir
                        }
                    } else {
                        val rawDeckCards = if (isOnlyLearned) {
                            repository.getLearnedCardsByDeckSync(actualDeckId)
                        } else {
                            repository.getCardsByDeckSync(actualDeckId)
                        }
                        rawDeckCards.map { it to deck.studyDirection }
                    }
                    val activeEntries = rawEntries.filterNot { (card, _) -> card.isSnoozed }
                    val shuffled = activeEntries.shuffled()
                    if (questionCount > 0 && questionCount < shuffled.size) {
                        shuffled.take(questionCount)
                    } else {
                        shuffled
                    }
                }
                isRandomMode -> {
                    val rest = if (isOnlyLearned) {
                        deckId.removePrefix("random_learned_")
                    } else {
                        deckId.removePrefix("random_")
                    }
                    val countPart = rest.substringBefore("_")
                    val questionCount = countPart.toIntOrNull() ?: 10
                    val rawPoolCards = if (isOnlyLearned) {
                        repository.getLearnedCardsBySubjectSync(deck.subjectId)
                    } else {
                        subjectCards
                    }
                    val poolCards = rawPoolCards.filterNot { it.isSnoozed }
                    val shuffled = poolCards.shuffled()
                    val selected = if (questionCount > 0 && questionCount < shuffled.size) {
                        shuffled.take(questionCount)
                    } else {
                        shuffled
                    }
                    selected.map { card ->
                        val parentDir = decksById[card.deckId]?.studyDirection
                            ?: StudyDirection.TERM_TO_DESCRIPTION
                        card to parentDir
                    }
                }
                isPastDayMode -> {
                    val (type, subjectId) = pastDayInfo!!
                    repository.getPastDayEntriesSync(subjectId, type).map { it.card to it.studyDirection }
                }
                else -> {
                    repository.getCardsByDeckSync(deckId).map { it to deck.studyDirection }
                }
            }
            val cards = loadedEntries.map { it.first }
            allCards = cards
            cardsMap = cards.associateBy { it.id }
            allTokens = if (isPastDayMode) {
                loadedEntries.map { (card, dir) -> StudySession.encodeQueueEntry(card.id, dir) }
            } else {
                cards.map { it.id }
            }
            cardDirectionsMap = if (isPastDayMode) {
                emptyMap()
            } else {
                loadedEntries.associate { (card, dir) -> card.id to dir }
            }

            val isAnyRandomMode = isRandomMode || isDeckRandomMode
            val parts = calculatePartsForDeck(deck, cards, isAnyRandomMode)
            val currentPart = parts.getOrNull(partIndex)
            val hasNextPart = partIndex + 1 < parts.size
            val currentSubject = repository.getSubjectById(deck.subjectId)

            if (currentPart == null || cards.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        deck = deck,
                        subject = currentSubject,
                        partIndex = partIndex,
                        currentCard = null,
                        nextCard = null,
                        currentStudyDirection = deck.studyDirection,
                        nextStudyDirection = deck.studyDirection,
                        isPartCompleted = true,
                        hasNextPart = false,
                        isRandomMode = isAnyRandomMode,
                        isDeckNotFound = false,
                    )
                }
                return@launch
            }

            val rawPartTokens = if (isAnyRandomMode) {
                allTokens
            } else {
                allTokens.subList(
                    currentPart.startIndex.coerceAtMost(allTokens.size),
                    currentPart.endIndex.coerceAtMost(allTokens.size),
                )
            }
            val rawPartTokenSet = rawPartTokens.toSet()
            val activePartTokens = rawPartTokens.filter { token ->
                resolveCardForToken(token)?.isSnoozed == false
            }
            val activePartTokenSet = activePartTokens.toSet()

            val sessionDirection = StudyDirection.canonicalSessionDirection(deck.id, deck.studyDirection)
            // Check if there is an existing non-completed session
            val rawSavedSession = if (isAnyRandomMode) {
                null
            } else {
                repository.getSession(deckId, sessionDirection)
            }
            val isStalePastDaySession = isPastDayMode &&
                rawSavedSession != null &&
                !PastDayDecksCalculator.isSameLocalDay(
                    rawSavedSession.lastStudiedAt,
                    today = initialLogicalDate ?: LogicalDayBoundary.logicalToday(),
                )
            if (isStalePastDaySession) {
                sessionMutex.withLock {
                    repository.deleteSession(deckId, sessionDirection)
                }
            }
            val savedSession = if (isStalePastDaySession) null else rawSavedSession
            savedCompletedParts = savedSession?.completedPartIndices ?: emptySet()
            val canResume = savedSession != null &&
                savedSession.partIndex == partIndex &&
                !savedSession.isCompleted &&
                (savedSession.queueCardIds.isNotEmpty() || savedSession.retryCardIds.isNotEmpty())

            val activeCarriedTokens = if (canResume) {
                savedSession!!.carriedOverCardIds
                    .map { token -> if (isPastDayMode) normalizeSavedPastDayToken(token, rawPartTokens) else token }
                    .distinct()
                    .filter { token ->
                        val card = resolveCardForToken(token)
                        !rawPartTokenSet.contains(token) && card != null && !card.isSnoozed
                    }
            } else {
                emptyList()
            }
            val nextActivePartIdx = if (isAnyRandomMode) null else findNextActivePartIndex(parts, partIndex)
            val effectiveNextPartIndex = nextActivePartIdx ?: (partIndex + 1)

            if (activePartTokens.isEmpty() && activeCarriedTokens.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        deck = deck,
                        subject = currentSubject,
                        partIndex = partIndex,
                        currentCard = null,
                        nextCard = null,
                        currentStudyDirection = deck.studyDirection,
                        nextStudyDirection = deck.studyDirection,
                        isPartCompleted = true,
                        hasNextPart = hasNextPart,
                        nextPartIndex = effectiveNextPartIndex,
                        carriedOverCount = 0,
                        subjectCards = subjectCards,
                        isRandomMode = isAnyRandomMode,
                        isDeckNotFound = false,
                    )
                }
                return@launch
            }

            queueCardIds.clear()
            retryCardIds.clear()
            cardSequenceIndex = 0
            isRetryRound = false
            carriedOverCardIds = emptyList()
            roundTotalCount = 0
            roundCompletedCount = 0

            val normalizedSavedQueue = if (canResume) {
                savedSession!!.queueCardIds.map { token ->
                    if (isPastDayMode) normalizeSavedPastDayToken(token, rawPartTokens) else token
                }
            } else {
                emptyList()
            }
            val normalizedSavedRetry = if (canResume) {
                savedSession!!.retryCardIds.map { token ->
                    if (isPastDayMode) normalizeSavedPastDayToken(token, rawPartTokens) else token
                }
            } else {
                emptyList()
            }
            val normalizedSavedCarried = if (canResume) {
                savedSession!!.carriedOverCardIds.map { token ->
                    if (isPastDayMode) normalizeSavedPastDayToken(token, rawPartTokens) else token
                }
            } else {
                emptyList()
            }
            val rawSavedTokens = normalizedSavedQueue + normalizedSavedRetry
            // 分割サイズ変更や並び変化で保存時とパート境界がずれた場合は再開を破棄する（正当な持ち越しトークンは許可）
            val allowedRawTokens = rawPartTokenSet + normalizedSavedCarried.toSet()
            val hasOutOfPartCard = rawSavedTokens.any { token ->
                val cardId = StudySession.extractCardId(token)
                cardsMap.containsKey(cardId) && !allowedRawTokens.contains(token)
            }
            val hasPartBoundaryMismatch = canResume && hasOutOfPartCard
            if (hasPartBoundaryMismatch) {
                savedCompletedParts = emptySet()
                sessionMutex.withLock {
                    repository.deleteSession(deckId, sessionDirection)
                }
            }

            val preservedCarriedTokens = if (canResume && !hasPartBoundaryMismatch) activeCarriedTokens else emptyList()
            val activeAllowedTokenSet = activePartTokenSet + preservedCarriedTokens.toSet()
            totalInPart = activePartTokens.size + preservedCarriedTokens.size

            val validQueue = if (canResume && !hasPartBoundaryMismatch) {
                normalizedSavedQueue.filter { it in activeAllowedTokenSet }
            } else {
                emptyList()
            }
            val validRetry = if (canResume && !hasPartBoundaryMismatch) {
                normalizedSavedRetry.filter { it in activeAllowedTokenSet }
            } else {
                emptyList()
            }
            val distinctRemainingCount = (validQueue + validRetry).toSet().size
            val hasValidResumeCards = validQueue.isNotEmpty() || validRetry.isNotEmpty()
            // カード追加・スヌーズ解除・新規ブックマークで対象が増えた場合も新規開始して取りこぼしを防ぐ
            val hasUnaccountedActiveCards = canResume &&
                (savedSession!!.currentCardIndex + distinctRemainingCount < totalInPart)

            if (canResume && !hasPartBoundaryMismatch && hasValidResumeCards && !hasUnaccountedActiveCards) {
                carriedOverCardIds = preservedCarriedTokens
                if (validQueue.isEmpty()) {
                    queueCardIds.addAll(validRetry)
                    isRetryRound = true
                    roundTotalCount = queueCardIds.size
                    roundCompletedCount = 0
                } else {
                    queueCardIds.addAll(validQueue)
                    retryCardIds.addAll(validRetry)
                    isRetryRound = savedSession!!.isRetryRound
                    if (isRetryRound) {
                        val savedRoundTotal = savedSession.roundTotalCount
                        val savedRoundCompleted = savedSession.roundCompletedCount
                        if (savedRoundTotal != null && savedRoundCompleted != null && savedRoundTotal > 0) {
                            val droppedFromQueue = (normalizedSavedQueue.size - validQueue.size).coerceAtLeast(0)
                            roundTotalCount = (savedRoundTotal - droppedFromQueue).coerceAtLeast(queueCardIds.size)
                            roundCompletedCount = savedRoundCompleted.coerceIn(
                                0,
                                (roundTotalCount - queueCardIds.size).coerceAtLeast(0),
                            )
                        } else {
                            roundTotalCount = queueCardIds.size
                            roundCompletedCount = 0
                        }
                    } else {
                        roundTotalCount = totalInPart
                        roundCompletedCount = (totalInPart - queueCardIds.size).coerceAtLeast(0)
                    }
                }
                completedCount = (totalInPart - distinctRemainingCount).coerceAtLeast(0)
            } else {
                carriedOverCardIds = preservedCarriedTokens
                isRetryRound = false
                val baseTokens = if (deck.shuffleMode) {
                    activePartTokens.shuffled()
                } else {
                    activePartTokens
                }
                queueCardIds.addAll(interleaveCarriedOverCards(baseTokens, preservedCarriedTokens))
                completedCount = 0
                roundTotalCount = queueCardIds.size
                roundCompletedCount = 0
            }

            val firstToken = queueCardIds.firstOrNull()
            val (firstCard, firstDirection) = resolveTokenState(firstToken)
            val nextToken = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
            val (nextCard, nextDirection) = resolveTokenState(nextToken)

            _uiState.update {
                it.copy(
                    isLoading = false,
                    deck = deck,
                    subject = currentSubject,
                    partIndex = partIndex,
                    currentCard = firstCard,
                    nextCard = nextCard,
                    currentStudyDirection = firstDirection,
                    nextStudyDirection = nextDirection,
                    isFlipped = false,
                    queueSize = queueCardIds.size,
                    totalInPart = totalInPart,
                    completedCount = completedCount,
                    roundTotalCount = roundTotalCount,
                    roundCompletedCount = roundCompletedCount,
                    retryCount = retryCardIds.size,
                    isPartCompleted = firstCard == null,
                    hasNextPart = hasNextPart,
                    nextPartIndex = effectiveNextPartIndex,
                    carriedOverCount = carriedOverCardIds.size,
                    subjectCards = subjectCards,
                    isRandomMode = isAnyRandomMode,
                    cardSequenceIndex = 0,
                    isDeckNotFound = false,
                )
            }
            cardShownAt = clock()
        }
    }

    fun flipCard() {
        val state = _uiState.value
        if (state.currentCard == null || state.isPartCompleted) return
        _uiState.update { it.copy(isFlipped = !it.isFlipped) }
    }

    fun markDone() {
        val state = _uiState.value
        val currentCard = state.currentCard ?: return
        if (state.isPartCompleted) return

        val durationSeconds = ((clock() - cardShownAt) / 1000f).coerceAtLeast(0f)
        val speedMultiplier = sugorokuDebugPreferences?.speedMultiplier?.value ?: 1.0f
        val activeDirection = state.currentStudyDirection

        val removedHead = removeHeadToken(currentCard.id)
        completedCount++
        if (removedHead != null) {
            roundCompletedCount++
        }

        viewModelScope.launch {
            repository.recordStudyLog(
                cardId = currentCard.id,
                isCorrect = true,
                studyDirection = activeDirection,
            )
            repository.recordStudyWalkingProgress(
                durationSeconds = durationSeconds,
                speedMultiplier = speedMultiplier,
            )
        }

        advanceToNextCard()
    }

    fun markRetry() {
        val state = _uiState.value
        val currentCard = state.currentCard ?: return
        if (state.isPartCompleted) return

        val durationSeconds = ((clock() - cardShownAt) / 1000f).coerceAtLeast(0f)
        val speedMultiplier = sugorokuDebugPreferences?.speedMultiplier?.value ?: 1.0f
        val activeDirection = state.currentStudyDirection

        val removedHead = removeHeadToken(currentCard.id)
        val removedToken = removedHead ?: currentCard.id
        retryCardIds.add(removedToken)
        if (removedHead != null) {
            roundCompletedCount++
        }

        viewModelScope.launch {
            repository.recordStudyLog(
                cardId = currentCard.id,
                isCorrect = false,
                studyDirection = activeDirection,
            )
            repository.recordStudyWalkingProgress(
                durationSeconds = durationSeconds,
                speedMultiplier = speedMultiplier,
            )
        }

        advanceToNextCard()
    }

    fun snoozeCurrentCard(onSnoozed: (durationLabel: String) -> Unit = {}) {
        val state = _uiState.value
        val currentCard = state.currentCard ?: return
        if (state.isPartCompleted) return

        val removedHead = removeHeadToken(currentCard.id)
        val (removedQueueDuplicates, remainingDuplicatesRemoved) = removeOccurrencesForCard(currentCard.id)
        if (remainingDuplicatesRemoved > 0) {
            totalInPart = (totalInPart - remainingDuplicatesRemoved).coerceAtLeast(0)
        }
        carriedOverCardIds = carriedOverCardIds.filterNot { StudySession.extractCardId(it) == currentCard.id }
        completedCount = (completedCount + 1).coerceAtMost(totalInPart)
        if (removedQueueDuplicates > 0) {
            roundTotalCount = (roundTotalCount - removedQueueDuplicates).coerceAtLeast(roundCompletedCount)
        }
        if (removedHead != null) {
            roundCompletedCount++
        }

        viewModelScope.launch {
            val updated = repository.snoozeCard(currentCard.id)
            val label = CardSnoozeCalculator.calculateNextSnooze(currentCard.snoozeLevel).durationLabel
            onSnoozed(label)
            if (updated != null) {
                updateCardInState(updated)
            }
        }

        advanceToNextCard()
    }

    fun snoozeCard(card: Card, onSnoozed: (durationLabel: String) -> Unit = {}) {
        if (_uiState.value.currentCard?.id == card.id && !_uiState.value.isPartCompleted) {
            snoozeCurrentCard(onSnoozed)
            return
        }
        viewModelScope.launch {
            val updated = repository.snoozeCard(card.id) ?: return@launch
            val label = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel).durationLabel
            onSnoozed(label)

            val (removedFromQueue, removedCount) = removeOccurrencesForCard(card.id)
            carriedOverCardIds = carriedOverCardIds.filterNot { StudySession.extractCardId(it) == card.id }
            if (removedCount > 0) {
                totalInPart = (totalInPart - removedCount).coerceAtLeast(0)
                completedCount = completedCount.coerceAtMost(totalInPart).coerceAtLeast(0)
                if (removedFromQueue > 0) {
                    roundTotalCount = (roundTotalCount - removedFromQueue).coerceAtLeast(roundCompletedCount)
                }
                if (queueCardIds.isEmpty() && retryCardIds.isNotEmpty()) {
                    queueCardIds.addAll(retryCardIds)
                    retryCardIds.clear()
                    isRetryRound = true
                    roundCompletedCount = 0
                    roundTotalCount = queueCardIds.size
                }
                val nextToken = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
                val (nextCard, nextDirection) = resolveTokenState(nextToken)
                _uiState.update { state ->
                    state.copy(
                        nextCard = nextCard,
                        nextStudyDirection = nextDirection,
                        totalInPart = totalInPart,
                        completedCount = completedCount,
                        roundTotalCount = roundTotalCount,
                        roundCompletedCount = roundCompletedCount,
                        queueSize = queueCardIds.size,
                        retryCount = retryCardIds.size,
                        hasNextPart = if (hasCrossedPastDayBoundary()) false else state.hasNextPart,
                        carriedOverCount = carriedOverCardIds.size,
                    )
                }
                saveCurrentSession(isCompleted = _uiState.value.isPartCompleted)
            }
            updateCardInState(updated)
        }
    }

    fun unsnoozeCard(card: Card, onUnsnoozed: () -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.unsnoozeCard(card.id) ?: return@launch
            onUnsnoozed()
            updateCardInState(updated)
        }
    }

    private fun updateCardInState(updatedCard: Card) {
        cardsMap = cardsMap + (updatedCard.id to updatedCard)
        allCards = allCards.map { if (it.id == updatedCard.id) updatedCard else it }
        _uiState.update { state ->
            val updatedSubjectCards = state.subjectCards.map {
                if (it.id == updatedCard.id) updatedCard else it
            }
            val updatedSearchResults = state.searchResults.map {
                if (it.id == updatedCard.id) updatedCard else it
            }
            state.copy(
                currentCard = if (state.currentCard?.id == updatedCard.id) updatedCard else state.currentCard,
                nextCard = if (state.nextCard?.id == updatedCard.id) updatedCard else state.nextCard,
                subjectCards = updatedSubjectCards,
                searchResults = updatedSearchResults,
            )
        }
    }

    fun toggleBookmark() {
        val state = _uiState.value
        val card = state.currentCard ?: return
        toggleCardBookmark(card, explicitDirection = state.currentStudyDirection)
    }

    fun toggleCardBookmark(
        card: Card,
        explicitDirection: StudyDirection? = null,
    ) {
        val newBookmarkState = !card.isBookmarked
        val resolvedDirection = if (newBookmarkState) {
            explicitDirection
                ?: if (_uiState.value.currentCard?.id == card.id) {
                    _uiState.value.currentStudyDirection
                } else {
                    subjectDecksMap[card.deckId]?.studyDirection
                        ?: currentDeck?.takeIf { it.id == card.deckId }?.studyDirection
                        ?: StudyDirection.TERM_TO_DESCRIPTION
                }
        } else {
            null
        }
        val updatedCard = card.copy(
            isBookmarked = newBookmarkState,
            bookmarkedDirection = resolvedDirection,
        )

        updateCardInState(updatedCard)

        val activeDeckId = currentDeck?.id
        val isBookmarkMode = activeDeckId != null && Deck.isBookmarkDeck(activeDeckId)
        if (isBookmarkMode) {
            bookmarkSnapshotStore?.markBookmarkChanged(activeDeckId!!)
        }

        val bookmarkJob = viewModelScope.launch {
            withContext(NonCancellable) {
                repository.setBookmark(card.id, newBookmarkState, resolvedDirection)
            }
        }
        if (isBookmarkMode) {
            bookmarkSnapshotStore?.trackWrite(activeDeckId!!, bookmarkJob)
        }
    }

    fun updateCardNotes(cardId: String, userQuestion: String, userSupplement: String) {
        val card = cardsMap[cardId]
            ?: _uiState.value.subjectCards.find { it.id == cardId }
            ?: _uiState.value.currentCard
            ?: return
        val updatedCard = card.copy(
            userQuestion = userQuestion.trim(),
            userSupplement = userSupplement.trim(),
        )

        cardsMap = cardsMap + (cardId to updatedCard)
        _uiState.update { state ->
            val updatedSubjectCards = state.subjectCards.map {
                if (it.id == cardId) updatedCard else it
            }
            val updatedSearchResults = state.searchResults.map {
                if (it.id == cardId) updatedCard else it
            }
            state.copy(
                currentCard = if (state.currentCard?.id == cardId) updatedCard else state.currentCard,
                nextCard = if (state.nextCard?.id == cardId) updatedCard else state.nextCard,
                subjectCards = updatedSubjectCards,
                searchResults = updatedSearchResults,
            )
        }

        viewModelScope.launch {
            repository.saveCard(updatedCard)
        }
    }

    fun updateTtsSettings(autoSpeak: Boolean, speechRate: Float) {
        val deck = currentDeck ?: return
        val updatedDeck = deck.copy(
            autoSpeak = autoSpeak,
            speechRate = speechRate,
        )
        currentDeck = updatedDeck
        // ランダム出題など一時仮想IDは保存用正規デッキ（random_<subjectId> / 実デッキ）に保存する
        val targetToSave = settingsTargetDeck?.copy(
            autoSpeak = autoSpeak,
            speechRate = speechRate,
        )?.also {
            settingsTargetDeck = it
        } ?: updatedDeck
        _uiState.update { it.copy(deck = updatedDeck) }

        viewModelScope.launch {
            repository.saveDeck(targetToSave)
        }
    }

    fun toggleAutoSpeak() {
        val deck = currentDeck ?: return
        updateTtsSettings(autoSpeak = !deck.autoSpeak, speechRate = deck.speechRate)
    }

    fun searchCards(query: String) {
        val trimmed = query.trim()
        val results = if (trimmed.isBlank()) {
            emptyList()
        } else {
            _uiState.value.subjectCards.filter { card ->
                card.term.contains(trimmed, ignoreCase = true) ||
                    card.description.contains(trimmed, ignoreCase = true) ||
                    card.userQuestion.contains(trimmed, ignoreCase = true) ||
                    card.userSupplement.contains(trimmed, ignoreCase = true)
            }
        }
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchResults = results,
            )
        }
    }

    fun clearSearch() {
        _uiState.update {
            it.copy(
                searchQuery = "",
                searchResults = emptyList(),
            )
        }
    }

    fun deleteCard(cardId: String) {
        val isCurrentCard = _uiState.value.currentCard?.id == cardId
        val removedHead = if (isCurrentCard) removeHeadToken(cardId) else null
        val (extraRemovedFromQueue, extraRemoved) = removeOccurrencesForCard(cardId)
        val totalRemovedFromQueue = extraRemovedFromQueue + if (removedHead != null) 1 else 0
        val totalRemoved = extraRemoved + if (isCurrentCard) 1 else 0
        carriedOverCardIds = carriedOverCardIds.filterNot { StudySession.extractCardId(it) == cardId }

        if (totalRemoved > 0) {
            totalInPart = (totalInPart - totalRemoved).coerceAtLeast(0)
            completedCount = completedCount.coerceAtMost(totalInPart).coerceAtLeast(0)
        }
        if (totalRemovedFromQueue > 0) {
            roundTotalCount = (roundTotalCount - totalRemovedFromQueue).coerceAtLeast(roundCompletedCount)
        }
        if (!isCurrentCard && queueCardIds.isEmpty() && retryCardIds.isNotEmpty()) {
            queueCardIds.addAll(retryCardIds)
            retryCardIds.clear()
            isRetryRound = true
            roundCompletedCount = 0
            roundTotalCount = queueCardIds.size
        }

        val filteredPairs = allCards.zip(allTokens).filterNot { (card, _) -> card.id == cardId }
        allCards = filteredPairs.map { it.first }
        allTokens = filteredPairs.map { it.second }
        cardsMap = cardsMap - cardId
        val deck = currentDeck
        if (deck != null && Deck.isBookmarkDeck(deck.id)) {
            bookmarkSnapshotStore?.removeCard(deck.id, cardId)
            bookmarkSnapshotStore?.markBookmarkChanged(deck.id)
        }
        val isRandomDeck = deck?.id?.startsWith("random_") == true
        val parts = if (deck != null) calculatePartsForDeck(deck, allCards, isRandomDeck) else emptyList()
        val updatedHasNextPart = if (hasCrossedPastDayBoundary()) {
            false
        } else if (deck != null) {
            currentPartIndex + 1 < parts.size
        } else {
            _uiState.value.hasNextPart
        }
        val updatedNextPartIndex = if (deck != null && !isRandomDeck) {
            findNextActivePartIndex(parts, currentPartIndex) ?: (currentPartIndex + 1)
        } else {
            _uiState.value.nextPartIndex
        }

        _uiState.update { state ->
            val updatedSubjectCards = state.subjectCards.filter { it.id != cardId }
            val updatedSearchResults = state.searchResults.filter { it.id != cardId }
            state.copy(
                subjectCards = updatedSubjectCards,
                searchResults = updatedSearchResults,
                totalInPart = totalInPart,
                completedCount = completedCount,
                roundTotalCount = roundTotalCount,
                roundCompletedCount = roundCompletedCount,
                queueSize = queueCardIds.size,
                retryCount = retryCardIds.size,
                hasNextPart = updatedHasNextPart,
                nextPartIndex = updatedNextPartIndex,
                carriedOverCount = carriedOverCardIds.size,
            )
        }

        if (isCurrentCard) {
            advanceToNextCard()
        } else {
            val nextToken = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
            val (nextCard, nextDirection) = resolveTokenState(nextToken)
            _uiState.update {
                it.copy(
                    nextCard = nextCard,
                    nextStudyDirection = nextDirection,
                )
            }
            saveCurrentSession(isCompleted = _uiState.value.isPartCompleted)
        }

        viewModelScope.launch {
            repository.deleteCard(cardId)
        }
    }

    fun deleteCurrentCard() {
        val card = _uiState.value.currentCard ?: return
        deleteCard(card.id)
    }

    fun restartPart() {
        val deck = currentDeck ?: return
        if (hasCrossedPastDayBoundary()) {
            loadDeckAndPart(deck.id, 0)
            return
        }
        val isAnyRandomMode = deck.id.startsWith("random_")
        val parts = calculatePartsForDeck(deck, allCards, isAnyRandomMode)
        val currentPart = parts.getOrNull(currentPartIndex) ?: return
        val hasNextPart = currentPartIndex + 1 < parts.size

        val rawPartTokens = if (isAnyRandomMode) {
            allTokens
        } else {
            allTokens.subList(
                currentPart.startIndex.coerceAtMost(allTokens.size),
                currentPart.endIndex.coerceAtMost(allTokens.size),
            )
        }
        val activePartTokens = rawPartTokens.filter { token ->
            resolveCardForToken(token)?.isSnoozed == false
        }

        totalInPart = activePartTokens.size
        queueCardIds.clear()
        retryCardIds.clear()
        cardSequenceIndex = 0
        isRetryRound = false
        carriedOverCardIds = emptyList()
        val nextActivePartIdx = if (isAnyRandomMode) null else findNextActivePartIndex(parts, currentPartIndex)
        val effectiveNextPartIndex = nextActivePartIdx ?: (currentPartIndex + 1)

        val tokens = if (deck.shuffleMode) {
            activePartTokens.shuffled()
        } else {
            activePartTokens
        }
        queueCardIds.addAll(tokens)
        completedCount = 0
        roundTotalCount = queueCardIds.size
        roundCompletedCount = 0

        val firstToken = queueCardIds.firstOrNull()
        val (firstCard, firstDirection) = resolveTokenState(firstToken)
        val nextToken = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
        val (nextCard, nextDirection) = resolveTokenState(nextToken)

        _uiState.update {
            it.copy(
                currentCard = firstCard,
                nextCard = nextCard,
                currentStudyDirection = firstDirection,
                nextStudyDirection = nextDirection,
                isFlipped = false,
                queueSize = queueCardIds.size,
                totalInPart = totalInPart,
                completedCount = 0,
                roundTotalCount = roundTotalCount,
                roundCompletedCount = 0,
                retryCount = 0,
                isPartCompleted = firstCard == null,
                hasNextPart = hasNextPart,
                nextPartIndex = effectiveNextPartIndex,
                carriedOverCount = 0,
                cardSequenceIndex = 0,
            )
        }

        saveCurrentSession(isCompleted = firstCard == null)
        cardShownAt = clock()
    }

    fun continueRandomStudy() {
        val deck = currentDeck ?: return
        loadDeckAndPart(deck.id, 0)
    }

    fun onVolumeKey(isUp: Boolean): Boolean {
        val state = _uiState.value
        if (state.currentCard == null || state.isPartCompleted) return false

        return if (!state.isFlipped) {
            // Front face: Volume Up and Down both flip to back
            flipCard()
            true
        } else {
            // Back face: Volume Down = Done (Right swipe), Volume Up = Retry (Left swipe)
            if (isUp) {
                markRetry()
            } else {
                markDone()
            }
            true
        }
    }

    private fun calculatePartsForDeck(deck: Deck, cards: List<Card>, isRandom: Boolean): List<DeckPart> =
        if (isRandom) {
            listOf(
                DeckPart(
                    partIndex = 0,
                    partNumber = 1,
                    startIndex = 0,
                    endIndex = cards.size,
                    count = cards.size,
                ),
            )
        } else {
            deck.calculateParts(cards.size)
        }

    private fun resolveCardForToken(token: String): Card? =
        cardsMap[StudySession.extractCardId(token)]

    private fun resolveDirectionForToken(token: String): StudyDirection {
        val (cardId, explicitDir) = StudySession.decodeQueueEntry(token)
        return explicitDir
            ?: cardDirectionsMap[cardId]
            ?: currentDeck?.studyDirection
            ?: StudyDirection.TERM_TO_DESCRIPTION
    }

    private fun resolveTokenState(token: String?): Pair<Card?, StudyDirection> {
        val defaultDir = currentDeck?.studyDirection ?: StudyDirection.TERM_TO_DESCRIPTION
        if (token == null) return null to defaultDir
        return resolveCardForToken(token) to resolveDirectionForToken(token)
    }

    private fun removeHeadToken(expectedCardId: String): String? {
        val head = queueCardIds.firstOrNull()
        if (head != null && StudySession.extractCardId(head) == expectedCardId) {
            return queueCardIds.removeAt(0)
        }
        val idx = queueCardIds.indexOfFirst { StudySession.extractCardId(it) == expectedCardId }
        return if (idx >= 0) queueCardIds.removeAt(idx) else null
    }

    private fun removeOccurrencesForCard(cardId: String): Pair<Int, Int> {
        var removedFromQueue = 0
        val qIter = queueCardIds.iterator()
        while (qIter.hasNext()) {
            if (StudySession.extractCardId(qIter.next()) == cardId) {
                qIter.remove()
                removedFromQueue++
            }
        }
        var removedFromRetry = 0
        val rIter = retryCardIds.iterator()
        while (rIter.hasNext()) {
            if (StudySession.extractCardId(rIter.next()) == cardId) {
                rIter.remove()
                removedFromRetry++
            }
        }
        return removedFromQueue to (removedFromQueue + removedFromRetry)
    }

    private fun normalizeSavedPastDayToken(token: String, partTokens: List<String>): String {
        if (StudySession.decodeQueueEntry(token).second != null) return token
        return partTokens.firstOrNull { StudySession.extractCardId(it) == token } ?: token
    }

    private fun extractActiveTokensForPart(parts: List<DeckPart>, partIndex: Int): List<String> {
        val part = parts.getOrNull(partIndex) ?: return emptyList()
        val raw = if (part.startIndex < allTokens.size) {
            allTokens.subList(part.startIndex, part.endIndex.coerceAtMost(allTokens.size))
        } else {
            emptyList()
        }
        return raw.filter { token -> resolveCardForToken(token)?.isSnoozed == false }
    }

    private fun findNextActivePartIndex(parts: List<DeckPart>, afterPartIndex: Int): Int? =
        ((afterPartIndex + 1) until parts.size).firstOrNull { idx ->
            extractActiveTokensForPart(parts, idx).isNotEmpty()
        }

    private fun advanceToNextCard() {
        cardSequenceIndex++
        // If current queue is empty but retry queue has cards, start retry round
        val rolledOverToRetryRound = queueCardIds.isEmpty() && retryCardIds.isNotEmpty()
        if (rolledOverToRetryRound) {
            queueCardIds.addAll(retryCardIds)
            retryCardIds.clear()
            isRetryRound = true
        }

        val deck = currentDeck
        val isRandomDeck = deck?.id?.startsWith("random_") == true
        val parts = if (deck != null) calculatePartsForDeck(deck, allCards, isRandomDeck) else emptyList()
        val nextActivePartIndex = if (deck != null && !isRandomDeck) {
            findNextActivePartIndex(parts, currentPartIndex)
        } else {
            null
        }
        val remainingRetryTokens = (queueCardIds + retryCardIds).distinct()
        val crossedDay = hasCrossedPastDayBoundary()
        // Wait until the current round finishes (rolledOverToRetryRound) before carrying <= 4 retries
        // over to the next part, instead of cutting off an active retry round mid-way.
        val shouldCarryOver = deck != null &&
            !isRandomDeck &&
            !crossedDay &&
            deck.autoContinue &&
            rolledOverToRetryRound &&
            nextActivePartIndex != null &&
            remainingRetryTokens.size in 1..CARRY_OVER_RETRY_THRESHOLD

        if (shouldCarryOver) {
            val activeDeck = deck!!
            val targetNextPartIndex = nextActivePartIndex!!
            val nextPartTokens = extractActiveTokensForPart(parts, targetNextPartIndex)
            val nextBaseTokens = if (activeDeck.shuffleMode) {
                nextPartTokens.shuffled()
            } else {
                nextPartTokens
            }
            val nextQueueTokens = interleaveCarriedOverCards(nextBaseTokens, remainingRetryTokens)
            queueCardIds.clear()
            retryCardIds.clear()
            carriedOverCardIds = emptyList()
            isRetryRound = false
            savedCompletedParts = savedCompletedParts + currentPartIndex
            val handoffSession = StudySession(
                deckId = activeDeck.id,
                partIndex = targetNextPartIndex,
                currentCardIndex = 0,
                queueCardIds = nextQueueTokens,
                retryCardIds = emptyList(),
                isCompleted = false,
                lastStudiedAt = clock(),
                completedPartIndices = savedCompletedParts,
                studyDirection = StudyDirection.canonicalSessionDirection(
                    activeDeck.id,
                    activeDeck.studyDirection,
                ),
                isRetryRound = false,
                carriedOverCardIds = remainingRetryTokens,
                roundTotalCount = nextQueueTokens.size,
                roundCompletedCount = 0,
            )
            completePartAndPersistSession(handoffSession, targetNextPartIndex)
            return
        }

        if (rolledOverToRetryRound && queueCardIds.isNotEmpty()) {
            roundCompletedCount = 0
            roundTotalCount = queueCardIds.size
        }

        val isFinished = queueCardIds.isEmpty()
        val nextToken = queueCardIds.firstOrNull()
        val (nextCard, nextDirection) = resolveTokenState(nextToken)
        val subsequentToken = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
        val (subsequentCard, subsequentDirection) = resolveTokenState(subsequentToken)

        if (isFinished) {
            if (deck == null || isRandomDeck) {
                _uiState.update {
                    it.copy(
                        currentCard = null,
                        nextCard = null,
                        isFlipped = false,
                        queueSize = 0,
                        completedCount = completedCount,
                        roundTotalCount = roundTotalCount,
                        roundCompletedCount = roundCompletedCount,
                        retryCount = 0,
                        isPartCompleted = true,
                        hasNextPart = if (crossedDay) false else it.hasNextPart,
                        cardSequenceIndex = cardSequenceIndex,
                    )
                }
                return
            }
            if (crossedDay) {
                completeCrossDayPastDayWithoutSaving(deck)
                return
            }
            val session = buildSessionSnapshot(deck, isCompleted = true)
            completePartAndPersistSession(session, nextActivePartIndex ?: (currentPartIndex + 1))
        } else {
            _uiState.update {
                it.copy(
                    currentCard = nextCard,
                    nextCard = subsequentCard,
                    currentStudyDirection = nextDirection,
                    nextStudyDirection = subsequentDirection,
                    isFlipped = false,
                    queueSize = queueCardIds.size,
                    completedCount = completedCount,
                    roundTotalCount = roundTotalCount,
                    roundCompletedCount = roundCompletedCount,
                    retryCount = retryCardIds.size,
                    carriedOverCount = carriedOverCardIds.size,
                    hasNextPart = if (crossedDay) false else it.hasNextPart,
                    isPartCompleted = false,
                    cardSequenceIndex = cardSequenceIndex,
                )
            }
            cardShownAt = clock()
            saveCurrentSession(isCompleted = false)
        }
    }

    private fun hasCrossedPastDayBoundary(nowMillis: Long = clock()): Boolean {
        val startDate = sessionLogicalDate ?: return false
        return LogicalDayBoundary.logicalDateOf(nowMillis) != startDate
    }

    private fun scheduleDeleteCrossDaySession(deck: Deck) {
        if (hasClearedCrossDaySession || !Deck.isPastDayDeck(deck.id)) return
        hasClearedCrossDaySession = true
        val canonicalDir = StudyDirection.canonicalSessionDirection(deck.id, deck.studyDirection)
        viewModelScope.launch {
            sessionMutex.withLock {
                repository.deleteSession(deck.id, canonicalDir)
            }
        }
    }

    private fun completeCrossDayPastDayWithoutSaving(deck: Deck) {
        _uiState.update {
            it.copy(
                currentCard = null,
                nextCard = null,
                isFlipped = false,
                queueSize = 0,
                completedCount = completedCount,
                roundTotalCount = roundTotalCount,
                roundCompletedCount = roundCompletedCount,
                retryCount = 0,
                isPartCompleted = false,
                hasNextPart = false,
                cardSequenceIndex = cardSequenceIndex,
            )
        }
        val needsDelete = !hasClearedCrossDaySession && Deck.isPastDayDeck(deck.id)
        hasClearedCrossDaySession = true
        val canonicalDir = StudyDirection.canonicalSessionDirection(deck.id, deck.studyDirection)
        viewModelScope.launch {
            if (needsDelete) {
                sessionMutex.withLock {
                    repository.deleteSession(deck.id, canonicalDir)
                }
            }
            _uiState.update { it.copy(isPartCompleted = true, hasNextPart = false) }
        }
    }

    private fun completePartAndPersistSession(session: StudySession, targetNextPartIndex: Int) {
        // autoContinue遷移時にviewModelScopeが破棄されても完了保存が落ちないよう保存完了後に完了状態を発火する
        _uiState.update {
            it.copy(
                currentCard = null,
                nextCard = null,
                isFlipped = false,
                queueSize = 0,
                completedCount = completedCount,
                roundTotalCount = roundTotalCount,
                roundCompletedCount = roundCompletedCount,
                retryCount = 0,
                isPartCompleted = false,
                nextPartIndex = targetNextPartIndex,
                cardSequenceIndex = cardSequenceIndex,
            )
        }
        val isBookmarkDeck = Deck.isBookmarkDeck(session.deckId)
        val persistJob = viewModelScope.launch {
            withContext(NonCancellable) {
                sessionMutex.withLock {
                    repository.saveSession(session)
                }
                _uiState.update { it.copy(isPartCompleted = true) }
            }
        }
        if (isBookmarkDeck) {
            bookmarkSnapshotStore?.trackWrite(session.deckId, persistJob)
        }
    }

    private fun buildSessionSnapshot(deck: Deck, isCompleted: Boolean): StudySession {
        val newCompletedParts = if (isCompleted) {
            savedCompletedParts + currentPartIndex
        } else {
            savedCompletedParts - currentPartIndex
        }
        savedCompletedParts = newCompletedParts
        return StudySession(
            deckId = deck.id,
            partIndex = currentPartIndex,
            currentCardIndex = completedCount,
            queueCardIds = queueCardIds.toList(),
            retryCardIds = retryCardIds.toList(),
            isCompleted = isCompleted,
            lastStudiedAt = clock(),
            completedPartIndices = newCompletedParts,
            studyDirection = StudyDirection.canonicalSessionDirection(deck.id, deck.studyDirection),
            isRetryRound = isRetryRound,
            carriedOverCardIds = carriedOverCardIds,
            roundTotalCount = if (isCompleted) null else roundTotalCount,
            roundCompletedCount = if (isCompleted) null else roundCompletedCount,
        )
    }

    private fun saveCurrentSession(isCompleted: Boolean) {
        val deck = currentDeck ?: return
        if (deck.id.startsWith("random_")) return
        if (hasCrossedPastDayBoundary()) {
            scheduleDeleteCrossDaySession(deck)
            return
        }

        val session = buildSessionSnapshot(deck, isCompleted = isCompleted)
        val isBookmarkDeck = Deck.isBookmarkDeck(deck.id)
        val saveJob = viewModelScope.launch {
            withContext(NonCancellable) {
                sessionMutex.withLock {
                    repository.saveSession(session)
                }
            }
        }
        if (isBookmarkDeck) {
            bookmarkSnapshotStore?.trackWrite(deck.id, saveJob)
        }
    }

    companion object {
        const val CARRY_OVER_RETRY_THRESHOLD = 4

        fun interleaveCarriedOverCards(
            baseCardIds: List<String>,
            carriedOverIds: List<String>,
        ): List<String> {
            if (carriedOverIds.isEmpty()) return baseCardIds
            if (baseCardIds.isEmpty()) return carriedOverIds

            val insertionMap = mutableMapOf<Int, MutableList<String>>()
            val baseSize = baseCardIds.size
            val carriedSize = carriedOverIds.size
            for (i in carriedOverIds.indices) {
                val insertAfter = if (baseSize >= carriedSize + 1) {
                    ((i + 1) * baseSize) / (carriedSize + 1)
                } else {
                    (i + 1).coerceAtMost(baseSize)
                }
                insertionMap.getOrPut(insertAfter) { mutableListOf() }.add(carriedOverIds[i])
            }

            return buildList(baseSize + carriedSize) {
                baseCardIds.forEachIndexed { index, id ->
                    add(id)
                    insertionMap[index + 1]?.let { addAll(it) }
                }
            }
        }
    }
}
