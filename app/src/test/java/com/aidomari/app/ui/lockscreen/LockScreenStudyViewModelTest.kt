package com.aidomari.app.ui.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.test.core.app.ApplicationProvider
import com.aidomari.app.core.lockscreen.LockScreenPreferences
import com.aidomari.app.core.lockscreen.LockScreenTarget
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockScreenStudyViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeLockScreenRepository
    private lateinit var preferences: LockScreenPreferences
    private lateinit var viewModel: LockScreenStudyViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("aidomari_lock_screen_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        preferences = LockScreenPreferences(context)
        fakeRepository = FakeLockScreenRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadRandomCard_whenCardsExist_populatesCardAndLanguage() = runTest {
        val subject = Subject(id = "sub-1", name = "英語", ttsLanguage = "en-US")
        val deck = Deck(id = "deck-1", subjectId = "sub-1", name = "単語帳")
        val card = Card(id = "card-1", deckId = "deck-1", term = "apple", description = "りんご")
        fakeRepository.subjects.add(subject)
        fakeRepository.decks.add(deck)
        fakeRepository.cards.add(card)

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNotNull(state.card)
        assertEquals("apple", state.card?.term)
        assertEquals("en-US", state.ttsLanguage)
        assertEquals(StudyDirection.TERM_TO_DESCRIPTION, state.studyDirection)
        assertEquals(1.0f, state.speechRate, 0.01f)
    }

    @Test
    fun loadRandomCard_whenDeckHasDescriptionToTermDirection_setsStudyDirectionCorrectly() = runTest {
        val subject = Subject(id = "sub-1", name = "英語", ttsLanguage = "en-US")
        val deck = Deck(
            id = "deck-1",
            subjectId = "sub-1",
            name = "単語帳",
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            speechRate = 1.25f,
        )
        val card = Card(id = "card-1", deckId = "deck-1", term = "apple", description = "りんご")
        fakeRepository.subjects.add(subject)
        fakeRepository.decks.add(deck)
        fakeRepository.cards.add(card)

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, state.studyDirection)
        assertEquals(1.25f, state.speechRate, 0.01f)
    }

    @Test
    fun loadRandomCard_whenNoCardsExist_setsCardToNull() = runTest {
        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.card)
    }

    @Test
    fun flipCard_togglesIsFlippedState() = runTest {
        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isFlipped)
        viewModel.flipCard()
        assertTrue(viewModel.uiState.value.isFlipped)
        viewModel.flipCard()
        assertFalse(viewModel.uiState.value.isFlipped)
    }

    @Test
    fun targetDaysAgo_requestsCardOverDaysAgo() = runTest {
        preferences.updateConfig(
            com.aidomari.app.core.lockscreen.LockScreenConfig(
                isEnabled = true,
                target = LockScreenTarget.DAYS_AGO,
                daysThreshold = 7,
            ),
        )
        val daysAgoCard = Card(id = "card-days-ago", deckId = "deck-1", term = "old", description = "古い")
        fakeRepository.cardOverDaysAgo = daysAgoCard

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("card-days-ago", state.card?.id)
        assertNotNull(fakeRepository.lastCutoffTimestamp)
    }

    @Test
    fun targetDaysAgo_whenNoCardOverDaysAgo_fallsBackToOldestStudiedCard() = runTest {
        preferences.updateConfig(
            com.aidomari.app.core.lockscreen.LockScreenConfig(
                isEnabled = true,
                target = LockScreenTarget.DAYS_AGO,
                daysThreshold = 7,
            ),
        )
        fakeRepository.cardOverDaysAgo = null
        val oldestCard = Card(id = "card-oldest", deckId = "deck-1", term = "oldest", description = "最古")
        fakeRepository.oldestStudiedCard = oldestCard

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("card-oldest", state.card?.id)
    }

    @Test
    fun targetDaysAgo_whenNoCardsStudiedAtAll_setsCardToNull() = runTest {
        preferences.updateConfig(
            com.aidomari.app.core.lockscreen.LockScreenConfig(
                isEnabled = true,
                target = LockScreenTarget.DAYS_AGO,
                daysThreshold = 7,
            ),
        )
        fakeRepository.cardOverDaysAgo = null
        fakeRepository.oldestStudiedCard = null

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.card)
    }

    @Test
    fun markDone_recordsStudyLogWithTrueAndCallsCallback() = runTest {
        val card = Card(id = "card-1", deckId = "deck-1", term = "test", description = "テスト")
        fakeRepository.cards.add(card)

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        var finished = false
        viewModel.markDone { finished = true }
        advanceUntilIdle()

        assertTrue(finished)
        assertEquals(listOf("card-1" to true), fakeRepository.recordedLogs)
    }

    @Test
    fun markRetry_setsBookmarkAndCallsCallback() = runTest {
        val card = Card(id = "card-1", deckId = "deck-1", term = "test", description = "テスト", isBookmarked = false)
        fakeRepository.cards.add(card)

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        var finished = false
        viewModel.markRetry { finished = true }
        advanceUntilIdle()

        assertTrue(finished)
        assertTrue(fakeRepository.bookmarkedCardIds.contains("card-1"))
        assertEquals(listOf("card-1" to false), fakeRepository.recordedLogs)
    }

    @Test
    fun targetBookmarkOnly_requestsOnlyBookmarkedCard() = runTest {
        preferences.setTarget(LockScreenTarget.BOOKMARK_ONLY)
        val normalCard = Card(id = "card-1", deckId = "deck-1", term = "normal", description = "通常", isBookmarked = false)
        val bookmarkCard = Card(id = "card-2", deckId = "deck-1", term = "bookmark", description = "ブックマーク", isBookmarked = true)
        fakeRepository.cards.addAll(listOf(normalCard, bookmarkCard))

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("card-2", state.card?.id)
    }

    @Test
    fun markDone_and_markRetry_ignoreDoubleTapWhileSubmitting() = runTest {
        val card = Card(id = "card-dup", deckId = "deck-1", term = "dup", description = "重複")
        fakeRepository.cards.add(card)
        val gate = CompletableDeferred<Unit>()
        fakeRepository.recordLogGate = gate

        viewModel = LockScreenStudyViewModel(fakeRepository, preferences)
        advanceUntilIdle()

        var finishCount = 0
        viewModel.markDone { finishCount++ }
        viewModel.markDone { finishCount++ }
        viewModel.markRetry { finishCount++ }
        testScheduler.runCurrent()

        assertTrue(viewModel.uiState.value.isSubmitting)
        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isSubmitting)
        assertEquals(1, finishCount)
        assertEquals(listOf("card-dup" to true), fakeRepository.recordedLogs)
    }

    @Test
    fun lockScreenActivity_hasIsolatedTaskAffinityAndSingleTopLaunchMode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, LockScreenStudyActivity::class.java),
            0,
        )
        assertEquals("com.aidomari.app.lockscreen", info.taskAffinity)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
    }

    private class FakeLockScreenRepository : WordsRepository {
        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val bookmarkedCardIds = mutableSetOf<String>()
        val recordedLogs = mutableListOf<Pair<String, Boolean>>()
        var cardOverDaysAgo: Card? = null
        var oldestStudiedCard: Card? = null
        var lastCutoffTimestamp: Long? = null
        var recordLogGate: CompletableDeferred<Unit>? = null

        override fun getAllSubjects(): Flow<List<Subject>> = MutableStateFlow(subjects)
        override suspend fun getSubjectById(id: String): Subject? = subjects.find { it.id == id }
        override suspend fun saveSubject(subject: Subject) {
            subjects.add(subject)
        }
        override suspend fun deleteSubject(id: String) {}

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = MutableStateFlow(decks)
        override suspend fun getDeckById(deckId: String): Deck? = decks.find { it.id == deckId }
        override suspend fun saveDeck(deck: Deck) {}
        override suspend fun deleteDeck(deckId: String) {}

        override fun getCardsByDeck(deckId: String): Flow<List<Card>> = MutableStateFlow(cards)
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> = cards
        override suspend fun getCardById(cardId: String): Card? = cards.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {}
        override suspend fun saveCards(cards: List<Card>) {}
        override suspend fun deleteCard(cardId: String) {}
        override suspend fun setBookmark(cardId: String, isBookmarked: Boolean) {
            if (isBookmarked) bookmarkedCardIds.add(cardId) else bookmarkedCardIds.remove(cardId)
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = MutableStateFlow(emptyList())
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards

        override suspend fun getRandomCard(bookmarkOnly: Boolean): Card? = if (bookmarkOnly) {
            cards.find { it.isBookmarked }
        } else {
            cards.firstOrNull()
        }

        override suspend fun getRandomCardOverDaysAgo(cutoffTimestamp: Long): Card? {
            lastCutoffTimestamp = cutoffTimestamp
            return cardOverDaysAgo
        }

        override suspend fun getOldestStudiedCard(): Card? = oldestStudiedCard

        override suspend fun recordStudyLog(
            cardId: String,
            isCorrect: Boolean,
        ): com.aidomari.app.domain.model.CardStudyLog {
            recordLogGate?.await()
            recordedLogs.add(cardId to isCorrect)
            return com.aidomari.app.domain.model.CardStudyLog(
                id = "log-id",
                cardId = cardId,
                isCorrect = isCorrect,
            )
        }

        override suspend fun getSession(deckId: String) = null
        override fun getSessionFlow(deckId: String) = MutableStateFlow(null)
        override suspend fun saveSession(session: com.aidomari.app.domain.model.StudySession) {}
        override suspend fun deleteSession(deckId: String) {}
    }
}
