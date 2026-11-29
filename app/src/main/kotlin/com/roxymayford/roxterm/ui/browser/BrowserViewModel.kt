package com.roxymayford.roxterm.ui.browser

import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ListeningPortScanner
import com.roxymayford.roxterm.data.ssh.PortForwardManager
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.TunnelInfo
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * ViewModel tingkat host navigasi untuk fitur Browser Localhost via SSH tunnel.
 * Diletakkan di cakupan `RoxTermNavHost` agar daftar tab, tunnel aktif, log konsol JS,
 * dan `WebView.saveState` tetap bertahan saat pengguna bolak-balik ke Terminal atau Dunia 2D.
 */
class BrowserViewModel(
    private val portForwardManager: PortForwardManager,
    private val listeningPortScanner: ListeningPortScanner,
    private val sshRepository: SshRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _effects = Channel<BrowserUiEffect>(Channel.BUFFERED)
    val effects: Flow<BrowserUiEffect> = _effects.receiveAsFlow()

    private val savedWebViewStates = LinkedHashMap<String, Bundle>()
    private val nextConsoleLogId = AtomicLong(1L)
    private val nextNonce = AtomicLong(1L)

    init {
        observeConnectionAndTunnels()
    }

    private fun observeConnectionAndTunnels() {
        viewModelScope.launch(dispatchers.main) {
            combine(
                sshRepository.connectionState,
                connectionStateMachine.state
            ) { repoState, machineState ->
                when {
                    repoState is ConnectionState.Connected -> repoState
                    machineState !is ConnectionState.Disconnected -> machineState
                    else -> repoState
                }
            }.collect { effective ->
                _uiState.update { it.copy(connectionState = effective) }
            }
        }

        viewModelScope.launch(dispatchers.main) {
            portForwardManager.tunnels.collect { activeTunnels ->
                syncTunnelsIntoTabs(activeTunnels)
            }
        }
    }

    private fun syncTunnelsIntoTabs(activeTunnels: List<TunnelInfo>) {
        val byPort = activeTunnels.associateBy { it.remotePort }
        val tabsToReload = mutableListOf<String>()

        _uiState.update { state ->
            if (state.tabs.isEmpty()) {
                return@update state
            }
            var updatedAddressInput = state.addressInput
            val updatedTabs = state.tabs.map { tab ->
                val tunnel = byPort[tab.remotePort]
                if (tunnel == null) {
                    if (tab.tunnelStatus == TunnelStatus.ACTIVE &&
                        state.connectionState !is ConnectionState.Connected
                    ) {
                        tab.copy(tunnelStatus = TunnelStatus.RECONNECTING)
                    } else {
                        tab
                    }
                } else {
                    val becameActiveAgain = tab.tunnelStatus != TunnelStatus.ACTIVE &&
                        tunnel.status == TunnelStatus.ACTIVE
                    val localPortChanged = tab.localPort != null && tab.localPort != tunnel.localPort
                    if (becameActiveAgain || localPortChanged) {
                        val currentTarget = BrowserUrlNormalizer.extractLocalTarget(
                            tab.currentUrl.ifBlank { tab.requestedUrl }
                        )
                        val refreshedPath = currentTarget?.pathAndQuery ?: "/"
                        val refreshedUrl = BrowserUrlNormalizer.buildLocalUrl(
                            localPort = tunnel.localPort,
                            pathAndQuery = refreshedPath,
                            useHttps = tab.useHttps
                        )
                        savedWebViewStates.remove(tab.tabId)
                        tabsToReload.add(tab.tabId)
                        if (state.activeTabId == tab.tabId) {
                            updatedAddressInput = BrowserUrlNormalizer.formatDisplayAddress(
                                actualUrl = refreshedUrl,
                                localPort = tunnel.localPort,
                                remotePort = tab.remotePort
                            )
                        }
                        tab.copy(
                            localPort = tunnel.localPort,
                            tunnelStatus = tunnel.status,
                            requestedUrl = refreshedUrl,
                            currentUrl = refreshedUrl,
                            loadNonce = nextNonce.incrementAndGet(),
                            errorBanner = null
                        )
                    } else {
                        tab.copy(
                            localPort = tunnel.localPort,
                            tunnelStatus = tunnel.status,
                            errorBanner = if (tunnel.status == TunnelStatus.ERROR) {
                                tunnel.errorMessage ?: "Tunnel port ${tab.remotePort} bermasalah."
                            } else {
                                tab.errorBanner
                            }
                        )
                    }
                }
            }
            state.copy(tabs = updatedTabs, addressInput = updatedAddressInput)
        }

        for (tabId in tabsToReload) {
            _effects.trySend(BrowserUiEffect.ReloadTab(tabId))
        }
    }

    /**
     * Memindai port TCP `LISTEN` di server remote menggunakan `ListeningPortScanner`.
     */
    fun refreshDetectedPorts() {
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(
                    isScanningPorts = false,
                    scanError = "Hubungkan SSH terlebih dahulu untuk memindai port server."
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningPorts = true, scanError = null) }
            when (val result = listeningPortScanner.scan()) {
                is SshResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isScanningPorts = false,
                            detectedPorts = result.data,
                            scanError = null
                        )
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isScanningPorts = false,
                            scanError = result.message
                        )
                    }
                }
            }
        }
    }

    /**
     * Membuka port server baru pada tab baru dan menyambungkan tunnel SSH local port forwarding.
     */
    fun openPortInNewTab(
        remotePort: Int,
        pathAndQuery: String = "/",
        useHttps: Boolean = false
    ) {
        if (remotePort !in 1..65535) {
            _uiState.update { it.copy(bannerMessage = "Port tidak valid (harus 1..65535).") }
            return
        }
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update {
                it.copy(bannerMessage = "Tidak ada koneksi SSH aktif untuk membuka tunnel.")
            }
            return
        }
        viewModelScope.launch {
            when (val result = portForwardManager.open(remotePort = remotePort)) {
                is SshResult.Success -> {
                    val lease = result.data
                    val localPort = lease.tunnel.localPort
                    val url = BrowserUrlNormalizer.buildLocalUrl(
                        localPort = localPort,
                        pathAndQuery = pathAndQuery,
                        useHttps = useHttps
                    )
                    val tabId = UUID.randomUUID().toString()
                    val newTab = BrowserTabUiState(
                        tabId = tabId,
                        title = "localhost:$remotePort",
                        remotePort = remotePort,
                        localPort = localPort,
                        useHttps = useHttps,
                        requestedUrl = url,
                        currentUrl = url,
                        loadNonce = nextNonce.incrementAndGet(),
                        tunnelLeaseId = lease.leaseId,
                        tunnelStatus = lease.tunnel.status
                    )
                    val displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
                        actualUrl = url,
                        localPort = localPort,
                        remotePort = remotePort
                    )
                    _uiState.update { state ->
                        state.copy(
                            tabs = state.tabs + newTab,
                            activeTabId = tabId,
                            addressInput = displayUrl,
                            showPortPicker = false,
                            bannerMessage = null
                        )
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update { it.copy(bannerMessage = result.message) }
                }
            }
        }
    }

    fun onAddressInputChanged(input: String) {
        _uiState.update { it.copy(addressInput = input) }
    }

    /**
     * Memproses alamat dari address bar atau picker manual: URL localhost dibuka lewat tunnel,
     * sedangkan URL eksternal dialihkan ke browser sistem (Chrome).
     */
    fun submitAddress(rawInput: String) {
        when (val target = BrowserUrlNormalizer.normalizeInput(rawInput)) {
            is BrowserNavigationTarget.ExternalUrl -> {
                _effects.trySend(BrowserUiEffect.OpenExternalBrowser(target.url))
            }
            is BrowserNavigationTarget.InvalidInput -> {
                _uiState.update { it.copy(bannerMessage = target.reason) }
            }
            is BrowserNavigationTarget.LocalTarget -> {
                val active = _uiState.value.activeTab
                if (active == null) {
                    openPortInNewTab(
                        remotePort = target.remotePort,
                        pathAndQuery = target.pathAndQuery,
                        useHttps = target.useHttps
                    )
                } else {
                    navigateTabToLocalTarget(active.tabId, target)
                }
            }
        }
    }

    /**
     * Menangani klik tautan di dalam `WebView` yang mengarah ke port localhost lain.
     */
    fun handleCrossPortNavigation(url: String) {
        val target = BrowserUrlNormalizer.extractLocalTarget(url)
        if (target == null) {
            _effects.trySend(BrowserUiEffect.OpenExternalBrowser(url))
            return
        }
        val active = _uiState.value.activeTab
        if (active == null) {
            openPortInNewTab(target.remotePort, target.pathAndQuery, target.useHttps)
        } else {
            navigateTabToLocalTarget(active.tabId, target)
        }
    }

    private fun navigateTabToLocalTarget(
        tabId: String,
        target: BrowserNavigationTarget.LocalTarget
    ) {
        val existingTab = _uiState.value.tabs.firstOrNull { it.tabId == tabId } ?: return
        if (existingTab.remotePort == target.remotePort && existingTab.localPort != null) {
            val nextUrl = BrowserUrlNormalizer.buildLocalUrl(
                localPort = existingTab.localPort,
                pathAndQuery = target.pathAndQuery,
                useHttps = target.useHttps
            )
            val displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
                actualUrl = nextUrl,
                localPort = existingTab.localPort,
                remotePort = existingTab.remotePort
            )
            updateTab(tabId) {
                it.copy(
                    useHttps = target.useHttps,
                    requestedUrl = nextUrl,
                    loadNonce = nextNonce.incrementAndGet(),
                    errorBanner = null
                )
            }
            _uiState.update {
                if (it.activeTabId == tabId) {
                    it.copy(addressInput = displayUrl, showPortPicker = false, bannerMessage = null)
                } else {
                    it
                }
            }
            return
        }

        viewModelScope.launch {
            if (_uiState.value.connectionState !is ConnectionState.Connected) {
                _uiState.update { it.copy(bannerMessage = "Tidak ada koneksi SSH aktif.") }
                return@launch
            }
            when (val result = portForwardManager.open(remotePort = target.remotePort)) {
                is SshResult.Success -> {
                    val newLease = result.data
                    val oldLeaseId = _uiState.value.tabs
                        .firstOrNull { it.tabId == tabId }
                        ?.tunnelLeaseId
                    val localPort = newLease.tunnel.localPort
                    val nextUrl = BrowserUrlNormalizer.buildLocalUrl(
                        localPort = localPort,
                        pathAndQuery = target.pathAndQuery,
                        useHttps = target.useHttps
                    )
                    val displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
                        actualUrl = nextUrl,
                        localPort = localPort,
                        remotePort = target.remotePort
                    )
                    savedWebViewStates.remove(tabId)
                    updateTab(tabId) {
                        it.copy(
                            title = "localhost:${target.remotePort}",
                            remotePort = target.remotePort,
                            localPort = localPort,
                            useHttps = target.useHttps,
                            requestedUrl = nextUrl,
                            currentUrl = nextUrl,
                            loadNonce = nextNonce.incrementAndGet(),
                            tunnelLeaseId = newLease.leaseId,
                            tunnelStatus = newLease.tunnel.status,
                            errorBanner = null
                        )
                    }
                    _uiState.update {
                        if (it.activeTabId == tabId) {
                            it.copy(addressInput = displayUrl, showPortPicker = false, bannerMessage = null)
                        } else {
                            it
                        }
                    }
                    if (oldLeaseId != null && oldLeaseId != newLease.leaseId) {
                        portForwardManager.close(oldLeaseId)
                    }
                }
                is SshResult.Failure -> {
                    _uiState.update { it.copy(bannerMessage = result.message) }
                }
            }
        }
    }

    fun selectTab(tabId: String) {
        val target = _uiState.value.tabs.firstOrNull { it.tabId == tabId } ?: return
        val displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
            actualUrl = target.currentUrl.ifBlank { target.requestedUrl },
            localPort = target.localPort,
            remotePort = target.remotePort
        )
        _uiState.update {
            it.copy(
                activeTabId = tabId,
                addressInput = displayUrl,
                bannerMessage = null
            )
        }
    }

    /**
     * Menutup tab dan langsung melepas lease tunnel port forwarding miliknya.
     */
    fun closeTab(tabId: String) {
        var leaseToClose: String? = null
        savedWebViewStates.remove(tabId)
        _uiState.update { state ->
            val index = state.tabs.indexOfFirst { it.tabId == tabId }
            if (index < 0) return@update state
            leaseToClose = state.tabs[index].tunnelLeaseId
            val remaining = state.tabs.filterNot { it.tabId == tabId }
            val nextActive = if (state.activeTabId == tabId) {
                remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))
            } else {
                remaining.firstOrNull { it.tabId == state.activeTabId }
            }
            val nextAddress = nextActive?.let { tab ->
                BrowserUrlNormalizer.formatDisplayAddress(
                    actualUrl = tab.currentUrl.ifBlank { tab.requestedUrl },
                    localPort = tab.localPort,
                    remotePort = tab.remotePort
                )
            }.orEmpty()
            state.copy(
                tabs = remaining,
                activeTabId = nextActive?.tabId,
                addressInput = nextAddress
            )
        }
        val leaseId = leaseToClose
        if (leaseId != null) {
            viewModelScope.launch {
                portForwardManager.close(leaseId)
            }
        }
    }

    fun toggleDesktopMode() {
        val active = _uiState.value.activeTab ?: return
        val nextDesktop = !active.isDesktopMode
        updateTab(active.tabId) {
            it.copy(
                isDesktopMode = nextDesktop,
                loadNonce = nextNonce.incrementAndGet()
            )
        }
    }

    fun setPortPickerVisible(visible: Boolean) {
        _uiState.update { it.copy(showPortPicker = visible) }
        if (visible && _uiState.value.connectionState is ConnectionState.Connected) {
            refreshDetectedPorts()
        }
    }

    fun setConsoleSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showConsoleSheet = visible) }
    }

    fun clearConsoleLogs(tabId: String) {
        updateTab(tabId) {
            it.copy(consoleLogs = emptyList(), errorCount = 0)
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    fun dismissTabError(tabId: String) {
        updateTab(tabId) { it.copy(errorBanner = null) }
    }

    fun onPageStarted(tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        var displayUrl: String? = null
        updateTab(tabId) { tab ->
            displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
                actualUrl = url,
                localPort = tab.localPort,
                remotePort = tab.remotePort
            )
            tab.copy(
                currentUrl = url,
                isLoading = true,
                loadProgress = 10,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                errorBanner = null
            )
        }
        val addr = displayUrl
        if (addr != null && _uiState.value.activeTabId == tabId) {
            _uiState.update { it.copy(addressInput = addr) }
        }
    }

    fun onPageFinished(tabId: String, url: String, canGoBack: Boolean, canGoForward: Boolean) {
        var displayUrl: String? = null
        updateTab(tabId) { tab ->
            displayUrl = BrowserUrlNormalizer.formatDisplayAddress(
                actualUrl = url,
                localPort = tab.localPort,
                remotePort = tab.remotePort
            )
            tab.copy(
                currentUrl = url,
                isLoading = false,
                loadProgress = 100,
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
        val addr = displayUrl
        if (addr != null && _uiState.value.activeTabId == tabId) {
            _uiState.update { it.copy(addressInput = addr) }
        }
    }

    fun onProgressChanged(tabId: String, progress: Int) {
        val clamped = progress.coerceIn(0, 100)
        updateTab(tabId) {
            it.copy(
                loadProgress = clamped,
                isLoading = clamped < 100
            )
        }
    }

    fun onReceivedTitle(tabId: String, title: String?) {
        val clean = title?.trim().orEmpty()
        if (clean.isEmpty()) return
        updateTab(tabId) {
            it.copy(title = clean.take(48))
        }
    }

    fun onPageError(tabId: String, description: String?) {
        val msg = description?.takeIf { it.isNotBlank() }
            ?: "Server di port tersebut tidak merespons."
        updateTab(tabId) {
            it.copy(
                isLoading = false,
                errorBanner = msg
            )
        }
    }

    fun onConsoleMessage(
        tabId: String,
        level: ConsoleLogLevel,
        message: String,
        sourceId: String,
        lineNumber: Int
    ) {
        val entry = ConsoleLogEntry(
            id = nextConsoleLogId.getAndIncrement(),
            level = level,
            message = message.take(MAX_CONSOLE_MSG_CHARS),
            sourceId = sourceId.substringAfterLast('/').ifBlank { "page" },
            lineNumber = lineNumber,
            timestampMs = System.currentTimeMillis()
        )
        updateTab(tabId) { tab ->
            val combined = (tab.consoleLogs + entry).takeLast(MAX_CONSOLE_LOGS)
            tab.copy(
                consoleLogs = combined,
                errorCount = combined.count { it.level == ConsoleLogLevel.ERROR }
            )
        }
    }

    fun requestReloadActiveTab() {
        val active = _uiState.value.activeTab ?: return
        _effects.trySend(BrowserUiEffect.ReloadTab(active.tabId))
    }

    fun saveWebViewState(tabId: String, state: Bundle) {
        if (_uiState.value.tabs.any { it.tabId == tabId }) {
            savedWebViewStates[tabId] = state
        }
    }

    fun consumeSavedWebViewState(tabId: String): Bundle? {
        return savedWebViewStates.remove(tabId)
    }

    override fun onCleared() {
        savedWebViewStates.clear()
        super.onCleared()
    }

    private fun updateTab(
        tabId: String,
        transform: (BrowserTabUiState) -> BrowserTabUiState
    ) {
        _uiState.update { state ->
            val idx = state.tabs.indexOfFirst { it.tabId == tabId }
            if (idx < 0) return@update state
            val mutable = state.tabs.toMutableList()
            mutable[idx] = transform(mutable[idx])
            state.copy(tabs = mutable)
        }
    }

    companion object {
        const val MAX_CONSOLE_LOGS = 200
        private const val MAX_CONSOLE_MSG_CHARS = 1_000

        fun provideFactory(
            portForwardManager: PortForwardManager,
            listeningPortScanner: ListeningPortScanner,
            sshRepository: SshRepository,
            connectionStateMachine: ConnectionStateMachine,
            dispatchers: AppDispatchers = DefaultAppDispatchers
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return BrowserViewModel(
                        portForwardManager = portForwardManager,
                        listeningPortScanner = listeningPortScanner,
                        sshRepository = sshRepository,
                        connectionStateMachine = connectionStateMachine,
                        dispatchers = dispatchers
                    ) as T
                }
            }
        }
    }
}
