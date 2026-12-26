package com.aidomari.app.ui.deck.components

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.ui.deck.DeckPartWithSession
import com.aidomari.app.ui.deck.PastDayDeckUiModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PastDayDecksCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun pastDayDecksCard_emptyList_doesNotDisplaySection() {
        composeTestRule.setContent {
            PastDayDecksCard(
                decks = emptyList(),
                onPartClick = { _, _ -> },
            )
        }

        composeTestRule.onNodeWithTag("PastDayDecksSection").assertDoesNotExist()
    }

    @Test
    fun pastDayDecksCard_hidesPartListProgressAndCompletion_andHandlesStartAndEditClick() {
        val deckYesterday = Deck(
            id = "past_yesterday_sub1",
            subjectId = "sub1",
            name = "昨日のカード",
            autoContinue = true,
            shuffleMode = true,
            autoSpeak = true,
        )
        val partYesterday0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 50, count = 50)
        val partYesterday1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 50, endIndex = 70, count = 20)
        val modelYesterday = PastDayDeckUiModel(
            type = PastDayDeckType.YESTERDAY,
            deck = deckYesterday,
            parts = listOf(
                DeckPartWithSession(part = partYesterday0, session = null),
                DeckPartWithSession(part = partYesterday1, session = null),
            ),
            totalCount = 70,
        )

        val deckWeek = Deck(
            id = "past_week_sub1",
            subjectId = "sub1",
            name = "7日前のカード",
            autoContinue = false,
            studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
        )
        val partWeek = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val sessionWeek = StudySession(deckId = "past_week_sub1", partIndex = 0, isCompleted = true, completedPartIndices = setOf(0))
        val modelWeek = PastDayDeckUiModel(
            type = PastDayDeckType.WEEK,
            deck = deckWeek,
            parts = listOf(DeckPartWithSession(part = partWeek, session = sessionWeek)),
            totalCount = 5,
            learnedCardCount = 5,
        )

        val deckTwoWeeks = Deck(id = "past_two_weeks_sub1", subjectId = "sub1", name = "14日前のカード")
        val modelTwoWeeks = PastDayDeckUiModel(
            type = PastDayDeckType.TWO_WEEKS,
            deck = deckTwoWeeks,
            parts = listOf(DeckPartWithSession(part = partWeek, session = null)),
            totalCount = 5,
        )

        val deckThreeWeeks = Deck(id = "past_three_weeks_sub1", subjectId = "sub1", name = "21日前のカード")
        val modelThreeWeeks = PastDayDeckUiModel(
            type = PastDayDeckType.THREE_WEEKS,
            deck = deckThreeWeeks,
            parts = listOf(DeckPartWithSession(part = partWeek, session = null)),
            totalCount = 5,
        )

        var clickedDeckId: String? = null
        var clickedPartIndex: Int? = null
        var editedDeck: Deck? = null

        composeTestRule.setContent {
            PastDayDecksCard(
                decks = listOf(modelYesterday, modelWeek, modelTwoWeeks, modelThreeWeeks),
                onPartClick = { dId, pIdx ->
                    clickedDeckId = dId
                    clickedPartIndex = pIdx
                },
                onEditDeck = { editedDeck = it },
            )
        }

        // Section header & card metadata (no parenthetical day badges, no top chips/counts)
        composeTestRule.onNodeWithText("あの日のカード").assertExists()
        composeTestRule.onNodeWithText("昨日のカード").assertExists()
        composeTestRule.onNodeWithText("7日前のカード").assertExists()
        composeTestRule.onNodeWithText("14日前のカード").assertExists()
        composeTestRule.onNodeWithText("21日前のカード").assertExists()
        composeTestRule.onNodeWithText("70 枚").assertDoesNotExist()
        composeTestRule.onNodeWithText("5 枚").assertDoesNotExist()
        composeTestRule.onNodeWithText("自動継続").assertDoesNotExist()
        composeTestRule.onNodeWithText("シャッフル").assertDoesNotExist()
        composeTestRule.onNodeWithText("自動読み上げ").assertDoesNotExist()
        composeTestRule.onNodeWithText(StudyDirection.DESCRIPTION_TO_TERM.label).assertDoesNotExist()
        composeTestRule.onNodeWithText("1日前").assertDoesNotExist()
        composeTestRule.onNodeWithText("8日前").assertDoesNotExist()
        // Only deckYesterday has autoSpeak = true -> exactly 1 Auto-Speak ON icon
        composeTestRule.onAllNodesWithContentDescription("Auto-Speak ON").assertCountEquals(1)

        // No part list, progress percentage, denominator, or completion badges
        composeTestRule.onNodeWithText("Part 1 (1〜50)").assertDoesNotExist()
        composeTestRule.onNodeWithText("Part 2 (51〜70)").assertDoesNotExist()
        composeTestRule.onNodeWithText("進捗率: 0%").assertDoesNotExist()
        composeTestRule.onNodeWithText("進捗率: 100%").assertDoesNotExist()
        composeTestRule.onNodeWithText("0 / 70 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("5 / 5 単語").assertDoesNotExist()
        composeTestRule.onNodeWithText("完了").assertDoesNotExist()

        // Deprecated start/continue row labels must not appear
        composeTestRule.onNodeWithText("演習をはじめる").assertDoesNotExist()
        composeTestRule.onNodeWithText("つづきから").assertDoesNotExist()

        // Tap the card row itself and edit button separately
        composeTestRule.onNodeWithTag("PastDayDeckCard_YESTERDAY").performClick()
        assertEquals("past_yesterday_sub1", clickedDeckId)
        assertEquals(0, clickedPartIndex)

        composeTestRule.onNodeWithTag("EditPastDayDeckButton_YESTERDAY").performClick()
        assertEquals("past_yesterday_sub1", editedDeck?.id)
    }

    @Test
    fun pastDayDecksCard_multiPartWithPartialProgress_showsPartStyleResumeBadge_andStartsNextUncompletedPart() {
        val deckYesterday = Deck(
            id = "past_yesterday_sub1",
            subjectId = "sub1",
            name = "昨日のカード",
            splitSize = 20,
            autoContinue = false,
        )
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 20, count = 20)
        val part1 = DeckPart(partIndex = 1, partNumber = 2, startIndex = 20, endIndex = 35, count = 15)
        val completedSession0 = StudySession(
            deckId = deckYesterday.id,
            partIndex = 0,
            isCompleted = true,
            completedPartIndices = setOf(0),
        )
        val model = PastDayDeckUiModel(
            type = PastDayDeckType.YESTERDAY,
            deck = deckYesterday,
            parts = listOf(
                DeckPartWithSession(part = part0, session = completedSession0),
                DeckPartWithSession(part = part1, session = null),
            ),
            totalCount = 35,
            learnedCardCount = 20,
            targetDateDescription = "1日前",
        )

        var clickedPartIndex: Int? = null
        composeTestRule.setContent {
            PastDayDecksCard(
                decks = listOf(model),
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
            )
        }

        composeTestRule.onNodeWithText("つづきから").assertDoesNotExist()
        composeTestRule.onNodeWithText("演習をはじめる").assertDoesNotExist()
        composeTestRule.onNodeWithText("再開 (20/35)").assertExists()
        composeTestRule.onNodeWithTag("PastDayDeckCard_YESTERDAY").performClick()
        assertEquals(1, clickedPartIndex)
    }

    @Test
    fun pastDayDecksCard_singlePartInProgress_showsResumeBadgeWithProgress() {
        val deckYesterday = Deck(
            id = "past_yesterday_sub1",
            subjectId = "sub1",
            name = "昨日のカード",
        )
        val part0 = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 12, count = 12)
        val activeSession = StudySession(
            deckId = deckYesterday.id,
            partIndex = 0,
            currentCardIndex = 4,
            isCompleted = false,
        )
        val model = PastDayDeckUiModel(
            type = PastDayDeckType.YESTERDAY,
            deck = deckYesterday,
            parts = listOf(DeckPartWithSession(part = part0, session = activeSession)),
            totalCount = 12,
        )

        var clickedPartIndex: Int? = null
        composeTestRule.setContent {
            PastDayDecksCard(
                decks = listOf(model),
                onPartClick = { _, pIdx -> clickedPartIndex = pIdx },
            )
        }

        composeTestRule.onNodeWithText("再開 (4/12)").assertExists()
        composeTestRule.onNodeWithText("昨日のカード").performClick()
        assertEquals(0, clickedPartIndex)
    }
}
