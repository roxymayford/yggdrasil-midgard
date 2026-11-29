package com.roxymayford.roxterm.data.local

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerBackupCodec
import com.roxymayford.roxterm.domain.model.ButlerImportMode
import com.roxymayford.roxterm.domain.repository.ButlerRepository
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import java.time.ZoneId

/**
 * Laporan hasil sinkronisasi dua arah To-Do Butler antara Room lokal dan direktori server SSH.
 */
@Immutable
data class ButlerServerSyncReport(
    val remoteJsonPath: String,
    val remoteMarkdownPath: String,
    val mergedFromServerCount: Int,
    val pushedTotalCount: Int,
    val syncedAtEpochMs: Long
)

/**
 * Klien sinkronisasi dua arah (LWW JSON + Markdown `TODO.md` read-friendly untuk AI agent)
 * ke folder `~/roxterm-butler/` di server melalui koneksi SSH & saluran SFTP tunggal.
 */
class ButlerServerSyncClient(
    private val sshRepository: SshRepository,
    private val repository: ButlerRepository,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {

    /**
     * Menjalankan sinkronisasi dua arah: menyiapkan `~/roxterm-butler` (`700`), membaca dan menggabungkan
     * `todos.json` dari server bila ada, lalu menulis ulang `todos.json` & `TODO.md` secara atomik (`600`).
     */
    suspend fun syncTwoWay(): SshResult<ButlerServerSyncReport> {
        val dirRes = sshRepository.execCommand(PREPARE_DIR_COMMAND, timeoutSeconds = COMMAND_TIMEOUT_SECONDS)
        val rawDir = when (dirRes) {
            is SshResult.Success -> dirRes.data
            is SshResult.Failure -> return dirRes
        }

        val remoteDir = validateRemoteButlerDir(rawDir)
            ?: return SshResult.Failure.CommandRejected("Lokasi direktori ~/roxterm-butler di server tidak valid.")

        val remoteJsonPath = "$remoteDir/$JSON_FILE_NAME"
        val remoteJsonTmpPath = "$remoteDir/$JSON_TEMP_FILE_NAME"
        val remoteMdPath = "$remoteDir/$MARKDOWN_FILE_NAME"
        val remoteMdTmpPath = "$remoteDir/$MARKDOWN_TEMP_FILE_NAME"

        val sftp = when (val sftpRes = sshRepository.openSftpChannel()) {
            is SshResult.Success -> sftpRes.data
            is SshResult.Failure -> return sftpRes
        }

        return sftp.use { channel ->
            val now = clockMs()
            var mergedFromServerCount = 0

            when (val readRes = channel.readSmallTextFileOrNull(remoteJsonPath)) {
                is SshResult.Failure -> return@use readRes
                is SshResult.Success -> {
                    val rawJson = readRes.data
                    if (!rawJson.isNullOrBlank()) {
                        val remoteBundle = try {
                            ButlerBackupCodec.decode(rawJson)
                        } catch (e: IllegalArgumentException) {
                            return@use SshResult.Failure.CommandRejected(
                                e.message ?: "Berkas todos.json di server rusak."
                            )
                        }
                        val mergeSummary = repository.replaceOrMergeImport(
                            bundle = remoteBundle,
                            mode = ButlerImportMode.MERGE,
                            nowEpochMs = now
                        )
                        mergedFromServerCount = mergeSummary.addedCount + mergeSummary.updatedCount
                    }
                }
            }

            val latestItems = repository.getTodosSnapshot()
            val latestStats = repository.getStatsSnapshot()
            val latestBriefing = repository.getBriefingSettingsSnapshot()

            val bundleJson = ButlerBackupCodec.encode(
                ButlerBackupBundle(
                    schemaVersion = ButlerBackupCodec.CURRENT_SCHEMA_VERSION,
                    exportedAtEpochMs = now,
                    items = latestItems,
                    stats = latestStats,
                    briefingSettings = latestBriefing
                )
            )
            when (
                val writeJsonRes = channel.writeSmallTextFile(
                    remotePath = remoteJsonTmpPath,
                    content = bundleJson,
                    permissionsMode = SftpTransferChannel.DEFAULT_FILE_PERMISSIONS
                )
            ) {
                is SshResult.Failure -> return@use writeJsonRes
                is SshResult.Success -> Unit
            }
            when (val renameJsonRes = channel.rename(remoteJsonTmpPath, remoteJsonPath)) {
                is SshResult.Failure -> return@use renameJsonRes
                is SshResult.Success -> Unit
            }

            val markdown = ButlerBackupCodec.renderMarkdownSummary(
                items = latestItems,
                stats = latestStats,
                nowEpochMs = now,
                zoneId = zoneIdProvider()
            )
            when (
                val writeMdRes = channel.writeSmallTextFile(
                    remotePath = remoteMdTmpPath,
                    content = markdown,
                    permissionsMode = SftpTransferChannel.DEFAULT_FILE_PERMISSIONS
                )
            ) {
                is SshResult.Failure -> return@use writeMdRes
                is SshResult.Success -> Unit
            }
            when (val renameMdRes = channel.rename(remoteMdTmpPath, remoteMdPath)) {
                is SshResult.Failure -> return@use renameMdRes
                is SshResult.Success -> Unit
            }

            repository.recordServerSyncTimestamp(now)
            SshResult.Success(
                ButlerServerSyncReport(
                    remoteJsonPath = remoteJsonPath,
                    remoteMarkdownPath = remoteMdPath,
                    mergedFromServerCount = mergedFromServerCount,
                    pushedTotalCount = latestItems.size,
                    syncedAtEpochMs = now
                )
            )
        }
    }

    internal fun validateRemoteButlerDir(rawOutput: String): String? {
        val candidate = rawOutput.trim().lineSequence().lastOrNull()?.trim().orEmpty()
        if (!candidate.startsWith("/") || !candidate.endsWith("/$BUTLER_DIR_NAME")) {
            return null
        }
        if (candidate.contains("..") || candidate.contains('\\')) {
            return null
        }
        if (candidate.any { it.isISOControl() || it == '\u0000' || it == '\u007F' }) {
            return null
        }
        return candidate
    }

    companion object {
        private const val BUTLER_DIR_NAME = "roxterm-butler"
        private const val JSON_FILE_NAME = "todos.json"
        private const val JSON_TEMP_FILE_NAME = "todos.json.tmp"
        private const val MARKDOWN_FILE_NAME = "TODO.md"
        private const val MARKDOWN_TEMP_FILE_NAME = "TODO.md.tmp"
        private const val COMMAND_TIMEOUT_SECONDS = 10L
        private const val PREPARE_DIR_COMMAND =
            "dir=\"\$HOME/roxterm-butler\" && mkdir -p \"\$dir\" && chmod 700 \"\$dir\" && realpath \"\$dir\""
    }
}
