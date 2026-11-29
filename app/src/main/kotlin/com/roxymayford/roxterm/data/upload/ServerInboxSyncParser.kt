package com.roxymayford.roxterm.data.upload

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadMetadataSidecar
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Representasi satu berkas yang tersimpan di inbox server (`~/roxterm-inbox/<agent>/<tanggal>/<file>`)
 * hasil sinkronisasi sisi server, diperkaya oleh riwayat pengiriman chat lokal bila tersedia.
 */
@Immutable
data class ServerInboxEntry(
    val targetAgent: String,
    val dateFolder: String,
    val safeName: String,
    val remotePath: String,
    val originalName: String,
    val sizeBytes: Long,
    val modifiedAtEpochSec: Long,
    val mimeType: String = "application/octet-stream",
    val category: UploadFileCategory,
    val sha256: String = "",
    val exifStripped: Boolean = false,
    val resizedMaxPx: Int? = null,
    val derivedArtifactPaths: List<String> = emptyList(),
    val localTaskId: String? = null,
    val localThumbnailPath: String? = null,
    val chatDeliveryStatus: ChatDeliveryStatus? = null,
    val lastCaption: String = ""
)

/**
 * Potret lengkap isi inbox server beserta kapasitas kuota & disk pada saat sinkronisasi.
 */
@Immutable
data class ServerInboxSyncSnapshot(
    val inboxRootRealPath: String,
    val inboxUsedBytes: Long,
    val filesystemAvailableBytes: Long,
    val entries: List<ServerInboxEntry>,
    val syncedAtEpochMs: Long
)

/**
 * Item riwayat lokal yang berkasnya di server sudah tidak ada (misal terhapus oleh timer retensi 7 hari).
 */
@Immutable
data class ExpiredLocalHistoryItem(
    val taskId: String,
    val targetAgent: String,
    val originalName: String,
    val safeName: String,
    val totalBytes: Long,
    val remoteFinalPath: String,
    val thumbnailPath: String?,
    val updatedAtEpochMs: Long
)

/**
 * Hasil rekonsiliasi daftar berkas server dengan riwayat antrean lokal di perangkat.
 */
@Immutable
data class InboxReconciliationResult(
    val serverEntries: List<ServerInboxEntry>,
    val expiredLocalTasks: List<ExpiredLocalHistoryItem>
)

/**
 * Pembangun perintah POSIX aman & parser terstruktur untuk menyinkronkan dan menghapus berkas
 * di `~/roxterm-inbox/` pada Tahap U5.
 */
object ServerInboxSyncParser {

    private const val DEFAULT_MAX_SYNC_ENTRIES = 200
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
    }

    /**
     * Membangun skrip POSIX ringan (tanpa Python / proses berat) untuk mendaftar isi
     * `~/roxterm-inbox/` beserta metadata `.meta.json`, frame turunan, `du -sk`, dan `df -Pk`.
     */
    fun buildListInboxCommand(
        agentFilter: String? = null,
        maxEntries: Int = DEFAULT_MAX_SYNC_ENTRIES
    ): String {
        val safeFilter = agentFilter?.trim()?.takeIf { it.isNotEmpty() }?.let {
            ShellQuoteEscaper.validateSafeInboxAgentName(it)
        }
        val cappedEntries = maxEntries.coerceIn(1, 500)
        val qInboxName = ShellQuoteEscaper.escapeSingleQuotes(UploadQuotaPolicy.INBOX_DIR_NAME)

        val searchSetup = if (safeFilter != null) {
            val qAgent = ShellQuoteEscaper.escapeSingleQuotes(safeFilter)
            """
            SEARCH_ROOT="${'$'}ROOT_REAL/"$qAgent
            FIND_MIN_DEPTH=2
            FIND_MAX_DEPTH=2
            """.trimIndent()
        } else {
            """
            SEARCH_ROOT="${'$'}ROOT_REAL"
            FIND_MIN_DEPTH=3
            FIND_MAX_DEPTH=3
            """.trimIndent()
        }

        return """
            set -e
            ROOT_RAW="${'$'}HOME/"$qInboxName
            if [ -L "${'$'}ROOT_RAW" ]; then echo 'ROX_ERR:CONTAINMENT' >&2; exit 41; fi
            ROOT_REAL=${'$'}(realpath -m -- "${'$'}ROOT_RAW")
            $searchSetup
            if [ ! -d "${'$'}ROOT_REAL" ]; then
              DF_AVAIL_KB=${'$'}(df -Pk "${'$'}HOME" | awk 'NR==2 {print ${'$'}4}')
              printf 'ROX_INBOX_ROOT=%s\nROX_DF_AVAIL_KB=%s\nROX_INBOX_USED_KB=0\nROX_SYNC_EMPTY=1\n' "${'$'}ROOT_REAL" "${'$'}DF_AVAIL_KB"
              exit 0
            fi
            DF_AVAIL_KB=${'$'}(df -Pk "${'$'}ROOT_REAL" | awk 'NR==2 {print ${'$'}4}')
            INBOX_USED_KB=${'$'}(du -sk "${'$'}ROOT_REAL" | awk '{print ${'$'}1}')
            printf 'ROX_INBOX_ROOT=%s\nROX_DF_AVAIL_KB=%s\nROX_INBOX_USED_KB=%s\n' "${'$'}ROOT_REAL" "${'$'}DF_AVAIL_KB" "${'$'}INBOX_USED_KB"
            if [ ! -d "${'$'}SEARCH_ROOT" ]; then
              printf 'ROX_SYNC_EMPTY=1\n'
              exit 0
            fi
            SEARCH_REAL=${'$'}(realpath -- "${'$'}SEARCH_ROOT")
            case "${'$'}SEARCH_REAL/" in "${'$'}ROOT_REAL/"*) ;; *) echo 'ROX_ERR:CONTAINMENT' >&2; exit 41;; esac
            find "${'$'}SEARCH_REAL" -mindepth "${'$'}FIND_MIN_DEPTH" -maxdepth "${'$'}FIND_MAX_DEPTH" ! -type l -type f \
              ! -name '*.part' ! -name '*.meta.json' ! -name '*.info.txt' ! -name '*_frame_[0-9][0-9].jpg' \
              -exec stat -c '%Y|%s|%n' {} + 2>/dev/null | sort -t'|' -k1,1rn | head -n $cappedEntries | \
            while IFS='|' read -r MTIME SIZE REALF; do
              [ -f "${'$'}REALF" ] || continue
              META_ONE=""
              if [ -f "${'$'}REALF.meta.json" ] && [ ! -L "${'$'}REALF.meta.json" ]; then
                META_ONE=${'$'}(head -c 4096 "${'$'}REALF.meta.json" | tr '\r\n\t' '   ')
              fi
              printf 'ROX_ITEM=%s|%s|%s|%s\n' "${'$'}MTIME" "${'$'}SIZE" "${'$'}REALF" "${'$'}META_ONE"
              BASE_NO_EXT="${'$'}{REALF%.*}"
              if [ -n "${'$'}BASE_NO_EXT" ]; then
                if [ -f "${'$'}BASE_NO_EXT.info.txt" ] && [ ! -L "${'$'}BASE_NO_EXT.info.txt" ]; then
                  printf 'ROX_ARTIFACT=%s|%s\n' "${'$'}REALF" "${'$'}BASE_NO_EXT.info.txt"
                fi
                for af in "${'$'}BASE_NO_EXT"_frame_*.jpg; do
                  if [ -f "${'$'}af" ] && [ ! -L "${'$'}af" ]; then
                    printf 'ROX_ARTIFACT=%s|%s\n' "${'$'}REALF" "${'$'}af"
                  fi
                done
              fi
            done
        """.trimIndent()
    }

    /**
     * Mengurai output [buildListInboxCommand] dan memvalidasi setiap path inbox dengan kontainment ketat.
     */
    fun parseListInboxOutput(
        rawOutput: String,
        syncedAtEpochMs: Long
    ): ServerInboxSyncSnapshot {
        var rootRealPath = ""
        var dfAvailKb = 0L
        var inboxUsedKb = 0L

        val rawItems = mutableListOf<RawItemRow>()
        val artifactsByParent = LinkedHashMap<String, MutableList<String>>()

        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("ROX_INBOX_ROOT=") -> {
                    rootRealPath = line.removePrefix("ROX_INBOX_ROOT=").trim()
                }
                line.startsWith("ROX_DF_AVAIL_KB=") -> {
                    dfAvailKb = line.removePrefix("ROX_DF_AVAIL_KB=").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("ROX_INBOX_USED_KB=") -> {
                    inboxUsedKb = line.removePrefix("ROX_INBOX_USED_KB=").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("ROX_ITEM=") -> {
                    val body = line.removePrefix("ROX_ITEM=")
                    val parts = body.split('|', limit = 4)
                    if (parts.size >= 3) {
                        val mtime = parts[0].trim().toLongOrNull() ?: 0L
                        val size = parts[1].trim().toLongOrNull() ?: 0L
                        val path = parts[2].trim()
                        val metaRaw = parts.getOrNull(3)?.trim().orEmpty()
                        val validPath = runCatching {
                            ShellQuoteEscaper.validateSafeRemoteInboxPath(path)
                        }.getOrNull()
                        if (validPath != null) {
                            rawItems.add(RawItemRow(mtime, size.coerceAtLeast(0L), validPath, metaRaw))
                        }
                    }
                }
                line.startsWith("ROX_ARTIFACT=") -> {
                    val body = line.removePrefix("ROX_ARTIFACT=")
                    val parts = body.split('|', limit = 2)
                    if (parts.size == 2) {
                        val parent = runCatching {
                            ShellQuoteEscaper.validateSafeRemoteInboxPath(parts[0].trim())
                        }.getOrNull()
                        val artifact = runCatching {
                            ShellQuoteEscaper.validateSafeRemoteInboxPath(parts[1].trim())
                        }.getOrNull()
                        if (parent != null && artifact != null) {
                            val list = artifactsByParent.getOrPut(parent) { mutableListOf() }
                            list.add(artifact)
                        }
                    }
                }
            }
        }

        val entries = rawItems.mapNotNull { row ->
            buildServerEntry(
                row = row,
                discoveredArtifacts = artifactsByParent[row.path].orEmpty()
            )
        }.sortedWith(
            compareByDescending<ServerInboxEntry> { it.modifiedAtEpochSec }
                .thenBy { it.safeName }
        )

        return ServerInboxSyncSnapshot(
            inboxRootRealPath = rootRealPath,
            inboxUsedBytes = inboxUsedKb.coerceAtLeast(0L) * 1024L,
            filesystemAvailableBytes = dfAvailKb.coerceAtLeast(0L) * 1024L,
            entries = entries,
            syncedAtEpochMs = syncedAtEpochMs
        )
    }

    /**
     * Membangun perintah POSIX aman untuk menghapus berkas final beserta `.meta.json`, `.info.txt`,
     * dan seluruh frame turunannya dari server inbox serta melaporkan sisa kuota/disk terbaru.
     */
    fun buildDeleteServerFileCommand(remoteFinalPath: String): String {
        val validTarget = ShellQuoteEscaper.validateSafeRemoteInboxPath(remoteFinalPath)
        val qTarget = ShellQuoteEscaper.escapeSingleQuotes(validTarget)
        val qInboxName = ShellQuoteEscaper.escapeSingleQuotes(UploadQuotaPolicy.INBOX_DIR_NAME)
        val leaf = validTarget.substringAfterLast('/')
        val baseNoExt = if (leaf.contains('.')) leaf.substringBeforeLast('.') else leaf
        val qLeaf = ShellQuoteEscaper.escapeSingleQuotes(leaf)
        val qBase = ShellQuoteEscaper.escapeSingleQuotes(baseNoExt)

        return """
            set -e
            ROOT_RAW="${'$'}HOME/"$qInboxName
            if [ -L "${'$'}ROOT_RAW" ]; then echo 'ROX_ERR:CONTAINMENT' >&2; exit 41; fi
            ROOT_REAL=${'$'}(realpath -m -- "${'$'}ROOT_RAW")
            TARGET_INPUT=$qTarget
            TARGET_DIR_RAW=${'$'}(dirname -- "${'$'}TARGET_INPUT")
            if [ -L "${'$'}TARGET_INPUT" ] || [ -L "${'$'}TARGET_DIR_RAW" ]; then echo 'ROX_ERR:CONTAINMENT' >&2; exit 41; fi
            TARGET_REAL=${'$'}(realpath -m -- "${'$'}TARGET_INPUT")
            case "${'$'}TARGET_REAL" in "${'$'}ROOT_REAL/"*) ;; *) echo 'ROX_ERR:CONTAINMENT' >&2; exit 41;; esac
            DIR_REAL=${'$'}(dirname -- "${'$'}TARGET_REAL")
            case "${'$'}DIR_REAL/" in "${'$'}ROOT_REAL/"*) ;; *) echo 'ROX_ERR:CONTAINMENT' >&2; exit 41;; esac
            LEAF=$qLeaf
            BASE_NO_EXT=$qBase
            rm -f -- "${'$'}DIR_REAL/${'$'}LEAF" "${'$'}DIR_REAL/${'$'}LEAF.meta.json"
            if [ -n "${'$'}BASE_NO_EXT" ]; then
              rm -f -- "${'$'}DIR_REAL/${'$'}BASE_NO_EXT.info.txt"
              rm -f -- "${'$'}DIR_REAL/${'$'}BASE_NO_EXT"_frame_*.jpg 2>/dev/null || true
            fi
            if [ -d "${'$'}DIR_REAL" ]; then
              rmdir "${'$'}DIR_REAL" 2>/dev/null || true
            fi
            DF_AVAIL_KB=0
            INBOX_USED_KB=0
            if [ -d "${'$'}ROOT_REAL" ]; then
              DF_AVAIL_KB=${'$'}(df -Pk "${'$'}ROOT_REAL" | awk 'NR==2 {print ${'$'}4}')
              INBOX_USED_KB=${'$'}(du -sk "${'$'}ROOT_REAL" | awk '{print ${'$'}1}')
            else
              DF_AVAIL_KB=${'$'}(df -Pk "${'$'}HOME" | awk 'NR==2 {print ${'$'}4}')
            fi
            printf 'ROX_DF_AVAIL_KB=%s\nROX_INBOX_USED_KB=%s\nROX_DELETED=1\n' "${'$'}DF_AVAIL_KB" "${'$'}INBOX_USED_KB"
        """.trimIndent()
    }

    /**
     * Mengurai sisa ruang disk dan kuota inbox terbaru setelah operasi hapus file di server.
     */
    fun parseDeleteOutput(rawOutput: String): Pair<Long, Long> {
        var usedKb = 0L
        var availKb = 0L
        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("ROX_INBOX_USED_KB=") -> {
                    usedKb = line.removePrefix("ROX_INBOX_USED_KB=").trim().toLongOrNull() ?: 0L
                }
                line.startsWith("ROX_DF_AVAIL_KB=") -> {
                    availKb = line.removePrefix("ROX_DF_AVAIL_KB=").trim().toLongOrNull() ?: 0L
                }
            }
        }
        return (usedKb.coerceAtLeast(0L) * 1024L) to (availKb.coerceAtLeast(0L) * 1024L)
    }

    /**
     * Merekonsiliasi daftar berkas nyata di server dengan riwayat antrean lokal untuk memperkaya
     * caption/thumbnail/status chat sekaligus menandai entri lokal yang sudah terhapus di server.
     */
    fun reconcileHistory(
        serverEntries: List<ServerInboxEntry>,
        localTasks: List<UploadTaskItem>
    ): InboxReconciliationResult {
        val localByRemotePath = LinkedHashMap<String, UploadTaskItem>()
        for (task in localTasks) {
            if (task.remoteFinalPath.isNotBlank()) {
                val existing = localByRemotePath[task.remoteFinalPath]
                if (existing == null || task.updatedAtEpochMs >= existing.updatedAtEpochMs) {
                    localByRemotePath[task.remoteFinalPath] = task
                }
            }
        }

        val serverPaths = HashSet<String>(serverEntries.size)
        val mergedEntries = serverEntries.map { entry ->
            serverPaths.add(entry.remotePath)
            val matched = localByRemotePath[entry.remotePath]
            if (matched != null) {
                entry.copy(
                    originalName = entry.originalName.takeIf { it != entry.safeName } ?: matched.originalName,
                    localTaskId = matched.taskId,
                    localThumbnailPath = matched.thumbnailPath,
                    chatDeliveryStatus = matched.chatDeliveryStatus,
                    lastCaption = matched.caption,
                    exifStripped = entry.exifStripped || matched.exifStripped,
                    resizedMaxPx = entry.resizedMaxPx ?: matched.resizedMaxPx,
                    derivedArtifactPaths = entry.derivedArtifactPaths.ifEmpty { matched.derivedArtifactPaths }
                )
            } else {
                entry
            }
        }

        val expiredLocal = localTasks
            .filter { task ->
                (task.state == UploadState.DELIVERED || task.state == UploadState.SENT_TO_CHAT) &&
                    task.remoteFinalPath.isNotBlank() &&
                    task.remoteFinalPath !in serverPaths
            }
            .sortedByDescending { it.updatedAtEpochMs }
            .map { task ->
                ExpiredLocalHistoryItem(
                    taskId = task.taskId,
                    targetAgent = task.targetAgent,
                    originalName = task.originalName,
                    safeName = task.safeName,
                    totalBytes = task.totalBytes,
                    remoteFinalPath = task.remoteFinalPath,
                    thumbnailPath = task.thumbnailPath,
                    updatedAtEpochMs = task.updatedAtEpochMs
                )
            }

        return InboxReconciliationResult(
            serverEntries = mergedEntries,
            expiredLocalTasks = expiredLocal
        )
    }

    private fun buildServerEntry(
        row: RawItemRow,
        discoveredArtifacts: List<String>
    ): ServerInboxEntry? {
        val segments = row.path.trimStart('/').split('/')
        val inboxIdx = segments.indexOf(UploadQuotaPolicy.INBOX_DIR_NAME)
        if (inboxIdx < 0 || segments.size != inboxIdx + 4) return null

        val targetAgent = segments[inboxIdx + 1]
        val dateFolder = segments[inboxIdx + 2]
        val safeName = segments[inboxIdx + 3]

        val sidecar = row.metaRaw.takeIf { it.startsWith("{") }?.let { raw ->
            runCatching {
                jsonCodec.decodeFromString(UploadMetadataSidecar.serializer(), raw)
            }.getOrNull()
        }

        val cleanSidecarArtifacts = sidecar?.derivedArtifacts.orEmpty().mapNotNull { candidate ->
            runCatching { ShellQuoteEscaper.validateSafeRemoteInboxPath(candidate) }.getOrNull()
        }
        val combinedArtifacts = (discoveredArtifacts + cleanSidecarArtifacts)
            .distinct()
            .sortedWith(
                compareBy<String> { path -> if (path.endsWith(".info.txt")) 1 else 0 }
                    .thenBy { it }
            )

        val fallbackExt = safeName.substringAfterLast('.', "")
        val resolvedMime = sidecar?.mimeType ?: "application/octet-stream"
        val resolvedCategory = sidecar?.category ?: UploadQuotaPolicy.classifyFile(fallbackExt, resolvedMime)
        val epochSec = sidecar?.uploadedAtIso?.let { iso ->
            runCatching { Instant.parse(iso).epochSecond }.getOrNull()
        } ?: row.mtimeEpochSec

        return ServerInboxEntry(
            targetAgent = sidecar?.targetAgent?.ifBlank { targetAgent } ?: targetAgent,
            dateFolder = dateFolder,
            safeName = safeName,
            remotePath = row.path,
            originalName = sidecar?.originalName?.takeIf { it.isNotBlank() } ?: safeName,
            sizeBytes = row.sizeBytes,
            modifiedAtEpochSec = epochSec,
            mimeType = resolvedMime,
            category = resolvedCategory,
            sha256 = sidecar?.sha256.orEmpty(),
            exifStripped = sidecar?.exifStripped ?: false,
            resizedMaxPx = sidecar?.resizedMaxPx,
            derivedArtifactPaths = combinedArtifacts
        )
    }

    private data class RawItemRow(
        val mtimeEpochSec: Long,
        val sizeBytes: Long,
        val path: String,
        val metaRaw: String
    )
}
