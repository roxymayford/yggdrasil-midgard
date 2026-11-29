package com.roxymayford.roxterm.core.text

import java.util.Locale

/**
 * Utilitas sanitasi nama berkas dari server, deteksi berkas sensitif/direktori proyek berat,
 * serta validator kontainment path akar untuk fitur Export/Outbox.
 */
object OutboxSanitizer {

    private val multiSpaceRegex = Regex("""\s+""")
    private const val MAX_DISPLAY_NAME_LENGTH = 180
    private const val MAX_EXTENSION_LENGTH = 20

    private val localUnsafePunctuation = setOf('"', '\'', '*', '<', '>', '?', '|', ':')

    private val mimeTypeByExtension = mapOf(
        "pdf" to "application/pdf",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "bmp" to "image/bmp",
        "txt" to "text/plain",
        "log" to "text/plain",
        "md" to "text/markdown",
        "markdown" to "text/markdown",
        "csv" to "text/csv",
        "tsv" to "text/tab-separated-values",
        "json" to "application/json",
        "yaml" to "text/plain",
        "yml" to "text/plain",
        "xml" to "application/xml",
        "html" to "text/html",
        "htm" to "text/html",
        "svg" to "image/svg+xml",
        "kt" to "text/plain",
        "kts" to "text/plain",
        "java" to "text/plain",
        "py" to "text/plain",
        "js" to "text/plain",
        "ts" to "text/plain",
        "tsx" to "text/plain",
        "jsx" to "text/plain",
        "rs" to "text/plain",
        "go" to "text/plain",
        "c" to "text/plain",
        "cpp" to "text/plain",
        "h" to "text/plain",
        "sql" to "text/plain",
        "toml" to "text/plain",
        "ini" to "text/plain",
        "conf" to "text/plain",
        "sh" to "application/x-sh",
        "bash" to "application/x-sh",
        "zsh" to "application/x-sh",
        "mp4" to "video/mp4",
        "mkv" to "video/x-matroska",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "3gp" to "video/3gpp",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "opus" to "audio/ogg",
        "zip" to "application/zip",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "tgz" to "application/gzip",
        "apk" to "application/vnd.android.package-archive"
    )

    private val heavyProjectDirs = setOf(
        ".git",
        "node_modules",
        "build",
        ".gradle"
    )

    private val sensitiveExactNames = setOf(
        ".env",
        ".ssh",
        "known_hosts",
        "authorized_keys",
        ".netrc",
        ".npmrc",
        ".pypirc"
    )

    private val sensitiveExtensions = setOf(
        "pem",
        "key",
        "p12",
        "pfx",
        "jks",
        "keystore"
    )

    /**
     * Mengembalikan `true` bila [ch] adalah karakter kontrol arah teks Unicode (*BiDi override/isolate*)
     * yang dapat memalsukan ekstensi file di layar (mis. membalik `gpj.exe`).
     */
    fun isBidiControlChar(ch: Char): Boolean {
        val code = ch.code
        return code == 0x061C ||
            code == 0x200E ||
            code == 0x200F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069
    }

    /**
     * Membersihkan nama file/folder dari server agar aman ditampilkan di UI Compose tanpa
     * injeksi baris baru, karakter kontrol, maupun *BiDi spoofing*.
     */
    fun sanitizeDisplayFileName(rawName: String?): String {
        if (rawName.isNullOrBlank()) return "file"
        val cleaned = buildString(rawName.length) {
            for (ch in rawName) {
                when {
                    ch == '\r' || ch == '\n' || ch == '\t' -> append(' ')
                    isBidiControlChar(ch) -> Unit
                    ch.isISOControl() || ch == '\u0000' || ch == '\u007F' -> Unit
                    else -> append(ch)
                }
            }
        }
            .replace(multiSpaceRegex, " ")
            .trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            return "file"
        }
        return cleaned.take(MAX_DISPLAY_NAME_LENGTH).trim().ifEmpty { "file" }
    }

    /**
     * Mengembalikan `true` bila nama mentah mengandung karakter kontrol, baris baru, atau BiDi override.
     */
    fun hasHostileDisplayChars(rawName: String): Boolean {
        return rawName.any { ch ->
            ch == '\r' ||
                ch == '\n' ||
                ch == '\u0000' ||
                ch == '\u007F' ||
                ch.isISOControl() ||
                isBidiControlChar(ch)
        }
    }

    /**
     * Memeriksa apakah [rawName] diawali titik (file/folder tersembunyi POSIX).
     */
    fun isHiddenEntryName(rawName: String): Boolean = rawName.startsWith(".")

    /**
     * Memeriksa apakah [rawName] termasuk folder proyek berat yang disembunyikan secara default
     * di mode allowlist (`.git`, `node_modules`, `build`, `.gradle`).
     */
    fun isHeavyProjectDir(rawName: String): Boolean = rawName in heavyProjectDirs

    /**
     * Mendeteksi nama berkas/folder sensitif (`.env`, `id_*`, `*.pem`, `*.key`, `.ssh`, dll.)
     * yang disembunyikan secara default dan memicu peringatan keras sebelum pratinjau atau unduhan.
     */
    fun isSensitiveFileName(rawName: String): Boolean {
        val cleanLeaf = rawName.trim().lowercase(Locale.ROOT)
        if (cleanLeaf.isEmpty()) return false
        if (cleanLeaf in sensitiveExactNames) return true
        if (cleanLeaf.startsWith(".env.")) return true
        if (cleanLeaf.startsWith("id_")) return true
        val ext = cleanLeaf.substringAfterLast('.', "")
        return ext.isNotEmpty() && ext in sensitiveExtensions
    }

    /**
     * Membersihkan nama file dari server sebelum disimpan ke penyimpanan Downloads HP:
     * membuang `/`, `\`, urutan `..`, karakter kontrol/BiDi, tanda kutip & tanda baca berisiko,
     * serta membatasi panjang total menjadi maks `180` karakter sambil menjaga ekstensi aman.
     */
    fun sanitizeLocalSaveFileName(rawName: String?): String {
        if (rawName.isNullOrBlank()) return "export_file"
        val cleaned = buildString(rawName.length) {
            for (ch in rawName) {
                when {
                    ch == '\r' || ch == '\n' || ch == '\t' -> append(' ')
                    isBidiControlChar(ch) -> Unit
                    ch.isISOControl() || ch == '\u0000' || ch == '\u007F' -> Unit
                    ch == '/' || ch == '\\' || ch in localUnsafePunctuation -> append('_')
                    else -> append(ch)
                }
            }
        }
            .replace(multiSpaceRegex, " ")
            .trim()

        var noTraversal = cleaned
        while (noTraversal.contains("..")) {
            noTraversal = noTraversal.replace("..", "")
        }
        val trimmed = noTraversal.trim().trim('.', '_').trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") {
            return "export_file"
        }
        if (trimmed.length <= MAX_DISPLAY_NAME_LENGTH) {
            return trimmed
        }

        val dotIdx = trimmed.lastIndexOf('.')
        val ext = if (dotIdx > 0 && dotIdx < trimmed.length - 1) trimmed.substring(dotIdx) else ""
        if (ext.length in 2..(MAX_EXTENSION_LENGTH + 1)) {
            val maxStem = (MAX_DISPLAY_NAME_LENGTH - ext.length).coerceAtLeast(1)
            val stem = trimmed.substring(0, dotIdx).take(maxStem).trimEnd('.', ' ')
            val combined = "${stem.ifEmpty { "file" }}$ext"
            if (combined.length <= MAX_DISPLAY_NAME_LENGTH) {
                return combined
            }
        }
        return trimmed.take(MAX_DISPLAY_NAME_LENGTH).trim().ifEmpty { "export_file" }
    }

    /**
     * Menghasilkan nama file unik (`nama (1).ext`, `nama (2).ext`) secara *case-insensitive*
     * apabila berkas bernama sama sudah ada di direktori tujuan Downloads.
     */
    fun resolveCollisionFileName(
        baseFileName: String,
        existingNames: Collection<String>
    ): String {
        val safeBase = sanitizeLocalSaveFileName(baseFileName)
        if (existingNames.isEmpty()) return safeBase

        val existingLower = HashSet<String>(existingNames.size)
        for (name in existingNames) {
            existingLower.add(name.lowercase(Locale.ROOT))
        }
        if (safeBase.lowercase(Locale.ROOT) !in existingLower) {
            return safeBase
        }

        val dotIdx = safeBase.lastIndexOf('.')
        val hasExt = dotIdx > 0 &&
            dotIdx < safeBase.length - 1 &&
            (safeBase.length - dotIdx) <= (MAX_EXTENSION_LENGTH + 1)
        val stem = if (hasExt) safeBase.substring(0, dotIdx) else safeBase
        val dotExt = if (hasExt) safeBase.substring(dotIdx) else ""

        var counter = 1
        while (true) {
            val suffix = " ($counter)"
            val maxStemLen = (MAX_DISPLAY_NAME_LENGTH - suffix.length - dotExt.length).coerceAtLeast(1)
            val trimmedStem = stem.take(maxStemLen).trimEnd()
            val candidate = "${trimmedStem.ifEmpty { "export" }}$suffix$dotExt"
            if (candidate.lowercase(Locale.ROOT) !in existingLower) {
                return candidate
            }
            counter += 1
        }
    }

    /**
     * Menyusun `RELATIVE_PATH` standar penyimpanan Android Downloads:
     * `Download/roxterm/<agent>/[<subdir>/]` atau `Download/roxterm/` bila datar.
     */
    fun formatDownloadsRelativePath(
        agentSession: String?,
        relativeSubdir: String? = null,
        perAgentSubfolder: Boolean = true
    ): String {
        val segments = mutableListOf("Download", "roxterm")
        if (perAgentSubfolder && !agentSession.isNullOrBlank()) {
            val safeAgent = sanitizeLocalSaveFileName(agentSession)
            if (safeAgent != "export_file") {
                segments.add(safeAgent)
            }
        }
        if (!relativeSubdir.isNullOrBlank()) {
            for (rawSeg in relativeSubdir.split('/')) {
                val trimmedSeg = rawSeg.trim()
                if (trimmedSeg.isEmpty() || trimmedSeg == "." || trimmedSeg == "..") continue
                val safeSeg = sanitizeLocalSaveFileName(trimmedSeg)
                if (safeSeg.isNotEmpty() && safeSeg != "." && safeSeg != "..") {
                    segments.add(safeSeg)
                }
            }
        }
        return segments.joinToString("/") + "/"
    }

    /**
     * Memetakan ekstensi nama file menjadi MIME type yang akurat (menghindari fallback generik
     * `application/octet-stream` untuk dokumen, gambar, video, dan arsip umum).
     */
    fun guessMimeTypeFromFileName(fileName: String): String {
        val ext = fileName.trim().substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext.isEmpty() || ext == fileName.trim().lowercase(Locale.ROOT)) {
            return "application/octet-stream"
        }
        return mimeTypeByExtension[ext] ?: "application/octet-stream"
    }
}

/**
 * Validator path ketat untuk mencegah traversal (`..`), karakter kontrol, serta akses di luar akar
 * Outbox atau folder proyek allowlist di bawah `$HOME`.
 */
object OutboxPathValidator {

    /**
     * Menormalkan dan memvalidasi path absolut POSIX tanpa segmen `.`/`..`, backslash, NUL, atau kontrol.
     * Menolak akar filesystem `/` demi keamanan.
     */
    fun validateNormalizedAbsolutePath(rawPath: String): String {
        require(rawPath.isNotBlank()) { "Path tidak boleh kosong." }
        require(rawPath.none { ch -> ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "Path tidak boleh mengandung karakter kontrol atau byte NUL."
        }
        require(!rawPath.contains('\\')) {
            "Path tidak boleh mengandung backslash."
        }
        val trimmed = rawPath.trim()
        require(trimmed.startsWith('/')) {
            "Path server harus bersifat absolut."
        }
        val segments = trimmed.trimEnd('/').split('/')
        // Segmen index 0 kosong karena awalan '/'.
        require(segments.size >= 2) {
            "Path akar '/' tidak diizinkan."
        }
        for (i in 1 until segments.size) {
            val seg = segments[i]
            require(seg.isNotEmpty()) {
                "Path mengandung segmen direktori kosong '//'."
            }
            require(seg != "." && seg != "..") {
                "Path tidak boleh mengandung traversal '.' atau '..'."
            }
        }
        return "/" + segments.drop(1).joinToString("/")
    }

    /**
     * Memvalidasi bahwa [candidatePath] berada tepat pada atau di dalam [allowedRoot] secara leksikal
     * (harus selalu dilengkapi pengecekan `lstat` anti-symlink di saluran SFTP).
     */
    fun validateTargetWithinRoot(candidatePath: String, allowedRoot: String): String {
        val normRoot = validateNormalizedAbsolutePath(allowedRoot)
        val normCandidate = validateNormalizedAbsolutePath(candidatePath)
        require(normCandidate == normRoot || normCandidate.startsWith("$normRoot/")) {
            "Path ditolak karena berada di luar akar yang diizinkan."
        }
        return normCandidate
    }

    /**
     * Memvalidasi entri anak hasil `readdir` server ([leafName]) di dalam [parentDir] agar tetap
     * berada di dalam [allowedRoot] tanpa menolak nama file berkarakter kontrol/BiDi dari POSIX
     * (misalnya newline atau RLO `\u202E` yang disanitasi pada lapisan tampilan).
     */
    fun validateServerLeafEntryPath(
        parentDir: String,
        leafName: String,
        allowedRoot: String
    ): String {
        val normRoot = validateNormalizedAbsolutePath(allowedRoot)
        val normParent = validateTargetWithinRoot(parentDir, normRoot)
        require(leafName.isNotEmpty() && leafName != "." && leafName != "..") {
            "Nama entri server tidak valid untuk traversal."
        }
        require(!leafName.contains('/') && !leafName.contains('\u0000')) {
            "Nama entri server mengandung pemisah path atau byte NUL."
        }
        return "$normParent/$leafName"
    }

    /**
     * Memvalidasi input folder proyek allowlist dari Pengaturan agar hanya menunjuk subdirektori
     * nyata di bawah [homeRealPath] (`$HOME`) dan bukan `.ssh` atau akar `$HOME` sendiri.
     */
    fun normalizeAllowlistProjectRoot(rawInput: String, homeRealPath: String): String {
        val normHome = validateNormalizedAbsolutePath(homeRealPath)
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "Path folder allowlist tidak boleh kosong." }
        require(trimmed.none { ch -> ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "Path folder allowlist mengandung karakter kontrol."
        }
        require(!trimmed.contains('\\')) {
            "Path folder allowlist tidak boleh mengandung backslash."
        }

        val expanded = when {
            trimmed == "~" || trimmed == "~/" -> normHome
            trimmed.startsWith("~/") -> normHome + "/" + trimmed.removePrefix("~/")
            else -> trimmed
        }
        val normalized = validateNormalizedAbsolutePath(expanded)
        require(normalized != normHome && normalized.startsWith("$normHome/")) {
            "Folder allowlist harus berada di dalam direktori home pengguna ($normHome/...)."
        }
        val sshRoot = "$normHome/.ssh"
        require(normalized != sshRoot && !normalized.startsWith("$sshRoot/")) {
            "Folder .ssh dilarang didaftarkan sebagai allowlist."
        }
        return normalized
    }

    /**
     * Memvalidasi target penjelajahan atau pembuatan folder di dalam direktori `$HOME` ([homeRealPath]).
     * Mendukung input `~` atau `~/...` lalu menolak keras path di luar `$HOME` serta folder `.ssh`.
     */
    fun validateHomeDirectoryTarget(rawInput: String, homeRealPath: String): String {
        val normHome = validateNormalizedAbsolutePath(homeRealPath)
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "Path direktori Home tidak boleh kosong." }
        require(trimmed.none { ch -> ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "Path direktori Home mengandung karakter kontrol."
        }
        require(!trimmed.contains('\\')) {
            "Path direktori Home tidak boleh mengandung backslash."
        }

        val expanded = when {
            trimmed == "~" || trimmed == "~/" -> normHome
            trimmed.startsWith("~/") -> normHome + "/" + trimmed.removePrefix("~/")
            else -> trimmed
        }
        val normalized = validateTargetWithinRoot(expanded, normHome)
        val sshRoot = "$normHome/.ssh"
        require(normalized != sshRoot && !normalized.startsWith("$sshRoot/")) {
            "Folder .ssh dilindungi dan tidak dapat dibuka atau dimodifikasi."
        }
        return normalized
    }

    /**
     * Memvalidasi nama folder baru tunggal (tanpa pemisah direktori, traversal, atau karakter kontrol).
     */
    fun validateNewFolderName(rawName: String): String {
        val trimmed = rawName.trim()
        require(trimmed.isNotEmpty()) { "Nama folder tidak boleh kosong." }
        require(trimmed.length <= MAX_NEW_FOLDER_NAME_LENGTH) {
            "Nama folder maksimal $MAX_NEW_FOLDER_NAME_LENGTH karakter."
        }
        require(trimmed != "." && trimmed != "..") {
            "Nama folder tidak boleh '.' atau '..'."
        }
        require(!trimmed.contains('/') && !trimmed.contains('\\')) {
            "Nama folder tidak boleh mengandung '/' atau '\\'."
        }
        require(trimmed.none { ch -> ch.isISOControl() || ch == '\u0000' || ch == '\u007F' }) {
            "Nama folder tidak boleh mengandung karakter kontrol."
        }
        return trimmed
    }

    private const val MAX_NEW_FOLDER_NAME_LENGTH = 128

    /**
     * Menghitung daftar path komponen dari [allowedRoot] (inklusif) hingga [targetPath] (inklusif)
     * agar setiap langkah dapat diperiksa memakai `lstat` terhadap symlink.
     */
    fun buildContainmentChain(allowedRoot: String, targetPath: String): List<String> {
        val normRoot = validateNormalizedAbsolutePath(allowedRoot)
        val normTarget = validateTargetWithinRoot(targetPath, normRoot)
        if (normTarget == normRoot) {
            return listOf(normRoot)
        }
        val relSegments = normTarget.removePrefix("$normRoot/").split('/')
        val chain = ArrayList<String>(relSegments.size + 1)
        chain.add(normRoot)
        var current = normRoot
        for (segment in relSegments) {
            current = "$current/$segment"
            chain.add(current)
        }
        return chain
    }
}
