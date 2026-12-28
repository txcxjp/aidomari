package com.aidomari.app.ui.navigation

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.aidomari.app.core.ai.GeminiPreferences
import com.aidomari.app.core.database.AidomariDatabase
import com.aidomari.app.core.database.SourceArticleRepositoryImpl
import com.aidomari.app.core.database.WordsRepositoryImpl
import com.aidomari.app.core.database.entity.CardEntity
import com.aidomari.app.core.database.entity.DeckEntity
import com.aidomari.app.core.database.entity.SubjectEntity
import com.aidomari.app.core.notice.FileAppNoticeStore
import com.aidomari.app.core.notice.NoticeAction
import com.aidomari.app.core.notice.NoticeCategory
import com.aidomari.app.core.notice.NoticeSeverity
import com.aidomari.app.core.tts.TtsManager
import com.aidomari.app.core.tts.TtsSpeaker
import com.aidomari.app.ui.theme.ThemePreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharedAidomariNavHostTest {

    @get:Rule(order = 0)
    val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            if (::db.isInitialized) {
                db.close()
            }
        }
    }

    @get:Rule(order = 0)
    val temporaryFolder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AidomariDatabase
    private lateinit var repository: WordsRepositoryImpl
    private lateinit var articleRepository: SourceArticleRepositoryImpl
    private lateinit var ttsManager: TtsManager
    private lateinit var themePreferences: ThemePreferences
    private lateinit var geminiPreferences: GeminiPreferences

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AidomariDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = WordsRepositoryImpl(db.aidomariDao())
        articleRepository = SourceArticleRepositoryImpl(db.sourceArticleDao())
        ttsManager = TtsManager(context = null, initTts = false)
        themePreferences = ThemePreferences(context)
        geminiPreferences = GeminiPreferences(context)
    }

    @Test
    fun aidomariRoutes_encodeAndDecodeSegment_handlesReservedAndEmptyValues() {
        val samples = listOf(
            "",
            "simple-id",
            "英語/TOEIC 100% #1?a=b&c+d",
            "~alreadyPrefixed",
            "日本語\n改行付き テスト",
        )
        for (raw in samples) {
            val encoded = AidomariRoutes.encodeSegment(raw)
            assertTrue("Encoded segment must be non-empty for '$raw'", encoded.isNotEmpty())
            assertFalse("Encoded segment must not contain '/'", encoded.contains('/'))
            assertFalse("Encoded segment must not contain '?'", encoded.contains('?'))
            assertFalse("Encoded segment must not contain '#'", encoded.contains('#'))
            assertFalse("Encoded segment must not contain '%'", encoded.contains('%'))
            assertFalse("Encoded segment must not contain '+'", encoded.contains('+'))
            assertFalse("Encoded segment must not contain spaces", encoded.contains(' '))
            assertEquals(raw, AidomariRoutes.decodeSegment(encoded))
        }
        assertEquals("unencoded", AidomariRoutes.decodeSegment("unencoded"))
    }

    @Test
    fun navHost_subjectAndDeckWithSpecialCharacters_navigatesToDecksCardsAndStudy() = runBlocking {
        val subjectId = "sub/id?1#2%a+b"
        val subjectName = "英語/TOEIC 100% #1?a"
        val deckId = "deck/1?x#y%z"
        val dao = db.aidomariDao()
        dao.insertSubject(SubjectEntity(id = subjectId, name = subjectName, ttsLanguage = "en-US"))
        dao.insertDeck(DeckEntity(id = deckId, subjectId = subjectId, name = "基礎/単語 100%", splitSize = 10))
        dao.insertCards(
            listOf(
                CardEntity(id = "card-1", deckId = deckId, term = "ephemeral", description = "はかない"),
            ),
        )

        val noticeStore = FileAppNoticeStore(temporaryFolder.newFile("nav_special_notices.json"))
        noticeStore.addNotice(
            category = NoticeCategory.STUDY_GUIDE,
            severity = NoticeSeverity.INFO,
            title = "復習のお知らせ",
            summary = "続きから学習しましょう",
            action = NoticeAction.OpenStudyDeck(deckId = deckId, partIndex = 0),
        )

        lateinit var navController: NavHostController

        composeTestRule.setContent {
            navController = rememberNavController()
            SharedAidomariNavHost(
                repository = repository,
                ttsSpeaker = ttsManager,
                themeConfigStore = themePreferences,
                geminiConfigStore = geminiPreferences,
                navController = navController,
                sourceArticleRepository = articleRepository,
                noticeStore = noticeStore,
            )
        }

        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText(subjectName).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText(subjectName).performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("基礎/単語 100%").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(subjectName).assertIsDisplayed()

        // Navigate into card management with special characters in deckId
        composeTestRule.onNodeWithTag("ManageCardsButton_$deckId").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("ephemeral").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("ephemeral").assertIsDisplayed()

        // Navigate back to Home -> Notices -> OpenStudyDeck with special characters in deckId
        composeTestRule.runOnUiThread {
            navController.popBackStack(AidomariRoutes.SUBJECTS, inclusive = false)
        }
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText(subjectName).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("HomeNoticesButton").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("学習を始める").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("学習を始める").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("ephemeral").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(AidomariRoutes.STUDY_PATTERN, navController.currentDestination?.route)
    }

    @Test
    fun navHost_browsingDigestDeepLinkAndNoticeAction_deduplicatesBackStackAndHidesDesktopSugoroku() {
        val noticeStore = FileAppNoticeStore(temporaryFolder.newFile("nav_dedup_notices.json"))
        noticeStore.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.INFO,
            title = "下書き記事があります",
            summary = "自動デッキ作成から再開できます",
            action = NoticeAction.OpenBrowsingDigest,
            createdAt = 2000L,
        )
        noticeStore.addNotice(
            category = NoticeCategory.SUGOROKU,
            severity = NoticeSeverity.SUCCESS,
            title = "すごろく到達",
            summary = "小樽に到着しました",
            action = NoticeAction.OpenSugorokuMap,
            createdAt = 1000L,
        )

        lateinit var navController: NavHostController
        var pendingInitialRoute by mutableStateOf<String?>(null)
        var handledCount = 0

        composeTestRule.setContent {
            navController = rememberNavController()
            SharedAidomariNavHost(
                repository = repository,
                ttsSpeaker = ttsManager,
                themeConfigStore = themePreferences,
                geminiConfigStore = geminiPreferences,
                navController = navController,
                sourceArticleRepository = articleRepository,
                noticeStore = noticeStore,
                initialRoute = pendingInitialRoute,
                onInitialRouteHandled = {
                    handledCount++
                    pendingInitialRoute = null
                },
                onSugorokuMapClick = null,
            )
        }
        composeTestRule.waitForIdle()

        // 1. Open BrowsingDigest from Home menu
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.onNodeWithTag("MenuBrowsingDigestItem").performClick()
        composeTestRule.waitUntil(5000) {
            navController.currentDestination?.route == AidomariRoutes.BROWSING_DIGEST
        }

        // 2. Open Notices from BrowsingDigest (and confirm Desktop hides OpenSugorokuMap action)
        composeTestRule.onNodeWithTag("DigestNoticesButton").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("自動デッキ作成を開く").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("すごろくを見る").assertDoesNotExist()

        // 3. Action back to BrowsingDigest must unwind to existing entry instead of stacking a 2nd copy
        composeTestRule.onNodeWithText("自動デッキ作成を開く").performClick()
        composeTestRule.waitUntil(5000) {
            navController.currentDestination?.route == AidomariRoutes.BROWSING_DIGEST
        }

        // 4. Re-delivering initialRoute = "browsing_digest" must also keep single entry
        composeTestRule.runOnUiThread {
            pendingInitialRoute = AidomariRoutes.BROWSING_DIGEST
        }
        composeTestRule.waitForIdle()

        val routes = navController.currentBackStack.value.mapNotNull { it.destination.route }
        assertEquals(1, handledCount)
        assertEquals(1, routes.count { it == AidomariRoutes.BROWSING_DIGEST })
        assertEquals(0, routes.count { it == AidomariRoutes.NOTICES })
    }

    @Test
    fun navHost_cardListAndStudy_passSubjectTtsLanguageToTtsSpeaker() = runBlocking {
        val dao = db.aidomariDao()
        dao.insertSubject(SubjectEntity(id = "sub-fr", name = "フランス語", ttsLanguage = "fr-FR"))
        dao.insertDeck(DeckEntity(id = "deck-fr", subjectId = "sub-fr", name = "基礎単語", splitSize = 10, autoSpeak = true))
        dao.insertCards(
            listOf(
                CardEntity(id = "c-fr-1", deckId = "deck-fr", term = "bonjour", description = "こんにちは"),
            ),
        )
        val spokenCalls = mutableListOf<Pair<String, String>>()
        val spySpeaker = object : TtsSpeaker {
            override fun speak(text: String, languageTag: String, speechRate: Float?) {
                spokenCalls.add(text to languageTag)
            }
            override fun setSpeechRate(rate: Float) {}
            override fun stop() {}
            override fun shutdown() {}
        }

        val noticeStore = FileAppNoticeStore(temporaryFolder.newFile("nav_tts_notices.json"))
        noticeStore.addNotice(
            category = NoticeCategory.STUDY_GUIDE,
            severity = NoticeSeverity.INFO,
            title = "復習",
            summary = "フランス語",
            action = NoticeAction.OpenStudyDeck(deckId = "deck-fr", partIndex = 0),
        )

        composeTestRule.setContent {
            SharedAidomariNavHost(
                repository = repository,
                ttsSpeaker = spySpeaker,
                themeConfigStore = themePreferences,
                geminiConfigStore = geminiPreferences,
                sourceArticleRepository = articleRepository,
                noticeStore = noticeStore,
            )
        }

        // 1. Navigate to CardListScreen and tap speak icon
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("フランス語").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("フランス語").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("基礎単語").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("ManageCardsButton_deck-fr").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("bonjour").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("発音").performClick()
        composeTestRule.waitForIdle()
        assertTrue(spokenCalls.contains("bonjour" to "fr-FR"))

        // 2. Navigate to StudyScreen via Home -> Notices and check auto-speak languageTag
        spokenCalls.clear()
        composeTestRule.onNodeWithContentDescription("戻る").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("基礎単語").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Back").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("フランス語").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("HomeNoticesButton").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("学習を始める").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("学習を始める").performClick()
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("bonjour").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Speak").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            "Expected spokenCalls to contain ('bonjour', 'fr-FR'), actual=$spokenCalls",
            spokenCalls.any { it.first == "bonjour" && it.second == "fr-FR" },
        )
    }

    @Test
    fun navHost_subjectResumeButton_opensStudyDirectly_andBackReturnsToSubjectDeckList() = runBlocking {
        val dao = db.aidomariDao()
        dao.insertSubject(SubjectEntity(id = "sub-res", name = "古文"))
        dao.insertDeck(DeckEntity(id = "deck-res", subjectId = "sub-res", name = "重要古語", splitSize = 1))
        dao.insertCards(
            listOf(
                CardEntity(id = "cr1", deckId = "deck-res", term = "あはれなり", description = "しみじみと趣深い"),
                CardEntity(id = "cr2", deckId = "deck-res", term = "をかし", description = "趣がある"),
            ),
        )
        repository.saveSession(
            com.aidomari.app.domain.model.StudySession(
                deckId = "deck-res",
                partIndex = 1,
                currentCardIndex = 0,
                queueCardIds = listOf("cr2"),
                retryCardIds = emptyList(),
                isCompleted = false,
                lastStudiedAt = 5_000L,
                completedPartIndices = setOf(0),
                studyDirection = com.aidomari.app.domain.model.StudyDirection.TERM_TO_DESCRIPTION,
            ),
        )

        lateinit var navController: NavHostController
        composeTestRule.setContent {
            navController = rememberNavController()
            SharedAidomariNavHost(
                repository = repository,
                ttsSpeaker = ttsManager,
                themeConfigStore = themePreferences,
                geminiConfigStore = geminiPreferences,
                navController = navController,
            )
        }

        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithTag("SubjectResumeButton_sub-res").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("重要古語").assertIsDisplayed()
        composeTestRule.onNodeWithText("再開 (0/1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("進捗率: 0%").assertIsDisplayed()
        composeTestRule.onNodeWithTag("SubjectResumeButton_sub-res").performClick()

        // Opens directly into StudyScreen at the resumable Part 2 ("をかし")
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("をかし").fetchSemanticsNodes().isNotEmpty()
        }

        // Back from Study returns to the Subject's DeckList ("重要古語"), not Subjects directly
        composeTestRule.runOnUiThread { navController.popBackStack() }
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("重要古語").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(AidomariRoutes.DECKS_PATTERN, navController.currentDestination?.route)

        // Back once more returns to Subjects
        composeTestRule.runOnUiThread { navController.popBackStack() }
        composeTestRule.waitUntil(5000) {
            composeTestRule.onAllNodesWithText("古文").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(AidomariRoutes.SUBJECTS, navController.currentDestination?.route)
    }
}
