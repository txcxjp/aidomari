package com.aidomari.app.ui.notice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.aidomari.app.core.notice.FileAppNoticeStore
import com.aidomari.app.core.notice.NoticeAction
import com.aidomari.app.core.notice.NoticeCategory
import com.aidomari.app.core.notice.NoticeSeverity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoticeListScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun screen_displaysNotices_filtersCategories_expandsDetail_andMarksRead() {
        val store = FileAppNoticeStore()
        val errorNotice = store.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.ERROR,
            title = "カード作成に失敗しました",
            summary = "「人文学概論」: HTTP 429 利用制限",
            detailText = "モデル: gemini-3.5-flash-lite\n詳細: 429 Too Many Requests",
            action = NoticeAction.OpenBrowsingDigest,
            createdAt = 2000L,
        )!!
        store.addNotice(
            category = NoticeCategory.SUGOROKU,
            severity = NoticeSeverity.SUCCESS,
            title = "宗谷岬に到着しました！",
            summary = "北海道最北端チェックポイント",
            action = NoticeAction.OpenSugorokuMap,
            createdAt = 1000L,
        )

        var lastAction: NoticeAction? = null
        composeTestRule.setContent {
            NoticeListScreen(
                noticeStore = store,
                onBack = {},
                onActionClick = { lastAction = it },
            )
        }

        // Both notices visible under "すべて (2)"
        composeTestRule.onNodeWithText("カード作成に失敗しました").assertIsDisplayed()
        composeTestRule.onNodeWithText("宗谷岬に到着しました！").assertIsDisplayed()
        composeTestRule.onNodeWithText("2件未読").assertIsDisplayed()

        // Filter to すごろく
        composeTestRule.onNodeWithText("すごろく (1)").performClick()
        composeTestRule.onNodeWithText("宗谷岬に到着しました！").assertIsDisplayed()
        composeTestRule.onNodeWithText("カード作成に失敗しました").assertDoesNotExist()

        // Back to すべて and expand detail on error notice -> marks it read
        composeTestRule.onNodeWithText("すべて (2)").performClick()
        composeTestRule.onNodeWithTag("NoticeCard_${errorNotice.id}").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("詳細をコピー").assertIsDisplayed()
        assertEquals(1, store.unreadCount.value)

        // Click action button
        composeTestRule.onNodeWithText("自動デッキ作成を開く").performClick()
        assertEquals(NoticeAction.OpenBrowsingDigest, lastAction)

        // Mark remaining read
        composeTestRule.onNodeWithTag("NoticeMarkAllReadButton").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, store.unreadCount.value)
    }

    @Test
    fun screen_systemCategoryChip_filtersSystemNotices() {
        val store = FileAppNoticeStore()
        store.addNotice(
            category = NoticeCategory.SYSTEM,
            severity = NoticeSeverity.INFO,
            title = "メンテナンスのお知らせ",
            summary = "アプリ更新情報",
            createdAt = 2000L,
        )
        store.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.SUCCESS,
            title = "カード生成が完了しました",
            summary = "10件追加",
            action = NoticeAction.OpenBrowsingDigest,
            createdAt = 1000L,
        )

        composeTestRule.setContent {
            NoticeListScreen(
                noticeStore = store,
                onBack = {},
                onActionClick = {},
            )
        }

        composeTestRule.onNodeWithText("お知らせ (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("お知らせ (1)").performClick()

        composeTestRule.onNodeWithText("メンテナンスのお知らせ").assertIsDisplayed()
        composeTestRule.onNodeWithText("カード生成が完了しました").assertDoesNotExist()
    }

    @Test
    fun screen_sugorokuUnavailable_hidesOpenSugorokuActionButton() {
        val store = FileAppNoticeStore()
        store.addNotice(
            category = NoticeCategory.SUGOROKU,
            severity = NoticeSeverity.SUCCESS,
            title = "宗谷岬に到着しました！",
            summary = "チェックポイント達成",
            action = NoticeAction.OpenSugorokuMap,
            createdAt = 2000L,
        )
        store.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.ERROR,
            title = "カード生成が中断されました",
            summary = "一部保存済み",
            action = NoticeAction.OpenBrowsingDigest,
            createdAt = 1000L,
        )

        composeTestRule.setContent {
            NoticeListScreen(
                noticeStore = store,
                onBack = {},
                onActionClick = {},
                isSugorokuAvailable = false,
            )
        }

        composeTestRule.onNodeWithText("宗谷岬に到着しました！").assertIsDisplayed()
        composeTestRule.onNodeWithText("すごろくを見る").assertDoesNotExist()
        composeTestRule.onNodeWithText("自動デッキ作成を開く").assertIsDisplayed()
    }
}
