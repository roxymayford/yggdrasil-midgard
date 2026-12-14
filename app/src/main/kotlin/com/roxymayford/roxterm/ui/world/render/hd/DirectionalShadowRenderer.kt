package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.AmbientAnimalNpc
import com.roxymayford.roxterm.ui.world.SnowmanEntity
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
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
 * Kontrak AGSL agnostik API untuk seluruh shader bayangan sinematik (API 33+):
 * 1. `DIRECTIONAL_SHADOW_AGSL`: bayangan kontak & penumbra lantai.
 * 2. `CAST_SILHOUETTE_SHADOW_AGSL`: siluet proyeksi terjangkar PCSS 5-tap (tajam di kaki, lembut di ujung).
 * 3. `SOFT_ATMOSPHERIC_SHADOW_BEAM_AGSL`: pita naungan atmosfer ber-feather lebar (bebas tepi keras).
 */
private interface DirectionalShadowShaderBridge {
    val isAvailable: Boolean

    fun drawCastShadow(
        drawScope: DrawScope,
        originScreenX: Float,
        originScreenY: Float,
        castVecScreenX: Float,
        castVecScreenY: Float,
        baseRadiusScreenX: Float,
        baseRadiusScreenY: Float,
        softness: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean

    fun drawAnchoredPcssSilhouette(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        anchorTexelX: Float,
        anchorTexelY: Float,
        footScreenX: Float,
        footScreenY: Float,
        worldScale: Float,
        facingRight: Boolean,
        skewX: Float,
        vertScale: Float,
        maxBlurTexels: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean

    fun drawSoftAtmosphericBeam(
        drawScope: DrawScope,
        topLeftScreenX: Float,
        topRightScreenX: Float,
        topScreenY: Float,
        bottomScreenY: Float,
        castShiftScreenX: Float,
        alpha: Float,
        softness: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean

    fun clearCaches()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDirectionalShadowBackend : DirectionalShadowShaderBridge {
    private val groundShader: RuntimeShader? = compile("directional_shadow", HdShaderSources.DIRECTIONAL_SHADOW_AGSL)
    private val silhouetteShader: RuntimeShader? = compile(
        "cast_silhouette_shadow",
        HdShaderSources.CAST_SILHOUETTE_SHADOW_AGSL
    )
    private val beamShader: RuntimeShader? = compile(
        "soft_atmospheric_shadow_beam",
        HdShaderSources.SOFT_ATMOSPHERIC_SHADOW_BEAM_AGSL
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linearShaderCache = IdentityHashMap<Bitmap, BitmapShader>()

    override val isAvailable: Boolean = groundShader != null

    override fun drawCastShadow(
        drawScope: DrawScope,
        originScreenX: Float,
        originScreenY: Float,
        castVecScreenX: Float,
        castVecScreenY: Float,
        baseRadiusScreenX: Float,
        baseRadiusScreenY: Float,
        softness: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean {
        val runtimeShader = groundShader ?: return false
        val endX = originScreenX + castVecScreenX
        val endY = originScreenY + castVecScreenY
        val expandX = baseRadiusScreenX * (1.85f + softness * 0.9f)
        val expandY = baseRadiusScreenY * (1.95f + softness * 0.95f)
        val left = min(originScreenX, endX) - expandX
        val right = max(originScreenX, endX) + expandX
        val top = min(originScreenY, endY) - expandY
        val bottom = max(originScreenY, endY) + expandY
        if (right <= 0f || left >= drawScope.size.width || bottom <= 0f || top >= drawScope.size.height) {
            return true
        }

        runtimeShader.setFloatUniform("iOrigin", originScreenX, originScreenY)
        runtimeShader.setFloatUniform("iCastVec", castVecScreenX, castVecScreenY)
        runtimeShader.setFloatUniform("iBaseRadii", baseRadiusScreenX, baseRadiusScreenY)
        runtimeShader.setFloatUniform("iSoftness", softness)
        runtimeShader.setFloatUniform("iAlpha", alpha)
        runtimeShader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    override fun drawAnchoredPcssSilhouette(
        drawScope: DrawScope,
        spriteBitmap: Bitmap,
        srcLeft: Int,
        srcTop: Int,
        srcW: Int,
        srcH: Int,
        anchorTexelX: Float,
        anchorTexelY: Float,
        footScreenX: Float,
        footScreenY: Float,
        worldScale: Float,
        facingRight: Boolean,
        skewX: Float,
        vertScale: Float,
        maxBlurTexels: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean {
        val shader = silhouetteShader ?: return false
        if (spriteBitmap.isRecycled || srcW <= 0 || srcH <= 0 || alpha <= 0.01f) return false

        val safeAnchorY = anchorTexelY.coerceAtLeast(8f)
        val shadowH = safeAnchorY * worldScale * vertScale
        val tipShiftX = skewX * safeAnchorY * worldScale
        val halfSpanW = max(anchorTexelX, srcW - anchorTexelX) * worldScale
        val blurPadX = (maxBlurTexels + 3f) * worldScale
        val blurPadY = (maxBlurTexels * vertScale + 3f) * worldScale

        val left = min(footScreenX - halfSpanW, footScreenX + tipShiftX - halfSpanW) - blurPadX
        val right = max(footScreenX + halfSpanW, footScreenX + tipShiftX + halfSpanW) + blurPadX
        val top = footScreenY - shadowH - blurPadY
        val bottom = footScreenY + 3.2f * worldScale
        if (right <= 0f || left >= drawScope.size.width || bottom <= 0f || top >= drawScope.size.height) {
            return true
        }

        val spriteShader = obtainLinearBitmapShader(spriteBitmap)
        shader.setInputShader("iSprite", spriteShader)
        shader.setFloatUniform("iSrcRect", srcLeft.toFloat(), srcTop.toFloat(), srcW.toFloat(), srcH.toFloat())
        shader.setFloatUniform("iAnchorTexel", anchorTexelX, anchorTexelY)
        shader.setFloatUniform("iFootScreen", footScreenX, footScreenY)
        shader.setFloatUniform("iScaleAndFlip", worldScale, if (facingRight) 1f else -1f)
        shader.setFloatUniform("iShadowParams", skewX, vertScale, maxBlurTexels, alpha)
        shader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    override fun drawSoftAtmosphericBeam(
        drawScope: DrawScope,
        topLeftScreenX: Float,
        topRightScreenX: Float,
        topScreenY: Float,
        bottomScreenY: Float,
        castShiftScreenX: Float,
        alpha: Float,
        softness: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean {
        val runtimeShader = beamShader ?: return false
        if (bottomScreenY <= topScreenY + 2f || alpha <= 0.008f) return true
        val spanW = max(topRightScreenX - topLeftScreenX, 16f)
        val expand = max(36f, spanW * (0.34f + softness * 0.24f))
        val left = min(topLeftScreenX, topLeftScreenX + castShiftScreenX) - expand
        val right = max(topRightScreenX, topRightScreenX + castShiftScreenX) + expand
        if (right <= 0f || left >= drawScope.size.width || bottomScreenY <= 0f || topScreenY >= drawScope.size.height) {
            return true
        }

        runtimeShader.setFloatUniform("iTopSpan", topLeftScreenX, topRightScreenX, topScreenY, bottomScreenY)
        runtimeShader.setFloatUniform("iCastShiftX", castShiftScreenX)
        runtimeShader.setFloatUniform("iAlpha", alpha)
        runtimeShader.setFloatUniform("iSoftness", softness)
        runtimeShader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, topScreenY, right, bottomScreenY, paint)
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
 * Perender bayangan sinematik bergaya film yang realistis, konsisten, & bebas clutter Lobby
 * (0 alokasi per frame di jalur 60 Hz):
 * 1. **Siluet Proyeksi Terjangkar PCSS (`CAST_SILHOUETTE_SHADOW_AGSL`):**
 *    - Kaki bayangan **terkunci tepat di titik pijakan** (nol siluet hantu melayang terpisah di langit!).
 *    - Miring panjang berlawanan arah cahaya (Matahari, Bulan, Sinar Surga, Obor, Hearth Bot) dengan
 *      *contact-hardening blur* 5-tap: tajam & gelap di pangkal kaki, melembut & memudar halus ke ujung.
 *    - Tetap terkunci pada permukaan lantai/platform hasil raycast saat *double jump*.
 * 2. **Naungan Atmosfer Paralel Ultra-Lembut (`SOFT_ATMOSPHERIC_SHADOW_BEAM_AGSL`):**
 *    - Pita teduh halus ber-feather lebar (24%..40% lebar platform) di bawah platform bilik melayang &
 *      kanopi Yggdrasil — 100% paralel mengikuti sinar zona (Surga selalu ke kiri mengikuti *god rays*)
 *      dan mendarat rapi sebagai bayangan lantai di bawahnya.
 * 3. **Oklusi Bayangan Pasca-Cahaya Obor (`drawPostLightShadowOcclusion`):**
 *    - Dipanggil tepat setelah `drawWorldNightAndTorchLighting` sehingga cahaya obor malam tidak lagi
 *      menghapus bayangan Devil, Naga/NPC, maupun properti di dekat obor!
 * 4. **Naungan Interior Fisik Gubuk Kayu (`drawShelterInteriorShade`):**
 *    - Naungan atap hangat/gelap ketat di dalam ruang gubuk kayu Sarang NPC.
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

    private val scratchProjection = CastShadowProjection()
    private val scratchPlatformBounds = FloatArray(2)
    private val skewMatrix = Matrix()
    private val silhouetteFilterEarth = ColorFilter.tint(Color(0xFF0A0F24))
    private val silhouetteFilterWinter = ColorFilter.tint(Color(0xFF142446))
    private val silhouetteFilterHell = ColorFilter.tint(Color(0xFF160512))
    private val silhouetteFilterHeaven = ColorFilter.tint(Color(0xFF1E2B56))

    fun clearCaches() {
        agslBridge?.clearCaches()
    }

    /**
     * Pass 1 (sebelum prop latar): bayangan arsitektural paralel (platform bilik, World Lock, kanopi Yggdrasil)
     * serta bayangan seluruh properti latar (Yggdrasil, Gubuk, Meja Makan, Dermaga, Rak, Pintu, Obor, Semak).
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

        val useAgsl = agslBridge != null
        val allowDualShadow = tier >= 2
        val drawAnchoredSilhouettes = spriteBundle != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // =========================================================================
        // A. BAYANGAN ARSITEKTURAL PARALEL (Pita Atmosfer Ultra-Lembut + Bayangan Lantai)
        // =========================================================================
        drawArchitecturalSurfaceShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            tier = tier,
            useAgsl = useAgsl,
            isWinterSnow = isWinterSnow
        )

        // =========================================================================
        // B. BAYANGAN PROPERTI & STRUKTUR DUNIA (Pohon, Gubuk, Meja, Dermaga, Rak, Pintu, Obor, Semak)
        // =========================================================================

        // 1. Pohon Raksasa Yggdrasil (bereaksi terhadap Matahari, Bulan, maupun obor Sanctuary di sampingnya!).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            entityFeetY = world.yggdrasilY,
            receiverGroundY = world.yggdrasilY,
            casterHeightWorld = 164f,
            baseRadiusWorldX = 50f,
            baseRadiusWorldY = 5.6f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.yggdrasilAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            silhouetteVertScale = 0.52f,
            silhouetteAlphaBoost = 1.20f,
            silhouetteBlurTexels = 3.6f
        )

        // 2. Gubuk Kayu Sarang NPC (bayangan lantai lebar meluas berlawanan arah Matahari/Bulan/obor).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            entityFeetY = world.nestY,
            receiverGroundY = world.nestY,
            casterHeightWorld = 96f,
            baseRadiusWorldX = 104f,
            baseRadiusWorldY = 5.4f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = true,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "back_normal",
            silhouetteElapsedMs = elapsedMs
        )

        // 3. Meja Makan Pagi (`npc_dining`).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.diningX,
            entityFeetY = world.diningY,
            receiverGroundY = world.diningY,
            casterHeightWorld = 48f,
            baseRadiusWorldX = 60f,
            baseRadiusWorldY = 4.6f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.npcDiningAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            silhouetteVertScale = 0.40f,
            silhouetteAlphaBoost = 0.90f,
            silhouetteBlurTexels = 2.6f
        )

        // 4. Dermaga Kayu Danau (`lake_dock`) & Rak Pancingan (`fishing_rack`).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.lakeDockX,
            entityFeetY = world.lakeDockY,
            receiverGroundY = world.lakeDockY,
            casterHeightWorld = 36f,
            baseRadiusWorldX = 26f,
            baseRadiusWorldY = 4.0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.lakeDockAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            silhouetteVertScale = 0.36f,
            silhouetteAlphaBoost = 0.85f,
            silhouetteBlurTexels = 2.4f
        )
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.fishingRackX,
            entityFeetY = world.fishingRackY,
            receiverGroundY = world.fishingRackY,
            casterHeightWorld = 42f,
            baseRadiusWorldX = 14f,
            baseRadiusWorldY = 3.4f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.fishingRackAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "with_rod",
            silhouetteElapsedMs = elapsedMs,
            silhouetteVertScale = 0.42f,
            silhouetteAlphaBoost = 0.85f,
            silhouetteBlurTexels = 2.2f
        )

        // 5. White Door (pusat Bumi) & seluruh Pintu Gerbang Bilik (Hell Gate / Earth Door / Pearly Gate).
        drawDoorShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            doorX = world.whiteDoorX,
            doorY = world.whiteDoorY,
            doorWidthWorld = 28f,
            doorHeightWorld = 44f,
            useAgsl = useAgsl,
            allowDualShadow = allowDualShadow,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            drawDoorShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                doorX = booth.doorX,
                doorY = booth.doorY,
                doorWidthWorld = 26f,
                doorHeightWorld = 42f,
                useAgsl = useAgsl,
                allowDualShadow = allowDualShadow,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }

        // 6. Semak & Bunga di tepi Bumi + Tiang Obor/Brazier.
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthStartX = (world.zoneBounds.hellEndTileX + 1) * tileSize + 16f
        val earthEndX = (world.zoneBounds.heavenStartTileX - 1) * tileSize + 16f
        drawSimplePropShadow(drawScope, ctx, world, earthStartX, surfaceY, 22f, 13f, 3.4f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthStartX + tileSize, surfaceY, 15f, 7.5f, 2.8f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX - tileSize, surfaceY, 15f, 7.5f, 2.8f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX, surfaceY, 22f, 13f, 3.4f, useAgsl, isSnowstormActive, isWinterSnow)

        for (i in world.torches.indices) {
            val t = world.torches[i]
            val torchGroundY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = t.x,
                feetWorldY = t.y + 8f,
                isWaterFrozen = ctx.isLakeFrozen
            )
            drawSimplePropShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = t.x,
                groundY = torchGroundY,
                heightWorld = if (t.isBrazier) 24f else 20f,
                radiusWorldX = if (t.isBrazier) 9.5f else 5.5f,
                radiusWorldY = 2.8f,
                useAgsl = useAgsl,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }
    }

    /**
     * Pass 2 (**SETELAH seluruh prop latar `yggdrasil`, dinding kayu `npc_nest_shelter`, `npc_nest`,
     * `npc_dining`, `lake_dock`, & pintu; SEBELUM karakter, NPC, & Snowman**):
     * Menjamin bayangan Devil, Naga, Kucing, Butler, Erebus, & Bot benar-benar jatuh **DI ATAS** dinding
     * kayu Gubuk, batang Pohon Yggdrasil, Meja Makan, Pintu, dan permukaan lantai — tidak pernah tertimpa
     * dinding latar di belakangnya!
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

        val useAgsl = agslBridge != null
        val allowDualShadow = tier >= 2
        val drawAnchoredSilhouettes = spriteBundle != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 7. NPC Butler Ratatoskr & Erebus (bayangan Butler mengikuti posisi & animasi live saat menyalakan obor!).
        val butlerReceiverGroundY = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = butlerWorldX,
            feetWorldY = butlerWorldY,
            isWaterFrozen = isWinterSnow
        )
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = butlerWorldX,
            entityFeetY = butlerWorldY,
            receiverGroundY = butlerReceiverGroundY,
            casterHeightWorld = 44f,
            baseRadiusWorldX = 12f,
            baseRadiusWorldY = 3.4f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = true,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.butlerAtlas else null,
            silhouetteFacingRight = butlerFacingRight,
            silhouetteAnimName = butlerAnimName,
            silhouetteElapsedMs = butlerAnimElapsedMs,
            silhouetteVertScale = 0.44f,
            silhouetteAlphaBoost = 0.96f,
            silhouetteBlurTexels = 2.6f
        )
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.erebusX,
            entityFeetY = world.erebusY,
            receiverGroundY = world.erebusY,
            casterHeightWorld = 54f,
            baseRadiusWorldX = 13f,
            baseRadiusWorldY = 3.6f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            allowPhysicalWallBoost = false,
            silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.erebusAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.erebusX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            silhouetteVertScale = 0.44f,
            silhouetteAlphaBoost = 0.96f,
            silhouetteBlurTexels = 2.8f
        )

        // 8. Hearth Bot (saat badai salju aktif — jatuh langsung ke dinding kayu Gubuk!).
        if (isSnowstormActive) {
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = world.hearthBotX,
                entityFeetY = world.hearthBotY,
                receiverGroundY = world.hearthBotY,
                casterHeightWorld = 42f,
                baseRadiusWorldX = 13f,
                baseRadiusWorldY = 3.6f,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = false,
                useArchitecturalParallelSlope = false,
                allowPhysicalWallBoost = true,
                silhouetteAtlas = if (drawAnchoredSilhouettes) spriteBundle.hearthBotAtlas else null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs,
                silhouetteVertScale = 0.42f,
                silhouetteAlphaBoost = 0.92f,
                silhouetteBlurTexels = 2.5f
            )
        }

        // 9. Seluruh Bot Agen aktif.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            val botAtlas = spriteBundle?.characterForSkin(node.assignedSkin)
            val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = node.pedestalX,
                entityFeetY = node.pedestalY,
                receiverGroundY = node.pedestalY,
                casterHeightWorld = 46f,
                baseRadiusWorldX = 13f,
                baseRadiusWorldY = 3.4f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                useArchitecturalParallelSlope = false,
                allowPhysicalWallBoost = false,
                silhouetteAtlas = if (drawAnchoredSilhouettes) botAtlas else null,
                silhouetteFacingRight = playerPose.x >= node.pedestalX,
                silhouetteAnimName = botAnim,
                silhouetteElapsedMs = elapsedMs,
                silhouetteVertScale = 0.44f,
                silhouetteAlphaBoost = 0.96f,
                silhouetteBlurTexels = 2.8f
            )
        }

        // 10. Seluruh Hewan NPC Roaming (Naga, Kucing, dll — kini jatuh di dinding kayu Gubuk & Meja Makan!).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            val npcHeight = if (isDragon) 44f else 28f
            val npcRadius = if (isDragon) 16f else 10f
            val npcAtlas = spriteBundle?.ambientAnimalAtlas(npc.spriteId)
            val inShelter = world.nestShelter.isInsideShelter(npc.x, npc.y - 6f)
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = npc.x,
                entityFeetY = npc.y,
                receiverGroundY = receiverY,
                casterHeightWorld = npcHeight,
                baseRadiusWorldX = npcRadius,
                baseRadiusWorldY = 3.2f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow || inShelter,
                useArchitecturalParallelSlope = false,
                allowPhysicalWallBoost = true,
                silhouetteAtlas = if (drawAnchoredSilhouettes) npcAtlas else null,
                silhouetteFacingRight = npc.facingRight,
                silhouetteAnimName = npc.animName,
                silhouetteElapsedMs = npc.animElapsedMs,
                silhouetteVertScale = if (isDragon) 0.46f else 0.42f,
                silhouetteAlphaBoost = 1.00f,
                silhouetteBlurTexels = if (isDragon) 3.0f else 2.2f
            )
        }

        // 11. Seluruh Snowman yang sedang dibangun maupun sudah selesai.
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active || sm.buildProgress <= 0.05f) continue
            val meltScale = (1f - sm.meltProgress).coerceIn(0f, 1f)
            val effectiveHeight = (14f + sm.buildProgress * 30f) * meltScale
            val effectiveRadius = (8f + sm.buildProgress * 6.5f) * (0.65f + 0.35f * meltScale)
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = sm.x,
                entityFeetY = sm.groundY,
                receiverGroundY = sm.groundY,
                casterHeightWorld = effectiveHeight,
                baseRadiusWorldX = effectiveRadius,
                baseRadiusWorldY = 3.8f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                useArchitecturalParallelSlope = false,
                allowPhysicalWallBoost = false,
                silhouetteAtlas = null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 12. Pemain Devil — jatuh langsung ke dinding Gubuk kayu, batang Yggdrasil, Meja Makan, Pintu, & Lantai!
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
            val inShelter = world.nestShelter.isInsideShelter(playerPose.x, playerPose.y - 8f)
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = playerPose.x,
                entityFeetY = playerPose.y,
                receiverGroundY = receiverGroundY,
                casterHeightWorld = 54f,
                baseRadiusWorldX = 14.5f,
                baseRadiusWorldY = 3.8f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow || inShelter,
                useArchitecturalParallelSlope = false,
                allowPhysicalWallBoost = true,
                silhouetteAtlas = if (drawAnchoredSilhouettes) devilAtlas else null,
                silhouetteFacingRight = playerPose.facingRight,
                silhouetteAnimName = playerPose.animName,
                silhouetteElapsedMs = playerPose.animElapsedMs,
                silhouetteVertScale = 0.48f,
                silhouetteAlphaBoost = 1.12f,
                silhouetteBlurTexels = 2.8f
            )
        }
    }

    /**
     * Pass pasca-cahaya obor (*Post-Lighting Torch Shadow Occlusion*, dipanggil tepat setelah
     * `ParallaxBackgroundRenderer.drawWorldNightAndTorchLighting`): mengukir kembali bayangan lantai
     * tegas & pita oklusi di sisi yang membelakangi obor malam/Neraka sehingga pendaran jingga obor
     * tidak menghapus bayangan Devil dan NPC di dekat obor!
     */
    fun drawPostLightShadowOcclusion(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        playerPose: WorldPlayerPose,
        animalNpcs: List<AmbientAnimalNpc>,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return

        val useAgsl = tier >= 2 && agslBridge != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 1. Devil (saat berdiri dekat obor aktif di malam hari / Neraka / dekat Hearth Bot).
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
            drawTorchCutoutGroundShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = playerPose.x,
                entityFeetY = playerPose.y,
                receiverGroundY = receiverY,
                casterHeightWorld = 54f,
                baseRadiusWorldX = 14.5f,
                baseRadiusWorldY = 3.8f,
                useAgsl = useAgsl,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }

        // 2. Hewan NPC di dekat obor aktif (mis. Naga & Kucing di Sanctuary malam hari).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            drawTorchCutoutGroundShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = npc.x,
                entityFeetY = npc.y,
                receiverGroundY = receiverY,
                casterHeightWorld = if (isDragon) 44f else 28f,
                baseRadiusWorldX = if (isDragon) 16f else 10f,
                baseRadiusWorldY = 3.2f,
                useAgsl = useAgsl,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }
    }

    private fun drawTorchCutoutGroundShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        entityFeetY: Float,
        receiverGroundY: Float,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        useAgsl: Boolean,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val zone = world.zoneBounds.zoneAtWorldX(worldX)
        if (zone == WorldZone.HEAVEN) return
        if (zone == WorldZone.EARTH && ctx.sunElev > 0.12f && !isSnowstormActive) return

        // Cari kedekatan obor aktif & menyala terdekat (hanya aktif jika obor sungguh menyorot entitas ini).
        var maxLocalProximity = 0f
        for (i in world.torches.indices) {
            val t = world.torches[i]
            val dx = worldX - t.x
            if (abs(dx) > 205f) continue
            val inten = CelestialOrbitMath.torchLightIntensity(t.zone, ctx.sunElev, isLit = ctx.isTorchLit(i))
            if (inten <= 0.12f) continue
            val dy = (receiverGroundY - 18f) - (t.y - 10f)
            val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (dist < 205f) {
                val prox = (1f - dist / 205f) * inten
                if (prox > maxLocalProximity) maxLocalProximity = prox
            }
        }
        if (isSnowstormActive) {
            val dx = worldX - world.hearthBotX
            val dy = (receiverGroundY - 18f) - (world.hearthBotY - 14f)
            val dist = sqrt((dx * dx + dy * dy).toDouble()).toFloat()
            if (dist < 220f) {
                val prox = 1f - dist / 220f
                if (prox > maxLocalProximity) maxLocalProximity = prox
            }
        }
        if (maxLocalProximity <= 0.08f) return

        val clearance = (receiverGroundY - entityFeetY).coerceAtLeast(0f)
        DirectionalShadowMath.solveProjection(
            casterX = worldX,
            casterGroundY = receiverGroundY,
            casterHeightWorld = casterHeightWorld,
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
            allowDualShadow = false,
            out = scratchProjection,
            torchLitStates = ctx.torchLitStates
        )
        if (!scratchProjection.primaryActive) return

        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        if (footScreenX < -160f * scale || footScreenX > ctx.viewportW + 160f * scale) return
        if (receiverScreenY < -48f * scale || receiverScreenY > ctx.viewportH + 48f * scale) return

        val clipLeft: Float
        val clipRight: Float
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, worldX, receiverGroundY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceAtLeast(0f)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceAtMost(ctx.viewportW)
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
        }
        if (clipRight <= clipLeft + 1f) return

        val priOriginX = footScreenX + scratchProjection.primaryOriginShiftX * scale
        val priCastX = scratchProjection.primaryCastOffsetX * scale * 1.12f
        val cutoutAlpha = (scratchProjection.primaryAlpha * maxLocalProximity * 0.72f).coerceIn(0.04f, 0.42f)

        drawScope.clipRect(
            left = clipLeft,
            top = receiverScreenY - 4.0f * scale,
            right = clipRight,
            bottom = receiverScreenY + 6.0f * scale
        ) {
            drawSingleCastPatch(
                drawScope = this,
                useAgslPenumbra = useAgsl,
                originScreenX = priOriginX,
                originScreenY = receiverScreenY + 0.6f * scale,
                castVecScreenX = priCastX,
                castVecScreenY = 0f,
                baseRadiusScreenX = baseRadiusWorldX * scale,
                baseRadiusScreenY = baseRadiusWorldY * scale,
                softness = scratchProjection.primarySoftness,
                alpha = cutoutAlpha,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }
    }

    /**
     * Menggambar naungan atap kayu sinematik secara ketat **di dalam ruang interior fisik Gubuk Sarang NPC**
     * (dipanggil tepat setelah karakter digambar dan tepat sebelum lapisan atap depan `roof_normal/roof_snow`),
     * sehingga karakter dan hewan yang berteduh benar-benar berada dalam ruang teduh bergaya film.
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

        val tierMul = when (tier) {
            1 -> 0.72f
            2 -> 0.90f
            else -> 1.0f
        }
        val topAlpha = (if (isSnowstormActive) 0.24f else 0.34f) * tierMul
        val midAlpha = (if (isSnowstormActive) 0.08f else 0.14f) * tierMul
        val shadeColor = if (isWinterSnow) Color(0xFF0E1830) else Color(0xFF090C1C)
        val widthPx = rightPx - leftPx
        val heightPx = bottomPx - topPx

        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx),
            size = Size(widthPx, heightPx * 0.22f),
            alpha = topAlpha
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.22f),
            size = Size(widthPx, heightPx * 0.26f),
            alpha = (topAlpha * 0.60f).coerceIn(0f, 0.30f)
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.48f),
            size = Size(widthPx, heightPx * 0.28f),
            alpha = midAlpha
        )
        drawScope.drawRect(
            color = shadeColor,
            topLeft = Offset(leftPx, topPx + heightPx * 0.76f),
            size = Size(widthPx, heightPx * 0.24f),
            alpha = (midAlpha * 0.38f).coerceIn(0f, 0.10f)
        )
    }

    /**
     * Menggambar bayangan arsitektural paralel (100% selaras arah cahaya zona):
     * 1. **Kanopi Pohon Yggdrasil:** bayangan tajuk lembut di lantai + pita teduh ultra-halus (EXTREME/MAX).
     * 2. **Blok World Lock:** AO kontak tipis tepat di bawah blok (tanpa tirai besar agar Lobby tetap rapi).
     * 3. **Platform Bilik Melayang (`LOWER_BOOTH_ROW` & `UPPER_BOOTH_ROW`):**
     *    - AO kontak tepat di bawah pelat platform + pita atmosfer ber-feather lebar (24%..40%, 100% paralel!)
     *    - Bayangan proyeksi nyata mendarat di **permukaan lantai bawah** (`GROUND_SURFACE_ROW`).
     */
    private fun drawArchitecturalSurfaceShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tier: Int,
        useAgsl: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val surfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val surfaceScreenY = (surfaceWorldY - ctx.cameraOriginY) * scale
        val tierMul = when (tier) {
            1 -> 0.70f
            2 -> 0.90f
            else -> 1.0f
        }

        // 1. Bayangan tajuk kanopi Pohon Yggdrasil di padang Bumi.
        val yggScreenX = (world.yggdrasilX - ctx.cameraOriginX) * scale
        if (yggScreenX > -240f * scale && yggScreenX < ctx.viewportW + 240f * scale) {
            DirectionalShadowMath.solveArchitecturalProjection(
                zone = WorldZone.EARTH,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                out = scratchProjection
            )
            val canopyShiftPx = (scratchProjection.primarySlopeX * 78f).coerceIn(-118f, 118f) * scale
            val yggGroundScreenY = (world.yggdrasilY - ctx.cameraOriginY) * scale

            // Pita atmosfer amat lembut di bawah tajuk kanopi Yggdrasil (EXTREME & MAX).
            val beamBridge = if (useAgsl) agslBridge else null
            beamBridge?.drawSoftAtmosphericBeam(
                drawScope = drawScope,
                topLeftScreenX = yggScreenX - 64f * scale,
                topRightScreenX = yggScreenX + 64f * scale,
                topScreenY = (world.yggdrasilY - 154f - ctx.cameraOriginY) * scale,
                bottomScreenY = yggGroundScreenY + 1f * scale,
                castShiftScreenX = canopyShiftPx,
                alpha = (0.14f * tierMul).coerceIn(0.04f, 0.16f),
                softness = 0.72f,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )

            drawScope.clipRect(
                left = 0f,
                top = yggGroundScreenY - 3.5f * scale,
                right = ctx.viewportW,
                bottom = yggGroundScreenY + 6.0f * scale
            ) {
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = useAgsl,
                    originScreenX = yggScreenX + canopyShiftPx * 0.42f,
                    originScreenY = yggGroundScreenY + 0.8f * scale,
                    castVecScreenX = canopyShiftPx * 0.78f,
                    castVecScreenY = 0f,
                    baseRadiusScreenX = 68f * scale,
                    baseRadiusScreenY = 5.4f * scale,
                    softness = (scratchProjection.primarySoftness + 0.22f).coerceIn(0.30f, 0.82f),
                    alpha = (scratchProjection.primaryAlpha * 0.85f * tierMul).coerceIn(0.08f, 0.40f),
                    tintR = scratchProjection.primaryTintR,
                    tintG = scratchProjection.primaryTintG,
                    tintB = scratchProjection.primaryTintB
                )
            }
        }

        // 2. AO kontak tipis di bawah blok World Lock melayang (rapi & bersih, nol tirai besar di Lobby).
        val wlScreenX = (world.whiteDoorX - ctx.cameraOriginX) * scale
        if (wlScreenX > -64f * scale && wlScreenX < ctx.viewportW + 64f * scale) {
            DirectionalShadowMath.solveArchitecturalProjection(
                zone = WorldZone.EARTH,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                out = scratchProjection
            )
            val tint = Color(
                scratchProjection.primaryTintR.coerceIn(0f, 1f),
                scratchProjection.primaryTintG.coerceIn(0f, 1f),
                scratchProjection.primaryTintB.coerceIn(0f, 1f),
                1f
            )
            val wlBottomY = (RealmLayout.GROUND_SURFACE_ROW - 1) * RealmLayout.TILE_SIZE.toFloat()
            val wlBottomPx = (wlBottomY - ctx.cameraOriginY) * scale
            val halfBlockPx = 15.5f * scale
            val aoHeightPx = 8.0f * scale
            val wlAoAlpha = (0.30f * tierMul).coerceIn(0.06f, 0.32f)
            drawScope.drawRect(
                color = tint,
                topLeft = Offset(wlScreenX - halfBlockPx, wlBottomPx),
                size = Size(halfBlockPx * 2f, aoHeightPx * 0.36f),
                alpha = wlAoAlpha
            )
            drawScope.drawRect(
                color = tint,
                topLeft = Offset(wlScreenX - halfBlockPx, wlBottomPx + aoHeightPx * 0.36f),
                size = Size(halfBlockPx * 2f, aoHeightPx * 0.34f),
                alpha = wlAoAlpha * 0.52f
            )
            drawScope.drawRect(
                color = tint,
                topLeft = Offset(wlScreenX - halfBlockPx, wlBottomPx + aoHeightPx * 0.70f),
                size = Size(halfBlockPx * 2f, aoHeightPx * 0.30f),
                alpha = wlAoAlpha * 0.20f
            )
        }

        // 3. Seluruh Platform Bilik Melayang: pita atmosfer ultra-lembut paralel + AO pelat + bayangan lantai!
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= surfaceWorldY - 12f) continue

            val boothCenterPx = (booth.x - ctx.cameraOriginX) * scale
            val halfWPx = boothHalfW * scale
            if (boothCenterPx < -halfWPx * 2.8f || boothCenterPx > ctx.viewportW + halfWPx * 2.8f) {
                continue
            }

            DirectionalShadowMath.solveArchitecturalProjection(
                zone = booth.zone,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                out = scratchProjection
            )
            val tint = Color(
                scratchProjection.primaryTintR.coerceIn(0f, 1f),
                scratchProjection.primaryTintG.coerceIn(0f, 1f),
                scratchProjection.primaryTintB.coerceIn(0f, 1f),
                1f
            )

            val dropH = (surfaceWorldY - booth.y).coerceAtLeast(24f)
            val castShiftWorldX = (scratchProjection.primarySlopeX * dropH * 0.68f).coerceIn(-128f, 128f)
            val slabUndersidePx = (booth.y + 7.5f - ctx.cameraOriginY) * scale

            // 3a. Pita naungan atmosfer ultra-lembut (ber-feather lebar 24%..40%, 100% paralel sinar zona).
            val boothBeamBridge = if (useAgsl) agslBridge else null
            if (boothBeamBridge != null && surfaceScreenY > slabUndersidePx + 4f) {
                val beamAlpha = when (booth.zone) {
                    WorldZone.HEAVEN -> 0.14f
                    WorldZone.HELL -> 0.17f
                    WorldZone.EARTH -> 0.13f
                } * tierMul
                boothBeamBridge.drawSoftAtmosphericBeam(
                    drawScope = drawScope,
                    topLeftScreenX = boothCenterPx - halfWPx + 6f * scale,
                    topRightScreenX = boothCenterPx + halfWPx - 6f * scale,
                    topScreenY = slabUndersidePx,
                    bottomScreenY = surfaceScreenY + 1f * scale,
                    castShiftScreenX = castShiftWorldX * scale,
                    alpha = beamAlpha.coerceIn(0.04f, 0.19f),
                    softness = 0.62f,
                    tintR = scratchProjection.primaryTintR,
                    tintG = scratchProjection.primaryTintG,
                    tintB = scratchProjection.primaryTintB
                )
            }

            // 3b. AO kontak tipis tepat di bawah pelat platform (memberi bobot 3D yang tegas).
            val undersideFadePx = 7.5f * scale
            if (slabUndersidePx + undersideFadePx > 0f && slabUndersidePx < ctx.viewportH) {
                val slabLeft = boothCenterPx - halfWPx + 2f * scale
                val slabW = (halfWPx * 2f - 4f * scale).coerceAtLeast(2f)
                val slabAlpha = (0.26f * tierMul).coerceIn(0.06f, 0.28f)
                drawScope.drawRect(
                    color = tint,
                    topLeft = Offset(slabLeft, slabUndersidePx),
                    size = Size(slabW, undersideFadePx * 0.35f),
                    alpha = slabAlpha
                )
                drawScope.drawRect(
                    color = tint,
                    topLeft = Offset(slabLeft, slabUndersidePx + undersideFadePx * 0.35f),
                    size = Size(slabW, undersideFadePx * 0.35f),
                    alpha = slabAlpha * 0.50f
                )
                drawScope.drawRect(
                    color = tint,
                    topLeft = Offset(slabLeft, slabUndersidePx + undersideFadePx * 0.70f),
                    size = Size(slabW, undersideFadePx * 0.30f),
                    alpha = slabAlpha * 0.18f
                )
            }

            // 3c. Bayangan proyeksi nyata platform mendarat pada lantai dasar (bergeser paralel!).
            val projectedCenterPx = (booth.x + castShiftWorldX - ctx.cameraOriginX) * scale
            val dropFade = (1f - (dropH / 260f).coerceIn(0f, 0.42f))
            val groundShadowAlpha = (scratchProjection.primaryAlpha * 0.88f * dropFade * tierMul)
                .coerceIn(0.08f, 0.38f)

            if (surfaceScreenY > -16f * scale && surfaceScreenY < ctx.viewportH + 16f * scale) {
                drawScope.clipRect(
                    left = 0f,
                    top = surfaceScreenY - 2.5f * scale,
                    right = ctx.viewportW,
                    bottom = surfaceScreenY + 5.5f * scale
                ) {
                    drawSingleCastPatch(
                        drawScope = this,
                        useAgslPenumbra = useAgsl,
                        originScreenX = projectedCenterPx,
                        originScreenY = surfaceScreenY + 0.8f * scale,
                        castVecScreenX = scratchProjection.primarySlopeX * 10f * scale,
                        castVecScreenY = 0f,
                        baseRadiusScreenX = (boothHalfW * 0.88f) * scale,
                        baseRadiusScreenY = 4.8f * scale,
                        softness = (scratchProjection.primarySoftness + 0.20f).coerceIn(0.30f, 0.80f),
                        alpha = groundShadowAlpha,
                        tintR = scratchProjection.primaryTintR,
                        tintG = scratchProjection.primaryTintG,
                        tintB = scratchProjection.primaryTintB
                    )
                }
            }
        }
    }

    private fun drawDoorShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        doorX: Float,
        doorY: Float,
        doorWidthWorld: Float,
        doorHeightWorld: Float,
        useAgsl: Boolean,
        allowDualShadow: Boolean,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val sx = (doorX - ctx.cameraOriginX) * scale
        val sy = (doorY - ctx.cameraOriginY) * scale
        if (sx < -140f * scale || sx > ctx.viewportW + 140f * scale) return
        if (sy < -80f * scale || sy > ctx.viewportH + 80f * scale) return

        val zone = world.zoneBounds.zoneAtWorldX(doorX)
        DirectionalShadowMath.solveProjection(
            casterX = doorX,
            casterGroundY = doorY,
            casterHeightWorld = doorHeightWorld,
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
            allowDualShadow = allowDualShadow,
            out = scratchProjection,
            torchLitStates = ctx.torchLitStates
        )
        if (!scratchProjection.primaryActive) return

        val clipLeft: Float
        val clipRight: Float
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, doorX, doorY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceAtLeast(0f)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceAtMost(ctx.viewportW)
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
        }
        if (clipRight <= clipLeft + 1f) return

        val rxPx = doorWidthWorld * 0.52f * scale
        val ryPx = 3.6f * scale

        // 1. Bayangan lantai terarah di kaki pintu (di-clip ketat pada bidang pijakan & tepi platform).
        drawScope.clipRect(
            left = clipLeft,
            top = sy - 3.2f * scale,
            right = clipRight,
            bottom = sy + 5.2f * scale
        ) {
            if (scratchProjection.secondaryActive) {
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = useAgsl,
                    originScreenX = sx,
                    originScreenY = sy + 0.5f * scale,
                    castVecScreenX = scratchProjection.secondaryCastOffsetX * scale,
                    castVecScreenY = 0f,
                    baseRadiusScreenX = rxPx * 0.90f,
                    baseRadiusScreenY = ryPx * 0.90f,
                    softness = scratchProjection.secondarySoftness,
                    alpha = scratchProjection.secondaryAlpha,
                    tintR = scratchProjection.primaryTintR,
                    tintG = scratchProjection.primaryTintG,
                    tintB = scratchProjection.primaryTintB
                )
            }
            drawSingleCastPatch(
                drawScope = this,
                useAgslPenumbra = useAgsl,
                originScreenX = sx,
                originScreenY = sy + 0.5f * scale,
                castVecScreenX = scratchProjection.primaryCastOffsetX * scale,
                castVecScreenY = 0f,
                baseRadiusScreenX = rxPx,
                baseRadiusScreenY = ryPx,
                softness = scratchProjection.primarySoftness,
                alpha = scratchProjection.primaryAlpha,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }

        // 2. Bayangan terjangkar lembut di belakang pangkal pintu (3 pita halus memudar, nol kotak keras!).
        val doorSkew = scratchProjection.primarySlopeX.coerceIn(-1.45f, 1.45f)
        if (abs(doorSkew) > 0.14f) {
            val tint = Color(
                scratchProjection.primaryTintR.coerceIn(0f, 1f),
                scratchProjection.primaryTintG.coerceIn(0f, 1f),
                scratchProjection.primaryTintB.coerceIn(0f, 1f),
                1f
            )
            val baseAlpha = (scratchProjection.primaryAlpha * 0.42f).coerceIn(0.04f, 0.22f)
            val shadowH = doorHeightWorld * 0.34f * scale
            val halfW = doorWidthWorld * 0.46f * scale
            drawScope.clipRect(
                left = clipLeft,
                top = sy - shadowH - 4f * scale,
                right = clipRight,
                bottom = sy + 2f * scale
            ) {
                for (band in 0..2) {
                    val frac = (band + 0.5f) / 3f
                    val bandH = shadowH / 3f
                    val bandTop = sy - (band + 1) * bandH
                    val shiftX = doorSkew * frac * doorHeightWorld * 0.42f * scale
                    val expandW = frac * 5f * scale
                    val bandAlpha = baseAlpha * (1f - frac * 0.72f)
                    drawOval(
                        color = tint,
                        topLeft = Offset(sx + shiftX - halfW - expandW, bandTop),
                        size = Size((halfW + expandW) * 2f, bandH * 1.45f),
                        alpha = bandAlpha
                    )
                }
            }
        }
    }

    private fun drawSimplePropShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        groundY: Float,
        heightWorld: Float,
        radiusWorldX: Float,
        radiusWorldY: Float,
        useAgsl: Boolean,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val sx = (worldX - ctx.cameraOriginX) * scale
        val sy = (groundY - ctx.cameraOriginY) * scale
        if (sx < -96f * scale || sx > ctx.viewportW + 96f * scale) return
        if (sy < -64f * scale || sy > ctx.viewportH + 64f * scale) return

        val zone = world.zoneBounds.zoneAtWorldX(worldX)
        DirectionalShadowMath.solveProjection(
            casterX = worldX,
            casterGroundY = groundY,
            casterHeightWorld = heightWorld,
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
            allowDualShadow = false,
            out = scratchProjection,
            torchLitStates = ctx.torchLitStates
        )
        if (!scratchProjection.primaryActive) return

        val clipLeft: Float
        val clipRight: Float
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, worldX, groundY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceAtLeast(0f)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceAtMost(ctx.viewportW)
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
        }
        if (clipRight <= clipLeft + 1f) return

        drawScope.clipRect(
            left = clipLeft,
            top = sy - 3.0f * scale,
            right = clipRight,
            bottom = sy + 5.0f * scale
        ) {
            drawSingleCastPatch(
                drawScope = this,
                useAgslPenumbra = useAgsl,
                originScreenX = sx,
                originScreenY = sy + 0.5f * scale,
                castVecScreenX = scratchProjection.primaryCastOffsetX * scale,
                castVecScreenY = 0f,
                baseRadiusScreenX = radiusWorldX * scale,
                baseRadiusScreenY = radiusWorldY * scale,
                softness = scratchProjection.primarySoftness,
                alpha = (scratchProjection.primaryAlpha * 0.85f).coerceIn(0.04f, 0.44f),
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }
    }

    private fun drawEntityShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        entityFeetY: Float,
        receiverGroundY: Float,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        useAgslPenumbra: Boolean,
        allowDualShadow: Boolean,
        useArchitecturalParallelSlope: Boolean,
        allowPhysicalWallBoost: Boolean,
        silhouetteAtlas: LoadedCharacterAtlas?,
        silhouetteFacingRight: Boolean,
        silhouetteAnimName: String,
        silhouetteElapsedMs: Long,
        silhouetteVertScale: Float = 0.42f,
        silhouetteAlphaBoost: Float = 0.92f,
        silhouetteBlurTexels: Float = 2.8f
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 2.1f + baseRadiusWorldX * 2.2f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -96f * scale || receiverScreenY > ctx.viewportH + 96f * scale) return

        val clearance = (receiverGroundY - entityFeetY).coerceAtLeast(0f)
        val entityZone = world.zoneBounds.zoneAtWorldX(worldX)

        if (useArchitecturalParallelSlope) {
            DirectionalShadowMath.solveArchitecturalProjection(
                zone = entityZone,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                out = scratchProjection
            )
            scratchProjection.primaryCastOffsetX = (
                scratchProjection.primarySlopeX * casterHeightWorld * 0.72f
                ).coerceIn(-casterHeightWorld * 1.35f, casterHeightWorld * 1.35f)
        } else {
            DirectionalShadowMath.solveProjection(
                casterX = worldX,
                casterGroundY = receiverGroundY,
                casterHeightWorld = casterHeightWorld,
                groundClearanceWorld = clearance,
                zone = entityZone,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                rainIntensity = ctx.weatherRainIntensity,
                isWinterSnow = isWinterSnow,
                torches = world.torches,
                hearthLightActive = isSnowstormActive,
                hearthLightX = world.hearthBotX,
                hearthLightY = world.hearthBotY,
                allowDualShadow = allowDualShadow,
                out = scratchProjection
            )
        }
        if (!scratchProjection.primaryActive) return

        val clipLeft: Float
        val clipRight: Float
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, worldX, receiverGroundY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceAtLeast(0f)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceAtMost(ctx.viewportW)
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
        }
        if (clipRight <= clipLeft + 1f) return

        val rxPx = baseRadiusWorldX * scale
        val ryPx = baseRadiusWorldY * scale
        val priOriginX = footScreenX + scratchProjection.primaryOriginShiftX * scale
        val priCastX = scratchProjection.primaryCastOffsetX * scale
        val priCastY = scratchProjection.primaryCastOffsetY * scale

        // =========================================================================
        // 1. SILUET PROYEKSI TERJANGKAR PCSS (Kaki terkunci di `receiverScreenY`!)
        //    - Di dalam Gubuk kayu fisik: meninggi penuh (`0.90x`) & ter-clip ketat ke dinding papan kayu!
        //    - Di depan batang Pohon Yggdrasil: memanjat ke kulit kayu Yggdrasil (`0.68x`)!
        //    - Di ruang terbuka: miring anggun (`0.42..0.52x`) tanpa bocor ke blok tanah bawah!
        // =========================================================================
        if (silhouetteAtlas != null && clearance < 140f) {
            val shelter = world.nestShelter
            val onShelterWall = allowPhysicalWallBoost && shelter.isInsideShelter(worldX, entityFeetY - 8f)
            val onYggdrasilBark = allowPhysicalWallBoost &&
                !onShelterWall &&
                abs(worldX - world.yggdrasilX) <= 78f &&
                receiverGroundY >= world.yggdrasilY - 8f

            val effectiveVertScale = when {
                onShelterWall -> maxOf(silhouetteVertScale, 0.90f)
                onYggdrasilBark -> maxOf(silhouetteVertScale, 0.68f)
                else -> silhouetteVertScale
            }
            val wallContrastMul = when {
                onShelterWall -> 1.38f
                onYggdrasilBark -> 1.22f
                else -> 1.0f
            }
            val silClipLeft = if (onShelterWall) {
                maxOf(clipLeft, (shelter.leftWallX + 4f - ctx.cameraOriginX) * scale)
            } else {
                clipLeft
            }
            val silClipRight = if (onShelterWall) {
                minOf(clipRight, (shelter.rightWallX - 4f - ctx.cameraOriginX) * scale)
            } else {
                clipRight
            }
            val silClipTop = if (onShelterWall) {
                ((shelter.roofEavesY - ctx.cameraOriginY) * scale).coerceAtLeast(0f)
            } else {
                0f
            }

            val airFade = exp((-clearance / 108f).toDouble()).toFloat().coerceIn(0f, 1f)
            val silSkew = (scratchProjection.primarySlopeX * if (onShelterWall) 0.72f else 0.92f)
                .coerceIn(-1.55f, 1.55f)
            val silAlpha = (scratchProjection.primaryAlpha * 1.24f * silhouetteAlphaBoost * wallContrastMul * airFade)
                .coerceIn(0.06f, 0.68f)
            val dynamicBlur = silhouetteBlurTexels + (clearance / 64f) * 2.4f +
                scratchProjection.primarySoftness * 1.5f
            val silFilter = resolveSilhouetteFilter(entityZone, isWinterSnow)

            if (silClipRight > silClipLeft + 1f) {
                drawScope.clipRect(
                    left = silClipLeft,
                    top = silClipTop,
                    right = silClipRight,
                    bottom = receiverScreenY + 3.5f * scale
                ) {
                    // Siluet sekunder lembut (dual-light) — amat dramatis saat diapit 2 obor di dinding Gubuk!
                    if (scratchProjection.secondaryActive) {
                        val secOriginX = footScreenX + scratchProjection.secondaryOriginShiftX * scale
                        val secSkew = (scratchProjection.secondarySkewX * if (onShelterWall) 1.15f else 1.45f)
                            .coerceIn(-1.45f, 1.45f)
                        val secSilAlpha = (scratchProjection.secondaryAlpha * 1.15f * wallContrastMul * airFade)
                            .coerceIn(0.05f, 0.44f)
                        drawAnchoredSilhouette(
                            drawScope = this,
                            useAgsl = useAgslPenumbra,
                            loaded = silhouetteAtlas,
                            footScreenX = secOriginX,
                            footScreenY = receiverScreenY + 0.5f * scale,
                            scale = scale,
                            facingRight = silhouetteFacingRight,
                            animName = silhouetteAnimName,
                            animElapsedMs = silhouetteElapsedMs,
                            skewX = secSkew,
                            vertScale = effectiveVertScale * 0.94f,
                            maxBlurTexels = dynamicBlur + 1.2f,
                            alpha = secSilAlpha,
                            tintR = scratchProjection.primaryTintR,
                            tintG = scratchProjection.primaryTintG,
                            tintB = scratchProjection.primaryTintB,
                            fallbackColorFilter = silFilter
                        )
                    }

                    // Siluet primer terjangkar PCSS (tajam di kaki, lembut memudar ke ujung).
                    drawAnchoredSilhouette(
                        drawScope = this,
                        useAgsl = useAgslPenumbra,
                        loaded = silhouetteAtlas,
                        footScreenX = priOriginX,
                        footScreenY = receiverScreenY + 0.5f * scale,
                        scale = scale,
                        facingRight = silhouetteFacingRight,
                        animName = silhouetteAnimName,
                        animElapsedMs = silhouetteElapsedMs,
                        skewX = silSkew,
                        vertScale = effectiveVertScale,
                        maxBlurTexels = dynamicBlur,
                        alpha = silAlpha,
                        tintR = scratchProjection.primaryTintR,
                        tintG = scratchProjection.primaryTintG,
                        tintB = scratchProjection.primaryTintB,
                        fallbackColorFilter = silFilter
                    )
                }
            }
        }

        // =========================================================================
        // 2. BAYANGAN KONTAK & PENUMBRA LANTAI (Di-clip ketat di bidang pijakan atas!)
        // =========================================================================
        drawScope.clipRect(
            left = clipLeft,
            top = receiverScreenY - 3.5f * scale,
            right = clipRight,
            bottom = receiverScreenY + 5.5f * scale
        ) {
            if (scratchProjection.secondaryActive) {
                val secOriginX = footScreenX + scratchProjection.secondaryOriginShiftX * scale
                val secCastX = scratchProjection.secondaryCastOffsetX * scale
                val secCastY = scratchProjection.secondaryCastOffsetY * scale
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = useAgslPenumbra,
                    originScreenX = secOriginX,
                    originScreenY = receiverScreenY + 0.6f * scale,
                    castVecScreenX = secCastX,
                    castVecScreenY = secCastY,
                    baseRadiusScreenX = rxPx * 0.90f,
                    baseRadiusScreenY = ryPx * 0.90f,
                    softness = scratchProjection.secondarySoftness,
                    alpha = scratchProjection.secondaryAlpha,
                    tintR = scratchProjection.primaryTintR,
                    tintG = scratchProjection.primaryTintG,
                    tintB = scratchProjection.primaryTintB
                )
            }

            drawSingleCastPatch(
                drawScope = this,
                useAgslPenumbra = useAgslPenumbra,
                originScreenX = priOriginX,
                originScreenY = receiverScreenY + 0.6f * scale,
                castVecScreenX = priCastX,
                castVecScreenY = priCastY,
                baseRadiusScreenX = rxPx,
                baseRadiusScreenY = ryPx,
                softness = scratchProjection.primarySoftness,
                alpha = (scratchProjection.primaryAlpha * 1.08f).coerceIn(0.05f, 0.60f),
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }
    }

    private fun drawAnchoredSilhouette(
        drawScope: DrawScope,
        useAgsl: Boolean,
        loaded: LoadedCharacterAtlas,
        footScreenX: Float,
        footScreenY: Float,
        scale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        skewX: Float,
        vertScale: Float,
        maxBlurTexels: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        fallbackColorFilter: ColorFilter
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns
        val srcLeft = col * atlas.frameWidth
        val srcTop = row * atlas.frameHeight

        val bridge = if (useAgsl) agslBridge else null
        if (bridge != null) {
            val ok = bridge.drawAnchoredPcssSilhouette(
                drawScope = drawScope,
                spriteBitmap = loaded.bodySheet.asAndroidBitmap(),
                srcLeft = srcLeft,
                srcTop = srcTop,
                srcW = atlas.frameWidth,
                srcH = atlas.frameHeight,
                anchorTexelX = atlas.anchor.x.toFloat(),
                anchorTexelY = atlas.anchor.y.toFloat(),
                footScreenX = footScreenX,
                footScreenY = footScreenY,
                worldScale = scale,
                facingRight = facingRight,
                skewX = skewX,
                vertScale = vertScale,
                maxBlurTexels = maxBlurTexels,
                alpha = alpha,
                tintR = tintR,
                tintG = tintG,
                tintB = tintB
            )
            if (ok) return
        }

        // Fallback Canvas 2-lapis lembut untuk ULTRA & API 29-32 (tetap terjangkar presisi di kaki!).
        val dstW = (atlas.frameWidth * scale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * scale).roundToInt().coerceAtLeast(1)
        val localLeft = -(atlas.anchor.x * scale).roundToInt()
        val localTop = -(atlas.anchor.y * scale).roundToInt()
        val flip = if (facingRight) 1f else -1f

        // Lapis penumbra luar lembut sedikit tergeser.
        skewMatrix.reset()
        val m = skewMatrix.values
        m[0] = flip
        m[1] = 0f
        m[4] = -skewX * 1.06f
        m[5] = vertScale * 1.04f
        m[12] = footScreenX
        m[13] = footScreenY
        drawScope.withTransform({
            transform(skewMatrix)
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(srcLeft, srcTop),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(localLeft, localTop),
                dstSize = IntSize(dstW, dstH),
                alpha = (alpha * 0.34f).coerceIn(0.02f, 0.22f),
                colorFilter = fallbackColorFilter,
                filterQuality = FilterQuality.Low
            )
        }

        // Lapis inti terjangkar tepat di kaki.
        skewMatrix.reset()
        m[0] = flip
        m[1] = 0f
        m[4] = -skewX
        m[5] = vertScale
        m[12] = footScreenX
        m[13] = footScreenY
        drawScope.withTransform({
            transform(skewMatrix)
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(srcLeft, srcTop),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(localLeft, localTop),
                dstSize = IntSize(dstW, dstH),
                alpha = (alpha * 0.56f).coerceIn(0.03f, 0.32f),
                colorFilter = fallbackColorFilter,
                filterQuality = FilterQuality.Low
            )
        }
    }

    private fun resolveSilhouetteFilter(zone: WorldZone, isWinterSnow: Boolean): ColorFilter = when {
        isWinterSnow && zone == WorldZone.EARTH -> silhouetteFilterWinter
        zone == WorldZone.HELL -> silhouetteFilterHell
        zone == WorldZone.HEAVEN -> silhouetteFilterHeaven
        else -> silhouetteFilterEarth
    }

    private fun drawSingleCastPatch(
        drawScope: DrawScope,
        useAgslPenumbra: Boolean,
        originScreenX: Float,
        originScreenY: Float,
        castVecScreenX: Float,
        castVecScreenY: Float,
        baseRadiusScreenX: Float,
        baseRadiusScreenY: Float,
        softness: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ) {
        val bridge = if (useAgslPenumbra) agslBridge else null
        if (bridge != null) {
            val ok = bridge.drawCastShadow(
                drawScope = drawScope,
                originScreenX = originScreenX,
                originScreenY = originScreenY,
                castVecScreenX = castVecScreenX,
                castVecScreenY = castVecScreenY,
                baseRadiusScreenX = baseRadiusScreenX,
                baseRadiusScreenY = baseRadiusScreenY,
                softness = softness,
                alpha = alpha,
                tintR = tintR,
                tintG = tintG,
                tintB = tintB
            )
            if (ok) return
        }

        val tintColor = Color(
            red = tintR.coerceIn(0f, 1f),
            green = tintG.coerceIn(0f, 1f),
            blue = tintB.coerceIn(0f, 1f),
            alpha = 1f
        )
        val castAbs = abs(castVecScreenX)
        val midX = originScreenX + castVecScreenX * 0.50f
        val penumbraW = baseRadiusScreenX * 2.15f + castAbs * (1.05f + softness * 0.35f)
        val penumbraH = baseRadiusScreenY * (2.25f + softness * 0.80f)
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(midX - penumbraW * 0.5f, originScreenY - penumbraH * 0.42f),
            size = Size(penumbraW, penumbraH),
            alpha = (alpha * 0.42f).coerceIn(0.02f, 0.26f)
        )

        val umbraX = originScreenX + castVecScreenX * 0.36f
        val umbraW = baseRadiusScreenX * 1.85f + castAbs * 0.72f
        val umbraH = baseRadiusScreenY * 1.65f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(umbraX - umbraW * 0.5f, originScreenY - umbraH * 0.44f),
            size = Size(umbraW, umbraH),
            alpha = (alpha * 0.68f).coerceIn(0.04f, 0.38f)
        )

        val coreW = baseRadiusScreenX * 1.60f
        val coreH = baseRadiusScreenY * 1.35f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(originScreenX - coreW * 0.5f, originScreenY - coreH * 0.45f),
            size = Size(coreW, coreH),
            alpha = (alpha * 0.58f).coerceIn(0.04f, 0.36f)
        )
    }
}
