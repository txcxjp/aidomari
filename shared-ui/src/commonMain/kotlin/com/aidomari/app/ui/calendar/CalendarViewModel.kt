package com.aidomari.app.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DailyStudyStats
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.StudyStatsCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class CalendarViewModel(
    private val repository: WordsRepository,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val nowProvider: () -> ZonedDateTime = { ZonedDateTime.now(zoneId) },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LogicalDayBoundary.logicalToday(zoneId, nowProvider()).let { initialToday ->
            CalendarUiState(
                today = initialToday,
                currentMonth = YearMonth.from(initialToday),
                selectedDate = initialToday,
            )
        },
    )
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    private var latestLogs: List<CardStudyLog> = emptyList()
    private var wordListJob: Job? = null

    init {
        loadStudyLogs()
    }

    private fun loadStudyLogs() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.getAllStudyLogsFlow().collect { logs ->
                latestLogs = logs
                val dailyStats = StudyStatsCalculator.calculateDailyStats(logs, zoneId)
                val today = LogicalDayBoundary.logicalToday(zoneId, nowProvider())
                _uiState.update { current ->
                    val monthDailyStats = filterMonthStats(dailyStats, current.currentMonth)
                    val summary = StudyStatsCalculator.calculateSummaryStats(monthDailyStats.values)
                    val selectedStats = dailyStats[current.selectedDate]
                    current.copy(
                        today = today,
                        dailyStatsMap = dailyStats,
                        monthSummary = summary,
                        selectedDayStats = selectedStats,
                        isLoading = false,
                    )
                }
            }
        }
    }

    fun selectDate(date: LocalDate) {
        wordListJob?.cancel()
        _uiState.update { current ->
            current.copy(
                selectedDate = date,
                selectedDayStats = current.dailyStatsMap[date],
                wordListDialogState = null,
            )
        }
    }

    fun openWordList(category: DailyWordListCategory) {
        val current = _uiState.value
        val stats = current.selectedDayStats ?: return
        val targetCardIds = when (category) {
            DailyWordListCategory.LEARNED -> stats.learnedCardIds
            DailyWordListCategory.REVIEWED -> stats.reviewedCardIds
        }
        if (targetCardIds.isEmpty()) return

        val selectedDate = current.selectedDate
        val logsOnDateByCardId = latestLogs
            .filter { log ->
                LogicalDayBoundary.logicalDateOf(log.studiedAt, zoneId) == selectedDate
            }
            .groupBy { it.cardId }

        wordListJob?.cancel()
        _uiState.update {
            it.copy(
                wordListDialogState = DailyWordListDialogState(
                    date = selectedDate,
                    category = category,
                    words = emptyList(),
                    isLoading = true,
                ),
            )
        }

        wordListJob = viewModelScope.launch {
            val items = targetCardIds.map { cardId ->
                val card = repository.getCardById(cardId)
                val cardLogs = logsOnDateByCardId[cardId].orEmpty()
                DailyStudiedWordItem(
                    cardId = cardId,
                    term = card?.term ?: "削除済みのカード",
                    description = card?.description.orEmpty(),
                    answersCount = cardLogs.size,
                    correctCount = cardLogs.count { it.isCorrect },
                    isDeleted = card == null,
                )
            }
            _uiState.update { state ->
                val active = state.wordListDialogState
                if (active != null && active.date == selectedDate && active.category == category) {
                    state.copy(
                        wordListDialogState = active.copy(
                            words = items,
                            isLoading = false,
                        ),
                    )
                } else {
                    state
                }
            }
        }
    }

    fun dismissWordListDialog() {
        wordListJob?.cancel()
        _uiState.update { it.copy(wordListDialogState = null) }
    }

    fun previousMonth() {
        _uiState.update { current ->
            val prev = current.currentMonth.minusMonths(1)
            val monthStats = filterMonthStats(current.dailyStatsMap, prev)
            val summary = StudyStatsCalculator.calculateSummaryStats(monthStats.values)
            current.copy(
                currentMonth = prev,
                monthSummary = summary,
            )
        }
    }

    fun nextMonth() {
        _uiState.update { current ->
            val next = current.currentMonth.plusMonths(1)
            val monthStats = filterMonthStats(current.dailyStatsMap, next)
            val summary = StudyStatsCalculator.calculateSummaryStats(monthStats.values)
            current.copy(
                currentMonth = next,
                monthSummary = summary,
            )
        }
    }

    fun setMonth(yearMonth: YearMonth) {
        _uiState.update { current ->
            val monthStats = filterMonthStats(current.dailyStatsMap, yearMonth)
            val summary = StudyStatsCalculator.calculateSummaryStats(monthStats.values)
            current.copy(
                currentMonth = yearMonth,
                monthSummary = summary,
            )
        }
    }

    private fun filterMonthStats(
        allStats: Map<LocalDate, DailyStudyStats>,
        month: YearMonth,
    ): Map<LocalDate, DailyStudyStats> = allStats.filter { (date, _) ->
        date.year == month.year && date.month == month.month
    }
}
