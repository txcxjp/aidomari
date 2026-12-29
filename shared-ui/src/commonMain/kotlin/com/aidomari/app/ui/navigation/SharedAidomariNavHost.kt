package com.aidomari.app.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aidomari.app.AidomariVersion
import com.aidomari.app.core.ai.CardGenerationDraftStore
import com.aidomari.app.core.ai.GeminiApiClient
import com.aidomari.app.core.ai.GeminiApiClientImpl
import com.aidomari.app.core.ai.GeminiConfigStore
import com.aidomari.app.core.debug.SugorokuSpeedProvider
import com.aidomari.app.core.navigation.NavigationStateStore
import com.aidomari.app.core.notice.AppNoticeStore
import com.aidomari.app.core.notice.FileAppNoticeStore
import com.aidomari.app.core.notice.NoticeAction
import com.aidomari.app.core.tts.TtsSpeaker
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.ui.calendar.CalendarScreen
import com.aidomari.app.ui.calendar.CalendarViewModel
import com.aidomari.app.ui.card.CardListScreen
import com.aidomari.app.ui.card.CardListViewModel
import com.aidomari.app.ui.deck.DeckListScreen
import com.aidomari.app.ui.deck.DeckViewModel
import com.aidomari.app.ui.digest.BrowsingDigestScreen
import com.aidomari.app.ui.digest.BrowsingDigestViewModel
import com.aidomari.app.ui.notice.NoticeListScreen
import com.aidomari.app.ui.study.BookmarkStudySnapshotStore
import com.aidomari.app.ui.study.StudyScreen
import com.aidomari.app.ui.study.StudyViewModel
import com.aidomari.app.ui.study.reconcileBookmarkSessionOnExit
import com.aidomari.app.ui.subject.SharedSubjectListScreen
import com.aidomari.app.ui.subject.SubjectViewModel
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.AppColorTheme
import com.aidomari.app.ui.theme.LocalThemeConfig
import com.aidomari.app.ui.theme.ThemeConfigStore
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val TRANSITION_DURATION_MS = 280

/**
 * Shared cross-platform navigation host supporting mobile and desktop screens.
 */
@Composable
fun SharedAidomariNavHost(
    repository: WordsRepository,
    ttsSpeaker: TtsSpeaker,
    themeConfigStore: ThemeConfigStore,
    geminiConfigStore: GeminiConfigStore,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    sugorokuSpeedProvider: SugorokuSpeedProvider? = null,
    sourceArticleRepository: SourceArticleRepository? = null,
    browsingDigestViewModel: BrowsingDigestViewModel? = null,
    noticeStore: AppNoticeStore? = null,
    draftStore: CardGenerationDraftStore? = null,
    geminiApiClient: GeminiApiClient = GeminiApiClientImpl(),
    initialRoute: String? = null,
    onInitialRouteHandled: () -> Unit = {},
    appVersion: String = AidomariVersion.DEFAULT_NAME,
    onSugorokuMapClick: (() -> Unit)? = null,
    lockScreenDialogContent: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    navigationStateStore: NavigationStateStore? = null,
    todayProvider: () -> LocalDate = { LogicalDayBoundary.logicalToday() },
    extraRoutes: NavGraphBuilder.(NavHostController) -> Unit = {},
) {
    val resolvedNoticeStore = remember(noticeStore) { noticeStore ?: FileAppNoticeStore() }
    val unreadNoticesCount by resolvedNoticeStore.unreadCount.collectAsState()
    val coroutineScope = rememberCoroutineScope()
    val bookmarkSnapshotStore = remember { BookmarkStudySnapshotStore() }
    val currentNavBackStackEntry by navController.currentBackStackEntryFlow.collectAsState(initial = null)
    LaunchedEffect(currentNavBackStackEntry) {
        // Re-read currentBackStackEntry inside LaunchedEffect so transient states during
        // `popUpTo(STUDY_PATTERN) { inclusive = true }` part transitions stay ignored.
        val settledEntry = navController.currentBackStackEntry
        val settledStudyDeckId = if (settledEntry?.destination?.route == AidomariRoutes.STUDY_PATTERN) {
            settledEntry.arguments?.getString("deckId")?.let(AidomariRoutes::decodeSegment)
        } else {
            null
        }
        val releasedSnapshots = bookmarkSnapshotStore.releaseAllExcept(settledStudyDeckId)
        releasedSnapshots.forEach { released ->
            lateinit var reconcileJob: Job
            reconcileJob = coroutineScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                bookmarkSnapshotStore.awaitPendingWritesAndReconcile(released.deckId) {
                    reconcileBookmarkSessionOnExit(repository, released)
                }
            }
            bookmarkSnapshotStore.trackReconcile(released.deckId, reconcileJob)
            reconcileJob.start()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            bookmarkSnapshotStore.clear()
        }
    }
    val hadInitialDeepLinkAtLaunch = remember(navController) { !initialRoute.isNullOrBlank() }
    var hasCompletedStartupRestore by remember(navController) {
        mutableStateOf(navigationStateStore == null || hadInitialDeepLinkAtLaunch)
    }

    LaunchedEffect(navController, navigationStateStore) {
        if (navigationStateStore != null && !hadInitialDeepLinkAtLaunch && !hasCompletedStartupRestore) {
            val routesToRestore = withContext(Dispatchers.IO) {
                val persisted = navigationStateStore.loadState()
                sanitizeRestorableBackStack(
                    persisted = persisted,
                    repository = repository,
                    hasSugoroku = onSugorokuMapClick != null,
                    hasBrowsingDigest = sourceArticleRepository != null,
                    today = todayProvider(),
                )
            }
            withContext(Dispatchers.Main.immediate) {
                routesToRestore.drop(1).forEach { route ->
                    runCatching {
                        navController.navigate(route) {
                            launchSingleTop = true
                        }
                    }
                }
                hasCompletedStartupRestore = true
            }
        }
    }

    if (navigationStateStore != null && hasCompletedStartupRestore) {
        LaunchedEffect(navController, navigationStateStore) {
            navController.currentBackStack.collect { entries ->
                val concreteRoutes = entries.mapNotNull { resolveConcreteRoute(it) }
                if (concreteRoutes.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        navigationStateStore.saveBackStack(concreteRoutes)
                    }
                    withContext(Dispatchers.Main.immediate) { Unit }
                }
            }
        }
    }

    LaunchedEffect(initialRoute) {
        if (!initialRoute.isNullOrBlank()) {
            when (initialRoute) {
                AidomariRoutes.BROWSING_DIGEST -> AidomariRoutes.navigateToBrowsingDigest(navController)
                AidomariRoutes.NOTICES -> AidomariRoutes.navigateToNotices(navController)
                else -> {
                    if (navController.currentDestination?.route != initialRoute) {
                        navController.navigate(initialRoute) {
                            launchSingleTop = true
                        }
                    }
                }
            }
            onInitialRouteHandled()
        }
    }

    NavHost(
        navController = navController,
        startDestination = AidomariRoutes.SUBJECTS,
        modifier = modifier,
        enterTransition = {
            if (!hasCompletedStartupRestore) {
                EnterTransition.None
            } else {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(TRANSITION_DURATION_MS, easing = FastOutSlowInEasing),
                ) + fadeIn(animationSpec = tween(TRANSITION_DURATION_MS))
            }
        },
        exitTransition = {
            if (!hasCompletedStartupRestore) {
                ExitTransition.None
            } else {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.Start,
                    animationSpec = tween(TRANSITION_DURATION_MS, easing = FastOutSlowInEasing),
                ) + fadeOut(animationSpec = tween(TRANSITION_DURATION_MS))
            }
        },
        popEnterTransition = {
            if (!hasCompletedStartupRestore) {
                EnterTransition.None
            } else {
                slideIntoContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(TRANSITION_DURATION_MS, easing = FastOutSlowInEasing),
                ) + fadeIn(animationSpec = tween(TRANSITION_DURATION_MS))
            }
        },
        popExitTransition = {
            if (!hasCompletedStartupRestore) {
                ExitTransition.None
            } else {
                slideOutOfContainer(
                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                    animationSpec = tween(TRANSITION_DURATION_MS, easing = FastOutSlowInEasing),
                ) + fadeOut(animationSpec = tween(TRANSITION_DURATION_MS))
            }
        },
    ) {
        composable(AidomariRoutes.SUBJECTS) { backStackEntry ->
            val subjectViewModel: SubjectViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                key = AidomariRoutes.SUBJECTS,
            ) {
                SubjectViewModel(
                    repository = repository,
                    sourceArticleRepository = sourceArticleRepository,
                    draftStore = draftStore,
                )
            }
            SharedSubjectListScreen(
                viewModel = subjectViewModel,
                onSubjectClick = { subjectId, subjectName ->
                    navController.navigate(AidomariRoutes.decks(subjectId, subjectName)) {
                        launchSingleTop = true
                    }
                },
                onSubjectResumeClick = { subjectId, subjectName, target ->
                    navController.navigate(AidomariRoutes.decks(subjectId, subjectName)) {
                        launchSingleTop = true
                    }
                    navController.navigate(AidomariRoutes.study(target.deckId, target.partIndex)) {
                        launchSingleTop = true
                    }
                },
                themeConfigStore = themeConfigStore,
                geminiConfigStore = geminiConfigStore,
                onCalendarClick = {
                    navController.navigate(AidomariRoutes.CALENDAR) {
                        launchSingleTop = true
                    }
                },
                onSugorokuMapClick = onSugorokuMapClick,
                onBrowsingDigestClick = {
                    AidomariRoutes.navigateToBrowsingDigest(navController)
                },
                unreadNoticesCount = unreadNoticesCount,
                onNoticesClick = {
                    AidomariRoutes.navigateToNotices(navController)
                },
                lockScreenDialogContent = lockScreenDialogContent,
                geminiApiClient = geminiApiClient,
                appVersion = appVersion,
            )
        }

        composable(AidomariRoutes.NOTICES) {
            NoticeListScreen(
                noticeStore = resolvedNoticeStore,
                onBack = { navController.popBackStack() },
                onActionClick = { action ->
                    when (action) {
                        NoticeAction.OpenBrowsingDigest -> AidomariRoutes.navigateToBrowsingDigest(navController)
                        NoticeAction.OpenSugorokuMap -> onSugorokuMapClick?.invoke()
                        is NoticeAction.OpenSubjectDecks ->
                            navController.navigate(AidomariRoutes.decks(action.subjectId, action.subjectName)) {
                                launchSingleTop = true
                            }
                        is NoticeAction.OpenStudyDeck ->
                            navController.navigate(AidomariRoutes.study(action.deckId, action.partIndex)) {
                                launchSingleTop = true
                            }
                    }
                },
                isSugorokuAvailable = onSugorokuMapClick != null,
            )
        }

        composable(AidomariRoutes.BROWSING_DIGEST) { backStackEntry ->
            val digestViewModel = browsingDigestViewModel ?: viewModel(
                viewModelStoreOwner = backStackEntry,
                key = AidomariRoutes.BROWSING_DIGEST,
            ) {
                BrowsingDigestViewModel(
                    sourceArticleRepository = sourceArticleRepository
                        ?: error("SourceArticleRepository is required"),
                    wordsRepository = repository,
                    geminiApiClient = geminiApiClient,
                    geminiPreferences = geminiConfigStore,
                    appNoticeStore = resolvedNoticeStore,
                    draftStore = draftStore,
                )
            }
            BrowsingDigestScreen(
                viewModel = digestViewModel,
                onBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(AidomariRoutes.SUBJECTS) {
                            popUpTo(AidomariRoutes.BROWSING_DIGEST) { inclusive = true }
                        }
                    }
                },
                geminiConfigStore = geminiConfigStore,
                geminiApiClient = geminiApiClient,
                unreadNoticesCount = unreadNoticesCount,
                onNoticesClick = {
                    AidomariRoutes.navigateToNotices(navController)
                },
            )
        }

        composable(AidomariRoutes.CALENDAR) { backStackEntry ->
            val calendarViewModel: CalendarViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                key = AidomariRoutes.CALENDAR,
            ) {
                CalendarViewModel(repository)
            }
            CalendarScreen(
                viewModel = calendarViewModel,
                onBackClick = { navController.popBackStack() },
            )
        }

        composable(
            route = AidomariRoutes.DECKS_PATTERN,
            arguments = listOf(
                navArgument("subjectId") { type = NavType.StringType },
                navArgument("subjectName") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val rawSubjectId = backStackEntry.arguments?.getString("subjectId") ?: return@composable
            val subjectId = AidomariRoutes.decodeSegment(rawSubjectId)
            val decodedSubjectName = backStackEntry.arguments?.getString("subjectName")
                ?.let(AidomariRoutes::decodeSegment)
                ?.ifBlank { "単語帳" }
                ?: "単語帳"
            val deckViewModel: DeckViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                key = "decks_$subjectId",
            ) {
                DeckViewModel(subjectId, repository)
            }
            val subject by deckViewModel.subject.collectAsState()
            val currentConfig = LocalThemeConfig.current
            val subjectColorTheme = subject?.colorTheme?.let { runCatching { AppColorTheme.valueOf(it) }.getOrNull() }
            val effectiveConfig = if (subjectColorTheme != null) {
                currentConfig.copy(colorTheme = subjectColorTheme)
            } else {
                currentConfig
            }

            AidomariTheme(themeConfig = effectiveConfig) {
                val initialExpandedDeckId = remember(subjectId, navigationStateStore) {
                    navigationStateStore?.getExpandedDeckId(subjectId)
                }
                DeckListScreen(
                    subjectName = subject?.name?.ifBlank { decodedSubjectName } ?: decodedSubjectName,
                    viewModel = deckViewModel,
                    onBack = { navController.popBackStack() },
                    onPartClick = { deckId, partIndex ->
                        navController.navigate(AidomariRoutes.study(deckId, partIndex)) {
                            launchSingleTop = true
                        }
                    },
                    onSpeakText = { text ->
                        ttsSpeaker.speak(text, subject?.ttsLanguage ?: "auto")
                    },
                    onManageCardsClick = { deckId ->
                        navController.navigate(AidomariRoutes.deckCards(deckId)) {
                            launchSingleTop = true
                        }
                    },
                    initialExpandedDeckId = initialExpandedDeckId,
                    onExpandedDeckChanged = { nextExpandedDeckId ->
                        if (navigationStateStore != null) {
                            coroutineScope.launch(Dispatchers.IO) {
                                navigationStateStore.setExpandedDeckId(subjectId, nextExpandedDeckId)
                            }
                        }
                    },
                )
            }
        }

        composable(
            route = AidomariRoutes.DECK_CARDS_PATTERN,
            arguments = listOf(
                navArgument("deckId") { type = NavType.StringType },
            ),
        ) { backStackEntry ->
            val rawDeckId = backStackEntry.arguments?.getString("deckId") ?: return@composable
            val deckId = AidomariRoutes.decodeSegment(rawDeckId)
            val cardListViewModel: CardListViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                key = "cards_$deckId",
            ) {
                CardListViewModel(deckId, repository)
            }
            val cardListState by cardListViewModel.uiState.collectAsState()

            CardListScreen(
                viewModel = cardListViewModel,
                onBack = { navController.popBackStack() },
                onSpeakText = { text ->
                    val rate = cardListState.deck?.speechRate ?: 1.0f
                    val lang = cardListState.subject?.ttsLanguage ?: "auto"
                    ttsSpeaker.setSpeechRate(rate)
                    ttsSpeaker.speak(text, lang)
                },
            )
        }

        composable(
            route = AidomariRoutes.STUDY_PATTERN,
            arguments = listOf(
                navArgument("deckId") { type = NavType.StringType },
                navArgument("partIndex") { type = NavType.IntType },
            ),
        ) { backStackEntry ->
            val rawDeckId = backStackEntry.arguments?.getString("deckId") ?: return@composable
            val deckId = AidomariRoutes.decodeSegment(rawDeckId)
            val partIndex = backStackEntry.arguments?.getInt("partIndex") ?: 0
            val studyViewModel: StudyViewModel = viewModel(
                viewModelStoreOwner = backStackEntry,
                key = "study_${deckId}_$partIndex",
            ) {
                StudyViewModel(
                    repository = repository,
                    sugorokuDebugPreferences = sugorokuSpeedProvider,
                    bookmarkSnapshotStore = bookmarkSnapshotStore,
                )
            }
            val state by studyViewModel.uiState.collectAsState()
            val currentConfig = LocalThemeConfig.current
            val subjectColorTheme = state.subject?.colorTheme?.let { runCatching { AppColorTheme.valueOf(it) }.getOrNull() }
            val effectiveConfig = if (subjectColorTheme != null) {
                currentConfig.copy(colorTheme = subjectColorTheme)
            } else {
                currentConfig
            }

            AidomariTheme(themeConfig = effectiveConfig) {
                StudyScreen(
                    deckId = deckId,
                    partIndex = partIndex,
                    viewModel = studyViewModel,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToPart = { nextPartIndex ->
                        navController.navigate(AidomariRoutes.study(deckId, nextPartIndex)) {
                            popUpTo(AidomariRoutes.STUDY_PATTERN) { inclusive = true }
                        }
                    },
                    onSpeakText = { text ->
                        val currentState = studyViewModel.uiState.value
                        val rate = currentState.deck?.speechRate ?: 1.0f
                        val lang = currentState.subject?.ttsLanguage ?: "auto"
                        ttsSpeaker.setSpeechRate(rate)
                        ttsSpeaker.speak(text, lang)
                    },
                )
            }
        }

        extraRoutes(navController)
    }
}
