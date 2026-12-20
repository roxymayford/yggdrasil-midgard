package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.ssh.SshConnectionManager
import com.roxymayford.roxterm.domain.model.DownloadErrorCode
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.DownloadVerificationStatus
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.OutboxRootKind
import com.roxymayford.roxterm.domain.model.SingleDownloadOutcome
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * Integration test nyata melawan daemon OpenSSH (`sshd`) + SFTP di GitHub Actions
 * (hanya berjalan bila env `ROXTERM_SSHD_PORT` disetel agar unit test lokal cepat tetap bersih).
 */
@EnabledIfEnvironmentVariable(named = "ROXTERM_SSHD_PORT", matches = "\\d+")
class OutboxSshdIntegrationTest {

    @TempDir
    lateinit var tempDir: Path

    private val realDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.IO
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val main: CoroutineDispatcher = Dispatchers.IO
    }

    @Test
    fun `browses, resumes partial sftp download, verifies sha256sum, and blocks symlinks against real sshd`() = runBlocking {
        val sshManager = connectRealSshd()
        try {
            // 2. OutboxBrowser melawan server SFTP nyata: listing sloth/, memblokir symlink, sanitasi nama.
            val browser = OutboxBrowser(sshRepository = sshManager, dispatchers = realDispatchers)
            val listRes = browser.listDirectoryPage(
                OutboxBrowseRequest(
                    rootKind = OutboxRootKind.AGENT_OUTBOX,
                    agentSession = "sloth"
                )
            )
            assertTrue(listRes is SshResult.Success) { "Expected browse success, got $listRes" }
            val page = (listRes as SshResult.Success).data
            assertTrue(page.blockedSymlinkCount >= 2)
            assertTrue(page.entries.any { it.rawName == "report.pdf" && it.isRegularFile })
            assertTrue(page.entries.any { it.hasHostileDisplayName && !it.displayName.contains('\n') })

            val escapeAttempt = browser.listDirectoryPage(
                OutboxBrowseRequest(
                    rootKind = OutboxRootKind.AGENT_OUTBOX,
                    agentSession = "sloth",
                    currentPath = "${page.rootPath}/escape_dir"
                )
            )
            assertTrue(escapeAttempt is SshResult.Failure.CommandRejected)

            val downloadsDir = tempDir.resolve("Downloads").toFile()
            val stagingDir = tempDir.resolve("staging").toFile().apply { mkdirs() }
            val runner = SingleDownloadRunner(
                sshRepository = sshManager,
                fileSaver = FileSaver(DirectoryDownloadsBackend(downloadsDir), realDispatchers),
                serverHashClient = ServerExportHashClient(sshManager),
                dispatchers = realDispatchers
            )

            // 3. Unduhan penuh 512 KB (>16 chunk SFTP) + verifikasi sha256sum server nyata.
            val reportEntry = page.entries.first { it.rawName == "report.pdf" }
            val fullTask = DownloadTaskItem(
                taskId = "sshd-full",
                remotePath = reportEntry.remotePath,
                allowedRootPath = page.rootPath,
                relativePath = reportEntry.relativePath,
                agentSession = "sloth",
                originalRawName = reportEntry.rawName,
                sanitizedFileName = "report.pdf",
                localPartPath = File(stagingDir, "sshd-full.part").absolutePath,
                mimeType = "application/pdf",
                category = UploadFileCategory.DOCUMENT,
                totalBytes = reportEntry.sizeBytes,
                remoteModifiedAtEpochSec = reportEntry.modifiedAtEpochSec
            )
            val fullOutcome = runner.downloadSingleFile(
                task = fullTask,
                verifySha256 = true,
                savePerAgentSubfolder = true,
                onItemUpdated = {}
            )
            assertTrue(fullOutcome is SingleDownloadOutcome.Saved) { "Full download failed: $fullOutcome" }
            val savedFull = (fullOutcome as SingleDownloadOutcome.Saved).item
            assertEquals(DownloadState.SAVED, savedFull.state)
            assertEquals(DownloadVerificationStatus.VERIFIED, savedFull.verificationStatus)
            val downloadedFullBytes = File(downloadsDir, "Download/roxterm/sloth/report.pdf").readBytes()
            assertEquals(reportEntry.sizeBytes.toInt(), downloadedFullBytes.size)

            // 4. Resume offset .part dari 128 KB + cek kecocokan byte penuh serta resolusi bentrok (1).
            val resumePartFile = File(stagingDir, "sshd-resume.part").apply {
                writeBytes(downloadedFullBytes.copyOfRange(0, 128 * 1024))
            }
            val resumeOutcome = runner.downloadSingleFile(
                task = fullTask.copy(
                    taskId = "sshd-resume",
                    localPartPath = resumePartFile.absolutePath
                ),
                verifySha256 = true,
                savePerAgentSubfolder = true,
                onItemUpdated = {}
            )
            assertTrue(resumeOutcome is SingleDownloadOutcome.Saved) { "Resume download failed: $resumeOutcome" }
            val savedResumed = (resumeOutcome as SingleDownloadOutcome.Saved).item
            assertEquals("report (1).pdf", savedResumed.savedDisplayName)
            assertArrayEquals(
                downloadedFullBytes,
                File(downloadsDir, "Download/roxterm/sloth/report (1).pdf").readBytes()
            )

            // 5. File bermusuhan (\u202E & \n) terunduh aman, sha256sum server (dengan awalan '\' GNU) cocok.
            val hostileEntry = page.entries.first { it.hasHostileDisplayName }
            val hostileOutcome = runner.downloadSingleFile(
                task = DownloadTaskItem(
                    taskId = "sshd-hostile",
                    remotePath = hostileEntry.remotePath,
                    allowedRootPath = page.rootPath,
                    relativePath = hostileEntry.relativePath,
                    agentSession = "sloth",
                    originalRawName = hostileEntry.rawName,
                    sanitizedFileName = "hostile_name.txt",
                    localPartPath = File(stagingDir, "sshd-hostile.part").absolutePath,
                    mimeType = "text/plain",
                    category = UploadFileCategory.DOCUMENT,
                    totalBytes = hostileEntry.sizeBytes,
                    remoteModifiedAtEpochSec = hostileEntry.modifiedAtEpochSec
                ),
                verifySha256 = true,
                savePerAgentSubfolder = true,
                onItemUpdated = {}
            )
            assertTrue(hostileOutcome is SingleDownloadOutcome.Saved) { "Hostile file download failed: $hostileOutcome" }
            val savedHostile = (hostileOutcome as SingleDownloadOutcome.Saved).item
            assertFalse(savedHostile.savedDisplayName.contains('\u202E'))
            assertFalse(savedHostile.savedDisplayName.contains('\n'))

            // 6. Penolakan symlink escape_passwd -> SYMLINK_BLOCKED tanpa membocorkan /etc/passwd.
            val symlinkOutcome = runner.downloadSingleFile(
                task = fullTask.copy(
                    taskId = "sshd-symlink",
                    remotePath = "${page.rootPath}/escape_passwd",
                    relativePath = "escape_passwd",
                    originalRawName = "escape_passwd",
                    sanitizedFileName = "escape_passwd",
                    localPartPath = File(stagingDir, "sshd-symlink.part").absolutePath,
                    totalBytes = 1024L,
                    remoteModifiedAtEpochSec = 0L
                ),
                verifySha256 = true,
                savePerAgentSubfolder = true,
                onItemUpdated = {}
            )
            assertTrue(symlinkOutcome is SingleDownloadOutcome.Failed)
            assertEquals(
                DownloadErrorCode.SYMLINK_BLOCKED,
                (symlinkOutcome as SingleDownloadOutcome.Failed).item.errorCode
            )

            // 7. Deteksi HASH_MISMATCH nyata terhadap sha256sum server saat .part rusak korup.
            val corruptPart = File(stagingDir, "sshd-corrupt.part").apply {
                val tampered = downloadedFullBytes.copyOf()
                tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()
                writeBytes(tampered)
            }
            val mismatchOutcome = runner.downloadSingleFile(
                task = fullTask.copy(
                    taskId = "sshd-corrupt",
                    localPartPath = corruptPart.absolutePath
                ),
                verifySha256 = true,
                savePerAgentSubfolder = true,
                onItemUpdated = {}
            )
            assertTrue(mismatchOutcome is SingleDownloadOutcome.Failed)
            assertEquals(
                DownloadErrorCode.HASH_MISMATCH,
                (mismatchOutcome as SingleDownloadOutcome.Failed).item.errorCode
            )
            assertFalse(corruptPart.exists())
        } finally {
            sshManager.disconnect()
        }
    }

    @Test
    fun `previews 64kb text, auto-installs python helper 700, thumbnails real image, and rejects bombs over sshd`() =
        runBlocking {
            val sshManager = connectRealSshd()
            try {
                val browser = OutboxBrowser(sshRepository = sshManager, dispatchers = realDispatchers)
                val pageRes = browser.listDirectoryPage(
                    OutboxBrowseRequest(
                        rootKind = OutboxRootKind.AGENT_OUTBOX,
                        agentSession = "sloth"
                    )
                )
                assertTrue(pageRes is SshResult.Success) { "Expected browse success, got $pageRes" }
                val page = (pageRes as SshResult.Success).data

                val scriptFile = listOf(
                    File("src/main/assets/server/roxterm-export.py"),
                    File("app/src/main/assets/server/roxterm-export.py")
                ).first { it.exists() }
                val scriptManager = ServerExportScriptManager(
                    sshRepository = sshManager,
                    dispatchers = realDispatchers,
                    scriptBytesProvider = { scriptFile.readBytes() }
                )
                val lruCache = ExportLruCache(
                    cacheRootDir = tempDir.resolve("preview_cache").toFile(),
                    dispatchers = realDispatchers
                )
                val previewService = PreviewService(
                    sshRepository = sshManager,
                    scriptManager = scriptManager,
                    lruCache = lruCache,
                    dispatchers = realDispatchers
                )

                // 1. Pratinjau teks > 64 KB + Muat lagi + penolakan biner PDF.
                val textEntry = requireNotNull(page.entries.find { it.rawName == "long_notes.txt" }) {
                    "Missing long_notes.txt in ${page.entries.map { it.rawName }}"
                }
                val chunk1Res = previewService.loadTextChunk(textEntry, page.rootPath, offsetBytes = 0L)
                assertTrue(chunk1Res is TextPreviewFetchOutcome.Ready) { "Chunk 1 failed: $chunk1Res" }
                val chunk1 = (chunk1Res as TextPreviewFetchOutcome.Ready).chunk
                assertTrue(chunk1.hasMore)
                assertTrue(chunk1.nextOffsetBytes <= 65_536L)

                val chunk2Res = previewService.loadTextChunk(
                    textEntry,
                    page.rootPath,
                    offsetBytes = chunk1.nextOffsetBytes
                )
                assertTrue(chunk2Res is TextPreviewFetchOutcome.Ready) { "Chunk 2 failed: $chunk2Res" }
                val chunk2 = (chunk2Res as TextPreviewFetchOutcome.Ready).chunk
                assertFalse(chunk2.hasMore)
                assertEquals(textEntry.sizeBytes, chunk2.nextOffsetBytes)

                val pdfEntry = requireNotNull(page.entries.find { it.rawName == "report.pdf" })
                val pdfPreview = previewService.loadTextChunk(pdfEntry, page.rootPath, offsetBytes = 0L)
                assertTrue(pdfPreview is TextPreviewFetchOutcome.Binary)

                // 2. Auto-install roxterm-export.py (chmod 700) + thumbnail gambar nyata via Pillow server.
                val chartEntry = requireNotNull(page.entries.find { it.rawName == "chart.png" }) {
                    "Missing chart.png in ${page.entries.map { it.rawName }}"
                }
                val thumbRes = previewService.loadImageThumbnail(chartEntry, page.rootPath)
                assertTrue(thumbRes is ImagePreviewFetchOutcome.Ready) { "Thumbnail failed: $thumbRes" }
                val thumbFile = (thumbRes as ImagePreviewFetchOutcome.Ready).localFile
                val headerBytes = thumbFile.readBytes()
                val isWebpOrJpeg = (
                    headerBytes.size >= 4 &&
                        headerBytes[0] == 'R'.code.toByte() &&
                        headerBytes[1] == 'I'.code.toByte()
                    ) || (
                    headerBytes.size >= 2 &&
                        headerBytes[0] == 0xFF.toByte() &&
                        headerBytes[1] == 0xD8.toByte()
                    )
                assertTrue(isWebpOrJpeg) { "Thumbnail header is neither WebP nor JPEG" }
                assertEquals(2400, thumbRes.origWidth)
                assertEquals(1800, thumbRes.origHeight)

                val permRes = sshManager.execCommand(
                    "stat -c '%a' \"\$HOME/.local/lib/roxterm/roxterm-export.py\"",
                    timeoutSeconds = 10L
                )
                assertTrue(permRes is SshResult.Success)
                assertEquals("700", (permRes as SshResult.Success).data.trim())

                // 3. Penolakan decompression bomb (> 40 MP), gambar rusak, dan symlink.
                val bombEntry = requireNotNull(page.entries.find { it.rawName == "bomb.png" }) {
                    "Missing bomb.png in ${page.entries.map { it.rawName }}"
                }
                val bombRes = previewService.loadImageThumbnail(bombEntry, page.rootPath)
                assertTrue(bombRes is ImagePreviewFetchOutcome.FallbackMetadata)
                assertTrue((bombRes as ImagePreviewFetchOutcome.FallbackMetadata).isTooLarge)

                val brokenEntry = requireNotNull(page.entries.find { it.rawName == "broken.jpg" }) {
                    "Missing broken.jpg in ${page.entries.map { it.rawName }}"
                }
                val brokenRes = previewService.loadImageThumbnail(brokenEntry, page.rootPath)
                assertTrue(brokenRes is ImagePreviewFetchOutcome.FallbackMetadata)
                assertTrue((brokenRes as ImagePreviewFetchOutcome.FallbackMetadata).isError)

                val symlinkRes = previewService.loadTextChunk(
                    textEntry.copy(
                        rawName = "escape_passwd",
                        displayName = "escape_passwd",
                        remotePath = "${page.rootPath}/escape_passwd",
                        relativePath = "escape_passwd"
                    ),
                    page.rootPath,
                    offsetBytes = 0L
                )
                assertTrue(symlinkRes is TextPreviewFetchOutcome.Failed)

                // 4. Tahap E4: archive-list (caps 500 baris), deteksi zip bomb, 7z unsupported,
                //    guard > 25 MB untuk media, & streaming readFileToLocalFile <= 25 MB.
                val manyZip = requireNotNull(page.entries.find { it.rawName == "many_entries.zip" }) {
                    "Missing many_entries.zip in ${page.entries.map { it.rawName }}"
                }
                val manyOutcome = previewService.loadArchiveList(manyZip, page.rootPath)
                assertTrue(manyOutcome is ArchivePreviewFetchOutcome.Ready) { "many_entries failed: $manyOutcome" }
                val manySummary = (manyOutcome as ArchivePreviewFetchOutcome.Ready).summary
                assertEquals("zip", manySummary.archiveFormat)
                assertEquals(500, manySummary.entries.size)
                assertEquals(620, manySummary.totalEntries)
                assertTrue(manySummary.truncated)

                val bombZip = requireNotNull(page.entries.find { it.rawName == "zip_bomb.zip" }) {
                    "Missing zip_bomb.zip in ${page.entries.map { it.rawName }}"
                }
                val bombArchiveOutcome = previewService.loadArchiveList(bombZip, page.rootPath)
                assertTrue(bombArchiveOutcome is ArchivePreviewFetchOutcome.FallbackMetadata)
                assertTrue((bombArchiveOutcome as ArchivePreviewFetchOutcome.FallbackMetadata).isZipBomb)

                val sevenZEntry = requireNotNull(page.entries.find { it.rawName == "archive.7z" })
                val sevenZOutcome = previewService.loadArchiveList(sevenZEntry, page.rootPath)
                assertTrue(sevenZOutcome is ArchivePreviewFetchOutcome.FallbackMetadata)
                assertTrue((sevenZOutcome as ArchivePreviewFetchOutcome.FallbackMetadata).isUnsupported)

                val oversizeMp4 = requireNotNull(page.entries.find { it.rawName == "oversize_media.mp4" })
                val oversizeVideoOutcome = previewService.loadVideoPreview(oversizeMp4, page.rootPath)
                assertTrue(oversizeVideoOutcome is VideoPreviewFetchOutcome.FallbackMetadata)
                assertTrue((oversizeVideoOutcome as VideoPreviewFetchOutcome.FallbackMetadata).isTooLarge)

                val streamedDest = tempDir.resolve("streamed_sample.zip").toFile()
                val browseChRes = sshManager.openBrowseSftpChannel()
                assertTrue(browseChRes is SshResult.Success)
                (browseChRes as SshResult.Success).data.use { ch ->
                    val dlRes = ch.readFileToLocalFile(manyZip.remotePath, streamedDest, 25L * 1024L * 1024L)
                    assertTrue(dlRes is SshResult.Success)
                    assertEquals(manyZip.sizeBytes, streamedDest.length())
                }

                // 5. Tahap E5: ekspansi rekursif folder ke subfolder Download/roxterm/<agent>/<folder>/,
                //    opsi server zip ZIP_STORED + penghapusan otomatis temp zip sesudah unduhan.
                val folderEntry = requireNotNull(page.entries.find { it.rawName == "project_pack" && it.isDirectory }) {
                    "Missing project_pack dir in ${page.entries.map { it.rawName }}"
                }
                val collector = RecursiveFolderCollector(sshManager, realDispatchers)
                val expansion = collector.expandSelection(
                    selectedEntries = listOf(folderEntry),
                    allowedRootPath = page.rootPath,
                    showHiddenFiles = false
                )
                assertTrue(expansion is FolderExpansionOutcome.Ready) { "Expansion failed: $expansion" }
                val readyBatch = expansion as FolderExpansionOutcome.Ready
                assertEquals(2, readyBatch.files.size)
                assertEquals(1, readyBatch.skippedSymlinks)

                val e5Downloads = tempDir.resolve("E5Downloads").toFile()
                val e5Staging = tempDir.resolve("E5Staging").toFile().apply { mkdirs() }
                val e5Runner = SingleDownloadRunner(
                    sshRepository = sshManager,
                    fileSaver = FileSaver(DirectoryDownloadsBackend(e5Downloads), realDispatchers),
                    serverHashClient = ServerExportHashClient(sshManager),
                    dispatchers = realDispatchers
                )
                val nestedFile = requireNotNull(readyBatch.files.find { it.rawName == "notes.txt" })
                val recOutcome = e5Runner.downloadSingleFile(
                    task = DownloadTaskItem(
                        taskId = "e5-rec-1",
                        batchId = "e5-rec-batch",
                        remotePath = nestedFile.remotePath,
                        allowedRootPath = page.rootPath,
                        relativePath = nestedFile.relativePath,
                        agentSession = "sloth",
                        originalRawName = nestedFile.rawName,
                        sanitizedFileName = nestedFile.rawName,
                        localPartPath = File(e5Staging, "rec.part").absolutePath,
                        mimeType = "text/plain",
                        category = UploadFileCategory.DOCUMENT,
                        totalBytes = nestedFile.sizeBytes,
                        remoteModifiedAtEpochSec = nestedFile.modifiedAtEpochSec
                    ),
                    verifySha256 = true,
                    savePerAgentSubfolder = true,
                    onItemUpdated = {}
                )
                assertTrue(recOutcome is SingleDownloadOutcome.Saved) { "Recursive download failed: $recOutcome" }
                assertTrue(File(e5Downloads, "Download/roxterm/sloth/project_pack/nested/notes.txt").isFile)

                val zipRespRes = scriptManager.requestFolderZip(
                    allowedRootPath = page.rootPath,
                    remoteDirPath = folderEntry.remotePath,
                    includeHidden = false
                )
                assertTrue(zipRespRes is SshResult.Success) { "Server zip failed: $zipRespRes" }
                val zipResp = (zipRespRes as SshResult.Success).data
                assertEquals("OK", zipResp.status)
                assertEquals(2, zipResp.fileCount)
                assertTrue(zipResp.zipPath.contains("/.cache/roxterm-export/zips/"))

                val zipAllowedRoot = zipResp.zipPath.substringBeforeLast('/')
                val zipDlOutcome = e5Runner.downloadSingleFile(
                    task = DownloadTaskItem(
                        taskId = "e5-zip-1",
                        batchId = "e5-zip-batch",
                        remotePath = zipResp.zipPath,
                        allowedRootPath = zipAllowedRoot,
                        relativePath = "project_pack.zip",
                        agentSession = "sloth",
                        originalRawName = "project_pack.zip",
                        sanitizedFileName = "project_pack.zip",
                        localPartPath = File(e5Staging, "zip.part").absolutePath,
                        mimeType = "application/zip",
                        category = UploadFileCategory.ARCHIVE,
                        totalBytes = zipResp.zipBytes,
                        remoteModifiedAtEpochSec = 0L,
                        deleteRemoteAfterDownload = true
                    ),
                    verifySha256 = true,
                    savePerAgentSubfolder = true,
                    onItemUpdated = {}
                )
                assertTrue(zipDlOutcome is SingleDownloadOutcome.Saved) { "Zip download failed: $zipDlOutcome" }
                assertTrue(File(e5Downloads, "Download/roxterm/sloth/project_pack.zip").isFile)

                val cleanupRes = scriptManager.cleanupTempZip(zipResp.zipPath)
                assertTrue(cleanupRes is SshResult.Success)
                assertTrue((cleanupRes as SshResult.Success).data.deleted)

                val existsCheck = sshManager.execCommand(
                    "test ! -e '${zipResp.zipPath.replace("'", "")}' && echo CLEAN_OK",
                    timeoutSeconds = 10L
                )
                assertTrue(existsCheck is SshResult.Success)
                assertTrue((existsCheck as SshResult.Success).data.contains("CLEAN_OK"))

                // E6: Cek sisa ruang disk server via OutboxBrowser dan sinkronisasi penghapusan file lokal.
                val freeDiskRes = browser.checkServerFreeDiskBytes()
                assertTrue(freeDiskRes is SshResult.Success) { "Server df check failed: $freeDiskRes" }
                assertTrue((freeDiskRes as SshResult.Success).data > 0L)

                val savedZipLocal = File(e5Downloads, "Download/roxterm/sloth/project_pack.zip")
                val e5Saver = FileSaver(DirectoryDownloadsBackend(e5Downloads), realDispatchers)
                assertTrue(e5Saver.isSavedFileAccessible(savedZipLocal.toURI().toString()))
                assertTrue(savedZipLocal.delete())
                assertFalse(e5Saver.isSavedFileAccessible(savedZipLocal.toURI().toString()))

                // E7 (#3): Hapus 1 berkas reguler Outbox di server melalui SFTP aman + tolak ReadOnly/symlink.
                val seedCmd = "printf 'delete-me-e7\\n' > ~/roxterm-outbox/sloth/delete_me_e7.txt"
                assertTrue(sshManager.execCommand(seedCmd, timeoutSeconds = 10L) is SshResult.Success)
                val refreshedPage = (browser.listDirectoryPage(
                    OutboxBrowseRequest(rootKind = OutboxRootKind.AGENT_OUTBOX, agentSession = "sloth")
                ) as SshResult.Success).data
                val delTarget = requireNotNull(refreshedPage.entries.find { it.rawName == "delete_me_e7.txt" })

                assertTrue(browser.deleteOutboxFile(delTarget.copy(isReadOnly = true)) is SshResult.Failure.CommandRejected)
                val realDelRes = browser.deleteOutboxFile(delTarget)
                assertTrue(realDelRes is SshResult.Success) { "Real outbox delete failed: $realDelRes" }

                val verifyGone = sshManager.execCommand(
                    "test ! -e ~/roxterm-outbox/sloth/delete_me_e7.txt && echo GONE_OK",
                    timeoutSeconds = 10L
                )
                assertTrue(verifyGone is SshResult.Success)
                assertTrue((verifyGone as SshResult.Success).data.contains("GONE_OK"))
            } finally {
                sshManager.disconnect()
            }
        }

    private suspend fun connectRealSshd(): SshConnectionManager {
        val host = System.getenv("ROXTERM_SSHD_HOST") ?: "127.0.0.1"
        val port = System.getenv("ROXTERM_SSHD_PORT").toInt()
        val username = System.getenv("ROXTERM_SSHD_USER") ?: System.getProperty("user.name")
        val keyPath = System.getenv("ROXTERM_SSHD_KEY_PATH")
            ?: error("ROXTERM_SSHD_KEY_PATH is required when ROXTERM_SSHD_PORT is set")
        val privateKeyText = File(keyPath).readText(Charsets.UTF_8)

        val vault = InMemoryVaultRepository(privateKeyText)
        val profile = SshProfile(
            id = "ci-sshd",
            label = "CI OpenSSH",
            host = host,
            port = port,
            username = username,
            keyAlias = "ci_ed25519"
        )
        val sshManager = SshConnectionManager(vaultRepository = vault, dispatchers = realDispatchers)

        val firstConnect = sshManager.connect(profile)
        assertTrue(firstConnect is SshResult.Failure.HostKeyUntrusted)
        val untrusted = firstConnect as SshResult.Failure.HostKeyUntrusted
        assertEquals(host, untrusted.pendingPin.host)
        assertEquals(port, untrusted.pendingPin.port)
        vault.saveHostKeyPin(untrusted.pendingPin)

        val secondConnect = sshManager.connect(profile)
        assertTrue(secondConnect is SshResult.Success) { "Expected SSH connect success, got $secondConnect" }
        return sshManager
    }

    private class InMemoryVaultRepository(
        private val privateKeyText: String
    ) : VaultRepository {
        private var profile: SshProfile? = null
        private val pins = HashMap<Pair<String, Int>, HostKeyPin>()

        override suspend fun loadDefaultProfile(): SshProfile? = profile

        override suspend fun saveDefaultProfile(profile: SshProfile) {
            this.profile = profile
        }

        override suspend fun getKeyIdentity(alias: String): SshKeyIdentity? = null

        override suspend fun generateOrLoadEd25519Key(alias: String, comment: String): SshKeyIdentity {
            error("Not required in sshd integration test")
        }

        override suspend fun importPrivateKeyPem(
            alias: String,
            privateKeyText: String,
            passphrase: String?
        ): SshKeyIdentity {
            error("Not required in sshd integration test")
        }

        override suspend fun loadPrivateKeyText(alias: String): String = privateKeyText

        override suspend fun deleteKey(alias: String) = Unit

        override suspend fun getHostKeyPin(host: String, port: Int): HostKeyPin? = pins[host to port]

        override suspend fun saveHostKeyPin(pin: HostKeyPin) {
            pins[pin.host to pin.port] = pin
        }

        override suspend fun deleteHostKeyPin(host: String, port: Int) {
            pins.remove(host to port)
        }
    }
}
