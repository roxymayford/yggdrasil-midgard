package com.roxymayford.roxterm.midgard.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.midgard.notebook.model.CellOutput
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxBorderSubtle
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val COLLAPSED_TEXT_THRESHOLD = 4_000

/**
 * Merender daftar output satu sel kode (stream stdout/stderr, hasil ekspresi, tabel, plot PNG, dan error).
 */
@Composable
fun CellOutputList(
    outputs: List<CellOutput>,
    modifier: Modifier = Modifier
) {
    if (outputs.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (output in outputs) {
            when (output) {
                is CellOutput.StreamOutput -> StreamOutputView(output)
                is CellOutput.TextResultOutput -> TextResultOutputView(output)
                is CellOutput.TableOutput -> TableOutputView(output)
                is CellOutput.ImageOutput -> ImagePlotOutputView(output)
                is CellOutput.ErrorOutput -> ErrorOutputView(output)
            }
        }
    }
}

@Composable
private fun StreamOutputView(output: CellOutput.StreamOutput) {
    val isStderr = output.name == "stderr"
    ExpandableMonospaceOutput(
        prefix = null,
        text = output.text,
        textColor = if (isStderr) RoxStatusApproval else RoxTextPrimary.copy(alpha = 0.92f),
        backgroundColor = if (isStderr) Color(0xFF241B12) else Color(0xFF12121B),
        borderColor = if (isStderr) RoxStatusApproval.copy(alpha = 0.5f) else RoxBorderSubtle
    )
}

@Composable
private fun TextResultOutputView(output: CellOutput.TextResultOutput) {
    val prefix = if (!output.isDisplayData && output.executionCount != null) {
        "Out[${output.executionCount}]:"
    } else {
        null
    }
    ExpandableMonospaceOutput(
        prefix = prefix,
        text = output.textPlain,
        textColor = GrowtopiaEmeraldOnline,
        backgroundColor = Color(0xFF10191A),
        borderColor = GrowtopiaTealTrim.copy(alpha = 0.4f)
    )
}

@Composable
private fun ExpandableMonospaceOutput(
    prefix: String?,
    text: String,
    textColor: Color,
    backgroundColor: Color,
    borderColor: Color
) {
    var expanded by remember(text) { mutableStateOf(false) }
    val needsCollapse = text.length > COLLAPSED_TEXT_THRESHOLD
    val displayedText = if (!needsCollapse || expanded) {
        text
    } else {
        text.substring(0, COLLAPSED_TEXT_THRESHOLD) + "\n... [ringkas ${text.length} karakter]"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .border(1.dp, borderColor)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (prefix != null) {
            Text(
                text = prefix,
                color = GrowtopiaTealTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        SelectionContainer {
            Text(
                text = displayedText,
                color = textColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
        if (needsCollapse) {
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(
                    text = if (expanded) "Ringkas output" else "Tampilkan semua (${text.length} karakter)",
                    color = GrowtopiaGoldBorder,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ErrorOutputView(output: CellOutput.ErrorOutput) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(GrowtopiaCrimsonDark.copy(alpha = 0.22f))
            .border(1.dp, RoxStatusError)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${output.ename}: ${output.evalue}",
                    color = RoxStatusError,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                if (output.traceback.isNotEmpty()) {
                    Text(
                        text = output.traceback.joinToString("\n"),
                        color = RoxTextPrimary.copy(alpha = 0.9f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun TableOutputView(output: CellOutput.TableOutput) {
    val colWidths = remember(output.columns, output.rows) {
        output.columns.mapIndexed { colIdx, header ->
            var maxChars = header.length.coerceAtLeast(6)
            for (r in output.rows) {
                val cellLen = r.getOrNull(colIdx)?.length ?: 0
                if (cellLen > maxChars) maxChars = cellLen
            }
            (maxChars.coerceAtMost(24) * 8 + 18).dp
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF10131C))
            .border(1.dp, GrowtopiaTealTrim.copy(alpha = 0.6f))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val shapeNote = buildString {
            append("${output.totalRows} baris × ${output.totalCols} kolom")
            if (output.truncated) {
                append(" (ditampilkan maks 100×50)")
            }
        }
        Text(
            text = shapeNote,
            color = GrowtopiaTealTrim,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            // Baris header
            Row(
                modifier = Modifier
                    .background(GrowtopiaTealDark)
                    .padding(vertical = 4.dp)
            ) {
                for (colIdx in output.columns.indices) {
                    Text(
                        text = output.columns[colIdx],
                        color = GrowtopiaGoldBorder,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .width(colWidths.getOrElse(colIdx) { 80.dp })
                            .padding(horizontal = 6.dp)
                    )
                }
            }

            for (rowIdx in output.rows.indices) {
                val rowBg = if (rowIdx % 2 == 0) Color(0xFF141824) else Color(0xFF1A1F2E)
                val row = output.rows[rowIdx]
                Row(
                    modifier = Modifier
                        .background(rowBg)
                        .padding(vertical = 3.dp)
                ) {
                    for (colIdx in output.columns.indices) {
                        Text(
                            text = row.getOrElse(colIdx) { "" },
                            color = RoxTextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .width(colWidths.getOrElse(colIdx) { 80.dp })
                                .padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePlotOutputView(output: CellOutput.ImageOutput) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, output.imagePath) {
        value = withContext(Dispatchers.IO) {
            val file = File(output.imagePath)
            if (!file.exists()) {
                null
            } else {
                BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }
        }
    }
    var showZoomDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0E0E16))
            .border(1.dp, GrowtopiaTealTrim.copy(alpha = 0.55f))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val loaded = bitmap
        if (loaded == null) {
            Text(
                text = "[Gambar plot tidak tersedia di cache: ${File(output.imagePath).name}]",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        } else {
            Image(
                bitmap = loaded,
                contentDescription = "Grafik hasil matplotlib / seaborn (ketuk untuk memperbesar)",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showZoomDialog = true }
            )
            Text(
                text = "Ketuk grafik untuk zoom layar penuh",
                color = RoxTextSecondary,
                fontFamily = RoxPixelDisplayFamily,
                fontSize = 10.sp
            )
        }
    }

    val loadedForDialog = bitmap
    if (showZoomDialog && loadedForDialog != null) {
        FullscreenImageZoomDialog(
            bitmap = loadedForDialog,
            onDismiss = { showZoomDialog = false }
        )
    }
}

@Composable
private fun FullscreenImageZoomDialog(
    bitmap: ImageBitmap,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(RoxBgVoid)
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "Pratinjau grafik penuh",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            if (nextScale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    },
                    containerColor = GrowtopiaPanelBevel,
                    topHighlightColor = GrowtopiaPanelHighlight,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "RESET ZOOM",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }

                GrowtopiaWoodButton(
                    onClick = onDismiss,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaGoldBorder,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "TUTUP",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
