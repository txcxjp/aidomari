package com.aidomari.app.core.ai

/**
 * Logical section or chunk extracted from an article or long document before sending to Gemini.
 */
data class ArticleSection(
    val index: Int,
    val title: String,
    val content: String,
    val isReferenceOrFootnote: Boolean = false,
) {
    val charCount: Int get() = content.length
}

/**
 * Splits structured Markdown/plain articles into self-contained sections based on the document's own
 * headings or natural paragraph boundaries, avoiding full-text resending on long documents.
 */
object ArticleSectionParser {
    const val DEFAULT_MAX_CHUNK_CHARS = 15_000
    const val DEFAULT_MAX_PLAIN_CHUNK_CHARS = 10_000
    const val DEFAULT_MIN_DOCUMENT_CHARS_TO_SPLIT = 8_000
    private const val MIN_TINY_PREAMBLE_CHARS = 150

    private val headingRegex = Regex("""^(#{1,6})\s+(.+?)\s*$""")
    private val japaneseFootnoteRegex = Regex("""(脚注|参考文献|出典一覧|引用文献)""")
    private val englishFootnoteTitleRegex = Regex(
        """^\s*(?:(?:chapter|section|appendix|part)\s+[a-z0-9]+[:.]?\s+|\d+(?:\.\d+)*[:.]?\s+)?(?:footnotes?|references?|bibliography|reference\s+list|notes\s+(?:&|and)\s+references|references\s+(?:&|and)\s+(?:notes|further\s+reading))\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private data class RawHeadingSection(
        val level: Int,
        val title: String,
        val body: String,
    )

    fun parse(
        documentTitle: String,
        content: String,
        maxChunkChars: Int = DEFAULT_MAX_CHUNK_CHARS,
        minDocumentCharsToSplit: Int = DEFAULT_MIN_DOCUMENT_CHARS_TO_SPLIT,
        maxPlainChunkChars: Int = DEFAULT_MAX_PLAIN_CHUNK_CHARS,
    ): List<ArticleSection> {
        val trimmed = content.trim()
        if (trimmed.isBlank()) return emptyList()

        val safeMaxChars = maxChunkChars.coerceAtLeast(1_000)
        val safeMinSplitChars = minDocumentCharsToSplit.coerceAtLeast(0)
        if (trimmed.length <= safeMinSplitChars && trimmed.length <= safeMaxChars) {
            return listOf(
                ArticleSection(
                    index = 0,
                    title = documentTitle.ifBlank { "記事全体" },
                    content = trimmed,
                    isReferenceOrFootnote = isFootnoteTitle(documentTitle),
                ),
            )
        }
        val lines = trimmed.lines()
        val headings = lines.mapIndexedNotNull { lineIdx, line ->
            val match = headingRegex.matchEntire(line.trim()) ?: return@mapIndexedNotNull null
            Triple(lineIdx, match.groupValues[1].length, match.groupValues[2].trim())
        }

        // Choose the shallowest heading level (1..6) that produces at least 2 meaningful sections
        val splitLevel = (1..6).firstOrNull { level ->
            headings.count { it.second <= level } >= 2
        }

        val rawSections: List<RawHeadingSection> = if (splitLevel != null) {
            splitByHeadingLevel(lines, headings.filter { it.second <= splitLevel }, documentTitle)
        } else {
            listOf(RawHeadingSection(level = 1, title = documentTitle.ifBlank { "記事全体" }, body = trimmed))
        }

        val effectiveMaxChunkChars = if (splitLevel != null) {
            safeMaxChars
        } else {
            minOf(safeMaxChars, maxPlainChunkChars.coerceAtLeast(1_000))
        }

        val finalSections = mutableListOf<ArticleSection>()
        for (raw in rawSections) {
            val cleanedBody = raw.body.trim()
            if (cleanedBody.isBlank()) continue

            val subChunks = subdivideIfOversized(raw.title, cleanedBody, effectiveMaxChunkChars)
            for ((chunkTitle, chunkText) in subChunks) {
                finalSections.add(
                    ArticleSection(
                        index = finalSections.size,
                        title = chunkTitle,
                        content = chunkText,
                        isReferenceOrFootnote = isFootnoteTitle(chunkTitle),
                    ),
                )
            }
        }

        return finalSections
    }

    private fun splitByHeadingLevel(
        lines: List<String>,
        splitHeadings: List<Triple<Int, Int, String>>,
        documentTitle: String,
    ): List<RawHeadingSection> {
        val result = mutableListOf<RawHeadingSection>()
        val firstHeadingLine = splitHeadings.first().first

        if (firstHeadingLine > 0) {
            val preamble = lines.subList(0, firstHeadingLine).joinToString("\n").trim()
            if (isSubstantialPreamble(preamble)) {
                val preambleHeading = headingRegex.matchEntire(preamble.lines().first().trim())?.groupValues?.get(2)?.trim()
                    ?: documentTitle.ifBlank { "導入" }
                result.add(RawHeadingSection(level = 1, title = preambleHeading, body = preamble))
            }
        }

        for (i in splitHeadings.indices) {
            val (startLine, level, title) = splitHeadings[i]
            val endLine = if (i + 1 < splitHeadings.size) splitHeadings[i + 1].first else lines.size
            val sectionText = lines.subList(startLine, endLine).joinToString("\n").trim()
            val bodyWithoutTitleOnly = lines.subList(startLine + 1, endLine).joinToString("\n").trim()

            // Skip empty container headings (e.g. a lone `# Book Title` directly followed by `## Chapter 1`)
            if (bodyWithoutTitleOnly.isBlank()) continue

            result.add(RawHeadingSection(level = level, title = title, body = sectionText))
        }

        return result
    }

    private fun isSubstantialPreamble(preamble: String): Boolean {
        val bodyLines = preamble.lines().filterNot { headingRegex.matches(it.trim()) }
        val nonHeadingChars = bodyLines.joinToString("").trim().length
        return nonHeadingChars >= MIN_TINY_PREAMBLE_CHARS
    }

    private fun subdivideIfOversized(
        baseTitle: String,
        text: String,
        maxChunkChars: Int,
    ): List<Pair<String, String>> {
        if (text.length <= maxChunkChars) {
            return listOf(baseTitle to text)
        }

        // Try splitting by finer subheadings first if present inside this oversized section
        val lines = text.lines()
        val subHeadings = lines.mapIndexedNotNull { idx, line ->
            if (idx == 0) return@mapIndexedNotNull null
            val m = headingRegex.matchEntire(line.trim()) ?: return@mapIndexedNotNull null
            idx to m.groupValues[2].trim()
        }

        if (subHeadings.isNotEmpty()) {
            val grouped = groupByParagraphOrSubheading(lines, subHeadings, baseTitle, maxChunkChars)
            if (grouped.size > 1 && grouped.all { it.second.length <= maxChunkChars }) {
                return grouped
            }
        }

        // Fall back to paragraph-boundary chunking
        val chunks = chunkByParagraphs(text, maxChunkChars)
        if (chunks.size <= 1) {
            return listOf(baseTitle to text)
        }
        return chunks.mapIndexed { idx, chunkText ->
            "$baseTitle (${idx + 1}/${chunks.size})" to chunkText
        }
    }

    private fun groupByParagraphOrSubheading(
        lines: List<String>,
        subHeadings: List<Pair<Int, String>>,
        baseTitle: String,
        maxChunkChars: Int,
    ): List<Pair<String, String>> {
        val parts = mutableListOf<String>()
        var cursor = 0
        for ((headingIdx, _) in subHeadings) {
            val part = lines.subList(cursor, headingIdx).joinToString("\n").trim()
            if (part.isNotBlank()) parts.add(part)
            cursor = headingIdx
        }
        val tail = lines.subList(cursor, lines.size).joinToString("\n").trim()
        if (tail.isNotBlank()) parts.add(tail)

        val merged = mutableListOf<String>()
        val current = StringBuilder()
        for (part in parts) {
            if (part.length > maxChunkChars) {
                if (current.isNotEmpty()) {
                    merged.add(current.toString().trim())
                    current.clear()
                }
                merged.addAll(chunkByParagraphs(part, maxChunkChars))
                continue
            }
            if (current.isNotEmpty() && current.length + part.length + 2 > maxChunkChars) {
                merged.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(part)
        }
        if (current.isNotEmpty()) {
            merged.add(current.toString().trim())
        }
        if (merged.size <= 1) return listOf(baseTitle to lines.joinToString("\n").trim())
        return merged.mapIndexed { idx, chunk ->
            val firstHeading = chunk.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                ?.let { headingRegex.matchEntire(it)?.groupValues?.getOrNull(2)?.trim() }
            val label = if (!firstHeading.isNullOrBlank() && firstHeading != baseTitle) {
                "$baseTitle / $firstHeading"
            } else {
                "$baseTitle (${idx + 1}/${merged.size})"
            }
            label to chunk
        }
    }

    private fun chunkByParagraphs(text: String, maxChunkChars: Int): List<String> {
        val paragraphs = text.split(Regex("""\n{2,}""")).map { it.trim() }.filter { it.isNotBlank() }
        val result = mutableListOf<String>()
        val current = StringBuilder()

        for (para in paragraphs) {
            if (para.length > maxChunkChars) {
                if (current.isNotEmpty()) {
                    result.add(current.toString().trim())
                    current.clear()
                }
                // Split giant paragraph safely by character windows at sentence or line boundaries
                var start = 0
                while (start < para.length) {
                    val end = (start + maxChunkChars).coerceAtMost(para.length)
                    val slice = if (end < para.length) {
                        val sentenceBreak = para.lastIndexOf('。', end - 1)
                        val lineBreak = para.lastIndexOf('\n', end - 1)
                        val splitAt = maxOf(sentenceBreak + 1, lineBreak + 1)
                        if (splitAt > start + maxChunkChars / 2) splitAt else end
                    } else {
                        end
                    }
                    result.add(para.substring(start, slice).trim())
                    start = slice
                }
                continue
            }

            if (current.isNotEmpty() && current.length + para.length + 2 > maxChunkChars) {
                result.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(para)
        }

        if (current.isNotEmpty()) {
            result.add(current.toString().trim())
        }
        return result
    }

    internal fun isFootnoteTitle(title: String): Boolean {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) return false
        if (japaneseFootnoteRegex.containsMatchIn(cleaned)) return true
        val leafTitle = cleaned.substringAfterLast('/').trim()
        return englishFootnoteTitleRegex.matches(leafTitle)
    }
}
