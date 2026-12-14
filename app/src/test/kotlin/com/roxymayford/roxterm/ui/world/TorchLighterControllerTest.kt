package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.render.hd.HdFrameContext
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk jadwal obor Bumi ([EarthTorchSchedule]), simulasi perjalanan &
 * penyalaan obor bergantian oleh Ratatoskr ([TorchLighterController]), partikel obor padam/nyala,
 * serta kegelapan malam pada mode HD Shader `ULTRA`–`MAX`.
 */
class TorchLighterControllerTest {

    @Test
    fun `earth torches stay extinguished from 06_00 to 16_59 and lit from 18_00 to 05_59 while hell and heaven stay lit`() {
        val world = RealmLayout.build()
        val controller = TorchLighterController(world)

        // Pagi 07:00 -> seluruh obor Bumi padam, Neraka & Surga tetap menyala.
        controller.syncStateToClock(7f * 3_600f)
        assertEquals(0, controller.litEarthTorchCount())
        assertTrue(controller.totalEarthTorchCount() >= 8)
        assertEquals(RatatoskrTorchTaskPhase.AT_HOME, controller.phase)
        assertNull(controller.activeAnimOverride())
        for (i in world.torches.indices) {
            val expected = world.torches[i].zone != WorldZone.EARTH
            assertEquals(expected, controller.isTorchLit(i), "Torch $i (${world.torches[i].zone}) at 07:00")
        }

        // Siang 12:00 & menjelang sore 16:59 -> masih padam.
        controller.syncStateToClock(12f * 3_600f)
        assertEquals(0, controller.litEarthTorchCount())
        controller.syncStateToClock(16f * 3_600f + 59f * 60f)
        assertEquals(0, controller.litEarthTorchCount())

        // Malam 18:05, 22:00, dan dini hari 03:00 -> seluruh obor Bumi menyala.
        for (nightSec in listOf(18f * 3_600f + 300f, 22f * 3_600f, 3f * 3_600f)) {
            controller.syncStateToClock(nightSec)
            assertEquals(controller.totalEarthTorchCount(), controller.litEarthTorchCount())
            assertEquals(RatatoskrTorchTaskPhase.AT_HOME, controller.phase)
        }
    }

    @Test
    fun `evening schedule divides 17_00 to 18_00 evenly across all earth torches`() {
        val world = RealmLayout.build()
        val route = EarthTorchSchedule.buildEarthTorchRoute(world)
        assertEquals(8, route.size)

        // 8 obor dalam 60 menit = 7.5 menit (450 detik) per obor.
        assertEquals(450f, EarthTorchSchedule.slotDurationSec(route.size), 1e-3f)
        assertEquals(17f * 3_600f, EarthTorchSchedule.slotStartSec(0, route.size), 1e-3f)
        assertEquals(17f * 3_600f + 450f, EarthTorchSchedule.slotStartSec(1, route.size), 1e-3f)
        assertEquals(17f * 3_600f + 7 * 450f, EarthTorchSchedule.slotStartSec(7, route.size), 1e-3f)

        // Obor pertama di rute berada di dekat pos Ratatoskr (sisi tengah Bumi).
        val firstTorch = world.torches[route[0]]
        assertEquals(WorldZone.EARTH, firstTorch.zone)
        assertTrue(kotlin.math.abs(firstTorch.x - world.butlerX) <= 48f)
    }

    @Test
    fun `ratatoskr walks to each earth torch during 17_00 to 18_00 plays light_torch and ignites it sequentially`() {
        val world = RealmLayout.build()
        val controller = TorchLighterController(world)
        val feedback = TorchLighterStepFeedback()
        val total = controller.totalEarthTorchCount()
        val slotDur = EarthTorchSchedule.slotDurationSec(total)

        // Mulai tepat pukul 16:59:59 (semua obor Bumi masih padam).
        var clockSec = 17f * 3_600f - 1f
        controller.syncStateToClock(clockSec)
        assertEquals(0, controller.litEarthTorchCount())
        assertEquals(RatatoskrTorchTaskPhase.AT_HOME, controller.phase)

        // Uji seluruh slot dari 0..total-1: di awal tiap slot Ratatoskr jalan, nyalakan obor, lalu pulang.
        for (slot in 0 until total) {
            clockSec = EarthTorchSchedule.slotStartSec(slot, total)
            if (slot > 0) {
                // Maju ke awal slot berikutnya dengan sinkronisasi halus antar-slot.
                controller.syncStateToClock(clockSec)
            } else {
                controller.step(dtSec = 0.05f, daySeconds = clockSec, isLakeFrozen = false, outFeedback = feedback)
            }

            var sawWalk = controller.phase == RatatoskrTorchTaskPhase.WALKING_TO_TORCH
            var sawLightAnim = controller.phase == RatatoskrTorchTaskPhase.LIGHTING_TORCH
            var sawIgniteEvent = feedback.justIgnited
            var sawSparkEvent = feedback.emitIgniterSpark
            if (sawWalk) {
                assertEquals("walk", controller.activeAnimOverride())
            }

            // Simulasi maksimal 60 detik (dt = 0.05s -> 1200 langkah) agar Ratatoskr sempat jalan, sulut, & pulang.
            for (stepIdx in 0 until 1200) {
                clockSec += 0.05f
                controller.step(dtSec = 0.05f, daySeconds = clockSec, isLakeFrozen = false, outFeedback = feedback)
                if (controller.phase == RatatoskrTorchTaskPhase.WALKING_TO_TORCH) {
                    sawWalk = true
                    assertEquals("walk", controller.activeAnimOverride())
                }
                if (controller.phase == RatatoskrTorchTaskPhase.LIGHTING_TORCH) {
                    sawLightAnim = true
                    assertEquals("light_torch", controller.activeAnimOverride())
                }
                if (feedback.emitIgniterSpark) sawSparkEvent = true
                if (feedback.justIgnited) sawIgniteEvent = true
                if (sawIgniteEvent && controller.phase == RatatoskrTorchTaskPhase.AT_HOME) {
                    break
                }
            }

            assertTrue(sawWalk, "Slot $slot harus memicu animasi walk menuju obor")
            assertTrue(sawLightAnim, "Slot $slot harus memicu animasi light_torch")
            assertTrue(sawIgniteEvent, "Slot $slot harus menyalakan obor")
            assertTrue(sawSparkEvent, "Slot $slot harus memancarkan percikan api pemantik")
            assertEquals(slot + 1, controller.litEarthTorchCount(), "Jumlah obor menyala setelah slot $slot")
            assertEquals(RatatoskrTorchTaskPhase.AT_HOME, controller.phase, "Ratatoskr harus kembali ke pos di slot $slot")
            assertEquals(world.butlerX, controller.x, 1e-2f)
            assertEquals(world.butlerY, controller.y, 1e-2f)
            assertTrue(slotDur >= 300f)
        }

        // Setelah pagi tiba (06:00:01), seluruh obor Bumi otomatis padam.
        controller.step(dtSec = 0.05f, daySeconds = 6f * 3_600f + 1f, isLakeFrozen = false, outFeedback = feedback)
        assertEquals(0, controller.litEarthTorchCount())
        assertTrue(feedback.justExtinguishedMorning)
    }

    @Test
    fun `particlePool skips torch flame particles for unlit earth torches and emits ignite burst`() {
        val world = RealmLayout.build()
        val earthTorchesOnly = world.torches.filter { it.zone == WorldZone.EARTH }
        val allUnlit = BooleanArray(earthTorchesOnly.size) { false }
        val pool = ParticlePool()

        // Saat semua obor Bumi padam, emitAmbient tidak boleh menghasilkan partikel api obor.
        for (i in 0 until 20) {
            pool.emitAmbient(
                dtMs = 150f,
                torches = earthTorchesOnly,
                playerX = world.spawnX,
                playerY = world.spawnY,
                playerFacingRight = true,
                slothActive = false,
                slothX = 0f,
                slothY = 0f,
                hasSloth = false,
                greedActive = false,
                greedX = 0f,
                greedY = 0f,
                hasGreed = false,
                lavaWidthTiles = 0,
                emitSwordSparkles = false,
                torchLitStates = allUnlit
            )
        }
        assertEquals(0, pool.countByKind(ParticlePool.KIND_TORCH_FLAME))

        // Ledakan nyala obor & percikan pemantik memunculkan partikel aktif.
        pool.emitTorchIgniteBurst(world.spawnX, world.spawnY - 12f)
        assertTrue(pool.countByKind(ParticlePool.KIND_TORCH_FLAME) > 0)
        val beforeSpark = pool.activeCount()
        pool.emitTorchIgniterSpark(world.spawnX, world.spawnY - 24f)
        assertTrue(pool.activeCount() > beforeSpark)
    }

    @Test
    fun `ultra and max night color grading uses deep dark indigo instead of washed-out daylight mix`() {
        val midnightSec = 0f
        val sunAngle = CelestialOrbitMath.sunAngleRad(midnightSec)
        val sunElev = sin(sunAngle.toDouble()).toFloat()
        val fullNight = CelestialOrbitMath.earthNightFactor(sunElev)
        assertEquals(1f, fullNight, 1e-5f)

        val ctxBalanced = HdFrameContext()
        ctxBalanced.beginFrame(
            viewportW = 1080f,
            viewportH = 2400f,
            cameraOriginX = 0f,
            cameraOriginY = 0f,
            worldScale = 3f,
            elapsedMs = 0L,
            daySeconds = midnightSec,
            sunAngleRad = sunAngle,
            sunElev = sunElev,
            dawnFactor = 0f,
            sunsetFactor = 0f,
            nightFactor = fullNight,
            hellSeamScreenX = 0f,
            heavenSeamScreenX = 1080f,
            lavaLeftScreenX = 0f,
            lavaRightScreenX = 0f,
            lavaTopScreenY = 0f,
            sunScreenX = 540f,
            sunScreenY = 1800f,
            moonScreenX = 540f,
            moonScreenY = 200f,
            yggdrasilScreenX = 400f,
            yggdrasilScreenY = 500f,
            currentZone = WorldZone.EARTH,
            features = HdShaderFeatureResolver.resolve(
                requestedLevel = HdShaderLevel.BALANCED,
                effectiveLevel = HdShaderLevel.BALANCED,
                apiLevel = 34,
                reduceFlashing = false
            )
        )

        val ctxMax = HdFrameContext()
        ctxMax.beginFrame(
            viewportW = 1080f,
            viewportH = 2400f,
            cameraOriginX = 0f,
            cameraOriginY = 0f,
            worldScale = 3f,
            elapsedMs = 0L,
            daySeconds = midnightSec,
            sunAngleRad = sunAngle,
            sunElev = sunElev,
            dawnFactor = 0f,
            sunsetFactor = 0f,
            nightFactor = fullNight,
            hellSeamScreenX = 0f,
            heavenSeamScreenX = 1080f,
            lavaLeftScreenX = 0f,
            lavaRightScreenX = 0f,
            lavaTopScreenY = 0f,
            sunScreenX = 540f,
            sunScreenY = 1800f,
            moonScreenX = 540f,
            moonScreenY = 200f,
            yggdrasilScreenX = 400f,
            yggdrasilScreenY = 500f,
            currentZone = WorldZone.EARTH,
            features = HdShaderFeatureResolver.resolve(
                requestedLevel = HdShaderLevel.MAX,
                effectiveLevel = HdShaderLevel.MAX,
                apiLevel = 34,
                reduceFlashing = false
            ),
            torchLitStates = booleanArrayOf(false, true)
        )

        // Warna tint malam harus indigo gelap pekat, bukan warna abu-terang yang mengangkat shadow.
        assertTrue(ctxMax.gradeR <= 0.05f, "Night gradeR too bright: ${ctxMax.gradeR}")
        assertTrue(ctxMax.gradeG <= 0.08f, "Night gradeG too bright: ${ctxMax.gradeG}")
        assertTrue(ctxMax.gradeB <= 0.18f, "Night gradeB too bright: ${ctxMax.gradeB}")
        assertTrue(ctxMax.gradeAlpha > ctxBalanced.gradeAlpha, "Ultra..Max night gradeAlpha must be stronger than Balanced")
        assertTrue(ctxMax.vignetteStrength > ctxBalanced.vignetteStrength)
        assertFalse(ctxMax.isTorchLit(0))
        assertTrue(ctxMax.isTorchLit(1))
    }
}
