package com.roxymayford.roxterm.ui.export

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import com.roxymayford.roxterm.domain.model.OutboxPreviewState
import com.roxymayford.roxterm.domain.model.OutboxRootKind
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Dialog stateful layar Outbox yang mengatur siklus auto-refresh `30 dtk` berbasis lifecycle foreground
 * (hanya aktif saat layar Outbox terbuka & app terlihat) lalu mendelegasikan tampilan ke [OutboxBrowserDialogContent].
 */
@Composable
fun OutboxBrowserDialog(
    uiState: OutboxUiState,
    onSelectTab: (OutboxSourceTab) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectTypeFilter: (OutboxTypeFilter) -> Unit,
    onCycleSortOrder: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onRefresh: () -> Unit,
    onCheckMtimeAutoRefresh: () -> Unit,
    onNavigateUp: () -> Unit,
    onEntryClick: (OutboxEntry) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onConfirmSensitiveEntry: () -> Unit,
    onDismissSensitiveConfirm: () -> Unit,
    onDismissEntryDetail: () -> Unit,
    onDismissErrorOrBanner: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    totalActiveTransferCount: Int = uiState.activeDownloadCount,
    onOpenTransferQueue: () -> Unit = {},
    onRequestDownload: (OutboxEntry) -> Unit = {},
    onConfirmPendingDownload: () -> Unit = {},
    onDismissPendingDownload: () -> Unit = {},
    onOpenSavedDownload: (DownloadTaskItem) -> Unit = {},
    onShareSavedDownload: (DownloadTaskItem) -> Unit = {},
    onLoadMoreTextPreview: () -> Unit = {},
    onLoadFullResPreview: () -> Unit = {},
    onSelectPdfPagePreview: (Int) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    onToggleSelectionMode: () -> Unit = {},
    onSelectAllEntries: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onDownloadSelected: () -> Unit = {},
    onRequestDownloadDirectory: (OutboxEntry) -> Unit = {},
    onConfirmFolderRecursive: () -> Unit = {},
    onConfirmFolderZip: () -> Unit = {},
    onDismissFolderChoice: () -> Unit = {},
    onConfirmPendingBatchDownload: () -> Unit = {},
    onDismissPendingBatchDownload: () -> Unit = {},
    onOpenInstructionDialog: () -> Unit = {},
    onSelectInstructionAgent: (String) -> Unit = {},
    onUpdateInstructionTemplate: (String) -> Unit = {},
    onConfirmSendInstruction: () -> Unit = {},
    onDismissInstructionDialog: () -> Unit = {},
    onRequestDeleteEntry: (OutboxEntry) -> Unit = {},
    onConfirmDeleteEntry: () -> Unit = {},
    onDismissDeleteEntry: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isLifecycleForeground by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isLifecycleForeground = true
                Lifecycle.Event.ON_STOP -> isLifecycleForeground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val latestAutoRefresh by rememberUpdatedState(onCheckMtimeAutoRefresh)
    LaunchedEffect(
        uiState.isDialogOpen,
        isLifecycleForeground,
        uiState.preferences.autoRefreshEnabled,
        uiState.isSshConnected
    ) {
        if (!uiState.isDialogOpen ||
            !isLifecycleForeground ||
            !uiState.preferences.autoRefreshEnabled ||
            !uiState.isSshConnected
        ) {
            return@LaunchedEffect
        }
        while (true) {
            delay(OutboxPolicy.AUTO_REFRESH_INTERVAL_MS)
            latestAutoRefresh()
        }
    }

    OutboxBrowserDialogContent(
        uiState = uiState,
        onSelectTab = onSelectTab,
        onSearchQueryChanged = onSearchQueryChanged,
        onSelectTypeFilter = onSelectTypeFilter,
        onCycleSortOrder = onCycleSortOrder,
        onToggleShowHidden = onToggleShowHidden,
        onRefresh = onRefresh,
        onNavigateUp = onNavigateUp,
        onEntryClick = onEntryClick,
        onPreviousPage = onPreviousPage,
        onNextPage = onNextPage,
        onConfirmSensitiveEntry = onConfirmSensitiveEntry,
        onDismissSensitiveConfirm = onDismissSensitiveConfirm,
        onDismissEntryDetail = onDismissEntryDetail,
        onDismissErrorOrBanner = onDismissErrorOrBanner,
        onOpenSettings = onOpenSettings,
        onDismiss = onDismiss,
        totalActiveTransferCount = totalActiveTransferCount,
        onOpenTransferQueue = onOpenTransferQueue,
        onRequestDownload = onRequestDownload,
        onConfirmPendingDownload = onConfirmPendingDownload,
        onDismissPendingDownload = onDismissPendingDownload,
        onOpenSavedDownload = onOpenSavedDownload,
        onShareSavedDownload = onShareSavedDownload,
        onLoadMoreTextPreview = onLoadMoreTextPreview,
        onLoadFullResPreview = onLoadFullResPreview,
        onSelectPdfPagePreview = onSelectPdfPagePreview,
        onDismissPreview = onDismissPreview,
        onToggleSelectionMode = onToggleSelectionMode,
        onSelectAllEntries = onSelectAllEntries,
        onClearSelection = onClearSelection,
        onDownloadSelected = onDownloadSelected,
        onRequestDownloadDirectory = onRequestDownloadDirectory,
        onConfirmFolderRecursive = onConfirmFolderRecursive,
        onConfirmFolderZip = onConfirmFolderZip,
        onDismissFolderChoice = onDismissFolderChoice,
        onConfirmPendingBatchDownload = onConfirmPendingBatchDownload,
        onDismissPendingBatchDownload = onDismissPendingBatchDownload,
        onOpenInstructionDialog = onOpenInstructionDialog,
        onSelectInstructionAgent = onSelectInstructionAgent,
        onUpdateInstructionTemplate = onUpdateInstructionTemplate,
        onConfirmSendInstruction = onConfirmSendInstruction,
        onDismissInstructionDialog = onDismissInstructionDialog,
        onRequestDeleteEntry = onRequestDeleteEntry,
        onConfirmDeleteEntry = onConfirmDeleteEntry,
        onDismissDeleteEntry = onDismissDeleteEntry
    )
}

/**
 * Konten stateless & preview-friendly layar daftar Outbox bergaya Growtopia.
 */
@Composable
fun OutboxBrowserDialogContent(
    uiState: OutboxUiState,
    onSelectTab: (OutboxSourceTab) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectTypeFilter: (OutboxTypeFilter) -> Unit,
    onCycleSortOrder: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onRefresh: () -> Unit,
    onNavigateUp: () -> Unit,
    onEntryClick: (OutboxEntry) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onConfirmSensitiveEntry: () -> Unit,
    onDismissSensitiveConfirm: () -> Unit,
    onDismissEntryDetail: () -> Unit,
    onDismissErrorOrBanner: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    totalActiveTransferCount: Int = uiState.activeDownloadCount,
    onOpenTransferQueue: () -> Unit = {},
    onRequestDownload: (OutboxEntry) -> Unit = {},
    onConfirmPendingDownload: () -> Unit = {},
    onDismissPendingDownload: () -> Unit = {},
    onOpenSavedDownload: (DownloadTaskItem) -> Unit = {},
    onShareSavedDownload: (DownloadTaskItem) -> Unit = {},
    onLoadMoreTextPreview: () -> Unit = {},
    onLoadFullResPreview: () -> Unit = {},
    onSelectPdfPagePreview: (Int) -> Unit = {},
    onDismissPreview: () -> Unit = {},
    onToggleSelectionMode: () -> Unit = {},
    onSelectAllEntries: () -> Unit = {},
    onClearSelection: () -> Unit = {},
    onDownloadSelected: () -> Unit = {},
    onRequestDownloadDirectory: (OutboxEntry) -> Unit = {},
    onConfirmFolderRecursive: () -> Unit = {},
    onConfirmFolderZip: () -> Unit = {},
    onDismissFolderChoice: () -> Unit = {},
    onConfirmPendingBatchDownload: () -> Unit = {},
    onDismissPendingBatchDownload: () -> Unit = {},
    onOpenInstructionDialog: () -> Unit = {},
    onSelectInstructionAgent: (String) -> Unit = {},
    onUpdateInstructionTemplate: (String) -> Unit = {},
    onConfirmSendInstruction: () -> Unit = {},
    onDismissInstructionDialog: () -> Unit = {},
    onRequestDeleteEntry: (OutboxEntry) -> Unit = {},
    onConfirmDeleteEntry: () -> Unit = {},
    onDismissDeleteEntry: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    val page = uiState.listingPage
    val canNavigateUp = page != null &&
        page.currentPath != page.rootPath &&
        page.currentPath.startsWith("${page.rootPath}/")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp)
                .widthIn(max = 580.dp)
                .heightIn(max = 720.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutboxHeaderRow(
                    selectedTab = uiState.selectedTab,
                    isLoading = uiState.isLoading,
                    isAutoRefreshing = uiState.isAutoCheckingMtime,
                    onRefresh = onRefresh,
                    onOpenSettings = onOpenSettings,
                    onDismiss = onDismiss
                )

                // Tab sumber: Agent Outbox, Semua, dan Allowlist Read-Only
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (tab in uiState.tabs) {
                        val selected = tab.tabKey == uiState.selectedTab.tabKey
                        val label = when (tab) {
                            is OutboxSourceTab.AllowlistProject -> "${tab.label} [RO]"
                            else -> tab.label
                        }
                        GrowtopiaWoodButton(
                            onClick = { onSelectTab(tab) },
                            containerColor = if (selected) GrowtopiaTealDark else GrowtopiaSlotBg,
                            topHighlightColor = if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = if (selected) GrowtopiaEmeraldOnline else null,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            accessibilityLabel = "Buka tab Outbox $label"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = label,
                                color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Breadcrumb & kembali ke folder induk
                if (page != null) {
                    OutboxBreadcrumbRow(
                        rootPath = page.rootPath,
                        currentPath = page.currentPath,
                        isReadOnly = page.isReadOnly,
                        canNavigateUp = canNavigateUp,
                        onNavigateUp = onNavigateUp
                    )
                }

                // Pencarian, urutan & toggle tersembunyi
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        placeholder = {
                            Text(
                                text = "Cari nama file...",
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = RoxTextPrimary,
                            unfocusedTextColor = RoxTextPrimary,
                            focusedBorderColor = GrowtopiaGoldBorder,
                            unfocusedBorderColor = GrowtopiaPanelHighlight
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    GrowtopiaWoodButton(
                        onClick = onCycleSortOrder,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Ubah urutan: ${uiState.sortOrder.label}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = uiState.sortOrder.label,
                            color = GrowtopiaGoldTrim,
                            fontSize = 10.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onToggleShowHidden,
                        containerColor = if (uiState.preferences.showHiddenFiles) {
                            GrowtopiaAmberAction
                        } else {
                            GrowtopiaSlotBg
                        },
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        accessibilityLabel = "Toggle file tersembunyi"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (uiState.preferences.showHiddenFiles) "Dot:ON" else "Dot:OFF",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onToggleSelectionMode,
                        containerColor = if (uiState.isSelectionMode) {
                            GrowtopiaSapphire
                        } else {
                            GrowtopiaSlotBg
                        },
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        accessibilityLabel = "Mode multi-pilih unduhan"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (uiState.isSelectionMode) "Batal Pilih" else "Pilih",
                            color = if (uiState.isSelectionMode) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                }

                if (uiState.isSelectionMode) {
                    MultiSelectActionBar(
                        selectedCount = uiState.selectedEntriesById.size,
                        selectedBytes = uiState.selectedEntriesById.values.sumOf {
                            if (it.isRegularFile) it.sizeBytes.coerceAtLeast(0L) else 0L
                        },
                        isBusy = uiState.isPreparingBatchDownload,
                        onSelectAll = onSelectAllEntries,
                        onClear = onClearSelection,
                        onDownloadSelected = onDownloadSelected
                    )
                }

                // Filter jenis berkas
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    for (filter in OutboxTypeFilter.entries) {
                        val selected = uiState.typeFilter == filter
                        GrowtopiaWoodButton(
                            onClick = { onSelectTypeFilter(filter) },
                            containerColor = if (selected) GrowtopiaSapphire else GrowtopiaPanelBg,
                            topHighlightColor = if (selected) GrowtopiaSapphireLight else GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            accessibilityLabel = "Filter jenis ${filter.label}"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = filter.label,
                                color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                val banner = uiState.retentionBanner
                val lowDiskMsg = banner.lowDiskWarningText ?: uiState.serverLowDiskBytes?.let { freeBytes ->
                    "Peringatan server: sisa disk ${UploadQuotaPolicy.formatHumanSize(freeBytes)} (< 2 GB); cache thumbnail server ditahan."
                }
                if (lowDiskMsg != null) {
                    OutboxBannerBox(
                        text = lowDiskMsg,
                        isError = true,
                        onDismiss = onDismissErrorOrBanner
                    )
                }

                if (banner.expiringWarningText != null) {
                    OutboxBannerBox(
                        text = banner.expiringWarningText,
                        isError = false,
                        onDismiss = onDismissErrorOrBanner
                    )
                } else if (banner.retentionSummaryText != null) {
                    Text(
                        text = banner.retentionSummaryText,
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }

                if (uiState.errorMessage != null) {
                    OutboxBannerBox(
                        text = uiState.errorMessage,
                        isError = true,
                        onDismiss = onDismissErrorOrBanner
                    )
                } else if (uiState.statusBanner != null) {
                    OutboxBannerBox(
                        text = uiState.statusBanner,
                        isError = false,
                        onDismiss = onDismissErrorOrBanner
                    )
                }

                // Daftar utama (LazyColumn maks 500 entri/halaman)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(min = 180.dp, max = 380.dp)
                        .background(GrowtopiaSlotBg)
                        .border(1.dp, GrowtopiaPanelHighlight)
                ) {
                    when {
                        uiState.isLoading && (page == null || page.entries.isEmpty()) -> {
                            Text(
                                text = "Memindai isi Outbox lewat SFTP (lstat/readdir)...",
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                        page == null || page.entries.isEmpty() -> {
                            val emptyMsg = if (!uiState.isSshConnected) {
                                "Koneksi SSH belum aktif."
                            } else if (uiState.searchQuery.isNotBlank() || uiState.typeFilter != OutboxTypeFilter.ALL) {
                                "Tidak ada berkas yang cocok dengan pencarian/filter saat ini."
                            } else if (uiState.selectedTab.rootKind == OutboxRootKind.ALLOWLIST_PROJECT) {
                                "Folder proyek allowlist kosong atau hanya berisi subfolder tersembunyi."
                            } else {
                                "Outbox masih kosong.\nSimpan hasil kerja agent di ~/roxterm-outbox/<nama-sesi>/."
                            }
                            Text(
                                text = emptyMsg,
                                color = RoxTextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                        else -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(
                                    items = page.entries,
                                    key = { it.id }
                                ) { entry ->
                                    OutboxEntryRow(
                                        entry = entry,
                                        showAgentTag = uiState.selectedTab.rootKind == OutboxRootKind.ALL_OUTBOX,
                                        isSelectionMode = uiState.isSelectionMode,
                                        isSelected = uiState.selectedEntriesById.containsKey(entry.id),
                                        onClick = { onEntryClick(entry) },
                                        onQuickDownload = {
                                            if (entry.isDirectory) {
                                                onRequestDownloadDirectory(entry)
                                            } else {
                                                onRequestDownload(entry)
                                            }
                                        },
                                        onQuickDelete = if (!uiState.isSelectionMode && entry.isDirectory && !entry.isReadOnly) {
                                            { onRequestDeleteEntry(entry) }
                                        } else {
                                            null
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Footer paginasi 500 entri & ringkasan keamanan
                if (page != null) {
                    OutboxFooterBar(
                        pageIndex = page.pageIndex,
                        totalPages = page.totalPages,
                        totalFilteredCount = page.totalFilteredCount,
                        hiddenFilteredCount = page.hiddenFilteredCount,
                        autoRefreshEnabled = uiState.preferences.autoRefreshEnabled,
                        hasPreviousPage = page.hasPreviousPage,
                        hasNextPage = page.hasNextPage,
                        onPreviousPage = onPreviousPage,
                        onNextPage = onNextPage
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaWoodButton(
                        onClick = onOpenInstructionDialog,
                        enabled = uiState.isSshConnected && uiState.knownAgents.isNotEmpty(),
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        accessibilityLabel = "Sisipkan instruksi Outbox ke prompt agen tmux"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Kirim Instruksi",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    val savedTotal = uiState.savedDownloadsByRemotePath.size
                    val queueButtonLabel = when {
                        totalActiveTransferCount > 0 -> "Antrean & Unduhan ($totalActiveTransferCount aktif)"
                        savedTotal > 0 -> "Antrean & Unduhan ($savedTotal tersimpan)"
                        else -> "Antrean & Unduhan"
                    }
                    GrowtopiaWoodButton(
                        onClick = onOpenTransferQueue,
                        containerColor = GrowtopiaTealDark,
                        topHighlightColor = GrowtopiaTealTrim,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = if (totalActiveTransferCount > 0) GrowtopiaEmeraldOnline else GrowtopiaGoldBorder,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        accessibilityLabel = "Buka layar antrean transfer dan riwayat unduhan"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = queueButtonLabel,
                            color = GrowtopiaGoldTrim,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    val pendingSensitive = uiState.sensitiveConfirmEntry
    if (pendingSensitive != null) {
        SensitiveOrRiskyEntryConfirmDialog(
            entry = pendingSensitive,
            onConfirm = onConfirmSensitiveEntry,
            onDismiss = onDismissSensitiveConfirm
        )
    }

    val pendingDownload = uiState.pendingDownloadConfirm
    if (pendingDownload != null) {
        PendingDownloadConfirmDialog(
            pending = pendingDownload,
            onConfirm = onConfirmPendingDownload,
            onDismiss = onDismissPendingDownload
        )
    }

    val pendingFolderChoice = uiState.pendingFolderDownloadChoice
    if (pendingFolderChoice != null) {
        FolderDownloadChoiceDialog(
            folderEntry = pendingFolderChoice,
            onDownloadRecursive = onConfirmFolderRecursive,
            onDownloadZip = onConfirmFolderZip,
            onDismiss = onDismissFolderChoice
        )
    }

    val pendingBatch = uiState.pendingBatchDownloadConfirm
    if (pendingBatch != null) {
        PendingBatchDownloadConfirmDialog(
            pending = pendingBatch,
            onConfirm = onConfirmPendingBatchDownload,
            onDismiss = onDismissPendingBatchDownload
        )
    }

    val previewEntry = when (val p = uiState.previewState) {
        OutboxPreviewState.Closed -> null
        is OutboxPreviewState.Loading -> p.entry
        is OutboxPreviewState.TextReady -> p.entry
        is OutboxPreviewState.BinaryRejected -> p.entry
        is OutboxPreviewState.ImageReady -> p.entry
        is OutboxPreviewState.PdfReady -> p.entry
        is OutboxPreviewState.VideoReady -> p.entry
        is OutboxPreviewState.ArchiveReady -> p.entry
        is OutboxPreviewState.MetadataOnly -> p.entry
    }
    if (previewEntry != null) {
        OutboxPreviewDialog(
            previewState = uiState.previewState,
            savedDownload = uiState.savedDownloadsByRemotePath[previewEntry.remotePath]
                ?.takeIf { it.remoteModifiedAtEpochSec == previewEntry.modifiedAtEpochSec },
            onLoadMoreText = onLoadMoreTextPreview,
            onLoadFullResImage = onLoadFullResPreview,
            onSelectPdfPage = onSelectPdfPagePreview,
            onRequestDownload = onRequestDownload,
            onOpenSavedDownload = onOpenSavedDownload,
            onShareSavedDownload = onShareSavedDownload,
            onDismiss = onDismissPreview,
            onRequestDelete = onRequestDeleteEntry
        )
    }

    val detailEntry = uiState.selectedEntryDetail
    if (detailEntry != null) {
        OutboxEntryDetailDialog(
            entry = detailEntry,
            savedTask = uiState.savedDownloadsByRemotePath[detailEntry.remotePath]
                ?.takeIf { it.remoteModifiedAtEpochSec == detailEntry.modifiedAtEpochSec },
            onRequestDownload = { onRequestDownload(detailEntry) },
            onRequestDelete = { onRequestDeleteEntry(detailEntry) },
            onOpenSavedDownload = onOpenSavedDownload,
            onShareSavedDownload = onShareSavedDownload,
            onDismiss = onDismissEntryDetail
        )
    }

    val pendingDelete = uiState.pendingDeleteEntry
    if (pendingDelete != null) {
        DeleteOutboxFileConfirmDialog(
            entry = pendingDelete,
            isDeleting = uiState.isDeletingRemoteEntry,
            onConfirm = onConfirmDeleteEntry,
            onDismiss = onDismissDeleteEntry
        )
    }

    val instructionDialog = uiState.instructionDialogState
    if (instructionDialog != null) {
        OutboxInstructionModal(
            state = instructionDialog,
            onSelectAgent = onSelectInstructionAgent,
            onTemplateChanged = onUpdateInstructionTemplate,
            onConfirmSend = onConfirmSendInstruction,
            onDismiss = onDismissInstructionDialog
        )
    }
}

@Composable
private fun OutboxInstructionModal(
    state: OutboxInstructionDialogState,
    onSelectAgent: (String) -> Unit,
    onTemplateChanged: (String) -> Unit,
    onConfirmSend: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 18.dp)
                .widthIn(max = 460.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaWoodMid,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "KIRIM INSTRUKSI OUTBOX",
                    color = GrowtopiaGoldTrim,
                    fontFamily = RoxPixelDisplayFamily,
                    fontSize = 14.sp
                )
                Text(
                    text = "Disisipkan sebagai teks literal (send-keys -l) ke prompt agen tanpa menekan Enter otomatis.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                if (state.availableAgents.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (agent in state.availableAgents) {
                            val selected = agent == state.targetAgent
                            GrowtopiaWoodButton(
                                onClick = { onSelectAgent(agent) },
                                containerColor = if (selected) GrowtopiaSapphire else GrowtopiaSlotBg,
                                topHighlightColor = if (selected) GrowtopiaSapphireLight else GrowtopiaPanelHighlight,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
                                accessibilityLabel = "Pilih agen $agent untuk instruksi Outbox"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = agent,
                                    color = if (selected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = state.customTemplate,
                    onValueChange = onTemplateChanged,
                    label = {
                        Text(
                            text = "Template ({outbox_dir}, {agent})",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = GrowtopiaBubbleWhite,
                        unfocusedTextColor = GrowtopiaBubbleWhite,
                        focusedBorderColor = GrowtopiaGoldBorder,
                        unfocusedBorderColor = GrowtopiaPanelHighlight,
                        focusedContainerColor = GrowtopiaSlotBg,
                        unfocusedContainerColor = GrowtopiaSlotBg
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaSlotBg)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(8.dp)
                ) {
                    Text(
                        text = state.previewText,
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        enabled = !state.isSending,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batal menyisipkan instruksi Outbox"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirmSend,
                        enabled = !state.isSending,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldBorder,
                        accessibilityLabel = "Sisipkan instruksi Outbox ke prompt tanpa Enter"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (state.isSending) "Menyisipkan..." else "Sisipkan (Tanpa Enter)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboxHeaderRow(
    selectedTab: OutboxSourceTab,
    isLoading: Boolean,
    isAutoRefreshing: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            GrowtopiaOutlinedPixelText(
                text = when (selectedTab) {
                    is OutboxSourceTab.AgentOutbox -> "OUTBOX: ${selectedTab.sessionName}"
                    OutboxSourceTab.AllOutbox -> "OUTBOX: SEMUA AGENT"
                    is OutboxSourceTab.AllowlistProject -> "ALLOWLIST (RO): ${selectedTab.label}"
                },
                color = GrowtopiaGoldTrim,
                fontSize = 14.sp
            )
            val statusSub = when {
                isLoading -> "Memuat daftar SFTP..."
                isAutoRefreshing -> "Mengecek mtime folder..."
                else -> "SFTP lstat/readdir • anti-symlink aktif"
            }
            Text(
                text = statusSub,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GrowtopiaWoodButton(
                onClick = onRefresh,
                enabled = !isLoading,
                containerColor = GrowtopiaEmeraldDeep,
                topHighlightColor = GrowtopiaEmeraldOnline,
                bottomShadowColor = GrowtopiaTealDark,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Segarkan daftar Outbox"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (isLoading) "..." else "Segarkan",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 10.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onOpenSettings,
                containerColor = GrowtopiaWoodMid,
                topHighlightColor = GrowtopiaGoldBorder,
                bottomShadowColor = GrowtopiaWoodDark,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Pengaturan Outbox dan allowlist"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Opsi",
                    color = GrowtopiaGoldTrim,
                    fontSize = 10.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onDismiss,
                containerColor = GrowtopiaCrimsonDark,
                topHighlightColor = GrowtopiaCrimson,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Tutup layar Outbox"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "X",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun OutboxBreadcrumbRow(
    rootPath: String,
    currentPath: String,
    isReadOnly: Boolean,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit
) {
    val displayRel = if (currentPath == rootPath) {
        rootPath
    } else {
        "$rootPath/${currentPath.removePrefix("$rootPath/")}"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaPanelBevel)
            .border(1.dp, GrowtopiaPanelHighlight)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (canNavigateUp) {
            GrowtopiaWoodButton(
                onClick = onNavigateUp,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                accessibilityLabel = "Kembali ke folder induk"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Naik",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 10.sp
                )
            }
        }
        Text(
            text = displayRel,
            color = GrowtopiaGoldTrim,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isReadOnly) {
            Text(
                text = "READ-ONLY",
                color = GrowtopiaTealTrim,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun OutboxEntryRow(
    entry: OutboxEntry,
    showAgentTag: Boolean,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onQuickDownload: () -> Unit = {},
    onQuickDelete: (() -> Unit)? = null
) {
    val badgeLabel = when {
        entry.isBlockedSymlink -> "LINK!"
        entry.isDirectory -> "DIR"
        entry.typeFilter == OutboxTypeFilter.TEXT_CODE -> "TXT"
        entry.typeFilter == OutboxTypeFilter.IMAGE -> "IMG"
        entry.typeFilter == OutboxTypeFilter.PDF -> "PDF"
        entry.typeFilter == OutboxTypeFilter.VIDEO -> "VID"
        entry.typeFilter == OutboxTypeFilter.ARCHIVE -> "ARC"
        else -> "FILE"
    }
    val badgeColor = when {
        entry.isBlockedSymlink || entry.isRisky || entry.isSensitive -> GrowtopiaCrimson
        entry.isDirectory -> GrowtopiaGoldBorder
        entry.typeFilter == OutboxTypeFilter.IMAGE -> GrowtopiaEmeraldOnline
        entry.typeFilter == OutboxTypeFilter.PDF -> GrowtopiaAmberAction
        else -> GrowtopiaTealTrim
    }
    val retentionText = entry.retentionDaysRemaining?.let { days ->
        if (days <= 0) "terhapus < 1 hari" else "terhapus dalam $days hari"
    }
    val sizeText = if (entry.isDirectory) "Folder" else UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)
    val timeText = formatUtcMinute(entry.modifiedAtEpochSec)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(if (isSelected) Color(0xFF1A2D45) else GrowtopiaPanelBg)
            .border(
                width = 1.dp,
                color = when {
                    isSelected -> GrowtopiaGoldBorder
                    entry.isSensitive || entry.isRisky -> RoxStatusApproval
                    else -> GrowtopiaPanelHighlight
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Text(
                text = when {
                    entry.isBlockedSymlink -> "[X]"
                    isSelected -> "[✓]"
                    else -> "[ ]"
                },
                color = when {
                    entry.isBlockedSymlink -> RoxTextSecondary
                    isSelected -> GrowtopiaGoldTrim
                    else -> GrowtopiaBubbleWhite
                },
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
        Box(
            modifier = Modifier
                .background(GrowtopiaOutline)
                .border(1.dp, badgeColor)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeLabel,
                color = badgeColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.displayName,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (showAgentTag && !entry.agentSession.isNullOrBlank()) {
                    Text(
                        text = "[${entry.agentSession}]",
                        color = GrowtopiaGoldTrim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    )
                }
            }
            val metaParts = buildList {
                add(sizeText)
                add(timeText)
                if (retentionText != null) add(retentionText)
                if (entry.isReadOnly) add("RO")
            }.joinToString(" • ")
            Text(
                text = metaParts,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.isSensitive || entry.isRisky || entry.hasHostileDisplayName) {
                val warnTags = buildList {
                    if (entry.isSensitive) add("SENSITIF")
                    if (entry.isRisky) add("BERISIKO")
                    if (entry.hasHostileDisplayName) add("NAMA DISANITASI")
                }.joinToString(" • ")
                Text(
                    text = warnTags,
                    color = RoxStatusApproval,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp
                )
            }
        }
        if (!isSelectionMode && !entry.isBlockedSymlink && (entry.isRegularFile || entry.isDirectory)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GrowtopiaWoodButton(
                    onClick = onQuickDownload,
                    containerColor = if (entry.isDirectory) GrowtopiaTealDark else GrowtopiaEmeraldDeep,
                    topHighlightColor = if (entry.isDirectory) GrowtopiaTealTrim else GrowtopiaEmeraldOnline,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    accessibilityLabel = if (entry.isDirectory) {
                        "Unduh folder ${entry.displayName}"
                    } else {
                        "Unduh ${entry.displayName}"
                    }
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (entry.isDirectory) "↓Dir" else "↓",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
                if (onQuickDelete != null) {
                    GrowtopiaWoodButton(
                        onClick = onQuickDelete,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        accessibilityLabel = "Hapus folder ${entry.displayName} dari Outbox server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiSelectActionBar(
    selectedCount: Int,
    selectedBytes: Long,
    isBusy: Boolean,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onDownloadSelected: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF15263B))
            .border(1.dp, GrowtopiaSapphireLight)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isBusy) {
                "Memindai pilihan..."
            } else {
                "$selectedCount dipilih • ${UploadQuotaPolicy.formatHumanSize(selectedBytes)}"
            },
            color = GrowtopiaGoldTrim,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            modifier = Modifier.weight(1f)
        )
        GrowtopiaWoodButton(
            onClick = onSelectAll,
            enabled = !isBusy,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            accessibilityLabel = "Pilih semua entri halaman ini"
        ) {
            GrowtopiaOutlinedPixelText(text = "Semua", fontSize = 10.sp)
        }
        GrowtopiaWoodButton(
            onClick = onClear,
            enabled = !isBusy && selectedCount > 0,
            containerColor = GrowtopiaPanelBevel,
            topHighlightColor = GrowtopiaPanelHighlight,
            bottomShadowColor = GrowtopiaOutline,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            accessibilityLabel = "Bersihkan pilihan"
        ) {
            GrowtopiaOutlinedPixelText(text = "Reset", fontSize = 10.sp)
        }
        GrowtopiaWoodButton(
            onClick = onDownloadSelected,
            enabled = !isBusy && selectedCount > 0,
            containerColor = GrowtopiaEmeraldDeep,
            topHighlightColor = GrowtopiaEmeraldOnline,
            bottomShadowColor = GrowtopiaTealDark,
            rivetColor = null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            accessibilityLabel = "Unduh seluruh file dan folder terpilih"
        ) {
            GrowtopiaOutlinedPixelText(
                text = "Unduh ($selectedCount)",
                color = GrowtopiaBubbleWhite,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun FolderDownloadChoiceDialog(
    folderEntry: OutboxEntry,
    onDownloadRecursive: () -> Unit,
    onDownloadZip: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaTealDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "UNDUH FOLDER",
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Text(
                    text = "Folder '${folderEntry.displayName}':\n" +
                        "• Rekursif per file (disarankan): resume & SHA-256 per file, nol beban CPU server (maks 2.000 file).\n" +
                        "• ZIP_STORED server: arsip tunggal tanpa kompresi (hanya <= 200 MB & <= 1.000 file), otomatis dihapus dari server sesudah diunduh.",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDownloadRecursive,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Unduh isi folder secara rekursif per file"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Rekursif per File (Disarankan)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onDownloadZip,
                        containerColor = GrowtopiaSapphire,
                        topHighlightColor = GrowtopiaSapphireLight,
                        bottomShadowColor = GrowtopiaOutline,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Kemas folder di server sebagai ZIP_STORED lalu unduh"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Kemas ZIP di Server (STORED)",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        modifier = Modifier.fillMaxWidth(),
                        accessibilityLabel = "Batalkan pilihan unduh folder"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingBatchDownloadConfirmDialog(
    pending: PendingBatchDownloadConfirm,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = if (pending.needsRiskConfirm) GrowtopiaCrimsonDark else GrowtopiaTealDark,
            highlightColor = if (pending.needsRiskConfirm) GrowtopiaCrimson else GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "KONFIRMASI BATCH UNDUHAN",
                    color = if (pending.needsRiskConfirm) GrowtopiaCrimson else GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                val infoLines = buildList {
                    add(
                        "Total ${pending.files.size} berkas " +
                            "(${UploadQuotaPolicy.formatHumanSize(pending.totalBytes)}) akan diunduh ke Download/roxterm/."
                    )
                    if (pending.needsRiskConfirm) {
                        add("• Berisi berkas sensitif/eksekusi berisiko (.env/key/.apk/.sh). File berisiko hanya menyediakan Bagikan.")
                    }
                    if (pending.needsCellularConfirm) {
                        add("• Total ukuran > 100 MB dan koneksi saat ini berkuota seluler.")
                    }
                    if (pending.skippedSymlinks > 0) {
                        add("• ${pending.skippedSymlinks} symlink dilewati demi keamanan.")
                    }
                    if (pending.skippedOversizedNames.isNotEmpty()) {
                        add("• ${pending.skippedOversizedNames.size} berkas > 2 GB dilewati.")
                    }
                }.joinToString("\n")
                Text(
                    text = infoLines,
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batalkan batch unduhan"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        accessibilityLabel = "Konfirmasi dan antrekan seluruh berkas"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Antrekan (${pending.files.size})",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboxFooterBar(
    pageIndex: Int,
    totalPages: Int,
    totalFilteredCount: Int,
    hiddenFilteredCount: Int,
    autoRefreshEnabled: Boolean,
    hasPreviousPage: Boolean,
    hasNextPage: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider(color = GrowtopiaWoodDark)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val hiddenNote = if (hiddenFilteredCount > 0) " • $hiddenFilteredCount tersembunyi" else ""
            val autoNote = if (autoRefreshEnabled) " • Auto 30d" else ""
            Text(
                text = "Total $totalFilteredCount entri$hiddenNote$autoNote",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (totalPages > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaWoodButton(
                        onClick = onPreviousPage,
                        enabled = hasPreviousPage,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        accessibilityLabel = "Halaman sebelumnya"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "<", fontSize = 10.sp)
                    }
                    Text(
                        text = "Hal ${pageIndex + 1}/$totalPages",
                        color = GrowtopiaGoldTrim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                    GrowtopiaWoodButton(
                        onClick = onNextPage,
                        enabled = hasNextPage,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        accessibilityLabel = "Muat 500 entri berikutnya"
                    ) {
                        GrowtopiaOutlinedPixelText(text = ">", fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboxBannerBox(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val bg = if (isError) Color(0xFF331520) else Color(0xFF2D2312)
    val border = if (isError) RoxStatusError else RoxStatusApproval
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .border(1.dp, border)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = if (isError) RoxStatusError else GrowtopiaGoldTrim,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Tutup",
            color = GrowtopiaBubbleWhite,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            modifier = Modifier.clickable(onClick = onDismiss)
        )
    }
}

@Composable
private fun SensitiveOrRiskyEntryConfirmDialog(
    entry: OutboxEntry,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = GrowtopiaCrimson,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = if (entry.isSensitive) "PERINGATAN FILE SENSITIF" else "PERINGATAN FILE BERISIKO",
                    color = GrowtopiaCrimson,
                    fontSize = 14.sp
                )
                val reason = if (entry.isSensitive) {
                    "File '${entry.displayName}' berpola sensitif (kunci/env/kredensial). Pastikan Anda memang ingin melihat detailnya."
                } else {
                    "File '${entry.displayName}' termasuk file eksekusi/skrip berisiko. Jangan pernah menjalankannya secara otomatis."
                }
                Text(
                    text = reason,
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batal buka file sensitif"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        accessibilityLabel = "Lanjut lihat metadata file"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Lanjutkan", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingDownloadConfirmDialog(
    pending: PendingDownloadConfirm,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = GrowtopiaCrimson,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val title = when {
                    pending.needsRiskConfirm && pending.needsCellularConfirm ->
                        "KONFIRMASI UNDUHAN BERISIKO & SELULER"
                    pending.needsRiskConfirm ->
                        if (pending.entry.isRisky) "KONFIRMASI FILE BERISIKO" else "KONFIRMASI FILE SENSITIF"
                    else -> "KONFIRMASI DATA SELULER (> 100 MB)"
                }
                GrowtopiaOutlinedPixelText(
                    text = title,
                    color = if (pending.needsRiskConfirm) GrowtopiaCrimson else GrowtopiaGoldTrim,
                    fontSize = 13.sp
                )
                val sizeLabel = UploadQuotaPolicy.formatHumanSize(pending.entry.sizeBytes)
                val body = buildString {
                    append("Berkas: ${pending.entry.displayName} ($sizeLabel)\n")
                    if (pending.needsRiskConfirm) {
                        append(
                            if (pending.entry.isRisky) {
                                "• File bertipe eksekusi/skrip berisiko. RoxTerm tidak pernah membuka otomatis; hanya tombol Bagikan yang tersedia.\n"
                            } else {
                                "• File terdeteksi sebagai file sensitif/kredensial (.env/key). Pastikan sumbernya memang diminta.\n"
                            }
                        )
                    }
                    if (pending.needsCellularConfirm) {
                        append("• Ukuran melebihi 100 MB dan perangkat tidak berada di jaringan Wi-Fi/unmetered.")
                    }
                }.trim()
                Text(
                    text = body,
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batalkan unduhan"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        containerColor = if (pending.needsRiskConfirm) {
                            GrowtopiaCrimsonDark
                        } else {
                            GrowtopiaEmeraldDeep
                        },
                        topHighlightColor = if (pending.needsRiskConfirm) {
                            GrowtopiaCrimson
                        } else {
                            GrowtopiaEmeraldOnline
                        },
                        bottomShadowColor = GrowtopiaOutline,
                        accessibilityLabel = "Setujui dan mulai unduh ke Downloads"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Unduh Sekarang", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun OutboxEntryDetailDialog(
    entry: OutboxEntry,
    savedTask: DownloadTaskItem? = null,
    onRequestDownload: () -> Unit = {},
    onRequestDelete: () -> Unit = {},
    onOpenSavedDownload: (DownloadTaskItem) -> Unit = {},
    onShareSavedDownload: (DownloadTaskItem) -> Unit = {},
    onDismiss: () -> Unit
) {
    val withinSizeLimit = entry.isRegularFile &&
        entry.sizeBytes <= DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES
    Dialog(onDismissRequest = onDismiss) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "DETAIL BERKAS OUTBOX",
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Text(
                    text = entry.displayName,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "Path: ${entry.remotePath}\n" +
                        "Ukuran: ${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)}\n" +
                        "Diubah: ${formatUtcMinute(entry.modifiedAtEpochSec)}\n" +
                        "Kategori: ${entry.typeFilter.label}" +
                        (entry.retentionDaysRemaining?.let { "\nRetensi: terhapus dalam $it hari" }.orEmpty()),
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                if (savedTask != null) {
                    val verifyNote = if (savedTask.verificationStatus == DownloadVerificationStatus.VERIFIED) {
                        "✓ SHA-256 Terverifikasi"
                    } else {
                        "⚠ Verifikasi SHA-256 Dilewati"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaSlotBg)
                            .border(1.dp, GrowtopiaEmeraldOnline)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Tersimpan di ${savedTask.savedRelativePath}${savedTask.savedDisplayName}",
                            color = GrowtopiaBubbleWhite,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        Text(
                            text = verifyNote,
                            color = if (savedTask.verificationStatus == DownloadVerificationStatus.VERIFIED) {
                                GrowtopiaEmeraldOnline
                            } else {
                                RoxStatusApproval
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (savedTask.canOpenDirectly) {
                                GrowtopiaWoodButton(
                                    onClick = { onOpenSavedDownload(savedTask) },
                                    containerColor = GrowtopiaEmeraldDeep,
                                    topHighlightColor = GrowtopiaEmeraldOnline,
                                    bottomShadowColor = GrowtopiaTealDark,
                                    rivetColor = null,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    accessibilityLabel = "Buka berkas hasil unduhan"
                                ) {
                                    GrowtopiaOutlinedPixelText(text = "Buka", fontSize = 11.sp)
                                }
                            }
                            GrowtopiaWoodButton(
                                onClick = { onShareSavedDownload(savedTask) },
                                containerColor = GrowtopiaSapphire,
                                topHighlightColor = GrowtopiaSapphireLight,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = null,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                accessibilityLabel = "Bagikan berkas via Share Sheet"
                            ) {
                                GrowtopiaOutlinedPixelText(text = "Bagikan", fontSize = 11.sp)
                            }
                        }
                    }
                }
                val policyHint = when {
                    entry.sizeBytes > DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES ->
                        "Ukuran melebihi batas maksimal 2 GB per file unduhan."
                    entry.isRisky ->
                        "File berisiko: membutuhkan konfirmasi sebelum unduh dan hanya menyediakan tombol Bagikan."
                    else ->
                        "Disimpan ke Download/roxterm/ melalui MediaStore dengan verifikasi sha256sum server."
                }
                Text(
                    text = policyHint,
                    color = if (entry.isRisky || !withinSizeLimit) RoxStatusApproval else GrowtopiaTealTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    if (entry.isRegularFile && !entry.isReadOnly) {
                        GrowtopiaWoodButton(
                            onClick = onRequestDelete,
                            containerColor = GrowtopiaCrimsonDark,
                            topHighlightColor = GrowtopiaCrimson,
                            bottomShadowColor = GrowtopiaOutline,
                            rivetColor = null,
                            accessibilityLabel = "Hapus ${entry.displayName} dari Outbox server"
                        ) {
                            GrowtopiaOutlinedPixelText(text = "Hapus", fontSize = 11.sp)
                        }
                    }
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Tutup detail berkas"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Tutup", fontSize = 11.sp)
                    }
                    if (entry.isRegularFile) {
                        GrowtopiaWoodButton(
                            onClick = onRequestDownload,
                            enabled = withinSizeLimit,
                            containerColor = GrowtopiaEmeraldDeep,
                            topHighlightColor = GrowtopiaEmeraldOnline,
                            bottomShadowColor = GrowtopiaTealDark,
                            accessibilityLabel = "Unduh ${entry.displayName} ke folder Downloads HP"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Unduh ke Downloads",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteOutboxFileConfirmDialog(
    entry: OutboxEntry,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = { if (!isDeleting) onDismiss() }) {
        GrowtopiaFramePanel(
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaCrimsonDark,
            highlightColor = GrowtopiaCrimson,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = if (entry.isDirectory) "HAPUS FOLDER DI SERVER?" else "HAPUS BERKAS DI SERVER?",
                    color = GrowtopiaCrimson,
                    fontSize = 14.sp
                )
                val bodyText = if (entry.isDirectory) {
                    "Folder: ${entry.displayName}\n" +
                        "Path: ${entry.remotePath}\n\n" +
                        "Tindakan ini menghapus permanen folder ini beserta seluruh berkas dan subfolder di dalamnya dari ~/roxterm-outbox/ server lewat SFTP (tanpa wildcard dan tanpa mengikuti symlink)."
                } else {
                    "Berkas: ${entry.displayName}\n" +
                        "Path: ${entry.remotePath}\n" +
                        "Ukuran: ${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)}\n\n" +
                        "Tindakan ini menghapus permanen satu berkas ini dari ~/roxterm-outbox/ server lewat SFTP (tanpa wildcard)."
                }
                Text(
                    text = bodyText,
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        enabled = !isDeleting,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batal hapus berkas server"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        enabled = !isDeleting,
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = GrowtopiaGoldBorder,
                        accessibilityLabel = "Hapus permanen ${entry.displayName} di server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (isDeleting) "Menghapus..." else "Hapus Permanen",
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

private val utcMinuteFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC)

private fun formatUtcMinute(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "-"
    return utcMinuteFormatter.format(Instant.ofEpochSecond(epochSeconds))
}
