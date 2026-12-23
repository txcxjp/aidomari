package com.aidomari.app.core.share

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class SupportedFileFormat {
    MARKDOWN,
    HTML,
    PLAIN_TEXT,
}

/**
 * Parses shared or opened local files (Markdown, HTML, plain text) into [ParsedShareContent] so
 * both Android Intent sharing/opening and Desktop/in-app file pickers share one ingestion path.
 */
object ShareFileContentParser {

    const val MAX_FILE_BYTES = 10 * 1024 * 1024

    val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mkd", "mdown")
    val HTML_EXTENSIONS = setOf("html", "htm", "xhtml")
    val PLAIN_TEXT_EXTENSIONS = setOf("txt", "text")
    val SUPPORTED_EXTENSIONS = MARKDOWN_EXTENSIONS + HTML_EXTENSIONS + PLAIN_TEXT_EXTENSIONS

    private val BLOCKED_BINARY_EXTENSIONS = setOf(
        "pdf", "zip", "gz", "tar", "7z", "rar", "png", "jpg", "jpeg", "gif", "webp", "bmp",
        "ico", "mp3", "mp4", "m4a", "wav", "mov", "avi", "apk", "exe", "dll", "so", "bin",
        "docx", "xlsx", "pptx",
    )

    private val YAML_FRONTMATTER_REGEX = Regex("""\A---\r?\n(.*?)\r?\n---(?:\r?\n|\z)""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val YAML_TITLE_REGEX = Regex("""^title\s*:\s*(.+)$""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val MARKDOWN_HEADING_REGEX = Regex("""^#{1,6}\s+(.+?)\s*$""", RegexOption.MULTILINE)

    fun extractExtension(fileName: String?): String {
        val cleanName = fileName
            ?.substringBefore('?')
            ?.substringBefore('#')
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.trim()
            .orEmpty()
        val dotIndex = cleanName.lastIndexOf('.')
        return if (dotIndex > 0 && dotIndex < cleanName.lastIndex) {
            cleanName.substring(dotIndex + 1).lowercase()
        } else {
            ""
        }
    }

    fun isSupportedExtension(fileName: String?): Boolean = extractExtension(fileName) in SUPPORTED_EXTENSIONS

    fun detectFormat(
        fileName: String? = null,
        mimeType: String? = null,
        bytes: ByteArray? = null,
    ): SupportedFileFormat {
        val ext = extractExtension(fileName)
        if (ext in MARKDOWN_EXTENSIONS) return SupportedFileFormat.MARKDOWN
        if (ext in HTML_EXTENSIONS) return SupportedFileFormat.HTML

        val baseMime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        when (baseMime) {
            "text/html", "application/xhtml+xml" -> return SupportedFileFormat.HTML
            "text/markdown", "text/x-markdown", "application/markdown", "application/x-markdown" ->
                return SupportedFileFormat.MARKDOWN
        }

        if (bytes != null && looksLikeHtml(bytes)) {
            return SupportedFileFormat.HTML
        }
        return SupportedFileFormat.PLAIN_TEXT
    }

    fun isProbablyBinary(
        bytes: ByteArray,
        fileName: String? = null,
        mimeType: String? = null,
    ): Boolean {
        if (extractExtension(fileName) in BLOCKED_BINARY_EXTENSIONS) return true

        val baseMime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (baseMime.startsWith("image/") ||
            baseMime.startsWith("video/") ||
            baseMime.startsWith("audio/") ||
            baseMime == "application/pdf" ||
            baseMime == "application/zip" ||
            baseMime == "application/x-zip-compressed" ||
            baseMime == "application/vnd.android.package-archive"
        ) {
            return true
        }

        if (bytes.size >= 4) {
            val isPdf = bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte()
            val isZip = bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() && bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
            val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            if (isPdf || isZip || isPng) return true
        }

        val isUtf16LeBom = bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()
        val isUtf16BeBom = bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()
        val hasUtf16Bom = isUtf16LeBom || isUtf16BeBom
        if (!hasUtf16Bom) {
            val sampleLen = minOf(bytes.size, 4096)
            for (i in 0 until sampleLen) {
                if (bytes[i].toInt() == 0) return true
            }
        }
        return false
    }

    fun parseBytes(
        bytes: ByteArray,
        fileName: String? = null,
        mimeType: String? = null,
        explicitSubject: String? = null,
    ): Result<ParsedShareContent> = runCatching {
        require(bytes.isNotEmpty()) { "ファイルが空です" }
        require(bytes.size <= MAX_FILE_BYTES) { "ファイルサイズが大きすぎます（10MB以下にしてください）" }
        require(!isProbablyBinary(bytes, fileName, mimeType)) {
            "Markdown・HTML・テキストファイルのみ読み込めます"
        }

        val format = detectFormat(fileName = fileName, mimeType = mimeType, bytes = bytes)
        val decoded = HtmlTextExtractor.decodeBytes(
            bytes = bytes,
            contentTypeHeader = mimeType.orEmpty(),
            detectHtmlMeta = (format == SupportedFileFormat.HTML),
        )
        require(decoded.isNotBlank()) { "ファイルから本文を読み取れませんでした" }

        val cleanFileName = fileName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim()?.takeIf { it.isNotBlank() }
        val baseFileName = cleanFileName?.let { name ->
            val dotIndex = name.lastIndexOf('.')
            if (dotIndex > 0) name.substring(0, dotIndex) else name
        }?.takeIf { it.isNotBlank() }
        val subjectTitle = explicitSubject?.trim()?.takeIf { it.isNotBlank() }

        when (format) {
            SupportedFileFormat.HTML -> {
                val cleanedBody = HtmlTextExtractor.cleanHtmlToText(
                    html = decoded,
                    preserveHeadingMarkers = true,
                )
                require(cleanedBody.isNotBlank()) { "HTMLファイルから本文を抽出できませんでした" }
                val resolvedTitle = subjectTitle
                    ?: HtmlTextExtractor.extractTitleFromHtml(decoded)
                    ?: HtmlTextExtractor.extractFirstHeadingFromHtml(decoded)
                    ?: baseFileName
                    ?: "HTMLファイル"
                ParsedShareContent(
                    url = null,
                    title = resolvedTitle,
                    content = cleanedBody,
                    isUrlOnly = false,
                    sourceLabel = cleanFileName ?: resolvedTitle,
                )
            }

            SupportedFileFormat.MARKDOWN -> {
                val (frontmatterTitle, bodyWithoutFrontmatter) = extractYamlFrontmatter(decoded)
                val normalizedBody = bodyWithoutFrontmatter.replace("\r\n", "\n").trim()
                require(normalizedBody.isNotBlank()) { "Markdownファイルに本文がありません" }
                val headingTitle = MARKDOWN_HEADING_REGEX.find(normalizedBody)?.groupValues?.getOrNull(1)?.trim()
                val resolvedTitle = subjectTitle
                    ?: frontmatterTitle
                    ?: headingTitle?.takeIf { it.isNotBlank() }
                    ?: baseFileName
                    ?: "Markdownファイル"
                ParsedShareContent(
                    url = null,
                    title = resolvedTitle,
                    content = normalizedBody,
                    isUrlOnly = false,
                    sourceLabel = cleanFileName ?: resolvedTitle,
                )
            }

            SupportedFileFormat.PLAIN_TEXT -> {
                val normalizedBody = decoded.replace("\r\n", "\n").trim()
                val resolvedTitle = subjectTitle
                    ?: baseFileName
                    ?: ShareIntentParser.parse(normalizedBody).title
                ParsedShareContent(
                    url = null,
                    title = resolvedTitle,
                    content = normalizedBody,
                    isUrlOnly = false,
                    sourceLabel = cleanFileName ?: "テキストファイル",
                )
            }
        }
    }

    fun buildLocalImportUrl(
        fileName: String? = null,
        timestampMs: Long = System.currentTimeMillis(),
        uniqueSuffix: String? = null,
    ): String {
        val rawName = fileName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        val safeSegment = if (rawName.isNotBlank()) {
            URLEncoder.encode(rawName, StandardCharsets.UTF_8.name())
        } else {
            "document"
        }
        val cleanSuffix = uniqueSuffix?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            URLEncoder.encode(raw, StandardCharsets.UTF_8.name())
        }
        return if (cleanSuffix != null) {
            "file://import/$timestampMs/$cleanSuffix/$safeSegment"
        } else {
            "file://import/$timestampMs/$safeSegment"
        }
    }

    private fun extractYamlFrontmatter(markdown: String): Pair<String?, String> {
        val match = YAML_FRONTMATTER_REGEX.find(markdown) ?: return null to markdown
        val frontmatter = match.groupValues[1]
        val titleLine = YAML_TITLE_REGEX.find(frontmatter)?.groupValues?.getOrNull(1)?.trim()
            ?.removeSurrounding("\"")
            ?.removeSurrounding("'")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val body = markdown.substring(match.range.last + 1)
        return titleLine to body
    }

    private fun looksLikeHtml(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 1024)
        val head = String(bytes, 0, sampleLen, StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .trimStart()
            .lowercase()
        return head.startsWith("<!doctype html") || head.startsWith("<html")
    }
}
