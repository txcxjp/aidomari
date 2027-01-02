package com.aidomari.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.aidomari.app.core.database.entity.CardEntity
import com.aidomari.app.core.database.entity.CardStudyLogEntity
import com.aidomari.app.core.database.entity.DeckEntity
import com.aidomari.app.core.database.entity.StudySessionEntity
import com.aidomari.app.core.database.entity.SubjectEntity
import com.aidomari.app.core.database.entity.SugorokuProgressEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AidomariDaoTest {

    private lateinit var db: AidomariDatabase
    private lateinit var dao: AidomariDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AidomariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.aidomariDao()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun insertAndGetSubject() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語", ttsLanguage = "en-US", colorTheme = "INDIGO")
        dao.insertSubject(subject)

        val retrieved = dao.getSubjectById("sub-1")
        assertNotNull(retrieved)
        assertEquals("英語", retrieved?.name)
        assertEquals("en-US", retrieved?.ttsLanguage)
        assertEquals("INDIGO", retrieved?.colorTheme)
    }

    @Test
    fun insertDeckAndCards_cascadeDelete() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)

        val deck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A", splitSize = 50)
        dao.insertDeck(deck)

        val card1 = CardEntity(id = "card-1", deckId = "deck-1", term = "apple", description = "りんご")
        val card2 = CardEntity(id = "card-2", deckId = "deck-1", term = "book", description = "本")
        dao.insertCards(listOf(card1, card2))

        val cards = dao.getCardsByDeckSync("deck-1")
        assertEquals(2, cards.size)

        // Delete subject -> deck & cards should cascade delete
        dao.deleteSubjectById("sub-1")
        val remainingDecks = dao.getDecksBySubject("sub-1").first()
        val remainingCards = dao.getCardsByDeckSync("deck-1")

        assertTrue(remainingDecks.isEmpty())
        assertTrue(remainingCards.isEmpty())
    }

    @Test
    fun updateSubject_doesNotCascadeDeleteDecksAndCards() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)

        val deck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A", splitSize = 50)
        dao.insertDeck(deck)

        val card1 = CardEntity(id = "card-1", deckId = "deck-1", term = "apple", description = "りんご")
        val card2 = CardEntity(id = "card-2", deckId = "deck-1", term = "book", description = "本")
        dao.insertCards(listOf(card1, card2))

        // Update subject (e.g. archiving subject) using insertSubject (@Upsert)
        dao.insertSubject(subject.copy(isArchived = true))

        val updatedSubject = dao.getSubjectById("sub-1")
        assertNotNull(updatedSubject)
        assertTrue(updatedSubject?.isArchived == true)

        // Verify decks and cards are NOT deleted
        val remainingDecks = dao.getDecksBySubject("sub-1").first()
        val remainingCards = dao.getCardsByDeckSync("deck-1")
        assertEquals(1, remainingDecks.size)
        assertEquals(2, remainingCards.size)
    }

    @Test
    fun updateDeck_doesNotCascadeDeleteCards() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)

        val deck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A", splitSize = 50)
        dao.insertDeck(deck)

        val card1 = CardEntity(id = "card-1", deckId = "deck-1", term = "apple", description = "りんご")
        val card2 = CardEntity(id = "card-2", deckId = "deck-1", term = "book", description = "本")
        dao.insertCards(listOf(card1, card2))

        // Update deck name using insertDeck (@Upsert)
        dao.insertDeck(deck.copy(name = "単語帳A（改）"))

        val updatedDeck = dao.getDeckById("deck-1")
        assertNotNull(updatedDeck)
        assertEquals("単語帳A（改）", updatedDeck?.name)

        // Verify cards are NOT deleted
        val remainingCards = dao.getCardsByDeckSync("deck-1")
        assertEquals(2, remainingCards.size)
    }

    @Test
    fun getDecksBySubject_excludesBookmarkDecks() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)

        val regularDeck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A")
        val bookmarkDeck = DeckEntity(id = "bookmark_sub-1", subjectId = "sub-1", name = "苦手単語（ブックマーク）")
        dao.insertDeck(regularDeck)
        dao.insertDeck(bookmarkDeck)

        val decks = dao.getDecksBySubject("sub-1").first()
        assertEquals(1, decks.size)
        assertEquals("deck-1", decks[0].id)
    }

    @Test
    fun insertAndGetDeck_preservesTtsSettings() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)

        val deck = DeckEntity(
            id = "deck-tts",
            subjectId = "sub-1",
            name = "TTS Deck",
            autoSpeak = true,
            speechRate = 1.25f,
        )
        dao.insertDeck(deck)

        val decks = dao.getDecksBySubject("sub-1").first()
        assertEquals(1, decks.size)
        assertTrue(decks[0].autoSpeak)
        assertEquals(1.25f, decks[0].speechRate, 0.001f)
    }

    @Test
    fun bookmarkToggleAndFilter() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)
        val deck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A")
        dao.insertDeck(deck)

        val card = CardEntity(id = "card-1", deckId = "deck-1", term = "difficult", description = "難しい", isBookmarked = false)
        dao.insertCard(card)

        dao.setBookmark("card-1", true, "TERM_TO_DESCRIPTION")
        val bookmarked = dao.getBookmarkedCardsBySubject("sub-1").first()
        assertEquals(1, bookmarked.size)
        assertEquals("difficult", bookmarked[0].term)
        assertEquals("TERM_TO_DESCRIPTION", bookmarked[0].bookmarkedDirection)
    }

    @Test
    fun studySession_saveAndRestore() = runBlocking {
        val subject = SubjectEntity(id = "sub-1", name = "英語")
        dao.insertSubject(subject)
        val deck = DeckEntity(id = "deck-1", subjectId = "sub-1", name = "単語帳A")
        dao.insertDeck(deck)

        val session = StudySessionEntity(
            deckId = "deck-1",
            partIndex = 1,
            currentCardIndex = 15,
            queueCardIdsJson = "[\"c1\",\"c2\"]",
            retryCardIdsJson = "[\"c3\"]",
            isCompleted = false,
        )
        dao.insertOrUpdateSession(session)

        val restored = dao.getSession("deck-1")
        assertNotNull(restored)
        assertEquals(1, restored?.partIndex)
        assertEquals(15, restored?.currentCardIndex)
        assertEquals("[\"c1\",\"c2\"]", restored?.queueCardIdsJson)
    }

    @Test
    fun searchCardsInSubject_matchesTermDescriptionAndNotes() = runBlocking {
        val subject = SubjectEntity(id = "sub-search", name = "英語")
        dao.insertSubject(subject)
        val deck = DeckEntity(id = "deck-search", subjectId = "sub-search", name = "単語帳S")
        dao.insertDeck(deck)

        val c1 = CardEntity(id = "c1", deckId = "deck-search", term = "apple", description = "りんご")
        val c2 = CardEntity(
            id = "c2",
            deckId = "deck-search",
            term = "banana",
            description = "バナナ",
            userSupplement = "tropical fruit",
        )
        val c3 = CardEntity(
            id = "c3",
            deckId = "deck-search",
            term = "cat",
            description = "ねこ",
            userQuestion = "kitten?",
        )
        dao.insertCards(listOf(c1, c2, c3))

        val frontMatches = dao.searchCardsInSubject("sub-search", "app")
        assertEquals(1, frontMatches.size)
        assertEquals("apple", frontMatches[0].term)

        val backMatches = dao.searchCardsInSubject("sub-search", "バナナ")
        assertEquals(1, backMatches.size)
        assertEquals("banana", backMatches[0].term)

        val supplementMatches = dao.searchCardsInSubject("sub-search", "tropical")
        assertEquals(1, supplementMatches.size)
        assertEquals("banana", supplementMatches[0].term)

        val questionMatches = dao.searchCardsInSubject("sub-search", "kitten")
        assertEquals(1, questionMatches.size)
        assertEquals("cat", questionMatches[0].term)

        val emptyMatches = dao.searchCardsInSubject("sub-search", "zebra")
        assertTrue(emptyMatches.isEmpty())
    }

    @Test
    fun insertAndGetStudySession_withCompletedPartIndices() = runBlocking {
        val subject = SubjectEntity(id = "sub-session", name = "英語")
        dao.insertSubject(subject)
        val deck = DeckEntity(id = "deck-session", subjectId = "sub-session", name = "単語帳")
        dao.insertDeck(deck)

        val session = StudySessionEntity(
            deckId = "deck-session",
            partIndex = 1,
            isCompleted = false,
            completedPartIndicesJson = "[0,1]",
        )
        dao.insertOrUpdateSession(session)

        val retrieved = dao.getSession("deck-session")
        assertNotNull(retrieved)
        assertEquals("[0,1]", retrieved?.completedPartIndicesJson)
        assertEquals(1, retrieved?.partIndex)
        assertEquals(false, retrieved?.isCompleted)
    }

    @Test
    fun getRandomCard_excludesCardsFromArchivedSubjects() = runBlocking {
        // Active subject with card
        val activeSubject = SubjectEntity(id = "sub-active", name = "アクティブ教科", isArchived = false)
        val activeDeck = DeckEntity(id = "deck-active", subjectId = "sub-active", name = "アクティブデッキ")
        val activeCard = CardEntity(id = "card-active", deckId = "deck-active", term = "active", description = "有効")
        dao.insertSubject(activeSubject)
        dao.insertDeck(activeDeck)
        dao.insertCard(activeCard)

        // Archived subject with card
        val archivedSubject = SubjectEntity(id = "sub-archived", name = "アーカイブ教科", isArchived = true)
        val archivedDeck = DeckEntity(id = "deck-archived", subjectId = "sub-archived", name = "アーカイブデッキ")
        val archivedCard = CardEntity(id = "card-archived", deckId = "deck-archived", term = "archived", description = "保存")
        dao.insertSubject(archivedSubject)
        dao.insertDeck(archivedDeck)
        dao.insertCard(archivedCard)

        // Verify getRandomCard only returns the card from active subject
        val result = dao.getRandomCard()
        assertNotNull(result)
        assertEquals("card-active", result?.id)

        // Archive activeSubject as well
        dao.insertSubject(activeSubject.copy(isArchived = true))
        val emptyResult = dao.getRandomCard()
        assertTrue(emptyResult == null)
    }

    @Test
    fun getRandomBookmarkedCard_excludesCardsFromArchivedSubjects() = runBlocking {
        val activeSubject = SubjectEntity(id = "sub-bm-active", name = "アクティブ教科", isArchived = false)
        val activeDeck = DeckEntity(id = "deck-bm-active", subjectId = "sub-bm-active", name = "デッキ")
        val activeBmCard = CardEntity(id = "card-bm-active", deckId = "deck-bm-active", term = "active", description = "有効", isBookmarked = true)
        dao.insertSubject(activeSubject)
        dao.insertDeck(activeDeck)
        dao.insertCard(activeBmCard)

        val archivedSubject = SubjectEntity(id = "sub-bm-archived", name = "アーカイブ教科", isArchived = true)
        val archivedDeck = DeckEntity(id = "deck-bm-archived", subjectId = "sub-bm-archived", name = "デッキ")
        val archivedBmCard = CardEntity(id = "card-bm-archived", deckId = "deck-bm-archived", term = "archived", description = "保存", isBookmarked = true)
        dao.insertSubject(archivedSubject)
        dao.insertDeck(archivedDeck)
        dao.insertCard(archivedBmCard)

        val result = dao.getRandomBookmarkedCard()
        assertNotNull(result)
        assertEquals("card-bm-active", result?.id)
    }

    @Test
    fun insertAndGetRecentLogsForCard() = runBlocking {
        val subject = SubjectEntity(id = "sub-log", name = "英語")
        val deck = DeckEntity(id = "deck-log", subjectId = "sub-log", name = "単語帳")
        val card = CardEntity(id = "card-log-1", deckId = "deck-log", term = "apple", description = "りんご")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCard(card)

        // Insert multiple study logs
        dao.insertStudyLog(CardStudyLogEntity(id = "log-1", cardId = "card-log-1", isCorrect = false, studiedAt = 1000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "log-2", cardId = "card-log-1", isCorrect = true, studiedAt = 2000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "log-3", cardId = "card-log-1", isCorrect = true, studiedAt = 3000L))

        val recentLogs = dao.getRecentLogsForCard("card-log-1", limit = 2)
        assertEquals(2, recentLogs.size)
        // Should be ordered by studied_at DESC
        assertEquals("log-3", recentLogs[0].id)
        assertEquals("log-2", recentLogs[1].id)

        val totalReviews = dao.getReviewCountForCard("card-log-1")
        val totalCorrect = dao.getCorrectCountForCard("card-log-1")
        assertEquals(3, totalReviews)
        assertEquals(2, totalCorrect)
    }

    @Test
    fun getLatestLogsForDeckSync_returnsOnlyLatestLogPerCard() = runBlocking {
        val subject = SubjectEntity(id = "sub-latest", name = "英語")
        val deck = DeckEntity(id = "deck-latest", subjectId = "sub-latest", name = "単語帳")
        val card1 = CardEntity(id = "card-1", deckId = "deck-latest", term = "apple", description = "りんご")
        val card2 = CardEntity(id = "card-2", deckId = "deck-latest", term = "banana", description = "バナナ")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCards(listOf(card1, card2))

        // card1: answered twice, latest is correct
        dao.insertStudyLog(CardStudyLogEntity(id = "l1", cardId = "card-1", isCorrect = false, studiedAt = 1000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "l2", cardId = "card-1", isCorrect = true, studiedAt = 2000L))

        // card2: answered once, incorrect
        dao.insertStudyLog(CardStudyLogEntity(id = "l3", cardId = "card-2", isCorrect = false, studiedAt = 1500L))

        val latestLogs = dao.getLatestLogsForDeckSync("deck-latest")
        assertEquals(2, latestLogs.size)

        val c1Log = latestLogs.find { it.cardId == "card-1" }
        val c2Log = latestLogs.find { it.cardId == "card-2" }
        assertNotNull(c1Log)
        assertNotNull(c2Log)
        assertEquals("l2", c1Log?.id)
        assertTrue(c1Log?.isCorrect == true)
        assertEquals("l3", c2Log?.id)
        assertTrue(c2Log?.isCorrect == false)
    }

    @Test
    fun deleteCard_cascadeDeletesCardStudyLogs() = runBlocking {
        val subject = SubjectEntity(id = "sub-cas", name = "英語")
        val deck = DeckEntity(id = "deck-cas", subjectId = "sub-cas", name = "単語帳")
        val card = CardEntity(id = "card-cas", deckId = "deck-cas", term = "apple", description = "りんご")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCard(card)

        dao.insertStudyLog(CardStudyLogEntity(id = "log-cas", cardId = "card-cas", isCorrect = true, studiedAt = 1000L))
        assertEquals(1, dao.getReviewCountForCard("card-cas"))

        // Delete card -> log should be deleted by cascade
        dao.deleteCard(card)
        assertEquals(0, dao.getReviewCountForCard("card-cas"))
    }

    @Test
    fun getRandomCardOverDaysAgo_returnsOnlyOldStudiedCards_excludesUnstudiedRecentAndArchived() = runBlocking {
        val now = 100_000L
        val cutoff = now - 30_000L // 70_000L

        // Active Subject
        val activeSubject = SubjectEntity(id = "sub-active", name = "英語", isArchived = false)
        val activeDeck = DeckEntity(id = "deck-active", subjectId = "sub-active", name = "単語帳")
        dao.insertSubject(activeSubject)
        dao.insertDeck(activeDeck)

        // card-unstudied: ログなし（未学習・新規）
        val unstudiedCard = CardEntity(id = "c-unstudied", deckId = "deck-active", term = "new", description = "新しい")
        // card-old: 過去に学習済み（studiedAt = 50_000L <= cutoff）
        val oldCard = CardEntity(id = "c-old", deckId = "deck-active", term = "old", description = "古い")
        // card-recent: 最近学習済み（studiedAt = 90_000L > cutoff）
        val recentCard = CardEntity(id = "c-recent", deckId = "deck-active", term = "recent", description = "最近")
        dao.insertCards(listOf(unstudiedCard, oldCard, recentCard))

        dao.insertStudyLog(CardStudyLogEntity(id = "log-old", cardId = "c-old", isCorrect = true, studiedAt = 50_000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "log-recent", cardId = "c-recent", isCorrect = true, studiedAt = 90_000L))

        // Archived Subject
        val archivedSubject = SubjectEntity(id = "sub-arch", name = "保存教科", isArchived = true)
        val archivedDeck = DeckEntity(id = "deck-arch", subjectId = "sub-arch", name = "保存デッキ")
        val archivedCard = CardEntity(id = "c-arch", deckId = "deck-arch", term = "archived", description = "保存")
        dao.insertSubject(archivedSubject)
        dao.insertDeck(archivedDeck)
        dao.insertCard(archivedCard)
        dao.insertStudyLog(CardStudyLogEntity(id = "log-arch", cardId = "c-arch", isCorrect = true, studiedAt = 40_000L))

        // c-old のみが返ること（c-unstudied, c-recent, c-arch は除外される）
        val card = dao.getRandomCardOverDaysAgo(cutoff)
        assertNotNull(card)
        assertEquals("c-old", card?.id)
    }

    @Test
    fun getOldestStudiedCard_returnsCardWithOldestMaxStudiedAt_excludesArchivedAndUnstudied() = runBlocking {
        val activeSubject = SubjectEntity(id = "sub-oldest", name = "英語", isArchived = false)
        val activeDeck = DeckEntity(id = "deck-oldest", subjectId = "sub-oldest", name = "単語帳")
        dao.insertSubject(activeSubject)
        dao.insertDeck(activeDeck)

        val unstudied = CardEntity(id = "c-unstudied", deckId = "deck-oldest", term = "unstudied", description = "未学習")
        val old1 = CardEntity(id = "c-old1", deckId = "deck-oldest", term = "older", description = "より古い")
        val old2 = CardEntity(id = "c-old2", deckId = "deck-oldest", term = "newer", description = "より新しい")
        dao.insertCards(listOf(unstudied, old1, old2))

        // old1: last studied at 1000L
        dao.insertStudyLog(CardStudyLogEntity(id = "l1", cardId = "c-old1", isCorrect = true, studiedAt = 1000L))
        // old2: last studied at 5000L
        dao.insertStudyLog(CardStudyLogEntity(id = "l2", cardId = "c-old2", isCorrect = true, studiedAt = 5000L))

        val oldestCard = dao.getOldestStudiedCard()
        assertNotNull(oldestCard)
        assertEquals("c-old1", oldestCard?.id)
    }

    @Test
    fun getOldestStudiedCard_whenNoCardsStudied_returnsNull() = runBlocking {
        val subject = SubjectEntity(id = "sub-none", name = "英語", isArchived = false)
        val deck = DeckEntity(id = "deck-none", subjectId = "sub-none", name = "単語帳")
        val unstudied = CardEntity(id = "c-none", deckId = "deck-none", term = "unstudied", description = "未学習")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCard(unstudied)

        val card = dao.getOldestStudiedCard()
        assertTrue(card == null)
    }

    @Test
    fun getDecksBySubject_excludesPastDayVirtualDecks() = runBlocking {
        val subject = SubjectEntity(id = "sub-virtual", name = "英語")
        dao.insertSubject(subject)

        val normalDeck = DeckEntity(id = "deck-normal", subjectId = "sub-virtual", name = "通常デッキ")
        val bookmarkDeck = DeckEntity(id = "bookmark_sub-virtual", subjectId = "sub-virtual", name = "苦手単語")
        val randomDeck = DeckEntity(id = "random_10_sub-virtual", subjectId = "sub-virtual", name = "ランダム出題")
        val pastYesterdayDeck = DeckEntity(id = "past_yesterday_sub-virtual", subjectId = "sub-virtual", name = "昨日のカード")
        val pastWeekDeck = DeckEntity(id = "past_week_sub-virtual", subjectId = "sub-virtual", name = "7日前のカード")
        val pastTwoWeeksDeck = DeckEntity(id = "past_two_weeks_sub-virtual", subjectId = "sub-virtual", name = "14日前のカード")
        val pastThreeWeeksDeck = DeckEntity(id = "past_three_weeks_sub-virtual", subjectId = "sub-virtual", name = "21日前のカード")
        val pastMonthDeck = DeckEntity(id = "past_month_sub-virtual", subjectId = "sub-virtual", name = "先月のカード")

        dao.insertDecks(
            listOf(
                normalDeck,
                bookmarkDeck,
                randomDeck,
                pastYesterdayDeck,
                pastWeekDeck,
                pastTwoWeeksDeck,
                pastThreeWeeksDeck,
                pastMonthDeck,
            ),
        )

        val decks = dao.getDecksBySubject("sub-virtual").first()
        assertEquals(1, decks.size)
        assertEquals("deck-normal", decks[0].id)

        val pastDayDecks = dao.getPastDayDecksBySubject("sub-virtual").first()
        assertEquals(
            setOf(
                "past_yesterday_sub-virtual",
                "past_week_sub-virtual",
                "past_two_weeks_sub-virtual",
                "past_three_weeks_sub-virtual",
                "past_month_sub-virtual",
            ),
            pastDayDecks.map { it.id }.toSet(),
        )
    }

    @Test
    fun getCardsWithLatestStudyTimeBySubject_returnsLatestTimestampPerCardInSubject() = runBlocking {
        val subject1 = SubjectEntity(id = "sub-p1", name = "英語")
        val subject2 = SubjectEntity(id = "sub-p2", name = "数学")
        dao.insertSubjects(listOf(subject1, subject2))

        val deck1 = DeckEntity(id = "deck-p1", subjectId = "sub-p1", name = "英単語")
        val deck2 = DeckEntity(id = "deck-p2", subjectId = "sub-p2", name = "数式")
        dao.insertDecks(listOf(deck1, deck2))

        val card1 = CardEntity(id = "c1", deckId = "deck-p1", term = "apple", description = "りんご")
        val card2 = CardEntity(id = "c2", deckId = "deck-p1", term = "book", description = "本")
        val unstudiedCard = CardEntity(id = "c3", deckId = "deck-p1", term = "cat", description = "猫")
        val otherSubjectCard = CardEntity(id = "c4", deckId = "deck-p2", term = "formula", description = "公式")
        dao.insertCards(listOf(card1, card2, unstudiedCard, otherSubjectCard))

        // card1 has two study logs: 1000L and 3000L -> latest is 3000L
        dao.insertStudyLog(CardStudyLogEntity(id = "log-1", cardId = "c1", isCorrect = true, studiedAt = 1000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "log-2", cardId = "c1", isCorrect = false, studiedAt = 3000L))

        // card2 has one study log: 2000L
        dao.insertStudyLog(CardStudyLogEntity(id = "log-3", cardId = "c2", isCorrect = true, studiedAt = 2000L))

        // otherSubjectCard has log: 5000L
        dao.insertStudyLog(CardStudyLogEntity(id = "log-4", cardId = "c4", isCorrect = true, studiedAt = 5000L))

        val results = dao.getCardsWithLatestStudyTimeBySubject("sub-p1").first()
        val syncResults = dao.getCardsWithLatestStudyTimeBySubjectSync("sub-p1")

        assertEquals(2, results.size)
        assertEquals(2, syncResults.size)

        // Ordered by max_studied_at DESC -> c1 (3000L) then c2 (2000L)
        assertEquals("c1", results[0].card.id)
        assertEquals(3000L, results[0].maxStudiedAt)

        assertEquals("c2", results[1].card.id)
        assertEquals(2000L, results[1].maxStudiedAt)

        val deckResults = dao.getCardsWithLatestStudyTimeByDeck("deck-p1").first()
        val deckSyncResults = dao.getCardsWithLatestStudyTimeByDeckSync("deck-p1")
        assertEquals(2, deckResults.size)
        assertEquals(2, deckSyncResults.size)
        assertEquals("c1", deckResults[0].card.id)
        assertEquals("c2", deckResults[1].card.id)

        // With beforeTimestamp = 2500L, card1 retains 1000L (excluding 3000L) and card2 retains 2000L
        val beforeResults = dao.getCardsWithLatestStudyTimeBeforeBySubject("sub-p1", 2500L).first()
        val beforeSyncResults = dao.getCardsWithLatestStudyTimeBeforeBySubjectSync("sub-p1", 2500L)
        assertEquals(2, beforeResults.size)
        assertEquals(2, beforeSyncResults.size)
        assertEquals("c2", beforeResults[0].card.id)
        assertEquals(2000L, beforeResults[0].maxStudiedAt)
        assertEquals("c1", beforeResults[1].card.id)
        assertEquals(1000L, beforeResults[1].maxStudiedAt)

        val logsBefore = dao.getStudyLogsBeforeBySubjectSync("sub-p1", 2500L)
        assertEquals(listOf("log-1", "log-3"), logsBefore.map { it.id })
    }

    @Test
    fun setCardSnooze_updatesSnoozedUntilAndLevel() = runBlocking {
        val subject = SubjectEntity(id = "sub-sn", name = "英語")
        val deck = DeckEntity(id = "deck-sn", subjectId = "sub-sn", name = "単語帳")
        val card = CardEntity(id = "c-sn", deckId = "deck-sn", term = "sleep", description = "眠る")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCard(card)

        dao.setCardSnooze("c-sn", snoozedUntil = 999999999L, snoozeLevel = 1)
        val snoozed = dao.getCardById("c-sn")
        assertEquals(999999999L, snoozed?.snoozedUntil)
        assertEquals(1, snoozed?.snoozeLevel)

        dao.setCardSnooze("c-sn", snoozedUntil = null, snoozeLevel = 0)
        val unsnoozed = dao.getCardById("c-sn")
        assertEquals(null, unsnoozed?.snoozedUntil)
        assertEquals(0, unsnoozed?.snoozeLevel)
    }

    @Test
    fun getRandomCard_excludesSnoozedCards() = runBlocking {
        val subject = SubjectEntity(id = "sub-sn2", name = "英語")
        val deck = DeckEntity(id = "deck-sn2", subjectId = "sub-sn2", name = "単語帳")
        val activeCard = CardEntity(id = "c-active", deckId = "deck-sn2", term = "awake", description = "起きる")
        val snoozedCard = CardEntity(
            id = "c-snoozed",
            deckId = "deck-sn2",
            term = "nap",
            description = "昼寝",
            snoozedUntil = 20000L,
            snoozeLevel = 1,
        )
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCards(listOf(activeCard, snoozedCard))

        // When current time is 10000L, snoozedCard (20000L) is snoozed -> only activeCard returned
        val card = dao.getRandomCard(nowTimestamp = 10000L)
        assertEquals("c-active", card?.id)

        // When current time is 25000L, snoozedCard's snooze has expired -> both cards eligible
        val expiredCard = dao.getRandomCard(nowTimestamp = 25000L)
        assertNotNull(expiredCard)
    }

    @Test
    fun sugorokuProgress_saveAndRetrieveFlowAndSync() = runBlocking {
        // Initially null
        val initialSync = dao.getSugorokuProgressSync("default_progress")
        assertEquals(null, initialSync)

        // Save progress
        val progress = SugorokuProgressEntity(
            id = "default_progress",
            currentStepIndex = 5,
            currentProgressInStep = 0,
            targetQuestionsPerStep = 1,
            totalQuestionsAnswered = 5,
            totalDistanceMeters = 350.5f,
            visitedNodeIdsJson = "[\"node_0000\",\"node_0001\",\"node_0005\"]",
            updatedAt = 1000L,
        )
        dao.saveSugorokuProgress(progress)

        // Sync retrieval
        val retrievedSync = dao.getSugorokuProgressSync("default_progress")
        assertNotNull(retrievedSync)
        assertEquals(5, retrievedSync?.currentStepIndex)
        assertEquals(0, retrievedSync?.currentProgressInStep)
        assertEquals(5, retrievedSync?.totalQuestionsAnswered)
        assertEquals(350.5f, retrievedSync!!.totalDistanceMeters, 0.001f)

        // Flow retrieval
        val retrievedFlow = dao.getSugorokuProgress("default_progress").first()
        assertNotNull(retrievedFlow)
        assertEquals(5, retrievedFlow?.currentStepIndex)
        assertEquals(0, retrievedFlow?.currentProgressInStep)
        assertEquals(5, retrievedFlow?.totalQuestionsAnswered)
        assertEquals(350.5f, retrievedFlow!!.totalDistanceMeters, 0.001f)

        val domain = retrievedSync.toDomain()
        assertEquals(350.5f, domain.totalDistanceMeters, 0.001f)
        assertEquals(setOf("node_0000", "node_0001", "node_0005"), domain.visitedNodeIds)
    }

    @Test
    fun migration12To13_addsLastCelebratedColumnAndBackfillsFromCurrentStep() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_12_13_test.db"
        context.getDatabasePath(dbName).delete()

        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(13) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE sugoroku_progress (
                                    id TEXT NOT NULL PRIMARY KEY,
                                    current_step_index INTEGER NOT NULL DEFAULT 0,
                                    current_progress_in_step INTEGER NOT NULL DEFAULT 0,
                                    target_questions_per_step INTEGER NOT NULL DEFAULT 1,
                                    total_questions_answered INTEGER NOT NULL DEFAULT 0,
                                    total_distance_meters REAL NOT NULL DEFAULT 0.0,
                                    visited_node_ids_json TEXT NOT NULL DEFAULT '["hakodateyama"]',
                                    updated_at INTEGER NOT NULL
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                "INSERT INTO sugoroku_progress VALUES ('default_progress', 12, 0, 1, 12, 8500.0, '[\"hakodateyama\"]', 1000)",
                            )
                            AidomariDatabase.MIGRATION_12_13.migrate(db)
                        }

                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )

        try {
            val writable = helper.writableDatabase
            writable.query("SELECT last_celebrated_step_index FROM sugoroku_progress WHERE id = 'default_progress'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(12, cursor.getInt(0))
            }
        } finally {
            helper.close()
            context.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun getDecksBySubject_andSearchCards_escapeLikeWildcards() = runBlocking {
        val subject = SubjectEntity(id = "sub-like", name = "SQLテスト")
        dao.insertSubject(subject)

        val pastHyphenDeck = DeckEntity(id = "past-1", subjectId = subject.id, name = "past-1通常デッキ")
        val randomHyphenDeck = DeckEntity(id = "random-custom", subjectId = subject.id, name = "random-custom通常デッキ")
        val virtualPast = DeckEntity(id = "past_TODAY_sub-like", subjectId = subject.id, name = "仮想過去")
        val virtualBookmark = DeckEntity(id = "bookmark_sub-like", subjectId = subject.id, name = "仮想ブクマ")
        dao.insertDecks(listOf(pastHyphenDeck, randomHyphenDeck, virtualPast, virtualBookmark))

        val visibleIds = dao.getDecksBySubject(subject.id).first().map { it.id }.toSet()
        assertEquals(setOf("past-1", "random-custom"), visibleIds)

        dao.insertCards(
            listOf(
                CardEntity(id = "c-pct", deckId = "past-1", term = "50%還元", description = "discount"),
                CardEntity(id = "c-500", deckId = "past-1", term = "500円", description = "yen"),
                CardEntity(id = "c-under", deckId = "past-1", term = "node_1", description = "underscore"),
                CardEntity(id = "c-plain", deckId = "past-1", term = "nodeX1", description = "plain"),
                CardEntity(id = "c-slash", deckId = "past-1", term = """a\b""", description = "slash"),
            ),
        )

        assertEquals(listOf("c-pct"), dao.searchCardsInSubject(subject.id, "%").map { it.id })
        assertEquals(listOf("c-under"), dao.searchCardsInSubject(subject.id, "_").map { it.id })
        assertEquals(listOf("c-slash"), dao.searchCardsInSubject(subject.id, """\""").map { it.id })
    }

    @Test
    fun getLatestLogsForDeck_whenSameTimestampTie_returnsOneLogPerCard() = runBlocking {
        val subject = SubjectEntity(id = "sub-tie", name = "タイテスト")
        val deck = DeckEntity(id = "deck-tie", subjectId = subject.id, name = "デッキ")
        val card = CardEntity(id = "card-tie", deckId = deck.id, term = "apple", description = "りんご")
        dao.insertSubject(subject)
        dao.insertDeck(deck)
        dao.insertCard(card)

        dao.insertStudyLog(CardStudyLogEntity(id = "log-a", cardId = card.id, isCorrect = false, studiedAt = 5000L))
        dao.insertStudyLog(CardStudyLogEntity(id = "log-b", cardId = card.id, isCorrect = true, studiedAt = 5000L))

        val syncLogs = dao.getLatestLogsForDeckSync(deck.id)
        val flowLogs = dao.getLatestLogsForDeck(deck.id).first()
        assertEquals(1, syncLogs.size)
        assertEquals(1, flowLogs.size)
        assertEquals("log-b", syncLogs.single().id)
        assertEquals("log-b", flowLogs.single().id)
    }

    private fun openRealMigrationDb(
        context: Context,
        dbName: String,
        initialVersion: Int,
        seedSql: (androidx.sqlite.db.SupportSQLiteDatabase) -> Unit,
    ): AidomariDatabase {
        context.getDatabasePath(dbName).delete()
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(initialVersion) {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            seedSql(db)
                        }

                        override fun onUpgrade(
                            db: androidx.sqlite.db.SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase
        helper.close()

        return androidx.room.Room.databaseBuilder(context, AidomariDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .addMigrations(
                AidomariDatabase.MIGRATION_1_2,
                AidomariDatabase.MIGRATION_2_3,
                AidomariDatabase.MIGRATION_3_4,
                AidomariDatabase.MIGRATION_4_5,
                AidomariDatabase.MIGRATION_5_6,
                AidomariDatabase.MIGRATION_6_7,
                AidomariDatabase.MIGRATION_7_8,
                AidomariDatabase.MIGRATION_8_9,
                AidomariDatabase.MIGRATION_9_10,
                AidomariDatabase.MIGRATION_10_11,
                AidomariDatabase.MIGRATION_11_12,
                AidomariDatabase.MIGRATION_12_13,
                AidomariDatabase.MIGRATION_13_14,
                AidomariDatabase.MIGRATION_14_15,
                AidomariDatabase.MIGRATION_15_16,
                AidomariDatabase.MIGRATION_16_17,
                AidomariDatabase.MIGRATION_17_18,
            )
            .build()
    }

    private fun createBaseV12Tables(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        includeExtractionMode: Boolean,
        includeLastCelebrated: Boolean,
    ) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `subjects` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `tts_language` TEXT NOT NULL, `sort_order` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `is_archived` INTEGER NOT NULL, `color_theme` TEXT, PRIMARY KEY(`id`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `decks` (`id` TEXT NOT NULL, `subject_id` TEXT NOT NULL, `name` TEXT NOT NULL, `split_size` INTEGER NOT NULL, `auto_continue` INTEGER NOT NULL, `shuffle_mode` INTEGER NOT NULL, `reverse_mode` INTEGER NOT NULL, `auto_speak` INTEGER NOT NULL, `speech_rate` REAL NOT NULL, `sort_order` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`subject_id`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_decks_subject_id` ON `decks` (`subject_id`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `cards` (`id` TEXT NOT NULL, `deck_id` TEXT NOT NULL, `front` TEXT NOT NULL, `back` TEXT NOT NULL, `user_question` TEXT NOT NULL, `user_supplement` TEXT NOT NULL, `is_bookmarked` INTEGER NOT NULL, `order_index` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `snoozed_until` INTEGER, `snooze_level` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`), FOREIGN KEY(`deck_id`) REFERENCES `decks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_deck_id` ON `cards` (`deck_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_front` ON `cards` (`front`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cards_snoozed_until` ON `cards` (`snoozed_until`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `study_sessions` (`deck_id` TEXT NOT NULL, `part_index` INTEGER NOT NULL, `current_card_index` INTEGER NOT NULL, `queue_card_ids_json` TEXT NOT NULL, `retry_card_ids_json` TEXT NOT NULL, `is_completed` INTEGER NOT NULL, `last_studied_at` INTEGER NOT NULL, `completed_part_indices_json` TEXT NOT NULL, PRIMARY KEY(`deck_id`), FOREIGN KEY(`deck_id`) REFERENCES `decks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `card_study_logs` (`id` TEXT NOT NULL, `card_id` TEXT NOT NULL, `is_correct` INTEGER NOT NULL, `studied_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`card_id`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_study_logs_card_id` ON `card_study_logs` (`card_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_card_study_logs_studied_at` ON `card_study_logs` (`studied_at`)")
        val lastCelebratedCol = if (includeLastCelebrated) ", `last_celebrated_step_index` INTEGER NOT NULL" else ""
        db.execSQL("CREATE TABLE IF NOT EXISTS `sugoroku_progress` (`id` TEXT NOT NULL, `current_step_index` INTEGER NOT NULL, `current_progress_in_step` INTEGER NOT NULL, `target_questions_per_step` INTEGER NOT NULL, `total_questions_answered` INTEGER NOT NULL, `total_distance_meters` REAL NOT NULL, `visited_node_ids_json` TEXT NOT NULL, `updated_at` INTEGER NOT NULL$lastCelebratedCol, PRIMARY KEY(`id`))")
        val extractionModeCol = if (includeExtractionMode) ", `extraction_mode` TEXT" else ""
        db.execSQL("CREATE TABLE IF NOT EXISTS `source_articles` (`id` TEXT NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, `domain` TEXT NOT NULL, `extracted_text` TEXT NOT NULL, `status` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `generated_card_count` INTEGER NOT NULL, `completed_section_indices` TEXT NOT NULL DEFAULT '', `target_deck_id` TEXT$extractionModeCol, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_source_articles_url` ON `source_articles` (`url`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_source_articles_status` ON `source_articles` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_source_articles_created_at` ON `source_articles` (`created_at`)")
    }

    @Test
    fun upgradeFromLegacyV12WithoutExtractionMode_toV14_succeedsAndPreservesData() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "upgrade_legacy_v12_no_mode.db"
        val upgraded = openRealMigrationDb(context, dbName, initialVersion = 12) { db ->
            createBaseV12Tables(db, includeExtractionMode = false, includeLastCelebrated = false)
            db.execSQL("INSERT INTO subjects VALUES ('sub-1', '英語', 'en-US', 0, 1000, 0, 'INDIGO')")
            db.execSQL("INSERT INTO sugoroku_progress VALUES ('default_progress', 9, 0, 1, 9, 4500.0, '[\"hakodateyama\"]', 1000)")
            db.execSQL("INSERT INTO source_articles VALUES ('art-1', 'https://example.com', '記事', 'example.com', '本文', 'PENDING', 1000, 2, '0,1', 'deck-locked')")
        }
        try {
            val articles = upgraded.sourceArticleDao().getAllArticlesSync()
            assertEquals(1, articles.size)
            assertEquals("deck-locked", articles.single().targetDeckId)
            assertEquals(null, articles.single().extractionMode)
            val progress = upgraded.aidomariDao().getSugorokuProgressSync()
            assertEquals(9, progress?.lastCelebratedStepIndex)
            assertEquals(1, upgraded.aidomariDao().getAllSubjectsSync().size)
        } finally {
            upgraded.close()
            context.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun upgradeFromCleanV12AndV13_toV14_isIdempotentAndPreservesExistingColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val v12Name = "upgrade_clean_v12.db"
        val upgradedV12 = openRealMigrationDb(context, v12Name, initialVersion = 12) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = false)
            db.execSQL("INSERT INTO source_articles VALUES ('art-2', 'https://example.com/2', '記事2', 'example.com', '本文2', 'PENDING', 1000, 1, '0', 'deck-2', 'CORE')")
        }
        try {
            val art = upgradedV12.sourceArticleDao().getArticleById("art-2")
            assertEquals("CORE", art?.extractionMode)
        } finally {
            upgradedV12.close()
            context.getDatabasePath(v12Name).delete()
        }

        val v13Name = "upgrade_v13.db"
        val upgradedV13 = openRealMigrationDb(context, v13Name, initialVersion = 13) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = true)
            db.execSQL("INSERT INTO sugoroku_progress VALUES ('default_progress', 6, 0, 1, 6, 3000.0, '[\"hakodateyama\"]', 1000, 3)")
        }
        try {
            val progress = upgradedV13.aidomariDao().getSugorokuProgressSync()
            assertEquals(6, progress?.currentStepIndex)
            assertEquals(3, progress?.lastCelebratedStepIndex)
        } finally {
            upgradedV13.close()
            context.getDatabasePath(v13Name).delete()
        }
    }

    @Test
    fun upgradeFromV14_toV16_backfillsDirectionsSupportsDualSessionsAndAddsCarryOverColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "upgrade_v14_to_v16.db"
        val upgraded = openRealMigrationDb(context, dbName, initialVersion = 14) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = true)
            db.execSQL("INSERT INTO subjects VALUES ('sub-1', '人文学', 'ja-JP', 0, 1000, 0, 'INDIGO')")
            db.execSQL("INSERT INTO decks VALUES ('deck-term', 'sub-1', '正順', 50, 0, 0, 0, 0, 1.0, 0, 1000)")
            db.execSQL("INSERT INTO decks VALUES ('deck-desc', 'sub-1', '逆順', 7, 1, 0, 1, 0, 1.0, 1, 1000)")
            db.execSQL("INSERT INTO decks VALUES ('past_yesterday_sub-1', 'sub-1', '昨日のカード', 50, 1, 0, 1, 0, 1.0, 0, 1000)")
            db.execSQL("INSERT INTO decks VALUES ('bookmark_sub-1', 'sub-1', '苦手単語（ブックマーク）', 50, 1, 0, 0, 0, 1.0, 0, 1000)")

            db.execSQL("INSERT INTO cards VALUES ('c-term-bm', 'deck-term', 'word1', 'desc1', '', '', 1, 0, 1000, NULL, 0)")
            db.execSQL("INSERT INTO cards VALUES ('c-desc-bm', 'deck-desc', 'word2', 'desc2', '', '', 1, 0, 1000, NULL, 0)")
            db.execSQL("INSERT INTO cards VALUES ('c-desc-plain', 'deck-desc', 'word3', 'desc3', '', '', 0, 1, 1000, NULL, 0)")

            db.execSQL("INSERT INTO card_study_logs VALUES ('log-t', 'c-term-bm', 1, 1500)")
            db.execSQL("INSERT INTO card_study_logs VALUES ('log-d', 'c-desc-bm', 0, 1600)")

            db.execSQL("INSERT INTO study_sessions VALUES ('deck-desc', 0, 2, '[\"c-desc-bm\"]', '[]', 0, 1700, '[0]')")
            db.execSQL("INSERT INTO study_sessions VALUES ('past_yesterday_sub-1', 0, 1, '[\"c-desc-bm\"]', '[]', 0, 1750, '[]')")
        }
        try {
            val dao = upgraded.aidomariDao()
            assertEquals("TERM_TO_DESCRIPTION", dao.getCardById("c-term-bm")?.bookmarkedDirection)
            assertEquals("DESCRIPTION_TO_TERM", dao.getCardById("c-desc-bm")?.bookmarkedDirection)
            assertEquals(null, dao.getCardById("c-desc-plain")?.bookmarkedDirection)

            val logsById = dao.getAllStudyLogsSync().associateBy { it.id }
            assertEquals("TERM_TO_DESCRIPTION", logsById["log-t"]?.studyDirection)
            assertEquals("DESCRIPTION_TO_TERM", logsById["log-d"]?.studyDirection)

            val migratedDescSession = dao.getSession("deck-desc", "DESCRIPTION_TO_TERM")
            assertNotNull(migratedDescSession)
            assertEquals(setOf(0), com.aidomari.app.domain.model.StudySession.parsePartIndices(migratedDescSession!!.completedPartIndicesJson))
            assertFalse(migratedDescSession.isRetryRound)
            assertEquals("[]", migratedDescSession.carriedOverCardIdsJson)

            val migratedPastSession = dao.getSession("past_yesterday_sub-1", "TERM_TO_DESCRIPTION")
            assertNotNull(migratedPastSession)

            // Same deck can persist independent sessions for BOTH directions AND carry-over fields
            dao.insertOrUpdateSession(
                StudySessionEntity(
                    deckId = "deck-desc",
                    partIndex = 1,
                    completedPartIndicesJson = "[1]",
                    studyDirection = "TERM_TO_DESCRIPTION",
                    isRetryRound = true,
                    carriedOverCardIdsJson = "[\"c-desc-bm\"]",
                ),
            )
            val termSession = dao.getSession("deck-desc", "TERM_TO_DESCRIPTION")!!
            assertTrue(termSession.isRetryRound)
            assertEquals("[\"c-desc-bm\"]", termSession.carriedOverCardIdsJson)
            assertNotNull(dao.getSession("deck-desc", "DESCRIPTION_TO_TERM"))
        } finally {
            upgraded.close()
            context.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun upgradeFromV15_toV16_addsCarryOverColumnsPreservingDualDirectionSessions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "upgrade_v15_to_v16.db"
        val upgraded = openRealMigrationDb(context, dbName, initialVersion = 15) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = true)
            AidomariDatabase.MIGRATION_14_15.migrate(db)
            db.execSQL("INSERT INTO subjects VALUES ('sub-1', '英語', 'en-US', 0, 1000, 0, 'INDIGO')")
            db.execSQL("INSERT INTO decks VALUES ('deck-1', 'sub-1', '単語帳', 50, 1, 0, 0, 0, 1.0, 0, 1000)")
            db.execSQL(
                "INSERT INTO study_sessions VALUES ('deck-1', 0, 2, '[\"c1\",\"c2\"]', '[\"c3\"]', 0, 5000, '[0]', 'TERM_TO_DESCRIPTION')",
            )
            db.execSQL(
                "INSERT INTO study_sessions VALUES ('deck-1', 1, 0, '[\"c2\"]', '[]', 0, 5100, '[]', 'DESCRIPTION_TO_TERM')",
            )
        }
        try {
            val migratedSession = upgraded.aidomariDao().getSession("deck-1", "TERM_TO_DESCRIPTION")!!
            assertFalse(migratedSession.isRetryRound)
            assertEquals("[]", migratedSession.carriedOverCardIdsJson)
            assertNotNull(upgraded.aidomariDao().getSession("deck-1", "DESCRIPTION_TO_TERM"))

            upgraded.aidomariDao().insertOrUpdateSession(
                migratedSession.copy(
                    partIndex = 1,
                    isRetryRound = true,
                    carriedOverCardIdsJson = "[\"c3\"]",
                ),
            )
            val updated = upgraded.aidomariDao().getSession("deck-1", "TERM_TO_DESCRIPTION")!!
            assertTrue(updated.isRetryRound)
            assertEquals("[\"c3\"]", updated.carriedOverCardIdsJson)
        } finally {
            upgraded.close()
            context.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun directionAwareProgressAndLearnedCardsQueries_filterByParentDeckDirection() = runBlocking {
        val subject = SubjectEntity(id = "sub-dir", name = "英語")
        dao.insertSubject(subject)
        val deck = DeckEntity(id = "deck-dir", subjectId = "sub-dir", name = "単語", reverseMode = false)
        dao.insertDeck(deck)
        dao.insertCards(
            listOf(
                CardEntity(id = "c1", deckId = "deck-dir", term = "A", description = "あ"),
                CardEntity(id = "c2", deckId = "deck-dir", term = "B", description = "い"),
            ),
        )
        dao.insertStudyLogs(
            listOf(
                CardStudyLogEntity("l1", "c1", isCorrect = true, studiedAt = 1000L, studyDirection = "TERM_TO_DESCRIPTION"),
                CardStudyLogEntity("l2", "c2", isCorrect = false, studiedAt = 1100L, studyDirection = "DESCRIPTION_TO_TERM"),
            ),
        )

        // When reverseMode = false (TERM_TO_DESCRIPTION): only c1's log/learned status matches
        assertEquals(listOf("l1"), dao.getLatestLogsForDeckSync("deck-dir").map { it.id })
        assertEquals(listOf("c1"), dao.getCardsWithLatestStudyTimeByDeckSync("deck-dir").map { it.card.id })
        assertEquals(listOf("c1"), dao.getCardsWithLatestStudyTimeBySubjectSync("sub-dir").map { it.card.id })

        // Switch deck to DESCRIPTION_TO_TERM (reverseMode = true): only c2's log/learned status matches
        dao.insertDeck(deck.copy(reverseMode = true))
        assertEquals(listOf("l2"), dao.getLatestLogsForDeckSync("deck-dir").map { it.id })
        assertEquals(listOf("c2"), dao.getCardsWithLatestStudyTimeByDeckSync("deck-dir").map { it.card.id })
        assertEquals(listOf("c2"), dao.getCardsWithLatestStudyTimeBySubjectSync("sub-dir").map { it.card.id })
    }

    @Test
    fun upgradeFromPreRebaseIssue134V15WithoutDirections_toV17_recoversDirectionsAndPreservesCarryOver() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "upgrade_prerebase_v15_to_v17.db"
        val upgraded = openRealMigrationDb(context, dbName, initialVersion = 15) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = true)
            db.execSQL("ALTER TABLE study_sessions ADD COLUMN is_retry_round INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE study_sessions ADD COLUMN carried_over_card_ids_json TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("INSERT INTO subjects VALUES ('sub-1', '人文学概論', 'ja-JP', 0, 1000, 0, 'INDIGO')")
            db.execSQL("INSERT INTO decks VALUES ('deck-rev', 'sub-1', '人文学概論 本文文字起こし', 7, 1, 0, 1, 0, 1.0, 0, 1000)")
            db.execSQL("INSERT INTO decks VALUES ('past_yesterday_sub-1', 'sub-1', '昨日のカード', 50, 1, 0, 1, 0, 1.0, 0, 1000)")
            db.execSQL("INSERT INTO cards VALUES ('c1', 'deck-rev', '語1', '説明1', '', '', 1, 0, 1000, NULL, 0)")
            db.execSQL("INSERT INTO card_study_logs VALUES ('l1', 'c1', 0, 1500)")
            db.execSQL(
                "INSERT INTO study_sessions VALUES ('deck-rev', 10, 3, '[\"c1\"]', '[\"c1\"]', 0, 1700, '[0,1]', 1, '[\"c1\"]')",
            )
            db.execSQL(
                "INSERT INTO study_sessions VALUES ('past_yesterday_sub-1', 0, 1, '[\"c1\"]', '[]', 0, 1800, '[]', 0, '[]')",
            )
        }
        try {
            val dao = upgraded.aidomariDao()
            assertEquals("DESCRIPTION_TO_TERM", dao.getCardById("c1")?.bookmarkedDirection)
            assertEquals("DESCRIPTION_TO_TERM", dao.getAllStudyLogsSync().single().studyDirection)

            val revSession = dao.getSession("deck-rev", "DESCRIPTION_TO_TERM")!!
            assertTrue(revSession.isRetryRound)
            assertEquals("[\"c1\"]", revSession.carriedOverCardIdsJson)
            assertEquals(10, revSession.partIndex)

            val pastSession = dao.getSession("past_yesterday_sub-1", "TERM_TO_DESCRIPTION")!!
            assertFalse(pastSession.isRetryRound)
            assertEquals("[]", pastSession.carriedOverCardIdsJson)
        } finally {
            upgraded.close()
            context.getDatabasePath(dbName).delete()
        }
    }

    @Test
    fun upgradeFromV17_toV18_addsRoundProgressColumnsPreservingExistingSessions() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "upgrade_v17_to_v18.db"
        val upgraded = openRealMigrationDb(context, dbName, initialVersion = 17) { db ->
            createBaseV12Tables(db, includeExtractionMode = true, includeLastCelebrated = true)
            AidomariDatabase.MIGRATION_14_15.migrate(db)
            AidomariDatabase.MIGRATION_15_16.migrate(db)
            db.execSQL("INSERT INTO subjects VALUES ('sub-1', '人文学', 'ja-JP', 0, 1000, 0, 'INDIGO')")
            db.execSQL("INSERT INTO decks VALUES ('deck-1', 'sub-1', '概論', 7, 1, 0, 0, 0, 1.0, 0, 1000)")
            db.execSQL(
                "INSERT INTO study_sessions VALUES ('deck-1', 18, 1, '[\"c5\",\"c6\",\"c7\",\"c8\"]', '[\"c1\",\"c2\",\"c3\",\"c4\"]', 0, 5000, '[0]', 'TERM_TO_DESCRIPTION', 1, '[\"c0\"]')",
            )
        }
        try {
            val migrated = upgraded.aidomariDao().getSession("deck-1", "TERM_TO_DESCRIPTION")!!
            assertEquals(18, migrated.partIndex)
            assertTrue(migrated.isRetryRound)
            assertEquals(null, migrated.roundTotalCount)
            assertEquals(null, migrated.roundCompletedCount)

            upgraded.aidomariDao().insertOrUpdateSession(
                migrated.copy(
                    roundTotalCount = 8,
                    roundCompletedCount = 4,
                ),
            )
            val updated = upgraded.aidomariDao().getSession("deck-1", "TERM_TO_DESCRIPTION")!!
            assertEquals(8, updated.roundTotalCount)
            assertEquals(4, updated.roundCompletedCount)
        } finally {
            upgraded.close()
            context.getDatabasePath(dbName).delete()
        }
    }
}
