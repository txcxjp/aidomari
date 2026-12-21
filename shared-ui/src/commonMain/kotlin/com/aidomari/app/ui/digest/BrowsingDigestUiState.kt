package com.aidomari.app.ui.digest

import com.aidomari.app.core.ai.ArticleSection
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import java.util.UUID

data class CardCandidateItem(
    val id: String = UUID.randomUUID().toString(),
    val term: String,
    val description: String,
    val supplement: String = "",
    val isSelected: Boolean = true,
)

data class BrowsingDigestUiState(
    val articles: List<SourceArticle> = emptyList(),
    val pendingCount: Int = 0,
    val selectedMode: CardExtractionMode = CardExtractionMode.SMART,
    val selectedStudyDirection: StudyDirection = StudyDirection.DESCRIPTION_TO_TERM,
    val isGenerating: Boolean = false,
    val generatingArticleId: String? = null,
    val generationProgressMessage: String? = null,
    val generationProgressFraction: Float? = null,
    val sectionPickerArticle: SourceArticle? = null,
    val availableSections: List<ArticleSection> = emptyList(),
    val selectedSectionIndices: Set<Int> = emptySet(),
    val completedSectionIndicesInPicker: Set<Int> = emptySet(),
    val lockedTargetDeckId: String? = null,
    val lockedTargetDeckName: String? = null,
    val lockedTargetSubjectName: String? = null,
    val lockedExtractionMode: CardExtractionMode? = null,
    val isPartialSectionGeneration: Boolean = false,
    val pendingCompletedSectionIndices: Set<Int> = emptySet(),
    val partialRecoveryArticle: SourceArticle? = null,
    val partialRecoveredCards: List<GeneratedCardProposal> = emptyList(),
    val partialRecoveredCompletedSectionIndices: Set<Int> = emptySet(),
    val partialRecoveredDeckName: String = "",
    val partialRecoveryErrorMessage: String? = null,
    val reviewArticle: SourceArticle? = null,
    val candidateCards: List<CardCandidateItem> = emptyList(),
    val subjects: List<Subject> = emptyList(),
    val selectedSubjectId: String? = null,
    val decksForSelectedSubject: List<Deck> = emptyList(),
    val selectedExistingDeckId: String? = null,
    val newDeckName: String = "",
    val isGeminiConfigured: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
) {
    val filteredArticles: List<SourceArticle>
        get() = articles.filter { it.status == ArticleStatus.PENDING }

    val visibleSectionsInPicker: List<ArticleSection>
        get() = availableSections.filter { it.index !in completedSectionIndicesInPicker }

    val selectedCandidateCount: Int
        get() = candidateCards.count { it.isSelected }
}
