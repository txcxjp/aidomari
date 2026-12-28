package com.aidomari.app

import android.app.Application
import com.aidomari.app.core.ai.AndroidCardGenerationNotificationController
import com.aidomari.app.core.ai.CardGenerationDraftStore
import com.aidomari.app.core.ai.FileCardGenerationDraftStore
import com.aidomari.app.core.ai.GeminiApiClientImpl
import com.aidomari.app.core.ai.GeminiPreferences
import com.aidomari.app.core.database.AidomariDatabase
import com.aidomari.app.core.database.SourceArticleRepositoryImpl
import com.aidomari.app.core.database.WordsRepositoryImpl
import com.aidomari.app.core.debug.SugorokuDebugPreferences
import com.aidomari.app.core.lockscreen.LockScreenPreferences
import com.aidomari.app.core.navigation.FileNavigationStateStore
import com.aidomari.app.core.navigation.NavigationStateStore
import com.aidomari.app.core.notice.AppNoticeStore
import com.aidomari.app.core.notice.FileAppNoticeStore
import com.aidomari.app.core.server.LocalIngestServerManager
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.ui.digest.BrowsingDigestViewModel
import com.aidomari.app.ui.theme.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class AidomariApp : Application() {

    val database: AidomariDatabase by lazy {
        AidomariDatabase.getInstance(this)
    }

    val repository: WordsRepository by lazy {
        WordsRepositoryImpl(database.aidomariDao(), this)
    }

    val sourceArticleRepository: SourceArticleRepository by lazy {
        SourceArticleRepositoryImpl(database.sourceArticleDao())
    }

    val localIngestServerManager: LocalIngestServerManager by lazy {
        LocalIngestServerManager(sourceArticleRepository)
    }

    val themePreferences: ThemePreferences by lazy {
        ThemePreferences(this)
    }

    val lockScreenPreferences: LockScreenPreferences by lazy {
        LockScreenPreferences(this)
    }

    val sugorokuDebugPreferences: SugorokuDebugPreferences by lazy {
        SugorokuDebugPreferences(this)
    }

    val geminiPreferences: GeminiPreferences by lazy {
        GeminiPreferences(this)
    }

    val noticeStore: AppNoticeStore by lazy {
        FileAppNoticeStore(storageFile = File(filesDir, "aidomari_notices.json"))
    }

    val cardGenerationDraftStore: CardGenerationDraftStore by lazy {
        FileCardGenerationDraftStore(storageFile = File(filesDir, "aidomari_generation_draft.json"))
    }

    val navigationStateStore: NavigationStateStore by lazy {
        FileNavigationStateStore(storageFile = File(filesDir, "aidomari_navigation_state.json"))
    }

    val browsingDigestViewModel: BrowsingDigestViewModel by lazy {
        BrowsingDigestViewModel(
            sourceArticleRepository = sourceArticleRepository,
            wordsRepository = repository,
            geminiApiClient = GeminiApiClientImpl(),
            geminiPreferences = geminiPreferences,
            notificationController = AndroidCardGenerationNotificationController(this),
            appNoticeStore = noticeStore,
            draftStore = cardGenerationDraftStore,
        )
    }

    override fun onCreate() {
        super.onCreate()
        localIngestServerManager.startServer()
        if (android.os.Build.FINGERPRINT != "robolectric") {
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { sourceArticleRepository.cleanupOldArticles() }
            }
        }
    }
}
