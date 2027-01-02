package com.aidomari.app.ui.study

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Snapshot entry for a single card captured when starting a bookmark study flow.
 */
data class BookmarkSnapshotEntry(
    val card: Card,
    val studyDirection: StudyDirection,
)

/**
 * Temporary in-session snapshot for a subject's bookmark study flow (`bookmark_<subjectId>`).
 */
data class BookmarkStudySnapshot(
    val deckId: String,
    val subjectId: String,
    val entries: List<BookmarkSnapshotEntry>,
    val hasBookmarkChange: Boolean = false,
)

/**
 * Holds temporary per-deck snapshots for active bookmark study flows so unbookmarking or
 * re-bookmarking cards mid-session does not shift part boundaries across part transitions.
 *
 * Snapshots are released as soon as navigation leaves [com.aidomari.app.ui.navigation.AidomariRoutes.STUDY_PATTERN].
 */
class BookmarkStudySnapshotStore {

    private val lock = Any()
    private val reconcileMutex = Mutex()
    private val snapshots = mutableMapOf<String, BookmarkStudySnapshot>()
    private val pendingWritesByDeck = mutableMapOf<String, MutableSet<Job>>()
    private val pendingReconcilesByDeck = mutableMapOf<String, MutableSet<Job>>()

    fun getSnapshot(deckId: String): BookmarkStudySnapshot? =
        synchronized(lock) { snapshots[deckId] }

    fun captureSnapshotIfAbsent(
        deckId: String,
        subjectId: String,
        entries: List<BookmarkSnapshotEntry>,
    ): BookmarkStudySnapshot =
        synchronized(lock) {
            snapshots.getOrPut(deckId) {
                BookmarkStudySnapshot(
                    deckId = deckId,
                    subjectId = subjectId,
                    entries = entries,
                )
            }
        }

    fun markBookmarkChanged(deckId: String) {
        synchronized(lock) {
            val current = snapshots[deckId] ?: return
            if (!current.hasBookmarkChange) {
                snapshots[deckId] = current.copy(hasBookmarkChange = true)
            }
        }
    }

    fun removeCard(
        deckId: String,
        cardId: String,
    ) {
        synchronized(lock) {
            val current = snapshots[deckId] ?: return
            val filtered = current.entries.filterNot { it.card.id == cardId }
            if (filtered.size != current.entries.size) {
                snapshots[deckId] = current.copy(entries = filtered)
            }
        }
    }

    fun trackWrite(
        deckId: String,
        job: Job,
    ) {
        trackJob(pendingWritesByDeck, deckId, job)
    }

    fun trackReconcile(
        deckId: String,
        job: Job,
    ) {
        trackJob(pendingReconcilesByDeck, deckId, job)
    }

    private fun trackJob(
        registry: MutableMap<String, MutableSet<Job>>,
        deckId: String,
        job: Job,
    ) {
        synchronized(lock) {
            if (!job.isCompleted) {
                registry.getOrPut(deckId) { mutableSetOf() }.add(job)
            }
        }
        job.invokeOnCompletion {
            synchronized(lock) {
                val jobs = registry[deckId] ?: return@synchronized
                jobs.remove(job)
                if (jobs.isEmpty()) {
                    registry.remove(deckId)
                }
            }
        }
    }

    private suspend fun awaitJobs(
        registry: Map<String, Set<Job>>,
        deckId: String,
    ) {
        while (true) {
            val jobs = synchronized(lock) {
                registry[deckId]?.toList().orEmpty()
            }
            if (jobs.isEmpty()) return
            jobs.forEach { it.join() }
        }
    }

    suspend fun awaitPendingWritesAndReconcile(
        deckId: String,
        block: suspend () -> Unit,
    ) {
        reconcileMutex.withLock {
            awaitJobs(pendingWritesByDeck, deckId)
            block()
        }
    }

    suspend fun awaitPendingOperations(deckId: String) {
        awaitJobs(pendingWritesByDeck, deckId)
        awaitJobs(pendingReconcilesByDeck, deckId)
    }

    fun releaseAllExcept(activeDeckId: String?): List<BookmarkStudySnapshot> =
        synchronized(lock) {
            val keysToRemove = snapshots.keys.filter { it != activeDeckId }
            keysToRemove.mapNotNull { snapshots.remove(it) }
        }

    fun clear() {
        synchronized(lock) {
            snapshots.clear()
        }
    }
}

/**
 * Reconciles a persisted bookmark [StudySession] after leaving study mode if cards were
 * unbookmarked or added while using a temporary snapshot so the deck menu reflects the latest
 * database bookmarks without orphaned part indices or skipped cards.
 */
suspend fun reconcileBookmarkSessionOnExit(
    repository: WordsRepository,
    snapshot: BookmarkStudySnapshot,
) {
    if (!snapshot.hasBookmarkChange) return

    val bookmarkDeck = repository.getDeckById(snapshot.deckId) ?: return
    val canonicalDir = StudyDirection.canonicalSessionDirection(
        bookmarkDeck.id,
        bookmarkDeck.studyDirection,
    )
    val savedSession = repository.getSession(bookmarkDeck.id, canonicalDir) ?: return
    val subjectDecksById = repository.getDecksBySubject(snapshot.subjectId)
        .firstOrNull()
        .orEmpty()
        .associateBy { it.id }
    val dbBookmarkedCards = repository.getBookmarkedCardsBySubject(snapshot.subjectId).first()

    val dbPairs = dbBookmarkedCards.map { card ->
        val fallbackDir = subjectDecksById[card.deckId]?.studyDirection
            ?: StudyDirection.TERM_TO_DESCRIPTION
        card.id to card.effectiveBookmarkedDirection(fallbackDir)
    }
    val snapshotPairs = snapshot.entries.map { it.card.id to it.studyDirection }
    if (dbPairs == snapshotPairs) return

    if (dbBookmarkedCards.isEmpty()) {
        repository.deleteSession(bookmarkDeck.id, canonicalDir)
        return
    }

    val snapshotParts = bookmarkDeck.calculateParts(snapshot.entries.size)
    val unfinishedCardIds = if (savedSession.isCompleted) {
        emptySet()
    } else {
        (savedSession.queueCardIds + savedSession.retryCardIds)
            .map(StudySession::extractCardId)
            .toSet()
    }
    val completedSnapshotCardIds = savedSession.completedPartIndices
        .flatMap { partIndex ->
            val part = snapshotParts.getOrNull(partIndex) ?: return@flatMap emptyList()
            snapshot.entries
                .subList(
                    part.startIndex.coerceAtMost(snapshot.entries.size),
                    part.endIndex.coerceAtMost(snapshot.entries.size),
                )
                .map { it.card.id }
        }
        .toSet() - unfinishedCardIds

    val dbParts = bookmarkDeck.calculateParts(dbBookmarkedCards.size)
    val validCompletedParts = dbParts.filter { dbPart ->
        val sliceIds = dbBookmarkedCards
            .subList(dbPart.startIndex, dbPart.endIndex)
            .map { it.id }
        sliceIds.isNotEmpty() && sliceIds.all { it in completedSnapshotCardIds }
    }.map { it.partIndex }.toSet()

    val maxValidCompletedPart = validCompletedParts.maxOrNull()
    if (maxValidCompletedPart == null) {
        repository.deleteSession(bookmarkDeck.id, canonicalDir)
        return
    }

    val targetPart = dbParts[maxValidCompletedPart]
    val reconciledSession = savedSession.copy(
        partIndex = maxValidCompletedPart,
        currentCardIndex = targetPart.count,
        queueCardIds = emptyList(),
        retryCardIds = emptyList(),
        isCompleted = true,
        completedPartIndices = validCompletedParts,
        isRetryRound = false,
        carriedOverCardIds = emptyList(),
        roundTotalCount = null,
        roundCompletedCount = null,
    )
    repository.saveSession(reconciledSession)
}
