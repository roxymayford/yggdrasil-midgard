package com.roxymayford.roxterm.ui.world.render

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import com.roxymayford.roxterm.ui.world.tile.ZoneBounds
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fungsi matematika murni tanpa dependensi Android untuk tata letak langit atas dan pengulangan
 * masker *ordered Bayer 8×8* yang mulus secara vertikal.
 */
internal object ParallaxBackgroundMath {

    const val UPPER_SKY_HEIGHT_PX = 384

    /**
     * Menghitung pergeseran gelombang horizontal masker transisi zona yang periodik penuh terhadap
     * [periodHeight] sehingga pengulangan vertikal (`y = 0` vs `y = periodHeight`) tetap mulus.
     */
    fun bayerWaveShift(y: Int, periodHeight: Int): Float {
        val safePeriod = periodHeight.coerceAtLeast(1)
        val twoPiOverH = (2.0 * PI) / safePeriod
        return (sin(y * twoPiOverH * 3.0) * 4.5 + cos(y * twoPiOverH * 6.0) * 2.5).toFloat()
    }

    /**
     * Mengembalikan koordinat Y awal `<= 0` terdekat yang selaras fasa terhadap [anchorY]
     * untuk ubin vertikal setinggi [tileHeight] piksel layar.
     */
    fun computeVerticalTileStart(anchorY: Int, tileHeight: Int): Int {
        val safeHeight = tileHeight.coerceAtLeast(1)
        val rem = ((anchorY % safeHeight) + safeHeight) % safeHeight
        return if (rem == 0) 0 else rem - safeHeight
    }

    /**
     * Menghitung posisi layar teratas lapisan langit atas agar tepat menempel di atas [bgScreenTop].
     */
    fun computeUpperSkyTop(bgScreenTop: Int, scaledUpperHeight: Int): Int {
        return bgScreenTop - scaledUpperHeight
    }
}

/**
 * Fungsi matematika murni tanpa dependensi Android untuk menghitung orbit 24 jam
 * Matahari Robotik & Bulan Robotik berdasarkan jam lokal serta fase rotasi mekanik.
 */
internal object CelestialOrbitMath {

    const val SECONDS_PER_DAY = 86_400f
    private const val MS_PER_DAY = 86_400_000L
    private const val VISIBLE_ELEVATION_CUTOFF = -0.22f
    private const val DEFAULT_FRAME_DURATION_MS = 240L

    private val defaultTimeZone: TimeZone
        get() = TimeZone.getDefault()

    /**
     * Mengembalikan jumlah detik lokal dalam hari berjalan (`0f..<86_400f`) tanpa alokasi objek.
     */
    fun currentLocalSecondsOfDay(
        nowEpochMs: Long = System.currentTimeMillis(),
        tzOffsetMs: Int = defaultTimeZone.getOffset(nowEpochMs)
    ): Float {
        val rem = (nowEpochMs + tzOffsetMs.toLong()) % MS_PER_DAY
        val positiveMs = if (rem < 0L) rem + MS_PER_DAY else rem
        return positiveMs / 1000f
    }

    /**
     * Sudut orbit Matahari (radian): `06:00` = `PI` (terbit kiri), `12:00` = `PI/2` (zenit),
     * `18:00` = `0` (terbenam kanan), `00:00` = `3*PI/2` (nadir).
     */
    fun sunAngleRad(secondsOfDay: Float): Float {
        val wrapped = ((secondsOfDay % SECONDS_PER_DAY) + SECONDS_PER_DAY) % SECONDS_PER_DAY
        val frac = wrapped / SECONDS_PER_DAY
        return ((0.75 - frac) * 2.0 * PI).toFloat()
    }

    /**
     * Sudut orbit Bulan (radian), berlawanan 180 derajat terhadap Matahari.
     */
    fun moonAngleRad(secondsOfDay: Float): Float {
        return sunAngleRad(secondsOfDay) + PI.toFloat()
    }

    const val BG_WORLD_TOP_Y = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE - 264f
    const val HORIZON_WORLD_Y = BG_WORLD_TOP_Y + 96f
    const val ZENITH_WORLD_Y = BG_WORLD_TOP_Y - 120f
    const val ORBIT_RADIUS_WORLD_Y = HORIZON_WORLD_Y - ZENITH_WORLD_Y

    /**
     * Koordinat X dunia benda langit — tetap menyatu di langit dunia (tidak mengikuti kamera/pemain).
     */
    fun orbitWorldX(angleRad: Float, zoneBounds: ZoneBounds): Float {
        val earthCenterX = (zoneBounds.hellEndWorldX + zoneBounds.heavenStartWorldX) * 0.5f
        val radiusWorldX = ((zoneBounds.heavenStartWorldX - zoneBounds.hellEndWorldX) * 0.5f * 0.80f)
            .coerceAtLeast(160f)
        return earthCenterX + cos(angleRad.toDouble()).toFloat() * radiusWorldX
    }

    /**
     * Koordinat Y dunia benda langit — tetap menyatu di kubah langit dunia (tidak mengikuti lompatan pemain).
     */
    fun orbitWorldY(angleRad: Float): Float {
        return HORIZON_WORLD_Y - sin(angleRad.toDouble()).toFloat() * ORBIT_RADIUS_WORLD_Y
    }

    /**
     * Bernilai `true` apabila benda langit berada di atas batas cakrawala visibilitas.
     */
    fun isBodyVisible(angleRad: Float): Boolean {
        return sin(angleRad.toDouble()).toFloat() >= VISIBLE_ELEVATION_CUTOFF
    }

    /**
     * Faktor malam penuh zona Bumi (`0f` = siang cerah, `1f` = tengah malam).
     */
    fun earthNightFactor(sunElevation: Float): Float {
        return ((0.18f - sunElevation) / 0.40f).coerceIn(0f, 1f)
    }

    /**
     * Faktor fajar/senja zona Bumi (`1f` saat matahari terbit/terbenam, `0f` saat siang/tengah malam).
     */
    fun earthTwilightFactor(sunElevation: Float): Float {
        return (1f - abs(sunElevation) / 0.28f).coerceIn(0f, 1f)
    }

    /**
     * Faktor shader subuh / fajar zona Bumi (`0f..1f`, aktif sekitar `04:30..07:45` saat `cos(sunAngleRad) < 0`).
     */
    fun earthDawnFactor(sunAngleRad: Float): Float {
        val sunElev = sin(sunAngleRad.toDouble()).toFloat()
        val sunCos = cos(sunAngleRad.toDouble()).toFloat()
        val morningSide = ((-sunCos - 0.10f) / 0.35f).coerceIn(0f, 1f)
        val elevWeight = if (sunElev <= 0.02f) {
            TorchLightMath.smoothstep((sunElev + 0.38f) / 0.40f)
        } else {
            TorchLightMath.smoothstep((0.44f - sunElev) / 0.42f)
        }
        return (morningSide * elevWeight).coerceIn(0f, 1f)
    }

    /**
     * Faktor shader sore / senja keemasan zona Bumi (`0f..1f`, aktif sekitar `15:40..19:20` saat `cos(sunAngleRad) > 0`).
     */
    fun earthSunsetFactor(sunAngleRad: Float): Float {
        val sunElev = sin(sunAngleRad.toDouble()).toFloat()
        val sunCos = cos(sunAngleRad.toDouble()).toFloat()
        val eveningSide = ((sunCos - 0.10f) / 0.35f).coerceIn(0f, 1f)
        val elevWeight = if (sunElev >= 0.04f) {
            TorchLightMath.smoothstep((0.56f - sunElev) / 0.52f)
        } else {
            TorchLightMath.smoothstep((sunElev + 0.34f) / 0.38f)
        }
        return (eveningSide * elevWeight).coerceIn(0f, 1f)
    }

    /**
     * Opasitas warna malam biru-indigo langit Bumi berdasarkan elevasi Matahari (`sin(sunAngle)`).
     */
    fun earthNightTintAlpha(sunElevation: Float): Float {
        return earthNightFactor(sunElevation) * 0.88f
    }

    /**
     * Opasitas warna senja/fajar jingga pada langit Bumi di sekitar matahari terbit & terbenam.
     */
    fun earthTwilightTintAlpha(sunElevation: Float): Float {
        return earthTwilightFactor(sunElevation) * 0.34f
    }

    /**
     * Opasitas kegelapan dunia latar depan Bumi saat malam sebelum dilubangi cahaya obor.
     * Pada mode `ULTRA`–`MAX` ([isUltraOrHigher] = `true`), selubung malam diperkuat agar
     * kontras dengan bloom/kabut volumetrik dan pendaran obor tetap terasa seperti malam pekat.
     */
    fun earthWorldDarknessAlpha(sunElevation: Float, isUltraOrHigher: Boolean = false): Float {
        val peak = if (isUltraOrHigher) 0.74f else 0.64f
        return earthNightFactor(sunElevation) * peak
    }

    /**
     * Intensitas cahaya obor/lentera (`0f..1f`) per zona, elevasi matahari, dan status nyala [isLit].
     * - Bila [isLit] bernilai `false` (mis. obor Bumi pada pagi/siang hari sebelum dinyalakan Ratatoskr),
     *   selalu mengembalikan `0f`.
     * - Bila [isLit] bernilai `true` di zona Bumi, obor langsung memancarkan pendaran hangat sejak sore
     *   (`>= 0.55f`) dan menguat penuh (`1.0f`) saat malam gelap.
     */
    fun torchLightIntensity(zone: WorldZone, sunElevation: Float, isLit: Boolean): Float {
        if (!isLit) return 0f
        return when (zone) {
            WorldZone.EARTH -> 0.55f + 0.45f * maxOf(
                earthNightFactor(sunElevation),
                earthTwilightFactor(sunElevation) * 0.65f
            )
            WorldZone.HELL -> 0.58f
            WorldZone.HEAVEN -> 0.42f
        }
    }

    /**
     * Intensitas cahaya obor/lentera berbasis elevasi matahari saja (kompatibilitas tanpa mask jadwal):
     * obor Bumi padam (`0f`) pada siang cerah dan menyala kuat saat senja & malam.
     */
    fun torchLightIntensity(zone: WorldZone, sunElevation: Float): Float {
        if (zone == WorldZone.EARTH) {
            val duskOrNight = maxOf(earthNightFactor(sunElevation), earthTwilightFactor(sunElevation))
            if (duskOrNight <= 0.001f) return 0f
            return torchLightIntensity(zone, sunElevation, isLit = true)
        }
        return torchLightIntensity(zone, sunElevation, isLit = true)
    }

    /**
     * Memilih indeks frame aktif klip `"idle"` atlas benda langit tanpa alokasi memori di 60 Hz.
     */
    fun animationFrameIndex(atlas: CharacterAtlas, elapsedMs: Long, reduceFlashing: Boolean): Int {
        val clip = atlas.animations["idle"] ?: return 0
        val frames = clip.frames
        if (frames.isEmpty() || reduceFlashing) {
            return frames.firstOrNull() ?: 0
        }
        val safeElapsed = elapsedMs.coerceAtLeast(0L)
        if (clip.durationsMs.size == frames.size) {
            var totalMs = 0L
            for (i in clip.durationsMs.indices) {
                totalMs += clip.durationsMs[i].coerceAtLeast(1).toLong()
            }
            if (totalMs > 0L) {
                var rem = safeElapsed % totalMs
                for (i in frames.indices) {
                    val dur = clip.durationsMs[i].coerceAtLeast(1).toLong()
                    if (rem < dur) {
                        return frames[i]
                    }
                    rem -= dur
                }
            }
        }
        val frameMs = if (clip.fps > 0.1f) (1000f / clip.fps).toLong().coerceAtLeast(1L) else DEFAULT_FRAME_DURATION_MS
        val idx = ((safeElapsed / frameMs) % frames.size.toLong()).toInt()
        return frames[idx]
    }
}

/**
 * Fungsi matematika murni tanpa dependensi Android untuk menghitung kurva falloff cahaya obor
 * radial yang halus (gaya Terraria, tanpa tepi lingkaran bertingkat) serta dither Bayer 4×4
 * agar tidak muncul banding 8-bit pada kegelapan malam.
 */
internal object TorchLightMath {

    const val LIGHTMAP_SIZE_PX = 128
    const val PLAYER_BODY_CENTER_OFFSET_Y = 34f
    const val PLAYER_BODY_HALF_W = 28f
    const val PLAYER_BODY_HALF_H = 38f

    private val BAYER_4X4 = intArrayOf(
        0, 8, 2, 10,
        12, 4, 14, 6,
        3, 11, 1, 9,
        15, 7, 13, 5
    )

    fun bayerDitherOffset(x: Int, y: Int): Float = (BAYER_4X4[(y and 3) * 4 + (x and 3)] / 16f) - 0.5f

    fun smoothstep(u: Float): Float {
        val c = u.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Menghitung faktor oklusi (`0f` = terbuka penuh, `1f` = tertutup penuh oleh badan pemain)
     * untuk meredupkan pendaran obor saat Devil berdiri di depannya.
     */
    fun playerOcclusionCover(
        torchFlameX: Float,
        torchFlameY: Float,
        playerWorldX: Float,
        playerWorldY: Float
    ): Float {
        if (playerWorldX.isNaN() || playerWorldY.isNaN()) return 0f
        val dx = (torchFlameX - playerWorldX) / PLAYER_BODY_HALF_W
        val dy = (torchFlameY - (playerWorldY - PLAYER_BODY_CENTER_OFFSET_Y)) / PLAYER_BODY_HALF_H
        val normDist = sqrt(dx * dx + dy * dy)
        val t = ((normDist - 0.35f) / 0.85f).coerceIn(0f, 1f)
        return smoothstep(1f - t)
    }

    fun occludedCutoutScale(cover: Float): Float = 1f - 0.35f * cover.coerceIn(0f, 1f)

    fun occludedGlowAlphaScale(cover: Float): Float = 1f - 0.58f * cover.coerceIn(0f, 1f)

    fun occludedRadiusScale(cover: Float): Float = 1f - 0.16f * cover.coerceIn(0f, 1f)

    fun cutoutAlpha(normalizedDist: Float): Float {
        val d = normalizedDist.coerceAtLeast(0f)
        if (d >= 1f) return 0f
        return (exp(-2.6 * d * d).toFloat() * smoothstep(1f - d)).coerceIn(0f, 1f)
    }

    fun glowAlpha(normalizedDist: Float): Float {
        val d = normalizedDist.coerceAtLeast(0f)
        if (d >= 1f) return 0f
        val sm = smoothstep(1f - d)
        val core = exp(-20.0 * d * d).toFloat() * sm
        val spill = exp(-2.8 * d * d).toFloat() * sm
        return (0.34f * core + 0.28f * spill).coerceIn(0f, 1f)
    }

    fun cutoutArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        val alpha = cutoutAlpha(normalizedDist)
        if (alpha <= 0.001f) return 0
        val a = (alpha * 255f + ditherOffset).roundToInt().coerceIn(0, 255)
        if (a == 0) return 0
        return (a shl 24) or 0x00FFFFFF
    }

    fun warmTorchArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        return interpolateGlowArgb(
            normalizedDist = normalizedDist,
            ditherOffset = ditherOffset,
            split = 0.28f,
            coreRgb = 0xFFF6C4,
            midRgb = 0xFFA834,
            outerRgb = 0xD94E10
        )
    }

    fun heavenLanternArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        return interpolateGlowArgb(
            normalizedDist = normalizedDist,
            ditherOffset = ditherOffset,
            split = 0.30f,
            coreRgb = 0xFFFDF0,
            midRgb = 0xFFE58F,
            outerRgb = 0x9ADBF8
        )
    }

    fun dawnSunBloomArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        return interpolateGlowArgb(
            normalizedDist = normalizedDist,
            ditherOffset = ditherOffset,
            split = 0.30f,
            coreRgb = 0xFFF4DC,
            midRgb = 0xFFB580,
            outerRgb = 0xD86892
        )
    }

    fun sunsetSunBloomArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        return interpolateGlowArgb(
            normalizedDist = normalizedDist,
            ditherOffset = ditherOffset,
            split = 0.28f,
            coreRgb = 0xFFF3B8,
            midRgb = 0xFF9638,
            outerRgb = 0xD94226
        )
    }

    fun moonHaloArgb(normalizedDist: Float, ditherOffset: Float = 0f): Int {
        return interpolateGlowArgb(
            normalizedDist = normalizedDist,
            ditherOffset = ditherOffset,
            split = 0.32f,
            coreRgb = 0xE8F8FF,
            midRgb = 0x7FD9FF,
            outerRgb = 0x2C6BA8
        )
    }

    fun sampleVerticalGradientArgb(
        tNorm: Float,
        ditherOffset: Float,
        stops: FloatArray,
        rgbStops: IntArray,
        alphaStops: FloatArray
    ): Int {
        val t = tNorm.coerceIn(0f, 1f)
        var idx = 0
        while (idx + 1 < stops.size && t > stops[idx + 1]) {
            idx++
        }
        val nextIdx = (idx + 1).coerceAtMost(stops.lastIndex)
        val span = (stops[nextIdx] - stops[idx]).coerceAtLeast(1e-5f)
        val localT = if (nextIdx == idx) 0f else ((t - stops[idx]) / span).coerceIn(0f, 1f)

        val alpha = alphaStops[idx] + (alphaStops[nextIdx] - alphaStops[idx]) * localT
        if (alpha <= 0.001f) return 0
        val a = (alpha * 255f + ditherOffset).roundToInt().coerceIn(0, 255)
        if (a == 0) return 0

        val fromRgb = rgbStops[idx]
        val toRgb = rgbStops[nextIdx]
        val r = lerpByte((fromRgb ushr 16) and 0xFF, (toRgb ushr 16) and 0xFF, localT)
        val g = lerpByte((fromRgb ushr 8) and 0xFF, (toRgb ushr 8) and 0xFF, localT)
        val b = lerpByte(fromRgb and 0xFF, toRgb and 0xFF, localT)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun interpolateGlowArgb(
        normalizedDist: Float,
        ditherOffset: Float,
        split: Float,
        coreRgb: Int,
        midRgb: Int,
        outerRgb: Int
    ): Int {
        val d = normalizedDist.coerceAtLeast(0f)
        val alpha = glowAlpha(d)
        if (alpha <= 0.001f) return 0
        val a = (alpha * 255f + ditherOffset).roundToInt().coerceIn(0, 255)
        if (a == 0) return 0
        val fromRgb: Int
        val toRgb: Int
        val t: Float
        if (d <= split) {
            fromRgb = coreRgb
            toRgb = midRgb
            t = d / split
        } else {
            fromRgb = midRgb
            toRgb = outerRgb
            t = ((d - split) / (1f - split)).coerceIn(0f, 1f)
        }
        val r = lerpByte((fromRgb ushr 16) and 0xFF, (toRgb ushr 16) and 0xFF, t)
        val g = lerpByte((fromRgb ushr 8) and 0xFF, (toRgb ushr 8) and 0xFF, t)
        val b = lerpByte(fromRgb and 0xFF, toRgb and 0xFF, t)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerpByte(from: Int, to: Int, t: Float): Int {
        return (from + (to - from) * t).roundToInt().coerceIn(0, 255)
    }
}

/**
 * Perender latar belakang parallax 3 lapis (`sky 0x`, `far 0.2x`, `near 0.5x`) + ekstensi langit atas
 * untuk tiga zona (*Neraka · Bumi · Surga*) dengan transisi *ordered Bayer 8×8 dither*,
 * pembulatan piksel integer, dan nol alokasi objek memori pada jalur 60 fps.
 */
object ParallaxBackgroundRenderer {

    private const val BG_WORLD_TOP_Y = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE - 264f

    private val hellZenithColor = Color(0xFF2E5A89)
    private val earthZenithColor = Color(0xFF265BB8)
    private val heavenZenithColor = Color(0xFF54A8FF)

    private val hellUpperCapColor = Color(0xFF29466E)
    private val hellHorizonFillColor = Color(0xFF34355F)
    private val earthSpringUpperCapColor = Color(0xFF121E48)
    private val earthSummerUpperCapColor = Color(0xFF0E235C)
    private val earthAutumnUpperCapColor = Color(0xFF171E38)
    private val earthWinterUpperCapColor = Color(0xFF0D1B36)
    private val heavenUpperCapColor = Color(0xFF1D4494)

    private val hellFallbackMid = Color(0xFF4E89C6)
    private val earthFallbackMid = Color(0xFF6AC0EE)
    private val earthSummerZenithColor = Color(0xFF1C4BA8)
    private val earthSummerFallbackMid = Color(0xFF67C6F5)
    private val earthAutumnZenithColor = Color(0xFF2F426E)
    private val earthAutumnFallbackMid = Color(0xFFE8C08E)
    private val earthWinterZenithColor = Color(0xFF1D3354)
    private val earthWinterFallbackMid = Color(0xFFB6D3EB)
    private val heavenFallbackMid = Color(0xFF9ADBF8)

    private val winterAuroraBitmap: ImageBitmap by lazy {
        buildVerticalGradientBitmap(
            stops = floatArrayOf(0.00f, 0.24f, 0.56f, 0.84f, 1.00f),
            rgbStops = intArrayOf(0x16325C, 0x3CE0C4, 0x7CF5E2, 0x7A7CF0, 0x1D3354),
            alphaStops = floatArrayOf(0.00f, 0.34f, 0.42f, 0.20f, 0.00f)
        )
    }

    private fun earthUpperCapColorForSeason(season: WorldSeason): Color = when (season) {
        WorldSeason.SPRING -> earthSpringUpperCapColor
        WorldSeason.SUMMER -> earthSummerUpperCapColor
        WorldSeason.AUTUMN -> earthAutumnUpperCapColor
        WorldSeason.WINTER -> earthWinterUpperCapColor
    }

    private val bedrockBottomColor = Color(0xFF120D18)
    private val earthNightTintColor = Color(0xFF060A1C)
    private val earthTerrainNightColor = Color(0xFF040716)
    private val earthWorldNightVeilColor = Color(0xFF030614)
    private val starWhiteColor = Color(0xFFF7F8FC)
    private val starIceColor = Color(0xFFC8EFFF)

    private val lightCutoutBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::cutoutArgb)
    }
    private val warmTorchGlowBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::warmTorchArgb)
    }
    private val heavenLanternGlowBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::heavenLanternArgb)
    }
    private val dawnSkyGradientBitmap: ImageBitmap by lazy {
        buildVerticalGradientBitmap(
            stops = floatArrayOf(0.00f, 0.42f, 0.72f, 1.00f),
            rgbStops = intArrayOf(0x261F54, 0xB85A8B, 0xFF9F6E, 0xFFE2AC),
            alphaStops = floatArrayOf(0.62f, 0.56f, 0.68f, 0.74f)
        )
    }
    private val sunsetSkyGradientBitmap: ImageBitmap by lazy {
        buildVerticalGradientBitmap(
            stops = floatArrayOf(0.00f, 0.40f, 0.72f, 1.00f),
            rgbStops = intArrayOf(0x211442, 0xCC4642, 0xFF8429, 0xFFD066),
            alphaStops = floatArrayOf(0.64f, 0.60f, 0.72f, 0.78f)
        )
    }
    private val dawnAtmosphereBitmap: ImageBitmap by lazy {
        buildVerticalGradientBitmap(
            stops = floatArrayOf(0.00f, 0.55f, 1.00f),
            rgbStops = intArrayOf(0x2A2C64, 0xE88AA0, 0xFFD5A8),
            alphaStops = floatArrayOf(0.24f, 0.18f, 0.26f)
        )
    }
    private val sunsetAtmosphereBitmap: ImageBitmap by lazy {
        buildVerticalGradientBitmap(
            stops = floatArrayOf(0.00f, 0.55f, 1.00f),
            rgbStops = intArrayOf(0x32194A, 0xFF722E, 0xFFB84D),
            alphaStops = floatArrayOf(0.28f, 0.24f, 0.26f)
        )
    }
    private val dawnSunBloomBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::dawnSunBloomArgb)
    }
    private val sunsetSunBloomBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::sunsetSunBloomArgb)
    }
    private val celestialMoonHaloBitmap: ImageBitmap by lazy {
        buildRadialLightmapBitmap(TorchLightMath::moonHaloArgb)
    }

    /**
     * Menggambar seluruh lapisan parallax untuk zona yang terlihat di viewport serta transisi batas zona.
     */
    fun draw(
        drawScope: DrawScope,
        backgrounds: LoadedBackgroundAtlas?,
        zoneBounds: ZoneBounds,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        daySeconds: Float = CelestialOrbitMath.currentLocalSecondsOfDay(),
        elapsedMs: Long = 0L,
        reduceFlashing: Boolean = false,
        activeSeason: WorldSeason = WorldSeason.DEFAULT
    ) {
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellSeamScreenX = ((zoneBounds.hellEndWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val heavenSeamScreenX = ((zoneBounds.heavenStartWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()

        if (backgrounds == null) {
            drawProceduralFallback(
                drawScope = drawScope,
                viewportW = viewportW,
                viewportH = viewportH,
                hellSeamX = hellSeamScreenX,
                heavenSeamX = heavenSeamScreenX,
                activeSeason = activeSeason
            )
            return
        }

        val bgW = backgrounds.spec.width
        val bgH = backgrounds.spec.height
        val scaledBgW = (bgW * worldScale).roundToInt().coerceAtLeast(1)
        val scaledBgH = (bgH * worldScale).roundToInt().coerceAtLeast(1)
        val bgScreenTop = ((BG_WORLD_TOP_Y - cameraOriginY) * worldScale).roundToInt()

        val halfSeamPx = (backgrounds.ditherSeamMask.width * 0.5f * worldScale).roundToInt().toFloat()
        val hellDrawEnd = (hellSeamScreenX + halfSeamPx).coerceIn(0f, viewportW)
        val earthDrawStart = hellDrawEnd
        val earthDrawEnd = (heavenSeamScreenX + halfSeamPx).coerceIn(earthDrawStart, viewportW)
        val heavenDrawStart = earthDrawEnd
        val earthZoneBg = backgrounds.earthForSeason(activeSeason)
        val earthCapColor = earthUpperCapColorForSeason(activeSeason)

        // Dasar gelap untuk area di bawah horizon latar sebelum tertutup bedrock.
        drawScope.drawRect(color = bedrockBottomColor, size = drawScope.size)

        // 1. Gambar zona Neraka (kiri hingga ujung kanan strip transisi Hell|Earth).
        if (hellDrawEnd > 0f) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = backgrounds.hell,
                upperCapColor = hellUpperCapColor,
                isEarthZone = false,
                isHellZone = true,
                activeSeason = activeSeason,
                zoneBounds = zoneBounds,
                celestialSun = backgrounds.celestialSun,
                celestialMoon = backgrounds.celestialMoon,
                leftPx = 0f,
                rightPx = hellDrawEnd,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds,
                daySeconds = daySeconds,
                elapsedMs = elapsedMs,
                reduceFlashing = reduceFlashing
            )
        }

        // 2. Gambar zona Bumi (di antara akhir strip Hell|Earth hingga akhir strip Earth|Heaven).
        if (earthDrawEnd > earthDrawStart) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = earthZoneBg,
                upperCapColor = earthCapColor,
                isEarthZone = true,
                activeSeason = activeSeason,
                zoneBounds = zoneBounds,
                celestialSun = backgrounds.celestialSun,
                celestialMoon = backgrounds.celestialMoon,
                leftPx = earthDrawStart,
                rightPx = earthDrawEnd,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds,
                daySeconds = daySeconds,
                elapsedMs = elapsedMs,
                reduceFlashing = reduceFlashing
            )
        }

        // 3. Gambar zona Surga (dari akhir strip Earth|Heaven hingga tepi kanan layar).
        if (viewportW > heavenDrawStart) {
            drawZoneSpan(
                drawScope = drawScope,
                zoneBg = backgrounds.heaven,
                upperCapColor = heavenUpperCapColor,
                isEarthZone = false,
                activeSeason = activeSeason,
                zoneBounds = zoneBounds,
                celestialSun = backgrounds.celestialSun,
                celestialMoon = backgrounds.celestialMoon,
                leftPx = heavenDrawStart,
                rightPx = viewportW,
                viewportH = viewportH,
                bgScreenTop = bgScreenTop,
                bgW = bgW,
                bgH = bgH,
                scaledBgW = scaledBgW,
                scaledBgH = scaledBgH,
                cameraOriginX = cameraOriginX,
                cameraOriginY = cameraOriginY,
                worldScale = worldScale,
                speeds = backgrounds.spec.parallaxSpeeds,
                daySeconds = daySeconds,
                elapsedMs = elapsedMs,
                reduceFlashing = reduceFlashing
            )
        }

        // 4. Overlay transisi Bayer 8x8 di atas batas zona Hell|Earth dan Earth|Heaven.
        drawSeamOverlay(
            drawScope = drawScope,
            seamCenterScreenX = hellSeamScreenX,
            halfSeamScaledPx = halfSeamPx,
            rightZoneBg = earthZoneBg,
            rightUpperCapColor = earthCapColor,
            rightIsEarthZone = true,
            activeSeason = activeSeason,
            zoneBounds = zoneBounds,
            celestialSun = backgrounds.celestialSun,
            celestialMoon = backgrounds.celestialMoon,
            ditherMask = backgrounds.ditherSeamMask,
            viewportW = viewportW,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            speeds = backgrounds.spec.parallaxSpeeds,
            daySeconds = daySeconds,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing
        )

        drawSeamOverlay(
            drawScope = drawScope,
            seamCenterScreenX = heavenSeamScreenX,
            halfSeamScaledPx = halfSeamPx,
            rightZoneBg = backgrounds.heaven,
            rightUpperCapColor = heavenUpperCapColor,
            rightIsEarthZone = false,
            activeSeason = activeSeason,
            zoneBounds = zoneBounds,
            celestialSun = backgrounds.celestialSun,
            celestialMoon = backgrounds.celestialMoon,
            ditherMask = backgrounds.ditherSeamMask,
            viewportW = viewportW,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            speeds = backgrounds.spec.parallaxSpeeds,
            daySeconds = daySeconds,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing
        )
    }

    private fun drawZoneSpan(
        drawScope: DrawScope,
        zoneBg: LoadedZoneBackground,
        upperCapColor: Color,
        isEarthZone: Boolean,
        activeSeason: WorldSeason,
        zoneBounds: ZoneBounds,
        celestialSun: LoadedCharacterAtlas?,
        celestialMoon: LoadedCharacterAtlas?,
        leftPx: Float,
        rightPx: Float,
        viewportH: Float,
        bgScreenTop: Int,
        bgW: Int,
        bgH: Int,
        scaledBgW: Int,
        scaledBgH: Int,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        speeds: ParallaxSpeeds,
        daySeconds: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        isHellZone: Boolean = false
    ) {
        if (rightPx <= leftPx) return
        val zoneBgTop = if (isHellZone) {
            bgScreenTop - (64f * worldScale).roundToInt()
        } else {
            bgScreenTop
        }
        drawScope.clipRect(left = leftPx, top = 0f, right = rightPx, bottom = viewportH) {
            if (isHellZone) {
                val bottomY = (zoneBgTop + scaledBgH).toFloat()
                if (bottomY < viewportH) {
                    drawScope.drawRect(
                        color = hellHorizonFillColor,
                        topLeft = Offset(leftPx, bottomY.coerceAtLeast(0f)),
                        size = Size(rightPx - leftPx, viewportH - bottomY.coerceAtLeast(0f))
                    )
                }
            }
            if (zoneBgTop > 0) {
                val upperH = zoneBg.upperSky.height
                val scaledUpperH = (upperH * worldScale).roundToInt().coerceAtLeast(1)
                val upperTop = ParallaxBackgroundMath.computeUpperSkyTop(zoneBgTop, scaledUpperH)
                if (upperTop > 0) {
                    drawScope.drawRect(
                        color = upperCapColor,
                        topLeft = Offset(leftPx, 0f),
                        size = Size(rightPx - leftPx, upperTop.toFloat())
                    )
                }
                drawTiledLayer(
                    drawScope = drawScope,
                    bitmap = zoneBg.upperSky,
                    spanLeft = leftPx,
                    spanRight = rightPx,
                    dstY = upperTop,
                    srcW = zoneBg.upperSky.width,
                    srcH = upperH,
                    scaledW = scaledBgW,
                    scaledH = scaledUpperH,
                    scrollWorldX = cameraOriginX * speeds.sky,
                    worldScale = worldScale
                )
            }
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.sky,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = zoneBgTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.sky,
                worldScale = worldScale
            )
            val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
            val sunElev = sin(sunAngle.toDouble()).toFloat()
            val nightFactor = CelestialOrbitMath.earthNightFactor(sunElev)
            val dawnFactor = CelestialOrbitMath.earthDawnFactor(sunAngle)
            val sunsetFactor = CelestialOrbitMath.earthSunsetFactor(sunAngle)
            val sunScreenX = (CelestialOrbitMath.orbitWorldX(sunAngle, zoneBounds) - cameraOriginX) * worldScale
            val sunScreenY = (CelestialOrbitMath.orbitWorldY(sunAngle) - cameraOriginY) * worldScale
            if (isEarthZone) {
                val nightAlpha = CelestialOrbitMath.earthNightTintAlpha(sunElev)
                if (nightAlpha > 0.005f) {
                    drawScope.drawRect(
                        color = earthNightTintColor,
                        topLeft = Offset(leftPx, 0f),
                        size = Size(rightPx - leftPx, viewportH),
                        alpha = nightAlpha
                    )
                }
                if (dawnFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = dawnSkyGradientBitmap,
                        leftPx = leftPx,
                        rightPx = rightPx,
                        viewportH = viewportH,
                        alpha = dawnFactor
                    )
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = dawnSunBloomBitmap,
                        centerX = sunScreenX,
                        centerY = sunScreenY,
                        radiusPx = 280f * worldScale,
                        alpha = dawnFactor * 0.52f,
                        blendMode = BlendMode.Plus
                    )
                }
                if (sunsetFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = sunsetSkyGradientBitmap,
                        leftPx = leftPx,
                        rightPx = rightPx,
                        viewportH = viewportH,
                        alpha = sunsetFactor
                    )
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = sunsetSunBloomBitmap,
                        centerX = sunScreenX,
                        centerY = sunScreenY,
                        radiusPx = 300f * worldScale,
                        alpha = sunsetFactor * 0.58f,
                        blendMode = BlendMode.Plus
                    )
                }
                if (nightFactor > 0.05f) {
                    drawEarthNightStars(
                        drawScope = drawScope,
                        zoneBounds = zoneBounds,
                        leftPx = leftPx,
                        rightPx = rightPx,
                        viewportH = viewportH,
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        nightFactor = nightFactor,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
                    )
                    if (activeSeason == WorldSeason.WINTER && nightFactor > 0.12f) {
                        drawVerticalShaderOverlay(
                            drawScope = drawScope,
                            bitmap = winterAuroraBitmap,
                            leftPx = leftPx,
                            rightPx = rightPx,
                            viewportH = viewportH,
                            alpha = (nightFactor * 0.24f).coerceIn(0f, 0.24f),
                            topPx = 0f,
                            bottomPx = viewportH * 0.55f,
                            blendMode = BlendMode.Plus
                        )
                    }
                }
            }
            val cullMarginPx = 96f * worldScale
            if (celestialSun != null && CelestialOrbitMath.isBodyVisible(sunAngle)) {
                if (sunScreenX >= leftPx - cullMarginPx && sunScreenX <= rightPx + cullMarginPx) {
                    drawCelestialBody(
                        drawScope = drawScope,
                        loaded = celestialSun,
                        haloBitmap = sunsetSunBloomBitmap,
                        cx = sunScreenX,
                        cy = sunScreenY,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
                    )
                }
            }
            val moonAngle = CelestialOrbitMath.moonAngleRad(daySeconds)
            if (celestialMoon != null && CelestialOrbitMath.isBodyVisible(moonAngle)) {
                val moonCx = (CelestialOrbitMath.orbitWorldX(moonAngle, zoneBounds) - cameraOriginX) * worldScale
                val moonCy = (CelestialOrbitMath.orbitWorldY(moonAngle) - cameraOriginY) * worldScale
                if (moonCx >= leftPx - cullMarginPx && moonCx <= rightPx + cullMarginPx) {
                    drawCelestialBody(
                        drawScope = drawScope,
                        loaded = celestialMoon,
                        haloBitmap = celestialMoonHaloBitmap,
                        cx = moonCx,
                        cy = moonCy,
                        worldScale = worldScale,
                        elapsedMs = elapsedMs,
                        reduceFlashing = reduceFlashing
                    )
                }
            }
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.far,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = zoneBgTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.far,
                worldScale = worldScale
            )
            drawTiledLayer(
                drawScope = drawScope,
                bitmap = zoneBg.near,
                spanLeft = leftPx,
                spanRight = rightPx,
                dstY = zoneBgTop,
                srcW = bgW,
                srcH = bgH,
                scaledW = scaledBgW,
                scaledH = scaledBgH,
                scrollWorldX = cameraOriginX * speeds.near,
                worldScale = worldScale
            )
            if (isEarthZone) {
                if (nightFactor > 0.01f) {
                    drawScope.drawRect(
                        color = earthTerrainNightColor,
                        topLeft = Offset(leftPx, 0f),
                        size = Size(rightPx - leftPx, viewportH),
                        alpha = nightFactor * 0.64f
                    )
                }
                if (dawnFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = dawnAtmosphereBitmap,
                        leftPx = leftPx,
                        rightPx = rightPx,
                        viewportH = viewportH,
                        alpha = dawnFactor * 0.42f
                    )
                }
                if (sunsetFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = sunsetAtmosphereBitmap,
                        leftPx = leftPx,
                        rightPx = rightPx,
                        viewportH = viewportH,
                        alpha = sunsetFactor * 0.46f
                    )
                }
            }
        }
    }

    private fun drawEarthNightStars(
        drawScope: DrawScope,
        zoneBounds: ZoneBounds,
        leftPx: Float,
        rightPx: Float,
        viewportH: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        nightFactor: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val earthStartX = zoneBounds.hellEndWorldX
        val earthSpanW = (zoneBounds.heavenStartWorldX - earthStartX).coerceAtLeast(320f)
        val starMinWorldY = CelestialOrbitMath.BG_WORLD_TOP_Y - 220f
        val starSpanWorldH = (CelestialOrbitMath.HORIZON_WORLD_Y - 24f - starMinWorldY).coerceAtLeast(120f)
        for (idx in 0 until 48) {
            val worldX = earthStartX + ((idx * 137 + 41) % 997) / 997f * earthSpanW
            val sx = (worldX - cameraOriginX) * worldScale
            if (sx < leftPx - 4f || sx > rightPx + 4f) continue
            val worldY = starMinWorldY + ((idx * 251 + 19) % 887) / 887f * starSpanWorldH
            val sy = (worldY - cameraOriginY) * worldScale
            if (sy < -4f || sy > viewportH + 4f) continue
            val twinkle = if (reduceFlashing) {
                0.80f
            } else {
                0.45f + 0.55f * (0.5f + 0.5f * sin(elapsedMs * 0.004 + idx * 1.37).toFloat())
            }
            val starAlpha = (nightFactor * twinkle * 0.88f).coerceIn(0f, 1f)
            if (starAlpha <= 0.02f) continue
            val starSize = (if (idx % 5 == 0) 2f else 1f) * worldScale
            drawScope.drawRect(
                color = if (idx % 3 == 0) starIceColor else starWhiteColor,
                topLeft = Offset(sx.roundToInt().toFloat(), sy.roundToInt().toFloat()),
                size = Size(starSize, starSize),
                alpha = starAlpha
            )
        }
    }

    /**
     * Menggambar selubung malam zona Bumi (terlubangi oleh titik api obor & White Door),
     * shader atmosfer subuh/sore, serta pendaran cahaya obor dinamis pada semua zona
     * (dengan peredupan halus bila terhalang badan pemain) setelah ubin dan karakter digambar.
     */
    fun drawWorldNightAndTorchLighting(
        drawScope: DrawScope,
        zoneBounds: ZoneBounds,
        torches: List<TorchAnchor>,
        whiteDoorX: Float,
        whiteDoorY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        daySeconds: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        playerWorldX: Float = Float.NaN,
        playerWorldY: Float = Float.NaN,
        torchLitStates: BooleanArray? = null,
        isUltraOrHigher: Boolean = false
    ) {
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
        val sunElev = sin(sunAngle.toDouble()).toFloat()
        val dawnFactor = CelestialOrbitMath.earthDawnFactor(sunAngle)
        val sunsetFactor = CelestialOrbitMath.earthSunsetFactor(sunAngle)

        // Pass 1: Selubung malam Bumi yang ditembus cahaya obor menyala & pintu putih (BlendMode.DstOut).
        val earthVisLeft = ((zoneBounds.hellEndWorldX - cameraOriginX) * worldScale).roundToInt().toFloat().coerceIn(0f, viewportW)
        val earthVisRight = ((zoneBounds.heavenStartWorldX - cameraOriginX) * worldScale).roundToInt().toFloat().coerceIn(earthVisLeft, viewportW)
        val worldDarkAlpha = CelestialOrbitMath.earthWorldDarknessAlpha(sunElev, isUltraOrHigher = isUltraOrHigher)
        if (earthVisRight > earthVisLeft && worldDarkAlpha > 0.02f) {
            val nativeCanvas = drawScope.drawContext.canvas.nativeCanvas
            nativeCanvas.saveLayer(earthVisLeft, 0f, earthVisRight, viewportH, null)
            drawScope.clipRect(left = earthVisLeft, top = 0f, right = earthVisRight, bottom = viewportH) {
                drawScope.drawRect(
                    color = earthWorldNightVeilColor,
                    topLeft = Offset(earthVisLeft, 0f),
                    size = Size(earthVisRight - earthVisLeft, viewportH),
                    alpha = worldDarkAlpha
                )
                val marginPx = 200f * worldScale
                for (idx in torches.indices) {
                    val torch = torches[idx]
                    if (torch.zone != WorldZone.EARTH) continue
                    val isLit = torchLitStates == null || idx !in torchLitStates.indices || torchLitStates[idx]
                    if (!isLit) continue
                    val cx = (torch.x - cameraOriginX) * worldScale
                    val cy = (torch.y - 10f - cameraOriginY) * worldScale
                    if (cx < earthVisLeft - marginPx || cx > earthVisRight + marginPx) continue
                    val flicker = computeTorchFlicker(elapsedMs, idx, reduceFlashing)
                    val cover = TorchLightMath.playerOcclusionCover(
                        torchFlameX = torch.x,
                        torchFlameY = torch.y - 10f,
                        playerWorldX = playerWorldX,
                        playerWorldY = playerWorldY
                    )
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = lightCutoutBitmap,
                        centerX = cx,
                        centerY = cy,
                        radiusPx = 184f * worldScale * flicker * TorchLightMath.occludedRadiusScale(cover),
                        alpha = 0.96f * TorchLightMath.occludedCutoutScale(cover),
                        blendMode = BlendMode.DstOut
                    )
                }
                val doorCx = (whiteDoorX - cameraOriginX) * worldScale
                val doorCy = (whiteDoorY - 22f - cameraOriginY) * worldScale
                if (doorCx >= earthVisLeft - marginPx && doorCx <= earthVisRight + marginPx) {
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = lightCutoutBitmap,
                        centerX = doorCx,
                        centerY = doorCy,
                        radiusPx = 104f * worldScale,
                        alpha = 0.85f,
                        blendMode = BlendMode.DstOut
                    )
                }
            }
            nativeCanvas.restore()
        }

        // Pass 1B: Shader atmosfer subuh & sore (golden hour) di zona Bumi.
        if (earthVisRight > earthVisLeft && (dawnFactor > 0.01f || sunsetFactor > 0.01f)) {
            val sunScreenX = (CelestialOrbitMath.orbitWorldX(sunAngle, zoneBounds) - cameraOriginX) * worldScale
            val sunScreenY = (CelestialOrbitMath.orbitWorldY(sunAngle) - cameraOriginY) * worldScale
            val bloomX = sunScreenX.coerceIn(earthVisLeft - 80f, earthVisRight + 80f)
            val bloomY = sunScreenY.coerceIn(-40f, viewportH * 0.85f)
            drawScope.clipRect(left = earthVisLeft, top = 0f, right = earthVisRight, bottom = viewportH) {
                if (dawnFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = dawnAtmosphereBitmap,
                        leftPx = earthVisLeft,
                        rightPx = earthVisRight,
                        viewportH = viewportH,
                        alpha = dawnFactor * 0.34f
                    )
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = dawnSunBloomBitmap,
                        centerX = bloomX,
                        centerY = bloomY,
                        radiusPx = 280f * worldScale,
                        alpha = dawnFactor * 0.30f,
                        blendMode = BlendMode.Plus
                    )
                }
                if (sunsetFactor > 0.01f) {
                    drawVerticalShaderOverlay(
                        drawScope = drawScope,
                        bitmap = sunsetAtmosphereBitmap,
                        leftPx = earthVisLeft,
                        rightPx = earthVisRight,
                        viewportH = viewportH,
                        alpha = sunsetFactor * 0.38f
                    )
                    drawRadialLightmap(
                        drawScope = drawScope,
                        bitmap = sunsetSunBloomBitmap,
                        centerX = bloomX,
                        centerY = bloomY,
                        radiusPx = 310f * worldScale,
                        alpha = sunsetFactor * 0.36f,
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }

        // Pass 2: Pendaran aditif hangat di sekitar obor menyala & lentera yang terlihat (meredup saat terhalang badan pemain).
        val glowMarginPx = 192f * worldScale
        for (idx in torches.indices) {
            val torch = torches[idx]
            val intensity = if (torchLitStates != null && idx in torchLitStates.indices) {
                CelestialOrbitMath.torchLightIntensity(torch.zone, sunElev, isLit = torchLitStates[idx])
            } else {
                CelestialOrbitMath.torchLightIntensity(torch.zone, sunElev)
            }
            if (intensity <= 0.05f) continue
            val cx = (torch.x - cameraOriginX) * worldScale
            val cy = (torch.y - 10f - cameraOriginY) * worldScale
            if (cx < -glowMarginPx || cx > viewportW + glowMarginPx || cy < -glowMarginPx || cy > viewportH + glowMarginPx) {
                continue
            }
            val flicker = computeTorchFlicker(elapsedMs, idx, reduceFlashing)
            val cover = TorchLightMath.playerOcclusionCover(
                torchFlameX = torch.x,
                torchFlameY = torch.y - 10f,
                playerWorldX = playerWorldX,
                playerWorldY = playerWorldY
            )
            val isHeaven = torch.zone == WorldZone.HEAVEN
            drawRadialLightmap(
                drawScope = drawScope,
                bitmap = if (isHeaven) heavenLanternGlowBitmap else warmTorchGlowBitmap,
                centerX = cx,
                centerY = cy,
                radiusPx = 176f * worldScale * flicker * TorchLightMath.occludedRadiusScale(cover),
                alpha = (0.95f * intensity * (0.94f + 0.06f * flicker) * TorchLightMath.occludedGlowAlphaScale(cover)).coerceIn(0f, 1f),
                blendMode = BlendMode.Plus
            )
        }
    }

    /**
     * Menggambar pendaran api unggun hangat dari **Hearth Bot** saat badai salju aktif serta
     * aura kehangatan keemasan yang menyelimuti pemain Devil ketika mendekati Hearth Bot.
     */
    fun drawHearthWarmthGlow(
        drawScope: DrawScope,
        hearthWorldX: Float,
        hearthWorldY: Float,
        playerWorldX: Float,
        playerWorldY: Float,
        stormIntensity: Float,
        playerWarmthLevel: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (stormIntensity <= 0.05f) return
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        if (viewportW <= 1f || viewportH <= 1f) return

        val flicker = computeTorchFlicker(elapsedMs, index = 99, reduceFlashing = reduceFlashing)
        val hearthCx = (hearthWorldX - cameraOriginX) * worldScale
        val hearthCy = (hearthWorldY - 18f - cameraOriginY) * worldScale
        val warmth = playerWarmthLevel.coerceIn(0f, 1f)
        val baseRadius = (118f + warmth * 56f) * worldScale * flicker
        if (hearthCx >= -baseRadius && hearthCx <= viewportW + baseRadius) {
            drawRadialLightmap(
                drawScope = drawScope,
                bitmap = warmTorchGlowBitmap,
                centerX = hearthCx,
                centerY = hearthCy,
                radiusPx = baseRadius,
                alpha = ((0.55f + warmth * 0.36f) * stormIntensity.coerceIn(0.25f, 1f)).coerceIn(0f, 0.92f),
                blendMode = BlendMode.Plus
            )
        }

        if (warmth > 0.05f) {
            val playerCx = (playerWorldX - cameraOriginX) * worldScale
            val playerCy = (playerWorldY - 30f - cameraOriginY) * worldScale
            val auraRadius = (58f + warmth * 26f) * worldScale * flicker
            drawRadialLightmap(
                drawScope = drawScope,
                bitmap = warmTorchGlowBitmap,
                centerX = playerCx,
                centerY = playerCy,
                radiusPx = auraRadius,
                alpha = (warmth * 0.48f).coerceIn(0f, 0.55f),
                blendMode = BlendMode.Plus
            )
        }
    }

    private fun buildVerticalGradientBitmap(
        stops: FloatArray,
        rgbStops: IntArray,
        alphaStops: FloatArray
    ): ImageBitmap {
        val w = 4
        val h = TorchLightMath.LIGHTMAP_SIZE_PX
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val invH = 1f / (h - 1).coerceAtLeast(1)
        for (y in 0 until h) {
            val tNorm = y * invH
            val rowOffset = y * w
            for (x in 0 until w) {
                pixels[rowOffset + x] = TorchLightMath.sampleVerticalGradientArgb(
                    tNorm = tNorm,
                    ditherOffset = TorchLightMath.bayerDitherOffset(x, y),
                    stops = stops,
                    rgbStops = rgbStops,
                    alphaStops = alphaStops
                )
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }

    private fun drawVerticalShaderOverlay(
        drawScope: DrawScope,
        bitmap: ImageBitmap,
        leftPx: Float,
        rightPx: Float,
        viewportH: Float,
        alpha: Float,
        topPx: Float = 0f,
        bottomPx: Float = viewportH,
        blendMode: BlendMode = BlendMode.SrcOver
    ) {
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        if (clampedAlpha <= 0.005f) return
        val dstLeft = leftPx.roundToInt()
        val dstRight = rightPx.roundToInt()
        val dstTop = topPx.roundToInt()
        val dstBottom = bottomPx.roundToInt()
        val dstW = (dstRight - dstLeft).coerceAtLeast(1)
        val dstH = (dstBottom - dstTop).coerceAtLeast(1)
        drawScope.drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(dstW, dstH),
            alpha = clampedAlpha,
            blendMode = blendMode,
            filterQuality = FilterQuality.Medium
        )
    }

    private fun buildRadialLightmapBitmap(pixelFor: (Float, Float) -> Int): ImageBitmap {
        val size = TorchLightMath.LIGHTMAP_SIZE_PX
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        val half = (size - 1) * 0.5f
        val invRadius = 1f / (half - 1f)
        for (y in 0 until size) {
            val dy = y - half
            val rowOffset = y * size
            for (x in 0 until size) {
                val dx = x - half
                val d = sqrt(dx * dx + dy * dy) * invRadius
                pixels[rowOffset + x] = pixelFor(d, TorchLightMath.bayerDitherOffset(x, y))
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp.asImageBitmap()
    }

    private fun drawRadialLightmap(
        drawScope: DrawScope,
        bitmap: ImageBitmap,
        centerX: Float,
        centerY: Float,
        radiusPx: Float,
        alpha: Float,
        blendMode: BlendMode
    ) {
        val dstSize = (radiusPx * 2f).roundToInt().coerceAtLeast(2)
        val dstLeft = (centerX - dstSize * 0.5f).roundToInt()
        val dstTop = (centerY - dstSize * 0.5f).roundToInt()
        drawScope.drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(dstSize, dstSize),
            alpha = alpha.coerceIn(0f, 1f),
            blendMode = blendMode,
            filterQuality = FilterQuality.Medium
        )
    }

    private fun computeTorchFlicker(elapsedMs: Long, index: Int, reduceFlashing: Boolean): Float {
        if (reduceFlashing) return 1f
        return 1f +
            0.045f * sin(elapsedMs * 0.011 + index * 1.9).toFloat() +
            0.025f * cos(elapsedMs * 0.019 + index * 0.7).toFloat()
    }

    private fun drawCelestialBody(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        haloBitmap: ImageBitmap,
        cx: Float,
        cy: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val atlas = loaded.atlas
        val fw = atlas.frameWidth.coerceAtLeast(1)
        val fh = atlas.frameHeight.coerceAtLeast(1)
        val cols = atlas.columns.coerceAtLeast(1)
        val frameIndex = CelestialOrbitMath.animationFrameIndex(atlas, elapsedMs, reduceFlashing)
        val col = frameIndex % cols
        val row = frameIndex / cols
        val dstW = (fw * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (fh * worldScale).roundToInt().coerceAtLeast(1)
        val anchorOffsetX = (atlas.anchor.x * worldScale).roundToInt()
        val anchorOffsetY = (atlas.anchor.y * worldScale).roundToInt()
        val baseRadius = dstW * 0.42f
        drawRadialLightmap(
            drawScope = drawScope,
            bitmap = haloBitmap,
            centerX = cx,
            centerY = cy,
            radiusPx = baseRadius * 2.15f,
            alpha = 0.72f,
            blendMode = BlendMode.Plus
        )
        drawScope.drawImage(
            image = loaded.bodySheet,
            srcOffset = IntOffset(col * fw, row * fh),
            srcSize = IntSize(fw, fh),
            dstOffset = IntOffset(cx.roundToInt() - anchorOffsetX, cy.roundToInt() - anchorOffsetY),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.None
        )
    }

    private fun drawSeamOverlay(
        drawScope: DrawScope,
        seamCenterScreenX: Float,
        halfSeamScaledPx: Float,
        rightZoneBg: LoadedZoneBackground,
        rightUpperCapColor: Color,
        rightIsEarthZone: Boolean,
        activeSeason: WorldSeason,
        zoneBounds: ZoneBounds,
        celestialSun: LoadedCharacterAtlas?,
        celestialMoon: LoadedCharacterAtlas?,
        ditherMask: ImageBitmap,
        viewportW: Float,
        viewportH: Float,
        bgScreenTop: Int,
        bgW: Int,
        bgH: Int,
        scaledBgW: Int,
        scaledBgH: Int,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        speeds: ParallaxSpeeds,
        daySeconds: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val seamLeft = seamCenterScreenX - halfSeamScaledPx
        val seamRight = seamCenterScreenX + halfSeamScaledPx
        val visLeft = seamLeft.coerceIn(0f, viewportW)
        val visRight = seamRight.coerceIn(0f, viewportW)
        if (visRight <= visLeft) return

        val nativeCanvas = drawScope.drawContext.canvas.nativeCanvas
        nativeCanvas.saveLayer(visLeft, 0f, visRight, viewportH, null)

        drawZoneSpan(
            drawScope = drawScope,
            zoneBg = rightZoneBg,
            upperCapColor = rightUpperCapColor,
            isEarthZone = rightIsEarthZone,
            activeSeason = activeSeason,
            zoneBounds = zoneBounds,
            celestialSun = celestialSun,
            celestialMoon = celestialMoon,
            leftPx = visLeft,
            rightPx = visRight,
            viewportH = viewportH,
            bgScreenTop = bgScreenTop,
            bgW = bgW,
            bgH = bgH,
            scaledBgW = scaledBgW,
            scaledBgH = scaledBgH,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            speeds = speeds,
            daySeconds = daySeconds,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing
        )

        val maskW = ditherMask.width
        val maskH = ditherMask.height
        val dstMaskX = seamLeft.roundToInt()
        val dstMaskW = (seamRight - seamLeft).roundToInt().coerceAtLeast(1)
        val scaledMaskH = (maskH * worldScale).roundToInt().coerceAtLeast(1)
        var maskY = ParallaxBackgroundMath.computeVerticalTileStart(bgScreenTop, scaledMaskH)
        while (maskY < viewportH) {
            drawScope.drawImage(
                image = ditherMask,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(maskW, maskH),
                dstOffset = IntOffset(dstMaskX, maskY),
                dstSize = IntSize(dstMaskW, scaledMaskH),
                blendMode = BlendMode.DstIn,
                filterQuality = FilterQuality.None
            )
            maskY += scaledMaskH
        }

        nativeCanvas.restore()
    }

    private fun drawTiledLayer(
        drawScope: DrawScope,
        bitmap: ImageBitmap,
        spanLeft: Float,
        spanRight: Float,
        dstY: Int,
        srcW: Int,
        srcH: Int,
        scaledW: Int,
        scaledH: Int,
        scrollWorldX: Float,
        worldScale: Float
    ) {
        val scrollPx = (scrollWorldX * worldScale).roundToInt()
        val wrapped = ((scrollPx % scaledW) + scaledW) % scaledW
        var cursorX = ((spanLeft.toInt() / scaledW) * scaledW) - wrapped
        while (cursorX > spanLeft) {
            cursorX -= scaledW
        }
        while (cursorX < spanRight) {
            drawScope.drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(srcW, srcH),
                dstOffset = IntOffset(cursorX, dstY),
                dstSize = IntSize(scaledW, scaledH),
                filterQuality = FilterQuality.None
            )
            cursorX += scaledW
        }
    }

    private fun drawProceduralFallback(
        drawScope: DrawScope,
        viewportW: Float,
        viewportH: Float,
        hellSeamX: Float,
        heavenSeamX: Float,
        activeSeason: WorldSeason = WorldSeason.DEFAULT
    ) {
        val clampedHell = hellSeamX.coerceIn(0f, viewportW)
        val clampedHeaven = heavenSeamX.coerceIn(clampedHell, viewportW)
        val earthZenith = when (activeSeason) {
            WorldSeason.SPRING -> earthZenithColor
            WorldSeason.SUMMER -> earthSummerZenithColor
            WorldSeason.AUTUMN -> earthAutumnZenithColor
            WorldSeason.WINTER -> earthWinterZenithColor
        }
        val earthMid = when (activeSeason) {
            WorldSeason.SPRING -> earthFallbackMid
            WorldSeason.SUMMER -> earthSummerFallbackMid
            WorldSeason.AUTUMN -> earthAutumnFallbackMid
            WorldSeason.WINTER -> earthWinterFallbackMid
        }
        if (clampedHell > 0f) {
            drawScope.drawRect(hellZenithColor, Offset.Zero, Size(clampedHell, viewportH * 0.5f))
            drawScope.drawRect(hellFallbackMid, Offset(0f, viewportH * 0.5f), Size(clampedHell, viewportH * 0.5f))
        }
        if (clampedHeaven > clampedHell) {
            val w = clampedHeaven - clampedHell
            drawScope.drawRect(earthZenith, Offset(clampedHell, 0f), Size(w, viewportH * 0.45f))
            drawScope.drawRect(earthMid, Offset(clampedHell, viewportH * 0.45f), Size(w, viewportH * 0.55f))
        }
        if (viewportW > clampedHeaven) {
            val w = viewportW - clampedHeaven
            drawScope.drawRect(heavenZenithColor, Offset(clampedHeaven, 0f), Size(w, viewportH * 0.45f))
            drawScope.drawRect(heavenFallbackMid, Offset(clampedHeaven, viewportH * 0.45f), Size(w, viewportH * 0.55f))
        }
    }
}
