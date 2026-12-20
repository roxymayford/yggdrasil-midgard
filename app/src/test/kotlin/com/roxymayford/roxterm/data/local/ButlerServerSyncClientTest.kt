package com.roxymayford.roxterm.data.local

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.data.local.room.ButlerProfileDao
import com.roxymayford.roxterm.data.local.room.ButlerProfileEntity
import com.roxymayford.roxterm.data.local.room.ButlerTodoDao
import com.roxymayford.roxterm.data.local.room.ButlerTodoEntity
import com.roxymayford.roxterm.domain.model.ButlerBackupBundle
import com.roxymayford.roxterm.domain.model.ButlerBackupCodec
import com.roxymayford.roxterm.domain.model.ButlerGamificationStats
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.model.TodoPriority
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.time.ZoneId

class ButlerServerSyncClientTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `initial sync creates remote folder, writes todos json and TODO md atomically`() = runTest {
        val remoteDir = tempDir.resolve("home/roxterm-butler").toFile()
        val repo = createRepo()
        repo.upsertTodo(
            ButlerTodoItem(
                id = "t1",
                title = "Audit SSH config",
                priority = TodoPriority.HIGH,
                linkedAgent = "sloth",
                updatedAtEpochMs = 5_000L
            )
        )
        val ssh = FakeSyncSshRepository(remoteDir)
        val client = ButlerServerSyncClient(
            sshRepository = ssh,
            repository = repo,
            clockMs = { 10_000L },
            zoneIdProvider = { ZoneId.of("UTC") }
        )

        val res = client.syncTwoWay()
        assertTrue(res is SshResult.Success)
        val report = (res as SshResult.Success).data
        assertEquals(0, report.mergedFromServerCount)
        assertEquals(1, report.pushedTotalCount)
        assertEquals(10_000L, repo.lastServerSyncEpochMsFlow.first())

        val jsonFile = File(remoteDir, "todos.json")
        val mdFile = File(remoteDir, "TODO.md")
        assertTrue(jsonFile.isFile)
        assertTrue(mdFile.isFile)
        assertTrue(mdFile.readText().contains("Audit SSH config"))
        assertEquals(SftpTransferChannel.DEFAULT_FILE_PERMISSIONS, ssh.chmodByPath["${remoteDir.absolutePath}/todos.json.tmp"])
        assertEquals(SftpTransferChannel.DEFAULT_FILE_PERMISSIONS, ssh.chmodByPath["${remoteDir.absolutePath}/TODO.md.tmp"])
    }

    @Test
    fun `two-way sync merges newer remote tasks and writes combined result back to server`() = runTest {
        val remoteDir = tempDir.resolve("home_merge/roxterm-butler").toFile().apply { mkdirs() }
        val repo = createRepo()
        repo.upsertTodo(ButlerTodoItem(id = "shared", title = "Local stale", updatedAtEpochMs = 1_000L))
        repo.upsertTodo(ButlerTodoItem(id = "local-only", title = "Local task", updatedAtEpochMs = 3_000L))

        val remoteBundle = ButlerBackupBundle(
            items = listOf(
                ButlerTodoItem(id = "shared", title = "Remote updated", updatedAtEpochMs = 8_000L),
                ButlerTodoItem(id = "remote-only", title = "Remote extra", updatedAtEpochMs = 7_000L)
            ),
            stats = ButlerGamificationStats(totalXp = 300, totalGems = 45, currentStreakDays = 5)
        )
        File(remoteDir, "todos.json").writeText(ButlerBackupCodec.encode(remoteBundle))

        val ssh = FakeSyncSshRepository(remoteDir)
        val client = ButlerServerSyncClient(
            sshRepository = ssh,
            repository = repo,
            clockMs = { 20_000L },
            zoneIdProvider = { ZoneId.of("UTC") }
        )

        val res = client.syncTwoWay()
        assertTrue(res is SshResult.Success)
        val report = (res as SshResult.Success).data
        assertEquals(2, report.mergedFromServerCount)
        assertEquals(3, report.pushedTotalCount)

        val localAfter = repo.getTodosSnapshot().associateBy { it.id }
        assertEquals("Remote updated", localAfter.getValue("shared").title)
        assertEquals("Local task", localAfter.getValue("local-only").title)
        assertEquals("Remote extra", localAfter.getValue("remote-only").title)
        assertEquals(300, repo.getStatsSnapshot().totalXp)

        val pushedDecoded = ButlerBackupCodec.decode(File(remoteDir, "todos.json").readText())
        assertEquals(3, pushedDecoded.items.size)
    }

    @Test
    fun `validateRemoteButlerDir rejects traversal and non-butler paths`() {
        val client = ButlerServerSyncClient(
            sshRepository = FakeSyncSshRepository(tempDir.toFile()),
            repository = createRepo()
        )
        assertEquals("/home/ubuntu/roxterm-butler", client.validateRemoteButlerDir("/home/ubuntu/roxterm-butler\n"))
        assertNull(client.validateRemoteButlerDir("/home/ubuntu/../roxterm-butler"))
        assertNull(client.validateRemoteButlerDir("relative/roxterm-butler"))
        assertNull(client.validateRemoteButlerDir("/home/ubuntu/other"))
    }

    private fun createRepo(): RoomButlerRepository {
        val todoFlow = MutableStateFlow<List<ButlerTodoEntity>>(emptyList())
        val profileFlow = MutableStateFlow<ButlerProfileEntity?>(ButlerProfileEntity(legacyMigrationDone = true))
        val todoDao = object : ButlerTodoDao {
            override fun observeAll(): Flow<List<ButlerTodoEntity>> = todoFlow
            override suspend fun getAllSnapshot(): List<ButlerTodoEntity> = todoFlow.value
            override suspend fun getById(id: String) = todoFlow.value.firstOrNull { it.id == id }
            override suspend fun upsert(entity: ButlerTodoEntity) {
                val m = todoFlow.value.toMutableList()
                val idx = m.indexOfFirst { it.id == entity.id }
                if (idx >= 0) m[idx] = entity else m.add(entity)
                todoFlow.value = m
            }
            override suspend fun upsertAll(entities: List<ButlerTodoEntity>) {
                entities.forEach { upsert(it) }
            }
            override suspend fun deleteById(id: String) {
                todoFlow.value = todoFlow.value.filterNot { it.id == id }
            }
            override suspend fun deleteCompleted(): Int = 0
            override suspend fun deleteAll() {
                todoFlow.value = emptyList()
            }
            override suspend fun maxQueuePositionForAgent(agent: String): Int? = null
        }
        val profileDao = object : ButlerProfileDao {
            override fun observeProfile(): Flow<ButlerProfileEntity?> = profileFlow
            override suspend fun getProfile(): ButlerProfileEntity? = profileFlow.value
            override suspend fun upsert(profile: ButlerProfileEntity) {
                profileFlow.value = profile
            }
        }
        return RoomButlerRepository(todoDao = todoDao, profileDao = profileDao, dispatchers = testDispatchers)
    }

    private class FakeSyncSshRepository(
        private val serverDir: File
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@host:22"))

        val chmodByPath = mutableMapOf<String, Int>()

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)
        override suspend fun disconnect() = Unit
        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            serverDir.mkdirs()
            return SshResult.Success("${serverDir.absolutePath}\n")
        }
        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.CommandRejected("unused")

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> {
            return SshResult.Success(object : SftpTransferChannel {
                override suspend fun statSizeOrNull(remotePath: String): SshResult<Long?> {
                    val f = File(remotePath)
                    return SshResult.Success(if (f.isFile) f.length() else null)
                }

                override suspend fun uploadFileFromOffset(
                    localFile: File,
                    remotePartPath: String,
                    resumeOffset: Long,
                    onProgressBytes: (Long) -> Unit
                ): SshResult<Long> = SshResult.Failure.CommandRejected("unused")

                override suspend fun writeSmallTextFile(
                    remotePath: String,
                    content: String,
                    permissionsMode: Int
                ): SshResult<Unit> {
                    val f = File(remotePath)
                    f.parentFile?.mkdirs()
                    f.writeText(content)
                    chmodByPath[remotePath] = permissionsMode
                    return SshResult.Success(Unit)
                }

                override suspend fun readSmallTextFileOrNull(
                    remotePath: String,
                    maxBytes: Int
                ): SshResult<String?> {
                    val f = File(remotePath)
                    return SshResult.Success(if (f.isFile) f.readText() else null)
                }

                override suspend fun chmod(remotePath: String, permissionsMode: Int): SshResult<Unit> {
                    chmodByPath[remotePath] = permissionsMode
                    return SshResult.Success(Unit)
                }

                override suspend fun rename(oldPath: String, newPath: String): SshResult<Unit> {
                    File(oldPath).renameTo(File(newPath))
                    return SshResult.Success(Unit)
                }

                override suspend fun removeIfExists(remotePath: String): SshResult<Unit> {
                    File(remotePath).delete()
                    return SshResult.Success(Unit)
                }

                override fun close() = Unit
            })
        }
    }
}
