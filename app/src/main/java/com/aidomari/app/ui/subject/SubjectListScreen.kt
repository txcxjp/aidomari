package com.aidomari.app.ui.subject

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.aidomari.app.AidomariApp
import com.aidomari.app.BuildConfig
import com.aidomari.app.core.ai.GeminiConfigStore
import com.aidomari.app.core.ai.GeminiPreferences
import com.aidomari.app.core.lockscreen.LockScreenPreferences
import com.aidomari.app.ui.lockscreen.LockScreenSettingsDialog
import com.aidomari.app.ui.theme.ThemeConfigStore
import com.aidomari.app.ui.theme.ThemePreferences

@Composable
fun SubjectListScreen(
    viewModel: SubjectViewModel,
    onSubjectClick: (subjectId: String, subjectName: String) -> Unit,
    modifier: Modifier = Modifier,
    onSubjectResumeClick: (subjectId: String, subjectName: String, target: SubjectResumeTarget) -> Unit = { _, _, _ -> },
    onCalendarClick: () -> Unit = {},
    onSugorokuMapClick: () -> Unit = {},
    onBrowsingDigestClick: () -> Unit = {},
    onNoticesClick: () -> Unit = {},
    themePreferences: ThemeConfigStore? = null,
    lockScreenPreferences: LockScreenPreferences? = null,
    geminiPreferences: GeminiConfigStore? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as? AidomariApp
    val resolvedThemeStore = themePreferences ?: remember(app) { app?.themePreferences ?: ThemePreferences(context) }
    val resolvedGeminiStore = geminiPreferences ?: remember(app) { app?.geminiPreferences ?: GeminiPreferences(context) }
    val unreadNoticesCount = app?.noticeStore?.unreadCount?.collectAsState()?.value ?: 0

    SharedSubjectListScreen(
        viewModel = viewModel,
        onSubjectClick = onSubjectClick,
        themeConfigStore = resolvedThemeStore,
        geminiConfigStore = resolvedGeminiStore,
        modifier = modifier,
        onSubjectResumeClick = onSubjectResumeClick,
        onCalendarClick = onCalendarClick,
        onSugorokuMapClick = onSugorokuMapClick,
        onBrowsingDigestClick = onBrowsingDigestClick,
        unreadNoticesCount = unreadNoticesCount,
        onNoticesClick = onNoticesClick,
        appVersion = BuildConfig.VERSION_NAME,
        lockScreenDialogContent = { onDismiss ->
            val actualLockPrefs = lockScreenPreferences ?: remember {
                (context.applicationContext as? AidomariApp)?.lockScreenPreferences
                    ?: LockScreenPreferences(context)
            }
            val currentLockConfig by actualLockPrefs.config.collectAsState()
            LockScreenSettingsDialog(
                config = currentLockConfig,
                onConfigChanged = { actualLockPrefs.updateConfig(it) },
                onDismissRequest = onDismiss,
            )
        },
    )
}
