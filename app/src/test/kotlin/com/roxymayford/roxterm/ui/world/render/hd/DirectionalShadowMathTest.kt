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

    @Test
    fun `directional ray at 120 degrees matches exact down-left vector and dark-core volumetric gradient decays monotonically`() {
        val ray = FloatArray(2)

        // 14:00 siang (elevasi Matahari 60° di kanan atas) -> sinar meluncur tepat di 120° = (-0.5, +0.866).
        val afternoon120Angle = CelestialOrbitMath.sunAngleRad(14f * 3_600f)
        val afternoon120Elev = sin(afternoon120Angle.toDouble()).toFloat()
        DirectionalShadowMath.solveZoneDirectionalRay(
            zone = WorldZone.EARTH,
            sunAngleRad = afternoon120Angle,
            sunElev = afternoon120Elev,
            outRay = ray
        )
        assertEquals(-0.5f, ray[0], 0.02f, "120-degree sun ray X must point down-left (-0.5), got ${ray[0]}")
        assertEquals(0.866f, ray[1], 0.02f, "120-degree sun ray Y must point down (+0.866), got ${ray[1]}")

        // 12:00 zenit -> (0.0, +1.0) lurus ke bawah; 10:00 pagi -> (+0.5, +0.866) ke kanan bawah.
        val noonAngle = CelestialOrbitMath.sunAngleRad(12f * 3_600f)
        DirectionalShadowMath.solveZoneDirectionalRay(
            zone = WorldZone.EARTH,
            sunAngleRad = noonAngle,
            sunElev = sin(noonAngle.toDouble()).toFloat(),
            outRay = ray
        )
        assertEquals(0f, ray[0], 0.02f)
        assertEquals(1f, ray[1], 0.02f)

        val morning60Angle = CelestialOrbitMath.sunAngleRad(10f * 3_600f)
        DirectionalShadowMath.solveZoneDirectionalRay(
            zone = WorldZone.EARTH,
            sunAngleRad = morning60Angle,
            sunElev = sin(morning60Angle.toDouble()).toFloat(),
            outRay = ray
        )
        assertEquals(0.5f, ray[0], 0.02f)
        assertEquals(0.866f, ray[1], 0.02f)

        // Verifikasi kurva fisika "gradasi titik gelap bayangan": inti umbra (normDist = 0) paling gelap
        // dan meluruh mulus secara monoton ke tepi penumbra (normDist = 1).
        val g0 = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.0f, isGroundStrip = false)
        val g25 = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.25f, isGroundStrip = false)
        val g50 = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.50f, isGroundStrip = false)
        val g80 = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.80f, isGroundStrip = false)
        val g100 = DirectionalShadowMath.computeVolumetricGradient(normDist = 1.0f, isGroundStrip = false)
        assertTrue(g0 > g25 && g25 > g50 && g50 > g80 && g80 > g100, "Volumetric shadow gradient must decay monotonically: $g0, $g25, $g50, $g80, $g100")
        assertTrue(g0 > 0.85f, "Umbra core right behind occluder must stay deep/dark, got $g0")
        assertEquals(0f, g100, 0.01f, "Far tip of volumetric shadow must fade cleanly to 0")

        // Permukaan tanah (ground strip) lebih pekat tepat di garis kontak lalu memudar halus ke 0.
        val groundTop = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.05f, isGroundStrip = true, groundStripFrac = 0.0f)
        val groundMid = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.05f, isGroundStrip = true, groundStripFrac = 0.6f)
        val groundBot = DirectionalShadowMath.computeVolumetricGradient(normDist = 0.05f, isGroundStrip = true, groundStripFrac = 1.0f)
        assertTrue(groundTop > g0, "Ground contact shadow should be richer than aerial wedge right at surface")
        assertTrue(groundTop > groundMid && groundMid > groundBot)
        assertEquals(0f, groundBot, 0.01f)
    }

    @Test
    fun `lit torches act as true radial light directions alongside sun or moon while unlit torches cast zero shadow`() {
        val lights = ResolvedShadowLights()
        val duskAngle = CelestialOrbitMath.sunAngleRad(17.5f * 3_600f)
        val duskElev = sin(duskAngle.toDouble()).toFloat()

        // 1. Obor sore yang SUDAH dinyalakan Ratatoskr (x = 920 di KIRI objek x = 1000) -> arah cahaya ke KANAN (+X)
        //    berjalan bersamaan dengan arah Matahari sore yang menyinari dari kanan!
        val leftTorch = listOf(TorchAnchor(x = 920f, y = 630f, isBrazier = false, zone = WorldZone.EARTH))
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = 1_000f,
            occluderMidY = 610f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = duskAngle,
            sunElev = duskElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = leftTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            maxPointLights = 2,
            out = lights,
            torchLitStates = booleanArrayOf(true)
        )
        assertTrue(lights.dirActive, "Setting sun directional light must remain active at dusk")
        assertTrue(lights.dirX < -0.5f, "Setting sun at 17:30 must cast shadow left, got ${lights.dirX}")
        assertEquals(1, lights.pointCount, "Lit Earth torch at dusk must register as active radial light source")
        assertTrue(lights.point0.rayDirX > 0.7f, "Torch on left must cast radial shadow right (+X), got ${lights.point0.rayDirX}")
        assertTrue(lights.point0.alpha > 0.25f)

        // 2. Obor yang PADAM (`torchLitStates[0] = false`) TIDAK BOLEH menghasilkan bayangan titik cahaya.
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = 1_000f,
            occluderMidY = 610f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = duskAngle,
            sunElev = duskElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = leftTorch,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            maxPointLights = 2,
            out = lights,
            torchLitStates = booleanArrayOf(false)
        )
        assertEquals(0, lights.pointCount, "Extinguished torch must not emit shadow cone")

        // 3. Dua obor menyala di kiri & kanan pada malam hari -> keduanya terdaftar sebagai 2 sumber radial berlawanan!
        val nightAngle = CelestialOrbitMath.sunAngleRad(22f * 3_600f)
        val nightElev = sin(nightAngle.toDouble()).toFloat()
        val opposingTorches = listOf(
            TorchAnchor(x = 930f, y = 630f, isBrazier = true, zone = WorldZone.EARTH),
            TorchAnchor(x = 1_090f, y = 630f, isBrazier = false, zone = WorldZone.EARTH)
        )
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = 1_000f,
            occluderMidY = 610f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = false,
            torches = opposingTorches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            maxPointLights = 2,
            out = lights,
            torchLitStates = booleanArrayOf(true, true)
        )
        assertEquals(2, lights.pointCount, "Both opposing lit night torches must register")
        assertTrue(lights.point0.rayDirX * lights.point1.rayDirX < 0f, "Opposing torches must cast shadows in opposite directions")

        // 4. Api unggun Hearth Bot saat badai salju juga menjadi titik cahaya lokal aktif.
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = 1_000f,
            occluderMidY = 610f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = nightAngle,
            sunElev = nightElev,
            rainIntensity = 0f,
            isWinterSnow = true,
            torches = emptyList(),
            hearthLightActive = true,
            hearthLightX = 1_060f,
            hearthLightY = 640f,
            maxPointLights = 2,
            out = lights,
            torchLitStates = null
        )
        assertEquals(1, lights.pointCount, "Active Hearth Bot must cast radial shadow")
        assertTrue(lights.point0.rayDirX < -0.5f, "Hearth Bot on right must cast shadow left, got ${lights.point0.rayDirX}")
    }

    @Test
    fun `vertical wall receiver matches shelter hell brick wall and yggdrasil trunk strictly and rejects open sky`() {
        val world = RealmLayout.build(agentCount = 6)
        val wallRect = FloatArray(4)

        // 1. Interior Gubuk Kayu -> WALL_RECEIVER_SHELTER.
        val shelterKind = DirectionalShadowMath.findVerticalWallReceiver(
            world = world,
            worldX = world.nestShelter.centerX,
            feetWorldY = world.nestShelter.floorY,
            outWallRect = wallRect
        )
        assertEquals(DirectionalShadowMath.WALL_RECEIVER_SHELTER, shelterKind)
        assertTrue(wallRect[0] < wallRect[2] && wallRect[1] < wallRect[3])

        // 2. Platform terbuka Stringstar & bilik Surga -> WALL_RECEIVER_NONE (tanpa dinding bilik Neraka lagi).
        assertTrue(world.booths.none { it.zone == WorldZone.HELL })
        assertEquals(18, world.hellBattlePlatforms.size)
        val hellPlat = world.hellBattlePlatforms.first()
        val hellPlatKind = DirectionalShadowMath.findVerticalWallReceiver(
            world = world,
            worldX = (hellPlat.leftX + hellPlat.rightX) * 0.5f,
            feetWorldY = hellPlat.surfaceY,
            outWallRect = wallRect
        )
        assertEquals(DirectionalShadowMath.WALL_RECEIVER_NONE, hellPlatKind)
        assertEquals(
            hellPlat.surfaceY,
            DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = (hellPlat.leftX + hellPlat.rightX) * 0.5f,
                feetWorldY = hellPlat.surfaceY - 32f,
                isWaterFrozen = false
            ),
            0.01f
        )
        val floatingIsland = world.hellBattlePlatforms.first { it.isFloatingIsland }
        assertEquals(
            floatingIsland.surfaceY,
            DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = (floatingIsland.leftX + floatingIsland.rightX) * 0.5f,
                feetWorldY = floatingIsland.surfaceY - 32f,
                isWaterFrozen = false
            ),
            0.01f
        )

        val heavenBooth = world.booths.first { it.zone == WorldZone.HEAVEN }
        val heavenKindAtBot = DirectionalShadowMath.findVerticalWallReceiver(
            world = world,
            worldX = heavenBooth.x,
            feetWorldY = heavenBooth.y,
            outWallRect = wallRect
        )
        assertEquals(DirectionalShadowMath.WALL_RECEIVER_NONE, heavenKindAtBot)

        // 3. Batang Pohon Yggdrasil -> WALL_RECEIVER_YGGDRASIL_TRUNK.
        val trunkKind = DirectionalShadowMath.findVerticalWallReceiver(
            world = world,
            worldX = world.yggdrasilX,
            feetWorldY = world.yggdrasilY,
            outWallRect = wallRect
        )
        assertEquals(DirectionalShadowMath.WALL_RECEIVER_YGGDRASIL_TRUNK, trunkKind)

        // 4. Padang terbuka tanpa dinding di belakang -> WALL_RECEIVER_NONE (nol bayangan di langit!).
        val openKind = DirectionalShadowMath.findVerticalWallReceiver(
            world = world,
            worldX = world.spawnX + 12f,
            feetWorldY = world.spawnY,
            outWallRect = wallRect
        )
        assertEquals(DirectionalShadowMath.WALL_RECEIVER_NONE, openKind)

        // 5. Batas platform melayang mencakup pintu maupun bot pedestal secara presisi.
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val elevatedBooth = world.booths.first { it.y < groundY - 24f }
        val platBounds = FloatArray(2)
        assertTrue(DirectionalShadowMath.findFloatingPlatformBounds(world, elevatedBooth.doorX, elevatedBooth.y, platBounds))
        assertTrue(platBounds[0] < elevatedBooth.doorX && platBounds[1] > elevatedBooth.x)
    }

    @Test
    fun `multiply ambient tint and rain shadow length scale preserve rich shadow hues and overcast shortening`() {
        val rgb = FloatArray(3)

        DirectionalShadowMath.resolveMultiplyAmbientTint(WorldZone.EARTH, sunElev = 0.7f, isWinterSnow = false, outRgb = rgb)
        assertTrue(rgb[2] > rgb[0] && rgb[2] > 0.45f, "Daylight Earth Multiply tint should favor cool blue-indigo")

        DirectionalShadowMath.resolveMultiplyAmbientTint(WorldZone.HELL, sunElev = 0.7f, isWinterSnow = false, outRgb = rgb)
        assertTrue(rgb[0] > rgb[1] && rgb[0] > 0.30f, "Stringstar Multiply tint should preserve warm red-blue balance")
        assertTrue(rgb[2] > rgb[0] && rgb[2] > 0.50f, "Stringstar twilight ambient tint should favor cool starlight indigo-blue")

        DirectionalShadowMath.resolveMultiplyAmbientTint(WorldZone.EARTH, sunElev = 0.7f, isWinterSnow = true, outRgb = rgb)
        assertTrue(rgb[2] > 0.60f, "Winter Earth Multiply tint should keep crisp glacial blue")

        val clearLen = DirectionalShadowMath.computeRainShadowLengthScale(0f)
        val stormLen = DirectionalShadowMath.computeRainShadowLengthScale(1f)
        assertEquals(1.0f, clearLen, 0.001f)
        assertTrue(stormLen in 0.45f..0.60f, "Heavy rain should shorten directional cast shadows, got $stormLen")
    }
}
