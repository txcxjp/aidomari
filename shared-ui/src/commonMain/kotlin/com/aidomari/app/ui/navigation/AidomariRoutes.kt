package com.aidomari.app.ui.navigation

import androidx.navigation.NavHostController
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Shared route definitions, URL-safe path segment codecs, and back-stack helpers.
 */
object AidomariRoutes {
    const val SUBJECTS = "subjects"
    const val NOTICES = "notices"
    const val BROWSING_DIGEST = "browsing_digest"
    const val CALENDAR = "calendar"
    const val DECKS_PATTERN = "decks/{subjectId}/{subjectName}"
    const val DECK_CARDS_PATTERN = "deck/{deckId}/cards"
    const val STUDY_PATTERN = "study/{deckId}/{partIndex}"

    private const val ENCODED_PREFIX = "~"

    @OptIn(ExperimentalEncodingApi::class)
    private val segmentCodec = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    /**
     * Encodes an arbitrary navigation argument into a single non-empty URL-safe path segment.
     * Uses unpadded Base64URL with a leading `~` so `/`, `?`, `#`, `%`, `+`, spaces, and empty
     * strings cannot be misinterpreted or double-decoded by URI-based navigation routers.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun encodeSegment(value: String): String {
        val encoded = segmentCodec.encode(value.encodeToByteArray()).trimEnd('=')
        return ENCODED_PREFIX + encoded
    }

    /**
     * Decodes a segment produced by [encodeSegment], returning raw input unchanged if unprefixed.
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun decodeSegment(segment: String): String {
        if (!segment.startsWith(ENCODED_PREFIX)) return segment
        val payload = segment.removePrefix(ENCODED_PREFIX)
        if (payload.isEmpty()) return ""
        return runCatching {
            segmentCodec.decode(payload).decodeToString()
        }.getOrDefault(segment)
    }

    fun decks(
        subjectId: String,
        subjectName: String,
    ): String = "decks/${encodeSegment(subjectId)}/${encodeSegment(subjectName)}"

    fun deckCards(deckId: String): String = "deck/${encodeSegment(deckId)}/cards"

    fun study(
        deckId: String,
        partIndex: Int,
    ): String = "study/${encodeSegment(deckId)}/$partIndex"

    /**
     * Navigates to [BROWSING_DIGEST] without duplicating it on the back stack.
     */
    fun navigateToBrowsingDigest(navController: NavHostController) {
        navigateSingleBackStack(navController, BROWSING_DIGEST)
    }

    /**
     * Navigates to [NOTICES] without duplicating it on the back stack.
     */
    fun navigateToNotices(navController: NavHostController) {
        navigateSingleBackStack(navController, NOTICES)
    }

    private fun navigateSingleBackStack(
        navController: NavHostController,
        route: String,
    ) {
        if (navController.currentDestination?.route == route) return
        if (!navController.popBackStack(route, inclusive = false)) {
            navController.navigate(route) {
                launchSingleTop = true
            }
        }
    }
}
