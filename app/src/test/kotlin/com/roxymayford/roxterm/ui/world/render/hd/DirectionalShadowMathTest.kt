package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit fisika optik [DirectionalShadowMath]: memverifikasi bahwa bayangan selalu
 * memanjang berlawanan terhadap sumber cahaya, 100% konsisten di seluruh zona (Surga selalu ke kiri
 * mengikuti sinar suci, Bumi siang paralel mengikuti Matahari), mulus tanpa lompatan arah antar-obor,
 * menempel ketat pada lantai/platform saat *double jump*, serta menghitung oklusi naungan atas.
 */
class DirectionalShadowMathTest {

    @Test
    fun `sun on left at sunrise casts shadow strictly to right and sun on right at sunset casts to left`() {
        val out = CastShadowProjection()

        // 07:00 pagi -> Matahari di sebelah kiri (cos < 0) -> bayangan wajib mengarah ke KANAN (+X).
        val morningAngle = CelestialOrbitMath.sunAngleRad(7f * 3_600f)
        val morningElev = sin(morningAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = morningAngle,
            sunElev = morningElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(out.primaryCastOffsetX > 18f, "Morning sun on left must cast shadow right, got ${out.primaryCastOffsetX}")
        assertTrue(out.primarySkewX > 0.1f)

        // 12:00 siang -> Matahari di zenit -> bayangan pendek tepat di bawah kaki.
        val noonAngle = CelestialOrbitMath.sunAngleRad(12f * 3_600f)
        val noonElev = sin(noonAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = noonAngle,
            sunElev = noonElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(abs(out.primaryCastOffsetX) < 4f, "Noon zenith sun should keep shadow centered, got ${out.primaryCastOffsetX}")

        // 17:00 sore -> Matahari di sebelah kanan (cos > 0) -> bayangan wajib mengarah ke KIRI (-X).
        val sunsetAngle = CelestialOrbitMath.sunAngleRad(17f * 3_600f)
        val sunsetElev = sin(sunsetAngle.toDouble()).toFloat()
        DirectionalShadowMath.solveProjection(
            casterX = 1_200f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = sunsetAngle,
            sunElev = sunsetElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = emptyList(),
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(out.primaryCastOffsetX < -18f, "Sunset sun on right must cast shadow left, got ${out.primaryCastOffsetX}")
        assertTrue(out.primarySkewX < -0.1f)
    }

    @Test
    fun `heaven shadows stay consistently to the left even right beside a decorative heaven lantern`() {
        val out = CastShadowProjection()
        val noonAngle = CelestialOrbitMath.sunAngleRad(12f * 3_600f)
        val noonElev = sin(noonAngle.toDouble()).toFloat()

        // Lentera Surga di sebelah KIRI sangat dekat (x = 970 vs caster 1000) TIDAK BOLEH membalikkan
        // arah bayangan Surga ke kanan karena sinar suci langit Surga datang dari kanan atas!
        val closeLeftLantern = listOf(TorchAnchor(x = 970f, y = 610f, isBrazier = false, zone = WorldZone.HEAVEN))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.HEAVEN,
            sunAngleRad = noonAngle,
            sunElev = noonElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = closeLeftLantern,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = true,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(
            out.primaryCastOffsetX < -20f,
            "Heaven shadows must remain strictly to the left matching sunbeams, got ${out.primaryCastOffsetX}"
        )
        assertFalse(
            out.secondaryActive,
            "Decorative Heaven lantern must not create conflicting opposite shadow in Heaven"
        )
    }

    @Test
    fun `earth daytime shadows stay strictly parallel to sun even next to a torch`() {
        val out = CastShadowProjection()
        val morningAngle = CelestialOrbitMath.sunAngleRad(8f * 3_600f)
        val morningElev = sin(morningAngle.toDouble()).toFloat()

        // Obor di sebelah kanan pada pagi cerah TIDAK BOLEH membalik bayangan Matahari pagi (wajib tetap ke kanan).
        val rightTorch = listOf(TorchAnchor(x = 1_040f, y = 620f, isBrazier = true, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = morningAngle,
            sunElev = morningElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = rightTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = true,
            out = out
        )
        assertTrue(out.primaryActive)
        assertTrue(
            out.primaryCastOffsetX > 15f,
            "Earth daytime shadows must stay parallel opposite sun, got ${out.primaryCastOffsetX}"
        )
    }

    @Test
    fun `local torch on left casts shadow right and torch on right casts shadow left smoothly at night`() {
        val out = CastShadowProjection()
        val nightAngle = CelestialOrbitMath.sunAngleRad(23f * 3_600f)
        val nightElev = sin(nightAngle.toDouble()).toFloat()

        // Obor di sebelah KIRI karakter (x = 950 vs caster 1000) -> bayangan wajib ke KANAN (+).
        val leftTorch = listOf(TorchAnchor(x = 950f, y = 620f, isBrazier = true, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 52f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = leftTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryCastOffsetX > 15f, "Torch on left must cast shadow right, got ${out.primaryCastOffsetX}")

        // Obor di sebelah KANAN karakter (x = 1050 vs caster 1000) -> bayangan wajib ke KIRI (-).
        val rightTorch = listOf(TorchAnchor(x = 1_050f, y = 620f, isBrazier = true, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 52f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = rightTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = out
        )
        assertTrue(out.primaryCastOffsetX < -15f, "Torch on right must cast shadow left, got ${out.primaryCastOffsetX}")

        // Verifikasi kontinuitas berjalan di antara dua obor malam (tidak ada lonjakan mendadak > 10 px per 4 px gerak).
        val pair = listOf(
            TorchAnchor(x = 920f, y = 620f, isBrazier = false, zone = WorldZone.EARTH),
            TorchAnchor(x = 1_080f, y = 620f, isBrazier = false, zone = WorldZone.EARTH)
        )
        var prevCast = Float.NaN
        for (stepX in 940..1_060 step 4) {
            DirectionalShadowMath.solveProjection(
                casterX = stepX.toFloat(),
                casterGroundY = 640f,
                casterHeightWorld = 52f,
                groundClearanceWorld = 0f,
                zone = WorldZone.EARTH,
                sunAngleRad = nightAngle,
                sunElev = nightElev,
                rainIntensity = 0f,
                isWinterSnow = false,
                torches = pair,
                hearthLightActive = false,
                hearthLightX = 0f,
                hearthLightY = 0f,
                allowDualShadow = false,
                out = out
            )
            if (!prevCast.isNaN()) {
                val delta = abs(out.primaryCastOffsetX - prevCast)
                assertTrue(
                    delta < 10f,
                    "Shadow direction jumped discontinuously by $delta px at x=$stepX"
                )
            }
            prevCast = out.primaryCastOffsetX
        }
    }

    @Test
    fun `dual shadow activates on EXTREME and MAX with opposing hell torches and jump height softens alpha`() {
        val groundOut = CastShadowProjection()
        val airOut = CastShadowProjection()
        val nightAngle = CelestialOrbitMath.sunAngleRad(21f * 3_600f)
        val nightElev = sin(nightAngle.toDouble()).toFloat()
        val opposingTorches = listOf(
            TorchAnchor(x = 945f, y = 620f, isBrazier = true, zone = WorldZone.HELL),
            TorchAnchor(x = 1_075f, y = 620f, isBrazier = false, zone = WorldZone.HELL)
        )

        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 0f,
            zone = WorldZone.HELL,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = opposingTorches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = true,
            out = groundOut
        )
        assertTrue(groundOut.primaryActive)
        assertTrue(groundOut.secondaryActive, "Opposing torches in EXTREME/MAX should cast a secondary shadow")
        assertTrue(groundOut.primaryCastOffsetX > 0f && groundOut.secondaryCastOffsetX < 0f)

        // Saat melompat 64 px di atas lantai, bayangan bergeser sepanjang sinar, lebih lembut, dan memudar.
        DirectionalShadowMath.solveProjection(
            casterX = 1_000f,
            casterGroundY = 640f,
            casterHeightWorld = 54f,
            groundClearanceWorld = 64f,
            zone = WorldZone.HELL,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = opposingTorches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            allowDualShadow = false,
            out = airOut
        )
        assertFalse(airOut.secondaryActive)
        assertTrue(airOut.primaryAlpha < groundOut.primaryAlpha)
        assertTrue(airOut.primarySoftness > groundOut.primarySoftness)
        assertTrue(airOut.primaryOriginShiftX > 0f)
    }

    @Test
    fun `double jump raycast keeps shadow pinned on real ground or booth platform and never lifts into sky`() {
        val world = RealmLayout.build(agentCount = 6)
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val openX = world.spawnX - 256f

        for (altitude in listOf(0f, 80f, 150f, 220f, 280f)) {
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = openX,
                feetWorldY = groundY - altitude,
                isWaterFrozen = false
            )
            assertEquals(
                groundY,
                receiverY,
                0.01f,
                "Shadow must stay pinned on ground at altitude=$altitude px, got $receiverY"
            )
        }

        val elevatedBooth = world.booths.first { it.y < groundY - 24f }
        val receiverOverBooth = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = elevatedBooth.x,
            feetWorldY = elevatedBooth.y - 120f,
            isWaterFrozen = false
        )
        assertEquals(
            elevatedBooth.y,
            receiverOverBooth,
            0.01f,
            "Shadow directly above an elevated booth platform should land on the booth surface"
        )
    }

    @Test
    fun `floating platform bounds clip booth shadows and overhead occlusion darkens shaded zones`() {
        val world = RealmLayout.build(agentCount = 6)
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val heavenBooth = world.booths.first { it.zone == WorldZone.HEAVEN && it.y < groundY - 24f }
        val bounds = FloatArray(2)

        assertTrue(
            DirectionalShadowMath.findFloatingPlatformBounds(world, heavenBooth.x, heavenBooth.y, bounds),
            "Elevated booth platform must report horizontal clip bounds"
        )
        assertTrue(bounds[0] < heavenBooth.x && bounds[1] > heavenBooth.x)
        assertFalse(
            DirectionalShadowMath.findFloatingPlatformBounds(world, world.spawnX, groundY, bounds),
            "Main ground floor must not be clipped as a floating booth platform"
        )

        val noonAngle = CelestialOrbitMath.sunAngleRad(12f * 3_600f)
        val noonElev = sin(noonAngle.toDouble()).toFloat()

        // Berdiri di dalam Gubuk Kayu Sarang NPC harus menerima oklusi naungan atas (> 0.4).
        val insideShelterShade = DirectionalShadowMath.computeOverheadOcclusion(
            worldX = world.nestShelter.centerX,
            feetWorldY = world.nestShelter.floorY,
            world = world,
            sunAngleRad = noonAngle,
            sunElev = noonElev,
            isSnowstormActive = false
        )
        assertTrue(insideShelterShade > 0.40f, "Standing inside wooden shelter must receive shade, got $insideShelterShade")

        // Berdiri tepat di bawah proyeksi bayangan platform bilik Surga (geser ke kiri sesuai sinar suci).
        val dropH = groundY - heavenBooth.y
        val projectedBoothX = heavenBooth.x + DirectionalShadowMath.HEAVEN_SUNBEAM_SLOPE_X * dropH * 0.68f
        val underHeavenBoothShade = DirectionalShadowMath.computeOverheadOcclusion(
            worldX = projectedBoothX,
            feetWorldY = groundY,
            world = world,
            sunAngleRad = noonAngle,
            sunElev = noonElev,
            isSnowstormActive = false
        )
        assertTrue(
            underHeavenBoothShade > 0.30f,
            "Standing inside a floating Heaven booth's projected ground shadow must receive shade, got $underHeavenBoothShade"
        )
    }
}
