package com.roxymayford.roxterm.ui.world.render.hd

import com.roxymayford.roxterm.domain.model.HdShaderFeatureFlags
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.abs

/**
 * Jenis warna/sumber pendaran selektif (*selective bloom*) tanpa alokasi objek per frame.
 */
object HdBloomKind {
    const val WARM_TORCH = 0
    const val HEAVEN_HOLY = 1
    const val LAVA_EMBER = 2
    const val EXCALIBUR_GOLD = 3
    const val DEMON_CRIMSON = 4
    const val PORTAL_ARCANA = 5
    const val EYE_GLINT = 6
}

/**
 * Konteks frame yang dapat dipakai ulang (*mutable reusable scratchpad*) untuk merender
 * seluruh pass HD Shader dengan **nol alokasi objek** di dalam `Canvas` `onDraw`.
 */
class HdFrameContext {
    var viewportW: Float = 0f
    var viewportH: Float = 0f
    var cameraOriginX: Float = 0f
    var cameraOriginY: Float = 0f
    var worldScale: Float = 1f
    var elapsedMs: Long = 0L
    var daySeconds: Float = 43_200f
    var sunAngleRad: Float = 0f
    var sunElev: Float = 0.5f
    var dawnFactor: Float = 0f
    var sunsetFactor: Float = 0f
    var nightFactor: Float = 0f

    var hellSeamScreenX: Float = 0f
    var heavenSeamScreenX: Float = 0f
    var lavaLeftScreenX: Float = 0f
    var lavaRightScreenX: Float = 0f
    var lavaTopScreenY: Float = 0f

    var lakeLeftScreenX: Float = 0f
    var lakeRightScreenX: Float = 0f
    var lakeTopScreenY: Float = 0f
    var lakeBottomScreenY: Float = 0f
    var isLakeFrozen: Boolean = false
    var groundSurfaceScreenY: Float = 0f
    var weatherRainIntensity: Float = 0f
    var weatherDawnFogIntensity: Float = 0f

    var sunScreenX: Float = 0f
    var sunScreenY: Float = 0f
    var moonScreenX: Float = 0f
    var moonScreenY: Float = 0f
    var yggdrasilScreenX: Float = 0f
    var yggdrasilScreenY: Float = 0f

    var currentZone: WorldZone = WorldZone.EARTH
    var torchLitStates: BooleanArray? = null
    var features: HdShaderFeatureFlags = HdShaderFeatureResolver.resolve(
        requestedLevel = HdShaderLevel.OFF,
        effectiveLevel = HdShaderLevel.OFF,
        apiLevel = 29,
        reduceFlashing = false
    )

    // Buffer titik selective bloom (pre-allocated primitive arrays).
    var bloomCount: Int = 0
        private set
    val bloomX: FloatArray = FloatArray(MAX_BLOOM_EMITTERS)
    val bloomY: FloatArray = FloatArray(MAX_BLOOM_EMITTERS)
    val bloomRadiusPx: FloatArray = FloatArray(MAX_BLOOM_EMITTERS)
    val bloomAlpha: FloatArray = FloatArray(MAX_BLOOM_EMITTERS)
    val bloomKind: IntArray = IntArray(MAX_BLOOM_EMITTERS)

    // Buffer target rim-light 2D dinamis (player + NPC/bot yang terlihat di viewport).
    var rimTargetCount: Int = 0
        private set
    val rimCenterX: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimCenterY: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimRadiusX: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimRadiusY: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimLightDirX: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimLightDirY: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimColorR: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimColorG: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimColorB: FloatArray = FloatArray(MAX_RIM_TARGETS)
    val rimIntensity: FloatArray = FloatArray(MAX_RIM_TARGETS)

    // Warna tint color grading terhitung untuk frame ini (dipakai bersama oleh AGSL dan Canvas fallback).
    var gradeR: Float = 1f
    var gradeG: Float = 1f
    var gradeB: Float = 1f
    var gradeAlpha: Float = 0f
    var vignetteStrength: Float = 0f

    fun beginFrame(
        viewportW: Float,
        viewportH: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        daySeconds: Float,
        sunAngleRad: Float,
        sunElev: Float,
        dawnFactor: Float,
        sunsetFactor: Float,
        nightFactor: Float,
        hellSeamScreenX: Float,
        heavenSeamScreenX: Float,
        lavaLeftScreenX: Float,
        lavaRightScreenX: Float,
        lavaTopScreenY: Float,
        lakeLeftScreenX: Float = 0f,
        lakeRightScreenX: Float = 0f,
        lakeTopScreenY: Float = 0f,
        lakeBottomScreenY: Float = 0f,
        isLakeFrozen: Boolean = false,
        groundSurfaceScreenY: Float = 0f,
        weatherRainIntensity: Float = 0f,
        weatherDawnFogIntensity: Float = 0f,
        sunScreenX: Float,
        sunScreenY: Float,
        moonScreenX: Float,
        moonScreenY: Float,
        yggdrasilScreenX: Float,
        yggdrasilScreenY: Float,
        currentZone: WorldZone,
        features: HdShaderFeatureFlags,
        torchLitStates: BooleanArray? = null
    ) {
        this.viewportW = viewportW
        this.viewportH = viewportH
        this.cameraOriginX = cameraOriginX
        this.cameraOriginY = cameraOriginY
        this.worldScale = worldScale
        this.elapsedMs = elapsedMs
        this.daySeconds = daySeconds
        this.sunAngleRad = sunAngleRad
        this.sunElev = sunElev
        this.dawnFactor = dawnFactor
        this.sunsetFactor = sunsetFactor
        this.nightFactor = nightFactor
        this.hellSeamScreenX = hellSeamScreenX
        this.heavenSeamScreenX = heavenSeamScreenX
        this.lavaLeftScreenX = lavaLeftScreenX
        this.lavaRightScreenX = lavaRightScreenX
        this.lavaTopScreenY = lavaTopScreenY
        this.lakeLeftScreenX = lakeLeftScreenX
        this.lakeRightScreenX = lakeRightScreenX
        this.lakeTopScreenY = lakeTopScreenY
        this.lakeBottomScreenY = lakeBottomScreenY
        this.isLakeFrozen = isLakeFrozen
        this.groundSurfaceScreenY = groundSurfaceScreenY
        this.weatherRainIntensity = weatherRainIntensity.coerceIn(0f, 1f)
        this.weatherDawnFogIntensity = weatherDawnFogIntensity.coerceIn(0f, 1f)
        this.sunScreenX = sunScreenX
        this.sunScreenY = sunScreenY
        this.moonScreenX = moonScreenX
        this.moonScreenY = moonScreenY
        this.yggdrasilScreenX = yggdrasilScreenX
        this.yggdrasilScreenY = yggdrasilScreenY
        this.currentZone = currentZone
        this.torchLitStates = torchLitStates
        this.features = features
        this.bloomCount = 0
        this.rimTargetCount = 0
        computeColorGradeParameters()
    }

    fun addBloomEmitter(
        screenX: Float,
        screenY: Float,
        radiusPx: Float,
        alpha: Float,
        kind: Int
    ) {
        val idx = bloomCount
        if (idx >= MAX_BLOOM_EMITTERS || alpha <= 0.01f || radiusPx <= 1f) return
        if (screenX < -radiusPx || screenX > viewportW + radiusPx) return
        if (screenY < -radiusPx || screenY > viewportH + radiusPx) return
        bloomX[idx] = screenX
        bloomY[idx] = screenY
        bloomRadiusPx[idx] = radiusPx
        bloomAlpha[idx] = alpha.coerceIn(0f, 1f)
        bloomKind[idx] = kind
        bloomCount = idx + 1
    }

    fun addRimTarget(
        centerScreenX: Float,
        centerScreenY: Float,
        radiusX: Float,
        radiusY: Float,
        lightDirX: Float,
        lightDirY: Float,
        r: Float,
        g: Float,
        b: Float,
        intensity: Float
    ) {
        val idx = rimTargetCount
        if (idx >= MAX_RIM_TARGETS || intensity <= 0.02f) return
        val margin = maxOf(radiusX, radiusY) * 1.5f
        if (centerScreenX < -margin || centerScreenX > viewportW + margin) return
        if (centerScreenY < -margin || centerScreenY > viewportH + margin) return
        rimCenterX[idx] = centerScreenX
        rimCenterY[idx] = centerScreenY
        rimRadiusX[idx] = radiusX
        rimRadiusY[idx] = radiusY
        rimLightDirX[idx] = lightDirX
        rimLightDirY[idx] = lightDirY
        rimColorR[idx] = r
        rimColorG[idx] = g
        rimColorB[idx] = b
        rimIntensity[idx] = intensity.coerceIn(0f, 1f)
        rimTargetCount = idx + 1
    }

    /** Bernilai `true` bila obor indeks [index] sedang menyala (atau bila tidak ada mask jadwal). */
    fun isTorchLit(index: Int): Boolean {
        val states = torchLitStates ?: return true
        return index !in states.indices || states[index]
    }

    private fun computeColorGradeParameters() {
        val isUltraOrHigher = features.effectiveLevel.isUltraOrHigher
        val baseVignette = if (isUltraOrHigher) 0.22f else 0.16f

        when (currentZone) {
            WorldZone.HELL -> {
                // Palet twilight sapphire Stringstar agar langit biru & awan periwinkle tidak berubah ungu.
                gradeR = 0.56f
                gradeG = 0.74f
                gradeB = 1.00f
                gradeAlpha = if (isUltraOrHigher) 0.05f else 0.03f
                vignetteStrength = (baseVignette - 0.04f).coerceAtLeast(0.06f)
            }
            WorldZone.HEAVEN -> {
                gradeR = 1.00f
                gradeG = 0.94f
                gradeB = 0.78f
                gradeAlpha = if (isUltraOrHigher) 0.11f else 0.08f
                vignetteStrength = baseVignette - 0.04f
            }
            WorldZone.EARTH -> {
                val dawn = dawnFactor.coerceIn(0f, 1f)
                val sunset = sunsetFactor.coerceIn(0f, 1f)
                val night = nightFactor.coerceIn(0f, 1f)
                val day = (1f - maxOf(night, maxOf(dawn, sunset))).coerceIn(0f, 1f)

                // Subuh (rose-gold), Siang (hangat jernih), Sore (amber-oranye), Malam (indigo gelap pekat).
                val r = day * 0.98f + dawn * 1.00f + sunset * 1.00f + night * 0.02f
                val g = day * 0.95f + dawn * 0.64f + sunset * 0.50f + night * 0.04f
                val b = day * 0.86f + dawn * 0.60f + sunset * 0.24f + night * 0.12f
                val weightSum = (day + dawn + sunset + night).coerceAtLeast(0.001f)
                gradeR = (r / weightSum).coerceIn(0f, 1f)
                gradeG = (g / weightSum).coerceIn(0f, 1f)
                gradeB = (b / weightSum).coerceIn(0f, 1f)

                val nightBoost = night * (if (isUltraOrHigher) 0.29f else 0.19f)
                val dramaticBoost = maxOf(dawn * 0.16f, maxOf(sunset * 0.19f, nightBoost))
                val baseDayTint = 0.05f * (1f - night * 0.7f)
                val maxGradeAlpha = if (night > 0.25f && isUltraOrHigher) 0.36f else 0.24f
                gradeAlpha = ((baseDayTint + dramaticBoost) * (if (isUltraOrHigher) 1.15f else 0.92f))
                    .coerceIn(0f, maxGradeAlpha)
                vignetteStrength = baseVignette + night * (if (isUltraOrHigher) 0.16f else 0.10f) + sunset * 0.03f
            }
        }
        // Clamp aman agar pixel art dan HUD tetap tajam terbaca sekaligus malam Ultra..Max terasa gelap.
        val globalMaxGrade = if (currentZone == WorldZone.EARTH && nightFactor > 0.25f) 0.36f else 0.24f
        gradeAlpha = gradeAlpha.coerceIn(0f, globalMaxGrade)
        vignetteStrength = vignetteStrength.coerceIn(0.08f, 0.40f)
    }

    /** Menghitung vektor arah cahaya ternormalisasi dari sumber terdekat ke karakter untuk rim-light. */
    fun computeNormalizedDirection(fromX: Float, fromY: Float, toX: Float, toY: Float, outXY: FloatArray) {
        val dx = fromX - toX
        val dy = fromY - toY
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 0.0001f) {
            outXY[0] = 0f
            outXY[1] = -1f
            return
        }
        val invLen = 1f / kotlin.math.sqrt(lenSq.toDouble()).toFloat()
        outXY[0] = dx * invLen
        outXY[1] = dy * invLen
    }

    /** Memastikan nilai animasi tetap stabil jika `reduceFlashing` aktif. */
    fun pulseWave(periodMs: Float, phaseOffset: Float = 0f): Float {
        if (!features.allowPulsingEffects) return 0.5f
        val phase = ((elapsedMs % periodMs.toLong().coerceAtLeast(1L)).toFloat() / periodMs) * TWO_PI + phaseOffset
        return 0.5f + 0.5f * kotlin.math.sin(phase.toDouble()).toFloat()
    }

    /** Faktor intensitas efek god rays berdasarkan elevasi matahari/bulan dan zona aktif. */
    fun computeGodRayIntensity(): Float {
        val isUltraOrHigher = features.effectiveLevel.isUltraOrHigher
        val scale = if (isUltraOrHigher) 1.15f else 0.88f
        return when (currentZone) {
            WorldZone.HEAVEN -> 0.34f * scale
            WorldZone.HELL -> 0.08f * scale
            WorldZone.EARTH -> {
                val sunStrength = when {
                    sunsetFactor > 0.05f -> 0.26f + sunsetFactor * 0.28f
                    dawnFactor > 0.05f -> 0.22f + dawnFactor * 0.24f
                    sunElev > 0.05f -> 0.16f + (1f - abs(sunElev - 0.55f)).coerceIn(0f, 1f) * 0.14f
                    else -> 0.07f * nightFactor
                }
                (sunStrength * scale).coerceIn(0f, 0.52f)
            }
        }
    }

    companion object {
        const val MAX_BLOOM_EMITTERS = 64
        const val MAX_RIM_TARGETS = 20
        private const val TWO_PI = 6.2831855f
    }
}
