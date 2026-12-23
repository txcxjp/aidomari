package com.aidomari.app.ui.study

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.debug.SugorokuSpeedProvider
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class StudyViewModel(
    private val repository: WordsRepository,
    private val sugorokuDebugPreferences: SugorokuSpeedProvider? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(StudyUiState())
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()

    private val sessionMutex = Mutex()
    private var cardShownAt: Long = clock()

    private var currentDeck: Deck? = null
    private var settingsTargetDeck: Deck? = null
    private var allCards: List<Card> = emptyList()
    private var cardsMap: Map<String, Card> = emptyMap()

    private val queueCardIds = mutableListOf<String>()
    private val retryCardIds = mutableListOf<String>()
    private var currentPartIndex: Int = 0
    private var totalInPart: Int = 0
    private var completedCount: Int = 0
    private var savedCompletedParts: Set<Int> = emptySet()
    private var cardSequenceIndex: Int = 0
    private var loadedKey: Pair<String, Int>? = null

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
            val isPastDayMode = pastDayInfo != null && clock() >= 0L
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
                    val baseDeck = repository.getDeckById(actualDeckId)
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
            val cards = when {
                isBookmarkMode -> {
                    repository.getBookmarkedCardsBySubject(deck.subjectId).first()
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
                    val rawDeckCards = if (isOnlyLearned) {
                        repository.getLearnedCardsByDeckSync(actualDeckId)
                    } else {
                        repository.getCardsByDeckSync(actualDeckId)
                    }
                    val deckCards = rawDeckCards.filterNot { it.isSnoozed }
                    val shuffled = deckCards.shuffled()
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
                    if (questionCount > 0 && questionCount < shuffled.size) {
                        shuffled.take(questionCount)
                    } else {
                        shuffled
                    }
                }
                isPastDayMode -> {
                    val (type, subjectId) = pastDayInfo!!
                    repository.getCardsForPastDayDeckSync(subjectId, type)
                }
                else -> {
                    repository.getCardsByDeckSync(deckId)
                }
            }
            allCards = cards
            cardsMap = cards.associateBy { it.id }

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
                        isPartCompleted = true,
                        hasNextPart = false,
                        isRandomMode = isAnyRandomMode,
                        isDeckNotFound = false,
                    )
                }
                return@launch
            }

            val rawPartCards = if (isAnyRandomMode) {
                cards
            } else {
                cards.subList(
                    currentPart.startIndex.coerceAtMost(cards.size),
                    currentPart.endIndex.coerceAtMost(cards.size),
                )
            }
            val rawPartCardIds = rawPartCards.map { it.id }.toSet()
            val activePartCards = rawPartCards.filterNot { it.isSnoozed }
            val activePartCardIds = activePartCards.map { it.id }.toSet()

            if (activePartCards.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        deck = deck,
                        subject = currentSubject,
                        partIndex = partIndex,
                        currentCard = null,
                        isPartCompleted = true,
                        hasNextPart = hasNextPart,
                        subjectCards = subjectCards,
                        isRandomMode = isAnyRandomMode,
                        isDeckNotFound = false,
                    )
                }
                return@launch
            }

            totalInPart = activePartCards.size
            val partCards = activePartCards

            // Check if there is an existing non-completed session
            val rawSavedSession = if (isAnyRandomMode) null else repository.getSession(deckId)
            val isStalePastDaySession = isPastDayMode &&
                rawSavedSession != null &&
                !PastDayDecksCalculator.isSameLocalDay(rawSavedSession.lastStudiedAt)
            if (isStalePastDaySession) {
                sessionMutex.withLock {
                    repository.deleteSession(deckId)
                }
            }
            val savedSession = if (isStalePastDaySession) null else rawSavedSession
            savedCompletedParts = savedSession?.completedPartIndices ?: emptySet()
            val canResume = savedSession != null &&
                savedSession.partIndex == partIndex &&
                !savedSession.isCompleted &&
                (savedSession.queueCardIds.isNotEmpty() || savedSession.retryCardIds.isNotEmpty())

            queueCardIds.clear()
            retryCardIds.clear()
            cardSequenceIndex = 0

            val rawSavedIds = if (canResume) {
                savedSession!!.queueCardIds + savedSession.retryCardIds
            } else {
                emptyList()
            }
            // 分割サイズ変更や並び変化で保存時とパート境界がずれた場合は再開を破棄する
            val hasOutOfPartCard = rawSavedIds.any { id -> cardsMap.containsKey(id) && !rawPartCardIds.contains(id) }
            val hasPartBoundaryMismatch = canResume && hasOutOfPartCard
            if (hasPartBoundaryMismatch) {
                savedCompletedParts = emptySet()
                sessionMutex.withLock {
                    repository.deleteSession(deckId)
                }
            }

            val validQueue = if (canResume && !hasPartBoundaryMismatch) {
                savedSession!!.queueCardIds.filter { it in activePartCardIds }
            } else {
                emptyList()
            }
            val validRetry = if (canResume && !hasPartBoundaryMismatch) {
                savedSession!!.retryCardIds.filter { it in activePartCardIds }
            } else {
                emptyList()
            }
            val distinctRemainingCount = (validQueue + validRetry).toSet().size
            val hasValidResumeCards = validQueue.isNotEmpty() || validRetry.isNotEmpty()
            // カード追加・スヌーズ解除・新規ブックマークで対象が増えた場合も新規開始して取りこぼしを防ぐ
            val hasUnaccountedActiveCards = canResume &&
                (savedSession!!.currentCardIndex + distinctRemainingCount < activePartCards.size)

            if (canResume && !hasPartBoundaryMismatch && hasValidResumeCards && !hasUnaccountedActiveCards) {
                if (validQueue.isEmpty()) {
                    queueCardIds.addAll(validRetry)
                } else {
                    queueCardIds.addAll(validQueue)
                    retryCardIds.addAll(validRetry)
                }
                completedCount = (totalInPart - distinctRemainingCount).coerceAtLeast(0)
            } else {
                val cardIds = if (deck.shuffleMode) {
                    partCards.map { it.id }.shuffled()
                } else {
                    partCards.map { it.id }
                }
                queueCardIds.addAll(cardIds)
                completedCount = 0
            }

            val firstCardId = queueCardIds.firstOrNull()
            val firstCard = firstCardId?.let { cardsMap[it] }
            val nextCardId = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
            val nextCard = nextCardId?.let { cardsMap[it] }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    deck = deck,
                    subject = currentSubject,
                    partIndex = partIndex,
                    currentCard = firstCard,
                    nextCard = nextCard,
                    isFlipped = false,
                    queueSize = queueCardIds.size,
                    totalInPart = totalInPart,
                    completedCount = completedCount,
                    retryCount = retryCardIds.size,
                    isPartCompleted = firstCard == null,
                    hasNextPart = hasNextPart,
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

        queueCardIds.remove(currentCard.id)
        completedCount++

        viewModelScope.launch {
            repository.recordStudyLog(currentCard.id, isCorrect = true)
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

        queueCardIds.remove(currentCard.id)
        retryCardIds.add(currentCard.id)

        viewModelScope.launch {
            repository.recordStudyLog(currentCard.id, isCorrect = false)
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

        queueCardIds.remove(currentCard.id)
        retryCardIds.remove(currentCard.id)
        completedCount++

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

            val wasInQueue = queueCardIds.remove(card.id)
            val wasInRetry = retryCardIds.remove(card.id)
            if (wasInQueue || wasInRetry) {
                totalInPart = (totalInPart - 1).coerceAtLeast(0)
                completedCount = completedCount.coerceAtMost(totalInPart).coerceAtLeast(0)
                if (queueCardIds.isEmpty() && retryCardIds.isNotEmpty()) {
                    queueCardIds.addAll(retryCardIds)
                    retryCardIds.clear()
                }
                val nextCardId = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
                val nextCard = nextCardId?.let { cardsMap[it] }
                _uiState.update { state ->
                    state.copy(
                        nextCard = nextCard,
                        totalInPart = totalInPart,
                        completedCount = completedCount,
                        queueSize = queueCardIds.size,
                        retryCount = retryCardIds.size,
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
        val card = _uiState.value.currentCard ?: return
        toggleCardBookmark(card)
    }

    fun toggleCardBookmark(card: Card) {
        val newBookmarkState = !card.isBookmarked
        val updatedCard = card.copy(isBookmarked = newBookmarkState)

        cardsMap = cardsMap + (card.id to updatedCard)
        _uiState.update { state ->
            val updatedSubjectCards = state.subjectCards.map {
                if (it.id == card.id) updatedCard else it
            }
            val updatedSearchResults = state.searchResults.map {
                if (it.id == card.id) updatedCard else it
            }
            state.copy(
                currentCard = if (state.currentCard?.id == card.id) updatedCard else state.currentCard,
                nextCard = if (state.nextCard?.id == card.id) updatedCard else state.nextCard,
                subjectCards = updatedSubjectCards,
                searchResults = updatedSearchResults,
            )
        }

        viewModelScope.launch {
            repository.setBookmark(card.id, newBookmarkState)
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
        val wasInQueue = queueCardIds.remove(cardId)
        val wasInRetry = retryCardIds.remove(cardId)

        if (wasInQueue || wasInRetry) {
            totalInPart = (totalInPart - 1).coerceAtLeast(0)
            completedCount = completedCount.coerceAtMost(totalInPart).coerceAtLeast(0)
        }

        allCards = allCards.filter { it.id != cardId }
        cardsMap = cardsMap - cardId
        val deck = currentDeck
        val updatedHasNextPart = if (deck != null) {
            val parts = calculatePartsForDeck(deck, allCards, deck.id.startsWith("random_"))
            currentPartIndex + 1 < parts.size
        } else {
            _uiState.value.hasNextPart
        }

        _uiState.update { state ->
            val updatedSubjectCards = state.subjectCards.filter { it.id != cardId }
            val updatedSearchResults = state.searchResults.filter { it.id != cardId }
            state.copy(
                subjectCards = updatedSubjectCards,
                searchResults = updatedSearchResults,
                totalInPart = totalInPart,
                completedCount = completedCount,
                queueSize = queueCardIds.size,
                retryCount = retryCardIds.size,
                hasNextPart = updatedHasNextPart,
            )
        }

        if (isCurrentCard) {
            advanceToNextCard()
        } else {
            val nextCardId = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
            val nextCard = nextCardId?.let { cardsMap[it] }
            _uiState.update { it.copy(nextCard = nextCard) }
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
        val isAnyRandomMode = deck.id.startsWith("random_")
        val parts = calculatePartsForDeck(deck, allCards, isAnyRandomMode)
        val currentPart = parts.getOrNull(currentPartIndex) ?: return
        val hasNextPart = currentPartIndex + 1 < parts.size

        val rawPartCards = if (isAnyRandomMode) {
            allCards
        } else {
            allCards.subList(
                currentPart.startIndex.coerceAtMost(allCards.size),
                currentPart.endIndex.coerceAtMost(allCards.size),
            )
        }
        val activePartCards = rawPartCards.filterNot { it.isSnoozed }

        totalInPart = activePartCards.size
        queueCardIds.clear()
        retryCardIds.clear()
        cardSequenceIndex = 0

        val cardIds = if (deck.shuffleMode) {
            activePartCards.map { it.id }.shuffled()
        } else {
            activePartCards.map { it.id }
        }
        queueCardIds.addAll(cardIds)
        completedCount = 0

        val firstCard = queueCardIds.firstOrNull()?.let { cardsMap[it] }
        val nextCard = (queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull())?.let { cardsMap[it] }

        _uiState.update {
            it.copy(
                currentCard = firstCard,
                nextCard = nextCard,
                isFlipped = false,
                queueSize = queueCardIds.size,
                totalInPart = totalInPart,
                completedCount = 0,
                retryCount = 0,
                isPartCompleted = firstCard == null,
                hasNextPart = hasNextPart,
                cardSequenceIndex = 0,
            )
        }

        saveCurrentSession(isCompleted = false)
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

    private fun advanceToNextCard() {
        cardSequenceIndex++
        // If current queue is empty but retry queue has cards, start retry round
        if (queueCardIds.isEmpty() && retryCardIds.isNotEmpty()) {
            queueCardIds.addAll(retryCardIds)
            retryCardIds.clear()
        }

        val isFinished = queueCardIds.isEmpty()
        val nextCardId = queueCardIds.firstOrNull()
        val nextCard = nextCardId?.let { cardsMap[it] }
        val subsequentCardId = queueCardIds.drop(1).firstOrNull() ?: retryCardIds.firstOrNull()
        val subsequentCard = subsequentCardId?.let { cardsMap[it] }

        if (isFinished) {
            // autoContinue遷移時にviewModelScopeが破棄されても完了保存が落ちないよう保存完了後に完了状態を発火する
            _uiState.update {
                it.copy(
                    currentCard = null,
                    nextCard = null,
                    isFlipped = false,
                    queueSize = 0,
                    completedCount = completedCount,
                    retryCount = 0,
                    isPartCompleted = false,
                    cardSequenceIndex = cardSequenceIndex,
                )
            }
            val deck = currentDeck
            if (deck == null || deck.id.startsWith("random_")) {
                _uiState.update { it.copy(isPartCompleted = true) }
                return
            }
            val session = buildSessionSnapshot(deck, isCompleted = true)
            viewModelScope.launch {
                sessionMutex.withLock {
                    repository.saveSession(session)
                }
                _uiState.update { it.copy(isPartCompleted = true) }
            }
        } else {
            _uiState.update {
                it.copy(
                    currentCard = nextCard,
                    nextCard = subsequentCard,
                    isFlipped = false,
                    queueSize = queueCardIds.size,
                    completedCount = completedCount,
                    retryCount = retryCardIds.size,
                    isPartCompleted = false,
                    cardSequenceIndex = cardSequenceIndex,
                )
            }
            cardShownAt = clock()
            saveCurrentSession(isCompleted = false)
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
            lastStudiedAt = System.currentTimeMillis(),
            completedPartIndices = newCompletedParts,
        )
    }

    private fun saveCurrentSession(isCompleted: Boolean) {
        val deck = currentDeck ?: return
        if (deck.id.startsWith("random_")) return

        val session = buildSessionSnapshot(deck, isCompleted = isCompleted)
        viewModelScope.launch {
            sessionMutex.withLock {
                repository.saveSession(session)
            }
        }
    }
}
