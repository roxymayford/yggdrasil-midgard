package com.roxymayford.roxterm.ui.git

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Fungsi matematika deterministik murni Kotlin untuk animasi kanvas pohon Yggdrasil
 * (tumbuh dari akar ke daun, aliran *ley-line*, kilau bintang, dan transisi kamera).
 */
internal object YggdrasilTreeMotion {

    /**
     * Menghitung fraksi tinggi node/ujung dari akar (`maxY` -> `0f`) ke puncak mahkota (`minY` -> `1f`).
     */
    fun heightFractionFromRoot(
        y: Float,
        minY: Float,
        maxY: Float
    ): Float {
        if (maxY <= minY + 1f) return 1f
        return ((maxY - y) / (maxY - minY)).coerceIn(0f, 1f)
    }

    /**
     * Menghitung progres tumbuh `[0f, 1f]` untuk segmen batang/dahan agar tumbuh berurutan
     * dari bagian akar bawah (`startNorm`) menuju cabang atas (`endNorm`).
     */
    fun segmentGrowProgress(
        globalGrow: Float,
        startNorm: Float,
        endNorm: Float
    ): Float {
        if (globalGrow <= 0f) return 0f
        if (globalGrow >= 1f) return 1f
        val lo = minOf(startNorm, endNorm).coerceIn(0f, 1f)
        val hi = maxOf(startNorm, endNorm).coerceIn(0f, 1f)
        val segStart = lo * 0.80f
        val segSpan = ((hi - lo) * 0.80f).coerceAtLeast(0.14f)
        val segEnd = (segStart + segSpan).coerceAtMost(1f)
        if (globalGrow <= segStart) return 0f
        if (globalGrow >= segEnd) return 1f
        return ((globalGrow - segStart) / (segEnd - segStart)).coerceIn(0f, 1f)
    }

    /**
     * Menghitung progres kemunculan node & label commit `[0f, 1f]` saat gelombang tumbuh mencapai tingginya.
     */
    fun nodeRevealProgress(
        globalGrow: Float,
        nodeNorm: Float
    ): Float {
        if (globalGrow <= 0f) return 0f
        if (globalGrow >= 1f) return 1f
        val start = nodeNorm.coerceIn(0f, 1f) * 0.78f
        val end = (start + 0.22f).coerceAtMost(1f)
        return ((globalGrow - start) / (end - start)).coerceIn(0f, 1f)
    }

    /**
     * Mengembalikan posisi fase pulsa energi *ley-line* di rentang `[0f, 1f)` yang digeser per indeks segmen.
     */
    fun leyLinePulsePosition(
        cycle: Float,
        seedIndex: Int
    ): Float {
        val offset = (abs(seedIndex) * 0.19f) % 1f
        val wrapped = (cycle + offset) % 1f
        return if (wrapped < 0f) wrapped + 1f else wrapped
    }

    /**
     * Menghitung alpha kedipan halus bintang langit malam N64 dalam rentang `[0.14f, 0.48f]`.
     */
    fun starTwinkleAlpha(
        pulse: Float,
        starIndex: Int
    ): Float {
        val angle = (pulse * 2.0 * PI) + (starIndex * 0.85)
        val wave = 0.5f + 0.5f * sin(angle).toFloat()
        return (0.14f + 0.34f * wave).coerceIn(0.14f, 0.48f)
    }

    /**
     * Menghitung fraksi kedalaman dari permukaan tanah (`surfaceY` -> `0f`) menuju ujung akar
     * terdalam (`maxY` -> `1f`) untuk pertumbuhan akar dari pangkal pohon ke dalam tanah.
     */
    fun depthFractionFromSurface(
        y: Float,
        surfaceY: Float,
        maxY: Float
    ): Float {
        if (maxY <= surfaceY + 1f) return 1f
        return ((y - surfaceY) / (maxY - surfaceY)).coerceIn(0f, 1f)
    }

    /**
     * Mengevaluasi kurva Bezier kubik 1D untuk lengkungan akar organik dan aliran energi akar.
     */
    fun cubicBezier(
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        fraction: Float
    ): Float {
        val t = fraction.coerceIn(0f, 1f)
        val u = 1f - t
        val uu = u * u
        val tt = t * t
        return (uu * u * p0) +
            (3f * uu * t * p1) +
            (3f * u * tt * p2) +
            (tt * t * p3)
    }

    /**
     * Menghitung jari-jari ketebalan akar yang meruncing alami dari pangkal atas ke kedalaman tanah.
     */
    fun rootRadiusAtDepth(
        baseRadius: Float,
        tipRadius: Float,
        depthFraction: Float
    ): Float {
        return lerpFloat(baseRadius, tipRadius, depthFraction.coerceIn(0f, 1f))
    }

    /**
     * Interpolasi Hermite *smoothstep* dalam rentang `[0f, 1f]` untuk transisi lengkungan yang halus.
     */
    fun smoothstep(
        edge0: Float,
        edge1: Float,
        x: Float
    ): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Variasi alami ketebalan kayu akar (*burl* dan lekuk organik) dalam rentang `[0.87f, 1.13f]`.
     */
    fun rootBurlRadiusMultiplier(
        worldY: Float,
        seedPhase: Float
    ): Float {
        return 1f +
            0.09f * sin(worldY * 0.075f + seedPhase) +
            0.04f * sin(worldY * 0.19f - seedPhase * 1.4f)
    }

    /**
     * Mengalihkan akar cabang secara halus dari pangkal akar permukaan ([anchorX]) menuju koridor
     * akar berkelok ([corridorX]) tanpa tekukan kaku.
     */
    fun connectorBlendX(
        anchorX: Float,
        corridorX: Float,
        dyFromAnchor: Float,
        totalDy: Float
    ): Float {
        if (dyFromAnchor <= 0f) return anchorX
        if (dyFromAnchor >= totalDy) return corridorX
        val collarSpanY = minOf(totalDy.coerceAtLeast(1f), 92f)
        val archT = (dyFromAnchor / collarSpanY).coerceIn(0f, 1f)
        val s = smoothstep(0f, 1f, archT)
        val shoulder = 1f - (1f - archT) * (1f - archT)
        val blend = 0.65f * s + 0.35f * shoulder
        return lerpFloat(anchorX, corridorX, blend)
    }

    /**
     * Mengevaluasi posisi X kurva S organik lengkap dengan lengkungan kayu alami untuk segmen
     * percabangan atau *merge* lintas lane.
     */
    fun crossLaneOrganicX(
        x0: Float,
        x1: Float,
        u: Float,
        seedPhase: Float
    ): Float {
        val t = u.coerceIn(0f, 1f)
        val baseX = cubicBezier(x0, x0, x1, x1, t)
        val env = sin(t * PI).toFloat()
        val crook = sin(t * PI * 2.0 + seedPhase).toFloat() * 7.5f * env
        return baseX + crook
    }

    /**
     * Interpolasi linear aman dengan clamping fraksi pada `[0f, 1f]`.
     */
    fun lerpFloat(
        start: Float,
        end: Float,
        fraction: Float
    ): Float {
        val t = fraction.coerceIn(0f, 1f)
        return start + (end - start) * t
    }
}
