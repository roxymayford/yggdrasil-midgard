package com.roxymayford.roxterm.ui.settings.hub

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.domain.model.AggressiveIpEntry
import com.roxymayford.roxterm.domain.model.ExternalLoginEntry
import com.roxymayford.roxterm.domain.model.ServerMonitorInstallState
import com.roxymayford.roxterm.domain.model.ServerMonitorUiState
import com.roxymayford.roxterm.domain.model.ServerSecurityReportFormatter
import com.roxymayford.roxterm.domain.model.ServerSecuritySummary24h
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
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusApproval
import com.roxymayford.roxterm.ui.theme.RoxStatusError
import com.roxymayford.roxterm.ui.theme.RoxStatusIdle
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.delay
import java.util.Locale

private val ReportCardBg = Color(0xFF142030)
private val ReportCardBorder = Color(0xFF25374D)
private val ReportChipBg = Color(0xFF1E3046)
private val ReportChipBorder = Color(0xFF36506E)
private val ReportMutedText = Color(0xFF94A3B8)
private val ReportBodyText = Color(0xFFE2E8F0)
private val ReportBarTrack = Color(0xFF1E2E42)
private val ReportBarFill = Color(0xFFF97316)
private val PermissionCalloutBg = Color(0xFF2B2414)
private val PermissionCalloutBorder = Color(0xFFD97706)
private val PermissionCalloutText = Color(0xFFFDE68A)

/**
 * Tab **SERVER**: Manajemen agen pemantau Python stdlib super ringan (~10 KB on-demand),
 * Ringkasan Keamanan SSH/fail2ban 24 jam, dan Metrik Sumber Daya Server.
 */
@Composable
internal fun ServerSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val monitor = uiState.serverMonitor

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ServerAgentControlCard(
            monitor = monitor,
            onEvent = onEvent
        )

        ServerSecuritySummaryCard(
            monitor = monitor,
            onEvent = onEvent
        )

        ServerResourcesCard(
            monitor = monitor
        )
    }
}

@Composable
private fun ServerAgentControlCard(
    monitor: ServerMonitorUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val playSfx = LocalRoxSfx.current
    val isBusy = monitor.isRefreshing ||
        monitor.installState == ServerMonitorInstallState.INSTALLING ||
        monitor.installState == ServerMonitorInstallState.UNINSTALLING

    val (pillLabel, pillBg, pillBorder, pillText) = resolveAgentStatusPill(monitor)

    SettingsSectionCard(title = "MONITORING SERVER SUPER RINGAN") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .background(pillBg)
                    .border(1.dp, pillBorder)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(pillText)
                )
                GrowtopiaOutlinedPixelText(
                    text = pillLabel,
                    color = pillText,
                    fontSize = 11.sp
                )
            }

            val versionText = when {
                monitor.installState == ServerMonitorInstallState.OUTDATED &&
                    monitor.installedVersion.isNotBlank() ->
                    "v${monitor.installedVersion} → v${monitor.expectedVersion}"
                monitor.installedVersion.isNotBlank() ->
                    "v${monitor.installedVersion}"
                else -> "Target v${monitor.expectedVersion}"
            }
            Text(
                text = versionText,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Text(
            text = "Agen Python 3 stdlib on-demand (~10 KB, zero background daemon). " +
                "Skrip hanya dijalankan sesaat di ~/.local/lib/roxterm/ saat tab dibuka atau " +
                "tombol ditekan, tanpa proses residen di RAM.",
            color = RoxTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaPanelBevel)
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )

        if (!monitor.isConnected) {
            Text(
                text = "SSH sedang terputus. Hubungkan koneksi SSH terlebih dahulu untuk memasang, " +
                    "memuat ulang, atau menghapus agen pemantau.",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaOutline)
                    .border(1.dp, GrowtopiaGoldBorder)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }

        if (!monitor.feedbackMessage.isNullOrBlank()) {
            Text(
                text = monitor.feedbackMessage,
                color = GrowtopiaEmeraldOnline,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaEmeraldDeep)
                    .border(1.dp, GrowtopiaEmeraldOnline)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }

        if (!monitor.errorMessage.isNullOrBlank()) {
            Text(
                text = monitor.errorMessage,
                color = GrowtopiaBubbleWhite,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaCrimsonDark)
                    .border(1.dp, GrowtopiaCrimson)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }

        ServerAgentActionButtons(
            monitor = monitor,
            isBusy = isBusy,
            onPlayClickSfx = { playSfx(SfxId.INTERACT) },
            onEvent = onEvent
        )
    }
}

@Composable
private fun ServerAgentActionButtons(
    monitor: ServerMonitorUiState,
    isBusy: Boolean,
    onPlayClickSfx: () -> Unit,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val canCallServer = monitor.isConnected && !isBusy

    when (monitor.installState) {
        ServerMonitorInstallState.NOT_INSTALLED,
        ServerMonitorInstallState.INSTALLING -> {
            val label = if (monitor.installState == ServerMonitorInstallState.INSTALLING) {
                "MEMASANG..."
            } else {
                "PASANG KE SERVER"
            }
            GrowtopiaWoodButton(
                onClick = {
                    onPlayClickSfx()
                    onEvent(SettingsHubEvent.InstallServerMonitor)
                },
                enabled = canCallServer,
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Pasang skrip monitor ringan ke server"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = label,
                    color = GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
        }

        ServerMonitorInstallState.OUTDATED -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = {
                        onPlayClickSfx()
                        onEvent(SettingsHubEvent.InstallServerMonitor)
                    },
                    enabled = canCallServer,
                    containerColor = GrowtopiaAmberAction,
                    topHighlightColor = GrowtopiaGoldTrim,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = GrowtopiaGoldBorder,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Perbarui skrip monitor ke versi terbaru"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (isBusy) "MEMPERBARUI..." else "PERBARUI SKRIP",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GrowtopiaWoodButton(
                    onClick = {
                        onPlayClickSfx()
                        onEvent(SettingsHubEvent.UninstallServerMonitor)
                    },
                    enabled = canCallServer,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Hapus agen monitor dari server"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = "HAPUS AGEN",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        ServerMonitorInstallState.INSTALLED,
        ServerMonitorInstallState.UNINSTALLING -> {
            val uninstallLabel =
                if (monitor.installState == ServerMonitorInstallState.UNINSTALLING) {
                    "MENGHAPUS..."
                } else {
                    "HAPUS AGEN"
                }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GrowtopiaWoodButton(
                    onClick = {
                        onPlayClickSfx()
                        onEvent(SettingsHubEvent.RefreshServerMonitor)
                    },
                    enabled = canCallServer,
                    containerColor = GrowtopiaSapphire,
                    topHighlightColor = GrowtopiaSapphireLight,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = GrowtopiaGoldBorder,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Muat ulang data monitor server"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = if (monitor.isRefreshing) "MEMUAT..." else "MUAT ULANG",
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GrowtopiaWoodButton(
                    onClick = {
                        onPlayClickSfx()
                        onEvent(SettingsHubEvent.UninstallServerMonitor)
                    },
                    enabled = canCallServer,
                    containerColor = GrowtopiaCrimsonDark,
                    topHighlightColor = GrowtopiaCrimson,
                    bottomShadowColor = GrowtopiaOutline,
                    rivetColor = null,
                    modifier = Modifier.weight(1f),
                    accessibilityLabel = "Hapus agen monitor dari server"
                ) {
                    GrowtopiaOutlinedPixelText(
                        text = uninstallLabel,
                        color = GrowtopiaBubbleWhite,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        ServerMonitorInstallState.UNKNOWN,
        ServerMonitorInstallState.ERROR -> {
            GrowtopiaWoodButton(
                onClick = {
                    onPlayClickSfx()
                    onEvent(SettingsHubEvent.CheckServerMonitorStatus)
                },
                enabled = canCallServer,
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaOutline,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Periksa status agen monitor di server"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = if (monitor.isRefreshing) "MEMERIKSA..." else "CEK STATUS",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun ServerSecuritySummaryCard(
    monitor: ServerMonitorUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val snapshot = monitor.snapshot
    val context = LocalContext.current
    val playSfx = LocalRoxSfx.current
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(1_600L)
            copiedNotice = false
        }
    }

    SettingsSectionCard(title = "RINGKASAN KEAMANAN 24 JAM") {
        if (snapshot == null) {
            Text(
                text = "Belum ada ringkasan keamanan 24 jam. Pasang agen atau tekan MUAT ULANG " +
                    "untuk mengambil statistik SSH & fail2ban langsung dari server.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ReportCardBg, RoundedCornerShape(6.dp))
                    .border(1.dp, ReportCardBorder, RoundedCornerShape(6.dp))
                    .padding(12.dp)
            )
            return@SettingsSectionCard
        }

        val security = snapshot.security
        val displayedIp = if (monitor.maskServerIp) {
            ServerSecurityReportFormatter.maskIpAddress(security.serverIp)
        } else {
            security.serverIp.trim()
        }
        val subtitle = listOf(
            security.hostname.trim(),
            displayedIp,
            security.reportDate.trim()
        ).filter { it.isNotEmpty() }.joinToString(" · ")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(ReportCardBg)
                .border(1.dp, ReportCardBorder, RoundedCornerShape(6.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Ringkasan keamanan 24 jam",
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            color = ReportMutedText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReportCompactActionChip(
                        label = if (monitor.maskServerIp) "TAMPIL IP" else "SENSOR IP",
                        accessibilityLabel = if (monitor.maskServerIp) {
                            "Tampilkan alamat IP server penuh"
                        } else {
                            "Sensor alamat IP server"
                        },
                        onClick = {
                            playSfx(SfxId.KEY_TICK)
                            onEvent(SettingsHubEvent.ToggleMaskServerIp)
                        }
                    )
                    ReportCompactActionChip(
                        label = if (copiedNotice) "TERSALIN" else "SALIN",
                        accentColor = if (copiedNotice) GrowtopiaEmeraldOnline else RoxTextPrimary,
                        accessibilityLabel = "Salin ringkasan keamanan 24 jam ke clipboard",
                        onClick = {
                            playSfx(SfxId.KEY_TICK)
                            val formatted = ServerSecurityReportFormatter.format24hSummary(
                                security = security,
                                maskIp = monitor.maskServerIp
                            )
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("RoxTerm Security 24h", formatted)
                            )
                            copiedNotice = true
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(ReportCardBorder)
            )

            SecurityStatusLines(security = security)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(ReportCardBorder)
            )

            AggressiveIpsSection(topIps = security.topAggressiveIps)

            ExternalLoginsSection(logins = security.successfulExternalLogins)

            if (security.reportTime.isNotBlank()) {
                Text(
                    text = security.reportTime.trim(),
                    color = ReportMutedText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (security.permissionNote.isNotBlank()) {
                Text(
                    text = security.permissionNote,
                    color = PermissionCalloutText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PermissionCalloutBg, RoundedCornerShape(4.dp))
                        .border(1.dp, PermissionCalloutBorder, RoundedCornerShape(4.dp))
                        .padding(horizontal = 9.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun ReportCompactActionChip(
    label: String,
    accessibilityLabel: String,
    onClick: () -> Unit,
    accentColor: Color = RoxTextPrimary
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .semantics { contentDescription = accessibilityLabel }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accentColor,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier
                .background(ReportChipBg, RoundedCornerShape(4.dp))
                .border(1.dp, ReportChipBorder, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun SecurityStatusLines(security: ServerSecuritySummary24h) {
    val fail2banText = security.fail2banStatus.ifBlank { "unknown" }
    val fail2banColor = when (fail2banText.lowercase(Locale.US)) {
        "active" -> RoxStatusWorking
        "failed" -> RoxStatusError
        "inactive" -> RoxStatusApproval
        else -> ReportMutedText
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "fail2ban:",
                color = ReportMutedText,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(fail2banColor)
            )
            Text(
                text = fail2banText,
                color = fail2banColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }

        Text(
            text = "Percobaan login gagal: ${security.failedLoginAttempts24h}",
            color = ReportBodyText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )

        Text(
            text = "IP diblokir (24 jam): ${security.bannedLast24h} · " +
                "sedang diblokir: ${security.currentlyBanned} · " +
                "total: ${security.totalBanned}",
            color = ReportBodyText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun AggressiveIpsSection(topIps: List<AggressiveIpEntry>) {
    val displayed = topIps.take(5)
    val maxAttempts = displayed.maxOfOrNull { it.attempts }?.coerceAtLeast(1) ?: 1

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "IP paling agresif:",
            color = ReportMutedText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (displayed.isEmpty()) {
            Text(
                text = "  (tidak ada)",
                color = ReportMutedText,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
        } else {
            displayed.forEach { entry ->
                val countLabel = entry.attempts.toString().padStart(4, ' ')
                val ipLabel = entry.ip.trim().ifEmpty { "-" }
                val barFraction = (entry.attempts.toFloat() / maxAttempts.toFloat())
                    .coerceIn(0.06f, 1f)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "$countLabel  $ipLabel",
                        color = ReportBodyText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(ReportBarTrack)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barFraction)
                                .fillMaxHeight()
                                .background(ReportBarFill)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalLoginsSection(logins: List<ExternalLoginEntry>) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = "Login berhasil dari luar:",
            color = ReportMutedText,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (logins.isEmpty()) {
            Text(
                text = "  (tidak ada)",
                color = ReportMutedText,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
        } else {
            logins.forEach { entry ->
                val ipLabel = entry.ip.trim().ifEmpty { "-" }
                val userLabel = entry.user.trim().ifEmpty { "-" }
                Text(
                    text = "  ${entry.count}× $ipLabel ($userLabel)",
                    color = GrowtopiaEmeraldOnline,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ServerResourcesCard(monitor: ServerMonitorUiState) {
    val snapshot = monitor.snapshot

    SettingsSectionCard(title = "SUMBER DAYA SERVER") {
        if (snapshot == null) {
            Text(
                text = "Metrik CPU, RAM, Swap, Disk `/`, uptime, dan sesi tmux akan tampil " +
                    "setelah snapshot diambil.",
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaSlotBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .padding(10.dp)
            )
            return@SettingsSectionCard
        }

        val res = snapshot.resources
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaSlotBg)
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val cpuFraction = (res.cpuPercent / 100f).coerceIn(0f, 1f)
            ResourceBarRow(
                label = "CPU (${res.cpuCores} core)",
                valueText = "${formatOneDecimal(res.cpuPercent)}%",
                fraction = cpuFraction,
                subtitle = "Load 1m/5m/15m: ${formatTwoDecimals(res.load1)} / " +
                    "${formatTwoDecimals(res.load5)} / ${formatTwoDecimals(res.load15)}"
            )

            val ramFraction = if (res.memTotalMb > 0L) {
                (res.memUsedMb.toFloat() / res.memTotalMb.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val ramPct = (ramFraction * 100f).toInt()
            ResourceBarRow(
                label = "RAM",
                valueText = "${res.memUsedMb} / ${res.memTotalMb} MiB ($ramPct%)",
                fraction = ramFraction
            )

            val swapFraction = if (res.swapTotalMb > 0L) {
                (res.swapUsedMb.toFloat() / res.swapTotalMb.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val swapValue = if (res.swapTotalMb > 0L) {
                "${res.swapUsedMb} / ${res.swapTotalMb} MiB"
            } else {
                "Tidak aktif (0 MiB)"
            }
            ResourceBarRow(
                label = "Swap",
                valueText = swapValue,
                fraction = swapFraction
            )

            val diskFraction = if (res.diskTotalGb > 0f) {
                (res.diskUsedGb / res.diskTotalGb).coerceIn(0f, 1f)
            } else {
                0f
            }
            val diskPct = (diskFraction * 100f).toInt()
            ResourceBarRow(
                label = "Disk /",
                valueText = "${formatOneDecimal(res.diskUsedGb)} / " +
                    "${formatOneDecimal(res.diskTotalGb)} GB ($diskPct%)",
                fraction = diskFraction
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ResourceStatChip(
                    label = "Uptime",
                    value = formatUptimeDuration(res.uptimeSec),
                    modifier = Modifier.weight(1f)
                )
                ResourceStatChip(
                    label = "tmux",
                    value = "${res.tmuxSessionCount} sesi",
                    modifier = Modifier.weight(1f)
                )
                ResourceStatChip(
                    label = "SSH",
                    value = "${res.sshClientCount} klien",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ResourceBarRow(
    label: String,
    valueText: String,
    fraction: Float,
    subtitle: String? = null
) {
    val barColor = when {
        fraction >= 0.90f -> RoxStatusError
        fraction >= 0.70f -> RoxStatusApproval
        else -> RoxStatusWorking
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = GrowtopiaBubbleWhite,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            Text(
                text = valueText,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(GrowtopiaOutline)
                .border(1.dp, GrowtopiaPanelHighlight)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(barColor)
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun ResourceStatChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(GrowtopiaPanelBevel)
            .border(1.dp, GrowtopiaPanelHighlight)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 1
        )
        Text(
            text = value,
            color = GrowtopiaGoldTrim,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class AgentStatusPillStyle(
    val label: String,
    val containerColor: Color,
    val borderColor: Color,
    val textColor: Color
)

private fun resolveAgentStatusPill(monitor: ServerMonitorUiState): AgentStatusPillStyle {
    if (!monitor.isConnected) {
        return AgentStatusPillStyle(
            label = "SSH TERPUTUS",
            containerColor = GrowtopiaOutline,
            borderColor = RoxStatusIdle,
            textColor = RoxTextSecondary
        )
    }
    return when (monitor.installState) {
        ServerMonitorInstallState.INSTALLED -> AgentStatusPillStyle(
            label = "TERPASANG",
            containerColor = GrowtopiaEmeraldDeep,
            borderColor = GrowtopiaEmeraldOnline,
            textColor = GrowtopiaEmeraldOnline
        )
        ServerMonitorInstallState.OUTDATED -> AgentStatusPillStyle(
            label = "PERLU UPDATE",
            containerColor = PermissionCalloutBg,
            borderColor = GrowtopiaGoldBorder,
            textColor = GrowtopiaGoldTrim
        )
        ServerMonitorInstallState.NOT_INSTALLED -> AgentStatusPillStyle(
            label = "BELUM TERPASANG",
            containerColor = GrowtopiaPanelBevel,
            borderColor = GrowtopiaPanelHighlight,
            textColor = GrowtopiaBubbleWhite
        )
        ServerMonitorInstallState.INSTALLING -> AgentStatusPillStyle(
            label = "MEMASANG...",
            containerColor = GrowtopiaTealDark,
            borderColor = GrowtopiaTealTrim,
            textColor = GrowtopiaBubbleWhite
        )
        ServerMonitorInstallState.UNINSTALLING -> AgentStatusPillStyle(
            label = "MENGHAPUS...",
            containerColor = GrowtopiaCrimsonDark,
            borderColor = GrowtopiaCrimson,
            textColor = GrowtopiaBubbleWhite
        )
        ServerMonitorInstallState.ERROR -> AgentStatusPillStyle(
            label = "GAGAL",
            containerColor = GrowtopiaCrimsonDark,
            borderColor = GrowtopiaCrimson,
            textColor = GrowtopiaBubbleWhite
        )
        ServerMonitorInstallState.UNKNOWN -> AgentStatusPillStyle(
            label = if (monitor.isRefreshing) "MENGECEK..." else "BELUM DICEK",
            containerColor = GrowtopiaPanelBevel,
            borderColor = GrowtopiaPanelHighlight,
            textColor = RoxTextSecondary
        )
    }
}

private fun formatOneDecimal(value: Float): String =
    String.format(Locale.US, "%.1f", value.coerceAtLeast(0f))

private fun formatTwoDecimals(value: Float): String =
    String.format(Locale.US, "%.2f", value.coerceAtLeast(0f))

private fun formatUptimeDuration(uptimeSec: Long): String {
    val safeSec = uptimeSec.coerceAtLeast(0L)
    val days = safeSec / 86_400L
    val hours = (safeSec % 86_400L) / 3_600L
    val minutes = (safeSec % 3_600L) / 60L
    return when {
        days > 0L -> "${days}h ${hours}j ${minutes}m"
        hours > 0L -> "${hours}j ${minutes}m"
        else -> "${minutes}m"
    }
}
