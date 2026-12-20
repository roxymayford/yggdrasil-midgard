package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class MediaPreviewPolicyTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private val rootPath = "/home/ubuntu/roxterm-outbox/sloth"

    @Test
    fun `classifies pdf video supported archive and unsupported archive routes accurately`() {
        assertEquals(E4PreviewRoute.PDF_ON_DEVICE, MediaPreviewPolicy.classifyFileRoute("REPORT.PDF"))
        assertEquals(E4PreviewRoute.VIDEO_ON_DEVICE, MediaPreviewPolicy.classifyFileRoute("clip.mp4"))
        assertEquals(E4PreviewRoute.VIDEO_ON_DEVICE, MediaPreviewPolicy.classifyFileRoute("screen.webm"))
        assertEquals(E4PreviewRoute.ARCHIVE_SERVER_LIST, MediaPreviewPolicy.classifyFileRoute("build.tar.gz"))
        assertEquals(E4PreviewRoute.ARCHIVE_SERVER_LIST, MediaPreviewPolicy.classifyFileRoute("logs.TAR.XZ"))
        assertEquals(E4PreviewRoute.ARCHIVE_SERVER_LIST, MediaPreviewPolicy.classifyFileRoute("src.zip"))
        assertEquals(
            E4PreviewRoute.ARCHIVE_UNSUPPORTED_METADATA_ONLY,
            MediaPreviewPolicy.classifyFileRoute("packed.7z")
        )
        assertEquals(
            E4PreviewRoute.ARCHIVE_UNSUPPORTED_METADATA_ONLY,
            MediaPreviewPolicy.classifyFileRoute("legacy.rar")
        )
    }

    @Test
    fun `enforces 25mb media limit and handles pdf dimensions page clamping and duration formatting`() {
        val exactLimit = PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES
        assertNull(MediaPreviewPolicy.validateMediaSizeForDevicePreview("ok.pdf", exactLimit))
        assertNotNull(MediaPreviewPolicy.validateMediaSizeForDevicePreview("large.pdf", exactLimit + 1L))
        assertNotNull(MediaPreviewPolicy.validateMediaSizeForDevicePreview("empty.mp4", 0L))

        val dims = MediaPreviewPolicy.computePdfRenderDimensions(pageWidthPt = 2000, pageHeightPt = 4000)
        assertNotNull(dims)
        assertTrue((dims?.widthPx ?: 0) <= PreviewQuotaPolicy.PDF_RENDER_MAX_WIDTH_PX)
        assertTrue((dims?.heightPx ?: 0) <= PreviewQuotaPolicy.PDF_RENDER_MAX_HEIGHT_PX)
        assertNull(MediaPreviewPolicy.computePdfRenderDimensions(pageWidthPt = 0, pageHeightPt = 500))

        assertEquals(0, MediaPreviewPolicy.clampPageIndex(-3, 5))
        assertEquals(4, MediaPreviewPolicy.clampPageIndex(99, 5))
        assertEquals(2, MediaPreviewPolicy.clampPageIndex(2, 5))

        assertEquals("00:45", MediaPreviewPolicy.formatDurationMs(45_000L))
        assertEquals("03:05", MediaPreviewPolicy.formatDurationMs(185_000L))
        assertEquals("1:01:05", MediaPreviewPolicy.formatDurationMs(3_665_000L))

        assertTrue(MediaPreviewPolicy.mapPdfFailureReason(SecurityException("locked")).contains("kata sandi"))
        assertTrue(MediaPreviewPolicy.mapVideoFailureReason().contains("rusak"))
    }

    @Test
    fun `rejects media over 25mb without sftp transfer and degrades corrupt media without throwing`() = runTest {
        val fakeRepo = FakeMediaSshRepository(rootPath)
        fakeRepo.files["$rootPath/ok.pdf"] = "%PDF-1.4\ndummy".toByteArray()
        fakeRepo.files["$rootPath/bad.pdf"] = "corrupt".toByteArray()
        fakeRepo.files["$rootPath/bad.mp4"] = "badvideo".toByteArray()
        fakeRepo.execResult = SshResult.Success("""{"status":"OK","archiveFormat":"zip","entries":[]}""")

        val lruCache = ExportLruCache(tempDir.toFile(), dispatchers = testDispatchers)
        val scriptMgr = ServerExportScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { "print('stub')".toByteArray() }
        )

        val stubPdfRenderer = object : PdfPreviewRenderer(lruCache, testDispatchers) {
            override suspend fun renderPage(
                localPdfFile: File,
                remotePath: String,
                sizeBytes: Long,
                modifiedAtEpochSec: Long,
                requestedPageIndex: Int
            ): PdfPageRenderOutcome {
                if (remotePath.endsWith("bad.pdf")) {
                    return PdfPageRenderOutcome.Failed("Berkas PDF rusak.")
                }
                val img = File(tempDir.toFile(), "page_$requestedPageIndex.jpg").apply { writeBytes(byteArrayOf(1, 2)) }
                return PdfPageRenderOutcome.Ready(img, pageIndex = requestedPageIndex, pageCount = 4)
            }
        }
        val stubVideoExtractor = object : VideoMetadataExtractor(lruCache, testDispatchers) {
            override suspend fun extract(
                localVideoFile: File,
                remotePath: String,
                sizeBytes: Long,
                modifiedAtEpochSec: Long
            ): VideoExtractOutcome {
                return VideoExtractOutcome.Failed(MediaPreviewPolicy.mapVideoFailureReason())
            }
        }

        val service = PreviewService(
            sshRepository = fakeRepo,
            scriptManager = scriptMgr,
            lruCache = lruCache,
            dispatchers = testDispatchers,
            pdfRenderer = stubPdfRenderer,
            videoExtractor = stubVideoExtractor
        )

        val hugePdf = buildEntry("huge.pdf", UploadFileCategory.DOCUMENT, PreviewQuotaPolicy.MAX_MEDIA_PREVIEW_BYTES + 10L)
        val hugeOutcome = service.loadPdfPage(hugePdf, rootPath, pageIndex = 0)
        assertTrue(hugeOutcome is PdfPreviewFetchOutcome.FallbackMetadata)
        assertTrue((hugeOutcome as PdfPreviewFetchOutcome.FallbackMetadata).isTooLarge)
        assertEquals(0, fakeRepo.browseOpens)

        val okPdfBytes = checkNotNull(fakeRepo.files["$rootPath/ok.pdf"])
        val okPdf = buildEntry("ok.pdf", UploadFileCategory.DOCUMENT, okPdfBytes.size.toLong())
        val okPage = service.loadPdfPage(okPdf, rootPath, pageIndex = 0)
        assertTrue(okPage is PdfPreviewFetchOutcome.Ready)
        assertEquals(4, (okPage as PdfPreviewFetchOutcome.Ready).pageCount)
        assertEquals(1, fakeRepo.browseOpens)

        // Halaman ke-2 memakai salinan PDF yang sudah ada di ExportLruCache tanpa unduhan SFTP ulang.
        val page2 = service.loadPdfPage(okPdf, rootPath, pageIndex = 1)
        assertTrue(page2 is PdfPreviewFetchOutcome.Ready)
        assertEquals(1, (page2 as PdfPreviewFetchOutcome.Ready).pageIndex)
        assertEquals(1, fakeRepo.browseOpens)

        val badPdfBytes = checkNotNull(fakeRepo.files["$rootPath/bad.pdf"])
        val badPdf = buildEntry("bad.pdf", UploadFileCategory.DOCUMENT, badPdfBytes.size.toLong())
        val badPdfOutcome = service.loadPdfPage(badPdf, rootPath, pageIndex = 0)
        assertTrue(badPdfOutcome is PdfPreviewFetchOutcome.FallbackMetadata)
        assertTrue((badPdfOutcome as PdfPreviewFetchOutcome.FallbackMetadata).isError)

        val badVideoBytes = checkNotNull(fakeRepo.files["$rootPath/bad.mp4"])
        val badVideo = buildEntry("bad.mp4", UploadFileCategory.VIDEO, badVideoBytes.size.toLong())
        val badVideoOutcome = service.loadVideoPreview(badVideo, rootPath)
        assertTrue(badVideoOutcome is VideoPreviewFetchOutcome.FallbackMetadata)
        assertTrue((badVideoOutcome as VideoPreviewFetchOutcome.FallbackMetadata).isError)

        val unsupported7z = buildEntry("packed.7z", UploadFileCategory.ARCHIVE, 512L)
        val sevenZOutcome = service.loadArchiveList(unsupported7z, rootPath)
        assertTrue(sevenZOutcome is ArchivePreviewFetchOutcome.FallbackMetadata)
        assertTrue((sevenZOutcome as ArchivePreviewFetchOutcome.FallbackMetadata).isUnsupported)
    }

    private fun buildEntry(name: String, category: UploadFileCategory, sizeBytes: Long): OutboxEntry {
        return OutboxEntry(
            id = "$rootPath/$name",
            rawName = name,
            displayName = name,
            remotePath = "$rootPath/$name",
            relativePath = name,
            agentSession = "sloth",
            entryType = OutboxEntryType.FILE,
            category = category,
            typeFilter = OutboxTypeFilter.ALL,
            sizeBytes = sizeBytes,
            modifiedAtEpochSec = 1_700_000_000L
        )
    }

    private class FakeMediaSshRepository(
        private val rootPath: String
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("u@127.0.0.1:22", 10L))

        val files = HashMap<String, ByteArray>()
        var browseOpens: Int = 0
        var execResult: SshResult<String> = SshResult.Success("""{"status":"OK"}""")

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> = execResult

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
            browseOpens += 1
            return SshResult.Success(
                object : SftpBrowseChannel {
                    override suspend fun canonicalize(remotePath: String): SshResult<String> = SshResult.Success(remotePath)

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        val dirs = setOf("/home/ubuntu", "/home/ubuntu/roxterm-outbox", rootPath)
                        if (remotePath in dirs) {
                            return SshResult.Success(RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 100L))
                        }
                        val data = files[remotePath] ?: return SshResult.Success(null)
                        return SshResult.Success(RemoteStatInfo(RemoteFileType.REGULAR, data.size.toLong(), 100L))
                    }

                    override suspend fun mkdirWithPermissions(remotePath: String, permissionsMode: Int) =
                        SshResult.Success(Unit)

                    override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> =
                        SshResult.Success(emptyList())

                    override suspend fun readFileSlice(
                        remotePath: String,
                        offsetBytes: Long,
                        maxBytes: Int
                    ): SshResult<ByteArray> {
                        val data = files[remotePath] ?: return SshResult.Failure.CommandRejected("missing")
                        return SshResult.Success(data.copyOfRange(0, minOf(data.size, maxBytes)))
                    }

                    override fun close() = Unit
                }
            )
        }
    }
}
