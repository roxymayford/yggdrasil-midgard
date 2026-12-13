package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.ui.world.tile.WorldZone

/**
 * Fungsi matematika murni (tanpa dependensi Android) untuk kabut volumetrik berlapis parallax
 * (*Volumetric Parallax Fog*) di zona Neraka, Bumi, dan Surga.
 */
internal object VolumetricFogMath {

    const val PARALLAX_FAR: Float = 0.18f
    const val PARALLAX_MID: Float = 0.42f
    const val PARALLAX_NEAR_MID: Float = 0.72f
    const val PARALLAX_FOREGROUND: Float = 1.12f
    const val ZONE_SEAM_FEATHER_PX: Float = 76f

    /** Mengembalikan faktor parallax horizontal untuk indeks lapis kabut ke-[layerIndex]. */
    fun layerParallaxFactor(layerIndex: Int): Float = when (layerIndex) {
        0 -> PARALLAX_FAR
        1 -> PARALLAX_MID
        2 -> PARALLAX_NEAR_MID
        else -> PARALLAX_FOREGROUND
    }

    /**
     * Menghitung offset scroll parallax dalam koordinat dunia, terbungkus positif pada `[0f, tileWidthWorld)`.
     * Jika [allowPulsing] bernilai `false`, pergerakan angin dibekukan secara aman.
     */
    fun computeParallaxOffsetWorld(
        cameraOriginX: Float,
        parallaxFactor: Float,
        timeSec: Float,
        driftSpeedWorldPerSec: Float,
        allowPulsing: Boolean,
        tileWidthWorld: Float
    ): Float {
        val safeTileW = tileWidthWorld.coerceAtLeast(1f)
        val drift = if (allowPulsing) timeSec * driftSpeedWorldPerSec else 0f
        val raw = cameraOriginX * parallaxFactor + drift
        val wrapped = raw % safeTileW
        return if (wrapped < 0f) wrapped + safeTileW else wrapped
    }

    /** Menghitung densitas dasar kabut vulkanik Neraka. */
    fun computeHellFogDensity(isExtremeOrMax: Boolean): Float =
        if (isExtremeOrMax) 0.30f else 0.24f

    /**
     * Menghitung densitas kabut atmosferik Bumi berdasarkan fase waktu hari (fajar/senja/malam)
     * serta dorongan cuaca hujan dan kabut subuh.
     */
    fun computeEarthFogDensity(
        dawnFactor: Float,
        sunsetFactor: Float,
        nightFactor: Float,
        rainIntensity: Float,
        dawnFogIntensity: Float,
        isExtremeOrMax: Boolean
    ): Float {
        val dawn = dawnFactor.coerceIn(0f, 1f)
        val sunset = sunsetFactor.coerceIn(0f, 1f)
        val night = nightFactor.coerceIn(0f, 1f)
        val rain = rainIntensity.coerceIn(0f, 1f)
        val dawnFog = dawnFogIntensity.coerceIn(0f, 1f)

        val baseTimeDensity = when {
            sunset > 0.12f -> 0.13f + sunset * 0.11f
            dawn > 0.12f -> 0.13f + dawn * 0.10f
            night > 0.20f -> 0.11f + night * 0.09f
            else -> 0.08f
        }
        val weatherBoost = rain * 0.11f + dawnFog * 0.10f
        val tierScale = if (isExtremeOrMax) 1.12f else 1.0f
        return ((baseTimeDensity + weatherBoost) * tierScale).coerceIn(0.06f, 0.34f)
    }

    /** Menghitung densitas dasar kabut awan Surga. */
    fun computeHeavenFogDensity(isExtremeOrMax: Boolean): Float =
        if (isExtremeOrMax) 0.26f else 0.21f

    /**
     * Menghitung densitas kabut rendah lapisan foreground di sekitar garis permukaan lantai
     * agar tetap atmosferik tanpa mengaburkan siluet karakter.
     */
    fun computeForegroundMistDensity(
        zone: WorldZone,
        dawnFactor: Float,
        nightFactor: Float,
        rainIntensity: Float,
        dawnFogIntensity: Float
    ): Float {
        val raw = when (zone) {
            WorldZone.HELL -> 0.19f
            WorldZone.HEAVEN -> 0.16f
            WorldZone.EARTH -> {
                val dawn = dawnFactor.coerceIn(0f, 1f)
                val night = nightFactor.coerceIn(0f, 1f)
                val rain = rainIntensity.coerceIn(0f, 1f)
                val dawnFog = dawnFogIntensity.coerceIn(0f, 1f)
                0.06f + dawnFog * 0.10f + rain * 0.08f + maxOf(dawn, night) * 0.04f
            }
        }
        return raw.coerceIn(0.04f, 0.22f)
    }

    /**
     * Menghitung bobot blending mulus lintas batas zona `[hellW, earthW, heavenW]` ke dalam
     * [outWeights] (panjang >= 3) tanpa alokasi objek; jumlah ketiga bobot selalu `1.0f`.
     */
    fun computeZoneBlendWeights(
        screenX: Float,
        hellSeamX: Float,
        heavenSeamX: Float,
        featherPx: Float = ZONE_SEAM_FEATHER_PX,
        outWeights: FloatArray
    ) {
        if (outWeights.size < 3) return
        val safeFeather = featherPx.coerceAtLeast(1f)
        val safeHeavenSeam = maxOf(heavenSeamX, hellSeamX)

        val hellToEarth = smoothstep(hellSeamX - safeFeather, hellSeamX + safeFeather, screenX)
        val earthToHeaven = smoothstep(safeHeavenSeam - safeFeather, safeHeavenSeam + safeFeather, screenX)

        val rawHell = 1f - hellToEarth
        val rawHeaven = earthToHeaven
        val rawEarth = (hellToEarth * (1f - earthToHeaven)).coerceAtLeast(0f)
        val sum = (rawHell + rawEarth + rawHeaven).coerceAtLeast(0.0001f)

        outWeights[0] = rawHell / sum
        outWeights[1] = rawEarth / sum
        outWeights[2] = rawHeaven / sum
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
