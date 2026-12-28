package com.aidomari.app.ui.deck

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayCardEntry
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class DeckViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeDeckRepository
    private lateinit var viewModel: DeckViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeDeckRepository()
        viewModel = DeckViewModel(subjectId = "sub-1", repository = fakeRepository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun createDeck_savesDeckWithSettings() = runTest {
        viewModel.createDeck(
            name = "ターゲット1900",
            splitSize = 50,
            autoContinue = true,
            shuffleMode = true,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        advanceUntilIdle()

        assertEquals(1, fakeRepository.decksList.size)
        val deck = fakeRepository.decksList[0]
        assertEquals("ターゲット1900", deck.name)
        assertEquals(50, deck.splitSize)
        assertTrue(deck.autoContinue)
        assertTrue(deck.shuffleMode)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, deck.studyDirection)
    }

    @Test
    fun createDeck_withTtsSettings_savesAutoSpeakAndSpeechRate() = runTest {
        viewModel.createDeck(
            name = "リスニング用",
            splitSize = 30,
            autoSpeak = true,
            speechRate = 1.25f,
        )
        advanceUntilIdle()

        val deck = fakeRepository.decksList.find { it.name == "リスニング用" }
        assertEquals(true, deck?.autoSpeak)
        assertEquals(1.25f, deck?.speechRate ?: 0f, 0.001f)
    }

    @Test
    fun createDeck_usesDefaultSplit10AndAutoContinueTrue() = runTest {
        viewModel.createDeck(name = "デフォルト設定")
        advanceUntilIdle()

        val deck = fakeRepository.decksList.find { it.name == "デフォルト設定" }!!
        assertEquals(10, deck.splitSize)
        assertTrue(deck.autoContinue)
    }

    @Test
    fun toggleAutoSpeak_invertsAutoSpeakAndSaves() = runTest {
        val deck = Deck(id = "d-tts", subjectId = "sub-1", name = "TTS Test", autoSpeak = false)
        fakeRepository.decksList.add(deck)
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        viewModel.toggleAutoSpeak("d-tts")
        advanceUntilIdle()

        val updated = fakeRepository.decksList.find { it.id == "d-tts" }
        assertEquals(true, updated?.autoSpeak)

        viewModel.toggleAutoSpeak("d-tts")
        advanceUntilIdle()

        val toggledBack = fakeRepository.decksList.find { it.id == "d-tts" }
        assertEquals(false, toggledBack?.autoSpeak)
    }

    @Test
    fun deleteDeck_removesDeckFromRepository() = runTest {
        viewModel.createDeck("Deck to Delete")
        advanceUntilIdle()

        val deckId = fakeRepository.decksList[0].id
        viewModel.deleteDeck(deckId)
        advanceUntilIdle()

        assertTrue(fakeRepository.decksList.isEmpty())
    }

    @Test
    fun toggleShuffle_invertsShuffleModeAndSaves() = runTest {
        val deck = Deck(id = "d1", subjectId = "sub-1", name = "英単語", shuffleMode = false)
        fakeRepository.decksList.add(deck)
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        viewModel.toggleShuffle("d1")
        advanceUntilIdle()

        val updated = fakeRepository.decksList.find { it.id == "d1" }
        assertTrue(updated?.shuffleMode == true)

        viewModel.toggleShuffle("d1")
        advanceUntilIdle()

        val toggledBack = fakeRepository.decksList.find { it.id == "d1" }
        assertTrue(toggledBack?.shuffleMode == false)
    }

    @Test
    fun observeBookmarks_updatesBookmarkDeckUiModel() = runTest {
        assertEquals(null, viewModel.bookmarkDeckUiModel.value)

        val card1 = Card(id = "c1", deckId = "d1", term = "A", description = "a", isBookmarked = true)
        val card2 = Card(id = "c2", deckId = "d1", term = "B", description = "b", isBookmarked = true)
        fakeRepository.bookmarkedFlow.value = listOf(card1, card2)
        advanceUntilIdle()

        val bookmarkModel = viewModel.bookmarkDeckUiModel.value
        assertEquals(2, bookmarkModel?.totalCount)
        assertEquals("bookmark_sub-1", bookmarkModel?.deck?.id)
        assertEquals(1, bookmarkModel?.parts?.size)
        assertEquals(2, bookmarkModel?.parts?.get(0)?.part?.count)

        // When all bookmarks are removed
        fakeRepository.bookmarkedFlow.value = emptyList()
        advanceUntilIdle()

        assertEquals(null, viewModel.bookmarkDeckUiModel.value)
    }

    @Test
    fun updateDeck_modifiesDeckSettingsAndSaves() = runTest {
        val deck = Deck(
            id = "d1",
            subjectId = "sub-1",
            name = "Old Name",
            splitSize = 50,
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        fakeRepository.decksList.add(deck)
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        viewModel.updateDeck(
            deck.copy(
                name = "New Name",
                splitSize = 30,
                autoContinue = true,
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            ),
        )
        advanceUntilIdle()

        val updated = fakeRepository.decksList.find { it.id == "d1" }
        assertEquals("New Name", updated?.name)
        assertEquals(30, updated?.splitSize)
        assertTrue(updated?.autoContinue == true)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, updated?.studyDirection)
    }

    @Test
    fun toggleStudyDirection_togglesBetweenTermFirstAndDescriptionFirst() = runTest {
        val deck = Deck(
            id = "d-dir",
            subjectId = "sub-1",
            name = "Direction Deck",
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        fakeRepository.decksList.add(deck)
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        viewModel.toggleStudyDirection("d-dir")
        advanceUntilIdle()
        assertEquals(
            StudyDirection.DESCRIPTION_TO_TERM,
            fakeRepository.decksList.find { it.id == "d-dir" }?.studyDirection,
        )

        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        viewModel.toggleStudyDirection("d-dir")
        advanceUntilIdle()
        assertEquals(
            StudyDirection.TERM_TO_DESCRIPTION,
            fakeRepository.decksList.find { it.id == "d-dir" }?.studyDirection,
        )
    }

    @Test
    fun loadDecks_calculatesPartsAndProgress() = runTest {
        val deck = Deck(id = "d1", subjectId = "sub-1", name = "英単語", splitSize = 50)
        fakeRepository.decksList.add(deck)

        // 120 cards -> 3 parts: Part 1 (1..50), Part 2 (51..100), Part 3 (101..120)
        for (i in 1..120) {
            fakeRepository.cardsList.add(
                Card(id = "c$i", deckId = "d1", term = "w$i", description = "m$i", orderIndex = i),
            )
        }

        fakeRepository.savedSession = StudySession(
            deckId = "d1",
            partIndex = 0,
            currentCardIndex = 25,
            isCompleted = false,
        )

        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        val models = viewModel.decksWithParts.value
        assertEquals(1, models.size)
        assertEquals(120, models[0].totalCardCount)
        assertEquals(3, models[0].parts.size)

        // Part 0 has session with progress 25
        val part0 = models[0].parts[0]
        assertEquals(0, part0.part.partIndex)
        assertEquals(50, part0.part.count)
        assertEquals(25, part0.session?.currentCardIndex)
    }

    @Test
    fun onSearchQueryChanged_matchingQuery_updatesSearchResults() = runTest {
        val c1 = Card(id = "c1", deckId = "d1", term = "Abundant", description = "豊富な")
        val c2 = Card(id = "c2", deckId = "d1", term = "Scarcity", description = "不足、希少")
        val c3 = Card(id = "c3", deckId = "d1", term = "Dog", description = "犬", userSupplement = "Canine friend")
        fakeRepository.cardsList.addAll(listOf(c1, c2, c3))

        viewModel.onSearchQueryChanged("Abund")
        advanceUntilIdle()

        assertEquals(1, viewModel.searchResults.value.size)
        assertEquals("Abundant", viewModel.searchResults.value[0].term)

        // Search by description
        viewModel.onSearchQueryChanged("希少")
        advanceUntilIdle()
        assertEquals(1, viewModel.searchResults.value.size)
        assertEquals("Scarcity", viewModel.searchResults.value[0].term)

        // Search by supplement note
        viewModel.onSearchQueryChanged("canine")
        advanceUntilIdle()
        assertEquals(1, viewModel.searchResults.value.size)
        assertEquals("Dog", viewModel.searchResults.value[0].term)

        // Empty query clears
        viewModel.onSearchQueryChanged("")
        advanceUntilIdle()
        assertTrue(viewModel.searchResults.value.isEmpty())
    }

    @Test
    fun clearSearch_resetsQueryAndResults() = runTest {
        fakeRepository.cardsList.add(Card(id = "c1", deckId = "d1", term = "Apple", description = "りんご"))
        viewModel.onSearchQueryChanged("Apple")
        advanceUntilIdle()
        assertEquals(1, viewModel.searchResults.value.size)

        viewModel.clearSearch()
        assertEquals("", viewModel.searchQuery.value)
        assertTrue(viewModel.searchResults.value.isEmpty())
    }

    @Test
    fun toggleBookmark_updatesSearchResultsAndSubjectCards() = runTest {
        val card = Card(id = "c1", deckId = "d1", term = "Apple", description = "りんご", isBookmarked = false)
        fakeRepository.cardsList.add(card)
        viewModel.onSearchQueryChanged("Apple")
        advanceUntilIdle()

        viewModel.toggleBookmark(card)
        advanceUntilIdle()

        val searchCard = viewModel.searchResults.value.find { it.id == "c1" }
        assertTrue(searchCard!!.isBookmarked)

        val repoCard = fakeRepository.cardsList.find { it.id == "c1" }
        assertTrue(repoCard!!.isBookmarked)
    }

    @Test
    fun updateCardNotes_updatesSearchResultsAndRepository() = runTest {
        val card = Card(id = "c1", deckId = "d1", term = "Apple", description = "りんご")
        fakeRepository.cardsList.add(card)
        viewModel.onSearchQueryChanged("Apple")
        advanceUntilIdle()

        viewModel.updateCardNotes("c1", "どんな果物？", "バラ科の植物")
        advanceUntilIdle()

        val searchCard = viewModel.searchResults.value.find { it.id == "c1" }
        assertEquals("どんな果物？", searchCard?.userQuestion)
        assertEquals("バラ科の植物", searchCard?.userSupplement)

        val repoCard = fakeRepository.cardsList.find { it.id == "c1" }
        assertEquals("どんな果物？", repoCard?.userQuestion)
        assertEquals("バラ科の植物", repoCard?.userSupplement)
    }

    @Test
    fun setRandomQuestionCount_updatesState() {
        assertEquals(10, viewModel.randomQuestionCount.value)
        viewModel.setRandomQuestionCount(20)
        assertEquals(20, viewModel.randomQuestionCount.value)
        viewModel.setRandomQuestionCount(-1)
        assertEquals(-1, viewModel.randomQuestionCount.value)
    }

    @Test
    fun loadAllSubjectCards_populatesSubjectCards() = runTest {
        val card1 = Card(id = "c1", deckId = "d1", term = "Front 1", description = "Back 1")
        val card2 = Card(id = "c2", deckId = "d1", term = "Front 2", description = "Back 2")
        fakeRepository.cardsList.addAll(listOf(card1, card2))

        viewModel.loadAllSubjectCards()
        advanceUntilIdle()

        assertEquals(2, viewModel.allSubjectCards.value.size)
    }

    @Test
    fun loadDecks_withCompletedParts_calculatesMasteryRateCorrectly() = runTest {
        val deck = Deck(id = "d1", subjectId = "sub-1", name = "Test Deck", splitSize = 2)
        val cards = listOf(
            Card(id = "c1", deckId = "d1", term = "f1", description = "b1"),
            Card(id = "c2", deckId = "d1", term = "f2", description = "b2"),
            Card(id = "c3", deckId = "d1", term = "f3", description = "b3"),
            Card(id = "c4", deckId = "d1", term = "f4", description = "b4"),
        )
        fakeRepository.decksList.add(deck)
        fakeRepository.cardsList.addAll(cards)
        fakeRepository.savedSession = StudySession(
            deckId = "d1",
            partIndex = 1,
            isCompleted = false,
            completedPartIndices = setOf(0),
        )
        fakeRepository.studyLogs.add(CardStudyLog(id = "l1", cardId = "c1", isCorrect = true, studiedAt = 1000L))
        fakeRepository.studyLogs.add(CardStudyLog(id = "l2", cardId = "c2", isCorrect = true, studiedAt = 2000L))
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        val uiModels = viewModel.decksWithParts.value
        assertEquals(1, uiModels.size)
        val deckModel = uiModels[0]
        assertEquals(2, deckModel.totalPartsCount)
        assertEquals(1, deckModel.completedPartsCount)
        assertEquals(2, deckModel.learnedCardCount)
        assertEquals(4, deckModel.totalCardCount)
        assertEquals(0.5f, deckModel.masteryRate, 0.001f)
        assertEquals(false, deckModel.isAllCompleted)

        assertEquals(true, deckModel.parts[0].isCompleted)
        assertEquals(false, deckModel.parts[0].isInProgress)
        assertEquals(false, deckModel.parts[1].isCompleted)
        assertEquals(true, deckModel.parts[1].isInProgress)
    }

    @Test
    fun loadDecks_allPartsCompleted_masteryRateIs100Percent() = runTest {
        val deck = Deck(id = "d1", subjectId = "sub-1", name = "Test Deck", splitSize = 2)
        val cards = listOf(
            Card(id = "c1", deckId = "d1", term = "f1", description = "b1"),
            Card(id = "c2", deckId = "d1", term = "f2", description = "b2"),
        )
        fakeRepository.decksList.add(deck)
        fakeRepository.cardsList.addAll(cards)
        fakeRepository.savedSession = StudySession(
            deckId = "d1",
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0),
        )
        fakeRepository.studyLogs.add(CardStudyLog(id = "l1", cardId = "c1", isCorrect = true, studiedAt = 1000L))
        fakeRepository.studyLogs.add(CardStudyLog(id = "l2", cardId = "c2", isCorrect = true, studiedAt = 2000L))
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        val deckModel = viewModel.decksWithParts.value[0]
        assertEquals(1, deckModel.completedPartsCount)
        assertEquals(1.0f, deckModel.masteryRate, 0.001f)
        assertEquals(true, deckModel.isAllCompleted)
        assertEquals(true, deckModel.parts[0].isCompleted)
    }

    @Test
    fun loadSubjectInfo_andUnarchiveSubject_updatesState() = runTest {
        val subject = Subject(id = "sub-1", name = "Test Subject", isArchived = true)
        fakeRepository.subjectsList.add(subject)

        viewModel.loadSubjectInfo()
        advanceUntilIdle()

        assertTrue(viewModel.isSubjectArchived.value)

        var unarchivedCallbackInvoked = false
        viewModel.unarchiveSubject {
            unarchivedCallbackInvoked = true
        }
        advanceUntilIdle()

        assertTrue(unarchivedCallbackInvoked)
        assertEquals(false, viewModel.isSubjectArchived.value)
        assertEquals(false, fakeRepository.subjectsList[0].isArchived)
    }

    @Test
    fun pastDayDecks_emitsUiModels_whenPastDayCardsExist() = runTest {
        val cardYesterday = Card(id = "c-y", deckId = "d-1", term = "apple", description = "りんご")
        val cardWeek = Card(id = "c-w", deckId = "d-1", term = "book", description = "本")
        val cardTwoWeeks = Card(id = "c-2w", deckId = "d-1", term = "cat", description = "猫")
        val cardThreeWeeks = Card(id = "c-3w", deckId = "d-1", term = "dog", description = "犬")
        val cardMonth = Card(id = "c-m", deckId = "d-1", term = "egg", description = "卵")

        fakeRepository.cardsList.addAll(listOf(cardYesterday, cardWeek, cardTwoWeeks, cardThreeWeeks, cardMonth))

        val map = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.of(2026, 11, 6),
                daysAgo = 1,
                cards = listOf(cardYesterday),
            ),
            PastDayDeckType.WEEK to PastDayGroup(
                type = PastDayDeckType.WEEK,
                targetDate = LocalDate.of(2026, 10, 30),
                daysAgo = 8,
                cards = listOf(cardWeek),
            ),
            PastDayDeckType.TWO_WEEKS to PastDayGroup(
                type = PastDayDeckType.TWO_WEEKS,
                targetDate = LocalDate.of(2026, 10, 22),
                daysAgo = 16,
                cards = listOf(cardTwoWeeks),
            ),
            PastDayDeckType.THREE_WEEKS to PastDayGroup(
                type = PastDayDeckType.THREE_WEEKS,
                targetDate = LocalDate.of(2026, 10, 14),
                daysAgo = 24,
                cards = listOf(cardThreeWeeks),
            ),
            PastDayDeckType.MONTH to PastDayGroup(
                type = PastDayDeckType.MONTH,
                targetDate = LocalDate.of(2026, 10, 1),
                daysAgo = 37,
                cards = listOf(cardMonth),
            ),
        )

        fakeRepository.pastDayFlow.value = map
        advanceUntilIdle()

        val models = viewModel.pastDayDecks.value
        assertEquals(5, models.size)

        assertEquals(
            listOf(
                PastDayDeckType.YESTERDAY,
                PastDayDeckType.WEEK,
                PastDayDeckType.TWO_WEEKS,
                PastDayDeckType.THREE_WEEKS,
                PastDayDeckType.MONTH,
            ),
            models.map { it.type },
        )
        assertEquals(
            listOf("昨日のカード", "7日前のカード", "14日前のカード", "21日前のカード", "先月のカード"),
            models.map { it.deck.name },
        )
        assertTrue(models.all { it.targetDateDescription == null })
    }

    @Test
    fun pastDayDecks_defaultsToZeroProgressDespitePriorCorrectLogs_andTracksTodaySessionProgress() = runTest {
        val c1 = Card(id = "c-y1", deckId = "d-1", term = "apple", description = "りんご")
        val c2 = Card(id = "c-y2", deckId = "d-1", term = "book", description = "本")
        val c3 = Card(id = "c-y3", deckId = "d-1", term = "cat", description = "猫")
        fakeRepository.cardsList.addAll(listOf(c1, c2, c3))

        val yesterdayMillis = PastDayDecksCalculator.startOfTodayEpochMillis() - 3_600_000L
        fakeRepository.studyLogs.addAll(
            listOf(
                CardStudyLog(id = "ly1", cardId = "c-y1", isCorrect = true, studiedAt = yesterdayMillis),
                CardStudyLog(id = "ly2", cardId = "c-y2", isCorrect = true, studiedAt = yesterdayMillis),
                CardStudyLog(id = "ly3", cardId = "c-y3", isCorrect = true, studiedAt = yesterdayMillis),
            ),
        )

        fakeRepository.pastDayFlow.value = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.now().minusDays(1),
                daysAgo = 1,
                cards = listOf(c1, c2, c3),
            ),
        )
        advanceUntilIdle()

        // Must start at 0% (0/3) despite all cards having isCorrect = true from yesterday
        var model = viewModel.pastDayDecks.value.single()
        assertEquals(0, model.learnedCardCount)
        assertEquals(0f, model.masteryRate, 0.001f)
        assertFalse(model.isAllCompleted)
        assertNull(model.parts.single().session)

        // In-progress same-day session -> reflects partial progress (1/3)
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_yesterday_sub-1",
                partIndex = 0,
                currentCardIndex = 1,
                queueCardIds = listOf("c-y2", "c-y3"),
                isCompleted = false,
                lastStudiedAt = System.currentTimeMillis(),
            ),
        )
        advanceUntilIdle()

        model = viewModel.pastDayDecks.value.single()
        assertEquals(1, model.learnedCardCount)
        assertEquals(1f / 3f, model.masteryRate, 0.001f)
        assertFalse(model.isAllCompleted)

        // Completed same-day session -> reaches 100% (3/3) and completed badge
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_yesterday_sub-1",
                partIndex = 0,
                currentCardIndex = 3,
                queueCardIds = emptyList(),
                isCompleted = true,
                completedPartIndices = setOf(0),
                lastStudiedAt = System.currentTimeMillis(),
            ),
        )
        advanceUntilIdle()

        model = viewModel.pastDayDecks.value.single()
        assertEquals(3, model.learnedCardCount)
        assertEquals(1f, model.masteryRate, 0.001f)
        assertTrue(model.isAllCompleted)
    }

    @Test
    fun pastDayDecks_ignoresStaleCompletedSessionFromPreviousDay() = runTest {
        val c1 = Card(id = "c-y1", deckId = "d-1", term = "apple", description = "りんご")
        fakeRepository.cardsList.add(c1)
        val yesterdayMillis = PastDayDecksCalculator.startOfTodayEpochMillis() - 3_600_000L
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_yesterday_sub-1",
                partIndex = 0,
                currentCardIndex = 1,
                queueCardIds = emptyList(),
                isCompleted = true,
                completedPartIndices = setOf(0),
                lastStudiedAt = yesterdayMillis,
            ),
        )

        fakeRepository.pastDayFlow.value = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.now().minusDays(1),
                daysAgo = 1,
                cards = listOf(c1),
            ),
        )
        advanceUntilIdle()

        val model = viewModel.pastDayDecks.value.single()
        assertEquals(0, model.learnedCardCount)
        assertEquals(0f, model.masteryRate, 0.001f)
        assertFalse(model.isAllCompleted)
        assertNull(model.parts.single().session)
    }

    @Test
    fun observeLearnedCardsInSubject_updatesStateFlow() = runTest {
        val learned = listOf(
            Card(id = "c1", deckId = "deck-1", term = "A", description = "あ"),
            Card(id = "c2", deckId = "deck-1", term = "B", description = "い"),
        )
        fakeRepository.learnedCardsFlow.value = learned
        advanceUntilIdle()

        assertEquals(2, viewModel.learnedCardsInSubject.value.size)
    }

    @Test
    fun pastDayDecks_excludesSnoozedCards_hidesAllSnoozedGroups_andUpdatesOnUnsnooze() = runTest {
        val future = System.currentTimeMillis() + 86_400_000L
        val yActive = Card(id = "c-y-act", deckId = "d-1", term = "apple", description = "りんご")
        val ySnoozed = Card(
            id = "c-y-snz",
            deckId = "d-1",
            term = "banana",
            description = "バナナ",
            snoozedUntil = future,
            snoozeLevel = 1,
        )
        val wSnoozed = Card(
            id = "c-w-snz",
            deckId = "d-1",
            term = "cherry",
            description = "さくらんぼ",
            snoozedUntil = future,
            snoozeLevel = 1,
        )
        fakeRepository.saveCards(listOf(yActive, ySnoozed, wSnoozed))
        fakeRepository.pastDayFlow.value = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.now().minusDays(1),
                daysAgo = 1,
                cards = listOf(yActive, ySnoozed),
            ),
            PastDayDeckType.WEEK to PastDayGroup(
                type = PastDayDeckType.WEEK,
                targetDate = LocalDate.now().minusDays(7),
                daysAgo = 7,
                cards = listOf(wSnoozed),
            ),
        )
        advanceUntilIdle()

        var models = viewModel.pastDayDecks.value
        assertEquals(listOf(PastDayDeckType.YESTERDAY), models.map { it.type })
        assertEquals(1, models.single().totalCount)
        assertEquals(1, models.single().parts.single().activeCount)

        // スヌーズ解除で WEEK グループが再表示される
        viewModel.unsnoozeCard(wSnoozed)
        advanceUntilIdle()

        models = viewModel.pastDayDecks.value
        assertEquals(listOf(PastDayDeckType.YESTERDAY, PastDayDeckType.WEEK), models.map { it.type })
        assertEquals(1, models[1].totalCount)
    }

    @Test
    fun loadDecks_populatesStudiedCardCount() = runTest {
        val deck = Deck(id = "d1", subjectId = "sub-1", name = "Deck 1", splitSize = 50)
        fakeRepository.decksList.add(deck)
        fakeRepository.cardsList.addAll(
            listOf(
                Card(id = "c1", deckId = "d1", term = "A", description = "あ"),
                Card(id = "c2", deckId = "d1", term = "B", description = "い"),
            ),
        )
        fakeRepository.studyLogs.addAll(
            listOf(
                CardStudyLog(id = "l1", cardId = "c1", isCorrect = true),
                CardStudyLog(id = "l2", cardId = "c2", isCorrect = false),
            ),
        )
        fakeRepository.triggerDecksUpdate()

        viewModel.loadDecks()
        advanceUntilIdle()

        val models = viewModel.decksWithParts.value
        assertEquals(1, models.size)
        assertEquals(2, models[0].studiedCardCount)
        assertEquals(1, models[0].learnedCardCount)
    }

    @Test
    fun loadDecks_withSnoozedCards_calculatesActiveCountsExcludingSnooze() = runTest {
        val testDeck = Deck(id = "d-snooze", subjectId = "sub-1", name = "スヌーズデッキ", splitSize = 50)
        fakeRepository.decksList.add(testDeck)
        val now = System.currentTimeMillis()
        fakeRepository.cardsList.addAll(
            listOf(
                Card(id = "sc1", deckId = "d-snooze", term = "A", description = "あ"),
                Card(id = "sc2", deckId = "d-snooze", term = "B", description = "い", snoozedUntil = now + 86400000L, snoozeLevel = 1),
            ),
        )
        fakeRepository.studyLogs.addAll(
            listOf(
                CardStudyLog(id = "sl1", cardId = "sc1", isCorrect = true),
                CardStudyLog(id = "sl2", cardId = "sc2", isCorrect = true),
            ),
        )
        fakeRepository.triggerDecksUpdate()

        viewModel.loadDecks()
        advanceUntilIdle()

        val models = viewModel.decksWithParts.value
        val model = models.find { it.deck.id == "d-snooze" }!!
        assertEquals(2, model.totalCardCount)
        assertEquals(2, model.studiedCardCount)
        // Active counts must exclude the snoozed card
        assertEquals(1, model.activeCardCount)
        assertEquals(1, model.activeStudiedCardCount)
    }

    @Test
    fun deleteDeck_andReactiveCardAndSessionFlows_updateCountsAndAllSubjectCardsImmediately() = runTest {
        val deck = Deck(id = "d-react", subjectId = "sub-1", name = "Reactive Deck", splitSize = 50)
        val c1 = Card(id = "rc1", deckId = deck.id, term = "apple", description = "りんご")
        fakeRepository.saveDeck(deck)
        fakeRepository.saveCards(listOf(c1))
        advanceUntilIdle()

        assertEquals(1, viewModel.allSubjectCards.value.size)
        assertEquals(1, viewModel.decksWithParts.value.single().activeCardCount)

        // Snoozing card updates decksWithParts reactively without manual loadDecks()
        viewModel.snoozeCard(c1)
        advanceUntilIdle()
        assertEquals(0, viewModel.decksWithParts.value.single().activeCardCount)

        // Deleting last deck cascades cards out of allSubjectCards
        viewModel.deleteDeck(deck.id)
        advanceUntilIdle()
        assertTrue(viewModel.decksWithParts.value.isEmpty())
        assertTrue(viewModel.allSubjectCards.value.isEmpty())
    }

    @Test
    fun onSearchQueryChanged_rapidChangeAndClear_ignoresStaleResults() = runTest {
        val slowGate = CompletableDeferred<Unit>()
        val c1 = Card(id = "q1", deckId = "d1", term = "alpha", description = "最初")
        val c2 = Card(id = "q2", deckId = "d1", term = "alphabet", description = "ABC")
        fakeRepository.saveCards(listOf(c1, c2))
        fakeRepository.searchHooks["al"] = {
            slowGate.await()
            listOf(c1, c2)
        }

        // Start slower first query then immediately clear before it completes
        viewModel.onSearchQueryChanged("al")
        testScheduler.runCurrent()
        assertTrue(viewModel.isSearching.value)

        viewModel.clearSearch()
        slowGate.complete(Unit)
        advanceUntilIdle()

        assertEquals("", viewModel.searchQuery.value)
        assertTrue(viewModel.searchResults.value.isEmpty())
        assertFalse(viewModel.isSearching.value)
    }

    @Test
    fun loadDecks_activeIncompleteSessionOverridesStaleCompletedPart() = runTest {
        val deck = Deck(id = "d-retry-comp", subjectId = "sub-1", name = "再開優先テスト", splitSize = 2)
        fakeRepository.decksList.add(deck)
        fakeRepository.cardsList.addAll(
            listOf(
                Card(id = "c1", deckId = deck.id, term = "A", description = "1"),
                Card(id = "c2", deckId = deck.id, term = "B", description = "2"),
                Card(id = "c3", deckId = deck.id, term = "C", description = "3"),
            ),
        )
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 0,
                currentCardIndex = 1,
                queueCardIds = listOf("c2"),
                isCompleted = false,
                completedPartIndices = setOf(0, 1),
            ),
        )
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        val parts = viewModel.decksWithParts.value.single().parts
        assertFalse(parts[0].isCompleted)
        assertTrue(parts[0].isInProgress)
        assertTrue(parts[1].isCompleted)
    }

    @Test
    fun loadDecks_partActiveCount_includesActiveCarriedOverCardsOnlyForActiveSessionPart() = runTest {
        val deck = Deck(id = "d-carry-count", subjectId = "sub-1", name = "持ち越し件数", splitSize = 5)
        fakeRepository.decksList.add(deck)
        fakeRepository.cardsList.addAll(
            listOf(
                Card(id = "c1", deckId = deck.id, term = "W1", description = "1"),
                Card(
                    id = "c2",
                    deckId = deck.id,
                    term = "W2",
                    description = "2",
                    snoozedUntil = System.currentTimeMillis() + 86_400_000L,
                    snoozeLevel = 1,
                ),
                Card(id = "c3", deckId = deck.id, term = "W3", description = "3"),
                Card(id = "c4", deckId = deck.id, term = "W4", description = "4"),
                Card(id = "c5", deckId = deck.id, term = "W5", description = "5"),
                Card(id = "c6", deckId = deck.id, term = "W6", description = "6"),
                Card(id = "c7", deckId = deck.id, term = "W7", description = "7"),
                Card(id = "c8", deckId = deck.id, term = "W8", description = "8"),
                Card(id = "c9", deckId = deck.id, term = "W9", description = "9"),
                Card(id = "c10", deckId = deck.id, term = "W10", description = "10"),
            ),
        )
        // Part 1 再開セッションに c1 (有効) と c2 (スヌーズ中) と c6 (Part 1内重複) が含まれる場合
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 1,
                currentCardIndex = 0,
                queueCardIds = listOf("c6", "c1", "c7", "c8", "c9", "c10"),
                isCompleted = false,
                completedPartIndices = setOf(0),
                carriedOverCardIds = listOf("c1", "c2", "c6"),
            ),
        )
        fakeRepository.triggerDecksUpdate()
        advanceUntilIdle()

        val parts = viewModel.decksWithParts.value.single().parts
        assertEquals(4, parts[0].activeCount)
        assertEquals(6, parts[1].activeCount)
        assertTrue(parts[1].isInProgress)

        // Part 1 が完了済みの場合は持ち越し加算しない
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 1,
                currentCardIndex = 6,
                isCompleted = true,
                completedPartIndices = setOf(0, 1),
                carriedOverCardIds = listOf("c1"),
            ),
        )
        advanceUntilIdle()

        val completedParts = viewModel.decksWithParts.value.single().parts
        assertEquals(5, completedParts[1].activeCount)
    }

    @Test
    fun observePastDayDecks_partActiveCount_countsDirectionEncodedCarriedOverCardsCorrectly() = runTest {
        val pastDeck = Deck(
            id = "${PastDayDeckType.YESTERDAY.idPrefix}sub-1",
            subjectId = "sub-1",
            name = PastDayDeckType.YESTERDAY.title,
            splitSize = 5,
            autoContinue = true,
        )
        fakeRepository.decksList.add(pastDeck)

        val c1 = Card(id = "c1", deckId = "d-1", term = "W1", description = "1")
        val c2 = Card(id = "c2", deckId = "d-1", term = "W2", description = "2")
        val c3Snoozed = Card(
            id = "c3",
            deckId = "d-1",
            term = "W3",
            description = "3",
            snoozedUntil = System.currentTimeMillis() + 86_400_000L,
            snoozeLevel = 1,
        )
        val c4 = Card(id = "c4", deckId = "d-1", term = "W4", description = "4")
        val c5 = Card(id = "c5", deckId = "d-1", term = "W5", description = "5")
        val c6 = Card(id = "c6", deckId = "d-1", term = "W6", description = "6")
        val entries = listOf(
            PastDayCardEntry(c1, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c2, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c3Snoozed, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c4, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c5, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c6, StudyDirection.TERM_TO_DESCRIPTION),
            PastDayCardEntry(c1, StudyDirection.DESCRIPTION_TO_TERM),
        )
        fakeRepository.pastDayFlow.value = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.now().minusDays(1),
                daysAgo = 1L,
                cards = entries.map { it.card },
                entries = entries,
            ),
        )
        // スヌーズ中の c3 を除外した残り6件が Part 0 (5件) / Part 1 (c1(DESC) 1件) に分割される
        // Part 1 再開セッションには Part 0 からの持ち越し (c1(TERM)有効, c2(TERM)有効, c3(TERM)スヌーズ中, c1(DESC)重複) を含む
        fakeRepository.saveSession(
            StudySession(
                deckId = pastDeck.id,
                partIndex = 1,
                currentCardIndex = 2,
                queueCardIds = listOf("${c1.id}|${StudyDirection.TERM_TO_DESCRIPTION.name}"),
                isCompleted = false,
                lastStudiedAt = System.currentTimeMillis(),
                completedPartIndices = setOf(0),
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
                carriedOverCardIds = listOf(
                    "${c1.id}|${StudyDirection.TERM_TO_DESCRIPTION.name}",
                    "${c2.id}|${StudyDirection.TERM_TO_DESCRIPTION.name}",
                    "${c3Snoozed.id}|${StudyDirection.TERM_TO_DESCRIPTION.name}",
                    "${c1.id}|${StudyDirection.DESCRIPTION_TO_TERM.name}",
                ),
            ),
        )
        advanceUntilIdle()

        val yesterdayModel = viewModel.pastDayDecks.value.single()
        assertEquals(6, yesterdayModel.totalCount)
        assertEquals(5, yesterdayModel.parts[0].activeCount)
        assertEquals(3, yesterdayModel.parts[1].activeCount)
        assertEquals(6, yesterdayModel.learnedCardCount)
    }

    @Test
    fun observeBookmarks_cleansUpSessionWhenEmpty_andExcludesSnoozedFromActiveCounts() = runTest {
        val c1 = Card(id = "b1", deckId = "d1", term = "Apple", description = "りんご", isBookmarked = true)
        val c2 = Card(
            id = "b2",
            deckId = "d1",
            term = "Banana",
            description = "バナナ",
            isBookmarked = true,
            snoozedUntil = System.currentTimeMillis() + 86400000L,
            snoozeLevel = 1,
        )
        fakeRepository.studyLogs.add(CardStudyLog(id = "l1", cardId = "b1", isCorrect = true))
        fakeRepository.saveSession(StudySession(deckId = "bookmark_sub-1", partIndex = 0, isCompleted = false))
        fakeRepository.bookmarkedFlow.value = listOf(c1, c2)
        advanceUntilIdle()

        val model = viewModel.bookmarkDeckUiModel.value!!
        assertEquals(2, model.totalCount)
        assertEquals(1, model.activeCount)
        assertEquals(1, model.activeLearnedCardCount)
        assertEquals(1f, model.masteryRate, 0.001f)
        assertEquals(1, model.parts.single().activeCount)

        fakeRepository.bookmarkedFlow.value = emptyList()
        advanceUntilIdle()

        assertNull(viewModel.bookmarkDeckUiModel.value)
        assertNull(fakeRepository.getSession("bookmark_sub-1"))
    }

    @Test
    fun updateDeck_whenSplitSizeChanges_deletesSession_andPreservesWhenUnchanged() = runTest {
        val deck = Deck(id = "d-split-reset", subjectId = "sub-1", name = "分割変更", splitSize = 50)
        fakeRepository.saveDeck(deck)
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 0,
                currentCardIndex = 5,
                completedPartIndices = setOf(0),
            ),
        )
        advanceUntilIdle()

        // splitSize 以外の変更ではセッションを維持する
        viewModel.updateDeck(deck.copy(name = "名前変更のみ"))
        advanceUntilIdle()
        assertEquals(deck.id, fakeRepository.getSession(deck.id)?.deckId)

        // splitSize 変更時はセッションを削除する
        viewModel.updateDeck(deck.copy(name = "分割変更", splitSize = 25))
        advanceUntilIdle()
        assertNull(fakeRepository.getSession(deck.id))
    }

    @Test
    fun updateDeck_onPastDayDeck_refreshesPastDayUiModels_andTracksAutoContinueAndSplitSize() = runTest {
        val c1 = Card(id = "c-y1", deckId = "d-1", term = "A", description = "あ")
        val c2 = Card(id = "c-y2", deckId = "d-1", term = "B", description = "い")
        val c3 = Card(id = "c-y3", deckId = "d-1", term = "C", description = "う")
        fakeRepository.cardsList.addAll(listOf(c1, c2, c3))
        fakeRepository.saveDeck(
            Deck(
                id = "past_yesterday_sub-1",
                subjectId = "sub-1",
                name = "昨日のカード",
                splitSize = 50,
                autoContinue = true,
            ),
        )
        fakeRepository.pastDayFlow.value = mapOf(
            PastDayDeckType.YESTERDAY to PastDayGroup(
                type = PastDayDeckType.YESTERDAY,
                targetDate = LocalDate.now().minusDays(1),
                daysAgo = 1,
                cards = listOf(c1, c2, c3),
            ),
        )
        advanceUntilIdle()

        var model = viewModel.pastDayDecks.value.single()
        assertTrue(model.deck.autoContinue)
        assertEquals(1, model.parts.size)
        assertEquals(0, model.startPartIndex)
        assertFalse(model.hasResumableSession)

        // 自動継続OFF・分割枚数2・シャッフルON・説明→ことばへ更新
        viewModel.updateDeck(
            model.deck.copy(
                splitSize = 2,
                autoContinue = false,
                shuffleMode = true,
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            ),
        )
        advanceUntilIdle()

        model = viewModel.pastDayDecks.value.single()
        assertFalse(model.deck.autoContinue)
        assertTrue(model.deck.shuffleMode)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, model.deck.studyDirection)
        assertEquals(2, model.parts.size)
        assertEquals(0, model.startPartIndex)
        assertFalse(model.hasResumableSession)

        // Part 0 完了後にPart 1 が残っている場合は startPartIndex=1 / hasResumableSession=true
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_yesterday_sub-1",
                partIndex = 0,
                currentCardIndex = 2,
                isCompleted = true,
                completedPartIndices = setOf(0),
                lastStudiedAt = System.currentTimeMillis(),
            ),
        )
        advanceUntilIdle()

        model = viewModel.pastDayDecks.value.single()
        assertEquals(1, model.startPartIndex)
        assertTrue(model.hasResumableSession)

        // 全パート完了後は先頭(0)に戻り hasResumableSession=false
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_yesterday_sub-1",
                partIndex = 1,
                currentCardIndex = 1,
                isCompleted = true,
                completedPartIndices = setOf(0, 1),
                lastStudiedAt = System.currentTimeMillis(),
            ),
        )
        advanceUntilIdle()

        model = viewModel.pastDayDecks.value.single()
        assertEquals(0, model.startPartIndex)
        assertFalse(model.hasResumableSession)
    }

    @Test
    fun regularDeck_separatesProgressAndPartSessionsPerStudyDirection() = runTest {
        val deck = Deck(
            id = "d-dual",
            subjectId = "sub-1",
            name = "両向きテスト",
            splitSize = 5,
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val c1 = Card(id = "c-1", deckId = deck.id, term = "T1", description = "D1")
        val c2 = Card(id = "c-2", deckId = deck.id, term = "T2", description = "D2")
        fakeRepository.saveDeck(deck)
        fakeRepository.saveCards(listOf(c1, c2))
        fakeRepository.studyLogs.addAll(
            listOf(
                CardStudyLog("l-t1", c1.id, isCorrect = true, studiedAt = 1000L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
                CardStudyLog("l-t2", c2.id, isCorrect = true, studiedAt = 1100L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
            ),
        )
        fakeRepository.saveSession(
            StudySession(
                deckId = deck.id,
                partIndex = 0,
                isCompleted = true,
                completedPartIndices = setOf(0),
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
            ),
        )
        advanceUntilIdle()

        var model = viewModel.decksWithParts.value.first { it.deck.id == deck.id }
        assertEquals(1f, model.masteryRate, 0.001f)
        assertTrue(model.parts.single().isCompleted)

        // Toggle to DESCRIPTION_TO_TERM: progress drops to 0% and part completion is independent
        viewModel.toggleStudyDirection(deck.id)
        advanceUntilIdle()

        model = viewModel.decksWithParts.value.first { it.deck.id == deck.id }
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, model.deck.studyDirection)
        assertEquals(0f, model.masteryRate, 0.001f)
        assertFalse(model.parts.single().isCompleted)

        // Toggle back to TERM_TO_DESCRIPTION: both masteryRate and Part completion remain preserved
        viewModel.toggleStudyDirection(deck.id)
        advanceUntilIdle()

        model = viewModel.decksWithParts.value.first { it.deck.id == deck.id }
        assertEquals(1f, model.masteryRate, 0.001f)
        assertTrue(model.parts.single().isCompleted)
    }

    @Test
    fun bookmarkDeckProgress_tracksLatestLogInBookmarkedDirectionOnly() = runTest {
        val deckDesc = Deck(
            id = "d-hum",
            subjectId = "sub-1",
            name = "人文学",
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val c1 = Card(
            id = "c-bm-dir",
            deckId = deckDesc.id,
            term = "T",
            description = "D",
            isBookmarked = true,
            bookmarkedDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        fakeRepository.saveDeck(deckDesc)
        fakeRepository.cardsList.add(c1)
        fakeRepository.bookmarkedFlow.value = listOf(c1)
        // Latest log overall is correct in TERM_TO_DESCRIPTION, but DESCRIPTION_TO_TERM was missed
        fakeRepository.studyLogs.addAll(
            listOf(
                CardStudyLog("l-desc", c1.id, isCorrect = false, studiedAt = 1000L, studyDirection = StudyDirection.DESCRIPTION_TO_TERM),
                CardStudyLog("l-term", c1.id, isCorrect = true, studiedAt = 2000L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
            ),
        )
        advanceUntilIdle()

        val bm = viewModel.bookmarkDeckUiModel.value!!
        assertEquals(0, bm.activeLearnedCardCount)
        assertEquals(0f, bm.masteryRate, 0.001f)
    }

    @Test
    fun updateDeck_onBookmarkDeck_resplitsPartsUpdatesAutoSpeakAndResetsSession() = runTest {
        val bmCards = (1..7).map { i ->
            Card(id = "bm-$i", deckId = "d-1", term = "Term$i", description = "Desc$i", isBookmarked = true)
        }
        fakeRepository.saveDeck(Deck(id = "d-1", subjectId = "sub-1", name = "基礎"))
        fakeRepository.cardsList.addAll(bmCards)
        fakeRepository.bookmarkedFlow.value = bmCards
        fakeRepository.saveSession(
            StudySession(deckId = "bookmark_sub-1", partIndex = 0, currentCardIndex = 2),
        )
        advanceUntilIdle()

        val initialBm = viewModel.bookmarkDeckUiModel.value!!
        assertEquals(1, initialBm.parts.size)
        assertEquals(10, initialBm.deck.splitSize)
        assertTrue(initialBm.deck.autoContinue)

        viewModel.updateDeck(
            initialBm.deck.copy(
                splitSize = 3,
                autoSpeak = true,
                shuffleMode = true,
                autoContinue = false,
            ),
        )
        advanceUntilIdle()

        val updatedBm = viewModel.bookmarkDeckUiModel.value!!
        assertEquals(3, updatedBm.deck.splitSize)
        assertTrue(updatedBm.deck.autoSpeak)
        assertTrue(updatedBm.deck.shuffleMode)
        assertFalse(updatedBm.deck.autoContinue)
        assertEquals(3, updatedBm.parts.size)
        assertEquals(listOf(3, 3, 1), updatedBm.parts.map { it.activeCount })
        assertNull(fakeRepository.getSession("bookmark_sub-1", StudyDirection.TERM_TO_DESCRIPTION))
    }

    private class FakeDeckRepository : WordsRepository {
        val subjectsList = mutableListOf<Subject>()
        val decksList = mutableListOf<Deck>()
        val cardsList = mutableListOf<Card>()
        val decksFlow = MutableStateFlow<List<Deck>>(emptyList())
        val allCardsFlow = MutableStateFlow<List<Card>>(emptyList())
        val studyLogsFlow = MutableStateFlow<List<CardStudyLog>>(emptyList())
        val searchHooks = mutableMapOf<String, suspend () -> List<Card>>()
        var savedSession: StudySession? = null
        val sessionsFlow = MutableStateFlow<Map<String, StudySession>>(emptyMap())

        fun triggerDecksUpdate() {
            decksFlow.value = decksList.toList()
        }

        private fun syncCardsFlow() {
            allCardsFlow.value = cardsList.toList()
        }

        override fun getAllSubjects(): Flow<List<Subject>> = MutableStateFlow(subjectsList)
        override suspend fun getSubjectById(id: String): Subject? = subjectsList.find { it.id == id }
        override suspend fun saveSubject(subject: Subject) {
            subjectsList.removeIf { it.id == subject.id }
            subjectsList.add(subject)
        }
        override suspend fun deleteSubject(id: String) {
        }

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = decksFlow
        override suspend fun getDeckById(deckId: String): Deck? = decksList.find { it.id == deckId }
        override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck {
            val id = "bookmark_$subjectId"
            val existing = decksList.find { it.id == id }
            if (existing != null) return existing
            val newDeck = Deck(
                id = id,
                subjectId = subjectId,
                name = "苦手単語（ブックマーク）",
                splitSize = Deck.DEFAULT_SPLIT_SIZE,
            )
            decksList.add(newDeck)
            return newDeck
        }
        override suspend fun getOrCreatePastDayDeck(subjectId: String, type: PastDayDeckType): Deck {
            val id = "${type.idPrefix}$subjectId"
            val existing = decksList.find { it.id == id }
            if (existing != null) return existing
            val newDeck = Deck(
                id = id,
                subjectId = subjectId,
                name = type.title,
                splitSize = Deck.DEFAULT_SPLIT_SIZE,
            )
            decksList.add(newDeck)
            return newDeck
        }
        override suspend fun saveDeck(deck: Deck) {
            decksList.removeIf { it.id == deck.id }
            decksList.add(deck)
            triggerDecksUpdate()
        }
        override suspend fun deleteDeck(deckId: String) {
            decksList.removeIf { it.id == deckId }
            cardsList.removeIf { it.deckId == deckId }
            syncCardsFlow()
            triggerDecksUpdate()
        }

        override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
            allCardsFlow.map { list -> list.filter { it.deckId == deckId } }
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
            cardsList.filter { it.deckId == deckId }
        override suspend fun getCardById(cardId: String): Card? = cardsList.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {
            cardsList.removeIf { it.id == card.id }
            cardsList.add(card)
            syncCardsFlow()
        }
        override suspend fun saveCards(newCards: List<Card>) {
            cardsList.addAll(newCards)
            syncCardsFlow()
        }
        override suspend fun deleteCard(cardId: String) {
            cardsList.removeIf { it.id == cardId }
            syncCardsFlow()
        }
        override suspend fun snoozeCard(cardId: String): Card? {
            val idx = cardsList.indexOfFirst { it.id == cardId }
            if (idx == -1) return null
            val current = cardsList[idx]
            val next = com.aidomari.app.domain.util.CardSnoozeCalculator.calculateNextSnooze(current.snoozeLevel)
            val updated = current.copy(snoozedUntil = next.snoozedUntil, snoozeLevel = next.newLevel)
            cardsList[idx] = updated
            syncCardsFlow()
            return updated
        }
        override suspend fun unsnoozeCard(cardId: String): Card? {
            val idx = cardsList.indexOfFirst { it.id == cardId }
            if (idx == -1) return null
            val updated = cardsList[idx].copy(snoozedUntil = null, snoozeLevel = 0)
            cardsList[idx] = updated
            syncCardsFlow()
            return updated
        }
        val bookmarkedFlow = MutableStateFlow<List<Card>>(emptyList())
        val learnedCardsFlow = MutableStateFlow<List<Card>>(emptyList())
        val pastDayFlow = MutableStateFlow<Map<PastDayDeckType, PastDayGroup>>(emptyMap())

        override fun getLearnedCardsBySubject(subjectId: String): Flow<List<Card>> = learnedCardsFlow
        override suspend fun getLearnedCardsBySubjectSync(subjectId: String): List<Card> = learnedCardsFlow.value
        override fun getLearnedCardsByDeck(deckId: String): Flow<List<Card>> =
            MutableStateFlow(learnedCardsFlow.value.filter { it.deckId == deckId })
        override suspend fun getLearnedCardsByDeckSync(deckId: String): List<Card> =
            learnedCardsFlow.value.filter { it.deckId == deckId }

        override fun getPastDayCardsBySubject(subjectId: String): Flow<Map<PastDayDeckType, PastDayGroup>> = pastDayFlow

        override suspend fun setBookmark(
            cardId: String,
            isBookmarked: Boolean,
            bookmarkedDirection: StudyDirection?,
        ) {
            val idx = cardsList.indexOfFirst { it.id == cardId }
            if (idx != -1) {
                val card = cardsList[idx]
                val resolvedDir = if (isBookmarked) {
                    bookmarkedDirection ?: decksList.find { it.id == card.deckId }?.studyDirection
                        ?: StudyDirection.TERM_TO_DESCRIPTION
                } else {
                    null
                }
                cardsList[idx] = card.copy(
                    isBookmarked = isBookmarked,
                    bookmarkedDirection = resolvedDir,
                )
            }
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = bookmarkedFlow
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> {
            searchHooks[query]?.let { return it() }
            return cardsList.filter {
                it.term.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true) ||
                    it.userQuestion.contains(query, ignoreCase = true) ||
                    it.userSupplement.contains(query, ignoreCase = true)
            }
        }
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cardsList
        override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> =
            allCardsFlow.drop(1).onStart { emit(cardsList.toList()) }
        override fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> =
            sessionsFlow.map { it.values.toList() }
        override fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> = studyLogsFlow

        override suspend fun getSession(
            deckId: String,
            studyDirection: StudyDirection,
        ): StudySession? {
            val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
            return sessionsFlow.value.values.find {
                it.deckId == deckId && it.studyDirection == canonicalDir
            } ?: savedSession?.takeIf { it.deckId == deckId && it.studyDirection == canonicalDir }
        }
        override fun getSessionFlow(
            deckId: String,
            studyDirection: StudyDirection,
        ): Flow<StudySession?> {
            val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
            return sessionsFlow.map { map ->
                map.values.find { it.deckId == deckId && it.studyDirection == canonicalDir }
                    ?: savedSession?.takeIf { it.deckId == deckId && it.studyDirection == canonicalDir }
            }
        }
        override suspend fun saveSession(session: StudySession) {
            val canonicalDir = StudyDirection.canonicalSessionDirection(session.deckId, session.studyDirection)
            val normalized = session.copy(studyDirection = canonicalDir)
            savedSession = normalized
            val key = "${normalized.deckId}|${canonicalDir.name}"
            sessionsFlow.value = sessionsFlow.value + (key to normalized)
        }
        override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {
            if (studyDirection == null) {
                if (savedSession?.deckId == deckId) savedSession = null
                sessionsFlow.value = sessionsFlow.value.filterValues { it.deckId != deckId }
            } else {
                val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, studyDirection)
                if (savedSession?.deckId == deckId && savedSession?.studyDirection == canonicalDir) {
                    savedSession = null
                }
                val key = "$deckId|${canonicalDir.name}"
                sessionsFlow.value = sessionsFlow.value - key
            }
        }

        val studyLogs = mutableListOf<CardStudyLog>()
        override suspend fun getLatestLogsForDeckSync(deckId: String): List<CardStudyLog> {
            val deckDirection = decksList.find { it.id == deckId }?.studyDirection
                ?: StudyDirection.TERM_TO_DESCRIPTION
            val deckCardIds = cardsList.filter { it.deckId == deckId }.map { it.id }.toSet()
            return studyLogs
                .filter { it.cardId in deckCardIds && it.studyDirection == deckDirection }
                .groupBy { it.cardId }
                .mapValues { (_, logs) -> logs.maxByOrNull { it.studiedAt }!! }
                .values
                .toList()
        }

        override suspend fun getRecentLogsForCard(cardId: String, limit: Int): List<CardStudyLog> =
            studyLogs.filter { it.cardId == cardId }.sortedByDescending { it.studiedAt }.take(limit)
    }
}
