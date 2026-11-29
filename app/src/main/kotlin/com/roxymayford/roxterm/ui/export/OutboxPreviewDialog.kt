package com.roxymayford.roxterm.ui.export

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.data.export.MediaPreviewPolicy
import com.roxymayford.roxterm.domain.model.ArchiveEntryRow
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxPreviewState
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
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
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Dialog stateless pratinjau hybrid berkas Outbox (teks polos `64 KB` + *"Muat lebih banyak"*,
 * deteksi biner, thumbnail gambar `512 px` / resolusi penuh `<= 20 MB`, atau fallback metadata).
 */
@Composable
fun OutboxPreviewDialog(
    previewState: OutboxPreviewState,
    savedDownload: DownloadTaskItem?,
    onLoadMoreText: () -> Unit,
    onLoadFullResImage: () -> Unit,
    onSelectPdfPage: (Int) -> Unit = {},
    onRequestDownload: (OutboxEntry) -> Unit,
    onOpenSavedDownload: (DownloadTaskItem) -> Unit,
    onShareSavedDownload: (DownloadTaskItem) -> Unit,
    onDismiss: () -> Unit,
    onRequestDelete: ((OutboxEntry) -> Unit)? = null
) {
    val entry: OutboxEntry = when (previewState) {
        OutboxPreviewState.Closed -> return
        is OutboxPreviewState.Loading -> previewState.entry
        is OutboxPreviewState.TextReady -> previewState.entry
        is OutboxPreviewState.BinaryRejected -> previewState.entry
        is OutboxPreviewState.ImageReady -> previewState.entry
        is OutboxPreviewState.PdfReady -> previewState.entry
        is OutboxPreviewState.VideoReady -> previewState.entry
        is OutboxPreviewState.ArchiveReady -> previewState.entry
        is OutboxPreviewState.MetadataOnly -> previewState.entry
    }

    val withinDownloadLimit = entry.isRegularFile &&
        entry.sizeBytes <= DownloadQuotaPolicy.MAX_DOWNLOAD_FILE_BYTES

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 700.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaTealDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        GrowtopiaOutlinedPixelText(
                            text = "PRATINJAU BERKAS",
                            color = GrowtopiaGoldTrim,
                            fontSize = 14.sp
                        )
                        Text(
                            text = entry.displayName,
                            color = GrowtopiaBubbleWhite,
                            fontFamily = RoxPixelDisplayFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val retentionNote = entry.retentionDaysRemaining?.let { " • terhapus dlm $it hr" }.orEmpty()
                        Text(
                            text = "${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)} • ${entry.typeFilter.label}$retentionNote",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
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
                        accessibilityLabel = "Tutup pratinjau berkas"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "X", fontSize = 11.sp)
                    }
                }

                HorizontalDivider(color = GrowtopiaPanelHighlight)

                when (previewState) {
                    is OutboxPreviewState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp)
                                .background(GrowtopiaSlotBg)
                                .border(1.dp, GrowtopiaPanelHighlight)
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = previewState.message,
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }

                    is OutboxPreviewState.TextReady -> {
                        TextPreviewBody(
                            state = previewState,
                            onLoadMoreText = onLoadMoreText
                        )
                    }

                    is OutboxPreviewState.BinaryRejected -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF2D2312))
                                .border(1.dp, RoxStatusApproval)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = previewState.reason,
                                color = GrowtopiaGoldTrim,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            )
                        }
                    }

                    is OutboxPreviewState.ImageReady -> {
                        ImagePreviewBody(
                            state = previewState,
                            onLoadFullResImage = onLoadFullResImage
                        )
                    }

                    is OutboxPreviewState.PdfReady -> {
                        PdfPreviewBody(
                            state = previewState,
                            onSelectPdfPage = onSelectPdfPage
                        )
                    }

                    is OutboxPreviewState.VideoReady -> {
                        VideoPreviewBody(state = previewState)
                    }

                    is OutboxPreviewState.ArchiveReady -> {
                        ArchivePreviewBody(state = previewState)
                    }

                    is OutboxPreviewState.MetadataOnly -> {
                        MetadataOnlyBody(state = previewState)
                    }
                }

                if (savedDownload != null && savedDownload.remoteModifiedAtEpochSec == entry.modifiedAtEpochSec) {
                    SavedStatusCard(
                        savedDownload = savedDownload,
                        onOpenSavedDownload = onOpenSavedDownload,
                        onShareSavedDownload = onShareSavedDownload
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    if (entry.isRegularFile && !entry.isReadOnly && onRequestDelete != null) {
                        GrowtopiaWoodButton(
                            onClick = { onRequestDelete(entry) },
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
                        accessibilityLabel = "Tutup dialog pratinjau"
                    ) {
                        GrowtopiaOutlinedPixelText(text = "Tutup", fontSize = 11.sp)
                    }
                    if (entry.isRegularFile) {
                        GrowtopiaWoodButton(
                            onClick = { onRequestDownload(entry) },
                            enabled = withinDownloadLimit,
                            containerColor = GrowtopiaEmeraldDeep,
                            topHighlightColor = GrowtopiaEmeraldOnline,
                            bottomShadowColor = GrowtopiaTealDark,
                            accessibilityLabel = "Unduh ${entry.displayName} ke Downloads"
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
private fun TextPreviewBody(
    state: OutboxPreviewState.TextReady,
    onLoadMoreText: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.isPlainTextMarkup) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF152D2B))
                    .border(1.dp, GrowtopiaTealTrim)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Mode teks polos aman: file HTML/SVG/Markdown tidak pernah dirender aktif.",
                    color = GrowtopiaTealTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 340.dp)
                .background(Color(0xFF0E131D))
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(8.dp)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
        ) {
            Text(
                text = state.accumulatedText.ifEmpty { "(berkas teks kosong)" },
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val truncInfo = if (state.truncatedLongLinesCount > 0) {
                " • ${state.truncatedLongLinesCount} baris dipotong"
            } else {
                ""
            }
            Text(
                text = "Dimuat ${UploadQuotaPolicy.formatHumanSize(state.loadedBytes)} / " +
                    "${UploadQuotaPolicy.formatHumanSize(state.totalBytes)}$truncInfo",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (state.hasMore) {
                GrowtopiaWoodButton(
                    onClick = onLoadMoreText,
                    enabled = !state.isLoadingMore,
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Muat 64 KB teks berikutnya"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (state.isLoadingMore) "Memuat..." else "Muat 64 KB Lagi",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ImagePreviewBody(
    state: OutboxPreviewState.ImageReady,
    onLoadFullResImage: () -> Unit
) {
    val activeFile: File? = state.fullResFile ?: state.thumbnailFile
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DecodedImageFileBox(
            imageFile = activeFile,
            contentDescription = "Pratinjau ${state.entry.displayName}",
            loadingText = "Mendekode gambar...",
            filterQuality = FilterQuality.None
        )
        val dimText = if (state.origWidth != null && state.origHeight != null) {
            " • Asli ${state.origWidth}×${state.origHeight} px"
        } else {
            ""
        }
        val modeLabel = if (state.fullResFile != null) "Resolusi Penuh (Cache HP)" else "Thumbnail <= 512 px"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$modeLabel$dimText",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier.weight(1f)
            )
            if (state.fullResFile == null &&
                state.entry.sizeBytes <= PreviewQuotaPolicy.MAX_IMAGE_SOURCE_BYTES
            ) {
                GrowtopiaWoodButton(
                    onClick = onLoadFullResImage,
                    enabled = !state.isLoadingFullRes,
                    containerColor = GrowtopiaAmberAction,
                    topHighlightColor = GrowtopiaGoldBorder,
                    bottomShadowColor = GrowtopiaCrimsonDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Muat gambar resolusi penuh ke cache pratinjau HP"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (state.isLoadingFullRes) "Memuat..." else "Resolusi Penuh",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 10.sp
                    )
                }
            }
        }
        if (!state.warningMessage.isNullOrBlank()) {
            Text(
                text = state.warningMessage,
                color = RoxStatusApproval,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun PdfPreviewBody(
    state: OutboxPreviewState.PdfReady,
    onSelectPdfPage: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DecodedImageFileBox(
            imageFile = state.pageImageFile,
            contentDescription = "Halaman ${state.pageIndex + 1} dari ${state.entry.displayName}",
            loadingText = if (state.isLoadingPage) "Merender halaman PDF..." else "Memuat halaman PDF...",
            filterQuality = FilterQuality.Medium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaWoodButton(
                onClick = { onSelectPdfPage(state.pageIndex - 1) },
                enabled = !state.isLoadingPage && state.pageIndex > 0,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Halaman PDF sebelumnya"
            ) {
                GrowtopiaOutlinedPixelText(text = "< Sebelumnya", fontSize = 10.sp)
            }
            Text(
                text = if (state.isLoadingPage) {
                    "Memuat hal..."
                } else {
                    "Halaman ${state.pageIndex + 1} / ${state.pageCount}"
                },
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
            GrowtopiaWoodButton(
                onClick = { onSelectPdfPage(state.pageIndex + 1) },
                enabled = !state.isLoadingPage && state.pageIndex + 1 < state.pageCount,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                accessibilityLabel = "Halaman PDF berikutnya"
            ) {
                GrowtopiaOutlinedPixelText(text = "Berikutnya >", fontSize = 10.sp)
            }
        }
        if (!state.pageErrorMessage.isNullOrBlank()) {
            Text(
                text = state.pageErrorMessage,
                color = RoxStatusError,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun VideoPreviewBody(state: OutboxPreviewState.VideoReady) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (state.posterFile != null) {
            DecodedImageFileBox(
                imageFile = state.posterFile,
                contentDescription = "Poster frame ${state.entry.displayName}",
                loadingText = "Memuat poster frame video...",
                filterQuality = FilterQuality.Medium
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp)
                    .background(Color(0xFF0E131D))
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Frame poster video tidak tersedia; metadata video berhasil dibaca.",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }
        val resText = if (state.widthPx != null && state.heightPx != null) {
            "${state.widthPx}×${state.heightPx} px"
        } else {
            "Resolusi -"
        }
        val audioText = if (state.hasAudio) "Audio: Ya" else "Audio: Tidak"
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaSlotBg)
                .border(1.dp, GrowtopiaTealTrim)
                .padding(8.dp)
        ) {
            Text(
                text = "Durasi: ${MediaPreviewPolicy.formatDurationMs(state.durationMs)} • $resText • $audioText",
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ArchivePreviewBody(state: OutboxPreviewState.ArchiveReady) {
    val summary = state.summary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaSlotBg)
                .border(1.dp, GrowtopiaTealTrim)
                .padding(8.dp)
        ) {
            val truncatedNote = if (summary.truncated) {
                " • ditampilkan ${summary.entries.size} baris (maks 500)"
            } else {
                ""
            }
            Text(
                text = "Arsip ${summary.archiveFormat.uppercase()} • ${summary.totalEntries} entri$truncatedNote\n" +
                    "Terkompresi: ${UploadQuotaPolicy.formatHumanSize(summary.totalCompressedBytes)} • " +
                    "Asli: ${UploadQuotaPolicy.formatHumanSize(summary.totalUncompressedBytes)} (tanpa ekstraksi)",
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
        if (summary.suspiciousCount > 0 || summary.hasEncryptedEntries) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2D2312))
                    .border(1.dp, RoxStatusApproval)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                val parts = buildList {
                    if (summary.suspiciousCount > 0) {
                        add("${summary.suspiciousCount} entri mencurigakan (../symlink/karakter kontrol)")
                    }
                    if (summary.hasEncryptedEntries) {
                        add("berisi entri terenkripsi password")
                    }
                }
                Text(
                    text = "Peringatan arsip: ${parts.joinToString(" • ")}",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 140.dp, max = 300.dp)
                .background(Color(0xFF0E131D))
                .border(1.dp, GrowtopiaPanelHighlight)
        ) {
            if (summary.entries.isEmpty()) {
                Text(
                    text = "(Arsip kosong)",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(summary.entries) { row ->
                        ArchiveEntryRowItem(row = row)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveEntryRowItem(row: ArchiveEntryRow) {
    val badge = when {
        row.isSymlink -> "[SYMLINK]"
        row.isSuspicious -> "[PERINGATAN]"
        row.isDir -> "[DIR]"
        row.isEncrypted -> "[ENC]"
        else -> "[FILE]"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (row.isSuspicious) Color(0xFF331818) else GrowtopiaSlotBg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "$badge ${row.displayName}",
            color = if (row.isSuspicious) RoxStatusError else RoxTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Text(
            text = if (row.isDir) "-" else UploadQuotaPolicy.formatHumanSize(row.sizeBytes),
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun DecodedImageFileBox(
    imageFile: File?,
    contentDescription: String,
    loadingText: String,
    filterQuality: FilterQuality
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile?.absolutePath) {
        value = withContext(Dispatchers.IO) {
            val file = imageFile ?: return@withContext null
            runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp, max = 330.dp)
            .background(Color(0xFF0E131D))
            .border(1.dp, GrowtopiaPanelHighlight)
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                filterQuality = filterQuality,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp)
            )
        } else {
            Text(
                text = loadingText,
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun MetadataOnlyBody(state: OutboxPreviewState.MetadataOnly) {
    val entry = state.entry
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaSlotBg)
            .border(1.dp, if (state.isError || state.isTooLarge) RoxStatusError else GrowtopiaPanelHighlight)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Path: ${entry.remotePath}\n" +
                "Ukuran: ${UploadQuotaPolicy.formatHumanSize(entry.sizeBytes)}\n" +
                "Diubah: ${formatPreviewUtcMinute(entry.modifiedAtEpochSec)}\n" +
                "Kategori: ${entry.typeFilter.label}",
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
        Text(
            text = state.reason,
            color = if (state.isError || state.isTooLarge) RoxStatusError else GrowtopiaTealTrim,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SavedStatusCard(
    savedDownload: DownloadTaskItem,
    onOpenSavedDownload: (DownloadTaskItem) -> Unit,
    onShareSavedDownload: (DownloadTaskItem) -> Unit
) {
    val verifyText = if (savedDownload.verificationStatus == DownloadVerificationStatus.VERIFIED) {
        "✓ SHA-256 Terverifikasi"
    } else {
        "⚠ Verifikasi Dilewati"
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
            text = "Tersimpan di ${savedDownload.savedRelativePath}${savedDownload.savedDisplayName} ($verifyText)",
            color = GrowtopiaBubbleWhite,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (savedDownload.canOpenDirectly) {
                GrowtopiaWoodButton(
                    onClick = { onOpenSavedDownload(savedDownload) },
                    containerColor = GrowtopiaEmeraldDeep,
                    topHighlightColor = GrowtopiaEmeraldOnline,
                    bottomShadowColor = GrowtopiaTealDark,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    accessibilityLabel = "Buka berkas hasil unduhan"
                ) {
                    GrowtopiaOutlinedPixelText(text = "Buka", fontSize = 10.sp)
                }
            }
            GrowtopiaWoodButton(
                onClick = { onShareSavedDownload(savedDownload) },
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                accessibilityLabel = "Bagikan berkas via Share Sheet"
            ) {
                GrowtopiaOutlinedPixelText(text = "Bagikan", fontSize = 10.sp)
            }
        }
    }
}

private val previewUtcFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC)

private fun formatPreviewUtcMinute(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "-"
    return previewUtcFormatter.format(Instant.ofEpochSecond(epochSeconds))
}
