package com.aidomari.app.ui.study

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.ui.study.components.CardFaceBack
import com.aidomari.app.ui.study.components.CardFaceFront
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardFaceReverseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testCard = Card(
        id = "c1",
        deckId = "d1",
        term = "Perspective",
        description = "視点・観点",
        userQuestion = "How do you use it?",
        userSupplement = "Point of view",
    )

    @Test
    fun cardFaceFront_normalMode_displaysFrontWordAndSpeaker() {
        var spoken = false
        composeTestRule.setContent {
            CardFaceFront(
                card = testCard,
                onSpeak = { spoken = true },
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
            )
        }

        composeTestRule.onNodeWithText("Perspective").assertIsDisplayed()
        composeTestRule.onNodeWithText("How do you use it?").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").assertIsDisplayed().performClick()
        assertTrue(spoken)
    }

    @Test
    fun cardFaceFront_reverseMode_displaysMeaningWithFrontSpeaker() {
        var spoken = false
        composeTestRule.setContent {
            CardFaceFront(
                card = testCard,
                onSpeak = { spoken = true },
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            )
        }

        composeTestRule.onNodeWithText("視点・観点").assertIsDisplayed()
        composeTestRule.onNodeWithText("How do you use it?").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").assertIsDisplayed().performClick()
        assertTrue(spoken)
    }

    @Test
    fun cardFaceBack_reverseMode_displaysFrontWordWithSpeakerAndMeaning() {
        var spoken = false
        var doneClicked = false
        var retryClicked = false

        composeTestRule.setContent {
            CardFaceBack(
                card = testCard,
                onDone = { doneClicked = true },
                onRetry = { retryClicked = true },
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
                onSpeak = { spoken = true },
            )
        }

        composeTestRule.onNodeWithText("Perspective").assertIsDisplayed()
        composeTestRule.onNodeWithText("視点・観点").assertIsDisplayed()
        composeTestRule.onNodeWithText("Point of view").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").assertIsDisplayed().performClick()
        assertTrue(spoken)

        composeTestRule.onNodeWithText("覚えた").assertIsDisplayed().performClick()
        assertTrue(doneClicked)

        composeTestRule.onNodeWithText("もう一度").assertIsDisplayed().performClick()
        assertTrue(retryClicked)
    }

    @Test
    fun cardFaceBack_normalMode_displaysPromptTermMeaningAndSpeaker() {
        var spoken = false
        composeTestRule.setContent {
            CardFaceBack(
                card = testCard,
                onDone = {},
                onRetry = {},
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
                onSpeak = { spoken = true },
            )
        }

        composeTestRule.onNodeWithText("Perspective").assertIsDisplayed()
        composeTestRule.onNodeWithText("視点・観点").assertIsDisplayed()
        composeTestRule.onNodeWithText("Point of view").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").assertIsDisplayed().performClick()
        assertTrue(spoken)
    }

    @Test
    fun cardFaceBack_withRelatedCards_displaysRelatedSectionAndNavigates() {
        val relatedCard = Card(
            id = "c2",
            deckId = "d1",
            term = "Prospect",
            description = "見通し・展望 (shares root with perspective)",
        )
        var clickedCard: Card? = null

        composeTestRule.setContent {
            CardFaceBack(
                card = testCard,
                onDone = {},
                onRetry = {},
                candidateCards = listOf(testCard, relatedCard),
                onKeywordClick = { clickedCard = it },
            )
        }

        composeTestRule.onNodeWithText("関連項目 (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Prospect").assertIsDisplayed().performClick()
        assertEquals("c2", clickedCard?.id)
    }

    @Test
    fun cardFaceBack_resetsRelatedItemsExpanded_whenCardChanges() {
        val relatedCard = Card(
            id = "c2",
            deckId = "d1",
            term = "Prospect",
            description = "見通し・展望 (shares root with perspective and respect)",
        )
        val secondCard = Card(
            id = "c3",
            deckId = "d1",
            term = "Respect",
            description = "敬意・尊重",
        )
        val activeCard = mutableStateOf(testCard)

        composeTestRule.setContent {
            CardFaceBack(
                card = activeCard.value,
                onDone = {},
                onRetry = {},
                candidateCards = listOf(testCard, relatedCard, secondCard),
                onKeywordClick = {},
            )
        }

        // Collapse on first card
        composeTestRule.onNodeWithText("Prospect").assertIsDisplayed()
        composeTestRule.onNodeWithText("関連項目 (1)").performClick()
        composeTestRule.onNodeWithText("Prospect").assertDoesNotExist()

        // Switch to second card -> related items start expanded again
        activeCard.value = secondCard
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Prospect").assertIsDisplayed()
    }

    @Test
    fun cardFace_longDescriptionInDescriptionFirstDirection_displaysCleanlyOnBothFaces() {
        val longDescription =
            "ある選択を行ったことで断念せざるを得なかった他の代替選択肢のうち、最も価値が高かったものから得られたはずの最大利益。"
        val longCard = Card(
            id = "c-long",
            deckId = "d1",
            term = "機会費用",
            description = longDescription,
            userSupplement = "意思決定の比較評価において重要な概念。",
        )

        composeTestRule.setContent {
            CardFaceFront(
                card = longCard,
                onSpeak = {},
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
            )
        }
        composeTestRule.onNodeWithText(longDescription).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").assertIsDisplayed()
    }

    @Test
    fun cardFaceBack_longDescriptionInDescriptionFirstDirection_displaysAnswerAndActions() {
        val longDescription =
            "ある選択を行ったことで断念せざるを得なかった他の代替選択肢のうち、最も価値が高かったものから得られたはずの最大利益。"
        val longCard = Card(
            id = "c-long-back",
            deckId = "d1",
            term = "機会費用",
            description = longDescription,
            userSupplement = "意思決定の比較評価において重要な概念。",
        )

        composeTestRule.setContent {
            CardFaceBack(
                card = longCard,
                onDone = {},
                onRetry = {},
                studyDirection = StudyDirection.DESCRIPTION_TO_TERM,
                onSpeak = {},
            )
        }
        composeTestRule.onNodeWithText("機会費用").assertIsDisplayed()
        composeTestRule.onNodeWithText(longDescription).assertIsDisplayed()
        composeTestRule.onNodeWithText("覚えた").assertIsDisplayed()
        composeTestRule.onNodeWithText("もう一度").assertIsDisplayed()
    }

    @Test
    fun cardFaceBack_longTermAndDescriptionInTermFirstDirection_displaysBothPromptTermAndAnswer() {
        val longTerm = "Marginal Rate of Technical Substitution"
        val longDescription =
            "生産量を一定に保ったまま、ある生産要素の投入量を1単位減らしたときに必要となる他方の生産要素の増加分を表す比率。"
        val longCard = Card(
            id = "c-long-term-first",
            deckId = "d1",
            term = longTerm,
            description = longDescription,
            userSupplement = "等量曲線の傾きの絶対値に相当する。",
        )

        composeTestRule.setContent {
            CardFaceBack(
                card = longCard,
                onDone = {},
                onRetry = {},
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
                onSpeak = {},
            )
        }

        composeTestRule.onNodeWithText(longTerm).assertIsDisplayed()
        composeTestRule.onNodeWithText(longDescription).assertIsDisplayed()
        composeTestRule.onNodeWithText("覚えた").assertIsDisplayed()
        composeTestRule.onNodeWithText("もう一度").assertIsDisplayed()
    }

    @Test
    fun cardFaces_placeSpeakerAndStarTopLeft_pencilMenuTopRight_hideSnoozeButton_andDisableNotesTap() {
        val unbookmarkedCard = testCard.copy(isBookmarked = false)
        var bookmarkToggleCount = 0
        var editNotesCount = 0
        var snoozeCount = 0
        var deleteCount = 0

        composeTestRule.setContent {
            CardFaceFront(
                card = unbookmarkedCard,
                onSpeak = {},
                onToggleBookmark = { bookmarkToggleCount++ },
                onEditNotes = { editNotesCount++ },
                onSnoozeCard = { snoozeCount++ },
                snoozeDurationLabel = "1日",
                onDeleteCard = { deleteCount++ },
            )
        }

        // Front: Speaker & Bookmark toggle are on top-left; Pencil menu is on top-right; userQuestion is not clickable
        val speakBounds = composeTestRule.onNodeWithContentDescription("Speak").getUnclippedBoundsInRoot()
        val starBounds = composeTestRule.onNodeWithContentDescription("Bookmark").getUnclippedBoundsInRoot()
        val menuBounds = composeTestRule.onNodeWithContentDescription("Card Options").getUnclippedBoundsInRoot()
        assertTrue(speakBounds.left < starBounds.left)
        assertTrue(starBounds.right < menuBounds.left)
        composeTestRule.onNodeWithContentDescription("Bookmark").performClick()
        assertEquals(1, bookmarkToggleCount)
        composeTestRule.onNodeWithText("How do you use it?").assertHasNoClickAction()
        assertEquals(0, editNotesCount)

        // Open front card pencil menu -> all 3 card items present
        composeTestRule.onNodeWithContentDescription("Card Options").performClick()
        composeTestRule.onNodeWithText("メモ・疑問点を編集").performClick()
        assertEquals(1, editNotesCount)
    }

    @Test
    fun cardFaceBack_hidesSnoozeButton_disablesSupplementTap_togglesBookmark_andOpensCardMenu() {
        val bookmarkedCard = testCard.copy(isBookmarked = true)
        var bookmarkToggled = false
        var editNotesClicked = false
        var snoozeClicked = false
        var deleteClicked = false

        composeTestRule.setContent {
            CardFaceBack(
                card = bookmarkedCard,
                onDone = {},
                onRetry = {},
                onSpeak = {},
                onToggleBookmark = { bookmarkToggled = true },
                onEditNotes = { editNotesClicked = true },
                onSnoozeCard = { snoozeClicked = true },
                snoozeDurationLabel = "1日",
                onDeleteCard = { deleteClicked = true },
            )
        }

        composeTestRule.onNodeWithContentDescription("Bookmark").assertIsDisplayed().performClick()
        assertTrue(bookmarkToggled)
        composeTestRule.onNodeWithText("休眠").assertDoesNotExist()
        composeTestRule.onNodeWithText("Point of view").assertHasNoClickAction()
        composeTestRule.onNodeWithText("補足メモ").assertHasNoClickAction()
        assertFalse(editNotesClicked)

        composeTestRule.onNodeWithContentDescription("Card Options").performClick()
        composeTestRule.onNodeWithText("しばらく表示しない (1日)").performClick()
        assertTrue(snoozeClicked)

        composeTestRule.onNodeWithContentDescription("Card Options").performClick()
        composeTestRule.onNodeWithText("メモ・疑問点を編集").performClick()
        assertTrue(editNotesClicked)

        composeTestRule.onNodeWithContentDescription("Card Options").performClick()
        composeTestRule.onNodeWithText("カードを削除").performClick()
        assertTrue(deleteClicked)
    }

    @Test
    fun cardFaceFront_breaksLineBeforeFormalName_whileSpeakingRawTerm() {
        val formalCard = Card(
            id = "c-formal",
            deckId = "d1",
            term = "URL<Uniform Resource Locator>",
            description = "Webの住所<Resource Identifier>",
        )
        var spokenText: String? = null
        composeTestRule.setContent {
            CardFaceFront(
                card = formalCard,
                onSpeak = { spokenText = formalCard.term },
                studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
            )
        }

        composeTestRule.onNodeWithText("URL\n<Uniform Resource Locator>").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Speak").performClick()
        assertEquals("URL<Uniform Resource Locator>", spokenText)
    }

    @Test
    fun cardFaceBack_normalAndReverseMode_breakLineBeforeFormalName() {
        val formalCard = Card(
            id = "c-formal",
            deckId = "d1",
            term = "URL<Uniform Resource Locator>",
            description = "Webの住所<Resource Identifier>",
        )
        val isReverse = mutableStateOf(false)
        composeTestRule.setContent {
            CardFaceBack(
                card = formalCard,
                onDone = {},
                onRetry = {},
                studyDirection = if (isReverse.value) {
                    StudyDirection.DESCRIPTION_TO_TERM
                } else {
                    StudyDirection.TERM_TO_DESCRIPTION
                },
            )
        }

        composeTestRule.onNodeWithText("URL\n<Uniform Resource Locator>").assertIsDisplayed()
        composeTestRule.onNodeWithText("Webの住所\n<Resource Identifier>").assertIsDisplayed()

        composeTestRule.runOnUiThread { isReverse.value = true }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("URL\n<Uniform Resource Locator>").assertIsDisplayed()
        composeTestRule.onNodeWithText("Webの住所\n<Resource Identifier>").assertIsDisplayed()
    }
}
