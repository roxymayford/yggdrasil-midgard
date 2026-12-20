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
 * Mengelola salinan dataset contoh offline (`assets/midgard/datasets/`) serta import CSV/Excel
 * dari SAF ke direktori kerja kernel (`filesDir/midgard/data/`).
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
            if (!isSupportedDatasetFileName(fileName)) continue
            val target = File(dataDir, fileName)
            if (target.exists() && target.length() > 0L) continue
            runCatching {
                appContext.assets.open("$ASSET_DATASETS_DIR/$fileName").use { input ->
                    copyStreamAtomically(input = input, target = target, maxBytes = MAX_DATASET_BYTES)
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

    override suspend fun listLocalDatasetSchemas(): List<LocalDatasetSchema> = withContext(dispatchers.io) {
        listDatasetFilesLocked().map { file ->
            runCatching {
                DatasetSchemaParser.parseFile(file)
            }.getOrElse { err ->
                SafeLogger.w(TAG, "Failed parsing dataset schema for ${file.name}", err)
                LocalDatasetSchema(fileName = file.name)
            }
        }
    }

    override suspend fun importCsvFromStream(
        displayName: String,
        input: InputStream
    ): Result<String> = withContext(dispatchers.io) {
        runCatching {
            if (!dataDir.exists()) dataDir.mkdirs()
            val safeName = sanitizeDatasetFileName(displayName)
            val target = File(dataDir, safeName)
            val canonicalBase = dataDir.canonicalFile
            val canonicalTarget = target.canonicalFile
            require(canonicalTarget.parentFile == canonicalBase) {
                "Path dataset tidak valid"
            }
            copyStreamAtomically(input = input, target = target, maxBytes = MAX_DATASET_BYTES)
            safeName
        }
    }

    private fun listDatasetFilesLocked(): List<File> {
        if (!dataDir.exists()) return emptyList()
        return dataDir.listFiles { f ->
            f.isFile && !f.name.startsWith(".") && isSupportedDatasetFileName(f.name)
        }.orEmpty().sortedBy { it.name.lowercase() }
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
                        throw IllegalArgumentException("Ukuran berkas dataset melebihi batas 50 MB")
                    }
                    out.write(buf, 0, read)
                }
                out.flush()
                runCatching { out.fd.sync() }
            }
            if (total == 0L) {
                throw IllegalArgumentException("Berkas dataset kosong")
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
                check(tmp.renameTo(target)) { "Gagal memindahkan dataset ke ${target.name}" }
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    companion object {
        private const val TAG = "FileDatasetRepo"
        private const val ASSET_DATASETS_DIR = "midgard/datasets"
        private const val MAX_DATASET_BYTES = 50L * 1024L * 1024L
        private val SUPPORTED_EXTENSIONS = listOf(".csv", ".xlsx", ".xls")

        fun isSupportedDatasetFileName(name: String): Boolean {
            val lower = name.lowercase()
            return SUPPORTED_EXTENSIONS.any { lower.endsWith(it) }
        }

        private fun stripSupportedExtension(name: String): Pair<String, String?> {
            val lower = name.lowercase()
            for (ext in SUPPORTED_EXTENSIONS) {
                if (lower.endsWith(ext)) {
                    return name.dropLast(ext.length) to ext
                }
            }
            return name to null
        }

        fun sanitizeDatasetFileName(rawName: String): String {
            require(!rawName.contains("..") && rawName.isNotBlank()) {
                "Nama berkas dataset tidak valid"
            }
            val base = rawName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .trim()
            require(base.isNotEmpty()) {
                "Nama berkas dataset tidak valid"
            }
            val (withoutExt, matchedExt) = stripSupportedExtension(base)
            val ext = matchedExt ?: ".csv"
            val cleanedStem = withoutExt
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .trim('.')
                .take(64)
                .ifEmpty { "dataset_${System.currentTimeMillis()}" }
            return "$cleanedStem$ext"
        }

        fun sanitizeCsvFileName(rawName: String): String = sanitizeDatasetFileName(rawName)
    }
}
