package com.roxymayford.roxterm.core.text

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Validasi pengidentifikasi sesi tmux dan pengutipan argumen shell POSIX secara aman
 * untuk mencegah command injection saat menjalankan perintah jarak jauh lewat SSH.
 */
object ShellQuoteEscaper {

    private val sessionNamePattern = Regex("""^[a-zA-Z0-9_.-]{1,64}$""")
    private val safeWorkdirPattern = Regex("""^[a-zA-Z0-9_./~ -]{1,256}$""")
    private val safeServerFileNamePattern = Regex("""^[0-9]{8}-[0-9]{6}_[a-f0-9]{4}(?:\.[a-z0-9]{1,10})?$""")
    private val safeInboxLeafPattern =
        Regex("""^[0-9]{8}-[0-9]{6}_[a-f0-9]{4}(?:_frame_[0-9]{2}\.jpg|\.info\.txt|\.[a-z0-9]{1,10})?$""")
    private val safePrefixSegmentPattern = Regex("""^[a-zA-Z0-9_.-]{1,128}$""")
    private val safeDateSegmentPattern = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val safeHexSuffixPattern = Regex("""^[a-f0-9]{4}$""")
    private val multiSpaceRegex = Regex("""\s+""")

    private val timestampFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC)
    private val dateFolderFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    private const val MAX_ORIGINAL_NAME_LENGTH = 180
    private const val MAX_CAPTION_LENGTH = 1_000
    private const val MAX_TEMPLATE_LENGTH = 512
    private const val MAX_TMUX_PAYLOAD_LENGTH = 4_096
    private const val MAX_EXTENSION_LENGTH = 10

    private val mimeToExtensionMap: Map<String, String> = mapOf(
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/gif" to "gif",
        "video/mp4" to "mp4",
        "video/quicktime" to "mov",
        "video/x-matroska" to "mkv",
        "video/webm" to "webm",
        "video/3gpp" to "3gp",
        "application/pdf" to "pdf",
        "text/plain" to "txt",
        "text/markdown" to "md",
        "text/csv" to "csv",
        "application/json" to "json",
        "application/xml" to "xml",
        "text/xml" to "xml",
        "application/zip" to "zip",
        "application/x-tar" to "tar",
        "application/gzip" to "gz",
        "application/x-7z-compressed" to "7z",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/aac" to "aac",
        "audio/ogg" to "ogg",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "application/vnd.android.package-archive" to "apk"
    )

    /**
     * Memastikan nama sesi tmux hanya memakai karakter aman `[a-zA-Z0-9_.-]` maksimal 64 karakter.
     */
    fun validateSessionName(sessionName: String): String {
        require(sessionName.matches(sessionNamePattern)) {
            "Nama sesi tmux tidak valid: hanya karakter [a-zA-Z0-9_.-] (1..64) yang diizinkan."
        }
        return sessionName
    }

    /**
     * Memastikan segmen direktori agen di dalam inbox valid dan tidak berupa `.` atau `..`.
     */
    fun validateSafeInboxAgentName(agentName: String): String {
        require(agentName != "." && agentName != "..") {
            "Nama folder agen pada inbox tidak valid."
        }
        return validateSessionName(agentName)
    }

    /**
     * Memastikan segmen folder tanggal di server mengikuti pola `YYYY-MM-DD`.
     */
    fun validateSafeDateSegment(dateSegment: String): String {
        require(dateSegment.matches(safeDateSegmentPattern)) {
            "Format folder tanggal inbox tidak valid: harus YYYY-MM-DD."
        }
        return dateSegment
    }

    /**
     * Memastikan nama file final di server hanya mengikuti format aman `YYYYMMDD-HHMMSS_xxxx.ext`.
     */
    fun validateSafeServerFileName(fileName: String): String {
        require(!fileName.contains('/') && !fileName.contains('\\') && !fileName.contains("..")) {
            "Nama berkas inbox tidak boleh mengandung pemisah direktori atau traversal."
        }
        require(fileName.matches(safeServerFileNamePattern)) {
            "Nama berkas inbox tidak sesuai format aman YYYYMMDD-HHMMSS_xxxx.ext."
        }
        return fileName
    }

    /**
     * Memastikan path direktori kerja tidak mengandung karakter kontrol, null byte, atau metakarakter shell.
     */
    fun validateWorkdir(path: String): String {
        require(!path.contains('\u0000') && !path.contains("..")) {
            "Path direktori kerja tidak valid."
        }
        require(path.matches(safeWorkdirPattern)) {
            "Path direktori kerja mengandung karakter yang tidak diizinkan."
        }
        return path
    }

    /**
     * Membungkus string mentah dengan single-quote POSIX (`'...'`), mengamankan tiap `'` sebagai `'\''`.
     */
    fun escapeSingleQuotes(raw: String): String {
        require(!raw.contains('\u0000')) {
            "Input shell tidak boleh mengandung byte NUL."
        }
        val escaped = raw.replace("'", "'\\''")
        return "'$escaped'"
    }

    /**
     * Membersihkan nama file asli dari HP untuk ditampilkan & dicatat di metadata saja (bukan path server).
     */
    fun sanitizeOriginalFileName(rawName: String?): String {
        if (rawName.isNullOrBlank()) return "file"
        val leafRaw = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
        val leaf = buildString(leafRaw.length) {
            for (ch in leafRaw) {
                when {
                    ch == '\n' || ch == '\r' || ch == '\t' -> append(' ')
                    ch.isISOControl() || ch == '\u0000' -> Unit
                    else -> append(ch)
                }
            }
        }
            .replace(multiSpaceRegex, " ")
            .trim()
        if (leaf.isEmpty() || leaf == "." || leaf == "..") {
            return "file"
        }
        return leaf.take(MAX_ORIGINAL_NAME_LENGTH).trim().ifEmpty { "file" }
    }

    /**
     * Menentukan ekstensi huruf kecil aman `[a-z0-9]{1..10}` dari ekstensi mentah atau tipe MIME.
     */
    fun sanitizeExtension(rawExtension: String?, mimeType: String?): String {
        val cleanedExt = rawExtension
            ?.trim()
            ?.trimStart('.')
            ?.lowercase(Locale.ROOT)
            ?.takeWhile { ch -> ch in 'a'..'z' || ch in '0'..'9' }
            ?.take(MAX_EXTENSION_LENGTH)
            .orEmpty()
        if (cleanedExt.isNotEmpty()) {
            return cleanedExt
        }
        val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return mimeToExtensionMap[normalizedMime] ?: "bin"
    }

    /**
     * Menghasilkan nama folder tanggal UTC (`YYYY-MM-DD`) secara deterministik.
     */
    fun formatUtcDateFolder(epochMillis: Long): String {
        return dateFolderFormatter.format(Instant.ofEpochMilli(epochMillis.coerceAtLeast(0L)))
    }

    /**
     * Membangun nama berkas server deterministik `YYYYMMDD-HHMMSS_xxxx.ext` yang bebas karakter berbahaya.
     */
    fun buildSafeServerFileName(
        epochMillis: Long,
        extension: String,
        randomHex4: String
    ): String {
        val safeStamp = timestampFormatter.format(Instant.ofEpochMilli(epochMillis.coerceAtLeast(0L)))
        val normalizedHex = randomHex4.trim().lowercase(Locale.ROOT)
        require(normalizedHex.matches(safeHexSuffixPattern)) {
            "Akhiran acak nama berkas harus berupa 4 digit heksadesimal [a-f0-9]."
        }
        val safeExt = sanitizeExtension(extension, null)
        return "${safeStamp}_${normalizedHex}.$safeExt"
    }

    /**
     * Membersihkan caption sebelum dimasukkan ke chat `tmux` dengan menghapus karakter kontrol dan baris baru.
     */
    fun sanitizeCaptionText(rawCaption: String): String {
        return sanitizeTmuxLiteralPayload(rawCaption, MAX_CAPTION_LENGTH)
    }

    /**
     * Membersihkan payload teks literal sebelum dikirim via `tmux send-keys -l --` agar bebas
     * karakter kontrol, ANSI escape, dan `\r`/`\n` yang bisa memicu submit prematur pada CLI.
     */
    fun sanitizeTmuxLiteralPayload(
        rawText: String,
        maxLength: Int = MAX_TMUX_PAYLOAD_LENGTH
    ): String {
        if (rawText.isBlank()) return ""
        val sanitized = buildString(rawText.length) {
            for (ch in rawText) {
                when {
                    ch == '\n' || ch == '\r' || ch == '\t' -> append(' ')
                    ch.isISOControl() || ch == '\u0000' || ch == '\u007F' -> Unit
                    else -> append(ch)
                }
            }
        }
        return sanitized
            .replace(multiSpaceRegex, " ")
            .trim()
            .take(maxLength.coerceAtLeast(1))
            .trim()
    }

    /**
     * Memvalidasi bahwa path final remote berada di dalam `.../roxterm-inbox/<agent>/<YYYY-MM-DD>/<file>`
     * dan bebas traversal maupun karakter kontrol sebelum dikirim ke prompt agen.
     */
    fun validateSafeRemoteInboxPath(remotePath: String): String {
        require(remotePath.startsWith("/")) {
            "Path inbox server harus absolut."
        }
        require(remotePath.none { ch -> ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "Path inbox server tidak boleh mengandung karakter kontrol."
        }
        require(!remotePath.contains("..") && !remotePath.contains('\\')) {
            "Path inbox server tidak boleh mengandung traversal."
        }
        val segments = remotePath.trimStart('/').split('/')
        require(segments.none { it.isEmpty() }) {
            "Path inbox server mengandung segmen kosong."
        }
        val inboxIndex = segments.indexOf("roxterm-inbox")
        require(inboxIndex >= 0 && segments.size == inboxIndex + 4) {
            "Path berkas harus berada di dalam struktur roxterm-inbox/<agent>/<tanggal>/<file>."
        }
        for (i in 0 until inboxIndex) {
            require(segments[i].matches(safePrefixSegmentPattern)) {
                "Segmen awalan direktori inbox tidak valid."
            }
        }
        validateSafeInboxAgentName(segments[inboxIndex + 1])
        validateSafeDateSegment(segments[inboxIndex + 2])
        require(segments[inboxIndex + 3].matches(safeInboxLeafPattern)) {
            "Nama berkas akhir pada path inbox tidak valid."
        }
        return remotePath
    }

    /**
     * Menormalkan template pesan upload kustom agar bebas karakter kontrol serta wajib memuat placeholder `{path}`.
     */
    fun sanitizeCustomUploadTemplate(rawTemplate: String): String {
        val cleaned = sanitizeTmuxLiteralPayload(rawTemplate, MAX_TEMPLATE_LENGTH)
        if (cleaned.isEmpty()) return "{path}"
        return if (cleaned.contains("{path}") || cleaned.contains("{paths}")) {
            cleaned
        } else {
            sanitizeTmuxLiteralPayload("$cleaned {path}", MAX_TEMPLATE_LENGTH)
        }
    }
}
