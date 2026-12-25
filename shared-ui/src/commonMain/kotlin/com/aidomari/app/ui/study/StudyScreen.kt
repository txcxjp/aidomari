package com.aidomari.app.ui.study

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.ui.platform.PlatformVolumeKeyEffect
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.study.components.CardEditNotesDialog
import com.aidomari.app.ui.study.components.CardFaceBack
import com.aidomari.app.ui.study.components.CardFaceFront
import com.aidomari.app.ui.study.components.CardSwipeDirection
import com.aidomari.app.ui.study.components.FlippableCard
import com.aidomari.app.ui.study.components.FlippableCardState
import com.aidomari.app.ui.study.components.KeywordDetailDialog
import com.aidomari.app.ui.study.components.StudyCompletionDialog
import com.aidomari.app.ui.study.components.StudyProgressBar
import com.aidomari.app.ui.study.components.StudySearchDialog
import com.aidomari.app.ui.study.components.StudyTopBar
import com.aidomari.app.ui.study.components.StudyTtsSettingsDialog
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews
import kotlinx.coroutines.launch
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
fun StudyScreen(
    deckId: String,
    partIndex: Int,
    viewModel: StudyViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToPart: (nextPartIndex: Int) -> Unit,
    onSpeakText: (text: String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var bottomSheetCard by remember { mutableStateOf<Card?>(null) }
    var showEditNotesDialog by remember { mutableStateOf(false) }
    var showTtsSettingsDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    val autoSpeak = uiState.deck?.autoSpeak == true
    val studyDirection = uiState.currentStudyDirection
    val isDescriptionFirst = studyDirection == StudyDirection.DESCRIPTION_TO_TERM
    val currentCard = uiState.currentCard
    val currentCardId = currentCard?.id
    val nextSnoozeLabel = currentCard?.let {
        CardSnoozeCalculator.calculateNextSnooze(it.snoozeLevel).durationLabel
    }

    val currentCardKey = currentCard?.let { it.id to uiState.cardSequenceIndex }
    val cardState = remember(currentCardKey) { FlippableCardState() }
    val hasOpenDialog = showEditNotesDialog ||
        showTtsSettingsDialog ||
        showSearchDialog ||
        showDeleteConfirmDialog ||
        bottomSheetCard != null

    // Auto-speak on card display (オモテ面: 設問)
    LaunchedEffect(currentCardId, uiState.cardSequenceIndex, autoSpeak) {
        if (autoSpeak && currentCard != null) {
            val frontText = if (isDescriptionFirst) currentCard.description else currentCard.term
            onSpeakText(frontText)
        }
    }

    // Auto-speak on card flip (ウラ面: 解答)
    LaunchedEffect(uiState.isFlipped, autoSpeak) {
        if (autoSpeak && currentCard != null && uiState.isFlipped) {
            val backText = if (isDescriptionFirst) currentCard.term else currentCard.description
            onSpeakText(backText)
        }
    }

    // Register hardware volume key handler on platforms that support it
    PlatformVolumeKeyEffect(key = viewModel) { isUp ->
        val state = viewModel.uiState.value
        if (hasOpenDialog || state.isLoading || state.currentCard == null || state.isPartCompleted) {
            return@PlatformVolumeKeyEffect false
        }
        if (!state.isFlipped) {
            if (!cardState.isBusy) {
                viewModel.flipCard()
            }
        } else {
            cardState.dismiss(if (isUp) CardSwipeDirection.RETRY else CardSwipeDirection.DONE)
        }
        true
    }

    // Load deck and part when screen opens or parameters change (preserved across configuration changes)
    LaunchedEffect(deckId, partIndex) {
        viewModel.ensureLoaded(deckId, partIndex)
    }

    val isAutoContinue = uiState.deck?.autoContinue == true
    val isPartCompleted = uiState.isPartCompleted
    val hasNextPart = uiState.hasNextPart
    val nextPartIndex = uiState.nextPartIndex

    // Automatically advance to next part if autoContinue is enabled and there is a next part
    LaunchedEffect(uiState.isLoading, isPartCompleted, isAutoContinue, hasNextPart, nextPartIndex) {
        if (!uiState.isLoading && isPartCompleted && isAutoContinue && hasNextPart) {
            onNavigateToPart(nextPartIndex)
        }
    }

    StudyContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onNavigateBack = onNavigateBack,
        onNavigateToPart = onNavigateToPart,
        onToggleBookmark = { viewModel.toggleBookmark() },
        onRestartPart = { viewModel.restartPart() },
        onContinueRandomStudy = { viewModel.continueRandomStudy() },
        onFlipCard = { viewModel.flipCard() },
        onMarkDone = { viewModel.markDone() },
        onMarkRetry = { viewModel.markRetry() },
        onSpeakText = onSpeakText,
        onOpenTtsSettings = { showTtsSettingsDialog = true },
        onSearchClick = { showSearchDialog = true },
        onDeleteCard = { showDeleteConfirmDialog = true },
        onEditNotes = { showEditNotesDialog = true },
        onKeywordClick = { bottomSheetCard = it },
        onSnoozeCard = if (uiState.currentCard != null) {
            {
                val term = uiState.currentCard?.term ?: ""
                viewModel.snoozeCurrentCard { label ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("「$term」を${label}非表示にしました")
                    }
                }
            }
        } else {
            null
        },
        snoozeDurationLabel = nextSnoozeLabel,
        cardState = cardState,
        keyboardShortcutsEnabled = !hasOpenDialog,
        modifier = modifier,
    )

    if (showEditNotesDialog && uiState.currentCard != null) {
        val editingCard = uiState.currentCard!!
        CardEditNotesDialog(
            card = editingCard,
            onDismissRequest = { showEditNotesDialog = false },
            onSave = { question, supplement ->
                viewModel.updateCardNotes(editingCard.id, question, supplement)
                showEditNotesDialog = false
            },
        )
    }

    if (showTtsSettingsDialog && uiState.deck != null) {
        val currentDeck = uiState.deck!!
        StudyTtsSettingsDialog(
            autoSpeak = currentDeck.autoSpeak,
            speechRate = currentDeck.speechRate,
            onDismissRequest = { showTtsSettingsDialog = false },
            onSave = { newAutoSpeak, newSpeechRate ->
                viewModel.updateTtsSettings(newAutoSpeak, newSpeechRate)
                showTtsSettingsDialog = false
            },
            onTestSpeak = {
                onSpeakText(uiState.currentCard?.term ?: "相泊")
            },
        )
    }

    if (showSearchDialog) {
        StudySearchDialog(
            searchQuery = uiState.searchQuery,
            searchResults = uiState.searchResults,
            onQueryChange = { viewModel.searchCards(it) },
            onCardClick = { card ->
                bottomSheetCard = card
            },
            onDismissRequest = {
                viewModel.clearSearch()
                showSearchDialog = false
            },
        )
    }

    if (bottomSheetCard != null) {
        KeywordDetailDialog(
            initialCard = bottomSheetCard,
            allSubjectCards = uiState.subjectCards,
            onDismissRequest = { bottomSheetCard = null },
            onSpeak = onSpeakText,
            onToggleBookmark = { viewModel.toggleCardBookmark(it) },
            onSaveNotes = { cardId, question, supplement ->
                viewModel.updateCardNotes(cardId, question, supplement)
            },
            onDeleteCard = { cardId ->
                viewModel.deleteCard(cardId)
            },
            onSnoozeCard = { card ->
                viewModel.snoozeCard(card) { label ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("「${card.term}」を${label}非表示にしました")
                    }
                }
            },
            onUnsnoozeCard = { card ->
                viewModel.unsnoozeCard(card) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("「${card.term}」のスヌーズを解除しました")
                    }
                }
            },
        )
    }

    if (showDeleteConfirmDialog && uiState.currentCard != null) {
        val cardToDelete = uiState.currentCard!!
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text(text = "カードを削除") },
            text = { Text(text = "「${cardToDelete.term}」を削除しますか？\nこの操作は取り消せません。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        viewModel.deleteCurrentCard()
                    },
                ) {
                    Text(text = "削除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text(text = "キャンセル")
                }
            },
        )
    }
}

@Composable
fun StudyContent(
    uiState: StudyUiState,
    onNavigateBack: () -> Unit,
    onNavigateToPart: (nextPartIndex: Int) -> Unit,
    onToggleBookmark: () -> Unit,
    onRestartPart: () -> Unit,
    onContinueRandomStudy: () -> Unit = {},
    onFlipCard: () -> Unit,
    onMarkDone: () -> Unit,
    onMarkRetry: () -> Unit,
    onSpeakText: (text: String) -> Unit,
    onOpenTtsSettings: () -> Unit,
    onSearchClick: () -> Unit,
    onDeleteCard: () -> Unit,
    onEditNotes: () -> Unit,
    onKeywordClick: (Card) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onSnoozeCard: (() -> Unit)? = null,
    snoozeDurationLabel: String? = null,
    cardState: FlippableCardState = remember(uiState.currentCard?.id, uiState.cardSequenceIndex) {
        FlippableCardState()
    },
    keyboardShortcutsEnabled: Boolean = true,
) {
    val autoSpeak = uiState.deck?.autoSpeak == true
    val studyDirection = uiState.currentStudyDirection
    val isDescriptionFirst = studyDirection == StudyDirection.DESCRIPTION_TO_TERM
    val isAutoContinue = uiState.deck?.autoContinue == true
    val hasNextPart = uiState.hasNextPart
    val focusRequester = remember { FocusRequester() }
    val animateDone: () -> Unit = { cardState.dismiss(CardSwipeDirection.DONE) }
    val animateRetry: () -> Unit = { cardState.dismiss(CardSwipeDirection.RETRY) }

    LaunchedEffect(uiState.currentCard?.id, uiState.isPartCompleted, keyboardShortcutsEnabled) {
        if (keyboardShortcutsEnabled && !uiState.isPartCompleted && uiState.currentCard != null) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val activeCard = uiState.currentCard
                if (!keyboardShortcutsEnabled ||
                    keyEvent.type != KeyEventType.KeyDown ||
                    uiState.isLoading ||
                    uiState.isPartCompleted ||
                    activeCard == null
                ) {
                    return@onPreviewKeyEvent false
                }
                when (keyEvent.key) {
                    Key.Spacebar, Key.Enter -> {
                        if (!cardState.isBusy) {
                            onFlipCard()
                        }
                        true
                    }
                    Key.DirectionRight, Key.D -> {
                        if (!uiState.isFlipped) {
                            if (!cardState.isBusy) {
                                onFlipCard()
                            }
                        } else {
                            animateDone()
                        }
                        true
                    }
                    Key.DirectionLeft, Key.A -> {
                        if (!uiState.isFlipped) {
                            if (!cardState.isBusy) {
                                onFlipCard()
                            }
                        } else {
                            animateRetry()
                        }
                        true
                    }
                    Key.R -> {
                        val activeText = if (uiState.isFlipped) {
                            if (isDescriptionFirst) activeCard.term else activeCard.description
                        } else {
                            if (isDescriptionFirst) activeCard.description else activeCard.term
                        }
                        onSpeakText(activeText)
                        true
                    }
                    else -> false
                }
            },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            val partTitle = "Part ${uiState.partIndex + 1}"
            StudyTopBar(
                title = uiState.deck?.name ?: "学習",
                subtitle = partTitle,
                onBack = onNavigateBack,
                onRestart = onRestartPart,
                autoSpeakEnabled = autoSpeak,
                onOpenTtsSettings = onOpenTtsSettings,
                onSearchClick = onSearchClick,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                uiState.isLoading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                uiState.isPartCompleted -> {
                    if (isAutoContinue && hasNextPart) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else {
                        StudyCompletionDialog(
                            partName = "Part ${uiState.partIndex + 1}",
                            totalCards = uiState.totalInPart,
                            hasNextPart = uiState.hasNextPart,
                            onNextPart = { onNavigateToPart(uiState.nextPartIndex) },
                            onRestartPart = onRestartPart,
                            onBackToDecks = onNavigateBack,
                            isRandomMode = uiState.isRandomMode,
                            onContinueRandomStudy = onContinueRandomStudy,
                        )
                    }
                }

                uiState.currentCard != null -> {
                    val card = uiState.currentCard
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        if (uiState.carriedOverCount > 0) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                            ) {
                                Text(
                                    text = "前のパートから持ち越した復習 ${uiState.carriedOverCount}枚を含む",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                        StudyProgressBar(
                            completedCount = uiState.completedCount,
                            totalInPart = uiState.totalInPart,
                            retryCount = uiState.retryCount,
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // 1. Background card stack preview
                            uiState.nextCard?.let { nextCard ->
                                androidx.compose.material3.Card(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = 0.94f
                                            scaleY = 0.94f
                                            alpha = 0.85f
                                        },
                                    shape = RoundedCornerShape(20.dp),
                                    elevation = androidx.compose.material3.CardDefaults.cardElevation(
                                        defaultElevation = 2.dp,
                                    ),
                                    colors = androidx.compose.material3.CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(24.dp),
                                    ) {
                                        CardFaceFront(
                                            card = nextCard,
                                            onSpeak = {},
                                            studyDirection = uiState.nextStudyDirection,
                                        )
                                    }
                                }
                            }

                            // 2. Foreground active card
                            key(card.id, uiState.cardSequenceIndex) {
                                FlippableCard(
                                    isFlipped = uiState.isFlipped,
                                    onFlip = onFlipCard,
                                    onDone = onMarkDone,
                                    onRetry = onMarkRetry,
                                    state = cardState,
                                    modifier = Modifier.fillMaxSize(),
                                    frontContent = {
                                        CardFaceFront(
                                            card = card,
                                            onSpeak = {
                                                val frontText = if (studyDirection == StudyDirection.DESCRIPTION_TO_TERM) {
                                                    card.description
                                                } else {
                                                    card.term
                                                }
                                                onSpeakText(frontText)
                                            },
                                            studyDirection = studyDirection,
                                            onToggleBookmark = onToggleBookmark,
                                            onEditNotes = onEditNotes,
                                            onSnoozeCard = onSnoozeCard,
                                            snoozeDurationLabel = snoozeDurationLabel,
                                            onDeleteCard = onDeleteCard,
                                        )
                                    },
                                    backContent = {
                                        CardFaceBack(
                                            card = card,
                                            candidateCards = uiState.subjectCards,
                                            onKeywordClick = onKeywordClick,
                                            onDone = animateDone,
                                            onRetry = animateRetry,
                                            studyDirection = studyDirection,
                                            onSpeak = {
                                                val backText = if (studyDirection == StudyDirection.DESCRIPTION_TO_TERM) {
                                                    card.term
                                                } else {
                                                    card.description
                                                }
                                                onSpeakText(backText)
                                            },
                                            onToggleBookmark = onToggleBookmark,
                                            onEditNotes = onEditNotes,
                                            onSnoozeCard = onSnoozeCard,
                                            snoozeDurationLabel = snoozeDurationLabel,
                                            onDeleteCard = onDeleteCard,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                else -> {
                    if (uiState.isDeckNotFound || uiState.deck == null) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "デッキが見つかりませんでした",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(onClick = onNavigateBack) {
                                Text(text = "デッキ一覧に戻る")
                            }
                        }
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                }
            }
        }
    }
}

@ThemePreviews
@Composable
private fun StudyContentFrontPreview() {
    AidomariTheme {
        StudyContent(
            uiState = PreviewSampleData.sampleStudyUiState.copy(isFlipped = false),
            onNavigateBack = {},
            onNavigateToPart = {},
            onToggleBookmark = {},
            onRestartPart = {},
            onFlipCard = {},
            onMarkDone = {},
            onMarkRetry = {},
            onSpeakText = {},
            onOpenTtsSettings = {},
            onSearchClick = {},
            onDeleteCard = {},
            onEditNotes = {},
            onKeywordClick = {},
        )
    }
}

@Preview
@Composable
private fun StudyContentBackPreview() {
    AidomariTheme {
        StudyContent(
            uiState = PreviewSampleData.sampleStudyUiState.copy(isFlipped = true),
            onNavigateBack = {},
            onNavigateToPart = {},
            onToggleBookmark = {},
            onRestartPart = {},
            onFlipCard = {},
            onMarkDone = {},
            onMarkRetry = {},
            onSpeakText = {},
            onOpenTtsSettings = {},
            onSearchClick = {},
            onDeleteCard = {},
            onEditNotes = {},
            onKeywordClick = {},
        )
    }
}
