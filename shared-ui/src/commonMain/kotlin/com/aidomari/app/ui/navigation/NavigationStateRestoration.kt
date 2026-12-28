package com.aidomari.app.ui.navigation

import androidx.navigation.NavBackStackEntry
import com.aidomari.app.core.navigation.PersistedNavigationState
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.repository.WordsRepository
import com.aidomari.app.domain.util.PastDayDecksCalculator
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * Extracts a concrete route string (with encoded arguments) from a live [NavBackStackEntry].
 */
internal fun resolveConcreteRoute(entry: NavBackStackEntry): String? {
    val pattern = entry.destination.route ?: return null
    return when (pattern) {
        AidomariRoutes.SUBJECTS,
        AidomariRoutes.CALENDAR,
        AidomariRoutes.NOTICES,
        AidomariRoutes.BROWSING_DIGEST,
        "sugoroku_map",
        -> pattern
        AidomariRoutes.DECKS_PATTERN -> {
            val rawSubjectId = entry.arguments?.getString("subjectId") ?: return null
            val rawSubjectName = entry.arguments?.getString("subjectName") ?: ""
            AidomariRoutes.decks(
                AidomariRoutes.decodeSegment(rawSubjectId),
                AidomariRoutes.decodeSegment(rawSubjectName),
            )
        }
        AidomariRoutes.DECK_CARDS_PATTERN -> {
            val rawDeckId = entry.arguments?.getString("deckId") ?: return null
            AidomariRoutes.deckCards(AidomariRoutes.decodeSegment(rawDeckId))
        }
        AidomariRoutes.STUDY_PATTERN -> {
            val rawDeckId = entry.arguments?.getString("deckId") ?: return null
            val partIndex = entry.arguments?.getInt("partIndex") ?: 0
            AidomariRoutes.study(AidomariRoutes.decodeSegment(rawDeckId), partIndex)
        }
        else -> null
    }
}

/**
 * Validates persisted navigation stack routes against current repository data and
 * falls back cleanly when targets were deleted, archived, or crossed 4:00 AM for past-day decks.
 */
internal suspend fun sanitizeRestorableBackStack(
    persisted: PersistedNavigationState,
    repository: WordsRepository,
    hasSugoroku: Boolean,
    hasBrowsingDigest: Boolean,
    today: LocalDate,
): List<String> {
    val result = mutableListOf(AidomariRoutes.SUBJECTS)
    var currentSubjectId: String? = null

    for (route in persisted.backStackRoutes) {
        when {
            route == AidomariRoutes.SUBJECTS -> Unit
            route == AidomariRoutes.CALENDAR || route == AidomariRoutes.NOTICES -> {
                if (result.lastOrNull() != route) result.add(route)
            }
            route == AidomariRoutes.BROWSING_DIGEST -> {
                if (hasBrowsingDigest && result.lastOrNull() != route) {
                    result.add(route)
                }
            }
            route == "sugoroku_map" -> {
                if (hasSugoroku && result.lastOrNull() != route) {
                    result.add(route)
                }
            }
            route.startsWith("decks/") -> {
                val segments = route.removePrefix("decks/").split('/', limit = 2)
                if (segments.size != 2) break
                val subjectId = AidomariRoutes.decodeSegment(segments[0])
                val subject = repository.getSubjectById(subjectId)
                if (subject == null || subject.isArchived) break
                currentSubjectId = subject.id
                result.add(AidomariRoutes.decks(subject.id, subject.name))
            }
            route.startsWith("deck/") && route.endsWith("/cards") -> {
                val rawDeckId = route.removePrefix("deck/").removeSuffix("/cards")
                val deckId = AidomariRoutes.decodeSegment(rawDeckId)
                val valid = if (Deck.isBookmarkDeck(deckId)) {
                    val subjectId = deckId.removePrefix("bookmark_")
                    val subject = repository.getSubjectById(subjectId)
                    subject != null && !subject.isArchived
                } else {
                    repository.getDeckById(deckId) != null
                }
                if (!valid) break
                result.add(AidomariRoutes.deckCards(deckId))
            }
            route.startsWith("study/") -> {
                val segments = route.removePrefix("study/").split('/', limit = 2)
                if (segments.size != 2) break
                val deckId = AidomariRoutes.decodeSegment(segments[0])
                val partIndex = segments[1].toIntOrNull() ?: 0
                val pastDayInfo = PastDayDeckType.fromDeckId(deckId)
                if (pastDayInfo != null) {
                    val (type, subjectId) = pastDayInfo
                    val sameDay = persisted.savedAtMillis > 0L &&
                        PastDayDecksCalculator.isSameLocalDay(persisted.savedAtMillis, today = today)
                    if (!sameDay) {
                        val hasSubjectDecksRoute = result.any { it.startsWith("decks/") }
                        if (!hasSubjectDecksRoute) {
                            val subject = repository.getSubjectById(subjectId)
                            if (subject != null && !subject.isArchived) {
                                result.clear()
                                result.add(AidomariRoutes.SUBJECTS)
                                result.add(AidomariRoutes.decks(subject.id, subject.name))
                            }
                        }
                        break
                    }
                    if (repository.getPastDayEntriesSync(subjectId, type).isEmpty()) break
                } else if (Deck.isBookmarkDeck(deckId)) {
                    val subjectId = deckId.removePrefix("bookmark_")
                    val subject = repository.getSubjectById(subjectId)
                    if (subject == null || subject.isArchived) break
                    if (repository.getBookmarkedCardsBySubject(subjectId).first().isEmpty()) break
                } else if (deckId.startsWith("random_")) {
                    if (currentSubjectId == null && deckId.startsWith("random_deck_")) {
                        val suffix = deckId.removePrefix("random_deck_learned_").removePrefix("random_deck_")
                        val actualDeckId = suffix.substringAfter("_")
                        if (!Deck.isBookmarkDeck(actualDeckId) && repository.getDeckById(actualDeckId) == null) {
                            break
                        }
                    }
                } else {
                    if (repository.getDeckById(deckId) == null) break
                }
                result.add(AidomariRoutes.study(deckId, partIndex))
            }
        }
    }
    return result
}
