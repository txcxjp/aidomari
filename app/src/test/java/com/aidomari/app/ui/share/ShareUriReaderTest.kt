package com.aidomari.app.ui.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareUriReaderTest {

    @Test
    fun readAndParseUri_actionViewMarkdownFile_readsAndParsesContent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File(context.cacheDir, "notes.md").apply {
            writeText("# 認知心理学\n\n## ワーキングメモリ\n短期的な情報保持と操作を担う。")
        }
        try {
            val uri = Uri.fromFile(tempFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/markdown")
            }

            val extracted = ShareUriReader.extractUriFromIntent(intent)
            assertNotNull(extracted)

            val result = ShareUriReader.readAndParseUri(
                contentResolver = context.contentResolver,
                uri = extracted!!,
                fallbackMimeType = intent.type,
            )

            assertTrue(result.isSuccess)
            val parsed = result.getOrThrow()
            assertEquals("認知心理学", parsed.title)
            assertEquals("notes.md", parsed.sourceLabel)
            assertTrue(parsed.content.contains("## ワーキングメモリ"))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun readAndParseUri_actionSendStreamHtmlFile_readsAndParsesContent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File(context.cacheDir, "lesson.html").apply {
            writeText("<html><head><title>生態学メモ</title></head><body><h1>食物網</h1><p>栄養段階のつながり。</p></body></html>")
        }
        try {
            val uri = Uri.fromFile(tempFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_STREAM, uri)
            }

            val extracted = ShareUriReader.extractUriFromIntent(intent)
            assertNotNull(extracted)

            val result = ShareUriReader.readAndParseUri(
                contentResolver = context.contentResolver,
                uri = extracted!!,
                fallbackMimeType = intent.type,
            )

            assertTrue(result.isSuccess)
            val parsed = result.getOrThrow()
            assertEquals("生態学メモ", parsed.title)
            assertEquals("lesson.html", parsed.sourceLabel)
            assertTrue(parsed.content.contains("# 食物網"))
            assertTrue(parsed.content.contains("栄養段階のつながり。"))
        } finally {
            tempFile.delete()
        }
    }
}
