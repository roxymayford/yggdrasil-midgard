package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ServerStorageSnapshot
import com.roxymayford.roxterm.domain.repository.SshRepository

/**
 * Klien helper sisi server di atas `SshRepository.execCommand` untuk menyiapkan direktori inbox (`700`),
 * memeriksa `df`/`du`, memvalidasi kontainment `realpath`, dan memfinalisasi berkas `.part` setelah `sha256sum`.
 */
class ServerInboxClient(
    private val sshRepository: SshRepository
) {

    /**
     * Memastikan folder `~/roxterm-inbox/<agent>/<YYYY-MM-DD>/` ada (`chmod 700`) dan mengembalikan potret kuota/disk.
     */
    suspend fun prepareInboxAndCheckQuota(
        agentName: String,
        dateFolder: String,
        partFileName: String
    ): SshResult<ServerStorageSnapshot> {
        val command = try {
            ServerInboxParser.buildPrepareInboxCommand(
                agentName = agentName,
                dateFolder = dateFolder,
                partFileName = partFileName
            )
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Parameter inbox server tidak valid.")
        }

        return when (val res = sshRepository.execCommand(command, timeoutSeconds = COMMAND_TIMEOUT_SECONDS)) {
            is SshResult.Success -> {
                try {
                    SshResult.Success(ServerInboxParser.parsePrepareInboxOutput(res.data))
                } catch (e: IllegalArgumentException) {
                    SshResult.Failure.CommandRejected(e.message ?: "Respons pemeriksaan inbox server tidak valid.")
                }
            }
            is SshResult.Failure.CommandRejected -> {
                SshResult.Failure.CommandRejected(ServerInboxParser.mapServerErrorMessage(res.message))
            }
            is SshResult.Failure -> res
        }
    }

    /**
     * Memverifikasi `sha256sum`, batas kuota/disk, `realpath`, mengatur `chmod 600`,
     * lalu me-rename `.part` menjadi nama final di server.
     */
    suspend fun verifySha256AndFinalize(
        inboxRootRealPath: String,
        targetDirRealPath: String,
        partFileName: String,
        finalFileName: String,
        metaFileName: String,
        expectedSha256: String
    ): SshResult<VerifiedServerFile> {
        val command = try {
            ServerInboxParser.buildVerifyAndFinalizeCommand(
                inboxRootRealPath = inboxRootRealPath,
                targetDirRealPath = targetDirRealPath,
                partFileName = partFileName,
                finalFileName = finalFileName,
                metaFileName = metaFileName,
                expectedSha256 = expectedSha256
            )
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Parameter verifikasi server tidak valid.")
        }

        return when (val res = sshRepository.execCommand(command, timeoutSeconds = VERIFY_TIMEOUT_SECONDS)) {
            is SshResult.Success -> {
                try {
                    SshResult.Success(
                        ServerInboxParser.parseVerifyAndFinalizeOutput(
                            rawOutput = res.data,
                            inboxRootRealPath = inboxRootRealPath
                        )
                    )
                } catch (e: IllegalArgumentException) {
                    SshResult.Failure.CommandRejected(e.message ?: "Respons verifikasi server tidak valid.")
                }
            }
            is SshResult.Failure.CommandRejected -> {
                SshResult.Failure.CommandRejected(ServerInboxParser.mapServerErrorMessage(res.message))
            }
            is SshResult.Failure -> res
        }
    }

    /**
     * Menghapus berkas `.part` dan `.meta.json` sementara bila unggahan dibatalkan oleh pengguna.
     */
    suspend fun cleanupRemotePart(
        inboxRootRealPath: String,
        targetDirRealPath: String,
        partFileName: String,
        metaFileName: String
    ): SshResult<Unit> {
        val command = try {
            ServerInboxParser.buildRemovePartCommand(
                inboxRootRealPath = inboxRootRealPath,
                targetDirRealPath = targetDirRealPath,
                partFileName = partFileName,
                metaFileName = metaFileName
            )
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Parameter pembersihan tidak valid.")
        }

        return when (val res = sshRepository.execCommand(command, timeoutSeconds = COMMAND_TIMEOUT_SECONDS)) {
            is SshResult.Success -> SshResult.Success(Unit)
            is SshResult.Failure.CommandRejected -> {
                SshResult.Failure.CommandRejected(ServerInboxParser.mapServerErrorMessage(res.message))
            }
            is SshResult.Failure -> res
        }
    }

    private companion object {
        const val COMMAND_TIMEOUT_SECONDS = 12L
        const val VERIFY_TIMEOUT_SECONDS = 30L
    }
}
