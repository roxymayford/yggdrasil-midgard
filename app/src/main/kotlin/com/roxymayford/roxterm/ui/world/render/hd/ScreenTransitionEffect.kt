package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.navigation.RoxRoutes
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Fungsi matematika murni tanpa dependensi Android untuk transisi pixelate & portal dissolve
 * antar layar **Dunia Game (`WORLD`)** dan **Terminal PTY (`TERMINAL_PATTERN`)**.
 */
internal object ScreenTransitionMath {

    const val TRANSITION_DURATION_MS: Int = 300
    const val MAX_PIXEL_BLOCK_PX: Float = 18f

    private fun isTerminalRoute(route: String?): Boolean =
        route == RoxRoutes.TERMINAL_PATTERN || (route?.startsWith("terminal/") == true)

    /** Mengembalikan `true` hanya ketika perpindahan rute terjadi langsung antara `WORLD` dan `TERMINAL`. */
    fun isWorldTerminalTransition(fromRoute: String?, toRoute: String?): Boolean {
        if (fromRoute == null || toRoute == null) return false
        return (fromRoute == RoxRoutes.WORLD && isTerminalRoute(toRoute)) ||
            (isTerminalRoute(fromRoute) && toRoute == RoxRoutes.WORLD)
    }

    /** Arah transisi (`+1f` masuk Terminal, `-1f` kembali ke Dunia). */
    fun transitionDirection(fromRoute: String?, toRoute: String?): Float =
        if (fromRoute == RoxRoutes.WORLD && isTerminalRoute(toRoute)) 1f else -1f

    /** Kurva lonceng intensitas transisi (`0f` pada ujung `0f`/`1f`, puncak `1f` pada `0.5f`). */
    fun computeTransitionIntensity(progress: Float): Float =
        sin(progress.coerceIn(0f, 1f) * PI).toFloat().coerceIn(0f, 1f)

    /** Ukuran blok piksel mosaik pada progres tertentu (`1f` di tepi, [maxBlockPx] di puncak). */
    fun computePixelBlockSizePx(
        progress: Float,
        maxBlockPx: Float = MAX_PIXEL_BLOCK_PX
    ): Float {
        val intensity = computeTransitionIntensity(progress)
        val safeMax = maxOf(1f, maxBlockPx)
        return 1f + (safeMax - 1f) * (intensity * intensity)
    }

    /** Memastikan preferensi aksesibilitas `reducedMotion` melewati efek pixelate/dissolve. */
    fun shouldSkipTransition(reducedMotion: Boolean): Boolean = reducedMotion
}

private interface ScreenTransitionShaderBridge {
    val isAvailable: Boolean

    fun buildRenderEffect(
        width: Float,
        height: Float,
        progress: Float,
        direction: Float
    ): ComposeRenderEffect?
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslScreenTransitionBackend : ScreenTransitionShaderBridge {
    private val shader: RuntimeShader? = try {
        RuntimeShader(HdShaderSources.SCREEN_TRANSITION_PIXELATE_AGSL)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi AGSL shader transisi layar, pakai fallback Canvas", error)
        null
    }

    override val isAvailable: Boolean = shader != null

    override fun buildRenderEffect(
        width: Float,
        height: Float,
        progress: Float,
        direction: Float
    ): ComposeRenderEffect? {
        val runtimeShader = shader ?: return null
        if (width <= 1f || height <= 1f || progress <= 0.002f || progress >= 0.998f) {
            return null
        }
        runtimeShader.setFloatUniform("iResolution", width, height)
        runtimeShader.setFloatUniform("iProgress", progress.coerceIn(0f, 1f))
        runtimeShader.setFloatUniform("iDirection", direction)
        runtimeShader.setFloatUniform("iMaxBlockPx", ScreenTransitionMath.MAX_PIXEL_BLOCK_PX)
        return try {
            AndroidRenderEffect
                .createRuntimeShaderEffect(runtimeShader, "iContent")
                .asComposeRenderEffect()
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal membangun RenderEffect transisi layar", error)
            null
        }
    }

    companion object {
        private const val TAG = "AgslScreenTransition"
    }
}

/**
 * Pengontrol transisi shader Pixelate + Portal Dissolve untuk `NavHost` (`WORLD <-> TERMINAL`).
 *
 * - Android 13+ (API 33+): menerapkan GPU `RenderEffect` langsung di layer komposit `NavHost`.
 * - Android 10–12 (API 29–32): menggambar tirai Bayer *pixel-block dissolve* nol-alokasi di atas layar.
 */
class ScreenTransitionEffectController(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: ScreenTransitionShaderBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslScreenTransitionBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private val voidColor = Color(0xFF0D0817)
    private val portalCyanColor = Color(0xFF40E0FF)
    private val portalGoldColor = Color(0xFFFFD13D)

    val supportsGpuPixelate: Boolean
        get() = agslBridge != null

    fun buildRenderEffect(
        width: Float,
        height: Float,
        progress: Float,
        direction: Float
    ): ComposeRenderEffect? =
        agslBridge?.buildRenderEffect(width, height, progress, direction)

    /** Fallback API 29–32: tirai blok piksel Bayer 4×4 nol alokasi yang larut masuk/keluar di puncak transisi. */
    fun drawFallbackPixelDissolveOverlay(
        drawScope: DrawScope,
        progress: Float,
        direction: Float
    ) {
        val intensity = ScreenTransitionMath.computeTransitionIntensity(progress)
        if (intensity <= 0.02f) return

        val width = drawScope.size.width
        val height = drawScope.size.height
        if (width <= 1f || height <= 1f) return

        val blockSize = maxOf(16f, ScreenTransitionMath.computePixelBlockSizePx(progress, maxBlockPx = 28f))
        val cols = ceil((width / blockSize).toDouble()).toInt().coerceIn(1, MAX_FALLBACK_GRID_COLS)
        val rows = ceil((height / blockSize).toDouble()).toInt().coerceIn(1, MAX_FALLBACK_GRID_ROWS)
        val cellW = width / cols.toFloat()
        val cellH = height / rows.toFloat()
        val sparkColor = if (direction >= 0f) portalCyanColor else portalGoldColor

        for (r in 0 until rows) {
            val y = r * cellH
            val rowMod = (r and 3) * 4
            for (c in 0 until cols) {
                val threshold = BAYER_4X4_NORM[rowMod + (c and 3)]
                val diff = intensity - threshold
                if (diff > -0.08f) {
                    val x = c * cellW
                    if (diff >= 0.04f) {
                        val blockAlpha = (diff * 1.15f * intensity).coerceIn(0f, 0.88f)
                        drawScope.drawRect(
                            color = voidColor,
                            topLeft = Offset(x, y),
                            size = Size(cellW + 0.5f, cellH + 0.5f),
                            alpha = blockAlpha
                        )
                    } else {
                        val sparkAlpha = (0.48f * intensity).coerceIn(0f, 0.55f)
                        drawScope.drawRect(
                            color = sparkColor,
                            topLeft = Offset(x, y),
                            size = Size(cellW + 0.5f, cellH + 0.5f),
                            alpha = sparkAlpha,
                            blendMode = BlendMode.Plus
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_FALLBACK_GRID_COLS = 36
        private const val MAX_FALLBACK_GRID_ROWS = 48
        private val BAYER_4X4_NORM = floatArrayOf(
            0f / 16f, 8f / 16f, 2f / 16f, 10f / 16f,
            12f / 16f, 4f / 16f, 14f / 16f, 6f / 16f,
            3f / 16f, 11f / 16f, 1f / 16f, 9f / 16f,
            15f / 16f, 7f / 16f, 13f / 16f, 5f / 16f
        )
    }
}
