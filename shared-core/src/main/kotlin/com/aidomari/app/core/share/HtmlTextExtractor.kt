package com.aidomari.app.core.share

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Shared text decoding and HTML-to-text conversion helpers used by both remote URL fetching and
 * local HTML/Markdown file imports.
 */
object HtmlTextExtractor {

    private val STRIP_TAGS = listOf("script", "style", "noscript", "svg", "nav", "footer", "header")
    private val BLOCK_TAGS = listOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr", "br", "blockquote", "pre", "section", "article")
    private val HEADING_REGEX = Regex("""<h([1-6])(?:\s[^>]*)?>(.*?)</h\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val H1_REGEX = Regex("""<h1(?:\s[^>]*)?>(.*?)</h1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TITLE_REGEX = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val META_CHARSET_REGEX = Regex("""<meta\s+[^>]*charset=["']?([a-zA-Z0-9_\-]+)["']?""", RegexOption.IGNORE_CASE)
    private val META_CONTENT_CHARSET_REGEX = Regex("""content=["'][^"']*charset=([a-zA-Z0-9_\-]+)["']""", RegexOption.IGNORE_CASE)
    private val CONTENT_TYPE_CHARSET_REGEX = Regex("""charset\s*=\s*["']?([a-zA-Z0-9_\-]+)["']?""", RegexOption.IGNORE_CASE)
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    fun decodeBytes(
        bytes: ByteArray,
        contentTypeHeader: String = "",
        detectHtmlMeta: Boolean = true,
    ): String {
        if (bytes.isEmpty()) return ""

        detectBomCharset(bytes)?.let { (bomCharset, bomLength) ->
            val slice = if (bomLength > 0) bytes.copyOfRange(bomLength, bytes.size) else bytes
            tryDecodeStrict(slice, bomCharset)?.let { return it.removePrefix("\uFEFF") }
        }

        val metaCharset = if (detectHtmlMeta) extractCharsetFromMeta(bytes) else null
        val headerCharset = extractCharsetFromContentType(contentTypeHeader)

        // Meta tag in HTML is often more accurate than default web server header (e.g. Apache default ISO-8859-1)
        val primaryCharset = when {
            metaCharset != null &&
                (
                    headerCharset == null ||
                        headerCharset.name().equals("ISO-8859-1", ignoreCase = true) ||
                        headerCharset.name().equals("US-ASCII", ignoreCase = true)
                    ) -> metaCharset
            headerCharset != null -> headerCharset
            else -> metaCharset
        }

        if (primaryCharset != null) {
            tryDecodeStrict(bytes, primaryCharset)?.let { return it.removePrefix("\uFEFF") }
        }

        tryDecodeStrict(bytes, StandardCharsets.UTF_8)?.let { return it.removePrefix("\uFEFF") }

        val sjis = findCharset("Windows-31J") ?: findCharset("Shift_JIS")
        if (sjis != null) {
            tryDecodeStrict(bytes, sjis)?.let { return it.removePrefix("\uFEFF") }
        }

        val eucJp = findCharset("EUC-JP")
        if (eucJp != null) {
            tryDecodeStrict(bytes, eucJp)?.let { return it.removePrefix("\uFEFF") }
        }

        return String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
    }

    internal fun extractCharsetFromContentType(contentType: String): Charset? {
        val match = CONTENT_TYPE_CHARSET_REGEX.find(contentType) ?: return null
        return findCharset(match.groupValues[1].trim())
    }

    internal fun extractCharsetFromMeta(bytes: ByteArray): Charset? {
        val headLen = minOf(bytes.size, 4096)
        val headStr = String(bytes, 0, headLen, Charsets.ISO_8859_1)

        val meta1 = META_CHARSET_REGEX.find(headStr)
        if (meta1 != null) {
            val cs = findCharset(meta1.groupValues[1].trim())
            if (cs != null) return cs
        }

        val meta2 = META_CONTENT_CHARSET_REGEX.find(headStr)
        if (meta2 != null) {
            val cs = findCharset(meta2.groupValues[1].trim())
            if (cs != null) return cs
        }

        return null
    }

    fun extractTitleFromHtml(html: String): String? {
        val match = TITLE_REGEX.find(html) ?: return null
        val rawTitle = match.groupValues[1]
        return decodeHtmlEntities(rawTitle.trim()).takeIf { it.isNotBlank() }
    }

    fun extractFirstHeadingFromHtml(html: String): String? {
        val match = H1_REGEX.find(html) ?: return null
        val stripped = stripInlineHtml(match.groupValues[1])
        return stripped.takeIf { it.isNotBlank() }
    }

    fun cleanHtmlToText(
        html: String,
        preserveHeadingMarkers: Boolean = false,
    ): String {
        var text = html
        for (tag in STRIP_TAGS) {
            text = text.replace(
                Regex("""<$tag[^>]*>.*?</$tag>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
                " ",
            )
        }

        if (preserveHeadingMarkers) {
            text = HEADING_REGEX.replace(text) { match ->
                val level = match.groupValues[1].toIntOrNull()?.coerceIn(1, 6) ?: 1
                val headingText = stripInlineHtml(match.groupValues[2])
                if (headingText.isBlank()) "\n" else "\n${"#".repeat(level)} $headingText\n"
            }
        }

        for (tag in BLOCK_TAGS) {
            text = text.replace(Regex("""</?$tag[^>]*>""", RegexOption.IGNORE_CASE), "\n")
        }

        text = text.replace(Regex("""<[^>]+>"""), " ")
        text = decodeHtmlEntities(text)

        val lines = text.lines()
            .map { it.trim().replace(Regex("""[ \t]+"""), " ") }
            .filter { it.isNotBlank() }

        return lines.joinToString("\n\n")
    }

    fun decodeHtmlEntities(input: String): String = input
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&copy;", "©")
        .replace("&trade;", "™")
        .replace("&mdash;", "—")
        .replace("&ndash;", "–")
        .replace("&hellip;", "…")
        .replace(NUMERIC_ENTITY_REGEX) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null) code.toChar().toString() else match.value
        }
        .replace(HEX_ENTITY_REGEX) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null) code.toChar().toString() else match.value
        }

    private fun stripInlineHtml(raw: String): String = decodeHtmlEntities(
        raw.replace(Regex("""<[^>]+>"""), " "),
    ).replace(Regex("""\s+"""), " ").trim()

    private fun detectBomCharset(bytes: ByteArray): Pair<Charset, Int>? {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return StandardCharsets.UTF_8 to 3
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return StandardCharsets.UTF_16BE to 2
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return StandardCharsets.UTF_16LE to 2
        }
        return null
    }

    private fun tryDecodeStrict(bytes: ByteArray, charset: Charset): String? = runCatching {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()

    private fun findCharset(name: String): Charset? = runCatching {
        Charset.forName(name)
    }.getOrNull()
}
