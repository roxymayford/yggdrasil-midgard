package com.roxymayford.roxterm.ui.world.render.hd

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender efek dunia khusus mode HD Shader `MAX` yang berjalan nol-alokasi pada seluruh
 * Android API 29–37:
 * 1. **Awan & Asap Volumetrik** (Surga & Neraka)
 * 2. **Pantulan Planar** (lantai marmer Surga & permukaan lava Neraka)
 * 3. **Bayangan 2D Dinamis** (Devil, NPC, bot, Yggdrasil berlawanan arah obor/matahari)
 * 4. **Cuaca Dinamis** (hujan miring, cipratan lantai, kilau tanah basah, kabut subuh pekat, petir Neraka)
 */
class MaxWorldEffectsRenderer {

    private val cloudLightColor = Color(0xFFFFF8E2)
    private val cloudRimColor = Color(0xFFFFE29A)
    private val volcanicSmokeDark = Color(0xFF28121B)
    private val volcanicSmokeEmber = Color(0xFF8C2A22)
    private val shadowColor = Color(0xFF070512)
    private val rainColor = Color(0xFFBFE4FF)
    private val splashColor = Color(0xFFDFF4FF)
    private val wetSheenCoolColor = Color(0xFF7CB6F5)
    private val wetSheenTorchColor = Color(0xFFFFAA4A)
    private val dawnMistColor = Color(0xFFFFC7B0)
    private val hellLightningColor = Color(0xFFFF9A76)
    private val earthLightningColor = Color(0xFFD6F0FF)
    private val lavaReflectionTint = Color(0xFFFF5A26)
    private val marbleReflectionTint = Color(0xFFE8F4FF)

    /**
     * Menggambar awan volumetrik berlapis di Surga dan asap vulkanik mengepul di Neraka
     * (dipanggil di lapisan latar sebelum ubin depan).
     */
    fun drawVolumetricCloudsAndSmoke(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        weather: WorldWeatherController
    ) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val hellEnd = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val heavenStart = ctx.heavenSeamScreenX.coerceIn(hellEnd, viewportW)

        // 1. Kepulan asap vulkanik pekat di Neraka.
        if (hellEnd > 4f) {
            drawScope.clipRect(left = 0f, top = 0f, right = hellEnd, bottom = viewportH) {
                val t = weather.smokePhaseSec
                val bandSpan = (hellEnd + 220f).coerceAtLeast(240f)
                for (i in 0 until 7) {
                    val phase = (t * (0.045f + (i % 3) * 0.015f) + i * 0.17f) % 1f
                    val baseX = ((i * 173f + t * (10f + (i % 2) * 6f)) % bandSpan) - 80f
                    val riseY = viewportH * (0.86f - phase * 0.56f)
                    val puffW = (76f + (i % 3) * 28f) * (0.85f + phase * 0.45f)
                    val puffH = puffW * 0.48f
                    val fade = sin(phase * PI).toFloat().coerceIn(0f, 1f)
                    val alphaDark = (0.24f * fade).coerceIn(0f, 0.28f)
                    val alphaRim = (0.12f * fade * (1f - phase * 0.6f)).coerceIn(0f, 0.16f)

                    drawScope.drawOval(
                        color = volcanicSmokeDark,
                        topLeft = Offset(baseX - puffW * 0.5f, riseY - puffH * 0.5f),
                        size = Size(puffW, puffH),
                        alpha = alphaDark
                    )
                    drawScope.drawOval(
                        color = volcanicSmokeEmber,
                        topLeft = Offset(baseX - puffW * 0.36f, riseY - puffH * 0.12f),
                        size = Size(puffW * 0.72f, puffH * 0.52f),
                        alpha = alphaRim,
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }

        // 2. Awan volumetrik berlapis bergerak lembut di langit Surga.
        if (viewportW - heavenStart > 4f) {
            drawScope.clipRect(left = heavenStart, top = 0f, right = viewportW, bottom = viewportH) {
                val t = weather.cloudPhaseSec
                val spanW = (viewportW - heavenStart + 280f).coerceAtLeast(280f)
                for (i in 0 until 8) {
                    val layerDepth = if (i % 2 == 0) 1f else 0.65f
                    val speed = 14f * layerDepth + (i % 3) * 4f
                    val cx = heavenStart - 120f + ((i * 157f + t * speed) % spanW)
                    val cy = viewportH * (0.14f + (i % 4) * 0.12f) + sin((t * 0.35f + i).toDouble()).toFloat() * 5f
                    val w = (115f + (i % 3) * 42f) * layerDepth
                    val h = w * 0.36f
                    val aMain = (0.20f * layerDepth).coerceIn(0.08f, 0.24f)

                    drawScope.drawOval(
                        color = cloudLightColor,
                        topLeft = Offset(cx - w * 0.5f, cy - h * 0.5f),
                        size = Size(w, h),
                        alpha = aMain
                    )
                    drawScope.drawOval(
                        color = cloudLightColor,
                        topLeft = Offset(cx - w * 0.28f, cy - h * 0.72f),
                        size = Size(w * 0.58f, h * 0.72f),
                        alpha = aMain * 0.92f
                    )
                    drawScope.drawOval(
                        color = cloudRimColor,
                        topLeft = Offset(cx - w * 0.42f, cy - h * 0.55f),
                        size = Size(w * 0.84f, h * 0.32f),
                        alpha = aMain * 0.68f,
                        blendMode = BlendMode.Plus
                    )
                }
            }
        }
    }

    /**
     * Menggambar pantulan planar terbalik vertikal pada **lantai marmer Surga** dan **permukaan lava Neraka**.
     */
    fun drawPlanarReflections(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        agentNodes: List<WorldAgentNode>,
        elapsedMs: Long
    ) {
        if (spriteBundle == null) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale
        val groundSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundSurfaceWorldY - ctx.cameraOriginY) * scale
        if (groundScreenY < -40f || groundScreenY > viewportH + 40f) return

        // A. Pantulan lantai marmer Surga (pita lantai 28px di bawah permukaan Surga).
        val heavenStart = ctx.heavenSeamScreenX.coerceIn(0f, viewportW)
        if (viewportW - heavenStart > 4f) {
            val stripH = 26f * scale
            drawScope.clipRect(
                left = heavenStart,
                top = groundScreenY,
                right = viewportW,
                bottom = (groundScreenY + stripH).coerceAtMost(viewportH)
            ) {
                drawScope.drawRect(
                    color = marbleReflectionTint,
                    topLeft = Offset(heavenStart, groundScreenY),
                    size = Size(viewportW - heavenStart, stripH * 0.35f),
                    alpha = 0.08f,
                    blendMode = BlendMode.Plus
                )
                val devilAtlas = spriteBundle.characters["devil"]
                if (devilAtlas != null &&
                    world.zoneBounds.zoneAtWorldX(playerPose.x) == WorldZone.HEAVEN &&
                    abs(playerPose.y - groundSurfaceWorldY) < 42f
                ) {
                    drawFlippedSpriteReflection(
                        drawScope = drawScope,
                        loaded = devilAtlas,
                        worldX = playerPose.x,
                        surfaceWorldY = groundSurfaceWorldY,
                        feetGapWorldY = (groundSurfaceWorldY - playerPose.y).coerceAtLeast(0f),
                        ctx = ctx,
                        facingRight = playerPose.facingRight,
                        animName = playerPose.animName,
                        animElapsedMs = playerPose.animElapsedMs,
                        alpha = 0.24f,
                        verticalSquash = 0.65f,
                        waveOffsetPx = 0f
                    )
                }
                for (i in agentNodes.indices) {
                    val node = agentNodes[i]
                    if (world.zoneBounds.zoneAtWorldX(node.pedestalX) != WorldZone.HEAVEN) continue
                    if (abs(node.pedestalY - groundSurfaceWorldY) > 20f) continue
                    val atlas = spriteBundle.characterForSkin(node.assignedSkin) ?: continue
                    drawFlippedSpriteReflection(
                        drawScope = drawScope,
                        loaded = atlas,
                        worldX = node.pedestalX,
                        surfaceWorldY = groundSurfaceWorldY,
                        feetGapWorldY = 0f,
                        ctx = ctx,
                        facingRight = playerPose.x >= node.pedestalX,
                        animName = "idle",
                        animElapsedMs = elapsedMs,
                        alpha = 0.20f,
                        verticalSquash = 0.62f,
                        waveOffsetPx = 0f
                    )
                }
            }
        }

        // B. Pantulan permukaan lava Neraka (refleksi hangat bergelombang di atas kolam lava).
        val lavaLeft = ctx.lavaLeftScreenX.coerceIn(0f, viewportW)
        val lavaRight = ctx.lavaRightScreenX.coerceIn(lavaLeft, viewportW)
        if (lavaRight - lavaLeft > 4f) {
            val lavaTopY = ctx.lavaTopScreenY
            val lavaBandH = 26f * scale
            val waveShift = if (ctx.features.allowPulsingEffects) {
                sin((elapsedMs * 0.005).toDouble()).toFloat() * 1.8f * scale
            } else {
                0f
            }
            drawScope.clipRect(
                left = lavaLeft,
                top = lavaTopY,
                right = lavaRight,
                bottom = (lavaTopY + lavaBandH).coerceAtMost(viewportH)
            ) {
                val devilAtlas = spriteBundle.characters["devil"]
                val lavaMinWorldX = world.lavaStartTileX * RealmLayout.TILE_SIZE.toFloat() - 28f
                val lavaMaxWorldX = (world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE.toFloat() + 28f
                if (devilAtlas != null &&
                    playerPose.x in lavaMinWorldX..lavaMaxWorldX &&
                    abs(playerPose.y - groundSurfaceWorldY) < 76f
                ) {
                    drawFlippedSpriteReflection(
                        drawScope = drawScope,
                        loaded = devilAtlas,
                        worldX = playerPose.x,
                        surfaceWorldY = groundSurfaceWorldY + 4f,
                        feetGapWorldY = (groundSurfaceWorldY - playerPose.y).coerceAtLeast(0f),
                        ctx = ctx,
                        facingRight = playerPose.facingRight,
                        animName = playerPose.animName,
                        animElapsedMs = playerPose.animElapsedMs,
                        alpha = 0.22f,
                        verticalSquash = 0.52f,
                        waveOffsetPx = waveShift
                    )
                }
                drawScope.drawRect(
                    color = lavaReflectionTint,
                    topLeft = Offset(lavaLeft, lavaTopY),
                    size = Size(lavaRight - lavaLeft, lavaBandH),
                    alpha = 0.14f,
                    blendMode = BlendMode.Plus
                )
            }
        }
    }

    /**
     * Menggambar bayangan proyeksi 2D dinamis untuk Devil, Butler, Erebus, bot aktif, dan Yggdrasil
     * yang memanjang/bergerak berlawanan dengan obor terdekat atau sudut matahari/bulan.
     */
    fun drawDynamicCastShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        playerPose: WorldPlayerPose,
        agentNodes: List<WorldAgentNode>
    ) {
        val torches = world.torches

        // 1. Bayangan Pohon Yggdrasil.
        drawSingleDynamicShadow(
            drawScope = drawScope,
            ctx = ctx,
            torches = torches,
            worldX = world.yggdrasilX,
            worldY = world.yggdrasilY,
            baseWidthWorld = 74f,
            baseHeightWorld = 12f,
            heightFactor = 1.6f,
            groundClearanceWorld = 0f
        )

        // 2. Bayangan NPC Butler & Erebus.
        drawSingleDynamicShadow(
            drawScope = drawScope,
            ctx = ctx,
            torches = torches,
            worldX = world.butlerX,
            worldY = world.butlerY,
            baseWidthWorld = 22f,
            baseHeightWorld = 6f,
            heightFactor = 1.0f,
            groundClearanceWorld = 0f
        )
        drawSingleDynamicShadow(
            drawScope = drawScope,
            ctx = ctx,
            torches = torches,
            worldX = world.erebusX,
            worldY = world.erebusY,
            baseWidthWorld = 24f,
            baseHeightWorld = 6.5f,
            heightFactor = 1.15f,
            groundClearanceWorld = 0f
        )

        // 3. Bayangan seluruh bot agen aktif.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            drawSingleDynamicShadow(
                drawScope = drawScope,
                ctx = ctx,
                torches = torches,
                worldX = node.pedestalX,
                worldY = node.pedestalY,
                baseWidthWorld = 24f,
                baseHeightWorld = 6f,
                heightFactor = 1.0f,
                groundClearanceWorld = 0f
            )
        }

        // 4. Bayangan pemain Devil (memudar halus saat melompat tinggi dari lantai; disembunyikan saat terendam air danau cair).
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val submergedInLiquidLake = !ctx.isLakeFrozen &&
            world.lakeWidthTiles > 0 &&
            playerPose.x in world.lakeLeftWorldX..world.lakeRightWorldX &&
            playerPose.y > surfaceY + 2f
        if (!submergedInLiquidLake) {
            val clearance = if (playerPose.grounded) 0f else (surfaceY - playerPose.y).coerceIn(0f, 120f)
            drawSingleDynamicShadow(
                drawScope = drawScope,
                ctx = ctx,
                torches = torches,
                worldX = playerPose.x,
                worldY = if (playerPose.grounded) playerPose.y else minOf(playerPose.y + clearance, surfaceY),
                baseWidthWorld = 26f,
                baseHeightWorld = 6.5f,
                heightFactor = 1.15f,
                groundClearanceWorld = clearance
            )
        }
    }

    /**
     * Menggambar seluruh efek cuaca dinamis: hujan miring, cipratan permukaan, kilau lantai basah,
     * kabut subuh pekat, dan petir vulkanik Neraka (terjaga penuh oleh `reduceFlashing`).
     */
    fun drawWeatherOverlay(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        weather: WorldWeatherController,
        world: RealmWorld
    ) {
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return
        val scale = ctx.worldScale

        val earthLeft = ctx.hellSeamScreenX.coerceIn(0f, viewportW)
        val earthRight = ctx.heavenSeamScreenX.coerceIn(earthLeft, viewportW)
        val groundSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val groundScreenY = (groundSurfaceWorldY - ctx.cameraOriginY) * scale

        // 1. Kilau tanah basah reflektif di Bumi saat hujan atau embun subuh (lewati area danau).
        if (weather.wetness > 0.02f && earthRight > earthLeft + 2f && groundScreenY in -20f..(viewportH + 20f)) {
            val sheenH = (12f * scale).coerceAtLeast(4f)
            val lakeLeft = ((world.lakeLeftWorldX - ctx.cameraOriginX) * scale).coerceIn(earthLeft, earthRight)
            val lakeRight = ((world.lakeRightWorldX - ctx.cameraOriginX) * scale).coerceIn(lakeLeft, earthRight)
            fun drawWetSegment(segLeft: Float, segRight: Float) {
                if (segRight - segLeft <= 1f) return
                drawScope.clipRect(left = segLeft, top = groundScreenY, right = segRight, bottom = (groundScreenY + sheenH).coerceAtMost(viewportH)) {
                    drawScope.drawRect(
                        color = wetSheenCoolColor,
                        topLeft = Offset(segLeft, groundScreenY),
                        size = Size(segRight - segLeft, sheenH * 0.55f),
                        alpha = (weather.wetness * 0.16f).coerceIn(0f, 0.18f),
                        blendMode = BlendMode.Plus
                    )
                    val torches = world.torches
                    for (i in torches.indices) {
                        val t = torches[i]
                        if (t.zone != WorldZone.EARTH || !ctx.isTorchLit(i)) continue
                        val tx = (t.x - ctx.cameraOriginX) * scale
                        val halfW = 36f * scale
                        if (tx + halfW < segLeft || tx - halfW > segRight) continue
                        drawScope.drawOval(
                            color = wetSheenTorchColor,
                            topLeft = Offset(tx - halfW, groundScreenY - 1f),
                            size = Size(halfW * 2f, sheenH * 0.85f),
                            alpha = (weather.wetness * 0.24f).coerceIn(0f, 0.26f),
                            blendMode = BlendMode.Plus
                        )
                    }
                }
            }
            drawWetSegment(earthLeft, lakeLeft)
            drawWetSegment(lakeRight, earthRight)
        }

        // 2. Kabut subuh pekat rendah di permukaan Bumi.
        if (weather.dawnFogIntensity > 0.02f && earthRight > earthLeft + 2f) {
            val fogTop = (groundScreenY - 72f * scale).coerceIn(0f, viewportH)
            val fogH = (86f * scale).coerceAtLeast(24f)
            drawScope.clipRect(left = earthLeft, top = 0f, right = earthRight, bottom = viewportH) {
                drawScope.drawRect(
                    color = dawnMistColor,
                    topLeft = Offset(earthLeft, fogTop),
                    size = Size(earthRight - earthLeft, fogH),
                    alpha = (weather.dawnFogIntensity * 0.18f).coerceIn(0f, 0.20f)
                )
                drawScope.drawRect(
                    color = dawnMistColor,
                    topLeft = Offset(earthLeft, fogTop + fogH * 0.42f),
                    size = Size(earthRight - earthLeft, fogH * 0.58f),
                    alpha = (weather.dawnFogIntensity * 0.14f).coerceIn(0f, 0.16f)
                )
            }
        }

        // 3. Tetesan hujan miring + cipratan piksel di zona Bumi.
        if (weather.rainIntensity > 0.01f && earthRight > earthLeft + 2f) {
            val strokeW = maxOf(1.2f, scale * 0.55f)
            val rainAlpha = (0.36f + weather.rainIntensity * 0.34f).coerceIn(0f, 0.72f)
            drawScope.clipRect(left = earthLeft, top = 0f, right = earthRight, bottom = viewportH) {
                for (i in 0 until WorldWeatherController.MAX_RAIN_DROPS) {
                    if (!weather.rainActive[i]) continue
                    val sx = (weather.rainX[i] - ctx.cameraOriginX) * scale
                    val sy = (weather.rainY[i] - ctx.cameraOriginY) * scale
                    if (sx < earthLeft - 24f || sx > earthRight + 24f || sy < -32f || sy > viewportH + 32f) continue
                    val lenPx = weather.rainLen[i] * scale
                    drawScope.drawLine(
                        color = rainColor,
                        start = Offset(sx, sy),
                        end = Offset(sx - lenPx * 0.22f, sy + lenPx),
                        strokeWidth = strokeW,
                        alpha = rainAlpha
                    )
                }

                for (i in 0 until WorldWeatherController.MAX_SPLASHES) {
                    if (!weather.splashActive[i]) continue
                    val sx = (weather.splashX[i] - ctx.cameraOriginX) * scale
                    val sy = (weather.splashY[i] - ctx.cameraOriginY) * scale
                    if (sx < earthLeft - 12f || sx > earthRight + 12f) continue
                    val prog = (weather.splashAgeMs[i] / weather.splashTtlMs[i]).coerceIn(0f, 1f)
                    val a = ((1f - prog) * 0.65f).coerceIn(0f, 0.70f)
                    val spread = (1.5f + prog * 4.5f) * scale
                    val lift = sin(prog * PI).toFloat() * 3.0f * scale
                    val dot = maxOf(1.5f, scale * 0.75f)
                    drawScope.drawRect(splashColor, Offset(sx - spread, sy - lift), Size(dot, dot), alpha = a)
                    drawScope.drawRect(splashColor, Offset(sx + spread, sy - lift), Size(dot, dot), alpha = a)
                }
            }
        }

        // 4. Petir global & kilatan cabang prosedural di Neraka serta hujan lebat Bumi (nol bila reduceFlashing aktif).
        if (ctx.features.allowPulsingEffects) {
            if (weather.hellLightningFlash > 0.02f && earthLeft > 4f) {
                val flash = weather.hellLightningFlash.coerceIn(0f, 1f)
                drawScope.clipRect(left = 0f, top = 0f, right = earthLeft, bottom = viewportH) {
                    drawScope.drawRect(
                        color = hellLightningColor,
                        topLeft = Offset.Zero,
                        size = Size(earthLeft, viewportH),
                        alpha = (flash * 0.24f).coerceIn(0f, 0.26f),
                        blendMode = BlendMode.Plus
                    )
                    drawForkedLightningBolt(
                        drawScope = drawScope,
                        originX = earthLeft * weather.lightningBoltNormX.coerceIn(0.15f, 0.85f),
                        topY = 0f,
                        bottomY = (groundScreenY - 10f).coerceIn(viewportH * 0.35f, viewportH),
                        seed = weather.lightningBoltSeed,
                        flashAlpha = flash,
                        boltColor = hellLightningColor,
                        worldScale = scale
                    )
                }
            }
            if (weather.earthLightningFlash > 0.02f && earthRight > earthLeft + 4f) {
                val flash = weather.earthLightningFlash.coerceIn(0f, 1f)
                val earthWidth = earthRight - earthLeft
                drawScope.clipRect(left = earthLeft, top = 0f, right = earthRight, bottom = viewportH) {
                    drawScope.drawRect(
                        color = earthLightningColor,
                        topLeft = Offset(earthLeft, 0f),
                        size = Size(earthWidth, viewportH),
                        alpha = (flash * 0.22f).coerceIn(0f, 0.24f),
                        blendMode = BlendMode.Plus
                    )
                    drawForkedLightningBolt(
                        drawScope = drawScope,
                        originX = earthLeft + earthWidth * weather.lightningBoltNormX.coerceIn(0.12f, 0.88f),
                        topY = 0f,
                        bottomY = (groundScreenY - 12f).coerceIn(viewportH * 0.40f, viewportH),
                        seed = weather.lightningBoltSeed,
                        flashAlpha = flash,
                        boltColor = earthLightningColor,
                        worldScale = scale
                    )
                }
            }
        }
    }

    private fun drawForkedLightningBolt(
        drawScope: DrawScope,
        originX: Float,
        topY: Float,
        bottomY: Float,
        seed: Int,
        flashAlpha: Float,
        boltColor: Color,
        worldScale: Float
    ) {
        if (flashAlpha <= 0.12f || bottomY <= topY + 20f) return
        val segments = 7
        val spanY = bottomY - topY
        val segH = spanY / segments.toFloat()
        val strokeCore = maxOf(1.5f, worldScale * 0.85f)
        val strokeGlow = strokeCore * 3.2f
        val coreAlpha = (flashAlpha * 0.92f).coerceIn(0f, 0.95f)
        val glowAlpha = (flashAlpha * 0.36f).coerceIn(0f, 0.40f)

        var prevX = originX
        var prevY = topY
        for (i in 1..segments) {
            val hash = (((seed * 73 + i * 197) xor (i * 31)) and 0xFF) / 255f - 0.5f
            val nextX = prevX + hash * 26f * worldScale
            val nextY = topY + i * segH
            drawScope.drawLine(
                color = boltColor,
                start = Offset(prevX, prevY),
                end = Offset(nextX, nextY),
                strokeWidth = strokeGlow,
                alpha = glowAlpha,
                blendMode = BlendMode.Plus
            )
            drawScope.drawLine(
                color = Color.White,
                start = Offset(prevX, prevY),
                end = Offset(nextX, nextY),
                strokeWidth = strokeCore,
                alpha = coreAlpha,
                blendMode = BlendMode.Plus
            )

            // Cabang petir kecil pada segmen 2 dan 4.
            if (i == 2 || i == 4) {
                val branchDir = if ((i + seed) % 2 == 0) 1f else -1f
                val bx1 = nextX + branchDir * 14f * worldScale
                val by1 = nextY + segH * 0.75f
                val bx2 = bx1 + branchDir * 9f * worldScale
                val by2 = by1 + segH * 0.65f
                drawScope.drawLine(
                    color = boltColor,
                    start = Offset(nextX, nextY),
                    end = Offset(bx1, by1),
                    strokeWidth = strokeCore * 1.1f,
                    alpha = glowAlpha * 1.4f,
                    blendMode = BlendMode.Plus
                )
                drawScope.drawLine(
                    color = boltColor,
                    start = Offset(bx1, by1),
                    end = Offset(bx2, by2),
                    strokeWidth = strokeCore * 0.7f,
                    alpha = glowAlpha,
                    blendMode = BlendMode.Plus
                )
            }
            prevX = nextX
            prevY = nextY
        }
    }

    private fun drawSingleDynamicShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        torches: List<TorchAnchor>,
        worldX: Float,
        worldY: Float,
        baseWidthWorld: Float,
        baseHeightWorld: Float,
        heightFactor: Float,
        groundClearanceWorld: Float
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val footScreenY = (worldY - ctx.cameraOriginY) * scale
        if (footScreenX < -180f || footScreenX > ctx.viewportW + 180f) return
        if (footScreenY < -80f || footScreenY > ctx.viewportH + 80f) return

        // Hitung offset arah bayangan berlawanan dengan obor terdekat (radius 190px) atau arah Matahari/Bulan.
        var castOffsetWorldX: Float
        var stretch: Float
        var nearestTorch: TorchAnchor? = null
        var bestDistSq = 190f * 190f
        for (i in torches.indices) {
            val t = torches[i]
            if (!ctx.isTorchLit(i)) continue
            val dx = t.x - worldX
            val dy = (t.y - 10f) - (worldY - 20f)
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                nearestTorch = t
            }
        }

        if (nearestTorch != null) {
            val dx = worldX - nearestTorch.x
            val proximity = (1f - kotlin.math.sqrt(bestDistSq.toDouble()).toFloat() / 190f).coerceIn(0.15f, 1f)
            castOffsetWorldX = (dx * 0.26f * heightFactor).coerceIn(-34f * heightFactor, 34f * heightFactor)
            stretch = 1.05f + 0.55f * proximity
        } else {
            val sunHorizontal = cos(ctx.sunAngleRad.toDouble()).toFloat()
            val lowSun = (1f - abs(ctx.sunElev)).coerceIn(0.15f, 1f)
            castOffsetWorldX = (-sunHorizontal * 22f * lowSun * heightFactor).coerceIn(-38f * heightFactor, 38f * heightFactor)
            stretch = 1.0f + 0.65f * lowSun
        }

        val jumpFade = (1f - groundClearanceWorld / 110f).coerceIn(0.18f, 1f)
        val shadowW = baseWidthWorld * stretch * jumpFade * scale
        val shadowH = baseHeightWorld * jumpFade * scale
        val cx = footScreenX + castOffsetWorldX * scale * 0.5f
        val alpha = (0.34f * jumpFade).coerceIn(0.06f, 0.36f)

        drawScope.drawOval(
            color = shadowColor,
            topLeft = Offset(cx - shadowW * 0.5f, footScreenY - shadowH * 0.45f),
            size = Size(shadowW, shadowH),
            alpha = alpha
        )
    }

    private fun drawFlippedSpriteReflection(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        surfaceWorldY: Float,
        feetGapWorldY: Float,
        ctx: HdFrameContext,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        alpha: Float,
        verticalSquash: Float,
        waveOffsetPx: Float
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val scale = ctx.worldScale
        val anchorX = (worldX - ctx.cameraOriginX) * scale + waveOffsetPx
        val surfaceY = (surfaceWorldY - ctx.cameraOriginY) * scale
        val gapPx = feetGapWorldY * scale * verticalSquash
        val dstW = (atlas.frameWidth * scale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * scale).roundToInt().coerceAtLeast(1)
        val dstLeft = (anchorX - atlas.anchor.x * scale).roundToInt()
        val dstTop = (surfaceY - atlas.anchor.y * scale).roundToInt()

        drawScope.withTransform({
            translate(left = 0f, top = gapPx)
            scale(
                scaleX = if (facingRight) 1f else -1f,
                scaleY = -verticalSquash,
                pivot = Offset(anchorX, surfaceY)
            )
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                alpha = alpha,
                filterQuality = FilterQuality.None
            )
        }
    }
}
