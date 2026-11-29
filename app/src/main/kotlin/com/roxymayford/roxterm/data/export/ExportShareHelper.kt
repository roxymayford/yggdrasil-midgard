package com.roxymayford.roxterm.data.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.text.OutboxSanitizer
import com.roxymayford.roxterm.domain.model.DownloadQuotaPolicy
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import java.io.File

/**
 * Hasil persiapan Intent Android (`Buka` / `Bagikan`) agar tidak pernah membuka berkas berisiko
 * dan memakai `FileProvider` + `FLAG_GRANT_READ_URI_PERMISSION` sebagai fallback aman.
 */
sealed interface ExportIntentLaunchResult {
    data object Launched : ExportIntentLaunchResult
    data class Blocked(val reason: String) : ExportIntentLaunchResult
    data class Failed(val reason: String) : ExportIntentLaunchResult
}

/**
 * Pengelola aksi eksplisit pengguna **"Buka"** dan **"Bagikan"** untuk berkas yang telah
 * tersimpan di `MediaStore.Downloads` atau diekspor melalui `FileProvider` (`${applicationId}.fileprovider`).
 */
object ExportShareHelper {

    private const val TAG = "ExportShareHelper"
    private const val SHARE_CACHE_DIR = "export_share"
    private const val MAX_FALLBACK_COPY_BYTES = 100L * 1024L * 1024L

    /**
     * Membuka berkas terunduh lewat Share/Open Chooser Android.
     * Menolak keras jika [item.isRisky] bernilai `true` (`Q11`: hanya aksi Bagikan untuk file berisiko).
     */
    fun openSavedDownload(context: Context, item: DownloadTaskItem): ExportIntentLaunchResult {
        if (!DownloadQuotaPolicy.canOpenDirectly(item.isRisky)) {
            return ExportIntentLaunchResult.Blocked(
                "File berisiko (.apk/.sh/eksekusi) tidak dapat dibuka langsung dari RoxTerm. Gunakan tombol Bagikan."
            )
        }
        val uri = resolveShareableUri(context, item)
            ?: return ExportIntentLaunchResult.Failed("Berkas tersimpan tidak lagi tersedia atau tidak dapat dibaca.")

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launchChooser(
            context = context,
            targetIntent = viewIntent,
            chooserTitle = "Buka ${item.savedDisplayName.ifBlank { item.sanitizedFileName }}"
        )
    }

    /**
     * Membagikan berkas terunduh via Android Share Sheet (`Intent.ACTION_SEND`) lengkap dengan
     * `ClipData` dan `FLAG_GRANT_READ_URI_PERMISSION`.
     */
    fun shareSavedDownload(context: Context, item: DownloadTaskItem): ExportIntentLaunchResult {
        val uri = resolveShareableUri(context, item)
            ?: return ExportIntentLaunchResult.Failed("Berkas tersimpan tidak ditemukan untuk dibagikan.")

        val displayName = item.savedDisplayName.ifBlank { item.sanitizedFileName }
        val mime = item.mimeType.ifBlank { "*/*" }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, displayName)
            clipData = ClipData.newRawUri(displayName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launchChooser(
            context = context,
            targetIntent = sendIntent,
            chooserTitle = "Bagikan $displayName"
        )
    }

    /**
     * Membersihkan salinan cache fallback `filesDir/export_share/` agar penyimpanan tidak menumpuk.
     */
    fun cleanupShareCache(context: Context) {
        val shareDir = File(context.applicationContext.filesDir, SHARE_CACHE_DIR)
        if (!shareDir.isDirectory) return
        shareDir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    private fun resolveShareableUri(context: Context, item: DownloadTaskItem): Uri? {
        val rawUri = item.savedMediaUri?.takeIf { it.isNotBlank() } ?: return null
        val parsed = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return null
        if (parsed.scheme == "file") {
            val filePath = parsed.path?.let { File(it) } ?: return null
            return copyToFileProviderUri(context, item, sourceFile = filePath, sourceUri = null)
        }
        val canOpenMedia = runCatching {
            context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false
        }.getOrDefault(false)
        if (canOpenMedia) {
            return parsed
        }
        return copyToFileProviderUri(context, item, sourceFile = null, sourceUri = parsed)
    }

    private fun copyToFileProviderUri(
        context: Context,
        item: DownloadTaskItem,
        sourceFile: File?,
        sourceUri: Uri?
    ): Uri? {
        val appCtx = context.applicationContext
        val shareDir = File(appCtx.filesDir, SHARE_CACHE_DIR)
        shareDir.mkdirs()
        val safeName = OutboxSanitizer.sanitizeLocalSaveFileName(
            item.savedDisplayName.ifBlank { item.sanitizedFileName }
        )
        val taskDir = File(shareDir, item.taskId.ifBlank { "item" })
        taskDir.mkdirs()
        val destFile = File(taskDir, safeName)

        if (!destFile.isFile) {
            if (item.totalBytes > MAX_FALLBACK_COPY_BYTES) {
                SafeLogger.w(TAG, "Skipping FileProvider copy fallback for large file (${item.totalBytes} bytes)")
                return sourceUri
            }
            val copied = runCatching {
                when {
                    sourceFile != null && sourceFile.isFile -> {
                        sourceFile.inputStream().use { input ->
                            destFile.outputStream().use { output -> input.copyTo(output) }
                        }
                        true
                    }
                    sourceUri != null -> {
                        appCtx.contentResolver.openInputStream(sourceUri)?.use { input ->
                            destFile.outputStream().use { output -> input.copyTo(output) }
                            true
                        } ?: false
                    }
                    else -> false
                }
            }.getOrDefault(false)
            if (!copied) return null
        }

        return runCatching {
            FileProvider.getUriForFile(
                appCtx,
                "${appCtx.packageName}.fileprovider",
                destFile
            )
        }.onFailure { err ->
            SafeLogger.w(TAG, "FileProvider.getUriForFile failed", err)
        }.getOrNull()
    }

    private fun launchChooser(
        context: Context,
        targetIntent: Intent,
        chooserTitle: String
    ): ExportIntentLaunchResult {
        val chooser = Intent.createChooser(targetIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(chooser)
            ExportIntentLaunchResult.Launched
        } catch (e: Exception) {
            SafeLogger.w(TAG, "Failed launching export chooser", e)
            ExportIntentLaunchResult.Failed(
                "Tidak ada aplikasi yang dapat menangani berkas ini di perangkat Anda."
            )
        }
    }
}
