package com.roxymayford.roxterm.data.export

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.DownloadQueueDataStore
import com.roxymayford.roxterm.data.local.ExportPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadPreferencesDataStore
import com.roxymayford.roxterm.data.local.UploadQueueDataStore
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.ConnectionTransport
import com.roxymayford.roxterm.data.upload.LocalFileStager
import com.roxymayford.roxterm.data.upload.ServerInboxClient
import com.roxymayford.roxterm.data.upload.SingleUploadRunner
import com.roxymayford.roxterm.data.upload.TmuxSender
import com.roxymayford.roxterm.data.upload.UploadQueueProcessor
import com.roxymayford.roxterm.data.upload.VideoInboxExtractor
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.SshKeyIdentity
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import com.roxymayford.roxterm.domain.repository.RemoteFileType
import com.roxymayford.roxterm.domain.repository.RemoteStatInfo
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class TransferQueueCoordinatorTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `serializes upload and download SFTP work on shared mutex, balances leases, and cleans temp server zip`() =
        runTest {
            val serverRoot = tempDir.resolve("server_home").toFile()
            val sharedSftp = FakeSharedSftpRepository(serverRoot)
            val zipPath = "/home/ubuntu/.cache/roxterm-export/zips/export_temp.zip"
            val zipBytes = "PK\u0003\u0004temp-zip-stored-payload".repeat(40).toByteArray()
            sharedSftp.dirs += setOf(
                "/home/ubuntu",
                "/home/ubuntu/roxterm-outbox",
                "/home/ubuntu/roxterm-outbox/sloth",
                "/home/ubuntu/.cache",
                "/home/ubuntu/.cache/roxterm-export",
                "/home/ubuntu/.cache/roxterm-export/zips"
            )
            sharedSftp.downloadFiles[zipPath] = zipBytes

            val uploadStagingDir = tempDir.resolve("up_staging").toFile().apply { mkdirs() }
            val uploadStage = File(uploadStagingDir, "up.txt").apply { writeText("upload-payload") }

            val dsScope = backgroundScope
            val uploadPrefs = UploadPreferencesDataStore(
                PreferenceDataStoreFactory.create(scope = dsScope) { tempDir.resolve("up_prefs.preferences_pb").toFile() },
                testDispatchers
            )
            val uploadQueue = UploadQueueDataStore(
                PreferenceDataStoreFactory.create(scope = dsScope) { tempDir.resolve("up_q.preferences_pb").toFile() },
                testDispatchers
            )
            val exportPrefs = ExportPreferencesDataStore(
                PreferenceDataStoreFactory.create(scope = dsScope) { tempDir.resolve("dl_prefs.preferences_pb").toFile() },
                testDispatchers
            )
            val downloadQueue = DownloadQueueDataStore(
                PreferenceDataStoreFactory.create(scope = dsScope) { tempDir.resolve("dl_q.preferences_pb").toFile() },
                testDispatchers
            )

            val vault = StubVaultRepository()
            val csm = ConnectionStateMachine(
                transport = object : ConnectionTransport {
                    override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)
                    override suspend fun disconnect() = Unit
                },
                scope = backgroundScope,
                dispatchers = testDispatchers
            )

            val sharedMutex = Mutex()
            val activeLeases = AtomicInteger(0)
            val cleanedZips = mutableListOf<String>()

            val fileSaver = FileSaver(DirectoryDownloadsBackend(tempDir.resolve("Downloads").toFile()), testDispatchers)
            val dlRunner = SingleDownloadRunner(
                sshRepository = sharedSftp,
                fileSaver = fileSaver,
                serverHashClient = ServerExportHashClient(sharedSftp),
                dispatchers = testDispatchers
            )
            val dlProcessor = DownloadQueueProcessor(
                queueDataStore = downloadQueue,
                preferencesDataStore = exportPrefs,
                singleDownloadRunner = dlRunner,
                sshRepository = sharedSftp,
                vaultRepository = vault,
                connectionStateMachine = csm,
                leaseAcquire = { activeLeases.incrementAndGet() },
                leaseRelease = { activeLeases.decrementAndGet() },
                dispatchers = testDispatchers,
                transferMutex = sharedMutex,
                remoteZipCleaner = { path -> cleanedZips.add(path) }
            )

            val tmuxRepo = object : TmuxRepository {
                override suspend fun listAgentSessions() = SshResult.Success(emptyList<AgentSession>())
                override suspend fun discoverProjectDirectories() = SshResult.Success(emptyList<ProjectDirectory>())
                override suspend fun createAgentSession(sessionName: String, workdir: String) =
                    SshResult.Success(Unit)
                override suspend fun sendKeys(sessionName: String, text: String, pressEnter: Boolean) =
                    SshResult.Success(Unit)
                override suspend fun capturePane(sessionName: String, lines: Int) = SshResult.Success("")
                override suspend fun killSession(sessionName: String) = SshResult.Success(Unit)
            }
            val fakeUploadRunner = SingleUploadRunner(
                sshRepository = sharedSftp,
                serverInboxClient = ServerInboxClient(sharedSftp),
                videoInboxExtractor = VideoInboxExtractor(sharedSftp),
                dispatchers = testDispatchers
            )
            val upProcessor = UploadQueueProcessor(
                queueDataStore = uploadQueue,
                preferencesDataStore = uploadPrefs,
                localFileStager = LocalFileStager(uploadStagingDir, testDispatchers),
                singleUploadRunner = fakeUploadRunner,
                tmuxSender = TmuxSender(tmuxRepo),
                sshRepository = sharedSftp,
                vaultRepository = vault,
                connectionStateMachine = csm,
                agentStatusProvider = { emptyMap() },
                leaseAcquire = { activeLeases.incrementAndGet() },
                leaseRelease = { activeLeases.decrementAndGet() },
                dispatchers = testDispatchers,
                transferMutex = sharedMutex
            )

            downloadQueue.enqueueTasks(
                listOf(
                    DownloadTaskItem(
                        taskId = "zip-dl-1",
                        batchId = "b-zip",
                        remotePath = zipPath,
                        allowedRootPath = "/home/ubuntu/.cache/roxterm-export/zips",
                        relativePath = "bundle.zip",
                        agentSession = "sloth",
                        originalRawName = "bundle.zip",
                        sanitizedFileName = "bundle.zip",
                        localPartPath = tempDir.resolve("zip.part").toFile().absolutePath,
                        mimeType = "application/zip",
                        category = UploadFileCategory.ARCHIVE,
                        totalBytes = zipBytes.size.toLong(),
                        remoteModifiedAtEpochSec = 100L,
                        deleteRemoteAfterDownload = true
                    )
                )
            )
            uploadQueue.enqueueTasks(
                listOf(
                    UploadTaskItem(
                        taskId = "up-1",
                        batchId = "b-up",
                        targetAgent = "sloth",
                        originalName = "up.txt",
                        safeName = "20261118-010000_abcd.txt",
                        dateFolder = "2026-11-18",
                        mimeType = "text/plain",
                        category = UploadFileCategory.DOCUMENT,
                        sourceKind = UploadSourceKind.PHOTO_PICKER,
                        totalBytes = uploadStage.length(),
                        sha256 = sha256Hex(uploadStage.readBytes()),
                        state = UploadState.QUEUED,
                        localStagingPath = uploadStage.absolutePath,
                        caption = "hello"
                    )
                )
            )

            coroutineScope {
                val upJob = async { upProcessor.processEligibleTasks(unmeteredWifiAvailable = true) }
                val dlJob = async { dlProcessor.processEligibleTasks(unmeteredWifiAvailable = true) }
                val upRes = upJob.await()
                val dlRes = dlJob.await()
                assertEquals(1, dlRes.savedCount)
                assertEquals(1, upRes.deliveredCount)
            }

            assertEquals(1, sharedSftp.maxConcurrentTransfers.get(), "SFTP uploads and downloads must never overlap")
            assertEquals(0, activeLeases.get())
            assertEquals(listOf(zipPath), cleanedZips)
        }

    @Test
    fun `enforces Wi-Fi only policy for downloads over 100MB and bypass flag override`() {
        assertTrue(
            DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB,
                totalBytes = DownloadQuotaPolicy.CELLULAR_CONFIRM_THRESHOLD_BYTES + 1L,
                forceBypassWifiOnly = false
            )
        )
        assertFalse(
            DownloadQuotaPolicy.requiresUnmeteredWifi(
                policy = DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB,
                totalBytes = DownloadQuotaPolicy.CELLULAR_CONFIRM_THRESHOLD_BYTES + 1L,
                forceBypassWifiOnly = true
            )
        )
        assertTrue(
            DownloadQuotaPolicy.requiresCellularConfirmation(
                policy = DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB,
                totalBytes = DownloadQuotaPolicy.CELLULAR_CONFIRM_THRESHOLD_BYTES + 1L,
                isUnmeteredWifi = false
            )
        )
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private class FakeSharedSftpRepository(
        private val serverRoot: File
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("u@h:22", 10L))

        val dirs = mutableSetOf<String>()
        val downloadFiles = HashMap<String, ByteArray>()
        val uploadedFiles = HashMap<String, ByteArray>()
        val concurrentTransfers = AtomicInteger(0)
        val maxConcurrentTransfers = AtomicInteger(0)

        private fun recordConcurrency(enter: Boolean) {
            if (enter) {
                val cur = concurrentTransfers.incrementAndGet()
                maxConcurrentTransfers.updateAndGet { prev -> maxOf(prev, cur) }
            } else {
                concurrentTransfers.decrementAndGet()
            }
        }

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)

        override suspend fun disconnect() = Unit

        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            val inboxRoot = File(serverRoot, "roxterm-inbox").apply { mkdirs() }
            val inboxDir = File(inboxRoot, "sloth/2026-11-18").apply { mkdirs() }
            return when {
                command.contains("mkdir -p") -> {
                    SshResult.Success(
                        """
                        ROX_ROOT=${inboxRoot.absolutePath}
                        ROX_DIR=${inboxDir.absolutePath}
                        ROX_DF_AVAIL_KB=${10L * 1024L * 1024L}
                        ROX_INBOX_USED_KB=128
                        ROX_PART_BYTES=0
                        """.trimIndent()
                    )
                }
                command.contains("ROX_EXPORT_SHA256") -> {
                    val target = downloadFiles.entries.firstOrNull { (k, _) -> command.contains(k.substringAfterLast('/')) }
                    val hash = MessageDigest.getInstance("SHA-256")
                        .digest(target?.value ?: ByteArray(0))
                        .joinToString("") { "%02x".format(it) }
                    SshResult.Success("ROX_EXPORT_SHA256=$hash\n")
                }
                command.contains("sha256sum") -> {
                    val lastUploaded = uploadedFiles.values.lastOrNull() ?: ByteArray(0)
                    val hash = MessageDigest.getInstance("SHA-256")
                        .digest(lastUploaded)
                        .joinToString("") { "%02x".format(it) }
                    val finalPath = File(inboxDir, "20261118-010000_abcd.txt").absolutePath
                    SshResult.Success("ROX_FINAL=$finalPath\nROX_SHA256=$hash\n")
                }
                else -> SshResult.Success("")
            }
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(
                object : SftpTransferChannel {
                    override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> =
                        SshResult.Success(downloadFiles[remotePath]?.size?.toLong() ?: uploadedFiles[remotePath]?.size?.toLong())

                    override suspend fun canonicalize(remotePath: String): SshResult<String> =
                        SshResult.Success(remotePath)

                    override suspend fun lstatOrNull(remotePath: String): SshResult<RemoteStatInfo?> {
                        return when {
                            remotePath in dirs -> SshResult.Success(RemoteStatInfo(RemoteFileType.DIRECTORY, 4096L, 100L))
                            remotePath in downloadFiles -> {
                                val size = downloadFiles[remotePath]?.size?.toLong() ?: 0L
                                SshResult.Success(RemoteStatInfo(RemoteFileType.REGULAR, size, 100L))
                            }
                            else -> SshResult.Success(null)
                        }
                    }

                    override suspend fun downloadFileFromOffset(
                        remotePath: String,
                        localPartFile: File,
                        resumeOffset: Long,
                        onProgressBytes: (Long) -> Unit
                    ): SshResult<Long> {
                        recordConcurrency(true)
                        try {
                            delay(25)
                            val payload = downloadFiles[remotePath]
                                ?: return SshResult.Failure.CommandRejected("not found")
                            localPartFile.writeBytes(payload)
                            onProgressBytes(payload.size.toLong())
                            return SshResult.Success(payload.size.toLong())
                        } finally {
                            recordConcurrency(false)
                        }
                    }

                    override suspend fun uploadFileFromOffset(
                        localFile: File,
                        remotePartPath: String,
                        resumeOffset: Long,
                        onProgressBytes: (Long) -> Unit
                    ): SshResult<Long> {
                        recordConcurrency(true)
                        try {
                            delay(25)
                            val data = localFile.readBytes()
                            uploadedFiles[remotePartPath] = data
                            onProgressBytes(data.size.toLong())
                            return SshResult.Success(data.size.toLong())
                        } finally {
                            recordConcurrency(false)
                        }
                    }

                    override suspend fun writeSmallTextFile(
                        remotePath: String,
                        content: String,
                        permissionsMode: Int
                    ) = SshResult.Success(Unit)

                    override suspend fun chmod(remotePath: String, permissionsMode: Int) = SshResult.Success(Unit)

                    override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> {
                        val moved = uploadedFiles.remove(oldPath) ?: ByteArray(0)
                        uploadedFiles[newPath] = moved
                        return SshResult.Success(Unit)
                    }

                    override suspend fun removeIfExists(remotePath: String) = SshResult.Success(Unit)

                    override fun close() = Unit
                }
            )
        }
    }

    private class StubVaultRepository : VaultRepository {
        private val profile = SshProfile("1", "t", "127.0.0.1", 22, "ubuntu", "ed25519")
        override suspend fun loadDefaultProfile(): SshProfile = profile
        override suspend fun saveDefaultProfile(profile: SshProfile) = Unit
        override suspend fun getKeyIdentity(alias: String): SshKeyIdentity? = null
        override suspend fun generateOrLoadEd25519Key(alias: String, comment: String) = error("unused")
        override suspend fun importPrivateKeyPem(alias: String, privateKeyText: String, passphrase: String?) = error("unused")
        override suspend fun loadPrivateKeyText(alias: String): String = ""
        override suspend fun deleteKey(alias: String) = Unit
        override suspend fun getHostKeyPin(host: String, port: Int): HostKeyPin? = null
        override suspend fun saveHostKeyPin(pin: HostKeyPin) = Unit
        override suspend fun deleteHostKeyPin(host: String, port: Int) = Unit
    }
}
