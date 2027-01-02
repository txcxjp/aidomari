package com.aidomari.app.core.importer

import com.aidomari.app.core.ai.CardGenerationDraft
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DatabaseBackupSnapshot
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.SugorokuProgress
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import com.aidomari.app.domain.repository.CleanupResult
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier

class WordsDataExporterTest {

    private lateinit var fakeRepository: FakeExportRepository
    private lateinit var fakeArticleRepository: FakeExportArticleRepository
    private lateinit var exporter: WordsDataExporter
    private lateinit var importer: WordsDataImporter

    @Before
    fun setup() {
        fakeRepository = FakeExportRepository()
        fakeArticleRepository = FakeExportArticleRepository()
        exporter = WordsDataExporter(fakeRepository, fakeArticleRepository)
        importer = WordsDataImporter(fakeRepository, fakeArticleRepository)
    }

    @Test
    fun exportAll_v2FullBackup_roundTripsAllTablesAndPreservesIdsAndHistory() = runBlocking {
        val sub = Subject(
            id = "sub-1",
            name = "人文学",
            ttsLanguage = "ja",
            sortOrder = 2,
            createdAt = 1000L,
            isArchived = true,
            colorTheme = "FOREST",
        )
        val deck = Deck(
            id = "deck-1",
            subjectId = "sub-1",
            name = "人文学概論",
            splitSize = 30,
            autoContinue = true,
            shuffleMode = true,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            autoSpeak = true,
            speechRate = 1.25f,
            sortOrder = 1,
            createdAt = 2000L,
        )
        val card1 = Card(
            id = "card-1",
            deckId = "deck-1",
            term = "ヴィーコ",
            description = "トピカの重要性を説いた哲学者",
            userQuestion = "デカルトを批判した思想家は？",
            userSupplement = "第14章で登場",
            isBookmarked = true,
            orderIndex = 0,
            createdAt = 3000L,
            snoozedUntil = 9999999L,
            snoozeLevel = 2,
            bookmarkedDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val card2 = Card(
            id = "card-2",
            deckId = "deck-1",
            term = "クリティカ",
            description = "分析的思考で真理性を判断する技術",
            orderIndex = 1,
            createdAt = 3100L,
        )
        val session = StudySession(
            deckId = "deck-1",
            partIndex = 1,
            currentCardIndex = 4,
            queueCardIds = listOf("card-1", "card-2"),
            retryCardIds = listOf("card-2"),
            isCompleted = true,
            lastStudiedAt = 5000L,
            completedPartIndices = setOf(0),
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            isRetryRound = true,
            carriedOverCardIds = listOf("card-1"),
            roundTotalCount = 6,
            roundCompletedCount = 3,
        )
        val log1 = CardStudyLog(
            id = "log-1",
            cardId = "card-1",
            isCorrect = false,
            studiedAt = 4000L,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val log2 = CardStudyLog(
            id = "log-2",
            cardId = "card-1",
            isCorrect = true,
            studiedAt = 4500L,
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val progress = SugorokuProgress(
            id = "default_progress",
            currentStepIndex = 7,
            currentProgressInStep = 1,
            targetQuestionsPerStep = 2,
            totalQuestionsAnswered = 42,
            totalDistanceMeters = 3500.5f,
            visitedNodeIds = setOf("hakodateyama", "goryokaku"),
            updatedAt = 6000L,
            lastCelebratedStepIndex = 5,
        )
        val article = SourceArticle(
            id = "art-1",
            url = "file://import/hum.html",
            title = "人文学概論",
            domain = "ローカルファイル",
            extractedText = "本文サンプル",
            status = ArticleStatus.GENERATED,
            createdAt = 7000L,
            generatedCardCount = 2,
            completedSectionIndices = setOf(0, 1),
            targetDeckId = "deck-1",
            extractionMode = CardExtractionMode.KNOWLEDGE,
        )

        fakeRepository.subjects.add(sub)
        fakeRepository.decks.add(deck)
        fakeRepository.cards.addAll(listOf(card1, card2))
        fakeRepository.sessionsByKey[deck.id to session.studyDirection] = session
        fakeRepository.studyLogs.addAll(listOf(log1, log2))
        fakeRepository.sugorokuProgress = progress
        fakeArticleRepository.articles.add(article)

        val jsonOutput = exporter.exportAll()
        assertEquals(2, WordsDataImporter.detectSchemaVersion(jsonOutput))
        assertTrue(WordsDataImporter.isFullBackupJson(jsonOutput))

        // Wipe everything and add unrelated stale data to verify full replacement
        fakeRepository.subjects.clear()
        fakeRepository.subjects.add(Subject(id = "stale-sub", name = "消えるべき教科"))
        fakeRepository.decks.clear()
        fakeRepository.cards.clear()
        fakeRepository.sessions.clear()
        fakeRepository.studyLogs.clear()
        fakeRepository.sugorokuProgress = SugorokuProgress()
        fakeArticleRepository.articles.clear()

        val result = importer.importJson(jsonOutput)
        assertTrue(result.isSuccess)
        val summary = result.getOrThrow()
        assertTrue(summary.isFullRestore)
        assertEquals(1, summary.subjectsCount)
        assertEquals(1, summary.decksCount)
        assertEquals(2, summary.cardsCount)
        assertEquals(1, summary.studySessionsCount)
        assertEquals(2, summary.studyLogsCount)
        assertEquals(1, summary.sourceArticlesCount)

        // Verify exact full-object equality across all 7 tables
        assertEquals(listOf(sub), fakeRepository.subjects)
        assertEquals(listOf(deck), fakeRepository.decks)
        assertEquals(listOf(card1, card2), fakeRepository.cards)
        assertEquals(session, fakeRepository.sessionsByKey["deck-1" to StudyDirection.DESCRIPTION_TO_TERM])
        assertEquals(listOf(log1, log2), fakeRepository.studyLogs)
        assertEquals(progress, fakeRepository.sugorokuProgress)
        assertEquals(listOf(article), fakeArticleRepository.articles)
    }

    @Test
    fun exportDtos_coverAllDomainModelAndSnapshotFields() {
        fun instanceFieldNames(clazz: Class<*>): Set<String> =
            clazz.declaredFields
                .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
                .map { it.name }
                .toSet()

        fun assertAllFieldsExported(
            domainClass: Class<*>,
            exportClass: Class<*>,
            representedByNesting: Set<String> = emptySet(),
        ) {
            val domainFields = instanceFieldNames(domainClass)
            val exportFields = instanceFieldNames(exportClass)
            val missing = domainFields - exportFields - representedByNesting
            assertTrue(
                "${domainClass.simpleName} has fields missing from ${exportClass.simpleName}: $missing. " +
                    "Update WordsDataExporter, WordsDataImporter, and the v2 round-trip test.",
                missing.isEmpty(),
            )
        }

        assertAllFieldsExported(
            domainClass = DatabaseBackupSnapshot::class.java,
            exportClass = ExportRoot::class.java,
            representedByNesting = setOf("decks", "cards"),
        )
        assertAllFieldsExported(Subject::class.java, ExportSubject::class.java)
        assertAllFieldsExported(
            domainClass = Deck::class.java,
            exportClass = ExportDeck::class.java,
            representedByNesting = setOf("subjectId"),
        )
        assertAllFieldsExported(
            domainClass = Card::class.java,
            exportClass = ExportCard::class.java,
            representedByNesting = setOf("deckId"),
        )
        assertAllFieldsExported(StudySession::class.java, ExportStudySession::class.java)
        assertAllFieldsExported(CardStudyLog::class.java, ExportCardStudyLog::class.java)
        assertAllFieldsExported(SugorokuProgress::class.java, ExportSugorokuProgress::class.java)
        assertAllFieldsExported(SourceArticle::class.java, ExportSourceArticle::class.java)
    }

    @Test
    fun importJson_v1Format_stillPerformsAdditiveImportWithoutWipingExistingData() = runBlocking {
        fakeRepository.subjects.add(Subject(id = "existing-sub", name = "既存教科"))
        val v1Json = """
            {
              "version": 1,
              "exportedAt": 1700000000000,
              "subjects": [
                {
                  "name": "追加教科",
                  "ttsLanguage": "en-US",
                  "decks": [
                    {
                      "name": "基礎単語",
                      "cards": [
                        { "term": "apple", "description": "りんご" }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        assertEquals(1, WordsDataImporter.detectSchemaVersion(v1Json))
        assertFalse(WordsDataImporter.isFullBackupJson(v1Json))

        val summary = importer.importJson(v1Json).getOrThrow()
        assertFalse(summary.isFullRestore)
        assertEquals(1, summary.subjectsCount)
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)
        // Existing subject is preserved
        assertEquals(2, fakeRepository.subjects.size)
        assertTrue(fakeRepository.subjects.any { it.id == "existing-sub" })
    }

    @Test
    fun importJson_v2EditedToMergeDecks_preservesCardLogsAndFiltersOrphanSessions() = runBlocking {
        // Simulate user merging cards from deleted deck-2 into deck-1 while leaving deck-2's session in JSON
        val mergedJson = """
            {
              "version": 2,
              "exportedAt": 1700000000000,
              "subjects": [
                {
                  "id": "sub-1",
                  "name": "人文学",
                  "decks": [
                    {
                      "id": "deck-1",
                      "name": "人文学概論（統合）",
                      "cards": [
                        { "id": "c1", "term": "A", "description": "意味A", "orderIndex": 0 },
                        { "id": "c2", "term": "B", "description": "意味B", "orderIndex": 0 }
                      ]
                    }
                  ]
                }
              ],
              "studySessions": [
                { "deckId": "deck-1", "partIndex": 0, "queueCardIds": ["c1", "deleted-card"] },
                { "deckId": "deck-2-deleted", "partIndex": 0, "queueCardIds": ["c2"] }
              ],
              "cardStudyLogs": [
                { "id": "l1", "cardId": "c1", "isCorrect": true, "studiedAt": 1000 },
                { "id": "l2", "cardId": "c2", "isCorrect": false, "studiedAt": 2000 },
                { "id": "l-orphan", "cardId": "deleted-card", "isCorrect": true, "studiedAt": 3000 }
              ]
            }
        """.trimIndent()

        val summary = importer.importJson(mergedJson).getOrThrow()
        assertTrue(summary.isFullRestore)
        assertEquals(1, summary.decksCount)
        assertEquals(2, summary.cardsCount)
        assertEquals(1, summary.studySessionsCount)
        assertEquals(2, summary.studyLogsCount)

        // Duplicate orderIndex 0,0 from merged decks is normalized cleanly to 0,1
        assertEquals(listOf(0, 1), fakeRepository.cards.map { it.orderIndex })
        // Study logs for c2 (moved from deck-2) are preserved; orphan log & deleted deck session are dropped
        assertEquals(setOf("l1", "l2"), fakeRepository.studyLogs.map { it.id }.toSet())
        assertEquals(listOf("c1"), fakeRepository.sessions["deck-1"]?.queueCardIds)
        assertFalse(fakeRepository.sessions["deck-1"]?.isRetryRound == true)
        assertTrue(fakeRepository.sessions["deck-1"]?.carriedOverCardIds.orEmpty().isEmpty())
        assertFalse(fakeRepository.sessions.containsKey("deck-2-deleted"))
    }

    @Test
    fun importJson_v2WithoutSourceArticlesOrWithNullArrays_clearsExistingArticlesAndDraft() = runBlocking {
        fakeArticleRepository.articles.add(
            SourceArticle(
                id = "stale-article",
                url = "https://stale.example.com",
                title = "古い記事",
                domain = "stale.example.com",
                extractedText = "残ってはいけない記事",
            ),
        )
        val fakeDraftStore = com.aidomari.app.core.ai.FileCardGenerationDraftStore().apply {
            saveDraft(
                CardGenerationDraft(
                    articleId = "stale-article",
                    articleTitle = "古い記事",
                    cards = emptyList(),
                ),
            )
        }
        val importerWithDraft = WordsDataImporter(
            repository = fakeRepository,
            sourceArticleRepository = fakeArticleRepository,
            draftStore = fakeDraftStore,
        )

        val v2WithoutArticles = """
            {
              "version": 2,
              "subjects": [
                {
                  "id": "sub-new",
                  "name": "新教科",
                  "decks": [
                    {
                      "id": "deck-new",
                      "name": "新デッキ",
                      "cards": [
                        { "id": "card-new", "term": "term", "description": "desc", "userQuestion": null, "userSupplement": null }
                      ]
                    }
                  ]
                }
              ],
              "studySessions": null,
              "cardStudyLogs": null,
              "sugorokuProgress": null
            }
        """.trimIndent()

        val summary = importerWithDraft.importJson(v2WithoutArticles).getOrThrow()
        assertTrue(summary.isFullRestore)
        assertEquals(0, summary.sourceArticlesCount)
        assertTrue(fakeArticleRepository.articles.isEmpty())
        assertEquals(null, fakeDraftStore.loadDraft())
        assertEquals("", fakeRepository.cards.single().userQuestion)
        assertEquals("", fakeRepository.cards.single().userSupplement)

        fakeArticleRepository.articles.add(
            SourceArticle(
                id = "stale-article-2",
                url = "https://stale2.example.com",
                title = "古い記事2",
                domain = "stale2.example.com",
                extractedText = "残ってはいけない記事2",
            ),
        )
        val v2WithNullArticles = """
            {
              "version": 2,
              "subjects": [
                {
                  "id": "sub-null-articles",
                  "name": "Null配列教科",
                  "decks": null
                }
              ],
              "sourceArticles": null
            }
        """.trimIndent()
        val summaryNullArticles = importerWithDraft.importJson(v2WithNullArticles).getOrThrow()
        assertTrue(summaryNullArticles.isFullRestore)
        assertEquals(1, summaryNullArticles.subjectsCount)
        assertTrue(fakeArticleRepository.articles.isEmpty())
    }

    @Test
    fun exportAndImport_v2PreservesPerDirectionFields_andLegacyJsonBackfillsFromParentDeck() = runBlocking {
        // 1. New v2 roundtrip preserves bookmarkedDirection, log studyDirection, dual deck sessions & PastDay tokens
        val subject = Subject(id = "sub-dir", name = "人文学")
        val deck = Deck(
            id = "deck-dir",
            subjectId = subject.id,
            name = "人文学概論",
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val virtualPastDeck = Deck(
            id = "past_yesterday_${subject.id}",
            subjectId = subject.id,
            name = "昨日のカード",
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val card = Card(
            id = "card-dir",
            deckId = deck.id,
            term = "現象学",
            description = "意識に現れる現象を記述する哲学",
            isBookmarked = true,
            bookmarkedDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val sessionTerm = StudySession(
            deckId = deck.id,
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf(card.id),
            completedPartIndices = setOf(0),
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val sessionDesc = StudySession(
            deckId = deck.id,
            partIndex = 1,
            currentCardIndex = 0,
            queueCardIds = listOf(card.id),
            completedPartIndices = emptySet(),
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val pastSession = StudySession(
            deckId = virtualPastDeck.id,
            queueCardIds = listOf(
                StudySession.encodeQueueEntry(card.id, StudyDirection.DESCRIPTION_TO_TERM),
                StudySession.encodeQueueEntry(card.id, StudyDirection.TERM_TO_DESCRIPTION),
            ),
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
        )
        val logDesc = CardStudyLog("l-desc", card.id, false, 1000L, StudyDirection.DESCRIPTION_TO_TERM)
        val logTerm = CardStudyLog("l-term", card.id, true, 2000L, StudyDirection.TERM_TO_DESCRIPTION)

        fakeRepository.saveSubject(subject)
        fakeRepository.saveDeck(deck)
        fakeRepository.saveDeck(virtualPastDeck)
        fakeRepository.saveCards(listOf(card))
        fakeRepository.saveSession(sessionTerm)
        fakeRepository.saveSession(sessionDesc)
        fakeRepository.saveSession(pastSession)
        fakeRepository.studyLogs.addAll(listOf(logDesc, logTerm))

        val exported = exporter.exportAll()

        fakeRepository.restoreSnapshot(DatabaseBackupSnapshot(emptyList(), emptyList(), emptyList()))
        val summary = importer.importJson(exported).getOrThrow()
        assertEquals(3, summary.studySessionsCount)
        assertEquals(StudyDirection.TERM_TO_DESCRIPTION, fakeRepository.cards.single().bookmarkedDirection)
        assertEquals(
            setOf(StudyDirection.DESCRIPTION_TO_TERM, StudyDirection.TERM_TO_DESCRIPTION),
            fakeRepository.studyLogs.map { it.studyDirection }.toSet(),
        )
        assertEquals(setOf(0), fakeRepository.getSession(deck.id, StudyDirection.TERM_TO_DESCRIPTION)?.completedPartIndices)
        assertEquals(1, fakeRepository.getSession(deck.id, StudyDirection.DESCRIPTION_TO_TERM)?.partIndex)
        assertEquals(
            listOf(
                StudySession.encodeQueueEntry(card.id, StudyDirection.DESCRIPTION_TO_TERM),
                StudySession.encodeQueueEntry(card.id, StudyDirection.TERM_TO_DESCRIPTION),
            ),
            fakeRepository.getSession(virtualPastDeck.id, StudyDirection.TERM_TO_DESCRIPTION)?.queueCardIds,
        )

        // 2. Legacy v2 JSON (modeled on user device backup without studyDirection / bookmarkedDirection on cards/logs/sessions)
        val legacyBackupJson = """
            {
              "version": 2,
              "exportedAt": 1798174804745,
              "subjects": [
                {
                  "id": "ab478f18-acbc-4d1d-8981-a62b439af452",
                  "name": "人文学概論",
                  "decks": [
                    {
                      "id": "d-legacy-desc",
                      "name": "人文学概論 本文文字起こし",
                      "splitSize": 7,
                      "studyDirection": "DESCRIPTION_TO_TERM",
                      "reverseMode": true,
                      "cards": [
                        { "id": "c-bm", "term": "キーワード", "description": "意味", "isBookmarked": true },
                        { "id": "c-unbm", "term": "単語2", "description": "意味2", "isBookmarked": false }
                      ]
                    },
                    {
                      "id": "past_yesterday_ab478f18-acbc-4d1d-8981-a62b439af452",
                      "name": "昨日のカード",
                      "studyDirection": "DESCRIPTION_TO_TERM",
                      "reverseMode": true,
                      "cards": []
                    },
                    {
                      "id": "bookmark_ab478f18-acbc-4d1d-8981-a62b439af452",
                      "name": "苦手単語（ブックマーク）",
                      "studyDirection": "TERM_TO_DESCRIPTION",
                      "reverseMode": false,
                      "cards": []
                    }
                  ]
                }
              ],
              "studySessions": [
                {
                  "deckId": "past_yesterday_ab478f18-acbc-4d1d-8981-a62b439af452",
                  "queueCardIds": ["c-bm"],
                  "isRetryRound": false,
                  "carriedOverCardIds": []
                },
                {
                  "deckId": "bookmark_ab478f18-acbc-4d1d-8981-a62b439af452",
                  "completedPartIndices": [0]
                },
                {
                  "deckId": "d-legacy-desc",
                  "partIndex": 0,
                  "completedPartIndices": [0]
                }
              ],
              "cardStudyLogs": [
                { "id": "legacy-log-1", "cardId": "c-bm", "isCorrect": false, "studiedAt": 1797697681399 }
              ]
            }
        """.trimIndent()

        val legacySummary = importer.importJson(legacyBackupJson).getOrThrow()
        assertEquals(1, legacySummary.decksCount)
        assertEquals(2, legacySummary.cardsCount)
        assertEquals(3, legacySummary.studySessionsCount)
        assertEquals(1, legacySummary.studyLogsCount)

        val restoredBm = fakeRepository.cards.first { it.id == "c-bm" }
        val restoredUnbm = fakeRepository.cards.first { it.id == "c-unbm" }
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, restoredBm.bookmarkedDirection)
        assertEquals(null, restoredUnbm.bookmarkedDirection)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, fakeRepository.studyLogs.single().studyDirection)
        assertEquals(
            setOf(0),
            fakeRepository.getSession("d-legacy-desc", StudyDirection.DESCRIPTION_TO_TERM)?.completedPartIndices,
        )
        assertEquals(
            listOf("c-bm"),
            fakeRepository.getSession(
                "past_yesterday_ab478f18-acbc-4d1d-8981-a62b439af452",
                StudyDirection.TERM_TO_DESCRIPTION,
            )?.queueCardIds,
        )
    }

    private class FakeExportRepository : WordsRepository {
        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val sessions = mutableMapOf<String, StudySession>()
        val sessionsByKey = mutableMapOf<Pair<String, StudyDirection>, StudySession>()
        val studyLogs = mutableListOf<CardStudyLog>()
        var sugorokuProgress: SugorokuProgress = SugorokuProgress()

        override fun getAllSubjects(): Flow<List<Subject>> = flowOf(subjects)
        override suspend fun getSubjectById(id: String): Subject? = subjects.find { it.id == id }
        override suspend fun saveSubject(subject: Subject) {
            subjects.removeIf { it.id == subject.id }
            subjects.add(subject)
        }
        override suspend fun deleteSubject(id: String) {
            subjects.removeIf { it.id == id }
        }

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> =
            flowOf(decks.filter { it.subjectId == subjectId })
        override suspend fun getDeckById(deckId: String): Deck? = decks.find { it.id == deckId }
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
            bookmarkedDirection: StudyDirection?,
        ) {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx != -1) {
                cards[idx] = cards[idx].copy(
                    isBookmarked = isBookmarked,
                    bookmarkedDirection = if (isBookmarked) bookmarkedDirection else null,
                )
            }
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
            flowOf(cards.filter { it.isBookmarked })
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards

        override suspend fun getSession(
            deckId: String,
            studyDirection: StudyDirection,
        ): StudySession? = sessionsByKey[deckId to studyDirection]
            ?: sessions[deckId]?.takeIf { it.studyDirection == studyDirection }

        override fun getSessionFlow(
            deckId: String,
            studyDirection: StudyDirection,
        ): Flow<StudySession?> = flowOf(
            sessionsByKey[deckId to studyDirection]
                ?: sessions[deckId]?.takeIf { it.studyDirection == studyDirection },
        )

        override suspend fun saveSession(session: StudySession) {
            sessionsByKey[session.deckId to session.studyDirection] = session
            if (session.studyDirection == StudyDirection.TERM_TO_DESCRIPTION) {
                sessions[session.deckId] = session
            }
        }

        override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {
            if (studyDirection == null) {
                sessionsByKey.keys.removeIf { it.first == deckId }
                sessions.remove(deckId)
            } else {
                sessionsByKey.remove(deckId to studyDirection)
                if (studyDirection == StudyDirection.TERM_TO_DESCRIPTION) {
                    sessions.remove(deckId)
                }
            }
        }

        override suspend fun getAllStudyLogsSync(): List<CardStudyLog> = studyLogs.toList()
        override suspend fun getSugorokuProgressSync(): SugorokuProgress = sugorokuProgress
        override suspend fun saveSugorokuProgress(progress: SugorokuProgress) {
            sugorokuProgress = progress
        }

        override suspend fun restoreSnapshot(snapshot: DatabaseBackupSnapshot) {
            subjects.clear()
            subjects.addAll(snapshot.subjects)
            decks.clear()
            decks.addAll(snapshot.decks)
            cards.clear()
            cards.addAll(snapshot.cards)
            sessions.clear()
            sessionsByKey.clear()
            snapshot.studySessions.forEach {
                sessionsByKey[it.deckId to it.studyDirection] = it
                if (it.studyDirection == StudyDirection.TERM_TO_DESCRIPTION) {
                    sessions[it.deckId] = it
                }
            }
            studyLogs.clear()
            studyLogs.addAll(snapshot.cardStudyLogs)
            snapshot.sugorokuProgress?.let { sugorokuProgress = it }
        }
    }

    private class FakeExportArticleRepository : SourceArticleRepository {
        val articles = mutableListOf<SourceArticle>()

        override fun getPendingArticles(): Flow<List<SourceArticle>> =
            flowOf(articles.filter { it.status == ArticleStatus.PENDING })
        override fun getAllArticles(): Flow<List<SourceArticle>> = flowOf(articles.toList())
        override suspend fun getPendingArticlesSync(): List<SourceArticle> =
            articles.filter { it.status == ArticleStatus.PENDING }
        override suspend fun getArticleById(id: String): SourceArticle? = articles.find { it.id == id }
        override suspend fun ingestArticle(url: String, title: String, content: String): Result<SourceArticle> =
            Result.success(SourceArticle(id = "new", url = url, title = title, domain = "example.com", extractedText = content))
        override suspend fun updateArticleStatus(id: String, status: ArticleStatus, cardCount: Int) {}
        override suspend fun updateCompletedSectionIndices(
            id: String,
            completedSectionIndices: Set<Int>,
            status: ArticleStatus,
            cardCount: Int,
            targetDeckId: String?,
            extractionMode: CardExtractionMode?,
        ) {}
        override suspend fun deleteArticle(id: String) {
            articles.removeIf { it.id == id }
        }
        override suspend fun cleanupOldArticles(textRetentionDays: Int, pendingRetentionDays: Int): CleanupResult =
            CleanupResult()
        override suspend fun getAllArticlesSync(): List<SourceArticle> = articles.toList()
        override suspend fun replaceAllArticles(articles: List<SourceArticle>) {
            this.articles.clear()
            this.articles.addAll(articles)
        }
    }
}
