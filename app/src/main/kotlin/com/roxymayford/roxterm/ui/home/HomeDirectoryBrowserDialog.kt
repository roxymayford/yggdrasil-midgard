package com.roxymayford.roxterm.ui.home

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.domain.model.HomeDirectoryEntry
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
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Dialog penjelajah direktori `$HOME` (`~`) yang diakses lewat Menu Kerajaan (Home).
 * Hanya mendukung melihat direktori/berkas dan membuat folder baru (`+ Folder`), tanpa tombol hapus.
 */
@Composable
fun HomeDirectoryBrowserDialog(
    uiState: HomeDirectoryUiState,
    onSearchQueryChanged: (String) -> Unit,
    onSelectTypeFilter: (OutboxTypeFilter) -> Unit,
    onCycleSortOrder: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onRefresh: () -> Unit,
    onNavigateUp: () -> Unit,
    onEntryClick: (HomeDirectoryEntry) -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onOpenCreateFolder: () -> Unit,
    onCreateFolderDraftChanged: (String) -> Unit,
    onConfirmCreateFolder: () -> Unit,
    onDismissCreateFolder: () -> Unit,
    onDismissFileInfo: () -> Unit,
    onCreateAgentHere: () -> Unit,
    onDismissBanner: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!uiState.isDialogOpen) return

    val listState = rememberLazyListState()
    val page = uiState.listingPage
    val canNavigateUp = page != null &&
        page.currentPath != page.homeRealPath &&
        page.currentPath.startsWith("${page.homeRealPath}/")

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
                HomeDirectoryHeaderRow(
                    isLoading = uiState.isLoading,
                    isSshConnected = uiState.isSshConnected,
                    onOpenCreateFolder = onOpenCreateFolder,
                    onRefresh = onRefresh,
                    onDismiss = onDismiss
                )

                if (page != null) {
                    HomeDirectoryBreadcrumbRow(
                        homeRealPath = page.homeRealPath,
                        currentPath = page.currentPath,
                        canNavigateUp = canNavigateUp,
                        onNavigateUp = onNavigateUp
                    )
                }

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
                                text = "Cari folder atau file...",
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
                        containerColor = if (uiState.showHiddenFiles) {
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
                            text = if (uiState.showHiddenFiles) "Dot:ON" else "Dot:OFF",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                }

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

                if (uiState.errorMessage != null) {
                    HomeBannerBox(
                        text = uiState.errorMessage,
                        isError = true,
                        onDismiss = onDismissBanner
                    )
                } else if (uiState.statusBanner != null) {
                    HomeBannerBox(
                        text = uiState.statusBanner,
                        isError = false,
                        onDismiss = onDismissBanner
                    )
                }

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
                                text = "Memindai isi direktori \$HOME (~) lewat SFTP...",
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                        page == null || page.entries.isEmpty() -> {
                            val emptyMsg = when {
                                !uiState.isSshConnected -> "Koneksi SSH belum aktif."
                                uiState.searchQuery.isNotBlank() || uiState.typeFilter != OutboxTypeFilter.ALL ->
                                    "Tidak ada folder atau berkas yang cocok dengan pencarian/filter saat ini."
                                else -> "Folder ini kosong.\nGunakan tombol '+ Folder' untuk membuat direktori baru."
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
                                    HomeDirectoryEntryRow(
                                        entry = entry,
                                        onClick = { onEntryClick(entry) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (page != null) {
                    HomeDirectoryFooterBar(
                        pageIndex = page.pageIndex,
                        totalPages = page.totalPages,
                        totalFilteredCount = page.totalFilteredCount,
                        hiddenFilteredCount = page.hiddenFilteredCount,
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
                        onClick = onOpenCreateFolder,
                        enabled = uiState.isSshConnected && !uiState.isCreatingDirectory,
                        containerColor = GrowtopiaAmberAction,
                        topHighlightColor = GrowtopiaGoldBorder,
                        bottomShadowColor = GrowtopiaCrimsonDark,
                        rivetColor = GrowtopiaGoldTrim,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        accessibilityLabel = "Buat folder baru di direktori Home ini"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "+ Buat Folder",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                    GrowtopiaWoodButton(
                        onClick = onCreateAgentHere,
                        enabled = uiState.isSshConnected && page != null,
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldBorder,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        accessibilityLabel = "Buat sesi agen baru di direktori ini"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "+ Agen di Sini",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    if (uiState.showCreateFolderModal) {
        val parentLabel = page?.let { formatHomeDisplayPath(it.currentPath, it.homeRealPath) } ?: "~"
        CreateHomeFolderDialog(
            parentDisplayPath = parentLabel,
            folderNameDraft = uiState.createFolderDraft,
            isCreating = uiState.isCreatingDirectory,
            errorMessage = uiState.createFolderError,
            onDraftChanged = onCreateFolderDraftChanged,
            onConfirm = onConfirmCreateFolder,
            onDismiss = onDismissCreateFolder
        )
    }

    val infoEntry = uiState.selectedFileInfo
    if (infoEntry != null) {
        HomeFileInfoDialog(
            entry = infoEntry,
            onDismiss = onDismissFileInfo
        )
    }
}

/**
 * Dialog modal bersama bergaya Growtopia untuk memasukkan nama folder baru di bawah `$HOME` (`~`).
 * Dipakai baik dari penjelajah direktori Home maupun dari picker direktori di `+ Agen Baru`.
 */
@Composable
fun CreateHomeFolderDialog(
    parentDisplayPath: String,
    folderNameDraft: String,
    isCreating: Boolean,
    errorMessage: String?,
    onDraftChanged: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = { if (!isCreating) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp)
                .widthIn(max = 440.dp)
                .imePadding(),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodMid,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GrowtopiaOutlinedPixelText(
                    text = "BUAT FOLDER BARU",
                    color = GrowtopiaGoldTrim,
                    fontSize = 14.sp
                )
                Text(
                    text = "Lokasi induk: $parentDisplayPath",
                    color = GrowtopiaTealTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = folderNameDraft,
                    onValueChange = onDraftChanged,
                    enabled = !isCreating,
                    label = { Text("Nama folder baru") },
                    placeholder = {
                        Text(
                            text = "mis. my-project",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    },
                    singleLine = true,
                    isError = errorMessage != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isCreating && folderNameDraft.isNotBlank()) {
                                onConfirm()
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = RoxTextPrimary,
                        unfocusedTextColor = RoxTextPrimary,
                        focusedBorderColor = GrowtopiaGoldBorder,
                        unfocusedBorderColor = GrowtopiaPanelHighlight
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Folder dibuat via SFTP di dalam \$HOME (~) tanpa akses hapus di sini.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                if (errorMessage != null) {
                    Text(
                        text = errorMessage,
                        color = RoxStatusError,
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
                        enabled = !isCreating,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        accessibilityLabel = "Batal membuat folder baru"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Batal", fontSize = 11.sp)
                    }
                    GrowtopiaWoodButton(
                        onClick = onConfirm,
                        enabled = !isCreating && folderNameDraft.isNotBlank(),
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = GrowtopiaGoldBorder,
                        accessibilityLabel = "Buat folder baru di server"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (isCreating) "Membuat..." else "Buat Folder",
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
private fun HomeDirectoryHeaderRow(
    isLoading: Boolean,
    isSshConnected: Boolean,
    onOpenCreateFolder: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            GrowtopiaOutlinedPixelText(
                text = "DIREKTORI HOME (~)",
                color = GrowtopiaGoldTrim,
                fontSize = 14.sp
            )
            Text(
                text = if (isLoading) {
                    "Memuat daftar SFTP..."
                } else {
                    "Lihat & buat folder dalam \$HOME • tanpa hapus"
                },
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GrowtopiaWoodButton(
                onClick = onOpenCreateFolder,
                enabled = isSshConnected && !isLoading,
                containerColor = GrowtopiaAmberAction,
                topHighlightColor = GrowtopiaGoldBorder,
                bottomShadowColor = GrowtopiaCrimsonDark,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                accessibilityLabel = "Buat folder baru"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "+Folder",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 10.sp
                )
            }
            GrowtopiaWoodButton(
                onClick = onRefresh,
                enabled = !isLoading,
                containerColor = GrowtopiaEmeraldDeep,
                topHighlightColor = GrowtopiaEmeraldOnline,
                bottomShadowColor = GrowtopiaTealDark,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Segarkan daftar direktori Home"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (isLoading) "..." else "Segarkan",
                    color = GrowtopiaBubbleWhite,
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
                accessibilityLabel = "Tutup direktori Home"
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
private fun HomeDirectoryBreadcrumbRow(
    homeRealPath: String,
    currentPath: String,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit
) {
    val displayRel = formatHomeDisplayPath(currentPath, homeRealPath)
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
        Text(
            text = "HOME (~)",
            color = GrowtopiaTealTrim,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
    }
}

@Composable
private fun HomeDirectoryEntryRow(
    entry: HomeDirectoryEntry,
    onClick: () -> Unit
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
    val sizeText = if (entry.isDirectory) "Folder" else UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)
    val timeText = formatHomeUtcMinute(entry.modifiedAtEpochSec)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(GrowtopiaPanelBg)
            .border(
                width = 1.dp,
                color = if (entry.isSensitive || entry.isRisky) RoxStatusApproval else GrowtopiaPanelHighlight
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
            Text(
                text = entry.displayName,
                color = GrowtopiaBubbleWhite,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$sizeText • $timeText",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.isDirectory) {
            Text(
                text = ">",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun HomeDirectoryFooterBar(
    pageIndex: Int,
    totalPages: Int,
    totalFilteredCount: Int,
    hiddenFilteredCount: Int,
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
            Text(
                text = "Total $totalFilteredCount entri$hiddenNote",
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
                        accessibilityLabel = "Halaman berikutnya"
                    ) {
                        GrowtopiaOutlinedPixelText(text = ">", fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeBannerBox(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val bg = if (isError) Color(0xFF331520) else Color(0xFF152D2B)
    val border = if (isError) RoxStatusError else GrowtopiaEmeraldOnline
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
private fun HomeFileInfoDialog(
    entry: HomeDirectoryEntry,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copied by remember(entry.remotePath) { mutableStateOf(false) }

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
                    text = "INFO BERKAS HOME",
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
                        "Diubah: ${formatHomeUtcMinute(entry.modifiedAtEpochSec)}\n" +
                        "Kategori: ${entry.typeFilter.label}",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Text(
                    text = "Mode lihat saja. Penghapusan file/folder hanya tersedia di Inbox & Outbox.",
                    color = GrowtopiaTealTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    GrowtopiaWoodButton(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("YGG Home Path", entry.remotePath))
                            copied = true
                        },
                        containerColor = GrowtopiaEmeraldDeep,
                        topHighlightColor = GrowtopiaEmeraldOnline,
                        bottomShadowColor = GrowtopiaTealDark,
                        rivetColor = null,
                        accessibilityLabel = "Salin path berkas ${entry.displayName}"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = if (copied) "Disalin!" else "Salin Path",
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
                        accessibilityLabel = "Tutup info berkas"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Tutup", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

private fun formatHomeDisplayPath(currentPath: String, homeRealPath: String): String {
    return if (currentPath == homeRealPath) {
        "~ ($homeRealPath)"
    } else if (currentPath.startsWith("$homeRealPath/")) {
        "~/${currentPath.removePrefix("$homeRealPath/")}"
    } else {
        currentPath
    }
}

private val homeUtcMinuteFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC)

private fun formatHomeUtcMinute(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "-"
    return homeUtcMinuteFormatter.format(Instant.ofEpochSecond(epochSeconds))
}
