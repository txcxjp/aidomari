package com.aidomari.app.core.share

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.charset.Charset

interface ShareArticleFetcher {
    suspend fun fetchArticle(url: String): Result<FetchedArticle>
}

data class FetchedArticle(
    val title: String?,
    val content: String,
)

class DefaultShareArticleFetcher(
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 15_000,
    private val maxBytes: Int = 10 * 1024 * 1024, // 10 MB buffer
) : ShareArticleFetcher {

    override suspend fun fetchArticle(url: String): Result<FetchedArticle> = withContext(Dispatchers.IO) {
        runCatching {
            val targetUrl = URL(url)
            val conn = (targetUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36 Aidomari/1.0",
                )
                setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "ja,en-US;q=0.9,en;q=0.8")
            }

            try {
                val statusCode = conn.responseCode
                require(statusCode in 200..299) { "HTTP $statusCode" }

                val rawBytes = conn.inputStream.use { input ->
                    val baos = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        val toWrite = minOf(read, maxBytes - total)
                        baos.write(buffer, 0, toWrite)
                        total += toWrite
                        if (total >= maxBytes) break
                    }
                    baos.toByteArray()
                }

                val contentType = conn.contentType.orEmpty()
                parseFetchedHtml(rawBytes, contentType)
            } finally {
                conn.disconnect()
            }
        }.recoverCatching { throwable ->
            throw mapFetchException(throwable, url)
        }
    }

    internal fun parseFetchedHtml(rawBytes: ByteArray, contentType: String): FetchedArticle {
        val rawHtml = decodeHtml(rawBytes, contentType)
        val title = extractTitleFromHtml(rawHtml) ?: HtmlTextExtractor.extractFirstHeadingFromHtml(rawHtml)
        val text = HtmlTextExtractor.cleanHtmlToText(rawHtml, preserveHeadingMarkers = true)
        return FetchedArticle(
            title = title,
            content = text,
        )
    }

    internal fun decodeHtml(bytes: ByteArray, contentTypeHeader: String): String =
        HtmlTextExtractor.decodeBytes(bytes, contentTypeHeader, detectHtmlMeta = true)

    internal fun extractCharsetFromContentType(contentType: String): Charset? =
        HtmlTextExtractor.extractCharsetFromContentType(contentType)

    internal fun extractCharsetFromMeta(bytes: ByteArray): Charset? =
        HtmlTextExtractor.extractCharsetFromMeta(bytes)

    internal fun mapFetchException(t: Throwable, url: String): Throwable {
        val msg = t.message.orEmpty()
        val localizedMessage = when {
            msg.contains("Cleartext HTTP traffic", ignoreCase = true) ||
                msg.contains("cleartext", ignoreCase = true) ||
                (url.startsWith("http://", ignoreCase = true) && msg.contains("not permitted", ignoreCase = true)) ->
                "非暗号化通信(HTTP)のサイトのため、セキュリティ保護により自動取得できません"
            t is UnknownHostException ->
                "サーバーが見つかりませんでした（オフラインか無効なURLです）"
            t is SocketTimeoutException ->
                "通信がタイムアウトしました"
            msg.startsWith("HTTP ") ->
                "記事を取得できませんでした ($msg)"
            else ->
                t.message ?: "記事の取得に失敗しました"
        }
        return IOException(localizedMessage, t)
    }

    fun extractTitleFromHtml(html: String): String? = HtmlTextExtractor.extractTitleFromHtml(html)

    fun cleanHtmlToText(html: String): String = HtmlTextExtractor.cleanHtmlToText(html, preserveHeadingMarkers = false)

    fun decodeHtmlEntities(input: String): String = HtmlTextExtractor.decodeHtmlEntities(input)
}
