package com.aidomari.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WordsRepositoryImplTest {

    private lateinit var db: AidomariDatabase
    private lateinit var repository: WordsRepositoryImpl

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AidomariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WordsRepositoryImpl(db.aidomariDao(), context)
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun getSugorokuProgressSync_initializesDefaultProgressIfEmpty() = runBlocking {
        val progress = repository.getSugorokuProgressSync()
        assertEquals(0, progress.currentStepIndex)
        assertEquals(0, progress.currentProgressInStep)
        assertEquals(1, progress.targetQuestionsPerStep)
        assertEquals(setOf("hakodateyama"), progress.visitedNodeIds)

        // Verify it was persisted
        val secondCall = repository.getSugorokuProgressSync()
        assertEquals(progress.id, secondCall.id)
    }

    @Test
    fun recordSugorokuProgress_advancesStepsAndEmitsFlow() = runBlocking {
        // Initial
        val initial = repository.getSugorokuProgress().first()
        assertEquals(0, initial.currentStepIndex)

        // Advance by 1 question (advances to step 1)
        val p1 = repository.recordSugorokuProgress(1)
        assertEquals(1, p1.currentStepIndex)
        assertEquals(0, p1.currentProgressInStep)
        assertEquals(1, p1.totalQuestionsAnswered)
        assertTrue(p1.visitedNodeIds.contains(com.aidomari.app.domain.model.HokkaidoAct1Route.routeNodes[1].id))

        // Advance by 2 more questions (advances to step 3)
        val p2 = repository.recordSugorokuProgress(2)
        assertEquals(3, p2.currentStepIndex)
        assertEquals(0, p2.currentProgressInStep)
        assertEquals(3, p2.totalQuestionsAnswered)
        assertTrue(p2.visitedNodeIds.contains(com.aidomari.app.domain.model.HokkaidoAct1Route.routeNodes[3].id))

        // Flow should reflect updated progress
        val flowValue = repository.getSugorokuProgress().first()
        assertEquals(3, flowValue.currentStepIndex)
        assertEquals(0, flowValue.currentProgressInStep)
        assertEquals(3, flowValue.totalQuestionsAnswered)
    }

    @Test
    fun recordStudyWalkingProgress_advancesMetersAndUpdatesAnchor() = runBlocking {
        // 10 seconds @ 1x => ~13.33m
        val p1 = repository.recordStudyWalkingProgress(durationSeconds = 10f, speedMultiplier = 1f)
        assertEquals(13.333f, p1.totalDistanceMeters, 0.01f)
        assertEquals(0, p1.currentStepIndex)
        assertEquals(1, p1.totalQuestionsAnswered)

        // Advance 550m more to surpass leg 0 (558m)
        val p2 = repository.recordSugorokuDistance(550f)
        assertTrue(p2.totalDistanceMeters >= 558f)
        assertEquals(1, p2.currentStepIndex)
        assertTrue(p2.visitedNodeIds.contains("monument_of_yanagawa_kumakichi"))

        // Reset
        val pReset = repository.resetSugorokuProgress()
        assertEquals(0f, pReset.totalDistanceMeters, 0.001f)
        assertEquals(0, pReset.currentStepIndex)
        assertEquals(setOf("hakodateyama"), pReset.visitedNodeIds)
    }

    @Test
    fun fullDatabaseBackupV2_exportAndRestorePreservesLogsSessionsSugorokuAndArticles() = runBlocking {
        val articleRepo = SourceArticleRepositoryImpl(db.sourceArticleDao())
        val exporter = com.aidomari.app.core.importer.WordsDataExporter(repository, articleRepo)
        val importer = com.aidomari.app.core.importer.WordsDataImporter(repository, articleRepo)

        val subject = com.aidomari.app.domain.model.Subject(id = "sub-room", name = "人文学", ttsLanguage = "ja")
        val deck = com.aidomari.app.domain.model.Deck(
            id = "deck-room",
            subjectId = subject.id,
            name = "人文学概論",
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        val card = com.aidomari.app.domain.model.Card(
            id = "card-room-1",
            deckId = deck.id,
            term = "トピカ",
            description = "問題の所在を見抜く技術",
            snoozedUntil = 1234567890L,
            snoozeLevel = 1,
        )
        repository.saveSubject(subject)
        repository.saveDeck(deck)
        repository.saveCards(listOf(card))
        repository.recordStudyLog(card.id, isCorrect = false)
        repository.recordStudyLog(card.id, isCorrect = true)
        repository.saveSession(
            com.aidomari.app.domain.model.StudySession(
                deckId = deck.id,
                partIndex = 0,
                currentCardIndex = 1,
                queueCardIds = listOf(card.id),
                completedPartIndices = setOf(0),
                isRetryRound = true,
                carriedOverCardIds = listOf(card.id),
                roundTotalCount = 8,
                roundCompletedCount = 4,
            ),
        )
        repository.recordSugorokuDistance(600f)
        val ingested = articleRepo.ingestArticle("https://example.com/hum", "人文学", "本文").getOrThrow()
        articleRepo.updateCompletedSectionIndices(
            id = ingested.id,
            completedSectionIndices = setOf(0, 1),
            status = com.aidomari.app.domain.model.article.ArticleStatus.PENDING,
            cardCount = 1,
            targetDeckId = deck.id,
        )

        val backupJson = exporter.exportAll()

        // Overwrite DB with empty/different data then restore from v2 backup
        repository.deleteSubject(subject.id)
        repository.resetSugorokuProgress()
        articleRepo.deleteArticle(ingested.id)

        val summary = importer.importJson(backupJson).getOrThrow()
        assertTrue(summary.isFullRestore)
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)
        assertEquals(2, summary.studyLogsCount)
        assertEquals(1, summary.studySessionsCount)
        assertEquals(1, summary.sourceArticlesCount)

        val restoredCard = repository.getCardById(card.id)
        assertEquals(1234567890L, restoredCard?.snoozedUntil)
        assertEquals(1, restoredCard?.snoozeLevel)
        assertEquals(2, repository.getAllStudyLogsSync().size)
        val restoredSession = repository.getSession(deck.id)
        assertEquals(setOf(0), restoredSession?.completedPartIndices)
        assertEquals(true, restoredSession?.isRetryRound)
        assertEquals(listOf(card.id), restoredSession?.carriedOverCardIds)
        assertEquals(8, restoredSession?.roundTotalCount)
        assertEquals(4, restoredSession?.roundCompletedCount)
        assertTrue(repository.getSugorokuProgressSync().totalDistanceMeters >= 600f)
        val restoredArticle = articleRepo.getArticleById(ingested.id)
        assertEquals(setOf(0, 1), restoredArticle?.completedSectionIndices)
        assertEquals(deck.id, restoredArticle?.targetDeckId)
    }

    @Test
    fun getPastDayCardsBySubject_keepsYesterdayCardEvenAfterStudyingToday() = runBlocking {
        val subject = com.aidomari.app.domain.model.Subject(id = "sub-past", name = "英語")
        val deck = com.aidomari.app.domain.model.Deck(id = "deck-past", subjectId = subject.id, name = "単語")
        val cardYesterday = com.aidomari.app.domain.model.Card(
            id = "c-y",
            deckId = deck.id,
            term = "apple",
            description = "りんご",
        )
        val cardTodayOnly = com.aidomari.app.domain.model.Card(
            id = "c-t",
            deckId = deck.id,
            term = "book",
            description = "本",
        )
        repository.saveSubject(subject)
        repository.saveDeck(deck)
        repository.saveCards(listOf(cardYesterday, cardTodayOnly))

        val yesterdayMillis = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis() - 3_600_000L
        db.aidomariDao().insertStudyLog(
            com.aidomari.app.core.database.entity.CardStudyLogEntity(
                id = "log-yesterday",
                cardId = cardYesterday.id,
                isCorrect = true,
                studiedAt = yesterdayMillis,
            ),
        )
        // New card studied only today must NOT enter yesterday's group
        repository.recordStudyLog(cardTodayOnly.id, isCorrect = true)
        // Reviewing yesterday's card today must NOT drop it from today's yesterday-snapshot
        repository.recordStudyLog(cardYesterday.id, isCorrect = true)

        val groups = repository.getPastDayCardsBySubject(subject.id).first()
        val syncCards = repository.getCardsForPastDayDeckSync(
            subject.id,
            com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY,
        )

        assertEquals(listOf("c-y"), groups[com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
        assertEquals(listOf("c-y"), syncCards.map { it.id })
    }

    @Test
    fun pastDayDecks_renamesLegacyWeekTitle_andSortsBucketsByLowestAccuracyIgnoringTodayLogs() = runBlocking {
        val subject = com.aidomari.app.domain.model.Subject(id = "sub-acc", name = "英語")
        val deck = com.aidomari.app.domain.model.Deck(id = "deck-acc", subjectId = subject.id, name = "単語")
        val cardLow = com.aidomari.app.domain.model.Card(id = "c-low", deckId = deck.id, term = "low", description = "低正答")
        val cardHigh = com.aidomari.app.domain.model.Card(id = "c-high", deckId = deck.id, term = "high", description = "高正答")
        val card8Days = com.aidomari.app.domain.model.Card(id = "c-w8", deckId = deck.id, term = "w8", description = "8日前")
        val card11Days = com.aidomari.app.domain.model.Card(id = "c-w11", deckId = deck.id, term = "w11", description = "11日前")
        val card16Days = com.aidomari.app.domain.model.Card(id = "c-2w", deckId = deck.id, term = "2w", description = "16日前")
        val card24Days = com.aidomari.app.domain.model.Card(id = "c-3w", deckId = deck.id, term = "3w", description = "24日前")

        repository.saveSubject(subject)
        repository.saveDeck(deck)
        repository.saveCards(listOf(cardLow, cardHigh, card8Days, card11Days, card16Days, card24Days))
        // 既存の旧名称「先週のカード」が設定付きで保存されているケース
        repository.saveDeck(
            com.aidomari.app.domain.model.Deck(
                id = "past_week_${subject.id}",
                subjectId = subject.id,
                name = "先週のカード",
                splitSize = 20,
                autoContinue = false,
            ),
        )

        val renamedWeek = repository.getOrCreatePastDayDeck(subject.id, com.aidomari.app.domain.model.PastDayDeckType.WEEK)
        assertEquals("7日前のカード", renamedWeek.name)
        assertEquals(20, renamedWeek.splitSize)
        assertFalse(renamedWeek.autoContinue)

        val startOfToday = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis()
        val dayMs = 86_400_000L
        val yesterdayNoon = startOfToday - (12L * 3_600_000L)
        val day8Noon = startOfToday - (8L * dayMs) + (12L * 3_600_000L)
        val day11Noon = startOfToday - (11L * dayMs) + (12L * 3_600_000L)
        val day16Noon = startOfToday - (16L * dayMs) + (12L * 3_600_000L)
        val day24Noon = startOfToday - (24L * dayMs) + (12L * 3_600_000L)

        db.aidomariDao().insertStudyLogs(
            listOf(
                // 昨日: cardLow は 1/3 (33%)、cardHigh は 1/1 (100%)
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y1", cardLow.id, false, yesterdayNoon - 20_000L),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y2", cardLow.id, false, yesterdayNoon - 10_000L),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y3", cardLow.id, true, yesterdayNoon),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y4", cardHigh.id, true, yesterdayNoon + 10_000L),
                // 7〜13日前: day11 の card11Days (50%) が day8 の card8Days (100%) より先に来る
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-w1", card11Days.id, false, day11Noon - 10_000L),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-w2", card11Days.id, true, day11Noon),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-w3", card8Days.id, true, day8Noon),
                // 14〜20日前 / 21〜27日前
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-2w", card16Days.id, true, day16Noon),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-3w", card24Days.id, true, day24Noon),
            ),
        )
        // 当日（今日）cardHigh をミスしても昨日の正答率順には影響しない
        repository.recordStudyLog(cardHigh.id, isCorrect = false)

        val groups = repository.getPastDayCardsBySubject(subject.id).first()
        assertEquals(listOf("c-low", "c-high"), groups[com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
        assertEquals(listOf("c-w11", "c-w8"), groups[com.aidomari.app.domain.model.PastDayDeckType.WEEK]?.cards?.map { it.id })
        assertEquals(listOf("c-2w"), groups[com.aidomari.app.domain.model.PastDayDeckType.TWO_WEEKS]?.cards?.map { it.id })
        assertEquals(listOf("c-3w"), groups[com.aidomari.app.domain.model.PastDayDeckType.THREE_WEEKS]?.cards?.map { it.id })
    }

    @Test
    fun recordStudyWalkingProgress_concurrentCalls_doNotLoseUpdates() = runBlocking {
        coroutineScope {
            List(12) {
                async {
                    repository.recordStudyWalkingProgress(durationSeconds = 10f, speedMultiplier = 1.0f)
                }
            }.awaitAll()
        }

        val progress = repository.getSugorokuProgressSync()
        assertEquals(12, progress.totalQuestionsAnswered)
        val expectedOne = com.aidomari.app.domain.util.SugorokuWalkingCalculator.calculateDistanceMeters(10f, 1.0f)
        assertEquals(expectedOne * 12f, progress.totalDistanceMeters, 0.05f)
    }

    @Test
    fun advanceToNextAnchor_whenGoalAlreadyReached_doesNotAddExtraMeters() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legs = com.aidomari.app.domain.model.Act1TravelRoute.getLegs(context)
        val totalRouteMeters = legs.sumOf { it.distanceMeters.toDouble() }.toFloat()
        assertTrue(totalRouteMeters > 0f)

        repository.recordSugorokuDistance(totalRouteMeters)
        val before = repository.getSugorokuProgressSync().totalDistanceMeters
        val after = repository.advanceToNextAnchor().totalDistanceMeters

        assertEquals(before, after, 0.001f)
    }

    @Test
    fun restoreSnapshot_atomicallyReplacesSourceArticlesInSingleTransaction() = runBlocking {
        val articleDao = db.sourceArticleDao()
        articleDao.insertOrUpdateArticle(
            com.aidomari.app.core.database.entity.SourceArticleEntity(
                id = "old-art",
                url = "https://old.example.com",
                title = "古い記事",
                domain = "old.example.com",
                extractedText = "本文",
                status = com.aidomari.app.domain.model.article.ArticleStatus.PENDING.name,
            ),
        )
        assertEquals(1, articleDao.getAllArticlesSync().size)

        repository.restoreSnapshot(
            com.aidomari.app.domain.model.DatabaseBackupSnapshot(
                subjects = emptyList(),
                decks = emptyList(),
                cards = emptyList(),
                sourceArticles = emptyList(),
            ),
        )
        assertTrue(articleDao.getAllArticlesSync().isEmpty())
    }

    @Test
    fun studyDirection_separatesLogsProgressBookmarksSessionsAndPastDayEntries() = runBlocking {
        val subject = com.aidomari.app.domain.model.Subject(id = "sub-sd", name = "人文学")
        val deckDesc = com.aidomari.app.domain.model.Deck(
            id = "deck-sd",
            subjectId = subject.id,
            name = "人文学概論",
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        val card1 = com.aidomari.app.domain.model.Card(
            id = "c-sd1",
            deckId = deckDesc.id,
            term = "現象学",
            description = "意識経験の構造を記述する立場",
        )
        val card2 = com.aidomari.app.domain.model.Card(
            id = "c-sd2",
            deckId = deckDesc.id,
            term = "トピカ",
            description = "議論の発見術",
        )
        repository.saveSubject(subject)
        repository.saveDeck(deckDesc)
        repository.saveCards(listOf(card1, card2))

        // setBookmark without explicit direction resolves parent deck's DESCRIPTION_TO_TERM
        repository.setBookmark(card1.id, isBookmarked = true)
        assertEquals(
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            repository.getCardById(card1.id)?.bookmarkedDirection,
        )
        // Switching bookmark off clears bookmarkedDirection
        repository.setBookmark(card1.id, isBookmarked = false)
        assertEquals(null, repository.getCardById(card1.id)?.bookmarkedDirection)

        // Same card studied yesterday in BOTH directions -> 2 PastDay entries
        val yesterdayNoon = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis() - 43_200_000L
        db.aidomariDao().insertStudyLogs(
            listOf(
                com.aidomari.app.core.database.entity.CardStudyLogEntity(
                    id = "l-y-desc",
                    cardId = card1.id,
                    isCorrect = false,
                    studiedAt = yesterdayNoon - 10_000L,
                    studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM.name,
                ),
                com.aidomari.app.core.database.entity.CardStudyLogEntity(
                    id = "l-y-term",
                    cardId = card1.id,
                    isCorrect = true,
                    studiedAt = yesterdayNoon,
                    studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION.name,
                ),
            ),
        )
        val yesterdayEntries = repository.getPastDayEntriesSync(
            subject.id,
            com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY,
        )
        assertEquals(
            listOf(
                card1.id to com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
                card1.id to com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            ),
            yesterdayEntries.map { it.card.id to it.studyDirection },
        )

        // Independent sessions for BOTH directions on same regular deck
        val sDesc = com.aidomari.app.domain.model.StudySession(
            deckId = deckDesc.id,
            completedPartIndices = setOf(0),
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        val sTerm = com.aidomari.app.domain.model.StudySession(
            deckId = deckDesc.id,
            completedPartIndices = setOf(1),
            studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
        )
        repository.saveSession(sDesc)
        repository.saveSession(sTerm)
        assertEquals(
            setOf(0),
            repository.getSession(deckDesc.id, com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM)?.completedPartIndices,
        )
        assertEquals(
            setOf(1),
            repository.getSession(deckDesc.id, com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION)?.completedPartIndices,
        )

        // Deleting with studyDirection=null deletes both
        repository.deleteSession(deckDesc.id)
        assertEquals(null, repository.getSession(deckDesc.id, com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM))
        assertEquals(null, repository.getSession(deckDesc.id, com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION))
    }

    @Test
    fun getOrCreateBookmarkDeck_createsBookmarkName_andRenamesLegacyDeck() = runBlocking {
        val subjectNew = com.aidomari.app.domain.model.Subject(id = "sub-bm-new", name = "新規")
        val subjectLegacy = com.aidomari.app.domain.model.Subject(id = "sub-bm-old", name = "既存")
        repository.saveSubject(subjectNew)
        repository.saveSubject(subjectLegacy)

        val created = repository.getOrCreateBookmarkDeck(subjectNew.id)
        assertEquals("bookmark_${subjectNew.id}", created.id)
        assertEquals("ブックマーク", created.name)
        assertEquals("ブックマーク", repository.getDeckById(created.id)?.name)

        repository.saveDeck(
            com.aidomari.app.domain.model.Deck(
                id = "bookmark_${subjectLegacy.id}",
                subjectId = subjectLegacy.id,
                name = "苦手単語（ブックマーク）",
                splitSize = 20,
            ),
        )
        val migrated = repository.getOrCreateBookmarkDeck(subjectLegacy.id)
        assertEquals("ブックマーク", migrated.name)
        assertEquals(20, migrated.splitSize)
        assertEquals("ブックマーク", repository.getDeckById(migrated.id)?.name)
    }

    @Test
    fun pastDayCardsAndEntries_excludeSnoozedCards_andReactToSnoozeAndUnsnooze() = runBlocking {
        val subject = com.aidomari.app.domain.model.Subject(id = "sub-pd-sn", name = "過去日スヌーズ")
        val deck = com.aidomari.app.domain.model.Deck(id = "deck-pd-sn", subjectId = subject.id, name = "基本")
        val startOfToday = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis()
        val yesterdayMillis = startOfToday - 43_200_000L
        val eightDaysAgoMillis = startOfToday - (8L * 86_400_000L) + 43_200_000L
        val future = System.currentTimeMillis() + 86_400_000L

        val cYestActive = com.aidomari.app.domain.model.Card(id = "pd-y-act", deckId = deck.id, term = "A", description = "あ")
        val cYestSnoozed = com.aidomari.app.domain.model.Card(
            id = "pd-y-snz",
            deckId = deck.id,
            term = "B",
            description = "い",
            snoozedUntil = future,
            snoozeLevel = 1,
        )
        val cWeekSnoozed = com.aidomari.app.domain.model.Card(
            id = "pd-w-snz",
            deckId = deck.id,
            term = "C",
            description = "う",
            snoozedUntil = future,
            snoozeLevel = 1,
        )

        repository.saveSubject(subject)
        repository.saveDeck(deck)
        repository.saveCards(listOf(cYestActive, cYestSnoozed, cWeekSnoozed))
        db.aidomariDao().insertStudyLogs(
            listOf(
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y1", cYestActive.id, true, yesterdayMillis),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-y2", cYestSnoozed.id, false, yesterdayMillis + 1000L),
                com.aidomari.app.core.database.entity.CardStudyLogEntity("l-w1", cWeekSnoozed.id, true, eightDaysAgoMillis),
            ),
        )

        val initialGroups = repository.getPastDayCardsBySubject(subject.id).first()
        assertEquals(
            listOf(cYestActive.id),
            initialGroups[com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY]?.cards?.map { it.id },
        )
        assertEquals(null, initialGroups[com.aidomari.app.domain.model.PastDayDeckType.WEEK])
        assertEquals(
            listOf(cYestActive.id),
            repository.getPastDayEntriesSync(subject.id, com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY).map { it.card.id },
        )
        assertEquals(
            emptyList<String>(),
            repository.getCardsForPastDayDeckSync(subject.id, com.aidomari.app.domain.model.PastDayDeckType.WEEK).map { it.id },
        )

        // Unsnooze week card -> WEEK appears
        repository.unsnoozeCard(cWeekSnoozed.id)
        val afterUnsnooze = repository.getPastDayCardsBySubject(subject.id).first()
        assertEquals(
            listOf(cWeekSnoozed.id),
            afterUnsnooze[com.aidomari.app.domain.model.PastDayDeckType.WEEK]?.cards?.map { it.id },
        )

        // Snooze remaining yesterday card -> YESTERDAY disappears
        repository.snoozeCard(cYestActive.id)
        val afterSnooze = repository.getPastDayCardsBySubject(subject.id).first()
        assertEquals(null, afterSnooze[com.aidomari.app.domain.model.PastDayDeckType.YESTERDAY])
    }
}
