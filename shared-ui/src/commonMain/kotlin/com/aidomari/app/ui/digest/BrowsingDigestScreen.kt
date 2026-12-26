package com.aidomari.app.ui.digest

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aidomari.app.core.ai.ArticleSection
import com.aidomari.app.core.ai.GeminiApiClient
import com.aidomari.app.core.ai.GeminiApiClientImpl
import com.aidomari.app.core.ai.GeminiConfigStore
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.article.SourceArticle
import com.aidomari.app.ui.components.AidomariLinearProgressIndicator
import com.aidomari.app.ui.components.StudyDirectionSelector
import com.aidomari.app.ui.platform.PlatformBackHandler
import com.aidomari.app.ui.platform.RequestDigestNotificationPermissionEffect
import com.aidomari.app.ui.platform.rememberPlatformArticleFilePicker
import com.aidomari.app.ui.settings.GeminiSettingsDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowsingDigestScreen(
    viewModel: BrowsingDigestViewModel,
    onBack: () -> Unit,
    geminiConfigStore: GeminiConfigStore,
    modifier: Modifier = Modifier,
    geminiApiClient: GeminiApiClient = GeminiApiClientImpl(),
    unreadNoticesCount: Int = 0,
    onNoticesClick: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showGeminiSettings by remember { mutableStateOf(false) }
    val launchFilePicker = rememberPlatformArticleFilePicker(
        onFileSelected = { fileName, mimeType, bytes ->
            viewModel.importFileBytes(bytes = bytes, fileName = fileName, mimeType = mimeType)
        },
        onError = { message ->
            viewModel.showErrorMessage(message)
        },
    )

    RequestDigestNotificationPermissionEffect()

    // エラー / 成功通知のスナックバー表示
    LaunchedEffect(uiState.errorMessage, uiState.successMessage) {
        uiState.errorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
        uiState.successMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    if (uiState.reviewArticle != null) {
        CardReviewDialog(
            article = uiState.reviewArticle!!,
            candidates = uiState.candidateCards,
            subjects = uiState.subjects,
            selectedSubjectId = uiState.selectedSubjectId,
            newDeckName = uiState.newDeckName,
            lockedTargetDeckId = uiState.lockedTargetDeckId,
            lockedTargetDeckName = uiState.lockedTargetDeckName,
            lockedTargetSubjectName = uiState.lockedTargetSubjectName,
            lockedExtractionMode = uiState.lockedExtractionMode,
            onSubjectSelect = { viewModel.selectSubject(it) },
            onCreateSubject = { viewModel.createSubject(it) },
            onDeckNameChange = { viewModel.updateNewDeckName(it) },
            onToggleSelect = { viewModel.toggleCardSelection(it) },
            onSelectAll = { viewModel.selectAllCandidates(it) },
            onCandidateChange = { id, f, b, s -> viewModel.updateCandidate(id, f, b, s) },
            onSave = { viewModel.saveSelectedCards() },
            onDismiss = { viewModel.closeReview() },
            selectedStudyDirection = uiState.selectedStudyDirection,
            onStudyDirectionSelect = { viewModel.selectStudyDirection(it) },
            modifier = modifier,
            snackbarHostState = snackbarHostState,
        )
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "自動デッキ作成",
                            fontWeight = FontWeight.Bold,
                        )
                        if (uiState.pendingCount > 0) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "${uiState.pendingCount}件",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onNoticesClick,
                        modifier = Modifier.testTag("DigestNoticesButton"),
                    ) {
                        Box {
                            Icon(Icons.Default.Notifications, contentDescription = "お知らせ")
                            if (unreadNoticesCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error),
                                )
                            }
                        }
                    }
                    IconButton(onClick = launchFilePicker) {
                        Icon(Icons.Default.UploadFile, contentDescription = "Markdown / HTML ファイルを取り込む")
                    }
                    IconButton(onClick = { showGeminiSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Gemini設定")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Gemini API 未設定バナー
            if (!uiState.isGeminiConfigured) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    ),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Gemini APIキーが必要です",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                            )
                            Text(
                                "カードの自動作成を利用するには、Google AI StudioのAPIキーを登録してください。",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = { showGeminiSettings = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("設定", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 記事リスト
            val articles = uiState.filteredArticles
            if (articles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "未処理の記事はありません",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "共有メニュー・ファイル連携・ブラウザ拡張機能から記事やMarkdown/HTMLを取り込むと、ここに表示されます。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.outline,
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = launchFilePicker) {
                            Icon(
                                Icons.Default.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Markdown / HTML ファイルから読み込む")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(articles, key = { it.id }) { article ->
                        val isTarget = uiState.generatingArticleId == article.id
                        ArticleItemCard(
                            article = article,
                            isGenerating = uiState.isGenerating && isTarget,
                            progressFraction = if (isTarget) uiState.generationProgressFraction else null,
                            progressMessage = if (isTarget) uiState.generationProgressMessage else null,
                            onGenerateClick = { viewModel.onRequestGenerate(article) },
                            onCancelGenerateClick = { viewModel.cancelGeneration() },
                            onDeleteClick = { viewModel.deleteArticle(article.id) },
                        )
                    }
                }
            }
        }
    }

    // Gemini設定ダイアログ
    if (showGeminiSettings) {
        val geminiConfig by geminiConfigStore.config.collectAsState()
        val geminiClient = remember(geminiApiClient) { geminiApiClient }
        GeminiSettingsDialog(
            config = geminiConfig,
            onConfigChanged = { geminiConfigStore.updateConfig(it) },
            onTestConnection = { key, model -> geminiClient.testConnection(key, model) },
            onFetchModels = { key -> geminiClient.fetchAvailableModels(key) },
            onDismissRequest = { showGeminiSettings = false },
        )
    }

    // カード作成の設定ダイアログ（抽出モード・保存先・未作成セクション選択）
    val pickerArticle = uiState.sectionPickerArticle
    if (pickerArticle != null) {
        SectionSelectionDialog(
            articleTitle = pickerArticle.title,
            selectedMode = uiState.selectedMode,
            onSelectMode = { viewModel.selectMode(it) },
            subjects = uiState.subjects,
            selectedSubjectId = uiState.selectedSubjectId,
            decksForSelectedSubject = uiState.decksForSelectedSubject,
            selectedExistingDeckId = uiState.selectedExistingDeckId,
            newDeckName = uiState.newDeckName,
            selectedStudyDirection = uiState.selectedStudyDirection,
            lockedTargetDeckId = uiState.lockedTargetDeckId,
            lockedTargetDeckName = uiState.lockedTargetDeckName,
            lockedTargetSubjectName = uiState.lockedTargetSubjectName,
            lockedExtractionMode = uiState.lockedExtractionMode,
            onSubjectSelect = { viewModel.selectSubject(it) },
            onCreateSubject = { viewModel.createSubject(it) },
            onExistingDeckSelect = { viewModel.selectExistingDeck(it) },
            onDeckNameChange = { viewModel.updateNewDeckName(it) },
            onStudyDirectionSelect = { viewModel.selectStudyDirection(it) },
            sections = uiState.availableSections,
            selectedIndices = uiState.selectedSectionIndices,
            completedIndices = uiState.completedSectionIndicesInPicker,
            onToggleSection = { viewModel.toggleSectionSelection(it) },
            onSelectAll = { viewModel.selectAllSections(it) },
            onConfirm = { viewModel.generateSelectedSections() },
            onDismiss = { viewModel.dismissSectionPicker() },
        )
    }

    // 途中まで抽出されたカード候補の確認ダイアログ
    if (uiState.partialRecoveryArticle != null && uiState.partialRecoveredCards.isNotEmpty()) {
        PartialRecoveryDialog(
            cardCount = uiState.partialRecoveredCards.size,
            reasonMessage = uiState.partialRecoveryErrorMessage,
            onOpenReview = { viewModel.openPartialRecoveredCards() },
            onDismiss = { viewModel.dismissPartialRecovery() },
        )
    }
}

@Composable
fun ExtractionModeSelectorBar(
    selectedMode: CardExtractionMode,
    onSelectMode: (CardExtractionMode) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CardExtractionMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val icon: ImageVector = when (mode) {
                        CardExtractionMode.SMART -> Icons.Default.Explore
                        CardExtractionMode.CORE -> Icons.Default.Lightbulb
                        CardExtractionMode.KNOWLEDGE -> Icons.Default.EditNote
                    }
                    val bgColor = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Transparent
                    }
                    val contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bgColor)
                            .clickable(enabled = enabled) { onSelectMode(mode) }
                            .padding(vertical = 7.dp, horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = mode.label,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = selectedMode.description,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ArticleItemCard(
    article: SourceArticle,
    isGenerating: Boolean,
    progressFraction: Float? = null,
    progressMessage: String? = null,
    onGenerateClick: () -> Unit,
    onCancelGenerateClick: () -> Unit = {},
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // メタ行: ドメイン、文字数
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = article.domain.ifBlank { "Web記事" },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${article.extractedText.length.coerceAtLeast(0)}文字",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
                if (article.completedSectionIndices.isNotEmpty()) {
                    Text(
                        text = "${article.completedSectionIndices.size}セクション作成済み",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // タイトル
            Text(
                text = article.title.ifBlank { "無題の記事" },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )

            // 本文抜粋 / 全文プレビュー
            if (article.extractedText.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                if (expanded) {
                    val previewScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(8.dp),
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "全文プレビュー",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { expanded = false }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ExpandLess,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    text = "閉じる",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(previewScrollState)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = article.extractedText,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                } else {
                    val snippet = article.extractedText.take(120) +
                        if (article.extractedText.length > 120) "..." else ""
                    Text(
                        text = snippet,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp,
                    )
                }
            }

            // 進捗バーと状態テキスト表示
            if (isGenerating) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (progressFraction != null) {
                            AidomariLinearProgressIndicator(
                                progress = { progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                            )
                            Text(
                                text = "${(progressFraction * 100).toInt().coerceIn(0, 100)}%",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                    if (!progressMessage.isNullOrBlank()) {
                        Text(
                            text = progressMessage,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 下部アクション行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (expanded) "閉じる" else "全文プレビュー", fontSize = 11.sp)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isGenerating) {
                        TextButton(
                            onClick = onCancelGenerateClick,
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text(
                                "中止",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    } else {
                        IconButton(
                            onClick = onDeleteClick,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "削除",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }

                    Button(
                        onClick = onGenerateClick,
                        enabled = !isGenerating,
                        modifier = Modifier.height(36.dp),
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("作成中...", fontSize = 12.sp)
                        } else {
                            Icon(
                                Icons.Default.Style,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (article.completedSectionIndices.isNotEmpty()) "続きを作成" else "カード作成",
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardReviewDialog(
    article: SourceArticle,
    candidates: List<CardCandidateItem>,
    subjects: List<com.aidomari.app.domain.model.Subject>,
    selectedSubjectId: String?,
    newDeckName: String,
    lockedTargetDeckId: String? = null,
    lockedTargetDeckName: String? = null,
    lockedTargetSubjectName: String? = null,
    lockedExtractionMode: CardExtractionMode? = null,
    onSubjectSelect: (String) -> Unit,
    onCreateSubject: (String) -> Unit = {},
    onDeckNameChange: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onCandidateChange: (String, String, String, String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    selectedStudyDirection: StudyDirection = StudyDirection.DESCRIPTION_TO_TERM,
    onStudyDirectionSelect: (StudyDirection) -> Unit = {},
) {
    val selectedCount = candidates.count { it.isSelected }
    val isLockedAppend = !lockedTargetDeckId.isNullOrBlank()
    val resolvedSubjectName = lockedTargetSubjectName
        ?: subjects.firstOrNull { it.id == selectedSubjectId }?.name
    val resolvedDeckName = lockedTargetDeckName?.takeIf { it.isNotBlank() } ?: newDeckName.trim()
    val hasConfiguredDestination = isLockedAppend || (!resolvedSubjectName.isNullOrBlank() && resolvedDeckName.isNotBlank())
    // Capture at dialog open so typing in the fallback deck field does not unmount the form on the first character.
    val showConfiguredSummaryOnly = remember(article.id, isLockedAppend) {
        hasConfiguredDestination
    }
    val canSave = selectedCount > 0 && hasConfiguredDestination
    var isSubjectDropdownExpanded by remember { mutableStateOf(false) }
    var showCreateSubjectDialog by remember { mutableStateOf(false) }
    var newSubjectNameInput by remember { mutableStateOf("") }
    var editingCandidate by remember { mutableStateOf<CardCandidateItem?>(null) }

    PlatformBackHandler(onBack = onDismiss)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("作成カードの確認・登録", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "$selectedCount/${candidates.size}件",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Text(
                            article.title.take(30),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onSelectAll(selectedCount != candidates.size) },
                    ) {
                        Text(if (selectedCount == candidates.size) "全解除" else "全選択", fontSize = 12.sp)
                    }
                },
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (showConfiguredSummaryOnly && hasConfiguredDestination) {
                    val destinationLabel = if (isLockedAppend) "追加先のデッキ" else "保存先のデッキ"
                    val destinationPath = listOfNotNull(
                        resolvedSubjectName?.takeIf { it.isNotBlank() },
                        resolvedDeckName.takeIf { it.isNotBlank() },
                    ).joinToString(" / ")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = destinationLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = destinationPath,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                } else {
                    // フォールバック: 旧ドラフト復元などで保存先が未確定な場合のみ選択欄を表示
                    Text("保存先設定", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = isSubjectDropdownExpanded,
                            onExpandedChange = { isSubjectDropdownExpanded = it },
                            modifier = Modifier.weight(1f),
                        ) {
                            val currentSubjectName = subjects.firstOrNull { it.id == selectedSubjectId }?.name.orEmpty()
                            OutlinedTextField(
                                value = currentSubjectName,
                                onValueChange = {},
                                readOnly = true,
                                placeholder = { Text("科目を選択", fontSize = 12.sp) },
                                textStyle = TextStyle(fontSize = 13.sp),
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = isSubjectDropdownExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                label = { Text("科目", fontSize = 10.sp) },
                                singleLine = true,
                            )
                            ExposedDropdownMenu(
                                expanded = isSubjectDropdownExpanded,
                                onDismissRequest = { isSubjectDropdownExpanded = false },
                            ) {
                                subjects.forEach { sub ->
                                    DropdownMenuItem(
                                        text = { Text(sub.name) },
                                        onClick = {
                                            onSubjectSelect(sub.id)
                                            isSubjectDropdownExpanded = false
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "＋ 新規科目を作成...",
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    },
                                    onClick = {
                                        isSubjectDropdownExpanded = false
                                        newSubjectNameInput = ""
                                        showCreateSubjectDialog = true
                                    },
                                )
                            }
                        }

                        OutlinedTextField(
                            value = newDeckName,
                            onValueChange = onDeckNameChange,
                            textStyle = TextStyle(fontSize = 13.sp),
                            label = { Text("デッキ名", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f),
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "出題の向き",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    StudyDirectionSelector(
                        selected = selectedStudyDirection,
                        onSelect = onStudyDirectionSelect,
                    )

                    Spacer(Modifier.height(10.dp))
                }

                // 承認・保存ボタン
                Button(
                    onClick = onSave,
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isLockedAppend) {
                            "${selectedCount}枚のカードをデッキに追加"
                        } else {
                            "${selectedCount}枚のカードをデッキに登録"
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(candidates, key = { it.id }) { candidate ->
                CandidateCardItem(
                    candidate = candidate,
                    onToggle = { onToggleSelect(candidate.id) },
                    onEditClick = { editingCandidate = candidate },
                )
            }
        }
    }

    if (showCreateSubjectDialog) {
        AlertDialog(
            onDismissRequest = { showCreateSubjectDialog = false },
            title = { Text("新規科目の作成", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newSubjectNameInput,
                    onValueChange = { newSubjectNameInput = it },
                    label = { Text("科目名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newSubjectNameInput.isNotBlank()) {
                            onCreateSubject(newSubjectNameInput)
                            showCreateSubjectDialog = false
                        }
                    },
                    enabled = newSubjectNameInput.isNotBlank(),
                ) {
                    Text("作成", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateSubjectDialog = false }) {
                    Text("キャンセル")
                }
            },
        )
    }

    val targetCandidate = editingCandidate
    if (targetCandidate != null) {
        CandidateCardEditDialog(
            candidate = targetCandidate,
            onDismiss = { editingCandidate = null },
            onSave = { front, back, supplement ->
                onCandidateChange(targetCandidate.id, front, back, supplement)
                editingCandidate = null
            },
        )
    }
}

@Composable
fun CandidateCardItem(
    candidate: CardCandidateItem,
    onToggle: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentAlpha = if (candidate.isSelected) 1f else 0.55f

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onEditClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (candidate.isSelected) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f)
            },
        ),
        border = if (candidate.isSelected) {
            androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = candidate.isSelected,
                    onCheckedChange = { onToggle() },
                )
                Text(
                    text = candidate.term,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "編集",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp),
            ) {
                Text(
                    text = candidate.description,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 20.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )

                if (candidate.supplement.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(
                            alpha = if (candidate.isSelected) 0.75f else 0.4f,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val primaryColor = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha)
                        val memoText = buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = primaryColor)) {
                                append("メモ: ")
                            }
                            append(candidate.supplement)
                        }
                        Text(
                            text = memoText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CandidateCardEditDialog(
    candidate: CardCandidateItem,
    onDismiss: () -> Unit,
    onSave: (term: String, description: String, supplement: String) -> Unit,
) {
    var term by remember(candidate.id) { mutableStateOf(candidate.term) }
    var description by remember(candidate.id) { mutableStateOf(candidate.description) }
    var supplement by remember(candidate.id) { mutableStateOf(candidate.supplement) }
    val canSave = term.isNotBlank() && description.isNotBlank()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .imePadding(),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "カードを編集",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "閉じる",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    OutlinedTextField(
                        value = term,
                        onValueChange = { term = it },
                        label = { Text("ことば（単語・用語）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 1,
                        maxLines = 3,
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("説明（意味・定義）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                    )
                    OutlinedTextField(
                        value = supplement,
                        onValueChange = { supplement = it },
                        label = { Text("補足・出典メモ") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 8,
                    )
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("キャンセル")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (canSave) {
                                onSave(term.trim(), description.trim(), supplement.trim())
                            }
                        },
                        enabled = canSave,
                    ) {
                        Text("反映", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionSelectionDialog(
    articleTitle: String,
    selectedMode: CardExtractionMode,
    onSelectMode: (CardExtractionMode) -> Unit,
    subjects: List<com.aidomari.app.domain.model.Subject>,
    selectedSubjectId: String?,
    decksForSelectedSubject: List<com.aidomari.app.domain.model.Deck> = emptyList(),
    selectedExistingDeckId: String? = null,
    newDeckName: String,
    selectedStudyDirection: StudyDirection,
    lockedTargetDeckId: String? = null,
    lockedTargetDeckName: String? = null,
    lockedTargetSubjectName: String? = null,
    lockedExtractionMode: CardExtractionMode? = null,
    onSubjectSelect: (String) -> Unit,
    onCreateSubject: (String) -> Unit,
    onExistingDeckSelect: (String) -> Unit = {},
    onDeckNameChange: (String) -> Unit,
    onStudyDirectionSelect: (StudyDirection) -> Unit,
    sections: List<ArticleSection>,
    selectedIndices: Set<Int>,
    completedIndices: Set<Int> = emptySet(),
    onToggleSection: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hasMultipleSections = sections.size >= 2
    val visibleSections = sections.filter { it.index !in completedIndices }
    val selectedSections = visibleSections.filter { it.index in selectedIndices }
    val totalSelectedChars = selectedSections.sumOf { it.charCount }
    val completedCount = sections.count { it.index in completedIndices }

    val isLockedAppend = !lockedTargetDeckId.isNullOrBlank()
    val hasSubject = !selectedSubjectId.isNullOrBlank()
    val selectedExistingDeck = decksForSelectedSubject.firstOrNull { it.id == selectedExistingDeckId }
    val isCreatingNewDeck = selectedExistingDeck == null && newDeckName.isNotBlank()
    val hasDeckSelection = selectedExistingDeck != null || newDeckName.isNotBlank()
    val hasValidDestination = isLockedAppend || (hasSubject && hasDeckSelection)
    val hasValidSections = !hasMultipleSections || selectedSections.isNotEmpty()
    val canConfirm = hasValidDestination && hasValidSections

    var isSubjectDropdownExpanded by remember { mutableStateOf(false) }
    var isDeckDropdownExpanded by remember { mutableStateOf(false) }
    var showCreateSubjectDialog by remember { mutableStateOf(false) }
    var newSubjectNameInput by remember { mutableStateOf("") }
    var showCreateDeckDialog by remember { mutableStateOf(false) }
    var newDeckNameInput by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 760.dp)
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (isLockedAppend || completedCount > 0) "続きのカード作成設定" else "カード作成の設定",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = articleTitle.ifBlank { "無題の記事" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1. 抽出モード（レジューム時は再選択させない）
                    if (lockedExtractionMode == null) {
                        item(key = "mode_selector") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "抽出モード",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ExtractionModeSelectorBar(
                                    selectedMode = selectedMode,
                                    onSelectMode = onSelectMode,
                                )
                            }
                        }
                    }

                    // 2. 保存先設定
                    item(key = "destination_config") {
                        if (isLockedAppend) {
                            val destinationPath = listOfNotNull(
                                lockedTargetSubjectName?.takeIf { it.isNotBlank() },
                                lockedTargetDeckName?.takeIf { it.isNotBlank() },
                            ).joinToString(" / ")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "追加先のデッキ",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = destinationPath,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (lockedExtractionMode != null) {
                                    Text(
                                        text = "抽出モード: ${lockedExtractionMode.label}",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "保存先",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                ExposedDropdownMenuBox(
                                    expanded = isSubjectDropdownExpanded,
                                    onExpandedChange = { isSubjectDropdownExpanded = it },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val currentSubjectName = subjects.firstOrNull { it.id == selectedSubjectId }?.name.orEmpty()
                                    OutlinedTextField(
                                        value = currentSubjectName,
                                        onValueChange = {},
                                        readOnly = true,
                                        placeholder = { Text("科目を選択", fontSize = 12.5.sp) },
                                        textStyle = TextStyle(fontSize = 13.sp),
                                        trailingIcon = {
                                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = isSubjectDropdownExpanded)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                        label = { Text("科目", fontSize = 10.5.sp) },
                                        singleLine = true,
                                    )
                                    ExposedDropdownMenu(
                                        expanded = isSubjectDropdownExpanded,
                                        onDismissRequest = { isSubjectDropdownExpanded = false },
                                    ) {
                                        subjects.forEach { sub ->
                                            DropdownMenuItem(
                                                text = { Text(sub.name) },
                                                onClick = {
                                                    onSubjectSelect(sub.id)
                                                    isSubjectDropdownExpanded = false
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "＋ 新規科目を作成...",
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            },
                                            onClick = {
                                                isSubjectDropdownExpanded = false
                                                newSubjectNameInput = ""
                                                showCreateSubjectDialog = true
                                            },
                                        )
                                    }
                                }

                                ExposedDropdownMenuBox(
                                    expanded = isDeckDropdownExpanded && hasSubject,
                                    onExpandedChange = { expanded ->
                                        if (hasSubject) {
                                            isDeckDropdownExpanded = expanded
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val currentDeckDisplay = when {
                                        selectedExistingDeck != null -> selectedExistingDeck.name
                                        newDeckName.isNotBlank() -> "$newDeckName（新規）"
                                        else -> ""
                                    }
                                    OutlinedTextField(
                                        value = currentDeckDisplay,
                                        onValueChange = {},
                                        readOnly = true,
                                        enabled = hasSubject,
                                        placeholder = {
                                            Text(
                                                text = if (hasSubject) "デッキを選択" else "先に科目を選択",
                                                fontSize = 12.5.sp,
                                            )
                                        },
                                        textStyle = TextStyle(fontSize = 13.sp),
                                        trailingIcon = {
                                            ExposedDropdownMenuDefaults.TrailingIcon(
                                                expanded = isDeckDropdownExpanded && hasSubject,
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                                        label = { Text("デッキ", fontSize = 10.5.sp) },
                                        singleLine = true,
                                    )
                                    ExposedDropdownMenu(
                                        expanded = isDeckDropdownExpanded && hasSubject,
                                        onDismissRequest = { isDeckDropdownExpanded = false },
                                    ) {
                                        decksForSelectedSubject.forEach { deck ->
                                            DropdownMenuItem(
                                                text = { Text(deck.name) },
                                                onClick = {
                                                    onExistingDeckSelect(deck.id)
                                                    isDeckDropdownExpanded = false
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "＋ 新規デッキを作成...",
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            },
                                            onClick = {
                                                isDeckDropdownExpanded = false
                                                newDeckNameInput = newDeckName.ifBlank {
                                                    articleTitle.trim().take(24)
                                                }
                                                showCreateDeckDialog = true
                                            },
                                        )
                                    }
                                }

                                if (isCreatingNewDeck) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = "出題の向き",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        StudyDirectionSelector(
                                            selected = selectedStudyDirection,
                                            onSelect = onStudyDirectionSelect,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. セクション一覧（複数セクション記事のみ・未作成のみ表示）
                    if (hasMultipleSections) {
                        item(key = "section_header") {
                            Column {
                                HorizontalDivider()
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = if (completedCount > 0) {
                                        "作成するセクション（残り ${visibleSections.size}件）"
                                    } else {
                                        "作成するセクション（全${visibleSections.size}件）"
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${selectedSections.size}/${visibleSections.size}件・約${totalSelectedChars}文字",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row {
                                        TextButton(
                                            onClick = { onSelectAll(true) },
                                            modifier = Modifier.height(32.dp),
                                        ) {
                                            Text("すべて選択", fontSize = 11.sp)
                                        }
                                        TextButton(
                                            onClick = { onSelectAll(false) },
                                            modifier = Modifier.height(32.dp),
                                        ) {
                                            Text("解除", fontSize = 11.sp)
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }

                        if (visibleSections.isEmpty()) {
                            item(key = "section_empty") {
                                Text(
                                    text = "未作成のセクションはありません。",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        } else {
                            items(visibleSections, key = { it.index }) { section ->
                                val isSelected = section.index in selectedIndices
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onToggleSection(section.index) }
                                            .padding(vertical = 4.dp, horizontal = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { onToggleSection(section.index) },
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = section.title,
                                                fontSize = 13.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${section.charCount}文字",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.outline,
                                                )
                                                if (section.isReferenceOrFootnote) {
                                                    Text(
                                                        text = "脚注・参考",
                                                        fontSize = 10.sp,
                                                        color = MaterialTheme.colorScheme.tertiary,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f))
                                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("キャンセル")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onConfirm,
                        enabled = canConfirm,
                    ) {
                        Text("作成開始", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showCreateSubjectDialog) {
        AlertDialog(
            onDismissRequest = { showCreateSubjectDialog = false },
            title = { Text("新規科目を作成", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newSubjectNameInput,
                    onValueChange = { newSubjectNameInput = it },
                    label = { Text("科目名") },
                    placeholder = { Text("例: 歴史、プログラミング") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newSubjectNameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreateSubject(trimmed)
                            showCreateSubjectDialog = false
                        }
                    },
                    enabled = newSubjectNameInput.isNotBlank(),
                ) {
                    Text("作成")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateSubjectDialog = false }) {
                    Text("キャンセル")
                }
            },
        )
    }

    if (showCreateDeckDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDeckDialog = false },
            title = { Text("新規デッキを作成", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newDeckNameInput,
                    onValueChange = { newDeckNameInput = it },
                    label = { Text("デッキ名") },
                    placeholder = { Text("新しいデッキ名を入力") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newDeckNameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onDeckNameChange(trimmed)
                            showCreateDeckDialog = false
                        }
                    },
                    enabled = newDeckNameInput.isNotBlank(),
                ) {
                    Text("決定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDeckDialog = false }) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
fun PartialRecoveryDialog(
    cardCount: Int,
    reasonMessage: String?,
    onOpenReview: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
        ),
        title = {
            Text(
                text = "途中まで作成したカードがあります",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!reasonMessage.isNullOrBlank()) {
                    Text(
                        text = reasonMessage,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "完了したセクションから $cardCount 枚のカード候補を取得済みです。これらを確認・保存しますか？",
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(onClick = onOpenReview) {
                Text("候補を確認して保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("破棄する")
            }
        },
    )
}
