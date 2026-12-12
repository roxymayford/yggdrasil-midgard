package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import java.nio.file.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RosterDataStoreRatatoskrTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `persists ratatoskr bubble hidden flag cleanly via preferences datastore`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("ratatoskr_bubble.preferences_pb").toFile() }
        )
        val store = RosterDataStore(dataStore, testDispatchers)

        assertFalse(store.ratatoskrBubbleHiddenFlow.first())
        store.setRatatoskrBubbleHidden(true)
        assertTrue(store.ratatoskrBubbleHiddenFlow.first())

        // Re-wrap same backing DataStore instance to verify read-back without in-memory cache.
        val reloaded = RosterDataStore(dataStore, testDispatchers)
        assertTrue(reloaded.ratatoskrBubbleHiddenFlow.first())

        reloaded.setRatatoskrBubbleHidden(false)
        assertFalse(store.ratatoskrBubbleHiddenFlow.first())
    }
}
