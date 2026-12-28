package com.aidomari.app.ui.deck.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.ui.deck.DeckPartWithSession
import com.aidomari.app.ui.deck.DeckWithPartsUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeckItemCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun deckItemCard_displaysDeckInfo_andInteractionsWork() {
        val deck = Deck(
            id = "deck-1",
            subjectId = "sub-1",
            name = "日常英会話",
            splitSize = 50,
            autoContinue = true,
            shuffleMode = true,
        )
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 30, count = 30)
        val partWithSession = DeckPartWithSession(part = part, session = null)
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(partWithSession),
            totalCardCount = 30,
        )

        var clickedDeckId: String? = null
        var clickedPartIndex: Int? = null
        var manageCardsClicked = false
        var editDeckClicked = false
        var deleteDeckClicked = false

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { dId, pIdx ->
                    clickedDeckId = dId
                    clickedPartIndex = pIdx
                },
                onManageCardsClick = { manageCardsClicked = true },
                onEditDeck = { editDeckClicked = true },
                onDeleteDeck = { deleteDeckClicked = true },
            )
        }

        composeTestRule.onNodeWithText("日常英会話").assertIsDisplayed()
        composeTestRule.onNodeWithText("30 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("自動継続").assertDoesNotExist()
        composeTestRule.onNodeWithText("シャッフル").assertDoesNotExist()
        composeTestRule.onNodeWithText("通常順").assertDoesNotExist()
        composeTestRule.onNodeWithText("0 / 30 単語").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Auto-Speak ON").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Auto-Speak OFF").assertDoesNotExist()

        // Manage cards button
        composeTestRule.onNodeWithTag("ManageCardsButton_deck-1").performClick()
        assertTrue(manageCardsClicked)

        // Direct Edit and Delete buttons should not be exposed
        composeTestRule.onNodeWithContentDescription("Edit Deck").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Delete Deck").assertDoesNotExist()

        // Edit deck via 3-dot menu
        composeTestRule.onNodeWithContentDescription("Deck More Options").performClick()
        composeTestRule.onNodeWithText("デッキを編集").performClick()
        assertTrue(editDeckClicked)

        // Delete deck via 3-dot menu
        composeTestRule.onNodeWithContentDescription("Deck More Options").performClick()
        composeTestRule.onNodeWithText("デッキを削除").performClick()
        assertTrue(deleteDeckClicked)

        // Initially collapsed: non-resumable part is hidden until expanded
        composeTestRule.onNodeWithText(part.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-1").performClick()
        composeTestRule.onNodeWithText(part.displayName).assertIsDisplayed().performClick()
        assertEquals("deck-1", clickedDeckId)
        assertEquals(0, clickedPartIndex)
    }

    @Test
    fun deckItemCard_whenCollapsed_keepsOnlyMostRecentResumablePartSelectable() {
        val deck = Deck(id = "deck-resume", subjectId = "sub-1", name = "再開テスト")
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 10, count = 10)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 10, endIndex = 20, count = 10)
        val part2 = DeckPart(partIndex = 2, partNumber = 3, startIndex = 20, endIndex = 30, count = 10)
        val olderInProgress = StudySession(
            deckId = "deck-resume",
            partIndex = 0,
            currentCardIndex = 2,
            isCompleted = false,
            lastStudiedAt = 1_000L,
        )
        val newerInProgress = StudySession(
            deckId = "deck-resume",
            partIndex = 1,
            currentCardIndex = 4,
            isCompleted = false,
            lastStudiedAt = 2_000L,
        )
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = olderInProgress),
                DeckPartWithSession(part = part1, session = newerInProgress),
                DeckPartWithSession(part = part2, session = null),
            ),
            totalCardCount = 30,
        )

        var clickedPartIndex: Int? = null
        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                isExpanded = false,
            )
        }

        // Only the most recent resumable part is shown when collapsed
        composeTestRule.onNodeWithText(part0.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part2.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed()
        composeTestRule.onNodeWithText("再開 (4/10)").assertIsDisplayed()

        // Tap visible resumable part directly while collapsed
        composeTestRule.onNodeWithText(part1.displayName).performClick()
        assertEquals(1, clickedPartIndex)

        // Expand shows all 3 parts
        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-resume").performClick()
        composeTestRule.onNodeWithText(part0.displayName).assertIsDisplayed()
        composeTestRule.onNodeWithText(part2.displayName).assertIsDisplayed()
    }

    @Test
    fun deckItemCard_hidesTopChips_andShowsNonClickableAutoSpeakIconOnlyWhenEnabled() {
        val deck = Deck(
            id = "deck-rev",
            subjectId = "sub-1",
            name = "テストブック (Part 1)",
            splitSize = 50,
            autoContinue = false,
            shuffleMode = true,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            autoSpeak = true,
            speechRate = 1.0f,
        )
        val parts = deck.calculateParts(totalCards = 0)
        val partWithSession = DeckPartWithSession(part = parts.first(), session = null)
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(partWithSession),
            totalCardCount = 0,
        )

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, _ -> },
                onManageCardsClick = { },
                onEditDeck = { },
                onDeleteDeck = { },
                isExpanded = true,
            )
        }

        composeTestRule.onNodeWithText("テストブック (Part 1)").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Auto-Speak ON")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        composeTestRule.onNodeWithText("0 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("シャッフル").assertDoesNotExist()
        composeTestRule.onNodeWithText(StudyDirection.DESCRIPTION_TO_TERM.label).assertDoesNotExist()
        composeTestRule.onNodeWithText("自動音声 (1.0x)").assertDoesNotExist()
        composeTestRule.onNodeWithTag("StudyDirectionBadge_deck-rev").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 1 (0枚)").assertIsDisplayed()
    }

    @Test
    fun deckItemCard_randomStudyViaMenu_invokesCallback() {
        val deck = Deck(
            id = "deck-1",
            subjectId = "sub-1",
            name = "日常英会話",
        )
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = emptyList(),
            totalCardCount = 20,
        )

        var randomStudyClicked = false

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, _ -> },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                onRandomStudyClick = { randomStudyClicked = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("Deck More Options").performClick()
        composeTestRule.onNodeWithText("デッキ全体からランダム出題").performClick()
        assertTrue(randomStudyClicked)
    }

    @Test
    fun deckItemCard_allCardsSnoozed_hidesSnoozeLabelsAndPartsAndRandomMenu() {
        val deck = Deck(id = "deck-snoozed", subjectId = "sub-1", name = "全スヌーズ")
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 3, count = 3)
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(DeckPartWithSession(part = part, session = null, activeCount = 0)),
            totalCardCount = 3,
            activeCardCount = 0,
        )

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, _ -> },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                onRandomStudyClick = {},
            )
        }

        composeTestRule.onNodeWithText("0 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("スヌーズ 3").assertDoesNotExist()
        composeTestRule.onNodeWithText("全 3 単語スヌーズ中").assertDoesNotExist()
        composeTestRule.onNodeWithText("すべてスヌーズ中 (3 枚)").assertDoesNotExist()
        composeTestRule.onNodeWithText("スヌーズ中").assertDoesNotExist()
        composeTestRule.onNodeWithText(part.displayName).assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription("Deck More Options").performClick()
        composeTestRule.onNodeWithText("デッキ全体からランダム出題").assertDoesNotExist()
    }

    @Test
    fun deckItemCard_partialSnoozedParts_hidesOnlyEmptyPart() {
        val deck = Deck(id = "deck-partial-snoozed", subjectId = "sub-1", name = "一部スヌーズ")
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 3, count = 3)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 3, endIndex = 6, count = 3)
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = null, activeCount = 0),
                DeckPartWithSession(part = part1, session = null, activeCount = 2),
            ),
            totalCardCount = 6,
            activeCardCount = 2,
        )
        var clickedPartIndex: Int? = null

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, idx -> clickedPartIndex = idx },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                isExpanded = true,
            )
        }

        composeTestRule.onNodeWithText(part0.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed().performClick()
        assertEquals(1, clickedPartIndex)
    }

    @Test
    fun deckItemCard_expandAnimation_animatesHeight_andDefersOffscreenPartsInLargeDeck() {
        val deck = Deck(id = "deck-large", subjectId = "sub-1", name = "大規模デッキ", splitSize = 7)
        val parts = (0 until 40).map { idx ->
            DeckPartWithSession(
                part = DeckPart(
                    partIndex = idx,
                    partNumber = idx + 1,
                    startIndex = idx * 7,
                    endIndex = (idx + 1) * 7,
                    count = 7,
                ),
                session = null,
            )
        }
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = parts,
            totalCardCount = 280,
            activeCardCount = 280,
        )

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DeckItemCard(
                    item = item,
                    onPartClick = { _, _ -> },
                    onManageCardsClick = {},
                    onEditDeck = {},
                    onDeleteDeck = {},
                    modifier = Modifier.testTag("LargeDeckCard"),
                )
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()

        val collapsedHeight = composeTestRule.onNodeWithTag("LargeDeckCard").fetchSemanticsNode().size.height
        composeTestRule.onNodeWithText("Part 1 (1〜7)").assertDoesNotExist()

        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-large").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()

        // Initial batch composes immediately while offscreen tail stays deferred
        composeTestRule.onNodeWithText("Part 1 (1〜7)").assertExists()
        composeTestRule.onNodeWithText("Part 40 (274〜280)").assertDoesNotExist()

        // Mid-animation height increases progressively
        composeTestRule.mainClock.advanceTimeBy(100)
        val midHeight = composeTestRule.onNodeWithTag("LargeDeckCard").fetchSemanticsNode().size.height
        assertTrue("Expected card height to grow mid-animation ($collapsedHeight -> $midHeight)", midHeight > collapsedHeight)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        val settledHeight = composeTestRule.onNodeWithTag("LargeDeckCard").fetchSemanticsNode().size.height
        assertTrue("Expected settled height > mid-animation ($midHeight -> $settledHeight)", settledHeight > midHeight)
        composeTestRule.onNodeWithText("Part 40 (274〜280)").assertExists()
    }

    @Test
    fun deckItemCard_whenCollapsedAndPart1Completed_keepsUnstartedPart2Selectable() {
        val deck = Deck(id = "deck-next", subjectId = "sub-1", name = "次パート表示テスト")
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 10, count = 10)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 10, endIndex = 20, count = 10)
        val part2 = DeckPart(partIndex = 2, partNumber = 3, startIndex = 20, endIndex = 30, count = 10)
        val completedPart0 = StudySession(
            deckId = "deck-next",
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0),
            lastStudiedAt = 1000L,
        )
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = completedPart0),
                DeckPartWithSession(part = part1, session = null),
                DeckPartWithSession(part = part2, session = null),
            ),
            totalCardCount = 30,
        )
        var clickedPartIndex: Int? = null

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                isExpanded = false,
            )
        }

        composeTestRule.onNodeWithText(part0.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part2.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed().performClick()
        assertEquals(1, clickedPartIndex)

        composeTestRule.onNodeWithTag("DeckExpandToggle_deck-next").performClick()
        composeTestRule.onNodeWithText(part0.displayName).assertIsDisplayed()
        composeTestRule.onNodeWithText(part1.displayName).assertIsDisplayed()
        composeTestRule.onNodeWithText(part2.displayName).assertIsDisplayed()
    }

    @Test
    fun deckItemCard_whenCollapsedAndAllPartsCompleted_hidesAllParts() {
        val deck = Deck(id = "deck-all-done", subjectId = "sub-1", name = "全完了テスト")
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 10, count = 10)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 10, endIndex = 20, count = 10)
        val completed0 = StudySession(
            deckId = "deck-all-done",
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0, 1),
        )
        val completed1 = StudySession(
            deckId = "deck-all-done",
            partIndex = 1,
            isCompleted = true,
            completedPartIndices = setOf(0, 1),
        )
        val item = DeckWithPartsUiModel(
            deck = deck,
            parts = listOf(
                DeckPartWithSession(part = part0, session = completed0),
                DeckPartWithSession(part = part1, session = completed1),
            ),
            totalCardCount = 20,
        )

        composeTestRule.setContent {
            DeckItemCard(
                item = item,
                onPartClick = { _, _ -> },
                onManageCardsClick = {},
                onEditDeck = {},
                onDeleteDeck = {},
                isExpanded = false,
            )
        }

        composeTestRule.onNodeWithText(part0.displayName).assertDoesNotExist()
        composeTestRule.onNodeWithText(part1.displayName).assertDoesNotExist()
    }
}
