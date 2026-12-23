package com.aidomari.app.ui.lockscreen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.lockscreen.LockScreenPreferences
import com.aidomari.app.core.lockscreen.LockScreenTarget
import com.aidomari.app.core.tts.TtsManager
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LockScreenUiState(
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val card: Card? = null,
    val isFlipped: Boolean = false,
    val studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    val speechRate: Float = 1.0f,
    val ttsLanguage: String = "auto",
)

class LockScreenStudyViewModel(
    private val repository: WordsRepository,
    private val preferences: LockScreenPreferences,
    private val ttsManager: TtsManager? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LockScreenUiState())
    val uiState: StateFlow<LockScreenUiState> = _uiState.asStateFlow()

    private var cardShownAt: Long = System.currentTimeMillis()

    init {
        loadRandomCard()
    }

    fun loadRandomCard() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, isSubmitting = false, isFlipped = false) }
            val config = preferences.config.value
            val card = when (config.target) {
                LockScreenTarget.BOOKMARK_ONLY -> repository.getRandomCard(bookmarkOnly = true)
                LockScreenTarget.DAYS_AGO -> {
                    val cutoffTimestamp = System.currentTimeMillis() -
                        (config.daysThreshold.toLong() * MILLIS_PER_DAY)
                    repository.getRandomCardOverDaysAgo(cutoffTimestamp)
                        ?: repository.getOldestStudiedCard()
                }
                LockScreenTarget.ALL -> repository.getRandomCard(bookmarkOnly = false)
            }
            var lang = "auto"
            var studyDirection = StudyDirection.TERM_TO_DESCRIPTION
            var speechRate = 1.0f
            if (card != null) {
                val deck = repository.getDeckById(card.deckId)
                if (deck != null) {
                    studyDirection = deck.studyDirection
                    speechRate = deck.speechRate
                    val subject = repository.getSubjectById(deck.subjectId)
                    if (subject != null) {
                        lang = subject.ttsLanguage
                    }
                }
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSubmitting = false,
                    card = card,
                    isFlipped = false,
                    studyDirection = studyDirection,
                    speechRate = speechRate,
                    ttsLanguage = lang,
                )
            }
            cardShownAt = System.currentTimeMillis()
        }
    }

    fun flipCard() {
        _uiState.update { it.copy(isFlipped = !it.isFlipped) }
    }

    fun markDone(onFinish: () -> Unit) {
        submitAnswer(isCorrect = true, onFinish = onFinish)
    }

    fun markRetry(onFinish: () -> Unit) {
        submitAnswer(isCorrect = false, onFinish = onFinish)
    }

    private fun submitAnswer(isCorrect: Boolean, onFinish: () -> Unit) {
        val state = _uiState.value
        val card = state.card ?: return
        if (state.isLoading || state.isSubmitting) return

        _uiState.update { it.copy(isSubmitting = true) }
        val durationSeconds = ((System.currentTimeMillis() - cardShownAt) / 1000f).coerceAtLeast(0f)
        viewModelScope.launch {
            try {
                repository.recordStudyLog(card.id, isCorrect = isCorrect)
                if (!isCorrect) {
                    repository.setBookmark(card.id, true)
                }
                repository.recordStudyWalkingProgress(durationSeconds)
            } finally {
                _uiState.update { it.copy(isSubmitting = false) }
            }
            onFinish()
        }
    }

    fun speakText(text: String) {
        ttsManager?.speak(
            text = text,
            languageTag = _uiState.value.ttsLanguage,
            speechRate = _uiState.value.speechRate,
        )
    }

    companion object {
        private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    }
}
