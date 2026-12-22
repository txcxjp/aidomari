package com.aidomari.app.ui.digest

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowsingDigestDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun cardReviewDialog_fallbackDestinationForm_staysVisibleWhileTypingDeckNameAndSwitchingSubject() {
        val article = SourceArticle(
            id = "art-fallback",
            url = "https://example.com/fallback",
            domain = "example.com",
            title = "フォールバック確認記事",
            extractedText = "テスト本文",
            status = ArticleStatus.PENDING,
        )
        val subjects = listOf(
            Subject(id = "sub-1", name = "英語", ttsLanguage = "en-US"),
            Subject(id = "sub-2", name = "歴史", ttsLanguage = "ja"),
        )
        val candidates = listOf(
            CardCandidateItem(id = "c-1", term = "epistemology", description = "認識論"),
        )
        var selectedSubjectId by mutableStateOf<String?>(null)
        var newDeckName by mutableStateOf("")
        var studyDirection by mutableStateOf(StudyDirection.DESCRIPTION_TO_TERM)

        composeTestRule.setContent {
            CardReviewDialog(
                article = article,
                candidates = candidates,
                subjects = subjects,
                selectedSubjectId = selectedSubjectId,
                newDeckName = newDeckName,
                onSubjectSelect = { selectedSubjectId = it },
                onDeckNameChange = { newDeckName = it },
                onToggleSelect = {},
                onSelectAll = {},
                onCandidateChange = { _, _, _, _ -> },
                onSave = {},
                onDismiss = {},
                selectedStudyDirection = studyDirection,
                onStudyDirectionSelect = { studyDirection = it },
            )
        }

        composeTestRule.onNodeWithText("保存先設定").assertIsDisplayed()

        // Choose first subject
        composeTestRule.onNodeWithText("科目").performClick()
        composeTestRule.onNodeWithText("英語").performClick()
        composeTestRule.waitForIdle()

        // Type first character and full deck name: fallback form must NOT vanish!
        composeTestRule.onNodeWithText("デッキ名").performTextReplacement("単")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("保存先設定").assertIsDisplayed()
        composeTestRule.onNodeWithText("出題の向き").assertIsDisplayed()
        composeTestRule.onNodeWithText("1枚のカードをデッキに登録").assertIsEnabled()

        composeTestRule.onNodeWithText("デッキ名").performTextReplacement("単語帳A")
        composeTestRule.waitForIdle()
        assertEquals("単語帳A", newDeckName)
        composeTestRule.onNodeWithText("保存先設定").assertIsDisplayed()

        // Switch subject while keeping entered deck name
        composeTestRule.onNodeWithText("科目").performClick()
        composeTestRule.onNodeWithText("歴史").performClick()
        composeTestRule.waitForIdle()
        assertEquals("単語帳A", newDeckName)
        composeTestRule.onNodeWithText("保存先設定").assertIsDisplayed()
    }

    @Test
    fun partialRecoveryDialog_backPressDoesNotDiscard_andExplicitDiscardInvokesDismiss() {
        var openCount = 0
        var dismissCount = 0

        composeTestRule.setContent {
            PartialRecoveryDialog(
                cardCount = 4,
                reasonMessage = "中断されました",
                onOpenReview = { openCount++ },
                onDismiss = { dismissCount++ },
            )
        }
        composeTestRule.waitForIdle()

        // System Back press must not invoke onDismiss and must keep dialog open
        val dialog = ShadowDialog.getLatestDialog() as? ComponentDialog
        composeTestRule.runOnUiThread {
            dialog?.onBackPressedDispatcher?.onBackPressed()
        }
        composeTestRule.waitForIdle()
        assertEquals(0, dismissCount)
        composeTestRule.onNodeWithText("途中まで作成したカードがあります").assertIsDisplayed()

        // Explicit "破棄する" triggers dismiss callback
        composeTestRule.onNodeWithText("破棄する").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount)
        assertEquals(0, openCount)
    }
}
