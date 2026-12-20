package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.core.text.TextDecodeOutcome
import com.roxymayford.roxterm.core.text.TextPreviewDecoder
import com.roxymayford.roxterm.domain.model.ArchivePreviewSummary
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.ServerExportScriptStatus
import com.roxymayford.roxterm.domain.model.TextPreviewChunk
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hasil pemuatan potongan teks `<= 64 KB` untuk pratinjau polos.
 */
sealed interface TextPreviewFetchOutcome {
    data class Ready(val chunk: TextPreviewChunk) : TextPreviewFetchOutcome
    data class Binary(val reason: String) : TextPreviewFetchOutcome
    data class Failed(val reason: String) : TextPreviewFetchOutcome
}

/**
 * Hasil permintaan thumbnail `512 px` atau gambar penuh (`<= 20 MB`) lewat [PreviewService].
 */
sealed interface ImagePreviewFetchOutcome {
    data class Ready(
        val localFile: File,
        val origWidth: Int? = null,
        val origHeight: Int? = null,
        val serverFreeBytes: Long? = null
    ) : ImagePreviewFetchOutcome

    data class FallbackMetadata(
        val reason: String,
        val isBusyExhausted: Boolean = false,
        val isTooLarge: Boolean = false,
        val isError: Boolean = false,
        val serverFreeBytes: Long? = null
    ) : ImagePreviewFetchOutcome
}

/**
 * Hasil permintaan daftar isi arsip read-only tanpa ekstraksi via [PreviewService].
 */
sealed interface ArchivePreviewFetchOutcome {
    data class Ready(
        val summary: ArchivePreviewSummary,
        val serverFreeBytes: Long? = null
    ) : ArchivePreviewFetchOutcome

    data class FallbackMetadata(
        val reason: String,
        val isBusyExhausted: Boolean = false,
        val isUnsupported: Boolean = false,
        val isZipBomb: Boolean = false,
        val isError: Boolean = false,
        val serverFreeBytes: Long? = null
    ) : ArchivePreviewFetchOutcome
}

/**
 * Hasil pemuatan & render halaman PDF (`<= 25 MB`) di perangkat HP lewat [PreviewService].
 */
sealed interface PdfPreviewFetchOutcome {
    data class Ready(
        val localPdfFile: File,
        val pageImageFile: File,
        val pageIndex: Int,
        val pageCount: Int
    ) : PdfPreviewFetchOutcome

    data class FallbackMetadata(
        val reason: String,
        val isTooLarge: Boolean = false,
        val isError: Boolean = false
    ) : PdfPreviewFetchOutcome
}

/**
 * Hasil pemuatan poster frame & metadata video (`<= 25 MB`) di perangkat HP lewat [PreviewService].
 */
sealed interface VideoPreviewFetchOutcome {
    data class Ready(
        val localVideoFile: File,
        val posterFile: File?,
        val durationMs: Long?,
        val widthPx: Int?,
        val heightPx: Int?,
        val hasAudio: Boolean
    ) : VideoPreviewFetchOutcome

    data class FallbackMetadata(
        val reason: String,
        val isTooLarge: Boolean = false,
        val isError: Boolean = false
    ) : VideoPreviewFetchOutcome
}

private sealed interface CachedFileFetchOutcome {
    data class Ready(val localFile: File) : CachedFileFetchOutcome
    data class Failed(val reason: String, val isTooLarge: Boolean = false) : CachedFileFetchOutcome
}

/**
 * Layanan pratinjau hybrid ringan (Tahap E3–E4):
 * - Teks/kode: `RemoteFile.read` potongan `64 KB` via SFTP tanpa mengunduh penuh + deteksi biner.
 * - Gambar: thumbnail `512 px` Pillow (`<= 20 MB`, `<= 40 MP`) lewat [ServerExportScriptManager],
 *   retry ringan `BUSY` maks `2x` jeda `1 dtk`, dan cache LRU HP `200 MB` via [ExportLruCache].
 * - Arsip: daftar isi `archive-list` maks `500` baris tanpa ekstraksi + deteksi zip bomb.
 * - PDF & Video (`<= 25 MB`): di-stream aman ke cache LRU HP lalu dirender via [PdfPreviewRenderer]
 *   & [VideoMetadataExtractor].
 */
class PreviewService(
    private val sshRepository: SshRepository,
    private val scriptManager: ServerExportScriptManager,
    private val lruCache: ExportLruCache,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val pdfRenderer: PdfPreviewRenderer = PdfPreviewRenderer(lruCache, dispatchers),
    private val videoExtractor: VideoMetadataExtractor = VideoMetadataExtractor(lruCache, dispatchers)
) {

    /**
     * Memuat potongan teks [offsetBytes]..`+64 KB` dari berkas Outbox [entry] setelah validasi non-symlink.
     */
    suspend fun loadTextChunk(
        entry: OutboxEntry,
        allowedRootPath: String,
        offsetBytes: Long = 0L
    ): TextPreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext TextPreviewFetchOutcome.Failed("Hanya berkas reguler yang dapat dipratinjau.")
        }
        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return@withContext TextPreviewFetchOutcome.Failed(err.message ?: "Path akar Outbox tidak valid.")
        }
        val parentDir = entry.remotePath.substringBeforeLast('/')
        val leafName = entry.remotePath.substringAfterLast('/')
        val safePath = runCatching {
            OutboxPathValidator.validateServerLeafEntryPath(parentDir, leafName, normRoot)
        }.getOrElse { err ->
            return@withContext TextPreviewFetchOutcome.Failed(err.message ?: "Path berkas ditolak validator.")
        }

        val browseChannel = when (val openRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Success -> openRes.data
            is SshResult.Failure -> return@withContext TextPreviewFetchOutcome.Failed(openRes.message)
        }
        browseChannel.use { ch ->
            val liveSize = when (val guard = verifyNonSymlinkRegularFile(ch, normRoot, parentDir, safePath)) {
                is SshResult.Success -> guard.data
                is SshResult.Failure -> return@withContext TextPreviewFetchOutcome.Failed(guard.message)
            }
            if (offsetBytes >= liveSize && liveSize > 0L) {
                return@withContext TextPreviewFetchOutcome.Ready(
                    TextPreviewChunk(
                        text = "",
                        offsetBytes = offsetBytes,
                        nextOffsetBytes = offsetBytes,
                        totalBytes = liveSize,
                        hasMore = false
                    )
                )
            }
            val sliceRes = ch.readFileSlice(
                remotePath = safePath,
                offsetBytes = offsetBytes,
                maxBytes = PreviewQuotaPolicy.TEXT_CHUNK_BYTES
            )
            when (sliceRes) {
                is SshResult.Failure -> TextPreviewFetchOutcome.Failed(sliceRes.message)
                is SshResult.Success -> {
                    when (
                        val decoded = TextPreviewDecoder.decodeSlice(
                            rawSlice = sliceRes.data,
                            offsetBytes = offsetBytes,
                            totalBytes = liveSize
                        )
                    ) {
                        is TextDecodeOutcome.BinaryDetected -> TextPreviewFetchOutcome.Binary(decoded.reason)
                        is TextDecodeOutcome.Decoded -> TextPreviewFetchOutcome.Ready(decoded.chunk)
                    }
                }
            }
        }
    }

    /**
     * Meminta atau membaca dari cache HP thumbnail `512 px` untuk berkas gambar [entry].
     */
    suspend fun loadImageThumbnail(
        entry: OutboxEntry,
        allowedRootPath: String
    ): ImagePreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata("Entri bukan berkas gambar reguler.")
        }
        if (entry.sizeBytes > PreviewQuotaPolicy.MAX_IMAGE_SOURCE_BYTES) {
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                reason = "Gambar melebihi batas pratinjau 20 MB. Gunakan tombol Unduh untuk melihatnya.",
                isTooLarge = true
            )
        }

        val cacheKey = lruCache.buildCacheFileName(
            remotePath = entry.remotePath,
            sizeBytes = entry.sizeBytes,
            modifiedAtEpochSec = entry.modifiedAtEpochSec,
            variant = "thumb",
            extension = "webp"
        )
        lruCache.getIfPresent(cacheKey)?.let { cachedFile ->
            return@withContext ImagePreviewFetchOutcome.Ready(localFile = cachedFile)
        }

        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                reason = err.message ?: "Path akar Outbox tidak valid.",
                isError = true
            )
        }

        val scriptResp = when (val exec = executeScriptWithBusyRetry { scriptManager.requestThumbnail(normRoot, entry.remotePath) }) {
            is SshResult.Success -> exec.data
            is SshResult.Failure -> {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = "Pratinjau server tidak tersedia (${exec.message}); metadata lstat ditampilkan.",
                    isError = true
                )
            }
        }

        when (scriptResp.parsedStatus) {
            ServerExportScriptStatus.OK -> Unit
            ServerExportScriptStatus.BUSY -> {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = scriptResp.message.ifBlank { "Server pratinjau sedang sibuk. Coba lagi sebentar." },
                    isBusyExhausted = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
            ServerExportScriptStatus.TOO_LARGE -> {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = scriptResp.message.ifBlank { "Gambar melebihi batas pratinjau 20 MB / 40 MP." },
                    isTooLarge = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
            ServerExportScriptStatus.NO_SPACE -> {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = scriptResp.message.ifBlank { "Ruang disk server < 2 GB; cache pratinjau ditahan." },
                    isError = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
            else -> {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = scriptResp.message.ifBlank { "Pratinjau gambar gagal dibuat (${scriptResp.status})." },
                    isError = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
        }

        val thumbRemotePath = scriptResp.thumbPath
        if (thumbRemotePath.isBlank()) {
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                reason = "Server tidak mengirim path thumbnail.",
                isError = true,
                serverFreeBytes = scriptResp.freeBytes
            )
        }

        val extFromMime = if (scriptResp.mime == "image/jpeg") "jpg" else "webp"
        val resolvedKey = if (extFromMime == "webp") {
            cacheKey
        } else {
            lruCache.buildCacheFileName(
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                modifiedAtEpochSec = entry.modifiedAtEpochSec,
                variant = "thumb",
                extension = extFromMime
            )
        }

        val browseChannel = when (val openRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Success -> openRes.data
            is SshResult.Failure -> return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                reason = openRes.message,
                isError = true,
                serverFreeBytes = scriptResp.freeBytes
            )
        }
        browseChannel.use { ch ->
            val statRes = ch.lstatOrNull(thumbRemotePath)
            val stat = (statRes as? SshResult.Success)?.data
            if (stat == null || stat.type == RemoteFileType.SYMLINK || stat.type != RemoteFileType.REGULAR) {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = "Thumbnail cache server tidak valid atau berupa symlink.",
                    isError = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
            if (stat.sizeBytes > PreviewQuotaPolicy.MAX_THUMBNAIL_DOWNLOAD_BYTES) {
                return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = "Ukuran thumbnail melebihi batas aman.",
                    isTooLarge = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
            }
            val thumbBytesRes = ch.readFileSlice(
                remotePath = thumbRemotePath,
                offsetBytes = 0L,
                maxBytes = stat.sizeBytes.toInt().coerceAtLeast(1)
            )
            when (thumbBytesRes) {
                is SshResult.Failure -> ImagePreviewFetchOutcome.FallbackMetadata(
                    reason = thumbBytesRes.message,
                    isError = true,
                    serverFreeBytes = scriptResp.freeBytes
                )
                is SshResult.Success -> {
                    val savedFile = lruCache.putBytes(resolvedKey, thumbBytesRes.data)
                    ImagePreviewFetchOutcome.Ready(
                        localFile = savedFile,
                        origWidth = scriptResp.origWidth,
                        origHeight = scriptResp.origHeight,
                        serverFreeBytes = scriptResp.freeBytes
                    )
                }
            }
        }
    }

    /**
     * Memuat gambar resolusi penuh ke cache LRU HP (`<= 20 MB`) saat pengguna menekan *"Muat Resolusi Penuh"*.
     */
    suspend fun loadFullResolutionImage(
        entry: OutboxEntry,
        allowedRootPath: String
    ): ImagePreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata("Entri bukan gambar reguler.")
        }
        if (entry.sizeBytes > PreviewQuotaPolicy.MAX_IMAGE_SOURCE_BYTES) {
            return@withContext ImagePreviewFetchOutcome.FallbackMetadata(
                reason = "Resolusi penuh melebihi batas pratinjau 20 MB. Gunakan Unduh ke Downloads.",
                isTooLarge = true
            )
        }
        val ext = entry.rawName.substringAfterLast('.', "img")
        return@withContext when (
            val fetched = ensureCachedFileWithinLimit(
                entry = entry,
                allowedRootPath = allowedRootPath,
                variant = "full",
                extension = ext,
                maxBytes = PreviewQuotaPolicy.MAX_IMAGE_SOURCE_BYTES,
                tooLargeMessage = "Gambar melebihi batas pratinjau 20 MB."
            )
        ) {
            is CachedFileFetchOutcome.Ready -> ImagePreviewFetchOutcome.Ready(localFile = fetched.localFile)
            is CachedFileFetchOutcome.Failed -> ImagePreviewFetchOutcome.FallbackMetadata(
                reason = fetched.reason,
                isTooLarge = fetched.isTooLarge,
                isError = !fetched.isTooLarge
            )
        }
    }

    /**
     * Memuat daftar isi arsip (`<= 500` baris, tanpa ekstraksi, anti zip bomb) dari [ServerExportScriptManager].
     */
    suspend fun loadArchiveList(
        entry: OutboxEntry,
        allowedRootPath: String
    ): ArchivePreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext ArchivePreviewFetchOutcome.FallbackMetadata("Entri bukan berkas arsip reguler.")
        }
        if (PreviewQuotaPolicy.isUnsupportedArchiveExtension(entry.displayName)) {
            return@withContext ArchivePreviewFetchOutcome.FallbackMetadata(
                reason = "Format arsip ini menampilkan metadata saja; gunakan Unduh untuk membuka di HP.",
                isUnsupported = true
            )
        }
        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return@withContext ArchivePreviewFetchOutcome.FallbackMetadata(
                reason = err.message ?: "Path akar Outbox tidak valid.",
                isError = true
            )
        }

        val scriptResp = when (
            val exec = executeScriptWithBusyRetry {
                scriptManager.requestArchiveList(normRoot, entry.remotePath)
            }
        ) {
            is SshResult.Success -> exec.data
            is SshResult.Failure -> {
                return@withContext ArchivePreviewFetchOutcome.FallbackMetadata(
                    reason = "Daftar isi arsip tidak tersedia (${exec.message}); metadata lstat ditampilkan.",
                    isError = true
                )
            }
        }

        return@withContext when (val parsed = ArchiveListParser.parseServerResponse(scriptResp, entry.displayName)) {
            is ArchiveListParseOutcome.Ready -> ArchivePreviewFetchOutcome.Ready(
                summary = parsed.summary,
                serverFreeBytes = parsed.serverFreeBytes
            )
            is ArchiveListParseOutcome.FallbackMetadata -> ArchivePreviewFetchOutcome.FallbackMetadata(
                reason = parsed.reason,
                isBusyExhausted = parsed.isBusy,
                isUnsupported = parsed.isUnsupported,
                isZipBomb = parsed.isZipBomb,
                isError = parsed.isError,
                serverFreeBytes = parsed.serverFreeBytes
            )
        }
    }

    /**
     * Memuat PDF `<= 25 MB` ke cache LRU HP lalu merender halaman [pageIndex] via [PdfPreviewRenderer].
     */
    suspend fun loadPdfPage(
        entry: OutboxEntry,
        allowedRootPath: String,
        pageIndex: Int = 0
    ): PdfPreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext PdfPreviewFetchOutcome.FallbackMetadata("Entri bukan berkas PDF reguler.")
        }
        MediaPreviewPolicy.validateMediaSizeForDevicePreview(entry.displayName, entry.sizeBytes)?.let { msg ->
            return@withContext PdfPreviewFetchOutcome.FallbackMetadata(
                reason = msg,
                isTooLarge = entry.sizeBytes > PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                isError = entry.sizeBytes <= 0L
            )
        }
        val pdfFile = when (
            val cached = ensureCachedFileWithinLimit(
                entry = entry,
                allowedRootPath = allowedRootPath,
                variant = "media_pdf",
                extension = "pdf",
                maxBytes = PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                tooLargeMessage = "PDF melebihi batas pratinjau otomatis 25 MB. Gunakan Unduh."
            )
        ) {
            is CachedFileFetchOutcome.Ready -> cached.localFile
            is CachedFileFetchOutcome.Failed -> return@withContext PdfPreviewFetchOutcome.FallbackMetadata(
                reason = cached.reason,
                isTooLarge = cached.isTooLarge,
                isError = !cached.isTooLarge
            )
        }

        when (
            val rendered = pdfRenderer.renderPage(
                localPdfFile = pdfFile,
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                modifiedAtEpochSec = entry.modifiedAtEpochSec,
                requestedPageIndex = pageIndex
            )
        ) {
            is PdfPageRenderOutcome.Ready -> PdfPreviewFetchOutcome.Ready(
                localPdfFile = pdfFile,
                pageImageFile = rendered.pageImageFile,
                pageIndex = rendered.pageIndex,
                pageCount = rendered.pageCount
            )
            is PdfPageRenderOutcome.Failed -> PdfPreviewFetchOutcome.FallbackMetadata(
                reason = rendered.reason,
                isError = true
            )
        }
    }

    /**
     * Memuat video `<= 25 MB` ke cache LRU HP lalu mengekstrak poster & metadata via [VideoMetadataExtractor].
     */
    suspend fun loadVideoPreview(
        entry: OutboxEntry,
        allowedRootPath: String
    ): VideoPreviewFetchOutcome = withContext(dispatchers.io) {
        if (!entry.isRegularFile) {
            return@withContext VideoPreviewFetchOutcome.FallbackMetadata("Entri bukan berkas video reguler.")
        }
        MediaPreviewPolicy.validateMediaSizeForDevicePreview(entry.displayName, entry.sizeBytes)?.let { msg ->
            return@withContext VideoPreviewFetchOutcome.FallbackMetadata(
                reason = msg,
                isTooLarge = entry.sizeBytes > PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                isError = entry.sizeBytes <= 0L
            )
        }
        val ext = entry.rawName.substringAfterLast('.', "mp4")
        val videoFile = when (
            val cached = ensureCachedFileWithinLimit(
                entry = entry,
                allowedRootPath = allowedRootPath,
                variant = "media_video",
                extension = ext,
                maxBytes = PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES,
                tooLargeMessage = "Video melebihi batas pratinjau otomatis 25 MB. Gunakan Unduh."
            )
        ) {
            is CachedFileFetchOutcome.Ready -> cached.localFile
            is CachedFileFetchOutcome.Failed -> return@withContext VideoPreviewFetchOutcome.FallbackMetadata(
                reason = cached.reason,
                isTooLarge = cached.isTooLarge,
                isError = !cached.isTooLarge
            )
        }

        when (
            val extracted = videoExtractor.extract(
                localVideoFile = videoFile,
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                modifiedAtEpochSec = entry.modifiedAtEpochSec
            )
        ) {
            is VideoExtractOutcome.Ready -> VideoPreviewFetchOutcome.Ready(
                localVideoFile = videoFile,
                posterFile = extracted.posterFile,
                durationMs = extracted.durationMs,
                widthPx = extracted.widthPx,
                heightPx = extracted.heightPx,
                hasAudio = extracted.hasAudio
            )
            is VideoExtractOutcome.Failed -> VideoPreviewFetchOutcome.FallbackMetadata(
                reason = extracted.reason,
                isError = true
            )
        }
    }

    private suspend fun executeScriptWithBusyRetry(
        requestBlock: suspend () -> SshResult<ServerExportScriptResponse>
    ): SshResult<ServerExportScriptResponse> {
        var lastSuccess: ServerExportScriptResponse? = null
        for (attempt in 0..PreviewQuotaPolicy.THUMB_BUSY_MAX_RETRIES) {
            when (val res = requestBlock()) {
                is SshResult.Failure -> return res
                is SshResult.Success -> {
                    lastSuccess = res.data
                    if (res.data.parsedStatus == ServerExportScriptStatus.BUSY &&
                        attempt < PreviewQuotaPolicy.THUMB_BUSY_MAX_RETRIES
                    ) {
                        delay(PreviewQuotaPolicy.THUMB_BUSY_RETRY_DELAY_MS)
                        continue
                    }
                    return res
                }
            }
        }
        return lastSuccess?.let { SshResult.Success(it) }
            ?: SshResult.Failure.CommandRejected("Server tidak mengembalikan respons skrip.")
    }

    private suspend fun ensureCachedFileWithinLimit(
        entry: OutboxEntry,
        allowedRootPath: String,
        variant: String,
        extension: String,
        maxBytes: Long,
        tooLargeMessage: String
    ): CachedFileFetchOutcome {
        val cacheKey = lruCache.buildCacheFileName(
            remotePath = entry.remotePath,
            sizeBytes = entry.sizeBytes,
            modifiedAtEpochSec = entry.modifiedAtEpochSec,
            variant = variant,
            extension = extension
        )
        lruCache.getIfPresent(cacheKey)?.let { existing ->
            return CachedFileFetchOutcome.Ready(existing)
        }

        val normRoot = runCatching {
            OutboxPathValidator.validateNormalizedAbsolutePath(allowedRootPath)
        }.getOrElse { err ->
            return CachedFileFetchOutcome.Failed(err.message ?: "Path akar Outbox tidak valid.")
        }
        val parentDir = entry.remotePath.substringBeforeLast('/')
        val leafName = entry.remotePath.substringAfterLast('/')
        val safePath = runCatching {
            OutboxPathValidator.validateServerLeafEntryPath(parentDir, leafName, normRoot)
        }.getOrElse { err ->
            return CachedFileFetchOutcome.Failed(err.message ?: "Path berkas ditolak validator.")
        }

        val browseChannel = when (val openRes = sshRepository.openBrowseSftpChannel()) {
            is SshResult.Success -> openRes.data
            is SshResult.Failure -> return CachedFileFetchOutcome.Failed(openRes.message)
        }
        return browseChannel.use { ch ->
            val liveSize = when (val guard = verifyNonSymlinkRegularFile(ch, normRoot, parentDir, safePath)) {
                is SshResult.Success -> guard.data
                is SshResult.Failure -> return@use CachedFileFetchOutcome.Failed(guard.message)
            }
            if (liveSize > maxBytes) {
                return@use CachedFileFetchOutcome.Failed(tooLargeMessage, isTooLarge = true)
            }
            val tmpFile = lruCache.allocateTempFile(variant)
            val downloadRes = ch.readFileToLocalFile(safePath, tmpFile, maxBytes)
            when (downloadRes) {
                is SshResult.Failure -> {
                    runCatching { tmpFile.delete() }
                    CachedFileFetchOutcome.Failed(downloadRes.message)
                }
                is SshResult.Success -> {
                    val savedFile = lruCache.putFile(cacheKey, tmpFile)
                    CachedFileFetchOutcome.Ready(savedFile)
                }
            }
        }
    }

    private suspend fun verifyNonSymlinkRegularFile(
        channel: SftpBrowseChannel,
        allowedRoot: String,
        parentDir: String,
        leafPath: String
    ): SshResult<Long> {
        val dirChain = OutboxPathValidator.buildContainmentChain(allowedRoot, parentDir)
        for (segment in dirChain) {
            val stRes = channel.lstatOrNull(segment)
            if (stRes is SshResult.Failure) return stRes
            val st = (stRes as SshResult.Success).data
                ?: return SshResult.Failure.CommandRejected("Direktori '$segment' tidak ditemukan.")
            if (st.type == RemoteFileType.SYMLINK || st.type != RemoteFileType.DIRECTORY) {
                return SshResult.Failure.CommandRejected("Symlink pada path '$segment' diblokir demi keamanan.")
            }
        }
        val leafStatRes = channel.lstatOrNull(leafPath)
        if (leafStatRes is SshResult.Failure) return leafStatRes
        val leafStat = (leafStatRes as SshResult.Success).data
            ?: return SshResult.Failure.CommandRejected("Berkas tidak lagi ditemukan di server.")
        if (leafStat.type == RemoteFileType.SYMLINK) {
            return SshResult.Failure.CommandRejected("Pratinjau symlink diblokir demi keamanan.")
        }
        if (leafStat.type != RemoteFileType.REGULAR) {
            return SshResult.Failure.CommandRejected("Target bukan berkas reguler.")
        }
        return SshResult.Success(leafStat.sizeBytes)
    }
}
