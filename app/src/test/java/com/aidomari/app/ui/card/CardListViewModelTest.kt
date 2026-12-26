package com.aidomari.app.ui.card

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CardListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeCardRepository
    private lateinit var viewModel: CardListViewModel

    private val testDeck = Deck(
        id = "deck-1",
        subjectId = "sub-1",
        name = "TOEIC頻出",
        splitSize = 50,
    )

    private val card1 = Card(
        id = "c1",
        deckId = "deck-1",
        term = "apple",
        description = "りんご",
        userQuestion = "赤い果物は？",
        userSupplement = "青森名産",
        isBookmarked = false,
    )

    private val card2 = Card(
        id = "c2",
        deckId = "deck-1",
        term = "banana",
        description = "バナナ",
        isBookmarked = true,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeCardRepository(
            deck = testDeck,
            initialCards = listOf(card1, card2),
        )
        viewModel = CardListViewModel(
            deckId = "deck-1",
            repository = fakeRepository,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadData_populatesCardsAndDeck() = runTest {
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNotNull(state.deck)
        assertEquals("TOEIC頻出", state.deck?.name)
        assertEquals(2, state.cards.size)
        assertEquals(2, state.filteredCards.size)
    }

    @Test
    fun onSearchQueryChanged_filtersCardsByTermDescriptionAndNotes() = runTest {
        advanceUntilIdle()

        // Filter by term
        viewModel.onSearchQueryChanged("apple")
        assertEquals(1, viewModel.uiState.value.filteredCards.size)
        assertEquals("apple", viewModel.uiState.value.filteredCards[0].term)

        // Filter by description
        viewModel.onSearchQueryChanged("バナナ")
        assertEquals(1, viewModel.uiState.value.filteredCards.size)
        assertEquals("banana", viewModel.uiState.value.filteredCards[0].term)

        // Filter by supplement note
        viewModel.onSearchQueryChanged("青森")
        assertEquals(1, viewModel.uiState.value.filteredCards.size)
        assertEquals("apple", viewModel.uiState.value.filteredCards[0].term)

        // Clear filter
        viewModel.onSearchQueryChanged("")
        assertEquals(2, viewModel.uiState.value.filteredCards.size)
    }

    @Test
    fun toggleBookmark_updatesCardAndCallsRepository() = runTest {
        advanceUntilIdle()

        viewModel.toggleBookmark(card1)
        advanceUntilIdle()

        val updatedCard1 = viewModel.uiState.value.cards.find { it.id == "c1" }
        assertNotNull(updatedCard1)
        assertTrue(updatedCard1!!.isBookmarked)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertNotNull(repoCard)
        assertTrue(repoCard!!.isBookmarked)
    }

    @Test
    fun saveCard_newCard_addsToStateAndRepository() = runTest {
        advanceUntilIdle()

        viewModel.saveCard(
            cardId = null,
            term = "cherry",
            description = "さくらんぼ",
            userQuestion = "山形名産は？",
            userSupplement = "佐藤錦",
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.cards.size)
        val addedCard = state.cards.find { it.term == "cherry" }
        assertNotNull(addedCard)
        assertEquals("さくらんぼ", addedCard?.description)
        assertEquals("山形名産は？", addedCard?.userQuestion)
        assertEquals("佐藤錦", addedCard?.userSupplement)

        val repoCard = fakeRepository.cards.find { it.term == "cherry" }
        assertNotNull(repoCard)
    }

    @Test
    fun saveCard_existingCard_updatesInStateAndRepository() = runTest {
        advanceUntilIdle()

        viewModel.saveCard(
            cardId = "c1",
            term = "apple (updated)",
            description = "リンゴ（更新）",
            userQuestion = "Q",
            userSupplement = "Memo",
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.cards.size)
        val updatedCard = state.cards.find { it.id == "c1" }
        assertEquals("apple (updated)", updatedCard?.term)
        assertEquals("リンゴ（更新）", updatedCard?.description)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertEquals("apple (updated)", repoCard?.term)
    }

    @Test
    fun deleteCard_removesFromStateAndRepository() = runTest {
        advanceUntilIdle()

        viewModel.deleteCard("c1")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, state.cards.size)
        assertEquals("banana", state.cards[0].term)

        assertFalse(fakeRepository.cards.any { it.id == "c1" })
    }

    @Test
    fun updateCardNotes_updatesNotesInStateAndRepository() = runTest {
        advanceUntilIdle()

        viewModel.updateCardNotes(
            cardId = "c1",
            userQuestion = "更新された疑問点",
            userSupplement = "更新されたメモ",
        )
        advanceUntilIdle()

        val updatedCard = viewModel.uiState.value.cards.find { it.id == "c1" }
        assertEquals("更新された疑問点", updatedCard?.userQuestion)
        assertEquals("更新されたメモ", updatedCard?.userSupplement)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertEquals("更新された疑問点", repoCard?.userQuestion)
        assertEquals("更新されたメモ", repoCard?.userSupplement)
    }

    @Test
    fun snoozeCard_updatesSnoozeInStateAndRepository() = runTest {
        advanceUntilIdle()

        var notifiedLabel = ""
        viewModel.snoozeCard(card1) { label -> notifiedLabel = label }
        advanceUntilIdle()

        val stateCard = viewModel.uiState.value.cards.find { it.id == "c1" }
        assertNotNull(stateCard)
        assertTrue(stateCard!!.isSnoozed)
        assertEquals(1, stateCard.snoozeLevel)
        assertEquals("明日まで", notifiedLabel)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertNotNull(repoCard)
        assertTrue(repoCard!!.isSnoozed)
        assertEquals(1, repoCard.snoozeLevel)
    }

    @Test
    fun unsnoozeCard_clearsSnoozeInStateAndRepository() = runTest {
        advanceUntilIdle()

        viewModel.snoozeCard(card1)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.cards.find { it.id == "c1" }!!.isSnoozed)

        var unSnoozedNotified = false
        val snoozedCard = viewModel.uiState.value.cards.find { it.id == "c1" }!!
        viewModel.unsnoozeCard(snoozedCard) { unSnoozedNotified = true }
        advanceUntilIdle()

        assertTrue(unSnoozedNotified)
        val stateCard = viewModel.uiState.value.cards.find { it.id == "c1" }
        assertNotNull(stateCard)
        assertFalse(stateCard!!.isSnoozed)
        assertEquals(0, stateCard.snoozeLevel)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertNotNull(repoCard)
        assertFalse(repoCard!!.isSnoozed)
        assertEquals(0, repoCard.snoozeLevel)
    }

    @Test
    fun saveCard_thenUpdateCardNotes_preservesEditedTermAndDescriptionAndUpdatesAllSubjectCards() = runTest {
        advanceUntilIdle()

        viewModel.saveCard(
            cardId = "c1",
            term = "Red Apple",
            description = "赤いりんご",
            userQuestion = card1.userQuestion,
            userSupplement = card1.userSupplement,
        )
        advanceUntilIdle()

        assertEquals("Red Apple", viewModel.uiState.value.allSubjectCards.find { it.id == "c1" }?.term)

        viewModel.updateCardNotes(
            cardId = "c1",
            userQuestion = "何色のりんご？",
            userSupplement = "ふじりんご",
        )
        advanceUntilIdle()

        val stateCard = viewModel.uiState.value.cards.find { it.id == "c1" }!!
        val repoCard = fakeRepository.cards.find { it.id == "c1" }!!
        assertEquals("Red Apple", stateCard.term)
        assertEquals("赤いりんご", stateCard.description)
        assertEquals("何色のりんご？", stateCard.userQuestion)
        assertEquals("Red Apple", repoCard.term)
        assertEquals("赤いりんご", repoCard.description)
    }

    @Test
    fun saveCard_afterDeletingLeadingCards_assignsMonotonicOrderIndex() = runTest {
        val orderedRepo = FakeCardRepository(
            deck = testDeck,
            initialCards = listOf(
                card1.copy(orderIndex = 0),
                card2.copy(orderIndex = 1),
                Card(id = "c3", deckId = "deck-1", term = "cherry", description = "さくらんぼ", orderIndex = 2),
            ),
        )
        val orderedVm = CardListViewModel(deckId = "deck-1", repository = orderedRepo)
        advanceUntilIdle()

        orderedVm.deleteCard("c1")
        orderedVm.deleteCard("c2")
        advanceUntilIdle()

        orderedVm.saveCard(
            cardId = null,
            term = "date",
            description = "なつめやし",
        )
        advanceUntilIdle()

        val added = orderedVm.uiState.value.cards.find { it.term == "date" }
        assertNotNull(added)
        assertEquals(3, added?.orderIndex)
    }

    @Test
    fun reactiveRepositoryEmission_updatesCardsAndAllSubjectCardsWithoutCallingLoadData() = runTest {
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.cards.size)

        fakeRepository.saveCards(
            listOf(
                Card(
                    id = "c-bg",
                    deckId = "deck-1",
                    term = "dragonfruit",
                    description = "ドラゴンフルーツ",
                    orderIndex = 2,
                ),
            ),
        )
        advanceUntilIdle()

        assertEquals(3, viewModel.uiState.value.cards.size)
        assertTrue(viewModel.uiState.value.allSubjectCards.any { it.id == "c-bg" })
    }

    @Test
    fun bookmarkDeck_loadData_loadsBookmarkedCardsAcrossDecksAndResolvesBookmarkDeck() = runTest {
        val repo = FakeCardRepository(
            deck = Deck(id = "deck-1", subjectId = "sub-1", name = "基礎単語"),
            initialCards = listOf(
                card1.copy(isBookmarked = true),
                card2.copy(isBookmarked = false),
                Card(
                    id = "c-deck2",
                    deckId = "deck-2",
                    term = "ephemeral",
                    description = "つかの間の",
                    isBookmarked = true,
                ),
            ),
        )
        val bookmarkVm = CardListViewModel(deckId = "bookmark_sub-1", repository = repo)
        advanceUntilIdle()

        val state = bookmarkVm.uiState.value
        assertTrue(state.isBookmarkDeck)
        assertEquals("bookmark_sub-1", state.deck?.id)
        assertEquals("ブックマーク", state.deck?.name)
        assertEquals(listOf("c1", "c-deck2"), state.cards.map { it.id })
        assertEquals(3, state.allSubjectCards.size)
    }

    @Test
    fun bookmarkDeck_toggleBookmarkOff_removesCardImmediatelyAndPersists() = runTest {
        val bookmarked1 = card1.copy(isBookmarked = true)
        val bookmarked2 = card2.copy(deckId = "deck-2", isBookmarked = true)
        val repo = FakeCardRepository(
            deck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク"),
            initialCards = listOf(bookmarked1, bookmarked2),
        )
        val bookmarkVm = CardListViewModel(deckId = "bookmark_sub-1", repository = repo)
        advanceUntilIdle()

        bookmarkVm.toggleBookmark(bookmarked1)
        advanceUntilIdle()

        assertEquals(listOf("c2"), bookmarkVm.uiState.value.cards.map { it.id })
        assertEquals(listOf("c2"), bookmarkVm.uiState.value.filteredCards.map { it.id })
        assertFalse(bookmarkVm.uiState.value.allSubjectCards.first { it.id == "c1" }.isBookmarked)
        assertFalse(repo.cards.first { it.id == "c1" }.isBookmarked)
    }

    @Test
    fun bookmarkDeck_saveCard_preservesOriginalDeckIdOnEdit_andIgnoresNewCardCreation() = runTest {
        val otherDeckCard = Card(
            id = "c-deck2",
            deckId = "deck-2",
            term = "serendipity",
            description = "偶然の発見",
            isBookmarked = true,
        )
        val repo = FakeCardRepository(
            deck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク"),
            initialCards = listOf(otherDeckCard),
        )
        val bookmarkVm = CardListViewModel(deckId = "bookmark_sub-1", repository = repo)
        advanceUntilIdle()

        bookmarkVm.saveCard(
            cardId = "c-deck2",
            term = "serendipity (edited)",
            description = "幸運な偶然",
            userQuestion = "由来は？",
            userSupplement = "セレンディブ",
        )
        bookmarkVm.saveCard(
            cardId = null,
            term = "orphan",
            description = "作成されないはず",
        )
        advanceUntilIdle()

        assertEquals(1, bookmarkVm.uiState.value.cards.size)
        val updated = repo.cards.single()
        assertEquals("deck-2", updated.deckId)
        assertEquals("serendipity (edited)", updated.term)
        assertEquals("幸運な偶然", updated.description)
    }

    private class FakeCardRepository(
        private val deck: Deck,
        initialCards: List<Card> = emptyList(),
    ) : WordsRepository {
        val cards = initialCards.toMutableList()
        private val cardsFlow = MutableStateFlow(initialCards)
        private val subject = Subject(id = deck.subjectId, name = "英語", ttsLanguage = "en-US")

        private fun syncCardsFlow() {
            cardsFlow.value = cards.toList()
        }

        override suspend fun snoozeCard(cardId: String): Card? {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx == -1) return null
            val card = cards[idx]
            val next = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel)
            val updated = card.copy(
                snoozedUntil = next.snoozedUntil,
                snoozeLevel = next.level,
            )
            cards[idx] = updated
            syncCardsFlow()
            return updated
        }

        override suspend fun unsnoozeCard(cardId: String): Card? {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx == -1) return null
            val updated = cards[idx].copy(
                snoozedUntil = null,
                snoozeLevel = 0,
            )
            cards[idx] = updated
            syncCardsFlow()
            return updated
        }

        override fun getAllSubjects(): Flow<List<Subject>> = flowOf(listOf(subject))
        override suspend fun getSubjectById(subjectId: String): Subject? =
            subject.takeIf { it.id == subjectId }
        override suspend fun saveSubject(subject: Subject) {
        }
        override suspend fun deleteSubject(subjectId: String) {
        }
        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = flowOf(listOf(deck))
        override suspend fun getDeckById(deckId: String): Deck? = if (deckId == deck.id) deck else null
        override suspend fun saveDeck(deck: Deck) {
        }
        override suspend fun deleteDeck(deckId: String) {
        }
        override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
            cardsFlow.map { list -> list.filter { it.deckId == deckId } }
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> = cards.filter { it.deckId == deckId }
        override suspend fun getCardById(cardId: String): Card? = cards.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {
            cards.removeIf { it.id == card.id }
            cards.add(card)
            syncCardsFlow()
        }
        override suspend fun saveCards(cards: List<Card>) {
            this.cards.addAll(cards)
            syncCardsFlow()
        }
        override suspend fun deleteCard(cardId: String) {
            cards.removeIf { it.id == cardId }
            syncCardsFlow()
        }
        override suspend fun setBookmark(
            cardId: String,
            isBookmarked: Boolean,
            bookmarkedDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx != -1) {
                cards[idx] = cards[idx].copy(
                    isBookmarked = isBookmarked,
                    bookmarkedDirection = if (isBookmarked) bookmarkedDirection else null,
                )
                syncCardsFlow()
            }
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
            cardsFlow.map { list -> list.filter { it.isBookmarked } }
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> =
            cards.filter { it.term.contains(query) }
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards.toList()
        override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> = cardsFlow
        override suspend fun getSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): StudySession? = null
        override suspend fun saveSession(session: StudySession) {
        }
        override suspend fun deleteSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
        }
        override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck =
            Deck(id = "bookmark_$subjectId", subjectId = subjectId, name = "ブックマーク")
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? =
            cards.find { it.term.equals(frontWord, ignoreCase = true) }
        override fun getSessionFlow(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): Flow<StudySession?> = flowOf(null)
    }
}
