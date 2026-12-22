package com.aidomari.app.ui.share

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.aidomari.app.core.share.FetchedArticle
import com.aidomari.app.core.share.ParsedShareContent
import com.aidomari.app.core.share.ShareArticleFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareReceiverActivityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dummyFetcher = object : ShareArticleFetcher {
        override suspend fun fetchArticle(url: String): Result<FetchedArticle> = Result.success(
            FetchedArticle(
                title = "知床の自然環境",
                content = "知床半島はオホーツク海に突き出た豊かな生態系を持つ世界遺産です。",
            ),
        )
    }

    @Test
    fun screen_rendersShareContent_andSavesForLater() {
        var savedUrl = ""
        var savedTitle = ""
        var savedContent = ""
        var navigateToDigest = true

        val parsed = ParsedShareContent(
            url = "https://example.com/hokkaido",
            title = "北海道の観光名所",
            content = "札幌、函館、旭川、小樽などの見どころを解説します。",
            isUrlOnly = false,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { u, t, c, n ->
                    savedUrl = u
                    savedTitle = t
                    savedContent = c
                    navigateToDigest = n
                },
                onDismiss = {},
            )
        }

        // Verify title & card
        composeTestRule.onNodeWithTag("ShareReceiverCard").assertIsDisplayed()
        composeTestRule.onNodeWithText("愛泊に保存").assertIsDisplayed()
        composeTestRule.onNodeWithText("example.com").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ShareSaveButton").assertIsEnabled()

        // Click Save
        composeTestRule.onNodeWithTag("ShareSaveButton").performClick()

        assertEquals("https://example.com/hokkaido", savedUrl)
        assertEquals("北海道の観光名所", savedTitle)
        assertEquals("札幌、函館、旭川、小樽などの見どころを解説します。", savedContent)
        assertFalse(navigateToDigest)
    }

    @Test
    fun screen_clickDeckifyNow_callsOnSaveWithNavigateToDigestTrue() {
        var navigateToDigest = false

        val parsed = ParsedShareContent(
            url = "https://example.com/article",
            title = "技術メモ",
            content = "重要なアルゴリズムの解説です。",
            isUrlOnly = false,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { _, _, _, n ->
                    navigateToDigest = n
                },
                onDismiss = {},
            )
        }

        composeTestRule.onNodeWithTag("ShareDeckifyButton").performClick()
        assertTrue(navigateToDigest)
    }

    @Test
    fun screen_urlOnly_fetchesContentAndEnablesSave() {
        var savedTitle = ""
        var savedContent = ""

        val parsed = ParsedShareContent(
            url = "https://example.com/shiretoko",
            title = "共有記事",
            content = "",
            isUrlOnly = true,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { _, t, c, _ ->
                    savedTitle = t
                    savedContent = c
                },
                onDismiss = {},
            )
        }

        composeTestRule.waitForIdle()

        // Fetched title & content should be populated
        composeTestRule.onNodeWithTag("ShareSaveButton").assertIsEnabled()
        composeTestRule.onNodeWithTag("ShareSaveButton").performClick()

        assertEquals("知床の自然環境", savedTitle)
        assertEquals("知床半島はオホーツク海に突き出た豊かな生態系を持つ世界遺産です。", savedContent)
    }

    @Test
    fun screen_excludedPrivacyUrl_displaysWarningAndDisablesSave() {
        val parsed = ParsedShareContent(
            url = "https://login.live.com/oauth",
            title = "ログイン画面",
            content = "パスワードを入力してください",
            isUrlOnly = false,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { _, _, _, _ -> },
                onDismiss = {},
            )
        }

        composeTestRule.onNodeWithText("プライバシー保護のため、除外対象のドメイン/ページです（保存されません）").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ShareSaveButton").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").assertIsNotEnabled()
    }

    @Test
    fun screen_fetchError_displaysErrorBanner_disablesDeckify_enablesUrlOnlySave() {
        var savedUrl = ""
        var savedTitle = ""
        var savedContent = ""
        var navigateToDigest = true

        val failingFetcher = object : ShareArticleFetcher {
            override suspend fun fetchArticle(url: String): Result<FetchedArticle> =
                Result.failure(IOException("非暗号化通信(HTTP)のサイトのため、セキュリティ保護により自動取得できません"))
        }

        val parsed = ParsedShareContent(
            url = "http://www.110kz.com/033/",
            title = "度胸だめし",
            content = "",
            isUrlOnly = true,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = failingFetcher,
                onSave = { u, t, c, n ->
                    savedUrl = u
                    savedTitle = t
                    savedContent = c
                    navigateToDigest = n
                },
                onDismiss = {},
            )
        }

        composeTestRule.waitForIdle()

        // Error banner should be visible
        composeTestRule.onNodeWithTag("ShareFetchErrorBanner", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("本文の自動取得に失敗しました").assertIsDisplayed()
        composeTestRule.onNodeWithText("非暗号化通信(HTTP)のサイトのため、セキュリティ保護により自動取得できません").assertIsDisplayed()

        // Deckify button must be disabled because content is blank
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performScrollTo().assertIsNotEnabled()

        // Save button must display "URLのみ保存" and be enabled
        composeTestRule.onNodeWithTag("ShareSaveButton").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithText("URLのみ保存").assertIsDisplayed()

        // Click URL-only save
        composeTestRule.onNodeWithTag("ShareSaveButton").performClick()

        assertEquals("http://www.110kz.com/033/", savedUrl)
        assertEquals("度胸だめし", savedTitle)
        assertEquals("(URL: http://www.110kz.com/033/)", savedContent)
        assertFalse(navigateToDigest)
    }

    @Test
    fun screen_fetchError_manualContentInput_enablesDeckifyButton() {
        var onSaveCount = 0
        var savedContent = ""
        var navigateToDigest = false

        val failingFetcher = object : ShareArticleFetcher {
            override suspend fun fetchArticle(url: String): Result<FetchedArticle> =
                Result.failure(IOException("非暗号化通信(HTTP)のサイトのため、セキュリティ保護により自動取得できません"))
        }

        val parsed = ParsedShareContent(
            url = "http://www.110kz.com/033/",
            title = "度胸だめし",
            content = "",
            isUrlOnly = true,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = failingFetcher,
                onSave = { _, _, c, n ->
                    onSaveCount++
                    savedContent = c
                    navigateToDigest = n
                },
                onDismiss = {},
            )
        }

        composeTestRule.waitForIdle()

        // Input text manually into ShareContentInput
        composeTestRule.onNodeWithTag("ShareContentInput").performScrollTo().performTextReplacement("手動でコピー＆ペーストした怪談話の本文です。")
        composeTestRule.waitForIdle()

        // Now deckify button should become enabled!
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performClick()
        composeTestRule.waitForIdle()

        println("DEBUG: onSaveCount = $onSaveCount, savedContent = '$savedContent'")

        assertEquals(1, onSaveCount)
        assertEquals("手動でコピー＆ペーストした怪談話の本文です。", savedContent)
        assertTrue(navigateToDigest)
    }

    @Test
    fun screen_uriLoaderMarkdown_populatesFieldsAndSavesLocalImportUrl() {
        var savedUrl = ""
        var savedTitle = ""
        var savedContent = ""
        var navigateToDigest = false

        val initialParsed = ParsedShareContent(
            url = null,
            title = "",
            content = "",
            isUrlOnly = false,
            sourceLabel = "notes.md",
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = initialParsed,
                fetcher = dummyFetcher,
                uriLoader = {
                    Result.success(
                        ParsedShareContent(
                            url = null,
                            title = "認識論まとめ",
                            content = "# 認識論まとめ\n\n知識の定義についてのノート。",
                            isUrlOnly = false,
                            sourceLabel = "notes.md",
                        ),
                    )
                },
                onSave = { u, t, c, n ->
                    savedUrl = u
                    savedTitle = t
                    savedContent = c
                    navigateToDigest = n
                },
                onDismiss = {},
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("notes.md").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performClick()

        assertTrue(savedUrl.startsWith("file://import/"))
        assertEquals("認識論まとめ", savedTitle)
        assertTrue(savedContent.contains("知識の定義についてのノート。"))
        assertTrue(navigateToDigest)
    }

    @Test
    fun screen_uriLoaderFailure_showsFileErrorBannerAndDisablesButtons() {
        val initialParsed = ParsedShareContent(
            url = null,
            title = "",
            content = "",
            isUrlOnly = false,
            sourceLabel = "broken.bin",
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = initialParsed,
                fetcher = dummyFetcher,
                uriLoader = {
                    Result.failure(IllegalArgumentException("Markdown・HTML・テキストファイルのみ読み込めます"))
                },
                onSave = { _, _, _, _ -> },
                onDismiss = {},
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ファイルの読み込みに失敗しました").assertIsDisplayed()
        composeTestRule.onNodeWithText("Markdown・HTML・テキストファイルのみ読み込めます").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ShareSaveButton").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun screen_rapidDoubleTapOnActionButtons_invokesOnSaveOnlyOnce() {
        var saveCallCount = 0
        val parsed = ParsedShareContent(
            url = "https://example.com/article",
            title = "二重タップ防止テスト",
            content = "二重タップしても保存は一度だけ実行されるべき本文です。",
            isUrlOnly = false,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { _, _, _, _ -> saveCallCount++ },
                onDismiss = {},
            )
        }

        composeTestRule.onNodeWithTag("ShareDeckifyButton").performScrollTo().assertIsEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performClick()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").performClick()
        composeTestRule.waitForIdle()

        assertEquals(1, saveCallCount)
        composeTestRule.onNodeWithTag("ShareDeckifyButton").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("ShareSaveButton").assertIsNotEnabled()
    }

    @Test
    fun screen_localhostWithPort_displaysPrivacyWarningAndDisablesSave() {
        val parsed = ParsedShareContent(
            url = "http://localhost:8877/private-notes",
            title = "Local Notes",
            content = "ローカルサーバー上のメモ",
            isUrlOnly = false,
        )

        composeTestRule.setContent {
            ShareReceiverScreen(
                parsed = parsed,
                fetcher = dummyFetcher,
                onSave = { _, _, _, _ -> },
                onDismiss = {},
            )
        }

        composeTestRule.onNodeWithText("プライバシー保護のため、除外対象のドメイン/ページです（保存されません）").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ShareSaveButton").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("ShareDeckifyButton").assertIsNotEnabled()
    }
}
