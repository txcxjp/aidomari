package com.aidomari.app.desktop

import app.cash.turbine.test
import com.aidomari.app.core.ai.GeminiConfig
import com.aidomari.app.core.server.LocalIngestServer
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.ui.theme.AppColorTheme
import com.aidomari.app.ui.theme.ThemeConfig
import com.aidomari.app.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.prefs.Preferences

class DesktopPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dbFile: File
    private lateinit var db: DesktopDatabase
    private lateinit var wordsRepo: DesktopWordsRepository
    private lateinit var articleRepo: DesktopSourceArticleRepository

    @Before
    fun setup() {
        dbFile = File(tempFolder.root, "test_aidomari.db")
        db = DesktopDatabase(databaseFile = dbFile, seedSampleDataIfEmpty = false)
        wordsRepo = DesktopWordsRepository(db)
        articleRepo = DesktopSourceArticleRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun desktopDatabase_seedsStarterSampleDataOnlyWhenEmpty() = runTest {
        val seededFile = File(tempFolder.root, "seeded.db")
        DesktopDatabase(databaseFile = seededFile, seedSampleDataIfEmpty = true).use { seededDb ->
            val repo = DesktopWordsRepository(seededDb)
            val subjects = repo.getAllSubjects().first()
            assertEquals(1, subjects.size)
            val decks = repo.getDecksBySubject(subjects.first().id).first()
            assertEquals(1, decks.size)
            val cards = repo.getCardsByDeckSync(decks.first().id)
            assertEquals(5, cards.size)
        }

        // Reopening existing DB does not duplicate sample rows
        DesktopDatabase(databaseFile = seededFile, seedSampleDataIfEmpty = true).use { reopened ->
            val repo = DesktopWordsRepository(reopened)
            assertEquals(1, repo.getAllSubjects().first().size)
            repo.deleteSubject(repo.getAllSubjects().first().single().id)
            assertTrue(repo.getAllSubjects().first().isEmpty())
        }

        // Reopening after user intentionally deletes all subjects does NOT resurrect sample rows
        DesktopDatabase(databaseFile = seededFile, seedSampleDataIfEmpty = true).use { reopenedAfterDelete ->
            val repo = DesktopWordsRepository(reopenedAfterDelete)
            assertTrue(repo.getAllSubjects().first().isEmpty())
        }
    }

    @Test
    fun wordsRepository_crudAndCascadeDeleteAndStudyLogs() = runTest {
        val subject = Subject(id = "sub-1", name = "英語", ttsLanguage = "en-US", colorTheme = "INDIGO")
        wordsRepo.saveSubject(subject)

        val deck = Deck(
            id = "deck-1",
            subjectId = "sub-1",
            name = "基本単語",
            splitSize = 20,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        wordsRepo.saveDeck(deck)

        val cards = listOf(
            Card(id = "c-1", deckId = "deck-1", term = "apple", description = "りんご", isBookmarked = true, orderIndex = 0),
            Card(id = "c-2", deckId = "deck-1", term = "banana", description = "バナナ", isBookmarked = false, orderIndex = 1),
        )
        wordsRepo.saveCards(cards)

        // Updating subject must NOT cascade-delete child decks or cards (ON CONFLICT DO UPDATE check)
        wordsRepo.saveSubject(subject.copy(name = "英語・改"))
        assertEquals("英語・改", wordsRepo.getSubjectById("sub-1")?.name)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, wordsRepo.getDeckById("deck-1")?.studyDirection)
        assertEquals(2, wordsRepo.getCardsByDeckSync("deck-1").size)

        // Search & bookmark & snooze
        val searchResults = wordsRepo.searchCardsInSubject("sub-1", "りんご")
        assertEquals(1, searchResults.size)
        assertEquals("c-1", searchResults.first().id)

        val snoozed = wordsRepo.snoozeCard("c-2")
        assertNotNull(snoozed?.snoozedUntil)
        assertEquals(1, snoozed?.snoozeLevel)
        val unsnoozed = wordsRepo.unsnoozeCard("c-2")
        assertNull(unsnoozed?.snoozedUntil)
        assertEquals(0, unsnoozed?.snoozeLevel)

        // Session & logs
        val session = StudySession(
            deckId = "deck-1",
            partIndex = 0,
            currentCardIndex = 1,
            queueCardIds = listOf("c-2"),
            completedPartIndices = setOf(0),
            isRetryRound = true,
            carriedOverCardIds = listOf("c-1"),
            roundTotalCount = 8,
            roundCompletedCount = 4,
        )
        wordsRepo.saveSession(session)
        val loadedSession = wordsRepo.getSession("deck-1")
        assertEquals(setOf(0), loadedSession?.completedPartIndices)
        assertTrue(loadedSession?.isRetryRound == true)
        assertEquals(listOf("c-1"), loadedSession?.carriedOverCardIds)
        assertEquals(8, loadedSession?.roundTotalCount)
        assertEquals(4, loadedSession?.roundCompletedCount)

        wordsRepo.recordStudyLog("c-1", isCorrect = true, studyDirection = StudyDirection.DESCRIPTION_TO_TERM)
        assertEquals(1, wordsRepo.getLatestLogsForDeckSync("deck-1").size)
        assertEquals(1, wordsRepo.getLearnedCardsByDeckSync("deck-1").size)
        val pastGroups = wordsRepo.getPastDayCardsBySubject("sub-1").first()
        assertFalse(pastGroups[PastDayDeckType.YESTERDAY]?.cards?.isNotEmpty() == true)

        // Card studied yesterday remains in today's YESTERDAY group even after being reviewed today
        val yesterdayMillis = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis() - 3_600_000L
        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at) VALUES (?, ?, ?, ?)",
            ).use { ps ->
                ps.setString(1, "log-y-c2")
                ps.setString(2, "c-2")
                ps.setInt(3, 1)
                ps.setLong(4, yesterdayMillis)
                ps.executeUpdate()
            }
        }
        wordsRepo.recordStudyLog("c-2", isCorrect = true)
        val updatedPastGroups = wordsRepo.getPastDayCardsBySubject("sub-1").first()
        assertEquals(listOf("c-2"), updatedPastGroups[PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
        assertEquals(listOf("c-2"), wordsRepo.getCardsForPastDayDeckSync("sub-1", PastDayDeckType.YESTERDAY).map { it.id })

        // PastDay virtual deck settings persist via saveDeck and emit via getPastDayDecksFlow without leaking into getDecksBySubject
        val pastDeck = wordsRepo.getOrCreatePastDayDeck("sub-1", PastDayDeckType.YESTERDAY)
        assertTrue(pastDeck.autoContinue)
        wordsRepo.saveDeck(pastDeck.copy(splitSize = 25, autoContinue = false))
        val pastDecks = wordsRepo.getPastDayDecksFlow("sub-1").first()
        assertEquals(1, pastDecks.size)
        assertEquals(25, pastDecks.single().splitSize)
        assertFalse(pastDecks.single().autoContinue)
        assertEquals(listOf("deck-1"), wordsRepo.getDecksBySubject("sub-1").first().map { it.id })

        // Legacy week deck title migrates to 7日前のカード while keeping custom settings, and accuracy sorting matches Android
        wordsRepo.saveDeck(Deck(id = "past_week_sub-1", subjectId = "sub-1", name = "先週のカード", splitSize = 15, autoContinue = false))
        val renamedWeek = wordsRepo.getOrCreatePastDayDeck("sub-1", PastDayDeckType.WEEK)
        assertEquals("7日前のカード", renamedWeek.name)
        assertEquals(15, renamedWeek.splitSize)
        assertFalse(renamedWeek.autoContinue)

        val dayMs = 86_400_000L
        val startOfToday = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis()
        val day8 = startOfToday - (8L * dayMs) + (12L * 3_600_000L)
        val day10 = startOfToday - (10L * dayMs) + (12L * 3_600_000L)
        val c3 = Card(id = "c-3", deckId = "deck-1", term = "cherry", description = "さくらんぼ")
        val c4 = Card(id = "c-4", deckId = "deck-1", term = "date", description = "デーツ")
        wordsRepo.saveCards(listOf(c3, c4))
        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at) VALUES (?, ?, ?, ?)",
            ).use { ps ->
                fun addLog(id: String, cid: String, ok: Int, at: Long) {
                    ps.setString(1, id)
                    ps.setString(2, cid)
                    ps.setInt(3, ok)
                    ps.setLong(4, at)
                    ps.executeUpdate()
                }
                addLog("log-w-c3", "c-3", 1, day8) // 1/1 = 100%
                addLog("log-w-c4-1", "c-4", 0, day10 - 10_000L)
                addLog("log-w-c4-2", "c-4", 1, day10) // 1/2 = 50%
            }
        }
        assertEquals(listOf("c-4", "c-3"), wordsRepo.getCardsForPastDayDeckSync("sub-1", PastDayDeckType.WEEK).map { it.id })

        // Deleting subject cascades to decks, cards, sessions, and logs
        wordsRepo.deleteSubject("sub-1")
        assertNull(wordsRepo.getDeckById("deck-1"))
        assertEquals(0, wordsRepo.getCardsByDeckSync("deck-1").size)
        assertNull(wordsRepo.getSession("deck-1"))
        assertEquals(0, wordsRepo.getAllStudyLogsSync().size)
    }

    @Test
    fun sourceArticleRepository_ingestCleanupAndLocalIngestServerIntegration() = runTest {
        // PrivacyFilter rejection
        val excluded = articleRepo.ingestArticle(
            url = "https://www.google.com/search?q=test",
            title = "Search",
            content = "body",
        )
        assertTrue(excluded.isFailure)

        // Normal ingest + LocalIngestServer end-to-end
        val actualPort = ServerSocket(0).use { it.localPort }
        val server = LocalIngestServer(articleRepo, port = actualPort)
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        server.start(serverScope)
        try {
            withContext(Dispatchers.IO) {
                var attempts = 0
                while (!server.isRunning && attempts < 100) {
                    Thread.sleep(20)
                    attempts++
                }
                assertTrue("Server failed to bind port $actualPort", server.isRunning)
            }

            articleRepo.getPendingArticles().test {
                assertEquals(0, awaitItem().size)

                val responseCode = withContext(Dispatchers.IO) {
                    val conn = (URL("http://127.0.0.1:$actualPort/api/ingest").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    }
                    val payload = """{"url":"https://example.com/kotlin","title":"Kotlin Notes","content":"Multiplatform shared UI article content."}"""
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                }
                assertEquals(200, responseCode)

                val pending = awaitItem()
                assertEquals(1, pending.size)
                assertEquals("Kotlin Notes", pending.first().title)

                val id = pending.first().id
                articleRepo.updateCompletedSectionIndices(
                    id = id,
                    completedSectionIndices = setOf(0, 2),
                    status = ArticleStatus.PENDING,
                    cardCount = 2,
                    targetDeckId = "deck-kotlin-1",
                    extractionMode = com.aidomari.app.domain.model.ai.CardExtractionMode.KNOWLEDGE,
                )
                val partiallyUpdated = awaitItem()
                assertEquals(1, partiallyUpdated.size)
                assertEquals(setOf(0, 2), partiallyUpdated.first().completedSectionIndices)
                assertEquals("deck-kotlin-1", partiallyUpdated.first().targetDeckId)
                assertEquals(
                    com.aidomari.app.domain.model.ai.CardExtractionMode.KNOWLEDGE,
                    partiallyUpdated.first().extractionMode,
                )

                articleRepo.updateArticleStatus(id, ArticleStatus.GENERATED, cardCount = 4)
                val updatedPending = awaitItem()
                assertEquals(0, updatedPending.size)

                // Re-ingesting generated article resets status and generatedCardCount
                val reingested = articleRepo.ingestArticle(
                    url = "https://example.com/kotlin",
                    title = "Kotlin Notes (Updated)",
                    content = "Updated shared UI article content.",
                ).getOrThrow()
                assertEquals(ArticleStatus.PENDING, reingested.status)
                assertEquals(0, reingested.generatedCardCount)
                assertEquals(emptySet<Int>(), reingested.completedSectionIndices)
                val reappearedPending = awaitItem()
                assertEquals(1, reappearedPending.size)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            server.stop()
            serverScope.cancel()
        }
    }

    @Test
    fun configStoresAndAppDirs_workDeterministically() {
        val nodeName = "com/aidomari/test/${UUID.randomUUID()}"
        val prefs = Preferences.userRoot().node(nodeName)
        try {
            val themeStore = DesktopThemeConfigStore(prefs)
            themeStore.setThemeConfig(ThemeConfig(mode = ThemeMode.DARK, colorTheme = AppColorTheme.FOREST))
            val reloadedTheme = DesktopThemeConfigStore(prefs)
            assertEquals(ThemeMode.DARK, reloadedTheme.themeConfig.value.mode)
            assertEquals(AppColorTheme.FOREST, reloadedTheme.themeConfig.value.colorTheme)

            val geminiStore = DesktopGeminiConfigStore(prefs)
            geminiStore.updateConfig(GeminiConfig(apiKey = " test-key ", modelName = "gemini-2.5-flash", temperature = 0.2f))
            val reloadedGemini = DesktopGeminiConfigStore(prefs)
            assertEquals("test-key", reloadedGemini.config.value.apiKey)
            assertEquals("gemini-2.5-flash", reloadedGemini.config.value.modelName)
        } finally {
            prefs.removeNode()
        }

        val winDir = DesktopAppDirs.resolveAppDataDir(
            osName = "Windows 11",
            userHome = tempFolder.root.absolutePath,
            appDataEnv = File(tempFolder.root, "Roaming").absolutePath,
            xdgDataHomeEnv = null,
        )
        assertTrue(winDir.absolutePath.endsWith("${File.separator}Roaming${File.separator}Aidomari"))

        assertEquals("ja-JP", DesktopTtsSpeaker.resolveLanguage("auto", "相泊テスト"))
        assertEquals("en-US", DesktopTtsSpeaker.resolveLanguage("auto", "Hello world"))
    }

    @Test
    fun fullBackupV2_roundTripOnDesktopSqlite_preservesHistorySugorokuAndArticles() = runTest {
        val sourceDbFile = File(tempFolder.root, "source.db")
        val targetDbFile = File(tempFolder.root, "target.db")

        val jsonBackup = DesktopDatabase(sourceDbFile, seedSampleDataIfEmpty = false).use { srcDb ->
            val wordsRepo = DesktopWordsRepository(srcDb)
            val articleRepo = DesktopSourceArticleRepository(srcDb)
            val exporter = com.aidomari.app.core.importer.WordsDataExporter(wordsRepo, articleRepo)

            val sub = Subject(id = "sub-desk", name = "哲学", ttsLanguage = "ja")
            val deck = Deck(id = "deck-desk", subjectId = sub.id, name = "哲学入門")
            val card = Card(
                id = "card-desk-1",
                deckId = deck.id,
                term = "エポケー",
                description = "判断停止",
                snoozedUntil = 987654321L,
                snoozeLevel = 2,
            )
            wordsRepo.saveSubject(sub)
            wordsRepo.saveDeck(deck)
            wordsRepo.saveCards(listOf(card))
            wordsRepo.recordStudyLog(card.id, isCorrect = false)
            wordsRepo.saveSession(
                StudySession(
                    deckId = deck.id,
                    partIndex = 0,
                    queueCardIds = listOf(card.id),
                    completedPartIndices = setOf(0),
                    isRetryRound = true,
                    carriedOverCardIds = listOf(card.id),
                    roundTotalCount = 6,
                    roundCompletedCount = 2,
                ),
            )
            wordsRepo.saveSugorokuProgress(
                com.aidomari.app.domain.model.SugorokuProgress(
                    currentStepIndex = 5,
                    totalQuestionsAnswered = 20,
                    totalDistanceMeters = 1234.5f,
                    visitedNodeIds = setOf("hakodateyama", "goryokaku"),
                    lastCelebratedStepIndex = 4,
                ),
            )
            wordsRepo.markSugorokuAnchorCelebrated(5)
            val art = articleRepo.ingestArticle("https://example.com/phil", "哲学記事", "本文").getOrThrow()
            articleRepo.updateCompletedSectionIndices(
                id = art.id,
                completedSectionIndices = setOf(0),
                status = ArticleStatus.PENDING,
                cardCount = 1,
                targetDeckId = deck.id,
            )
            exporter.exportAll()
        }

        DesktopDatabase(targetDbFile, seedSampleDataIfEmpty = false).use { dstDb ->
            val wordsRepo = DesktopWordsRepository(dstDb)
            val articleRepo = DesktopSourceArticleRepository(dstDb)
            val importer = com.aidomari.app.core.importer.WordsDataImporter(wordsRepo, articleRepo)

            val summary = importer.importJson(jsonBackup).getOrThrow()
            assertTrue(summary.isFullRestore)
            assertEquals(1, summary.decksCount)
            assertEquals(1, summary.cardsCount)
            assertEquals(1, summary.studyLogsCount)
            assertEquals(1, summary.studySessionsCount)
            assertEquals(1, summary.sourceArticlesCount)

            val restoredCard = wordsRepo.getCardById("card-desk-1")
            assertEquals(987654321L, restoredCard?.snoozedUntil)
            assertEquals(2, restoredCard?.snoozeLevel)
            val restoredSession = wordsRepo.getSession("deck-desk")
            assertTrue(restoredSession?.isRetryRound == true)
            assertEquals(listOf("card-desk-1"), restoredSession?.carriedOverCardIds)
            assertEquals(6, restoredSession?.roundTotalCount)
            assertEquals(2, restoredSession?.roundCompletedCount)
            assertEquals(1, wordsRepo.getAllStudyLogsSync().size)
            assertEquals(5, wordsRepo.getSugorokuProgressSync().currentStepIndex)
            assertEquals(5, wordsRepo.getSugorokuProgressSync().lastCelebratedStepIndex)
            assertEquals(1234.5f, wordsRepo.getSugorokuProgressSync().totalDistanceMeters, 0.01f)
            assertEquals("deck-desk", articleRepo.getAllArticlesSync().single().targetDeckId)
        }
    }

    @Test
    fun sugorokuProgress_persistsLastCelebratedAndMigratesLegacyColumn() = runTest {
        val dbFile = File(tempFolder.root, "sugoroku-migrate.db")
        dbFile.delete()

        // Create legacy table without last_celebrated_step_index first
        java.sql.DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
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
            }
        }

        DesktopDatabase(dbFile, seedSampleDataIfEmpty = false).use { db ->
            val wordsRepo = DesktopWordsRepository(db)
            wordsRepo.saveSugorokuProgress(
                com.aidomari.app.domain.model.SugorokuProgress(
                    currentStepIndex = 3,
                    visitedNodeIds = emptySet(),
                    lastCelebratedStepIndex = 2,
                ),
            )
            wordsRepo.markSugorokuAnchorCelebrated(3)
            val saved = wordsRepo.getSugorokuProgressSync()
            assertEquals(3, saved.lastCelebratedStepIndex)
            assertEquals(setOf("hakodateyama"), saved.visitedNodeIds)
        }
    }

    @Test
    fun desktopSql_escapesLikeWildcardsAndTieBreaksLatestLogs() = runTest {
        val subject = Subject(id = "sub-sql", name = "SQLテスト")
        wordsRepo.saveSubject(subject)

        val normalPastHyphenDeck = Deck(id = "past-1", subjectId = subject.id, name = "past-1通常デッキ")
        val normalRandomHyphenDeck = Deck(id = "random-1", subjectId = subject.id, name = "random-1通常デッキ")
        val virtualPastDeck = Deck(id = "past_TODAY_sub-sql", subjectId = subject.id, name = "仮想過去デッキ")
        val virtualBookmarkDeck = Deck(id = "bookmark_sub-sql", subjectId = subject.id, name = "仮想ブクマ")
        wordsRepo.saveDeck(normalPastHyphenDeck)
        wordsRepo.saveDeck(normalRandomHyphenDeck)
        wordsRepo.saveDeck(virtualPastDeck)
        wordsRepo.saveDeck(virtualBookmarkDeck)

        val visibleDeckIds = wordsRepo.getDecksBySubject(subject.id).first().map { it.id }.toSet()
        assertEquals(setOf("past-1", "random-1"), visibleDeckIds)

        wordsRepo.saveCards(
            listOf(
                Card(id = "c-pct", deckId = "past-1", term = "50%割引", description = "discount"),
                Card(id = "c-500", deckId = "past-1", term = "500円", description = "yen"),
                Card(id = "c-under", deckId = "past-1", term = "node_1", description = "underscore"),
                Card(id = "c-plain", deckId = "past-1", term = "nodeX1", description = "no underscore"),
                Card(id = "c-slash", deckId = "past-1", term = """a\b""", description = "backslash"),
            ),
        )

        assertEquals(listOf("c-pct"), wordsRepo.searchCardsInSubject(subject.id, "%").map { it.id })
        assertEquals(listOf("c-under"), wordsRepo.searchCardsInSubject(subject.id, "_").map { it.id })
        assertEquals(listOf("c-slash"), wordsRepo.searchCardsInSubject(subject.id, """\""").map { it.id })

        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at) VALUES (?, ?, ?, ?)",
            ).use { ps ->
                ps.setString(1, "log-tie-a")
                ps.setString(2, "c-pct")
                ps.setInt(3, 0)
                ps.setLong(4, 5000L)
                ps.executeUpdate()

                ps.setString(1, "log-tie-b")
                ps.setString(2, "c-pct")
                ps.setInt(3, 1)
                ps.setLong(4, 5000L)
                ps.executeUpdate()
            }
        }
        val latestLogs = wordsRepo.getLatestLogsForDeckSync("past-1")
        assertEquals(1, latestLogs.size)
        assertEquals("log-tie-b", latestLogs.single().id)
    }

    @Test
    fun restoreSnapshot_replacesSourceArticlesAtomicallyInsideTransaction() = runTest {
        articleRepo.ingestArticle("https://old.example.com", "古い記事", "古い本文").getOrThrow()
        assertEquals(1, articleRepo.getAllArticlesSync().size)

        wordsRepo.restoreSnapshot(
            com.aidomari.app.domain.model.DatabaseBackupSnapshot(
                subjects = emptyList(),
                decks = emptyList(),
                cards = emptyList(),
                sourceArticles = emptyList(),
            ),
        )
        assertTrue(articleRepo.getAllArticlesSync().isEmpty())
    }

    @Test
    fun ingestCommandLineFiles_sameFilenameDifferentDirs_preservesBothArticles() = runTest {
        val dirA = tempFolder.newFolder("cli-a")
        val dirB = tempFolder.newFolder("cli-b")
        val fileA = File(dirA, "memo.md").apply { writeText("# ノートA\n内容A") }
        val fileB = File(dirB, "memo.md").apply { writeText("# ノートB\n内容B") }

        val imported = ingestCommandLineFiles(
            args = arrayOf(fileA.absolutePath, fileB.absolutePath),
            repository = articleRepo,
        )
        assertTrue(imported)
        val saved = articleRepo.getAllArticlesSync()
        assertEquals(2, saved.size)
        assertEquals(setOf("ノートA", "ノートB"), saved.map { it.title }.toSet())
    }

    @Test
    fun desktopDatabase_perDirectionLogsProgressSessionsAndPastDayEntries_matchAndroidParity() = runTest {
        val subject = Subject(id = "sub-d-dir", name = "人文学")
        val deck = Deck(
            id = "deck-d-dir",
            subjectId = subject.id,
            name = "人文学概論",
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val c1 = Card(id = "c-d1", deckId = deck.id, term = "T1", description = "D1")
        wordsRepo.saveSubject(subject)
        wordsRepo.saveDeck(deck)
        wordsRepo.saveCards(listOf(c1))

        wordsRepo.setBookmark(c1.id, isBookmarked = true)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, wordsRepo.getCardById(c1.id)?.bookmarkedDirection)

        val yesterdayMillis = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis() - 43_200_000L
        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at, study_direction) VALUES (?, ?, ?, ?, ?)",
            ).use { ps ->
                ps.setString(1, "log-d-desc")
                ps.setString(2, c1.id)
                ps.setInt(3, 0)
                ps.setLong(4, yesterdayMillis)
                ps.setString(5, StudyDirection.DESCRIPTION_TO_TERM.name)
                ps.executeUpdate()

                ps.setString(1, "log-d-term")
                ps.setString(2, c1.id)
                ps.setInt(3, 1)
                ps.setLong(4, yesterdayMillis + 5000L)
                ps.setString(5, StudyDirection.TERM_TO_DESCRIPTION.name)
                ps.executeUpdate()
            }
        }

        // Latest deck log follows deck's current DESCRIPTION_TO_TERM direction
        assertEquals(listOf("log-d-desc"), wordsRepo.getLatestLogsForDeckSync(deck.id).map { it.id })
        assertEquals("log-d-term", wordsRepo.getLatestLogForCard(c1.id, StudyDirection.TERM_TO_DESCRIPTION)?.id)

        val entries = wordsRepo.getPastDayEntriesSync(subject.id, PastDayDeckType.YESTERDAY)
        assertEquals(
            listOf(
                c1.id to StudyDirection.DESCRIPTION_TO_TERM,
                c1.id to StudyDirection.TERM_TO_DESCRIPTION,
            ),
            entries.map { it.card.id to it.studyDirection },
        )

        // Independent sessions per direction
        wordsRepo.saveSession(StudySession(deckId = deck.id, completedPartIndices = setOf(0), studyDirection = StudyDirection.DESCRIPTION_TO_TERM))
        wordsRepo.saveSession(StudySession(deckId = deck.id, completedPartIndices = setOf(1), studyDirection = StudyDirection.TERM_TO_DESCRIPTION))
        assertEquals(setOf(0), wordsRepo.getSession(deck.id, StudyDirection.DESCRIPTION_TO_TERM)?.completedPartIndices)
        assertEquals(setOf(1), wordsRepo.getSession(deck.id, StudyDirection.TERM_TO_DESCRIPTION)?.completedPartIndices)
    }

    @Test
    fun desktopDatabase_upgradesLegacySchemaWithoutDirectionColumnsAndBackfills() = runTest {
        val legacyFile = File(tempFolder.newFolder("legacy-db"), "legacy_desktop.db")
        java.sql.DriverManager.getConnection("jdbc:sqlite:${legacyFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("CREATE TABLE subjects (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, tts_language TEXT NOT NULL DEFAULT 'auto', sort_order INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, is_archived INTEGER NOT NULL DEFAULT 0, color_theme TEXT)")
                stmt.execute("CREATE TABLE decks (id TEXT NOT NULL PRIMARY KEY, subject_id TEXT NOT NULL, name TEXT NOT NULL, split_size INTEGER NOT NULL DEFAULT 50, auto_continue INTEGER NOT NULL DEFAULT 0, shuffle_mode INTEGER NOT NULL DEFAULT 0, reverse_mode INTEGER NOT NULL DEFAULT 0, auto_speak INTEGER NOT NULL DEFAULT 0, speech_rate REAL NOT NULL DEFAULT 1.0, sort_order INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)")
                stmt.execute("CREATE TABLE cards (id TEXT NOT NULL PRIMARY KEY, deck_id TEXT NOT NULL, front TEXT NOT NULL, back TEXT NOT NULL, user_question TEXT NOT NULL DEFAULT '', user_supplement TEXT NOT NULL DEFAULT '', is_bookmarked INTEGER NOT NULL DEFAULT 0, order_index INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, snoozed_until INTEGER, snooze_level INTEGER NOT NULL DEFAULT 0)")
                stmt.execute("CREATE TABLE study_sessions (deck_id TEXT NOT NULL PRIMARY KEY, part_index INTEGER NOT NULL DEFAULT 0, current_card_index INTEGER NOT NULL DEFAULT 0, queue_card_ids_json TEXT NOT NULL DEFAULT '[]', retry_card_ids_json TEXT NOT NULL DEFAULT '[]', is_completed INTEGER NOT NULL DEFAULT 0, last_studied_at INTEGER NOT NULL, completed_part_indices_json TEXT NOT NULL DEFAULT '[]')")
                stmt.execute("CREATE TABLE card_study_logs (id TEXT NOT NULL PRIMARY KEY, card_id TEXT NOT NULL, is_correct INTEGER NOT NULL, studied_at INTEGER NOT NULL)")

                stmt.execute("INSERT INTO subjects VALUES ('s1', '人文学', 'ja', 0, 1000, 0, NULL)")
                stmt.execute("INSERT INTO decks VALUES ('d1', 's1', '逆順デッキ', 7, 0, 0, 1, 0, 1.0, 0, 1000)")
                stmt.execute("INSERT INTO cards VALUES ('c1', 'd1', 'Q', 'A', '', '', 1, 0, 1000, NULL, 0)")
                stmt.execute("INSERT INTO study_sessions VALUES ('d1', 0, 1, '[\"c1\"]', '[]', 0, 2000, '[0]')")
                stmt.execute("INSERT INTO card_study_logs VALUES ('l1', 'c1', 1, 1500)")
            }
        }

        val upgradedDb = DesktopDatabase(databaseFile = legacyFile, seedSampleDataIfEmpty = false)
        try {
            val upgradedRepo = DesktopWordsRepository(upgradedDb)
            assertEquals(StudyDirection.DESCRIPTION_TO_TERM, upgradedRepo.getCardById("c1")?.bookmarkedDirection)
            assertEquals(StudyDirection.DESCRIPTION_TO_TERM, upgradedRepo.getAllStudyLogsSync().single().studyDirection)
            assertEquals(setOf(0), upgradedRepo.getSession("d1", StudyDirection.DESCRIPTION_TO_TERM)?.completedPartIndices)
            // Can now also store TERM_TO_DESCRIPTION session without conflict
            upgradedRepo.saveSession(StudySession(deckId = "d1", completedPartIndices = setOf(2), studyDirection = StudyDirection.TERM_TO_DESCRIPTION))
            assertEquals(setOf(2), upgradedRepo.getSession("d1", StudyDirection.TERM_TO_DESCRIPTION)?.completedPartIndices)
            assertEquals(setOf(0), upgradedRepo.getSession("d1", StudyDirection.DESCRIPTION_TO_TERM)?.completedPartIndices)
        } finally {
            upgradedDb.close()
        }
    }

    @Test
    fun studySessions_migratesLegacyColumnsAndPersistsCarryOverFields() = runTest {
        val legacyDbFile = File(tempFolder.root, "study-session-migrate.db")
        legacyDbFile.delete()

        java.sql.DriverManager.getConnection("jdbc:sqlite:${legacyDbFile.absolutePath}").use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE subjects (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        tts_language TEXT NOT NULL DEFAULT 'en-US',
                        sort_order INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL DEFAULT 0,
                        is_archived INTEGER NOT NULL DEFAULT 0,
                        color_theme TEXT
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    CREATE TABLE decks (
                        id TEXT NOT NULL PRIMARY KEY,
                        subject_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        split_size INTEGER NOT NULL DEFAULT 50,
                        auto_continue INTEGER NOT NULL DEFAULT 1,
                        shuffle_mode INTEGER NOT NULL DEFAULT 0,
                        reverse_mode INTEGER NOT NULL DEFAULT 0,
                        auto_speak INTEGER NOT NULL DEFAULT 0,
                        speech_rate REAL NOT NULL DEFAULT 1.0,
                        sort_order INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    CREATE TABLE study_sessions (
                        deck_id TEXT NOT NULL PRIMARY KEY,
                        part_index INTEGER NOT NULL DEFAULT 0,
                        current_card_index INTEGER NOT NULL DEFAULT 0,
                        queue_card_ids_json TEXT NOT NULL DEFAULT '[]',
                        retry_card_ids_json TEXT NOT NULL DEFAULT '[]',
                        is_completed INTEGER NOT NULL DEFAULT 0,
                        last_studied_at INTEGER NOT NULL DEFAULT 0,
                        completed_part_indices_json TEXT NOT NULL DEFAULT '[]'
                    )
                    """.trimIndent(),
                )
                stmt.execute("INSERT INTO subjects (id, name) VALUES ('sub-m', '英語')")
                stmt.execute("INSERT INTO decks (id, subject_id, name) VALUES ('deck-m', 'sub-m', '単語')")
                stmt.execute(
                    """
                    INSERT INTO study_sessions (
                        deck_id, part_index, current_card_index, queue_card_ids_json,
                        retry_card_ids_json, is_completed, last_studied_at, completed_part_indices_json
                    ) VALUES ('deck-m', 0, 1, '["c1"]', '["c2"]', 0, 1234, '[]')
                    """.trimIndent(),
                )
            }
        }

        DesktopDatabase(legacyDbFile, seedSampleDataIfEmpty = false).use { migratedDb ->
            val repo = DesktopWordsRepository(migratedDb)
            val existing = repo.getSession("deck-m")
            assertNotNull(existing)
            assertFalse(existing!!.isRetryRound)
            assertTrue(existing.carriedOverCardIds.isEmpty())

            repo.saveSession(
                existing.copy(
                    partIndex = 1,
                    isRetryRound = true,
                    carriedOverCardIds = listOf("c1", "c2"),
                ),
            )
            val updated = repo.getSession("deck-m")!!
            assertTrue(updated.isRetryRound)
            assertEquals(listOf("c1", "c2"), updated.carriedOverCardIds)
        }
    }

    @Test
    fun getOrCreateBookmarkDeck_createsBookmarkName_andRenamesLegacyDeck() = runTest {
        val subjectNew = Subject(id = "sub-bm-new", name = "新規")
        val subjectLegacy = Subject(id = "sub-bm-old", name = "既存")
        wordsRepo.saveSubject(subjectNew)
        wordsRepo.saveSubject(subjectLegacy)

        val created = wordsRepo.getOrCreateBookmarkDeck(subjectNew.id)
        assertEquals("bookmark_${subjectNew.id}", created.id)
        assertEquals("ブックマーク", created.name)
        assertEquals("ブックマーク", wordsRepo.getDeckById(created.id)?.name)

        wordsRepo.saveDeck(
            Deck(
                id = "bookmark_${subjectLegacy.id}",
                subjectId = subjectLegacy.id,
                name = "苦手単語（ブックマーク）",
                splitSize = 20,
            ),
        )
        val migrated = wordsRepo.getOrCreateBookmarkDeck(subjectLegacy.id)
        assertEquals("ブックマーク", migrated.name)
        assertEquals(20, migrated.splitSize)
        assertEquals("ブックマーク", wordsRepo.getDeckById(migrated.id)?.name)
    }

    @Test
    fun pastDayCardsAndEntries_excludeSnoozedCards_andReactToSnoozeAndUnsnooze() = runTest {
        val subject = Subject(id = "sub-pd-sn", name = "過去日スヌーズ")
        val deck = Deck(id = "deck-pd-sn", subjectId = subject.id, name = "基本")
        val startOfToday = com.aidomari.app.domain.util.PastDayDecksCalculator.startOfTodayEpochMillis()
        val yesterdayMillis = startOfToday - 43_200_000L
        val eightDaysAgoMillis = startOfToday - (8L * 86_400_000L) + 43_200_000L
        val future = System.currentTimeMillis() + 86_400_000L

        val cYestActive = Card(id = "pd-y-act", deckId = deck.id, term = "A", description = "あ")
        val cYestSnoozed = Card(
            id = "pd-y-snz",
            deckId = deck.id,
            term = "B",
            description = "い",
            snoozedUntil = future,
            snoozeLevel = 1,
        )
        val cWeekSnoozed = Card(
            id = "pd-w-snz",
            deckId = deck.id,
            term = "C",
            description = "う",
            snoozedUntil = future,
            snoozeLevel = 1,
        )

        wordsRepo.saveSubject(subject)
        wordsRepo.saveDeck(deck)
        wordsRepo.saveCards(listOf(cYestActive, cYestSnoozed, cWeekSnoozed))
        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at) VALUES (?, ?, ?, ?)",
            ).use { ps ->
                fun addLog(id: String, cid: String, ok: Int, at: Long) {
                    ps.setString(1, id)
                    ps.setString(2, cid)
                    ps.setInt(3, ok)
                    ps.setLong(4, at)
                    ps.executeUpdate()
                }
                addLog("l-y1", cYestActive.id, 1, yesterdayMillis)
                addLog("l-y2", cYestSnoozed.id, 0, yesterdayMillis + 1000L)
                addLog("l-w1", cWeekSnoozed.id, 1, eightDaysAgoMillis)
            }
        }

        val initialGroups = wordsRepo.getPastDayCardsBySubject(subject.id).first()
        assertEquals(listOf(cYestActive.id), initialGroups[PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
        assertNull(initialGroups[PastDayDeckType.WEEK])
        assertEquals(
            listOf(cYestActive.id),
            wordsRepo.getPastDayEntriesSync(subject.id, PastDayDeckType.YESTERDAY).map { it.card.id },
        )
        assertTrue(wordsRepo.getCardsForPastDayDeckSync(subject.id, PastDayDeckType.WEEK).isEmpty())

        wordsRepo.unsnoozeCard(cWeekSnoozed.id)
        val afterUnsnooze = wordsRepo.getPastDayCardsBySubject(subject.id).first()
        assertEquals(listOf(cWeekSnoozed.id), afterUnsnooze[PastDayDeckType.WEEK]?.cards?.map { it.id })

        wordsRepo.snoozeCard(cYestActive.id)
        val afterSnooze = wordsRepo.getPastDayCardsBySubject(subject.id).first()
        assertNull(afterSnooze[PastDayDeckType.YESTERDAY])
    }

    @Test
    fun pastDayCards_betweenMidnightAnd4Am_followLogicalDayBoundary() = runTest {
        val tokyoZone = ZoneId.of("Asia/Tokyo")
        val nowBefore4Am = ZonedDateTime.of(2026, 12, 26, 1, 30, 0, 0, tokyoZone)
        val preDawnRepo = DesktopWordsRepository(
            db = db,
            zoneId = tokyoZone,
            nowProvider = { nowBefore4Am },
        )
        val subject = Subject(id = "sub-pd-4am", name = "深夜境界")
        val deck = Deck(id = "deck-pd-4am", subjectId = subject.id, name = "基本")
        val cSameLogicalDay = Card(id = "pd-today-noon", deckId = deck.id, term = "Today", description = "今日")
        val cYesterdayPreDawn = Card(id = "pd-yest-3am", deckId = deck.id, term = "Yesterday", description = "昨日")

        preDawnRepo.saveSubject(subject)
        preDawnRepo.saveDeck(deck)
        preDawnRepo.saveCards(listOf(cSameLogicalDay, cYesterdayPreDawn))
        db.write { conn ->
            conn.prepareStatement(
                "INSERT INTO card_study_logs (id, card_id, is_correct, studied_at) VALUES (?, ?, ?, ?)",
            ).use { ps ->
                fun addLog(id: String, cid: String, at: ZonedDateTime) {
                    ps.setString(1, id)
                    ps.setString(2, cid)
                    ps.setInt(3, 1)
                    ps.setLong(4, at.toInstant().toEpochMilli())
                    ps.executeUpdate()
                }
                // Dec 25 12:00 is still logical today at Dec 26 01:30 AM (since cutoff is 04:00)
                addLog("l-today", cSameLogicalDay.id, ZonedDateTime.of(2026, 12, 25, 12, 0, 0, 0, tokyoZone))
                // Dec 25 03:00 belongs to logical Dec 24 -> YESTERDAY relative to Dec 25
                addLog("l-yest", cYesterdayPreDawn.id, ZonedDateTime.of(2026, 12, 25, 3, 0, 0, 0, tokyoZone))
            }
        }

        val groups = preDawnRepo.getPastDayCardsBySubject(subject.id).first()
        assertEquals(listOf(cYesterdayPreDawn.id), groups[PastDayDeckType.YESTERDAY]?.cards?.map { it.id })
        assertNull(groups[PastDayDeckType.WEEK])
    }
}
