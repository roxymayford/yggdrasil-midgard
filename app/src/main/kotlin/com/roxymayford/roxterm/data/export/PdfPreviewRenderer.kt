package com.roxymayford.roxterm.data.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Hasil render satu halaman PDF menggunakan Android [PdfRenderer].
 */
sealed interface PdfPageRenderOutcome {
    data class Ready(
        val pageImageFile: File,
        val pageIndex: Int,
        val pageCount: Int
    ) : PdfPageRenderOutcome

    data class Failed(val reason: String) : PdfPageRenderOutcome
}

/**
 * Perender halaman PDF tunggal berbasis [PdfRenderer] di perangkat HP untuk berkas `<= 25 MB`.
 * Menutup seluruh resource native (`Page`, `PdfRenderer`, `ParcelFileDescriptor`, `Bitmap`) secara deterministik.
 */
open class PdfPreviewRenderer(
    private val lruCache: ExportLruCache,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    open suspend fun renderPage(
        localPdfFile: File,
        remotePath: String,
        sizeBytes: Long,
        modifiedAtEpochSec: Long,
        requestedPageIndex: Int
    ): PdfPageRenderOutcome = withContext(dispatchers.io) {
        if (!localPdfFile.isFile || localPdfFile.length() == 0L) {
            return@withContext PdfPageRenderOutcome.Failed("Berkas PDF tidak tersedia atau kosong.")
        }

        val pageKeyCandidate = lruCache.buildCacheFileName(
            remotePath = remotePath,
            sizeBytes = sizeBytes,
            modifiedAtEpochSec = modifiedAtEpochSec,
            variant = "pdf_p${requestedPageIndex.coerceAtLeast(0)}",
            extension = "jpg"
        )

        var bitmap: Bitmap? = null
        try {
            ParcelFileDescriptor.open(localPdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) {
                        return@withContext PdfPageRenderOutcome.Failed("Berkas PDF tidak memiliki halaman.")
                    }
                    val safeIndex = MediaPreviewPolicy.clampPageIndex(requestedPageIndex, pageCount)
                    val resolvedKey = if (safeIndex == requestedPageIndex) {
                        pageKeyCandidate
                    } else {
                        lruCache.buildCacheFileName(
                            remotePath = remotePath,
                            sizeBytes = sizeBytes,
                            modifiedAtEpochSec = modifiedAtEpochSec,
                            variant = "pdf_p$safeIndex",
                            extension = "jpg"
                        )
                    }

                    lruCache.getIfPresent(resolvedKey)?.let { cachedImage ->
                        return@withContext PdfPageRenderOutcome.Ready(
                            pageImageFile = cachedImage,
                            pageIndex = safeIndex,
                            pageCount = pageCount
                        )
                    }

                    renderer.openPage(safeIndex).use { page ->
                        val dims = MediaPreviewPolicy.computePdfRenderDimensions(page.width, page.height)
                            ?: return@withContext PdfPageRenderOutcome.Failed("Dimensi halaman PDF tidak valid.")
                        val rendered = Bitmap.createBitmap(
                            dims.widthPx,
                            dims.heightPx,
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap = rendered
                        Canvas(rendered).drawColor(Color.WHITE)
                        page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val tmpFile = lruCache.allocateTempFile("pdf_page")
                        FileOutputStream(tmpFile, false).use { out ->
                            rendered.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                        }
                        val cachedFile = lruCache.putFile(resolvedKey, tmpFile)
                        PdfPageRenderOutcome.Ready(
                            pageImageFile = cachedFile,
                            pageIndex = safeIndex,
                            pageCount = pageCount
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            PdfPageRenderOutcome.Failed(MediaPreviewPolicy.mapPdfFailureReason(t))
        } finally {
            bitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    private companion object {
        const val JPEG_QUALITY = 88
    }
}
