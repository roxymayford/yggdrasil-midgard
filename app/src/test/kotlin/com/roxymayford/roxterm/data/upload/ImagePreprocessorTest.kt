package com.roxymayford.roxterm.data.upload

import androidx.exifinterface.media.ExifInterface
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class ImagePreprocessorTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `maps all EXIF orientation constants to geometric transforms`() {
        assertEquals(
            OrientationTransform(degrees = 0f),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_NORMAL)
        )
        assertEquals(
            OrientationTransform(degrees = 90f),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_ROTATE_90)
        )
        assertEquals(
            OrientationTransform(degrees = 180f),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_ROTATE_180)
        )
        assertEquals(
            OrientationTransform(degrees = 270f),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_ROTATE_270)
        )
        assertEquals(
            OrientationTransform(degrees = 0f, flipHorizontal = true),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        )
        assertEquals(
            OrientationTransform(degrees = 0f, flipVertical = true),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_FLIP_VERTICAL)
        )
        assertEquals(
            OrientationTransform(degrees = 90f, flipHorizontal = true),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_TRANSPOSE)
        )
        assertEquals(
            OrientationTransform(degrees = 270f, flipHorizontal = true),
            ImagePreprocessor.orientationToTransform(ExifInterface.ORIENTATION_TRANSVERSE)
        )
    }

    @Test
    fun `computes proportional scaled dimensions and power-of-two sample sizes`() {
        assertEquals(
            1568 to 784,
            ImagePreprocessor.computeScaledDimensions(4000, 2000, UploadQuotaPolicy.IMAGE_RESIZE_MAX_DIM_PX)
        )
        assertEquals(
            1045 to 1568,
            ImagePreprocessor.computeScaledDimensions(2000, 3000, UploadQuotaPolicy.IMAGE_RESIZE_MAX_DIM_PX)
        )
        assertEquals(
            800 to 600,
            ImagePreprocessor.computeScaledDimensions(800, 600, UploadQuotaPolicy.IMAGE_RESIZE_MAX_DIM_PX)
        )
        assertEquals(2, ImagePreprocessor.computeInSampleSize(4000, 3000, 1568))
        assertEquals(1, ImagePreprocessor.computeInSampleSize(1200, 900, 1568))
    }

    @Test
    fun `detects multi-frame animated GIF separately from single-frame GIF and PNG`() {
        val animatedGif = tempDir.resolve("anim.gif").toFile().apply {
            val gce = byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x00, 0x0A, 0x00, 0x00, 0x00)
            writeBytes("GIF89a".toByteArray(Charsets.US_ASCII) + gce + byteArrayOf(0x2C) + gce + byteArrayOf(0x3B))
        }
        val staticGif = tempDir.resolve("still.gif").toFile().apply {
            val gce = byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x00, 0x00, 0x00, 0x00, 0x00)
            writeBytes("GIF89a".toByteArray(Charsets.US_ASCII) + gce + byteArrayOf(0x2C, 0x3B))
        }
        val pngFile = tempDir.resolve("sample.png").toFile().apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        }

        assertTrue(ImagePreprocessor.isAnimatedGifFile(animatedGif))
        assertFalse(ImagePreprocessor.isAnimatedGifFile(staticGif))
        assertFalse(ImagePreprocessor.isAnimatedGifFile(pngFile))
    }

    @Test
    fun `preserves animated GIF when resize1568 is disabled`() = runTest {
        val staging = tempDir.resolve("t1_20261116-120000_ab12.gif").toFile()
        val gce = byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x00, 0x0A, 0x00, 0x00, 0x00)
        val rawGif = "GIF89a".toByteArray(Charsets.US_ASCII) + gce + gce + byteArrayOf(0x3B)
        staging.writeBytes(rawGif)

        var backendInvoked = false
        val fakeBackend = object : MediaBitmapBackend {
            override fun decodeTransformAndWriteClean(
                sourceFile: File,
                outputFile: File,
                transform: OrientationTransform,
                maxLongestPx: Int?,
                preferPng: Boolean
            ): EncodedImageInfo? {
                backendInvoked = true
                return null
            }

            override fun generateThumbnail(
                sourceFile: File,
                thumbOutputFile: File,
                isVideo: Boolean,
                transform: OrientationTransform,
                maxLongestPx: Int
            ): Boolean = true
        }

        val preprocessor = ImagePreprocessor(
            thumbsDir = tempDir.resolve("thumbs").toFile(),
            bitmapBackend = fakeBackend,
            dispatchers = testDispatchers
        )
        val result = preprocessor.preprocessImageForUpload(
            stagingFile = staging,
            currentSafeName = "20261116-120000_ab12.gif",
            currentMimeType = "image/gif",
            stripExifAndGps = true,
            resize1568 = false
        )

        assertFalse(backendInvoked)
        assertEquals("image/gif", result.updatedMimeType)
        assertEquals("20261116-120000_ab12.gif", result.updatedSafeName)
        assertFalse(result.exifStripped)
        assertNull(result.resizedMaxPx)
        assertEquals(rawGif.size.toLong(), result.updatedSizeBytes)
        assertTrue(result.updatedSha256.length == 64)
    }

    @Test
    fun `rewrites PNG to clean 1568px JPEG, updates extension and SHA-256, and deletes old staging file`() = runTest {
        val stagingDir = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val originalStaging = File(stagingDir, "task123_20261116-120000_cd34.png").apply {
            writeBytes("raw-png-with-metadata".toByteArray())
        }
        val cleanPayload = "clean-resized-jpeg-bytes".toByteArray()
        var capturedMaxPx: Int? = null
        var capturedPreferPng = true

        val fakeBackend = object : MediaBitmapBackend {
            override fun decodeTransformAndWriteClean(
                sourceFile: File,
                outputFile: File,
                transform: OrientationTransform,
                maxLongestPx: Int?,
                preferPng: Boolean
            ): EncodedImageInfo {
                capturedMaxPx = maxLongestPx
                capturedPreferPng = preferPng
                outputFile.writeBytes(cleanPayload)
                return EncodedImageInfo(mimeType = "image/jpeg", extension = "jpg", width = 1568, height = 882)
            }

            override fun generateThumbnail(
                sourceFile: File,
                thumbOutputFile: File,
                isVideo: Boolean,
                transform: OrientationTransform,
                maxLongestPx: Int
            ): Boolean = true
        }

        val preprocessor = ImagePreprocessor(
            thumbsDir = tempDir.resolve("thumbs").toFile(),
            bitmapBackend = fakeBackend,
            dispatchers = testDispatchers
        )
        val res = preprocessor.preprocessImageForUpload(
            stagingFile = originalStaging,
            currentSafeName = "20261116-120000_cd34.png",
            currentMimeType = "image/png",
            stripExifAndGps = true,
            resize1568 = true
        )

        assertEquals(1568, capturedMaxPx)
        assertFalse(capturedPreferPng)
        assertEquals("20261116-120000_cd34.jpg", res.updatedSafeName)
        assertEquals("image/jpeg", res.updatedMimeType)
        assertEquals(cleanPayload.size.toLong(), res.updatedSizeBytes)
        assertTrue(res.exifStripped)
        assertEquals(1568, res.resizedMaxPx)
        assertTrue(res.updatedStagingFile.isFile)
        assertFalse(originalStaging.exists())
        assertEquals(ImagePreprocessor.computeFileSha256(res.updatedStagingFile), res.updatedSha256)
    }

    @Test
    fun `creates thumbnail inside thumbsDir and only deletes paths within thumbsDir`() = runTest {
        val thumbsDir = tempDir.resolve("upload_thumbs").toFile()
        val source = tempDir.resolve("clip.mp4").toFile().apply { writeBytes("fake-mp4".toByteArray()) }
        val outsideFile = tempDir.resolve("keep_me.txt").toFile().apply { writeText("do not delete") }

        val fakeBackend = object : MediaBitmapBackend {
            override fun decodeTransformAndWriteClean(
                sourceFile: File,
                outputFile: File,
                transform: OrientationTransform,
                maxLongestPx: Int?,
                preferPng: Boolean
            ): EncodedImageInfo? = null

            override fun generateThumbnail(
                sourceFile: File,
                thumbOutputFile: File,
                isVideo: Boolean,
                transform: OrientationTransform,
                maxLongestPx: Int
            ): Boolean {
                assertTrue(isVideo)
                assertEquals(UploadQuotaPolicy.THUMBNAIL_MAX_DIM_PX, maxLongestPx)
                thumbOutputFile.writeBytes("jpeg-thumb".toByteArray())
                return true
            }
        }

        val preprocessor = ImagePreprocessor(thumbsDir, fakeBackend, testDispatchers)
        val thumbPath = preprocessor.createThumbnail(
            taskId = "task-u4",
            sourceFile = source,
            isVideo = true
        )

        assertNotNull(thumbPath)
        assertTrue(File(thumbPath!!).isFile)

        preprocessor.deleteThumbnail(outsideFile.absolutePath)
        assertTrue(outsideFile.exists())

        preprocessor.deleteThumbnail(thumbPath)
        assertFalse(File(thumbPath).exists())
    }
}
