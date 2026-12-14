package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.AmbientAnimalNpc
import com.roxymayford.roxterm.ui.world.SnowmanEntity
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Kontrak AGSL agnostik API untuk shader bayangan HD-2D berbasis `BlendMode.MULTIPLY` (API 33+):
 * 1. `GROUND_CAST_SHADOW_AGSL`: bayangan permukaan tanah/platform meruncing halus C∞ dengan *contact hardening*
 *    dan *soft horizontal feathering* pada tepi platform melayang.
 * 2. `WALL_CAST_SHADOW_AGSL`: siluet bayangan pada dinding vertikal fisik nyata (Gubuk Kayu, dinding bata
 *    bilik Neraka, & batang Pohon Yggdrasil) memakai **9-tap Golden-Angle Poisson-Gaussian Disc Blur**.
 */
private interface DirectionalShadowShaderBridge {
    val isAvailable: Boolean

    fun drawGroundCastShadow(
        drawScope: DrawScope,
        originX: Float,
        originY: Float,
        castVecX: Float,
        castVecY: Float,
        baseRadiusX: Float,
        baseRadiusY: Float,
        tipWidthScale: Float,
        softness: Float,
        softClipLeft: Float,
        softClipRight: Float,
        clipFeatherPx: Float,
        contactCoreStrength: Float,
        alpha: Float,
        ambientR: Float,
        ambientG: Float,
        ambientB: Float
    ): Boolean

    fun drawWallCastShadow(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        spriteLeftPx: Float,
        spriteTopPx: Float,
        spriteWidthPx: Float,
        spriteHeightPx: Float,
        wallLeftPx: Float,
        wallTopPx: Float,
        wallRightPx: Float,
        wallBottomPx: Float,
        offsetPxX: Float,
        offsetPxY: Float,
        blurPx: Float,
        facingRight: Boolean,
        alpha: Float,
        wallFeatherPx: Float,
        excludeSelf: Boolean,
        verticalStretch: Float,
        ambientR: Float,
        ambientG: Float,
        ambientB: Float
    ): Boolean

    fun clearCaches()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDirectionalShadowBackend : DirectionalShadowShaderBridge {
    private val groundShader: RuntimeShader? = compile(
        "ground_cast_shadow",
        HdShaderSources.GROUND_CAST_SHADOW_AGSL
    )
    private val wallShader: RuntimeShader? = compile(
        "wall_cast_shadow",
        HdShaderSources.WALL_CAST_SHADOW_AGSL
    )
    private val multiplyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = AndroidBlendMode.MULTIPLY
    }
    private val linearShaderCache = IdentityHashMap<Bitmap, BitmapShader>()

    override val isAvailable: Boolean = groundShader != null && wallShader != null

    override fun drawGroundCastShadow(
        drawScope: DrawScope,
        originX: Float,
        originY: Float,
        castVecX: Float,
        castVecY: Float,
        baseRadiusX: Float,
        baseRadiusY: Float,
        tipWidthScale: Float,
        softness: Float,
        softClipLeft: Float,
        softClipRight: Float,
        clipFeatherPx: Float,
        contactCoreStrength: Float,
        alpha: Float,
        ambientR: Float,
        ambientG: Float,
        ambientB: Float
    ): Boolean {
        val shader = groundShader ?: return false
        if (alpha <= 0.004f) return true

        val endX = originX + castVecX
        val endY = originY + castVecY
        val widthGrow = max(1f, tipWidthScale) * (1f + softness * 0.45f)
        val heightGrow = 1f + (0.25f + softness * 0.55f)
        val padX = max(baseRadiusX, 8f) * widthGrow * 1.45f
        val padY = max(baseRadiusY, 4f) * heightGrow * 1.60f

        val rawLeft = min(originX, endX) - padX
        val rawRight = max(originX, endX) + padX
        val left = max(rawLeft, softClipLeft).coerceIn(0f, drawScope.size.width)
        val right = min(rawRight, softClipRight).coerceIn(0f, drawScope.size.width)
        val top = (min(originY, endY) - padY).coerceIn(0f, drawScope.size.height)
        val bottom = (max(originY, endY) + padY).coerceIn(0f, drawScope.size.height)
        if (right <= left + 0.5f || bottom <= top + 0.5f) return true

        shader.setFloatUniform("iOrigin", originX, originY)
        shader.setFloatUniform("iCastVec", castVecX, castVecY)
        shader.setFloatUniform("iRadii", baseRadiusX, baseRadiusY, tipWidthScale, softness)
        shader.setFloatUniform("iClipX", softClipLeft, softClipRight, clipFeatherPx, contactCoreStrength)
        shader.setFloatUniform("iAlpha", alpha)
        shader.setFloatUniform("iAmbientRgb", ambientR, ambientG, ambientB)

        multiplyPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, multiplyPaint)
        return true
    }

    override fun drawWallCastShadow(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        spriteLeftPx: Float,
        spriteTopPx: Float,
        spriteWidthPx: Float,
        spriteHeightPx: Float,
        wallLeftPx: Float,
        wallTopPx: Float,
        wallRightPx: Float,
        wallBottomPx: Float,
        offsetPxX: Float,
        offsetPxY: Float,
        blurPx: Float,
        facingRight: Boolean,
        alpha: Float,
        wallFeatherPx: Float,
        excludeSelf: Boolean,
        verticalStretch: Float,
        ambientR: Float,
        ambientG: Float,
        ambientB: Float
    ): Boolean {
        val shader = wallShader ?: return false
        if (spriteBitmap.isRecycled || srcW <= 0 || srcH <= 0 || alpha <= 0.004f) return false

        val blurPad = blurPx * 1.25f + 4f
        val projLeft = spriteLeftPx + offsetPxX - blurPad
        val projTop = spriteTopPx + offsetPxY - blurPad
        val projRight = spriteLeftPx + spriteWidthPx + offsetPxX + blurPad
        val projBottom = spriteTopPx + spriteHeightPx + offsetPxY + blurPad

        val left = max(projLeft, wallLeftPx).coerceIn(0f, drawScope.size.width)
        val top = max(projTop, wallTopPx).coerceIn(0f, drawScope.size.height)
        val right = min(projRight, wallRightPx).coerceIn(0f, drawScope.size.width)
        val bottom = min(projBottom, wallBottomPx + 2f).coerceIn(0f, drawScope.size.height)
        if (right <= left + 0.5f || bottom <= top + 0.5f) return true

        val spriteShader = obtainLinearBitmapShader(spriteBitmap)
        shader.setInputShader("iSprite", spriteShader)
        shader.setFloatUniform("iSrcRect", srcLeft.toFloat(), srcTop.toFloat(), srcW.toFloat(), srcH.toFloat())
        shader.setFloatUniform("iSpriteScreen", spriteLeftPx, spriteTopPx, spriteWidthPx, spriteHeightPx)
        shader.setFloatUniform("iWallRect", wallLeftPx, wallTopPx, wallRightPx, wallBottomPx)
        shader.setFloatUniform(
            "iProjParams",
            offsetPxX,
            offsetPxY,
            blurPx,
            if (facingRight) 1f else -1f
        )
        shader.setFloatUniform(
            "iStyle",
            alpha,
            wallFeatherPx,
            if (excludeSelf) 1f else 0f,
            verticalStretch
        )
        shader.setFloatUniform("iAmbientRgb", ambientR, ambientG, ambientB)

        multiplyPaint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, multiplyPaint)
        return true
    }

    override fun clearCaches() {
        linearShaderCache.clear()
    }

    private fun obtainLinearBitmapShader(bitmap: Bitmap): BitmapShader {
        val existing = linearShaderCache[bitmap]
        if (existing != null) return existing
        if (linearShaderCache.size >= MAX_CACHED_SHADERS) {
            linearShaderCache.clear()
        }
        val created = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
        linearShaderCache[bitmap] = created
        return created
    }

    private fun compile(name: String, source: String): RuntimeShader? = try {
        RuntimeShader(source)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi AGSL shader '$name', fallback ke Canvas", error)
        null
    }

    companion object {
        private const val TAG = "AgslDirectionalShadow"
        private const val MAX_CACHED_SHADERS = 48
    }
}

/**
 * Perender bayangan HD-2D sinematik berbasis permukaan (*Surface-Only Multiply Shadows*, 0 alokasi di 60 Hz):
 * - **Nol tirai/kotak di udara & langit:** bayangan hanya jatuh di atas permukaan nyata (tanah, rumput,
 *   platform bilik, dinding interior Gubuk Kayu, dinding bata bilik Neraka, & batang Pohon Yggdrasil).
 * - **Blend `MULTIPLY` ber-tint ambient:** bayangan memperkaya warna material di bawahnya (indigo sejuk di Bumi,
 *   marun hangat di Neraka, biru surgawi di Surga) — tidak pernah tampil abu-abu keruh!
 * - **Fisika 2D lengkap (Matahari, Bulan, Sinar Zona, & Obor menyala):** mempertahankan arah 120° siang,
 *   pemendekan difus saat hujan (`computeRainShadowLengthScale`), serta kerucut bayangan radial dari tiap obor aktif.
 * - **3 Pass Z-Order:**
 *   1. Pass 1 (sebelum prop latar): bayangan lantai & AO di bawah platform bilik, Dirt Lock, Yggdrasil,
 *      Gubuk Kayu, Meja Makan, Dermaga, Rak, Pintu Gerbang, Semak, & Tiang Obor.
 *   2. Pass 2 (setelah prop latar, sebelum karakter): bayangan lantai + siluet dinding 9-tap Poisson-Gaussian
 *      untuk Devil, Bot Agen, Butler Ratatoskr, Erebus, Hearth Bot, Hewan NPC, & Snowman.
 *   3. Pass 3 (`drawPostLightShadowOcclusion`): mengukir kembali bayangan obor dengan `BlendMode.MULTIPLY` tepat
 *      setelah pendaran jingga obor agar cahaya obor tetap memiliki bayangan kontras yang tajam di sisi belakangnya.
 */
class DirectionalShadowRenderer(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: DirectionalShadowShaderBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslDirectionalShadowBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private val scratchLights = ResolvedShadowLights()
    private val scratchPlatformBounds = FloatArray(2)
    private val scratchWallRect = FloatArray(4)
    private val scratchAmbientRgb = FloatArray(3)
    private val scratchClipScreen = FloatArray(2)

    fun clearCaches() {
        agslBridge?.clearCaches()
    }

    /**
     * Pass 1 (sebelum prop latar): bayangan permukaan tanah & AO untuk seluruh elemen arsitektural
     * dan properti dunia (platform bilik, Dirt Lock, Yggdrasil, Gubuk, Meja Makan, Dermaga, Rak, Pintu, Semak, Obor).
     */
    fun drawEnvironmentAndPropShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        elapsedMs: Long
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return

        val maxPointLights = if (tier >= 2) 2 else 1
        val tierMul = resolveTierIntensityScale(tier)
        val rainLenScale = DirectionalShadowMath.computeRainShadowLengthScale(ctx.weatherRainIntensity)
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // A. Platform Bilik Melayang (AO tipis bawah pelat + proyeksi lembut di permukaan lantai utama).
        drawFloatingBoothPlatformShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            tierMul = tierMul,
            rainLenScale = rainLenScale,
            isWinterSnow = isWinterSnow
        )

        // Blok Dirt Lock melayang di atas White Door -> AO di bawah blok + bayangan difus di lantai & pintu.
        drawDirtLockShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            surfaceY = surfaceY,
            tierMul = tierMul,
            rainLenScale = rainLenScale,
            isWinterSnow = isWinterSnow
        )

        // B. Pohon Raksasa Yggdrasil: bayangan tajuk kanopi luas di atas padang rumput + AO akar batang + obor!
        drawYggdrasilGroundShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            tierMul = tierMul,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )

        // C. Gubuk Kayu Sarang NPC (`npcNestShelter`): bayangan fondasi & proyeksi atap luas di rumput.
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            groundY = world.nestY,
            casterHeightWorld = 92f,
            baseRadiusWorldX = 104f,
            baseRadiusWorldY = 9.0f,
            tipWidthScale = 0.92f,
            contactCoreStrength = 0.85f,
            tierMul = tierMul * 0.96f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )

        // D. Meja Makan Pagi (`npc_dining`), Dermaga Danau (`lake_dock`), & Rak Pancing (`fishing_rack`).
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.diningX,
            groundY = world.diningY,
            casterHeightWorld = 48f,
            baseRadiusWorldX = 56f,
            baseRadiusWorldY = 6.2f,
            tipWidthScale = 0.86f,
            contactCoreStrength = 0.82f,
            tierMul = tierMul * 0.90f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.lakeDockX,
            groundY = world.lakeDockY,
            casterHeightWorld = 36f,
            baseRadiusWorldX = 25f,
            baseRadiusWorldY = 4.8f,
            tipWidthScale = 0.85f,
            contactCoreStrength = 0.78f,
            tierMul = tierMul * 0.86f,
            maxPointLights = 1,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.fishingRackX,
            groundY = world.fishingRackY,
            casterHeightWorld = 42f,
            baseRadiusWorldX = 14f,
            baseRadiusWorldY = 4.2f,
            tipWidthScale = 0.80f,
            contactCoreStrength = 0.78f,
            tierMul = tierMul * 0.86f,
            maxPointLights = 1,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )

        // E. White Door & seluruh Pintu Gerbang Bilik (dengan feather halus di tepi platform).
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.whiteDoorX,
            groundY = world.whiteDoorY,
            casterHeightWorld = 42f,
            baseRadiusWorldX = 16f,
            baseRadiusWorldY = 4.8f,
            tipWidthScale = 0.82f,
            contactCoreStrength = 0.80f,
            tierMul = tierMul * 0.88f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            drawPropGroundShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = booth.doorX,
                groundY = booth.doorY,
                casterHeightWorld = 40f,
                baseRadiusWorldX = 15f,
                baseRadiusWorldY = 4.5f,
                tipWidthScale = 0.82f,
                contactCoreStrength = 0.78f,
                tierMul = tierMul * 0.84f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }

        // F. Semak, Bunga tepi Bumi, & Tiang Obor/Brazier.
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthStartX = (world.zoneBounds.hellEndTileX + 1) * tileSize + 16f
        val earthEndX = (world.zoneBounds.heavenStartTileX - 1) * tileSize + 16f
        drawPropGroundShadows(
            drawScope, ctx, world, earthStartX, surfaceY, 22f, 13f, 4.2f, 0.82f, 0.75f,
            tierMul * 0.80f, maxPointLights, rainLenScale, isSnowstormActive, isWinterSnow
        )
        drawPropGroundShadows(
            drawScope, ctx, world, earthStartX + tileSize, surfaceY, 15f, 8f, 3.6f, 0.78f, 0.72f,
            tierMul * 0.75f, maxPointLights, rainLenScale, isSnowstormActive, isWinterSnow
        )
        drawPropGroundShadows(
            drawScope, ctx, world, earthEndX - tileSize, surfaceY, 15f, 8f, 3.6f, 0.78f, 0.72f,
            tierMul * 0.75f, maxPointLights, rainLenScale, isSnowstormActive, isWinterSnow
        )
        drawPropGroundShadows(
            drawScope, ctx, world, earthEndX, surfaceY, 22f, 13f, 4.2f, 0.82f, 0.75f,
            tierMul * 0.80f, maxPointLights, rainLenScale, isSnowstormActive, isWinterSnow
        )

        for (i in world.torches.indices) {
            val t = world.torches[i]
            val torchGroundY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = t.x,
                feetWorldY = t.y + 8f,
                isWaterFrozen = ctx.isLakeFrozen
            )
            drawPropGroundShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = t.x,
                groundY = torchGroundY,
                casterHeightWorld = if (t.isBrazier) 24f else 20f,
                baseRadiusWorldX = if (t.isBrazier) 10.5f else 6.0f,
                baseRadiusWorldY = 3.6f,
                tipWidthScale = 0.75f,
                contactCoreStrength = 0.80f,
                tierMul = tierMul * 0.74f,
                maxPointLights = 0,
                rainLenScale = rainLenScale,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow
            )
        }
    }

    /**
     * Pass 2 (**SETELAH seluruh prop latar & dinding; SEBELUM karakter, NPC, & Snowman**):
     * Menggambar bayangan permukaan lantai HD Multiply untuk seluruh entitas + bayangan siluet dinding
     * 9-tap Poisson-Gaussian hanya saat entitas berdiri di depan dinding fisik nyata (Gubuk / bata Neraka / batang Yggdrasil).
     */
    fun drawCharacterAndEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        isHoldingDefaultSwords: Boolean,
        agentNodes: List<WorldAgentNode>,
        animalNpcs: List<AmbientAnimalNpc>,
        snowmen: List<SnowmanEntity>,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        elapsedMs: Long,
        butlerWorldX: Float = world.butlerX,
        butlerWorldY: Float = world.butlerY,
        butlerFacingRight: Boolean = playerPose.x >= world.butlerX,
        butlerAnimName: String = "idle",
        butlerAnimElapsedMs: Long = elapsedMs
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return

        val maxPointLights = if (tier >= 2) 2 else 1
        val tierMul = resolveTierIntensityScale(tier)
        val rainLenScale = DirectionalShadowMath.computeRainShadowLengthScale(ctx.weatherRainIntensity)
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 1. Butler Ratatoskr & Erebus.
        val butlerReceiverGroundY = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = butlerWorldX,
            feetWorldY = butlerWorldY,
            isWaterFrozen = isWinterSnow
        )
        drawCharacterSurfaceShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.butlerAtlas,
            worldX = butlerWorldX,
            entityFeetY = butlerWorldY,
            receiverGroundY = butlerReceiverGroundY,
            facingRight = butlerFacingRight,
            animName = butlerAnimName,
            animElapsedMs = butlerAnimElapsedMs,
            casterHeightWorld = 46f,
            baseRadiusWorldX = 13.5f,
            baseRadiusWorldY = 5.4f,
            tierMul = tierMul * 0.96f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            excludeSelfOnWall = false,
            includeDirectionalLight = true
        )
        drawCharacterSurfaceShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.erebusAtlas,
            worldX = world.erebusX,
            entityFeetY = world.erebusY,
            receiverGroundY = world.erebusY,
            facingRight = playerPose.x >= world.erebusX,
            animName = "idle",
            animElapsedMs = elapsedMs,
            casterHeightWorld = 56f,
            baseRadiusWorldX = 14.5f,
            baseRadiusWorldY = 5.8f,
            tierMul = tierMul * 0.96f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            excludeSelfOnWall = false,
            includeDirectionalLight = true
        )

        // 2. Hearth Bot saat badai salju aktif.
        if (isSnowstormActive) {
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle?.hearthBotAtlas,
                worldX = world.hearthBotX,
                entityFeetY = world.hearthBotY,
                receiverGroundY = world.hearthBotY,
                facingRight = true,
                animName = "idle",
                animElapsedMs = elapsedMs,
                casterHeightWorld = 44f,
                baseRadiusWorldX = 14f,
                baseRadiusWorldY = 5.6f,
                tierMul = tierMul * 0.92f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = false,
                includeDirectionalLight = true
            )
        }

        // 3. Seluruh Bot Agen aktif.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            val botAtlas = spriteBundle?.characterForSkin(node.assignedSkin)
            val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = botAtlas,
                worldX = node.pedestalX,
                entityFeetY = node.pedestalY,
                receiverGroundY = node.pedestalY,
                facingRight = playerPose.x >= node.pedestalX,
                animName = botAnim,
                animElapsedMs = elapsedMs,
                casterHeightWorld = 48f,
                baseRadiusWorldX = 14.5f,
                baseRadiusWorldY = 5.2f,
                tierMul = tierMul * 0.96f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = false,
                includeDirectionalLight = true
            )
        }

        // 4. Seluruh Hewan NPC Roaming (Naga, Kucing, Kelelawar, Anjing).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle?.ambientAnimalAtlas(npc.spriteId),
                worldX = npc.x,
                entityFeetY = npc.y,
                receiverGroundY = receiverY,
                facingRight = npc.facingRight,
                animName = npc.animName,
                animElapsedMs = npc.animElapsedMs,
                casterHeightWorld = if (isDragon) 46f else 30f,
                baseRadiusWorldX = if (isDragon) 18.5f else 11.5f,
                baseRadiusWorldY = if (isDragon) 6.4f else 4.8f,
                tierMul = tierMul * 0.98f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = false,
                includeDirectionalLight = true
            )
        }

        // 5. Seluruh Snowman aktif.
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active || sm.buildProgress <= 0.05f) continue
            val meltScale = (1f - sm.meltProgress).coerceIn(0f, 1f)
            val effectiveHeight = (14f + sm.buildProgress * 30f) * meltScale
            val effectiveRadius = (8.5f + sm.buildProgress * 6.5f) * (0.65f + 0.35f * meltScale)
            drawPropGroundShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = sm.x,
                groundY = sm.groundY,
                casterHeightWorld = effectiveHeight,
                baseRadiusWorldX = effectiveRadius,
                baseRadiusWorldY = 5.4f,
                tipWidthScale = 0.85f,
                contactCoreStrength = 0.84f,
                tierMul = tierMul * 0.92f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }

        // 6. Pemain Devil.
        val submergedInLiquidLake = !ctx.isLakeFrozen &&
            world.lakeWidthTiles > 0 &&
            playerPose.x in world.lakeLeftWorldX..world.lakeRightWorldX &&
            playerPose.y > surfaceY + 2f
        if (!submergedInLiquidLake) {
            val receiverGroundY = if (playerPose.grounded) {
                playerPose.y
            } else {
                DirectionalShadowMath.raycastReceiverGroundY(
                    tileMap = world.tileMap,
                    worldX = playerPose.x,
                    feetWorldY = playerPose.y,
                    isWaterFrozen = ctx.isLakeFrozen
                )
            }
            val devilKey = if (isHoldingDefaultSwords) "devil" else "devil_unarmed"
            val devilAtlas = spriteBundle?.characters?.get(devilKey) ?: spriteBundle?.characters?.get("devil")
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = devilAtlas,
                worldX = playerPose.x,
                entityFeetY = playerPose.y,
                receiverGroundY = receiverGroundY,
                facingRight = playerPose.facingRight,
                animName = playerPose.animName,
                animElapsedMs = playerPose.animElapsedMs,
                casterHeightWorld = 56f,
                baseRadiusWorldX = 16.5f,
                baseRadiusWorldY = 6.2f,
                tierMul = tierMul * 1.04f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = false,
                includeDirectionalLight = true
            )
        }
    }

    /**
     * Pass 3 (*Post-Lighting Torch Shadow Occlusion*, dipanggil tepat setelah
     * `ParallaxBackgroundRenderer.drawWorldNightAndTorchLighting`): mengukir kembali bayangan lantai
     * & bayangan dinding (`excludeSelf = true`) dari obor menyala dengan `BlendMode.MULTIPLY` sehingga
     * pendaran jingga obor tidak pernah menghapus bayangan di belakang Devil, NPC, Yggdrasil, maupun Gubuk!
     */
    fun drawPostLightShadowOcclusion(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        playerPose: WorldPlayerPose,
        animalNpcs: List<AmbientAnimalNpc>,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        spriteBundle: WorldSpriteBundle? = null,
        isHoldingDefaultSwords: Boolean = true,
        agentNodes: List<WorldAgentNode> = emptyList(),
        elapsedMs: Long = ctx.elapsedMs,
        butlerWorldX: Float = world.butlerX,
        butlerWorldY: Float = world.butlerY,
        butlerFacingRight: Boolean = playerPose.x >= world.butlerX,
        butlerAnimName: String = "idle",
        butlerAnimElapsedMs: Long = elapsedMs
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return

        val maxPointLights = if (tier >= 2) 2 else 1
        val postMul = resolveTierIntensityScale(tier) * 0.72f
        val rainLenScale = DirectionalShadowMath.computeRainShadowLengthScale(ctx.weatherRainIntensity)
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // Yggdrasil & Gubuk di dekat obor Sanctuary.
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            groundY = world.yggdrasilY,
            casterHeightWorld = 148f,
            baseRadiusWorldX = 48f,
            baseRadiusWorldY = 7.5f,
            tipWidthScale = 0.90f,
            contactCoreStrength = 0.55f,
            tierMul = postMul * 0.88f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            includeDirectionalLight = false
        )
        drawPropGroundShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            groundY = world.nestY,
            casterHeightWorld = 92f,
            baseRadiusWorldX = 96f,
            baseRadiusWorldY = 8.0f,
            tipWidthScale = 0.92f,
            contactCoreStrength = 0.55f,
            tierMul = postMul * 0.82f,
            maxPointLights = maxPointLights,
            rainLenScale = rainLenScale,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            includeDirectionalLight = false
        )

        if (spriteBundle != null) {
            val butlerReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = butlerWorldX,
                feetWorldY = butlerWorldY,
                isWaterFrozen = isWinterSnow
            )
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle.butlerAtlas,
                worldX = butlerWorldX,
                entityFeetY = butlerWorldY,
                receiverGroundY = butlerReceiverY,
                facingRight = butlerFacingRight,
                animName = butlerAnimName,
                animElapsedMs = butlerAnimElapsedMs,
                casterHeightWorld = 46f,
                baseRadiusWorldX = 13.5f,
                baseRadiusWorldY = 5.4f,
                tierMul = postMul,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = true,
                includeDirectionalLight = false
            )

            for (i in agentNodes.indices) {
                val node = agentNodes[i]
                val botAtlas = spriteBundle.characterForSkin(node.assignedSkin) ?: continue
                val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
                drawCharacterSurfaceShadow(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = botAtlas,
                    worldX = node.pedestalX,
                    entityFeetY = node.pedestalY,
                    receiverGroundY = node.pedestalY,
                    facingRight = playerPose.x >= node.pedestalX,
                    animName = botAnim,
                    animElapsedMs = elapsedMs,
                    casterHeightWorld = 48f,
                    baseRadiusWorldX = 14.5f,
                    baseRadiusWorldY = 5.2f,
                    tierMul = postMul * 0.90f,
                    maxPointLights = maxPointLights,
                    rainLenScale = rainLenScale,
                    isSnowstormActive = isSnowstormActive,
                    isWinterSnow = isWinterSnow,
                    excludeSelfOnWall = true,
                    includeDirectionalLight = false
                )
            }
        }

        // Pemain Devil di dekat obor menyala / Hearth Bot.
        val submergedInLiquidLake = !ctx.isLakeFrozen &&
            world.lakeWidthTiles > 0 &&
            playerPose.x in world.lakeLeftWorldX..world.lakeRightWorldX &&
            playerPose.y > surfaceY + 2f
        if (!submergedInLiquidLake) {
            val receiverY = if (playerPose.grounded) {
                playerPose.y
            } else {
                DirectionalShadowMath.raycastReceiverGroundY(
                    tileMap = world.tileMap,
                    worldX = playerPose.x,
                    feetWorldY = playerPose.y,
                    isWaterFrozen = ctx.isLakeFrozen
                )
            }
            val devilKey = if (isHoldingDefaultSwords) "devil" else "devil_unarmed"
            val devilAtlas = spriteBundle?.characters?.get(devilKey) ?: spriteBundle?.characters?.get("devil")
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = devilAtlas,
                worldX = playerPose.x,
                entityFeetY = playerPose.y,
                receiverGroundY = receiverY,
                facingRight = playerPose.facingRight,
                animName = playerPose.animName,
                animElapsedMs = playerPose.animElapsedMs,
                casterHeightWorld = 56f,
                baseRadiusWorldX = 16.5f,
                baseRadiusWorldY = 6.2f,
                tierMul = postMul * 1.06f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = true,
                includeDirectionalLight = false
            )
        }

        // Hewan NPC di dekat obor aktif.
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            drawCharacterSurfaceShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle?.ambientAnimalAtlas(npc.spriteId),
                worldX = npc.x,
                entityFeetY = npc.y,
                receiverGroundY = receiverY,
                facingRight = npc.facingRight,
                animName = npc.animName,
                animElapsedMs = npc.animElapsedMs,
                casterHeightWorld = if (isDragon) 46f else 30f,
                baseRadiusWorldX = if (isDragon) 18.5f else 11.5f,
                baseRadiusWorldY = if (isDragon) 6.4f else 4.8f,
                tierMul = postMul * 0.96f,
                maxPointLights = maxPointLights,
                rainLenScale = rainLenScale,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                excludeSelfOnWall = true,
                includeDirectionalLight = false
            )
        }
    }

    /**
     * Menggambar naungan atap kayu sinematik secara ketat **di dalam ruang interior fisik Gubuk Sarang NPC**
     * (dipanggil tepat setelah karakter digambar dan tepat sebelum lapisan atap depan `roof_normal/roof_snow`).
     */
    fun drawShelterInteriorShade(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return
        val shelter = world.nestShelter
        val scale = ctx.worldScale
        val leftPx = (shelter.leftWallX + 4f - ctx.cameraOriginX) * scale
        val rightPx = (shelter.rightWallX - 4f - ctx.cameraOriginX) * scale
        if (rightPx <= 0f || leftPx >= ctx.viewportW) return

        val topPx = (shelter.roofEavesY - ctx.cameraOriginY) * scale
        val bottomPx = (shelter.floorY + 1f - ctx.cameraOriginY) * scale
        if (bottomPx <= 0f || topPx >= ctx.viewportH || bottomPx <= topPx + 2f) return

        val tierMul = resolveTierIntensityScale(tier)
        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = WorldZone.EARTH,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )
        val shadeColor = Color(
            red = scratchAmbientRgb[0],
            green = scratchAmbientRgb[1],
            blue = scratchAmbientRgb[2],
            alpha = 1f
        )
        val topAlpha = (if (isSnowstormActive) 0.28f else 0.38f) * tierMul
        val midAlpha = (if (isSnowstormActive) 0.10f else 0.16f) * tierMul
        val widthPx = rightPx - leftPx
        val heightPx = bottomPx - topPx

        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx),
            size = Size(widthPx, heightPx * 0.24f),
            alpha = topAlpha.coerceIn(0f, 0.44f),
            blendMode = BlendMode.Multiply
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.24f),
            size = Size(widthPx, heightPx * 0.26f),
            alpha = (topAlpha * 0.58f).coerceIn(0f, 0.28f),
            blendMode = BlendMode.Multiply
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.50f),
            size = Size(widthPx, heightPx * 0.26f),
            alpha = midAlpha.coerceIn(0f, 0.20f),
            blendMode = BlendMode.Multiply
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.76f),
            size = Size(widthPx, heightPx * 0.24f),
            alpha = (midAlpha * 0.38f).coerceIn(0f, 0.10f),
            blendMode = BlendMode.Multiply
        )
    }

    private fun drawFloatingBoothPlatformShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tierMul: Float,
        rainLenScale: Float,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val surfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val surfaceScreenY = (surfaceWorldY - ctx.cameraOriginY) * scale
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f

        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= surfaceWorldY - 12f) continue

            val centerWorldX = booth.doorX + 64f
            val centerPx = (centerWorldX - ctx.cameraOriginX) * scale
            val halfWPx = boothHalfW * scale
            if (centerPx < -halfWPx * 3.0f || centerPx > ctx.viewportW + halfWPx * 3.0f) continue

            DirectionalShadowMath.solveShadowLights(
                occluderCenterX = centerWorldX,
                occluderMidY = booth.y + 4f,
                groundClearanceWorld = 0f,
                zone = booth.zone,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                torches = world.torches,
                hearthLightActive = false,
                hearthLightX = 0f,
                hearthLightY = 0f,
                maxPointLights = 0,
                out = scratchLights,
                torchLitStates = ctx.torchLitStates,
                includeDirectionalLight = true
            )
            DirectionalShadowMath.resolveMultiplyAmbientTint(
                zone = booth.zone,
                sunElev = ctx.sunElev,
                isWinterSnow = isWinterSnow,
                outRgb = scratchAmbientRgb
            )

            // 1. AO tipis 8px tepat di bawah pelat platform (memberi bobot 3D tanpa tirai di udara).
            val slabUnderScreenY = (booth.y + 10f - ctx.cameraOriginY) * scale
            if (slabUnderScreenY > -16f * scale && slabUnderScreenY < ctx.viewportH + 16f * scale) {
                drawGroundPatchWithFallback(
                    drawScope = drawScope,
                    originX = centerPx,
                    originY = slabUnderScreenY,
                    castVecX = 0f,
                    castVecY = 0f,
                    baseRadiusX = (boothHalfW * 0.90f) * scale,
                    baseRadiusY = 4.5f * scale,
                    tipWidthScale = 1f,
                    softness = 0.65f,
                    softClipLeft = -1e5f,
                    softClipRight = 1e5f,
                    clipFeatherPx = 12f * scale,
                    contactCoreStrength = 0.55f,
                    alpha = (0.34f * tierMul).coerceIn(0.08f, 0.40f),
                    ambientR = scratchAmbientRgb[0],
                    ambientG = scratchAmbientRgb[1],
                    ambientB = scratchAmbientRgb[2]
                )
            }

            // 2. Proyeksi lembut bayangan pelat platform di permukaan lantai utama di bawahnya.
            if (surfaceScreenY > -24f * scale && surfaceScreenY < ctx.viewportH + 24f * scale) {
                val dropH = (surfaceWorldY - booth.y).coerceAtLeast(24f)
                val shiftWorldX = (scratchLights.dirSlopeX * dropH * 0.65f * rainLenScale).coerceIn(-128f, 128f)
                val dropFade = 1f - (dropH / 260f).coerceIn(0f, 0.42f)
                val groundAlpha = (scratchLights.dirAlpha * 0.72f * dropFade * tierMul).coerceIn(0.08f, 0.42f)
                drawGroundPatchWithFallback(
                    drawScope = drawScope,
                    originX = (centerWorldX + shiftWorldX - ctx.cameraOriginX) * scale,
                    originY = surfaceScreenY + 1.4f * scale,
                    castVecX = (scratchLights.dirSlopeX * 14f * rainLenScale).coerceIn(-22f, 22f) * scale,
                    castVecY = 0f,
                    baseRadiusX = (boothHalfW * 0.88f) * scale,
                    baseRadiusY = 6.2f * scale,
                    tipWidthScale = 0.96f,
                    softness = (scratchLights.dirSoftness + 0.28f).coerceIn(0.35f, 0.90f),
                    softClipLeft = -1e5f,
                    softClipRight = 1e5f,
                    clipFeatherPx = 14f * scale,
                    contactCoreStrength = 0f,
                    alpha = groundAlpha,
                    ambientR = scratchAmbientRgb[0],
                    ambientG = scratchAmbientRgb[1],
                    ambientB = scratchAmbientRgb[2]
                )
            }
        }
    }

    private fun drawDirtLockShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        surfaceY: Float,
        tierMul: Float,
        rainLenScale: Float,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val wlScreenX = (world.whiteDoorX - ctx.cameraOriginX) * scale
        if (wlScreenX < -96f * scale || wlScreenX > ctx.viewportW + 96f * scale) return

        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = world.whiteDoorX,
            occluderMidY = surfaceY - 48f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = false,
            hearthLightX = 0f,
            hearthLightY = 0f,
            maxPointLights = 0,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = true
        )
        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = WorldZone.EARTH,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )

        val wlBottomY = (RealmLayout.GROUND_SURFACE_ROW - 1) * RealmLayout.TILE_SIZE.toFloat()
        val wlBottomPx = (wlBottomY - ctx.cameraOriginY) * scale
        drawGroundPatchWithFallback(
            drawScope = drawScope,
            originX = wlScreenX,
            originY = wlBottomPx + 2.5f * scale,
            castVecX = (scratchLights.dirSlopeX * 8f * rainLenScale).coerceIn(-14f, 14f) * scale,
            castVecY = 0f,
            baseRadiusX = 16.5f * scale,
            baseRadiusY = 4.2f * scale,
            tipWidthScale = 0.90f,
            softness = 0.55f,
            softClipLeft = -1e5f,
            softClipRight = 1e5f,
            clipFeatherPx = 10f * scale,
            contactCoreStrength = 0.72f,
            alpha = (0.40f * tierMul).coerceIn(0.08f, 0.48f),
            ambientR = scratchAmbientRgb[0],
            ambientG = scratchAmbientRgb[1],
            ambientB = scratchAmbientRgb[2]
        )

        val surfaceScreenY = (surfaceY - ctx.cameraOriginY) * scale
        val shiftWorldX = (scratchLights.dirSlopeX * 22f * rainLenScale).coerceIn(-40f, 40f)
        drawGroundPatchWithFallback(
            drawScope = drawScope,
            originX = (world.whiteDoorX + shiftWorldX - ctx.cameraOriginX) * scale,
            originY = surfaceScreenY + 1.4f * scale,
            castVecX = (scratchLights.dirSlopeX * 14f * rainLenScale).coerceIn(-24f, 24f) * scale,
            castVecY = 0f,
            baseRadiusX = 18.5f * scale,
            baseRadiusY = 5.0f * scale,
            tipWidthScale = 0.88f,
            softness = (scratchLights.dirSoftness + 0.22f).coerceIn(0.32f, 0.88f),
            softClipLeft = -1e5f,
            softClipRight = 1e5f,
            clipFeatherPx = 12f * scale,
            contactCoreStrength = 0f,
            alpha = (scratchLights.dirAlpha * 0.58f * tierMul).coerceIn(0.06f, 0.36f),
            ambientR = scratchAmbientRgb[0],
            ambientG = scratchAmbientRgb[1],
            ambientB = scratchAmbientRgb[2]
        )
    }

    private fun drawYggdrasilGroundShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tierMul: Float,
        maxPointLights: Int,
        rainLenScale: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val rootX = (world.yggdrasilX - ctx.cameraOriginX) * scale
        val groundScreenY = (world.yggdrasilY - ctx.cameraOriginY) * scale
        if (rootX < -280f * scale || rootX > ctx.viewportW + 280f * scale) return
        if (groundScreenY < -48f * scale || groundScreenY > ctx.viewportH + 64f * scale) return

        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = world.yggdrasilX,
            occluderMidY = world.yggdrasilY - 96f,
            groundClearanceWorld = 0f,
            zone = WorldZone.EARTH,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = isSnowstormActive,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY,
            maxPointLights = maxPointLights,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = true
        )
        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = WorldZone.EARTH,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )

        // 1. Bayangan luas tajuk kanopi + kontak akar batang pada permukaan tanah (0 tirai di langit!).
        if (scratchLights.dirActive) {
            val canopyShiftPx = (scratchLights.dirSlopeX * 62f * rainLenScale).coerceIn(-118f, 118f) * scale
            val canopyCastPx = (scratchLights.dirSlopeX * 135f * rainLenScale).coerceIn(-210f, 210f) * scale
            drawGroundPatchWithFallback(
                drawScope = drawScope,
                originX = rootX + canopyShiftPx * 0.40f,
                originY = groundScreenY + 2.0f * scale,
                castVecX = canopyCastPx,
                castVecY = 0f,
                baseRadiusX = 64f * scale,
                baseRadiusY = 9.5f * scale,
                tipWidthScale = 0.88f,
                softness = (scratchLights.dirSoftness + 0.24f).coerceIn(0.32f, 0.92f),
                softClipLeft = -1e5f,
                softClipRight = 1e5f,
                clipFeatherPx = 16f * scale,
                contactCoreStrength = 0.45f,
                alpha = (scratchLights.dirAlpha * 0.90f * tierMul).coerceIn(0.08f, 0.64f),
                ambientR = scratchAmbientRgb[0],
                ambientG = scratchAmbientRgb[1],
                ambientB = scratchAmbientRgb[2]
            )

            // AO kontak akar pohon yang lebih tegas di pangkal batang.
            drawGroundPatchWithFallback(
                drawScope = drawScope,
                originX = rootX,
                originY = groundScreenY + 1.4f * scale,
                castVecX = (scratchLights.dirSlopeX * 26f * rainLenScale).coerceIn(-44f, 44f) * scale,
                castVecY = 0f,
                baseRadiusX = 38f * scale,
                baseRadiusY = 6.5f * scale,
                tipWidthScale = 0.82f,
                softness = 0.34f,
                softClipLeft = -1e5f,
                softClipRight = 1e5f,
                clipFeatherPx = 12f * scale,
                contactCoreStrength = 0.90f,
                alpha = (scratchLights.dirAlpha * 0.72f * tierMul).coerceIn(0.08f, 0.56f),
                ambientR = scratchAmbientRgb[0],
                ambientG = scratchAmbientRgb[1],
                ambientB = scratchAmbientRgb[2]
            )
        }

        // 2. Kerucut bayangan lantai radial dari obor aktif di samping Yggdrasil.
        drawPointLightGroundPatches(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            receiverGroundY = world.yggdrasilY,
            casterHeightWorld = 148f,
            baseRadiusWorldX = 48f,
            baseRadiusWorldY = 7.8f,
            tipWidthScale = 0.90f,
            contactCoreStrength = 0.65f,
            tierMul = tierMul * 0.86f,
            rainLenScale = rainLenScale,
            clearanceFade = 1f
        )
    }

    private fun drawPropGroundShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        groundY: Float,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        tipWidthScale: Float,
        contactCoreStrength: Float,
        tierMul: Float,
        maxPointLights: Int,
        rainLenScale: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        includeDirectionalLight: Boolean = true
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val groundScreenY = (groundY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 2.2f + baseRadiusWorldX * 2.2f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (groundScreenY < -48f * scale || groundScreenY > ctx.viewportH + 48f * scale) return

        val zone = world.zoneBounds.zoneAtWorldX(worldX)
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = worldX,
            occluderMidY = groundY - casterHeightWorld * 0.44f,
            groundClearanceWorld = 0f,
            zone = zone,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = isSnowstormActive,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY,
            maxPointLights = maxPointLights,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = includeDirectionalLight
        )
        if (!scratchLights.dirActive && scratchLights.pointCount == 0) return

        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = zone,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )
        resolveSoftGroundClip(world, worldX, groundY, ctx, scratchClipScreen)

        if (scratchLights.dirActive) {
            val castLenWorldX = (scratchLights.dirSlopeX * casterHeightWorld * 0.85f * rainLenScale)
                .coerceIn(-casterHeightWorld * 1.55f, casterHeightWorld * 1.55f)
            drawGroundPatchWithFallback(
                drawScope = drawScope,
                originX = footScreenX,
                originY = groundScreenY + 1.4f * scale,
                castVecX = castLenWorldX * scale,
                castVecY = 0f,
                baseRadiusX = baseRadiusWorldX * scale,
                baseRadiusY = baseRadiusWorldY * scale,
                tipWidthScale = tipWidthScale,
                softness = scratchLights.dirSoftness,
                softClipLeft = scratchClipScreen[0],
                softClipRight = scratchClipScreen[1],
                clipFeatherPx = 14f * scale,
                contactCoreStrength = contactCoreStrength,
                alpha = (scratchLights.dirAlpha * tierMul).coerceIn(0.05f, 0.72f),
                ambientR = scratchAmbientRgb[0],
                ambientG = scratchAmbientRgb[1],
                ambientB = scratchAmbientRgb[2]
            )
        }

        drawPointLightGroundPatches(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = worldX,
            receiverGroundY = groundY,
            casterHeightWorld = casterHeightWorld,
            baseRadiusWorldX = baseRadiusWorldX,
            baseRadiusWorldY = baseRadiusWorldY,
            tipWidthScale = tipWidthScale,
            contactCoreStrength = contactCoreStrength,
            tierMul = tierMul,
            rainLenScale = rainLenScale,
            clearanceFade = 1f
        )
    }

    private fun drawCharacterSurfaceShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        loaded: LoadedCharacterAtlas?,
        worldX: Float,
        entityFeetY: Float,
        receiverGroundY: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        tierMul: Float,
        maxPointLights: Int,
        rainLenScale: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        excludeSelfOnWall: Boolean,
        includeDirectionalLight: Boolean
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 2.4f + baseRadiusWorldX * 2.4f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -96f * scale || receiverScreenY > ctx.viewportH + 96f * scale) return

        val clearance = (receiverGroundY - entityFeetY).coerceAtLeast(0f)
        val zone = world.zoneBounds.zoneAtWorldX(worldX)
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = worldX,
            occluderMidY = entityFeetY - casterHeightWorld * 0.44f,
            groundClearanceWorld = clearance,
            zone = zone,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = isSnowstormActive,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY,
            maxPointLights = maxPointLights,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = includeDirectionalLight
        )
        if (!scratchLights.dirActive && scratchLights.pointCount == 0) return

        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = zone,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )
        resolveSoftGroundClip(world, worldX, receiverGroundY, ctx, scratchClipScreen)

        val clearanceFade = exp((-clearance / 136f).toDouble()).toFloat().coerceIn(0f, 1f)
        val contactStrength = (1f - (clearance / 24f)).coerceIn(0f, 1f) * 0.92f
        val airShrink = (1f - (clearance / 180f).coerceIn(0f, 0.35f))

        // 1. Bayangan permukaan lantai untuk cahaya arah global (Matahari / Bulan / Sinar Zona).
        if (scratchLights.dirActive) {
            val originShiftWorldX = (clearance * scratchLights.dirSlopeX * 0.36f * rainLenScale).coerceIn(-88f, 88f)
            val castLenWorldX = (scratchLights.dirSlopeX * casterHeightWorld * 0.88f * rainLenScale)
                .coerceIn(-casterHeightWorld * 1.55f, casterHeightWorld * 1.55f)
            drawGroundPatchWithFallback(
                drawScope = drawScope,
                originX = footScreenX + originShiftWorldX * scale,
                originY = receiverScreenY + 1.4f * scale,
                castVecX = castLenWorldX * scale,
                castVecY = 0f,
                baseRadiusX = baseRadiusWorldX * airShrink * scale,
                baseRadiusY = baseRadiusWorldY * airShrink * scale,
                tipWidthScale = 0.84f,
                softness = scratchLights.dirSoftness,
                softClipLeft = scratchClipScreen[0],
                softClipRight = scratchClipScreen[1],
                clipFeatherPx = 14f * scale,
                contactCoreStrength = contactStrength,
                alpha = (scratchLights.dirAlpha * tierMul).coerceIn(0.05f, 0.74f),
                ambientR = scratchAmbientRgb[0],
                ambientG = scratchAmbientRgb[1],
                ambientB = scratchAmbientRgb[2]
            )
        }

        // 2. Bayangan permukaan lantai radial untuk tiap obor / Hearth Bot menyala terdekat.
        drawPointLightGroundPatches(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = worldX,
            receiverGroundY = receiverGroundY,
            casterHeightWorld = casterHeightWorld,
            baseRadiusWorldX = baseRadiusWorldX * airShrink,
            baseRadiusWorldY = baseRadiusWorldY * airShrink,
            tipWidthScale = 0.82f,
            contactCoreStrength = contactStrength * 0.72f,
            tierMul = tierMul,
            rainLenScale = rainLenScale,
            clearanceFade = clearanceFade,
            clearanceWorld = clearance
        )

        // 3. Bayangan siluet dinding fisik (HANYA bila berdiri di depan dinding nyata: Gubuk, bata Neraka, batang Yggdrasil!).
        val wallKind = if (loaded != null && clearance < 84f) {
            DirectionalShadowMath.findVerticalWallReceiver(world, worldX, entityFeetY, scratchWallRect)
        } else {
            DirectionalShadowMath.WALL_RECEIVER_NONE
        }
        if (wallKind != DirectionalShadowMath.WALL_RECEIVER_NONE && loaded != null) {
            val bridge = agslBridge ?: return
            val wallLeftPx = (scratchWallRect[0] - ctx.cameraOriginX) * scale
            val wallTopPx = (scratchWallRect[1] - ctx.cameraOriginY) * scale
            val wallRightPx = (scratchWallRect[2] - ctx.cameraOriginX) * scale
            val wallBottomPx = (scratchWallRect[3] - ctx.cameraOriginY) * scale
            if (wallRightPx <= wallLeftPx + 2f || wallBottomPx <= wallTopPx + 2f) return

            val atlas = loaded.atlas
            val clip = atlas.animations[animName]
                ?: atlas.animations["idle"]
                ?: atlas.animations.values.firstOrNull()
            val frameIndex = if (clip != null) {
                SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs)
            } else {
                0
            }
            val col = frameIndex % atlas.columns
            val row = frameIndex / atlas.columns
            val srcLeft = col * atlas.frameWidth
            val srcTop = row * atlas.frameHeight
            val anchorScreenX = ((worldX - ctx.cameraOriginX) * scale).roundToInt().toFloat()
            val anchorScreenY = ((entityFeetY - ctx.cameraOriginY) * scale).roundToInt().toFloat()
            val spriteW = (atlas.frameWidth * scale).coerceAtLeast(1f)
            val spriteH = (atlas.frameHeight * scale).coerceAtLeast(1f)
            val spriteLeftPx = if (facingRight) {
                anchorScreenX - atlas.anchor.x * scale
            } else {
                anchorScreenX - (atlas.frameWidth - atlas.anchor.x) * scale
            }
            val spriteTopPx = anchorScreenY - atlas.anchor.y * scale
            val bitmap = loaded.bodySheet.asAndroidBitmap()
            val wallFeatherPx = 12f * scale
            val wallIntensityBoost = when (wallKind) {
                DirectionalShadowMath.WALL_RECEIVER_SHELTER -> 1.00f
                DirectionalShadowMath.WALL_RECEIVER_HELL_BRICK -> 0.96f
                else -> 0.88f
            }

            // 3a. Siluet dinding dari cahaya arah global (tidak digambar di pass pasca-cahaya obor).
            if (!excludeSelfOnWall && scratchLights.dirActive) {
                val offsetX = (scratchLights.dirX * 20f * rainLenScale).coerceIn(-26f, 26f) * scale
                val offsetY = (scratchLights.dirY * 4f).coerceIn(-4f, 8f) * scale
                val blurPx = (2.4f + scratchLights.dirSoftness * 3.6f) * scale
                val wallAlpha = (scratchLights.dirAlpha * wallIntensityBoost * clearanceFade * tierMul)
                    .coerceIn(0.06f, 0.66f)
                bridge.drawWallCastShadow(
                    drawScope = drawScope,
                    spriteBitmap = bitmap,
                    srcLeft = srcLeft,
                    srcTop = srcTop,
                    srcW = atlas.frameWidth,
                    srcH = atlas.frameHeight,
                    spriteLeftPx = spriteLeftPx,
                    spriteTopPx = spriteTopPx,
                    spriteWidthPx = spriteW,
                    spriteHeightPx = spriteH,
                    wallLeftPx = wallLeftPx,
                    wallTopPx = wallTopPx,
                    wallRightPx = wallRightPx,
                    wallBottomPx = wallBottomPx,
                    offsetPxX = offsetX,
                    offsetPxY = offsetY,
                    blurPx = blurPx,
                    facingRight = facingRight,
                    alpha = wallAlpha,
                    wallFeatherPx = wallFeatherPx,
                    excludeSelf = false,
                    verticalStretch = 0.94f,
                    ambientR = scratchAmbientRgb[0],
                    ambientG = scratchAmbientRgb[1],
                    ambientB = scratchAmbientRgb[2]
                )
            }

            // 3b. Siluet dinding dari obor / Hearth Bot menyala terdekat (menjauh radial dari api obor).
            if (scratchLights.pointCount > 0) {
                val pl = scratchLights.point0
                if (pl.active) {
                    val dxWorld = worldX - pl.lightWorldX
                    val dyWorld = (entityFeetY - casterHeightWorld * 0.44f) - pl.lightWorldY
                    val distWorld = sqrt((dxWorld * dxWorld + dyWorld * dyWorld).toDouble()).toFloat().coerceAtLeast(16f)
                    val offsetX = ((dxWorld / distWorld) * 26f).coerceIn(-28f, 28f) * scale
                    val offsetY = ((dyWorld / distWorld) * 8f).coerceIn(-10f, 6f) * scale
                    val blurPx = (2.2f + pl.softness * 3.6f) * scale
                    val wallAlpha = (pl.alpha * wallIntensityBoost * 1.10f * clearanceFade * tierMul)
                        .coerceIn(0.06f, 0.68f)
                    bridge.drawWallCastShadow(
                        drawScope = drawScope,
                        spriteBitmap = bitmap,
                        srcLeft = srcLeft,
                        srcTop = srcTop,
                        srcW = atlas.frameWidth,
                        srcH = atlas.frameHeight,
                        spriteLeftPx = spriteLeftPx,
                        spriteTopPx = spriteTopPx,
                        spriteWidthPx = spriteW,
                        spriteHeightPx = spriteH,
                        wallLeftPx = wallLeftPx,
                        wallTopPx = wallTopPx,
                        wallRightPx = wallRightPx,
                        wallBottomPx = wallBottomPx,
                        offsetPxX = offsetX,
                        offsetPxY = offsetY,
                        blurPx = blurPx,
                        facingRight = facingRight,
                        alpha = wallAlpha,
                        wallFeatherPx = wallFeatherPx,
                        excludeSelf = excludeSelfOnWall,
                        verticalStretch = 0.96f,
                        ambientR = scratchAmbientRgb[0],
                        ambientG = scratchAmbientRgb[1],
                        ambientB = scratchAmbientRgb[2]
                    )
                }
            }
        }
    }

    private fun drawPointLightGroundPatches(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        receiverGroundY: Float,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        tipWidthScale: Float,
        contactCoreStrength: Float,
        tierMul: Float,
        rainLenScale: Float,
        clearanceFade: Float,
        clearanceWorld: Float = 0f
    ) {
        if (scratchLights.pointCount <= 0) return
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        resolveSoftGroundClip(world, worldX, receiverGroundY, ctx, scratchClipScreen)

        for (pIdx in 0 until scratchLights.pointCount) {
            val pl = if (pIdx == 0) scratchLights.point0 else scratchLights.point1
            if (!pl.active) continue
            val dx = worldX - pl.lightWorldX
            val lightHeight = (receiverGroundY - pl.lightWorldY).coerceAtLeast(24f)
            val torchSlopeX = (dx / lightHeight).coerceIn(-1.65f, 1.65f)
            val originShiftWorldX = (clearanceWorld * torchSlopeX * 0.34f).coerceIn(-80f, 80f)
            val castLenWorldX = (torchSlopeX * casterHeightWorld * 0.74f * (0.75f + 0.25f * rainLenScale))
                .coerceIn(-casterHeightWorld * 1.45f, casterHeightWorld * 1.45f)
            val ptAlpha = (pl.alpha * clearanceFade * tierMul).coerceIn(0.05f, 0.72f)
            drawGroundPatchWithFallback(
                drawScope = drawScope,
                originX = footScreenX + originShiftWorldX * scale,
                originY = receiverScreenY + 1.4f * scale,
                castVecX = castLenWorldX * scale,
                castVecY = 0f,
                baseRadiusX = baseRadiusWorldX * scale,
                baseRadiusY = baseRadiusWorldY * scale,
                tipWidthScale = tipWidthScale,
                softness = pl.softness,
                softClipLeft = scratchClipScreen[0],
                softClipRight = scratchClipScreen[1],
                clipFeatherPx = 14f * scale,
                contactCoreStrength = contactCoreStrength,
                alpha = ptAlpha,
                ambientR = scratchAmbientRgb[0],
                ambientG = scratchAmbientRgb[1],
                ambientB = scratchAmbientRgb[2]
            )
        }
    }

    private fun resolveSoftGroundClip(
        world: RealmWorld,
        worldX: Float,
        receiverGroundY: Float,
        ctx: HdFrameContext,
        outScreenLeftRight: FloatArray
    ) {
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, worldX, receiverGroundY, scratchPlatformBounds)) {
            val scale = ctx.worldScale
            val feather = 14f * scale
            outScreenLeftRight[0] = (scratchPlatformBounds[0] - ctx.cameraOriginX) * scale - feather * 0.25f
            outScreenLeftRight[1] = (scratchPlatformBounds[1] - ctx.cameraOriginX) * scale + feather * 0.25f
        } else {
            outScreenLeftRight[0] = -1e5f
            outScreenLeftRight[1] = 1e5f
        }
    }

    private fun drawGroundPatchWithFallback(
        drawScope: DrawScope,
        originX: Float,
        originY: Float,
        castVecX: Float,
        castVecY: Float,
        baseRadiusX: Float,
        baseRadiusY: Float,
        tipWidthScale: Float,
        softness: Float,
        softClipLeft: Float,
        softClipRight: Float,
        clipFeatherPx: Float,
        contactCoreStrength: Float,
        alpha: Float,
        ambientR: Float,
        ambientG: Float,
        ambientB: Float
    ) {
        val bridge = agslBridge
        if (bridge != null) {
            val ok = bridge.drawGroundCastShadow(
                drawScope = drawScope,
                originX = originX,
                originY = originY,
                castVecX = castVecX,
                castVecY = castVecY,
                baseRadiusX = baseRadiusX,
                baseRadiusY = baseRadiusY,
                tipWidthScale = tipWidthScale,
                softness = softness,
                softClipLeft = softClipLeft,
                softClipRight = softClipRight,
                clipFeatherPx = clipFeatherPx,
                contactCoreStrength = contactCoreStrength,
                alpha = alpha,
                ambientR = ambientR,
                ambientG = ambientG,
                ambientB = ambientB
            )
            if (ok) return
        }

        // Fallback Canvas lembut API 29–32 memakai BlendMode.Multiply (0 kotak keras di langit/dinding!).
        val tintColor = Color(
            red = ambientR.coerceIn(0f, 1f),
            green = ambientG.coerceIn(0f, 1f),
            blue = ambientB.coerceIn(0f, 1f),
            alpha = 1f
        )
        val castAbs = abs(castVecX)
        val midX = (originX + castVecX * 0.48f).coerceIn(softClipLeft, softClipRight)
        val penW = min(baseRadiusX * (2.05f + softness * 0.4f) + castAbs * 0.95f, max(softClipRight - softClipLeft, 16f))
        val penH = baseRadiusY * (2.15f + softness * 0.70f)
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(midX - penW * 0.5f, originY - penH * 0.5f),
            size = Size(penW, penH),
            alpha = (alpha * 0.36f).coerceIn(0.02f, 0.30f),
            blendMode = BlendMode.Multiply
        )

        val midUmbraX = (originX + castVecX * 0.28f).coerceIn(softClipLeft, softClipRight)
        val umbW = min(baseRadiusX * 1.80f + castAbs * 0.58f, max(softClipRight - softClipLeft, 12f))
        val umbH = baseRadiusY * 1.70f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(midUmbraX - umbW * 0.5f, originY - umbH * 0.5f),
            size = Size(umbW, umbH),
            alpha = (alpha * 0.52f).coerceIn(0.03f, 0.42f),
            blendMode = BlendMode.Multiply
        )

        if (contactCoreStrength > 0.05f) {
            val coreX = originX.coerceIn(softClipLeft, softClipRight)
            val coreW = baseRadiusX * 1.65f
            val coreH = baseRadiusY * 1.40f
            drawScope.drawOval(
                color = tintColor,
                topLeft = Offset(coreX - coreW * 0.5f, originY - coreH * 0.5f),
                size = Size(coreW, coreH),
                alpha = (alpha * contactCoreStrength * 0.55f).coerceIn(0.03f, 0.44f),
                blendMode = BlendMode.Multiply
            )
        }
    }

    private fun resolveTierIntensityScale(tier: Int): Float = when (tier) {
        1 -> 0.86f
        2 -> 0.98f
        else -> 1.08f
    }
}
