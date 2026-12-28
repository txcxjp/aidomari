package com.aidomari.app.ui.subject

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidomari.app.AidomariVersion
import com.aidomari.app.core.ai.GeminiApiClient
import com.aidomari.app.core.ai.GeminiApiClientImpl
import com.aidomari.app.core.ai.GeminiConfigStore
import com.aidomari.app.core.importer.ImportSummary
import com.aidomari.app.core.importer.WordsDataImporter
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.ui.components.MasteryProgressSection
import com.aidomari.app.ui.deck.components.DeckResumeBadge
import com.aidomari.app.ui.platform.PlatformBackHandler
import com.aidomari.app.ui.platform.rememberPlatformJsonFileHandler
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.settings.GeminiSettingsDialog
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.AppColorTheme
import com.aidomari.app.ui.theme.ThemeConfigStore
import com.aidomari.app.ui.theme.ThemePreviews
import com.aidomari.app.ui.theme.ThemeSettingsDialog
import kotlinx.coroutines.launch
import org.jetbrains.compose.ui.tooling.preview.Preview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedSubjectListScreen(
    viewModel: SubjectViewModel,
    onSubjectClick: (subjectId: String, subjectName: String) -> Unit,
    themeConfigStore: ThemeConfigStore,
    geminiConfigStore: GeminiConfigStore,
    modifier: Modifier = Modifier,
    onSubjectResumeClick: (subjectId: String, subjectName: String, target: SubjectResumeTarget) -> Unit = { _, _, _ -> },
    onCalendarClick: () -> Unit = {},
    onSugorokuMapClick: (() -> Unit)? = null,
    onBrowsingDigestClick: () -> Unit = {},
    unreadNoticesCount: Int = 0,
    onNoticesClick: () -> Unit = {},
    lockScreenDialogContent: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    geminiApiClient: GeminiApiClient = GeminiApiClientImpl(),
    appVersion: String = AidomariVersion.DEFAULT_NAME,
) {
    val subjects by viewModel.subjects.collectAsState()
    val archivedSubjects by viewModel.archivedSubjects.collectAsState()
    val pendingArticlesCount by viewModel.pendingArticlesCount.collectAsState()
    val resumeTargets by viewModel.resumeTargets.collectAsState()
    val subjectProgresses by viewModel.subjectProgresses.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.refreshResumeTargets()
    }

    var isArchivedView by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showLockScreenDialog by remember { mutableStateOf(false) }
    var showGeminiDialog by remember { mutableStateOf(false) }
    var subjectToEdit by remember { mutableStateOf<Subject?>(null) }
    var subjectToDelete by remember { mutableStateOf<Subject?>(null) }
    var importTargetSubjectId by remember { mutableStateOf<String?>(null) }
    var pendingFullRestoreJson by remember { mutableStateOf<String?>(null) }

    fun formatImportSuccessMessage(summary: ImportSummary): String = if (summary.isFullRestore) {
        "復元完了: ${summary.decksCount} デッキ / ${summary.cardsCount} 単語（履歴 ${summary.studyLogsCount} 件）"
    } else {
        "インポート完了: ${summary.decksCount} デッキ / ${summary.cardsCount} 単語"
    }

    fun executeImport(jsonString: String, targetSubjectId: String?) {
        viewModel.importData(jsonString, targetSubjectId = targetSubjectId) { result ->
            coroutineScope.launch {
                result.onSuccess { summary ->
                    snackbarHostState.showSnackbar(formatImportSuccessMessage(summary))
                    showImportDialog = false
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("インポート失敗: ${err.message}")
                }
            }
        }
    }

    PlatformBackHandler(enabled = isArchivedView) {
        isArchivedView = false
    }

    val jsonFileHandler = rememberPlatformJsonFileHandler(
        onJsonLoaded = { jsonString ->
            if (WordsDataImporter.isFullBackupJson(jsonString)) {
                pendingFullRestoreJson = jsonString
            } else {
                executeImport(jsonString, importTargetSubjectId)
            }
        },
        onExportContent = { viewModel.exportData() },
        onExportSaved = {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("エクスポート完了: バックアップを保存しました")
            }
        },
        onError = { message ->
            coroutineScope.launch {
                snackbarHostState.showSnackbar(message)
            }
        },
    )

    SubjectListContent(
        subjects = subjects,
        archivedSubjects = archivedSubjects,
        isArchivedView = isArchivedView,
        onSubjectClick = onSubjectClick,
        resumeTargets = resumeTargets,
        subjectProgresses = subjectProgresses,
        onSubjectResumeClick = onSubjectResumeClick,
        onBackFromArchived = { isArchivedView = false },
        onSwitchToArchived = { isArchivedView = true },
        onAddSubjectClick = { showAddDialog = true },
        onImportClick = { showImportDialog = true },
        onExportClick = { jsonFileHandler.launchExport("aidomari_backup.json") },
        onThemeClick = { showThemeDialog = true },
        onCalendarClick = onCalendarClick,
        onSugorokuMapClick = onSugorokuMapClick,
        onBrowsingDigestClick = onBrowsingDigestClick,
        pendingArticlesCount = pendingArticlesCount,
        unreadNoticesCount = unreadNoticesCount,
        onNoticesClick = onNoticesClick,
        onLockScreenClick = if (lockScreenDialogContent != null) {
            { showLockScreenDialog = true }
        } else {
            null
        },
        onAiSettingsClick = { showGeminiDialog = true },
        appVersion = appVersion,
        onArchiveSubject = { subject ->
            viewModel.archiveSubject(subject.id)
            coroutineScope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = "「${subject.name}」をアーカイブしました",
                    actionLabel = "元に戻す",
                )
                if (result == SnackbarResult.ActionPerformed) {
                    viewModel.unarchiveSubject(subject.id)
                }
            }
        },
        onUnarchiveSubject = { subject ->
            viewModel.unarchiveSubject(subject.id)
            coroutineScope.launch {
                snackbarHostState.showSnackbar("「${subject.name}」を元に戻しました")
            }
        },
        onDeleteSubject = { subject ->
            subjectToDelete = subject
        },
        onEditSubject = { subject ->
            subjectToEdit = subject
        },
        onFilePickerClick = {
            jsonFileHandler.launchImport()
        },
        modifier = modifier,
        snackbarHostState = snackbarHostState,
    )

    // Add Subject Dialog
    if (showAddDialog) {
        var subjectName by remember { mutableStateOf("") }
        var selectedLanguage by remember { mutableStateOf("en-US") }
        var selectedColorTheme by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(text = "新規教科の作成") },
            text = {
                Column {
                    OutlinedTextField(
                        value = subjectName,
                        onValueChange = { subjectName = it },
                        label = { Text(text = "教科名（例: 英単語、世界史）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "読み上げ言語（TTS）:",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("en-US" to "英語", "ja-JP" to "日本語", "auto" to "自動").forEach { (code, label) ->
                            OutlinedButton(
                                onClick = { selectedLanguage = code },
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontWeight = if (selectedLanguage == code) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedLanguage == code) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    SubjectColorThemePicker(
                        selectedColorTheme = selectedColorTheme,
                        onColorThemeSelected = { selectedColorTheme = it },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (subjectName.isNotBlank()) {
                            viewModel.createSubject(subjectName, selectedLanguage, selectedColorTheme)
                            showAddDialog = false
                        }
                    },
                ) {
                    Text(text = "作成")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(text = "キャンセル")
                }
            },
        )
    }

    // Edit Subject Dialog
    if (subjectToEdit != null) {
        val target = subjectToEdit!!
        var subjectName by remember(target) { mutableStateOf(target.name) }
        var selectedLanguage by remember(target) { mutableStateOf(target.ttsLanguage) }
        var selectedColorTheme by remember(target) { mutableStateOf(target.colorTheme) }

        AlertDialog(
            onDismissRequest = { subjectToEdit = null },
            title = { Text(text = "教科の編集") },
            text = {
                Column {
                    OutlinedTextField(
                        value = subjectName,
                        onValueChange = { subjectName = it },
                        label = { Text(text = "教科名") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("EditSubjectNameTextField"),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "読み上げ言語（TTS）:",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("en-US" to "英語", "ja-JP" to "日本語", "auto" to "自動").forEach { (code, label) ->
                            OutlinedButton(
                                onClick = { selectedLanguage = code },
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontWeight = if (selectedLanguage == code) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selectedLanguage == code) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    SubjectColorThemePicker(
                        selectedColorTheme = selectedColorTheme,
                        onColorThemeSelected = { selectedColorTheme = it },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (subjectName.isNotBlank()) {
                            viewModel.updateSubject(target.id, subjectName, selectedLanguage, selectedColorTheme)
                            subjectToEdit = null
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar("「$subjectName」に更新しました")
                            }
                        }
                    },
                    modifier = Modifier.testTag("SaveEditSubjectButton"),
                ) {
                    Text(text = "保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { subjectToEdit = null }) {
                    Text(text = "キャンセル")
                }
            },
        )
    }

    // Import Dialog
    if (showImportDialog) {
        var jsonText by remember { mutableStateOf("") }
        var selectedTargetSubjectId by remember { mutableStateOf<String?>(null) }
        var showSubjectDropdown by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(text = "データインポート") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "現行アプリ（Elm）のエクスポートファイルや単語帳JSONを取り込みます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (subjects.isNotEmpty()) {
                        Text(
                            text = "インポート先教科:",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp),
                        )
                        val targetSubjectName = subjects.find { it.id == selectedTargetSubjectId }?.name
                            ?: "＋ 新規教科として作成"
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showSubjectDropdown = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ImportTargetSubjectSelector"),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = targetSubjectName,
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Start,
                                )
                            }
                            DropdownMenu(
                                expanded = showSubjectDropdown,
                                onDismissRequest = { showSubjectDropdown = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("＋ 新規教科として作成") },
                                    onClick = {
                                        selectedTargetSubjectId = null
                                        importTargetSubjectId = null
                                        showSubjectDropdown = false
                                    },
                                )
                                subjects.forEach { sub ->
                                    DropdownMenuItem(
                                        text = { Text(sub.name) },
                                        onClick = {
                                            selectedTargetSubjectId = sub.id
                                            importTargetSubjectId = sub.id
                                            showSubjectDropdown = false
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Prominent File Selection Button
                    Button(
                        onClick = {
                            importTargetSubjectId = selectedTargetSubjectId
                            jsonFileHandler.launchImport()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = "ファイルを選択してインポート",
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "または JSON テキストを直接貼り付け",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = { jsonText = it },
                        label = { Text(text = "JSON テキスト") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (jsonText.isNotBlank()) {
                            if (WordsDataImporter.isFullBackupJson(jsonText)) {
                                pendingFullRestoreJson = jsonText
                            } else {
                                executeImport(jsonText, selectedTargetSubjectId)
                            }
                        }
                    },
                    enabled = jsonText.isNotBlank(),
                ) {
                    Text(text = "テキストから取り込み")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(text = "閉じる")
                }
            },
        )
    }

    // Full backup (v2) restore confirmation dialog
    val restoreJson = pendingFullRestoreJson
    if (restoreJson != null) {
        AlertDialog(
            onDismissRequest = { pendingFullRestoreJson = null },
            title = { Text(text = "バックアップから復元しますか？") },
            text = {
                Text(
                    text = "フルバックアップ（v2）ファイルが選択されました。復元を実行すると、現在の教科・デッキ・カード・学習履歴・すごろく進捗・取り込み記事がバックアップの内容で置き換わります。",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingFullRestoreJson = null
                        executeImport(restoreJson, targetSubjectId = null)
                    },
                ) {
                    Text(text = "復元する")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingFullRestoreJson = null }) {
                    Text(text = "キャンセル")
                }
            },
        )
    }

    // Delete confirmation dialog (only accessible from Archived view)
    if (subjectToDelete != null) {
        val target = subjectToDelete!!
        AlertDialog(
            onDismissRequest = { subjectToDelete = null },
            title = { Text(text = "教科を完全に削除") },
            text = {
                Text(text = "「${target.name}」および所属するすべてのデッキ・単語カードを完全に削除しますか？\nこの操作は取り消せません。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSubject(target.id)
                        subjectToDelete = null
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("「${target.name}」を完全に削除しました")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(text = "完全に削除する")
                }
            },
            dismissButton = {
                TextButton(onClick = { subjectToDelete = null }) {
                    Text(text = "キャンセル")
                }
            },
        )
    }

    // Theme Settings Dialog
    if (showThemeDialog) {
        val currentConfig by themeConfigStore.themeConfig.collectAsState()
        ThemeSettingsDialog(
            currentConfig = currentConfig,
            onConfigChanged = { themeConfigStore.setThemeConfig(it) },
            onDismissRequest = { showThemeDialog = false },
        )
    }

    // Lock Screen Study Settings Dialog (Android only)
    if (showLockScreenDialog && lockScreenDialogContent != null) {
        lockScreenDialogContent { showLockScreenDialog = false }
    }

    // Gemini AI Settings Dialog
    if (showGeminiDialog) {
        val geminiConfig by geminiConfigStore.config.collectAsState()
        val geminiClient = remember(geminiApiClient) { geminiApiClient }
        GeminiSettingsDialog(
            config = geminiConfig,
            onConfigChanged = { geminiConfigStore.updateConfig(it) },
            onTestConnection = { key, model -> geminiClient.testConnection(key, model) },
            onFetchModels = { key -> geminiClient.fetchAvailableModels(key) },
            onDismissRequest = { showGeminiDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectListContent(
    subjects: List<Subject>,
    archivedSubjects: List<Subject>,
    isArchivedView: Boolean,
    onSubjectClick: (subjectId: String, subjectName: String) -> Unit,
    onBackFromArchived: () -> Unit,
    onSwitchToArchived: () -> Unit,
    onAddSubjectClick: () -> Unit,
    onImportClick: () -> Unit,
    onExportClick: () -> Unit,
    onThemeClick: () -> Unit,
    onArchiveSubject: (Subject) -> Unit,
    onUnarchiveSubject: (Subject) -> Unit,
    onDeleteSubject: (Subject) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onFilePickerClick: (() -> Unit)? = null,
    resumeTargets: Map<String, SubjectResumeTarget> = emptyMap(),
    subjectProgresses: Map<String, SubjectProgressUiModel> = emptyMap(),
    onSubjectResumeClick: (subjectId: String, subjectName: String, target: SubjectResumeTarget) -> Unit = { _, _, _ -> },
    onEditSubject: (Subject) -> Unit = {},
    onLockScreenClick: (() -> Unit)? = null,
    onAiSettingsClick: () -> Unit = {},
    onCalendarClick: () -> Unit = {},
    onSugorokuMapClick: (() -> Unit)? = null,
    onBrowsingDigestClick: () -> Unit = {},
    pendingArticlesCount: Int = 0,
    unreadNoticesCount: Int = 0,
    onNoticesClick: () -> Unit = {},
    appVersion: String = AidomariVersion.DEFAULT_NAME,
) {
    var showTopBarMenu by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (isArchivedView) {
                TopAppBar(
                    title = {
                        Text(
                            text = "アーカイブ済み教科",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBackFromArchived) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "相泊",
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "v$appVersion",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        if (onSugorokuMapClick != null) {
                            IconButton(
                                onClick = onSugorokuMapClick,
                                modifier = Modifier.testTag("SugorokuMapButton"),
                            ) {
                                Text(
                                    text = "🗺️",
                                    fontSize = 20.sp,
                                )
                            }
                        }
                        IconButton(
                            onClick = onCalendarClick,
                            modifier = Modifier.testTag("CalendarButton"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = "学習カレンダー",
                            )
                        }
                        IconButton(
                            onClick = onNoticesClick,
                            modifier = Modifier.testTag("HomeNoticesButton"),
                        ) {
                            Box {
                                Icon(
                                    imageVector = Icons.Default.Notifications,
                                    contentDescription = "お知らせ",
                                )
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
                        Box {
                            IconButton(
                                onClick = { showTopBarMenu = true },
                                modifier = Modifier.testTag("TopBarMenuButton"),
                            ) {
                                Box {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "メニュー",
                                    )
                                    if (pendingArticlesCount > 0) {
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
                            DropdownMenu(
                                expanded = showTopBarMenu,
                                onDismissRequest = { showTopBarMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        val label = if (pendingArticlesCount > 0) {
                                            "自動デッキ作成 (${pendingArticlesCount}件未処理)"
                                        } else {
                                            "自動デッキ作成"
                                        }
                                        Text(text = label)
                                    },
                                    modifier = Modifier.testTag("MenuBrowsingDigestItem"),
                                    leadingIcon = {
                                        Text(text = "📰", fontSize = 16.sp)
                                    },
                                    onClick = {
                                        showTopBarMenu = false
                                        onBrowsingDigestClick()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(text = "テーマ設定") },
                                    modifier = Modifier.testTag("MenuThemeSettingsItem"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Palette,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showTopBarMenu = false
                                        onThemeClick()
                                    },
                                )
                                if (onLockScreenClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(text = "ロック画面学習設定") },
                                        modifier = Modifier.testTag("MenuLockScreenSettingsItem"),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showTopBarMenu = false
                                            onLockScreenClick()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(text = "Gemini API設定") },
                                    modifier = Modifier.testTag("MenuAiSettingsItem"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showTopBarMenu = false
                                        onAiSettingsClick()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(text = "インポート") },
                                    modifier = Modifier.testTag("MenuImportItem"),
                                    onClick = {
                                        showTopBarMenu = false
                                        onImportClick()
                                    },
                                )
                                if (subjects.isNotEmpty() || archivedSubjects.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text(text = "エクスポート") },
                                        modifier = Modifier.testTag("MenuExportItem"),
                                        onClick = {
                                            showTopBarMenu = false
                                            onExportClick()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        val archiveLabel = if (archivedSubjects.isNotEmpty()) {
                                            "アーカイブ済み教科 (${archivedSubjects.size})"
                                        } else {
                                            "アーカイブ済み教科"
                                        }
                                        Text(text = archiveLabel)
                                    },
                                    modifier = Modifier.testTag("TopBarArchivedButton"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Archive,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showTopBarMenu = false
                                        onSwitchToArchived()
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!isArchivedView) {
                FloatingActionButton(
                    onClick = onAddSubjectClick,
                    modifier = Modifier.testTag("AddSubjectFab"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add Subject",
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (isArchivedView) {
                // Archived Subjects List
                if (archivedSubjects.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "アーカイブされた教科はありません",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(archivedSubjects, key = { it.id }) { subject ->
                            val subjectTheme = subject.colorTheme?.let { themeName ->
                                try {
                                    AppColorTheme.valueOf(themeName)
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            val accentColor = subjectTheme?.previewColor ?: MaterialTheme.colorScheme.primary

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSubjectClick(subject.id, subject.name) },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(accentColor.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Book,
                                                contentDescription = null,
                                                tint = accentColor,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(14.dp))

                                        Column {
                                            Text(
                                                text = subject.name,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 20.sp,
                                                ),
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                                ) {
                                                    Text(
                                                        text = "アーカイブ済み",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        var showMenu by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(
                                                onClick = { showMenu = true },
                                                modifier = Modifier
                                                    .testTag("ArchivedSubjectMoreOptionsButton_${subject.id}")
                                                    .semantics { contentDescription = "Archived Subject More Options" },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.MoreVert,
                                                    contentDescription = "Archived Subject More Options",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = showMenu,
                                                onDismissRequest = { showMenu = false },
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("元に戻す") },
                                                    modifier = Modifier.testTag("UnarchiveMenuItem_${subject.id}"),
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Default.Unarchive,
                                                            contentDescription = null,
                                                        )
                                                    },
                                                    onClick = {
                                                        showMenu = false
                                                        onUnarchiveSubject(subject)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = "教科を完全に削除",
                                                            color = MaterialTheme.colorScheme.error,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("DeleteSubjectMenuItem_${subject.id}"),
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Default.Delete,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.error,
                                                        )
                                                    },
                                                    onClick = {
                                                        showMenu = false
                                                        onDeleteSubject(subject)
                                                    },
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Active Subjects List
                if (subjects.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (archivedSubjects.isNotEmpty()) {
                            Text(
                                text = "アクティブな教科がありません",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onSwitchToArchived,
                                modifier = Modifier.testTag("ArchivedEmptyViewButton"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Archive,
                                    contentDescription = null,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = "アーカイブされた教科を見る (${archivedSubjects.size}件)")
                            }
                        } else {
                            Text(
                                text = "教科が登録されていません",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "端末内の単語帳ファイル（.json / .txt）を選択するか、\n右下の ＋ ボタンから教科を作成してください。",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.outline,
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            if (onFilePickerClick != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onFilePickerClick) {
                                        Text(text = "ファイルを選択してインポート")
                                    }
                                }
                            }
                            if (unreadNoticesCount > 0) {
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = onNoticesClick,
                                    modifier = Modifier.testTag("EmptyStateNoticesButton"),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Notifications,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = "お知らせ (${unreadNoticesCount}件未読)")
                                }
                            }
                            if (pendingArticlesCount > 0) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = onBrowsingDigestClick,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(text = "📰", fontSize = 16.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = "自動デッキ作成 (${pendingArticlesCount}件)")
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (unreadNoticesCount > 0) {
                            item(key = "unread_notices_banner") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onNoticesClick() }
                                        .testTag("UnreadNoticesBanner"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Notifications,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "未読のお知らせが ${unreadNoticesCount}件 あります",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                            Text(
                                                text = "タップして詳細を確認",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                        if (pendingArticlesCount > 0) {
                            item(key = "browsing_digest_banner") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onBrowsingDigestClick() },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(text = "📰", fontSize = 24.sp)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "自動デッキ作成",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            Text(
                                                text = "${pendingArticlesCount}件の記事が待機中・タップして作成",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                        }

                        items(subjects, key = { it.id }) { subject ->
                            val subjectTheme = subject.colorTheme?.let { themeName ->
                                try {
                                    AppColorTheme.valueOf(themeName)
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            val accentColor = subjectTheme?.previewColor ?: MaterialTheme.colorScheme.primary
                            val resumeTarget = resumeTargets[subject.id]
                            val subjectProgress = subjectProgresses[subject.id]

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSubjectClick(subject.id, subject.name) },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                ),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(accentColor.copy(alpha = 0.16f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Book,
                                                    contentDescription = null,
                                                    tint = accentColor,
                                                    modifier = Modifier.size(24.dp),
                                                )
                                            }

                                            Spacer(modifier = Modifier.width(14.dp))

                                            Text(
                                                text = subject.name,
                                                style = MaterialTheme.typography.titleLarge.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 20.sp,
                                                ),
                                            )
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            var showMenu by remember { mutableStateOf(false) }
                                            Box {
                                                IconButton(
                                                    onClick = { showMenu = true },
                                                    modifier = Modifier
                                                        .testTag("SubjectMoreOptionsButton_${subject.id}")
                                                        .semantics { contentDescription = "Subject More Options" },
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = "Subject More Options",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                DropdownMenu(
                                                    expanded = showMenu,
                                                    onDismissRequest = { showMenu = false },
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("教科を編集") },
                                                        modifier = Modifier.testTag("EditSubjectMenuItem_${subject.id}"),
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Default.Edit,
                                                                contentDescription = null,
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            onEditSubject(subject)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("教科をアーカイブ") },
                                                        leadingIcon = {
                                                            Icon(
                                                                imageVector = Icons.Default.Archive,
                                                                contentDescription = null,
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            onArchiveSubject(subject)
                                                        },
                                                    )
                                                }
                                            }
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    if (subjectProgress != null && subjectProgress.activeCardCount > 0) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        MasteryProgressSection(
                                            masteryRate = subjectProgress.masteryRate,
                                            learnedCount = subjectProgress.activeLearnedCardCount,
                                            totalCount = subjectProgress.activeCardCount,
                                            isAllCompleted = subjectProgress.isAllCompleted,
                                            trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f),
                                            modifier = Modifier.testTag("SubjectProgress_${subject.id}"),
                                        )
                                    }

                                    if (resumeTarget != null) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surface)
                                                .clickable { onSubjectResumeClick(subject.id, subject.name, resumeTarget) }
                                                .testTag("SubjectResumeButton_${subject.id}")
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 12.dp),
                                            ) {
                                                Text(
                                                    text = resumeTarget.deckName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = "Part ${resumeTarget.partIndex + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                            DeckResumeBadge(
                                                completedCount = resumeTarget.completedCount,
                                                totalCount = resumeTarget.totalCount,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@ThemePreviews
@Composable
private fun SubjectListContentPreview() {
    AidomariTheme {
        val sampleSubjects = PreviewSampleData.sampleSubjects
        SubjectListContent(
            subjects = sampleSubjects,
            archivedSubjects = emptyList(),
            isArchivedView = false,
            onSubjectClick = { _, _ -> },
            resumeTargets = sampleSubjects.firstOrNull()?.let { first ->
                mapOf(
                    first.id to SubjectResumeTarget(
                        deckId = "deck-preview",
                        partIndex = 1,
                        deckName = "基礎単語",
                        completedCount = 3,
                        totalCount = 10,
                    ),
                )
            }.orEmpty(),
            subjectProgresses = sampleSubjects.firstOrNull()?.let { first ->
                mapOf(
                    first.id to SubjectProgressUiModel(
                        activeCardCount = 100,
                        activeLearnedCardCount = 42,
                        totalCardCount = 100,
                    ),
                )
            }.orEmpty(),
            onBackFromArchived = {},
            onSwitchToArchived = {},
            onAddSubjectClick = {},
            onImportClick = {},
            onExportClick = {},
            onThemeClick = {},
            onArchiveSubject = {},
            onUnarchiveSubject = {},
            onDeleteSubject = {},
        )
    }
}

@Preview
@Composable
private fun SubjectListContentEmptyPreview() {
    AidomariTheme {
        SubjectListContent(
            subjects = emptyList(),
            archivedSubjects = emptyList(),
            isArchivedView = false,
            onSubjectClick = { _, _ -> },
            onBackFromArchived = {},
            onSwitchToArchived = {},
            onAddSubjectClick = {},
            onImportClick = {},
            onExportClick = {},
            onThemeClick = {},
            onArchiveSubject = {},
            onUnarchiveSubject = {},
            onDeleteSubject = {},
        )
    }
}

@Preview
@Composable
private fun SubjectListContentArchivedPreview() {
    AidomariTheme {
        SubjectListContent(
            subjects = emptyList(),
            archivedSubjects = listOf(PreviewSampleData.sampleSubjects.first().copy(isArchived = true)),
            isArchivedView = true,
            onSubjectClick = { _, _ -> },
            onBackFromArchived = {},
            onSwitchToArchived = {},
            onAddSubjectClick = {},
            onImportClick = {},
            onExportClick = {},
            onThemeClick = {},
            onArchiveSubject = {},
            onUnarchiveSubject = {},
            onDeleteSubject = {},
        )
    }
}

@Composable
private fun SubjectColorThemePicker(
    selectedColorTheme: String?,
    onColorThemeSelected: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = "カラーテーマ:",
            style = MaterialTheme.typography.labelMedium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isDefaultSelected = selectedColorTheme == null
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = if (isDefaultSelected) 2.5.dp else 1.dp,
                        color = if (isDefaultSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        shape = CircleShape,
                    )
                    .testTag("ColorThemeOption_DEFAULT")
                    .clickable { onColorThemeSelected(null) },
                contentAlignment = Alignment.Center,
            ) {
                if (isDefaultSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "標準テーマ",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(
                        text = "標準",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AppColorTheme.entries.forEach { theme ->
                val isSelected = selectedColorTheme == theme.name
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(theme.previewColor)
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                            shape = CircleShape,
                        )
                        .testTag("ColorThemeOption_${theme.name}")
                        .clickable { onColorThemeSelected(theme.name) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = theme.displayName,
                            modifier = Modifier.size(18.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}
