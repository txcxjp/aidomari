package com.aidomari.app.core.navigation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Persisted navigation stack and UI expansion state across cold launches on Android and Desktop.
 */
@Serializable
data class PersistedNavigationState(
    val backStackRoutes: List<String> = emptyList(),
    val expandedDeckIdBySubject: Map<String, String> = emptyMap(),
    val savedAtMillis: Long = System.currentTimeMillis(),
)

interface NavigationStateStore {
    fun loadState(): PersistedNavigationState
    fun saveBackStack(routes: List<String>)
    fun getExpandedDeckId(subjectId: String): String?
    fun setExpandedDeckId(subjectId: String, deckId: String?)
}

class FileNavigationStateStore(
    private val storageFile: File? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : NavigationStateStore {

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private var cachedState: PersistedNavigationState? = null

    override fun loadState(): PersistedNavigationState = synchronized(lock) {
        cachedState?.let { return@synchronized it }
        val file = storageFile
        if (file == null || !file.exists()) {
            return@synchronized PersistedNavigationState().also { cachedState = it }
        }
        val loaded = runCatching {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) {
                PersistedNavigationState()
            } else {
                json.decodeFromString(PersistedNavigationState.serializer(), raw)
            }
        }.getOrDefault(PersistedNavigationState())
        cachedState = loaded
        loaded
    }

    override fun saveBackStack(routes: List<String>) {
        synchronized(lock) {
            val current = loadStateLocked()
            val normalized = routes.filter { it.isNotBlank() }
            if (current.backStackRoutes == normalized) {
                return
            }
            val updated = current.copy(
                backStackRoutes = normalized,
                savedAtMillis = clock(),
            )
            persistLocked(updated)
        }
    }

    override fun getExpandedDeckId(subjectId: String): String? = synchronized(lock) {
        loadStateLocked().expandedDeckIdBySubject[subjectId]
    }

    override fun setExpandedDeckId(subjectId: String, deckId: String?) {
        synchronized(lock) {
            val current = loadStateLocked()
            val nextMap = current.expandedDeckIdBySubject.toMutableMap()
            if (deckId.isNullOrBlank()) {
                nextMap.remove(subjectId)
            } else {
                nextMap[subjectId] = deckId
            }
            if (current.expandedDeckIdBySubject == nextMap) {
                return
            }
            val updated = current.copy(
                expandedDeckIdBySubject = nextMap,
                savedAtMillis = clock(),
            )
            persistLocked(updated)
        }
    }

    private fun loadStateLocked(): PersistedNavigationState {
        cachedState?.let { return it }
        val file = storageFile
        val loaded = if (file == null || !file.exists()) {
            PersistedNavigationState()
        } else {
            runCatching {
                val raw = file.readText(Charsets.UTF_8)
                if (raw.isBlank()) {
                    PersistedNavigationState()
                } else {
                    json.decodeFromString(PersistedNavigationState.serializer(), raw)
                }
            }.getOrDefault(PersistedNavigationState())
        }
        cachedState = loaded
        return loaded
    }

    private fun persistLocked(state: PersistedNavigationState) {
        cachedState = state
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val serialized = json.encodeToString(PersistedNavigationState.serializer(), state)
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(serialized, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(serialized, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
