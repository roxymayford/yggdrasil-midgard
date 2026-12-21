package com.roxymayford.roxterm.ui.settings.hub

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.power.PowerShaderConstraint
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesDataStore
import com.roxymayford.roxterm.data.monitor.ServerMonitorScriptManager
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.ServerMonitorInstallState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.security.MessageDigest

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

    @Test
    fun `server monitor tab checks without auto-install, installs on button, toggles IP mask, and uninstalls`() =
        runTest {
            Dispatchers.setMain(Dispatchers.Unconfined)

            val worldStore = WorldPreferencesDataStore(
                produceFile = { tempDir.resolve("srv_world.preferences_pb").toFile() },
                dispatchers = testDispatchers,
                scope = backgroundScope
            )
            val uploadStore = UploadPreferencesDataStore(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempDir.resolve("srv_upload.preferences_pb").toFile()
                },
                dispatchers = testDispatchers
            )
            val exportStore = ExportPreferencesDataStore(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempDir.resolve("srv_export.preferences_pb").toFile()
                },
                dispatchers = testDispatchers
            )

            val scriptBytes = "#!/usr/bin/env python3\nprint('ok')\n".toByteArray(Charsets.UTF_8)
            val expectedSha = MessageDigest.getInstance("SHA-256")
                .digest(scriptBytes)
                .joinToString("") { "%02x".format(it) }

            val fakeSshRepo = FakeHubServerSshRepository(expectedSha256 = expectedSha)
            val monitorManager = ServerMonitorScriptManager(
                sshRepository = fakeSshRepo,
                dispatchers = testDispatchers,
                scriptBytesProvider = { scriptBytes }
            )

            val powerFlow = MutableStateFlow(PowerShaderConstraint.NONE)
            val boolTrueFlow = MutableStateFlow(true)
            val boolFalseFlow = MutableStateFlow(false)
            val sfxVolFlow = MutableStateFlow(80)
            val customNameFlow = MutableStateFlow("")
            val connectionFlow = MutableStateFlow<ConnectionState>(
                ConnectionState.Connected("ubuntu@100.64.12.34:22", 12L)
            )

            val vm = SettingsHubViewModel(
                worldPreferencesDataStore = worldStore,
                uploadPreferencesDataStore = uploadStore,
                exportPreferencesDataStore = exportStore,
                powerConstraintFlow = powerFlow,
                hapticsEnabledFlow = boolTrueFlow,
                sfxEnabledFlow = boolTrueFlow,
                sfxVolumePercentFlow = sfxVolFlow,
                reducedMotionEnabledFlow = boolFalseFlow,
                wakeLockEnabledFlow = boolFalseFlow,
                isIgnoringBatteryOptimizationsFlow = boolTrueFlow,
                customPlayerNameFlow = customNameFlow,
                connectionStateFlow = connectionFlow,
                configuredHostLabelProvider = { "ubuntu@100.64.12.34:22" },
                onSetHaptics = {},
                onSetSfx = {},
                onSetSfxVolume = {},
                onSetReducedMotion = {},
                onSetWakeLock = {},
                onSetCustomPlayerName = {},
                onScheduleUploadWork = {},
                onScheduleDownloadWork = {},
                resolveHomeRealPath = { SshResult.Success("/home/ubuntu") },
                nowEpochMsProvider = { 1_750_000_000_000L },
                dispatchers = testDispatchers,
                serverMonitorManager = monitorManager
            )

            try {
                val collectJob = backgroundScope.launch(Dispatchers.Unconfined) {
                    vm.uiState.collect {}
                }

                vm.uiState.first { it.isInitialized }

                // 1. Memilih tab SERVER saat terhubung hanya mengecek status TANPA auto-install.
                vm.setSelectedTab(SettingsTab.SERVER)
                val notInstalledState = vm.uiState.first {
                    it.selectedTab == SettingsTab.SERVER &&
                        it.serverMonitor.installState == ServerMonitorInstallState.NOT_INSTALLED &&
                        !it.serverMonitor.isRefreshing
                }
                assertEquals(ServerMonitorInstallState.NOT_INSTALLED, notInstalledState.serverMonitor.installState)
                assertNull(notInstalledState.serverMonitor.snapshot)
                assertEquals(0, fakeSshRepo.sftpWriteCount)
                assertTrue(notInstalledState.serverMonitor.isConnected)
                assertTrue(notInstalledState.serverMonitor.maskServerIp)

                // 2. Menekan tombol pasang -> SFTP upload + verifikasi + ambil snapshot awal.
                vm.installServerMonitor()
                val installedState = vm.uiState.first {
                    it.serverMonitor.installState == ServerMonitorInstallState.INSTALLED &&
                        it.serverMonitor.snapshot != null &&
                        !it.serverMonitor.isRefreshing
                }
                assertEquals(1, fakeSshRepo.sftpWriteCount)
                assertEquals("2.0.0", installedState.serverMonitor.installedVersion)
                assertTrue(installedState.serverMonitor.feedbackMessage?.contains("terpasang") == true)
                val snapshot = installedState.serverMonitor.snapshot
                assertNotNull(snapshot)
                assertEquals("vps-prod", snapshot?.security?.hostname)
                assertEquals("active", snapshot?.security?.fail2banStatus)
                assertEquals(37, snapshot?.security?.failedLoginAttempts24h)
                assertEquals(5, snapshot?.security?.bannedLast24h)
                assertEquals(2, snapshot?.security?.currentlyBanned)
                assertEquals(19, snapshot?.security?.totalBanned)

                // 3. Toggle sensor IP membalik maskServerIp.
                vm.toggleMaskServerIp()
                val unmaskedState = vm.uiState.first { !it.serverMonitor.maskServerIp }
                assertFalse(unmaskedState.serverMonitor.maskServerIp)

                vm.toggleMaskServerIp()
                val remaskedState = vm.uiState.first { it.serverMonitor.maskServerIp }
                assertTrue(remaskedState.serverMonitor.maskServerIp)

                // 4. Hapus agen -> rm -f skrip di server, state kembali NOT_INSTALLED, snapshot kosong.
                vm.uninstallServerMonitor()
                val uninstalledState = vm.uiState.first {
                    it.serverMonitor.installState == ServerMonitorInstallState.NOT_INSTALLED &&
                        it.serverMonitor.snapshot == null &&
                        !it.serverMonitor.isRefreshing
                }
                assertEquals(ServerMonitorInstallState.NOT_INSTALLED, uninstalledState.serverMonitor.installState)
                assertNull(uninstalledState.serverMonitor.snapshot)
                assertEquals("", uninstalledState.serverMonitor.installedVersion)
                assertTrue(uninstalledState.serverMonitor.feedbackMessage?.contains("dihapus") == true)
                val uninstallCmd = fakeSshRepo.executedCommands.single { it.contains("rm -f --") }
                assertTrue(uninstallCmd.contains("disable-timer"))
                assertTrue(uninstallCmd.contains("""${'$'}HOME/.local/lib/roxterm/roxterm-monitor.py""""))
                assertTrue(uninstallCmd.contains("""${'$'}HOME/.local/lib/roxterm/monitor_history.jsonl""""))
                assertTrue(uninstallCmd.contains("""${'$'}HOME/.local/lib/roxterm/monitor_net_state.json""""))

                collectJob.cancel()
            } finally {
                vm.viewModelScope.cancel()
                Dispatchers.resetMain()
            }
        }

    @Test
    fun `server monitor live poll quick sample and history timer toggles update state`() = runTest {
        Dispatchers.setMain(Dispatchers.Unconfined)

        val scriptBytes = "#!/usr/bin/env python3\nprint('ok')\n".toByteArray(Charsets.UTF_8)
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(scriptBytes)
            .joinToString("") { "%02x".format(it) }
        val fakeSshRepo = FakeHubServerSshRepository(expectedSha256 = expectedSha)
        val monitorManager = ServerMonitorScriptManager(
            sshRepository = fakeSshRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptBytes }
        )
        val boolTrueFlow = MutableStateFlow(true)
        val boolFalseFlow = MutableStateFlow(false)
        val vm = SettingsHubViewModel(
            worldPreferencesDataStore = WorldPreferencesDataStore(
                produceFile = { tempDir.resolve("live_world.preferences_pb").toFile() },
                dispatchers = testDispatchers,
                scope = backgroundScope
            ),
            uploadPreferencesDataStore = UploadPreferencesDataStore(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempDir.resolve("live_upload.preferences_pb").toFile()
                },
                dispatchers = testDispatchers
            ),
            exportPreferencesDataStore = ExportPreferencesDataStore(
                dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempDir.resolve("live_export.preferences_pb").toFile()
                },
                dispatchers = testDispatchers
            ),
            powerConstraintFlow = MutableStateFlow(PowerShaderConstraint.NONE),
            hapticsEnabledFlow = boolTrueFlow,
            sfxEnabledFlow = boolTrueFlow,
            sfxVolumePercentFlow = MutableStateFlow(80),
            reducedMotionEnabledFlow = boolFalseFlow,
            wakeLockEnabledFlow = boolFalseFlow,
            isIgnoringBatteryOptimizationsFlow = boolTrueFlow,
            customPlayerNameFlow = MutableStateFlow(""),
            connectionStateFlow = MutableStateFlow<ConnectionState>(
                ConnectionState.Connected("ubuntu@100.64.12.34:22", 12L)
            ),
            configuredHostLabelProvider = { "ubuntu@100.64.12.34:22" },
            onSetHaptics = {},
            onSetSfx = {},
            onSetSfxVolume = {},
            onSetReducedMotion = {},
            onSetWakeLock = {},
            onSetCustomPlayerName = {},
            onScheduleUploadWork = {},
            onScheduleDownloadWork = {},
            resolveHomeRealPath = { SshResult.Success("/home/ubuntu") },
            nowEpochMsProvider = { 1_750_000_000_000L },
            dispatchers = testDispatchers,
            serverMonitorManager = monitorManager
        )

        try {
            val collectJob = backgroundScope.launch(Dispatchers.Unconfined) {
                vm.uiState.collect {}
            }
            vm.uiState.first { it.isInitialized }

            vm.setSelectedTab(SettingsTab.SERVER)
            vm.uiState.first {
                it.serverMonitor.installState == ServerMonitorInstallState.NOT_INSTALLED &&
                    !it.serverMonitor.isRefreshing
            }

            // Belum terpasang -> polling cepat diabaikan, tidak ada perintah sample ke server.
            vm.pollQuickServerSample()
            assertEquals(0, fakeSshRepo.sampleCount)

            vm.installServerMonitor()
            val installed = vm.uiState.first {
                it.serverMonitor.installState == ServerMonitorInstallState.INSTALLED &&
                    it.serverMonitor.snapshot != null &&
                    !it.serverMonitor.isRefreshing
            }
            assertEquals(1, fakeSshRepo.snapshotCount)
            assertEquals("2.0.0", installed.serverMonitor.expectedVersion)
            assertFalse(installed.serverMonitor.livePollEnabled)
            assertEquals(15.6f, installed.serverMonitor.snapshot?.resources?.agentPeakRamMb ?: 0f, 0.001f)

            // Live 10 dtk: toggle aktif langsung mengambil sampel cepat tanpa scan keamanan baru.
            vm.toggleLivePoll(true)
            val liveState = vm.uiState.first {
                it.serverMonitor.livePollEnabled && it.serverMonitor.snapshot?.history?.size == 2
            }
            val liveSnap = liveState.serverMonitor.snapshot
            assertEquals(1, fakeSshRepo.sampleCount)
            assertEquals(1, fakeSshRepo.snapshotCount)
            assertEquals("vps-prod", liveSnap?.security?.hostname)
            assertEquals(37, liveSnap?.security?.failedLoginAttempts24h)
            assertEquals(14.8f, liveSnap?.resources?.agentPeakRamMb ?: 0f, 0.001f)
            assertEquals(1.5f, liveSnap?.resources?.cpuPercent ?: 0f, 0.001f)
            assertEquals("14:01", liveSnap?.history?.last()?.label)
            assertEquals("tmux", liveSnap?.topRamProcesses?.firstOrNull()?.name)
            assertTrue(fakeSshRepo.executedCommands.any { it.contains("MemoryMax=28M") && it.contains(" sample;") })

            vm.pollQuickServerSample()
            vm.uiState.first { it.serverMonitor.snapshot?.resources?.cpuPercent == 2.5f }
            assertEquals(2, fakeSshRepo.sampleCount)

            vm.toggleLivePoll(false)
            vm.uiState.first { !it.serverMonitor.livePollEnabled }
            assertEquals(2, fakeSshRepo.sampleCount)

            // Riwayat 1 mnt: timer systemd --user diaktifkan lalu dimatikan lewat enable/disable-timer.
            vm.toggleServerHistoryTimer(true)
            val timerOn = vm.uiState.first {
                it.serverMonitor.snapshot?.resources?.timerActive == true && !it.serverMonitor.isTogglingTimer
            }
            assertTrue(fakeSshRepo.timerActive)
            assertTrue(timerOn.serverMonitor.feedbackMessage?.contains("aktif") == true)
            assertNull(timerOn.serverMonitor.errorMessage)
            assertTrue(fakeSshRepo.executedCommands.any { it.endsWith("roxterm-monitor.py\" enable-timer") })

            vm.toggleServerHistoryTimer(false)
            val timerOff = vm.uiState.first {
                it.serverMonitor.snapshot?.resources?.timerActive == false && !it.serverMonitor.isTogglingTimer
            }
            assertFalse(fakeSshRepo.timerActive)
            assertTrue(timerOff.serverMonitor.feedbackMessage?.contains("dimatikan") == true)
            assertTrue(fakeSshRepo.executedCommands.any { it.endsWith("roxterm-monitor.py\" disable-timer") })

            // Hapus agen mematikan live poll dan mengosongkan snapshot.
            vm.toggleLivePoll(true)
            vm.uiState.first { it.serverMonitor.livePollEnabled }
            vm.uninstallServerMonitor()
            val removed = vm.uiState.first {
                it.serverMonitor.installState == ServerMonitorInstallState.NOT_INSTALLED &&
                    it.serverMonitor.snapshot == null
            }
            assertFalse(removed.serverMonitor.livePollEnabled)
            assertFalse(removed.serverMonitor.isTogglingTimer)

            collectJob.cancel()
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class FakeHubServerSshRepository(
        private val expectedSha256: String
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@100.64.12.34:22", 12L))

        val executedCommands = mutableListOf<String>()
        var sftpWriteCount: Int = 0
        var sampleCount: Int = 0
        var snapshotCount: Int = 0
        var timerActive: Boolean = false
        private var installedOnServer: Boolean = false

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            executedCommands += command
            return when {
                command.contains("rm -f --") -> {
                    installedOnServer = false
                    timerActive = false
                    SshResult.Success("")
                }
                command.endsWith(" enable-timer") || command.endsWith(" disable-timer") -> {
                    timerActive = command.endsWith(" enable-timer")
                    SshResult.Success("""{"status":"OK","version":"2.0.0","timerActive":$timerActive}""")
                }
                command.contains(" sample;") -> {
                    sampleCount += 1
                    SshResult.Success(
                        "{\"status\":\"OK\",\"version\":\"2.0.0\",\"cpuCores\":2,\"cpuAvg\":$sampleCount.5," +
                            "\"memUsedMb\":860,\"memTotalMb\":1945,\"netRxBps\":2355.0,\"netTxBps\":466.0," +
                            "\"agentPeakRamMb\":14.8,\"timerActive\":$timerActive," +
                            "\"history\":[{\"ts\":1,\"label\":\"14:00\",\"cpuAvg\":10.0}," +
                            "{\"ts\":2,\"label\":\"14:01\",\"cpuAvg\":$sampleCount.5}]," +
                            "\"topRamProcesses\":[{\"pid\":7,\"name\":\"tmux\",\"rssMb\":40.0,\"memPct\":2.0}]}"
                    )
                }
                command.contains(" version") -> {
                    if (!installedOnServer) {
                        SshResult.Success("__ROXTERM_MONITOR_NOT_INSTALLED__\n")
                    } else {
                        SshResult.Success("""{"status":"OK","version":"2.0.0","sha256":"$expectedSha256"}""")
                    }
                }
                command.contains(" snapshot;") -> {
                    snapshotCount += 1
                    val snapshotJson = "{" +
                        "\"status\":\"OK\",\"version\":\"2.0.0\",\"hostname\":\"vps-prod\"," +
                        "\"serverIp\":\"100.64.12.34\",\"reportDate\":\"20 Dec 2026\"," +
                        "\"reportTime\":\"23.07\",\"uptimeSec\":86400,\"cpuCores\":2," +
                        "\"cpuPercent\":14.0,\"load1\":0.30,\"load5\":0.25,\"load15\":0.20," +
                        "\"memUsedMb\":850,\"memTotalMb\":1945,\"swapUsedMb\":32," +
                        "\"swapTotalMb\":512,\"diskUsedGb\":12.4,\"diskTotalGb\":40.0," +
                        "\"tmuxSessionCount\":2,\"sshClientCount\":1,\"agentPeakRamMb\":15.6," +
                        "\"fail2banStatus\":\"active\"," +
                        "\"failedLoginAttempts24h\":37,\"bannedLast24h\":5,\"currentlyBanned\":2," +
                        "\"totalBanned\":19,\"topAggressiveIps\":[{\"ip\":\"45.148.10.92\"," +
                        "\"attempts\":18}],\"successfulExternalLogins\":[{\"ip\":\"100.64.12.34\"," +
                        "\"user\":\"ubuntu\",\"count\":1}],\"permissionNote\":\"\"}"
                    SshResult.Success(snapshotJson)
                }
                else -> SshResult.Success("")
            }
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
            return SshResult.Success(
                object : SftpBrowseChannel {
                    override suspend fun canonicalize(remotePath: String): SshResult<String> {
                        return SshResult.Success("/home/ubuntu")
                    }

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        return SshResult.Success(null)
                    }

                    override suspend fun mkdirWithPermissions(
                        remotePath: String,
                        permissionsMode: Int
                    ): SshResult<Unit> = SshResult.Success(Unit)

                    override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                        return SshResult.Success(emptyList())
                    }

                    override suspend fun writeScriptFileWithPermissions(
                        remoteDirChain: List<String>,
                        remoteFilePath: String,
                        contentBytes: ByteArray,
                        dirPermissions: Int,
                        filePermissions: Int
                    ): SshResult<Unit> {
                        sftpWriteCount += 1
                        installedOnServer = true
                        return SshResult.Success(Unit)
                    }

                    override fun close() = Unit
                }
            )
        }
    }
}
