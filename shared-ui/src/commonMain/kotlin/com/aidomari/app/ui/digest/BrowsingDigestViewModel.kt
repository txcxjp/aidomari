package com.aidomari.app.ui.digest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.ai.ArticleSection
import com.aidomari.app.core.ai.ArticleSectionParser
import com.aidomari.app.core.ai.CardGenerationDraft
import com.aidomari.app.core.ai.CardGenerationDraftStore
import com.aidomari.app.core.ai.CardGenerationNotificationController
import com.aidomari.app.core.ai.GeminiApiClient
import com.aidomari.app.core.ai.GeminiConfigStore
import com.aidomari.app.core.ai.GenerationProgress
import com.aidomari.app.core.ai.PartialCardGenerationException
import com.aidomari.app.core.notice.AppNoticeStore
import com.aidomari.app.core.notice.NoticeAction
import com.aidomari.app.core.notice.NoticeCategory
import com.aidomari.app.core.notice.NoticeSeverity
import com.aidomari.app.core.share.ShareFileContentParser
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

class BrowsingDigestViewModel(
    private val sourceArticleRepository: SourceArticleRepository,
    private val wordsRepository: WordsRepository,
    private val geminiApiClient: GeminiApiClient,
    private val geminiPreferences: GeminiConfigStore,
    private val notificationController: CardGenerationNotificationController? = null,
    private val appNoticeStore: AppNoticeStore? = null,
    private val draftStore: CardGenerationDraftStore? = null,
) : ViewModel() {

    private data class ActiveGenerationContext(
        val articleTitle: String,
        val modelName: String,
        val mode: CardExtractionMode,
        val targetSectionsCount: Int,
        var currentStepIndex: Int = 0,
        var totalSteps: Int = 0,
        var currentStepName: String? = null,
    )

    private val _uiState = MutableStateFlow(BrowsingDigestUiState())
    val uiState: StateFlow<BrowsingDigestUiState> = _uiState.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var latestPartialCards: List<GeneratedCardProposal> = emptyList()
    private var latestCompletedSectionIndices: Set<Int> = emptySet()
    private var activeGenerationContext: ActiveGenerationContext? = null
    private var hasAttemptedDraftRestore: Boolean = false

    init {
        // 記事一覧と科目を監視
        viewModelScope.launch {
            combine(
                sourceArticleRepository.getAllArticles(),
                wordsRepository.getAllSubjects(),
                geminiPreferences.config,
            ) { articles, subjects, geminiConfig ->
                Triple(articles, subjects, geminiConfig.isConfigured)
            }.collect { (articles, subjects, isConfigured) ->
                _uiState.update { current ->
                    current.copy(
                        articles = articles,
                        pendingCount = articles.count { it.status == ArticleStatus.PENDING },
                        subjects = subjects,
                        isGeminiConfigured = isConfigured,
                        selectedSubjectId = current.selectedSubjectId ?: subjects.firstOrNull()?.id,
                    )
                }
                maybeRestoreDraftFromStorage(articles)
            }
        }
    }

    private fun maybeRestoreDraftFromStorage(articles: List<SourceArticle>) {
        if (hasAttemptedDraftRestore || articles.isEmpty()) return
        val draft = draftStore?.loadDraft()
        hasAttemptedDraftRestore = true
        if (draft == null) return

        val matchedArticle = articles.firstOrNull { it.id == draft.articleId }
        if (matchedArticle == null) {
            draftStore?.clearDraft()
            return
        }
        val state = _uiState.value
        val canRestore = !state.isGenerating &&
            state.reviewArticle == null &&
            state.partialRecoveryArticle == null
        if (!canRestore) return

        _uiState.update { current ->
            current.copy(
                isPartialSectionGeneration = draft.isPartial,
                partialRecoveryArticle = matchedArticle,
                partialRecoveredCards = draft.cards,
                partialRecoveredCompletedSectionIndices = draft.completedSectionIndices,
                partialRecoveryErrorMessage = "前回の作成が途中で終了しました（完了済みの ${draft.cards.size} 枚を復元できます）",
            )
        }
    }

    fun selectSubject(subjectId: String) {
        _uiState.update { it.copy(selectedSubjectId = subjectId) }
    }

    fun createSubject(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val newSubject = Subject(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                ttsLanguage = "ja",
            )
            wordsRepository.saveSubject(newSubject)
            _uiState.update {
                it.copy(selectedSubjectId = newSubject.id)
            }
        }
    }

    fun selectMode(mode: CardExtractionMode) {
        _uiState.update { it.copy(selectedMode = mode) }
    }

    fun selectStudyDirection(direction: StudyDirection) {
        _uiState.update { it.copy(selectedStudyDirection = direction) }
    }

    fun updateNewDeckName(name: String) {
        _uiState.update { it.copy(newDeckName = name) }
    }

    fun onRequestGenerate(article: SourceArticle, mode: CardExtractionMode = _uiState.value.selectedMode) {
        if (_uiState.value.isGenerating) return
        val config = geminiPreferences.config.value
        if (!config.isConfigured) {
            _uiState.update {
                it.copy(errorMessage = "Gemini APIキーが設定されていません。右上の設定から登録してください。")
            }
            return
        }

        val sections = ArticleSectionParser.parse(article.title, article.extractedText)
        if (sections.size >= 2) {
            val validIndices = sections.map { it.index }.toSet()
            val completedIndices = article.completedSectionIndices.intersect(validIndices)
            val remainingNonFootnote = sections.filter { !it.isReferenceOrFootnote && it.index !in completedIndices }
            val remainingAny = sections.filter { it.index !in completedIndices }
            val defaultSelection = when {
                remainingNonFootnote.isNotEmpty() -> remainingNonFootnote.map { it.index }.toSet()
                remainingAny.isNotEmpty() -> remainingAny.map { it.index }.toSet()
                else -> emptySet()
            }
            _uiState.update {
                it.copy(
                    selectedMode = mode,
                    sectionPickerArticle = article,
                    availableSections = sections,
                    selectedSectionIndices = defaultSelection,
                    completedSectionIndicesInPicker = completedIndices,
                )
            }
        } else {
            generateCards(article, mode)
        }
    }

    fun toggleSectionSelection(sectionIndex: Int) {
        _uiState.update { state ->
            val updated = if (sectionIndex in state.selectedSectionIndices) {
                state.selectedSectionIndices - sectionIndex
            } else {
                state.selectedSectionIndices + sectionIndex
            }
            state.copy(selectedSectionIndices = updated)
        }
    }

    fun selectAllSections(select: Boolean) {
        _uiState.update { state ->
            val updated = if (select) {
                state.availableSections.map { it.index }.toSet()
            } else {
                emptySet()
            }
            state.copy(selectedSectionIndices = updated)
        }
    }

    fun selectRemainingSections() {
        _uiState.update { state ->
            val completed = state.completedSectionIndicesInPicker
            val remainingNonFootnote = state.availableSections.filter {
                !it.isReferenceOrFootnote && it.index !in completed
            }
            val remainingAny = state.availableSections.filter { it.index !in completed }
            val updated = when {
                remainingNonFootnote.isNotEmpty() -> remainingNonFootnote.map { it.index }.toSet()
                remainingAny.isNotEmpty() -> remainingAny.map { it.index }.toSet()
                else -> emptySet()
            }
            state.copy(selectedSectionIndices = updated)
        }
    }

    fun dismissSectionPicker() {
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
                completedSectionIndicesInPicker = emptySet(),
            )
        }
    }

    fun generateSelectedSections() {
        val state = _uiState.value
        val article = state.sectionPickerArticle ?: return
        val selectedSections = state.availableSections.filter { it.index in state.selectedSectionIndices }
        if (selectedSections.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "セクションが選択されていません") }
            return
        }
        val requiredIndices = state.availableSections
            .filter { !it.isReferenceOrFootnote }
            .map { it.index }
            .toSet()
            .ifEmpty { state.availableSections.map { it.index }.toSet() }
        val projectedCompleted = state.completedSectionIndicesInPicker + selectedSections.map { it.index }
        val isSubset = !requiredIndices.all { it in projectedCompleted }
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
                completedSectionIndicesInPicker = emptySet(),
            )
        }
        launchCardGeneration(
            article = article,
            mode = state.selectedMode,
            sections = selectedSections,
            isPartialSubset = isSubset,
        )
    }

    fun generateCards(article: SourceArticle, mode: CardExtractionMode = _uiState.value.selectedMode) {
        launchCardGeneration(
            article = article,
            mode = mode,
            sections = null,
            isPartialSubset = false,
        )
    }

    private fun launchCardGeneration(
        article: SourceArticle,
        mode: CardExtractionMode,
        sections: List<ArticleSection>?,
        isPartialSubset: Boolean,
    ) {
        if (_uiState.value.isGenerating) return
        val config = geminiPreferences.config.value
        if (!config.isConfigured) {
            _uiState.update {
                it.copy(errorMessage = "Gemini APIキーが設定されていません。右上の設定から登録してください。")
            }
            return
        }

        latestPartialCards = emptyList()
        latestCompletedSectionIndices = emptySet()
        draftStore?.clearDraft()
        val generationContext = ActiveGenerationContext(
            articleTitle = article.title.ifBlank { "無題の記事" },
            modelName = config.modelName,
            mode = mode,
            targetSectionsCount = sections?.size ?: 1,
        )
        activeGenerationContext = generationContext
        _uiState.update {
            it.copy(
                isGenerating = true,
                generatingArticleId = article.id,
                generationProgressMessage = "作成準備中...",
                generationProgressFraction = 0.05f,
                selectedMode = mode,
                isPartialSectionGeneration = isPartialSubset,
                pendingCompletedSectionIndices = emptySet(),
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveredCompletedSectionIndices = emptySet(),
                partialRecoveryErrorMessage = null,
                errorMessage = null,
            )
        }
        notificationController?.onGenerationStarted(article.title)

        activeGenerationJob = viewModelScope.launch {
            val progressCallback: (GenerationProgress) -> Unit = { progress ->
                val (message, fraction) = when (progress) {
                    is GenerationProgress.AnalyzingThemes -> Pair(progress.message, 0.15f)
                    is GenerationProgress.GeneratingThemeCards -> {
                        if (progress.partialCards.isNotEmpty()) {
                            latestPartialCards = progress.partialCards
                        }
                        if (progress.completedSectionIndices.isNotEmpty()) {
                            latestCompletedSectionIndices = progress.completedSectionIndices
                        }
                        if (latestPartialCards.isNotEmpty()) {
                            draftStore?.saveDraft(
                                CardGenerationDraft(
                                    articleId = article.id,
                                    articleTitle = generationContext.articleTitle,
                                    cards = latestPartialCards,
                                    completedSectionIndices = latestCompletedSectionIndices,
                                    isPartial = true,
                                ),
                            )
                        }
                        generationContext.currentStepIndex = progress.currentThemeIndex
                        generationContext.totalSteps = progress.totalThemes
                        generationContext.currentStepName = progress.currentThemeName
                        val base = 0.15f
                        val step = 0.75f / progress.totalThemes.coerceAtLeast(1)
                        val frac = (base + step * progress.currentThemeIndex).coerceIn(0.15f, 0.90f)
                        Pair(progress.displayMessage, frac)
                    }
                    is GenerationProgress.WaitingForRateLimit -> {
                        val currentFraction = _uiState.value.generationProgressFraction ?: 0.10f
                        Pair(progress.displayMessage, currentFraction)
                    }
                    is GenerationProgress.Deduplicating -> Pair(progress.displayMessage, 0.95f)
                }
                _uiState.update {
                    it.copy(
                        generationProgressMessage = message,
                        generationProgressFraction = fraction,
                    )
                }
                notificationController?.onGenerationProgress(article.title, message, fraction)
            }

            val result = if (sections != null) {
                geminiApiClient.generateCardsFromSections(
                    title = article.title,
                    url = article.url,
                    sections = sections,
                    apiKey = config.apiKey,
                    model = config.modelName,
                    temperature = config.temperature,
                    mode = mode,
                    onProgress = progressCallback,
                )
            } else {
                geminiApiClient.generateCardsFromArticle(
                    title = article.title,
                    url = article.url,
                    content = article.extractedText,
                    apiKey = config.apiKey,
                    model = config.modelName,
                    temperature = config.temperature,
                    mode = mode,
                    onProgress = progressCallback,
                )
            }

            result.fold(
                onSuccess = { proposals ->
                    latestPartialCards = emptyList()
                    latestCompletedSectionIndices = emptySet()
                    val completedSectionIndices = sections?.map { it.index }?.toSet().orEmpty()
                    val defaultDeckName = buildDefaultDeckName(article, sections, isPartialSubset)
                    if (proposals.isNotEmpty()) {
                        draftStore?.saveDraft(
                            CardGenerationDraft(
                                articleId = article.id,
                                articleTitle = generationContext.articleTitle,
                                cards = proposals,
                                completedSectionIndices = completedSectionIndices,
                                isPartial = isPartialSubset,
                                defaultDeckName = defaultDeckName,
                            ),
                        )
                    } else {
                        draftStore?.clearDraft()
                    }
                    presentReviewCandidates(
                        article = article,
                        proposals = proposals,
                        defaultDeckName = defaultDeckName,
                        completedSectionIndices = completedSectionIndices,
                    )
                    if (proposals.isNotEmpty()) {
                        notificationController?.onGenerationCompleted(article.title, proposals.size)
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.SUCCESS,
                            title = "カード作成が完了しました（${proposals.size}枚）",
                            summary = "「${generationContext.articleTitle}」から ${proposals.size} 枚のカード候補を作成しました。",
                            cardCount = proposals.size,
                        )
                    } else {
                        notificationController?.onGenerationFailed(article.title, "カード候補を作成できませんでした")
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.WARNING,
                            title = "カード候補を作成できませんでした",
                            summary = "「${generationContext.articleTitle}」から抽出できるカードが見つかりませんでした。",
                            cardCount = 0,
                        )
                    }
                },
                onFailure = { error ->
                    if (error is CancellationException) {
                        throw error
                    }
                    val errorMsg = error.localizedMessage ?: "不明なエラー"
                    val partialCards = (error as? PartialCardGenerationException)?.partialCards?.takeIf { it.isNotEmpty() }
                        ?: latestPartialCards.takeIf { it.isNotEmpty() }
                    val partialCompletedIndices = (error as? PartialCardGenerationException)
                        ?.completedSectionIndices
                        ?.takeIf { it.isNotEmpty() }
                        ?: latestCompletedSectionIndices
                    latestPartialCards = emptyList()
                    latestCompletedSectionIndices = emptySet()
                    if (partialCards != null) {
                        draftStore?.saveDraft(
                            CardGenerationDraft(
                                articleId = article.id,
                                articleTitle = generationContext.articleTitle,
                                cards = partialCards,
                                completedSectionIndices = partialCompletedIndices,
                                isPartial = true,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                isGenerating = false,
                                generatingArticleId = null,
                                generationProgressMessage = null,
                                generationProgressFraction = null,
                                isPartialSectionGeneration = true,
                                partialRecoveryArticle = article,
                                partialRecoveredCards = partialCards,
                                partialRecoveredCompletedSectionIndices = partialCompletedIndices,
                                partialRecoveryErrorMessage = errorMsg,
                            )
                        }
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.WARNING,
                            title = "カード作成が途中で止まりました（${partialCards.size}枚を保持）",
                            summary = "「${generationContext.articleTitle}」の作成中に中断されました（${summarizeNoticeError(errorMsg)}）",
                            cardCount = partialCards.size,
                            errorMessage = errorMsg,
                            isInterrupted = true,
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                isGenerating = false,
                                generatingArticleId = null,
                                generationProgressMessage = null,
                                generationProgressFraction = null,
                                isPartialSectionGeneration = false,
                                errorMessage = "カード作成に失敗しました: $errorMsg",
                            )
                        }
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.ERROR,
                            title = "カードを作成できませんでした",
                            summary = "「${generationContext.articleTitle}」の作成中にエラーが発生しました（${summarizeNoticeError(errorMsg)}）",
                            cardCount = 0,
                            errorMessage = errorMsg,
                            isInterrupted = true,
                        )
                    }
                    notificationController?.onGenerationFailed(article.title, errorMsg)
                },
            )
            activeGenerationJob = null
            activeGenerationContext = null
        }
    }

    fun cancelGeneration() {
        val state = _uiState.value
        if (!state.isGenerating) return
        val generationContext = activeGenerationContext
        activeGenerationContext = null
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        notificationController?.clearCompletionNotification()

        val recovered = latestPartialCards
        val recoveredSectionIndices = latestCompletedSectionIndices
        latestPartialCards = emptyList()
        latestCompletedSectionIndices = emptySet()
        val article = state.articles.firstOrNull { it.id == state.generatingArticleId }
        val displayTitle = generationContext?.articleTitle ?: article?.title?.ifBlank { "無題の記事" } ?: "無題の記事"
        if (recovered.isNotEmpty() && article != null) {
            draftStore?.saveDraft(
                CardGenerationDraft(
                    articleId = article.id,
                    articleTitle = displayTitle,
                    cards = recovered,
                    completedSectionIndices = recoveredSectionIndices,
                    isPartial = true,
                ),
            )
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    generatingArticleId = null,
                    generationProgressMessage = null,
                    generationProgressFraction = null,
                    isPartialSectionGeneration = true,
                    partialRecoveryArticle = article,
                    partialRecoveredCards = recovered,
                    partialRecoveredCompletedSectionIndices = recoveredSectionIndices,
                    partialRecoveryErrorMessage = "処理を中止しました（完了済みの ${recovered.size} 問を保持しています）",
                )
            }
            if (generationContext != null) {
                recordGenerationNotice(
                    context = generationContext,
                    severity = NoticeSeverity.WARNING,
                    title = "カード作成を中止しました（${recovered.size}枚を保持）",
                    summary = "「$displayTitle」の作成を途中で中止しました。",
                    cardCount = recovered.size,
                    isInterrupted = true,
                )
            }
        } else {
            draftStore?.clearDraft()
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    generatingArticleId = null,
                    generationProgressMessage = null,
                    generationProgressFraction = null,
                    isPartialSectionGeneration = false,
                    successMessage = "カード作成を中止しました",
                )
            }
            if (generationContext != null) {
                recordGenerationNotice(
                    context = generationContext,
                    severity = NoticeSeverity.INFO,
                    title = "カード作成を中止しました",
                    summary = "「$displayTitle」の作成を途中で中止しました。",
                    cardCount = 0,
                    isInterrupted = true,
                )
            }
        }
    }

    private fun recordGenerationNotice(
        context: ActiveGenerationContext,
        severity: NoticeSeverity,
        title: String,
        summary: String,
        cardCount: Int,
        errorMessage: String? = null,
        isInterrupted: Boolean = false,
    ) {
        appNoticeStore?.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = severity,
            title = title,
            summary = summary,
            detailText = buildGenerationDetail(
                context = context,
                cardCount = cardCount,
                errorMessage = errorMessage,
                isInterrupted = isInterrupted,
            ),
            action = NoticeAction.OpenBrowsingDigest,
        )
    }

    private fun summarizeNoticeError(errorMsg: String): String {
        val singleLine = errorMsg.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "不明なエラー"
        return if (singleLine.length > 80) singleLine.take(80) + "..." else singleLine
    }

    private fun buildGenerationDetail(
        context: ActiveGenerationContext,
        cardCount: Int,
        errorMessage: String? = null,
        isInterrupted: Boolean = false,
    ): String = buildList {
        if (!errorMessage.isNullOrBlank()) {
            add("原因:")
            add(errorMessage.trim())
            add("")
        }
        add("対象記事: ${context.articleTitle}")
        add("抽出モード: ${context.mode.label} / モデル: ${context.modelName}")
        if (context.totalSteps > 0) {
            val stepDetail = context.currentStepName?.let { "（$it）" }.orEmpty()
            val progressLabel = if (isInterrupted) "中断時の進捗" else "処理ステップ"
            add("$progressLabel: ${context.currentStepIndex}/${context.totalSteps}$stepDetail")
        } else if (context.targetSectionsCount > 1) {
            add("対象セクション数: ${context.targetSectionsCount}件")
        }
        if (cardCount > 0) {
            val countLabel = if (isInterrupted) "途中まで保持できたカード" else "作成されたカード候補"
            add("$countLabel: ${cardCount}枚")
        }
    }.joinToString("\n")

    fun openPartialRecoveredCards() {
        val state = _uiState.value
        val article = state.partialRecoveryArticle ?: return
        val recovered = state.partialRecoveredCards
        val recoveredSectionIndices = state.partialRecoveredCompletedSectionIndices
        if (recovered.isEmpty()) {
            dismissPartialRecovery()
            return
        }
        val defaultDeckName = article.title.take(20).trim().ifBlank { "閲覧記事デッキ" }
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveredCompletedSectionIndices = emptySet(),
                partialRecoveryErrorMessage = null,
                isPartialSectionGeneration = true,
            )
        }
        presentReviewCandidates(
            article = article,
            proposals = recovered,
            defaultDeckName = "$defaultDeckName (途中保存)",
            completedSectionIndices = recoveredSectionIndices,
        )
    }

    fun dismissPartialRecovery() {
        draftStore?.clearDraft()
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveredCompletedSectionIndices = emptySet(),
                partialRecoveryErrorMessage = null,
                isPartialSectionGeneration = false,
                pendingCompletedSectionIndices = emptySet(),
            )
        }
    }

    private fun presentReviewCandidates(
        article: SourceArticle,
        proposals: List<GeneratedCardProposal>,
        defaultDeckName: String,
        completedSectionIndices: Set<Int> = emptySet(),
    ) {
        val candidates = proposals.map { proposal ->
            CardCandidateItem(
                term = proposal.term,
                description = proposal.description,
                supplement = proposal.userSupplement.ifBlank {
                    "出典: ${proposal.sourceTitle}\n${proposal.sourceUrl}"
                },
                isSelected = true,
            )
        }
        _uiState.update {
            it.copy(
                isGenerating = false,
                generatingArticleId = null,
                generationProgressMessage = null,
                generationProgressFraction = null,
                reviewArticle = article,
                candidateCards = candidates,
                pendingCompletedSectionIndices = completedSectionIndices,
                newDeckName = defaultDeckName,
                selectedStudyDirection = StudyDirection.DESCRIPTION_TO_TERM,
                errorMessage = if (candidates.isEmpty()) "カード候補を作成できませんでした。本文が短すぎる可能性があります。" else null,
            )
        }
    }

    private fun buildDefaultDeckName(
        article: SourceArticle,
        sections: List<ArticleSection>?,
        isPartialSubset: Boolean,
    ): String {
        val baseTitle = article.title.trim().ifBlank { "閲覧記事デッキ" }
        return if (isPartialSubset && sections != null && sections.size == 1) {
            val sectionShort = sections.first().title.take(16).trim()
            "${baseTitle.take(14)}・$sectionShort".take(28)
        } else {
            baseTitle.take(24)
        }
    }

    fun toggleCardSelection(candidateId: String) {
        _uiState.update { state ->
            val updated = state.candidateCards.map {
                if (it.id == candidateId) it.copy(isSelected = !it.isSelected) else it
            }
            state.copy(candidateCards = updated)
        }
    }

    fun selectAllCandidates(select: Boolean) {
        _uiState.update { state ->
            val updated = state.candidateCards.map { it.copy(isSelected = select) }
            state.copy(candidateCards = updated)
        }
    }

    fun updateCandidate(candidateId: String, term: String, description: String, supplement: String) {
        _uiState.update { state ->
            val updated = state.candidateCards.map {
                if (it.id == candidateId) it.copy(term = term, description = description, supplement = supplement) else it
            }
            state.copy(candidateCards = updated)
        }
    }

    fun closeReview() {
        notificationController?.clearCompletionNotification()
        draftStore?.clearDraft()
        _uiState.update {
            it.copy(
                reviewArticle = null,
                candidateCards = emptyList(),
                isPartialSectionGeneration = false,
                pendingCompletedSectionIndices = emptySet(),
            )
        }
    }

    fun saveSelectedCards(createNewSubjectIfNone: Boolean = true) {
        val state = _uiState.value
        val article = state.reviewArticle ?: return
        val selectedCandidates = state.candidateCards.filter { it.isSelected && it.term.isNotBlank() && it.description.isNotBlank() }

        if (selectedCandidates.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "登録するカードが選択されていません") }
            return
        }

        viewModelScope.launch {
            try {
                // 1. 対象の Subject を特定または新規作成
                val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                var targetSubjectId = state.selectedSubjectId

                if (targetSubjectId == null && createNewSubjectIfNone) {
                    val newSubject = Subject(
                        id = UUID.randomUUID().toString(),
                        name = "Web閲覧学習 ($todayStr)",
                        ttsLanguage = "ja",
                    )
                    wordsRepository.saveSubject(newSubject)
                    targetSubjectId = newSubject.id
                }

                if (targetSubjectId == null) {
                    _uiState.update { it.copy(errorMessage = "登録先の科目がありません") }
                    return@launch
                }

                // 2. Deck を作成または特定
                val deckName = state.newDeckName.ifBlank {
                    article.title.take(24).ifBlank { "閲覧デッキ ($todayStr)" }
                }
                val deckId = UUID.randomUUID().toString()
                val deck = Deck(
                    id = deckId,
                    subjectId = targetSubjectId,
                    name = deckName,
                    splitSize = 50,
                    autoContinue = true,
                    studyDirection = state.selectedStudyDirection,
                )
                wordsRepository.saveDeck(deck)

                // 3. Card 群を作成して保存
                val now = System.currentTimeMillis()
                val cards = selectedCandidates.mapIndexed { index, candidate ->
                    Card(
                        id = UUID.randomUUID().toString(),
                        deckId = deckId,
                        term = candidate.term.trim(),
                        description = candidate.description.trim(),
                        userSupplement = candidate.supplement.trim(),
                        orderIndex = index,
                        createdAt = now,
                    )
                }
                wordsRepository.saveCards(cards)

                // 4. SourceArticle のステータスとセクション進捗を更新
                val latestArticle = sourceArticleRepository.getArticleById(article.id) ?: article
                val allSections = ArticleSectionParser.parse(latestArticle.title, latestArticle.extractedText)
                val completionMsg = if (allSections.size >= 2 && state.pendingCompletedSectionIndices.isNotEmpty()) {
                    val validIndices = allSections.map { it.index }.toSet()
                    val mergedCompleted = (latestArticle.completedSectionIndices + state.pendingCompletedSectionIndices)
                        .intersect(validIndices)
                    val requiredIndices = allSections
                        .filter { !it.isReferenceOrFootnote }
                        .map { it.index }
                        .toSet()
                        .ifEmpty { validIndices }
                    val allRequiredCompleted = requiredIndices.all { it in mergedCompleted }
                    val nextStatus = if (allRequiredCompleted) ArticleStatus.GENERATED else ArticleStatus.PENDING
                    val totalCardCount = latestArticle.generatedCardCount + cards.size
                    sourceArticleRepository.updateCompletedSectionIndices(
                        id = latestArticle.id,
                        completedSectionIndices = mergedCompleted,
                        status = nextStatus,
                        cardCount = totalCardCount,
                    )
                    if (allRequiredCompleted) {
                        "「$deckName」に ${cards.size} 枚のカードを登録しました！"
                    } else {
                        val completedRequiredCount = requiredIndices.count { it in mergedCompleted }
                        "「$deckName」に ${cards.size} 枚のカードを登録しました（$completedRequiredCount/${requiredIndices.size}セクション作成済み・続きは一覧から再開できます）"
                    }
                } else {
                    if (!state.isPartialSectionGeneration) {
                        sourceArticleRepository.updateArticleStatus(
                            id = latestArticle.id,
                            status = ArticleStatus.GENERATED,
                            cardCount = latestArticle.generatedCardCount + cards.size,
                        )
                    }
                    if (state.isPartialSectionGeneration) {
                        "「$deckName」に ${cards.size} 枚のカードを登録しました（残りのセクション向けに記事は一覧に残しています）"
                    } else {
                        "「$deckName」に ${cards.size} 枚のカードを登録しました！"
                    }
                }

                // 5. 状態更新
                draftStore?.clearDraft()
                notificationController?.clearCompletionNotification()
                _uiState.update {
                    it.copy(
                        reviewArticle = null,
                        candidateCards = emptyList(),
                        isPartialSectionGeneration = false,
                        pendingCompletedSectionIndices = emptySet(),
                        successMessage = completionMsg,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(errorMessage = "カードの保存に失敗しました: ${e.localizedMessage ?: "不明なエラー"}")
                }
            }
        }
    }

    fun deleteArticle(articleId: String) {
        viewModelScope.launch {
            sourceArticleRepository.deleteArticle(articleId)
        }
    }

    fun importFileBytes(
        bytes: ByteArray,
        fileName: String?,
        mimeType: String? = null,
        startGenerationIfConfigured: Boolean = true,
    ) {
        viewModelScope.launch {
            val parsed = ShareFileContentParser.parseBytes(
                bytes = bytes,
                fileName = fileName,
                mimeType = mimeType,
            ).getOrElse { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "ファイルの読み込みに失敗しました")
                }
                return@launch
            }

            val targetUrl = ShareFileContentParser.buildLocalImportUrl(fileName)
            val article = sourceArticleRepository.ingestArticle(
                url = targetUrl,
                title = parsed.title,
                content = parsed.content,
            ).getOrElse { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "記事の保存に失敗しました")
                }
                return@launch
            }

            if (startGenerationIfConfigured && geminiPreferences.config.value.isConfigured) {
                onRequestGenerate(article)
            } else {
                _uiState.update {
                    it.copy(successMessage = "「${article.title}」を取り込みました")
                }
            }
        }
    }

    fun showErrorMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
