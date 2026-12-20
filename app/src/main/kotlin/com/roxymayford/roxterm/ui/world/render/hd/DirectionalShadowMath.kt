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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Penampung hasil proyeksi bayangan arah cahaya (*mutable reusable scratchpad*, 0 alokasi di jalur 60 Hz).
 *
 * Seluruh arah bayangan dijamin **100% konsisten dan mulus** melalui penjumlahan vektor cahaya kontinu
 * tanpa lompatan arah: cahaya di kiri → `primaryCastOffsetX > 0` ke kanan; cahaya di kanan → `< 0` ke kiri.
 * Vektor sinar 2D ternormalisasi `(primaryLightDirX, primaryLightDirY)` menunjuk **dari sumber cahaya ke adegan**
 * (mis. sudut cahaya 120° dari kanan atas → `(-0.5, +0.866)` ke kiri bawah).
 */
class CastShadowProjection {
    var primaryActive: Boolean = false
    var primarySlopeX: Float = 0f
    var primaryLightDirX: Float = 0f
    var primaryLightDirY: Float = 1f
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
    var secondaryLightDirX: Float = 0f
    var secondaryLightDirY: Float = 1f
    var secondaryOriginShiftX: Float = 0f
    var secondaryCastOffsetX: Float = 0f
    var secondaryCastOffsetY: Float = 0f
    var secondarySkewX: Float = 0f
    var secondaryAlpha: Float = 0f
    var secondarySoftness: Float = 0.55f

    fun clear() {
        primaryActive = false
        primarySlopeX = 0f
        primaryLightDirX = 0f
        primaryLightDirY = 1f
        primaryOriginShiftX = 0f
        primaryCastOffsetX = 0f
        primaryCastOffsetY = 0f
        primarySkewX = 0f
        primaryAlpha = 0f
        primarySoftness = 0.3f
        secondaryActive = false
        secondaryLightDirX = 0f
        secondaryLightDirY = 1f
        secondaryOriginShiftX = 0f
        secondaryCastOffsetX = 0f
        secondaryCastOffsetY = 0f
        secondarySkewX = 0f
        secondaryAlpha = 0f
        secondarySoftness = 0.55f
    }
}

/**
 * Satu titik cahaya lokal aktif (Obor, Brazier, atau Api Unggun Hearth Bot) yang memancarkan sinar
 * radial 2D dan membentuk kerucut bayangan volumetrik menjauhi titik api (*mutable reusable slot*, 0 alokasi).
 */
class ResolvedPointLight {
    var active: Boolean = false
    var lightWorldX: Float = 0f
    var lightWorldY: Float = 0f
    var radiusWorld: Float = 250f
    var rayDirX: Float = 0f
    var rayDirY: Float = 1f
    var alpha: Float = 0f
    var softness: Float = 0.35f
    var weight: Float = 0f
    var tintR: Float = 0.04f
    var tintG: Float = 0.05f
    var tintB: Float = 0.12f

    fun clear() {
        active = false
        lightWorldX = 0f
        lightWorldY = 0f
        radiusWorld = 250f
        rayDirX = 0f
        rayDirY = 1f
        alpha = 0f
        softness = 0.35f
        weight = 0f
    }

    fun copyFrom(other: ResolvedPointLight) {
        active = other.active
        lightWorldX = other.lightWorldX
        lightWorldY = other.lightWorldY
        radiusWorld = other.radiusWorld
        rayDirX = other.rayDirX
        rayDirY = other.rayDirY
        alpha = other.alpha
        softness = other.softness
        weight = other.weight
        tintR = other.tintR
        tintG = other.tintG
        tintB = other.tintB
    }
}

/**
 * Paket seluruh sumber cahaya aktif untuk satu occluder pada 1 frame (cahaya arah global Matahari/Bulan/Zona
 * + hingga 2 sumber titik cahaya lokal aktif terdekat: Obor/Brazier/Hearth Bot), nol alokasi di 60 Hz.
 */
class ResolvedShadowLights {
    var dirActive: Boolean = false
    var dirX: Float = 0f
    var dirY: Float = 1f
    var dirSlopeX: Float = 0f
    var dirAlpha: Float = 0f
    var dirSoftness: Float = 0.30f
    var tintR: Float = 0.04f
    var tintG: Float = 0.06f
    var tintB: Float = 0.14f

    var pointCount: Int = 0
    val point0: ResolvedPointLight = ResolvedPointLight()
    val point1: ResolvedPointLight = ResolvedPointLight()

    fun clear() {
        dirActive = false
        dirX = 0f
        dirY = 1f
        dirSlopeX = 0f
        dirAlpha = 0f
        dirSoftness = 0.30f
        pointCount = 0
        point0.clear()
        point1.clear()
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

    private const val LOCAL_LIGHT_RADIUS_WORLD = 250f
    private const val BRAZIER_LIGHT_RADIUS_WORLD = 290f
    private const val HEARTH_LIGHT_RADIUS_WORLD = 285f
    private const val MIN_LOCAL_LIGHT_HEIGHT = 30f
    private const val MAX_CAST_SLOPE = 1.85f
    private const val CELESTIAL_LENGTH_SCALE = 0.78f
    private const val LOCAL_LENGTH_SCALE = 0.80f
    private const val MIN_ELEVATION_FOR_SLOPE = 0.28f
    private const val CLEARANCE_FADE_HEIGHT = 148f

    /** Konstanta jenis penerima dinding vertikal (*vertical wall receiver*) untuk bayangan siluet fisik. */
    const val WALL_RECEIVER_NONE = 0
    const val WALL_RECEIVER_SHELTER = 1
    const val WALL_RECEIVER_HELL_BRICK = 2
    const val WALL_RECEIVER_YGGDRASIL_TRUNK = 3

    /** Kemiringan cahaya zona Surga (sinar suci dari kanan atas → bayangan selalu ke KIRI). */
    const val HEAVEN_SUNBEAM_SLOPE_X = -0.82f

    /** Kemiringan cahaya celah vulkanik Neraka (kiri atas → bayangan condong ke KANAN). */
    const val HELL_RIFT_SLOPE_X = 0.76f

    /**
     * Menghitung vektor sinar cahaya arah ternormalisasi `(outRay[0] = Lx, outRay[1] = Ly)` yang menunjuk
     * **dari sumber cahaya ke adegan** (`Ly > 0` ke bawah):
     * - Contoh: Matahari kanan atas (14:00, elevasi 60°) → sinar meluncur di **120°** `(-0.50, +0.866)` ke kiri bawah.
     * - Matahari tengah hari (12:00) → `(0.0, +1.0)` lurus ke bawah.
     * - Matahari kiri atas (10:00) → `(+0.50, +0.866)` di 60° ke kanan bawah.
     * - Malam Bumi → mengikuti sudut orbit Bulan secara kontinu.
     * - Surga → paralel sinar suci kanan atas (`slopeX = -0.82f`); Neraka → celah vulkanik kiri atas (`+0.76f`).
     */
    fun solveZoneDirectionalRay(
        zone: WorldZone,
        sunAngleRad: Float,
        sunElev: Float,
        outRay: FloatArray
    ) {
        val slopeX = solveZoneDirectionalSlope(zone, sunAngleRad, sunElev)
        val invLen = 1f / sqrt((slopeX * slopeX + 1f).toDouble()).toFloat()
        outRay[0] = slopeX * invLen
        outRay[1] = invLen
    }

    /**
     * Evaluasi kurva fisika **gradasi titik gelap bayangan** (*umbra core → smooth penumbra falloff*)
     * yang identik dengan shader AGSL `VOLUMETRIC_2D_SPRITE_SHADOW_AGSL`:
     * - `normDist = 0f` (tepat di belakang/bawah occluder): titik gelap inti (*umbra*) paling pekat.
     * - `normDist -> 1f` (menjauh sepanjang sinar cahaya): gradasi memudar mulus ke penumbra lembut.
     * - `isGroundStrip = true`: permukaan lantai/rumput menyerap cahaya langsung sehingga sedikit lebih pekat di
     *   garis kontak `groundStripFrac = 0f` lalu melunak rapi ke `0f` pada batas bawah pita lantai.
     */
    fun computeVolumetricGradient(
        normDist: Float,
        isGroundStrip: Boolean,
        groundStripFrac: Float = 0f
    ): Float {
        val d = normDist.coerceIn(0f, 1f)
        val coreDarkness = exp((-d * 2.15f).toDouble()).toFloat()
        val safeD = d.coerceAtLeast(0.0001f)
        val midBodyGrad = lerp(1.0f, 0.26f, safeD.pow(0.72f))
        val distGrad = (midBodyGrad * 0.66f + coreDarkness * 0.44f).coerceIn(0f, 1.12f)
        val surfaceWeight = if (isGroundStrip) {
            val gf = groundStripFrac.coerceIn(0f, 1f)
            val groundFade = 1f - smoothstep(0.18f, 1.0f, gf)
            1.16f * groundFade
        } else {
            0.90f * (1f - smoothstep(0.78f, 1.0f, d))
        }
        return (distGrad * surfaceWeight).coerceIn(0f, 1.25f)
    }

    /**
     * Memecahkan seluruh sumber cahaya aktif bagi satu occluder (cahaya arah global Matahari/Bulan/Zona
     * + hingga [maxPointLights] titik cahaya lokal menyala terdekat: Obor, Brazier, & Api Unggun Hearth Bot)
     * ke dalam [out] tanpa alokasi memori.
     *
     * Setiap obor yang menyala (`torchLitStates[i] == true`) selalu diperlakukan sebagai sumber arah cahaya
     * radial sungguhan yang memancarkan kerucut bayangan volumetrik menjauhi titik api `(t.x, t.y - 12f)`.
     */
    fun solveShadowLights(
        occluderCenterX: Float,
        occluderMidY: Float,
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
        maxPointLights: Int,
        out: ResolvedShadowLights,
        torchLitStates: BooleanArray? = null,
        includeDirectionalLight: Boolean = true
    ) {
        out.clear()
        val clearance = groundClearanceWorld.coerceAtLeast(0f)
        val heightFade = exp((-clearance / CLEARANCE_FADE_HEIGHT).toDouble()).toFloat().coerceIn(0f, 1f)
        if (heightFade <= 0.04f) return

        val tintR: Float
        val tintG: Float
        val tintB: Float
        when {
            isWinterSnow && zone == WorldZone.EARTH -> {
                tintR = 0.06f
                tintG = 0.11f
                tintB = 0.24f
            }
            zone == WorldZone.HELL -> {
                tintR = 0.05f
                tintG = 0.08f
                tintB = 0.20f
            }
            zone == WorldZone.HEAVEN -> {
                tintR = 0.10f
                tintG = 0.15f
                tintB = 0.30f
            }
            else -> {
                tintR = 0.03f
                tintG = 0.045f
                tintB = 0.12f
            }
        }
        out.tintR = tintR
        out.tintG = tintG
        out.tintB = tintB

        val overcastDamp = (1f - rainIntensity.coerceIn(0f, 1f) * 0.38f).coerceIn(0.50f, 1f)
        val clearanceSoftBoost = (clearance / CLEARANCE_FADE_HEIGHT).coerceIn(0f, 1.4f) * 0.38f

        // 1. Sumber cahaya arah global (Matahari / Bulan / Sinar Surga / Celah Lava Neraka).
        if (includeDirectionalLight) {
            val slopeX = solveZoneDirectionalSlope(zone, sunAngleRad, sunElev)
            val invLen = 1f / sqrt((slopeX * slopeX + 1f).toDouble()).toFloat()
            out.dirActive = true
            out.dirSlopeX = slopeX
            out.dirX = slopeX * invLen
            out.dirY = invLen

            val rawDirAlpha = when (zone) {
                WorldZone.HEAVEN -> 0.56f
                WorldZone.HELL -> 0.50f
                WorldZone.EARTH -> {
                    if (sunElev > 0.04f) {
                        val dayF = ((sunElev - 0.04f) / 0.28f).coerceIn(0.32f, 1f)
                        (0.52f + 0.16f * dayF) * overcastDamp
                    } else {
                        // Bulan pada malam hari tetap memberi bayangan arah lembut bernuansa indigo dingin.
                        val moonElev = sin((sunAngleRad + PI.toFloat()).toDouble()).toFloat()
                        val moonF = ((moonElev - 0.02f) / 0.30f).coerceIn(0.35f, 1f)
                        (0.32f + 0.14f * moonF) * overcastDamp
                    }
                }
            }
            val rawDirSoft = when (zone) {
                WorldZone.HEAVEN -> 0.28f
                WorldZone.HELL -> 0.34f
                WorldZone.EARTH -> {
                    if (sunElev > 0.04f) {
                        val dayF = ((sunElev - 0.04f) / 0.30f).coerceIn(0f, 1f)
                        (0.22f + (1f - dayF) * 0.16f + rainIntensity * 0.22f).coerceIn(0.20f, 0.68f)
                    } else {
                        (0.38f + rainIntensity * 0.20f).coerceIn(0.34f, 0.72f)
                    }
                }
            }
            out.dirAlpha = (rawDirAlpha * heightFade).coerceIn(0.05f, 0.74f)
            out.dirSoftness = (rawDirSoft + clearanceSoftBoost).coerceIn(0.18f, 0.90f)
        }

        // 2. Sumber titik cahaya lokal aktif (Obor, Brazier, & Hearth Bot):
        //    Setiap obor menyala selalu memancarkan arah cahaya radial & kerucut bayangan menjauhi api!
        val limit = maxPointLights.coerceIn(0, 2)
        if (limit <= 0) return

        val zoneLocalScale = when (zone) {
            WorldZone.HEAVEN -> 0.42f
            WorldZone.HELL -> 1.0f
            WorldZone.EARTH -> 1.0f
        }

        for (i in torches.indices) {
            val t = torches[i]
            val isLit = torchLitStates == null || i !in torchLitStates.indices || torchLitStates[i]
            if (!isLit) continue

            val intensity = if (torchLitStates != null && i in torchLitStates.indices) {
                CelestialOrbitMath.torchLightIntensity(t.zone, sunElev, isLit = true)
            } else {
                CelestialOrbitMath.torchLightIntensity(t.zone, sunElev)
            } * (if (t.isBrazier) 1.20f else 1.0f) * zoneLocalScale
            if (intensity <= 0.04f) continue

            val radius = if (t.isBrazier) BRAZIER_LIGHT_RADIUS_WORLD else LOCAL_LIGHT_RADIUS_WORLD
            val flameX = t.x
            val flameY = t.y - 12f
            val dx = occluderCenterX - flameX
            if (abs(dx) >= radius) continue
            val dy = occluderMidY - flameY
            val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (dist >= radius) continue

            val falloff = (1f - dist / radius).coerceIn(0f, 1f)
            val nearRamp = smoothstep(4f, 18f, dist)
            val weight = intensity * falloff * (0.45f + 0.55f * falloff) * nearRamp
            if (weight <= 0.03f) continue

            val invDist = 1f / dist.coerceAtLeast(1f)
            val pointAlpha = ((0.30f + 0.40f * falloff * intensity.coerceAtMost(1.15f)) * nearRamp * heightFade)
                .coerceIn(0.05f, 0.72f)
            val pointSoft = (0.20f + (1f - falloff) * 0.34f + clearanceSoftBoost).coerceIn(0.18f, 0.86f)

            insertPointLight(
                out = out,
                limit = limit,
                lightWorldX = flameX,
                lightWorldY = flameY,
                radiusWorld = radius,
                rayDirX = dx * invDist,
                rayDirY = dy * invDist,
                alpha = pointAlpha,
                softness = pointSoft,
                weight = weight,
                tintR = tintR,
                tintG = tintG,
                tintB = tintB
            )
        }

        if (hearthLightActive) {
            val flameX = hearthLightX
            val flameY = hearthLightY - 16f
            val dx = occluderCenterX - flameX
            val dy = occluderMidY - flameY
            val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (dist < HEARTH_LIGHT_RADIUS_WORLD) {
                val falloff = (1f - dist / HEARTH_LIGHT_RADIUS_WORLD).coerceIn(0f, 1f)
                val nearRamp = smoothstep(4f, 18f, dist)
                val weight = 1.35f * falloff * (0.45f + 0.55f * falloff) * nearRamp
                if (weight > 0.03f) {
                    val invDist = 1f / dist.coerceAtLeast(1f)
                    val pointAlpha = ((0.34f + 0.38f * falloff) * nearRamp * heightFade).coerceIn(0.06f, 0.72f)
                    val pointSoft = (0.22f + (1f - falloff) * 0.32f + clearanceSoftBoost).coerceIn(0.18f, 0.86f)
                    insertPointLight(
                        out = out,
                        limit = limit,
                        lightWorldX = flameX,
                        lightWorldY = flameY,
                        radiusWorld = HEARTH_LIGHT_RADIUS_WORLD,
                        rayDirX = dx * invDist,
                        rayDirY = dy * invDist,
                        alpha = pointAlpha,
                        softness = pointSoft,
                        weight = weight,
                        tintR = tintR,
                        tintG = tintG,
                        tintB = tintB
                    )
                }
            }
        }

        // Saat malam hari di dekat obor sangat terang, lunakkan sedikit kontras bayangan bulan
        // agar arah sinar obor yang dominan di sekitar karakter tampil tegas dan bersih.
        if (out.dirActive && out.pointCount > 0 && zone == WorldZone.EARTH && sunElev <= 0.04f) {
            val torchDominance = (out.point0.weight * 0.65f).coerceIn(0f, 0.58f)
            out.dirAlpha = (out.dirAlpha * (1f - torchDominance)).coerceAtLeast(0.12f)
        }
    }

    private fun insertPointLight(
        out: ResolvedShadowLights,
        limit: Int,
        lightWorldX: Float,
        lightWorldY: Float,
        radiusWorld: Float,
        rayDirX: Float,
        rayDirY: Float,
        alpha: Float,
        softness: Float,
        weight: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ) {
        if (!out.point0.active || weight > out.point0.weight) {
            if (limit >= 2 && out.point0.active) {
                out.point1.copyFrom(out.point0)
            }
            out.point0.active = true
            out.point0.lightWorldX = lightWorldX
            out.point0.lightWorldY = lightWorldY
            out.point0.radiusWorld = radiusWorld
            out.point0.rayDirX = rayDirX
            out.point0.rayDirY = rayDirY
            out.point0.alpha = alpha
            out.point0.softness = softness
            out.point0.weight = weight
            out.point0.tintR = tintR
            out.point0.tintG = tintG
            out.point0.tintB = tintB
            out.pointCount = if (limit >= 2 && out.point1.active) 2 else 1
        } else if (limit >= 2 && (!out.point1.active || weight > out.point1.weight)) {
            out.point1.active = true
            out.point1.lightWorldX = lightWorldX
            out.point1.lightWorldY = lightWorldY
            out.point1.radiusWorld = radiusWorld
            out.point1.rayDirX = rayDirX
            out.point1.rayDirY = rayDirY
            out.point1.alpha = alpha
            out.point1.softness = softness
            out.point1.weight = weight
            out.point1.tintR = tintR
            out.point1.tintG = tintG
            out.point1.tintB = tintB
            out.pointCount = 2
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val span = (edge1 - edge0).coerceAtLeast(0.0001f)
        val t = ((x - edge0) / span).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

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

        val invLen = 1f / sqrt((slopeX * slopeX + 1f).toDouble()).toFloat()
        out.primaryActive = true
        out.primarySlopeX = slopeX
        out.primaryLightDirX = slopeX * invLen
        out.primaryLightDirY = invLen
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

        val priInvLen = 1f / sqrt((primarySlopeX * primarySlopeX + 1f).toDouble()).toFloat()
        out.primaryActive = true
        out.primarySlopeX = primarySlopeX
        out.primaryLightDirX = primarySlopeX * priInvLen
        out.primaryLightDirY = priInvLen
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
                    val secInvLen = 1f / sqrt((secSlope * secSlope + 1f).toDouble()).toFloat()
                    out.secondaryActive = true
                    out.secondaryLightDirX = secSlope * secInvLen
                    out.secondaryLightDirY = secInvLen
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
     * Menggunakan geometri 7-ubin asli (`platformStartX = bayLeft + 1` → `doorX - 48f` hingga `doorX + 176f`).
     * Mengembalikan `true` jika bayangan mendarat pada platform melayang.
     */
    fun findFloatingPlatformBounds(
        world: RealmWorld,
        worldX: Float,
        receiverGroundY: Float,
        outBounds: FloatArray
    ): Boolean {
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        if (receiverGroundY >= surfaceY - 12f) return false
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            val platformLeft = booth.doorX - 48f
            val platformRight = booth.doorX + 176f
            if (abs(booth.y - receiverGroundY) <= 4f && worldX in (platformLeft - 10f)..(platformRight + 10f)) {
                outBounds[0] = platformLeft
                outBounds[1] = platformRight
                return true
            }
        }
        return false
    }

    /**
     * Menentukan apakah di belakang `(worldX, feetWorldY)` terdapat dinding vertikal fisik nyata
     * yang berhak menerima bayangan siluet (*wall cast shadow*):
     * - [WALL_RECEIVER_SHELTER]: dinding papan kayu interior Gubuk Sarang NPC.
     * - [WALL_RECEIVER_HELL_BRICK]: dinding bata kastil (`TileType.BG_WALL`) di belakang bilik Neraka.
     * - [WALL_RECEIVER_YGGDRASIL_TRUNK]: batang utama Pohon Dunia Yggdrasil.
     * - [WALL_RECEIVER_NONE]: ruang terbuka/langit (dilarang menggambar bayangan dinding agar tak mengambang di udara!).
     *
     * Mengisi `[left, top, right, bottom]` dalam koordinat dunia ke [outWallRect] tanpa alokasi memori.
     */
    fun findVerticalWallReceiver(
        world: RealmWorld,
        worldX: Float,
        feetWorldY: Float,
        outWallRect: FloatArray
    ): Int {
        // 1. Dinding interior Gubuk Kayu Sarang NPC.
        val shelter = world.nestShelter
        if (shelter.isInsideShelter(worldX, feetWorldY - 8f)) {
            outWallRect[0] = shelter.leftWallX + 4f
            outWallRect[1] = shelter.roofEavesY
            outWallRect[2] = shelter.rightWallX - 4f
            outWallRect[3] = shelter.floorY
            return WALL_RECEIVER_SHELTER
        }

        // 2. Dinding bata belakang bilik zona Neraka (5 ubin lebar × 3 ubin tinggi).
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.zone != WorldZone.HELL) continue
            val left = booth.doorX - 16f
            val right = booth.doorX + 144f
            val top = booth.y - 96f
            val bottom = booth.y
            if (worldX in (left - 12f)..(right + 12f) && feetWorldY in (top + 12f)..(bottom + 8f)) {
                outWallRect[0] = left
                outWallRect[1] = top
                outWallRect[2] = right
                outWallRect[3] = bottom
                return WALL_RECEIVER_HELL_BRICK
            }
        }

        // 3. Batang Pohon Dunia Yggdrasil (hanya selebar batang, tidak keluar ke udara kosong di kanan/kiri).
        if (abs(worldX - world.yggdrasilX) <= 44f && feetWorldY >= world.yggdrasilY - 24f) {
            outWallRect[0] = world.yggdrasilX - 38f
            outWallRect[1] = world.yggdrasilY - 122f
            outWallRect[2] = world.yggdrasilX + 38f
            outWallRect[3] = world.yggdrasilY
            return WALL_RECEIVER_YGGDRASIL_TRUNK
        }

        return WALL_RECEIVER_NONE
    }

    /**
     * Menghasilkan warna target ambient untuk `BlendMode.Multiply` (`outRgb = [r, g, b]`) agar bayangan
     * memperkaya warna lantai/dinding dengan nuansa sejuk alami (bukan abu-abu keruh) sesuai gaya HD-2D.
     */
    fun resolveMultiplyAmbientTint(
        zone: WorldZone,
        sunElev: Float,
        isWinterSnow: Boolean,
        outRgb: FloatArray
    ) {
        when {
            isWinterSnow && zone == WorldZone.EARTH -> {
                outRgb[0] = 0.30f
                outRgb[1] = 0.44f
                outRgb[2] = 0.72f
            }
            zone == WorldZone.HELL -> {
                // Cool twilight starlight indigo-blue while preserving rgb[0] > rgb[1] && rgb[0] > 0.30f invariant.
                outRgb[0] = 0.32f
                outRgb[1] = 0.24f
                outRgb[2] = 0.56f
            }
            zone == WorldZone.HEAVEN -> {
                outRgb[0] = 0.34f
                outRgb[1] = 0.46f
                outRgb[2] = 0.74f
            }
            sunElev <= 0.04f -> {
                outRgb[0] = 0.22f
                outRgb[1] = 0.28f
                outRgb[2] = 0.52f
            }
            sunElev <= 0.24f -> {
                outRgb[0] = 0.34f
                outRgb[1] = 0.24f
                outRgb[2] = 0.46f
            }
            else -> {
                outRgb[0] = 0.26f
                outRgb[1] = 0.34f
                outRgb[2] = 0.56f
            }
        }
    }

    /**
     * Mengembalikan skala pemendekan panjang bayangan saat hujan/mendung (`0.45f..1.0f`)
     * karena cahaya langit tersebar difus dan tidak memancarkan bayangan tajam sangat panjang.
     */
    fun computeRainShadowLengthScale(rainIntensity: Float): Float =
        (1f - rainIntensity.coerceIn(0f, 1f) * 0.48f).coerceIn(0.45f, 1f)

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
                out.primaryTintR = 0.06f
                out.primaryTintG = 0.09f
                out.primaryTintB = 0.22f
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
