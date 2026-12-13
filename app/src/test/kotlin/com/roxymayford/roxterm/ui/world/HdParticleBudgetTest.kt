package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit anggaran partikel ambien HD Shader pada [ParticlePool] agar tidak pernah
 * melampaui batas (`0` Off, `48` Balanced, `96` Ultra, `112` Extreme, `128` Max) dan membersihkan diri saat diturunkan.
 */
class HdParticleBudgetTest {

    @Test
    fun `emitHdAmbient strictly enforces 48 Balanced, 96 Ultra, 112 Extreme, 128 Max, and 0 Off particle caps`() {
        val pool = ParticlePool(capacity = ParticlePool.HD_WORLD_CAPACITY)

        // Simulasikan 120 frame Balanced di zona Neraka.
        repeat(120) {
            pool.emitHdAmbient(
                dtMs = 100f,
                maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_BALANCED,
                currentZone = WorldZone.HELL,
                cameraOriginX = 0f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 240f,
                isNightOrDusk = false
            )
            pool.step(16f)
        }
        val balancedCount = pool.activeHdAmbientCount()
        assertTrue(balancedCount in 1..HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_BALANCED)
        assertEquals(balancedCount, pool.countByKind(ParticlePool.KIND_HD_HELL_EMBER))

        // Naikkan ke MAX (128) di zona Surga.
        repeat(160) {
            pool.emitHdAmbient(
                dtMs = 50f,
                maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_MAX,
                currentZone = WorldZone.HEAVEN,
                cameraOriginX = 1200f,
                cameraOriginY = 0f,
                visibleWorldW = 360f,
                visibleWorldH = 240f,
                isNightOrDusk = false
            )
            pool.step(16f)
        }
        val maxCount = pool.activeHdAmbientCount()
        assertTrue(maxCount > HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_ULTRA)
        assertTrue(maxCount <= HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_MAX)
        assertTrue(pool.countByKind(ParticlePool.KIND_HD_HEAVEN_DUST) > 0)

        // Turunkan ke Extreme (112) -> langsung dipangkas <= 112.
        pool.emitHdAmbient(
            dtMs = 60f,
            maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_EXTREME,
            currentZone = WorldZone.HEAVEN,
            cameraOriginX = 1200f,
            cameraOriginY = 0f,
            visibleWorldW = 360f,
            visibleWorldH = 240f,
            isNightOrDusk = false
        )
        assertTrue(pool.activeHdAmbientCount() <= HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_EXTREME)

        // Turunkan ke Ultra (96) -> langsung dipangkas <= 96.
        pool.emitHdAmbient(
            dtMs = 60f,
            maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_ULTRA,
            currentZone = WorldZone.EARTH,
            cameraOriginX = 600f,
            cameraOriginY = 0f,
            visibleWorldW = 360f,
            visibleWorldH = 240f,
            isNightOrDusk = true
        )
        assertTrue(pool.activeHdAmbientCount() <= HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_ULTRA)

        // Turunkan kembali ke Balanced (48) -> langsung dipangkas <= 48.
        pool.emitHdAmbient(
            dtMs = 100f,
            maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_BALANCED,
            currentZone = WorldZone.EARTH,
            cameraOriginX = 600f,
            cameraOriginY = 0f,
            visibleWorldW = 360f,
            visibleWorldH = 240f,
            isNightOrDusk = true
        )
        assertTrue(pool.activeHdAmbientCount() <= HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_BALANCED)

        // Matikan ke OFF: seluruh partikel ambien HD langsung bersih.
        pool.emitHdAmbient(
            dtMs = 16f,
            maxHdParticles = HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_OFF,
            currentZone = WorldZone.EARTH,
            cameraOriginX = 600f,
            cameraOriginY = 0f,
            visibleWorldW = 360f,
            visibleWorldH = 240f,
            isNightOrDusk = true
        )
        assertEquals(0, pool.activeHdAmbientCount())
    }
}
