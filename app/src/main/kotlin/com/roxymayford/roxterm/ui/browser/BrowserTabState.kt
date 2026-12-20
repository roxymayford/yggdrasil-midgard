package com.roxymayford.roxterm.ui.browser

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.ListeningPort
import com.roxymayford.roxterm.domain.model.TunnelStatus

/**
 * Tingkat keparahan log JavaScript dari `WebChromeClient.onConsoleMessage`.
 */
enum class ConsoleLogLevel {
    DEBUG,
    LOG,
    WARNING,
    ERROR
}

/**
 * Satu entri log konsol JavaScript yang ditangkap pada tab browser localhost.
 */
@Immutable
data class ConsoleLogEntry(
    val id: Long,
    val level: ConsoleLogLevel,
    val message: String,
    val sourceId: String,
    val lineNumber: Int,
    val timestampMs: Long
)

/**
 * Status satu tab browser localhost yang terikat pada tepat satu tunnel/port server.
 */
@Immutable
data class BrowserTabUiState(
    val tabId: String,
    val title: String,
    val remotePort: Int,
    val localPort: Int?,
    val useHttps: Boolean = false,
    val requestedUrl: String,
    val currentUrl: String,
    val loadNonce: Long = 0L,
    val tunnelLeaseId: String?,
    val tunnelStatus: TunnelStatus = TunnelStatus.ACTIVE,
    val isLoading: Boolean = false,
    val loadProgress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val consoleLogs: List<ConsoleLogEntry> = emptyList(),
    val errorCount: Int = 0,
    val errorBanner: String? = null
)

/**
 * Potret lengkap UI layar Browser Localhost termasuk seluruh tab aktif dan port server terdeteksi.
 */
@Immutable
data class BrowserUiState(
    val tabs: List<BrowserTabUiState> = emptyList(),
    val activeTabId: String? = null,
    val addressInput: String = "",
    val isScanningPorts: Boolean = false,
    val detectedPorts: List<ListeningPort> = emptyList(),
    val scanError: String? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val showPortPicker: Boolean = false,
    val showConsoleSheet: Boolean = false,
    val bannerMessage: String? = null
) {
    val activeTab: BrowserTabUiState?
        get() = tabs.firstOrNull { it.tabId == activeTabId }
}

/**
 * Efek satu kali (*one-shot event*) untuk membuka URL eksternal di Chrome atau memuat ulang tab aktif.
 */
sealed interface BrowserUiEffect {
    data class OpenExternalBrowser(val url: String) : BrowserUiEffect
    data class ReloadTab(val tabId: String) : BrowserUiEffect
}
