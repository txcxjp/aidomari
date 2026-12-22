package com.aidomari.app.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleSectionParserTest {

    @Test
    fun parse_withBlankContent_returnsEmptyList() {
        assertEquals(emptyList<ArticleSection>(), ArticleSectionParser.parse("記事", "   \n  "))
    }

    @Test
    fun parse_withShortUnstructuredText_returnsSingleSection() {
        val sections = ArticleSectionParser.parse(
            documentTitle = "テスト記事",
            content = "短い平文の記事です。\n見出しはありません。",
        )

        assertEquals(1, sections.size)
        assertEquals("テスト記事", sections[0].title)
        assertFalse(sections[0].isReferenceOrFootnote)
    }

    @Test
    fun parse_withShortMarkdownArticleUnderMinSplitThreshold_returnsSingleSection() {
        val shortMarkdown = """
            # 短い主張記事

            ## 第1節 導入
            短い導入文です。

            ## 第2節 結論
            短い結論です。
        """.trimIndent()

        val sections = ArticleSectionParser.parse("短い主張記事", shortMarkdown)

        assertEquals(1, sections.size)
        assertEquals("短い主張記事", sections[0].title)
    }

    @Test
    fun parse_withEmptyH1AndMultipleH2Chapters_splitsByH2AndPreservesSubheadingsInsideChapter() {
        val content = """
            # 人文学概論

            ## 第01章 人文学の誕生
            本文第1章の内容です。

            ### 1.1 古代ギリシャ
            パイデイアの解説。

            #### 第01章 脚注
            脚注の詳細。

            ## 第02章 中世の自由七科
            本文第2章の内容です。
        """.trimIndent()

        val sections = ArticleSectionParser.parse("人文学概論", content, minDocumentCharsToSplit = 0)

        assertEquals(2, sections.size)
        assertEquals("第01章 人文学の誕生", sections[0].title)
        assertTrue(sections[0].content.contains("パイデイアの解説"))
        assertTrue(sections[0].content.contains("第01章 脚注"))
        assertFalse(sections[0].content.contains("中世の自由七科"))

        assertEquals("第02章 中世の自由七科", sections[1].title)
        assertFalse(sections[1].content.contains("人文学の誕生"))
    }

    @Test
    fun parse_withSubstantialPreambleBeforeFirstSplitHeading_includesPreambleSection() {
        val preambleBody = "これは導入部の説明文です。".repeat(20)
        val content = """
            $preambleBody

            ## 第1章 本論A
            第1章の内容。

            ## 第2章 本論B
            第2章の内容。
        """.trimIndent()

        val sections = ArticleSectionParser.parse("全体のタイトル", content, minDocumentCharsToSplit = 0)

        assertEquals(3, sections.size)
        assertEquals("全体のタイトル", sections[0].title)
        assertEquals("第1章 本論A", sections[1].title)
        assertEquals("第2章 本論B", sections[2].title)
    }

    @Test
    fun parse_withOversizedFlatText_chunksByParagraphBoundaries() {
        val p1 = "第一段落の文章。".repeat(45)
        val p2 = "第二段落の文章。".repeat(45)
        val p3 = "第三段落の文章。".repeat(45)
        val content = "$p1\n\n$p2\n\n$p3"

        val sections = ArticleSectionParser.parse("長文記事", content, maxChunkChars = 1_000)

        assertTrue(sections.size >= 2)
        assertTrue(sections.all { it.charCount <= 1_000 })
        assertTrue(sections[0].title.startsWith("長文記事 (1/"))
    }

    @Test
    fun parse_withOversizedHeadingSection_subdividesAndMarksFootnoteSections() {
        val bodyPartA = "哲学の系譜に関する詳しい解説文。".repeat(45)
        val bodyPartB = "認識論と存在論の対比に関する説明。".repeat(45)
        val footnotes = "出典脚注の詳細解説。".repeat(45)
        val content = """
            ## 第01章 大容量の章
            $bodyPartA

            ### サブセクションB
            $bodyPartB

            ## 参考文献
            $footnotes
        """.trimIndent()

        val sections = ArticleSectionParser.parse("書籍", content, maxChunkChars = 1_000)

        assertTrue(sections.size >= 3)
        assertTrue(sections.dropLast(1).all { !it.isReferenceOrFootnote })
        assertTrue(sections.last().isReferenceOrFootnote)
        assertEquals("参考文献", sections.last().title)
    }

    @Test
    fun parse_withLongPlainTextAndLongHeadedChapters_usesRespectiveChunkLimits() {
        val para = "百科事典の詳細な解説段落です。".repeat(250) // ~3,500 chars
        val plainLong = List(7) { para }.joinToString("\n\n") // ~24,500 chars
        val plainSections = ArticleSectionParser.parse("長大平文記事", plainLong)
        assertTrue(plainSections.size >= 3)
        assertTrue(plainSections.all { it.charCount <= ArticleSectionParser.DEFAULT_MAX_PLAIN_CHUNK_CHARS })

        val chapterBody = "教科書の章の本文です。".repeat(1_200) // ~12,000 chars (> 10k plain limit, <= 15k chapter limit)
        val headedLong = """
            ## 第01章
            $chapterBody

            ## 第02章
            $chapterBody
        """.trimIndent()
        val headedSections = ArticleSectionParser.parse("教科書", headedLong)
        assertEquals(2, headedSections.size)
        assertEquals("第01章", headedSections[0].title)
        assertEquals("第02章", headedSections[1].title)
    }

    @Test
    fun parse_withH4HeadingsUnderPageTitleH1_usesH4ChapterNamesInsteadOfPageTitle() {
        val chBody = "歴史的背景と制度の変遷についての詳しい考察。".repeat(250)
        val content = """
            # ページ全体のタイトル

            #### 第1節 はじめに
            $chBody

            #### 第2節 本論
            $chBody
        """.trimIndent()

        val sections = ArticleSectionParser.parse("ページ全体のタイトル", content)

        assertEquals(2, sections.size)
        assertEquals("第1節 はじめに", sections[0].title)
        assertEquals("第2節 本論", sections[1].title)
    }

    @Test
    fun parse_withOversizedHeadingSectionAndSubheading_includesSubheadingInSectionTitle() {
        val partA = "第1節の詳細な解説文です。".repeat(45)
        val partB = "サブ見出しBの詳しい解説文です。".repeat(45)
        val content = """
            ## 第01章 大容量の章
            $partA

            ### サブセクションB
            $partB

            ## 第02章 次の章
            次の章の本文。
        """.trimIndent()

        val sections = ArticleSectionParser.parse("書籍", content, maxChunkChars = 1_000, minDocumentCharsToSplit = 0)

        assertTrue(sections.any { it.title == "第01章 大容量の章 / サブセクションB" })
        assertEquals("第02章 次の章", sections.last().title)
    }

    @Test
    fun parse_withTechnicalReferenceHeadings_doesNotMarkAsFootnoteWhileAcademicReferencesDo() {
        val body = "解説本文です。".repeat(30)
        val content = """
            ## Introduction
            $body

            ## API Reference
            $body

            ## Quick Reference
            $body

            ## 10. References
            $body

            ## 参考文献
            $body
        """.trimIndent()

        val sections = ArticleSectionParser.parse("技術ドキュメント", content, minDocumentCharsToSplit = 0)

        assertEquals(5, sections.size)
        assertFalse(sections[0].isReferenceOrFootnote)
        assertFalse("API Reference must not be treated as footnote", sections[1].isReferenceOrFootnote)
        assertFalse("Quick Reference must not be treated as footnote", sections[2].isReferenceOrFootnote)
        assertTrue("10. References must be treated as footnote", sections[3].isReferenceOrFootnote)
        assertTrue("参考文献 must be treated as footnote", sections[4].isReferenceOrFootnote)

        assertFalse(ArticleSectionParser.isFootnoteTitle("Command Reference Guide"))
        assertTrue(ArticleSectionParser.isFootnoteTitle("References"))
        assertTrue(ArticleSectionParser.isFootnoteTitle("Footnotes"))
        assertTrue(ArticleSectionParser.isFootnoteTitle("Bibliography"))
        assertTrue(ArticleSectionParser.isFootnoteTitle("Reference List"))
        assertTrue(ArticleSectionParser.isFootnoteTitle("第01章 脚注"))
    }
}
