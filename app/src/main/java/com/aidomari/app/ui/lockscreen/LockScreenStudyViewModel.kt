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
            var daysAgoCutoff: Long? = null
            var fromDaysAgoCutoffQuery = false
            val card = when (config.target) {
                LockScreenTarget.BOOKMARK_ONLY -> repository.getRandomCard(bookmarkOnly = true)
                LockScreenTarget.DAYS_AGO -> {
                    val cutoffTimestamp = System.currentTimeMillis() -
                        (config.daysThreshold.toLong() * MILLIS_PER_DAY)
                    daysAgoCutoff = cutoffTimestamp
                    val cutoffCard = repository.getRandomCardOverDaysAgo(cutoffTimestamp)
                    if (cutoffCard != null) {
                        fromDaysAgoCutoffQuery = true
                        cutoffCard
                    } else {
                        repository.getOldestStudiedCard()
                    }
                }
                LockScreenTarget.ALL -> repository.getRandomCard(bookmarkOnly = false)
            }
            var lang = "auto"
            var studyDirection = StudyDirection.TERM_TO_DESCRIPTION
            var speechRate = 1.0f
            if (card != null) {
                val deck = repository.getDeckById(card.deckId)
                val parentDirection = deck?.studyDirection ?: StudyDirection.TERM_TO_DESCRIPTION
                if (deck != null) {
                    speechRate = deck.speechRate
                    val subject = repository.getSubjectById(deck.subjectId)
                    if (subject != null) {
                        lang = subject.ttsLanguage
                    }
                }
                studyDirection = when (config.target) {
                    LockScreenTarget.BOOKMARK_ONLY ->
                        card.effectiveBookmarkedDirection(parentDirection)
                    LockScreenTarget.DAYS_AGO ->
                        resolvePastDayDirection(
                            cardId = card.id,
                            parentDirection = parentDirection,
                            cutoffTimestamp = if (fromDaysAgoCutoffQuery) daysAgoCutoff else null,
                        )
                    LockScreenTarget.ALL -> parentDirection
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
                repository.recordStudyLog(
                    cardId = card.id,
                    isCorrect = isCorrect,
                    studyDirection = state.studyDirection,
                )
                if (!isCorrect) {
                    repository.setBookmark(
                        cardId = card.id,
                        isBookmarked = true,
                        bookmarkedDirection = state.studyDirection,
                    )
                }
                repository.recordStudyWalkingProgress(durationSeconds)
            } finally {
                _uiState.update { it.copy(isSubmitting = false) }
            }
            onFinish()
        }
    }

    private suspend fun resolvePastDayDirection(
        cardId: String,
        parentDirection: StudyDirection,
        cutoffTimestamp: Long?,
    ): StudyDirection {
        val logs = repository.getRecentLogsForCard(cardId, limit = 50)
        if (logs.isEmpty()) return parentDirection
        val latestByDirection = logs
            .groupBy { it.studyDirection }
            .mapValues { (_, dirLogs) -> dirLogs.maxOf { it.studiedAt } }
        return if (cutoffTimestamp != null) {
            val qualifying = latestByDirection.filterValues { it <= cutoffTimestamp }
            when {
                parentDirection in qualifying -> parentDirection
                qualifying.isNotEmpty() -> qualifying.minByOrNull { it.value }!!.key
                else -> parentDirection
            }
        } else {
            latestByDirection.minByOrNull { it.value }?.key ?: parentDirection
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
