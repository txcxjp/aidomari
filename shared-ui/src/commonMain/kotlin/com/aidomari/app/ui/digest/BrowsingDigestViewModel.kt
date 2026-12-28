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
        val targetSubjectId: String? = null,
        val targetDeckId: String? = null,
        val targetDeckName: String = "",
        val studyDirection: StudyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        var currentStepIndex: Int = 0,
        var totalSteps: Int = 0,
        var currentStepName: String? = null,
    )

    private val _uiState = MutableStateFlow(BrowsingDigestUiState())
    val uiState: StateFlow<BrowsingDigestUiState> = _uiState.asStateFlow()

    private var activeGenerationJob: Job? = null
    private var subjectDecksJob: Job? = null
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
            ) { articles, allSubjects, geminiConfig ->
                Triple(articles, allSubjects, geminiConfig.isConfigured)
            }.collect { (articles, allSubjects, isConfigured) ->
                val activeSubjects = allSubjects.filterNot { it.isArchived }
                val currentState = _uiState.value
                val lockedDeck = currentState.lockedTargetDeckId?.let { deckId ->
                    wordsRepository.getDeckById(deckId)
                }
                val lockedDeckDeleted = currentState.lockedTargetDeckId != null && lockedDeck == null
                val lockedSubjectName = lockedDeck?.let { deck ->
                    allSubjects.firstOrNull { it.id == deck.subjectId }?.name
                        ?: wordsRepository.getSubjectById(deck.subjectId)?.name
                }
                _uiState.update { current ->
                    val currentSelectedId = current.selectedSubjectId
                    val wasRemovedOrArchived = currentSelectedId != null &&
                        activeSubjects.none { it.id == currentSelectedId } &&
                        (
                            current.subjects.any { it.id == currentSelectedId } ||
                                allSubjects.any { it.id == currentSelectedId }
                            )
                    val validSelectedSubjectId = when {
                        lockedDeckDeleted && activeSubjects.none { it.id == currentSelectedId } -> null
                        wasRemovedOrArchived -> null
                        else -> currentSelectedId
                    }
                    val nextLockedDeckId = if (lockedDeckDeleted) null else current.lockedTargetDeckId
                    val nextLockedDeckName = when {
                        lockedDeckDeleted -> null
                        lockedDeck != null -> lockedDeck.name
                        else -> current.lockedTargetDeckName
                    }
                    val nextLockedSubjectName = when {
                        lockedDeckDeleted -> null
                        lockedDeck != null -> lockedSubjectName
                        else -> current.lockedTargetSubjectName
                    }
                    val nextSelectedExistingDeckId = if (lockedDeckDeleted) null else current.selectedExistingDeckId
                    current.copy(
                        articles = articles,
                        pendingCount = articles.count { it.status == ArticleStatus.PENDING },
                        subjects = activeSubjects,
                        isGeminiConfigured = isConfigured,
                        selectedSubjectId = validSelectedSubjectId,
                        lockedTargetDeckId = nextLockedDeckId,
                        lockedTargetDeckName = nextLockedDeckName,
                        lockedTargetSubjectName = nextLockedSubjectName,
                        selectedExistingDeckId = nextSelectedExistingDeckId,
                    )
                }
                maybeRestoreDraftFromStorage(articles, activeSubjects, allSubjects)
            }
        }
    }

    private suspend fun maybeRestoreDraftFromStorage(
        articles: List<SourceArticle>,
        activeSubjects: List<Subject>,
        allSubjects: List<Subject>,
    ) {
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

        val candidateDeckId = draft.targetDeckId ?: matchedArticle.targetDeckId
        val existingDeck = candidateDeckId?.let { wordsRepository.getDeckById(it) }
        val existingSubjectName = existingDeck?.let { deck ->
            allSubjects.firstOrNull { it.id == deck.subjectId }?.name
                ?: wordsRepository.getSubjectById(deck.subjectId)?.name
        }
        val restoredStudyDirection = draft.studyDirectionName?.let { name ->
            runCatching { StudyDirection.valueOf(name) }.getOrNull()
        } ?: existingDeck?.studyDirection ?: StudyDirection.DESCRIPTION_TO_TERM
        val restoredExtractionMode = draft.extractionModeName?.let { name ->
            runCatching { CardExtractionMode.valueOf(name) }.getOrNull()
        } ?: matchedArticle.extractionMode
        val restoredSubjectId = existingDeck?.subjectId?.takeIf { id -> activeSubjects.any { it.id == id } }
            ?: draft.targetSubjectId?.takeIf { id -> activeSubjects.any { it.id == id } }
        val restoredDeckName = existingDeck?.name
            ?: draft.defaultDeckName.ifBlank {
                matchedArticle.title.trim().take(24).ifBlank { "閲覧記事デッキ" }
            }
        val remainingPartial = hasRemainingRequiredSections(matchedArticle, draft.completedSectionIndices)

        _uiState.update { current ->
            current.copy(
                isPartialSectionGeneration = remainingPartial,
                partialRecoveryArticle = matchedArticle,
                partialRecoveredCards = draft.cards,
                partialRecoveredCompletedSectionIndices = draft.completedSectionIndices,
                partialRecoveredDeckName = restoredDeckName,
                partialRecoveryErrorMessage = "前回の作成が途中で終了しました（完了済みの ${draft.cards.size} 枚を復元できます）",
                lockedTargetDeckId = existingDeck?.id,
                lockedTargetDeckName = existingDeck?.name,
                lockedTargetSubjectName = existingSubjectName,
                lockedExtractionMode = matchedArticle.extractionMode,
                selectedMode = restoredExtractionMode ?: current.selectedMode,
                selectedSubjectId = restoredSubjectId,
                newDeckName = restoredDeckName,
                selectedStudyDirection = restoredStudyDirection,
            )
        }
    }

    fun selectSubject(subjectId: String) {
        val changed = _uiState.value.selectedSubjectId != subjectId
        _uiState.update { current ->
            if (changed) {
                current.copy(
                    selectedSubjectId = subjectId,
                    decksForSelectedSubject = emptyList(),
                    selectedExistingDeckId = null,
                    newDeckName = if (current.selectedExistingDeckId != null) "" else current.newDeckName,
                )
            } else {
                current.copy(selectedSubjectId = subjectId)
            }
        }
        observeDecksForSubject(subjectId)
    }

    private fun observeDecksForSubject(subjectId: String?) {
        subjectDecksJob?.cancel()
        if (subjectId.isNullOrBlank()) {
            _uiState.update { it.copy(decksForSelectedSubject = emptyList()) }
            return
        }
        subjectDecksJob = viewModelScope.launch {
            wordsRepository.getDecksBySubject(subjectId).collect { decks ->
                _uiState.update { current ->
                    if (current.selectedSubjectId != subjectId) return@update current
                    val existingStillPresent = current.selectedExistingDeckId?.takeIf { id ->
                        decks.any { it.id == id }
                    }
                    current.copy(
                        decksForSelectedSubject = decks,
                        selectedExistingDeckId = existingStillPresent,
                    )
                }
            }
        }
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
                it.copy(
                    selectedSubjectId = newSubject.id,
                    decksForSelectedSubject = emptyList(),
                    selectedExistingDeckId = null,
                    newDeckName = if (it.selectedExistingDeckId != null) "" else it.newDeckName,
                )
            }
            observeDecksForSubject(newSubject.id)
        }
    }

    fun selectExistingDeck(deckId: String) {
        val deck = _uiState.value.decksForSelectedSubject.firstOrNull { it.id == deckId } ?: return
        _uiState.update {
            it.copy(
                selectedExistingDeckId = deck.id,
                newDeckName = deck.name,
                selectedStudyDirection = deck.studyDirection,
            )
        }
    }

    fun selectMode(mode: CardExtractionMode) {
        _uiState.update { current ->
            if (current.lockedExtractionMode != null) return@update current
            current.copy(selectedMode = mode)
        }
    }

    fun selectStudyDirection(direction: StudyDirection) {
        _uiState.update { it.copy(selectedStudyDirection = direction) }
    }

    fun updateNewDeckName(name: String) {
        _uiState.update {
            it.copy(
                selectedExistingDeckId = null,
                newDeckName = name,
            )
        }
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

        val targetDeckId = article.targetDeckId?.takeIf { it.isNotBlank() }
        if (targetDeckId == null) {
            openGenerationSetupDialog(
                article = article,
                mode = mode,
                lockedDeck = null,
                lockedSubjectName = null,
            )
        } else {
            viewModelScope.launch {
                val existingDeck = wordsRepository.getDeckById(targetDeckId)
                val subjectName = existingDeck?.let { deck ->
                    _uiState.value.subjects.firstOrNull { it.id == deck.subjectId }?.name
                        ?: wordsRepository.getSubjectById(deck.subjectId)?.name
                }
                openGenerationSetupDialog(
                    article = article,
                    mode = mode,
                    lockedDeck = existingDeck,
                    lockedSubjectName = subjectName,
                )
            }
        }
    }

    private fun openGenerationSetupDialog(
        article: SourceArticle,
        mode: CardExtractionMode,
        lockedDeck: Deck?,
        lockedSubjectName: String?,
    ) {
        val sections = ArticleSectionParser.parse(article.title, article.extractedText)
        val hasMultipleSections = sections.size >= 2
        val validIndices = if (hasMultipleSections) sections.map { it.index }.toSet() else emptySet()
        val completedIndices = if (hasMultipleSections) {
            article.completedSectionIndices.intersect(validIndices)
        } else {
            emptySet()
        }
        val remainingSections = if (hasMultipleSections) {
            sections.filter { it.index !in completedIndices }
        } else {
            emptyList()
        }
        val remainingNonFootnote = remainingSections.filter { !it.isReferenceOrFootnote }
        val defaultSelection = when {
            !hasMultipleSections -> emptySet()
            remainingNonFootnote.isNotEmpty() -> remainingNonFootnote.map { it.index }.toSet()
            remainingSections.isNotEmpty() -> remainingSections.map { it.index }.toSet()
            else -> emptySet()
        }
        val defaultDeckName = lockedDeck?.name.orEmpty()
        val lockedMode = article.extractionMode
        subjectDecksJob?.cancel()

        _uiState.update {
            it.copy(
                selectedMode = lockedMode ?: mode,
                sectionPickerArticle = article,
                availableSections = if (hasMultipleSections) sections else emptyList(),
                selectedSectionIndices = defaultSelection,
                completedSectionIndicesInPicker = completedIndices,
                lockedTargetDeckId = lockedDeck?.id,
                lockedTargetDeckName = lockedDeck?.name,
                lockedTargetSubjectName = lockedSubjectName,
                lockedExtractionMode = lockedMode,
                selectedSubjectId = lockedDeck?.subjectId,
                decksForSelectedSubject = emptyList(),
                selectedExistingDeckId = lockedDeck?.id,
                newDeckName = defaultDeckName,
                selectedStudyDirection = lockedDeck?.studyDirection ?: StudyDirection.DESCRIPTION_TO_TERM,
                errorMessage = null,
            )
        }
    }

    fun toggleSectionSelection(sectionIndex: Int) {
        _uiState.update { state ->
            if (sectionIndex in state.completedSectionIndicesInPicker) return@update state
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
                state.visibleSectionsInPicker.map { it.index }.toSet()
            } else {
                emptySet()
            }
            state.copy(selectedSectionIndices = updated)
        }
    }

    fun selectRemainingSections() {
        _uiState.update { state ->
            val remaining = state.visibleSectionsInPicker
            val remainingNonFootnote = remaining.filter { !it.isReferenceOrFootnote }
            val updated = when {
                remainingNonFootnote.isNotEmpty() -> remainingNonFootnote.map { it.index }.toSet()
                remaining.isNotEmpty() -> remaining.map { it.index }.toSet()
                else -> emptySet()
            }
            state.copy(selectedSectionIndices = updated)
        }
    }

    fun dismissSectionPicker() {
        subjectDecksJob?.cancel()
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
                completedSectionIndicesInPicker = emptySet(),
                lockedTargetDeckId = null,
                lockedTargetDeckName = null,
                lockedTargetSubjectName = null,
                lockedExtractionMode = null,
                decksForSelectedSubject = emptyList(),
                selectedExistingDeckId = null,
            )
        }
    }

    fun generateSelectedSections() {
        val state = _uiState.value
        val article = state.sectionPickerArticle ?: return

        val hasLockedDestination = !state.lockedTargetDeckId.isNullOrBlank()
        val chosenExistingDeck = state.selectedExistingDeckId?.let { id ->
            state.decksForSelectedSubject.firstOrNull { it.id == id }
        }
        val effectiveTargetDeckId = state.lockedTargetDeckId ?: chosenExistingDeck?.id
        val effectiveDeckName = state.lockedTargetDeckName?.takeIf { it.isNotBlank() }
            ?: chosenExistingDeck?.name
            ?: state.newDeckName.trim()

        if (!hasLockedDestination) {
            if (state.selectedSubjectId.isNullOrBlank()) {
                _uiState.update { it.copy(errorMessage = "保存先の科目を選択してください") }
                return
            }
            if (effectiveTargetDeckId.isNullOrBlank() && effectiveDeckName.isBlank()) {
                _uiState.update { it.copy(errorMessage = "保存先のデッキを選択してください") }
                return
            }
        }

        val hasMultipleSections = state.availableSections.size >= 2
        val selectedSections: List<ArticleSection>?
        val isSubset: Boolean
        if (hasMultipleSections) {
            val filtered = state.visibleSectionsInPicker.filter { it.index in state.selectedSectionIndices }
            if (filtered.isEmpty()) {
                _uiState.update { it.copy(errorMessage = "セクションが選択されていません") }
                return
            }
            val requiredIndices = state.availableSections
                .filter { !it.isReferenceOrFootnote }
                .map { it.index }
                .toSet()
                .ifEmpty { state.availableSections.map { it.index }.toSet() }
            val projectedCompleted = state.completedSectionIndicesInPicker + filtered.map { it.index }
            selectedSections = filtered
            isSubset = !requiredIndices.all { it in projectedCompleted }
        } else {
            selectedSections = null
            isSubset = false
        }

        val resolvedSubjectName = state.lockedTargetSubjectName
            ?: state.subjects.firstOrNull { it.id == state.selectedSubjectId }?.name

        subjectDecksJob?.cancel()
        _uiState.update {
            it.copy(
                sectionPickerArticle = null,
                availableSections = emptyList(),
                selectedSectionIndices = emptySet(),
                completedSectionIndicesInPicker = emptySet(),
                lockedTargetDeckId = effectiveTargetDeckId,
                lockedTargetDeckName = if (effectiveTargetDeckId != null) effectiveDeckName else null,
                lockedTargetSubjectName = if (effectiveTargetDeckId != null) resolvedSubjectName else null,
                newDeckName = effectiveDeckName,
            )
        }
        launchCardGeneration(
            article = article,
            mode = state.lockedExtractionMode ?: state.selectedMode,
            sections = selectedSections,
            isPartialSubset = isSubset,
            targetSubjectId = state.selectedSubjectId,
            targetDeckId = effectiveTargetDeckId,
            targetDeckName = effectiveDeckName,
            studyDirection = chosenExistingDeck?.studyDirection ?: state.selectedStudyDirection,
        )
    }

    fun generateCards(article: SourceArticle, mode: CardExtractionMode = _uiState.value.selectedMode) {
        val currentState = _uiState.value
        val configuredDeckName = currentState.newDeckName.trim().ifBlank {
            article.title.trim().take(24).ifBlank { "閲覧記事デッキ" }
        }
        launchCardGeneration(
            article = article,
            mode = mode,
            sections = null,
            isPartialSubset = false,
            targetSubjectId = currentState.selectedSubjectId,
            targetDeckId = article.targetDeckId,
            targetDeckName = configuredDeckName,
            studyDirection = currentState.selectedStudyDirection,
        )
    }

    private fun launchCardGeneration(
        article: SourceArticle,
        mode: CardExtractionMode,
        sections: List<ArticleSection>?,
        isPartialSubset: Boolean,
        targetSubjectId: String? = _uiState.value.selectedSubjectId,
        targetDeckId: String? = _uiState.value.lockedTargetDeckId,
        targetDeckName: String = _uiState.value.newDeckName.trim(),
        studyDirection: StudyDirection = _uiState.value.selectedStudyDirection,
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
        val resolvedDeckName = targetDeckName.ifBlank {
            article.title.trim().take(24).ifBlank { "閲覧記事デッキ" }
        }
        val generationContext = ActiveGenerationContext(
            articleTitle = article.title.ifBlank { "無題の記事" },
            modelName = config.modelName,
            mode = mode,
            targetSectionsCount = sections?.size ?: 1,
            targetSubjectId = targetSubjectId,
            targetDeckId = targetDeckId,
            targetDeckName = resolvedDeckName,
            studyDirection = studyDirection,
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
                partialRecoveredDeckName = "",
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
                                    defaultDeckName = generationContext.targetDeckName,
                                    targetSubjectId = generationContext.targetSubjectId,
                                    targetDeckId = generationContext.targetDeckId,
                                    studyDirectionName = generationContext.studyDirection.name,
                                    extractionModeName = generationContext.mode.name,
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
                    val resolvedName = generationContext.targetDeckName.ifBlank {
                        article.title.trim().take(24).ifBlank { "閲覧記事デッキ" }
                    }
                    if (proposals.isNotEmpty()) {
                        val remainingAfterSuccess = hasRemainingRequiredSections(article, completedSectionIndices)
                        draftStore?.saveDraft(
                            CardGenerationDraft(
                                articleId = article.id,
                                articleTitle = generationContext.articleTitle,
                                cards = proposals,
                                completedSectionIndices = completedSectionIndices,
                                isPartial = remainingAfterSuccess,
                                defaultDeckName = resolvedName,
                                targetSubjectId = generationContext.targetSubjectId,
                                targetDeckId = generationContext.targetDeckId,
                                studyDirectionName = generationContext.studyDirection.name,
                                extractionModeName = generationContext.mode.name,
                            ),
                        )
                    } else {
                        draftStore?.clearDraft()
                    }
                    presentReviewCandidates(
                        article = article,
                        proposals = proposals,
                        defaultDeckName = resolvedName,
                        completedSectionIndices = completedSectionIndices,
                        studyDirection = generationContext.studyDirection,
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
                        val remainingAfterFailure = hasRemainingRequiredSections(article, partialCompletedIndices)
                        draftStore?.saveDraft(
                            CardGenerationDraft(
                                articleId = article.id,
                                articleTitle = generationContext.articleTitle,
                                cards = partialCards,
                                completedSectionIndices = partialCompletedIndices,
                                isPartial = remainingAfterFailure,
                                defaultDeckName = generationContext.targetDeckName,
                                targetSubjectId = generationContext.targetSubjectId,
                                targetDeckId = generationContext.targetDeckId,
                                studyDirectionName = generationContext.studyDirection.name,
                                extractionModeName = generationContext.mode.name,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                isGenerating = false,
                                generatingArticleId = null,
                                generationProgressMessage = null,
                                generationProgressFraction = null,
                                isPartialSectionGeneration = remainingAfterFailure,
                                partialRecoveryArticle = article,
                                partialRecoveredCards = partialCards,
                                partialRecoveredCompletedSectionIndices = partialCompletedIndices,
                                partialRecoveredDeckName = generationContext.targetDeckName,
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
        notificationController?.onGenerationCancelled()

        val recovered = latestPartialCards
        val recoveredSectionIndices = latestCompletedSectionIndices
        latestPartialCards = emptyList()
        latestCompletedSectionIndices = emptySet()
        val article = state.articles.firstOrNull { it.id == state.generatingArticleId }
        val displayTitle = generationContext?.articleTitle ?: article?.title?.ifBlank { "無題の記事" } ?: "無題の記事"
        if (recovered.isNotEmpty() && article != null) {
            val savedDeckName = generationContext?.targetDeckName?.ifBlank { null }
                ?: state.lockedTargetDeckName?.takeIf { it.isNotBlank() }
                ?: state.newDeckName.trim().ifBlank { article.title.trim().take(24).ifBlank { "閲覧記事デッキ" } }
            val remainingAfterCancel = hasRemainingRequiredSections(article, recoveredSectionIndices)
            draftStore?.saveDraft(
                CardGenerationDraft(
                    articleId = article.id,
                    articleTitle = displayTitle,
                    cards = recovered,
                    completedSectionIndices = recoveredSectionIndices,
                    isPartial = remainingAfterCancel,
                    defaultDeckName = savedDeckName,
                    targetSubjectId = generationContext?.targetSubjectId ?: state.selectedSubjectId,
                    targetDeckId = generationContext?.targetDeckId ?: state.lockedTargetDeckId,
                    studyDirectionName = (generationContext?.studyDirection ?: state.selectedStudyDirection).name,
                    extractionModeName = (generationContext?.mode ?: state.selectedMode).name,
                ),
            )
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    generatingArticleId = null,
                    generationProgressMessage = null,
                    generationProgressFraction = null,
                    isPartialSectionGeneration = remainingAfterCancel,
                    partialRecoveryArticle = article,
                    partialRecoveredCards = recovered,
                    partialRecoveredCompletedSectionIndices = recoveredSectionIndices,
                    partialRecoveredDeckName = savedDeckName,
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
        val resolvedDeckName = state.lockedTargetDeckName?.takeIf { it.isNotBlank() }
            ?: state.partialRecoveredDeckName.takeIf { it.isNotBlank() }
            ?: state.newDeckName.trim().takeIf { it.isNotBlank() }
            ?: article.title.trim().take(24).ifBlank { "閲覧記事デッキ" }
        val stillHasRemaining = hasRemainingRequiredSections(article, recoveredSectionIndices)
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveredCompletedSectionIndices = emptySet(),
                partialRecoveredDeckName = "",
                partialRecoveryErrorMessage = null,
                isPartialSectionGeneration = stillHasRemaining,
            )
        }
        presentReviewCandidates(
            article = article,
            proposals = recovered,
            defaultDeckName = resolvedDeckName,
            completedSectionIndices = recoveredSectionIndices,
            studyDirection = state.selectedStudyDirection,
        )
    }

    fun dismissPartialRecovery() {
        draftStore?.clearDraft()
        _uiState.update {
            it.copy(
                partialRecoveryArticle = null,
                partialRecoveredCards = emptyList(),
                partialRecoveredCompletedSectionIndices = emptySet(),
                partialRecoveredDeckName = "",
                partialRecoveryErrorMessage = null,
                isPartialSectionGeneration = false,
                pendingCompletedSectionIndices = emptySet(),
                lockedTargetDeckId = null,
                lockedTargetDeckName = null,
                lockedTargetSubjectName = null,
                lockedExtractionMode = null,
            )
        }
    }

    private fun presentReviewCandidates(
        article: SourceArticle,
        proposals: List<GeneratedCardProposal>,
        defaultDeckName: String,
        completedSectionIndices: Set<Int> = emptySet(),
        studyDirection: StudyDirection = _uiState.value.selectedStudyDirection,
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
                selectedStudyDirection = studyDirection,
                errorMessage = if (candidates.isEmpty()) "カード候補を作成できませんでした。本文が短すぎる可能性があります。" else null,
            )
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
                lockedTargetDeckId = null,
                lockedTargetDeckName = null,
                lockedTargetSubjectName = null,
                lockedExtractionMode = null,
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
                val latestArticle = sourceArticleRepository.getArticleById(article.id) ?: article
                val lockedDeckId = state.lockedTargetDeckId ?: latestArticle.targetDeckId
                val existingTargetDeck = lockedDeckId?.let { wordsRepository.getDeckById(it) }

                val deckId: String
                val deckName: String
                val startOrderIndex: Int
                val isAppending: Boolean

                if (existingTargetDeck != null) {
                    deckId = existingTargetDeck.id
                    deckName = existingTargetDeck.name
                    val existingCards = wordsRepository.getCardsByDeckSync(deckId)
                    startOrderIndex = (existingCards.maxOfOrNull { it.orderIndex } ?: -1) + 1
                    isAppending = true
                } else {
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

                    // 2. Deck を新規作成
                    deckName = state.newDeckName.trim().ifBlank {
                        article.title.take(24).ifBlank { "閲覧デッキ ($todayStr)" }
                    }
                    deckId = UUID.randomUUID().toString()
                    val deck = Deck(
                        id = deckId,
                        subjectId = targetSubjectId,
                        name = deckName,
                        splitSize = Deck.DEFAULT_SPLIT_SIZE,
                        autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
                        studyDirection = state.selectedStudyDirection,
                    )
                    wordsRepository.saveDeck(deck)
                    startOrderIndex = 0
                    isAppending = false
                }

                // 3. Card 群を作成して保存
                val now = System.currentTimeMillis()
                val cards = selectedCandidates.mapIndexed { index, candidate ->
                    Card(
                        id = UUID.randomUUID().toString(),
                        deckId = deckId,
                        term = candidate.term.trim(),
                        description = candidate.description.trim(),
                        userSupplement = candidate.supplement.trim(),
                        orderIndex = startOrderIndex + index,
                        createdAt = now,
                    )
                }
                wordsRepository.saveCards(cards)

                // 4. SourceArticle のステータスとセクション進捗・保存先デッキID・抽出モードを更新
                val actionVerb = if (isAppending) "追加" else "登録"
                val persistedMode = state.lockedExtractionMode ?: latestArticle.extractionMode ?: state.selectedMode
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
                        targetDeckId = deckId,
                        extractionMode = persistedMode,
                    )
                    if (allRequiredCompleted) {
                        "「$deckName」に ${cards.size} 枚のカードを${actionVerb}しました！"
                    } else {
                        val completedRequiredCount = requiredIndices.count { it in mergedCompleted }
                        "「$deckName」に ${cards.size} 枚のカードを${actionVerb}しました（$completedRequiredCount/${requiredIndices.size}セクション作成済み・続きは一覧から再開できます）"
                    }
                } else {
                    val keepPending = allSections.size >= 2 && state.isPartialSectionGeneration
                    val nextStatus = if (keepPending) ArticleStatus.PENDING else ArticleStatus.GENERATED
                    sourceArticleRepository.updateCompletedSectionIndices(
                        id = latestArticle.id,
                        completedSectionIndices = latestArticle.completedSectionIndices,
                        status = nextStatus,
                        cardCount = latestArticle.generatedCardCount + cards.size,
                        targetDeckId = deckId,
                        extractionMode = persistedMode,
                    )
                    if (keepPending) {
                        "「$deckName」に ${cards.size} 枚のカードを${actionVerb}しました（残りのセクション向けに記事は一覧に残しています）"
                    } else {
                        "「$deckName」に ${cards.size} 枚のカードを${actionVerb}しました！"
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
                        lockedTargetDeckId = null,
                        lockedTargetDeckName = null,
                        lockedTargetSubjectName = null,
                        lockedExtractionMode = null,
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

    private fun hasRemainingRequiredSections(
        article: SourceArticle,
        additionalCompletedIndices: Set<Int>,
    ): Boolean {
        val allSections = ArticleSectionParser.parse(article.title, article.extractedText)
        if (allSections.size < 2) return false
        val validIndices = allSections.map { it.index }.toSet()
        val mergedCompleted = (article.completedSectionIndices + additionalCompletedIndices).intersect(validIndices)
        val requiredIndices = allSections
            .filter { !it.isReferenceOrFootnote }
            .map { it.index }
            .toSet()
            .ifEmpty { validIndices }
        return !requiredIndices.all { it in mergedCompleted }
    }

    fun showErrorMessage(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }
}
