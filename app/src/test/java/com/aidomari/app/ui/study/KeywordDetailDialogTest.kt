package com.aidomari.app.ui.study

import androidx.activity.ComponentDialog
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.aidomari.app.domain.model.Card
import com.aidomari.app.ui.study.components.KeywordDetailContent
import com.aidomari.app.ui.study.components.KeywordDetailDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeywordDetailDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val cardApple = Card(
        id = "c1",
        deckId = "deck-1",
        term = "Apple",
        description = "A delicious fruit",
        userSupplement = "Rich in vitamin C",
    )

    private val cardFruit = Card(
        id = "c2",
        deckId = "deck-1",
        term = "fruit",
        description = "Seed-bearing structure in flowering plants",
    )

    private val cardCider = Card(
        id = "c3",
        deckId = "deck-1",
        term = "Cider",
        description = "Juice made from crushed apples",
    )

    @Test
    fun keywordDetailDialog_displaysInitialCardContent_withoutPrematureDismissal() {
        var dismissed = false

        composeTestRule.setContent {
            KeywordDetailDialog(
                initialCard = cardApple,
                allSubjectCards = listOf(cardApple, cardFruit),
                onDismissRequest = { dismissed = true },
                onSpeak = {},
            )
        }

        // Verify initial card is rendered in dialog format and onDismissRequest was NOT called
        assertFalse(dismissed)
        composeTestRule.onNodeWithTag("KeywordDetailDialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Apple").assertIsDisplayed()
        composeTestRule.onNodeWithText("Rich in vitamin C").assertIsDisplayed()
    }

    @Test
    fun keywordDetailDialog_systemBackPopsOneLevelAtATimeAndDismissesAtRoot() {
        val cardOrchard = Card(
            id = "c4",
            deckId = "deck-1",
            term = "Orchard",
            description = "Place where cider trees grow",
        )
        var dismissed = false

        composeTestRule.setContent {
            KeywordDetailDialog(
                initialCard = cardApple,
                allSubjectCards = listOf(cardApple, cardCider, cardOrchard),
                onDismissRequest = { dismissed = true },
                onSpeak = {},
            )
        }

        // Navigate Apple -> Cider (related items expanded by default)
        composeTestRule.onNodeWithText("関連項目 (1)")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNode(hasText("Cider") and hasClickAction())
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("戻る (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cider").assertIsDisplayed()

        // Navigate Cider -> Orchard (related items remain expanded by default on navigated card)
        composeTestRule.onNodeWithText("関連項目 (1)")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNode(hasText("Orchard") and hasClickAction())
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("戻る (2)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Orchard").assertIsDisplayed()

        // First system Back inside Dialog pops Orchard -> Cider without dismissing dialog
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        composeTestRule.runOnUiThread {
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertFalse(dismissed)
        composeTestRule.onNodeWithText("Cider").assertIsDisplayed()
        composeTestRule.onNodeWithText("戻る (1)").assertIsDisplayed()

        // Second system Back pops Cider -> Apple without dismissing dialog
        composeTestRule.runOnUiThread {
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertFalse(dismissed)
        composeTestRule.onNodeWithText("Apple").assertIsDisplayed()
        composeTestRule.onNodeWithText("関連キーワード詳細").assertIsDisplayed()

        // Third system Back at stack root dismisses the dialog
        composeTestRule.runOnUiThread {
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertTrue(dismissed)
    }

    @Test
    fun keywordDetailDialog_displaysQuestion_whenPresent() {
        val cardWithQuestion = cardApple.copy(userQuestion = "どんな果物？")

        composeTestRule.setContent {
            KeywordDetailDialog(
                initialCard = cardWithQuestion,
                allSubjectCards = listOf(cardWithQuestion),
                onDismissRequest = {},
                onSpeak = {},
            )
        }

        composeTestRule.onNodeWithText("疑問点・質問").assertIsDisplayed()
        composeTestRule.onNodeWithText("どんな果物？").assertIsDisplayed()
    }

    @Test
    fun keywordDetailDialog_displaysSupplement_whenPresent() {
        val cardWithSupplement = cardApple.copy(userSupplement = "ビタミンCが豊富に含まれる")

        composeTestRule.setContent {
            KeywordDetailDialog(
                initialCard = cardWithSupplement,
                allSubjectCards = listOf(cardWithSupplement),
                onDismissRequest = {},
                onSpeak = {},
            )
        }

        composeTestRule.onNodeWithText("補足メモ").assertIsDisplayed()
        composeTestRule.onNodeWithText("ビタミンCが豊富に含まれる").assertIsDisplayed()
    }

    @Test
    fun keywordDetailContent_moreOptions_hiddenWhenCallbacksNull() {
        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple, cardFruit),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onEditNotesClick = null,
                onDeleteClick = null,
            )
        }

        composeTestRule.onNodeWithContentDescription("More Options").assertDoesNotExist()
    }

    @Test
    fun keywordDetailContent_editNotesClick_invokesCallbackFromMoreMenu() {
        var editClicked = false

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple, cardFruit),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onEditNotesClick = { editClicked = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("More Options").performClick()
        composeTestRule.onNodeWithText("メモ・疑問点を編集").performClick()
        assertTrue(editClicked)
    }

    @Test
    fun keywordDetailContent_recursiveKeywordClick_invokesCallback() {
        var clickedCard: Card? = null

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple, cardFruit, cardCider),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = { card -> clickedCard = card },
                onSpeak = {},
            )
        }

        // Verify redundant "関連キーワード" label is not rendered
        composeTestRule.onNodeWithText("関連キーワード").assertDoesNotExist()

        // Verify "関連項目 (1)" is expanded by default and tap "Cider" to navigate
        composeTestRule.onNodeWithText("関連項目 (1)")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNode(hasText("Cider") and hasClickAction())
            .performScrollTo()
            .performClick()

        assertEquals("c3", clickedCard?.id)
        assertEquals("Cider", clickedCard?.term)
    }

    @Test
    fun keywordDetailContent_backButton_and_closeButton_invokeCallbacks() {
        var backClicked = false
        var closeClicked = false

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardFruit,
                cardStackSize = 2,
                allSubjectCards = listOf(cardApple, cardFruit),
                onBackClick = { backClicked = true },
                onCloseClick = { closeClicked = true },
                onKeywordClick = {},
                onSpeak = {},
            )
        }

        // Stack size > 1 shows "戻る (1)" button
        composeTestRule.onNodeWithText("戻る (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("戻る (1)").performClick()
        assertTrue(backClicked)

        // Close button calls onCloseClick
        composeTestRule.onNodeWithContentDescription("Close").performClick()
        assertTrue(closeClicked)
    }

    @Test
    fun keywordDetailContent_toggleBookmark_invokesCallback() {
        var toggledCard: Card? = null

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple, cardFruit),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onToggleBookmark = { toggledCard = it },
            )
        }

        composeTestRule.onNodeWithContentDescription("Toggle Bookmark").performClick()
        assertEquals("c1", toggledCard?.id)
    }

    @Test
    fun keywordDetailContent_showsRelatedItems_andInvokesKeywordClick() {
        val cardPie = Card(id = "c3", deckId = "deck-1", term = "apple pie", description = "Pastry with apples")
        var clickedCard: Card? = null

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple, cardFruit, cardPie),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = { clickedCard = it },
                onSpeak = {},
            )
        }

        composeTestRule.onNodeWithText("関連項目 (1)")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("apple pie")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals("c3", clickedCard?.id)
    }

    @Test
    fun keywordDetailContent_deleteClick_triggersCallbackFromMoreMenu() {
        var deleteClicked = false

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onDeleteClick = { deleteClicked = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("More Options").performClick()
        composeTestRule.onNodeWithText("カードを削除").performClick()
        assertTrue(deleteClicked)
    }

    @Test
    fun keywordDetailContent_deleteOptionHidden_whenDeleteCallbackNull() {
        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = cardApple,
                cardStackSize = 1,
                allSubjectCards = listOf(cardApple),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onEditNotesClick = {},
                onDeleteClick = null,
            )
        }

        composeTestRule.onNodeWithContentDescription("More Options").performClick()
        composeTestRule.onNodeWithText("カードを削除").assertDoesNotExist()
        composeTestRule.onNodeWithText("メモ・疑問点を編集").assertIsDisplayed()
    }

    @Test
    fun keywordDetailContent_breaksLineBeforeFormalName_whileSpeakingRawTerm() {
        val formalCard = Card(
            id = "c-formal",
            deckId = "deck-1",
            term = "URL<Uniform Resource Locator>",
            description = "HTTP<HyperText Transfer Protocol>で通信する住所表記",
        )
        val httpCard = Card(
            id = "c-http",
            deckId = "deck-1",
            term = "HTTP<HyperText Transfer Protocol>",
            description = "Webプロトコル",
        )
        var spokenText: String? = null

        composeTestRule.setContent {
            KeywordDetailContent(
                currentCard = formalCard,
                cardStackSize = 1,
                allSubjectCards = listOf(formalCard, httpCard),
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = { spokenText = it },
            )
        }

        composeTestRule.onNodeWithText("URL\n<Uniform Resource Locator>").assertIsDisplayed()
        composeTestRule.onNodeWithText("HTTP\n<HyperText Transfer Protocol>で通信する住所表記").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").performClick()
        assertEquals("URL<Uniform Resource Locator>", spokenText)
    }
}
