package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.ServerStorageSnapshot
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy

/**
 * Hasil verifikasi SHA-256 dan finalisasi atomik berkas unggahan di sisi server.
 */
data class VerifiedServerFile(
    val finalRemotePath: String,
    val sha256: String
)

/**
 * Pembangun perintah POSIX aman serta parser keluaran terstruktur untuk manajemen inbox server (`~/roxterm-inbox`).
 * Seluruh fungsi bersifat murni agar dapat diuji deterministik pada unit test JVM.
 */
object ServerInboxParser {

    private val sha256HexRegex = Regex("""^[a-f0-9]{64}$""")
    private val partFileRegex = Regex("""^[0-9]{8}-[0-9]{6}_[a-z0-9]{4}(?:\.[a-z0-9]{1,10})?\.part$""")
    private val metaFileRegex = Regex("""^[0-9]{8}-[0-9]{6}_[a-z0-9]{4}(?:\.[a-z0-9]{1,10})?\.meta\.json$""")

    /**
     * Memastikan nama file sementara berakhir dengan `.part` dan bagian dasarnya memenuhi format aman.
     */
    fun validatePartFileName(partFileName: String): String {
        require(partFileName.matches(partFileRegex)) {
            "Nama berkas sementara .part tidak valid."
        }
        val base = partFileName.removeSuffix(".part")
        ShellQuoteEscaper.validateSafeServerFileName(base)
        return partFileName
    }

    /**
     * Memastikan nama file metadata berakhir dengan `.meta.json` dan bagian dasarnya memenuhi format aman.
     */
    fun validateMetaFileName(metaFileName: String): String {
        require(metaFileName.matches(metaFileRegex)) {
            "Nama berkas metadata .meta.json tidak valid."
        }
        val base = metaFileName.removeSuffix(".meta.json")
        ShellQuoteEscaper.validateSafeServerFileName(base)
        return metaFileName
    }

    /**
     * Memastikan hash SHA-256 berbentuk 64 digit heksadesimal huruf kecil.
     */
    fun validateSha256Hex(sha256: String): String {
        val normalized = sha256.trim().lowercase()
        require(normalized.matches(sha256HexRegex)) {
            "Format hash SHA-256 tidak valid."
        }
        return normalized
    }

    /**
     * Memvalidasi path absolut direktori target inbox agar tidak mengandung traversal atau byte NUL
     * dan secara leksikal berada tepat di dalam [inboxRootRealPath].
     */
    fun validateAbsoluteInboxSubpath(inboxRootRealPath: String, candidatePath: String): String {
        require(inboxRootRealPath.startsWith("/") && !inboxRootRealPath.contains('\u0000') && !inboxRootRealPath.contains("..")) {
            "Path akar inbox server tidak valid."
        }
        require(candidatePath.startsWith("/") && !candidatePath.contains('\u0000') && !candidatePath.contains("..")) {
            "Path target inbox server tidak valid."
        }
        val cleanRoot = inboxRootRealPath.trimEnd('/')
        val cleanCandidate = candidatePath.trimEnd('/')
        require(cleanCandidate == cleanRoot || cleanCandidate.startsWith("$cleanRoot/")) {
            "Path target '$candidatePath' berada di luar folder inbox '$inboxRootRealPath'."
        }
        return cleanCandidate
    }

    /**
     * Membangun perintah POSIX untuk membuat folder inbox (`700`), memvalidasi `realpath`,
     * mengecek ruang bebas `df -Pk`, total kuota `du -sk`, serta ukuran `.part` yang sudah ada.
     */
    fun buildPrepareInboxCommand(
        agentName: String,
        dateFolder: String,
        partFileName: String
    ): String {
        val safeAgent = ShellQuoteEscaper.validateSafeInboxAgentName(agentName)
        val safeDate = ShellQuoteEscaper.validateSafeDateSegment(dateFolder)
        val safePart = validatePartFileName(partFileName)

        val qAgent = ShellQuoteEscaper.escapeSingleQuotes(safeAgent)
        val qDate = ShellQuoteEscaper.escapeSingleQuotes(safeDate)
        val qPart = ShellQuoteEscaper.escapeSingleQuotes(safePart)
        val qInboxName = ShellQuoteEscaper.escapeSingleQuotes(UploadQuotaPolicy.INBOX_DIR_NAME)

        return buildString {
            append("set -e; ")
            append("ROOT_RAW=\"\$HOME/\"$qInboxName; ")
            append("AGENT_RAW=\"\$ROOT_RAW/\"$qAgent; ")
            append("DIR_RAW=\"\$AGENT_RAW/\"$qDate; ")
            append("mkdir -p \"\$DIR_RAW\"; ")
            append("chmod 700 \"\$ROOT_RAW\" \"\$AGENT_RAW\" \"\$DIR_RAW\"; ")
            append("ROOT_REAL=\$(realpath \"\$ROOT_RAW\"); ")
            append("DIR_REAL=\$(realpath \"\$DIR_RAW\"); ")
            append("case \"\$DIR_REAL/\" in \"\$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; ")
            append("PART_PATH=\"\$DIR_REAL/\"$qPart; ")
            append("if [ -L \"\$PART_PATH\" ]; then echo 'ROX_ERR:CONTAINMENT'; exit 41; fi; ")
            append("DF_AVAIL_KB=\$(df -Pk \"\$DIR_REAL\" | awk 'NR==2 {print \$4}'); ")
            append("INBOX_USED_KB=\$(du -sk \"\$ROOT_REAL\" | awk '{print \$1}'); ")
            append("PART_BYTES=0; if [ -f \"\$PART_PATH\" ]; then PART_BYTES=\$(wc -c < \"\$PART_PATH\" | tr -d ' '); fi; ")
            append("printf 'ROX_ROOT=%s\\nROX_DIR=%s\\nROX_DF_AVAIL_KB=%s\\nROX_INBOX_USED_KB=%s\\nROX_PART_BYTES=%s\\n' ")
            append("\"\$ROOT_REAL\" \"\$DIR_REAL\" \"\$DF_AVAIL_KB\" \"\$INBOX_USED_KB\" \"\$PART_BYTES\"")
        }
    }

    /**
     * Membangun perintah POSIX untuk memverifikasi kontainment `realpath`, batas kuota & disk,
     * integritas `sha256sum`, mengatur `chmod 600`, dan mengganti nama `.part` menjadi berkas final.
     */
    fun buildVerifyAndFinalizeCommand(
        inboxRootRealPath: String,
        targetDirRealPath: String,
        partFileName: String,
        finalFileName: String,
        metaFileName: String,
        expectedSha256: String,
        maxFileBytes: Long = UploadQuotaPolicy.MAX_FILE_BYTES,
        maxInboxBytes: Long = UploadQuotaPolicy.MAX_INBOX_BYTES,
        minServerFreeBytes: Long = UploadQuotaPolicy.MIN_SERVER_FREE_BYTES
    ): String {
        val cleanDir = validateAbsoluteInboxSubpath(inboxRootRealPath, targetDirRealPath)
        val safeFinal = ShellQuoteEscaper.validateSafeServerFileName(finalFileName)
        val safePart = validatePartFileName(partFileName)
        val safeMeta = validateMetaFileName(metaFileName)
        require(safePart == "$safeFinal.part") { "Nama .part tidak cocok dengan nama berkas final." }
        require(safeMeta == "$safeFinal.meta.json") { "Nama .meta.json tidak cocok dengan nama berkas final." }
        val safeSha = validateSha256Hex(expectedSha256)

        val qRoot = ShellQuoteEscaper.escapeSingleQuotes(inboxRootRealPath.trimEnd('/'))
        val qDir = ShellQuoteEscaper.escapeSingleQuotes(cleanDir)
        val qPart = ShellQuoteEscaper.escapeSingleQuotes(safePart)
        val qFinal = ShellQuoteEscaper.escapeSingleQuotes(safeFinal)
        val qMeta = ShellQuoteEscaper.escapeSingleQuotes(safeMeta)
        val qSha = ShellQuoteEscaper.escapeSingleQuotes(safeSha)

        return buildString {
            append("set -e; ")
            append("ROOT_REAL=\$(realpath $qRoot); ")
            append("DIR_REAL=\$(realpath $qDir); ")
            append("case \"\$DIR_REAL/\" in \"\$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; ")
            append("PART_PATH=\"\$DIR_REAL/\"$qPart; ")
            append("FINAL_PATH=\"\$DIR_REAL/\"$qFinal; ")
            append("META_PATH=\"\$DIR_REAL/\"$qMeta; ")
            append("if [ -L \"\$PART_PATH\" ] || [ -L \"\$FINAL_PATH\" ] || [ -L \"\$META_PATH\" ]; then echo 'ROX_ERR:CONTAINMENT'; exit 41; fi; ")
            append("if [ ! -f \"\$PART_PATH\" ]; then echo 'ROX_ERR:PART_MISSING'; exit 42; fi; ")
            append("PART_SIZE=\$(wc -c < \"\$PART_PATH\" | tr -d ' '); ")
            append("if [ \"\$PART_SIZE\" -gt $maxFileBytes ]; then rm -f \"\$PART_PATH\" \"\$META_PATH\"; echo 'ROX_ERR:FILE_TOO_LARGE'; exit 43; fi; ")
            append("INBOX_USED_KB=\$(du -sk \"\$ROOT_REAL\" | awk '{print \$1}'); ")
            append("DF_AVAIL_KB=\$(df -Pk \"\$DIR_REAL\" | awk 'NR==2 {print \$4}'); ")
            append("if [ \$((INBOX_USED_KB * 1024)) -gt $maxInboxBytes ]; then rm -f \"\$PART_PATH\" \"\$META_PATH\"; echo 'ROX_ERR:INBOX_QUOTA'; exit 46; fi; ")
            append("if [ \$((DF_AVAIL_KB * 1024)) -lt $minServerFreeBytes ]; then rm -f \"\$PART_PATH\" \"\$META_PATH\"; echo 'ROX_ERR:DISK_LOW'; exit 47; fi; ")
            append("ACTUAL_SHA=\$(sha256sum \"\$PART_PATH\" | awk '{print \$1}'); ")
            append("if [ \"\$ACTUAL_SHA\" != $qSha ]; then rm -f \"\$PART_PATH\" \"\$META_PATH\"; echo 'ROX_ERR:HASH_MISMATCH'; exit 44; fi; ")
            append("if [ -e \"\$FINAL_PATH\" ]; then echo 'ROX_ERR:TARGET_EXISTS'; exit 45; fi; ")
            append("chmod 600 \"\$PART_PATH\"; ")
            append("mv \"\$PART_PATH\" \"\$FINAL_PATH\"; ")
            append("chmod 600 \"\$FINAL_PATH\"; ")
            append("if [ -f \"\$META_PATH\" ]; then chmod 600 \"\$META_PATH\"; fi; ")
            append("printf 'ROX_FINAL=%s\\nROX_SHA256=%s\\n' \"\$FINAL_PATH\" \"\$ACTUAL_SHA\"")
        }
    }

    /**
     * Membangun perintah POSIX aman untuk menghapus berkas `.part` dan `.meta.json` yang dibatalkan.
     */
    fun buildRemovePartCommand(
        inboxRootRealPath: String,
        targetDirRealPath: String,
        partFileName: String,
        metaFileName: String
    ): String {
        val cleanDir = validateAbsoluteInboxSubpath(inboxRootRealPath, targetDirRealPath)
        val safePart = validatePartFileName(partFileName)
        val safeMeta = validateMetaFileName(metaFileName)

        val qRoot = ShellQuoteEscaper.escapeSingleQuotes(inboxRootRealPath.trimEnd('/'))
        val qDir = ShellQuoteEscaper.escapeSingleQuotes(cleanDir)
        val qPart = ShellQuoteEscaper.escapeSingleQuotes(safePart)
        val qMeta = ShellQuoteEscaper.escapeSingleQuotes(safeMeta)

        return buildString {
            append("set -e; ")
            append("ROOT_REAL=\$(realpath $qRoot); ")
            append("DIR_REAL=\$(realpath $qDir); ")
            append("case \"\$DIR_REAL/\" in \"\$ROOT_REAL/\"*) ;; *) echo 'ROX_ERR:CONTAINMENT'; exit 41;; esac; ")
            append("rm -f \"\$DIR_REAL/\"$qPart \"\$DIR_REAL/\"$qMeta")
        }
    }

    /**
     * Mengurai output perintah [buildPrepareInboxCommand] menjadi [ServerStorageSnapshot].
     */
    fun parsePrepareInboxOutput(rawOutput: String): ServerStorageSnapshot {
        val values = parseKeyValueLines(rawOutput)
        val root = values["ROX_ROOT"]?.trim().orEmpty()
        val dir = values["ROX_DIR"]?.trim().orEmpty()
        require(root.startsWith("/") && dir.startsWith("/")) {
            "Output path inbox dari server tidak lengkap."
        }
        validateAbsoluteInboxSubpath(root, dir)

        val dfAvailKb = values["ROX_DF_AVAIL_KB"]?.trim()?.toLongOrNull()
            ?: throw IllegalArgumentException("Output ruang bebas df dari server tidak valid.")
        val inboxUsedKb = values["ROX_INBOX_USED_KB"]?.trim()?.toLongOrNull()
            ?: throw IllegalArgumentException("Output pemakaian du inbox dari server tidak valid.")
        val partBytes = values["ROX_PART_BYTES"]?.trim()?.toLongOrNull() ?: 0L

        return ServerStorageSnapshot(
            inboxRootRealPath = root,
            targetDirRealPath = dir,
            filesystemAvailableBytes = (dfAvailKb.coerceAtLeast(0L)) * 1024L,
            inboxUsedBytes = (inboxUsedKb.coerceAtLeast(0L)) * 1024L,
            existingPartBytes = partBytes.coerceAtLeast(0L)
        )
    }

    /**
     * Mengurai output perintah [buildVerifyAndFinalizeCommand] menjadi [VerifiedServerFile].
     */
    fun parseVerifyAndFinalizeOutput(
        rawOutput: String,
        inboxRootRealPath: String
    ): VerifiedServerFile {
        val values = parseKeyValueLines(rawOutput)
        val finalPath = values["ROX_FINAL"]?.trim().orEmpty()
        val sha256 = values["ROX_SHA256"]?.trim().orEmpty()
        validateAbsoluteInboxSubpath(inboxRootRealPath, finalPath)
        val validSha = validateSha256Hex(sha256)
        return VerifiedServerFile(finalRemotePath = finalPath, sha256 = validSha)
    }

    /**
     * Memetakan kode `ROX_ERR:*` dari server ke pesan ramah pengguna yang jelas.
     */
    fun mapServerErrorMessage(rawMessage: String): String {
        return when {
            rawMessage.contains("ROX_ERR:CONTAINMENT") -> {
                "Keamanan server menolak path di luar folder inbox."
            }
            rawMessage.contains("ROX_ERR:FILE_TOO_LARGE") -> {
                "File ditolak server karena melebihi batas maksimal 200 MB."
            }
            rawMessage.contains("ROX_ERR:INBOX_QUOTA") -> {
                "Kuota total inbox server (5 GB) sudah penuh."
            }
            rawMessage.contains("ROX_ERR:DISK_LOW") -> {
                "Ruang disk server hampir habis (batas aman minimal 2 GB bebas)."
            }
            rawMessage.contains("ROX_ERR:HASH_MISMATCH") -> {
                "Verifikasi SHA-256 gagal: file di server tidak cocok dengan file di HP."
            }
            rawMessage.contains("ROX_ERR:PART_MISSING") -> {
                "Berkas sementara .part tidak ditemukan di server saat verifikasi."
            }
            rawMessage.contains("ROX_ERR:TARGET_EXISTS") -> {
                "Nama berkas final sudah ada di inbox server; silakan ulangi unggahan."
            }
            else -> rawMessage
        }
    }

    private fun parseKeyValueLines(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val idx = trimmed.indexOf('=')
            if (idx > 0) {
                map[trimmed.substring(0, idx)] = trimmed.substring(idx + 1)
            }
        }
        return map
    }
}
