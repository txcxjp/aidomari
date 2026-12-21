package com.aidomari.app.core.ai

import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Checkpointed card-generation progress persisted to disk after each completed section so that
 * sudden process death (e.g. battery shutdown or OS kill) does not lose generated cards.
 */
@Serializable
data class CardGenerationDraft(
    val articleId: String,
    val articleTitle: String,
    val cards: List<GeneratedCardProposal>,
    val completedSectionIndices: Set<Int> = emptySet(),
    val isPartial: Boolean = true,
    val defaultDeckName: String = "",
    val targetSubjectId: String? = null,
    val targetDeckId: String? = null,
    val studyDirectionName: String? = null,
    val extractionModeName: String? = null,
    val savedAt: Long = System.currentTimeMillis(),
)

interface CardGenerationDraftStore {
    fun loadDraft(): CardGenerationDraft?
    fun saveDraft(draft: CardGenerationDraft)
    fun clearDraft()
}

class FileCardGenerationDraftStore(
    private val storageFile: File? = null,
) : CardGenerationDraftStore {

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var inMemoryDraft: CardGenerationDraft? = null

    override fun loadDraft(): CardGenerationDraft? = synchronized(lock) {
        val file = storageFile ?: return@synchronized inMemoryDraft
        if (!file.exists()) return@synchronized null
        val loaded = runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) null else json.decodeFromString(CardGenerationDraft.serializer(), raw)
        }.getOrNull()
        if (loaded == null || loaded.cards.isEmpty() || loaded.articleId.isBlank()) {
            null
        } else {
            inMemoryDraft = loaded
            loaded
        }
    }

    override fun saveDraft(draft: CardGenerationDraft) {
        synchronized(lock) {
            if (draft.cards.isEmpty() || draft.articleId.isBlank()) {
                clearDraftLocked()
                return
            }
            inMemoryDraft = draft
            val file = storageFile ?: return
            runCatching {
                file.parentFile?.let { parent ->
                    if (!parent.exists()) parent.mkdirs()
                }
                val serialized = json.encodeToString(CardGenerationDraft.serializer(), draft)
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(serialized, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(serialized, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    override fun clearDraft() {
        synchronized(lock) {
            clearDraftLocked()
        }
    }

    private fun clearDraftLocked() {
        inMemoryDraft = null
        val file = storageFile ?: return
        runCatching {
            if (file.exists()) file.delete()
        }
    }
}
