package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Status operasional saluran SSH local port forwarding.
 */
enum class TunnelStatus {
    ACTIVE,
    RECONNECTING,
    ERROR
}

/**
 * Ringkasan satu tunnel SSH (`127.0.0.1:localPort -> remoteHost:remotePort`).
 */
@Immutable
data class TunnelInfo(
    val id: String,
    val localPort: Int,
    val remoteHost: String,
    val remotePort: Int,
    val status: TunnelStatus,
    val errorMessage: String? = null
)

/**
 * Pegangan sewa (*lease*) untuk satu konsumen tab browser; tunnel ditutup otomatis ketika seluruh
 * lease pada port tujuan yang sama dilepas.
 */
@Immutable
data class TunnelLease(
    val leaseId: String,
    val tunnel: TunnelInfo
)

/**
 * Representasi port TCP yang sedang berstatus `LISTEN` di server remote hasil pemindaian `ss`/`netstat`.
 */
@Immutable
data class ListeningPort(
    val port: Int,
    val bindAddress: String,
    val processName: String?,
    val isSystemPort: Boolean
)
