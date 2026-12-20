package com.roxymayford.roxterm.ui.world.render.hd

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit generator normal map prosedural [NormalMapMath] untuk memastikan
 * interior datar menghasilkan normal `(0, 0, +1)` dan tepi sprite menghasilkan bevel miring alami.
 */
class ProceduralNormalMapMathTest {

    @Test
    fun `uniform opaque square produces neutral center normal and outward beveled edges`() {
        val w = 7
        val h = 7
        val pixels = IntArray(w * h)
        // Isi kotak solid 3x3 di tengah (x=2..4, y=2..4), sisanya transparan.
        for (y in 2..4) {
            for (x in 2..4) {
                pixels[y * w + x] = 0xFFC0C0C0.toInt()
            }
        }

        val normals = NormalMapMath.generateNormalPixels(pixels, w, h, strength = 2.0f)

        // Piksel transparan tetap alpha 0.
        assertEquals(0, (normals[0] ushr 24) and 0xFF)

        // Pusat kotak datar (3,3): Nx ≈ 0 (R ≈ 128), Ny ≈ 0 (G ≈ 128), Nz ≈ +1 (B = 255).
        val center = normals[3 * w + 3]
        assertEquals(255, (center ushr 24) and 0xFF)
        assertTrue(((center ushr 16) and 0xFF) in 126..130)
        assertTrue(((center ushr 8) and 0xFF) in 126..130)
        assertTrue((center and 0xFF) >= 250)

        // Tepi kiri (2,3) harus miring ke kiri (Nx < 0 -> R < 120).
        val leftEdge = normals[3 * w + 2]
        assertTrue(((leftEdge ushr 16) and 0xFF) < 110)

        // Tepi kanan (4,3) harus miring ke kanan (Nx > 0 -> R > 145).
        val rightEdge = normals[3 * w + 4]
        assertTrue(((rightEdge ushr 16) and 0xFF) > 145)
    }
}
