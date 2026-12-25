package com.aidomari.app.core.lockscreen

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.ui.lockscreen.LockScreenStudyActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockScreenStudyServiceTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var preferences: LockScreenPreferences
    private lateinit var fakeRepository: FakeServiceWordsRepository

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("aidomari_lock_screen_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        preferences = LockScreenPreferences(context)
        fakeRepository = FakeServiceWordsRepository(
            card = Card(id = "c1", deckId = "d1", term = "apple", description = "りんご"),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun handleScreenOnLocked_skipsWithinCooldownAndLaunchesAfterElapsed() = runTest {
        val launchedIntents = mutableListOf<Intent>()
        val closedAt = 100_000_000L
        val minuteMillis = 60_000L
        preferences.setCooldownMinutes(15)
        preferences.recordCardClosed(closedAt)

        val suppressed = LockScreenStudyService.handleScreenOnLocked(
            context = context,
            keyguardLocked = true,
            repo = fakeRepository,
            prefs = preferences,
            nowMillis = closedAt + 14 * minuteMillis,
            launchActivity = { _, intent -> launchedIntents.add(intent) },
        )

        assertFalse(suppressed)
        assertEquals(0, fakeRepository.randomCardQueryCount)
        assertTrue(launchedIntents.isEmpty())

        val launched = LockScreenStudyService.handleScreenOnLocked(
            context = context,
            keyguardLocked = true,
            repo = fakeRepository,
            prefs = preferences,
            nowMillis = closedAt + 15 * minuteMillis,
            launchActivity = { _, intent -> launchedIntents.add(intent) },
        )

        assertTrue(launched)
        assertEquals(1, fakeRepository.randomCardQueryCount)
        assertEquals(1, launchedIntents.size)
        assertEquals(
            LockScreenStudyActivity::class.java.name,
            launchedIntents.first().component?.className,
        )
    }

    @Test
    fun handleScreenOnLocked_alwaysLaunchesWhenCooldownIsZero() = runTest {
        val launchedIntents = mutableListOf<Intent>()
        val closedAt = 100_000_000L
        preferences.setCooldownMinutes(0)
        preferences.recordCardClosed(closedAt)

        val launched = LockScreenStudyService.handleScreenOnLocked(
            context = context,
            keyguardLocked = true,
            repo = fakeRepository,
            prefs = preferences,
            nowMillis = closedAt + 1_000L,
            launchActivity = { _, intent -> launchedIntents.add(intent) },
        )

        assertTrue(launched)
        assertEquals(1, launchedIntents.size)
    }

    @Test
    fun handleScreenOnLocked_skipsWhenKeyguardIsUnlocked() = runTest {
        val launchedIntents = mutableListOf<Intent>()

        val launched = LockScreenStudyService.handleScreenOnLocked(
            context = context,
            keyguardLocked = false,
            repo = fakeRepository,
            prefs = preferences,
            nowMillis = 100_000_000L,
            launchActivity = { _, intent -> launchedIntents.add(intent) },
        )

        assertFalse(launched)
        assertTrue(launchedIntents.isEmpty())
    }

    private class FakeServiceWordsRepository(
        private val card: Card?,
    ) : WordsRepository {
        var randomCardQueryCount: Int = 0

        override fun getAllSubjects(): Flow<List<Subject>> = MutableStateFlow(emptyList())
        override suspend fun getSubjectById(id: String): Subject? = null
        override suspend fun saveSubject(subject: Subject) {}
        override suspend fun deleteSubject(id: String) {}
        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = MutableStateFlow(emptyList())
        override suspend fun getDeckById(deckId: String): Deck? = null
        override suspend fun saveDeck(deck: Deck) {}
        override suspend fun deleteDeck(deckId: String) {}
        override fun getCardsByDeck(deckId: String): Flow<List<Card>> = MutableStateFlow(emptyList())
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> = emptyList()
        override suspend fun getCardById(cardId: String): Card? = null
        override suspend fun saveCard(card: Card) {}
        override suspend fun saveCards(cards: List<Card>) {}
        override suspend fun deleteCard(cardId: String) {}
        override suspend fun setBookmark(cardId: String, isBookmarked: Boolean, bookmarkedDirection: StudyDirection?) {}
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = MutableStateFlow(emptyList())
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = emptyList()

        override suspend fun getRandomCard(bookmarkOnly: Boolean): Card? {
            randomCardQueryCount += 1
            return card
        }

        override suspend fun getSession(deckId: String, studyDirection: StudyDirection): StudySession? = null
        override fun getSessionFlow(deckId: String, studyDirection: StudyDirection): Flow<StudySession?> =
            MutableStateFlow(null)
        override suspend fun saveSession(session: StudySession) {}
        override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {}
        override suspend fun recordStudyLog(
            cardId: String,
            isCorrect: Boolean,
            studyDirection: StudyDirection,
        ): CardStudyLog = CardStudyLog(
            id = "log-1",
            cardId = cardId,
            isCorrect = isCorrect,
            studyDirection = studyDirection,
        )
    }
}
