package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.withContext

/**
 * Matematika murni generator *Normal Map* prosedural (0 MB aset APK) menggunakan filter Sobel 3×3
 * atas luminance piksel + bevel tepi alpha agar sprite pixel art (Devil, Yggdrasil, NPC, ubin)
 * memiliki lengkungan permukaan 3D alami untuk pencahayaan per-pixel di mode `MAX`.
 */
object NormalMapMath {

    /**
     * Menghasilkan array piksel ARGB normal map `(R=Nx, G=Ny, B=Nz, A=alphaAsli)` dari piksel ARGB sumber.
     */
    fun generateNormalPixels(
        srcArgb: IntArray,
        width: Int,
        height: Int,
        strength: Float = 2.2f
    ): IntArray {
        val out = IntArray(srcArgb.size)
        if (width <= 0 || height <= 0 || srcArgb.size < width * height) return out

        val heightField = FloatArray(width * height)
        for (i in 0 until width * height) {
            val c = srcArgb[i]
            val a = ((c ushr 24) and 0xFF) / 255f
            if (a <= 0.02f) {
                heightField[i] = 0f
            } else {
                val r = ((c ushr 16) and 0xFF) / 255f
                val g = ((c ushr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                // Tambah tinggi dasar 0.45 saat solid sehingga tepi transparan otomatis membentuk bevel 3D.
                heightField[i] = (0.45f + 0.55f * luma) * a
            }
        }

        for (y in 0 until height) {
            val yUp = (y - 1).coerceAtLeast(0)
            val yDown = (y + 1).coerceAtMost(height - 1)
            val row = y * width
            val rowUp = yUp * width
            val rowDown = yDown * width
            for (x in 0 until width) {
                val idx = row + x
                val alphaByte = (srcArgb[idx] ushr 24) and 0xFF
                if (alphaByte == 0) {
                    out[idx] = 0x008080FF
                    continue
                }
                val xLeft = (x - 1).coerceAtLeast(0)
                val xRight = (x + 1).coerceAtMost(width - 1)

                val tl = heightField[rowUp + xLeft]
                val t = heightField[rowUp + x]
                val tr = heightField[rowUp + xRight]
                val l = heightField[row + xLeft]
                val r = heightField[row + xRight]
                val bl = heightField[rowDown + xLeft]
                val b = heightField[rowDown + x]
                val br = heightField[rowDown + xRight]

                val dX = (tr + 2f * r + br) - (tl + 2f * l + bl)
                val dY = (bl + 2f * b + br) - (tl + 2f * t + tr)

                val nx = -dX * strength
                val ny = -dY * strength
                val nz = 1.0f
                val invLen = 1f / sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()

                val rByte = (((nx * invLen) * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val gByte = (((ny * invLen) * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                val bByte = (((nz * invLen) * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255)
                out[idx] = (alphaByte shl 24) or (rByte shl 16) or (gByte shl 8) or bByte
            }
        }
        return out
    }
}

/**
 * Cache *lazy* normal map prosedural yang dibangun sekali di `Dispatchers.Default` hanya ketika
 * mode `MAX` (Android 13+) diaktifkan, serta langsung dibebaskan saat pengguna keluar dari mode `MAX`.
 */
class ProceduralNormalMapCache(
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {
    private val cache = ConcurrentHashMap<String, Bitmap>()

    @Volatile
    private var preparedBundleIdentity: Int = 0

    fun getNormalBitmap(key: String): Bitmap? = cache[key]

    /**
     * Memanggang normal map untuk sprite kunci (`devil`, `yggdrasil`, `butler`, `erebus`,
     * serta bot roster aktif) di thread background tanpa mengganggu loop 60 Hz.
     */
    suspend fun ensureBuiltForBundle(bundle: WorldSpriteBundle) {
        val identity = System.identityHashCode(bundle)
        if (preparedBundleIdentity == identity && cache.isNotEmpty()) return

        withContext(dispatchers.default) {
            if (preparedBundleIdentity == identity && cache.isNotEmpty()) return@withContext
            clear()
            try {
                bundle.yggdrasilAtlas?.bodySheet?.let { sheet ->
                    putGenerated("yggdrasil", sheet, strength = 2.0f)
                }
                for ((id, atlas) in bundle.characters) {
                    val strength = if (id == "devil" || id == "devil_unarmed") 2.4f else 2.1f
                    putGenerated(id, atlas.bodySheet, strength = strength)
                }
                preparedBundleIdentity = identity
                SafeLogger.d(TAG, "Procedural normal map cache siap (${cache.size} sheet)")
            } catch (error: RuntimeException) {
                SafeLogger.w(TAG, "Gagal membangun cache normal map prosedural", error)
            }
        }
    }

    private fun putGenerated(key: String, source: ImageBitmap, strength: Float) {
        val srcAndroid = source.asAndroidBitmap()
        val w = srcAndroid.width
        val h = srcAndroid.height
        if (w <= 0 || h <= 0) return
        val pixels = IntArray(w * h)
        srcAndroid.getPixels(pixels, 0, w, 0, 0, w, h)
        val normalPixels = NormalMapMath.generateNormalPixels(pixels, w, h, strength)
        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(normalPixels, 0, w, 0, 0, w, h)
        cache[key] = outBmp
    }

    fun clear() {
        val values = cache.values.toList()
        cache.clear()
        preparedBundleIdentity = 0
        for (bmp in values) {
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
    }

    companion object {
        private const val TAG = "ProceduralNormalMap"
    }
}
