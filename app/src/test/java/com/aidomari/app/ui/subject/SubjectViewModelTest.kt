package com.aidomari.app.ui.subject

import com.aidomari.app.core.ai.CardGenerationDraft
import com.aidomari.app.core.ai.CardGenerationDraftStore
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class SubjectViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var fakeRepository: FakeSubjectRepository
    private lateinit var viewModel: SubjectViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepository = FakeSubjectRepository()
        viewModel = SubjectViewModel(fakeRepository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun createSubject_savesSubjectToRepository() = runTest {
        viewModel.createSubject("英単語", "en-US")
        advanceUntilIdle()

        assertEquals(1, fakeRepository.subjectsList.size)
        assertEquals("英単語", fakeRepository.subjectsList[0].name)
        assertEquals("en-US", fakeRepository.subjectsList[0].ttsLanguage)
    }

    @Test
    fun createSubject_withColorTheme_savesColorTheme() = runTest {
        viewModel.createSubject("世界史", "ja-JP", "AMBER")
        advanceUntilIdle()

        assertEquals(1, fakeRepository.subjectsList.size)
        assertEquals("世界史", fakeRepository.subjectsList[0].name)
        assertEquals("AMBER", fakeRepository.subjectsList[0].colorTheme)
    }

    @Test
    fun updateSubject_updatesColorTheme() = runTest {
        viewModel.createSubject("数学", "ja-JP", "FOREST")
        advanceUntilIdle()

        val id = fakeRepository.subjectsList[0].id
        viewModel.updateSubject(id, "数学II・B", "ja-JP", "SAKURA")
        advanceUntilIdle()

        val updated = fakeRepository.subjectsList[0]
        assertEquals("数学II・B", updated.name)
        assertEquals("SAKURA", updated.colorTheme)
    }

    @Test
    fun deleteSubject_removesSubjectFromRepository() = runTest {
        viewModel.createSubject("世界史", "ja-JP")
        advanceUntilIdle()

        val id = fakeRepository.subjectsList[0].id
        viewModel.deleteSubject(id)
        advanceUntilIdle()

        assertTrue(fakeRepository.subjectsList.isEmpty())
    }

    @Test
    fun importData_importsJsonSuccessfully() = runTest {
        val json = """
            [
              {
                "title": "IT用語",
                "content": [
                  { "front": "API", "back": "アプリケーションプログラミングインタフェース" }
                ]
              }
            ]
        """.trimIndent()

        var success = false
        viewModel.importData(json) { result ->
            success = result.isSuccess
        }
        advanceUntilIdle()

        assertTrue(success)
        assertTrue(fakeRepository.subjectsList.isNotEmpty())
        assertEquals(1, fakeRepository.decksList.size)
        assertEquals("IT用語", fakeRepository.decksList[0].name)
    }

    @Test
    fun exportData_returnsValidExportJson() = runTest {
        viewModel.createSubject("テスト教科", "ja-JP")
        advanceUntilIdle()

        val json = viewModel.exportData()
        assertTrue(json.contains("テスト教科"))
    }

    @Test
    fun archiveAndUnarchiveSubject_separatesActiveAndArchivedLists() = runTest {
        viewModel.createSubject("英語", "en-US")
        viewModel.createSubject("数学", "ja-JP")
        advanceUntilIdle()

        val englishId = fakeRepository.subjectsList.find { it.name == "英語" }!!.id
        val mathId = fakeRepository.subjectsList.find { it.name == "数学" }!!.id

        // Archive English
        viewModel.archiveSubject(englishId)
        advanceUntilIdle()

        assertEquals(1, viewModel.subjects.value.size)
        assertEquals("数学", viewModel.subjects.value[0].name)
        assertEquals(1, viewModel.archivedSubjects.value.size)
        assertEquals("英語", viewModel.archivedSubjects.value[0].name)

        // Unarchive English
        viewModel.unarchiveSubject(englishId)
        advanceUntilIdle()

        assertEquals(2, viewModel.subjects.value.size)
        assertEquals(0, viewModel.archivedSubjects.value.size)
    }

    @Test
    fun updateSubject_updatesNameAndTtsLanguage() = runTest {
        viewModel.createSubject("英語", "en-US")
        advanceUntilIdle()

        val id = fakeRepository.subjectsList[0].id
        viewModel.updateSubject(id, "英語（上級）", "ja-JP")
        advanceUntilIdle()

        val updated = fakeRepository.getSubjectById(id)
        assertEquals("英語（上級）", updated?.name)
        assertEquals("ja-JP", updated?.ttsLanguage)
    }

    @Test
    fun importData_v2FullBackup_clearsPassedCardGenerationDraftStore() = runTest {
        var cleared = false
        val fakeDraftStore = object : CardGenerationDraftStore {
            override fun loadDraft(): CardGenerationDraft? = null
            override fun saveDraft(draft: CardGenerationDraft) = Unit
            override fun clearDraft() {
                cleared = true
            }
        }
        val vmWithDraftStore = SubjectViewModel(
            repository = fakeRepository,
            draftStore = fakeDraftStore,
        )
        val v2Json = """
            {
              "version": 2,
              "subjects": [
                {
                  "id": "sub-1",
                  "name": "英語",
                  "decks": []
                }
              ]
            }
        """.trimIndent()

        var isSuccess = false
        vmWithDraftStore.importData(v2Json) { result ->
            isSuccess = result.isSuccess
        }
        advanceUntilIdle()

        assertTrue(isSuccess)
        assertTrue(cleared)
    }

    @Test
    fun resumeTargets_prioritizesMostRecentInProgressAcrossDecksAndBookmarks() = runTest {
        fakeRepository.saveSubject(Subject(id = "sub-1", name = "英語"))
        fakeRepository.saveDeck(Deck(id = "deck-a", subjectId = "sub-1", name = "Deck A", splitSize = 2))
        fakeRepository.saveDeck(Deck(id = "deck-b", subjectId = "sub-1", name = "Deck B", splitSize = 2))
        fakeRepository.saveCards(
            listOf(
                Card(id = "ca1", deckId = "deck-a", term = "t1", description = "d1", isBookmarked = true),
                Card(id = "ca2", deckId = "deck-a", term = "t2", description = "d2"),
                Card(id = "cb1", deckId = "deck-b", term = "t3", description = "d3"),
                Card(id = "cb2", deckId = "deck-b", term = "t4", description = "d4"),
                Card(id = "cb3", deckId = "deck-b", term = "t5", description = "d5"),
            ),
        )
        fakeRepository.saveSession(
            StudySession(
                deckId = "deck-a",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = 1_000L,
                completedPartIndices = setOf(0),
            ),
        )
        fakeRepository.saveSession(
            StudySession(
                deckId = "deck-b",
                partIndex = 1,
                isCompleted = false,
                lastStudiedAt = 2_000L,
                queueCardIds = listOf("cb3"),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(
                deckId = "deck-b",
                partIndex = 1,
                deckName = "Deck B",
                completedCount = 0,
                totalCount = 1,
            ),
            viewModel.resumeTargets.value["sub-1"],
        )

        // Newer in-progress bookmark session takes priority over older in-progress regular deck session
        fakeRepository.saveSession(
            StudySession(
                deckId = "bookmark_sub-1",
                partIndex = 0,
                isCompleted = false,
                lastStudiedAt = 3_000L,
                queueCardIds = listOf("ca1"),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(
                deckId = "bookmark_sub-1",
                partIndex = 0,
                deckName = "ブックマーク",
                completedCount = 0,
                totalCount = 1,
            ),
            viewModel.resumeTargets.value["sub-1"],
        )
    }

    @Test
    fun resumeTargets_picksNextUncompletedPartAfterFinishedPart_andHidesWhenAllSnoozedOrCompleted() = runTest {
        fakeRepository.saveSubject(Subject(id = "sub-2", name = "日本史"))
        fakeRepository.saveDeck(Deck(id = "deck-hist", subjectId = "sub-2", name = "古代", splitSize = 2))
        fakeRepository.saveCards(
            listOf(
                Card(id = "h1", deckId = "deck-hist", term = "飛鳥", description = "1"),
                Card(id = "h2", deckId = "deck-hist", term = "奈良", description = "2"),
                Card(id = "h3", deckId = "deck-hist", term = "平安", description = "3"),
            ),
        )
        advanceUntilIdle()

        // Unstudied deck -> starts at Part 1 (partIndex = 0)
        assertEquals(
            SubjectResumeTarget(deckId = "deck-hist", partIndex = 0, deckName = "古代"),
            viewModel.resumeTargets.value["sub-2"],
        )

        // Finish Part 1 -> recommends Part 2 (partIndex = 1)
        fakeRepository.saveSession(
            StudySession(
                deckId = "deck-hist",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = 5_000L,
                completedPartIndices = setOf(0),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(deckId = "deck-hist", partIndex = 1, deckName = "古代"),
            viewModel.resumeTargets.value["sub-2"],
        )

        // Finish Part 2 as well -> no uncompleted parts remain -> resume target removed
        fakeRepository.saveSession(
            StudySession(
                deckId = "deck-hist",
                partIndex = 1,
                isCompleted = true,
                lastStudiedAt = 6_000L,
                completedPartIndices = setOf(0, 1),
            ),
        )
        advanceUntilIdle()

        assertNull(viewModel.resumeTargets.value["sub-2"])

        // Even an unstudied deck hides resume button when all cards are snoozed
        fakeRepository.saveSubject(Subject(id = "sub-snooze", name = "古文"))
        fakeRepository.saveDeck(Deck(id = "deck-sn", subjectId = "sub-snooze", name = "助動詞", splitSize = 10))
        fakeRepository.saveCards(
            listOf(
                Card(
                    id = "sn1",
                    deckId = "deck-sn",
                    term = "き",
                    description = "過去",
                    snoozedUntil = System.currentTimeMillis() + 86_400_000L,
                    snoozeLevel = 1,
                ),
            ),
        )
        advanceUntilIdle()

        assertNull(viewModel.resumeTargets.value["sub-snooze"])
    }

    @Test
    fun resumeTargets_includesSameDayPastDayDeck_andIgnoresStalePastDaySessionAcross4Am() = runTest {
        val zone = ZoneId.systemDefault()
        val fixedToday = LocalDate.of(2026, 12, 28)
        val sameDayMillis = ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val staleBefore4AmMillis = ZonedDateTime.of(2026, 12, 28, 3, 55, 0, 0, zone).toInstant().toEpochMilli()

        val vmWithFixedDay = SubjectViewModel(
            repository = fakeRepository,
            todayProvider = { fixedToday },
        )
        fakeRepository.saveSubject(Subject(id = "sub-p", name = "世界史"))
        fakeRepository.saveDeck(Deck(id = "deck-p", subjectId = "sub-p", name = "現代", splitSize = 5))
        val card = Card(id = "p1", deckId = "deck-p", term = "条約", description = "歴史")
        fakeRepository.saveCard(card)
        fakeRepository.pastDayGroupsMap["sub-p"] = mapOf(
            PastDayDeckType.WEEK to PastDayGroup(
                type = PastDayDeckType.WEEK,
                targetDate = fixedToday.minusDays(7),
                daysAgo = 7L,
                cards = listOf(card),
                entries = listOf(PastDayCardEntry(card = card, studyDirection = StudyDirection.TERM_TO_DESCRIPTION)),
            ),
        )
        // Complete regular deck so past-day deck would only be picked if valid / in-progress
        fakeRepository.saveSession(
            StudySession(
                deckId = "deck-p",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = 1_000L,
                completedPartIndices = setOf(0),
            ),
        )
        // Same-day in-progress past-day session -> selected directly
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_week_sub-p",
                partIndex = 0,
                isCompleted = false,
                lastStudiedAt = sameDayMillis,
                queueCardIds = listOf("p1"),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(
                deckId = "past_week_sub-p",
                partIndex = 0,
                deckName = "7日前のカード",
                completedCount = 0,
                totalCount = 1,
            ),
            vmWithFixedDay.resumeTargets.value["sub-p"],
        )

        // Replace with a stale session before 4:00 AM + completed yesterday past-day deck absent ->
        // past_week session is treated as fresh (uncompleted partIndex = 0), NOT as an older stale resumed session
        fakeRepository.saveDeck(Deck(id = "deck-p2", subjectId = "sub-p", name = "近代", splitSize = 5))
        fakeRepository.saveCard(Card(id = "p2", deckId = "deck-p2", term = "産業革命", description = "18世紀"))
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_week_sub-p",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = staleBefore4AmMillis,
                completedPartIndices = setOf(0),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(deckId = "deck-p2", partIndex = 0, deckName = "近代"),
            vmWithFixedDay.resumeTargets.value["sub-p"],
        )
    }

    @Test
    fun resumeTargets_whenStalePastDayCrosses4Am_fallsBackToRecentInProgressOrCompletedNextPartOrNullWhenNoNextPart() = runTest {
        val zone = ZoneId.systemDefault()
        val fixedToday = LocalDate.of(2026, 12, 28)
        val staleBefore4AmMillis = ZonedDateTime.of(2026, 12, 28, 3, 55, 0, 0, zone).toInstant().toEpochMilli()

        val vmWithFixedDay = SubjectViewModel(
            repository = fakeRepository,
            todayProvider = { fixedToday },
        )
        fakeRepository.saveSubject(Subject(id = "sub-roll", name = "生物"))
        fakeRepository.saveDeck(Deck(id = "d-older", subjectId = "sub-roll", name = "細胞", splitSize = 2))
        fakeRepository.saveDeck(Deck(id = "d-recent", subjectId = "sub-roll", name = "遺伝", splitSize = 2))
        val c1 = Card(id = "b1", deckId = "d-older", term = "細胞膜", description = "1")
        val c2 = Card(id = "b2", deckId = "d-older", term = "核", description = "2")
        val c3 = Card(id = "b3", deckId = "d-recent", term = "DNA", description = "3")
        val c4 = Card(id = "b4", deckId = "d-recent", term = "RNA", description = "4")
        val c5 = Card(id = "b5", deckId = "d-recent", term = "酵素", description = "5")
        fakeRepository.saveCards(listOf(c1, c2, c3, c4, c5))
        fakeRepository.pastDayGroupsMap["sub-roll"] = mapOf(
            PastDayDeckType.WEEK to PastDayGroup(
                type = PastDayDeckType.WEEK,
                targetDate = fixedToday.minusDays(7),
                daysAgo = 7L,
                cards = listOf(c3),
                entries = listOf(PastDayCardEntry(card = c3, studyDirection = StudyDirection.TERM_TO_DESCRIPTION)),
            ),
        )
        // Interrupted stale 7-day deck across 4:00 AM
        fakeRepository.saveSession(
            StudySession(
                deckId = "past_week_sub-roll",
                partIndex = 0,
                currentCardIndex = 0,
                isCompleted = false,
                lastStudiedAt = staleBefore4AmMillis,
                queueCardIds = listOf("b3"),
            ),
        )
        // Older paused deck vs more recent paused deck
        fakeRepository.saveSession(
            StudySession(
                deckId = "d-older",
                partIndex = 0,
                currentCardIndex = 1,
                isCompleted = false,
                lastStudiedAt = 1_000L,
                queueCardIds = listOf("b2"),
            ),
        )
        fakeRepository.saveSession(
            StudySession(
                deckId = "d-recent",
                partIndex = 0,
                currentCardIndex = 1,
                isCompleted = false,
                lastStudiedAt = 2_000L,
                queueCardIds = listOf("b4"),
            ),
        )
        advanceUntilIdle()

        // 1. Stale virtual deck is ignored -> resumes most recently studied deck's in-progress part
        assertEquals(
            SubjectResumeTarget(
                deckId = "d-recent",
                partIndex = 0,
                deckName = "遺伝",
                completedCount = 1,
                totalCount = 2,
            ),
            vmWithFixedDay.resumeTargets.value["sub-roll"],
        )

        // 2. Completing that recent part -> shows next unstarted part ("開始", completedCount = null)
        //    even though d-older still has an older paused part
        fakeRepository.saveSession(
            StudySession(
                deckId = "d-recent",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = 2_500L,
                completedPartIndices = setOf(0),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(
                deckId = "d-recent",
                partIndex = 1,
                deckName = "遺伝",
                completedCount = null,
                totalCount = null,
            ),
            vmWithFixedDay.resumeTargets.value["sub-roll"],
        )

        // 3. Completing the LAST part of d-recent (no next part left in d-recent) ->
        //    falls back cleanly to d-older's remaining in-progress part
        fakeRepository.saveSession(
            StudySession(
                deckId = "d-recent",
                partIndex = 1,
                isCompleted = true,
                lastStudiedAt = 3_000L,
                completedPartIndices = setOf(0, 1),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectResumeTarget(
                deckId = "d-older",
                partIndex = 0,
                deckName = "細胞",
                completedCount = 1,
                totalCount = 2,
            ),
            vmWithFixedDay.resumeTargets.value["sub-roll"],
        )

        // 4. Completing d-older's last part as well (and clearing virtual past-day cards) ->
        //    returns null safely when no next part exists anywhere
        fakeRepository.pastDayGroupsMap["sub-roll"] = emptyMap()
        fakeRepository.saveSession(
            StudySession(
                deckId = "d-older",
                partIndex = 0,
                isCompleted = true,
                lastStudiedAt = 3_500L,
                completedPartIndices = setOf(0),
            ),
        )
        fakeRepository.addStudyLog(
            CardStudyLog(id = "log-done", cardId = "b1", isCorrect = true, studiedAt = 3_500L),
        )
        advanceUntilIdle()

        assertNull(vmWithFixedDay.resumeTargets.value["sub-roll"])
    }

    @Test
    fun subjectProgresses_tracksActiveLearnedCountAcrossDecksDirectionsAndSnoozedCards() = runTest {
        fakeRepository.saveSubject(Subject(id = "sub-prog", name = "英語"))
        fakeRepository.saveDeck(
            Deck(
                id = "d-fwd",
                subjectId = "sub-prog",
                name = "基本",
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
            ),
        )
        fakeRepository.saveDeck(
            Deck(
                id = "d-rev",
                subjectId = "sub-prog",
                name = "逆引き",
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            ),
        )
        val futureSnooze = System.currentTimeMillis() + 86_400_000L
        fakeRepository.saveCards(
            listOf(
                Card(id = "c1", deckId = "d-fwd", term = "t1", description = "d1"),
                Card(id = "c2", deckId = "d-fwd", term = "t2", description = "d2"),
                Card(id = "c3", deckId = "d-rev", term = "t3", description = "d3"),
                Card(
                    id = "c4-snoozed",
                    deckId = "d-rev",
                    term = "t4",
                    description = "d4",
                    snoozedUntil = futureSnooze,
                    snoozeLevel = 1,
                ),
            ),
        )
        // c1 correct in TERM_TO_DESCRIPTION, c2 answered in wrong direction only, c3 correct in DESCRIPTION_TO_TERM
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l1", cardId = "c1", isCorrect = true, studiedAt = 1_000L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
        )
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l2", cardId = "c2", isCorrect = true, studiedAt = 1_500L, studyDirection = StudyDirection.DESCRIPTION_TO_TERM),
        )
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l3", cardId = "c3", isCorrect = true, studiedAt = 2_000L, studyDirection = StudyDirection.DESCRIPTION_TO_TERM),
        )
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l4", cardId = "c4-snoozed", isCorrect = true, studiedAt = 2_500L, studyDirection = StudyDirection.DESCRIPTION_TO_TERM),
        )
        advanceUntilIdle()

        // 3 active cards (c1, c2, c3); 2 learned (c1, c3) -> 66%
        assertEquals(
            SubjectProgressUiModel(activeCardCount = 3, activeLearnedCardCount = 2, totalCardCount = 4),
            viewModel.subjectProgresses.value["sub-prog"],
        )

        // Newer incorrect log on c1 reduces learned count to 1 / 3
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l5", cardId = "c1", isCorrect = false, studiedAt = 3_000L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
        )
        advanceUntilIdle()

        assertEquals(
            SubjectProgressUiModel(activeCardCount = 3, activeLearnedCardCount = 1, totalCardCount = 4),
            viewModel.subjectProgresses.value["sub-prog"],
        )

        // Completing remaining cards reaches 100%
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l6", cardId = "c1", isCorrect = true, studiedAt = 4_000L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
        )
        fakeRepository.addStudyLog(
            CardStudyLog(id = "l7", cardId = "c2", isCorrect = true, studiedAt = 4_500L, studyDirection = StudyDirection.TERM_TO_DESCRIPTION),
        )
        advanceUntilIdle()

        val completed = viewModel.subjectProgresses.value["sub-prog"]
        assertEquals(
            SubjectProgressUiModel(activeCardCount = 3, activeLearnedCardCount = 3, totalCardCount = 4),
            completed,
        )
        assertTrue(completed?.isAllCompleted == true)
    }

    private class FakeSubjectRepository : WordsRepository {
        val subjectsList = mutableListOf<Subject>()
        val decksList = mutableListOf<Deck>()
        val cardsList = mutableListOf<Card>()
        val sessionsList = mutableListOf<StudySession>()
        val pastDayGroupsMap = mutableMapOf<String, Map<PastDayDeckType, PastDayGroup>>()
        val subjectsFlow = MutableStateFlow<List<Subject>>(emptyList())
        private val decksFlow = MutableStateFlow<List<Deck>>(emptyList())
        private val cardsFlow = MutableStateFlow<List<Card>>(emptyList())
        private val sessionsFlow = MutableStateFlow<List<StudySession>>(emptyList())
        private val studyLogsList = mutableListOf<CardStudyLog>()
        private val studyLogsFlow = MutableStateFlow<List<CardStudyLog>>(emptyList())

        fun addStudyLog(log: CardStudyLog) {
            studyLogsList.add(log)
            studyLogsFlow.value = studyLogsList.toList()
        }

        override fun getAllSubjects(): Flow<List<Subject>> = subjectsFlow
        override suspend fun getSubjectById(id: String): Subject? = subjectsList.find { it.id == id }
        override suspend fun saveSubject(subject: Subject) {
            subjectsList.removeIf { it.id == subject.id }
            subjectsList.add(subject)
            subjectsFlow.value = subjectsList.toList()
        }
        override suspend fun deleteSubject(id: String) {
            subjectsList.removeIf { it.id == id }
            subjectsFlow.value = subjectsList.toList()
        }

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> =
            decksFlow.map { list -> list.filter { it.subjectId == subjectId && !Deck.isPastDayDeck(it.id) } }
        override fun getPastDayDecksFlow(subjectId: String): Flow<List<Deck>> =
            decksFlow.map { list -> list.filter { it.subjectId == subjectId && Deck.isPastDayDeck(it.id) } }
        override fun getDeckFlow(deckId: String): Flow<Deck?> =
            decksFlow.map { list -> list.find { it.id == deckId } }
        override suspend fun getDeckById(deckId: String): Deck? = decksList.find { it.id == deckId }
        override suspend fun saveDeck(deck: Deck) {
            decksList.removeIf { it.id == deck.id }
            decksList.add(deck)
            decksFlow.value = decksList.toList()
        }
        override suspend fun deleteDeck(deckId: String) {
            decksList.removeIf { it.id == deckId }
            decksFlow.value = decksList.toList()
        }

        override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
            cardsFlow.map { list -> list.filter { it.deckId == deckId } }
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
            cardsList.filter { it.deckId == deckId }
        override suspend fun getCardById(cardId: String): Card? = cardsList.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {
            cardsList.removeIf { it.id == card.id }
            cardsList.add(card)
            cardsFlow.value = cardsList.toList()
        }
        override suspend fun saveCards(newCards: List<Card>) {
            newCards.forEach { newCard ->
                cardsList.removeIf { it.id == newCard.id }
                cardsList.add(newCard)
            }
            cardsFlow.value = cardsList.toList()
        }
        override suspend fun deleteCard(cardId: String) {
            cardsList.removeIf { it.id == cardId }
            cardsFlow.value = cardsList.toList()
        }
        override suspend fun setBookmark(
            cardId: String,
            isBookmarked: Boolean,
            bookmarkedDirection: StudyDirection?,
        ) {
        }

        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
            cardsFlow.map { list ->
                val subjectDeckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
                list.filter { it.isBookmarked && subjectDeckIds.contains(it.deckId) }
            }

        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()

        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null

        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> {
            val subjectDeckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
            return cardsList.filter { subjectDeckIds.contains(it.deckId) }
        }

        override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> =
            cardsFlow.map {
                val subjectDeckIds = decksList.filter { d -> d.subjectId == subjectId }.map { d -> d.id }.toSet()
                it.filter { card -> subjectDeckIds.contains(card.deckId) }
            }

        override fun getPastDayCardsBySubject(subjectId: String): Flow<Map<PastDayDeckType, PastDayGroup>> =
            studyLogsFlow.map { pastDayGroupsMap[subjectId].orEmpty() }

        override suspend fun getSession(
            deckId: String,
            studyDirection: StudyDirection,
        ): StudySession? = sessionsList.find { it.deckId == deckId && it.studyDirection == studyDirection }

        override fun getSessionFlow(
            deckId: String,
            studyDirection: StudyDirection,
        ): Flow<StudySession?> =
            sessionsFlow.map { list -> list.find { it.deckId == deckId && it.studyDirection == studyDirection } }

        override fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> =
            sessionsFlow.map { list ->
                val subjectDeckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
                list.filter {
                    subjectDeckIds.contains(it.deckId) ||
                        it.deckId == "bookmark_$subjectId" ||
                        PastDayDeckType.fromDeckId(it.deckId)?.second == subjectId
                }
            }

        override suspend fun saveSession(session: StudySession) {
            sessionsList.removeIf { it.deckId == session.deckId && it.studyDirection == session.studyDirection }
            sessionsList.add(session)
            sessionsFlow.value = sessionsList.toList()
        }

        override suspend fun deleteSession(
            deckId: String,
            studyDirection: StudyDirection?,
        ) {
            sessionsList.removeIf {
                it.deckId == deckId && (studyDirection == null || it.studyDirection == studyDirection)
            }
            sessionsFlow.value = sessionsList.toList()
        }

        override fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> = studyLogsFlow
    }
}
