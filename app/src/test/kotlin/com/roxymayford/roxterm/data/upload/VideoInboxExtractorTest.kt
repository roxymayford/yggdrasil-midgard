package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.SshProfile
import com.roxymayford.roxterm.domain.repository.SftpTransferChannel
import com.roxymayford.roxterm.domain.repository.SshPtySession
import com.roxymayford.roxterm.domain.repository.SshRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VideoInboxExtractorTest {

    @Test
    fun `builds bounded ffmpeg command with cgroup limits, nice, chmod 600, and single-quote escaping`() {
        val cmd = VideoInboxExtractor.buildRemoteExtractionCommand(
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            finalFileName = "20261116-120000_aa11.mp4",
            originalName = "demo'; touch pwned ; echo \$(id).mp4",
            sizeBytes = 4_096_000L,
            sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        )

        assertTrue(cmd.contains("MemoryMax=256M"))
        assertTrue(cmd.contains("CPUQuota=80%"))
        assertTrue(cmd.contains("nice -n 19 ionice -c 3 timeout"))
        assertTrue(cmd.contains("ulimit -v 524288"))
        assertTrue(cmd.contains("-threads 1"))
        assertTrue(cmd.contains("-frames:v 6"))
        assertTrue(cmd.contains("scale='min(1280,iw)':-2"))
        assertTrue(cmd.contains("chmod 600"))
        assertTrue(cmd.contains("ROX_ERR:OUTSIDE_INBOX"))
        assertTrue(cmd.contains("ROX_VIDEO_STATUS=NO_FFMPEG"))
        assertTrue(cmd.contains("realpath -m -- \"\$HOME/roxterm-inbox\""))
        assertTrue(cmd.contains("'demo'\\''; touch pwned ; echo \$(id).mp4'"))
    }

    @Test
    fun `rejects unsafe filename traversal before building remote command`() {
        assertThrows(IllegalArgumentException::class.java) {
            VideoInboxExtractor.buildRemoteExtractionCommand(
                targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
                finalFileName = "../evil.mp4",
                originalName = "video.mp4",
                sizeBytes = 100L,
                sha256 = "a".repeat(64)
            )
        }
    }

    @Test
    fun `parses valid frame and info paths while rejecting traversal or out-of-inbox paths`() {
        val raw = """
            ROX_VIDEO_FRAME=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11_frame_01.jpg
            ROX_VIDEO_FRAME=/etc/passwd
            ROX_VIDEO_FRAME=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/../secret_frame_02.jpg
            ROX_VIDEO_FRAME=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11_frame_02.jpg
            ROX_VIDEO_INFO=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11.info.txt
            ROX_VIDEO_STATUS=OK
        """.trimIndent()

        val result = VideoInboxExtractor.parseExtractionOutput(raw)

        assertEquals(VideoExtractionStatus.EXTRACTED, result.status)
        assertEquals(
            listOf(
                "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11_frame_01.jpg",
                "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11_frame_02.jpg"
            ),
            result.framePaths
        )
        assertEquals(
            "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-120000_aa11.info.txt",
            result.infoFilePath
        )
        assertEquals(3, result.allChatArtifactPaths.size)
    }

    @Test
    fun `returns SKIPPED_NO_FFMPEG when server lacks ffmpeg binary`() = runTest {
        val fakeSsh = FakeExtractorSshRepository(SshResult.Success("ROX_VIDEO_STATUS=NO_FFMPEG\n"))
        val extractor = VideoInboxExtractor(fakeSsh)

        val result = extractor.extractFramesAndMetadata(
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            finalFileName = "20261116-120000_bb22.mp4",
            originalName = "screen.mp4",
            sizeBytes = 5000L,
            sha256 = "b".repeat(64)
        )

        assertEquals(VideoExtractionStatus.SKIPPED_NO_FFMPEG, result.status)
        assertTrue(result.framePaths.isEmpty())
        assertNull(result.infoFilePath)
        assertEquals(45L, fakeSsh.lastTimeoutSeconds)
    }

    @Test
    fun `returns FAILED gracefully when SSH command fails`() = runTest {
        val fakeSsh = FakeExtractorSshRepository(
            SshResult.Failure.CommandRejected("Timeout executing ffmpeg")
        )
        val extractor = VideoInboxExtractor(fakeSsh)

        val result = extractor.extractFramesAndMetadata(
            targetDirRealPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16",
            finalFileName = "20261116-120000_cc33.mp4",
            originalName = "demo.mp4",
            sizeBytes = 5000L,
            sha256 = "c".repeat(64)
        )

        assertEquals(VideoExtractionStatus.FAILED, result.status)
        assertTrue(result.allChatArtifactPaths.isEmpty())
        assertEquals("Timeout executing ffmpeg", result.note)
    }

    private class FakeExtractorSshRepository(
        private val response: SshResult<String>
    ) : SshRepository {
        override val connectionState: StateFlow<ConnectionState> =
            MutableStateFlow(ConnectionState.Connected("ubuntu@10.0.0.1:22"))
        var lastTimeoutSeconds: Long? = null

        override suspend fun connect(profile: SshProfile): SshResult<Unit> = SshResult.Success(Unit)
        override suspend fun disconnect() = Unit
        override suspend fun execCommand(command: String, timeoutSeconds: Long): SshResult<String> {
            lastTimeoutSeconds = timeoutSeconds
            return response
        }

        override suspend fun openTmuxPtySession(
            sessionName: String,
            cols: Int,
            rows: Int,
            widthPx: Int,
            heightPx: Int
        ): SshResult<SshPtySession> = SshResult.Failure.NetworkUnreachable("unused")

        override suspend fun openSftpChannel(): SshResult<SftpTransferChannel> =
            SshResult.Failure.NetworkUnreachable("unused")
    }
}
