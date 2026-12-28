package com.aidomari.app.ui.deck.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.aidomari.app.domain.model.Deck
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
class DeckDialogsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun addDeckDialog_createsDeck_onConfirm() {
        var createdName: String? = null
        var createdSplitSize: Int? = null
        var createdAutoContinue: Boolean? = null

        composeTestRule.setContent {
            AddDeckDialog(
                onDismissRequest = {},
                onConfirm = { name, splitSize, autoContinue, _, _, _, _ ->
                    createdName = name
                    createdSplitSize = splitSize
                    createdAutoContinue = autoContinue
                },
            )
        }

        composeTestRule.onNodeWithText("新規デッキの作成").assertIsDisplayed()
        composeTestRule.onNodeWithText("デッキ名").performTextInput("TOEIC頻出")
        composeTestRule.onNodeWithText("作成").performClick()

        assertEquals("TOEIC頻出", createdName)
        assertEquals(10, createdSplitSize)
        assertEquals(true, createdAutoContinue)
    }

    @Test
    fun editDeckDialog_updatesDeck_onConfirm() {
        val deck = Deck(id = "deck-1", subjectId = "sub-1", name = "旧タイトル", splitSize = 30)
        var updatedDeck: Deck? = null

        composeTestRule.setContent {
            EditDeckDialog(
                deck = deck,
                onDismissRequest = {},
                onConfirm = { updatedDeck = it },
            )
        }

        composeTestRule.onNodeWithText("デッキ設定の変更").assertIsDisplayed()
        composeTestRule.onNodeWithText("保存").performClick()

        assertEquals("旧タイトル", updatedDeck?.name)
        assertEquals(30, updatedDeck?.splitSize)
    }

    @Test
    fun editDeckDialog_changingSplitSize_displaysSessionResetWarning() {
        val deck = Deck(id = "deck-1", subjectId = "sub-1", name = "分割警告テスト", splitSize = 30)

        composeTestRule.setContent {
            EditDeckDialog(
                deck = deck,
                onDismissRequest = {},
                onConfirm = {},
            )
        }

        composeTestRule.onNodeWithText("30").performTextReplacement("15")
        composeTestRule.onNodeWithText("※分割枚数を変更すると、このデッキの学習進行状況（完了・途中再開）がリセットされます。")
            .assertIsDisplayed()
    }

    @Test
    fun editDeckDialog_whenRenameDisallowed_hidesNameFieldAndUpdatesAutoContinueAndSplitSize() {
        val deck = Deck(
            id = "past_yesterday_sub-1",
            subjectId = "sub-1",
            name = "昨日のカード",
            splitSize = 50,
            autoContinue = true,
        )
        var updatedDeck: Deck? = null

        composeTestRule.setContent {
            EditDeckDialog(
                deck = deck,
                allowRename = false,
                onDismissRequest = {},
                onConfirm = { updatedDeck = it },
            )
        }

        composeTestRule.onNodeWithText("「昨日のカード」の設定").assertIsDisplayed()
        composeTestRule.onNodeWithText("デッキ名").assertDoesNotExist()
        composeTestRule.onNodeWithText("出題の向き").assertDoesNotExist()
        composeTestRule.onNodeWithText("50").performTextReplacement("20")
        composeTestRule.onNodeWithTag("EditDeckAutoContinueSwitch").performClick()
        composeTestRule.onNodeWithText("保存").performClick()

        assertEquals("昨日のカード", updatedDeck?.name)
        assertEquals(20, updatedDeck?.splitSize)
        assertFalse(updatedDeck?.autoContinue == true)
    }

    @Test
    fun editDeckDialog_forBookmarkDeck_hidesStudyDirectionAndPreservesExistingDirection() {
        val deck = Deck(
            id = "bookmark_sub-1",
            subjectId = "sub-1",
            name = "ブックマーク",
            splitSize = 50,
            studyDirection = com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
        )
        var updatedDeck: Deck? = null

        composeTestRule.setContent {
            EditDeckDialog(
                deck = deck,
                onDismissRequest = {},
                onConfirm = { updatedDeck = it },
            )
        }

        composeTestRule.onNodeWithText("出題の向き").assertDoesNotExist()
        composeTestRule.onNodeWithText("保存").performClick()
        assertEquals(
            com.aidomari.app.domain.model.StudyDirection.DESCRIPTION_TO_TERM,
            updatedDeck?.studyDirection,
        )
    }

    @Test
    fun deleteDeckConfirmDialog_confirms_onDelete() {
        val deck = Deck(id = "deck-1", subjectId = "sub-1", name = "削除対象デッキ")
        var confirmed = false

        composeTestRule.setContent {
            DeleteDeckConfirmDialog(
                deck = deck,
                onDismissRequest = {},
                onConfirm = { confirmed = true },
            )
        }

        composeTestRule.onNodeWithText("デッキの削除").assertIsDisplayed()
        composeTestRule.onNodeWithText("削除する").performClick()
        assertTrue(confirmed)
    }

    @Test
    fun addDeckDialog_splitSizeBelowFive_displaysErrorAndDisablesCreateButton() {
        composeTestRule.setContent {
            AddDeckDialog(
                onDismissRequest = {},
                onConfirm = { _, _, _, _, _, _, _ -> },
            )
        }

        composeTestRule.onNodeWithText("デッキ名").performTextInput("制約テスト")
        composeTestRule.onNodeWithText("10").performTextReplacement("4")
        composeTestRule.onNodeWithText("5枚以上を指定してください").assertIsDisplayed()
        composeTestRule.onNodeWithText("作成").assertIsNotEnabled()

        composeTestRule.onNodeWithText("4").performTextReplacement("0")
        composeTestRule.onNodeWithText("5枚以上を指定してください").assertIsDisplayed()
        composeTestRule.onNodeWithText("作成").assertIsNotEnabled()

        composeTestRule.onNodeWithText("0").performTextReplacement("5")
        composeTestRule.onNodeWithText("5枚以上を指定してください").assertDoesNotExist()
        composeTestRule.onNodeWithText("作成").assertIsEnabled()
    }

    @Test
    fun editDeckDialog_splitSizeBelowFive_displaysErrorAndDisablesSaveButton() {
        val deck = Deck(id = "deck-min", subjectId = "sub-1", name = "下限テスト", splitSize = 30)
        composeTestRule.setContent {
            EditDeckDialog(
                deck = deck,
                onDismissRequest = {},
                onConfirm = {},
            )
        }

        composeTestRule.onNodeWithText("30").performTextReplacement("4")
        composeTestRule.onNodeWithText("5枚以上を指定してください").assertIsDisplayed()
        composeTestRule.onNodeWithText("保存").assertIsNotEnabled()

        composeTestRule.onNodeWithText("4").performTextReplacement("5")
        composeTestRule.onNodeWithText("5枚以上を指定してください").assertDoesNotExist()
        composeTestRule.onNodeWithText("保存").assertIsEnabled()
    }
}
