package com.aidomari.app.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.aidomari.app.AidomariVersion
import com.aidomari.app.core.ai.FileCardGenerationDraftStore
import com.aidomari.app.core.ai.GeminiApiClientImpl
import com.aidomari.app.core.navigation.FileNavigationStateStore
import com.aidomari.app.core.notice.FileAppNoticeStore
import com.aidomari.app.core.server.LocalIngestServerManager
import com.aidomari.app.core.share.ShareFileContentParser
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.ui.digest.BrowsingDigestViewModel
import com.aidomari.app.ui.navigation.SharedAidomariNavHost
import com.aidomari.app.ui.theme.AidomariTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.UUID

/**
 * Desktop entry point hosting the shared Aidomari Compose UI, local SQLite storage,
 * localhost article ingestion server (`127.0.0.1:8877`), and command-line Markdown/HTML
 * file import (e.g., from OS file explorer "Open with").
 */
fun main(args: Array<String>) {
    val database = DesktopDatabase()
    val wordsRepository = DesktopWordsRepository(database)
    val sourceArticleRepository = DesktopSourceArticleRepository(database)
    val themeConfigStore = DesktopThemeConfigStore()
    val geminiConfigStore = DesktopGeminiConfigStore()
    val noticeStore = FileAppNoticeStore(File(DesktopAppDirs.resolveAppDataDir(), "notices.json"))
    val draftStore = FileCardGenerationDraftStore(File(DesktopAppDirs.resolveAppDataDir(), "generation_draft.json"))
    val navigationStateStore = FileNavigationStateStore(File(DesktopAppDirs.resolveAppDataDir(), "navigation_state.json"))
    val ttsSpeaker = DesktopTtsSpeaker()
    val geminiApiClient = GeminiApiClientImpl()
    val localIngestServerManager = LocalIngestServerManager(sourceArticleRepository)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    localIngestServerManager.startServer()
    val importedFromArgs = ingestCommandLineFiles(args, sourceArticleRepository)
    appScope.launch {
        runCatching { sourceArticleRepository.cleanupOldArticles() }
    }

    application {
        val windowState = rememberWindowState(width = 1100.dp, height = 780.dp)
        val themeConfig by themeConfigStore.themeConfig.collectAsState()
        val digestViewModel = remember {
            BrowsingDigestViewModel(
                sourceArticleRepository = sourceArticleRepository,
                wordsRepository = wordsRepository,
                geminiApiClient = geminiApiClient,
                geminiPreferences = geminiConfigStore,
                appNoticeStore = noticeStore,
                draftStore = draftStore,
            )
        }

        Window(
            onCloseRequest = {
                localIngestServerManager.stopServer()
                ttsSpeaker.shutdown()
                appScope.cancel()
                database.close()
                exitApplication()
            },
            title = "Aidomari (相泊)",
            state = windowState,
        ) {
            AidomariTheme(themeConfig = themeConfig) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    SharedAidomariNavHost(
                        repository = wordsRepository,
                        ttsSpeaker = ttsSpeaker,
                        themeConfigStore = themeConfigStore,
                        geminiConfigStore = geminiConfigStore,
                        sourceArticleRepository = sourceArticleRepository,
                        browsingDigestViewModel = digestViewModel,
                        noticeStore = noticeStore,
                        draftStore = draftStore,
                        geminiApiClient = geminiApiClient,
                        navigationStateStore = navigationStateStore,
                        initialRoute = if (importedFromArgs) "browsing_digest" else null,
                        appVersion = AidomariVersion.DEFAULT_NAME,
                    )
                }
            }
        }
    }
}

internal fun ingestCommandLineFiles(
    args: Array<String>,
    repository: SourceArticleRepository,
): Boolean {
    var imported = false
    val batchTimestamp = System.currentTimeMillis()
    val batchToken = UUID.randomUUID().toString().take(8)
    for ((index, arg) in args.withIndex()) {
        val file = File(arg)
        if (!file.isFile || !file.canRead()) continue
        if (file.length() <= 0L || file.length() > ShareFileContentParser.MAX_FILE_BYTES) continue
        if (!ShareFileContentParser.isSupportedExtension(file.name)) continue

        val parsed = runCatching {
            ShareFileContentParser.parseBytes(
                bytes = file.readBytes(),
                fileName = file.name,
            ).getOrNull()
        }.getOrNull() ?: continue

        val targetUrl = ShareFileContentParser.buildLocalImportUrl(
            fileName = file.name,
            timestampMs = batchTimestamp,
            uniqueSuffix = "$index-$batchToken",
        )
        val result = runBlocking {
            repository.ingestArticle(
                url = targetUrl,
                title = parsed.title,
                content = parsed.content,
            )
        }
        if (result.isSuccess) {
            imported = true
        }
    }
    return imported
}
