package com.roxymayford.roxterm.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ExportPreferencesDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `defaults hide hidden files and enable auto refresh and warnings`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("export_defaults.preferences_pb").toFile() }
        )
        val store = ExportPreferencesDataStore(dataStore, testDispatchers)

        val snapshot = store.getPreferencesSnapshot()
        assertFalse(snapshot.showHiddenFiles)
        assertTrue(snapshot.autoRefreshEnabled)
        assertTrue(snapshot.warnSensitiveAndRisky)
        assertTrue(snapshot.verifySha256)
        assertTrue(snapshot.savePerAgentSubfolder)
        assertEquals(DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB, snapshot.networkPolicy)
        assertTrue(snapshot.allowedProjectRoots.isEmpty())
    }

    @Test
    fun `validates and persists allowlist roots under home and toggles`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("export_prefs.preferences_pb").toFile() }
        )
        val store = ExportPreferencesDataStore(dataStore, testDispatchers)

        val ok = store.addAllowedProjectRoot("~/RoxTerm", "/home/ubuntu")
        assertTrue(ok.isSuccess)
        assertEquals("/home/ubuntu/RoxTerm", ok.getOrNull())

        val badOutside = store.addAllowedProjectRoot("/etc/ssh", "/home/ubuntu")
        assertTrue(badOutside.isFailure)

        val badSsh = store.addAllowedProjectRoot("~/.ssh", "/home/ubuntu")
        assertTrue(badSsh.isFailure)

        store.updatePreferences(
            showHiddenFiles = true,
            autoRefreshEnabled = false,
            verifySha256 = false,
            savePerAgentSubfolder = false,
            networkPolicy = DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB
        )
        val afterAdd = store.getPreferencesSnapshot()
        assertEquals(listOf("/home/ubuntu/RoxTerm"), afterAdd.allowedProjectRoots)
        assertTrue(afterAdd.showHiddenFiles)
        assertFalse(afterAdd.autoRefreshEnabled)
        assertFalse(afterAdd.verifySha256)
        assertFalse(afterAdd.savePerAgentSubfolder)
        assertEquals(DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB, afterAdd.networkPolicy)

        store.removeAllowedProjectRoot("/home/ubuntu/RoxTerm")
        assertTrue(store.getPreferencesSnapshot().allowedProjectRoots.isEmpty())
    }
}
