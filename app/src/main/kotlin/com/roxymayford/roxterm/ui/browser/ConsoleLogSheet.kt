package com.roxymayford.roxterm.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton

private enum class ConsoleFilter {
    ALL,
    ERROR,
    WARNING,
    LOG
}

/**
 * Dialog penampil log konsol JavaScript (`console.log`, `console.warn`, `console.error`,
 * serta error runtime) untuk tab Browser Localhost yang sedang aktif.
 */
@Composable
fun ConsoleLogSheetDialog(
    portLabel: String,
    logs: List<ConsoleLogEntry>,
    errorCount: Int,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFilter by rememberSaveable { mutableStateOf(ConsoleFilter.ALL) }

    val filteredLogs = remember(logs, selectedFilter) {
        when (selectedFilter) {
            ConsoleFilter.ALL -> logs
            ConsoleFilter.ERROR -> logs.filter { it.level == ConsoleLogLevel.ERROR }
            ConsoleFilter.WARNING -> logs.filter { it.level == ConsoleLogLevel.WARNING }
            ConsoleFilter.LOG -> logs.filter {
                it.level == ConsoleLogLevel.LOG || it.level == ConsoleLogLevel.DEBUG
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .widthIn(max = 520.dp)
                .heightIn(min = 280.dp, max = 560.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        GrowtopiaOutlinedPixelText(
                            text = "CONSOLE JS • $portLabel",
                            color = GrowtopiaGoldTrim,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "${logs.size} entri • $errorCount error",
                            color = RoxTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GrowtopiaWoodButton(
                            onClick = onClearLogs,
                            enabled = logs.isNotEmpty(),
                            containerColor = GrowtopiaCrimsonDark,
                            topHighlightColor = RoxStatusError,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            accessibilityLabel = "Bersihkan log konsol"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Hapus",
                                color = GrowtopiaBubbleWhite,
                                fontSize = 11.sp
                            )
                        }
                        GrowtopiaWoodButton(
                            onClick = onDismiss,
                            containerColor = GrowtopiaPanelBevel,
                            topHighlightColor = GrowtopiaPanelHighlight,
                            bottomShadowColor = GrowtopiaPanelBg,
                            rivetColor = null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            accessibilityLabel = "Tutup konsol JS"
                        ) {
                            GrowtopiaOutlinedPixelText(
                                text = "Tutup",
                                color = GrowtopiaGoldTrim,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ConsoleFilterChip(
                        label = "Semua (${logs.size})",
                        selected = selectedFilter == ConsoleFilter.ALL,
                        onClick = { selectedFilter = ConsoleFilter.ALL }
                    )
                    ConsoleFilterChip(
                        label = "Error ($errorCount)",
                        selected = selectedFilter == ConsoleFilter.ERROR,
                        onClick = { selectedFilter = ConsoleFilter.ERROR }
                    )
                    ConsoleFilterChip(
                        label = "Warn",
                        selected = selectedFilter == ConsoleFilter.WARNING,
                        onClick = { selectedFilter = ConsoleFilter.WARNING }
                    )
                    ConsoleFilterChip(
                        label = "Log",
                        selected = selectedFilter == ConsoleFilter.LOG,
                        onClick = { selectedFilter = ConsoleFilter.LOG }
                    )
                }

                HorizontalDivider(color = GrowtopiaPanelHighlight.copy(alpha = 0.6f))

                if (filteredLogs.isEmpty()) {
                    Text(
                        text = if (logs.isEmpty()) {
                            "Belum ada pesan console.log / error dari halaman ini."
                        } else {
                            "Tidak ada log untuk filter ini."
                        },
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(
                            items = filteredLogs,
                            key = { it.id }
                        ) { entry ->
                            ConsoleLogRow(entry = entry)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        color = if (selected) GrowtopiaTealDark else GrowtopiaSlotBg,
        border = BorderStroke(1.dp, if (selected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight)
    ) {
        Text(
            text = label,
            color = if (selected) GrowtopiaGoldTrim else RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun ConsoleLogRow(entry: ConsoleLogEntry) {
    val (tagText, tagColor) = when (entry.level) {
        ConsoleLogLevel.ERROR -> "ERR" to RoxStatusError
        ConsoleLogLevel.WARNING -> "WRN" to RoxStatusApproval
        ConsoleLogLevel.LOG -> "LOG" to GrowtopiaEmeraldOnline
        ConsoleLogLevel.DEBUG -> "DBG" to RoxTextSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaSlotBg)
            .border(1.dp, tagColor.copy(alpha = 0.35f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = tagText,
            color = tagColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.message,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            Text(
                text = "${entry.sourceId}:${entry.lineNumber}",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
