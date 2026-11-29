package com.roxymayford.roxterm.ui.gate

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.ui.navigation.RoxRoutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class GatePreferencesTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `resolveInitialGateAutoNavigation respects autoEnter toggle and lastRealm`() {
        assertNull(resolveInitialGateAutoNavigation(GatePreferencesState(null, false)))
        assertNull(resolveInitialGateAutoNavigation(GatePreferencesState(null, true)))
        assertNull(resolveInitialGateAutoNavigation(GatePreferencesState(GateRealm.YGGDRASIL, false)))
        assertNull(resolveInitialGateAutoNavigation(GatePreferencesState(GateRealm.MIDGARD, false)))

        assertEquals(
            RoxRoutes.SETTINGS,
            resolveInitialGateAutoNavigation(GatePreferencesState(GateRealm.YGGDRASIL, true))
        )
        assertEquals(
            RoxRoutes.MIDGARD_HOME,
            resolveInitialGateAutoNavigation(GatePreferencesState(GateRealm.MIDGARD, true))
        )
    }

    @Test
    fun `GateRealm fromStoredName handles valid, blank, and unknown values`() {
        assertEquals(GateRealm.YGGDRASIL, GateRealm.fromStoredName("YGGDRASIL"))
        assertEquals(GateRealm.MIDGARD, GateRealm.fromStoredName("MIDGARD"))
        assertNull(GateRealm.fromStoredName(null))
        assertNull(GateRealm.fromStoredName("  "))
        assertNull(GateRealm.fromStoredName("ASGARD"))
    }

    @Test
    fun `GatePreferencesDataStore defaults autoEnter off and persists realm choices`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("gate_prefs.preferences_pb").toFile() }
        )
        val store = GatePreferencesDataStore(dataStore, testDispatchers)

        val initial = store.getSnapshot()
        assertNull(initial.lastRealm)
        assertFalse(initial.autoEnterLastRealm)

        store.setLastRealm(GateRealm.MIDGARD)
        store.setAutoEnterLastRealm(true)
        val afterMidgard = store.getSnapshot()
        assertEquals(GateRealm.MIDGARD, afterMidgard.lastRealm)
        assertTrue(afterMidgard.autoEnterLastRealm)

        store.setLastRealm(GateRealm.YGGDRASIL)
        store.setAutoEnterLastRealm(false)
        val afterYgg = store.getSnapshot()
        assertEquals(GateRealm.YGGDRASIL, afterYgg.lastRealm)
        assertFalse(afterYgg.autoEnterLastRealm)
    }
}
