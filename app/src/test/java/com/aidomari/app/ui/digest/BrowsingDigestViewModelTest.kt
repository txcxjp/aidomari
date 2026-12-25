package com.aidomari.app.ui.digest

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.aidomari.app.core.ai.GeminiApiClient
import com.aidomari.app.core.ai.GeminiPreferences
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowsingDigestViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var fakeArticleRepository: FakeSourceArticleRepository
    private lateinit var fakeWordsRepository: FakeWordsRepository
    private lateinit var fakeGeminiApiClient: FakeGeminiApiClient
    private lateinit var fakeNotificationController: FakeCardGenerationNotificationController
    private lateinit var geminiPreferences: GeminiPreferences
    private lateinit var viewModel: BrowsingDigestViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("aidomari_gemini_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        geminiPreferences = GeminiPreferences(context)
        fakeArticleRepository = FakeSourceArticleRepository()
        fakeWordsRepository = FakeWordsRepository()
        fakeGeminiApiClient = FakeGeminiApiClient()
        fakeNotificationController = FakeCardGenerationNotificationController()

        viewModel = BrowsingDigestViewModel(
            sourceArticleRepository = fakeArticleRepository,
            wordsRepository = fakeWordsRepository,
            geminiApiClient = fakeGeminiApiClient,
            geminiPreferences = geminiPreferences,
            notificationController = fakeNotificationController,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialState_loadsArticlesAndPendingCount() = runTest {
        val article1 = SourceArticle(id = "1", url = "https://example.com/1", domain = "example.com", title = "記事1", extractedText = "本文1", status = ArticleStatus.PENDING)
        val article2 = SourceArticle(id = "2", url = "https://example.com/2", domain = "example.com", title = "記事2", extractedText = "本文2", status = ArticleStatus.PENDING)
        val article3 = SourceArticle(id = "3", url = "https://example.com/3", domain = "example.com", title = "記事3", extractedText = "本文3", status = ArticleStatus.GENERATED, generatedCardCount = 5)

        fakeArticleRepository.setArticles(listOf(article1, article2, article3))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.articles.size)
        assertEquals(2, state.pendingCount)
        assertEquals(2, state.filteredArticles.size)
    }

    @Test
    fun filteredArticles_onlyIncludesPendingArticles() = runTest {
        val pendingArticle = SourceArticle(id = "1", url = "https://example.com/1", domain = "example.com", title = "未処理記事", extractedText = "本文", status = ArticleStatus.PENDING)
        val generatedArticle = SourceArticle(id = "2", url = "https://example.com/2", domain = "example.com", title = "生成済記事", extractedText = "本文", status = ArticleStatus.GENERATED, generatedCardCount = 3)

        fakeArticleRepository.setArticles(listOf(pendingArticle, generatedArticle))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.filteredArticles.size)
        assertEquals("未処理記事", viewModel.uiState.value.filteredArticles[0].title)
    }

    @Test
    fun generateCards_failsWhenGeminiApiKeyNotConfigured() = runTest {
        geminiPreferences.clearApiKey() // 未設定
        val article = SourceArticle(id = "1", url = "https://example.com/1", domain = "example.com", title = "テスト記事", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("APIキーが設定されていません"))
        assertFalse(viewModel.uiState.value.isGenerating)
        assertNull(viewModel.uiState.value.reviewArticle)
    }

    @Test
    fun generateCards_populatesCandidateCardsOnSuccess() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "問題1", description = "解答1", userSupplement = "補足1", sourceUrl = "https://example.com/1", sourceTitle = "テスト記事"),
            GeneratedCardProposal(term = "問題2", description = "解答2", userSupplement = "補足2", sourceUrl = "https://example.com/1", sourceTitle = "テスト記事"),
        )
        val article = SourceArticle(id = "1", url = "https://example.com/1", domain = "example.com", title = "テスト記事", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isGenerating)
        assertNull(state.errorMessage)
        assertNotNull(state.reviewArticle)
        assertEquals("テスト記事", state.reviewArticle!!.title)
        assertEquals(2, state.candidateCards.size)
        assertEquals("問題1", state.candidateCards[0].term)
        assertEquals("解答1", state.candidateCards[0].description)
        assertTrue(state.candidateCards[0].isSelected)
        assertTrue(state.candidateCards[1].isSelected)
        assertEquals(CardExtractionMode.SMART, fakeGeminiApiClient.lastMode)
    }

    @Test
    fun selectMode_and_generateCards_passesSpecifiedMode() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        val article = SourceArticle(id = "1", url = "https://example.com", domain = "example.com", title = "記事", extractedText = "本文", status = ArticleStatus.PENDING)

        // デフォルトは SMART
        assertEquals(CardExtractionMode.SMART, viewModel.uiState.value.selectedMode)

        // KNOWLEDGEに変更
        viewModel.selectMode(CardExtractionMode.KNOWLEDGE)
        assertEquals(CardExtractionMode.KNOWLEDGE, viewModel.uiState.value.selectedMode)

        viewModel.generateCards(article)
        advanceUntilIdle()

        assertEquals(CardExtractionMode.KNOWLEDGE, fakeGeminiApiClient.lastMode)

        // ダイアログ内で CORE に変更して再生成
        viewModel.generateCards(article, mode = CardExtractionMode.CORE)
        advanceUntilIdle()

        assertEquals(CardExtractionMode.CORE, fakeGeminiApiClient.lastMode)
        assertEquals(CardExtractionMode.CORE, viewModel.uiState.value.selectedMode)
    }

    @Test
    fun toggleCardSelection_and_selectAll_worksCorrectly() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "Q1", description = "A1"),
            GeneratedCardProposal(term = "Q2", description = "A2"),
        )
        val article = SourceArticle(id = "1", url = "https://example.com", domain = "example.com", title = "記事", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        val card1Id = viewModel.uiState.value.candidateCards[0].id
        viewModel.toggleCardSelection(card1Id)
        assertFalse(viewModel.uiState.value.candidateCards[0].isSelected)
        assertTrue(viewModel.uiState.value.candidateCards[1].isSelected)
        assertEquals(1, viewModel.uiState.value.selectedCandidateCount)

        // 全解除
        viewModel.selectAllCandidates(false)
        assertEquals(0, viewModel.uiState.value.selectedCandidateCount)

        // 全選択
        viewModel.selectAllCandidates(true)
        assertEquals(2, viewModel.uiState.value.selectedCandidateCount)
    }

    @Test
    fun generateCards_updatesProgressMessageAndFractionDuringExecution() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        val article = SourceArticle(id = "1", url = "https://example.com", domain = "example.com", title = "記事", extractedText = "本文", status = ArticleStatus.PENDING)

        var capturedProgressMessage: String? = null
        var capturedProgressFraction: Float? = null

        fakeGeminiApiClient.onProgressInvoked = {
            capturedProgressMessage = viewModel.uiState.value.generationProgressMessage
            capturedProgressFraction = viewModel.uiState.value.generationProgressFraction
        }

        viewModel.generateCards(article)
        advanceUntilIdle()

        assertNotNull(capturedProgressMessage)
        assertTrue(capturedProgressMessage!!.contains("主要テーマ"))
        assertNotNull(capturedProgressFraction)
        assertTrue(capturedProgressFraction!! > 0f)
        assertNull(viewModel.uiState.value.generationProgressMessage)
        assertNull(viewModel.uiState.value.generationProgressFraction)
        assertFalse(viewModel.uiState.value.isGenerating)
    }

    @Test
    fun generateCards_clearsProgressOnFailure() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.shouldFail = true
        val article = SourceArticle(id = "1", url = "https://example.com", domain = "example.com", title = "記事", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isGenerating)
        assertNull(viewModel.uiState.value.generationProgressMessage)
        assertNull(viewModel.uiState.value.generationProgressFraction)
        assertNotNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun updateCandidate_updatesContent() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "旧表面", description = "旧裏面", userSupplement = "旧補足"),
        )
        val article = SourceArticle(id = "1", url = "https://example.com", domain = "example.com", title = "記事", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        val cardId = viewModel.uiState.value.candidateCards[0].id
        viewModel.updateCandidate(cardId, "新表面", "新裏面", "新補足")

        val updated = viewModel.uiState.value.candidateCards[0]
        assertEquals("新表面", updated.term)
        assertEquals("新裏面", updated.description)
        assertEquals("新補足", updated.supplement)
    }

    @Test
    fun saveSelectedCards_persistsCardsAndUpdatesArticleStatus() = runTest {
        val subject = Subject(id = "sub1", name = "既存教科")
        fakeWordsRepository.saveSubject(subject)

        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "Q1", description = "A1"),
            GeneratedCardProposal(term = "Q2", description = "A2"),
        )
        val article = SourceArticle(id = "art1", url = "https://example.com", domain = "example.com", title = "学習記事", extractedText = "本文", status = ArticleStatus.PENDING)
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.generateCards(article)
        advanceUntilIdle()

        viewModel.selectSubject("sub1")
        viewModel.updateNewDeckName("テストデッキ")
        viewModel.saveSelectedCards()
        advanceUntilIdle()

        // 状態検証
        assertNull(viewModel.uiState.value.reviewArticle)
        assertTrue(viewModel.uiState.value.candidateCards.isEmpty())
        assertNotNull(viewModel.uiState.value.successMessage)
        assertTrue(viewModel.uiState.value.successMessage!!.contains("2 枚のカードを登録しました"))

        // リポジトリ検証
        assertEquals(1, fakeWordsRepository.decksList.size)
        assertEquals("テストデッキ", fakeWordsRepository.decksList[0].name)
        assertEquals("sub1", fakeWordsRepository.decksList[0].subjectId)
        assertEquals(2, fakeWordsRepository.cardsList.size)
        assertEquals("Q1", fakeWordsRepository.cardsList[0].term)
        assertEquals("Q2", fakeWordsRepository.cardsList[1].term)

        // 記事ステータスが GENERATED に更新されていること
        val updatedArticle = fakeArticleRepository.getArticleById("art1")
        assertNotNull(updatedArticle)
        assertEquals(ArticleStatus.GENERATED, updatedArticle!!.status)
        assertEquals(2, updatedArticle.generatedCardCount)
    }

    @Test
    fun deleteArticle_removesArticleFromRepository() = runTest {
        val article = SourceArticle(id = "art_del", url = "https://example.com", domain = "example.com", title = "削除記事", extractedText = "本文", status = ArticleStatus.PENDING)
        fakeArticleRepository.setArticles(listOf(article))
        advanceUntilIdle()

        viewModel.deleteArticle("art_del")
        advanceUntilIdle()

        assertNull(fakeArticleRepository.getArticleById("art_del"))
    }

    @Test
    fun generateCards_notifiesProgressAndCompletionController() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "問1", description = "答1"),
            GeneratedCardProposal(term = "問2", description = "答2"),
        )
        val article = SourceArticle(id = "art_notify", url = "https://example.com", domain = "example.com", title = "北海道", extractedText = "本文", status = ArticleStatus.PENDING)

        viewModel.generateCards(article)
        advanceUntilIdle()

        assertEquals(listOf("北海道"), fakeNotificationController.startedTitles)
        assertTrue(fakeNotificationController.progressUpdates.isNotEmpty())
        assertEquals(Pair("北海道", 2), fakeNotificationController.completedEvents.single())

        viewModel.closeReview()
        assertEquals(1, fakeNotificationController.clearedCount)
    }

    @Test
    fun createSubject_savesNewSubjectAndSelectsIt() = runTest {
        viewModel.createSubject("社会・地理")
        advanceUntilIdle()

        assertEquals(1, fakeWordsRepository.subjectsList.size)
        val created = fakeWordsRepository.subjectsList.single()
        assertEquals("社会・地理", created.name)
        assertEquals(created.id, viewModel.uiState.value.selectedSubjectId)
    }

    @Test
    fun saveSelectedCards_defaultsToDescriptionToTerm_andRespectsSelection() = runTest {
        val subject = Subject(id = "sub1", name = "既存教科")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "機会費用", description = "選ばなかった選択肢の最大利益"),
        )
        val article = SourceArticle(
            id = "art-dir",
            url = "https://example.com/econ",
            domain = "example.com",
            title = "経済学記事",
            extractedText = "本文",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        // デフォルトは「説明 → ことば」
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, viewModel.uiState.value.selectedStudyDirection)

        viewModel.generateCards(article)
        advanceUntilIdle()
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, viewModel.uiState.value.selectedStudyDirection)

        // 保存前に「ことば → 説明」へ切り替え
        viewModel.selectStudyDirection(StudyDirection.TERM_TO_DESCRIPTION)
        assertEquals(StudyDirection.TERM_TO_DESCRIPTION, viewModel.uiState.value.selectedStudyDirection)

        viewModel.selectSubject("sub1")
        viewModel.updateNewDeckName("向きテスト")
        viewModel.saveSelectedCards()
        advanceUntilIdle()

        assertEquals(StudyDirection.TERM_TO_DESCRIPTION, fakeWordsRepository.decksList.single().studyDirection)
    }

    @Test
    fun onRequestGenerate_withMultiChapterArticle_opensSectionPickerWithoutStartingGeneration() = runTest {
        geminiPreferences.setApiKey("valid_api_key")
        val chapterBody = "人文学の系譜に関する本文です。".repeat(200)
        val content = """
            # 人文学概論

            ## 第01章 古代の教養
            $chapterBody

            ## 第02章 中世の学問
            $chapterBody

            ## 第03章 ルネサンス
            $chapterBody

            ## 第04章 近代科学
            $chapterBody
        """.trimIndent()
        val article = SourceArticle(
            id = "book-1",
            url = "https://example.com/book",
            domain = "example.com",
            title = "人文学概論",
            extractedText = content,
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.onRequestGenerate(article)

        val state = viewModel.uiState.value
        assertFalse(state.isGenerating)
        assertEquals(article, state.sectionPickerArticle)
        assertEquals(4, state.availableSections.size)
        // Brand-new article: all non-footnote sections are selected by default, subject is NOT pre-selected
        assertEquals(setOf(0, 1, 2, 3), state.selectedSectionIndices)
        assertEquals(emptySet<Int>(), state.completedSectionIndicesInPicker)
        assertEquals(null, state.selectedSubjectId)
    }

    @Test
    fun onRequestGenerate_singleSectionArticle_opensSetupDialogAndRequiresSubjectSelection() = runTest {
        val subject = Subject(id = "sub-single", name = "哲学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "現象学", description = "意識経験を直接記述する哲学手法"),
        )
        val shortArticle = SourceArticle(
            id = "short-1",
            url = "https://example.com/short",
            domain = "example.com",
            title = "短い記事",
            extractedText = "フッサールの現象学についての解説本文。",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(shortArticle))
        advanceUntilIdle()

        // Existing subject must NOT be auto-selected by default
        assertEquals(null, viewModel.uiState.value.selectedSubjectId)

        viewModel.onRequestGenerate(shortArticle)
        val setupState = viewModel.uiState.value
        assertEquals(shortArticle, setupState.sectionPickerArticle)
        assertTrue(setupState.availableSections.isEmpty())
        assertEquals(null, setupState.selectedSubjectId)
        assertEquals(null, setupState.selectedExistingDeckId)
        assertEquals("", setupState.newDeckName)

        // Cannot start without selecting a subject
        viewModel.generateSelectedSections()
        assertFalse(viewModel.uiState.value.isGenerating)
        assertEquals(shortArticle, viewModel.uiState.value.sectionPickerArticle)
        assertTrue(viewModel.uiState.value.errorMessage?.contains("科目") == true)

        // Selecting subject alone is still not enough without choosing or creating a deck
        viewModel.selectSubject("sub-single")
        viewModel.generateSelectedSections()
        assertFalse(viewModel.uiState.value.isGenerating)
        assertTrue(viewModel.uiState.value.errorMessage?.contains("デッキ") == true)

        // Select mode and create a new deck name in the dialog, then start
        viewModel.selectMode(CardExtractionMode.KNOWLEDGE)
        viewModel.updateNewDeckName("現象学入門")
        viewModel.generateSelectedSections()
        advanceUntilIdle()

        assertEquals(CardExtractionMode.KNOWLEDGE, fakeGeminiApiClient.lastMode)
        assertEquals(1, viewModel.uiState.value.candidateCards.size)
        assertEquals("sub-single", viewModel.uiState.value.selectedSubjectId)
        assertEquals("現象学入門", viewModel.uiState.value.newDeckName)
    }

    @Test
    fun onRequestGenerate_selectingExistingDeck_appendsCardsToChosenDeck() = runTest {
        val subject = Subject(id = "sub-exist", name = "哲学", ttsLanguage = "ja")
        val existingDeck = Deck(
            id = "deck-exist",
            subjectId = subject.id,
            name = "哲学まとめ",
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        fakeWordsRepository.saveSubject(subject)
        fakeWordsRepository.saveDeck(existingDeck)
        fakeWordsRepository.saveCards(
            listOf(Card(id = "c-old", deckId = existingDeck.id, term = "既存語", description = "既存説明", orderIndex = 0)),
        )
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "志向性", description = "意識が常に対象へ向かう性質"),
        )
        val shortArticle = SourceArticle(
            id = "short-append",
            url = "https://example.com/phenom",
            domain = "example.com",
            title = "現象学メモ",
            extractedText = "フッサールの志向性についての解説本文。",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(shortArticle))
        advanceUntilIdle()

        viewModel.onRequestGenerate(shortArticle)
        viewModel.selectSubject(subject.id)
        advanceUntilIdle()
        assertEquals(listOf(existingDeck.id), viewModel.uiState.value.decksForSelectedSubject.map { it.id })
        assertEquals(null, viewModel.uiState.value.selectedExistingDeckId)

        viewModel.selectExistingDeck(existingDeck.id)
        viewModel.generateSelectedSections()
        advanceUntilIdle()
        viewModel.saveSelectedCards()
        advanceUntilIdle()

        assertEquals(1, fakeWordsRepository.decksList.size)
        assertEquals(2, fakeWordsRepository.cardsList.size)
        assertEquals(listOf(0, 1), fakeWordsRepository.cardsList.map { it.orderIndex })
        assertTrue(fakeWordsRepository.cardsList.all { it.deckId == existingDeck.id })
    }

    @Test
    fun generateSelectedSections_withSubset_keepsArticlePendingAfterSave() = runTest {
        val subject = Subject(id = "sub1", name = "人文学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "パイデイア", description = "古代ギリシャの教養理念"),
        )
        val chapterBody = "人文学の系譜に関する詳細な本文です。".repeat(280)
        val content = """
            ## 第01章 古代の教養
            $chapterBody

            ## 第02章 中世の学問
            $chapterBody
        """.trimIndent()
        val article = SourceArticle(
            id = "book-subset",
            url = "https://example.com/book",
            domain = "example.com",
            title = "人文学概論",
            extractedText = content,
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.onRequestGenerate(article)
        // Must explicitly choose subject and deck before generating
        assertEquals(null, viewModel.uiState.value.selectedSubjectId)
        assertEquals("", viewModel.uiState.value.newDeckName)
        viewModel.selectMode(CardExtractionMode.KNOWLEDGE)
        viewModel.selectSubject("sub1")
        viewModel.updateNewDeckName("人文学概論")
        // Deselect chapter 2 so only chapter 1 is generated
        viewModel.toggleSectionSelection(1)
        assertEquals(setOf(0), viewModel.uiState.value.selectedSectionIndices)

        viewModel.generateSelectedSections()
        advanceUntilIdle()

        assertEquals(1, fakeGeminiApiClient.lastGeneratedSections?.size)
        assertEquals("第01章 古代の教養", fakeGeminiApiClient.lastGeneratedSections?.first()?.title)
        assertEquals(1, viewModel.uiState.value.candidateCards.size)

        viewModel.saveSelectedCards()
        advanceUntilIdle()

        // Article remains PENDING with chapter 0 marked completed and targetDeckId saved
        val updatedArticle = fakeArticleRepository.getAllArticles().first().single()
        assertEquals(ArticleStatus.PENDING, updatedArticle.status)
        assertEquals(setOf(0), updatedArticle.completedSectionIndices)
        assertEquals(CardExtractionMode.KNOWLEDGE, updatedArticle.extractionMode)
        val firstDeck = fakeWordsRepository.decksList.single()
        assertEquals(firstDeck.id, updatedArticle.targetDeckId)
        assertEquals(1, fakeWordsRepository.cardsList.size)
        assertEquals(0, fakeWordsRepository.cardsList.single().orderIndex)

        // Re-opening setup dialog hides completed chapter 0, selects remaining chapter 1, and locks destination deck & extraction mode
        viewModel.onRequestGenerate(updatedArticle)
        advanceUntilIdle()
        val reopenedState = viewModel.uiState.value
        assertEquals(setOf(0), reopenedState.completedSectionIndicesInPicker)
        assertEquals(listOf(1), reopenedState.visibleSectionsInPicker.map { it.index })
        assertEquals(setOf(1), reopenedState.selectedSectionIndices)
        assertEquals(firstDeck.id, reopenedState.lockedTargetDeckId)
        assertEquals(firstDeck.name, reopenedState.lockedTargetDeckName)
        assertEquals("人文学", reopenedState.lockedTargetSubjectName)
        assertEquals(CardExtractionMode.KNOWLEDGE, reopenedState.lockedExtractionMode)
        assertEquals(CardExtractionMode.KNOWLEDGE, reopenedState.selectedMode)

        // Attempting to change extraction mode while locked is ignored
        viewModel.selectMode(CardExtractionMode.CORE)
        assertEquals(CardExtractionMode.KNOWLEDGE, viewModel.uiState.value.selectedMode)

        // Selecting all or toggling completed chapter 0 never re-selects completed sections
        viewModel.selectAllSections(true)
        viewModel.toggleSectionSelection(0)
        assertEquals(setOf(1), viewModel.uiState.value.selectedSectionIndices)

        // Completing remaining chapter 1 appends to the original deck and transitions article to GENERATED
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "スコラ学", description = "中世の神学・哲学体系"),
        )
        viewModel.generateSelectedSections()
        advanceUntilIdle()
        viewModel.saveSelectedCards()
        advanceUntilIdle()

        val finishedArticle = fakeArticleRepository.getAllArticles().first().single()
        assertEquals(ArticleStatus.GENERATED, finishedArticle.status)
        assertEquals(setOf(0, 1), finishedArticle.completedSectionIndices)
        // Still only 1 deck; second card appended to original deck with incremented orderIndex
        assertEquals(1, fakeWordsRepository.decksList.size)
        assertEquals(2, fakeWordsRepository.cardsList.size)
        assertTrue(fakeWordsRepository.cardsList.all { it.deckId == firstDeck.id })
        assertEquals(listOf(0, 1), fakeWordsRepository.cardsList.map { it.orderIndex })
    }

    @Test
    fun generateSelectedSections_whenPartialFailureOccurs_offersPartialRecovery() = runTest {
        val subject = Subject(id = "sub-partial", name = "人文学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        fakeGeminiApiClient.stubbedPartialError = com.aidomari.app.core.ai.PartialCardGenerationException(
            partialCards = listOf(
                GeneratedCardProposal(term = "スコラ学", description = "中世の神学・哲学体系"),
            ),
            cause = IllegalStateException("日次クォータ上限"),
            completedSectionIndices = setOf(0),
        )
        val chapterBody = "人文学の系譜に関する詳細な本文です。".repeat(280)
        val content = """
            ## 第01章
            $chapterBody

            ## 第02章
            $chapterBody
        """.trimIndent()
        val article = SourceArticle(
            id = "book-partial",
            url = "https://example.com/book",
            domain = "example.com",
            title = "人文学概論",
            extractedText = content,
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.onRequestGenerate(article)
        // All chapters are selected by default
        assertEquals(setOf(0, 1), viewModel.uiState.value.selectedSectionIndices)
        viewModel.selectSubject("sub-partial")
        viewModel.updateNewDeckName("人文学概論")
        viewModel.generateSelectedSections()
        advanceUntilIdle()

        val stateAfterFailure = viewModel.uiState.value
        assertEquals(article, stateAfterFailure.partialRecoveryArticle)
        assertEquals(1, stateAfterFailure.partialRecoveredCards.size)
        assertEquals("スコラ学", stateAfterFailure.partialRecoveredCards.single().term)
        assertEquals(setOf(0), stateAfterFailure.partialRecoveredCompletedSectionIndices)

        viewModel.openPartialRecoveredCards()
        val stateInReview = viewModel.uiState.value
        assertEquals(null, stateInReview.partialRecoveryArticle)
        assertEquals(article, stateInReview.reviewArticle)
        assertEquals(1, stateInReview.candidateCards.size)
        assertEquals("スコラ学", stateInReview.candidateCards.single().term)
        assertEquals(setOf(0), stateInReview.pendingCompletedSectionIndices)
        // Deck name must not have "(途中保存)" suffix
        assertEquals("人文学概論", stateInReview.newDeckName)

        // Saving partial recovery cards keeps article PENDING and records completed chapter 0 + targetDeckId
        viewModel.saveSelectedCards()
        advanceUntilIdle()

        val savedArticle = fakeArticleRepository.getAllArticles().first().single()
        assertEquals(ArticleStatus.PENDING, savedArticle.status)
        assertEquals(setOf(0), savedArticle.completedSectionIndices)
        assertEquals(fakeWordsRepository.decksList.single().id, savedArticle.targetDeckId)

        // Next time user opens setup dialog, chapter 0 is hidden and chapter 1 is checked with locked deck
        viewModel.onRequestGenerate(savedArticle)
        advanceUntilIdle()
        assertEquals(setOf(0), viewModel.uiState.value.completedSectionIndicesInPicker)
        assertEquals(listOf(1), viewModel.uiState.value.visibleSectionsInPicker.map { it.index })
        assertEquals(setOf(1), viewModel.uiState.value.selectedSectionIndices)
        assertEquals(savedArticle.targetDeckId, viewModel.uiState.value.lockedTargetDeckId)
    }

    @Test
    fun cancelGeneration_withPartialCardsCompleted_offersPartialRecovery() = runTest {
        val subject = Subject(id = "sub-cancel", name = "人文学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        val completedCard = GeneratedCardProposal(term = "自由七科", description = "中世大学の基本教養科目")
        fakeGeminiApiClient.customSectionHandler = { _, _, onProgress ->
            onProgress(
                com.aidomari.app.core.ai.GenerationProgress.GeneratingThemeCards(
                    currentThemeIndex = 2,
                    totalThemes = 3,
                    currentThemeName = "第02章",
                    generatedCardsSoFar = 1,
                    partialCards = listOf(completedCard),
                ),
            )
            onProgress(
                com.aidomari.app.core.ai.GenerationProgress.WaitingForRateLimit(
                    waitSeconds = 12,
                    attempt = 1,
                    maxAttempts = 3,
                ),
            )
            kotlinx.coroutines.awaitCancellation()
        }
        val chapterBody = "人文学の系譜に関する詳細な本文です。".repeat(280)
        val article = SourceArticle(
            id = "book-cancel",
            url = "https://example.com/book",
            domain = "example.com",
            title = "人文学概論",
            extractedText = "## 第01章\n$chapterBody\n\n## 第02章\n$chapterBody",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.onRequestGenerate(article)
        viewModel.selectSubject("sub-cancel")
        viewModel.updateNewDeckName("人文学概論")
        viewModel.generateSelectedSections()
        testScheduler.runCurrent()

        val waitingState = viewModel.uiState.value
        assertTrue(waitingState.isGenerating)
        assertTrue(waitingState.generationProgressMessage?.contains("12秒待機中") == true)

        viewModel.cancelGeneration()
        advanceUntilIdle()

        val afterCancel = viewModel.uiState.value
        assertFalse(afterCancel.isGenerating)
        assertEquals(article, afterCancel.partialRecoveryArticle)
        assertEquals(listOf(completedCard), afterCancel.partialRecoveredCards)
        assertEquals(1, fakeNotificationController.cancelledCount)
    }

    @Test
    fun generateCards_whenSeparateGeminiPreferencesInstanceUpdatesKey_usesLatestKeyAndModel() = runTest {
        geminiPreferences.updateConfig(
            com.aidomari.app.core.ai.GeminiConfig(
                apiKey = "old_key",
                modelName = "gemini-3.8-flash",
            ),
        )
        fakeGeminiApiClient.stubbedProposals = listOf(
            GeneratedCardProposal(term = "概念", description = "テスト定義"),
        )
        val article = SourceArticle(
            id = "art-sync",
            url = "https://example.com/sync",
            domain = "example.com",
            title = "同期テスト記事",
            extractedText = "テスト本文",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        viewModel.generateCards(article)
        advanceUntilIdle()
        assertEquals("old_key", fakeGeminiApiClient.lastApiKey)
        assertEquals("gemini-3.8-flash", fakeGeminiApiClient.lastModel)

        viewModel.closeReview()

        // Simulate another screen saving via a separate GeminiPreferences instance
        val settingsInstance = GeminiPreferences(ApplicationProvider.getApplicationContext())
        settingsInstance.updateConfig(
            com.aidomari.app.core.ai.GeminiConfig(
                apiKey = "new_key",
                modelName = "gemini-3.5-flash-lite",
            ),
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isGeminiConfigured)

        viewModel.generateCards(article)
        advanceUntilIdle()
        assertEquals("new_key", fakeGeminiApiClient.lastApiKey)
        assertEquals("gemini-3.5-flash-lite", fakeGeminiApiClient.lastModel)
    }

    @Test
    fun importFileBytes_markdownWithChapters_ingestsAndOpensSectionPicker() = runTest {
        geminiPreferences.updateConfig(
            com.aidomari.app.core.ai.GeminiConfig(
                apiKey = "test_key",
                modelName = "gemini-3.5-flash-lite",
            ),
        )
        val longBody = "哲学的考察を重ねて概念の輪郭を明らかにする。".repeat(300)
        val mdBytes = """
            # 第一部 存在論
            $longBody

            # 第二部 倫理学
            $longBody
        """.trimIndent().toByteArray(Charsets.UTF_8)

        viewModel.importFileBytes(
            bytes = mdBytes,
            fileName = "philosophy.md",
            mimeType = "text/markdown",
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(1, state.articles.size)
        assertEquals("第一部 存在論", state.articles.first().title)
        assertEquals(2, state.availableSections.size)
        assertEquals(state.articles.first(), state.sectionPickerArticle)
    }

    @Test
    fun importFileBytes_binaryBytes_setsErrorMessage() = runTest {
        viewModel.importFileBytes(
            bytes = "%PDF-1.7\n\u0000".toByteArray(Charsets.ISO_8859_1),
            fileName = "doc.pdf",
            mimeType = "application/pdf",
        )
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.errorMessage?.contains("Markdown・HTML") == true)
        assertEquals(0, viewModel.uiState.value.articles.size)
    }

    @Test
    fun generateCards_failureAndPartialFailure_recordsDetailedNotices() = runTest {
        val noticeStore = com.aidomari.app.core.notice.FileAppNoticeStore()
        val digestVm = BrowsingDigestViewModel(
            sourceArticleRepository = fakeArticleRepository,
            wordsRepository = fakeWordsRepository,
            geminiApiClient = fakeGeminiApiClient,
            geminiPreferences = geminiPreferences,
            notificationController = fakeNotificationController,
            appNoticeStore = noticeStore,
        )
        geminiPreferences.updateConfig(
            com.aidomari.app.core.ai.GeminiConfig(
                apiKey = "test_key",
                modelName = "gemini-3.5-flash-lite",
            ),
        )
        val article = SourceArticle(
            id = "art-fail-notice",
            url = "https://example.com/long",
            domain = "example.com",
            title = "テスト文献",
            extractedText = "本文",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        fakeGeminiApiClient.shouldFail = true
        digestVm.generateCards(article)
        advanceUntilIdle()

        assertEquals(1, noticeStore.notices.value.size)
        val errNotice = noticeStore.notices.value.first()
        assertEquals(com.aidomari.app.core.notice.NoticeSeverity.ERROR, errNotice.severity)
        assertEquals("カードを作成できませんでした", errNotice.title)
        assertTrue(errNotice.detailText?.contains("原因:") == true)
        assertTrue(errNotice.detailText?.contains("Gemini API error") == true)
        assertTrue(errNotice.detailText?.contains("gemini-3.5-flash-lite") == true)
        assertTrue(errNotice.detailText?.contains("抽出モード: スマート") == true)
        assertFalse(errNotice.detailText?.contains("状態:") == true)

        fakeGeminiApiClient.shouldFail = false
        fakeGeminiApiClient.stubbedPartialError = com.aidomari.app.core.ai.PartialCardGenerationException(
            partialCards = listOf(GeneratedCardProposal("単語A", "説明A")),
            cause = IllegalStateException("HTTP 503 Unavailable at chapter 2"),
        )
        digestVm.generateCards(article)
        advanceUntilIdle()

        assertEquals(2, noticeStore.notices.value.size)
        val partialNotice = noticeStore.notices.value.first()
        assertEquals(com.aidomari.app.core.notice.NoticeSeverity.WARNING, partialNotice.severity)
        assertTrue(partialNotice.title.contains("1枚を保持"))
        assertTrue(partialNotice.detailText?.contains("HTTP 503 Unavailable at chapter 2") == true)
        assertTrue(partialNotice.detailText?.contains("途中まで保持できたカード: 1枚") == true)
    }

    @Test
    fun persistedDraft_restoresPartialCardsAndResumesRemainingSectionsAfterProcessRestart() = runTest {
        val subject = Subject(id = "sub-resume", name = "人文学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.updateConfig(
            com.aidomari.app.core.ai.GeminiConfig(
                apiKey = "test_key",
                modelName = "gemini-3-flash-preview",
            ),
        )
        val draftStore = com.aidomari.app.core.ai.FileCardGenerationDraftStore()
        val chapterBody = "人文学の系譜に関する詳細な本文です。".repeat(280)
        val content = """
            ## 第01章 古代の教養
            $chapterBody

            ## 第02章 中世の学問
            $chapterBody
        """.trimIndent()
        val article = SourceArticle(
            id = "book-crash-recovery",
            url = "https://example.com/book-crash",
            domain = "example.com",
            title = "人文学概論",
            extractedText = content,
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(article))

        // First session: ch1 succeeds and checkpoints to draftStore, then process dies mid-ch2
        val firstVm = BrowsingDigestViewModel(
            sourceArticleRepository = fakeArticleRepository,
            wordsRepository = fakeWordsRepository,
            geminiApiClient = fakeGeminiApiClient,
            geminiPreferences = geminiPreferences,
            notificationController = fakeNotificationController,
            draftStore = draftStore,
        )
        val ch1Card = GeneratedCardProposal(term = "パイデイア", description = "古代ギリシャの教養理念")
        fakeGeminiApiClient.customSectionHandler = { _, _, onProgress ->
            onProgress(
                com.aidomari.app.core.ai.GenerationProgress.GeneratingThemeCards(
                    currentThemeIndex = 2,
                    totalThemes = 2,
                    currentThemeName = "第02章 中世の学問",
                    generatedCardsSoFar = 1,
                    partialCards = listOf(ch1Card),
                    completedSectionIndices = setOf(0),
                ),
            )
            kotlinx.coroutines.awaitCancellation()
        }
        firstVm.onRequestGenerate(article)
        firstVm.selectSubject("sub-resume")
        firstVm.updateNewDeckName("人文学概論マスター")
        firstVm.generateSelectedSections()
        advanceUntilIdle()

        // Verify checkpoint persisted before process death including chosen destination
        val persisted = draftStore.loadDraft()
        assertEquals("book-crash-recovery", persisted?.articleId)
        assertEquals(setOf(0), persisted?.completedSectionIndices)
        assertEquals(1, persisted?.cards?.size)
        assertEquals("sub-resume", persisted?.targetSubjectId)
        assertEquals("人文学概論マスター", persisted?.defaultDeckName)

        // Second session (after reboot): new ViewModel automatically restores recovery prompt and destination
        fakeGeminiApiClient.customSectionHandler = null
        val rebootedVm = BrowsingDigestViewModel(
            sourceArticleRepository = fakeArticleRepository,
            wordsRepository = fakeWordsRepository,
            geminiApiClient = fakeGeminiApiClient,
            geminiPreferences = geminiPreferences,
            notificationController = fakeNotificationController,
            draftStore = draftStore,
        )
        advanceUntilIdle()

        val restoredState = rebootedVm.uiState.value
        assertEquals(article, restoredState.partialRecoveryArticle)
        assertEquals(1, restoredState.partialRecoveredCards.size)
        assertEquals("パイデイア", restoredState.partialRecoveredCards.single().term)
        assertEquals(setOf(0), restoredState.partialRecoveredCompletedSectionIndices)
        assertEquals("sub-resume", restoredState.selectedSubjectId)
        assertEquals("人文学概論マスター", restoredState.newDeckName)

        // Save restored cards without re-selecting subject -> chapter 0 marked completed, draft cleared, deck locked next time
        rebootedVm.openPartialRecoveredCards()
        assertEquals("人文学概論マスター", rebootedVm.uiState.value.newDeckName)
        rebootedVm.saveSelectedCards()
        advanceUntilIdle()

        assertEquals(null, draftStore.loadDraft())
        val updatedArticle = fakeArticleRepository.getAllArticles().first().single()
        assertEquals(ArticleStatus.PENDING, updatedArticle.status)
        assertEquals(setOf(0), updatedArticle.completedSectionIndices)
        val savedDeck = fakeWordsRepository.decksList.single()
        assertEquals("人文学概論マスター", savedDeck.name)
        assertEquals(savedDeck.id, updatedArticle.targetDeckId)

        rebootedVm.onRequestGenerate(updatedArticle)
        advanceUntilIdle()
        assertEquals(setOf(0), rebootedVm.uiState.value.completedSectionIndicesInPicker)
        assertEquals(listOf(1), rebootedVm.uiState.value.visibleSectionsInPicker.map { it.index })
        assertEquals(setOf(1), rebootedVm.uiState.value.selectedSectionIndices)
        assertEquals(savedDeck.id, rebootedVm.uiState.value.lockedTargetDeckId)
    }

    @Test
    fun resumeWhenOriginalDeckDeleted_fallsBackToNewDestinationSelection() = runTest {
        val subject = Subject(id = "sub-fallback", name = "歴史", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        val chapterBody = "歴史的経緯と時代背景を詳述する本文です。".repeat(280)
        val article = SourceArticle(
            id = "book-deleted-deck",
            url = "https://example.com/history",
            domain = "example.com",
            title = "日本史概論",
            extractedText = "## 第01章\n$chapterBody\n\n## 第02章\n$chapterBody",
            status = ArticleStatus.PENDING,
            completedSectionIndices = setOf(0),
            targetDeckId = "deleted-deck-id",
        )
        fakeArticleRepository.setArticles(listOf(article))
        advanceUntilIdle()

        viewModel.onRequestGenerate(article)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        // Original deck does not exist -> falls back to unlocked selection with subject unselected
        assertEquals(null, state.lockedTargetDeckId)
        assertEquals(null, state.selectedSubjectId)
        // Completed chapter 0 is still hidden
        assertEquals(listOf(1), state.visibleSectionsInPicker.map { it.index })
        assertEquals(setOf(1), state.selectedSectionIndices)
    }

    @Test
    fun cancelGeneration_singleSectionArticle_cancelsNotificationAndMarksGeneratedAfterSave() = runTest {
        val subject = Subject(id = "sub-single-cancel", name = "哲学", ttsLanguage = "ja")
        fakeWordsRepository.saveSubject(subject)
        geminiPreferences.setApiKey("valid_api_key")
        val partialCard = GeneratedCardProposal(term = "エポケー", description = "判断停止")
        fakeGeminiApiClient.customArticleHandler = { onProgress ->
            onProgress(
                com.aidomari.app.core.ai.GenerationProgress.GeneratingThemeCards(
                    currentThemeIndex = 1,
                    totalThemes = 2,
                    currentThemeName = "前半",
                    generatedCardsSoFar = 1,
                    partialCards = listOf(partialCard),
                ),
            )
            kotlinx.coroutines.awaitCancellation()
        }
        val shortArticle = SourceArticle(
            id = "short-cancel",
            url = "https://example.com/short-cancel",
            domain = "example.com",
            title = "現象学短編",
            extractedText = "フッサールの判断停止についての短い解説。",
            status = ArticleStatus.PENDING,
        )
        fakeArticleRepository.setArticles(listOf(shortArticle))
        advanceUntilIdle()

        viewModel.onRequestGenerate(shortArticle)
        viewModel.selectSubject(subject.id)
        viewModel.updateNewDeckName("現象学")
        viewModel.generateSelectedSections()
        testScheduler.runCurrent()

        assertTrue(viewModel.uiState.value.isGenerating)
        viewModel.cancelGeneration()
        advanceUntilIdle()

        assertEquals(1, fakeNotificationController.cancelledCount)
        assertEquals(shortArticle, viewModel.uiState.value.partialRecoveryArticle)
        assertFalse(viewModel.uiState.value.isPartialSectionGeneration)

        viewModel.openPartialRecoveredCards()
        assertFalse(viewModel.uiState.value.isPartialSectionGeneration)

        viewModel.saveSelectedCards()
        advanceUntilIdle()

        val savedArticle = fakeArticleRepository.getAllArticles().first().single()
        assertEquals(ArticleStatus.GENERATED, savedArticle.status)
        assertEquals(1, savedArticle.generatedCardCount)
        assertFalse(viewModel.uiState.value.successMessage?.contains("残りのセクション向け") == true)
    }

    @Test
    fun archivedSubjectsExcluded_deletedLockedDeckCleared_andSelectSubjectPreservesDeckName() = runTest {
        val active = Subject(id = "sub-active", name = "アクティブ", ttsLanguage = "ja", isArchived = false)
        val other = Subject(id = "sub-other", name = "第二科目", ttsLanguage = "ja", isArchived = false)
        val archived = Subject(id = "sub-archived", name = "アーカイブ済み", ttsLanguage = "ja", isArchived = true)
        val targetDeck = Deck(id = "deck-locked", subjectId = active.id, name = "ロック対象")
        fakeWordsRepository.saveSubject(active)
        fakeWordsRepository.saveSubject(other)
        fakeWordsRepository.saveSubject(archived)
        fakeWordsRepository.saveDeck(targetDeck)
        geminiPreferences.setApiKey("valid_api_key")

        val article = SourceArticle(
            id = "art-lock-sync",
            url = "https://example.com/lock-sync",
            domain = "example.com",
            title = "同期確認",
            extractedText = "## 章1\n${"本文".repeat(280)}\n\n## 章2\n${"本文".repeat(280)}",
            status = ArticleStatus.PENDING,
            completedSectionIndices = setOf(0),
            targetDeckId = targetDeck.id,
        )
        fakeArticleRepository.setArticles(listOf(article))
        advanceUntilIdle()

        // Archived subject must not appear in digest subject selector list
        assertEquals(listOf("sub-active", "sub-other"), viewModel.uiState.value.subjects.map { it.id })

        // Manually typed deck name must survive switching subjects
        viewModel.updateNewDeckName("ユーザー入力デッキ名")
        viewModel.selectSubject(active.id)
        viewModel.selectSubject(other.id)
        assertEquals("ユーザー入力デッキ名", viewModel.uiState.value.newDeckName)

        // When locked deck is deleted externally and repository re-emits, lock state clears cleanly
        viewModel.onRequestGenerate(article)
        advanceUntilIdle()
        assertEquals(targetDeck.id, viewModel.uiState.value.lockedTargetDeckId)
        fakeWordsRepository.deleteDeck(targetDeck.id)
        fakeArticleRepository.setArticles(listOf(article.copy(title = "同期確認（更新）")))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.lockedTargetDeckId)
        assertNull(viewModel.uiState.value.lockedTargetDeckName)
    }
}

// === Fakes ===

private class FakeSourceArticleRepository : SourceArticleRepository {
    private val articlesList = mutableListOf<SourceArticle>()
    private val articlesFlow = MutableStateFlow<List<SourceArticle>>(emptyList())

    fun setArticles(articles: List<SourceArticle>) {
        articlesList.clear()
        articlesList.addAll(articles)
        articlesFlow.value = articlesList.toList()
    }

    override fun getPendingArticles(): Flow<List<SourceArticle>> =
        MutableStateFlow(articlesList.filter { it.status == ArticleStatus.PENDING })

    override fun getAllArticles(): Flow<List<SourceArticle>> = articlesFlow.asStateFlow()

    override suspend fun getPendingArticlesSync(): List<SourceArticle> =
        articlesList.filter { it.status == ArticleStatus.PENDING }

    override suspend fun getArticleById(id: String): SourceArticle? =
        articlesList.find { it.id == id }

    override suspend fun ingestArticle(url: String, title: String, content: String): Result<SourceArticle> {
        val article = SourceArticle(id = UUID.randomUUID().toString(), url = url, domain = "example.com", title = title, extractedText = content)
        articlesList.add(article)
        articlesFlow.value = articlesList.toList()
        return Result.success(article)
    }

    override suspend fun updateArticleStatus(id: String, status: ArticleStatus, cardCount: Int) {
        val index = articlesList.indexOfFirst { it.id == id }
        if (index != -1) {
            val old = articlesList[index]
            articlesList[index] = old.copy(status = status, generatedCardCount = cardCount)
            articlesFlow.value = articlesList.toList()
        }
    }

    override suspend fun updateCompletedSectionIndices(
        id: String,
        completedSectionIndices: Set<Int>,
        status: ArticleStatus,
        cardCount: Int,
        targetDeckId: String?,
        extractionMode: CardExtractionMode?,
    ) {
        val index = articlesList.indexOfFirst { it.id == id }
        if (index != -1) {
            val old = articlesList[index]
            articlesList[index] = old.copy(
                completedSectionIndices = completedSectionIndices,
                status = status,
                generatedCardCount = cardCount,
                targetDeckId = targetDeckId ?: old.targetDeckId,
                extractionMode = extractionMode ?: old.extractionMode,
            )
            articlesFlow.value = articlesList.toList()
        }
    }

    override suspend fun deleteArticle(id: String) {
        articlesList.removeIf { it.id == id }
        articlesFlow.value = articlesList.toList()
    }

    override suspend fun cleanupOldArticles(textRetentionDays: Int, pendingRetentionDays: Int): com.aidomari.app.domain.repository.CleanupResult = com.aidomari.app.domain.repository.CleanupResult()
}

private class FakeWordsRepository : WordsRepository {
    val subjectsList = mutableListOf<Subject>()
    val decksList = mutableListOf<Deck>()
    val cardsList = mutableListOf<Card>()

    private val subjectsFlow = MutableStateFlow<List<Subject>>(emptyList())

    override fun getAllSubjects(): Flow<List<Subject>> = subjectsFlow.asStateFlow()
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
        MutableStateFlow(decksList.filter { it.subjectId == subjectId })
    override suspend fun getDeckById(deckId: String): Deck? = decksList.find { it.id == deckId }
    override suspend fun saveDeck(deck: Deck) {
        decksList.add(deck)
    }
    override suspend fun deleteDeck(deckId: String) {
        decksList.removeIf { it.id == deckId }
    }

    override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
        MutableStateFlow(cardsList.filter { it.deckId == deckId })
    override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
        cardsList.filter { it.deckId == deckId }
    override suspend fun getCardById(cardId: String): Card? = cardsList.find { it.id == cardId }
    override suspend fun saveCard(card: Card) {
        cardsList.add(card)
    }
    override suspend fun saveCards(newCards: List<Card>) {
        cardsList.addAll(newCards)
    }
    override suspend fun deleteCard(cardId: String) {
        cardsList.removeIf { it.id == cardId }
    }
    override suspend fun setBookmark(
        cardId: String,
        isBookmarked: Boolean,
        bookmarkedDirection: StudyDirection?,
    ) {}

    override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> = MutableStateFlow(emptyList())
    override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()
    override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null
    override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cardsList
    override suspend fun getSession(deckId: String, studyDirection: StudyDirection): StudySession? = null
    override fun getSessionFlow(deckId: String, studyDirection: StudyDirection): Flow<StudySession?> = MutableStateFlow(null)
    override suspend fun saveSession(session: StudySession) {}
    override suspend fun deleteSession(deckId: String, studyDirection: StudyDirection?) {}
}

private class FakeGeminiApiClient : GeminiApiClient {
    var stubbedProposals: List<GeneratedCardProposal> = emptyList()
    var lastMode: CardExtractionMode? = null
    var lastApiKey: String? = null
    var lastModel: String? = null
    var lastGeneratedSections: List<com.aidomari.app.core.ai.ArticleSection>? = null
    var shouldFail: Boolean = false
    var stubbedPartialError: com.aidomari.app.core.ai.PartialCardGenerationException? = null
    var onProgressInvoked: (() -> Unit)? = null
    var customSectionHandler: (
        suspend (
            sections: List<com.aidomari.app.core.ai.ArticleSection>,
            mode: CardExtractionMode,
            onProgress: (com.aidomari.app.core.ai.GenerationProgress) -> Unit,
        ) -> Result<List<GeneratedCardProposal>>
    )? = null
    var customArticleHandler: (
        suspend (
            onProgress: (com.aidomari.app.core.ai.GenerationProgress) -> Unit,
        ) -> Result<List<GeneratedCardProposal>>
    )? = null

    override suspend fun testConnection(apiKey: String, model: String): Result<Boolean> = Result.success(true)

    override suspend fun fetchAvailableModels(apiKey: String): Result<List<String>> =
        Result.success(listOf("gemini-3.8-flash", "gemini-2.5-flash"))

    override suspend fun extractThemes(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        mode: CardExtractionMode,
    ): Result<List<String>> = Result.success(listOf("主要テーマ"))

    override suspend fun generateCardsForTheme(
        title: String,
        url: String,
        content: String,
        theme: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        otherThemes: List<String>,
        alreadyExtractedTerms: List<String>,
    ): Result<List<GeneratedCardProposal>> = Result.success(stubbedProposals)

    override suspend fun generateCardsFromArticle(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        onProgress: (com.aidomari.app.core.ai.GenerationProgress) -> Unit,
    ): Result<List<GeneratedCardProposal>> {
        lastMode = mode
        lastApiKey = apiKey
        lastModel = model
        customArticleHandler?.let { return it(onProgress) }
        stubbedPartialError?.let { return Result.failure(it) }
        if (shouldFail) {
            return Result.failure(RuntimeException("Gemini API error"))
        }
        onProgress(com.aidomari.app.core.ai.GenerationProgress.AnalyzingThemes())
        onProgress(com.aidomari.app.core.ai.GenerationProgress.GeneratingThemeCards(1, 1, "主要テーマ", 0))
        onProgressInvoked?.invoke()
        onProgress(com.aidomari.app.core.ai.GenerationProgress.Deduplicating(stubbedProposals.size))
        return Result.success(stubbedProposals)
    }

    override suspend fun generateCardsFromSections(
        title: String,
        url: String,
        sections: List<com.aidomari.app.core.ai.ArticleSection>,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        onProgress: (com.aidomari.app.core.ai.GenerationProgress) -> Unit,
    ): Result<List<GeneratedCardProposal>> {
        lastMode = mode
        lastApiKey = apiKey
        lastModel = model
        lastGeneratedSections = sections
        customSectionHandler?.let { return it(sections, mode, onProgress) }
        stubbedPartialError?.let { return Result.failure(it) }
        if (shouldFail) {
            return Result.failure(RuntimeException("Gemini API error"))
        }
        onProgress(
            com.aidomari.app.core.ai.GenerationProgress.GeneratingThemeCards(
                currentThemeIndex = 1,
                totalThemes = sections.size,
                currentThemeName = sections.firstOrNull()?.title.orEmpty(),
                generatedCardsSoFar = 0,
            ),
        )
        onProgressInvoked?.invoke()
        onProgress(com.aidomari.app.core.ai.GenerationProgress.Deduplicating(stubbedProposals.size))
        return Result.success(stubbedProposals)
    }
}

private class FakeCardGenerationNotificationController : com.aidomari.app.core.ai.CardGenerationNotificationController {
    val startedTitles = mutableListOf<String>()
    val progressUpdates = mutableListOf<Triple<String, String, Float>>()
    val completedEvents = mutableListOf<Pair<String, Int>>()
    val failedEvents = mutableListOf<Pair<String, String>>()
    var cancelledCount = 0
    var clearedCount = 0

    override fun onGenerationStarted(articleTitle: String) {
        startedTitles.add(articleTitle)
    }

    override fun onGenerationProgress(articleTitle: String, message: String, fraction: Float) {
        progressUpdates.add(Triple(articleTitle, message, fraction))
    }

    override fun onGenerationCompleted(articleTitle: String, cardCount: Int) {
        completedEvents.add(Pair(articleTitle, cardCount))
    }

    override fun onGenerationFailed(articleTitle: String, errorMessage: String) {
        failedEvents.add(Pair(articleTitle, errorMessage))
    }

    override fun onGenerationCancelled() {
        cancelledCount++
    }

    override fun clearCompletionNotification() {
        clearedCount++
    }
}
