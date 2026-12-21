package com.roxymayford.roxterm.ui.settings.hub

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.audio.RoxSoundController
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.power.PowerShaderConstraint
import com.roxymayford.roxterm.core.power.PowerShaderPolicy
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesSnapshot
import com.roxymayford.roxterm.data.monitor.ServerMonitorScriptManager
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.ExportPreferencesState
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.ServerMonitorInstallState
import com.roxymayford.roxterm.domain.model.ServerMonitorUiState
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.UploadPreferencesState
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.domain.model.WorldSeasonCalendar
import com.roxymayford.roxterm.ui.world.PlayerNamePolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Snapshot state immutable lengkap untuk layar terpusat **Pengaturan Hub** (`settings_hub`).
 */
@Immutable
data class SettingsHubUiState(
    val isInitialized: Boolean = false,
    val worldPrefs: WorldPreferencesSnapshot = WorldPreferencesSnapshot(),
    val effectiveHdShaderLevel: HdShaderLevel = HdShaderLevel.DEFAULT,
    val powerDowngradeReason: PowerDowngradeReason? = null,
    val activeSeason: WorldSeason = WorldSeason.DEFAULT,
    val seasonRemainingDays: Int = WorldSeasonCalendar.SEASON_DURATION_DAYS,
    val hapticsEnabled: Boolean = true,
    val sfxEnabled: Boolean = true,
    val sfxVolumePercent: Int = RoxSoundController.DEFAULT_VOLUME_PERCENT,
    val reducedMotionEnabled: Boolean = false,
    val wakeLockEnabled: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = true,
    val customPlayerName: String = "",
    val effectivePlayerDisplayName: String = PlayerNamePolicy.DEFAULT_FALLBACK_NAME,
    val uploadPreferences: UploadPreferencesState = UploadPreferencesState(),
    val exportPreferences: ExportPreferencesState = ExportPreferencesState(),
    val exportAllowlistFeedback: String? = null,
    val selectedTab: SettingsTab = SettingsTab.GRAFIK,
    val serverMonitor: ServerMonitorUiState = ServerMonitorUiState()
)

private data class AudioAndControlSettingsBundle(
    val hapticsEnabled: Boolean,
    val sfxEnabled: Boolean,
    val sfxVolumePercent: Int,
    val reducedMotionEnabled: Boolean,
    val wakeLockEnabled: Boolean
)

private data class SystemAndIdentityBundle(
    val isIgnoringBatteryOptimizations: Boolean,
    val customPlayerName: String,
    val effectivePlayerDisplayName: String,
    val exportAllowlistFeedback: String?,
    val selectedTabOverride: SettingsTab?
)

/**
 * ViewModel layar **Pengaturan Hub** yang menyatukan seluruh preferensi dunia/grafik, suara, kontrol,
 * upload/outbox file, serta sistem daya dari DataStore & controller aplikasi.
 */
class SettingsHubViewModel(
    private val worldPreferencesDataStore: WorldPreferencesDataStore,
    private val uploadPreferencesDataStore: UploadPreferencesDataStore,
    private val exportPreferencesDataStore: ExportPreferencesDataStore,
    powerConstraintFlow: Flow<PowerShaderConstraint>,
    hapticsEnabledFlow: StateFlow<Boolean>,
    sfxEnabledFlow: StateFlow<Boolean>,
    sfxVolumePercentFlow: StateFlow<Int>,
    reducedMotionEnabledFlow: StateFlow<Boolean>,
    wakeLockEnabledFlow: StateFlow<Boolean>,
    isIgnoringBatteryOptimizationsFlow: StateFlow<Boolean>,
    customPlayerNameFlow: StateFlow<String>,
    private val connectionStateFlow: StateFlow<ConnectionState>,
    private val configuredHostLabelProvider: suspend () -> String?,
    private val onSetHaptics: (Boolean) -> Unit,
    private val onSetSfx: (Boolean) -> Unit,
    private val onSetSfxVolume: (Int) -> Unit,
    private val onSetReducedMotion: (Boolean) -> Unit,
    private val onSetWakeLock: (Boolean) -> Unit,
    private val onSetCustomPlayerName: (String) -> Unit,
    private val onScheduleUploadWork: suspend () -> Unit,
    private val onScheduleDownloadWork: suspend () -> Unit,
    private val resolveHomeRealPath: suspend () -> SshResult<String>,
    private val nowEpochMsProvider: () -> Long = { System.currentTimeMillis() },
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val serverMonitorManager: ServerMonitorScriptManager? = null
) : ViewModel() {

    private val _exportAllowlistFeedback = MutableStateFlow<String?>(null)
    private val _selectedTabOverride = MutableStateFlow<SettingsTab?>(null)
    private val _serverMonitorState = MutableStateFlow(ServerMonitorUiState())
    private var serverMonitorJob: Job? = null
    private var livePollJob: Job? = null
    private var timerToggleJob: Job? = null

    private val audioAndControlBundleFlow: Flow<AudioAndControlSettingsBundle> = combine(
        hapticsEnabledFlow,
        sfxEnabledFlow,
        sfxVolumePercentFlow,
        reducedMotionEnabledFlow,
        wakeLockEnabledFlow
    ) { haptics, sfx, volume, reducedMotion, wakeLock ->
        AudioAndControlSettingsBundle(
            hapticsEnabled = haptics,
            sfxEnabled = sfx,
            sfxVolumePercent = volume,
            reducedMotionEnabled = reducedMotion,
            wakeLockEnabled = wakeLock
        )
    }

    private val effectivePlayerDisplayFlow: Flow<String> = combine(
        customPlayerNameFlow,
        connectionStateFlow
    ) { customName, connState ->
        val draftHostLabel = runCatching { configuredHostLabelProvider() }.getOrNull()
        PlayerNamePolicy.resolveDisplayName(
            customName = customName,
            connectionState = connState,
            configuredHostLabel = draftHostLabel
        )
    }

    private val systemAndIdentityBundleFlow: Flow<SystemAndIdentityBundle> = combine(
        isIgnoringBatteryOptimizationsFlow,
        customPlayerNameFlow,
        effectivePlayerDisplayFlow,
        _exportAllowlistFeedback,
        _selectedTabOverride
    ) { ignoringBattery, customName, effectiveName, allowlistFeedback, tabOverride ->
        SystemAndIdentityBundle(
            isIgnoringBatteryOptimizations = ignoringBattery,
            customPlayerName = customName,
            effectivePlayerDisplayName = effectiveName,
            exportAllowlistFeedback = allowlistFeedback,
            selectedTabOverride = tabOverride
        )
    }

    private val coreDataStoresFlow: Flow<Triple<WorldPreferencesSnapshot, UploadPreferencesState, ExportPreferencesState>> =
        combine(
            worldPreferencesDataStore.preferencesFlow,
            uploadPreferencesDataStore.preferencesFlow,
            exportPreferencesDataStore.preferencesFlow
        ) { worldPrefs, uploadPrefs, exportPrefs ->
            Triple(worldPrefs, uploadPrefs, exportPrefs)
        }

    private val serverMonitorBundleFlow: Flow<ServerMonitorUiState> = combine(
        _serverMonitorState,
        connectionStateFlow
    ) { monitorState, connState ->
        monitorState.copy(isConnected = connState is ConnectionState.Connected)
    }

    /** Aliran state UI tunggal yang reaktif dan siap dikoleksi memakai `collectAsStateWithLifecycle()`. */
    val uiState: StateFlow<SettingsHubUiState> = combine(
        coreDataStoresFlow,
        powerConstraintFlow,
        audioAndControlBundleFlow,
        systemAndIdentityBundleFlow,
        serverMonitorBundleFlow
    ) { (worldPrefs, uploadPrefs, exportPrefs), powerConstraint, audioControl, sysIdentity, monitorState ->
        val nowMs = nowEpochMsProvider()
        val anchor = if (worldPrefs.seasonAnchorEpochMs > 0L) worldPrefs.seasonAnchorEpochMs else nowMs
        val seasonStatus = WorldSeasonCalendar.resolveStatus(
            nowEpochMs = nowMs,
            anchorEpochMs = anchor,
            overrideMode = worldPrefs.seasonOverrideMode
        )
        val effectiveShader = PowerShaderPolicy.resolveEffectiveLevel(
            requestedLevel = worldPrefs.hdShaderLevel,
            constraint = powerConstraint
        )
        val downgradeReason = powerConstraint.reason.takeIf { effectiveShader != worldPrefs.hdShaderLevel }
        val activeTab = sysIdentity.selectedTabOverride
            ?: SettingsTab.fromStoredName(worldPrefs.settingsLastTab)

        SettingsHubUiState(
            isInitialized = true,
            worldPrefs = worldPrefs,
            effectiveHdShaderLevel = effectiveShader,
            powerDowngradeReason = downgradeReason,
            activeSeason = seasonStatus.activeSeason,
            seasonRemainingDays = seasonStatus.remainingDays,
            hapticsEnabled = audioControl.hapticsEnabled,
            sfxEnabled = audioControl.sfxEnabled,
            sfxVolumePercent = audioControl.sfxVolumePercent,
            reducedMotionEnabled = audioControl.reducedMotionEnabled,
            wakeLockEnabled = audioControl.wakeLockEnabled,
            isIgnoringBatteryOptimizations = sysIdentity.isIgnoringBatteryOptimizations,
            customPlayerName = sysIdentity.customPlayerName,
            effectivePlayerDisplayName = sysIdentity.effectivePlayerDisplayName,
            uploadPreferences = uploadPrefs,
            exportPreferences = exportPrefs,
            exportAllowlistFeedback = sysIdentity.exportAllowlistFeedback,
            selectedTab = activeTab,
            serverMonitor = monitorState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsHubUiState()
    )

    init {
        viewModelScope.launch(dispatchers.io) {
            val current = worldPreferencesDataStore.preferencesFlow.first()
            if (current.seasonAnchorEpochMs <= 0L) {
                worldPreferencesDataStore.ensureSeasonAnchorInitialized(nowEpochMsProvider())
            }
            if (SettingsTab.fromStoredName(current.settingsLastTab) == SettingsTab.SERVER &&
                isSshConnected() &&
                _serverMonitorState.value.installState == ServerMonitorInstallState.UNKNOWN
            ) {
                checkServerMonitorStatus()
            }
        }
        viewModelScope.launch(dispatchers.io) {
            connectionStateFlow
                .map { it is ConnectionState.Connected }
                .distinctUntilChanged()
                .collect { connected ->
                    if (connected) {
                        val activeTab = _selectedTabOverride.value
                            ?: SettingsTab.fromStoredName(
                                worldPreferencesDataStore.preferencesFlow.first().settingsLastTab
                            )
                        val state = _serverMonitorState.value.installState
                        if (activeTab == SettingsTab.SERVER &&
                            (state == ServerMonitorInstallState.UNKNOWN ||
                                state == ServerMonitorInstallState.ERROR)
                        ) {
                            checkServerMonitorStatus()
                        }
                    } else {
                        livePollJob?.cancel()
                        timerToggleJob?.cancel()
                        _serverMonitorState.update {
                            it.copy(isRefreshing = false, isTogglingTimer = false)
                        }
                    }
                }
        }
    }

    private fun isSshConnected(): Boolean = connectionStateFlow.value is ConnectionState.Connected

    /** Memilih tab aktif dan menyimpannya ke DataStore agar diingat saat halaman dibuka kembali. */
    fun setSelectedTab(tab: SettingsTab) {
        _selectedTabOverride.value = tab
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setSettingsLastTab(tab.storageName)
        }
        if (tab == SettingsTab.SERVER && isSshConnected()) {
            val state = _serverMonitorState.value.installState
            if (state == ServerMonitorInstallState.UNKNOWN || state == ServerMonitorInstallState.ERROR) {
                checkServerMonitorStatus()
            } else if (state == ServerMonitorInstallState.INSTALLED &&
                _serverMonitorState.value.snapshot == null &&
                !_serverMonitorState.value.isRefreshing
            ) {
                refreshServerMonitor()
            }
        }
    }

    /**
     * Memeriksa apakah skrip monitor terpasang & cocok versinya tanpa melakukan pemasangan otomatis.
     * Bila sudah terpasang (`INSTALLED`), langsung memuat snapshot awal.
     */
    fun checkServerMonitorStatus() {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) {
            _serverMonitorState.update {
                it.copy(
                    isRefreshing = false,
                    errorMessage = "Hubungkan SSH terlebih dahulu untuk memeriksa monitor server."
                )
            }
            return
        }
        val currentState = _serverMonitorState.value.installState
        if (currentState == ServerMonitorInstallState.INSTALLING ||
            currentState == ServerMonitorInstallState.UNINSTALLING
        ) {
            return
        }
        serverMonitorJob?.cancel()
        livePollJob?.cancel()
        serverMonitorJob = viewModelScope.launch(dispatchers.io) {
            _serverMonitorState.update {
                it.copy(
                    isRefreshing = true,
                    feedbackMessage = null,
                    errorMessage = null
                )
            }
            when (val statusRes = manager.checkStatus()) {
                is SshResult.Failure -> {
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.ERROR,
                            isRefreshing = false,
                            errorMessage = statusRes.message
                        )
                    }
                }
                is SshResult.Success -> {
                    val info = statusRes.data
                    _serverMonitorState.update {
                        it.copy(
                            installState = info.state,
                            installedVersion = info.installedVersion,
                            expectedVersion = info.expectedVersion,
                            errorMessage = null
                        )
                    }
                    if (info.state == ServerMonitorInstallState.INSTALLED) {
                        when (val snapRes = manager.fetchSnapshot()) {
                            is SshResult.Success -> {
                                _serverMonitorState.update {
                                    it.copy(
                                        isRefreshing = false,
                                        snapshot = snapRes.data,
                                        errorMessage = null
                                    )
                                }
                            }
                            is SshResult.Failure -> {
                                _serverMonitorState.update {
                                    it.copy(
                                        isRefreshing = false,
                                        errorMessage = snapRes.message
                                    )
                                }
                            }
                        }
                    } else {
                        _serverMonitorState.update {
                            it.copy(
                                isRefreshing = false,
                                snapshot = if (info.state == ServerMonitorInstallState.NOT_INSTALLED) {
                                    null
                                } else {
                                    it.snapshot
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    /** Memasang atau memperbarui skrip monitor ke server secara eksplisit lalu mengambil snapshot perdana. */
    fun installServerMonitor() {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) {
            _serverMonitorState.update {
                it.copy(errorMessage = "Hubungkan SSH terlebih dahulu untuk memasang skrip monitor.")
            }
            return
        }
        val currentState = _serverMonitorState.value.installState
        if (currentState == ServerMonitorInstallState.INSTALLING ||
            currentState == ServerMonitorInstallState.UNINSTALLING
        ) {
            return
        }
        serverMonitorJob?.cancel()
        livePollJob?.cancel()
        serverMonitorJob = viewModelScope.launch(dispatchers.io) {
            _serverMonitorState.update {
                it.copy(
                    installState = ServerMonitorInstallState.INSTALLING,
                    isRefreshing = true,
                    feedbackMessage = null,
                    errorMessage = null
                )
            }
            when (val installRes = manager.installOrUpdateScript()) {
                is SshResult.Failure -> {
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.ERROR,
                            isRefreshing = false,
                            errorMessage = installRes.message
                        )
                    }
                }
                is SshResult.Success -> {
                    val installedVer = installRes.data
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.INSTALLED,
                            installedVersion = installedVer,
                            feedbackMessage = "Skrip monitor v$installedVer terpasang di ~/.local/lib/roxterm/.",
                            errorMessage = null
                        )
                    }
                    when (val snapRes = manager.fetchSnapshot()) {
                        is SshResult.Success -> {
                            _serverMonitorState.update {
                                it.copy(
                                    isRefreshing = false,
                                    snapshot = snapRes.data,
                                    errorMessage = null
                                )
                            }
                        }
                        is SshResult.Failure -> {
                            _serverMonitorState.update {
                                it.copy(
                                    isRefreshing = false,
                                    errorMessage = snapRes.message
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Memuat ulang snapshot keamanan 24 jam dan metrik sumber daya server secara on-demand. */
    fun refreshServerMonitor() {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) {
            _serverMonitorState.update {
                it.copy(
                    isRefreshing = false,
                    errorMessage = "Hubungkan SSH terlebih dahulu untuk memuat ulang data server."
                )
            }
            return
        }
        val currentState = _serverMonitorState.value.installState
        if (currentState == ServerMonitorInstallState.INSTALLING ||
            currentState == ServerMonitorInstallState.UNINSTALLING
        ) {
            return
        }
        serverMonitorJob?.cancel()
        livePollJob?.cancel()
        serverMonitorJob = viewModelScope.launch(dispatchers.io) {
            _serverMonitorState.update {
                it.copy(
                    isRefreshing = true,
                    feedbackMessage = null,
                    errorMessage = null
                )
            }
            when (val snapRes = manager.fetchSnapshot()) {
                is SshResult.Success -> {
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.INSTALLED,
                            isRefreshing = false,
                            snapshot = snapRes.data,
                            feedbackMessage = "Snapshot keamanan & server diperbarui.",
                            errorMessage = null
                        )
                    }
                }
                is SshResult.Failure -> {
                    _serverMonitorState.update {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = snapRes.message
                        )
                    }
                }
            }
        }
    }

    /** Menghapus skrip monitor dari server dan mengosongkan snapshot di UI. */
    fun uninstallServerMonitor() {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) {
            _serverMonitorState.update {
                it.copy(errorMessage = "Hubungkan SSH terlebih dahulu untuk menghapus skrip monitor.")
            }
            return
        }
        val currentState = _serverMonitorState.value.installState
        if (currentState == ServerMonitorInstallState.INSTALLING ||
            currentState == ServerMonitorInstallState.UNINSTALLING
        ) {
            return
        }
        serverMonitorJob?.cancel()
        livePollJob?.cancel()
        serverMonitorJob = viewModelScope.launch(dispatchers.io) {
            _serverMonitorState.update {
                it.copy(
                    installState = ServerMonitorInstallState.UNINSTALLING,
                    isRefreshing = true,
                    feedbackMessage = null,
                    errorMessage = null
                )
            }
            when (val uninstallRes = manager.uninstallScript()) {
                is SshResult.Success -> {
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.NOT_INSTALLED,
                            installedVersion = "",
                            isRefreshing = false,
                            livePollEnabled = false,
                            isTogglingTimer = false,
                            snapshot = null,
                            feedbackMessage = "Skrip monitor dihapus dari server.",
                            errorMessage = null
                        )
                    }
                }
                is SshResult.Failure -> {
                    _serverMonitorState.update {
                        it.copy(
                            installState = ServerMonitorInstallState.ERROR,
                            isRefreshing = false,
                            errorMessage = uninstallRes.message
                        )
                    }
                }
            }
        }
    }

    /** Mengubah sensor/tampilan alamat IP server pada kartu ringkasan keamanan 24 jam. */
    fun toggleMaskServerIp() {
        _serverMonitorState.update { it.copy(maskServerIp = !it.maskServerIp) }
    }

    /** Mengaktifkan atau menonaktifkan polling cepat `Live 10 dtk` saat tab Server aktif. */
    fun toggleLivePoll(enabled: Boolean) {
        _serverMonitorState.update {
            it.copy(
                livePollEnabled = enabled,
                errorMessage = if (enabled) null else it.errorMessage
            )
        }
        if (!enabled) {
            livePollJob?.cancel()
        } else if (isSshConnected() &&
            _serverMonitorState.value.installState == ServerMonitorInstallState.INSTALLED
        ) {
            pollQuickServerSample()
        }
    }

    /** Mengambil sampel cepat metrik server (`sample`, tanpa scan log auth) untuk pembaruan grafik live. */
    fun pollQuickServerSample() {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) return
        val current = _serverMonitorState.value
        if (current.installState != ServerMonitorInstallState.INSTALLED) return
        if (serverMonitorJob?.isActive == true ||
            livePollJob?.isActive == true ||
            timerToggleJob?.isActive == true
        ) {
            return
        }
        livePollJob = viewModelScope.launch(dispatchers.io) {
            val previousSecurity = _serverMonitorState.value.snapshot?.security
            when (val snapRes = manager.fetchQuickSample(previousSecurity = previousSecurity)) {
                is SshResult.Success -> {
                    _serverMonitorState.update { state ->
                        if (state.installState == ServerMonitorInstallState.INSTALLED) {
                            state.copy(
                                snapshot = snapRes.data,
                                errorMessage = null
                            )
                        } else {
                            state
                        }
                    }
                }
                is SshResult.Failure -> {
                    _serverMonitorState.update { it.copy(errorMessage = snapRes.message) }
                }
            }
        }
    }

    /** Mengaktifkan atau menonaktifkan timer `systemd --user` 60 detik (`MemoryMax=28M`) di server. */
    fun toggleServerHistoryTimer(enabled: Boolean) {
        val manager = serverMonitorManager ?: return
        if (!isSshConnected()) {
            _serverMonitorState.update {
                it.copy(errorMessage = "Hubungkan SSH terlebih dahulu untuk mengatur timer riwayat server.")
            }
            return
        }
        val current = _serverMonitorState.value
        if (current.installState == ServerMonitorInstallState.INSTALLING ||
            current.installState == ServerMonitorInstallState.UNINSTALLING ||
            current.isTogglingTimer
        ) {
            return
        }
        timerToggleJob?.cancel()
        timerToggleJob = viewModelScope.launch(dispatchers.io) {
            _serverMonitorState.update {
                it.copy(
                    isTogglingTimer = true,
                    feedbackMessage = null,
                    errorMessage = null
                )
            }
            when (val res = manager.setHistoryTimerEnabled(enabled)) {
                is SshResult.Failure -> {
                    _serverMonitorState.update {
                        it.copy(
                            isTogglingTimer = false,
                            errorMessage = res.message
                        )
                    }
                }
                is SshResult.Success -> {
                    val active = res.data
                    val msg = when {
                        enabled && active ->
                            "Timer riwayat 1 mnt aktif (MemoryMax=28M, 0 MB idle)."
                        enabled && !active ->
                            "Systemd user tidak tersedia di server; gunakan Live 10 dtk saat tab dibuka."
                        else ->
                            "Timer riwayat 1 mnt dimatikan (0 MB di server)."
                    }
                    _serverMonitorState.update { state ->
                        val updatedSnapshot = state.snapshot?.let { snap ->
                            snap.copy(resources = snap.resources.copy(timerActive = active))
                        }
                        state.copy(
                            isTogglingTimer = false,
                            snapshot = updatedSnapshot,
                            feedbackMessage = msg,
                            errorMessage = null
                        )
                    }
                }
            }
        }
    }

    /** Mengubah tingkat HD Shader secara langsung (`Off .. Max`). */
    fun setHdShaderLevel(level: HdShaderLevel) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setHdShaderLevel(level)
        }
    }

    /** Mengubah mode musim (`Auto / Semi / Kemarau / Gugur / Salju`). */
    fun setSeasonOverrideMode(mode: SeasonOverrideMode) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setSeasonOverrideMode(mode)
        }
    }

    /** Mengubah mode cuaca dinamis (`Auto / Cerah / Hujan atau Badai`). */
    fun setWeatherOverrideMode(mode: WeatherOverrideMode) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setWeatherOverrideMode(mode)
        }
    }

    /** Mengaktifkan atau mematikan efek Post-FX sinematik (grain & chromatic aberration). */
    fun setCinematicPostFxEnabled(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setCinematicPostFxEnabled(enabled)
        }
    }

    /** Mengatur mode aksesibilitas Kurangi Kilat. */
    fun setReduceFlashing(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setReduceFlashing(enabled)
        }
    }

    /** Mengatur mode aksesibilitas Kurangi Goyang Kamera. */
    fun setReduceCameraShake(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setReduceCameraShake(enabled)
        }
    }

    /** Menukar posisi D-Pad ke sisi kanan dan tombol aksi ke kiri untuk pengguna kidal. */
    fun setLeftHandedDpad(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setLeftHandedDpad(enabled)
        }
    }

    /** Mengatur apakah header atas dunia disembunyikan secara default saat membuka layar Dunia. */
    fun setWorldHeaderHiddenByDefault(hidden: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setWorldHeaderHiddenByDefault(hidden)
        }
    }

    /** Mengatur apakah kotak Inventory dunia tersembunyi menjadi tab panah ▲ secara default. */
    fun setWorldInventoryHiddenByDefault(hidden: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            worldPreferencesDataStore.setWorldInventoryHiddenByDefault(hidden)
        }
    }

    /** Mengubah toggle umpan balik haptik. */
    fun setHapticsEnabled(enabled: Boolean) {
        onSetHaptics(enabled)
    }

    /** Mengubah toggle efek suara (SFX). */
    fun setSfxEnabled(enabled: Boolean) {
        onSetSfx(enabled)
    }

    /** Mengubah persentase volume SFX (`0..100`). */
    fun setSfxVolumePercent(percent: Int) {
        onSetSfxVolume(percent)
    }

    /** Mengubah preferensi kurangi animasi transisi & latar login. */
    fun setReducedMotionEnabled(enabled: Boolean) {
        onSetReducedMotion(enabled)
    }

    /** Mengubah toggle CPU WakeLock saat layar mati. */
    fun setWakeLockEnabled(enabled: Boolean) {
        onSetWakeLock(enabled)
    }

    /** Menyimpan nama tampilan kustom player (string kosong kembali ke mode otomatis). */
    fun setCustomPlayerName(name: String) {
        onSetCustomPlayerName(name)
    }

    /** Memperbarui default global upload dan menjadwalkan ulang WorkManager bila kebijakan jaringan berubah. */
    fun updateUploadDefaults(
        defaultPreset: AgentUploadPreset? = null,
        defaultAutoEnter: Boolean? = null,
        networkPolicy: UploadNetworkPolicy? = null
    ) {
        viewModelScope.launch(dispatchers.io) {
            uploadPreferencesDataStore.updateGlobalDefaults(
                defaultPreset = defaultPreset,
                defaultAutoEnter = defaultAutoEnter,
                networkPolicy = networkPolicy
            )
            if (networkPolicy != null) {
                onScheduleUploadWork()
            }
        }
    }

    /** Mengaktifkan/mematikan pengecilan foto 1568 px sebelum diunggah. */
    fun setUploadResizeImages1568(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            uploadPreferencesDataStore.updateGlobalDefaults(resizeImages1568 = enabled)
        }
    }

    /** Mengaktifkan/mematikan penghapusan metadata EXIF & GPS pada foto upload. */
    fun setUploadStripExifAndGps(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            uploadPreferencesDataStore.updateGlobalDefaults(stripExifAndGps = enabled)
        }
    }

    /** Mengatur tampilan file tersembunyi di Outbox. */
    fun setExportShowHidden(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(showHiddenFiles = enabled)
        }
    }

    /** Mengatur penyegaran otomatis Outbox setiap 30 detik. */
    fun setExportAutoRefresh(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(autoRefreshEnabled = enabled)
        }
    }

    /** Mengatur konfirmasi ekstra untuk file sensitif & berisiko saat dibuka dari Outbox. */
    fun setExportWarnSensitive(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(warnSensitiveAndRisky = enabled)
        }
    }

    /** Mengatur verifikasi checksum SHA-256 setelah unduhan Outbox selesai. */
    fun setExportVerifySha256(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(verifySha256 = enabled)
        }
    }

    /** Mengatur penyimpanan unduhan per subfolder nama agen. */
    fun setExportSavePerAgent(enabled: Boolean) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(savePerAgentSubfolder = enabled)
        }
    }

    /** Memperbarui kebijakan jaringan unduhan Outbox dan menjadwalkan ulang antrean. */
    fun setExportNetworkPolicy(policy: DownloadNetworkPolicy) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.updatePreferences(networkPolicy = policy)
            onScheduleDownloadWork()
        }
    }

    /** Memvalidasi path terhadap `$HOME` via SSH lalu menambahkannya ke allowlist Outbox read-only. */
    fun addExportAllowlistRoot(rawInput: String) {
        viewModelScope.launch(dispatchers.io) {
            when (val homeRes = resolveHomeRealPath()) {
                is SshResult.Failure -> {
                    _exportAllowlistFeedback.value = "Hubungkan SSH dahulu untuk memvalidasi \$HOME."
                }
                is SshResult.Success -> {
                    exportPreferencesDataStore
                        .addAllowedProjectRoot(rawInput, homeRes.data)
                        .onSuccess { added ->
                            _exportAllowlistFeedback.value = "Allowlist ditambahkan: $added"
                        }
                        .onFailure { err ->
                            _exportAllowlistFeedback.value = err.message ?: "Path allowlist ditolak."
                        }
                }
            }
        }
    }

    /** Menghapus satu folder proyek dari daftar allowlist Outbox. */
    fun removeExportAllowlistRoot(path: String) {
        viewModelScope.launch(dispatchers.io) {
            exportPreferencesDataStore.removeAllowedProjectRoot(path)
            _exportAllowlistFeedback.value = "Allowlist dihapus: $path"
        }
    }

    companion object {
        fun provideFactory(
            worldPreferencesDataStore: WorldPreferencesDataStore,
            uploadPreferencesDataStore: UploadPreferencesDataStore,
            exportPreferencesDataStore: ExportPreferencesDataStore,
            powerConstraintFlow: Flow<PowerShaderConstraint>,
            hapticsEnabledFlow: StateFlow<Boolean>,
            sfxEnabledFlow: StateFlow<Boolean>,
            sfxVolumePercentFlow: StateFlow<Int>,
            reducedMotionEnabledFlow: StateFlow<Boolean>,
            wakeLockEnabledFlow: StateFlow<Boolean>,
            isIgnoringBatteryOptimizationsFlow: StateFlow<Boolean>,
            customPlayerNameFlow: StateFlow<String>,
            connectionStateFlow: StateFlow<ConnectionState>,
            configuredHostLabelProvider: suspend () -> String?,
            onSetHaptics: (Boolean) -> Unit,
            onSetSfx: (Boolean) -> Unit,
            onSetSfxVolume: (Int) -> Unit,
            onSetReducedMotion: (Boolean) -> Unit,
            onSetWakeLock: (Boolean) -> Unit,
            onSetCustomPlayerName: (String) -> Unit,
            onScheduleUploadWork: suspend () -> Unit,
            onScheduleDownloadWork: suspend () -> Unit,
            resolveHomeRealPath: suspend () -> SshResult<String>,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            serverMonitorManager: ServerMonitorScriptManager? = null
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsHubViewModel(
                    worldPreferencesDataStore = worldPreferencesDataStore,
                    uploadPreferencesDataStore = uploadPreferencesDataStore,
                    exportPreferencesDataStore = exportPreferencesDataStore,
                    powerConstraintFlow = powerConstraintFlow,
                    hapticsEnabledFlow = hapticsEnabledFlow,
                    sfxEnabledFlow = sfxEnabledFlow,
                    sfxVolumePercentFlow = sfxVolumePercentFlow,
                    reducedMotionEnabledFlow = reducedMotionEnabledFlow,
                    wakeLockEnabledFlow = wakeLockEnabledFlow,
                    isIgnoringBatteryOptimizationsFlow = isIgnoringBatteryOptimizationsFlow,
                    customPlayerNameFlow = customPlayerNameFlow,
                    connectionStateFlow = connectionStateFlow,
                    configuredHostLabelProvider = configuredHostLabelProvider,
                    onSetHaptics = onSetHaptics,
                    onSetSfx = onSetSfx,
                    onSetSfxVolume = onSetSfxVolume,
                    onSetReducedMotion = onSetReducedMotion,
                    onSetWakeLock = onSetWakeLock,
                    onSetCustomPlayerName = onSetCustomPlayerName,
                    onScheduleUploadWork = onScheduleUploadWork,
                    onScheduleDownloadWork = onScheduleDownloadWork,
                    resolveHomeRealPath = resolveHomeRealPath,
                    dispatchers = dispatchers,
                    serverMonitorManager = serverMonitorManager
                ) as T
            }
        }
    }
}
