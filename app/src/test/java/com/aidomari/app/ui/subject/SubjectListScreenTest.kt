package com.aidomari.app.ui.subject

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubjectListScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var fakeRepository: FakeSubjectScreenRepository
    private lateinit var viewModel: SubjectViewModel

    @Before
    fun setup() {
        fakeRepository = FakeSubjectScreenRepository()
        viewModel = SubjectViewModel(fakeRepository)
    }

    @Test
    fun subjectListScreen_displaysKanjiAppNameTitle() {
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Verify the Kanji application title "相泊" is displayed
        composeTestRule.onNodeWithText("相泊").assertIsDisplayed()
    }

    @Test
    fun activeSubjectRow_doesNotHaveDirectDeleteButton_andHasArchiveInMoreMenu() {
        val subject = Subject(id = "sub-1", name = "物理基礎")
        fakeRepository.seedSubjects(listOf(subject))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Direct delete icon should NOT exist
        composeTestRule.onNodeWithContentDescription("Delete Subject").assertDoesNotExist()

        // 3-dot menu should have "教科をアーカイブ"
        composeTestRule.onNodeWithTag("SubjectMoreOptionsButton_sub-1").performClick()
        composeTestRule.onNodeWithText("教科をアーカイブ").assertIsDisplayed()
    }

    @Test
    fun archiveSubject_andNavigateToArchivedView() {
        val subject = Subject(id = "sub-1", name = "物理基礎")
        fakeRepository.seedSubjects(listOf(subject))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Archive the subject
        composeTestRule.onNodeWithTag("SubjectMoreOptionsButton_sub-1").performClick()
        composeTestRule.onNodeWithText("教科をアーカイブ").performClick()
        composeTestRule.waitForIdle()

        // Navigate to archived section via TopBar overflow menu
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("TopBarArchivedButton").performClick()
        composeTestRule.waitForIdle()

        // In archived view
        composeTestRule.onNodeWithText("アーカイブ済み教科").assertIsDisplayed()
        composeTestRule.onNodeWithText("物理基礎").assertIsDisplayed()
        composeTestRule.onNodeWithText("アーカイブ済み").assertIsDisplayed()

        // Unarchive
        composeTestRule.onNodeWithTag("ArchivedSubjectMoreOptionsButton_sub-1").performClick()
        composeTestRule.onNodeWithTag("UnarchiveMenuItem_sub-1").performClick()
        composeTestRule.waitForIdle()

        // Now archived view should be empty
        composeTestRule.onNodeWithText("アーカイブされた教科はありません").assertIsDisplayed()
    }

    @Test
    fun archiveSubject_withOtherActiveSubjects_navigatesViaTopBarMenu_withoutDuplicateBottomCard() {
        val subject1 = Subject(id = "sub-1", name = "物理基礎")
        val subject2 = Subject(id = "sub-2", name = "化学基礎")
        fakeRepository.seedSubjects(listOf(subject1, subject2))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Archive sub-1
        composeTestRule.onNodeWithTag("SubjectMoreOptionsButton_sub-1").performClick()
        composeTestRule.onNodeWithText("教科をアーカイブ").performClick()
        composeTestRule.waitForIdle()

        // sub-2 is still active
        composeTestRule.onNodeWithText("化学基礎").assertIsDisplayed()

        // Duplicate bottom archived link card should NOT exist
        composeTestRule.onNodeWithTag("ArchivedSubjectsLink").assertDoesNotExist()

        // Open TopBar menu and navigate to archived view
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("TopBarArchivedButton").performClick()
        composeTestRule.waitForIdle()

        // In archived view
        composeTestRule.onNodeWithText("アーカイブ済み教科").assertIsDisplayed()
        composeTestRule.onNodeWithText("物理基礎").assertIsDisplayed()
    }

    @Test
    fun themeSettingsMenu_opensThemeSettingsDialog() {
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithTag("ThemeSettingsButton").assertDoesNotExist()
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("MenuThemeSettingsItem").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("テーマ・外観設定").assertIsDisplayed()
        composeTestRule.onNodeWithText("表示モード").assertIsDisplayed()
        composeTestRule.onNodeWithText("カラーテーマ").assertIsDisplayed()
    }

    @Test
    fun editSubject_updatesSubjectNameSuccessfully() {
        val subject = Subject(id = "sub-1", name = "物理基礎")
        fakeRepository.seedSubjects(listOf(subject))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Open 3-dot menu and click "教科を編集"
        composeTestRule.onNodeWithTag("SubjectMoreOptionsButton_sub-1").performClick()
        composeTestRule.onNodeWithTag("EditSubjectMenuItem_sub-1").performClick()
        composeTestRule.waitForIdle()

        // Edit dialog should be displayed
        composeTestRule.onNodeWithText("教科の編集").assertIsDisplayed()
        composeTestRule.onNodeWithTag("EditSubjectNameTextField").performTextClearance()
        composeTestRule.onNodeWithTag("EditSubjectNameTextField").performTextInput("物理")

        // Save
        composeTestRule.onNodeWithTag("SaveEditSubjectButton").performClick()
        composeTestRule.waitForIdle()

        // Verify updated name is shown
        composeTestRule.onNodeWithText("物理").assertIsDisplayed()
    }

    @Test
    fun importDialog_showsTargetSubjectSelector_whenSubjectsExist() {
        val subject = Subject(id = "sub-1", name = "英語")
        fakeRepository.seedSubjects(listOf(subject))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Open TopBar menu and click import
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("MenuImportItem").performClick()
        composeTestRule.waitForIdle()

        // Target subject selector should be displayed
        composeTestRule.onNodeWithTag("ImportTargetSubjectSelector").assertIsDisplayed()
        composeTestRule.onNodeWithText("＋ 新規教科として作成").assertIsDisplayed()
    }

    @Test
    fun lockScreenSettingsMenu_opensLockScreenSettingsDialog() {
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithTag("LockScreenSettingsButton").assertDoesNotExist()
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("MenuLockScreenSettingsItem").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ロック画面学習の設定").assertIsDisplayed()
        composeTestRule.onNodeWithText("ロック画面学習を有効にする").assertIsDisplayed()
        composeTestRule.onNodeWithText("出題対象:").assertIsDisplayed()
    }

    @Test
    fun subjectRow_doesNotDisplayColorThemeTextBadge() {
        val subject = Subject(id = "sub-1", name = "歴史", colorTheme = "AMBER")
        fakeRepository.seedSubjects(listOf(subject))

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithText("歴史").assertIsDisplayed()
        // Color theme text badge should NOT be displayed
        composeTestRule.onNodeWithText("琥珀").assertDoesNotExist()
    }

    @Test
    fun addSubjectDialog_displaysColorThemePicker() {
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
            )
        }

        // Click Add Subject FAB
        composeTestRule.onNodeWithTag("AddSubjectFab").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("新規教科の作成").assertIsDisplayed()
        composeTestRule.onNodeWithText("カラーテーマ:").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ColorThemeOption_DEFAULT").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("標準テーマ").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ColorThemeOption_INDIGO").assertIsDisplayed()
    }

    @Test
    fun topAppBar_hasSugorokuMapButton_triggersCallback() {
        var mapClicked = false
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
                onSugorokuMapClick = { mapClicked = true },
            )
        }

        composeTestRule.onNodeWithTag("SugorokuMapButton").assertIsDisplayed()
        composeTestRule.onNodeWithTag("SugorokuMapButton").performClick()
        org.junit.Assert.assertTrue(mapClicked)
    }

    @Test
    fun homeNoticesButton_isAlwaysDisplayed_andUnreadBannerOpensNotices() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<com.aidomari.app.AidomariApp>()
        val store = context.noticeStore
        store.clearAll()
        try {
            fakeRepository.seedSubjects(listOf(Subject(id = "s1", name = "哲学", ttsLanguage = "ja")))
            var noticesClicks = 0

            composeTestRule.setContent {
                SubjectListScreen(
                    viewModel = viewModel,
                    onSubjectClick = { _, _ -> },
                    onNoticesClick = { noticesClicks++ },
                )
            }

            // Always visible on TopBar even when unreadCount == 0
            composeTestRule.onNodeWithTag("HomeNoticesButton").assertIsDisplayed()
            composeTestRule.onNodeWithTag("HomeNoticesButton").performClick()
            org.junit.Assert.assertEquals(1, noticesClicks)

            // Add an unread notice -> banner appears and opens notices
            store.addNotice(
                category = com.aidomari.app.core.notice.NoticeCategory.CARD_GENERATION,
                severity = com.aidomari.app.core.notice.NoticeSeverity.ERROR,
                title = "テスト失敗通知",
                summary = "詳細サマリー",
            )
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("UnreadNoticesBanner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("UnreadNoticesBanner").performClick()
            org.junit.Assert.assertEquals(2, noticesClicks)
        } finally {
            store.clearAll()
        }
    }

    @Test
    fun browsingDigest_isInsideOverflowMenu_andTriggersCallback() {
        var digestClicked = false
        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> },
                onBrowsingDigestClick = { digestClicked = true },
            )
        }

        composeTestRule.onNodeWithTag("BrowsingDigestButton").assertDoesNotExist()
        composeTestRule.onNodeWithTag("TopBarMenuButton").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("MenuBrowsingDigestItem").assertIsDisplayed()
        composeTestRule.onNodeWithTag("MenuBrowsingDigestItem").performClick()
        org.junit.Assert.assertTrue(digestClicked)
    }

    @Test
    fun subjectResumeButton_andProgress_displayDeckNameResumeChipAndMasteryRate() {
        fakeRepository.seedSubjects(
            listOf(
                Subject(id = "sub-active", name = "英単語"),
                Subject(id = "sub-inprogress", name = "日本史"),
                Subject(id = "sub-empty", name = "空の教科"),
            ),
        )
        fakeRepository.seedDecks(
            listOf(
                Deck(id = "deck-1", subjectId = "sub-active", name = "基礎", splitSize = 10),
                Deck(id = "deck-2", subjectId = "sub-inprogress", name = "近現代", splitSize = 10),
            ),
        )
        fakeRepository.seedCards(
            listOf(
                Card(id = "c1", deckId = "deck-1", term = "apple", description = "りんご"),
                Card(id = "h1", deckId = "deck-2", term = "明治維新", description = "1868年"),
                Card(id = "h2", deckId = "deck-2", term = "廃藩置県", description = "1871年"),
            ),
        )
        fakeRepository.seedStudyLogs(
            listOf(
                CardStudyLog(id = "log-1", cardId = "h1", isCorrect = true, studiedAt = 1_000L),
            ),
        )
        fakeRepository.seedSessions(
            listOf(
                StudySession(
                    deckId = "deck-2",
                    partIndex = 0,
                    currentCardIndex = 1,
                    queueCardIds = listOf("h2"),
                    isCompleted = false,
                    lastStudiedAt = 2_000L,
                ),
            ),
        )

        var subjectClicks = 0
        var resumedTriple: Triple<String, String, SubjectResumeTarget>? = null

        composeTestRule.setContent {
            SubjectListScreen(
                viewModel = viewModel,
                onSubjectClick = { _, _ -> subjectClicks++ },
                onSubjectResumeClick = { subjectId, subjectName, target ->
                    resumedTriple = Triple(subjectId, subjectName, target)
                },
            )
        }
        composeTestRule.waitForIdle()

        // Active unstarted subject shows deck name, Part 1, "再開" chip, and 0% progress; empty subject hides both
        composeTestRule.onNodeWithTag("SubjectProgress_sub-active", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("進捗率: 0%").assertIsDisplayed()
        composeTestRule.onNodeWithText("0 / 1 単語").assertIsDisplayed()
        composeTestRule.onNodeWithTag("SubjectResumeButton_sub-active").assertIsDisplayed()
        composeTestRule.onNodeWithText("基礎").assertIsDisplayed()
        composeTestRule.onNodeWithText("再開").assertIsDisplayed()

        // In-progress subject shows 50% mastery, deck name, and "再開 (1/2)" chip matching part rows
        composeTestRule
            .onNodeWithTag("SubjectResumeButton_sub-inprogress")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("SubjectProgress_sub-inprogress", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("進捗率: 50%").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 2 単語").assertIsDisplayed()
        composeTestRule.onNodeWithText("近現代").assertIsDisplayed()
        composeTestRule.onNodeWithText("再開 (1/2)").assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("空の教科"))
        composeTestRule.onNodeWithText("空の教科").assertIsDisplayed()
        composeTestRule.onNodeWithTag("SubjectProgress_sub-empty", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("SubjectResumeButton_sub-empty").assertDoesNotExist()

        // Tapping the resume row triggers resume callback without firing the outer card click
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("英単語"))
        composeTestRule
            .onNodeWithTag("SubjectResumeButton_sub-active")
            .performScrollTo()
            .performClick()
        org.junit.Assert.assertEquals(
            Triple(
                "sub-active",
                "英単語",
                SubjectResumeTarget(deckId = "deck-1", partIndex = 0, deckName = "基礎"),
            ),
            resumedTriple,
        )
        org.junit.Assert.assertEquals(0, subjectClicks)

        // Tapping the subject title still triggers the subject deck list callback
        composeTestRule.onNodeWithText("英単語").performScrollTo().performClick()
        org.junit.Assert.assertEquals(1, subjectClicks)
    }
}

private class FakeSubjectScreenRepository : WordsRepository {
    private val subjectsList = mutableListOf<Subject>()
    private val decksList = mutableListOf<Deck>()
    private val cardsList = mutableListOf<Card>()
    private val sessionsList = mutableListOf<StudySession>()
    private val studyLogsList = mutableListOf<CardStudyLog>()
    private val subjectsFlow = MutableStateFlow<List<Subject>>(emptyList())
    private val decksFlow = MutableStateFlow<List<Deck>>(emptyList())
    private val cardsFlow = MutableStateFlow<List<Card>>(emptyList())
    private val sessionsFlow = MutableStateFlow<List<StudySession>>(emptyList())
    private val studyLogsFlow = MutableStateFlow<List<CardStudyLog>>(emptyList())

    fun seedSubjects(subjects: List<Subject>) {
        subjectsList.clear()
        subjectsList.addAll(subjects)
        subjectsFlow.value = subjectsList.toList()
    }

    fun seedDecks(decks: List<Deck>) {
        decksList.clear()
        decksList.addAll(decks)
        decksFlow.value = decksList.toList()
    }

    fun seedCards(cards: List<Card>) {
        cardsList.clear()
        cardsList.addAll(cards)
        cardsFlow.value = cardsList.toList()
    }

    fun seedSessions(sessions: List<StudySession>) {
        sessionsList.clear()
        sessionsList.addAll(sessions)
        sessionsFlow.value = sessionsList.toList()
    }

    fun seedStudyLogs(logs: List<CardStudyLog>) {
        studyLogsList.clear()
        studyLogsList.addAll(logs)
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
        decksFlow.map { list -> list.filter { it.subjectId == subjectId } }
    override suspend fun getDeckById(deckId: String): Deck? = decksList.find { it.id == deckId }
    override suspend fun saveDeck(deck: Deck) {}
    override suspend fun deleteDeck(deckId: String) {}

    override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
        cardsFlow.map { list -> list.filter { it.deckId == deckId } }
    override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
        cardsList.filter { it.deckId == deckId }
    override suspend fun getCardById(cardId: String): Card? = cardsList.find { it.id == cardId }
    override suspend fun saveCard(card: Card) {}
    override suspend fun saveCards(cards: List<Card>) {}
    override suspend fun deleteCard(cardId: String) {}
    override suspend fun setBookmark(
        cardId: String,
        isBookmarked: Boolean,
        bookmarkedDirection: com.aidomari.app.domain.model.StudyDirection?,
    ) {}
    override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = MutableStateFlow(emptyList())
    override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
    override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
    override suspend fun getAllCardsInSubject(subjectId: String): List<Card> {
        val deckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
        return cardsList.filter { deckIds.contains(it.deckId) }
    }
    override fun getAllCardsInSubjectFlow(subjectId: String): Flow<List<Card>> =
        cardsFlow.map { list ->
            val deckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
            list.filter { deckIds.contains(it.deckId) }
        }

    override suspend fun getSession(
        deckId: String,
        studyDirection: com.aidomari.app.domain.model.StudyDirection,
    ): StudySession? = sessionsList.find { it.deckId == deckId && it.studyDirection == studyDirection }
    override fun getSessionFlow(
        deckId: String,
        studyDirection: com.aidomari.app.domain.model.StudyDirection,
    ): Flow<StudySession?> =
        sessionsFlow.map { list -> list.find { it.deckId == deckId && it.studyDirection == studyDirection } }
    override fun getSessionsBySubjectFlow(subjectId: String): Flow<List<StudySession>> =
        sessionsFlow.map { list ->
            val deckIds = decksList.filter { it.subjectId == subjectId }.map { it.id }.toSet()
            list.filter { deckIds.contains(it.deckId) || it.deckId == "bookmark_$subjectId" }
        }
    override fun getAllStudyLogsFlow(): Flow<List<CardStudyLog>> = studyLogsFlow
    override suspend fun saveSession(session: StudySession) {}
    override suspend fun deleteSession(
        deckId: String,
        studyDirection: com.aidomari.app.domain.model.StudyDirection?,
    ) {}
}
