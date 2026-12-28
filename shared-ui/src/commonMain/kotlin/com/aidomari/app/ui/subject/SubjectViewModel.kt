package com.aidomari.app.ui.subject

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aidomari.app.core.ai.CardGenerationDraftStore
import com.aidomari.app.core.importer.ImportSummary
import com.aidomari.app.core.importer.WordsDataExporter
import com.aidomari.app.core.importer.WordsDataImporter
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.PastDayGroup
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.LogicalDayBoundary
import com.aidomari.app.domain.util.PastDayDecksCalculator
import com.aidomari.app.ui.deck.DeckPartWithSession
import com.aidomari.app.ui.deck.buildDeckPartModels
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

@Immutable
data class SubjectResumeTarget(
    val deckId: String,
    val partIndex: Int,
)

@OptIn(ExperimentalCoroutinesApi::class)
class SubjectViewModel(
    private val repository: WordsRepository,
    importer: WordsDataImporter? = null,
    exporter: WordsDataExporter? = null,
    private val sourceArticleRepository: SourceArticleRepository? = null,
    draftStore: CardGenerationDraftStore? = null,
    private val todayProvider: () -> LocalDate = { LogicalDayBoundary.logicalToday() },
) : ViewModel() {

    private val resumeRefreshTrigger = MutableStateFlow(0L)

    private val resolvedImporter: WordsDataImporter =
        importer ?: WordsDataImporter(repository, sourceArticleRepository, draftStore = draftStore)
    private val resolvedExporter: WordsDataExporter =
        exporter ?: WordsDataExporter(repository, sourceArticleRepository)

    val pendingArticlesCount: StateFlow<Int> = (sourceArticleRepository?.getPendingArticles() ?: emptyFlow())
        .map { it.size }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = 0,
        )

    val subjects: StateFlow<List<Subject>> = repository.getAllSubjects()
        .map { list -> list.filterNot { it.isArchived } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    val archivedSubjects: StateFlow<List<Subject>> = repository.getAllSubjects()
        .map { list -> list.filter { it.isArchived } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList(),
        )

    val resumeTargets: StateFlow<Map<String, SubjectResumeTarget>> =
        combine(
            subjects,
            repository.getAllStudyLogsFlow().onStart { emit(emptyList()) },
            resumeRefreshTrigger,
        ) { activeSubjects, _, _ ->
            activeSubjects
        }.flatMapLatest { activeSubjects ->
            if (activeSubjects.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val perSubjectFlows = activeSubjects.map { subject ->
                    observeSubjectResumeTarget(subject.id)
                }
                combine(perSubjectFlows) { pairs ->
                    buildMap {
                        pairs.forEach { (subjectId, target) ->
                            if (target != null) {
                                put(subjectId, target)
                            }
                        }
                    }
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap(),
        )

    fun refreshResumeTargets() {
        resumeRefreshTrigger.value += 1
    }

    private fun observeSubjectResumeTarget(subjectId: String) = combine(
        combine(
            repository.getDecksBySubject(subjectId).onStart { emit(emptyList()) },
            repository.getDeckFlow("bookmark_$subjectId").onStart { emit(null) },
            repository.getPastDayDecksFlow(subjectId).onStart { emit(emptyList()) },
        ) { decks, bookmarkDeck, pastDayDecks ->
            Triple(decks, bookmarkDeck, pastDayDecks)
        },
        combine(
            repository.getAllCardsInSubjectFlow(subjectId).onStart { emit(emptyList()) },
            repository.getBookmarkedCardsBySubject(subjectId).onStart { emit(emptyList()) },
        ) { allCards, bookmarkedCards ->
            allCards to bookmarkedCards
        },
        combine(
            repository.getSessionsBySubjectFlow(subjectId).onStart { emit(emptyList()) },
            repository.getPastDayCardsBySubject(subjectId).onStart { emit(emptyMap()) },
        ) { sessions, pastDayGroups ->
            sessions to pastDayGroups
        },
    ) { (decks, bookmarkDeck, pastDayDecks), (allCards, bookmarkedCards), (sessions, pastDayGroups) ->
        val target = resolveSubjectResumeTarget(
            subjectId = subjectId,
            decks = decks,
            bookmarkDeck = bookmarkDeck,
            pastDayDecks = pastDayDecks,
            subjectCards = allCards,
            bookmarkedCards = bookmarkedCards,
            sessions = sessions,
            pastDayGroups = pastDayGroups,
            today = todayProvider(),
        )
        subjectId to target
    }

    fun createSubject(name: String, ttsLanguage: String = "auto", colorTheme: String? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val newSubject = Subject(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                ttsLanguage = ttsLanguage,
                sortOrder = subjects.value.size,
                colorTheme = colorTheme,
            )
            repository.saveSubject(newSubject)
        }
    }

    fun updateSubject(id: String, name: String, ttsLanguage: String = "auto", colorTheme: String? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val subject = repository.getSubjectById(id) ?: return@launch
            repository.saveSubject(
                subject.copy(
                    name = name.trim(),
                    ttsLanguage = ttsLanguage,
                    colorTheme = colorTheme,
                ),
            )
        }
    }

    fun archiveSubject(id: String) {
        viewModelScope.launch {
            val subject = repository.getSubjectById(id) ?: return@launch
            repository.saveSubject(subject.copy(isArchived = true))
        }
    }

    fun unarchiveSubject(id: String) {
        viewModelScope.launch {
            val subject = repository.getSubjectById(id) ?: return@launch
            repository.saveSubject(subject.copy(isArchived = false))
        }
    }

    fun deleteSubject(id: String) {
        viewModelScope.launch {
            repository.deleteSubject(id)
        }
    }

    fun importData(
        jsonString: String,
        targetSubjectId: String? = null,
        onComplete: (Result<ImportSummary>) -> Unit,
    ) {
        viewModelScope.launch {
            val result = resolvedImporter.importJson(jsonString, targetSubjectId)
            onComplete(result)
        }
    }

    suspend fun exportData(): String = resolvedExporter.exportAll()
}

private data class ResumeDeckCandidate(
    val deckId: String,
    val session: StudySession?,
    val partModels: List<DeckPartWithSession>,
)

/**
 * Selects the single best `(deckId, partIndex)` to resume from the Subject list:
 * 1. Most recently studied in-progress part across regular, bookmark, and same-day past-day decks.
 * 2. Otherwise, next uncompleted active part of the most recently studied deck.
 * 3. Otherwise, first uncompleted active part across regular, bookmark, and past-day decks.
 */
internal fun resolveSubjectResumeTarget(
    subjectId: String,
    decks: List<Deck>,
    bookmarkDeck: Deck?,
    pastDayDecks: List<Deck>,
    subjectCards: List<Card>,
    bookmarkedCards: List<Card>,
    sessions: List<StudySession>,
    pastDayGroups: Map<PastDayDeckType, PastDayGroup>,
    today: LocalDate = LogicalDayBoundary.logicalToday(),
): SubjectResumeTarget? {
    val cardsByDeckId = subjectCards.groupBy { it.deckId }
    val subjectCardsById = subjectCards.associateBy { it.id }
    val sessionsByKey = sessions.associateBy { it.deckId to it.studyDirection }
    val pastDayDecksById = pastDayDecks.associateBy { it.id }

    fun findSession(deckId: String, direction: StudyDirection): StudySession? {
        val canonicalDir = StudyDirection.canonicalSessionDirection(deckId, direction)
        return sessionsByKey[deckId to canonicalDir] ?: sessionsByKey[deckId to direction]
    }

    val candidates = buildList {
        // 1. Regular decks (in configured sort order)
        decks.filterNot { Deck.isVirtualDeck(it.id) }.forEach { deck ->
            val cards = cardsByDeckId[deck.id].orEmpty()
            if (cards.isNotEmpty()) {
                val parts = deck.calculateParts(cards.size)
                val session = findSession(deck.id, deck.studyDirection)
                val partModels = buildDeckPartModels(deck.id, parts, cards, session)
                add(ResumeDeckCandidate(deck.id, session, partModels))
            }
        }

        // 2. Bookmark deck
        if (bookmarkedCards.isNotEmpty()) {
            val bookmarkDeckId = "bookmark_$subjectId"
            val effectiveBookmarkDeck = bookmarkDeck ?: Deck(
                id = bookmarkDeckId,
                subjectId = subjectId,
                name = "ブックマーク",
                splitSize = 50,
                autoContinue = true,
                shuffleMode = false,
            )
            val parts = effectiveBookmarkDeck.calculateParts(bookmarkedCards.size)
            val session = findSession(bookmarkDeckId, StudyDirection.TERM_TO_DESCRIPTION)
            val partModels = buildDeckPartModels(bookmarkDeckId, parts, bookmarkedCards, session)
            add(ResumeDeckCandidate(bookmarkDeckId, session, partModels))
        }

        // 3. Past-day decks (matching DeckViewModel display order; only same-day sessions can resume)
        val pastDayOrder = listOf(
            PastDayDeckType.YESTERDAY,
            PastDayDeckType.WEEK,
            PastDayDeckType.TWO_WEEKS,
            PastDayDeckType.THREE_WEEKS,
            PastDayDeckType.MONTH,
        )
        pastDayOrder.forEach { type ->
            val group = pastDayGroups[type] ?: return@forEach
            val activeEntries = group.entries.filterNot { entry ->
                subjectCardsById[entry.card.id]?.isSnoozed ?: entry.card.isSnoozed
            }
            if (activeEntries.isNotEmpty()) {
                val pastDeckId = "${type.idPrefix}$subjectId"
                val effectiveDeck = pastDayDecksById[pastDeckId] ?: Deck(
                    id = pastDeckId,
                    subjectId = subjectId,
                    name = type.title,
                    splitSize = 50,
                    autoContinue = true,
                    shuffleMode = false,
                )
                val activeCards = activeEntries.map { it.card }
                val parts = effectiveDeck.calculateParts(activeCards.size)
                val session = findSession(pastDeckId, StudyDirection.TERM_TO_DESCRIPTION)?.takeIf {
                    PastDayDecksCalculator.isSameLocalDay(it.lastStudiedAt, today = today)
                }
                val cardTokens = activeEntries.map { entry ->
                    StudySession.encodeQueueEntry(entry.card.id, entry.studyDirection)
                }
                val partModels = buildDeckPartModels(
                    deckId = pastDeckId,
                    parts = parts,
                    cards = activeCards,
                    session = session,
                    cardTokens = cardTokens,
                )
                add(ResumeDeckCandidate(pastDeckId, session, partModels))
            }
        }
    }

    // Tier 1: Most recently studied in-progress active part
    val bestInProgress = candidates.flatMap { candidate ->
        candidate.partModels
            .filter { it.isInProgress && it.activeCount > 0 }
            .map { partModel ->
                Triple(
                    candidate.deckId,
                    partModel.part.partIndex,
                    partModel.session?.lastStudiedAt ?: 0L,
                )
            }
    }.maxWithOrNull(compareBy { it.third })
    if (bestInProgress != null) {
        return SubjectResumeTarget(deckId = bestInProgress.first, partIndex = bestInProgress.second)
    }

    // Tier 2: Most recently studied deck that still has an uncompleted active part
    val bestCompletedDeckNext = candidates.mapNotNull { candidate ->
        val session = candidate.session ?: return@mapNotNull null
        val nextPartIndex = candidate.partModels
            .firstOrNull { it.part.partIndex > session.partIndex && !it.isCompleted && it.activeCount > 0 }
            ?.part?.partIndex
            ?: candidate.partModels
                .firstOrNull { !it.isCompleted && it.activeCount > 0 }
                ?.part?.partIndex
            ?: return@mapNotNull null
        Triple(candidate.deckId, nextPartIndex, session.lastStudiedAt)
    }.maxWithOrNull(compareBy { it.third })
    if (bestCompletedDeckNext != null) {
        return SubjectResumeTarget(deckId = bestCompletedDeckNext.first, partIndex = bestCompletedDeckNext.second)
    }

    // Tier 3: First unstudied deck (regular -> bookmark -> past-day) with an uncompleted active part
    for (candidate in candidates) {
        val firstPartIndex = candidate.partModels
            .firstOrNull { !it.isCompleted && it.activeCount > 0 }
            ?.part?.partIndex
        if (firstPartIndex != null) {
            return SubjectResumeTarget(deckId = candidate.deckId, partIndex = firstPartIndex)
        }
    }
    return null
}
