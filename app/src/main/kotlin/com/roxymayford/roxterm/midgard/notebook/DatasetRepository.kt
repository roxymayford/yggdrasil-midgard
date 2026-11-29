package com.roxymayford.roxterm.midgard.notebook

import android.content.Context
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Mengelola salinan dataset contoh offline (`assets/midgard/datasets/`) dan import CSV dari SAF ke
 * direktori kerja kernel (`filesDir/midgard/data/`).
 */
class FileDatasetRepository(
    private val context: Context,
    val dataDir: File = File(context.applicationContext.filesDir, "midgard/data"),
    val mplConfigDir: File = File(context.applicationContext.filesDir, "midgard/mplconfig"),
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : DatasetStore {

    private val appContext = context.applicationContext

    override suspend fun ensureBundledDatasetsCopied() = withContext(dispatchers.io) {
        if (!dataDir.exists()) dataDir.mkdirs()
        if (!mplConfigDir.exists()) mplConfigDir.mkdirs()

        val assetNames = runCatching {
            appContext.assets.list(ASSET_DATASETS_DIR).orEmpty()
        }.getOrElse { err ->
            SafeLogger.w(TAG, "Failed listing bundled Midgard datasets", err)
            emptyArray()
        }

        for (fileName in assetNames) {
            if (!fileName.lowercase().endsWith(".csv")) continue
            val target = File(dataDir, fileName)
            if (target.exists() && target.length() > 0L) continue
            runCatching {
                appContext.assets.open("$ASSET_DATASETS_DIR/$fileName").use { input ->
                    copyStreamAtomically(input = input, target = target, maxBytes = MAX_CSV_BYTES)
                }
            }.onFailure { err ->
                SafeLogger.w(TAG, "Failed copying bundled dataset $fileName", err)
            }
        }
    }

    override suspend fun listLocalCsvFiles(): List<String> = withContext(dispatchers.io) {
        if (!dataDir.exists()) return@withContext emptyList()
        dataDir.listFiles { f ->
            f.isFile && f.name.lowercase().endsWith(".csv") && !f.name.startsWith(".")
        }.orEmpty()
            .map { it.name.dropLast(4) }
            .sorted()
    }

    override suspend fun importCsvFromStream(
        displayName: String,
        input: InputStream
    ): Result<String> = withContext(dispatchers.io) {
        runCatching {
            if (!dataDir.exists()) dataDir.mkdirs()
            val safeName = sanitizeCsvFileName(displayName)
            val target = File(dataDir, safeName)
            val canonicalBase = dataDir.canonicalFile
            val canonicalTarget = target.canonicalFile
            require(canonicalTarget.parentFile == canonicalBase) {
                "Path CSV tidak valid"
            }
            copyStreamAtomically(input = input, target = target, maxBytes = MAX_CSV_BYTES)
            safeName
        }
    }

    private fun copyStreamAtomically(
        input: InputStream,
        target: File,
        maxBytes: Long
    ) {
        val tmp = File(target.parentFile ?: dataDir, "${target.name}.tmp")
        var total = 0L
        try {
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalArgumentException("Ukuran CSV melebihi batas 50 MB")
                    }
                    out.write(buf, 0, read)
                }
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (total == 0L) {
                throw IllegalArgumentException("Berkas CSV kosong")
            }
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "Gagal memindahkan CSV ke ${target.name}" }
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    companion object {
        private const val TAG = "FileDatasetRepo"
        private const val ASSET_DATASETS_DIR = "midgard/datasets"
        private const val MAX_CSV_BYTES = 50L * 1024L * 1024L

        fun sanitizeCsvFileName(rawName: String): String {
            require(!rawName.contains("..") && rawName.isNotBlank()) {
                "Nama berkas CSV tidak valid"
            }
            val base = rawName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .trim()
            require(base.isNotEmpty()) {
                "Nama berkas CSV tidak valid"
            }
            val withoutExt = if (base.lowercase().endsWith(".csv")) {
                base.dropLast(4)
            } else {
                base
            }
            val cleanedStem = withoutExt
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .trim('.')
                .take(64)
                .ifEmpty { "dataset_${System.currentTimeMillis()}" }
            return "$cleanedStem.csv"
        }
    }
}
