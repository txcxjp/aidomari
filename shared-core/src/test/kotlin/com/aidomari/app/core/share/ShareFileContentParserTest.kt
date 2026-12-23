package com.aidomari.app.core.share

import com.aidomari.app.core.ai.ArticleSectionParser
import com.aidomari.app.core.privacy.PrivacyFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class ShareFileContentParserTest {

    @Test
    fun parseBytes_markdownWithFrontmatterAndHeadings_extractsTitleAndPreservesSections() {
        val md = """
            ---
            title: "道東の自然史"
            tags: [hokkaido, nature]
            ---
            # 序章
            ${"知床半島は原生林と流氷が織りなす生態系で知られる。".repeat(10)}

            ## 第1節 地質
            ${"千島弧の火山活動により険しい山々が形成された。".repeat(200)}

            ## 第2節 生態
            ${"オホーツク海の流氷が栄養塩を運び豊かな漁場を支えている。".repeat(200)}
        """.trimIndent()

        val result = ShareFileContentParser.parseBytes(
            bytes = md.toByteArray(StandardCharsets.UTF_8),
            fileName = "douto.md",
            mimeType = "text/plain", // File explorers often mislabel .md as text/plain
        )

        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("道東の自然史", parsed.title)
        assertEquals("douto.md", parsed.sourceLabel)
        assertFalse(parsed.content.contains("tags:"))
        assertTrue(parsed.content.contains("## 第1節 地質"))

        val sections = ArticleSectionParser.parse(parsed.title, parsed.content)
        assertEquals(3, sections.size)
        assertEquals("序章", sections[0].title)
        assertEquals("第1節 地質", sections[1].title)
        assertEquals("第2節 生態", sections[2].title)
    }

    @Test
    fun parseBytes_markdownWithBom_stripsBomAndUsesH1Title() {
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val mdBytes = "# 認識論ノート\n\n知識の正当化について検討する。".toByteArray(StandardCharsets.UTF_8)

        val result = ShareFileContentParser.parseBytes(
            bytes = bomBytes + mdBytes,
            fileName = "epistemology.markdown",
            mimeType = "application/octet-stream",
        )

        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("認識論ノート", parsed.title)
        assertTrue(parsed.content.startsWith("# 認識論ノート"))
    }

    @Test
    fun parseBytes_htmlWithHeadingsAndScripts_preservesHeadingMarkersForSections() {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <title>日本史講義 &amp; ノート</title>
                <script>console.log("ignore");</script>
            </head>
            <body>
                <nav><a href="/">ナビ</a></nav>
                <h1>第一部 古代国家</h1>
                <p>律令制度の整備が進められた。</p>
                <h2>律令と班田収授</h2>
                <p>公地公民制を基礎とする統治が行われた。</p>
            </body>
            </html>
        """.trimIndent()

        val result = ShareFileContentParser.parseBytes(
            bytes = html.toByteArray(StandardCharsets.UTF_8),
            fileName = "history.html",
            mimeType = "text/html",
        )

        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("日本史講義 & ノート", parsed.title)
        assertEquals("history.html", parsed.sourceLabel)
        assertFalse(parsed.content.contains("ignore"))
        assertFalse(parsed.content.contains("ナビ"))
        assertTrue(parsed.content.contains("# 第一部 古代国家"))
        assertTrue(parsed.content.contains("## 律令と班田収授"))
        assertTrue(parsed.content.contains("公地公民制を基礎とする統治が行われた。"))
    }

    @Test
    fun parseBytes_shiftJisHtmlWithoutTitle_fallsBackToH1AndDecodesJapanese() {
        val html = """
            <html>
            <head><meta charset="Shift_JIS"></head>
            <body>
                <h1>知床の野生動物</h1>
                <p>ヒグマやシマフクロウが生息しています。</p>
            </body>
            </html>
        """.trimIndent()

        val bytes = html.toByteArray(Charset.forName("Windows-31J"))
        val result = ShareFileContentParser.parseBytes(
            bytes = bytes,
            fileName = "shiretoko.htm",
        )

        assertTrue(result.isSuccess)
        val parsed = result.getOrThrow()
        assertEquals("知床の野生動物", parsed.title)
        assertTrue(parsed.content.contains("ヒグマやシマフクロウ"))
    }

    @Test
    fun parseBytes_htmlWithoutExtensionOrMime_detectsBySniffing() {
        val html = "<!doctype html><html><body><p>スニッフィング確認</p></body></html>"
        val result = ShareFileContentParser.parseBytes(
            bytes = html.toByteArray(StandardCharsets.UTF_8),
            fileName = "document",
        )

        assertTrue(result.isSuccess)
        assertEquals("document", result.getOrThrow().title)
        assertEquals("スニッフィング確認", result.getOrThrow().content)
    }

    @Test
    fun parseBytes_binaryOrEmpty_failsWithDescriptiveMessage() {
        val pdfResult = ShareFileContentParser.parseBytes(
            bytes = "%PDF-1.7\n\u0000binary".toByteArray(StandardCharsets.ISO_8859_1),
            fileName = "sample.pdf",
            mimeType = "application/pdf",
        )
        assertTrue(pdfResult.isFailure)
        assertTrue(pdfResult.exceptionOrNull()?.message?.contains("Markdown・HTML") == true)

        val emptyResult = ShareFileContentParser.parseBytes(
            bytes = ByteArray(0),
            fileName = "empty.md",
        )
        assertTrue(emptyResult.isFailure)
        assertTrue(emptyResult.exceptionOrNull()?.message?.contains("空です") == true)
    }

    @Test
    fun buildLocalImportUrl_passesUriParsingAndPrivacyFilter() {
        val url = ShareFileContentParser.buildLocalImportUrl("研究ノート (第1章).md", timestampMs = 123456789L)
        val uri = URI(url)

        assertEquals("file", uri.scheme)
        assertEquals("import", uri.host)
        assertFalse(PrivacyFilter.isExcluded(url, uri.host))
    }

    @Test
    fun buildLocalImportUrl_withUniqueSuffix_preventsSameMillisecondCollision() {
        val urlA = ShareFileContentParser.buildLocalImportUrl(
            fileName = "memo.md",
            timestampMs = 123456789L,
            uniqueSuffix = "0-abcd1234",
        )
        val urlB = ShareFileContentParser.buildLocalImportUrl(
            fileName = "memo.md",
            timestampMs = 123456789L,
            uniqueSuffix = "1-abcd1234",
        )
        assertFalse(urlA == urlB)
        assertEquals("file", URI(urlA).scheme)
        assertEquals("import", URI(urlB).host)
    }
}
