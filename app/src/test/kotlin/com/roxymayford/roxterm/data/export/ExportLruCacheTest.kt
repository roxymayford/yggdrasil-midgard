package com.roxymayford.roxterm.data.export

import com.roxymayford.roxterm.core.common.AppDispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

class ExportLruCacheTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `evicts least recently used files to respect maxBytes limit`() = runTest {
        val cache = ExportLruCache(
            cacheRootDir = tempDir.toFile(),
            maxBytes = 1000L,
            dispatchers = testDispatchers
        )
        val k1 = cache.buildCacheFileName("/out/1.png", 400L, 1L, "thumb", "webp")
        val k2 = cache.buildCacheFileName("/out/2.png", 400L, 2L, "thumb", "webp")
        val k3 = cache.buildCacheFileName("/out/3.png", 400L, 3L, "thumb", "webp")

        cache.putBytes(k1, ByteArray(400) { 1 })
        cache.putBytes(k2, ByteArray(400) { 2 })

        // Sentuh k1 agar k2 menjadi item paling jarang dipakai (LRU).
        assertNotNull(cache.getIfPresent(k1))

        cache.putBytes(k3, ByteArray(400) { 3 })

        assertTrue(cache.totalSizeBytes() <= 1000L)
        assertNotNull(cache.getIfPresent(k1))
        assertNull(cache.getIfPresent(k2))
        assertNotNull(cache.getIfPresent(k3))
        assertEquals(800L, cache.totalSizeBytes())
    }

    @Test
    fun `rejects and unlinks symlink cache children safely`() = runTest {
        val cacheDir = tempDir.resolve("cache").toFile().apply { mkdirs() }
        val outsideTarget = tempDir.resolve("secret.txt").toFile().apply { writeText("top-secret") }
        val cache = ExportLruCache(
            cacheRootDir = cacheDir,
            maxBytes = 4096L,
            dispatchers = testDispatchers
        )
        val k1 = cache.buildCacheFileName("/out/sym.png", 10L, 1L, "thumb", "webp")
        val symFile = File(cacheDir, k1)
        Files.createSymbolicLink(symFile.toPath(), outsideTarget.toPath())

        assertNull(cache.getIfPresent(k1))
        assertTrue(outsideTarget.exists())
        assertEquals("top-secret", outsideTarget.readText())
    }
}
