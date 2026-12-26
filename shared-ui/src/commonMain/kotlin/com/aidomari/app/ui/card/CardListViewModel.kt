package com.aidomari.app.ui.card

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class CardListViewModel(
    private val deckId: String,
    private val repository: WordsRepository,
) : ViewModel() {

    private val isBookmarkDeck: Boolean = Deck.isBookmarkDeck(deckId)
    private val _uiState = MutableStateFlow(CardListUiState(isBookmarkDeck = isBookmarkDeck))
    val uiState: StateFlow<CardListUiState> = _uiState.asStateFlow()
    private var loadDataJob: Job? = null

    init {
        loadData()
    }

    fun loadData() {
        loadDataJob?.cancel()
        loadDataJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isBookmarkDeck = isBookmarkDeck) }
            val initialDeck = if (isBookmarkDeck) {
                val subjectId = deckId.removePrefix("bookmark_")
                if (subjectId.isNotEmpty()) {
                    repository.getDeckById(deckId) ?: repository.getOrCreateBookmarkDeck(subjectId)
                } else {
                    null
                }
            } else {
                repository.getDeckById(deckId)
            }
            if (initialDeck == null) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isBookmarkDeck = isBookmarkDeck,
                        deck = null,
                        subject = null,
                        cards = emptyList(),
                        filteredCards = emptyList(),
                        allSubjectCards = emptyList(),
                    )
                }
                return@launch
            }
            val initialSubject = repository.getSubjectById(initialDeck.subjectId)
            val cardsFlow = if (isBookmarkDeck) {
                repository.getBookmarkedCardsBySubject(initialDeck.subjectId)
            } else {
                repository.getCardsByDeck(deckId)
            }
            combine(
                cardsFlow,
                repository.getAllCardsInSubjectFlow(initialDeck.subjectId),
                repository.getAllSubjects(),
            ) { cards, allSubjectCards, subjects ->
                Triple(cards, allSubjectCards, subjects)
            }.collect { (cards, allSubjectCards, subjects) ->
                val resolvedDeck = repository.getDeckById(deckId) ?: initialDeck
                val resolvedSubject = subjects.firstOrNull { it.id == resolvedDeck.subjectId }
                    ?: repository.getSubjectById(resolvedDeck.subjectId)
                    ?: initialSubject
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isBookmarkDeck = isBookmarkDeck,
                        deck = resolvedDeck,
                        subject = resolvedSubject,
                        cards = cards,
                        filteredCards = filterCards(cards, state.searchQuery),
                        allSubjectCards = allSubjectCards,
                    )
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredCards = filterCards(state.cards, query),
            )
        }
    }

    private fun filterCards(cards: List<Card>, query: String): List<Card> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return cards
        return cards.filter { card ->
            card.term.lowercase().contains(trimmed) ||
                card.description.lowercase().contains(trimmed) ||
                card.userQuestion.lowercase().contains(trimmed) ||
                card.userSupplement.lowercase().contains(trimmed)
        }
    }

    fun toggleBookmark(card: Card) {
        val newBookmarkState = !card.isBookmarked
        val resolvedDirection = if (newBookmarkState) {
            _uiState.value.deck?.studyDirection ?: StudyDirection.TERM_TO_DESCRIPTION
        } else {
            null
        }
        val updatedCard = card.copy(
            isBookmarked = newBookmarkState,
            bookmarkedDirection = resolvedDirection,
        )
        updateCardInState(updatedCard)
        viewModelScope.launch {
            repository.setBookmark(card.id, newBookmarkState, resolvedDirection)
        }
    }

    fun saveCard(
        cardId: String?,
        term: String,
        description: String,
        userQuestion: String = "",
        userSupplement: String = "",
    ) {
        val trimmedTerm = term.trim()
        val trimmedDescription = description.trim()
        val trimmedQuestion = userQuestion.trim()
        val trimmedSupplement = userSupplement.trim()

        if (trimmedTerm.isEmpty() || trimmedDescription.isEmpty()) return

        val existingCard = _uiState.value.cards.find { it.id == cardId }
        if (existingCard == null && isBookmarkDeck) return
        val cardToSave = if (existingCard != null) {
            existingCard.copy(
                term = trimmedTerm,
                description = trimmedDescription,
                userQuestion = trimmedQuestion,
                userSupplement = trimmedSupplement,
            )
        } else {
            val nextOrderIndex = (_uiState.value.cards.maxOfOrNull { it.orderIndex } ?: -1) + 1
            Card(
                id = cardId ?: UUID.randomUUID().toString(),
                deckId = deckId,
                term = trimmedTerm,
                description = trimmedDescription,
                userQuestion = trimmedQuestion,
                userSupplement = trimmedSupplement,
                orderIndex = nextOrderIndex,
                createdAt = System.currentTimeMillis(),
            )
        }

        _uiState.update { state ->
            val updatedCards = if (existingCard != null) {
                state.cards.map { if (it.id == cardToSave.id) cardToSave else it }
            } else {
                state.cards + cardToSave
            }
            val updatedAllSubject = if (state.allSubjectCards.any { it.id == cardToSave.id }) {
                state.allSubjectCards.map { if (it.id == cardToSave.id) cardToSave else it }
            } else {
                state.allSubjectCards + cardToSave
            }
            state.copy(
                cards = updatedCards,
                filteredCards = filterCards(updatedCards, state.searchQuery),
                allSubjectCards = updatedAllSubject,
            )
        }

        viewModelScope.launch {
            repository.saveCard(cardToSave)
        }
    }

    fun updateCardNotes(cardId: String, userQuestion: String, userSupplement: String) {
        val targetCard = _uiState.value.cards.find { it.id == cardId }
            ?: _uiState.value.allSubjectCards.find { it.id == cardId }
            ?: return
        val updatedCard = targetCard.copy(
            userQuestion = userQuestion.trim(),
            userSupplement = userSupplement.trim(),
        )
        updateCardInState(updatedCard)
        viewModelScope.launch {
            repository.saveCard(updatedCard)
        }
    }

    fun deleteCard(cardId: String) {
        val updatedCards = _uiState.value.cards.filterNot { it.id == cardId }
        val updatedAllSubject = _uiState.value.allSubjectCards.filterNot { it.id == cardId }
        _uiState.update { state ->
            state.copy(
                cards = updatedCards,
                filteredCards = filterCards(updatedCards, state.searchQuery),
                allSubjectCards = updatedAllSubject,
            )
        }
        viewModelScope.launch {
            repository.deleteCard(cardId)
        }
    }

    fun snoozeCard(card: Card, onSnoozed: (durationLabel: String) -> Unit = {}) {
        viewModelScope.launch {
            val updated = repository.snoozeCard(card.id) ?: return@launch
            val label = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel).durationLabel
            onSnoozed(label)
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
        _uiState.update { state ->
            val updatedCards = when {
                isBookmarkDeck && !updatedCard.isBookmarked ->
                    state.cards.filterNot { it.id == updatedCard.id }
                isBookmarkDeck && updatedCard.isBookmarked && state.cards.none { it.id == updatedCard.id } ->
                    state.cards + updatedCard
                else ->
                    state.cards.map { if (it.id == updatedCard.id) updatedCard else it }
            }
            val updatedAllSubject = state.allSubjectCards.map {
                if (it.id == updatedCard.id) updatedCard else it
            }
            state.copy(
                cards = updatedCards,
                filteredCards = filterCards(updatedCards, state.searchQuery),
                allSubjectCards = updatedAllSubject,
            )
        }
    }
}
