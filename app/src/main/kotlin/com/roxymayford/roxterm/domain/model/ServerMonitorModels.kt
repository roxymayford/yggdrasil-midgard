package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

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
 * Metrik sumber daya server on-demand (CPU, load, RAM, swap, disk `/`, tmux, dan klien SSH).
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
    val swapUsedMb: Long = 0L,
    val swapTotalMb: Long = 0L,
    val diskUsedGb: Float = 0f,
    val diskTotalGb: Float = 0f,
    val tmuxSessionCount: Int = 0,
    val sshClientCount: Int = 0
)

/**
 * Snapshot gabungan keamanan 24 jam dan metrik sumber daya dari `roxterm-monitor.py snapshot`.
 */
@Immutable
data class ServerMonitorSnapshot(
    val version: String = "",
    val security: ServerSecuritySummary24h = ServerSecuritySummary24h(),
    val resources: ServerResourceMetrics = ServerResourceMetrics()
)

/**
 * Hasil pemeriksaan versi & SHA-256 skrip pemantau di server tanpa melakukan pemasangan otomatis.
 */
@Immutable
data class ServerMonitorVersionInfo(
    val state: ServerMonitorInstallState,
    val installedVersion: String = "",
    val installedSha256: String = "",
    val expectedVersion: String = "1.0.0",
    val expectedSha256: String = ""
)

/**
 * State tampilan untuk tab **Server** pada Hub Pengaturan.
 */
@Immutable
data class ServerMonitorUiState(
    val installState: ServerMonitorInstallState = ServerMonitorInstallState.UNKNOWN,
    val installedVersion: String = "",
    val expectedVersion: String = "1.0.0",
    val isRefreshing: Boolean = false,
    val isConnected: Boolean = false,
    val maskServerIp: Boolean = true,
    val snapshot: ServerMonitorSnapshot? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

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
