package com.aidomari.app.core.notice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class FileAppNoticeStoreTest {

    @Test
    fun addNotice_ordersNewestFirst_andUpdatesUnreadCount() {
        val store = FileAppNoticeStore()

        val first = store.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.SUCCESS,
            title = "古い通知",
            summary = "サマリー1",
            createdAt = 1000L,
        )
        val second = store.addNotice(
            category = NoticeCategory.CARD_GENERATION,
            severity = NoticeSeverity.ERROR,
            title = "新しい通知",
            summary = "サマリー2",
            detailText = "HTTP 429 error detail",
            createdAt = 2000L,
        )

        assertNotNull(first)
        assertNotNull(second)
        assertEquals(2, store.notices.value.size)
        assertEquals(2, store.unreadCount.value)
        assertEquals("新しい通知", store.notices.value[0].title)
        assertEquals("古い通知", store.notices.value[1].title)

        store.markAsRead(second!!.id)
        assertEquals(1, store.unreadCount.value)
        assertTrue(store.notices.value[0].isRead)

        store.markAllAsRead()
        assertEquals(0, store.unreadCount.value)
    }

    @Test
    fun addNotice_withDuplicateDedupeKey_skipsDuplicateAndSupportsPrefixRemoval() {
        val store = FileAppNoticeStore()

        val added = store.addNotice(
            category = NoticeCategory.SUGOROKU,
            severity = NoticeSeverity.INFO,
            title = "宗谷岬に到着しました！",
            summary = "日本最北端に到着",
            dedupeKey = "sugoroku:anchor:10",
            createdAt = 1000L,
        )
        val skipped = store.addNotice(
            category = NoticeCategory.SUGOROKU,
            severity = NoticeSeverity.INFO,
            title = "宗谷岬に到着しました！",
            summary = "重複テスト",
            dedupeKey = "sugoroku:anchor:10",
            createdAt = 2000L,
        )

        assertNotNull(added)
        assertNull(skipped)
        assertEquals(1, store.notices.value.size)

        store.removeByDedupePrefix("sugoroku:")
        assertEquals(0, store.notices.value.size)
        assertEquals(0, store.unreadCount.value)
    }

    @Test
    fun persistence_writesAndReloadsAcrossInstances_withMaxCap() {
        val tempDir = createTempDirectory("notice-store-test").toFile()
        val file = File(tempDir, "notices.json")
        try {
            val writer = FileAppNoticeStore(storageFile = file, maxNotices = 3)
            writer.addNotice(NoticeCategory.SYSTEM, NoticeSeverity.INFO, "N1", "S1", createdAt = 100L)
            writer.addNotice(NoticeCategory.SUGOROKU, NoticeSeverity.SUCCESS, "N2", "S2", action = NoticeAction.OpenSugorokuMap, createdAt = 200L)
            writer.addNotice(NoticeCategory.CARD_GENERATION, NoticeSeverity.ERROR, "N3", "S3", detailText = "D3", action = NoticeAction.OpenBrowsingDigest, createdAt = 300L)
            writer.addNotice(NoticeCategory.STUDY_GUIDE, NoticeSeverity.INFO, "N4", "S4", createdAt = 400L)

            val reader = FileAppNoticeStore(storageFile = file, maxNotices = 3)
            assertEquals(3, reader.notices.value.size)
            assertEquals(listOf("N4", "N3", "N2"), reader.notices.value.map { it.title })
            assertEquals("D3", reader.notices.value[1].detailText)
            assertEquals(NoticeAction.OpenBrowsingDigest, reader.notices.value[1].action)
            assertEquals(3, reader.unreadCount.value)

            reader.deleteNotice(reader.notices.value[0].id)
            val afterDeleteReader = FileAppNoticeStore(storageFile = file, maxNotices = 3)
            assertEquals(2, afterDeleteReader.notices.value.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
