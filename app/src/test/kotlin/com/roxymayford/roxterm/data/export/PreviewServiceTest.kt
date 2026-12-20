package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.OutboxEntry
import com.roxymayford.roxterm.domain.model.OutboxEntryType
import com.roxymayford.roxterm.domain.model.OutboxTypeFilter
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.RemoteDirEntry
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpBrowseChannel
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class PreviewServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    private val rootPath = "/home/ubuntu/roxterm-outbox/sloth"

    private fun resolveScriptFile(relativeFromRepoRoot: String): File {
        val candidates = listOf(
            File(relativeFromRepoRoot),
            File("../$relativeFromRepoRoot"),
            File("app/$relativeFromRepoRoot")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("File tidak ditemukan dari kandidat mana pun: $relativeFromRepoRoot")
    }

    @Test
    fun `server script copy in apk assets matches repository script byte for byte`() {
        val repoScript = resolveScriptFile("scripts/server/roxterm-export.py")
        val assetScript = resolveScriptFile("app/src/main/assets/server/roxterm-export.py")
        assertArrayEquals(repoScript.readBytes(), assetScript.readBytes())
    }

    @Test
    fun `loads paginated 64kb text preview and rejects binary files`() = runTest {
        val fakeRepo = FakePreviewSshRepository(rootPath = rootPath)
        val textContent = ("0123456789ABCDEF".repeat(4500)).toByteArray(Charsets.UTF_8)
        fakeRepo.regularFiles["$rootPath/build.log"] = textContent
        fakeRepo.regularFiles["$rootPath/bin.dat"] = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x00, 0x01)

        val lruCache = ExportLruCache(tempDir.toFile(), dispatchers = testDispatchers)
        val scriptMgr = ServerExportScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { "print('stub')".toByteArray() }
        )
        val service = PreviewService(fakeRepo, scriptMgr, lruCache, testDispatchers)

        val logEntry = buildEntry("build.log", UploadFileCategory.DOCUMENT, textContent.size.toLong())
        val first = service.loadTextChunk(logEntry, rootPath, offsetBytes = 0L)
        assertTrue(first is TextPreviewFetchOutcome.Ready)
        val chunk1 = (first as TextPreviewFetchOutcome.Ready).chunk
        assertEquals(65_536L, chunk1.nextOffsetBytes)
        assertTrue(chunk1.hasMore)

        val second = service.loadTextChunk(logEntry, rootPath, offsetBytes = chunk1.nextOffsetBytes)
        assertTrue(second is TextPreviewFetchOutcome.Ready)
        val chunk2 = (second as TextPreviewFetchOutcome.Ready).chunk
        assertEquals(textContent.size.toLong(), chunk2.nextOffsetBytes)
        assertFalse(chunk2.hasMore)

        val binEntry = buildEntry("bin.dat", UploadFileCategory.DOCUMENT, 6L)
        val binOutcome = service.loadTextChunk(binEntry, rootPath, offsetBytes = 0L)
        assertTrue(binOutcome is TextPreviewFetchOutcome.Binary)
    }

    @Test
    fun `auto installs script retries BUSY twice caches thumb and falls back on TOO_LARGE`() = runTest {
        val scriptPayload = "print('v1')".toByteArray(Charsets.UTF_8)
        val fakeRepo = FakePreviewSshRepository(rootPath = rootPath)
        val thumbRemote = "/home/ubuntu/.cache/roxterm/export/thumbs/sample.webp"
        val thumbBytes = "RIFFWEBPTHUMB".toByteArray(Charsets.UTF_8)
        fakeRepo.regularFiles["$rootPath/chart.png"] = ByteArray(1024) { 9 }
        fakeRepo.regularFiles["$rootPath/huge.png"] = ByteArray(1024) { 7 }
        fakeRepo.regularFiles[thumbRemote] = thumbBytes

        val thumbResponses = ArrayDeque(
            listOf(
                """{"status":"BUSY","message":"sedang memproses"}""",
                """{"status":"OK","thumbPath":"$thumbRemote","mime":"image/webp","origWidth":1600,"origHeight":1200,"freeBytes":10737418240}""",
                """{"status":"TOO_LARGE","message":"Gambar melebihi 40 MP","freeBytes":10737418240}"""
            )
        )
        fakeRepo.execResponder = { cmd ->
            if (cmd.contains(" version ")) {
                SshResult.Success("""{"status":"OK","version":"0.9.0","sha256":"outdated"}""")
            } else {
                val payload = thumbResponses.removeFirstOrNull()
                    ?: """{"status":"ERROR","message":"Antrean test kosong"}"""
                SshResult.Success(payload)
            }
        }

        val lruCache = ExportLruCache(tempDir.toFile(), dispatchers = testDispatchers)
        val scriptMgr = ServerExportScriptManager(
            sshRepository = fakeRepo,
            dispatchers = testDispatchers,
            scriptBytesProvider = { scriptPayload }
        )
        val service = PreviewService(fakeRepo, scriptMgr, lruCache, testDispatchers)

        val chartEntry = buildEntry("chart.png", UploadFileCategory.IMAGE, 1024L, modifiedAt = 100L)
        val thumbRes = service.loadImageThumbnail(chartEntry, rootPath)
        assertTrue(thumbRes is ImagePreviewFetchOutcome.Ready)
        val ready = thumbRes as ImagePreviewFetchOutcome.Ready
        assertEquals(1600, ready.origWidth)
        assertEquals(1200, ready.origHeight)
        assertArrayEquals(thumbBytes, ready.localFile.readBytes())
        assertTrue(fakeRepo.scriptInstalled)
        assertEquals(SftpTransferChannel.DEFAULT_DIR_PERMISSIONS, fakeRepo.installedFileMode)

        // Permintaan kedua harus membaca langsung dari cache HP tanpa eksekusi SSH baru.
        val execCountBeforeCacheHit = fakeRepo.execCount
        val cachedHit = service.loadImageThumbnail(chartEntry, rootPath)
        assertTrue(cachedHit is ImagePreviewFetchOutcome.Ready)
        assertEquals(execCountBeforeCacheHit, fakeRepo.execCount)

        // Gambar > 40 MP -> FallbackMetadata isTooLarge=true.
        val hugeEntry = buildEntry("huge.png", UploadFileCategory.IMAGE, 1024L, modifiedAt = 200L)
        val tooLargeRes = service.loadImageThumbnail(hugeEntry, rootPath)
        assertTrue(tooLargeRes is ImagePreviewFetchOutcome.FallbackMetadata)
        assertTrue((tooLargeRes as ImagePreviewFetchOutcome.FallbackMetadata).isTooLarge)

        // Gambar > 20 MB -> langsung ditolak di klien tanpa memanggil server.
        val execBeforeOver20Mb = fakeRepo.execCount
        val giantEntry = buildEntry("giant.png", UploadFileCategory.IMAGE, 25L * 1024L * 1024L)
        val giantOutcome = service.loadImageThumbnail(giantEntry, rootPath)
        assertTrue(giantOutcome is ImagePreviewFetchOutcome.FallbackMetadata)
        assertTrue((giantOutcome as ImagePreviewFetchOutcome.FallbackMetadata).isTooLarge)
        assertEquals(execBeforeOver20Mb, fakeRepo.execCount)
    }

    private fun buildEntry(
        name: String,
        category: UploadFileCategory,
        sizeBytes: Long,
        modifiedAt: Long = 1_700_000_000L
    ): OutboxEntry {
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
            modifiedAtEpochSec = modifiedAt
        )
    }

    private class FakePreviewSshRepository(
        private val rootPath: String
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("u@127.0.0.1:22", 10L))

        val regularFiles = HashMap<String, ByteArray>()
        var execCount: Int = 0
        var scriptInstalled: Boolean = false
        var installedFileMode: Int = 0
        var execResponder: (String) -> SshResult<String> = {
            SshResult.Success("""{"status":"ERROR"}""")
        }

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            execCount += 1
            return execResponder(command)
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openBrowseSftpChannel(): SshResult<SftpBrowseChannel> {
            return SshResult.Success(
                object : SftpBrowseChannel {
                    override suspend fun canonicalize(remotePath: String): SshResult<String> {
                        return if (remotePath == ".") SshResult.Success("/home/ubuntu") else SshResult.Success(remotePath)
                    }

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        val dirs = setOf(
                            "/home/ubuntu",
                            "/home/ubuntu/roxterm-outbox",
                            rootPath,
                            "/home/ubuntu/.cache",
                            "/home/ubuntu/.cache/roxterm",
                            "/home/ubuntu/.cache/roxterm/export",
                            "/home/ubuntu/.cache/roxterm/export/thumbs"
                        )
                        if (remotePath in dirs) {
                            return SshResult.Success(RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 100L))
                        }
                        val data = regularFiles[remotePath] ?: return SshResult.Success(null)
                        return SshResult.Success(RemoteStatInfo(RemoteFileType.REGULAR, data.size.toLong(), 100L))
                    }

                    override suspend fun mkdirWithPermissions(
                        remotePath: String,
                        permissionsMode: Int
                    ): SshResult<Unit> = SshResult.Success(Unit)

                    override suspend fun listDirectory(remotePath: String): SshResult<List<RemoteDirEntry>> {
                        return SshResult.Success(emptyList())
                    }

                    override suspend fun readFileSlice(
                        remotePath: String,
                        offsetBytes: Long,
                        maxBytes: Int
                    ): SshResult<ByteArray> {
                        val bytes = regularFiles[remotePath]
                            ?: return SshResult.Failure.CommandRejected("missing")
                        val start = offsetBytes.toInt().coerceAtMost(bytes.size)
                        val end = (start + maxBytes).coerceAtMost(bytes.size)
                        return SshResult.Success(bytes.copyOfRange(start, end))
                    }

                    override suspend fun writeScriptFileWithPermissions(
                        remoteDirChain: List<String>,
                        remoteFilePath: String,
                        contentBytes: ByteArray,
                        dirPermissions: Int,
                        filePermissions: Int
                    ): SshResult<Unit> {
                        scriptInstalled = true
                        installedFileMode = filePermissions
                        regularFiles[remoteFilePath] = contentBytes
                        return SshResult.Success(Unit)
                    }

                    override fun close() = Unit
                }
            )
        }
    }
}
