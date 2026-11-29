package com.roxymayford.roxterm.ui.navigation

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.PaletteVariant

/**
 * Spesifikasi visual statis untuk satu varian palet sprite karakter pada ruangan 2D.
 */
@Immutable
data class PaletteVariantSpec(
    val variant: PaletteVariant,
    val label: String,
    val accentColor: Color,
    val rimColor: Color
)

/**
 * Utilitas palet varian karakter (Tahap 6 / T6.1) sesuai `SPEC.md` Bagian 11.
 * Menggunakan matriks warna ter-cache agar tidak ada alokasi objek per-frame saat rendering 60fps.
 */
object RoxPaletteVariants {

    const val OFFLINE_SATURATION = 0.25f
    const val OFFLINE_ALPHA = 0.65f

    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    private val defaultSpec = PaletteVariantSpec(
        variant = PaletteVariant.DEFAULT,
        label = "Default",
        accentColor = Color(0xFF304040),
        rimColor = Color(0xFFF8C000)
    )

    private val cyberEnvySpec = PaletteVariantSpec(
        variant = PaletteVariant.CYBER_ENVY,
        label = "Cyber Envy",
        accentColor = Color(0xFF1E2B48),
        rimColor = Color(0xFF28D8E0)
    )

    private val crimsonWrathSpec = PaletteVariantSpec(
        variant = PaletteVariant.CRIMSON_WRATH,
        label = "Crimson Wrath",
        accentColor = Color(0xFF902820),
        rimColor = Color(0xFFF89000)
    )

    // Matriks 4x5 menjaga garis tepi hitam (#080814) tetap pekat sambil menggeser midtone/highlight.
    private val cyberEnvyBaseMatrix = floatArrayOf(
        0.70f, 0.00f, 0.05f, 0.0f, 0.0f,
        0.05f, 0.98f, 0.18f, 0.0f, 0.0f,
        0.10f, 0.22f, 1.18f, 0.0f, 0.0f,
        0.00f, 0.00f, 0.00f, 1.0f, 0.0f
    )

    private val crimsonWrathBaseMatrix = floatArrayOf(
        1.18f, 0.12f, 0.08f, 0.0f, 0.0f,
        0.10f, 0.72f, 0.02f, 0.0f, 0.0f,
        0.02f, 0.02f, 0.56f, 0.0f, 0.0f,
        0.00f, 0.00f, 0.00f, 1.0f, 0.0f
    )

    private val cyberFilterActive = ColorFilter.colorMatrix(ColorMatrix(cyberEnvyBaseMatrix))
    private val crimsonFilterActive = ColorFilter.colorMatrix(ColorMatrix(crimsonWrathBaseMatrix))
    private val defaultFilterOffline = ColorFilter.colorMatrix(ColorMatrix(matrixValues(PaletteVariant.DEFAULT, isOffline = true)))
    private val cyberFilterOffline = ColorFilter.colorMatrix(ColorMatrix(matrixValues(PaletteVariant.CYBER_ENVY, isOffline = true)))
    private val crimsonFilterOffline = ColorFilter.colorMatrix(ColorMatrix(matrixValues(PaletteVariant.CRIMSON_WRATH, isOffline = true)))

    /**
     * Mengembalikan metadata aksen UI untuk [variant] tertentu.
     */
    fun specOf(variant: PaletteVariant): PaletteVariantSpec {
        return when (variant) {
            PaletteVariant.DEFAULT -> defaultSpec
            PaletteVariant.CYBER_ENVY -> cyberEnvySpec
            PaletteVariant.CRIMSON_WRATH -> crimsonWrathSpec
        }
    }

    /**
     * Memilih siklus varian berikutnya saat pengguna menukar palet di pengaturan roster.
     */
    fun nextVariant(current: PaletteVariant): PaletteVariant {
        val entries = PaletteVariant.entries
        val nextIndex = (entries.indexOf(current) + 1) % entries.size
        return entries[nextIndex]
    }

    /**
     * Mengembalikan [ColorFilter] ter-cache untuk pasangan [variant] dan [status] agen,
     * atau `null` jika sprite standar dapat digambar tanpa filter warna tambahan.
     */
    fun colorFilterFor(
        variant: PaletteVariant,
        status: AgentStatus
    ): ColorFilter? {
        val offline = status == AgentStatus.OFFLINE
        return when (variant) {
            PaletteVariant.DEFAULT -> if (offline) defaultFilterOffline else null
            PaletteVariant.CYBER_ENVY -> if (offline) cyberFilterOffline else cyberFilterActive
            PaletteVariant.CRIMSON_WRATH -> if (offline) crimsonFilterOffline else crimsonFilterActive
        }
    }

    /**
     * Menghasilkan salinan matriks warna 4x5 (20 elemen) untuk [variant] dan kondisi [isOffline].
     * Diimplementasikan secara murni agar mudah diuji pada JVM tanpa ketergantungan Android Canvas.
     */
    fun matrixValues(
        variant: PaletteVariant,
        isOffline: Boolean = false
    ): FloatArray {
        val base = when (variant) {
            PaletteVariant.DEFAULT -> identityMatrix()
            PaletteVariant.CYBER_ENVY -> cyberEnvyBaseMatrix.copyOf()
            PaletteVariant.CRIMSON_WRATH -> crimsonWrathBaseMatrix.copyOf()
        }
        if (!isOffline) {
            return base
        }
        val desat = saturationMatrix(OFFLINE_SATURATION, OFFLINE_ALPHA)
        return multiply4x5(desat, base)
    }

    private fun identityMatrix(): FloatArray {
        return floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    }

    private fun saturationMatrix(saturation: Float, alphaScale: Float): FloatArray {
        val invSat = 1f - saturation
        val rWeight = LUMA_R * invSat
        val gWeight = LUMA_G * invSat
        val bWeight = LUMA_B * invSat
        return floatArrayOf(
            rWeight + saturation, gWeight, bWeight, 0f, 0f,
            rWeight, gWeight + saturation, bWeight, 0f, 0f,
            rWeight, gWeight, bWeight + saturation, 0f, 0f,
            0f, 0f, 0f, alphaScale, 0f
        )
    }

    private fun multiply4x5(left: FloatArray, right: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            val rowOffset = row * 5
            for (col in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += left[rowOffset + k] * right[k * 5 + col]
                }
                out[rowOffset + col] = sum
            }
            var offsetSum = left[rowOffset + 4]
            for (k in 0 until 4) {
                offsetSum += left[rowOffset + k] * right[k * 5 + 4]
            }
            out[rowOffset + 4] = offsetSum
        }
        return out
    }
}
