package com.roxymayford.roxterm.data.export

import android.content.Context
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.domain.model.PreviewQuotaPolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Pengelola cache LRU lokal di perangkat (`cacheDir/export_preview/`, batas keras `200 MB`)
 * untuk menyimpan thumbnail `512 px` dan berkas pratinjau tanpa membengkakkan penyimpanan HP.
 */
class ExportLruCache(
    private val cacheRootDir: File,
    private val maxBytes: Long = PreviewQuotaPolicy.HP_LRU_CACHE_MAX_BYTES,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    constructor(
        context: Context,
        maxBytes: Long = PreviewQuotaPolicy.HP_LRU_CACHE_MAX_BYTES,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        cacheRootDir = File(context.applicationContext.cacheDir, CACHE_FOLDER_NAME),
        maxBytes = maxBytes,
        dispatchers = dispatchers
    )

    private val lock = Mutex()
    private val accessSeq = AtomicLong(0L)
    private val accessOrderByName = HashMap<String, Long>()
    private val keyRegex = Regex("^[a-zA-Z0-9._-]{1,140}$")

    init {
        ensureRootReady()
        seedAccessOrderFromDisk()
    }

    /**
     * Menghitung kunci deterministik SHA-256 berdasarkan path, ukuran, waktu ubah, dan varian (`thumb`/`full`).
     */
    fun buildCacheFileName(
        remotePath: String,
        sizeBytes: Long,
        modifiedAtEpochSec: Long,
        variant: String,
        extension: String
    ): String {
        val raw = "$remotePath|$sizeBytes|$modifiedAtEpochSec|$variant"
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val cleanExt = extension.trim().trimStart('.').lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "bin" }
        val cleanVariant = variant.lowercase().filter { it.isLetterOrDigit() || it == '_' }.ifEmpty { "item" }
        return "${hash}_$cleanVariant.$cleanExt"
    }

    /**
     * Mengembalikan berkas cache bila masih ada dan valid (bukan symlink), serta memperbarui urutan LRU-nya.
     */
    suspend fun getIfPresent(cacheFileName: String): File? = withContext(dispatchers.io) {
        if (!keyRegex.matches(cacheFileName)) return@withContext null
        lock.withLock {
            ensureRootReady()
            val candidate = File(cacheRootDir, cacheFileName)
            if (!isSafeRegularChild(candidate)) return@withLock null
            touchLocked(candidate)
            candidate
        }
    }

    /**
     * Membuat file sementara di dalam direktori cache agar dapat dipindahkan secara atomik lewat [putFile].
     */
    fun allocateTempFile(tag: String): File {
        ensureRootReady()
        val safeTag = tag.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "stage" }
        return File(cacheRootDir, "$safeTag.tmp.${System.nanoTime()}")
    }

    /**
     * Memindahkan [sourceTempFile] ke [cacheFileName] secara atomik dan memangkas LRU bila total `> maxBytes`.
     */
    suspend fun putFile(cacheFileName: String, sourceTempFile: File): File = withContext(dispatchers.io) {
        require(keyRegex.matches(cacheFileName)) { "Kunci nama cache pratinjau tidak valid." }
        lock.withLock {
            ensureRootReady()
            evictToFitLocked(incomingBytes = sourceTempFile.length())
            val finalFile = File(cacheRootDir, cacheFileName)
            commitCacheFileLocked(finalFile = finalFile, tmpFile = sourceTempFile)
            finalFile
        }
    }

    /**
     * Menulis [payloadBytes] ke cache secara atomik dan memangkas entri terlama (*LRU*) bila total `> maxBytes`.
     */
    suspend fun putBytes(cacheFileName: String, payloadBytes: ByteArray): File = withContext(dispatchers.io) {
        require(keyRegex.matches(cacheFileName)) { "Kunci nama cache pratinjau tidak valid." }
        lock.withLock {
            ensureRootReady()
            evictToFitLocked(incomingBytes = payloadBytes.size.toLong())

            val finalFile = File(cacheRootDir, cacheFileName)
            val tmpFile = File(cacheRootDir, "$cacheFileName.tmp.${System.nanoTime()}")
            tmpFile.writeBytes(payloadBytes)
            commitCacheFileLocked(finalFile = finalFile, tmpFile = tmpFile)
            finalFile
        }
    }

    private fun commitCacheFileLocked(finalFile: File, tmpFile: File) {
        try {
            if (finalFile.exists()) {
                finalFile.delete()
            }
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
        } finally {
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
        }
        touchLocked(finalFile)
        evictToFitLocked(incomingBytes = 0L)
    }

    /**
     * Menghitung total ukuran byte seluruh berkas aktif di direktori cache.
     */
    suspend fun totalSizeBytes(): Long = withContext(dispatchers.io) {
        lock.withLock {
            listRegularEntriesLocked().sumOf { it.length() }
        }
    }

    /**
     * Menghapus seluruh berkas pratinjau di cache HP.
     */
    suspend fun clearAll() = withContext(dispatchers.io) {
        lock.withLock {
            cacheRootDir.listFiles()?.forEach { file ->
                runCatching { file.delete() }
            }
            accessOrderByName.clear()
        }
    }

    private fun ensureRootReady() {
        if (!cacheRootDir.exists()) {
            cacheRootDir.mkdirs()
        }
    }

    private fun seedAccessOrderFromDisk() {
        val files = cacheRootDir.listFiles()?.sortedBy { it.lastModified() }.orEmpty()
        for (file in files) {
            if (isSafeRegularChild(file) && !file.name.contains(".tmp.")) {
                accessOrderByName[file.name] = accessSeq.incrementAndGet()
            }
        }
    }

    private fun touchLocked(file: File) {
        accessOrderByName[file.name] = accessSeq.incrementAndGet()
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    private fun listRegularEntriesLocked(): List<File> {
        val children = cacheRootDir.listFiles() ?: return emptyList()
        val result = ArrayList<File>(children.size)
        for (child in children) {
            if (child.name.contains(".tmp.")) continue
            if (isSafeRegularChild(child)) {
                result.add(child)
            }
        }
        return result
    }

    private fun isSafeRegularChild(file: File): Boolean {
        if (!file.exists()) return false
        if (Files.isSymbolicLink(file.toPath())) {
            runCatching { file.delete() }
            return false
        }
        return file.isFile
    }

    private fun evictToFitLocked(incomingBytes: Long) {
        val budget = (maxBytes - incomingBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
        val entries = listRegularEntriesLocked()
        var currentTotal = entries.sumOf { it.length() }
        if (currentTotal <= budget) return

        val orderedOldestFirst = entries.sortedWith(
            compareBy<File> { accessOrderByName[it.name] ?: 0L }
                .thenBy { it.lastModified() }
                .thenBy { it.name }
        )
        for (victim in orderedOldestFirst) {
            if (currentTotal <= budget) break
            val size = victim.length()
            if (victim.delete()) {
                currentTotal -= size
                accessOrderByName.remove(victim.name)
            }
        }
    }

    private companion object {
        const val CACHE_FOLDER_NAME = "export_preview"
    }
}
