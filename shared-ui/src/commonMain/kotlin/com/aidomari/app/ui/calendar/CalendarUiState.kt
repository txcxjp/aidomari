package com.aidomari.app.ui.calendar

import com.aidomari.app.domain.model.DailyStudyStats
import com.aidomari.app.domain.model.StudySummaryStats
import java.time.LocalDate
import java.time.YearMonth

enum class DailyWordListCategory {
    LEARNED,
    REVIEWED,
}

data class DailyStudiedWordItem(
    val cardId: String,
    val term: String,
    val description: String,
    val answersCount: Int,
    val correctCount: Int,
    val isDeleted: Boolean = false,
)

data class DailyWordListDialogState(
    val date: LocalDate,
    val category: DailyWordListCategory,
    val words: List<DailyStudiedWordItem>,
    val isLoading: Boolean = false,
)

data class CalendarUiState(
    val currentMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val dailyStatsMap: Map<LocalDate, DailyStudyStats> = emptyMap(),
    val monthSummary: StudySummaryStats = StudySummaryStats(
        studyDaysCount = 0,
        totalLearnedCount = 0,
        totalReviewedCount = 0,
        totalAnswers = 0,
        overallAccuracy = 0f,
    ),
    val selectedDayStats: DailyStudyStats? = null,
    val wordListDialogState: DailyWordListDialogState? = null,
    val isLoading: Boolean = false,
)
