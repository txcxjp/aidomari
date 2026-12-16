package com.aidomari.app.ui.share

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import com.aidomari.app.core.share.ParsedShareContent
import com.aidomari.app.core.share.ShareFileContentParser
import java.io.ByteArrayOutputStream

/**
 * Reads shared or opened document URIs from Android [ContentResolver] and parses Markdown, HTML,
 * or plain text files via [ShareFileContentParser].
 */
object ShareUriReader {

    fun extractUriFromIntent(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.data
            else ->
                intent.data
                    ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        }
    }

    fun resolveDisplayName(contentResolver: ContentResolver, uri: Uri): String? {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment
            ?.substringAfterLast(':')
            ?.substringAfterLast('/')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    fun readAndParseUri(
        contentResolver: ContentResolver,
        uri: Uri,
        fallbackMimeType: String? = null,
        explicitSubject: String? = null,
        maxBytes: Int = ShareFileContentParser.MAX_FILE_BYTES,
    ): Result<ParsedShareContent> = runCatching {
        val fileName = resolveDisplayName(contentResolver, uri)
        val mimeType = contentResolver.getType(uri) ?: fallbackMimeType
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            val baos = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                total += read
                require(total <= maxBytes) {
                    "ファイルサイズが大きすぎます（10MB以下にしてください）"
                }
                baos.write(buffer, 0, read)
            }
            baos.toByteArray()
        } ?: error("ファイルを開けませんでした")

        ShareFileContentParser.parseBytes(
            bytes = bytes,
            fileName = fileName,
            mimeType = mimeType,
            explicitSubject = explicitSubject,
        ).getOrThrow()
    }
}
