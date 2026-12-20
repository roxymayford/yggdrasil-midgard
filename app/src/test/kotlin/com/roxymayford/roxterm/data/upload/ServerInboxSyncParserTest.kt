package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.domain.model.ChatDeliveryStatus
import com.roxymayford.roxterm.domain.model.UploadFileCategory
import com.roxymayford.roxterm.domain.model.UploadSourceKind
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerInboxSyncParserTest {

    @Test
    fun `builds safe inbox listing command for all agents and specific agent`() {
        val allCmd = ServerInboxSyncParser.buildListInboxCommand(agentFilter = null, maxEntries = 100)
        assertTrue(allCmd.contains("FIND_MIN_DEPTH=3"))
        assertTrue(allCmd.contains("! -type l -type f"))
        assertTrue(allCmd.contains("! -name '*.part'"))
        assertTrue(allCmd.contains("head -n 100"))
        assertTrue(allCmd.contains("ROX_ERR:CONTAINMENT"))

        val filteredCmd = ServerInboxSyncParser.buildListInboxCommand(agentFilter = "sloth", maxEntries = 50)
        assertTrue(filteredCmd.contains("SEARCH_ROOT=\"\$ROOT_REAL/\"'sloth'"))
        assertTrue(filteredCmd.contains("FIND_MIN_DEPTH=2"))
        assertTrue(filteredCmd.contains("head -n 50"))

        assertThrows(IllegalArgumentException::class.java) {
            ServerInboxSyncParser.buildListInboxCommand(agentFilter = "../evil")
        }
    }

    @Test
    fun `parses server items with pipe characters inside originalName and filters traversal entries`() {
        val raw = """
            ROX_INBOX_ROOT=/home/ubuntu/roxterm-inbox
            ROX_DF_AVAIL_KB=15000000
            ROX_INBOX_USED_KB=2048
            ROX_ITEM=1794838325|4096|/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.mp4|{ "schemaVersion": 1, "taskId": "t1", "originalName": "demo | clip.mp4", "safeName": "20261116-210000_abcd.mp4", "relativePath": "sloth/2026-11-16/20261116-210000_abcd.mp4", "sizeBytes": 4096, "mimeType": "video/mp4", "category": "VIDEO", "sha256": "${"a".repeat(64)}", "uploadedAtIso": "2026-11-16T14:00:00Z", "targetAgent": "sloth", "sourceKind": "PHOTO_PICKER", "exifStripped": false }
            ROX_ITEM=1794838100|999|/etc/passwd|{}
            ROX_ITEM=1794838000|512|/home/ubuntu/roxterm-inbox/sloth/../greed/20261116-210000_ffff.png|{}
            ROX_ITEM=1794837900|2048|/home/ubuntu/roxterm-inbox/greed/2026-11-16/20261116-205000_bc12.png|
            ROX_ARTIFACT=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.mp4|/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd_frame_01.jpg
            ROX_ARTIFACT=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.mp4|/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.info.txt
            ROX_ARTIFACT=/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.mp4|/etc/shadow
        """.trimIndent()

        val snapshot = ServerInboxSyncParser.parseListInboxOutput(raw, syncedAtEpochMs = 1794839000000L)

        assertEquals("/home/ubuntu/roxterm-inbox", snapshot.inboxRootRealPath)
        assertEquals(2048L * 1024L, snapshot.inboxUsedBytes)
        assertEquals(15000000L * 1024L, snapshot.filesystemAvailableBytes)
        assertEquals(2, snapshot.entries.size)

        val videoEntry = snapshot.entries.first { it.targetAgent == "sloth" }
        assertEquals("demo | clip.mp4", videoEntry.originalName)
        assertEquals(UploadFileCategory.VIDEO, videoEntry.category)
        assertEquals(2, videoEntry.derivedArtifactPaths.size)
        assertTrue(videoEntry.derivedArtifactPaths[0].endsWith("_frame_01.jpg"))
        assertTrue(videoEntry.derivedArtifactPaths[1].endsWith(".info.txt"))

        val fallbackEntry = snapshot.entries.first { it.targetAgent == "greed" }
        assertEquals("20261116-205000_bc12.png", fallbackEntry.safeName)
        assertEquals(UploadFileCategory.IMAGE, fallbackEntry.category)
    }

    @Test
    fun `builds containment-checked delete command and rejects invalid paths`() {
        val valid = ServerInboxSyncParser.buildDeleteServerFileCommand(
            "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_abcd.mp4"
        )
        assertTrue(valid.contains("ROX_ERR:CONTAINMENT"))
        assertTrue(valid.contains("LEAF='20261116-210000_abcd.mp4'"))
        assertTrue(valid.contains("BASE_NO_EXT='20261116-210000_abcd'"))
        assertTrue(valid.contains("_frame_*.jpg"))
        assertTrue(valid.contains("ROX_DELETED=1"))

        assertThrows(IllegalArgumentException::class.java) {
            ServerInboxSyncParser.buildDeleteServerFileCommand("/etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerInboxSyncParser.buildDeleteServerFileCommand("/home/ubuntu/roxterm-inbox/sloth/../bad.txt")
        }
    }

    @Test
    fun `reconciles server entries with local metadata and detects retention-expired local history`() {
        val activePath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-16/20261116-210000_1111.png"
        val expiredPath = "/home/ubuntu/roxterm-inbox/sloth/2026-11-01/20261101-120000_2222.log"

        val serverEntries = listOf(
            ServerInboxEntry(
                targetAgent = "sloth",
                dateFolder = "2026-11-16",
                safeName = "20261116-210000_1111.png",
                remotePath = activePath,
                originalName = "20261116-210000_1111.png",
                sizeBytes = 1024L,
                modifiedAtEpochSec = 1794838000L,
                category = UploadFileCategory.IMAGE
            )
        )
        val localTasks = listOf(
            UploadTaskItem(
                taskId = "t-active",
                targetAgent = "sloth",
                originalName = "bug_shot.png",
                safeName = "20261116-210000_1111.png",
                mimeType = "image/png",
                category = UploadFileCategory.IMAGE,
                sourceKind = UploadSourceKind.PHOTO_PICKER,
                totalBytes = 1024L,
                state = UploadState.SENT_TO_CHAT,
                remoteFinalPath = activePath,
                thumbnailPath = "/data/user/0/app/files/upload_thumbs/t-active_thumb.jpg",
                chatDeliveryStatus = ChatDeliveryStatus.SENT_WITH_ENTER,
                caption = "Cek error ini",
                exifStripped = true,
                resizedMaxPx = 1568,
                updatedAtEpochMs = 1794838100000L
            ),
            UploadTaskItem(
                taskId = "t-expired",
                targetAgent = "sloth",
                originalName = "old_trace.log",
                safeName = "20261101-120000_2222.log",
                mimeType = "text/plain",
                category = UploadFileCategory.DOCUMENT,
                sourceKind = UploadSourceKind.SAF,
                totalBytes = 4096L,
                state = UploadState.SENT_TO_CHAT,
                remoteFinalPath = expiredPath,
                updatedAtEpochMs = 1793544000000L
            ),
            UploadTaskItem(
                taskId = "t-failed",
                targetAgent = "sloth",
                originalName = "never_uploaded.pdf",
                safeName = "20261116-210500_3333.pdf",
                mimeType = "application/pdf",
                category = UploadFileCategory.DOCUMENT,
                sourceKind = UploadSourceKind.SAF,
                totalBytes = 2048L,
                state = UploadState.FAILED,
                remoteFinalPath = ""
            )
        )

        val result = ServerInboxSyncParser.reconcileHistory(serverEntries, localTasks)

        assertEquals(1, result.serverEntries.size)
        val merged = result.serverEntries.single()
        assertEquals("bug_shot.png", merged.originalName)
        assertEquals("t-active", merged.localTaskId)
        assertEquals(ChatDeliveryStatus.SENT_WITH_ENTER, merged.chatDeliveryStatus)
        assertEquals("Cek error ini", merged.lastCaption)
        assertTrue(merged.exifStripped)
        assertEquals(1568, merged.resizedMaxPx)

        assertEquals(1, result.expiredLocalTasks.size)
        assertEquals("t-expired", result.expiredLocalTasks.single().taskId)
        assertFalse(result.expiredLocalTasks.any { it.taskId == "t-failed" })
    }
}
