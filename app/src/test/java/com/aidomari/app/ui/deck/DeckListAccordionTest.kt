package com.aidomari.app.ui.deck

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudySession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class DeckListAccordionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun deckListContent_defaultsCollapsed_autoClosesOtherDecks_andKeepsResumablePartAndPastDayVisible() {
        val partA0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val partA1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 5, endIndex = 10, count = 5)
        val activeSessionA0 = StudySession(
            deckId = "deck-a",
            partIndex = 0,
            currentCardIndex = 2,
            isCompleted = false,
            lastStudiedAt = 2_000L,
        )
        val deckA = DeckWithPartsUiModel(
            deck = Deck(id = "deck-a", subjectId = "sub-1", name = "デッキA"),
            parts = listOf(
                DeckPartWithSession(part = partA0, session = activeSessionA0),
                DeckPartWithSession(part = partA1, session = null),
            ),
            totalCardCount = 10,
        )

        val partB0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 3, count = 3)
        val deckB = DeckWithPartsUiModel(
            deck = Deck(id = "deck-b", subjectId = "sub-1", name = "デッキB"),
            parts = listOf(DeckPartWithSession(part = partB0, session = null)),
            totalCardCount = 3,
        )

        val bmPart0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 4, count = 4)
        val bookmarkModel = BookmarkDeckUiModel(
            deck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク"),
            parts = listOf(DeckPartWithSession(part = bmPart0, session = null)),
            totalCount = 4,
        )

        val pastDayPart = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 2, count = 2)
        val pastDayModel = PastDayDeckUiModel(
            type = PastDayDeckType.YESTERDAY,
            deck = Deck(id = "past_yesterday_sub-1", subjectId = "sub-1", name = "昨日のカード"),
            parts = listOf(DeckPartWithSession(part = pastDayPart, session = null)),
            totalCount = 2,
        )

        var clickedTarget: Pair<String, Int>? = null

        composeTestRule.setContent {
            DeckListContent(
                subjectName = "英単語",
                decksWithParts = listOf(deckA, deckB),
                bookmarkModel = bookmarkModel,
                pastDayDecks = listOf(pastDayModel),
                randomQuestionCount = 10,
                totalCards = 13,
                isSubjectArchived = false,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                onBack = {},
                onSearchQueryChanged = {},
                onSearchActiveChanged = {},
                onClearSearch = {},
                onSearchCardClick = {},
                onToggleBookmark = {},
                onPartClick = { deckId, partIndex -> clickedTarget = deckId to partIndex },
                onEditDeck = {},
                onDeleteDeck = {},
                onManageCardsClick = {},
                onAddDeckClick = {},
                onRandomQuestionsClick = {},
                onUnarchiveSubject = {},
                onSpeakText = {},
            )
        }

        // Initial collapsed state:
        // - Deck A's non-resumable Part 2, Deck B's Part 1, Bookmark's non-resumable row are hidden
        // - Deck A's most recent resumable Part 1 is selectable while closed
        // - Past-day cards remain always visible
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("再開 (2/5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 1 (1〜3)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 1 (1〜4)").assertDoesNotExist()
        composeTestRule.onNodeWithText("昨日のカード").assertIsDisplayed()

        // Resumable part on Deck A is clickable while collapsed
        composeTestRule.onNodeWithText("Part 1 (1〜5)").performClick()
        assertEquals("deck-a" to 0, clickedTarget)

        // Open Deck B -> Deck B expands
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-b").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜3)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertDoesNotExist()

        // Open Deck A -> Deck B closes automatically, Deck A shows Part 2
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-a").performClick()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 1 (1〜3)").assertDoesNotExist()

        // Open Bookmark -> Deck A closes automatically (resumable Part 1 remains, Part 2 hides)
        composeTestRule.onNodeWithTag("DeckExpandToggle_bookmark_sub-1").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜4)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertIsDisplayed()

        // Tapping Bookmark again closes Bookmark
        composeTestRule.onNodeWithTag("DeckExpandToggle_bookmark_sub-1").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜4)").assertDoesNotExist()
        composeTestRule.onNodeWithText("昨日のカード").assertIsDisplayed()
    }

    @Test
    fun deckListContent_bookmarkManageCardsButton_invokesCallbackWithBookmarkDeckId() {
        val bookmarkModel = BookmarkDeckUiModel(
            deck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク"),
            parts = listOf(
                DeckPartWithSession(
                    part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 2, count = 2),
                    session = null,
                ),
            ),
            totalCount = 2,
        )
        var managedDeckId: String? = null

        composeTestRule.setContent {
            DeckListContent(
                subjectName = "英単語",
                decksWithParts = emptyList(),
                bookmarkModel = bookmarkModel,
                pastDayDecks = emptyList(),
                randomQuestionCount = 10,
                totalCards = 2,
                isSubjectArchived = false,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                onBack = {},
                onSearchQueryChanged = {},
                onSearchActiveChanged = {},
                onClearSearch = {},
                onSearchCardClick = {},
                onToggleBookmark = {},
                onPartClick = { _, _ -> },
                onEditDeck = {},
                onDeleteDeck = {},
                onManageCardsClick = { managedDeckId = it },
                onAddDeckClick = {},
                onRandomQuestionsClick = {},
                onUnarchiveSubject = {},
                onSpeakText = {},
            )
        }

        composeTestRule.onNodeWithTag("ManageCardsButton_bookmark_sub-1")
            .assertIsDisplayed()
            .performClick()
        assertEquals("bookmark_sub-1", managedDeckId)
    }

    @Test
    fun deckListContent_middleResumablePart_animatesSurroundingPartsInOrder() {
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 5, endIndex = 10, count = 5)
        val part2 = DeckPart(partIndex = 2, partNumber = 3, startIndex = 10, endIndex = 15, count = 5)
        val resumableSession = StudySession(
            deckId = "deck-mid",
            partIndex = 1,
            currentCardIndex = 2,
            isCompleted = false,
            lastStudiedAt = 5_000L,
        )
        val deckMid = DeckWithPartsUiModel(
            deck = Deck(id = "deck-mid", subjectId = "sub-1", name = "中間再開デッキ"),
            parts = listOf(
                DeckPartWithSession(part = part0, session = null),
                DeckPartWithSession(part = part1, session = resumableSession),
                DeckPartWithSession(part = part2, session = null),
            ),
            totalCardCount = 15,
        )

        composeTestRule.setContent {
            DeckListContent(
                subjectName = "英単語",
                decksWithParts = listOf(deckMid),
                bookmarkModel = null,
                pastDayDecks = emptyList(),
                randomQuestionCount = 10,
                totalCards = 15,
                isSubjectArchived = false,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                onBack = {},
                onSearchQueryChanged = {},
                onSearchActiveChanged = {},
                onClearSearch = {},
                onSearchCardClick = {},
                onToggleBookmark = {},
                onPartClick = { _, _ -> },
                onEditDeck = {},
                onDeleteDeck = {},
                onManageCardsClick = {},
                onAddDeckClick = {},
                onRandomQuestionsClick = {},
                onUnarchiveSubject = {},
                onSpeakText = {},
            )
        }

        // Initially collapsed: only resumable Part 2 is shown
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("再開 (2/5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertDoesNotExist()

        // Expand: Part 1, Part 2, Part 3 are all visible in top-to-bottom order
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-mid").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertIsDisplayed()

        val p1Top = composeTestRule.onNodeWithText("Part 1 (1〜5)").fetchSemanticsNode().positionInRoot.y
        val p2Top = composeTestRule.onNodeWithText("Part 2 (6〜10)").fetchSemanticsNode().positionInRoot.y
        val p3Top = composeTestRule.onNodeWithText("Part 3 (11〜15)").fetchSemanticsNode().positionInRoot.y
        assertTrue(p1Top < p2Top && p2Top < p3Top)

        // Collapse: surrounding parts disappear while resumable Part 2 stays visible
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-mid").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertDoesNotExist()
    }

    @Test
    fun deckListContent_part1CompletedPart2Unstarted_anchorsPart2InMiddleWhenExpandingAndCollapsing() {
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 5, endIndex = 10, count = 5)
        val part2 = DeckPart(partIndex = 2, partNumber = 3, startIndex = 10, endIndex = 15, count = 5)
        val completedSession = StudySession(
            deckId = "deck-next-mid",
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0),
            lastStudiedAt = 5_000L,
        )
        val deckNext = DeckWithPartsUiModel(
            deck = Deck(id = "deck-next-mid", subjectId = "sub-1", name = "Part1完了デッキ"),
            parts = listOf(
                DeckPartWithSession(part = part0, session = completedSession),
                DeckPartWithSession(part = part1, session = null),
                DeckPartWithSession(part = part2, session = null),
            ),
            totalCardCount = 15,
        )

        composeTestRule.setContent {
            DeckListContent(
                subjectName = "英単語",
                decksWithParts = listOf(deckNext),
                bookmarkModel = null,
                pastDayDecks = emptyList(),
                randomQuestionCount = 10,
                totalCards = 15,
                isSubjectArchived = false,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                onBack = {},
                onSearchQueryChanged = {},
                onSearchActiveChanged = {},
                onClearSearch = {},
                onSearchCardClick = {},
                onToggleBookmark = {},
                onPartClick = { _, _ -> },
                onEditDeck = {},
                onDeleteDeck = {},
                onManageCardsClick = {},
                onAddDeckClick = {},
                onRandomQuestionsClick = {},
                onUnarchiveSubject = {},
                onSpeakText = {},
            )
        }

        // Initially collapsed: completed Part 1 & Part 3 are hidden, unstarted Part 2 is visible
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertDoesNotExist()

        // Expand: Part 1, Part 2, Part 3 render in ascending order
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-next-mid").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertIsDisplayed()

        val p1Top = composeTestRule.onNodeWithText("Part 1 (1〜5)").fetchSemanticsNode().positionInRoot.y
        val p2Top = composeTestRule.onNodeWithText("Part 2 (6〜10)").fetchSemanticsNode().positionInRoot.y
        val p3Top = composeTestRule.onNodeWithText("Part 3 (11〜15)").fetchSemanticsNode().positionInRoot.y
        assertTrue(p1Top < p2Top && p2Top < p3Top)

        // Collapse again: Part 2 remains visible
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-next-mid").performClick()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 2 (6〜10)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 3 (11〜15)").assertDoesNotExist()
    }
}
