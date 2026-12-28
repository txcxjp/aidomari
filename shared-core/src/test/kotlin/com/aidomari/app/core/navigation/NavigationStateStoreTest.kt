package com.aidomari.app.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NavigationStateStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fileStore_persistsBackStackAndExpandedDeckIdsAcrossInstances() {
        val file = tempFolder.newFile("nav_state.json").apply { delete() }
        var now = 10_000L
        val writer = FileNavigationStateStore(storageFile = file, clock = { now })

        writer.saveBackStack(listOf("subjects", "decks/~sub1/~name1", "study/~deck1/2"))
        now = 20_000L
        writer.setExpandedDeckId("sub1", "deck1")

        val reader = FileNavigationStateStore(storageFile = file)
        val restored = reader.loadState()

        assertEquals(
            listOf("subjects", "decks/~sub1/~name1", "study/~deck1/2"),
            restored.backStackRoutes,
        )
        assertEquals("deck1", reader.getExpandedDeckId("sub1"))
        assertEquals(20_000L, restored.savedAtMillis)

        reader.setExpandedDeckId("sub1", null)
        assertNull(FileNavigationStateStore(storageFile = file).getExpandedDeckId("sub1"))
    }

    @Test
    fun fileStore_handlesMissingOrCorruptFileGracefully() {
        val file = tempFolder.newFile("corrupt_nav.json").apply {
            writeText("{not valid json")
        }
        val store = FileNavigationStateStore(storageFile = file)

        val state = store.loadState()
        assertEquals(emptyList<String>(), state.backStackRoutes)
        assertEquals(emptyMap<String, String>(), state.expandedDeckIdBySubject)
    }
}
