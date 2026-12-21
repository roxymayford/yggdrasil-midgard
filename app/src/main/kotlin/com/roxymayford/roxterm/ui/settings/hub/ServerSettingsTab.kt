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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlinx.coroutines.delay
import java.util.Locale

private val LeaderboardSurfaceBg = Color(0xFF14121B)
private val LeaderboardTrackBg = Color(0xFF221E2E)
private val LeaderboardDivider = Color(0xFF2A2638)
private val LeaderboardMutedText = Color(0xFF9CA3AF)
private val LeaderboardGold = Color(0xFFFFD24C)
private val LeaderboardGoldBg = Color(0xFF2E240B)
private val LeaderboardGoldBorder = Color(0xB3FFD24C)
private val LeaderboardSilver = Color(0xFFCBD6E2)
private val LeaderboardSilverBg = Color(0xFF1F2530)
private val LeaderboardSilverBorder = Color(0x88CBD6E2)
private val LeaderboardBronze = Color(0xFFE09153)
private val LeaderboardBronzeBg = Color(0xFF2B1C12)
private val LeaderboardBronzeBorder = Color(0x88E09153)
private val LeaderboardSlateBorder = Color(0xFF352C47)
private val LeaderboardHitCrimsonBg = Color(0xFF36121B)
private val LeaderboardHitCrimsonBorder = Color(0xFF9E1638)
private val LeaderboardHitCrimsonText = Color(0xFFFF8B94)
private val LeaderboardHitAmberBg = Color(0xFF2D1D0D)
private val LeaderboardHitAmberBorder = Color(0xFFB45309)
private val LeaderboardHitAmberText = Color(0xFFFDBA74)
private val LeaderboardEmeraldBorder = Color(0x667BF08C)
private val LeaderboardEmeraldChipBg = Color(0xFF0A2A20)
private val PermissionCalloutBg = Color(0xFF2B2414)
private val PermissionCalloutBorder = Color(0xFFD97706)
private val PermissionCalloutText = Color(0xFFFDE68A)

private const val LIVE_POLL_INTERVAL_MS = 10_000L
private const val LEADERBOARD_MIN_BAR_FRACTION = 0.08f
private const val LEADERBOARD_TOP_LIMIT = 5
private const val EXTERNAL_LOGIN_TOP_LIMIT = 10

/**
 * Tingkatan warna medali untuk papan peringkat IP paling agresif (24 jam).
 */
internal enum class IpLeaderboardTier {
    GOLD,
    SILVER,
    BRONZE,
    STANDARD
}

/**
 * Satu baris papan peringkat IP paling agresif yang sudah diurutkan dan dinormalisasi untuk tampilan sempit.
 */
@Immutable
internal data class RankedAggressiveIp(
    val rank: Int,
    val ip: String,
    val attempts: Int,
    val barFraction: Float,
    val tier: IpLeaderboardTier
)

/**
 * Satu baris papan peringkat login SSH eksternal yang berhasil dalam 24 jam terakhir.
 */
@Immutable
internal data class RankedExternalLogin(
    val rank: Int,
    val ip: String,
    val user: String,
    val count: Int
)

/**
 * Mengurutkan dan menormalisasi daftar IP agresif menjadi entri leaderboard `#1..#limit`
 * dengan `barFraction` terjamin dalam rentang `0.08f..1f` dan tier medali deterministik.
 */
internal fun rankAggressiveIpsForLeaderboard(
    entries: List<AggressiveIpEntry>,
    limit: Int = LEADERBOARD_TOP_LIMIT
): List<RankedAggressiveIp> {
    if (entries.isEmpty() || limit <= 0) return emptyList()
    val sorted = entries
        .map { entry ->
            val safeIp = entry.ip.trim().ifEmpty { "-" }
            val safeAttempts = entry.attempts.coerceAtLeast(0)
            AggressiveIpEntry(ip = safeIp, attempts = safeAttempts)
        }
        .sortedWith(compareByDescending<AggressiveIpEntry> { it.attempts }.thenBy { it.ip })
        .take(limit)

    val maxAttempts = sorted.maxOf { it.attempts }.coerceAtLeast(1)
    return sorted.mapIndexed { index, entry ->
        val rank = index + 1
        val fraction = (entry.attempts.toFloat() / maxAttempts.toFloat())
            .coerceIn(LEADERBOARD_MIN_BAR_FRACTION, 1f)
        val tier = when (rank) {
            1 -> IpLeaderboardTier.GOLD
            2 -> IpLeaderboardTier.SILVER
            3 -> IpLeaderboardTier.BRONZE
            else -> IpLeaderboardTier.STANDARD
        }
        RankedAggressiveIp(
            rank = rank,
            ip = entry.ip,
            attempts = entry.attempts,
            barFraction = fraction,
            tier = tier
        )
    }
}

/**
 * Mengurutkan daftar login eksternal berhasil secara deterministik (jumlah terbanyak terlebih dahulu).
 */
internal fun rankExternalLoginsForLeaderboard(
    entries: List<ExternalLoginEntry>,
    limit: Int = EXTERNAL_LOGIN_TOP_LIMIT
): List<RankedExternalLogin> {
    if (entries.isEmpty() || limit <= 0) return emptyList()
    return entries
        .map { entry ->
            ExternalLoginEntry(
                ip = entry.ip.trim().ifEmpty { "-" },
                user = entry.user.trim().ifEmpty { "-" },
                count = entry.count.coerceAtLeast(0)
            )
        }
        .sortedWith(
            compareByDescending<ExternalLoginEntry> { it.count }
                .thenBy { it.ip }
                .thenBy { it.user }
        )
        .take(limit)
        .mapIndexed { index, entry ->
            RankedExternalLogin(
                rank = index + 1,
                ip = entry.ip,
                user = entry.user,
                count = entry.count
            )
        }
}

/**
 * Tab **SERVER**: Manajemen agen pemantau Python stdlib super ringan (`MemoryMax=28M`, `0 MB` idle),
 * 5 grafik interaktif bergaya SemutSSH, Task Manager pemakaian RAM, dan Ringkasan Keamanan 24 jam.
 */
@Composable
internal fun ServerSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val monitor = uiState.serverMonitor
    val isServerTabActive = uiState.selectedTab == SettingsTab.SERVER
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnEvent by rememberUpdatedState(onEvent)

    LaunchedEffect(
        lifecycleOwner,
        monitor.livePollEnabled,
        monitor.installState,
        monitor.isConnected,
        isServerTabActive
    ) {
        if (monitor.livePollEnabled &&
            monitor.installState == ServerMonitorInstallState.INSTALLED &&
            monitor.isConnected &&
            isServerTabActive
        ) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(LIVE_POLL_INTERVAL_MS)
                    latestOnEvent(SettingsHubEvent.PollQuickServerSample)
                }
            }
        }
    }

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

        if (monitor.installState == ServerMonitorInstallState.INSTALLED) {
            ServerMonitorChartsSection(snapshot = monitor.snapshot)
            ServerRamTaskManagerCard(snapshot = monitor.snapshot)
        }

        ServerSecuritySummaryCard(
            monitor = monitor,
            onEvent = onEvent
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
            text = "Agen Python 3 stdlib on-demand (batas cgroup < 28 MB, 0 MB saat idle). " +
                "Skrip hanya berjalan sesaat di ~/.local/lib/roxterm/ saat diminta atau lewat " +
                "timer 1 menit opsional.",
            color = RoxTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(GrowtopiaPanelBevel)
                .border(1.dp, GrowtopiaPanelHighlight)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )

        val loadedSnapshot = monitor.snapshot
        if (loadedSnapshot != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AgentRamCapBadge(
                    agentPeakRamMb = loadedSnapshot.resources.agentPeakRamMb,
                    showCapText = false
                )
                Text(
                    text = "${loadedSnapshot.history.size} titik riwayat",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
        }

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

        if (monitor.installState == ServerMonitorInstallState.INSTALLED) {
            ServerMonitorOptionPills(
                monitor = monitor,
                onPlayTickSfx = { playSfx(SfxId.KEY_TICK) },
                onEvent = onEvent
            )
        }
    }
}

@Composable
private fun ServerMonitorOptionPills(
    monitor: ServerMonitorUiState,
    onPlayTickSfx: () -> Unit,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val timerActive = monitor.snapshot?.resources?.timerActive == true
    val canControl = monitor.isConnected

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MonitorOptionTogglePill(
            label = "Live 10 dtk",
            checked = monitor.livePollEnabled,
            enabled = canControl,
            statusCaption = if (monitor.livePollEnabled) "AKTIF" else "MATI",
            accessibilityLabel = "Aktifkan atau matikan pembaruan grafik otomatis setiap 10 detik",
            onToggle = {
                onPlayTickSfx()
                onEvent(SettingsHubEvent.ToggleLivePoll(!monitor.livePollEnabled))
            },
            modifier = Modifier.weight(1f)
        )
        MonitorOptionTogglePill(
            label = "Riwayat 1 mnt (0 MB idle)",
            checked = timerActive,
            enabled = canControl && !monitor.isTogglingTimer,
            statusCaption = when {
                monitor.isTogglingTimer -> "MENGATUR..."
                timerActive -> "AKTIF"
                else -> "MATI"
            },
            accessibilityLabel = "Aktifkan atau matikan timer systemd 1 menit di server",
            onToggle = {
                onPlayTickSfx()
                onEvent(SettingsHubEvent.ToggleServerHistoryTimer(!timerActive))
            },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MonitorOptionTogglePill(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    statusCaption: String,
    accessibilityLabel: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (checked) GrowtopiaEmeraldDeep else GrowtopiaSlotBg
    val borderColor = if (checked) GrowtopiaEmeraldOnline else GrowtopiaPanelHighlight
    val dotColor = if (checked) GrowtopiaEmeraldOnline else RoxStatusIdle
    val titleColor = if (checked) GrowtopiaBubbleWhite else RoxTextPrimary

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(5.dp))
            .alpha(if (enabled) 1f else 0.55f)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                contentDescription = accessibilityLabel
            }
            .clickable(enabled = enabled, role = Role.Switch, onClick = onToggle)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                color = titleColor,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = statusCaption,
                color = if (checked) GrowtopiaEmeraldOnline else RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1
            )
        }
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
                    .background(LeaderboardSurfaceBg, RoundedCornerShape(6.dp))
                    .border(1.dp, LeaderboardDivider, RoundedCornerShape(6.dp))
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
        val hostMeta = listOf(security.hostname.trim(), displayedIp)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        val timeStamp = listOf(security.reportDate.trim(), security.reportTime.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(LeaderboardSurfaceBg)
                .border(1.dp, GrowtopiaPanelHighlight, RoundedCornerShape(6.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Baris metadata host/IP + tanggal laporan (terpisah dari tombol agar tidak pernah nabrak di 360dp)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = hostMeta.ifEmpty { "Ringkasan SSH & fail2ban" },
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (timeStamp.isNotEmpty()) {
                        Text(
                            text = timeStamp,
                            color = LeaderboardMutedText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(LeaderboardTrackBg)
                                .border(1.dp, LeaderboardDivider, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // Baris aksi simetris 2 kolom dengan target sentuh >= 48dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                        },
                        modifier = Modifier.weight(1f)
                    )
                    ReportCompactActionChip(
                        label = if (copiedNotice) "TERSALIN" else "SALIN",
                        accentColor = if (copiedNotice) GrowtopiaEmeraldOnline else RoxTextPrimary,
                        borderColor = if (copiedNotice) GrowtopiaEmeraldOnline else GrowtopiaPanelHighlight,
                        containerColor = if (copiedNotice) LeaderboardEmeraldChipBg else GrowtopiaSlotBg,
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
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            SecurityStatusLines(security = security)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(LeaderboardDivider)
            )

            AggressiveIpsSection(topIps = security.topAggressiveIps)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(LeaderboardDivider)
            )

            ExternalLoginsSection(logins = security.successfulExternalLogins)

            if (security.permissionNote.isNotBlank()) {
                Text(
                    text = security.permissionNote,
                    color = PermissionCalloutText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PermissionCalloutBg, RoundedCornerShape(5.dp))
                        .border(1.dp, PermissionCalloutBorder, RoundedCornerShape(5.dp))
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
    modifier: Modifier = Modifier,
    accentColor: Color = RoxTextPrimary,
    borderColor: Color = GrowtopiaPanelHighlight,
    containerColor: Color = GrowtopiaSlotBg
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(5.dp))
            .semantics { contentDescription = accessibilityLabel }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accentColor,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SecurityStatusLines(security: ServerSecuritySummary24h) {
    val fail2banText = security.fail2banStatus.ifBlank { "unknown" }
    val (fail2banColor, fail2banBg, fail2banBorder) = when (fail2banText.lowercase(Locale.US)) {
        "active" -> Triple(GrowtopiaEmeraldOnline, LeaderboardEmeraldChipBg, GrowtopiaEmeraldOnline)
        "failed" -> Triple(RoxStatusError, LeaderboardHitCrimsonBg, GrowtopiaCrimson)
        "inactive" -> Triple(RoxStatusApproval, LeaderboardHitAmberBg, GrowtopiaGoldBorder)
        else -> Triple(LeaderboardMutedText, LeaderboardTrackBg, LeaderboardSlateBorder)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "STATUS FAIL2BAN",
                color = LeaderboardMutedText,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(fail2banBg)
                    .border(1.dp, fail2banBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(fail2banColor)
                )
                Text(
                    text = fail2banText.uppercase(Locale.US),
                    color = fail2banColor,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SecurityKpiTile(
                label = "GAGAL 24J",
                value = security.failedLoginAttempts24h.toString(),
                valueColor = if (security.failedLoginAttempts24h > 0) {
                    LeaderboardHitCrimsonText
                } else {
                    GrowtopiaEmeraldOnline
                },
                modifier = Modifier.weight(1f)
            )
            SecurityKpiTile(
                label = "BLOK 24J",
                value = security.bannedLast24h.toString(),
                valueColor = if (security.bannedLast24h > 0) LeaderboardGold else RoxTextPrimary,
                modifier = Modifier.weight(1f)
            )
            SecurityKpiTile(
                label = "AKTIF/TOTAL",
                value = "${security.currentlyBanned}/${security.totalBanned}",
                valueColor = RoxTextPrimary,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SecurityKpiTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(LeaderboardTrackBg)
            .border(1.dp, LeaderboardDivider, RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = LeaderboardMutedText,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = value,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AggressiveIpsSection(topIps: List<AggressiveIpEntry>) {
    val ranked = remember(topIps) {
        rankAggressiveIpsForLeaderboard(topIps, limit = LEADERBOARD_TOP_LIMIT)
    }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LEADERBOARD IP AGRESIF (24 JAM)",
                color = GrowtopiaGoldTrim,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (ranked.isEmpty()) "0 IP" else "TOP ${ranked.size}",
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(LeaderboardGoldBg)
                    .border(1.dp, GrowtopiaGoldBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (ranked.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(GrowtopiaPanelBevel)
                    .border(1.dp, LeaderboardDivider, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(GrowtopiaEmeraldOnline)
                )
                Text(
                    text = "Tidak ada IP agresif dalam 24 jam terakhir.",
                    color = LeaderboardMutedText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        } else {
            ranked.forEach { entry ->
                AggressiveIpLeaderboardRow(entry = entry)
            }
        }
    }
}

private data class TierAccentStyle(
    val rowBorder: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val barFill: Color,
    val countBg: Color,
    val countBorder: Color,
    val countText: Color
)

private fun resolveTierAccentStyle(tier: IpLeaderboardTier): TierAccentStyle = when (tier) {
    IpLeaderboardTier.GOLD -> TierAccentStyle(
        rowBorder = LeaderboardGoldBorder,
        badgeBg = LeaderboardGoldBg,
        badgeText = LeaderboardGold,
        barFill = LeaderboardGold,
        countBg = LeaderboardHitCrimsonBg,
        countBorder = LeaderboardHitCrimsonBorder,
        countText = LeaderboardHitCrimsonText
    )
    IpLeaderboardTier.SILVER -> TierAccentStyle(
        rowBorder = LeaderboardSilverBorder,
        badgeBg = LeaderboardSilverBg,
        badgeText = LeaderboardSilver,
        barFill = LeaderboardSilver,
        countBg = LeaderboardHitAmberBg,
        countBorder = LeaderboardHitAmberBorder,
        countText = LeaderboardHitAmberText
    )
    IpLeaderboardTier.BRONZE -> TierAccentStyle(
        rowBorder = LeaderboardBronzeBorder,
        badgeBg = LeaderboardBronzeBg,
        badgeText = LeaderboardBronze,
        barFill = LeaderboardBronze,
        countBg = LeaderboardHitAmberBg,
        countBorder = LeaderboardHitAmberBorder,
        countText = LeaderboardHitAmberText
    )
    IpLeaderboardTier.STANDARD -> TierAccentStyle(
        rowBorder = LeaderboardSlateBorder,
        badgeBg = LeaderboardTrackBg,
        badgeText = LeaderboardMutedText,
        barFill = GrowtopiaAmberAction,
        countBg = LeaderboardHitAmberBg,
        countBorder = LeaderboardHitAmberBorder,
        countText = LeaderboardHitAmberText
    )
}

@Composable
private fun AggressiveIpLeaderboardRow(entry: RankedAggressiveIp) {
    val style = resolveTierAccentStyle(entry.tier)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(GrowtopiaOutline)
            .border(1.dp, style.rowBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(32.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(style.badgeBg)
                    .border(1.dp, style.rowBorder, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${entry.rank}",
                    color = style.badgeText,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
            }

            Text(
                text = entry.ip,
                color = RoxTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (entry.rank == 1) FontWeight.Bold else FontWeight.Normal,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Text(
                text = "${entry.attempts}×",
                color = style.countText,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(style.countBg)
                    .border(1.dp, style.countBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }

        // Bar tingkat keparahan di bawah baris IP agar tidak pernah memotong IP pada layar sempit 360dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(LeaderboardTrackBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(entry.barFraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(style.barFill)
            )
        }
    }
}

@Composable
private fun ExternalLoginsSection(logins: List<ExternalLoginEntry>) {
    val ranked = remember(logins) {
        rankExternalLoginsForLeaderboard(logins, limit = EXTERNAL_LOGIN_TOP_LIMIT)
    }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LOGIN EKSTERNAL BERHASIL",
                color = GrowtopiaEmeraldOnline,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${ranked.size} SESI",
                color = GrowtopiaEmeraldOnline,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(LeaderboardEmeraldChipBg)
                    .border(1.dp, GrowtopiaEmeraldOnline, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (ranked.isEmpty()) {
            Text(
                text = "Belum ada login eksternal tercatat dalam 24 jam.",
                color = LeaderboardMutedText,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(GrowtopiaPanelBevel)
                    .border(1.dp, LeaderboardDivider, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp)
            )
        } else {
            ranked.forEach { entry ->
                ExternalLoginLeaderboardRow(entry = entry, showRank = ranked.size > 1)
            }
        }
    }
}

@Composable
private fun ExternalLoginLeaderboardRow(
    entry: RankedExternalLogin,
    showRank: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(GrowtopiaOutline)
            .border(1.dp, LeaderboardEmeraldBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(32.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(LeaderboardEmeraldChipBg)
                .border(1.dp, GrowtopiaEmeraldOnline, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (showRank) "#${entry.rank}" else "OK",
                color = GrowtopiaEmeraldOnline,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }

        Text(
            text = entry.ip,
            color = RoxTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Text(
            text = entry.user,
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 80.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(LeaderboardTrackBg)
                .border(1.dp, LeaderboardDivider, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )

        Text(
            text = "${entry.count}×",
            color = GrowtopiaEmeraldOnline,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(LeaderboardEmeraldChipBg)
                .border(1.dp, LeaderboardEmeraldBorder, RoundedCornerShape(4.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp)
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
