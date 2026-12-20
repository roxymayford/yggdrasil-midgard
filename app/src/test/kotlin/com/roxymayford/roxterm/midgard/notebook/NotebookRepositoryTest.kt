package com.roxymayford.roxterm.midgard.notebook

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class NotebookRepositoryTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `starter notebook is created once and CRUD atomic saves persist to ipynb`() = runTest {
        val notebooksDir = tempDir.resolve("notebooks").toFile()
        val plotDir = tempDir.resolve("plots").toFile()
        val repo = FileNotebookRepository(notebooksDir, plotDir, testDispatchers)

        val initial = repo.listNotebooks()
        assertEquals(1, initial.size)
        assertEquals("getting_started", initial.first().id)

        val created = repo.createNotebook("Eksperimen RF").getOrThrow()
        assertEquals("Eksperimen RF", created.title)

        val renamed = repo.renameNotebook(created.id, "RF Final").getOrThrow()
        assertEquals("RF Final", renamed.title)

        val duplicated = repo.duplicateNotebook(created.id).getOrThrow()
        assertTrue(duplicated.title.contains("Salinan"))

        val reloaded = repo.loadNotebook(created.id)
        assertNotNull(reloaded)
        assertEquals("RF Final", reloaded?.title)
        assertEquals(CellType.CODE, reloaded?.cells?.first()?.type)

        repo.deleteNotebook(created.id).getOrThrow()
        assertNull(repo.loadNotebook(created.id))

        // Menghapus starter tidak memunculkannya kembali secara paksa
        repo.deleteNotebook("getting_started").getOrThrow()
        assertFalseExists(notebooksDir.resolve("getting_started.ipynb"))
    }

    @Test
    fun `importIpynb and sanitizeCsvFileName enforce safe filenames`() = runTest {
        val repo = FileNotebookRepository(
            notebooksDir = tempDir.resolve("nb2").toFile(),
            plotDir = tempDir.resolve("pl2").toFile(),
            dispatchers = testDispatchers
        )
        val raw = """{"cells":[{"id":"a","cell_type":"code","source":["1+1"],"outputs":[],"metadata":{},"execution_count":1}],"metadata":{},"nbformat":4,"nbformat_minor":5}"""
        val imported = repo.importIpynb(raw, "dari_laptop.ipynb").getOrThrow()
        assertEquals("dari_laptop", imported.title)
        assertEquals("1+1", imported.cells.first().source)

        assertEquals("data_ku.csv", FileDatasetRepository.sanitizeCsvFileName("/sdcard/Download/data ku.csv"))
        assertEquals("iris.csv", FileDatasetRepository.sanitizeCsvFileName("iris"))
        assertThrows(IllegalArgumentException::class.java) {
            FileDatasetRepository.sanitizeCsvFileName("../evil.csv")
        }
    }

    private fun assertFalseExists(file: java.io.File) {
        assertTrue(!file.exists())
    }
}
