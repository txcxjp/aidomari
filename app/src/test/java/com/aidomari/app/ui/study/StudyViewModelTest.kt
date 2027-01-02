package com.aidomari.app.ui.study

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudyViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeStudyWordsRepository
    private lateinit var viewModel: StudyViewModel

    private val testDeck = Deck(
        id = "deck-1",
        subjectId = "sub-1",
        name = "テスト単語帳",
        splitSize = 50,
        autoContinue = false,
        shuffleMode = false,
    )

    private val testCards = listOf(
        Card(id = "c1", deckId = "deck-1", term = "Apple", description = "りんご", orderIndex = 0),
        Card(id = "c2", deckId = "deck-1", term = "Banana", description = "バナナ", orderIndex = 1),
        Card(id = "c3", deckId = "deck-1", term = "Cherry", description = "さくらんぼ", orderIndex = 2),
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeStudyWordsRepository().apply {
            decks.add(testDeck)
            cards.addAll(testCards)
        }
        viewModel = StudyViewModel(fakeRepository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadDeckAndPart_initializesStateCorrectly() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals("deck-1", state.deck?.id)
        assertEquals(0, state.partIndex)
        assertEquals("c1", state.currentCard?.id)
        assertEquals("c2", state.nextCard?.id)
        assertFalse(state.isFlipped)
        assertEquals(3, state.queueSize)
        assertEquals(3, state.totalInPart)
        assertEquals(0, state.completedCount)
        assertEquals(0, state.retryCount)
        assertFalse(state.isPartCompleted)
    }

    @Test
    fun loadDeckAndPart_withDescriptionToTerm_retainsStudyDirectionInDeck() = runTest {
        val reverseDeck = testDeck.copy(id = "deck-rev", studyDirection = StudyDirection.DESCRIPTION_TO_TERM)
        fakeRepository.decks.add(reverseDeck)
        fakeRepository.cards.add(
            Card(id = "c-rev", deckId = "deck-rev", term = "Dog", description = "犬", orderIndex = 0),
        )

        viewModel.loadDeckAndPart("deck-rev", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, state.deck?.studyDirection)
        assertEquals("c-rev", state.currentCard?.id)
        assertFalse(state.isFlipped)
    }

    @Test
    fun updateTtsSettings_updatesDeckAndPersists() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.updateTtsSettings(autoSpeak = true, speechRate = 1.5f)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(true, state.deck?.autoSpeak)
        assertEquals(1.5f, state.deck?.speechRate ?: 0f, 0.001f)

        val savedDeck = fakeRepository.decks.find { it.id == "deck-1" }
        assertEquals(true, savedDeck?.autoSpeak)
        assertEquals(1.5f, savedDeck?.speechRate ?: 0f, 0.001f)
    }

    @Test
    fun toggleAutoSpeak_invertsAutoSpeakState() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.toggleAutoSpeak()
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.value.deck?.autoSpeak)

        viewModel.toggleAutoSpeak()
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.deck?.autoSpeak)
    }

    @Test
    fun loadDeckAndPart_bookmarkMode_loadsOnlyBookmarkedCards() = runTest {
        // testCards: c1, c2, c3. Bookmark only c2
        fakeRepository.setBookmark("c2", true)

        viewModel.loadDeckAndPart("bookmark_sub-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("bookmark_sub-1", state.deck?.id)
        assertEquals("ブックマーク", state.deck?.name)
        assertEquals("c2", state.currentCard?.id)
        assertEquals(1, state.queueSize)
        assertEquals(1, state.totalInPart)
    }

    @Test
    fun flipCard_togglesIsFlipped() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isFlipped)

        viewModel.flipCard()
        assertTrue(viewModel.uiState.value.isFlipped)

        viewModel.flipCard()
        assertFalse(viewModel.uiState.value.isFlipped)
    }

    @Test
    fun markDone_advancesCardAndIncrementsCompletedCount() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.flipCard() // Flip to back
        viewModel.markDone()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("c2", state.currentCard?.id)
        assertEquals("c3", state.nextCard?.id)
        assertFalse(state.isFlipped)
        assertEquals(1, state.completedCount)
        assertEquals(2, state.queueSize)
        assertNotNull(fakeRepository.lastSavedSession)
        assertEquals(1, fakeRepository.lastSavedSession?.currentCardIndex)
    }

    @Test
    fun markRetry_addsCardToRetryQueueAndAdvances() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.flipCard()
        viewModel.markRetry() // c1 -> retry
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("c2", state.currentCard?.id)
        assertEquals(1, state.retryCount)
        assertEquals(2, state.queueSize)

        viewModel.markDone() // c2 -> done
        advanceUntilIdle()

        viewModel.markDone() // c3 -> done
        advanceUntilIdle()

        // c2 and c3 done, active queue was empty so c1 rolled over to active queue!
        val stateAfterQueueRoll = viewModel.uiState.value
        assertEquals("c1", stateAfterQueueRoll.currentCard?.id)
        assertEquals(1, stateAfterQueueRoll.queueSize)
        assertEquals(0, stateAfterQueueRoll.retryCount)
        assertFalse(stateAfterQueueRoll.isPartCompleted)

        // Finish c1
        viewModel.markDone()
        advanceUntilIdle()

        val finalState = viewModel.uiState.value
        assertNull(finalState.currentCard)
        assertTrue(finalState.isPartCompleted)
        assertTrue(fakeRepository.lastSavedSession?.isCompleted == true)
    }

    @Test
    fun singleCardInRetry_markingRetry_incrementsCardSequenceIndexAndKeepsCardActive() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        // Initial state: 3 cards in part (c1, c2, c3). cardSequenceIndex = 0
        assertEquals(0, viewModel.uiState.value.cardSequenceIndex)

        // c1 -> done
        viewModel.markDone()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.cardSequenceIndex)

        // c2 -> done
        viewModel.markDone()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.cardSequenceIndex)

        // c3 is the last card in part. Mark c3 -> retry
        viewModel.markRetry()
        advanceUntilIdle()

        // Active queue was empty, so retry queue with c3 rolled over immediately
        val stateAfterFirstRetry = viewModel.uiState.value
        assertEquals("c3", stateAfterFirstRetry.currentCard?.id)
        assertFalse(stateAfterFirstRetry.isPartCompleted)
        assertEquals(1, stateAfterFirstRetry.queueSize)
        assertEquals(0, stateAfterFirstRetry.retryCount)
        assertEquals(3, stateAfterFirstRetry.cardSequenceIndex)

        // Mark c3 -> retry again! (The bug reported in #69: last card retried again)
        viewModel.markRetry()
        advanceUntilIdle()

        val stateAfterSecondRetry = viewModel.uiState.value
        assertEquals("c3", stateAfterSecondRetry.currentCard?.id)
        assertFalse(stateAfterSecondRetry.isPartCompleted)
        assertEquals(1, stateAfterSecondRetry.queueSize)
        assertEquals(0, stateAfterSecondRetry.retryCount)
        assertEquals(4, stateAfterSecondRetry.cardSequenceIndex)

        // Finally mark c3 -> done
        viewModel.markDone()
        advanceUntilIdle()

        val completedState = viewModel.uiState.value
        assertNull(completedState.currentCard)
        assertTrue(completedState.isPartCompleted)
        assertEquals(5, completedState.cardSequenceIndex)
    }

    @Test
    fun volumeKeys_handleProperStudyFlow() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        // Front face: Volume Up flips to back
        val handledUp = viewModel.onVolumeKey(isUp = true)
        assertTrue(handledUp)
        assertTrue(viewModel.uiState.value.isFlipped)

        // Back face: Volume Down marks Done
        val handledDown = viewModel.onVolumeKey(isUp = false)
        assertTrue(handledDown)
        assertEquals("c2", viewModel.uiState.value.currentCard?.id)
        assertFalse(viewModel.uiState.value.isFlipped)

        // Front face: Volume Down flips to back
        val handledDownFlip = viewModel.onVolumeKey(isUp = false)
        assertTrue(handledDownFlip)
        assertTrue(viewModel.uiState.value.isFlipped)

        // Back face: Volume Up marks Retry
        val handledUpRetry = viewModel.onVolumeKey(isUp = true)
        assertTrue(handledUpRetry)
        assertEquals("c3", viewModel.uiState.value.currentCard?.id)
        assertEquals(1, viewModel.uiState.value.retryCount)
    }

    @Test
    fun toggleBookmark_updatesCardStateAndRepository() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.currentCard?.isBookmarked == true)

        viewModel.toggleBookmark()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.currentCard?.isBookmarked == true)
        assertTrue(fakeRepository.cards.first { it.id == "c1" }.isBookmarked)

        viewModel.toggleBookmark()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.currentCard?.isBookmarked == true)
        assertFalse(fakeRepository.cards.first { it.id == "c1" }.isBookmarked)
    }

    @Test
    fun updateCardNotes_updatesRepositoryAndUiState() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val cardId = viewModel.uiState.value.currentCard?.id ?: ""
        assertEquals("c1", cardId)

        viewModel.updateCardNotes(
            cardId = cardId,
            userQuestion = "How to use?",
            userSupplement = "An edible fruit produced by an apple tree.",
        )
        advanceUntilIdle()

        val currentCard = viewModel.uiState.value.currentCard
        assertEquals("How to use?", currentCard?.userQuestion)
        assertEquals("An edible fruit produced by an apple tree.", currentCard?.userSupplement)

        val savedInRepo = fakeRepository.cards.first { it.id == "c1" }
        assertEquals("How to use?", savedInRepo.userQuestion)
        assertEquals("An edible fruit produced by an apple tree.", savedInRepo.userSupplement)

        // Clear notes
        viewModel.updateCardNotes(cardId = cardId, userQuestion = "", userSupplement = "")
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.currentCard?.userQuestion)
        assertEquals("", viewModel.uiState.value.currentCard?.userSupplement)
    }

    @Test
    fun loadDeckAndPart_randomMode_loadsSpecifiedCountFromSubject() = runTest {
        val manyCards = (1..10).map { i ->
            Card(id = "card-$i", deckId = "deck-1", term = "Word $i", description = "Meaning $i", orderIndex = i)
        }
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(manyCards)

        viewModel.loadDeckAndPart(deckId = "random_3_sub-1", partIndex = 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.deck)
        assertTrue(state.deck!!.name.contains("3問"))
        assertEquals(3, state.totalInPart)
        assertEquals(3, state.queueSize)
        assertNotNull(state.currentCard)
        assertFalse(state.isPartCompleted)
    }

    @Test
    fun loadDeckAndPart_randomMode_allQuestions_loadsAllCardsFromSubject() = runTest {
        val manyCards = (1..5).map { i ->
            Card(id = "card-$i", deckId = "deck-1", term = "Word $i", description = "Meaning $i", orderIndex = i)
        }
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(manyCards)

        viewModel.loadDeckAndPart(deckId = "random_-1_sub-1", partIndex = 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.deck)
        assertTrue(state.deck!!.name.contains("全問"))
        assertEquals(5, state.totalInPart)
        assertEquals(5, state.queueSize)
    }

    @Test
    fun deleteCurrentCard_advancesToNextCard() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertEquals("c1", viewModel.uiState.value.currentCard?.id)
        assertEquals("c2", viewModel.uiState.value.nextCard?.id)
        assertEquals(3, viewModel.uiState.value.totalInPart)

        viewModel.deleteCurrentCard()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("c2", state.currentCard?.id)
        assertEquals("c3", state.nextCard?.id)
        assertEquals(2, state.queueSize)
        assertEquals(2, state.totalInPart)
        assertFalse(fakeRepository.cards.any { it.id == "c1" })
    }

    @Test
    fun markDone_recordsStudyWalkingProgress() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.markDone()
        advanceUntilIdle()

        assertEquals(1, fakeRepository.studyWalkingProgressCallCount)
        assertTrue(fakeRepository.lastWalkingDurationSeconds >= 0f)
    }

    @Test
    fun deleteCurrentCard_lastCardInPart_marksPartCompleted() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.markDone()
        viewModel.markDone()
        advanceUntilIdle()

        assertEquals("c3", viewModel.uiState.value.currentCard?.id)

        viewModel.deleteCurrentCard()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.currentCard)
        assertTrue(state.isPartCompleted)
        assertFalse(fakeRepository.cards.any { it.id == "c3" })
    }

    @Test
    fun deleteCard_deletesNonCurrentCard_removesFromCards() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertEquals("c1", viewModel.uiState.value.currentCard?.id)

        viewModel.deleteCard("c2")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("c1", state.currentCard?.id)
        assertEquals("c3", state.nextCard?.id)
        assertEquals(2, state.queueSize)
        assertEquals(2, state.totalInPart)
        assertFalse(fakeRepository.cards.any { it.id == "c2" })
    }

    @Test
    fun searchCards_filtersCardsByTermDescriptionAndNotes() = runTest {
        val customCards = listOf(
            Card(id = "c1", deckId = "deck-1", term = "Algorithm", description = "アルゴリズム", userQuestion = "計算手順"),
            Card(id = "c2", deckId = "deck-1", term = "Binary", description = "2進数", userSupplement = "0と1"),
            Card(id = "c3", deckId = "deck-1", term = "Compiler", description = "コンパイラ"),
        )
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(customCards)

        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        // Search by term
        viewModel.searchCards("algo")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertEquals("c1", viewModel.uiState.value.searchResults.first().id)

        // Search by description
        viewModel.searchCards("2進数")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertEquals("c2", viewModel.uiState.value.searchResults.first().id)

        // Search by supplement
        viewModel.searchCards("0と1")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertEquals("c2", viewModel.uiState.value.searchResults.first().id)

        // Search by question
        viewModel.searchCards("計算手順")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertEquals("c1", viewModel.uiState.value.searchResults.first().id)

        // Clear search
        viewModel.clearSearch()
        advanceUntilIdle()
        assertEquals("", viewModel.uiState.value.searchQuery)
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
    }

    @Test
    fun searchCards_toggleBookmark_updatesSearchResults() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.searchCards("Apple")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertFalse(viewModel.uiState.value.searchResults.first().isBookmarked)

        val cardToBookmark = viewModel.uiState.value.searchResults.first()
        viewModel.toggleCardBookmark(cardToBookmark)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertTrue(viewModel.uiState.value.searchResults.first().isBookmarked)
    }

    @Test
    fun searchCards_updateCardNotes_updatesSearchResults() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.searchCards("Apple")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.searchResults.size)

        viewModel.updateCardNotes("c1", "リンゴとは？", "バラ科の植物")
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.searchResults.size)
        assertEquals("リンゴとは？", viewModel.uiState.value.searchResults.first().userQuestion)
        assertEquals("バラ科の植物", viewModel.uiState.value.searchResults.first().userSupplement)
    }

    @Test
    fun partCompletion_persistsCompletedPartIndexInSession() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.markDone()
        viewModel.markDone()
        viewModel.markDone()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        val session = fakeRepository.lastSavedSession
        assertNotNull(session)
        assertTrue(session!!.isCompleted)
        assertTrue(session.completedPartIndices.contains(0))
    }

    @Test
    fun markDone_and_markRetry_recordsStudyLogs() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        // Card c1 -> Retry
        viewModel.markRetry()
        advanceUntilIdle()

        // Card c2 -> Done
        viewModel.markDone()
        advanceUntilIdle()

        assertEquals(2, fakeRepository.recordedLogs.size)
        assertEquals("c1" to false, fakeRepository.recordedLogs[0])
        assertEquals("c2" to true, fakeRepository.recordedLogs[1])
    }

    @Test
    fun loadDeckAndPart_withPastDayDeck_startsStudySuccessfully() = runTest {
        val pastCards = listOf(
            Card(id = "past-1", deckId = "deck-1", term = "Past Apple", description = "過去のりんご"),
            Card(id = "past-2", deckId = "deck-1", term = "Past Banana", description = "過去のバナナ"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.YESTERDAY] = pastCards

        viewModel.loadDeckAndPart("past_yesterday_sub-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals("past_yesterday_sub-1", state.deck?.id)
        assertEquals("昨日のカード", state.deck?.name)
        assertEquals("past-1", state.currentCard?.id)
        assertEquals(2, state.totalInPart)
    }

    @Test
    fun loadDeckAndPart_withTwoWeeksAndThreeWeeksPastDayDecks_loadsExpectedOrder() = runTest {
        val twoWeeksCards = listOf(
            Card(id = "past-2w-low", deckId = "deck-1", term = "2w low", description = "14日低正答"),
            Card(id = "past-2w-high", deckId = "deck-1", term = "2w high", description = "14日高正答"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.TWO_WEEKS] = twoWeeksCards

        viewModel.loadDeckAndPart("past_two_weeks_sub-1", 0)
        advanceUntilIdle()

        var state = viewModel.uiState.value
        assertEquals("14日前のカード", state.deck?.name)
        assertEquals("past-2w-low", state.currentCard?.id)
        assertEquals("past-2w-high", state.nextCard?.id)

        val threeWeeksCards = listOf(
            Card(id = "past-3w-1", deckId = "deck-1", term = "3w", description = "21日"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.THREE_WEEKS] = threeWeeksCards

        viewModel.loadDeckAndPart("past_three_weeks_sub-1", 0)
        advanceUntilIdle()

        state = viewModel.uiState.value
        assertEquals("21日前のカード", state.deck?.name)
        assertEquals("past-3w-1", state.currentCard?.id)
    }

    @Test
    fun loadDeckAndPart_withPastDayDeck_ignoresStalePreviousDaySession() = runTest {
        val pastCards = listOf(
            Card(id = "past-today-1", deckId = "deck-1", term = "New 1", description = "新1"),
            Card(id = "past-today-2", deckId = "deck-1", term = "New 2", description = "新2"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.YESTERDAY] = pastCards
        val yesterdayMillis = PastDayDecksCalculator.startOfTodayEpochMillis() - 3_600_000L
        fakeRepository.lastSavedSession = StudySession(
            deckId = "past_yesterday_sub-1",
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("stale-old-card"),
            isCompleted = false,
            lastStudiedAt = yesterdayMillis,
        )

        viewModel.loadDeckAndPart("past_yesterday_sub-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isPartCompleted)
        assertEquals("past-today-1", state.currentCard?.id)
        assertEquals(2, state.queueSize)
        assertEquals(0, state.completedCount)
        assertNull(fakeRepository.lastSavedSession)
    }

    @Test
    fun restartPart_withPastDayDeck_clearsCompletedPartIndex() = runTest {
        val pastCards = listOf(
            Card(id = "past-1", deckId = "deck-1", term = "Apple", description = "りんご"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.YESTERDAY] = pastCards

        viewModel.loadDeckAndPart("past_yesterday_sub-1", 0)
        advanceUntilIdle()

        viewModel.markDone()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertTrue(fakeRepository.lastSavedSession?.completedPartIndices?.contains(0) == true)

        viewModel.restartPart()
        advanceUntilIdle()

        val restartedSession = fakeRepository.lastSavedSession
        assertNotNull(restartedSession)
        assertFalse(restartedSession!!.isCompleted)
        assertFalse(restartedSession.completedPartIndices.contains(0))
        assertEquals("past-1", viewModel.uiState.value.currentCard?.id)
    }

    @Test
    fun loadDeckAndPart_withPastDayDeck_promotesValidRetryWhenQueueBecomesEmpty() = runTest {
        val pastCards = listOf(
            Card(id = "past-1", deckId = "deck-1", term = "Apple", description = "りんご"),
            Card(id = "past-2", deckId = "deck-1", term = "Banana", description = "バナナ"),
        )
        fakeRepository.pastDayCards[PastDayDeckType.YESTERDAY] = pastCards
        fakeRepository.lastSavedSession = StudySession(
            deckId = "past_yesterday_sub-1",
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("deleted-card"),
            retryCardIds = listOf("past-2"),
            isCompleted = false,
            lastStudiedAt = System.currentTimeMillis(),
        )

        viewModel.loadDeckAndPart("past_yesterday_sub-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isPartCompleted)
        assertEquals("past-2", state.currentCard?.id)
        assertEquals(1, state.queueSize)
    }

    @Test
    fun loadDeckAndPart_excludesSnoozedCards() = runTest {
        val snoozedCard = Card(
            id = "c-snoozed",
            deckId = "deck-1",
            term = "Snoozed",
            description = "休眠中",
            orderIndex = 3,
            snoozedUntil = System.currentTimeMillis() + 86400000L,
            snoozeLevel = 1,
        )
        fakeRepository.cards.add(snoozedCard)

        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.totalInPart)
        assertEquals(3, state.queueSize)
    }

    @Test
    fun loadDeckAndPart_withSnoozedCard_doesNotShiftCardsFromNextPart() = runTest {
        val splitDeck = Deck(
            id = "deck-split",
            subjectId = "sub-1",
            name = "分割テスト",
            splitSize = 2,
        )
        fakeRepository.decks.add(splitDeck)
        val splitCards = listOf(
            Card(
                id = "sc1",
                deckId = "deck-split",
                term = "Card 1",
                description = "1",
                orderIndex = 0,
                snoozedUntil = System.currentTimeMillis() + 86400000L,
                snoozeLevel = 1,
            ),
            Card(id = "sc2", deckId = "deck-split", term = "Card 2", description = "2", orderIndex = 1),
            Card(id = "sc3", deckId = "deck-split", term = "Card 3", description = "3", orderIndex = 2),
            Card(id = "sc4", deckId = "deck-split", term = "Card 4", description = "4", orderIndex = 3),
        )
        fakeRepository.cards.addAll(splitCards)

        // Part 0: sc1 is snoozed, so only sc2 should be presented. sc3 from Part 1 must NOT shift in.
        viewModel.loadDeckAndPart("deck-split", 0)
        advanceUntilIdle()

        val part0State = viewModel.uiState.value
        assertEquals("sc2", part0State.currentCard?.id)
        assertNull(part0State.nextCard)
        assertEquals(1, part0State.totalInPart)
        assertEquals(1, part0State.queueSize)
        assertTrue(part0State.hasNextPart)

        // Part 1: sc3 and sc4 should be presented without being affected by Part 0's snooze.
        viewModel.loadDeckAndPart("deck-split", 1)
        advanceUntilIdle()

        val part1State = viewModel.uiState.value
        assertEquals("sc3", part1State.currentCard?.id)
        assertEquals("sc4", part1State.nextCard?.id)
        assertEquals(2, part1State.totalInPart)
        assertEquals(2, part1State.queueSize)
        assertFalse(part1State.hasNextPart)
    }

    @Test
    fun restartPart_withSnoozedCard_maintainsCorrectBoundaryAndCount() = runTest {
        val splitDeck = Deck(
            id = "deck-split-restart",
            subjectId = "sub-1",
            name = "リスタートテスト",
            splitSize = 2,
        )
        fakeRepository.decks.add(splitDeck)
        val splitCards = listOf(
            Card(
                id = "rc1",
                deckId = "deck-split-restart",
                term = "Card 1",
                description = "1",
                orderIndex = 0,
                snoozedUntil = System.currentTimeMillis() + 86400000L,
                snoozeLevel = 1,
            ),
            Card(id = "rc2", deckId = "deck-split-restart", term = "Card 2", description = "2", orderIndex = 1),
            Card(id = "rc3", deckId = "deck-split-restart", term = "Card 3", description = "3", orderIndex = 2),
        )
        fakeRepository.cards.addAll(splitCards)

        viewModel.loadDeckAndPart("deck-split-restart", 0)
        advanceUntilIdle()

        // Answer rc2
        viewModel.markDone()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isPartCompleted)

        // Restart Part 0
        viewModel.restartPart()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("rc2", state.currentCard?.id)
        assertEquals(1, state.totalInPart)
        assertEquals(1, state.queueSize)
        assertFalse(state.isPartCompleted)
    }

    @Test
    fun snoozeCurrentCard_snoozesCardAndAdvancesToNext() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertEquals("c1", viewModel.uiState.value.currentCard?.id)
        var durationLabel = ""
        viewModel.snoozeCurrentCard { label -> durationLabel = label }
        advanceUntilIdle()

        assertEquals("明日まで", durationLabel)
        assertEquals("c2", viewModel.uiState.value.currentCard?.id)
        assertEquals(1, viewModel.uiState.value.completedCount)

        val repoCard = fakeRepository.cards.find { it.id == "c1" }
        assertNotNull(repoCard)
        assertTrue(repoCard!!.isSnoozed)
        assertEquals(1, repoCard.snoozeLevel)
    }

    @Test
    fun snoozeCard_and_unsnoozeCard_updatesCardState() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val targetCard = testCards[0]
        var notifiedLabel = ""
        viewModel.snoozeCard(targetCard) { label -> notifiedLabel = label }
        advanceUntilIdle()

        assertEquals("明日まで", notifiedLabel)
        val snoozedCard = fakeRepository.cards.find { it.id == targetCard.id }
        assertNotNull(snoozedCard)
        assertTrue(snoozedCard!!.isSnoozed)
        assertEquals(1, snoozedCard.snoozeLevel)

        var unSnoozedCalled = false
        viewModel.unsnoozeCard(snoozedCard) { unSnoozedCalled = true }
        advanceUntilIdle()

        assertTrue(unSnoozedCalled)
        val unsnoozedCard = fakeRepository.cards.find { it.id == targetCard.id }
        assertNotNull(unsnoozedCard)
        assertFalse(unsnoozedCard!!.isSnoozed)
        assertEquals(0, unsnoozedCard.snoozeLevel)
    }

    @Test
    fun loadDeckAndPart_withDeckRandomMode_loadsCardsFromSpecificDeck() = runTest {
        val otherDeck = Deck(id = "deck-other", subjectId = "sub-1", name = "別デッキ")
        val otherCard = Card(id = "c-other", deckId = "deck-other", term = "Other", description = "別")
        fakeRepository.decks.add(otherDeck)
        fakeRepository.cards.add(otherCard)

        viewModel.loadDeckAndPart("random_deck_2_deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals("random_deck_2_deck-1", state.deck?.id)
        assertEquals("テスト単語帳 (ランダム 2問)", state.deck?.name)
        assertEquals(2, state.totalInPart)
        assertEquals(2, state.queueSize)
        assertTrue(state.deck?.shuffleMode == true)
        assertFalse(state.currentCard?.deckId == "deck-other")
    }

    @Test
    fun loadDeckAndPart_withDeckRandomMode_allQuestions() = runTest {
        viewModel.loadDeckAndPart("random_deck_-1_deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("テスト単語帳 (ランダム 全問)", state.deck?.name)
        assertEquals(3, state.totalInPart)
    }

    @Test
    fun loadDeckAndPart_withLearnedSubjectRandomMode_loadsOnlyLearnedCards() = runTest {
        val learnedCard = testCards[0]
        fakeRepository.learnedCards.add(learnedCard)

        viewModel.loadDeckAndPart("random_learned_10_sub-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("学習済みランダム (10問)", state.deck?.name)
        assertEquals(1, state.totalInPart)
        assertEquals("c1", state.currentCard?.id)
    }

    @Test
    fun loadDeckAndPart_withLearnedDeckRandomMode_loadsOnlyLearnedCards() = runTest {
        val learnedCard = testCards[1]
        fakeRepository.learnedCards.add(learnedCard)

        viewModel.loadDeckAndPart("random_deck_learned_10_deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("テスト単語帳 (学習済みランダム 10問)", state.deck?.name)
        assertEquals(1, state.totalInPart)
        assertEquals("c2", state.currentCard?.id)
        assertTrue(state.isRandomMode)
    }

    @Test
    fun loadDeckAndPart_randomDeckMode_excludesSnoozedCardsFromPool() = runTest {
        val snoozedCard = testCards[0].copy(
            snoozedUntil = System.currentTimeMillis() + 86400000L,
            snoozeLevel = 1,
        )
        fakeRepository.cards.removeIf { it.id == snoozedCard.id }
        fakeRepository.cards.add(snoozedCard)

        viewModel.loadDeckAndPart("random_deck_-1_deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.totalInPart)
        assertEquals(2, state.queueSize)
        assertTrue(state.isRandomMode)
        assertFalse(state.currentCard?.id == snoozedCard.id)
    }

    @Test
    fun continueRandomStudy_reloadsRandomSession() = runTest {
        viewModel.loadDeckAndPart("random_deck_1_deck-1", 0)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.totalInPart)
        assertFalse(viewModel.uiState.value.isPartCompleted)

        // Complete the random question
        viewModel.markDone()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isPartCompleted)

        // Continue random study
        viewModel.continueRandomStudy()
        advanceUntilIdle()

        val newState = viewModel.uiState.value
        assertFalse(newState.isPartCompleted)
        assertEquals(1, newState.totalInPart)
        assertNotNull(newState.currentCard)
        assertTrue(newState.isRandomMode)
    }

    @Test
    fun ensureLoaded_calledRepeatedlyWithSameArgs_preservesRandomStudyProgress() = runTest {
        viewModel.ensureLoaded("random_2_sub-1", 0)
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.totalInPart)
        assertEquals(0, viewModel.uiState.value.completedCount)

        viewModel.markDone()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.completedCount)
        val secondCardId = viewModel.uiState.value.currentCard?.id

        // Simulate recomposition / configuration change calling ensureLoaded again
        viewModel.ensureLoaded("random_2_sub-1", 0)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.completedCount)
        assertEquals(secondCardId, viewModel.uiState.value.currentCard?.id)
    }

    @Test
    fun restartPart_regularDeck_clearsCompletedPartIndexFromSession() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        viewModel.markDone()
        viewModel.markDone()
        viewModel.markDone()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertTrue(fakeRepository.lastSavedSession?.completedPartIndices?.contains(0) == true)

        viewModel.restartPart()
        advanceUntilIdle()

        val restarted = fakeRepository.lastSavedSession
        assertNotNull(restarted)
        assertFalse(restarted!!.isCompleted)
        assertFalse(restarted.completedPartIndices.contains(0))
        assertEquals("c1", viewModel.uiState.value.currentCard?.id)
    }

    @Test
    fun loadDeckAndPart_regularDeck_promotesValidRetryWhenQueueBecomesEmpty() = runTest {
        fakeRepository.lastSavedSession = StudySession(
            deckId = "deck-1",
            partIndex = 0,
            currentCardIndex = 2,
            queueCardIds = listOf("deleted-card"),
            retryCardIds = listOf("c2"),
            isCompleted = false,
            lastStudiedAt = System.currentTimeMillis(),
        )

        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isPartCompleted)
        assertEquals("c2", state.currentCard?.id)
        assertEquals(1, state.queueSize)
    }

    @Test
    fun loadDeckAndPart_whenNewCardAdded_resetsInProgressSession() = runTest {
        val c4 = Card(id = "c4", deckId = "deck-1", term = "Date", description = "ナツメヤシ", orderIndex = 3)
        fakeRepository.cards.add(c4)
        fakeRepository.lastSavedSession = StudySession(
            deckId = "deck-1",
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("c2", "c3"),
            isCompleted = false,
            lastStudiedAt = System.currentTimeMillis(),
        )

        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(4, state.totalInPart)
        assertEquals(4, state.queueSize)
        assertEquals(0, state.completedCount)
        assertEquals("c1", state.currentCard?.id)
    }

    @Test
    fun loadDeckAndPart_whenSplitSizeChanged_discardsStaleSession() = runTest {
        val splitDeck = Deck(id = "deck-shift", subjectId = "sub-1", name = "境界変更", splitSize = 2)
        fakeRepository.decks.add(splitDeck)
        fakeRepository.cards.addAll(
            listOf(
                Card(id = "s1", deckId = "deck-shift", term = "1", description = "1", orderIndex = 0),
                Card(id = "s2", deckId = "deck-shift", term = "2", description = "2", orderIndex = 1),
                Card(id = "s3", deckId = "deck-shift", term = "3", description = "3", orderIndex = 2),
                Card(id = "s4", deckId = "deck-shift", term = "4", description = "4", orderIndex = 3),
            ),
        )
        // 旧分割時に Part 0 に含まれていた s3 が現在は Part 1 へ移動したケース
        fakeRepository.lastSavedSession = StudySession(
            deckId = "deck-shift",
            partIndex = 0,
            currentCardIndex = 2,
            queueCardIds = listOf("s3"),
            isCompleted = false,
            lastStudiedAt = System.currentTimeMillis(),
        )

        viewModel.loadDeckAndPart("deck-shift", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(2, state.totalInPart)
        assertEquals(0, state.completedCount)
        assertEquals("s1", state.currentCard?.id)
        assertNull(fakeRepository.lastSavedSession)
    }

    @Test
    fun deleteCard_recalculatesHasNextPartWhenPartCountShrinks() = runTest {
        val splitDeck = Deck(id = "deck-shrink", subjectId = "sub-1", name = "縮小テスト", splitSize = 2)
        fakeRepository.decks.add(splitDeck)
        fakeRepository.cards.addAll(
            listOf(
                Card(id = "sh1", deckId = "deck-shrink", term = "1", description = "1", orderIndex = 0),
                Card(id = "sh2", deckId = "deck-shrink", term = "2", description = "2", orderIndex = 1),
                Card(id = "sh3", deckId = "deck-shrink", term = "3", description = "3", orderIndex = 2),
            ),
        )

        viewModel.loadDeckAndPart("deck-shrink", 0)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hasNextPart)

        viewModel.deleteCard("sh2")
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.hasNextPart)
    }

    @Test
    fun snoozeCard_nonCurrentCardInQueue_removesFromQueueAndUpdatesCounts() = runTest {
        viewModel.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        assertEquals("c1", viewModel.uiState.value.currentCard?.id)
        assertEquals("c2", viewModel.uiState.value.nextCard?.id)

        viewModel.snoozeCard(testCards[1])
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("c1", state.currentCard?.id)
        assertEquals("c3", state.nextCard?.id)
        assertEquals(2, state.totalInPart)
        assertEquals(2, state.queueSize)
    }

    @Test
    fun updateTtsSettings_randomModes_persistsToNormalizedDeckIdAndInherits() = runTest {
        viewModel.loadDeckAndPart("random_2_sub-1", 0)
        advanceUntilIdle()

        viewModel.updateTtsSettings(autoSpeak = true, speechRate = 1.5f)
        advanceUntilIdle()

        assertNull(fakeRepository.decks.find { it.id == "random_2_sub-1" })
        val savedRandomDeck = fakeRepository.decks.find { it.id == "random_sub-1" }
        assertEquals(true, savedRandomDeck?.autoSpeak)
        assertEquals(1.5f, savedRandomDeck?.speechRate ?: 0f, 0.001f)

        viewModel.loadDeckAndPart("random_10_sub-1", 0)
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.value.deck?.autoSpeak)
        assertEquals(1.5f, viewModel.uiState.value.deck?.speechRate ?: 0f, 0.001f)

        viewModel.loadDeckAndPart("random_deck_2_deck-1", 0)
        advanceUntilIdle()
        viewModel.updateTtsSettings(autoSpeak = true, speechRate = 1.25f)
        advanceUntilIdle()

        assertNull(fakeRepository.decks.find { it.id == "random_deck_2_deck-1" })
        val savedActualDeck = fakeRepository.decks.find { it.id == "deck-1" }
        assertEquals(true, savedActualDeck?.autoSpeak)
        assertEquals(1.25f, savedActualDeck?.speechRate ?: 0f, 0.001f)
    }

    @Test
    fun loadDeckAndPart_missingDeck_clearsLoadingAndSetsIsDeckNotFound() = runTest {
        viewModel.loadDeckAndPart("missing-deck", 0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isDeckNotFound)
        assertNull(state.deck)

        viewModel.loadDeckAndPart("random_deck_5_missing-deck", 0)
        advanceUntilIdle()

        val randomMissingState = viewModel.uiState.value
        assertFalse(randomMissingState.isLoading)
        assertTrue(randomMissingState.isDeckNotFound)
        assertNull(randomMissingState.deck)
    }

    @Test
    fun advanceToNextCard_waitsForSaveSessionBeforeEmittingIsPartCompleted() = runTest {
        val singleDeck = testDeck.copy(id = "deck-gate")
        fakeRepository.decks.add(singleDeck)
        fakeRepository.cards.add(Card(id = "g1", deckId = "deck-gate", term = "Gate", description = "門", orderIndex = 0))

        viewModel.loadDeckAndPart("deck-gate", 0)
        advanceUntilIdle()

        val gate = CompletableDeferred<Unit>()
        fakeRepository.saveSessionGate = gate

        viewModel.markDone()
        testScheduler.runCurrent()

        // saveSession 完了前は currentCard=null のまま isPartCompleted=false で待機する
        assertNull(viewModel.uiState.value.currentCard)
        assertFalse(viewModel.uiState.value.isPartCompleted)

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertTrue(fakeRepository.lastSavedSession?.isCompleted == true)
    }

    @Test
    fun restartPart_resetsCardShownAtSoIdleWaitDoesNotInflateWalkingDistance() = runTest {
        var nowMillis = 10_000L
        val clockVm = StudyViewModel(fakeRepository, clock = { nowMillis })
        clockVm.loadDeckAndPart("deck-1", 0)
        advanceUntilIdle()

        // パート完了まで進む
        clockVm.markDone()
        clockVm.markDone()
        clockVm.markDone()
        advanceUntilIdle()

        // 完了画面で 60 秒放置してから「もう一度学習」を押し、2 秒後に回答する
        nowMillis += 60_000L
        clockVm.restartPart()
        nowMillis += 2_000L
        clockVm.markDone()
        advanceUntilIdle()

        assertEquals(2.0f, fakeRepository.lastWalkingDurationSeconds, 0.01f)
    }

    @Test
    fun subjectRandomBookmarkAndPastDay_resolvePerCardDirectionsAndRecordDirections() = runTest {
        val deckDesc = testDeck.copy(
            id = "deck-desc",
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        fakeRepository.decks.add(deckDesc)
        val cTerm = Card(
            id = "c-term",
            deckId = "deck-1",
            term = "apple",
            description = "りんご",
            isBookmarked = true,
            bookmarkedDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
        )
        val cDesc = Card(
            id = "c-desc",
            deckId = "deck-desc",
            term = "philosophy",
            description = "哲学",
            isBookmarked = false,
            orderIndex = 0,
        )
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(listOf(cTerm, cDesc))

        // 1. Subject random: plays each card with its parent deck's studyDirection
        viewModel.loadDeckAndPart("random_10_sub-1", 0)
        advanceUntilIdle()
        val seenDirections = mutableMapOf<String, com.aidomari.app.domain.model.StudyDirection>()
        repeat(2) {
            val state = viewModel.uiState.value
            val cur = state.currentCard!!
            seenDirections[cur.id] = state.currentStudyDirection
            viewModel.markDone()
            advanceUntilIdle()
        }
        assertEquals(
            mapOf(
                "c-term" to com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
                "c-desc" to com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            ),
            seenDirections,
        )
        assertEquals(
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            fakeRepository.recordedDirections.first { it.first == "c-desc" }.third,
        )

        // 2. Bookmark: plays in bookmarkedDirection and bookmark toggle in study captures active direction
        val cBmDesc = cDesc.copy(
            isBookmarked = true,
            bookmarkedDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        fakeRepository.cards.clear()
        fakeRepository.cards.add(cBmDesc)
        viewModel.loadDeckAndPart("bookmark_sub-1", 0)
        advanceUntilIdle()
        assertEquals(com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM, viewModel.uiState.value.currentStudyDirection)

        // Toggle bookmark off & back on during study -> captures active direction
        viewModel.toggleBookmark()
        viewModel.toggleBookmark()
        advanceUntilIdle()
        assertEquals(
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            fakeRepository.cards.single().bookmarkedDirection,
        )

        // 3. PastDay dual-direction entries: same card studied in both directions plays 2 separate items & saves encoded tokens
        fakeRepository.pastDayEntries[PastDayDeckType.YESTERDAY] = listOf(
            com.aidomari.app.domain.model.PastDayCardEntry(cTerm, com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM),
            com.aidomari.app.domain.model.PastDayCardEntry(cTerm, com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION),
        )
        viewModel.loadDeckAndPart("past_yesterday_sub-1", 0)
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.totalInPart)
        assertEquals(com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM, viewModel.uiState.value.currentStudyDirection)
        assertEquals(com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION, viewModel.uiState.value.nextStudyDirection)

        viewModel.markDone()
        advanceUntilIdle()
        assertEquals("c-term", viewModel.uiState.value.currentCard?.id)
        assertEquals(com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION, viewModel.uiState.value.currentStudyDirection)
        assertFalse(viewModel.uiState.value.isPartCompleted)

        viewModel.markDone()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isPartCompleted)
    }

    private class FakeStudyWordsRepository : WordsRepository {
        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val learnedCards = mutableListOf<Card>()
        val recordedLogs = mutableListOf<Pair<String, Boolean>>()
        val recordedDirections = mutableListOf<Triple<String, Boolean, com.aidomari.app.domain.model.StudyDirection>>()
        val sessionsByKey = mutableMapOf<Pair<String, com.aidomari.app.domain.model.StudyDirection>, StudySession>()
        val latestLogsByKey = mutableMapOf<Pair<String, com.aidomari.app.domain.model.StudyDirection>, CardStudyLog>()
        var lastSavedSession: StudySession? = null
        var saveSessionGate: CompletableDeferred<Unit>? = null

        override suspend fun getLatestLogForCard(
            cardId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): CardStudyLog? = latestLogsByKey[cardId to studyDirection]

        override suspend fun recordStudyLog(
            cardId: String,
            isCorrect: Boolean,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): CardStudyLog {
            recordedLogs.add(cardId to isCorrect)
            recordedDirections.add(Triple(cardId, isCorrect, studyDirection))
            return CardStudyLog(
                id = "log-${recordedLogs.size}",
                cardId = cardId,
                isCorrect = isCorrect,
                studyDirection = studyDirection,
            )
        }

        override fun getAllSubjects(): Flow<List<Subject>> = flowOf(subjects)
        override suspend fun getSubjectById(id: String): Subject? = subjects.find { it.id == id }
        override suspend fun saveSubject(subject: Subject) {
            subjects.add(subject)
        }
        override suspend fun deleteSubject(id: String) {
            subjects.removeIf { it.id == id }
        }

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> =
            flowOf(decks.filter { it.subjectId == subjectId })
        override suspend fun getDeckById(deckId: String): Deck? = decks.find { it.id == deckId }
        override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck {
            val id = "bookmark_$subjectId"
            val existing = decks.find { it.id == id }
            if (existing != null) return existing
            val newDeck = Deck(
                id = id,
                subjectId = subjectId,
                name = "ブックマーク",
                splitSize = 50,
            )
            decks.add(newDeck)
            return newDeck
        }
        val pastDayCards = mutableMapOf<PastDayDeckType, List<Card>>()
        val pastDayEntries = mutableMapOf<PastDayDeckType, List<com.aidomari.app.domain.model.PastDayCardEntry>>()
        var studyWalkingProgressCallCount = 0
        var lastWalkingDurationSeconds = 0f
        var lastWalkingSpeedMultiplier = 1.0f

        override suspend fun recordStudyWalkingProgress(
            durationSeconds: Float,
            speedMultiplier: Float,
        ): com.aidomari.app.domain.model.SugorokuProgress {
            studyWalkingProgressCallCount++
            lastWalkingDurationSeconds = durationSeconds
            lastWalkingSpeedMultiplier = speedMultiplier
            return com.aidomari.app.domain.model.SugorokuProgress()
        }
        override suspend fun getOrCreatePastDayDeck(subjectId: String, type: PastDayDeckType): Deck {
            val id = "${type.idPrefix}$subjectId"
            val existing = decks.find { it.id == id }
            if (existing != null) return existing
            val newDeck = Deck(
                id = id,
                subjectId = subjectId,
                name = type.title,
                splitSize = 50,
            )
            decks.add(newDeck)
            return newDeck
        }
        override suspend fun getCardsForPastDayDeckSync(subjectId: String, type: PastDayDeckType): List<Card> =
            pastDayEntries[type]?.map { it.card } ?: pastDayCards[type] ?: emptyList()

        override suspend fun getPastDayEntriesSync(
            subjectId: String,
            type: PastDayDeckType,
        ): List<com.aidomari.app.domain.model.PastDayCardEntry> =
            pastDayEntries[type] ?: super.getPastDayEntriesSync(subjectId, type)
        override suspend fun saveDeck(deck: Deck) {
            decks.removeIf { it.id == deck.id }
            decks.add(deck)
        }
        override suspend fun deleteDeck(deckId: String) {
            decks.removeIf { it.id == deckId }
        }

        override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
            flowOf(cards.filter { it.deckId == deckId })
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
            cards.filter { it.deckId == deckId }
        override suspend fun getCardById(cardId: String): Card? = cards.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {
            cards.removeIf { it.id == card.id }
            cards.add(card)
        }
        override suspend fun saveCards(newCards: List<Card>) {
            cards.addAll(newCards)
        }
        override suspend fun deleteCard(cardId: String) {
            cards.removeIf { it.id == cardId }
        }
        override suspend fun setBookmark(
            cardId: String,
            isBookmarked: Boolean,
            bookmarkedDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx != -1) {
                val card = cards[idx]
                val resolvedDir = if (isBookmarked) {
                    bookmarkedDirection
                        ?: decks.find { it.id == card.deckId }?.studyDirection
                        ?: com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION
                } else {
                    null
                }
                cards[idx] = card.copy(
                    isBookmarked = isBookmarked,
                    bookmarkedDirection = resolvedDir,
                )
            }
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
            return updated
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
            flowOf(cards.filter { it.isBookmarked })
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards
        override fun getLearnedCardsBySubject(subjectId: String): Flow<List<Card>> = flowOf(learnedCards)
        override suspend fun getLearnedCardsBySubjectSync(subjectId: String): List<Card> = learnedCards
        override fun getLearnedCardsByDeck(deckId: String): Flow<List<Card>> =
            flowOf(learnedCards.filter { it.deckId == deckId })
        override suspend fun getLearnedCardsByDeckSync(deckId: String): List<Card> =
            learnedCards.filter { it.deckId == deckId }

        override suspend fun getSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): StudySession? {
            val canonicalDir = com.aidomari.app.domain.model.StudyDirection.canonicalSessionDirection(
                deckId,
                studyDirection,
            )
            return sessionsByKey[deckId to canonicalDir]
                ?: lastSavedSession?.takeIf { it.deckId == deckId && it.studyDirection == canonicalDir }
        }
        override fun getSessionFlow(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): Flow<StudySession?> {
            val canonicalDir = com.aidomari.app.domain.model.StudyDirection.canonicalSessionDirection(
                deckId,
                studyDirection,
            )
            return flowOf(
                sessionsByKey[deckId to canonicalDir]
                    ?: lastSavedSession?.takeIf { it.deckId == deckId && it.studyDirection == canonicalDir },
            )
        }
        override suspend fun saveSession(session: StudySession) {
            saveSessionGate?.await()
            val canonicalDir = com.aidomari.app.domain.model.StudyDirection.canonicalSessionDirection(
                session.deckId,
                session.studyDirection,
            )
            val normalized = session.copy(studyDirection = canonicalDir)
            sessionsByKey[normalized.deckId to canonicalDir] = normalized
            lastSavedSession = normalized
        }
        override suspend fun deleteSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
            if (studyDirection == null) {
                sessionsByKey.keys.removeIf { it.first == deckId }
                if (lastSavedSession?.deckId == deckId) lastSavedSession = null
            } else {
                val canonicalDir = com.aidomari.app.domain.model.StudyDirection.canonicalSessionDirection(
                    deckId,
                    studyDirection,
                )
                sessionsByKey.remove(deckId to canonicalDir)
                if (lastSavedSession?.deckId == deckId && lastSavedSession?.studyDirection == canonicalDir) {
                    lastSavedSession = null
                }
            }
        }
    }

    @Test
    fun interleaveCarriedOverCards_distributesEvenlyAcrossBaseCards() {
        assertEquals(
            listOf("r1", "r2"),
            StudyViewModel.interleaveCarriedOverCards(emptyList(), listOf("r1", "r2")),
        )
        assertEquals(
            listOf("b1", "b2"),
            StudyViewModel.interleaveCarriedOverCards(listOf("b1", "b2"), emptyList()),
        )
        assertEquals(
            listOf("b1", "b2", "r1", "b3", "b4", "r2", "b5", "b6"),
            StudyViewModel.interleaveCarriedOverCards(
                listOf("b1", "b2", "b3", "b4", "b5", "b6"),
                listOf("r1", "r2"),
            ),
        )
        assertEquals(
            listOf("b1", "r1", "b2", "r2", "r3"),
            StudyViewModel.interleaveCarriedOverCards(
                listOf("b1", "b2"),
                listOf("r1", "r2", "r3"),
            ),
        )
    }

    @Test
    fun autoContinueCarryOver_whenRetryDropsToFourOrLess_marksPartCompletedAndSavesNextPartHandoff() = runTest {
        val deck = Deck(id = "deck-co-4", subjectId = "sub-1", name = "持ち越し4枚", splitSize = 6, autoContinue = true)
        val cards = (1..12).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        // 4枚を不正解リトライ、残り2枚を正解して1周目を終える
        repeat(4) { viewModel.markRetry() }
        repeat(2) { viewModel.markDone() }
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isPartCompleted)
        assertTrue(state.hasNextPart)
        assertEquals(1, state.nextPartIndex)

        val handoff = fakeRepository.lastSavedSession!!
        assertEquals(1, handoff.partIndex)
        assertEquals(0, handoff.currentCardIndex)
        assertFalse(handoff.isCompleted)
        assertFalse(handoff.isRetryRound)
        assertEquals(setOf(0), handoff.completedPartIndices)
        assertEquals(listOf("c1", "c2", "c3", "c4"), handoff.carriedOverCardIds)
        assertEquals(10, handoff.queueCardIds.size)
        assertEquals(
            setOf("c1", "c2", "c3", "c4", "c7", "c8", "c9", "c10", "c11", "c12"),
            handoff.queueCardIds.toSet(),
        )

        val nextVm = StudyViewModel(fakeRepository)
        nextVm.loadDeckAndPart(deck.id, 1)
        advanceUntilIdle()

        val nextState = nextVm.uiState.value
        assertFalse(nextState.isPartCompleted)
        assertEquals(10, nextState.totalInPart)
        assertEquals(4, nextState.carriedOverCount)
        assertEquals(0, nextState.completedCount)
        assertEquals(handoff.queueCardIds.first(), nextState.currentCard?.id)
    }

    @Test
    fun autoContinueCarryOver_withFiveRetries_finishesRetryRoundBeforeCarryingOver() = runTest {
        val deck = Deck(id = "deck-co-5", subjectId = "sub-1", name = "持ち越し5枚", splitSize = 6, autoContinue = true)
        val cards = (1..12).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        repeat(5) { viewModel.markRetry() }
        viewModel.markDone()
        advanceUntilIdle()

        // 5枚ある場合は同じPartの2周目（復習ラウンド）に入る
        val round2Start = viewModel.uiState.value
        assertFalse(round2Start.isPartCompleted)
        assertEquals("c1", round2Start.currentCard?.id)
        assertEquals(5, round2Start.queueSize)
        assertEquals(0, round2Start.roundCompletedCount)
        assertEquals(5, round2Start.roundTotalCount)
        assertTrue(fakeRepository.lastSavedSession!!.isRetryRound)

        // 1枚覚えた（未消化4枚）になっても周回途中で打ち切らず、同じ復習ラウンドを最後まで続ける
        viewModel.markDone() // c1 -> done (remaining 4)
        advanceUntilIdle()

        val midState = viewModel.uiState.value
        assertFalse(midState.isPartCompleted)
        assertEquals("c2", midState.currentCard?.id)
        assertEquals(4, midState.queueSize)
        assertEquals(1, midState.roundCompletedCount)
        assertEquals(5, midState.roundTotalCount)

        // c2, c3 を再度リトライし、c4, c5 を覚えたにして2周目を最後まで終える -> 残り2枚を次Partへ持ち越す
        viewModel.markRetry() // c2
        viewModel.markRetry() // c3
        viewModel.markDone() // c4
        viewModel.markDone() // c5
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertEquals(1, viewModel.uiState.value.nextPartIndex)
        val handoff = fakeRepository.lastSavedSession!!
        assertEquals(1, handoff.partIndex)
        assertEquals(listOf("c2", "c3"), handoff.carriedOverCardIds)
    }

    @Test
    fun autoContinueCarryOver_withFiveRetries_allCorrectInRound2_completesWithoutCarryOver() = runTest {
        val deck = Deck(id = "deck-co-5-clean", subjectId = "sub-1", name = "2周目全問正解", splitSize = 6, autoContinue = true)
        val cards = (1..12).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        repeat(5) { viewModel.markRetry() }
        viewModel.markDone()
        advanceUntilIdle()

        // 2周目5枚をすべて覚えたにして最後までやり切る
        repeat(5) { viewModel.markDone() }
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertEquals(1, viewModel.uiState.value.nextPartIndex)
        val completed = fakeRepository.lastSavedSession!!
        assertEquals(0, completed.partIndex)
        assertTrue(completed.isCompleted)
        assertTrue(completed.carriedOverCardIds.isEmpty())
    }

    @Test
    fun autoContinueCarryOver_inRoundOneWithFourOrLessUnseen_doesNotCarryOver() = runTest {
        val deck = Deck(id = "deck-r1", subjectId = "sub-1", name = "1周目残り4枚", splitSize = 5, autoContinue = true)
        val cards = (1..10).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        viewModel.markDone()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isPartCompleted)
        assertEquals("c2", state.currentCard?.id)
        assertEquals(4, state.queueSize)
        assertFalse(fakeRepository.lastSavedSession!!.isRetryRound)
        assertEquals(0, fakeRepository.lastSavedSession!!.partIndex)
        assertTrue(fakeRepository.lastSavedSession!!.carriedOverCardIds.isEmpty())
    }

    @Test
    fun autoContinueCarryOver_whenSuspendedMidRetryRoundAndResumed_finishesRestoredRoundBeforeCarryOver() = runTest {
        val deck = Deck(id = "deck-resume-r2", subjectId = "sub-1", name = "リトライ再開", splitSize = 6, autoContinue = true)
        val cards = (1..12).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)
        fakeRepository.lastSavedSession = StudySession(
            deckId = deck.id,
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("c1", "c2", "c3", "c4", "c5"),
            retryCardIds = emptyList(),
            isCompleted = false,
            lastStudiedAt = 1000L,
            completedPartIndices = emptySet(),
            isRetryRound = true,
            carriedOverCardIds = emptyList(),
        )

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.completedCount)
        assertEquals("c1", viewModel.uiState.value.currentCard?.id)

        // 再開後に1枚正解して残り4枚になっても周回途中で終了しない
        viewModel.markDone()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isPartCompleted)
        assertEquals("c2", viewModel.uiState.value.currentCard?.id)
        assertEquals(4, viewModel.uiState.value.queueSize)

        // 周回の最後まで終えた時点で残った不正解カードのみ次Partへ持ち越す
        viewModel.markRetry() // c2
        viewModel.markDone() // c3
        viewModel.markDone() // c4
        viewModel.markDone() // c5
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        val handoff = fakeRepository.lastSavedSession!!
        assertEquals(1, handoff.partIndex)
        assertEquals(listOf("c2"), handoff.carriedOverCardIds)
    }

    @Test
    fun autoContinueCarryOver_resumeOnNextPartBeforeStudyingCarriedCard_keepsCarriedCardsAndCompletedCount() = runTest {
        val deck = Deck(id = "deck-resume-p2", subjectId = "sub-1", name = "Part2再開", splitSize = 5, autoContinue = true)
        val cards = (1..10).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)
        fakeRepository.lastSavedSession = StudySession(
            deckId = deck.id,
            partIndex = 1,
            currentCardIndex = 0,
            queueCardIds = listOf("c6", "c1", "c7", "c2", "c8", "c9", "c10"),
            retryCardIds = emptyList(),
            isCompleted = false,
            lastStudiedAt = 1000L,
            completedPartIndices = setOf(0),
            isRetryRound = false,
            carriedOverCardIds = listOf("c1", "c2"),
        )

        viewModel.loadDeckAndPart(deck.id, 1)
        advanceUntilIdle()

        // c6正解 -> c1不正解 で中断
        viewModel.markDone()
        viewModel.markRetry()
        advanceUntilIdle()

        val resumedVm = StudyViewModel(fakeRepository)
        resumedVm.loadDeckAndPart(deck.id, 1)
        advanceUntilIdle()

        val state = resumedVm.uiState.value
        assertEquals(7, state.totalInPart)
        assertEquals(1, state.completedCount)
        assertEquals(2, state.carriedOverCount)
        assertEquals("c7", state.currentCard?.id)
        assertEquals(5, state.queueSize)
        assertEquals(1, state.retryCount)
        assertFalse(fakeRepository.lastSavedSession!!.isRetryRound)

        // 残りのRound 1カードを完了し、最後のPartなのでPart 1内の復習ラウンドでc1を終える
        repeat(5) { resumedVm.markDone() }
        advanceUntilIdle()
        assertFalse(resumedVm.uiState.value.isPartCompleted)
        assertEquals("c1", resumedVm.uiState.value.currentCard?.id)

        resumedVm.markDone()
        advanceUntilIdle()
        assertTrue(resumedVm.uiState.value.isPartCompleted)
        assertEquals(setOf(0, 1), fakeRepository.lastSavedSession!!.completedPartIndices)
    }

    @Test
    fun autoContinueCarryOver_skipsAllSnoozedPart_andCarriesIntoNextActivePart() = runTest {
        val future = System.currentTimeMillis() + 86_400_000L
        val deck = Deck(id = "deck-skip-snooze", subjectId = "sub-1", name = "スヌーズ飛び", splitSize = 5, autoContinue = true)
        val cards = (1..15).map { i ->
            Card(
                id = "c$i",
                deckId = deck.id,
                term = "T$i",
                description = "D$i",
                orderIndex = i - 1,
                snoozedUntil = if (i in 6..10) future else null,
                snoozeLevel = if (i in 6..10) 1 else 0,
            )
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        viewModel.markRetry()
        repeat(4) { viewModel.markDone() }
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        assertEquals(2, viewModel.uiState.value.nextPartIndex)
        val handoff = fakeRepository.lastSavedSession!!
        assertEquals(2, handoff.partIndex)
        assertEquals(listOf("c1"), handoff.carriedOverCardIds)
    }

    @Test
    fun autoContinueCarryOver_whenDisabledOrLastPart_doesNotCarryOver() = runTest {
        val disabledDeck = Deck(id = "deck-off", subjectId = "sub-1", name = "自動継続OFF", splitSize = 5, autoContinue = false)
        val disabledCards = (1..10).map { i ->
            Card(id = "d$i", deckId = disabledDeck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(disabledDeck)
        fakeRepository.cards.addAll(disabledCards)

        viewModel.loadDeckAndPart(disabledDeck.id, 0)
        advanceUntilIdle()

        viewModel.markRetry()
        repeat(4) { viewModel.markDone() }
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isPartCompleted)
        assertEquals("d1", viewModel.uiState.value.currentCard?.id)

        // 最終Partでは autoContinue=true でも持ち越しせず自Partでリトライする
        val lastPartDeck = Deck(id = "deck-last", subjectId = "sub-1", name = "最終Part", splitSize = 5, autoContinue = true)
        val lastCards = (1..10).map { i ->
            Card(id = "l$i", deckId = lastPartDeck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(lastPartDeck)
        fakeRepository.cards.addAll(lastCards)
        fakeRepository.lastSavedSession = null

        val lastVm = StudyViewModel(fakeRepository)
        lastVm.loadDeckAndPart(lastPartDeck.id, 1)
        advanceUntilIdle()

        lastVm.markRetry()
        repeat(4) { lastVm.markDone() }
        advanceUntilIdle()

        assertFalse(lastVm.uiState.value.isPartCompleted)
        assertEquals("l6", lastVm.uiState.value.currentCard?.id)
    }

    @Test
    fun restartPart_andSnoozeCarriedCard_updateCarriedOverCountAndSession() = runTest {
        val deck = Deck(id = "deck-snooze-restart", subjectId = "sub-1", name = "スヌーズやり直し", splitSize = 5, autoContinue = true)
        val cards = (1..10).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)
        fakeRepository.lastSavedSession = StudySession(
            deckId = deck.id,
            partIndex = 1,
            currentCardIndex = 0,
            queueCardIds = listOf("c6", "c1", "c7", "c2", "c8", "c9", "c10"),
            isCompleted = false,
            completedPartIndices = setOf(0),
            carriedOverCardIds = listOf("c1", "c2"),
        )

        viewModel.loadDeckAndPart(deck.id, 1)
        advanceUntilIdle()

        viewModel.markDone() // c6 done -> current card becomes c1
        assertEquals("c1", viewModel.uiState.value.currentCard?.id)

        viewModel.snoozeCurrentCard()
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.carriedOverCount)
        assertEquals(listOf("c2"), fakeRepository.lastSavedSession?.carriedOverCardIds)

        viewModel.restartPart()
        advanceUntilIdle()

        val restarted = viewModel.uiState.value
        assertEquals(0, restarted.carriedOverCount)
        assertEquals(5, restarted.totalInPart)
        assertTrue(fakeRepository.lastSavedSession!!.carriedOverCardIds.isEmpty())
    }

    @Test
    fun autoContinueCarryOver_onDescriptionToTermDeck_preservesStudyDirectionOnHandoffSession() = runTest {
        val descDeck = Deck(
            id = "deck-carry-desc",
            subjectId = "sub-1",
            name = "逆向き持ち越し",
            splitSize = 5,
            autoContinue = true,
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        val cards = (1..10).map { i ->
            Card(id = "cd$i", deckId = descDeck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(descDeck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(descDeck.id, 0)
        advanceUntilIdle()

        // Miss 1 card then finish remaining 4 -> triggers retry round, miss same card once in retry -> carry over to Part 2
        viewModel.markRetry()
        repeat(4) { viewModel.markDone() }
        viewModel.markRetry()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isPartCompleted)
        val handoff = fakeRepository.getSession(
            descDeck.id,
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        assertNotNull(handoff)
        assertEquals(1, handoff!!.partIndex)
        assertEquals(listOf("cd1"), handoff.carriedOverCardIds)
        assertEquals(com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM, handoff.studyDirection)

        // Loading Part 2 picks up carriedOverCardIds under DESCRIPTION_TO_TERM
        val part2Vm = StudyViewModel(fakeRepository)
        part2Vm.loadDeckAndPart(descDeck.id, 1)
        advanceUntilIdle()
        assertEquals(6, part2Vm.uiState.value.totalInPart)
        assertEquals(1, part2Vm.uiState.value.carriedOverCount)
        assertEquals(com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM, part2Vm.uiState.value.currentStudyDirection)
    }

    @Test
    fun loadDeckAndPart_randomDeckOnBookmark_filtersLearnedAndPreservesDirections() = runTest {
        val c1 = Card(
            id = "bm1",
            deckId = "d1",
            term = "Alpha",
            description = "アルファ",
            isBookmarked = true,
            bookmarkedDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        val c2 = Card(
            id = "bm2",
            deckId = "d1",
            term = "Beta",
            description = "ベータ",
            isBookmarked = true,
            bookmarkedDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
        )
        val cSnoozed = Card(
            id = "bm3",
            deckId = "d1",
            term = "Gamma",
            description = "ガンマ",
            isBookmarked = true,
            snoozedUntil = System.currentTimeMillis() + 86_400_000L,
        )
        fakeRepository.cards.addAll(listOf(c1, c2, cSnoozed))
        fakeRepository.latestLogsByKey[
            "bm1" to com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        ] = CardStudyLog("log-1", "bm1", isCorrect = true, studiedAt = 1000L)

        // All active bookmarked cards random study (2 cards, snoozed excluded)
        viewModel.loadDeckAndPart("random_deck_10_bookmark_sub-1", 0)
        advanceUntilIdle()

        val allRandomState = viewModel.uiState.value
        assertEquals("ブックマーク (ランダム 10問)", allRandomState.deck?.name)
        assertEquals(2, allRandomState.totalInPart)
        assertTrue(allRandomState.isRandomMode)

        // Only learned bookmarked cards random study (only bm1 has correct log in its bookmarked direction)
        val learnedOnlyVm = StudyViewModel(fakeRepository)
        learnedOnlyVm.loadDeckAndPart("random_deck_learned_10_bookmark_sub-1", 0)
        advanceUntilIdle()

        val learnedState = learnedOnlyVm.uiState.value
        assertEquals(1, learnedState.totalInPart)
        assertEquals("bm1", learnedState.currentCard?.id)
        assertEquals(
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            learnedState.currentStudyDirection,
        )
    }

    @Test
    fun roundProgress_tenCardsWithFiveRetries_resetsToZeroOverFiveOnSecondRound() = runTest {
        val deck = Deck(id = "deck-rp-5", subjectId = "sub-1", name = "10枚5復習", splitSize = 10, autoContinue = true)
        val cards = (1..20).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.roundCompletedCount)
        assertEquals(10, viewModel.uiState.value.roundTotalCount)

        // 1〜5枚目を復習に回しても分母は10のまま分子だけ増える
        for (step in 1..5) {
            viewModel.markRetry()
            assertEquals(step, viewModel.uiState.value.roundCompletedCount)
            assertEquals(10, viewModel.uiState.value.roundTotalCount)
        }
        // 6〜9枚目を覚えたにしても分母は10のまま分子が増える
        for (step in 6..9) {
            viewModel.markDone()
            assertEquals(step, viewModel.uiState.value.roundCompletedCount)
            assertEquals(10, viewModel.uiState.value.roundTotalCount)
        }

        // 10枚目を終えて1周完了 → 復習5枚があるため進捗ゼロ戻り＆分母5の2周目に入る
        viewModel.markDone()
        advanceUntilIdle()

        val round2Start = viewModel.uiState.value
        assertFalse(round2Start.isPartCompleted)
        assertEquals(0, round2Start.roundCompletedCount)
        assertEquals(5, round2Start.roundTotalCount)
        assertEquals(5, round2Start.completedCount)
        assertEquals(10, round2Start.totalInPart)

        // 2周目で復習に回しても分母は5のまま変わらない
        viewModel.markRetry()
        assertEquals(1, viewModel.uiState.value.roundCompletedCount)
        assertEquals(5, viewModel.uiState.value.roundTotalCount)
    }

    @Test
    fun roundProgress_tenCardsWithFourRetries_carriesOverAndStartsNextPartAtZeroOverFourteen() = runTest {
        val deck = Deck(id = "deck-rp-4", subjectId = "sub-1", name = "10枚4復習", splitSize = 10, autoContinue = true)
        val cards = (1..20).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        repeat(4) { viewModel.markRetry() }
        repeat(6) { viewModel.markDone() }
        advanceUntilIdle()

        val completedState = viewModel.uiState.value
        assertTrue(completedState.isPartCompleted)
        assertEquals(10, completedState.roundCompletedCount)
        assertEquals(10, completedState.roundTotalCount)
        assertEquals(1, completedState.nextPartIndex)

        val nextVm = StudyViewModel(fakeRepository)
        nextVm.loadDeckAndPart(deck.id, 1)
        advanceUntilIdle()

        val nextPartState = nextVm.uiState.value
        assertEquals(0, nextPartState.roundCompletedCount)
        assertEquals(14, nextPartState.roundTotalCount)
        assertEquals(4, nextPartState.carriedOverCount)
    }

    @Test
    fun roundProgress_resumeInRoundOne_restoresExactRoundProgress() = runTest {
        val deck = Deck(id = "deck-rp-resume", subjectId = "sub-1", name = "途中再開", splitSize = 10, autoContinue = true)
        val cards = (1..10).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        repeat(2) { viewModel.markRetry() }
        repeat(4) { viewModel.markDone() }
        advanceUntilIdle()
        assertEquals(6, viewModel.uiState.value.roundCompletedCount)
        assertEquals(10, viewModel.uiState.value.roundTotalCount)

        val resumedVm = StudyViewModel(fakeRepository)
        resumedVm.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        assertEquals(6, resumedVm.uiState.value.roundCompletedCount)
        assertEquals(10, resumedVm.uiState.value.roundTotalCount)
        assertEquals(4, resumedVm.uiState.value.completedCount)
    }

    @Test
    fun pastDayAutoContinue_whenCrossingFourAmWithCarryOverRetries_studiesOnlyRetriesAndEndsWithoutNextPart() = runTest {
        val zone = java.time.ZoneId.systemDefault()
        val beforeFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 3, 55, 0, 0, zone).toInstant().toEpochMilli()
        val afterFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 4, 5, 0, 0, zone).toInstant().toEpochMilli()
        var nowMillis = beforeFourAm

        val weekDeck = Deck(
            id = "past_week_sub-1",
            subjectId = "sub-1",
            name = "7日前のカード",
            splitSize = 5,
            autoContinue = true,
        )
        val weekCards = (1..10).map { i ->
            Card(id = "w$i", deckId = "deck-1", term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(weekDeck)
        fakeRepository.cards.addAll(weekCards)
        fakeRepository.pastDayEntries[PastDayDeckType.WEEK] = weekCards.map { card ->
            com.aidomari.app.domain.model.PastDayCardEntry(
                card = card,
                studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            )
        }

        val clockVm = StudyViewModel(fakeRepository, clock = { nowMillis })
        clockVm.loadDeckAndPart(weekDeck.id, 0)
        advanceUntilIdle()
        assertTrue(clockVm.uiState.value.hasNextPart)

        // 4:00前に4枚のうち2枚をリトライ、2枚を覚えたにする
        clockVm.markRetry()
        clockVm.markRetry()
        clockVm.markDone()
        clockVm.markDone()
        advanceUntilIdle()
        assertNotNull(fakeRepository.lastSavedSession)

        // 4:00をまたいだ状態で Part 1 最後の1枚(w5)を覚えたにする → 次パートへ進まず復習2枚(w1, w2)のみ演習
        nowMillis = afterFourAm
        clockVm.markDone()
        advanceUntilIdle()

        val retryOnlyState = clockVm.uiState.value
        assertFalse(retryOnlyState.isPartCompleted)
        assertFalse(retryOnlyState.hasNextPart)
        assertEquals("w1", retryOnlyState.currentCard?.id)
        assertEquals(2, retryOnlyState.queueSize)
        assertEquals(0, retryOnlyState.roundCompletedCount)
        assertEquals(2, retryOnlyState.roundTotalCount)
        assertNull(fakeRepository.lastSavedSession)

        // 持ち越し復習2枚をやり切ったら Part 2 へ進まずそのまま完了扱い
        clockVm.markDone()
        clockVm.markDone()
        advanceUntilIdle()

        val finalState = clockVm.uiState.value
        assertTrue(finalState.isPartCompleted)
        assertFalse(finalState.hasNextPart)
        assertEquals(2, finalState.roundCompletedCount)
        assertEquals(2, finalState.roundTotalCount)
        assertNull(fakeRepository.lastSavedSession)
    }

    @Test
    fun pastDayAutoContinue_whenCrossingFourAmWithZeroRetries_completesWithoutAdvancingNextPart() = runTest {
        val zone = java.time.ZoneId.systemDefault()
        val beforeFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 3, 55, 0, 0, zone).toInstant().toEpochMilli()
        val afterFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 4, 5, 0, 0, zone).toInstant().toEpochMilli()
        var nowMillis = beforeFourAm

        val weekDeck = Deck(
            id = "past_week_sub-1",
            subjectId = "sub-1",
            name = "7日前のカード",
            splitSize = 5,
            autoContinue = true,
        )
        val weekCards = (1..10).map { i ->
            Card(id = "w$i", deckId = "deck-1", term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(weekDeck)
        fakeRepository.cards.addAll(weekCards)
        fakeRepository.pastDayEntries[PastDayDeckType.WEEK] = weekCards.map { card ->
            com.aidomari.app.domain.model.PastDayCardEntry(
                card = card,
                studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            )
        }

        val clockVm = StudyViewModel(fakeRepository, clock = { nowMillis })
        clockVm.loadDeckAndPart(weekDeck.id, 0)
        advanceUntilIdle()
        assertTrue(clockVm.uiState.value.hasNextPart)

        repeat(4) { clockVm.markDone() }
        advanceUntilIdle()

        // 4:00またぎ後に最後の1枚を終えて復習残りなし → 次パートへ行かず完了
        nowMillis = afterFourAm
        clockVm.markDone()
        advanceUntilIdle()

        val completedState = clockVm.uiState.value
        assertTrue(completedState.isPartCompleted)
        assertFalse(completedState.hasNextPart)
        assertNull(fakeRepository.lastSavedSession)
    }

    @Test
    fun pastDay_whenResumingAfterFourAmFromSavedSession_resetsToFreshPart() = runTest {
        val zone = java.time.ZoneId.systemDefault()
        val beforeFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 3, 55, 0, 0, zone).toInstant().toEpochMilli()
        val afterFourAm = java.time.ZonedDateTime.of(2026, 12, 28, 4, 5, 0, 0, zone).toInstant().toEpochMilli()

        val weekDeck = Deck(
            id = "past_week_sub-1",
            subjectId = "sub-1",
            name = "7日前のカード",
            splitSize = 5,
            autoContinue = true,
        )
        val weekCards = (1..5).map { i ->
            Card(id = "w$i", deckId = "deck-1", term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(weekDeck)
        fakeRepository.cards.addAll(weekCards)
        fakeRepository.pastDayEntries[PastDayDeckType.WEEK] = weekCards.map { card ->
            com.aidomari.app.domain.model.PastDayCardEntry(
                card = card,
                studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            )
        }
        val dir = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION
        fakeRepository.sessionsByKey[weekDeck.id to dir] = StudySession(
            deckId = weekDeck.id,
            partIndex = 0,
            currentCardIndex = 2,
            queueCardIds = listOf("w3@TERM_TO_DESCRIPTION", "w4@TERM_TO_DESCRIPTION", "w5@TERM_TO_DESCRIPTION"),
            retryCardIds = emptyList(),
            isCompleted = false,
            lastStudiedAt = beforeFourAm,
            studyDirection = dir,
        )

        val clockVm = StudyViewModel(fakeRepository, clock = { afterFourAm })
        clockVm.loadDeckAndPart(weekDeck.id, 0)
        advanceUntilIdle()

        assertEquals(0, clockVm.uiState.value.completedCount)
        assertEquals(5, clockVm.uiState.value.queueSize)
        assertNull(fakeRepository.sessionsByKey[weekDeck.id to dir])
    }

    @Test
    fun bookmarkSnapshot_unbookmarkingInPart1_preservesPart2AndCarriedOverCards() = runTest {
        val bookmarkDeck = Deck(
            id = "bookmark_sub-1",
            subjectId = "sub-1",
            name = "ブックマーク",
            splitSize = 2,
            autoContinue = true,
            shuffleMode = false,
        )
        val b1 = Card(id = "b1", deckId = "deck-1", term = "B1", description = "意味1", isBookmarked = true, orderIndex = 0)
        val b2 = Card(id = "b2", deckId = "deck-1", term = "B2", description = "意味2", isBookmarked = true, orderIndex = 1)
        val b3 = Card(id = "b3", deckId = "deck-1", term = "B3", description = "意味3", isBookmarked = true, orderIndex = 2)
        fakeRepository.decks.add(bookmarkDeck)
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(listOf(b1, b2, b3))

        val snapshotStore = BookmarkStudySnapshotStore()
        val part1Vm = StudyViewModel(fakeRepository, bookmarkSnapshotStore = snapshotStore)
        part1Vm.loadDeckAndPart(bookmarkDeck.id, 0)
        advanceUntilIdle()

        assertEquals("b1", part1Vm.uiState.value.currentCard?.id)
        assertTrue(part1Vm.uiState.value.currentCard!!.isBookmarked)

        // Unbookmark b1 mid-Part 1: UI and DB reflect unbookmarked immediately (Plan A),
        // yet b1 remains in the active snapshot flow so Part 1 & Part 2 stay aligned.
        part1Vm.toggleBookmark()
        part1Vm.markRetry()
        advanceUntilIdle()
        assertFalse(fakeRepository.cards.first { it.id == "b1" }.isBookmarked)

        // Complete b2 in Part 1 -> carries unbookmarked b1 over into Part 2
        assertEquals("b2", part1Vm.uiState.value.currentCard?.id)
        part1Vm.markDone()
        advanceUntilIdle()

        val completedPart1 = part1Vm.uiState.value
        assertTrue(completedPart1.isPartCompleted)
        assertTrue(completedPart1.hasNextPart)
        assertEquals(1, completedPart1.nextPartIndex)

        // Load Part 2 using the same BookmarkStudySnapshotStore:
        // Without the snapshot, DB only has 2 cards [b2, b3], so Part 2 wouldn't exist at all.
        val part2Vm = StudyViewModel(fakeRepository, bookmarkSnapshotStore = snapshotStore)
        part2Vm.loadDeckAndPart(bookmarkDeck.id, 1)
        advanceUntilIdle()

        val part2State = part2Vm.uiState.value
        assertFalse(part2State.isPartCompleted)
        assertEquals(2, part2State.totalInPart)
        assertEquals(1, part2State.carriedOverCount)
        assertEquals(2, part2State.queueSize)

        val seenInPart2 = mutableListOf<Pair<String, Boolean>>()
        while (!part2Vm.uiState.value.isPartCompleted) {
            val card = part2Vm.uiState.value.currentCard ?: break
            seenInPart2.add(card.id to card.isBookmarked)
            part2Vm.markDone()
            advanceUntilIdle()
        }
        assertEquals(listOf("b3" to true, "b1" to false), seenInPart2)
        assertTrue(part2Vm.uiState.value.isPartCompleted)
    }

    @Test
    fun bookmarkSnapshot_unbookmarkingLastCardBeforePart2_doesNotProduceEmptyPart2() = runTest {
        val bookmarkDeck = Deck(
            id = "bookmark_sub-1",
            subjectId = "sub-1",
            name = "ブックマーク",
            splitSize = 1,
            autoContinue = true,
            shuffleMode = false,
        )
        val b1 = Card(id = "b1", deckId = "deck-1", term = "B1", description = "意味1", isBookmarked = true, orderIndex = 0)
        val b2 = Card(id = "b2", deckId = "deck-1", term = "B2", description = "意味2", isBookmarked = true, orderIndex = 1)
        fakeRepository.decks.add(bookmarkDeck)
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(listOf(b1, b2))

        val snapshotStore = BookmarkStudySnapshotStore()
        val part1Vm = StudyViewModel(fakeRepository, bookmarkSnapshotStore = snapshotStore)
        part1Vm.loadDeckAndPart(bookmarkDeck.id, 0)
        advanceUntilIdle()

        part1Vm.toggleBookmark()
        part1Vm.markDone()
        advanceUntilIdle()

        assertTrue(part1Vm.uiState.value.isPartCompleted)
        assertTrue(part1Vm.uiState.value.hasNextPart)
        assertEquals(1, part1Vm.uiState.value.nextPartIndex)

        val part2Vm = StudyViewModel(fakeRepository, bookmarkSnapshotStore = snapshotStore)
        part2Vm.loadDeckAndPart(bookmarkDeck.id, 1)
        advanceUntilIdle()

        assertFalse(part2Vm.uiState.value.isPartCompleted)
        assertEquals("b2", part2Vm.uiState.value.currentCard?.id)
        assertEquals(1, part2Vm.uiState.value.totalInPart)
    }

    @Test
    fun bookmarkSnapshot_reconcileOnExit_handlesCompletedInterruptedAndUnchangedSessions() = runTest {
        val dir = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION
        val bookmarkDeck = Deck(
            id = "bookmark_sub-1",
            subjectId = "sub-1",
            name = "ブックマーク",
            splitSize = 2,
            autoContinue = true,
        )
        val cards = (1..4).map { i ->
            Card(
                id = "b$i",
                deckId = "deck-1",
                term = "B$i",
                description = "D$i",
                isBookmarked = true,
                orderIndex = i - 1,
            )
        }
        fakeRepository.decks.add(bookmarkDeck)
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(cards)
        val snapshotEntries = cards.map { BookmarkSnapshotEntry(it, dir) }

        // 1. Interrupted Part 1 after unbookmarking b1 -> delete shifted uncompleted session
        fakeRepository.cards[0] = cards[0].copy(isBookmarked = false, bookmarkedDirection = null)
        fakeRepository.saveSession(
            StudySession(
                deckId = bookmarkDeck.id,
                partIndex = 0,
                currentCardIndex = 1,
                queueCardIds = listOf("b2"),
                isCompleted = false,
                completedPartIndices = emptySet(),
                studyDirection = dir,
            ),
        )
        reconcileBookmarkSessionOnExit(
            fakeRepository,
            BookmarkStudySnapshot(bookmarkDeck.id, "sub-1", snapshotEntries, hasBookmarkChange = true),
        )
        assertNull(fakeRepository.getSession(bookmarkDeck.id, dir))

        // 2. Completed Part 1 intact, unbookmarked b3 in Part 2 and backed out -> preserve Part 1, reset Part 2
        fakeRepository.cards[0] = cards[0]
        fakeRepository.cards[2] = cards[2].copy(isBookmarked = false, bookmarkedDirection = null)
        fakeRepository.saveSession(
            StudySession(
                deckId = bookmarkDeck.id,
                partIndex = 1,
                currentCardIndex = 1,
                queueCardIds = listOf("b4"),
                isCompleted = false,
                completedPartIndices = setOf(0),
                studyDirection = dir,
            ),
        )
        reconcileBookmarkSessionOnExit(
            fakeRepository,
            BookmarkStudySnapshot(bookmarkDeck.id, "sub-1", snapshotEntries, hasBookmarkChange = true),
        )
        val preservedPart1 = fakeRepository.getSession(bookmarkDeck.id, dir)!!
        assertEquals(0, preservedPart1.partIndex)
        assertTrue(preservedPart1.isCompleted)
        assertEquals(setOf(0), preservedPart1.completedPartIndices)
        assertTrue(preservedPart1.queueCardIds.isEmpty())

        // 3. Unbookmarked b1 & b2 so 2-part run shrinks to 1 DB part after completing both -> Part 1 stays completed
        fakeRepository.cards[0] = cards[0].copy(isBookmarked = false, bookmarkedDirection = null)
        fakeRepository.cards[1] = cards[1].copy(isBookmarked = false, bookmarkedDirection = null)
        fakeRepository.cards[2] = cards[2]
        fakeRepository.saveSession(
            StudySession(
                deckId = bookmarkDeck.id,
                partIndex = 1,
                currentCardIndex = 2,
                queueCardIds = emptyList(),
                isCompleted = true,
                completedPartIndices = setOf(0, 1),
                studyDirection = dir,
            ),
        )
        reconcileBookmarkSessionOnExit(
            fakeRepository,
            BookmarkStudySnapshot(bookmarkDeck.id, "sub-1", snapshotEntries, hasBookmarkChange = true),
        )
        val shrunkCompleted = fakeRepository.getSession(bookmarkDeck.id, dir)!!
        assertEquals(0, shrunkCompleted.partIndex)
        assertTrue(shrunkCompleted.isCompleted)
        assertEquals(setOf(0), shrunkCompleted.completedPartIndices)

        // 4. Unchanged bookmark flag -> paused session is preserved verbatim
        val pausedSession = StudySession(
            deckId = bookmarkDeck.id,
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("b4"),
            isCompleted = false,
            completedPartIndices = emptySet(),
            studyDirection = dir,
        )
        fakeRepository.saveSession(pausedSession)
        reconcileBookmarkSessionOnExit(
            fakeRepository,
            BookmarkStudySnapshot(bookmarkDeck.id, "sub-1", snapshotEntries, hasBookmarkChange = false),
        )
        assertEquals(listOf("b4"), fakeRepository.getSession(bookmarkDeck.id, dir)?.queueCardIds)
    }

    @Test
    fun bookmarkSnapshot_trackedReconcileDoesNotSelfDeadlockAndAwaitsBeforeReload() = runTest {
        val dir = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION
        val bookmarkDeck = Deck(
            id = "bookmark_sub-1",
            subjectId = "sub-1",
            name = "ブックマーク",
            splitSize = 1,
            autoContinue = true,
        )
        val b1 = Card(id = "b1", deckId = "deck-1", term = "B1", description = "D1", isBookmarked = true, orderIndex = 0)
        val b2 = Card(id = "b2", deckId = "deck-1", term = "B2", description = "D2", isBookmarked = true, orderIndex = 1)
        fakeRepository.decks.add(bookmarkDeck)
        fakeRepository.cards.clear()
        fakeRepository.cards.addAll(listOf(b1, b2))

        val store = BookmarkStudySnapshotStore()
        val vm1 = StudyViewModel(fakeRepository, bookmarkSnapshotStore = store)
        vm1.loadDeckAndPart(bookmarkDeck.id, 0)
        advanceUntilIdle()

        vm1.toggleBookmark()
        vm1.markDone()
        advanceUntilIdle()

        val released = store.releaseAllExcept(null).single()
        val reconcileJob = launch(start = CoroutineStart.LAZY) {
            store.awaitPendingWritesAndReconcile(released.deckId) {
                reconcileBookmarkSessionOnExit(fakeRepository, released)
            }
        }
        // Register reconcileJob BEFORE start() to verify it never self-joins.
        store.trackReconcile(released.deckId, reconcileJob)
        reconcileJob.start()

        val vm2 = StudyViewModel(fakeRepository, bookmarkSnapshotStore = store)
        vm2.loadDeckAndPart(bookmarkDeck.id, 0)
        advanceUntilIdle()

        assertTrue(reconcileJob.isCompleted)
        assertNull(fakeRepository.getSession(bookmarkDeck.id, dir))
        assertEquals("b2", vm2.uiState.value.currentCard?.id)
        assertEquals(1, vm2.uiState.value.totalInPart)
    }

    @Test
    fun roundProgress_resumeMidRetryRound_preservesRoundTotalAndCompletedCount() = runTest {
        val deck = Deck(id = "deck-rp-r2-resume", subjectId = "sub-1", name = "2周目途中再開", splitSize = 9, autoContinue = true)
        val cards = (1..9).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)

        viewModel.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        // 1周目: c1 を完了、c2..c9 の8枚を復習へ
        viewModel.markDone()
        repeat(8) { viewModel.markRetry() }
        advanceUntilIdle()

        assertEquals(0, viewModel.uiState.value.roundCompletedCount)
        assertEquals(8, viewModel.uiState.value.roundTotalCount)

        // 2周目: 4枚回答（c2, c3 を完了、c4, c5 を再復習）→ 4 / 8
        viewModel.markDone()
        viewModel.markDone()
        viewModel.markRetry()
        viewModel.markRetry()
        advanceUntilIdle()

        assertEquals(4, viewModel.uiState.value.roundCompletedCount)
        assertEquals(8, viewModel.uiState.value.roundTotalCount)
        assertEquals(4, viewModel.uiState.value.queueSize)
        assertEquals(2, viewModel.uiState.value.retryCount)
        assertEquals(3, viewModel.uiState.value.completedCount)
        assertEquals(8, fakeRepository.lastSavedSession?.roundTotalCount)
        assertEquals(4, fakeRepository.lastSavedSession?.roundCompletedCount)

        // 一度デッキ一覧に戻ってから再開しても 4 / 8 が維持される
        val resumedVm = StudyViewModel(fakeRepository)
        resumedVm.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        val resumedState = resumedVm.uiState.value
        assertFalse(resumedState.isPartCompleted)
        assertEquals(4, resumedState.roundCompletedCount)
        assertEquals(8, resumedState.roundTotalCount)
        assertEquals(4, resumedState.queueSize)
        assertEquals(2, resumedState.retryCount)
        assertEquals(3, resumedState.completedCount)
        assertEquals(9, resumedState.totalInPart)
        assertEquals("c6", resumedState.currentCard?.id)

        // 残り4枚を完了すると再復習2枚の3周目 (0 / 2) に移行する
        repeat(4) { resumedVm.markDone() }
        advanceUntilIdle()

        val round3State = resumedVm.uiState.value
        assertFalse(round3State.isPartCompleted)
        assertEquals(0, round3State.roundCompletedCount)
        assertEquals(2, round3State.roundTotalCount)
        assertEquals(7, round3State.completedCount)
    }

    @Test
    fun roundProgress_resumeMidRetryRoundWithLegacyNullCounts_fallsBackCleanly() = runTest {
        val deck = Deck(id = "deck-rp-r2-legacy", subjectId = "sub-1", name = "旧セッション再開", splitSize = 9, autoContinue = true)
        val cards = (1..9).map { i ->
            Card(id = "c$i", deckId = deck.id, term = "T$i", description = "D$i", orderIndex = i - 1)
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 0,
                currentCardIndex = 4,
                queueCardIds = listOf("c6", "c7", "c8", "c9"),
                retryCardIds = listOf("c5"),
                isCompleted = false,
                completedPartIndices = emptySet(),
                isRetryRound = true,
                roundTotalCount = null,
                roundCompletedCount = null,
            ),
        )

        val resumedVm = StudyViewModel(fakeRepository)
        resumedVm.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        val state = resumedVm.uiState.value
        assertEquals(4, state.roundTotalCount)
        assertEquals(0, state.roundCompletedCount)
        assertEquals(4, state.queueSize)
        assertEquals(1, state.retryCount)
        assertEquals("c6", state.currentCard?.id)
    }

    @Test
    fun roundProgress_resumeMidRetryRoundWhenQueuedCardSnoozedExternally_adjustsRoundTotalCount() = runTest {
        val deck = Deck(id = "deck-rp-r2-snooze", subjectId = "sub-1", name = "スヌーズ調整再開", splitSize = 9, autoContinue = true)
        val future = System.currentTimeMillis() + 86_400_000L
        val cards = (1..9).map { i ->
            Card(
                id = "c$i",
                deckId = deck.id,
                term = "T$i",
                description = "D$i",
                orderIndex = i - 1,
                snoozedUntil = if (i == 6) future else null,
                snoozeLevel = if (i == 6) 1 else 0,
            )
        }
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(cards)
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 0,
                currentCardIndex = 5,
                queueCardIds = listOf("c6", "c7", "c8", "c9"),
                retryCardIds = emptyList(),
                isCompleted = false,
                completedPartIndices = emptySet(),
                isRetryRound = true,
                roundTotalCount = 8,
                roundCompletedCount = 4,
            ),
        )

        val resumedVm = StudyViewModel(fakeRepository)
        resumedVm.loadDeckAndPart(deck.id, 0)
        advanceUntilIdle()

        val state = resumedVm.uiState.value
        assertEquals(7, state.roundTotalCount)
        assertEquals(4, state.roundCompletedCount)
        assertEquals(3, state.queueSize)
        assertEquals("c7", state.currentCard?.id)
    }
}
