package com.roxymayford.roxterm.core.common

import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin

/**
 * Representasi tipe-aman hasil operasi SSH/tmux tanpa melempar exception lintas lapisan.
 */
sealed interface SshResult<out T> {
    data class Success<out T>(val data: T) : SshResult<T>

    sealed interface Failure : SshResult<Nothing> {
        val message: String

        data class NetworkUnreachable(override val message: String) : Failure

        data class AuthenticationFailed(override val message: String) : Failure

        data class HostKeyUntrusted(val pendingPin: HostKeyPin) : Failure {
            override val message: String
                get() = "Host key baru untuk ${pendingPin.host}:${pendingPin.port} belum dipercaya."
        }

        data class HostKeyMismatch(val info: HostKeyMismatchInfo) : Failure {
            override val message: String
                get() = "Peringatan keamanan: host key ${info.host}:${info.port} berubah."
        }

        data class CommandRejected(override val message: String) : Failure

        data class UnknownError(override val message: String) : Failure
    }
}
