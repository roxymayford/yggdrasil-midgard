package com.roxymayford.roxterm.ui.settings.hub

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxTermTheme
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import com.roxymayford.roxterm.ui.world.hud.PlayerNameDialog
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Event terstruktur yang dipancarkan oleh [SettingsHubContent] menuju [SettingsHubViewModel]
 * atau navigator rute.
 */
@Immutable
sealed interface SettingsHubEvent {
    data class SelectTab(val tab: SettingsTab) : SettingsHubEvent
    data class SelectShaderLevel(val level: HdShaderLevel) : SettingsHubEvent
    data class SelectSeasonMode(val mode: SeasonOverrideMode) : SettingsHubEvent
    data class SelectWeatherMode(val mode: WeatherOverrideMode) : SettingsHubEvent
    data class ToggleCinematicPostFx(val enabled: Boolean) : SettingsHubEvent
    data class ToggleReduceFlashing(val enabled: Boolean) : SettingsHubEvent
    data class ToggleReduceCameraShake(val enabled: Boolean) : SettingsHubEvent
    data class ToggleReducedMotion(val enabled: Boolean) : SettingsHubEvent
    data class ToggleSfx(val enabled: Boolean) : SettingsHubEvent
    data class ChangeSfxVolume(val percent: Int) : SettingsHubEvent
    data class ToggleHaptics(val enabled: Boolean) : SettingsHubEvent
    data class ToggleLeftHandedDpad(val enabled: Boolean) : SettingsHubEvent
    data class ToggleWorldHeaderHiddenDefault(val hidden: Boolean) : SettingsHubEvent
    data class ToggleWorldInventoryHiddenDefault(val hidden: Boolean) : SettingsHubEvent
    data class SaveCustomPlayerName(val name: String) : SettingsHubEvent
    data class UpdateUploadDefaults(
        val preset: AgentUploadPreset? = null,
        val autoEnter: Boolean? = null,
        val networkPolicy: UploadNetworkPolicy? = null
    ) : SettingsHubEvent
    data class ToggleUploadResizeImages1568(val enabled: Boolean) : SettingsHubEvent
    data class ToggleUploadStripExifAndGps(val enabled: Boolean) : SettingsHubEvent
    data class ToggleExportShowHidden(val enabled: Boolean) : SettingsHubEvent
    data class ToggleExportAutoRefresh(val enabled: Boolean) : SettingsHubEvent
    data class ToggleExportWarnSensitive(val enabled: Boolean) : SettingsHubEvent
    data class ToggleExportVerifySha256(val enabled: Boolean) : SettingsHubEvent
    data class ToggleExportSavePerAgent(val enabled: Boolean) : SettingsHubEvent
    data class SelectExportNetworkPolicy(val policy: DownloadNetworkPolicy) : SettingsHubEvent
    data class AddExportAllowlistRoot(val rawPath: String) : SettingsHubEvent
    data class RemoveExportAllowlistRoot(val path: String) : SettingsHubEvent
    data class ToggleWakeLock(val enabled: Boolean) : SettingsHubEvent
    data object RequestIgnoreBatteryOptimizations : SettingsHubEvent
    data object OpenSandbox : SettingsHubEvent
    data object CheckServerMonitorStatus : SettingsHubEvent
    data object InstallServerMonitor : SettingsHubEvent
    data object RefreshServerMonitor : SettingsHubEvent
    data object UninstallServerMonitor : SettingsHubEvent
    data object ToggleMaskServerIp : SettingsHubEvent
    data class ToggleLivePoll(val enabled: Boolean) : SettingsHubEvent
    data object PollQuickServerSample : SettingsHubEvent
    data class ToggleServerHistoryTimer(val enabled: Boolean) : SettingsHubEvent
}

/**
 * Rute stateful untuk halaman terpusat **Pengaturan Hub** (`settings_hub`).
 */
@Composable
fun SettingsHubRoute(
    viewModel: SettingsHubViewModel,
    onNavigateBack: () -> Unit,
    onOpenSandbox: () -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsHubContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onEvent = { event ->
            when (event) {
                is SettingsHubEvent.SelectTab -> viewModel.setSelectedTab(event.tab)
                is SettingsHubEvent.SelectShaderLevel -> viewModel.setHdShaderLevel(event.level)
                is SettingsHubEvent.SelectSeasonMode -> viewModel.setSeasonOverrideMode(event.mode)
                is SettingsHubEvent.SelectWeatherMode -> viewModel.setWeatherOverrideMode(event.mode)
                is SettingsHubEvent.ToggleCinematicPostFx -> viewModel.setCinematicPostFxEnabled(event.enabled)
                is SettingsHubEvent.ToggleReduceFlashing -> viewModel.setReduceFlashing(event.enabled)
                is SettingsHubEvent.ToggleReduceCameraShake -> viewModel.setReduceCameraShake(event.enabled)
                is SettingsHubEvent.ToggleReducedMotion -> viewModel.setReducedMotionEnabled(event.enabled)
                is SettingsHubEvent.ToggleSfx -> viewModel.setSfxEnabled(event.enabled)
                is SettingsHubEvent.ChangeSfxVolume -> viewModel.setSfxVolumePercent(event.percent)
                is SettingsHubEvent.ToggleHaptics -> viewModel.setHapticsEnabled(event.enabled)
                is SettingsHubEvent.ToggleLeftHandedDpad -> viewModel.setLeftHandedDpad(event.enabled)
                is SettingsHubEvent.ToggleWorldHeaderHiddenDefault ->
                    viewModel.setWorldHeaderHiddenByDefault(event.hidden)
                is SettingsHubEvent.ToggleWorldInventoryHiddenDefault ->
                    viewModel.setWorldInventoryHiddenByDefault(event.hidden)
                is SettingsHubEvent.SaveCustomPlayerName -> viewModel.setCustomPlayerName(event.name)
                is SettingsHubEvent.UpdateUploadDefaults -> viewModel.updateUploadDefaults(
                    defaultPreset = event.preset,
                    defaultAutoEnter = event.autoEnter,
                    networkPolicy = event.networkPolicy
                )
                is SettingsHubEvent.ToggleUploadResizeImages1568 ->
                    viewModel.setUploadResizeImages1568(event.enabled)
                is SettingsHubEvent.ToggleUploadStripExifAndGps ->
                    viewModel.setUploadStripExifAndGps(event.enabled)
                is SettingsHubEvent.ToggleExportShowHidden -> viewModel.setExportShowHidden(event.enabled)
                is SettingsHubEvent.ToggleExportAutoRefresh -> viewModel.setExportAutoRefresh(event.enabled)
                is SettingsHubEvent.ToggleExportWarnSensitive -> viewModel.setExportWarnSensitive(event.enabled)
                is SettingsHubEvent.ToggleExportVerifySha256 -> viewModel.setExportVerifySha256(event.enabled)
                is SettingsHubEvent.ToggleExportSavePerAgent -> viewModel.setExportSavePerAgent(event.enabled)
                is SettingsHubEvent.SelectExportNetworkPolicy -> viewModel.setExportNetworkPolicy(event.policy)
                is SettingsHubEvent.AddExportAllowlistRoot -> viewModel.addExportAllowlistRoot(event.rawPath)
                is SettingsHubEvent.RemoveExportAllowlistRoot -> viewModel.removeExportAllowlistRoot(event.path)
                is SettingsHubEvent.ToggleWakeLock -> viewModel.setWakeLockEnabled(event.enabled)
                SettingsHubEvent.RequestIgnoreBatteryOptimizations -> onRequestIgnoreBatteryOptimizations()
                SettingsHubEvent.OpenSandbox -> onOpenSandbox()
                SettingsHubEvent.CheckServerMonitorStatus -> viewModel.checkServerMonitorStatus()
                SettingsHubEvent.InstallServerMonitor -> viewModel.installServerMonitor()
                SettingsHubEvent.RefreshServerMonitor -> viewModel.refreshServerMonitor()
                SettingsHubEvent.UninstallServerMonitor -> viewModel.uninstallServerMonitor()
                SettingsHubEvent.ToggleMaskServerIp -> viewModel.toggleMaskServerIp()
                is SettingsHubEvent.ToggleLivePoll -> viewModel.toggleLivePoll(event.enabled)
                SettingsHubEvent.PollQuickServerSample -> viewModel.pollQuickServerSample()
                is SettingsHubEvent.ToggleServerHistoryTimer ->
                    viewModel.toggleServerHistoryTimer(event.enabled)
            }
        },
        modifier = modifier
    )
}

/**
 * Konten stateless & preview-friendly layar **Pengaturan Hub** dengan 6 tab (`GRAFIK`, `SUARA`,
 * `KONTROL`, `FILE`, `SERVER`, `SISTEM`), dukungan geser `HorizontalPager` di potret, dan sidebar di lanskap.
 */
@Composable
fun SettingsHubContent(
    uiState: SettingsHubUiState,
    onNavigateBack: () -> Unit,
    onEvent: (SettingsHubEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val tabs = SettingsTab.entries
    val pagerState = rememberPagerState(
        initialPage = uiState.selectedTab.ordinal,
        pageCount = { tabs.size }
    )
    val scope = rememberCoroutineScope()
    val playSfx = LocalRoxSfx.current
    var showPlayerNameDialog by rememberSaveable { mutableStateOf(false) }

    var syncedInitialTab by remember { mutableStateOf(false) }
    val latestSelectedTab by rememberUpdatedState(uiState.selectedTab)
    val latestOnEvent by rememberUpdatedState(onEvent)

    LaunchedEffect(uiState.isInitialized, uiState.selectedTab) {
        if (!syncedInitialTab && uiState.isInitialized) {
            if (pagerState.currentPage != uiState.selectedTab.ordinal) {
                pagerState.scrollToPage(uiState.selectedTab.ordinal)
            }
            syncedInitialTab = true
        } else if (syncedInitialTab && pagerState.currentPage != uiState.selectedTab.ordinal) {
            if (uiState.reducedMotionEnabled) {
                pagerState.scrollToPage(uiState.selectedTab.ordinal)
            } else {
                pagerState.animateScrollToPage(uiState.selectedTab.ordinal)
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                if (syncedInitialTab) {
                    val tab = tabs.getOrNull(page)
                    if (tab != null && tab != latestSelectedTab) {
                        latestOnEvent(SettingsHubEvent.SelectTab(tab))
                    }
                }
            }
    }

    val selectTab: (SettingsTab) -> Unit = { tab ->
        if (tab != uiState.selectedTab) {
            playSfx(SfxId.KEY_TICK)
            onEvent(SettingsHubEvent.SelectTab(tab))
        }
        scope.launch {
            if (uiState.reducedMotionEnabled) {
                pagerState.scrollToPage(tab.ordinal)
            } else {
                pagerState.animateScrollToPage(tab.ordinal)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(GrowtopiaOutline)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
    ) {
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                SettingsHubLandscapeSidebar(
                    tabs = tabs,
                    selectedTab = uiState.selectedTab,
                    onSelectTab = selectTab,
                    onNavigateBack = onNavigateBack
                )
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) { page ->
                    SettingsHubTabPage(
                        tab = tabs[page],
                        uiState = uiState,
                        onOpenPlayerNameDialog = { showPlayerNameDialog = true },
                        onEvent = onEvent
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                SettingsHubPortraitHeader(
                    selectedTab = uiState.selectedTab,
                    onNavigateBack = onNavigateBack
                )
                GrowtopiaPixelTabRow(
                    tabs = tabs,
                    selectedTab = uiState.selectedTab,
                    onSelectTab = selectTab
                )
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { page ->
                    SettingsHubTabPage(
                        tab = tabs[page],
                        uiState = uiState,
                        onOpenPlayerNameDialog = { showPlayerNameDialog = true },
                        onEvent = onEvent
                    )
                }
            }
        }
    }

    if (showPlayerNameDialog) {
        PlayerNameDialog(
            currentCustomName = uiState.customPlayerName,
            effectiveDisplayName = uiState.effectivePlayerDisplayName,
            onSaveCustomName = { name -> onEvent(SettingsHubEvent.SaveCustomPlayerName(name)) },
            onDismiss = { showPlayerNameDialog = false }
        )
    }
}

@Composable
private fun SettingsHubTabPage(
    tab: SettingsTab,
    uiState: SettingsHubUiState,
    onOpenPlayerNameDialog: () -> Unit,
    onEvent: (SettingsHubEvent) -> Unit
) {
    when (tab) {
        SettingsTab.GRAFIK -> GraphicsSettingsTab(
            uiState = uiState,
            onEvent = onEvent
        )
        SettingsTab.SUARA -> AudioSettingsTab(
            uiState = uiState,
            onEvent = onEvent
        )
        SettingsTab.KONTROL -> ControlsSettingsTab(
            uiState = uiState,
            onOpenPlayerNameDialog = onOpenPlayerNameDialog,
            onEvent = onEvent
        )
        SettingsTab.FILE -> FilesSettingsTab(
            uiState = uiState,
            onEvent = onEvent
        )
        SettingsTab.SERVER -> ServerSettingsTab(
            uiState = uiState,
            onEvent = onEvent
        )
        SettingsTab.SISTEM -> SystemSettingsTab(
            uiState = uiState,
            onEvent = onEvent
        )
    }
}

@Composable
private fun SettingsHubPortraitHeader(
    selectedTab: SettingsTab,
    onNavigateBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaPanelBg)
            .border(width = 1.dp, color = GrowtopiaWoodDark)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GrowtopiaWoodButton(
            onClick = onNavigateBack,
            containerColor = GrowtopiaWoodMid,
            topHighlightColor = GrowtopiaWoodLight,
            bottomShadowColor = GrowtopiaWoodDark,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            accessibilityLabel = "Kembali dari pengaturan"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "←",
                color = GrowtopiaGoldTrim,
                fontSize = 15.sp
            )
        }
        GrowtopiaOutlinedPixelText(
            text = "PENGATURAN",
            color = GrowtopiaGoldTrim,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .background(GrowtopiaSlotBg)
                .border(1.dp, GrowtopiaGoldBorder)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = selectedTab.label,
                color = GrowtopiaBubbleWhite,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun GrowtopiaPixelTabRow(
    tabs: List<SettingsTab>,
    selectedTab: SettingsTab,
    onSelectTab: (SettingsTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaPanelBg)
            .border(width = 1.dp, color = GrowtopiaOutline)
            .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (tab in tabs) {
            val isSelected = tab == selectedTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .background(if (isSelected) GrowtopiaSlotBg else GrowtopiaPanelBevel)
                    .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight
                    )
                    .semantics {
                        selected = isSelected
                        contentDescription = "Tab ${tab.label}"
                    }
                    .clickable(role = Role.Tab) { onSelectTab(tab) }
                    .padding(horizontal = 2.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
            ) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    drawSettingsTabPixelIcon(
                        tab = tab,
                        color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                        outlineColor = GrowtopiaOutline
                    )
                }
                Text(
                    text = tab.shortLabel,
                    color = if (isSelected) GrowtopiaGoldTrim else RoxTextSecondary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(2.dp)
                        .background(if (isSelected) GrowtopiaGoldBorder else Color.Transparent)
                )
            }
        }
    }
}

@Composable
private fun SettingsHubLandscapeSidebar(
    tabs: List<SettingsTab>,
    selectedTab: SettingsTab,
    onSelectTab: (SettingsTab) -> Unit,
    onNavigateBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(168.dp)
            .fillMaxHeight()
            .background(GrowtopiaPanelBg)
            .border(width = 1.5.dp, color = GrowtopiaWoodDark)
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GrowtopiaWoodButton(
            onClick = onNavigateBack,
            containerColor = GrowtopiaWoodMid,
            topHighlightColor = GrowtopiaWoodLight,
            bottomShadowColor = GrowtopiaWoodDark,
            rivetColor = null,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            accessibilityLabel = "Kembali dari pengaturan"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "← Kembali",
                color = GrowtopiaGoldTrim,
                fontSize = 12.sp
            )
        }

        GrowtopiaOutlinedPixelText(
            text = "PENGATURAN",
            color = GrowtopiaGoldTrim,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
        )

        for (tab in tabs) {
            val isSelected = tab == selectedTab
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .background(if (isSelected) GrowtopiaSlotBg else GrowtopiaPanelBevel)
                    .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight
                    )
                    .semantics {
                        selected = isSelected
                        contentDescription = "Tab ${tab.label}"
                    }
                    .clickable(role = Role.Tab) { onSelectTab(tab) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Canvas(modifier = Modifier.size(14.dp)) {
                    drawSettingsTabPixelIcon(
                        tab = tab,
                        color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                        outlineColor = GrowtopiaOutline
                    )
                }
                GrowtopiaOutlinedPixelText(
                    text = tab.label,
                    color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
    }
}

private fun DrawScope.drawSettingsTabPixelIcon(
    tab: SettingsTab,
    color: Color,
    outlineColor: Color
) {
    val u = (size.minDimension / 7f).coerceAtLeast(1f)
    fun px(x: Int, y: Int, w: Int = 1, h: Int = 1, fill: Color = color) {
        drawRect(
            color = fill,
            topLeft = Offset(x * u, y * u),
            size = Size(w * u, h * u)
        )
    }

    when (tab) {
        SettingsTab.GRAFIK -> {
            // Bintang kilau piksel 7x7
            px(3, 0, 1, 7)
            px(0, 3, 7, 1)
            px(2, 2, 3, 3)
            px(1, 1, 1, 1, outlineColor)
            px(5, 1, 1, 1, outlineColor)
            px(1, 5, 1, 1, outlineColor)
            px(5, 5, 1, 1, outlineColor)
        }
        SettingsTab.SUARA -> {
            // Speaker + gelombang suara piksel
            px(0, 2, 2, 3)
            px(2, 1, 1, 5)
            px(3, 0, 1, 7)
            px(5, 2, 1, 3)
            px(6, 1, 1, 1)
            px(6, 5, 1, 1)
        }
        SettingsTab.KONTROL -> {
            // Ikon D-Pad salib piksel
            px(2, 0, 3, 7, outlineColor)
            px(0, 2, 7, 3, outlineColor)
            px(2, 1, 3, 5)
            px(1, 2, 5, 3)
            px(3, 3, 1, 1, outlineColor)
        }
        SettingsTab.FILE -> {
            // Ikon folder piksel
            px(0, 1, 3, 1)
            px(0, 2, 7, 4)
            px(1, 3, 5, 1, outlineColor)
        }
        SettingsTab.SERVER -> {
            // Ikon rak server 2U piksel 7x7 dengan 2 LED menyala
            px(0, 0, 7, 3)
            px(1, 1, 3, 1, outlineColor)
            px(5, 1, 1, 1, GrowtopiaEmeraldOnline)
            px(0, 3, 7, 1, outlineColor)
            px(0, 4, 7, 3)
            px(1, 5, 3, 1, outlineColor)
            px(5, 5, 1, 1, GrowtopiaGoldTrim)
        }
        SettingsTab.SISTEM -> {
            // Ikon roda gigi piksel
            px(2, 0, 3, 1)
            px(2, 6, 3, 1)
            px(0, 2, 1, 3)
            px(6, 2, 1, 3)
            px(1, 1, 5, 5)
            px(2, 2, 3, 3, outlineColor)
            px(3, 3, 1, 1)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsHubContentPreview() {
    RoxTermTheme {
        SettingsHubContent(
            uiState = SettingsHubUiState(isInitialized = true),
            onNavigateBack = {},
            onEvent = {}
        )
    }
}
