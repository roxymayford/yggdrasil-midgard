package com.roxymayford.roxterm.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.ListeningPort
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton

/**
 * Dialog pemilih port server untuk membuka tab baru di Browser Localhost:
 * menampilkan daftar port terdeteksi otomatis (`ss -ltnp`), bagian port sistem terlipat,
 * serta input manual port/URL (`3000`, `:5173/app`, `localhost:8080`).
 */
@Composable
fun PortPickerDialog(
    detectedPorts: List<ListeningPort>,
    isScanning: Boolean,
    scanError: String?,
    connectionState: ConnectionState,
    onRefreshPorts: () -> Unit,
    onSelectPort: (Int) -> Unit,
    onSubmitManualInput: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GrowtopiaFramePanel(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 14.dp)
                .widthIn(max = 460.dp)
                .heightIn(max = 600.dp),
            containerColor = GrowtopiaPanelBg,
            bevelColor = GrowtopiaWoodDark,
            highlightColor = GrowtopiaGoldBorder,
            borderColor = GrowtopiaOutline,
            rivetColor = GrowtopiaGoldBorder,
            contentPadding = PaddingValues(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "BUKA PORT SERVER",
                        color = GrowtopiaGoldTrim,
                        fontSize = 15.sp
                    )
                    GrowtopiaWoodButton(
                        onClick = onDismiss,
                        containerColor = GrowtopiaPanelBevel,
                        topHighlightColor = GrowtopiaPanelHighlight,
                        bottomShadowColor = GrowtopiaPanelBg,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Tutup pemilih port"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Tutup",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 11.sp
                        )
                    }
                }

                PortLauncherContent(
                    detectedPorts = detectedPorts,
                    isScanning = isScanning,
                    scanError = scanError,
                    connectionState = connectionState,
                    onRefreshPorts = onRefreshPorts,
                    onSelectPort = onSelectPort,
                    onSubmitManualInput = onSubmitManualInput,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                )
            }
        }
    }
}

/**
 * Konten pemilih port yang dapat dipakai baik di dalam modal [PortPickerDialog]
 * maupun sebagai tampilan awal layar [BrowserScreen] saat belum ada tab terbuka.
 */
@Composable
fun PortLauncherContent(
    detectedPorts: List<ListeningPort>,
    isScanning: Boolean,
    scanError: String?,
    connectionState: ConnectionState,
    onRefreshPorts: () -> Unit,
    onSelectPort: (Int) -> Unit,
    onSubmitManualInput: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var manualInput by rememberSaveable { mutableStateOf("") }
    var showSystemPorts by rememberSaveable { mutableStateOf(false) }

    val devPorts = remember(detectedPorts) { detectedPorts.filterNot { it.isSystemPort } }
    val systemPorts = remember(detectedPorts) { detectedPorts.filter { it.isSystemPort } }
    val isConnected = connectionState is ConnectionState.Connected

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Ketik port (mis. 3000, :5173/app) atau pilih service yang aktif di server:",
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .background(GrowtopiaSlotBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (manualInput.isEmpty()) {
                    Text(
                        text = "3000 / localhost:5173",
                        color = RoxTextSecondary.copy(alpha = 0.65f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    singleLine = true,
                    cursorBrush = SolidColor(GrowtopiaGoldTrim),
                    textStyle = TextStyle(
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(
                        onGo = {
                            if (manualInput.isNotBlank()) {
                                onSubmitManualInput(manualInput)
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            GrowtopiaWoodButton(
                onClick = {
                    if (manualInput.isNotBlank()) {
                        onSubmitManualInput(manualInput)
                    }
                },
                enabled = isConnected && manualInput.isNotBlank(),
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                accessibilityLabel = "Buka port atau URL manual"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Buka",
                    color = GrowtopiaGoldTrim,
                    fontSize = 13.sp
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GrowtopiaOutlinedPixelText(
                text = if (isScanning) "MEMINDAI PORT…" else "PORT SERVER (${devPorts.size})",
                color = GrowtopiaGoldBorder,
                fontSize = 12.sp
            )
            GrowtopiaWoodButton(
                onClick = onRefreshPorts,
                enabled = isConnected && !isScanning,
                containerColor = GrowtopiaWoodMid,
                topHighlightColor = GrowtopiaWoodLight,
                bottomShadowColor = GrowtopiaWoodDark,
                rivetColor = null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                accessibilityLabel = "Segarkan daftar port listening di server"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (isScanning) "Scan…" else "Refresh",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
        }

        if (!isConnected) {
            Surface(
                color = GrowtopiaSlotBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, RoxStatusError.copy(alpha = 0.65f))
            ) {
                Text(
                    text = "SSH belum terhubung. Sambungkan SSH di Pengaturan agar YGG dapat membuka tunnel port localhost.",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else if (scanError != null) {
            Surface(
                color = GrowtopiaSlotBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, RoxStatusError.copy(alpha = 0.65f))
            ) {
                Text(
                    text = scanError,
                    color = RoxStatusError,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else if (devPorts.isEmpty() && !isScanning) {
            Surface(
                color = GrowtopiaSlotBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, GrowtopiaPanelHighlight)
            ) {
                Text(
                    text = "Belum ada dev server yang terdeteksi (mis. Vite/Next/Express). Jalankan server di terminal lalu tekan Refresh, atau ketik nomor port manual di atas.",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in devPorts) {
                    DetectedPortRow(
                        item = item,
                        enabled = isConnected,
                        onClick = { onSelectPort(item.port) }
                    )
                }
            }
        }

        if (systemPorts.isNotEmpty()) {
            HorizontalDivider(color = GrowtopiaPanelHighlight.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 42.dp)
                    .clickable(role = Role.Button) { showSystemPorts = !showSystemPorts }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Lainnya / Sistem (${systemPorts.size})",
                    color = RoxTextSecondary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Text(
                    text = if (showSystemPorts) "Tutup ▲" else "Lihat ▼",
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
            if (showSystemPorts) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (item in systemPorts) {
                        DetectedPortRow(
                            item = item,
                            enabled = isConnected,
                            onClick = { onSelectPort(item.port) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectedPortRow(
    item: ListeningPort,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val processLabel = item.processName ?: "service"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(GrowtopiaSlotBg)
            .border(1.dp, GrowtopiaPanelHighlight)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics {
                contentDescription = "Buka port ${item.port} proses $processLabel pada ${item.bindAddress}"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                color = GrowtopiaTealDark,
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(1.dp, GrowtopiaTealTrim)
            ) {
                Text(
                    text = ":${item.port}",
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = processLabel,
                    color = GrowtopiaBubbleWhite,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.bindAddress}:${item.port}",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        GrowtopiaOutlinedPixelText(
            text = "Buka →",
            color = GrowtopiaGoldTrim,
            fontSize = 12.sp
        )
    }
}
