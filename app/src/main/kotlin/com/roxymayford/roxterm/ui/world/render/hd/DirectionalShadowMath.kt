package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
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
 * Menyimpan:
 * - **Bayangan Lantai Primer & Sekunder** (menempel ketat pada permukaan padat/platform hasil raycast ke bawah,
 *   selalu berlawanan arah sumber cahaya: cahaya kiri → `primaryCastOffsetX > 0` ke kanan).
 * - **Bayangan Dinding / Backdrop 2.5D Sinematik** (`wallOffsetX/Y`, `wallScale`, `wallAlpha`) agar karakter
 *   dan properti juga memproyeksikan siluet bayangan bergaya film ke latar belakang/dinding di belakangnya!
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
    var primaryTintG: Float = 0.04f
    var primaryTintB: Float = 0.10f

    var secondaryActive: Boolean = false
    var secondaryOriginShiftX: Float = 0f
    var secondaryCastOffsetX: Float = 0f
    var secondaryCastOffsetY: Float = 0f
    var secondarySkewX: Float = 0f
    var secondaryAlpha: Float = 0f
    var secondarySoftness: Float = 0.55f

    // Proyeksi bayangan dinding/backdrop 2.5D (tidak hanya di lantai, terasa sinematik seperti film).
    var wallActive: Boolean = false
    var wallOffsetX: Float = 0f
    var wallOffsetY: Float = 0f
    var wallScale: Float = 1.04f
    var wallAlpha: Float = 0f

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
        wallActive = false
        wallOffsetX = 0f
        wallOffsetY = 0f
        wallScale = 1.04f
        wallAlpha = 0f
    }
}

/**
 * Solver fisika optik 2D murni (nol dependensi Android) untuk:
 * 1. Raycast vertikal ke bawah pada [TileMap] guna mengunci permukaan penerima bayangan yang sebenarnya
 *    (mencegah bayangan ikut melompat naik ke udara saat *single jump* maupun *double jump* tinggi!).
 * 2. Proyeksi bayangan lantai primer & dual-light berlawanan arah Matahari, Bulan, Obor, Lentera, & Hearth Bot.
 * 3. Proyeksi bayangan backdrop/dinding 2.5D sinematik + sudut berkas bayangan volumetrik.
 */
object DirectionalShadowMath {

    private const val LOCAL_LIGHT_RADIUS_WORLD = 240f
    private const val HEARTH_LIGHT_RADIUS_WORLD = 265f
    private const val MIN_LOCAL_LIGHT_HEIGHT = 24f
    private const val MAX_CAST_SLOPE = 2.05f
    private const val CELESTIAL_LENGTH_SCALE = 0.72f
    private const val LOCAL_LENGTH_SCALE = 0.78f
    private const val MIN_ELEVATION_FOR_SLOPE = 0.26f
    private const val CLEARANCE_FADE_HEIGHT = 128f

    /**
     * Memancarkan raycast vertikal lurus ke bawah dari `(worldX, feetWorldY)` pada [tileMap] untuk menemukan
     * koordinat Y permukaan lantai padat atau platform satu arah (*one-way*) pertama di bawah entitas.
     *
     * Menjamin bayangan **selalu menempel pada lantai/platform nyata** dan tidak pernah ikut terangkat
     * ke udara saat pemain melakukan *double jump* setinggi apa pun!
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
                // Jika kaki sedikit di dalam ubin padat karena tepi pijakan, kembalikan permukaan atas ubin tersebut.
                return rowTopY
            }
            if (tileMap.isOneWay(tx, row) && rowTopY >= feetWorldY - 2.5f) {
                return rowTopY
            }
        }
        return RealmLayout.GROUND_SURFACE_ROW * tileSizeF
    }

    /**
     * Menghitung proyeksi bayangan lantai (primer + dual-light opsional) sekaligus bayangan backdrop/dinding
     * 2.5D sinematik ke dalam penampung [out] tanpa alokasi objek.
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
        out: CastShadowProjection
    ) {
        out.clear()
        val safeHeight = casterHeightWorld.coerceAtLeast(8f)
        val clearance = groundClearanceWorld.coerceAtLeast(0f)
        val heightFade = exp((-clearance / CLEARANCE_FADE_HEIGHT).toDouble()).toFloat().coerceIn(0f, 1f)

        // 1. Hitung kontribusi cahaya langit/zona (sinar paralel jauh: Matahari / Bulan / Cahaya Zona).
        val celestialSlopeX: Float
        val celestialStrength: Float
        val celestialBaseAlpha: Float
        val celestialSoftness: Float
        val overcastDamp = (1f - rainIntensity.coerceIn(0f, 1f) * 0.45f).coerceIn(0.45f, 1f)

        when (zone) {
            WorldZone.EARTH -> {
                if (sunElev > 0.02f) {
                    // Siang/Subuh/Sore: cos(sunAngle) < 0 berarti Matahari di KIRI → bayangan ke KANAN (+).
                    val sunCos = cos(sunAngleRad.toDouble()).toFloat()
                    val safeElev = sunElev.coerceAtLeast(MIN_ELEVATION_FOR_SLOPE)
                    celestialSlopeX = (-sunCos / safeElev).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
                    val daylightFactor = ((sunElev - 0.02f) / 0.24f).coerceIn(0.28f, 1f)
                    celestialStrength = (0.72f + 0.28f * daylightFactor) * overcastDamp
                    celestialBaseAlpha = (0.34f + 0.14f * daylightFactor) * overcastDamp
                    celestialSoftness = (0.24f + (1f - daylightFactor) * 0.22f + rainIntensity * 0.24f).coerceIn(0.20f, 0.72f)
                } else {
                    // Malam di Bumi: Bulan berada 180 derajat berlawanan Matahari.
                    val moonAngle = sunAngleRad + PI.toFloat()
                    val moonCos = cos(moonAngle.toDouble()).toFloat()
                    val moonElev = sin(moonAngle.toDouble()).toFloat().coerceAtLeast(MIN_ELEVATION_FOR_SLOPE)
                    celestialSlopeX = (-moonCos / moonElev).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
                    celestialStrength = 0.42f * overcastDamp
                    celestialBaseAlpha = 0.26f * overcastDamp
                    celestialSoftness = 0.44f
                }
            }
            WorldZone.HELL -> {
                // Celah cahaya langit Neraka berada di kiri atas (0.24 viewport), bayangan condong ke kanan.
                celestialSlopeX = 0.74f
                celestialStrength = 0.30f
                celestialBaseAlpha = 0.28f
                celestialSoftness = 0.38f
            }
            WorldZone.HEAVEN -> {
                // Cahaya suci langit Surga berada di kanan atas (0.72 viewport), bayangan condong ke kiri.
                celestialSlopeX = -0.68f
                celestialStrength = 0.64f
                celestialBaseAlpha = 0.28f
                celestialSoftness = 0.34f
            }
        }

        // 2. Cari dua sumber cahaya lokal terkuat (obor, brazier, lentera, atau tungku Hearth Bot).
        var bestLocalWeight = 0f
        var bestLocalSlopeX = 0f
        var bestLocalAlpha = 0f
        var bestLocalProximity = 0f
        var bestLocalDyNorm = 0f

        var secondLocalWeight = 0f
        var secondLocalSlopeX = 0f
        var secondLocalAlpha = 0f

        val casterMidY = casterGroundY - clearance - safeHeight * 0.42f

        for (i in torches.indices) {
            val t = torches[i]
            val dxFromLight = casterX - t.x
            if (abs(dxFromLight) > LOCAL_LIGHT_RADIUS_WORLD) continue
            val lightY = t.y - 10f
            val dyFromLight = casterMidY - lightY
            val dist = sqrt((dxFromLight * dxFromLight + dyFromLight * dyFromLight).toDouble()).toFloat()
            if (dist >= LOCAL_LIGHT_RADIUS_WORLD) continue

            val intensity = CelestialOrbitMath.torchLightIntensity(t.zone, sunElev) *
                if (t.isBrazier) 1.24f else 1.0f
            if (intensity <= 0.08f) continue

            val falloff = 1f - dist / LOCAL_LIGHT_RADIUS_WORLD
            val weight = intensity * falloff * falloff * 1.35f
            if (weight <= 0.04f) continue

            val lightHeightAboveGround = (casterGroundY - lightY).coerceAtLeast(MIN_LOCAL_LIGHT_HEIGHT)
            val slopeX = (dxFromLight / lightHeightAboveGround).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
            val localAlpha = (0.20f + 0.32f * falloff * intensity.coerceAtMost(1.1f)).coerceIn(0.14f, 0.48f)

            if (weight > bestLocalWeight) {
                secondLocalWeight = bestLocalWeight
                secondLocalSlopeX = bestLocalSlopeX
                secondLocalAlpha = bestLocalAlpha
                bestLocalWeight = weight
                bestLocalSlopeX = slopeX
                bestLocalAlpha = localAlpha
                bestLocalProximity = falloff
                bestLocalDyNorm = (dyFromLight / 90f).coerceIn(-0.85f, 0.85f)
            } else if (weight > secondLocalWeight) {
                secondLocalWeight = weight
                secondLocalSlopeX = slopeX
                secondLocalAlpha = localAlpha
            }
        }

        if (hearthLightActive) {
            val dxFromLight = casterX - hearthLightX
            val lightY = hearthLightY - 14f
            val dyFromLight = casterMidY - lightY
            val dist = sqrt((dxFromLight * dxFromLight + dyFromLight * dyFromLight).toDouble()).toFloat()
            if (dist < HEARTH_LIGHT_RADIUS_WORLD) {
                val falloff = 1f - dist / HEARTH_LIGHT_RADIUS_WORLD
                val weight = 1.45f * falloff * falloff
                val lightHeightAboveGround = (casterGroundY - lightY).coerceAtLeast(MIN_LOCAL_LIGHT_HEIGHT)
                val slopeX = (dxFromLight / lightHeightAboveGround).coerceIn(-MAX_CAST_SLOPE, MAX_CAST_SLOPE)
                val localAlpha = (0.22f + 0.34f * falloff).coerceIn(0.16f, 0.50f)
                if (weight > bestLocalWeight) {
                    secondLocalWeight = bestLocalWeight
                    secondLocalSlopeX = bestLocalSlopeX
                    secondLocalAlpha = bestLocalAlpha
                    bestLocalWeight = weight
                    bestLocalSlopeX = slopeX
                    bestLocalAlpha = localAlpha
                    bestLocalProximity = falloff
                    bestLocalDyNorm = (dyFromLight / 90f).coerceIn(-0.85f, 0.85f)
                } else if (weight > secondLocalWeight) {
                    secondLocalWeight = weight
                    secondLocalSlopeX = slopeX
                    secondLocalAlpha = localAlpha
                }
            }
        }

        // 3. Pilih sumber cahaya dominan (primer) secara mulus tanpa lompatan sudut.
        val localDominates = bestLocalWeight > celestialStrength * 0.85f
        val primarySlopeX: Float
        val primaryBaseAlpha: Float
        val primarySoft: Float
        val primaryLenScale: Float

        if (localDominates) {
            val blendToLocal = ((bestLocalWeight - celestialStrength * 0.85f) / 0.35f).coerceIn(0f, 1f)
            primarySlopeX = if (allowDualShadow) {
                bestLocalSlopeX
            } else {
                lerp(celestialSlopeX, bestLocalSlopeX, blendToLocal)
            }
            primaryBaseAlpha = maxOf(bestLocalAlpha, celestialBaseAlpha * 0.85f)
            primarySoft = 0.28f + (1f - blendToLocal) * 0.14f
            primaryLenScale = LOCAL_LENGTH_SCALE
        } else {
            val localInfluence = if (allowDualShadow || bestLocalWeight <= 0.05f) {
                0f
            } else {
                (bestLocalWeight / (bestLocalWeight + celestialStrength)).coerceIn(0f, 0.55f)
            }
            primarySlopeX = lerp(celestialSlopeX, bestLocalSlopeX, localInfluence)
            primaryBaseAlpha = celestialBaseAlpha
            primarySoft = celestialSoftness
            primaryLenScale = CELESTIAL_LENGTH_SCALE
        }

        // Warna tint bayangan alami sesuai bioma & musim.
        when {
            isWinterSnow && zone == WorldZone.EARTH -> {
                out.primaryTintR = 0.07f
                out.primaryTintG = 0.12f
                out.primaryTintB = 0.24f
            }
            zone == WorldZone.HELL -> {
                out.primaryTintR = 0.07f
                out.primaryTintG = 0.02f
                out.primaryTintB = 0.06f
            }
            zone == WorldZone.HEAVEN -> {
                out.primaryTintR = 0.10f
                out.primaryTintG = 0.12f
                out.primaryTintB = 0.22f
            }
            else -> {
                out.primaryTintR = 0.04f
                out.primaryTintG = 0.05f
                out.primaryTintB = 0.12f
            }
        }

        out.primarySlopeX = primarySlopeX

        // 4. Proyeksi bayangan dinding / backdrop 2.5D bergaya film (tetap aktif halus bahkan saat melompat!).
        val wallAlphaBase = when {
            localDominates -> (0.14f + bestLocalProximity * 0.18f).coerceIn(0.10f, 0.32f)
            zone == WorldZone.HELL -> 0.20f
            zone == WorldZone.HEAVEN -> 0.14f
            else -> (0.13f + (1f - abs(sunElev).coerceIn(0f, 1f)) * 0.10f) * overcastDamp
        }
        val wallAirFade = exp((-clearance / 240f).toDouble()).toFloat().coerceIn(0.22f, 1f)
        val wallAlpha = (wallAlphaBase * wallAirFade).coerceIn(0f, 0.32f)
        if (wallAlpha > 0.03f) {
            out.wallActive = true
            // Bergeser tegas berlawanan arah cahaya (cahaya kiri → bayangan dinding di kanan belakang!).
            val wallHorizReach = if (localDominates) 18f + bestLocalProximity * 14f else 15f
            out.wallOffsetX = (primarySlopeX * wallHorizReach).coerceIn(-36f, 36f)
            // Cahaya tinggi (Matahari) menggeser bayangan dinding sedikit ke bawah; obor rendah sedikit ke atas!
            out.wallOffsetY = if (localDominates) {
                (bestLocalDyNorm * 10f - 2f).coerceIn(-12f, 8f)
            } else {
                (3f + abs(sunElev).coerceIn(0f, 1f) * 5f).coerceIn(2f, 9f)
            }
            // Saat sangat dekat obor, bayangan di dinding membesar dramatis seperti film!
            out.wallScale = if (localDominates) {
                (1.04f + bestLocalProximity * 0.18f).coerceIn(1.02f, 1.24f)
            } else {
                1.04f
            }
            out.wallAlpha = wallAlpha
        }

        // 5. Proyeksi bayangan lantai primer (hanya bila cukup dekat permukaan agar tidak samar total).
        if (heightFade > 0.04f) {
            val clearanceShiftX = (clearance * primarySlopeX * 0.38f).coerceIn(-92f, 92f)
            val castOffsetX = (primarySlopeX * safeHeight * primaryLenScale).coerceIn(
                -safeHeight * 1.45f,
                safeHeight * 1.45f
            )
            val clearanceSoftBoost = (clearance / CLEARANCE_FADE_HEIGHT).coerceIn(0f, 1.4f) * 0.42f

            out.primaryActive = true
            out.primaryOriginShiftX = clearanceShiftX
            out.primaryCastOffsetX = castOffsetX
            out.primaryCastOffsetY = 0f
            out.primarySkewX = (primarySlopeX * 0.52f).coerceIn(-0.92f, 0.92f)
            out.primaryAlpha = (primaryBaseAlpha * heightFade).coerceIn(0.03f, 0.56f)
            out.primarySoftness = (primarySoft + clearanceSoftBoost).coerceIn(0.18f, 0.94f)

            // 6. Bayangan sekunder (dual-light pada EXTREME & MAX) bila ada sumber kedua di arah cukup berbeda.
            if (allowDualShadow) {
                var secSlope = 0f
                var secWeight = 0f
                var secAlphaRaw = 0f
                if (localDominates) {
                    val secondLocalDistinct = secondLocalWeight > 0.14f && abs(secondLocalSlopeX - primarySlopeX) > 0.32f
                    val celestialDistinct = celestialStrength > 0.14f && abs(celestialSlopeX - primarySlopeX) > 0.32f
                    val secondLocalOpposing = secondLocalSlopeX * primarySlopeX < 0f
                    val secondLocalScore = if (secondLocalDistinct) {
                        secondLocalWeight * if (secondLocalOpposing) 1.25f else 1.0f
                    } else {
                        0f
                    }
                    val celestialScore = if (celestialDistinct) celestialStrength else 0f
                    if (secondLocalScore >= celestialScore && secondLocalDistinct) {
                        secSlope = secondLocalSlopeX
                        secWeight = secondLocalWeight
                        secAlphaRaw = secondLocalAlpha * 0.65f
                    } else if (celestialDistinct) {
                        secSlope = celestialSlopeX
                        secWeight = celestialStrength
                        secAlphaRaw = celestialBaseAlpha * 0.55f
                    }
                } else {
                    secSlope = bestLocalSlopeX
                    secWeight = bestLocalWeight
                    secAlphaRaw = bestLocalAlpha * 0.65f
                }

                if (secWeight > 0.14f && abs(secSlope - primarySlopeX) > 0.32f) {
                    val secAlpha = (secAlphaRaw * heightFade).coerceIn(0f, 0.32f)
                    if (secAlpha > 0.04f) {
                        out.secondaryActive = true
                        out.secondaryOriginShiftX = (clearance * secSlope * 0.38f).coerceIn(-92f, 92f)
                        out.secondaryCastOffsetX = (secSlope * safeHeight * 0.64f).coerceIn(
                            -safeHeight * 1.25f,
                            safeHeight * 1.25f
                        )
                        out.secondaryCastOffsetY = 0f
                        out.secondarySkewX = (secSlope * 0.46f).coerceIn(-0.85f, 0.85f)
                        out.secondaryAlpha = secAlpha
                        out.secondarySoftness = (0.46f + clearanceSoftBoost).coerceIn(0.32f, 0.94f)
                    }
                }
            }
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
