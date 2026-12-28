package com.aidomari.app.ui.deck

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.util.UUID

class DeckViewModel(
    val subjectId: String,
    private val repository: WordsRepository,
) : ViewModel() {

    private val _decksWithParts = MutableStateFlow<List<DeckWithPartsUiModel>>(emptyList())
    val decksWithParts: StateFlow<List<DeckWithPartsUiModel>> = _decksWithParts.asStateFlow()

    private val _bookmarkDeckUiModel = MutableStateFlow<BookmarkDeckUiModel?>(null)
    val bookmarkDeckUiModel: StateFlow<BookmarkDeckUiModel?> = _bookmarkDeckUiModel.asStateFlow()

    private val _pastDayDecks = MutableStateFlow<List<PastDayDeckUiModel>>(emptyList())
    val pastDayDecks: StateFlow<List<PastDayDeckUiModel>> = _pastDayDecks.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Card>>(emptyList())
    val searchResults: StateFlow<List<Card>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _allSubjectCards = MutableStateFlow<List<Card>>(emptyList())
    val allSubjectCards: StateFlow<List<Card>> = _allSubjectCards.asStateFlow()

    private val _learnedCardsInSubject = MutableStateFlow<List<Card>>(emptyList())
    val learnedCardsInSubject: StateFlow<List<Card>> = _learnedCardsInSubject.asStateFlow()

    private val _randomQuestionCount = MutableStateFlow(10)
    val randomQuestionCount: StateFlow<Int> = _randomQuestionCount.asStateFlow()

    private val _isSubjectArchived = MutableStateFlow(false)
    val isSubjectArchived: StateFlow<Boolean> = _isSubjectArchived.asStateFlow()

    private val pastDayRefreshTrigger = MutableStateFlow(0L)
    private val bookmarkRefreshTrigger = MutableStateFlow(0L)

    private val _subject = MutableStateFlow<Subject?>(null)
    val subject: StateFlow<Subject?> = _subject.asStateFlow()

    private var subjectJob: Job? = null
    private var decksJob: Job? = null
    private var bookmarksJob: Job? = null
    private var allSubjectCardsJob: Job? = null
    private var searchJob: Job? = null

    init {
        loadSubjectInfo()
        loadDecks()
        observeBookmarks()
        observePastDayDecks()
        loadAllSubjectCards()
        observeLearnedCards()
    }

    fun loadSubjectInfo() {
        subjectJob?.cancel()
        subjectJob = viewModelScope.launch {
            val initial = repository.getSubjectById(subjectId)
            if (initial != null) {
                _subject.value = initial
                _isSubjectArchived.value = initial.isArchived
            }
            repository.getAllSubjects().collect { subjects ->
                val matched = subjects.firstOrNull { it.id == subjectId }
                    ?: repository.getSubjectById(subjectId)
                if (matched != null || subjects.isNotEmpty()) {
                    _subject.value = matched
                    _isSubjectArchived.value = matched?.isArchived == true
                }
            }
        }
    }

    fun unarchiveSubject(onComplete: () -> Unit = {}) {
        viewModelScope.launch {
            val subject = repository.getSubjectById(subjectId) ?: return@launch
            val updated = subject.copy(isArchived = false)
            repository.saveSubject(updated)
            _subject.value = updated
            _isSubjectArchived.value = false
            onComplete()
        }
    }

    fun loadAllSubjectCards() {
        allSubjectCardsJob?.cancel()
        allSubjectCardsJob = viewModelScope.launch {
            repository.getAllCardsInSubjectFlow(subjectId).collect { cards ->
                _allSubjectCards.value = cards
            }
        }
    }

    fun setRandomQuestionCount(count: Int) {
        _randomQuestionCount.value = count
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            val results = repository.searchCardsInSubject(subjectId, trimmed)
            if (_searchQuery.value.trim() == trimmed) {
                _searchResults.value = results
                _isSearching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
    }

    fun toggleBookmark(card: Card) {
        val newBookmarkState = !card.isBookmarked
        val resolvedDirection = if (newBookmarkState) {
            _decksWithParts.value.find { it.deck.id == card.deckId }?.deck?.studyDirection
                ?: StudyDirection.TERM_TO_DESCRIPTION
        } else {
            null
        }
        val updatedCard = card.copy(
            isBookmarked = newBookmarkState,
            bookmarkedDirection = resolvedDirection,
        )
        _searchResults.value = _searchResults.value.map {
            if (it.id == card.id) updatedCard else it
        }
        _allSubjectCards.value = _allSubjectCards.value.map {
            if (it.id == card.id) updatedCard else it
        }
        viewModelScope.launch {
            repository.setBookmark(card.id, newBookmarkState, resolvedDirection)
        }
    }

    fun updateCardNotes(cardId: String, userQuestion: String, userSupplement: String) {
        val q = userQuestion.trim()
        val s = userSupplement.trim()
        _searchResults.value = _searchResults.value.map {
            if (it.id == cardId) it.copy(userQuestion = q, userSupplement = s) else it
        }
        _allSubjectCards.value = _allSubjectCards.value.map {
            if (it.id == cardId) it.copy(userQuestion = q, userSupplement = s) else it
        }
        viewModelScope.launch {
            val card = repository.getCardById(cardId) ?: return@launch
            repository.saveCard(card.copy(userQuestion = q, userSupplement = s))
        }
    }

    fun snoozeCard(card: Card, onSnoozed: (durationLabel: String) -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.snoozeCard(card.id) ?: return@launch
            val label = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel).durationLabel
            onSnoozed(label)
            _searchResults.value = _searchResults.value.map {
                if (it.id == card.id) updated else it
            }
            _allSubjectCards.value = _allSubjectCards.value.map {
                if (it.id == card.id) updated else it
            }
        }
    }

    fun unsnoozeCard(card: Card, onUnsnoozed: () -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.unsnoozeCard(card.id) ?: return@launch
            onUnsnoozed()
            _searchResults.value = _searchResults.value.map {
                if (it.id == card.id) updated else it
            }
            _allSubjectCards.value = _allSubjectCards.value.map {
                if (it.id == card.id) updated else it
            }
            pastDayRefreshTrigger.value += 1
        }
    }

    fun loadDecks() {
        decksJob?.cancel()
        decksJob = viewModelScope.launch {
            combine(
                repository.getDecksBySubject(subjectId),
                repository.getAllCardsInSubjectFlow(subjectId),
                repository.getAllStudyLogsFlow().onStart { emit(emptyList()) },
                repository.getSessionsBySubjectFlow(subjectId).onStart { emit(emptyList()) },
            ) { decks, _, _, _ ->
                decks
            }.collect { decks ->
                val uiModels = decks.map { deck ->
                    val cards = repository.getCardsByDeckSync(deck.id)
                    val parts = deck.calculateParts(cards.size)
                    val session = repository.getSession(deck.id, deck.studyDirection)
                    val partModels = buildPartModels(deck.id, parts, cards, session)

                    val latestLogs = repository.getLatestLogsForDeckSync(deck.id)
                    val learnedCardCount = latestLogs.count { it.isCorrect }
                    val activeCards = cards.filterNot { it.isSnoozed }
                    val activeCardIds = activeCards.map { it.id }.toSet()
                    val activeStudiedCardCount = latestLogs.count { activeCardIds.contains(it.cardId) }
                    val activeLearnedCardCount = latestLogs.count { it.isCorrect && activeCardIds.contains(it.cardId) }

                    DeckWithPartsUiModel(
                        deck = deck,
                        parts = partModels,
                        totalCardCount = cards.size,
                        learnedCardCount = learnedCardCount,
                        studiedCardCount = latestLogs.size,
                        activeCardCount = activeCards.size,
                        activeStudiedCardCount = activeStudiedCardCount,
                        activeLearnedCardCount = activeLearnedCardCount,
                    )
                }
                _decksWithParts.value = uiModels
            }
        }
    }

    private fun observeLearnedCards() {
        viewModelScope.launch {
            repository.getLearnedCardsBySubject(subjectId).collect { cards ->
                _learnedCardsInSubject.value = cards
            }
        }
    }

    private fun observeBookmarks() {
        bookmarksJob?.cancel()
        bookmarksJob = viewModelScope.launch {
            val deckChanges = combine(
                repository.getDecksBySubject(subjectId).onStart { emit(emptyList()) },
                repository.getDeckFlow("bookmark_$subjectId").onStart { emit(null) },
                bookmarkRefreshTrigger,
            ) { decks, _, _ -> decks }

            combine(
                repository.getBookmarkedCardsBySubject(subjectId),
                repository.getSessionFlow("bookmark_$subjectId", StudyDirection.TERM_TO_DESCRIPTION),
                deckChanges,
                repository.getAllStudyLogsFlow().onStart { emit(emptyList()) },
            ) { bookmarkedCards, session, decks, _ ->
                Triple(bookmarkedCards, session, decks)
            }.collect { (bookmarkedCards, session, decks) ->
                if (bookmarkedCards.isEmpty()) {
                    _bookmarkDeckUiModel.value = null
                    // ブックマークが0件になったら不要セッションを掃除（空書き込みでReactiveループしないよう存在時のみ削除）
                    val bookmarkDeckId = "bookmark_$subjectId"
                    if (session != null ||
                        repository.getSession(bookmarkDeckId, StudyDirection.TERM_TO_DESCRIPTION) != null
                    ) {
                        repository.deleteSession(bookmarkDeckId)
                    }
                } else {
                    val decksById = decks.associateBy { it.id }
                    val bookmarkDeck = repository.getOrCreateBookmarkDeck(subjectId)
                    val parts = bookmarkDeck.calculateParts(bookmarkedCards.size)
                    val partModels = buildPartModels(bookmarkDeck.id, parts, bookmarkedCards, session)
                    val activeCards = bookmarkedCards.filterNot { it.isSnoozed }
                    var learnedCardCount = 0
                    var activeLearnedCardCount = 0
                    for (card in bookmarkedCards) {
                        val fallbackDir = decksById[card.deckId]?.studyDirection
                            ?: StudyDirection.TERM_TO_DESCRIPTION
                        val targetDir = card.effectiveBookmarkedDirection(fallbackDir)
                        val isCorrect = repository.getLatestLogForCard(card.id, targetDir)?.isCorrect == true
                        if (isCorrect) {
                            learnedCardCount++
                            if (!card.isSnoozed) {
                                activeLearnedCardCount++
                            }
                        }
                    }
                    _bookmarkDeckUiModel.value = BookmarkDeckUiModel(
                        deck = bookmarkDeck,
                        parts = partModels,
                        totalCount = bookmarkedCards.size,
                        learnedCardCount = learnedCardCount,
                        activeCount = activeCards.size,
                        activeLearnedCardCount = activeLearnedCardCount,
                    )
                }
            }
        }
    }

    private fun observePastDayDecks() {
        viewModelScope.launch {
            val sessionSignals = PastDayDeckType.entries.map { type ->
                repository.getSessionFlow("${type.idPrefix}$subjectId", StudyDirection.TERM_TO_DESCRIPTION)
                    .map { }
            }
            val sessionTriggerFlow = merge(*sessionSignals.toTypedArray())
                .onStart { emit(Unit) }

            combine(
                repository.getPastDayCardsBySubject(subjectId),
                sessionTriggerFlow,
                repository.getPastDayDecksFlow(subjectId).onStart { emit(emptyList()) },
                repository.getAllCardsInSubjectFlow(subjectId).onStart { emit(emptyList()) },
                pastDayRefreshTrigger,
            ) { groups, _, _, subjectCards, _ ->
                groups to subjectCards.associateBy { it.id }
            }.collect { (groups, latestCardsById) ->
                val today = LogicalDayBoundary.logicalToday()
                val order = listOf(
                    PastDayDeckType.YESTERDAY,
                    PastDayDeckType.WEEK,
                    PastDayDeckType.TWO_WEEKS,
                    PastDayDeckType.THREE_WEEKS,
                    PastDayDeckType.MONTH,
                )
                val uiModels = order.mapNotNull { type ->
                    val group = groups[type] ?: return@mapNotNull null
                    val activeEntries = group.entries.filterNot { entry ->
                        latestCardsById[entry.card.id]?.isSnoozed ?: entry.card.isSnoozed
                    }
                    if (activeEntries.isEmpty()) return@mapNotNull null
                    val activeCards = activeEntries.map { it.card }

                    val deck = repository.getOrCreatePastDayDeck(subjectId, group.type)
                    val parts = deck.calculateParts(activeCards.size)
                    // 仮想デッキIDは日替わりで固定のため、前日以前のセッションは引き継がない
                    val session = repository.getSession(deck.id, StudyDirection.TERM_TO_DESCRIPTION)?.takeIf {
                        PastDayDecksCalculator.isSameLocalDay(it.lastStudiedAt, today = today)
                    }
                    val cardTokens = activeEntries.map { entry ->
                        StudySession.encodeQueueEntry(entry.card.id, entry.studyDirection)
                    }
                    val partModels = buildPartModels(
                        deckId = deck.id,
                        parts = parts,
                        cards = activeCards,
                        session = session,
                        cardTokens = cardTokens,
                    )
                    // 当日の復習進捗（セッション完了パート＋進行中パートの解答数）を基準にする
                    val learnedCardCount = partModels.sumOf { partModel ->
                        val partCount = partModel.activeCount
                        when {
                            partModel.isCompleted -> partCount
                            partModel.session != null -> partModel.session.currentCardIndex.coerceIn(0, partCount)
                            else -> 0
                        }
                    }.coerceIn(0, activeCards.size)
                    PastDayDeckUiModel(
                        type = group.type,
                        deck = deck,
                        parts = partModels,
                        totalCount = activeCards.size,
                        learnedCardCount = learnedCardCount,
                        targetDateDescription = null,
                    )
                }
                _pastDayDecks.value = uiModels
            }
        }
    }

    fun createDeck(
        name: String,
        splitSize: Int = Deck.DEFAULT_SPLIT_SIZE,
        autoContinue: Boolean = Deck.DEFAULT_AUTO_CONTINUE,
        shuffleMode: Boolean = false,
        studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        autoSpeak: Boolean = false,
        speechRate: Float = 1.0f,
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val newDeck = Deck(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                name = name.trim(),
                splitSize = splitSize,
                autoContinue = autoContinue,
                shuffleMode = shuffleMode,
                studyDirection = studyDirection,
                autoSpeak = autoSpeak,
                speechRate = speechRate,
                sortOrder = _decksWithParts.value.size,
            )
            repository.saveDeck(newDeck)
        }
    }

    private fun buildPartModels(
        deckId: String,
        parts: List<DeckPart>,
        cards: List<Card>,
        session: StudySession?,
        cardTokens: List<String> = cards.map { it.id },
    ): List<DeckPartWithSession> {
        val completedParts = session?.completedPartIndices ?: emptySet()
        val cardsById = cards.associateBy { it.id }
        return parts.map { part ->
            // 完了済みパートを再度開始して未完了セッションが保存された場合、「再開」を優先する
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

    fun updateDeck(deck: Deck) {
        viewModelScope.launch {
            val previousDeck = repository.getDeckById(deck.id)
            repository.saveDeck(deck)
            if (previousDeck != null && previousDeck.splitSize != deck.splitSize) {
                repository.deleteSession(deck.id)
            }
            if (PastDayDeckType.fromDeckId(deck.id) != null) {
                pastDayRefreshTrigger.value += 1
            }
            if (Deck.isBookmarkDeck(deck.id)) {
                bookmarkRefreshTrigger.value += 1
            }
        }
    }

    fun toggleShuffle(deckId: String) {
        val current = _decksWithParts.value.find { it.deck.id == deckId }?.deck ?: return
        updateDeck(current.copy(shuffleMode = !current.shuffleMode))
    }

    fun toggleAutoSpeak(deckId: String) {
        val current = _decksWithParts.value.find { it.deck.id == deckId }?.deck ?: return
        updateDeck(current.copy(autoSpeak = !current.autoSpeak))
    }

    fun toggleStudyDirection(deckId: String) {
        val current = _decksWithParts.value.find { it.deck.id == deckId }?.deck ?: return
        updateDeck(current.copy(studyDirection = current.studyDirection.toggled()))
    }

    fun deleteDeck(deckId: String) {
        viewModelScope.launch {
            repository.deleteDeck(deckId)
            _allSubjectCards.value = repository.getAllCardsInSubject(subjectId)
            val activeQuery = _searchQuery.value.trim()
            if (activeQuery.isNotBlank()) {
                val results = repository.searchCardsInSubject(subjectId, activeQuery)
                if (_searchQuery.value.trim() == activeQuery) {
                    _searchResults.value = results
                }
            }
        }
    }
}
