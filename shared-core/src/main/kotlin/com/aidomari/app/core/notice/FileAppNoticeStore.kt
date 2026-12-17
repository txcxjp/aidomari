package com.aidomari.app.core.notice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Cross-platform notice store holding card-generation history, Sugoroku milestones, study
 * recommendations, and app announcements.
 */
interface AppNoticeStore {
    val notices: StateFlow<List<AppNotice>>
    val unreadCount: StateFlow<Int>

    fun addNotice(
        category: NoticeCategory,
        severity: NoticeSeverity,
        title: String,
        summary: String,
        detailText: String? = null,
        action: NoticeAction? = null,
        dedupeKey: String? = null,
        createdAt: Long = System.currentTimeMillis(),
    ): AppNotice?

    fun markAsRead(noticeId: String)

    fun markAllAsRead()

    fun deleteNotice(noticeId: String)

    fun clearAll()

    fun removeByDedupePrefix(prefix: String)
}

class FileAppNoticeStore(
    private val storageFile: File? = null,
    private val maxNotices: Int = DEFAULT_MAX_NOTICES,
) : AppNoticeStore {

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(AppNotice.serializer())

    private val _notices = MutableStateFlow(loadInitial())
    override val notices: StateFlow<List<AppNotice>> = _notices.asStateFlow()

    private val _unreadCount = MutableStateFlow(_notices.value.count { !it.isRead })
    override val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    override fun addNotice(
        category: NoticeCategory,
        severity: NoticeSeverity,
        title: String,
        summary: String,
        detailText: String?,
        action: NoticeAction?,
        dedupeKey: String?,
        createdAt: Long,
    ): AppNotice? {
        synchronized(lock) {
            val current = _notices.value
            if (!dedupeKey.isNullOrBlank() && current.any { it.dedupeKey == dedupeKey }) {
                return null
            }
            val notice = AppNotice(
                id = UUID.randomUUID().toString(),
                category = category,
                severity = severity,
                title = title.trim(),
                summary = summary.trim(),
                detailText = detailText?.trim()?.takeIf { it.isNotBlank() },
                createdAt = createdAt,
                isRead = false,
                action = action,
                dedupeKey = dedupeKey?.trim()?.takeIf { it.isNotBlank() },
            )
            val updated = (listOf(notice) + current)
                .sortedByDescending { it.createdAt }
                .take(maxNotices.coerceAtLeast(1))
            commitLocked(updated)
            return notice
        }
    }

    override fun markAsRead(noticeId: String) {
        synchronized(lock) {
            val current = _notices.value
            var changed = false
            val updated = current.map { item ->
                if (item.id == noticeId && !item.isRead) {
                    changed = true
                    item.copy(isRead = true)
                } else {
                    item
                }
            }
            if (changed) {
                commitLocked(updated)
            }
        }
    }

    override fun markAllAsRead() {
        synchronized(lock) {
            val current = _notices.value
            if (current.none { !it.isRead }) return
            val updated = current.map { if (it.isRead) it else it.copy(isRead = true) }
            commitLocked(updated)
        }
    }

    override fun deleteNotice(noticeId: String) {
        synchronized(lock) {
            val current = _notices.value
            val updated = current.filterNot { it.id == noticeId }
            if (updated.size != current.size) {
                commitLocked(updated)
            }
        }
    }

    override fun clearAll() {
        synchronized(lock) {
            if (_notices.value.isNotEmpty()) {
                commitLocked(emptyList())
            }
        }
    }

    override fun removeByDedupePrefix(prefix: String) {
        if (prefix.isBlank()) return
        synchronized(lock) {
            val current = _notices.value
            val updated = current.filterNot { it.dedupeKey?.startsWith(prefix) == true }
            if (updated.size != current.size) {
                commitLocked(updated)
            }
        }
    }

    private fun loadInitial(): List<AppNotice> {
        val file = storageFile ?: return emptyList()
        if (!file.isFile) return emptyList()
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) {
                emptyList()
            } else {
                json.decodeFromString(serializer, raw)
                    .sortedByDescending { it.createdAt }
                    .take(maxNotices.coerceAtLeast(1))
            }
        }.getOrDefault(emptyList())
    }

    private fun commitLocked(updated: List<AppNotice>) {
        _notices.value = updated
        _unreadCount.value = updated.count { !it.isRead }
        persistLocked(updated)
    }

    private fun persistLocked(items: List<AppNotice>) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val encoded = json.encodeToString(serializer, items)
            val tmpFile = File(file.parentFile, "${file.name}.tmp")
            tmpFile.writeText(encoded, Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                file.writeText(encoded, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_NOTICES = 100
    }
}
