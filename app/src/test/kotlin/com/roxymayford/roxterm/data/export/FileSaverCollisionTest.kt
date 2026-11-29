package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class FileSaverCollisionTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `resolves case-insensitive name collisions with sequential parenthesized suffix`() {
        val existing = listOf("report.pdf", "REPORT (1).PDF", "summary")
        assertEquals(
            "report (2).pdf",
            OutboxSanitizer.resolveCollisionFileName("report.pdf", existing)
        )
        assertEquals(
            "summary (1)",
            OutboxSanitizer.resolveCollisionFileName("summary", existing)
        )

        val longExisting = listOf("x".repeat(176) + ".log")
        val longResolved = OutboxSanitizer.resolveCollisionFileName("x".repeat(200) + ".log", longExisting)
        assertTrue(longResolved.length <= 180)
        assertTrue(longResolved.endsWith(" (1).log"))
    }

    @Test
    fun `saves verified part files into agent Download folder with collision numbering`() = runTest {
        val downloadsDir = tempDir.resolve("Downloads").toFile()
        val stagingDir = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val saver = FileSaver(
            storageBackend = DirectoryDownloadsBackend(downloadsDir),
            dispatchers = testDispatchers
        )

        val partOne = File(stagingDir, "one.part").apply { writeText("first pdf content") }
        val res1 = saver.saveDownloadedPart(
            partFile = partOne,
            rawFileName = "audit.pdf",
            agentSession = "sloth",
            relativePath = "reports/audit.pdf",
            perAgentSubfolder = true
        ).getOrThrow()

        assertEquals("audit.pdf", res1.savedDisplayName)
        assertEquals("Download/roxterm/sloth/reports/", res1.savedRelativePath)
        assertEquals("application/pdf", res1.mimeType)
        assertTrue(File(downloadsDir, "Download/roxterm/sloth/reports/audit.pdf").isFile)

        val partTwo = File(stagingDir, "two.part").apply { writeText("second pdf content") }
        val res2 = saver.saveDownloadedPart(
            partFile = partTwo,
            rawFileName = "audit.pdf",
            agentSession = "sloth",
            relativePath = "reports/audit.pdf",
            perAgentSubfolder = true
        ).getOrThrow()

        assertEquals("audit (1).pdf", res2.savedDisplayName)
        val savedTwo = File(downloadsDir, "Download/roxterm/sloth/reports/audit (1).pdf")
        assertTrue(savedTwo.isFile)
        assertEquals("second pdf content", savedTwo.readText())
    }
}
