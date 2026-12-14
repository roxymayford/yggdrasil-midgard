package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileMap
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Penampung hasil proyeksi bayangan arah cahaya (*mutable reusable scratchpad*, 0 alokasi di jalur 60 Hz).
 *
 * Seluruh arah bayangan dijamin **100% konsisten dan mulus** melalui penjumlahan vektor cahaya kontinu
 * tanpa lompatan arah: cahaya di kiri → `primaryCastOffsetX > 0` ke kanan; cahaya di kanan → `< 0` ke kiri.
 */
class CastShadowProjection {
    var primaryActive: Boolean = false
    var primarySlopeX: Float = 0f
    var primaryOriginShiftX: Float = 0f
    var primaryCastOffsetX: Float = 0f
    var primaryCastOffsetY: Float = 0f
    var primarySkewX: Float = 0f
    var primaryAlpha: Float = 0f
    var primarySoftness: Float = 0.3f
    var primaryTintR: Float = 0.04f
    var primaryTintG: Float = 0.05f
    var primaryTintB: Float = 0.12f

    var secondaryActive: Boolean = false
    var secondaryOriginShiftX: Float = 0f
    var secondaryCastOffsetX: Float = 0f
    var secondaryCastOffsetY: Float = 0f
    var secondarySkewX: Float = 0f
    var secondaryAlpha: Float = 0f
    var secondarySoftness: Float = 0.55f

    fun clear() {
        primaryActive = false
        primarySlopeX = 0f
        primaryOriginShiftX = 0f
        primaryCastOffsetX = 0f
        primaryCastOffsetY = 0f
        primarySkewX = 0f
        primaryAlpha = 0f
        primarySoftness = 0.3f
        secondaryActive = false
        secondaryOriginShiftX = 0f
        secondaryCastOffsetX = 0f
        secondaryCastOffsetY = 0f
        secondarySkewX = 0f
        secondaryAlpha = 0f
        secondarySoftness = 0.55f
    }
}

/**
 * Solver fisika optik 2D murni (nol dependensi Android) untuk:
 * 1. Raycast vertikal ke bawah pada [TileMap] guna mengunci permukaan penerima bayangan yang sebenarnya
 *    (mencegah bayangan ikut melompat naik ke udara saat *single jump* maupun *double jump* tinggi).
 * 2. Proyeksi bayangan terarah kontinu berlawanan Matahari, Bulan, Cahaya Zona, Obor, & Hearth Bot:
 *    - **Surga:** sinar suci dari kanan atas (`slopeX = -0.82f`) mutlak dominan sehingga seluruh bilik,
 *      pintu, NPC, dan pemain konsisten mengarah ke **KIRI** mengikuti *god rays* tanpa terbalik oleh lentera.
 *    - **Bumi Siang:** Matahari mutlak dominan sehingga seluruh struktur dan karakter 100% paralel.
 *    - **Bumi Malam & Neraka:** penjumlahan vektor kontinu antara cahaya langit/celah lava dan obor sekitar
 *      agar perpindahan arah bayangan saat berjalan di antara dua obor berlangsung mulus tanpa patah.
 * 3. Penentuan batas lebar platform bilik (*platform edge clipping*) & faktor oklusi naungan atas
 *    (*overhead shadow receiving*) saat karakter melangkah ke bawah platform bilik, kanopi Yggdrasil, atau Gubuk.
 */
object DirectionalShadowMath {

    private const val LOCAL_LIGHT_RADIUS_WORLD = 235f
    private const val HEARTH_LIGHT_RADIUS_WORLD = 260f
    private const val MIN_LOCAL_LIGHT_HEIGHT = 30f
    private const val MAX_CAST_SLOPE = 1.85f
    private const val CELESTIAL_LENGTH_SCALE = 0.78f
    private const val LOCAL_LENGTH_SCALE = 0.80f
    private const val MIN_ELEVATION_FOR_SLOPE = 0.28f
    private const val CLEARANCE_FADE_HEIGHT = 136f

    /** Kemiringan cahaya zona Surga (sinar suci dari kanan atas → bayangan selalu ke KIRI). */
    const val HEAVEN_SUNBEAM_SLOPE_X = -0.82f

    /** Kemiringan cahaya celah vulkanik Neraka (kiri atas → bayangan condong ke KANAN). */
    const val HELL_RIFT_SLOPE_X = 0.76f

    /**
     * Memancarkan raycast vertikal lurus ke bawah dari `(worldX, feetWorldY)` pada [tileMap] untuk menemukan
     * koordinat Y permukaan lantai padat atau platform satu arah (*one-way*) pertama di bawah entitas.
     *
     * Menjamin bayangan **selalu menempel pada lantai/platform nyata** dan tidak pernah ikut terangkat
     * ke udara saat pemain melakukan *double jump* setinggi apa pun.
     */
    fun raycastReceiverGroundY(
        tileMap: TileMap,
        worldX: Float,
        feetWorldY: Float,
        isWaterFrozen: Boolean
    ): Float {
        val tileSize = tileMap.tileSize
        val tileSizeF = tileSize.toFloat()
        val tx = floor((worldX / tileSizeF).toDouble()).toInt().coerceIn(0, tileMap.width - 1)
        val startRow = floor(((feetWorldY - 1f) / tileSizeF).toDouble()).toInt().coerceIn(0, tileMap.height - 1)

        for (row in startRow until tileMap.height) {
            val rowTopY = row * tileSizeF
            if (tileMap.isSolid(tx, row, isWaterFrozen)) {
                return rowTopY
            }
            if (tileMap.isOneWay(tx, row) && rowTopY >= feetWorldY - 2.5f) {
                return rowTopY
            }
        }
        return RealmLayout.GROUND_SURFACE_ROW * tileSizeF
    }

    /**
     * Menghitung kemiringan cahaya langit/zona yang seragam untuk seluruh elemen arsitektur besar
     * (platform bilik melayang, kanopi Pohon Yggdrasil, atap Gubuk, & blok World Lock) agar seluruh
     * struktur dalam satu zona selalu memproyeksikan bayangan paralel yang 100% konsisten.
     */
    fun solveZoneDirectionalSlope(
        zone: WorldZone,
        sunAngleRad: Float,
        sunElev: Float
    ): Float = when (zone) {
        WorldZone.HEAVEN -> HEAVEN_SUNBEAM_SLOPE_X
        WorldZone.HELL -> HELL_RIFT_SLOPE_X
        WorldZone.EARTH -> {
            if (sunElev > 0.04f) {
                val sunCos = cos(sunAngleRad.toDouble()).toFloat()
                val safeElev = sunElev.coerceAtLeast(MIN_ELEVATION_FOR_SLOPE)
                (-sunCos / safeElev).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
            } else {
                val moonAngle = sunAngleRad + PI.toFloat()
                val moonCos = cos(moonAngle.toDouble()).toFloat()
                val moonElev = sin(moonAngle.toDouble()).toFloat().coerceAtLeast(MIN_ELEVATION_FOR_SLOPE)
                (-moonCos / moonElev).coerceIn(-1.60f, 1.60f)
            }
        }
    }

    /**
     * Memecahkan proyeksi bayangan arsitektural murni (mengikuti arah cahaya langit/zona paralel,
     * tanpa terpengaruh lentera dekoratif bilik) ke dalam [out].
     */
    fun solveArchitecturalProjection(
        zone: WorldZone,
        sunAngleRad: Float,
        sunElev: Float,
        rainIntensity: Float,
        isWinterSnow: Boolean,
        out: CastShadowProjection
    ) {
        out.clear()
        val overcastDamp = (1f - rainIntensity.coerceIn(0f, 1f) * 0.42f).coerceIn(0.48f, 1f)
        val slopeX = solveZoneDirectionalSlope(zone, sunAngleRad, sunElev)
        applyZoneTint(zone, isWinterSnow, out)

        out.primaryActive = true
        out.primarySlopeX = slopeX
        out.primarySkewX = (slopeX * 0.56f).coerceIn(-0.92f, 0.92f)
        out.primaryAlpha = when (zone) {
            WorldZone.HEAVEN -> 0.34f
            WorldZone.HELL -> 0.34f
            WorldZone.EARTH -> {
                if (sunElev > 0.04f) {
                    val dayF = ((sunElev - 0.04f) / 0.24f).coerceIn(0.30f, 1f)
                    (0.32f + 0.14f * dayF) * overcastDamp
                } else {
                    0.26f * overcastDamp
                }
            }
        }
        out.primarySoftness = when (zone) {
            WorldZone.HEAVEN -> 0.30f
            WorldZone.HELL -> 0.36f
            WorldZone.EARTH -> (0.26f + rainIntensity * 0.24f).coerceIn(0.22f, 0.68f)
        }
    }

    /**
     * Menghitung proyeksi bayangan lantai terarah (primer + dual-light opsional pada EXTREME/MAX)
     * menggunakan **penjumlahan vektor cahaya kontinu** agar arah bayangan selalu konsisten dan
     * tidak pernah patah/terbalik tiba-tiba saat berjalan melewati obor atau lentera.
     */
    fun solveProjection(
        casterX: Float,
        casterGroundY: Float,
        casterHeightWorld: Float,
        groundClearanceWorld: Float,
        zone: WorldZone,
        sunAngleRad: Float,
        sunElev: Float,
        rainIntensity: Float,
        isWinterSnow: Boolean,
        torches: List<TorchAnchor>,
        hearthLightActive: Boolean,
        hearthLightX: Float,
        hearthLightY: Float,
        allowDualShadow: Boolean,
        out: CastShadowProjection,
        torchLitStates: BooleanArray? = null
    ) {
        out.clear()
        val safeHeight = casterHeightWorld.coerceAtLeast(8f)
        val clearance = groundClearanceWorld.coerceAtLeast(0f)
        val heightFade = exp((-clearance / CLEARANCE_FADE_HEIGHT).toDouble()).toFloat().coerceIn(0f, 1f)

        applyZoneTint(zone, isWinterSnow, out)
        if (heightFade <= 0.04f) return

        // 1. Kontribusi cahaya langit/zona dominan (paralel di seluruh zona).
        val overcastDamp = (1f - rainIntensity.coerceIn(0f, 1f) * 0.42f).coerceIn(0.48f, 1f)
        val celestialSlopeX = solveZoneDirectionalSlope(zone, sunAngleRad, sunElev)
        val celestialStrength: Float
        val celestialBaseAlpha: Float
        val celestialSoftness: Float
        val localLightAuthority: Float

        when (zone) {
            WorldZone.EARTH -> {
                if (sunElev > 0.04f) {
                    val daylightFactor = ((sunElev - 0.04f) / 0.24f).coerceIn(0.28f, 1f)
                    celestialStrength = (0.95f + 0.65f * daylightFactor) * overcastDamp
                    celestialBaseAlpha = (0.36f + 0.14f * daylightFactor) * overcastDamp
                    celestialSoftness = (0.22f + (1f - daylightFactor) * 0.20f + rainIntensity * 0.24f)
                        .coerceIn(0.18f, 0.68f)
                    // Siang hari Matahari 100% berkuasa; obor tidak boleh membalikkan bayangan siang!
                    localLightAuthority = if (sunElev > 0.14f) 0f else ((0.14f - sunElev) / 0.10f).coerceIn(0f, 0.55f)
                } else {
                    celestialStrength = 0.48f * overcastDamp
                    celestialBaseAlpha = 0.30f * overcastDamp
                    celestialSoftness = 0.38f
                    localLightAuthority = 1.0f
                }
            }
            WorldZone.HELL -> {
                celestialStrength = 0.54f
                celestialBaseAlpha = 0.36f
                celestialSoftness = 0.34f
                localLightAuthority = 1.0f
            }
            WorldZone.HEAVEN -> {
                // Sinar suci langit Surga (kanan atas) mutlak dominan -> seluruh bayangan Surga ke KIRI!
                celestialStrength = 1.65f
                celestialBaseAlpha = 0.38f
                celestialSoftness = 0.28f
                // Lentera Surga hanyalah aksen hangat tipis dan TIDAK BOLEH membalikkan arah sinar suci.
                localLightAuthority = 0.06f
            }
        }

        // 2. Penjumlahan vektor kontinu seluruh sumber cahaya lokal aktif (tanpa percabangan biner keras!).
        var sumWeight = celestialStrength
        var sumWeightedSlope = celestialSlopeX * celestialStrength
        var localWeightTotal = 0f

        var bestLocalWeight = 0f
        var bestLocalSlopeX = 0f
        var bestLocalAlpha = 0f

        var secondLocalWeight = 0f
        var secondLocalSlopeX = 0f
        var secondLocalAlpha = 0f

        val casterMidY = casterGroundY - clearance - safeHeight * 0.42f

        if (localLightAuthority > 0.01f) {
            for (i in torches.indices) {
                val t = torches[i]
                val isLit = torchLitStates == null || i !in torchLitStates.indices || torchLitStates[i]
                if (!isLit) continue
                val dxFromLight = casterX - t.x
                if (abs(dxFromLight) > LOCAL_LIGHT_RADIUS_WORLD) continue
                val lightY = t.y - 10f
                val dyFromLight = casterMidY - lightY
                val dist = sqrt((dxFromLight * dxFromLight + dyFromLight * dyFromLight).toDouble()).toFloat()
                if (dist >= LOCAL_LIGHT_RADIUS_WORLD) continue

                val intensity = if (torchLitStates != null && i in torchLitStates.indices) {
                    CelestialOrbitMath.torchLightIntensity(t.zone, sunElev, isLit = true)
                } else {
                    CelestialOrbitMath.torchLightIntensity(t.zone, sunElev)
                } * (if (t.isBrazier) 1.25f else 1.0f) * localLightAuthority
                if (intensity <= 0.04f) continue

                val falloff = 1f - dist / LOCAL_LIGHT_RADIUS_WORLD
                val weight = intensity * falloff * falloff * 1.45f
                if (weight <= 0.02f) continue

                val lightHeightAboveGround = (casterGroundY - lightY).coerceAtLeast(MIN_LOCAL_LIGHT_HEIGHT)
                val slopeX = (dxFromLight / lightHeightAboveGround).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
                val localAlpha = (0.24f + 0.28f * falloff * intensity.coerceAtMost(1.1f)).coerceIn(0.16f, 0.48f)

                sumWeight += weight
                sumWeightedSlope += slopeX * weight
                localWeightTotal += weight

                if (weight > bestLocalWeight) {
                    secondLocalWeight = bestLocalWeight
                    secondLocalSlopeX = bestLocalSlopeX
                    secondLocalAlpha = bestLocalAlpha
                    bestLocalWeight = weight
                    bestLocalSlopeX = slopeX
                    bestLocalAlpha = localAlpha
                } else if (weight > secondLocalWeight) {
                    secondLocalWeight = weight
                    secondLocalSlopeX = slopeX
                    secondLocalAlpha = localAlpha
                }
            }
        }

        if (hearthLightActive) {
            val dxFromLight = casterX - hearthLightX
            val lightY = hearthLightY - 14f
            val dyFromLight = casterMidY - lightY
            val dist = sqrt((dxFromLight * dxFromLight + dyFromLight * dyFromLight).toDouble()).toFloat()
            if (dist < HEARTH_LIGHT_RADIUS_WORLD) {
                val falloff = 1f - dist / HEARTH_LIGHT_RADIUS_WORLD
                val weight = 1.55f * falloff * falloff
                val lightHeightAboveGround = (casterGroundY - lightY).coerceAtLeast(MIN_LOCAL_LIGHT_HEIGHT)
                val slopeX = (dxFromLight / lightHeightAboveGround).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
                val localAlpha = (0.26f + 0.30f * falloff).coerceIn(0.18f, 0.50f)

                sumWeight += weight
                sumWeightedSlope += slopeX * weight
                localWeightTotal += weight

                if (weight > bestLocalWeight) {
                    secondLocalWeight = bestLocalWeight
                    secondLocalSlopeX = bestLocalSlopeX
                    secondLocalAlpha = bestLocalAlpha
                    bestLocalWeight = weight
                    bestLocalSlopeX = slopeX
                    bestLocalAlpha = localAlpha
                } else if (weight > secondLocalWeight) {
                    secondLocalWeight = weight
                    secondLocalSlopeX = slopeX
                    secondLocalAlpha = localAlpha
                }
            }
        }

        // 3. Arah primer selalu mulus (hasil resultan vektor cahaya, tidak pernah meloncat tiba-tiba).
        val localBlendRatio = (localWeightTotal / sumWeight.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        val primarySlopeX = (sumWeightedSlope / sumWeight.coerceAtLeast(0.001f))
            .coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
        val primaryBaseAlpha = lerp(
            celestialBaseAlpha,
            maxOf(bestLocalAlpha, celestialBaseAlpha),
            localBlendRatio
        )
        val primarySoft = lerp(celestialSoftness, 0.30f, localBlendRatio * 0.6f)
        val primaryLenScale = lerp(CELESTIAL_LENGTH_SCALE, LOCAL_LENGTH_SCALE, localBlendRatio)

        val clearanceShiftX = (clearance * primarySlopeX * 0.40f).coerceIn(-96f, 96f)
        val castOffsetX = (primarySlopeX * safeHeight * primaryLenScale).coerceIn(
            -safeHeight * 1.48f,
            safeHeight * 1.48f
        )
        val clearanceSoftBoost = (clearance / CLEARANCE_FADE_HEIGHT).coerceIn(0f, 1.4f) * 0.42f

        out.primaryActive = true
        out.primarySlopeX = primarySlopeX
        out.primaryOriginShiftX = clearanceShiftX
        out.primaryCastOffsetX = castOffsetX
        out.primaryCastOffsetY = 0f
        out.primarySkewX = (primarySlopeX * 0.64f).coerceIn(-1.05f, 1.05f)
        out.primaryAlpha = (primaryBaseAlpha * heightFade).coerceIn(0.04f, 0.56f)
        out.primarySoftness = (primarySoft + clearanceSoftBoost).coerceIn(0.18f, 0.92f)

        // 4. Bayangan sekunder (dual-light pada EXTREME & MAX) hanya bila ada cahaya kedua di sisi berlawanan
        //    (mencegah duplikasi bayangan ganda pada sisi yang sama).
        if (allowDualShadow && localLightAuthority > 0.25f) {
            var secSlope = 0f
            var secWeight = 0f
            var secAlphaRaw = 0f

            val firstOpposes = bestLocalSlopeX * primarySlopeX <= 0.05f || abs(primarySlopeX) < 0.25f
            val secondOpposes = secondLocalSlopeX * primarySlopeX <= 0.05f || abs(primarySlopeX) < 0.25f
            val celestialOpposes = celestialSlopeX * primarySlopeX <= 0.05f || abs(primarySlopeX) < 0.25f

            val firstDistinct = firstOpposes && bestLocalWeight > 0.16f && abs(bestLocalSlopeX - primarySlopeX) > 0.42f
            val secondDistinct = secondOpposes && secondLocalWeight > 0.16f && abs(secondLocalSlopeX - primarySlopeX) > 0.42f
            val celestialDistinct = celestialOpposes && celestialStrength > 0.18f && abs(celestialSlopeX - primarySlopeX) > 0.42f

            val firstScore = if (firstDistinct) bestLocalWeight else 0f
            val secondScore = if (secondDistinct) secondLocalWeight else 0f
            val celestialScore = if (celestialDistinct) celestialStrength * 0.85f else 0f

            when {
                secondScore >= firstScore && secondScore >= celestialScore && secondDistinct -> {
                    secSlope = secondLocalSlopeX
                    secWeight = secondLocalWeight
                    secAlphaRaw = secondLocalAlpha * 0.62f
                }
                firstScore >= celestialScore && firstDistinct -> {
                    secSlope = bestLocalSlopeX
                    secWeight = bestLocalWeight
                    secAlphaRaw = bestLocalAlpha * 0.62f
                }
                celestialDistinct -> {
                    secSlope = celestialSlopeX
                    secWeight = celestialStrength
                    secAlphaRaw = celestialBaseAlpha * 0.50f
                }
            }

            if (secWeight > 0.16f && abs(secSlope - primarySlopeX) > 0.42f) {
                val secAlpha = (secAlphaRaw * heightFade).coerceIn(0f, 0.28f)
                if (secAlpha > 0.04f) {
                    out.secondaryActive = true
                    out.secondaryOriginShiftX = (clearance * secSlope * 0.40f).coerceIn(-96f, 96f)
                    out.secondaryCastOffsetX = (secSlope * safeHeight * 0.64f).coerceIn(
                        -safeHeight * 1.25f,
                        safeHeight * 1.25f
                    )
                    out.secondaryCastOffsetY = 0f
                    out.secondarySkewX = (secSlope * 0.52f).coerceIn(-0.90f, 0.90f)
                    out.secondaryAlpha = secAlpha
                    out.secondarySoftness = (0.44f + clearanceSoftBoost).coerceIn(0.30f, 0.92f)
                }
            }
        }
    }

    /**
     * Menemukan batas horizontal `[outBounds[0] = leftWorldX, outBounds[1] = rightWorldX]` dari platform
     * bilik melayang apabila [receiverGroundY] berada di atas permukaan lantai utama.
     * Mengembalikan `true` jika bayangan mendarat pada platform melayang (sehingga wajib di-clip agar
     * bayangan tidak pernah menjulur keluar ke udara kosong di tepi platform).
     */
    fun findFloatingPlatformBounds(
        world: RealmWorld,
        worldX: Float,
        receiverGroundY: Float,
        outBounds: FloatArray
    ): Boolean {
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        if (receiverGroundY >= surfaceY - 12f) return false
        val halfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (abs(booth.y - receiverGroundY) <= 4f && abs(worldX - booth.x) <= halfW + 10f) {
                outBounds[0] = booth.x - halfW
                outBounds[1] = booth.x + halfW
                return true
            }
        }
        return false
    }

    /**
     * Menghitung faktor oklusi naungan atas (`0f` = cahaya langsung penuh, hingga `0.72f` = teduh pekat)
     * saat suatu entitas berada di dalam proyeksi bayangan platform bilik melayang, kanopi Pohon Yggdrasil,
     * atau di dalam atap Gubuk kayu Sarang NPC. Dipakai oleh shader pencahayaan sprite agar karakter
     * benar-benar terlihat masuk ke area teduh seperti pencahayaan film (bukan hanya bayangan lantai!).
     */
    fun computeOverheadOcclusion(
        worldX: Float,
        feetWorldY: Float,
        world: RealmWorld,
        sunAngleRad: Float,
        sunElev: Float,
        isSnowstormActive: Boolean
    ): Float {
        val zone = world.zoneBounds.zoneAtWorldX(worldX)
        val zoneSlopeX = solveZoneDirectionalSlope(zone, sunAngleRad, sunElev)
        var shade = 0f

        // 1. Di dalam Gubuk kayu Sarang NPC (terlindung penuh di bawah atap sirap kayu).
        val shelter = world.nestShelter
        if (shelter.isInsideShelter(worldX, feetWorldY - 10f)) {
            val edgeDist = minOf(worldX - shelter.leftWallX, shelter.rightWallX - worldX).coerceAtLeast(0f)
            val edgeSmooth = (edgeDist / 16f).coerceIn(0f, 1f)
            val shelterShade = (if (isSnowstormActive) 0.42f else 0.62f) * edgeSmooth
            if (shelterShade > shade) shade = shelterShade
        }

        // 2. Di bawah proyeksi bayangan kanopi Pohon Yggdrasil.
        if (zone == WorldZone.EARTH && feetWorldY >= world.yggdrasilY - 24f) {
            val canopyShadowCenter = world.yggdrasilX + zoneSlopeX * 72f
            val distFromCanopy = abs(worldX - canopyShadowCenter)
            if (distFromCanopy < 84f) {
                val canopyFactor = (1f - ((distFromCanopy - 44f) / 40f).coerceIn(0f, 1f)) * 0.48f
                if (canopyFactor > shade) shade = canopyFactor
            }
        }

        // 3. Di bawah proyeksi bayangan Platform Bilik Melayang (LOWER_BOOTH_ROW / UPPER_BOOTH_ROW).
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= feetWorldY - 16f) continue
            val dropH = (feetWorldY - booth.y).coerceAtLeast(16f)
            val shadowCenter = booth.x + zoneSlopeX * dropH * 0.68f
            val dist = abs(worldX - shadowCenter)
            if (dist < boothHalfW + 14f) {
                val edge = 1f - ((dist - (boothHalfW - 6f)) / 20f).coerceIn(0f, 1f)
                val boothShade = edge * 0.54f
                if (boothShade > shade) shade = boothShade
            }
        }

        return shade.coerceIn(0f, 0.72f)
    }

    private fun applyZoneTint(zone: WorldZone, isWinterSnow: Boolean, out: CastShadowProjection) {
        when {
            isWinterSnow && zone == WorldZone.EARTH -> {
                out.primaryTintR = 0.08f
                out.primaryTintG = 0.14f
                out.primaryTintB = 0.28f
            }
            zone == WorldZone.HELL -> {
                out.primaryTintR = 0.08f
                out.primaryTintG = 0.02f
                out.primaryTintB = 0.07f
            }
            zone == WorldZone.HEAVEN -> {
                out.primaryTintR = 0.12f
                out.primaryTintG = 0.17f
                out.primaryTintB = 0.34f
            }
            else -> {
                out.primaryTintR = 0.04f
                out.primaryTintG = 0.06f
                out.primaryTintB = 0.14f
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
