package com.roxymayford.roxterm.ui.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.TunnelStatus
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary

private class WebViewTabTag(
    var lastLoadNonce: Long,
    var lastDesktopMode: Boolean
)

/**
 * Rute Compose berstatus untuk layar Browser Localhost via SSH tunnel.
 */
@Composable
fun BrowserRoute(
    viewModel: BrowserViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var activeWebViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        if (uiState.connectionState is ConnectionState.Connected) {
            viewModel.refreshDetectedPorts()
        }
    }

    LaunchedEffect(viewModel, context) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is BrowserUiEffect.OpenExternalBrowser -> {
                    openUrlInExternalBrowser(context, effect.url)
                }
                is BrowserUiEffect.ReloadTab -> {
                    if (uiState.activeTabId == effect.tabId) {
                        activeWebViewRef?.reload()
                    }
                }
            }
        }
    }

    val activeTab = uiState.activeTab
    BackHandler(enabled = activeTab?.canGoBack == true) {
        val view = activeWebViewRef
        if (view != null && view.canGoBack()) {
            view.goBack()
        }
    }

    BrowserScreen(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onSelectTab = viewModel::selectTab,
        onCloseTab = viewModel::closeTab,
        onOpenPortPicker = { viewModel.setPortPickerVisible(true) },
        onDismissPortPicker = { viewModel.setPortPickerVisible(false) },
        onRefreshPorts = viewModel::refreshDetectedPorts,
        onSelectDetectedPort = { port -> viewModel.openPortInNewTab(port) },
        onAddressInputChanged = viewModel::onAddressInputChanged,
        onSubmitAddress = viewModel::submitAddress,
        onBackInWeb = { activeWebViewRef?.takeIf { it.canGoBack() }?.goBack() },
        onForwardInWeb = { activeWebViewRef?.takeIf { it.canGoForward() }?.goForward() },
        onReloadOrStop = {
            val tab = uiState.activeTab
            val view = activeWebViewRef
            if (tab != null && view != null) {
                if (tab.isLoading) view.stopLoading() else view.reload()
            } else {
                viewModel.requestReloadActiveTab()
            }
        },
        onToggleDesktopMode = viewModel::toggleDesktopMode,
        onOpenConsoleSheet = { viewModel.setConsoleSheetVisible(true) },
        onDismissConsoleSheet = { viewModel.setConsoleSheetVisible(false) },
        onClearConsoleLogs = {
            uiState.activeTabId?.let { viewModel.clearConsoleLogs(it) }
        },
        onDismissBanner = viewModel::dismissBanner,
        onDismissTabError = { tabId -> viewModel.dismissTabError(tabId) },
        webContent = { tab, contentModifier ->
            BrowserWebViewHost(
                tab = tab,
                onWebViewBound = { activeWebViewRef = it },
                onSaveWebViewState = viewModel::saveWebViewState,
                consumeSavedWebViewState = viewModel::consumeSavedWebViewState,
                onPageStarted = viewModel::onPageStarted,
                onPageFinished = viewModel::onPageFinished,
                onProgressChanged = viewModel::onProgressChanged,
                onReceivedTitle = viewModel::onReceivedTitle,
                onPageError = viewModel::onPageError,
                onConsoleMessage = viewModel::onConsoleMessage,
                onCrossPortNavigation = viewModel::handleCrossPortNavigation,
                onOpenExternalUrl = { url -> openUrlInExternalBrowser(context, url) },
                modifier = contentModifier
            )
        },
        modifier = modifier
    )
}

/**
 * Layar Browser Localhost penuh (*stateless*) dengan bilah tab multi-port,
 * address bar localhost, kontrol navigasi WebView, toggle Desktop/Mobile UA,
 * serta penampil konsol JavaScript.
 */
@Composable
fun BrowserScreen(
    uiState: BrowserUiState,
    onNavigateBack: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenPortPicker: () -> Unit,
    onDismissPortPicker: () -> Unit,
    onRefreshPorts: () -> Unit,
    onSelectDetectedPort: (Int) -> Unit,
    onAddressInputChanged: (String) -> Unit,
    onSubmitAddress: (String) -> Unit,
    onBackInWeb: () -> Unit,
    onForwardInWeb: () -> Unit,
    onReloadOrStop: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onOpenConsoleSheet: () -> Unit,
    onDismissConsoleSheet: () -> Unit,
    onClearConsoleLogs: () -> Unit,
    onDismissBanner: () -> Unit,
    onDismissTabError: (String) -> Unit,
    webContent: @Composable (BrowserTabUiState, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTab = uiState.activeTab

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))
    ) {
        BrowserTabBar(
            tabs = uiState.tabs,
            activeTabId = uiState.activeTabId,
            connectionState = uiState.connectionState,
            onNavigateBack = onNavigateBack,
            onSelectTab = onSelectTab,
            onCloseTab = onCloseTab,
            onOpenPortPicker = onOpenPortPicker
        )

        if (activeTab != null) {
            BrowserToolbar(
                activeTab = activeTab,
                addressInput = uiState.addressInput,
                onAddressInputChanged = onAddressInputChanged,
                onSubmitAddress = onSubmitAddress,
                onBackInWeb = onBackInWeb,
                onForwardInWeb = onForwardInWeb,
                onReloadOrStop = onReloadOrStop,
                onToggleDesktopMode = onToggleDesktopMode,
                onOpenConsoleSheet = onOpenConsoleSheet
            )

            if (activeTab.isLoading && activeTab.loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeTab.loadProgress / 100f },
                    color = GrowtopiaGoldTrim,
                    trackColor = GrowtopiaPanelBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }
        }

        HorizontalDivider(color = GrowtopiaGoldBorder.copy(alpha = 0.45f), thickness = 1.dp)

        val bannerText = uiState.bannerMessage ?: activeTab?.errorBanner
        if (bannerText != null) {
            BrowserBannerStrip(
                message = bannerText,
                isError = true,
                onRetryReload = if (activeTab != null) onReloadOrStop else null,
                onDismiss = {
                    if (uiState.bannerMessage != null) {
                        onDismissBanner()
                    } else if (activeTab != null) {
                        onDismissTabError(activeTab.tabId)
                    }
                }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(RoxBgVoid)
        ) {
            if (activeTab == null) {
                PortLauncherContent(
                    detectedPorts = uiState.detectedPorts,
                    isScanning = uiState.isScanningPorts,
                    scanError = uiState.scanError,
                    connectionState = uiState.connectionState,
                    onRefreshPorts = onRefreshPorts,
                    onSelectPort = onSelectDetectedPort,
                    onSubmitManualInput = onSubmitAddress,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                )
            } else {
                key(activeTab.tabId) {
                    webContent(activeTab, Modifier.fillMaxSize())
                }
            }
        }
    }

    if (uiState.showPortPicker) {
        PortPickerDialog(
            detectedPorts = uiState.detectedPorts,
            isScanning = uiState.isScanningPorts,
            scanError = uiState.scanError,
            connectionState = uiState.connectionState,
            onRefreshPorts = onRefreshPorts,
            onSelectPort = onSelectDetectedPort,
            onSubmitManualInput = onSubmitAddress,
            onDismiss = onDismissPortPicker
        )
    }

    if (uiState.showConsoleSheet && activeTab != null) {
        ConsoleLogSheetDialog(
            portLabel = ":${activeTab.remotePort}",
            logs = activeTab.consoleLogs,
            errorCount = activeTab.errorCount,
            onClearLogs = onClearConsoleLogs,
            onDismiss = onDismissConsoleSheet
        )
    }
}

@Composable
private fun BrowserTabBar(
    tabs: List<BrowserTabUiState>,
    activeTabId: String?,
    connectionState: ConnectionState,
    onNavigateBack: () -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onOpenPortPicker: () -> Unit
) {
    Surface(
        color = GrowtopiaPanelBg,
        contentColor = RoxTextPrimary
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            BrowserMiniButton(
                label = "←",
                description = "Kembali dari browser",
                enabled = true,
                onClick = onNavigateBack
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (tabs.isEmpty()) {
                    Text(
                        text = if (connectionState is ConnectionState.Connected) {
                            "Browser SSH • Pilih Port"
                        } else {
                            "Browser SSH • Offline"
                        },
                        color = GrowtopiaGoldTrim,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    for (tab in tabs) {
                        BrowserTabChip(
                            tab = tab,
                            selected = tab.tabId == activeTabId,
                            onSelect = { onSelectTab(tab.tabId) },
                            onClose = { onCloseTab(tab.tabId) }
                        )
                    }
                }
            }

            BrowserMiniButton(
                label = "+ Port",
                description = "Buka tab port server baru",
                enabled = true,
                highlighted = tabs.isEmpty(),
                onClick = onOpenPortPicker
            )
        }
    }
}

@Composable
private fun BrowserTabChip(
    tab: BrowserTabUiState,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit
) {
    val dotColor = when (tab.tunnelStatus) {
        TunnelStatus.ACTIVE -> RoxStatusWorking
        TunnelStatus.RECONNECTING -> RoxStatusApproval
        TunnelStatus.ERROR -> RoxStatusError
    }
    Surface(
        color = if (selected) GrowtopiaTealDark else GrowtopiaSlotBg,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight)
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 32.dp)
                .clickable(role = Role.Tab, onClick = onSelect)
                .padding(start = 7.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = ":${tab.remotePort}",
                color = if (selected) GrowtopiaGoldTrim else RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1
            )
            val shortTitle = tab.title
                .removePrefix("localhost:${tab.remotePort}")
                .trim()
                .take(12)
            if (shortTitle.isNotEmpty()) {
                Text(
                    text = shortTitle,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 72.dp)
                )
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)
                    .clickable(role = Role.Button, onClick = onClose)
                    .semantics {
                        contentDescription = "Tutup tab port ${tab.remotePort}"
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "×",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun BrowserToolbar(
    activeTab: BrowserTabUiState,
    addressInput: String,
    onAddressInputChanged: (String) -> Unit,
    onSubmitAddress: (String) -> Unit,
    onBackInWeb: () -> Unit,
    onForwardInWeb: () -> Unit,
    onReloadOrStop: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onOpenConsoleSheet: () -> Unit
) {
    Surface(
        color = GrowtopiaPanelBg.copy(alpha = 0.96f),
        contentColor = RoxTextPrimary
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BrowserMiniButton(
                label = "◀",
                description = "Halaman sebelumnya",
                enabled = activeTab.canGoBack,
                onClick = onBackInWeb
            )
            BrowserMiniButton(
                label = "▶",
                description = "Halaman berikutnya",
                enabled = activeTab.canGoForward,
                onClick = onForwardInWeb
            )
            BrowserMiniButton(
                label = if (activeTab.isLoading) "✕" else "↻",
                description = if (activeTab.isLoading) "Hentikan pemuatan" else "Muat ulang halaman",
                enabled = true,
                onClick = onReloadOrStop
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 34.dp)
                    .background(GrowtopiaSlotBg, RoundedCornerShape(4.dp))
                    .border(1.dp, GrowtopiaPanelHighlight, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = addressInput,
                    onValueChange = onAddressInputChanged,
                    singleLine = true,
                    cursorBrush = SolidColor(GrowtopiaGoldTrim),
                    textStyle = TextStyle(
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(
                        onGo = { onSubmitAddress(addressInput) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            BrowserMiniButton(
                label = if (activeTab.isDesktopMode) "PC" else "HP",
                description = if (activeTab.isDesktopMode) {
                    "Mode Desktop aktif, ketuk untuk Mobile"
                } else {
                    "Mode Mobile aktif, ketuk untuk Desktop"
                },
                enabled = true,
                highlighted = activeTab.isDesktopMode,
                onClick = onToggleDesktopMode
            )

            val logLabel = if (activeTab.errorCount > 0) {
                "Log(${activeTab.errorCount})"
            } else {
                "Log"
            }
            BrowserMiniButton(
                label = logLabel,
                description = "Lihat log konsol JavaScript",
                enabled = true,
                highlighted = activeTab.errorCount > 0,
                onClick = onOpenConsoleSheet
            )
        }
    }
}

@Composable
private fun BrowserMiniButton(
    label: String,
    description: String,
    enabled: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        color = if (highlighted) GrowtopiaCrimsonDark else GrowtopiaPanelBevel,
        contentColor = when {
            !enabled -> RoxTextSecondary.copy(alpha = 0.4f)
            highlighted -> GrowtopiaGoldTrim
            else -> RoxTextPrimary
        },
        border = BorderStroke(1.dp, if (highlighted) GrowtopiaGoldBorder else GrowtopiaPanelHighlight),
        modifier = Modifier
            .defaultMinSize(minWidth = 32.dp, minHeight = 32.dp)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BrowserBannerStrip(
    message: String,
    isError: Boolean,
    onRetryReload: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    Surface(
        color = if (isError) GrowtopiaCrimsonDark.copy(alpha = 0.85f) else GrowtopiaTealDark,
        contentColor = GrowtopiaBubbleWhite
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = message,
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onRetryReload != null) {
                BrowserMiniButton(
                    label = "Ulang",
                    description = "Muat ulang halaman",
                    enabled = true,
                    onClick = onRetryReload
                )
            }
            BrowserMiniButton(
                label = "Tutup",
                description = "Tutup pemberitahuan browser",
                enabled = true,
                onClick = onDismiss
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BrowserWebViewHost(
    tab: BrowserTabUiState,
    onWebViewBound: (WebView?) -> Unit,
    onSaveWebViewState: (String, Bundle) -> Unit,
    consumeSavedWebViewState: (String) -> Bundle?,
    onPageStarted: (String, String, Boolean, Boolean) -> Unit,
    onPageFinished: (String, String, Boolean, Boolean) -> Unit,
    onProgressChanged: (String, Int) -> Unit,
    onReceivedTitle: (String, String?) -> Unit,
    onPageError: (String, String?) -> Unit,
    onConsoleMessage: (String, ConsoleLogLevel, String, String, Int) -> Unit,
    onCrossPortNavigation: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentTab by rememberUpdatedState(tab)
    val latestOnWebViewBound by rememberUpdatedState(onWebViewBound)
    val latestSaveState by rememberUpdatedState(onSaveWebViewState)
    val latestConsumeSavedState by rememberUpdatedState(consumeSavedWebViewState)
    val latestOnPageStarted by rememberUpdatedState(onPageStarted)
    val latestOnPageFinished by rememberUpdatedState(onPageFinished)
    val latestOnProgress by rememberUpdatedState(onProgressChanged)
    val latestOnTitle by rememberUpdatedState(onReceivedTitle)
    val latestOnError by rememberUpdatedState(onPageError)
    val latestOnConsole by rememberUpdatedState(onConsoleMessage)
    val latestCrossPort by rememberUpdatedState(onCrossPortNavigation)
    val latestExternal by rememberUpdatedState(onOpenExternalUrl)

    var heldWebView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(tab.tabId) {
        onDispose {
            val view = heldWebView
            if (view != null) {
                val bundle = Bundle()
                runCatching { view.saveState(bundle) }
                latestSaveState(tab.tabId, bundle)
                view.stopLoading()
                view.onPause()
                view.destroy()
            }
            heldWebView = null
            latestOnWebViewBound(null)
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(0xFF13131A.toInt())
                configureBrowserWebSettings(
                    webView = this,
                    context = ctx,
                    desktopMode = currentTab.isDesktopMode
                )

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        val url = request.url?.toString().orEmpty()
                        if (url.isBlank()) return false

                        val localTarget = BrowserUrlNormalizer.extractLocalTarget(url)
                        if (localTarget == null) {
                            latestExternal(url)
                            return true
                        }
                        val active = currentTab
                        val localPort = active.localPort
                        if (localTarget.remotePort == localPort) {
                            return false
                        }
                        if (localTarget.remotePort == active.remotePort && localPort != null) {
                            val rewritten = BrowserUrlNormalizer.buildLocalUrl(
                                localPort = localPort,
                                pathAndQuery = localTarget.pathAndQuery,
                                useHttps = localTarget.useHttps
                            )
                            view.loadUrl(rewritten)
                            return true
                        }
                        latestCrossPort(url)
                        return true
                    }

                    override fun onPageStarted(
                        view: WebView,
                        url: String?,
                        favicon: android.graphics.Bitmap?
                    ) {
                        latestOnPageStarted(
                            currentTab.tabId,
                            url.orEmpty(),
                            view.canGoBack(),
                            view.canGoForward()
                        )
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        latestOnPageFinished(
                            currentTab.tabId,
                            url.orEmpty(),
                            view.canGoBack(),
                            view.canGoForward()
                        )
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        if (request.isForMainFrame) {
                            latestOnError(currentTab.tabId, error.description?.toString())
                        }
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        latestOnProgress(currentTab.tabId, newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        latestOnTitle(currentTab.tabId, title)
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        if (consoleMessage != null) {
                            val mappedLevel = when (consoleMessage.messageLevel()) {
                                ConsoleMessage.MessageLevel.ERROR -> ConsoleLogLevel.ERROR
                                ConsoleMessage.MessageLevel.WARNING -> ConsoleLogLevel.WARNING
                                ConsoleMessage.MessageLevel.DEBUG -> ConsoleLogLevel.DEBUG
                                ConsoleMessage.MessageLevel.LOG,
                                ConsoleMessage.MessageLevel.TIP,
                                null -> ConsoleLogLevel.LOG
                            }
                            latestOnConsole(
                                currentTab.tabId,
                                mappedLevel,
                                consoleMessage.message().orEmpty(),
                                consoleMessage.sourceId().orEmpty(),
                                consoleMessage.lineNumber()
                            )
                        }
                        return false
                    }
                }

                tag = WebViewTabTag(
                    lastLoadNonce = currentTab.loadNonce,
                    lastDesktopMode = currentTab.isDesktopMode
                )
                val saved = latestConsumeSavedState(currentTab.tabId)
                if (saved != null) {
                    restoreState(saved)
                } else {
                    loadUrl(currentTab.requestedUrl)
                }

                heldWebView = this
                latestOnWebViewBound(this)
            }
        },
        update = { webView ->
            heldWebView = webView
            latestOnWebViewBound(webView)
            val tag = webView.tag as? WebViewTabTag ?: return@AndroidView
            if (tag.lastDesktopMode != tab.isDesktopMode) {
                tag.lastDesktopMode = tab.isDesktopMode
                applyUserAgent(webView, webView.context, tab.isDesktopMode)
                tag.lastLoadNonce = tab.loadNonce
                webView.reload()
            } else if (tag.lastLoadNonce != tab.loadNonce) {
                tag.lastLoadNonce = tab.loadNonce
                webView.loadUrl(tab.requestedUrl)
            }
        },
        modifier = modifier
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun configureBrowserWebSettings(
    webView: WebView,
    context: Context,
    desktopMode: Boolean
) {
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        useWideViewPort = true
        loadWithOverviewMode = true
    }
    applyUserAgent(webView, context, desktopMode)
}

private fun applyUserAgent(
    webView: WebView,
    context: Context,
    desktopMode: Boolean
) {
    webView.settings.userAgentString = if (desktopMode) {
        DESKTOP_USER_AGENT
    } else {
        WebSettings.getDefaultUserAgent(context)
    }
}

private fun openUrlInExternalBrowser(context: Context, url: String) {
    val parsed = runCatching { Uri.parse(url) }.getOrNull() ?: return
    val scheme = parsed.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") {
        Toast.makeText(context, "Skema URL eksternal tidak didukung.", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure { error ->
        SafeLogger.w(TAG, "Unable to launch external browser", error)
        Toast.makeText(context, "Tidak ada aplikasi browser untuk membuka tautan.", Toast.LENGTH_SHORT).show()
    }
}

private const val TAG = "BrowserScreen"
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
