package com.aidomari.app.ui.deck.components

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.ui.deck.BookmarkDeckUiModel
import com.aidomari.app.ui.deck.DeckPartWithSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookmarkDeckCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun bookmarkDeckCard_displaysInfo_andHandlesPartClick() {
        val deck = Deck(id = "bookmark-deck", subjectId = "sub1", name = "ブックマーク")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val partWithSession = DeckPartWithSession(part = part, session = null)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(partWithSession),
            totalCount = 5,
        )

        var clickedDeckId: String? = null
        var clickedPartIndex: Int? = null

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { dId, pIdx ->
                    clickedDeckId = dId
                    clickedPartIndex = pIdx
                },
            )
        }

        composeTestRule.onNodeWithText("ブックマーク").assertIsDisplayed()
        composeTestRule.onNodeWithText("苦手単語（ブックマーク）").assertDoesNotExist()
        composeTestRule.onNodeWithText("進捗率", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("0 / 5 単語").assertDoesNotExist()
        // Initially collapsed: non-resumable single part is hidden
        composeTestRule.onNodeWithText(part.displayName).assertDoesNotExist()

        // Tap header to expand
        composeTestRule.onNodeWithTag("DeckExpandToggle_bookmark-deck").performClick()

        composeTestRule.onAllNodesWithText("5 枚").assertCountEquals(1)
        composeTestRule.onAllNodesWithText("5 枚")[0].assertIsDisplayed()
        composeTestRule.onNodeWithText(part.displayName).assertIsDisplayed()

        composeTestRule.onNodeWithText(part.displayName).performClick()
        assertEquals("bookmark-deck", clickedDeckId)
        assertEquals(0, clickedPartIndex)
    }

    @Test
    fun bookmarkDeckCard_completedSession_hidesCompletionBadgeAndProgressBar() {
        val deck = Deck(id = "bookmark-deck", subjectId = "sub1", name = "ブックマーク")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 3, count = 3)
        val session = StudySession(deckId = "bookmark-deck", partIndex = 0, isCompleted = true, completedPartIndices = setOf(0))
        val partWithSession = DeckPartWithSession(part = part, session = session)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(partWithSession),
            totalCount = 3,
        )

        var clickedPartIndex: Int? = null
        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
                isExpanded = true,
            )
        }

        composeTestRule.onNodeWithText("完了").assertDoesNotExist()
        composeTestRule.onNodeWithText("進捗率", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("3 / 3 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("3 枚").assertIsDisplayed()
        composeTestRule.onNodeWithText(part.displayName).performClick()
        assertEquals(0, clickedPartIndex)
    }

    @Test
    fun bookmarkDeckCard_inProgressSession_displaysResumeBadge() {
        val deck = Deck(id = "bookmark-deck", subjectId = "sub1", name = "ブックマーク")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val session = StudySession(deckId = "bookmark-deck", partIndex = 0, currentCardIndex = 2, isCompleted = false)
        val partWithSession = DeckPartWithSession(part = part, session = session)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(partWithSession),
            totalCount = 5,
        )

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithText("再開 (2/5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("完了").assertDoesNotExist()
        composeTestRule.onNodeWithText("進捗率", substring = true).assertDoesNotExist()
    }

    @Test
    fun bookmarkDeckCard_allCardsSnoozed_hidesSnoozeLabelsAndEmptyParts() {
        val deck = Deck(id = "bookmark-deck", subjectId = "sub1", name = "苦手単語")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 2, count = 2)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(DeckPartWithSession(part = part, session = null, activeCount = 0)),
            totalCount = 2,
            activeCount = 0,
        )

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithText("全 2 単語スヌーズ中").assertDoesNotExist()
        composeTestRule.onNodeWithText("すべてスヌーズ中 (2 枚)").assertDoesNotExist()
        composeTestRule.onNodeWithText("スヌーズ中").assertDoesNotExist()
        composeTestRule.onNodeWithText("集中学習をはじめる").assertDoesNotExist()
    }

    @Test
    fun bookmarkDeckCard_partialSnoozedParts_hidesOnlyEmptyPart() {
        val deck = Deck(id = "bookmark-deck", subjectId = "sub1", name = "苦手単語")
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 2, count = 2)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 2, endIndex = 5, count = 3)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = null, activeCount = 0),
                DeckPartWithSession(part = part1, session = null, activeCount = 2),
            ),
            totalCount = 5,
            activeCount = 2,
        )
        var clickedPartIndex: Int? = null

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, idx -> clickedPartIndex = idx },
                isExpanded = true,
            )
        }

        composeTestRule.onNodeWithText("スヌーズ中").assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed().performClick()
        assertEquals(1, clickedPartIndex)
    }

    @Test
    fun bookmarkDeckCard_showsAutoSpeakAndOverflowMenuWithoutDelete() {
        val deck = Deck(
            id = "bookmark_sub1",
            subjectId = "sub1",
            name = "ブックマーク",
            splitSize = 5,
            autoSpeak = true,
        )
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 5, endIndex = 8, count = 3)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = null),
                DeckPartWithSession(part = part1, session = null),
            ),
            totalCount = 8,
            activeCount = 8,
        )

        var editedDeck: Deck? = null
        var randomClicked = false

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, _ -> },
                isExpanded = true,
                onEditDeck = { editedDeck = it },
                onRandomStudyClick = { randomClicked = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("Auto-Speak ON")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        composeTestRule.onNodeWithText("Part 1 (1〜5)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Part 2 (6〜8)").assertIsDisplayed()

        composeTestRule.onNodeWithTag("DeckMoreOptionsButton_bookmark_sub1").performClick()
        composeTestRule.onNodeWithText("デッキを削除").assertDoesNotExist()
        composeTestRule.onNodeWithText("デッキを編集").performClick()
        assertEquals("bookmark_sub1", editedDeck?.id)

        composeTestRule.onNodeWithTag("DeckMoreOptionsButton_bookmark_sub1").performClick()
        composeTestRule.onNodeWithText("デッキ全体からランダム出題").performClick()
        assertTrue(randomClicked)
    }

    @Test
    fun bookmarkDeckCard_showsManageCardsButton_whenCallbackProvided() {
        val deck = Deck(id = "bookmark_sub1", subjectId = "sub1", name = "ブックマーク")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 2, count = 2)
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(DeckPartWithSession(part = part, session = null)),
            totalCount = 2,
        )
        var manageCardsClicked = false

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, _ -> },
                onManageCardsClick = { manageCardsClicked = true },
            )
        }

        composeTestRule.onNodeWithTag("ManageCardsButton_bookmark_sub1")
            .assertIsDisplayed()
            .performClick()
        assertTrue(manageCardsClicked)
    }

    @Test
    fun bookmarkDeckCard_whenCollapsedAndPart1Completed_keepsUnstartedPart2Selectable() {
        val deck = Deck(id = "bookmark_sub1", subjectId = "sub1", name = "ブックマーク", splitSize = 5)
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 5, endIndex = 10, count = 5)
        val completed0 = StudySession(
            deckId = "bookmark_sub1",
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0),
            lastStudiedAt = 1000L,
        )
        val model = BookmarkDeckUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = completed0),
                DeckPartWithSession(part = part1, session = null),
            ),
            totalCount = 10,
            activeCount = 10,
        )
        var clickedPartIndex: Int? = null

        composeTestRule.setContent {
            BookmarkDeckCard(
                model = model,
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
                isExpanded = false,
            )
        }

        composeTestRule.onNodeWithText(part0.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText("完了").assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed().performClick()
        assertEquals(1, clickedPartIndex)
    }
}
