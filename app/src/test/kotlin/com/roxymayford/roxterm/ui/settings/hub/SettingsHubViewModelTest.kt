package com.roxymayford.roxterm.ui.settings.hub

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.power.PowerShaderConstraint
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesDataStore
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsHubViewModelTest {

    @TempDir
    lateinit var tempDir: Path

    private fun TestScope.testDispatchers(): AppDispatchers {
        val d = StandardTestDispatcher(testScheduler)
        return object : AppDispatchers {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    @Test
    fun `combines flows, applies direct setters, persists tab, and validates allowlist`() = runTest {
        val dispatchers = testDispatchers()
        Dispatchers.setMain(dispatchers.main)

        val worldStore = WorldPreferencesDataStore(
            produceFile = { tempDir.resolve("hub_world.preferences_pb").toFile() },
            dispatchers = dispatchers,
            scope = backgroundScope
        )
        val uploadStore = UploadPreferencesDataStore(
            dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempDir.resolve("hub_upload.preferences_pb").toFile()
            },
            dispatchers = dispatchers
        )
        val exportStore = ExportPreferencesDataStore(
            dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempDir.resolve("hub_export.preferences_pb").toFile()
            },
            dispatchers = dispatchers
        )

        val powerFlow = MutableStateFlow(PowerShaderConstraint.NONE)
        val hapticsFlow = MutableStateFlow(true)
        val sfxFlow = MutableStateFlow(true)
        val sfxVolFlow = MutableStateFlow(80)
        val reducedMotionFlow = MutableStateFlow(false)
        val wakeLockFlow = MutableStateFlow(false)
        val ignoringBatteryFlow = MutableStateFlow(true)
        val customNameFlow = MutableStateFlow("")
        val connectionFlow = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)

        var uploadScheduleCount = 0
        var downloadScheduleCount = 0
        var homeResolveResult: SshResult<String> = SshResult.Failure.NetworkUnreachable("offline")

        val vm = SettingsHubViewModel(
            worldPreferencesDataStore = worldStore,
            uploadPreferencesDataStore = uploadStore,
            exportPreferencesDataStore = exportStore,
            powerConstraintFlow = powerFlow,
            hapticsEnabledFlow = hapticsFlow,
            sfxEnabledFlow = sfxFlow,
            sfxVolumePercentFlow = sfxVolFlow,
            reducedMotionEnabledFlow = reducedMotionFlow,
            wakeLockEnabledFlow = wakeLockFlow,
            isIgnoringBatteryOptimizationsFlow = ignoringBatteryFlow,
            customPlayerNameFlow = customNameFlow,
            connectionStateFlow = connectionFlow,
            configuredHostLabelProvider = { "ubuntu@10.0.0.5:22" },
            onSetHaptics = { hapticsFlow.value = it },
            onSetSfx = { sfxFlow.value = it },
            onSetSfxVolume = { sfxVolFlow.value = it },
            onSetReducedMotion = { reducedMotionFlow.value = it },
            onSetWakeLock = { wakeLockFlow.value = it },
            onSetCustomPlayerName = { customNameFlow.value = it },
            onScheduleUploadWork = { uploadScheduleCount++ },
            onScheduleDownloadWork = { downloadScheduleCount++ },
            resolveHomeRealPath = { homeResolveResult },
            nowEpochMsProvider = { 1_750_000_000_000L },
            dispatchers = dispatchers
        )

        try {
            val collectJob = backgroundScope.launch(dispatchers.main) {
                vm.uiState.collect {}
            }
            advanceUntilIdle()

            val initial = vm.uiState.value
            assertTrue(initial.isInitialized)
            assertEquals(SettingsTab.GRAFIK, initial.selectedTab)
            assertEquals(HdShaderLevel.BALANCED, initial.worldPrefs.hdShaderLevel)
            assertTrue(initial.worldPrefs.worldHeaderHiddenByDefault)
            assertTrue(initial.worldPrefs.worldInventoryHiddenByDefault)

            // Grafik & power constraint
            vm.setHdShaderLevel(HdShaderLevel.MAX)
            vm.setSeasonOverrideMode(SeasonOverrideMode.WINTER)
            vm.setWeatherOverrideMode(WeatherOverrideMode.RAIN)
            vm.setCinematicPostFxEnabled(false)
            vm.setReduceFlashing(true)
            vm.setReduceCameraShake(true)
            powerFlow.value = PowerShaderConstraint(
                shouldDowngradeOneStep = true,
                reason = PowerDowngradeReason.LOW_BATTERY
            )
            advanceUntilIdle()

            val graphicsState = vm.uiState.value
            assertEquals(HdShaderLevel.MAX, graphicsState.worldPrefs.hdShaderLevel)
            assertEquals(HdShaderLevel.EXTREME, graphicsState.effectiveHdShaderLevel)
            assertEquals(PowerDowngradeReason.LOW_BATTERY, graphicsState.powerDowngradeReason)
            assertEquals(WorldSeason.WINTER, graphicsState.activeSeason)
            assertEquals(WeatherOverrideMode.RAIN, graphicsState.worldPrefs.weatherOverrideMode)
            assertFalse(graphicsState.worldPrefs.cinematicPostFxEnabled)
            assertTrue(graphicsState.worldPrefs.reduceFlashing)
            assertTrue(graphicsState.worldPrefs.reduceCameraShake)

            // Kontrol & tab persistence
            vm.setLeftHandedDpad(true)
            vm.setWorldHeaderHiddenByDefault(false)
            vm.setWorldInventoryHiddenByDefault(false)
            vm.setSelectedTab(SettingsTab.KONTROL)
            vm.setCustomPlayerName("RoxyDev")
            advanceUntilIdle()

            val kontrolState = vm.uiState.value
            assertTrue(kontrolState.worldPrefs.leftHandedDpad)
            assertFalse(kontrolState.worldPrefs.worldHeaderHiddenByDefault)
            assertFalse(kontrolState.worldPrefs.worldInventoryHiddenByDefault)
            assertEquals(SettingsTab.KONTROL, kontrolState.selectedTab)
            assertEquals("RoxyDev", kontrolState.effectivePlayerDisplayName)
            assertEquals(SettingsTab.KONTROL.storageName, worldStore.preferencesFlow.first().settingsLastTab)

            // Suara & Sistem callbacks
            vm.setHapticsEnabled(false)
            vm.setSfxEnabled(false)
            vm.setSfxVolumePercent(45)
            vm.setReducedMotionEnabled(true)
            vm.setWakeLockEnabled(true)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.hapticsEnabled)
            assertFalse(vm.uiState.value.sfxEnabled)
            assertEquals(45, vm.uiState.value.sfxVolumePercent)
            assertTrue(vm.uiState.value.reducedMotionEnabled)
            assertTrue(vm.uiState.value.wakeLockEnabled)

            // Upload & Export settings
            vm.updateUploadDefaults(
                defaultPreset = AgentUploadPreset.AT_PATH,
                defaultAutoEnter = false,
                networkPolicy = UploadNetworkPolicy.WIFI_ONLY_ALL
            )
            vm.setUploadResizeImages1568(true)
            vm.setUploadStripExifAndGps(false)
            vm.setExportShowHidden(true)
            vm.setExportAutoRefresh(false)
            vm.setExportWarnSensitive(false)
            vm.setExportVerifySha256(false)
            vm.setExportSavePerAgent(false)
            vm.setExportNetworkPolicy(DownloadNetworkPolicy.ALLOW_ALL)
            advanceUntilIdle()

            assertEquals(1, uploadScheduleCount)
            assertEquals(1, downloadScheduleCount)
            val fileState = vm.uiState.value
            assertEquals(AgentUploadPreset.AT_PATH, fileState.uploadPreferences.defaultPreset)
            assertFalse(fileState.uploadPreferences.defaultAutoEnter)
            assertEquals(UploadNetworkPolicy.WIFI_ONLY_ALL, fileState.uploadPreferences.networkPolicy)
            assertTrue(fileState.uploadPreferences.resizeImages1568)
            assertFalse(fileState.uploadPreferences.stripExifAndGps)
            assertTrue(fileState.exportPreferences.showHiddenFiles)
            assertFalse(fileState.exportPreferences.autoRefreshEnabled)
            assertFalse(fileState.exportPreferences.warnSensitiveAndRisky)
            assertFalse(fileState.exportPreferences.verifySha256)
            assertFalse(fileState.exportPreferences.savePerAgentSubfolder)
            assertEquals(DownloadNetworkPolicy.ALLOW_ALL, fileState.exportPreferences.networkPolicy)

            // Allowlist gagal saat SSH offline
            vm.addExportAllowlistRoot("~/RoxTerm")
            advanceUntilIdle()
            assertTrue(vm.uiState.value.exportAllowlistFeedback?.contains("SSH") == true)

            // Allowlist berhasil saat SSH terhubung, lalu hapus
            homeResolveResult = SshResult.Success("/home/ubuntu")
            vm.addExportAllowlistRoot("~/RoxTerm")
            advanceUntilIdle()
            assertTrue(vm.uiState.value.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm"))
            assertTrue(vm.uiState.value.exportAllowlistFeedback?.contains("ditambahkan") == true)

            vm.removeExportAllowlistRoot("/home/ubuntu/RoxTerm")
            advanceUntilIdle()
            assertFalse(vm.uiState.value.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm"))
            assertTrue(vm.uiState.value.exportAllowlistFeedback?.contains("dihapus") == true)

            collectJob.cancel()
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
