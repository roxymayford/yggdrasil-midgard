package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Status pemasangan skrip pemantau ringan `roxterm-monitor.py` di server tujuan.
 */
@Immutable
enum class ServerMonitorInstallState {
    UNKNOWN,
    NOT_INSTALLED,
    OUTDATED,
    INSTALLED,
    INSTALLING,
    UNINSTALLING,
    ERROR
}

/**
 * Satu entri alamat IP dengan jumlah percobaan login gagal terbanyak dalam 24 jam terakhir.
 */
@Serializable
@Immutable
data class AggressiveIpEntry(
    val ip: String = "",
    val attempts: Int = 0
)

/**
 * Satu entri login SSH berhasil dari luar loopback dalam 24 jam terakhir.
 */
@Serializable
@Immutable
data class ExternalLoginEntry(
    val ip: String = "",
    val user: String = "",
    val count: Int = 0
)

/**
 * Satu titik riwayat metrik server dari ring-buffer `monitor_history.jsonl` (maksimal 120 titik).
 */
@Serializable
@Immutable
data class ServerHistoryPoint(
    val ts: Long = 0L,
    val label: String = "",
    val fullTime: String = "",
    val cpuAvg: Float = 0f,
    val cpuPeak: Float = 0f,
    val memPct: Float = 0f,
    val load1: Float = 0f,
    val diskPct: Float = 0f,
    val netRxBps: Float = 0f,
    val netTxBps: Float = 0f
)

/**
 * Satu entri proses teratas berdasarkan pemakaian RSS RAM di server.
 */
@Serializable
@Immutable
data class ServerRamProcessEntry(
    val pid: Int = 0,
    val name: String = "",
    val cmd: String = "",
    val rssMb: Float = 0f,
    val memPct: Float = 0f,
    val user: String = ""
)

/**
 * Ringkasan keamanan SSH & fail2ban 24 jam terakhir dari server.
 */
@Immutable
data class ServerSecuritySummary24h(
    val hostname: String = "",
    val serverIp: String = "",
    val reportDate: String = "",
    val reportTime: String = "",
    val fail2banStatus: String = "unknown",
    val failedLoginAttempts24h: Int = 0,
    val bannedLast24h: Int = 0,
    val currentlyBanned: Int = 0,
    val totalBanned: Int = 0,
    val topAggressiveIps: List<AggressiveIpEntry> = emptyList(),
    val successfulExternalLogins: List<ExternalLoginEntry> = emptyList(),
    val permissionNote: String = ""
)

/**
 * Metrik sumber daya server on-demand & live sample (CPU, load, RAM detail, swap, disk `/`, jaringan, tmux, SSH, dan RAM agen).
 */
@Immutable
data class ServerResourceMetrics(
    val uptimeSec: Long = 0L,
    val cpuCores: Int = 1,
    val cpuPercent: Float = 0f,
    val load1: Float = 0f,
    val load5: Float = 0f,
    val load15: Float = 0f,
    val memUsedMb: Long = 0L,
    val memTotalMb: Long = 0L,
    val memAvailableMb: Long = 0L,
    val memCachedMb: Long = 0L,
    val memBuffersMb: Long = 0L,
    val swapUsedMb: Long = 0L,
    val swapTotalMb: Long = 0L,
    val diskUsedGb: Float = 0f,
    val diskTotalGb: Float = 0f,
    val netRxBps: Float = 0f,
    val netTxBps: Float = 0f,
    val tmuxSessionCount: Int = 0,
    val sshClientCount: Int = 0,
    val agentPeakRamMb: Float = 0f,
    val timerActive: Boolean = false
)

/**
 * Snapshot gabungan keamanan 24 jam, metrik sumber daya, riwayat grafik, dan proses RAM teratas dari `roxterm-monitor.py`.
 */
@Immutable
data class ServerMonitorSnapshot(
    val version: String = "",
    val security: ServerSecuritySummary24h = ServerSecuritySummary24h(),
    val resources: ServerResourceMetrics = ServerResourceMetrics(),
    val history: List<ServerHistoryPoint> = emptyList(),
    val topRamProcesses: List<ServerRamProcessEntry> = emptyList()
)

/**
 * Hasil pemeriksaan versi & SHA-256 skrip pemantau di server tanpa melakukan pemasangan otomatis.
 */
@Immutable
data class ServerMonitorVersionInfo(
    val state: ServerMonitorInstallState,
    val installedVersion: String = "",
    val installedSha256: String = "",
    val expectedVersion: String = "2.0.0",
    val expectedSha256: String = ""
)

/**
 * State tampilan untuk tab **Server** pada Hub Pengaturan.
 */
@Immutable
data class ServerMonitorUiState(
    val installState: ServerMonitorInstallState = ServerMonitorInstallState.UNKNOWN,
    val installedVersion: String = "",
    val expectedVersion: String = "2.0.0",
    val isRefreshing: Boolean = false,
    val isConnected: Boolean = false,
    val maskServerIp: Boolean = true,
    val livePollEnabled: Boolean = false,
    val isTogglingTimer: Boolean = false,
    val snapshot: ServerMonitorSnapshot? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

/**
 * Pemformat laju jaringan (bytes/detik) untuk header metrik dan sumbu Y grafik.
 */
object ServerMetricFormatter {

    private const val KIB = 1024f
    private const val MIB = 1024f * 1024f
    private const val GIB = 1024f * 1024f * 1024f

    /**
     * Memformat laju transfer byte per detik menjadi teks ringkas (`"466 B/s"`, `"2.3 KB/s"`, `"1.4 MB/s"`).
     */
    fun formatRateBps(bps: Float): String {
        val safe = if (bps.isFinite() && bps > 0f) bps else 0f
        return when {
            safe < KIB -> "${safe.roundToInt()} B/s"
            safe < MIB -> "${String.format(Locale.US, "%.1f", safe / KIB)} KB/s"
            safe < GIB -> "${String.format(Locale.US, "%.1f", safe / MIB)} MB/s"
            else -> "${String.format(Locale.US, "%.1f", safe / GIB)} GB/s"
        }
    }

    /**
     * Memformat label sumbu Y grafik jaringan menjadi token ringkas (`"0B"`, `"488K"`, `"1.4M"`).
     */
    fun formatAxisBytes(bps: Float): String {
        val safe = if (bps.isFinite() && bps > 0f) bps else 0f
        return when {
            safe < KIB -> "${safe.roundToInt()}B"
            safe < MIB -> "${(safe / KIB).roundToInt()}K"
            safe < GIB -> "${String.format(Locale.US, "%.1f", safe / MIB)}M"
            else -> "${String.format(Locale.US, "%.1f", safe / GIB)}G"
        }
    }
}

/**
 * Pemformat laporan ringkasan keamanan 24 jam dan penyensoran IP server untuk tampilan maupun salinan clipboard.
 */
object ServerSecurityReportFormatter {

    private const val IPV4_OCTET_COUNT = 4
    private const val IPV4_MAX_OCTET = 255

    /**
     * Menyensor oktet tengah alamat IPv4 (`100.64.12.34` -> `100.•••.•••.34`) atau segmen tengah IPv6.
     * String kosong atau spasi dikembalikan sebagai string kosong tanpa melempar pengecualian.
     */
    fun maskIpAddress(ip: String): String {
        val trimmed = ip.trim()
        if (trimmed.isEmpty()) return ""

        if (trimmed.contains(':')) {
            val segments = trimmed.split(':')
            val first = segments.firstOrNull().orEmpty()
            val rawLast = segments.lastOrNull().orEmpty()
            val maskedLast = if (rawLast.contains('.')) maskIpAddress(rawLast) else rawLast
            return when {
                first.isNotEmpty() && maskedLast.isNotEmpty() -> "$first:••••:$maskedLast"
                maskedLast.isNotEmpty() -> "••••:$maskedLast"
                first.isNotEmpty() -> "$first:••••"
                else -> "••••"
            }
        }

        val ipv4Parts = trimmed.split('.')
        val isIpv4 = ipv4Parts.size == IPV4_OCTET_COUNT && ipv4Parts.all { part ->
            val value = part.toIntOrNull()
            value != null && value in 0..IPV4_MAX_OCTET
        }
        if (isIpv4) {
            return "${ipv4Parts[0]}.•••.•••.${ipv4Parts[3]}"
        }

        return trimmed
    }

    /**
     * Memformat ringkasan keamanan 24 jam ke teks siap salin yang seragam dengan kartu laporan.
     */
    fun format24hSummary(
        security: ServerSecuritySummary24h,
        maskIp: Boolean
    ): String = buildString {
        appendLine("Ringkasan keamanan 24 jam")
        val formattedServerIp = if (maskIp) {
            maskIpAddress(security.serverIp)
        } else {
            security.serverIp.trim()
        }
        val metaParts = listOf(
            security.hostname.trim(),
            formattedServerIp,
            security.reportDate.trim()
        ).filter { it.isNotEmpty() }
        if (metaParts.isNotEmpty()) {
            appendLine(metaParts.joinToString(" · "))
        }

        appendLine()
        appendLine("fail2ban: ${security.fail2banStatus.ifBlank { "unknown" }}")
        appendLine("Percobaan login gagal: ${security.failedLoginAttempts24h}")
        appendLine(
            "IP diblokir (24 jam): ${security.bannedLast24h} · " +
                "sedang diblokir: ${security.currentlyBanned} · " +
                "total: ${security.totalBanned}"
        )

        appendLine()
        appendLine("IP paling agresif:")
        if (security.topAggressiveIps.isEmpty()) {
            appendLine("  (tidak ada)")
        } else {
            security.topAggressiveIps.forEach { entry ->
                val ipLabel = entry.ip.trim().ifEmpty { "-" }
                appendLine("  ${entry.attempts}  $ipLabel")
            }
        }

        appendLine()
        appendLine("Login berhasil dari luar:")
        if (security.successfulExternalLogins.isEmpty()) {
            appendLine("  (tidak ada)")
        } else {
            security.successfulExternalLogins.forEach { entry ->
                val ipLabel = entry.ip.trim().ifEmpty { "-" }
                val userLabel = entry.user.trim().ifEmpty { "-" }
                appendLine("  ${entry.count}× $ipLabel ($userLabel)")
            }
        }

        if (security.reportTime.isNotBlank()) {
            appendLine()
            append(security.reportTime.trim())
        }
    }.trimEnd()
}
