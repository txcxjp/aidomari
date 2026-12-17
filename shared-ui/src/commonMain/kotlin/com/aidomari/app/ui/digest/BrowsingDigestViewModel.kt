package com.aidomari.app.ui.digest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.ai.ArticleSection
import com.aidomari.app.core.ai.ArticleSectionParser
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
    private var activeGenerationContext: ActiveGenerationContext? = null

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
            }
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
            val nonFootnote = sections.filter { !it.isReferenceOrFootnote }
            val defaultSelection = when {
                nonFootnote.isEmpty() -> setOf(sections.first().index)
                nonFootnote.size <= 3 -> nonFootnote.map { it.index }.toSet()
                else -> setOf(nonFootnote.first().index)
            }
            _uiState.update {
                it.copy(
                    selectedMode = mode,
                    sectionPickerArticle = article,
                    availableSections = sections,
                    selectedSectionIndices = defaultSelection,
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

    fun dismissSectionPicker() {
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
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
        val isSubset = selectedSections.size < state.availableSections.size
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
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
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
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
                    val defaultDeckName = buildDefaultDeckName(article, sections, isPartialSubset)
                    presentReviewCandidates(
                        article = article,
                        proposals = proposals,
                        defaultDeckName = defaultDeckName,
                    )
                    if (proposals.isNotEmpty()) {
                        notificationController?.onGenerationCompleted(article.title, proposals.size)
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.SUCCESS,
                            title = "カード作成が完了しました（${proposals.size}枚）",
                            summary = "「${generationContext.articleTitle}」から ${proposals.size} 枚のカード候補を作成しました。",
                            cardCount = proposals.size,
                            statusLabel = "完了",
                        )
                    } else {
                        notificationController?.onGenerationFailed(article.title, "カード候補を作成できませんでした")
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.WARNING,
                            title = "カード候補を作成できませんでした",
                            summary = "「${generationContext.articleTitle}」から抽出できるカードが見つかりませんでした。",
                            cardCount = 0,
                            statusLabel = "候補0件",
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
                    latestPartialCards = emptyList()
                    if (partialCards != null) {
                        _uiState.update {
                            it.copy(
                                isGenerating = false,
                                generatingArticleId = null,
                                generationProgressMessage = null,
                                generationProgressFraction = null,
                                partialRecoveryArticle = article,
                                partialRecoveredCards = partialCards,
                                partialRecoveryErrorMessage = errorMsg,
                            )
                        }
                        recordGenerationNotice(
                            context = generationContext,
                            severity = NoticeSeverity.WARNING,
                            title = "カード作成が途中で中断されました（${partialCards.size}枚保持）",
                            summary = "「${generationContext.articleTitle}」: ${summarizeNoticeError(errorMsg)}",
                            cardCount = partialCards.size,
                            statusLabel = "途中中断（一部保持）",
                            errorMessage = errorMsg,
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
                            title = "カード作成に失敗しました",
                            summary = "「${generationContext.articleTitle}」: ${summarizeNoticeError(errorMsg)}",
                            cardCount = 0,
                            statusLabel = "エラー終了",
                            errorMessage = errorMsg,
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
        latestPartialCards = emptyList()
        val article = state.articles.firstOrNull { it.id == state.generatingArticleId }
        val displayTitle = generationContext?.articleTitle ?: article?.title?.ifBlank { "無題の記事" } ?: "無題の記事"
        if (recovered.isNotEmpty() && article != null) {
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    generatingArticleId = null,
                    generationProgressMessage = null,
                    generationProgressFraction = null,
                    partialRecoveryArticle = article,
                    partialRecoveredCards = recovered,
                    partialRecoveryErrorMessage = "処理を中止しました（完了済みの ${recovered.size} 問を保持しています）",
                )
            }
            if (generationContext != null) {
                recordGenerationNotice(
                    context = generationContext,
                    severity = NoticeSeverity.WARNING,
                    title = "カード作成を中止しました（${recovered.size}枚保持）",
                    summary = "「$displayTitle」の処理を途中で中止しました。",
                    cardCount = recovered.size,
                    statusLabel = "手動中止（一部保持）",
                )
            }
        } else {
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
                    summary = "「$displayTitle」の処理を中止しました。",
                    cardCount = 0,
                    statusLabel = "手動中止",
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
        statusLabel: String,
        errorMessage: String? = null,
    ) {
        appNoticeStore?.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = severity,
            title = title,
            summary = summary,
            detailText = buildGenerationDetail(
                context = context,
                cardCount = cardCount,
                statusLabel = statusLabel,
                errorMessage = errorMessage,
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
        statusLabel: String,
        errorMessage: String? = null,
    ): String = buildList {
        add("状態: $statusLabel")
        add("記事: ${context.articleTitle}")
        add("モデル: ${context.modelName}")
        val modeLabel = when (context.mode) {
            CardExtractionMode.SMART -> "スマート"
            CardExtractionMode.CORE -> "要点"
            CardExtractionMode.KNOWLEDGE -> "網羅"
        }
        add("モード: $modeLabel")
        if (context.totalSteps > 0) {
            val stepDetail = context.currentStepName?.let { " ($it)" }.orEmpty()
            add("進捗: ${context.currentStepIndex}/${context.totalSteps}$stepDetail")
        } else if (context.targetSectionsCount > 1) {
            add("対象セクション数: ${context.targetSectionsCount}")
        }
        add("作成カード数: ${cardCount}枚")
        if (!errorMessage.isNullOrBlank()) {
            add("")
            add("詳細メッセージ:")
            add(errorMessage.trim())
        }
    }.joinToString("\n")

    fun openPartialRecoveredCards() {
        val state = _uiState.value
        val article = state.partialRecoveryArticle ?: return
        val recovered = state.partialRecoveredCards
        if (recovered.isEmpty()) {
            dismissPartialRecovery()
            return
        }
        val defaultDeckName = article.title.take(20).trim().ifBlank { "閲覧記事デッキ" }
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveryErrorMessage = null,
            )
        }
        presentReviewCandidates(
            article = article,
            proposals = recovered,
            defaultDeckName = "$defaultDeckName (途中保存)",
        )
    }

    fun dismissPartialRecovery() {
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveryErrorMessage = null,
                isPartialSectionGeneration = false,
            )
        }
    }

    private fun presentReviewCandidates(
        article: SourceArticle,
        proposals: List<GeneratedCardProposal>,
        defaultDeckName: String,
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
        _uiState.update {
            it.copy(
                reviewArticle = null,
                candidateCards = emptyList(),
                isPartialSectionGeneration = false,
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

                // 4. SourceArticle のステータスを更新（部分セクション作成時は未処理一覧に残す）
                if (!state.isPartialSectionGeneration) {
                    sourceArticleRepository.updateArticleStatus(
                        id = article.id,
                        status = ArticleStatus.GENERATED,
                        cardCount = cards.size,
                    )
                }

                val completionMsg = if (state.isPartialSectionGeneration) {
                    "「$deckName」に ${cards.size} 枚のカードを登録しました（残りのセクション向けに記事は一覧に残しています）"
                } else {
                    "「$deckName」に ${cards.size} 枚のカードを登録しました！"
                }

                // 5. 状態更新
                notificationController?.clearCompletionNotification()
                _uiState.update {
                    it.copy(
                        reviewArticle = null,
                        candidateCards = emptyList(),
                        isPartialSectionGeneration = false,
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
