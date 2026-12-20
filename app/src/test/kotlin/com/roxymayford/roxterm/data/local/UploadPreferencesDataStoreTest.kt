package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.AgentUploadConfig
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class UploadPreferencesDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `defaults are safe when store is empty`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("empty_prefs.preferences_pb").toFile() }
        )
        val store = UploadPreferencesDataStore(dataStore, testDispatchers)

        val snapshot = store.getPreferencesSnapshot()
        assertEquals(AgentUploadPreset.PLAIN_PATH, snapshot.defaultPreset)
        assertFalse(snapshot.defaultAutoEnter)
        assertEquals(UploadNetworkPolicy.ALLOW_CELLULAR, snapshot.networkPolicy)
        assertFalse(snapshot.resizeImages1568)
        assertTrue(snapshot.stripExifAndGps)
        val resolved = snapshot.resolveForAgent("sloth")
        assertFalse(resolved.autoEnter)
        assertEquals(AgentUploadPreset.PLAIN_PATH, resolved.preset)
    }

    @Test
    fun `persists per-agent config, sanitizes custom template, and updates global defaults`() = runTest {
        val backingFile = tempDir.resolve("roundtrip.preferences_pb").toFile()
        val dataStore1 = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { backingFile }
        )
        val store = UploadPreferencesDataStore(dataStore1, testDispatchers)

        store.updateGlobalDefaults(
            defaultPreset = AgentUploadPreset.AT_PATH,
            defaultAutoEnter = false,
            networkPolicy = UploadNetworkPolicy.WIFI_ONLY_LARGE,
            resizeImages1568 = true,
            stripExifAndGps = true
        )
        store.updateAgentConfig(
            AgentUploadConfig(
                sessionName = "claude",
                preset = AgentUploadPreset.CUSTOM,
                customTemplate = "Cek\nfile\u001B tanpa placeholder",
                autoEnter = true,
                wrapUntrustedNotice = true
            )
        )

        val afterUpdate = store.getPreferencesSnapshot()
        assertEquals(AgentUploadPreset.AT_PATH, afterUpdate.defaultPreset)
        assertEquals(UploadNetworkPolicy.WIFI_ONLY_LARGE, afterUpdate.networkPolicy)
        assertTrue(afterUpdate.resizeImages1568)

        val claudeCfg = afterUpdate.resolveForAgent("claude")
        assertEquals(AgentUploadPreset.CUSTOM, claudeCfg.preset)
        assertTrue(claudeCfg.autoEnter)
        assertTrue(claudeCfg.wrapUntrustedNotice)
        assertTrue(claudeCfg.customTemplate.contains("{path}"))
        assertFalse(claudeCfg.customTemplate.contains('\n'))
        assertFalse(claudeCfg.customTemplate.contains('\u001B'))

        // Agen lain mewarisi default global
        val agyCfg = afterUpdate.resolveForAgent("agy")
        assertEquals(AgentUploadPreset.AT_PATH, agyCfg.preset)
        assertFalse(agyCfg.autoEnter)
    }
}
