package com.roxymayford.roxterm.data.export

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.SavedMediaResult
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Abstraksi penyimpanan akhir berkas unduhan agar logika penamaan, bentrok ` (1)`, dan subdirektori
 * dapat diuji secara deterministik di JVM maupun dijalankan di Android `MediaStore.Downloads`.
 */
fun interface DownloadsStorageBackend {
    fun saveToDownloads(
        sourceFile: File,
        relativeDirPath: String,
        requestedDisplayName: String,
        mimeType: String
    ): SavedMediaResult

    /**
     * Memeriksa apakah berkas hasil unduhan masih ada di lokasi penyimpanan lokal.
     */
    fun isUriAccessible(uriString: String): Boolean = true
}

/**
 * Implementasi produksi Android (`minSdk 29+`) yang menulis berkas secara atomik (`IS_PENDING = 1 -> 0`)
 * ke `MediaStore.Downloads` (`Download/roxterm/<agent>/...`) tanpa izin `WRITE_EXTERNAL_STORAGE`.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class MediaStoreDownloadsBackend(
    context: Context
) : DownloadsStorageBackend {

    private val resolver: ContentResolver = context.applicationContext.contentResolver

    override fun saveToDownloads(
        sourceFile: File,
        relativeDirPath: String,
        requestedDisplayName: String,
        mimeType: String
    ): SavedMediaResult {
        val collectionUri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val existingNames = queryExistingNamesInRelativeDir(collectionUri, relativeDirPath)
        val resolvedName = OutboxSanitizer.resolveCollisionFileName(requestedDisplayName, existingNames)

        val insertValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, resolvedName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDirPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, insertValues)
            ?: throw IOException("MediaStore gagal membuat entri unduhan baru.")

        try {
            val outStream = resolver.openOutputStream(itemUri, "w")
                ?: throw IOException("Gagal membuka OutputStream MediaStore Downloads.")
            outStream.use { output ->
                sourceFile.inputStream().buffered(COPY_BUFFER_BYTES).use { input ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)

            val actualDisplayName = queryDisplayNameOrNull(itemUri) ?: resolvedName
            val actualRelPath = queryRelativePathOrNull(itemUri) ?: relativeDirPath
            return SavedMediaResult(
                contentUri = itemUri.toString(),
                savedDisplayName = actualDisplayName,
                savedRelativePath = actualRelPath,
                mimeType = mimeType
            )
        } catch (error: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw error
        }
    }

    private fun queryExistingNamesInRelativeDir(
        collectionUri: Uri,
        relativeDirPath: String
    ): Set<String> {
        val trimmedNoSlash = relativeDirPath.trimEnd('/')
        val withSlash = "$trimmedNoSlash/"
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection =
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val args = arrayOf(withSlash, trimmedNoSlash)
        val names = HashSet<String>()
        runCatching {
            resolver.query(collectionUri, projection, selection, args, null)?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(nameCol)?.let { names.add(it) }
                    }
                }
            }
        }.onFailure { err ->
            SafeLogger.w(TAG, "Could not query existing MediaStore Downloads names; relying on OS uniqueness", err)
        }
        return names
    }

    private fun queryDisplayNameOrNull(itemUri: Uri): String? {
        return runCatching {
            resolver.query(
                itemUri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (col >= 0 && cursor.moveToFirst()) cursor.getString(col) else null
            }
        }.getOrNull()
    }

    private fun queryRelativePathOrNull(itemUri: Uri): String? {
        return runCatching {
            resolver.query(
                itemUri,
                arrayOf(MediaStore.MediaColumns.RELATIVE_PATH),
                null,
                null,
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                if (col >= 0 && cursor.moveToFirst()) cursor.getString(col) else null
            }
        }.getOrNull()
    }

    /**
     * Memverifikasi apakah URI MediaStore masih ada dan dapat diakses aplikasi.
     */
    override fun isUriAccessible(uriString: String): Boolean = uriExists(uriString)

    fun uriExists(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return runCatching {
            if (ContentUris.parseId(uri) < 0L) return false
            resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use {
                it.count > 0
            } ?: false
        }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "MediaStoreSaver"
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}

/**
 * Backend penyimpanan file lokal deterministik berbasis direktori untuk unit test & integration test JVM.
 */
class DirectoryDownloadsBackend(
    private val downloadsRootDir: File
) : DownloadsStorageBackend {

    override fun saveToDownloads(
        sourceFile: File,
        relativeDirPath: String,
        requestedDisplayName: String,
        mimeType: String
    ): SavedMediaResult {
        val cleanRel = relativeDirPath.trim('/').replace('\\', '/')
        val targetDir = File(downloadsRootDir, cleanRel)
        val canonicalRoot = downloadsRootDir.canonicalFile
        targetDir.mkdirs()
        val canonicalDir = targetDir.canonicalFile
        require(canonicalDir == canonicalRoot || canonicalDir.path.startsWith(canonicalRoot.path + File.separator)) {
            "Path penyimpanan lokal melanggar batas direktori Downloads."
        }

        val existingNames = canonicalDir.listFiles()?.map { it.name }.orEmpty()
        val finalName = OutboxSanitizer.resolveCollisionFileName(requestedDisplayName, existingNames)
        val destFile = File(canonicalDir, finalName)
        sourceFile.inputStream().use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return SavedMediaResult(
            contentUri = destFile.toURI().toString(),
            savedDisplayName = finalName,
            savedRelativePath = if (cleanRel.isEmpty()) "Download/" else "$cleanRel/",
            mimeType = mimeType
        )
    }

    override fun isUriAccessible(uriString: String): Boolean {
        val target = if (uriString.startsWith("file:")) {
            runCatching { File(java.net.URI(uriString)) }.getOrNull()
        } else {
            File(uriString)
        } ?: return false
        return runCatching {
            val canonicalRoot = downloadsRootDir.canonicalFile
            val canonicalTarget = target.canonicalFile
            val insideRoot = canonicalTarget == canonicalRoot ||
                canonicalTarget.path.startsWith(canonicalRoot.path + File.separator)
            insideRoot && canonicalTarget.isFile
        }.getOrDefault(false)
    }
}

/**
 * Penyimpan berkas terverifikasi ke folder `Download/roxterm/<agent>/` di HP dengan sanitasi nama,
 * resolusi bentrok `nama (1).ext`, dan pemetaan MIME akurat.
 */
class FileSaver(
    private val storageBackend: DownloadsStorageBackend,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        storageBackend = MediaStoreDownloadsBackend(context),
        dispatchers = dispatchers
    )

    /**
     * Menyimpan berkas `.part` terverifikasi ke Downloads publik sesuai preferensi subfolder agent.
     */
    suspend fun saveDownloadedPart(
        partFile: File,
        rawFileName: String,
        agentSession: String?,
        relativePath: String,
        perAgentSubfolder: Boolean
    ): Result<SavedMediaResult> = withContext(dispatchers.io) {
        if (!partFile.isFile) {
            return@withContext Result.failure(IOException("Berkas .part lokal tidak ditemukan."))
        }
        val cleanFileName = OutboxSanitizer.sanitizeLocalSaveFileName(rawFileName)
        val normalizedRel = relativePath.trim().trimStart('/')
        val relativeSubdir = if (normalizedRel.contains('/')) {
            normalizedRel.substringBeforeLast('/', "")
        } else {
            ""
        }
        val targetRelativeDir = OutboxSanitizer.formatDownloadsRelativePath(
            agentSession = agentSession,
            relativeSubdir = relativeSubdir,
            perAgentSubfolder = perAgentSubfolder
        )
        val mimeType = OutboxSanitizer.guessMimeTypeFromFileName(cleanFileName)

        runCatching {
            storageBackend.saveToDownloads(
                sourceFile = partFile,
                relativeDirPath = targetRelativeDir,
                requestedDisplayName = cleanFileName,
                mimeType = mimeType
            )
        }
    }

    /**
     * Memverifikasi apakah berkas tersimpan pada [contentUri] masih tersedia di perangkat
     * untuk sinkronisasi riwayat tab Unduhan (`MediaStore.Downloads`).
     */
    suspend fun isSavedFileAccessible(contentUri: String): Boolean = withContext(dispatchers.io) {
        if (contentUri.isBlank()) return@withContext false
        storageBackend.isUriAccessible(contentUri)
    }
}
