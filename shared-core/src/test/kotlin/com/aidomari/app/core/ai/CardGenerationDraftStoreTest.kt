package com.aidomari.app.core.ai

import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CardGenerationDraftStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveLoadAndClearDraft_persistsAcrossInstances() {
        val draftFile = File(tempFolder.root, "generation_draft.json")
        val store = FileCardGenerationDraftStore(draftFile)

        assertNull(store.loadDraft())

        val draft = CardGenerationDraft(
            articleId = "art-1",
            articleTitle = "人文学概論",
            cards = listOf(
                GeneratedCardProposal(
                    term = "ヴィーコ",
                    description = "トピカの重要性を説いたイタリアの哲学者",
                    userSupplement = "第14章でデカルト批判の文脈として登場",
                ),
            ),
            completedSectionIndices = setOf(0, 1),
            isPartial = true,
            savedAt = 123456L,
        )
        store.saveDraft(draft)

        val reloadedStore = FileCardGenerationDraftStore(draftFile)
        val loaded = reloadedStore.loadDraft()
        assertNotNull(loaded)
        assertEquals("art-1", loaded?.articleId)
        assertEquals(1, loaded?.cards?.size)
        assertEquals("ヴィーコ", loaded?.cards?.first()?.term)
        assertEquals(setOf(0, 1), loaded?.completedSectionIndices)

        reloadedStore.clearDraft()
        assertNull(FileCardGenerationDraftStore(draftFile).loadDraft())
    }

    @Test
    fun loadDraft_withCorruptedFile_returnsNullSafely() {
        val draftFile = File(tempFolder.root, "corrupt_draft.json")
        draftFile.writeText("{not valid json", Charsets.UTF_8)

        val store = FileCardGenerationDraftStore(draftFile)
        assertNull(store.loadDraft())
    }
}
