package com.aidomari.app.ui.lockscreen

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.aidomari.app.AidomariApp
import com.aidomari.app.core.tts.TtsManager
import com.aidomari.app.ui.theme.AidomariTheme

class LockScreenStudyActivity : ComponentActivity() {

    private var ttsManager: TtsManager? = null
    private var isClosingRecorded = false

    private val viewModel: LockScreenStudyViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as AidomariApp
                LockScreenStudyViewModel(
                    repository = app.repository,
                    preferences = app.lockScreenPreferences,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setupLockScreenFlags()

        ttsManager = TtsManager(this)

        setContent {
            val uiState by viewModel.uiState.collectAsState()

            LaunchedEffect(uiState.isLoading, uiState.card) {
                if (!uiState.isLoading && uiState.card == null) {
                    finish()
                }
            }

            BackHandler {
                closeStudyScreen()
            }

            AidomariTheme {
                LockScreenStudyContent(
                    uiState = uiState,
                    onFlip = { viewModel.flipCard() },
                    onDone = { viewModel.markDone { closeStudyScreen() } },
                    onRetry = { viewModel.markRetry { closeStudyScreen() } },
                    onSpeak = { text ->
                        ttsManager?.speak(
                            text = text,
                            languageTag = uiState.ttsLanguage,
                            speechRate = uiState.speechRate,
                        )
                    },
                    onDismiss = { closeStudyScreen() },
                )
            }
        }
    }

    private fun closeStudyScreen() {
        if (!isClosingRecorded && viewModel.uiState.value.card != null) {
            isClosingRecorded = true
            (application as? AidomariApp)?.lockScreenPreferences?.recordCardClosed()
        }
        finish()
    }

    private fun setupLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        isClosingRecorded = false
        viewModel.loadRandomCard()
    }

    override fun onDestroy() {
        ttsManager?.shutdown()
        ttsManager = null
        super.onDestroy()
    }
}
