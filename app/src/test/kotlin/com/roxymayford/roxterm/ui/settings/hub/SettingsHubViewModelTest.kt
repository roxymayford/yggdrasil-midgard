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

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `combines flows, applies direct setters, persists tab, and validates allowlist`() = runTest {
        Dispatchers.setMain(Dispatchers.Unconfined)

        val worldStore = WorldPreferencesDataStore(
            produceFile = { tempDir.resolve("hub_world.preferences_pb").toFile() },
            dispatchers = testDispatchers,
            scope = backgroundScope
        )
        val uploadStore = UploadPreferencesDataStore(
            dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempDir.resolve("hub_upload.preferences_pb").toFile()
            },
            dispatchers = testDispatchers
        )
        val exportStore = ExportPreferencesDataStore(
            dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                tempDir.resolve("hub_export.preferences_pb").toFile()
            },
            dispatchers = testDispatchers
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

        val uploadScheduleCount = MutableStateFlow(0)
        val downloadScheduleCount = MutableStateFlow(0)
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
            onScheduleUploadWork = { uploadScheduleCount.value += 1 },
            onScheduleDownloadWork = { downloadScheduleCount.value += 1 },
            resolveHomeRealPath = { homeResolveResult },
            nowEpochMsProvider = { 1_750_000_000_000L },
            dispatchers = testDispatchers
        )

        try {
            val collectJob = backgroundScope.launch(Dispatchers.Unconfined) {
                vm.uiState.collect {}
            }

            val initial = vm.uiState.first { it.isInitialized }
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

            val graphicsState = vm.uiState.first {
                it.worldPrefs.hdShaderLevel == HdShaderLevel.MAX &&
                    it.worldPrefs.seasonOverrideMode == SeasonOverrideMode.WINTER &&
                    it.worldPrefs.weatherOverrideMode == WeatherOverrideMode.RAIN &&
                    !it.worldPrefs.cinematicPostFxEnabled &&
                    it.worldPrefs.reduceFlashing &&
                    it.worldPrefs.reduceCameraShake &&
                    it.powerDowngradeReason == PowerDowngradeReason.LOW_BATTERY
            }
            assertEquals(HdShaderLevel.EXTREME, graphicsState.effectiveHdShaderLevel)
            assertEquals(WorldSeason.WINTER, graphicsState.activeSeason)

            // Kontrol & tab persistence
            vm.setLeftHandedDpad(true)
            vm.setWorldHeaderHiddenByDefault(false)
            vm.setWorldInventoryHiddenByDefault(false)
            vm.setSelectedTab(SettingsTab.KONTROL)
            vm.setCustomPlayerName("RoxyDev")

            val kontrolState = vm.uiState.first {
                it.worldPrefs.leftHandedDpad &&
                    !it.worldPrefs.worldHeaderHiddenByDefault &&
                    !it.worldPrefs.worldInventoryHiddenByDefault &&
                    it.selectedTab == SettingsTab.KONTROL &&
                    it.effectivePlayerDisplayName == "RoxyDev"
            }
            assertEquals(SettingsTab.KONTROL, kontrolState.selectedTab)
            assertEquals(
                SettingsTab.KONTROL.storageName,
                worldStore.preferencesFlow.first {
                    it.settingsLastTab == SettingsTab.KONTROL.storageName
                }.settingsLastTab
            )

            // Suara & Sistem callbacks
            vm.setHapticsEnabled(false)
            vm.setSfxEnabled(false)
            vm.setSfxVolumePercent(45)
            vm.setReducedMotionEnabled(true)
            vm.setWakeLockEnabled(true)

            val audioSysState = vm.uiState.first {
                !it.hapticsEnabled &&
                    !it.sfxEnabled &&
                    it.sfxVolumePercent == 45 &&
                    it.reducedMotionEnabled &&
                    it.wakeLockEnabled
            }
            assertFalse(audioSysState.hapticsEnabled)
            assertFalse(audioSysState.sfxEnabled)
            assertEquals(45, audioSysState.sfxVolumePercent)
            assertTrue(audioSysState.reducedMotionEnabled)
            assertTrue(audioSysState.wakeLockEnabled)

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

            val fileState = vm.uiState.first {
                it.uploadPreferences.defaultPreset == AgentUploadPreset.AT_PATH &&
                    !it.uploadPreferences.defaultAutoEnter &&
                    it.uploadPreferences.networkPolicy == UploadNetworkPolicy.WIFI_ONLY_ALL &&
                    it.uploadPreferences.resizeImages1568 &&
                    !it.uploadPreferences.stripExifAndGps &&
                    it.exportPreferences.showHiddenFiles &&
                    !it.exportPreferences.autoRefreshEnabled &&
                    !it.exportPreferences.warnSensitiveAndRisky &&
                    !it.exportPreferences.verifySha256 &&
                    !it.exportPreferences.savePerAgentSubfolder &&
                    it.exportPreferences.networkPolicy == DownloadNetworkPolicy.ALLOW_ALL
            }
            assertEquals(1, uploadScheduleCount.first { it == 1 })
            assertEquals(1, downloadScheduleCount.first { it == 1 })
            assertEquals(AgentUploadPreset.AT_PATH, fileState.uploadPreferences.defaultPreset)

            // Allowlist gagal saat SSH offline
            vm.addExportAllowlistRoot("~/RoxTerm")
            val offlineState = vm.uiState.first {
                it.exportAllowlistFeedback?.contains("SSH") == true
            }
            assertTrue(offlineState.exportAllowlistFeedback?.contains("SSH") == true)

            // Allowlist berhasil saat SSH terhubung, lalu hapus
            homeResolveResult = SshResult.Success("/home/ubuntu")
            vm.addExportAllowlistRoot("~/RoxTerm")
            val addedState = vm.uiState.first {
                it.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm") &&
                    it.exportAllowlistFeedback?.contains("ditambahkan") == true
            }
            assertTrue(addedState.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm"))

            vm.removeExportAllowlistRoot("/home/ubuntu/RoxTerm")
            val removedState = vm.uiState.first {
                !it.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm") &&
                    it.exportAllowlistFeedback?.contains("dihapus") == true
            }
            assertFalse(removedState.exportPreferences.allowedProjectRoots.contains("/home/ubuntu/RoxTerm"))

            collectJob.cancel()
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
