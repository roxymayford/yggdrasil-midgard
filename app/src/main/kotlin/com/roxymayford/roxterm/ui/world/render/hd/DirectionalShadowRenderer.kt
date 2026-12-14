package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Kontrak AGSL agnostik API untuk menggambar bayangan lantai penumbra lembut & berkas bayangan
 * volumetrik diagonal bergaya film (API 33+) tanpa memicu pelanggaran Android Lint `NewApi`.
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

    fun drawVolumetricShadowShaft(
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
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDirectionalShadowBackend : DirectionalShadowShaderBridge {
    private val groundShader: RuntimeShader? = compile("directional_shadow", HdShaderSources.DIRECTIONAL_SHADOW_AGSL)
    private val shaftShader: RuntimeShader? = compile("volumetric_shadow_shaft", HdShaderSources.VOLUMETRIC_SHADOW_SHAFT_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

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

    override fun drawVolumetricShadowShaft(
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
        val runtimeShader = shaftShader ?: return false
        if (bottomScreenY <= topScreenY + 2f || alpha <= 0.008f) return true
        val expand = 32f + softness * 44f
        val left = min(topLeftScreenX, topLeftScreenX + castShiftScreenX) - expand
        val right = max(topRightScreenX, topRightScreenX + castShiftScreenX) + expand
        if (right <= 0f || left >= drawScope.size.width || bottomScreenY <= 0f || topScreenY >= drawScope.size.height) {
            return true
        }

        runtimeShader.setFloatUniform("iTopSpan", topLeftScreenX, topRightScreenX, topScreenY, bottomScreenY)
        runtimeShader.setFloatUniform("iCastShift", castShiftScreenX, 0f)
        runtimeShader.setFloatUniform("iBottomY", bottomScreenY)
        runtimeShader.setFloatUniform("iAlpha", alpha)
        runtimeShader.setFloatUniform("iSoftness", softness)
        runtimeShader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = runtimeShader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, topScreenY, right, bottomScreenY, paint)
        return true
    }

    private fun compile(name: String, source: String): RuntimeShader? = try {
        RuntimeShader(source)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi AGSL shader '$name', fallback ke Canvas", error)
        null
    }

    companion object {
        private const val TAG = "AgslDirectionalShadow"
    }
}

/**
 * Perender bayangan sinematik bergaya film (nol alokasi di jalur 60 Hz) yang bekerja di **seluruh dimensi
 * ruang 2.5D** — bukan hanya di lantai:
 * 1. **Berkas Bayangan Volumetrik Diagonal (`VOLUMETRIC_SHADOW_SHAFT_AGSL`):** pita bayangan atmosfer
 *    miring di belakang kanopi Pohon Yggdrasil, atap Gubuk kayu, blok World Lock melayang, & bawah platform bilik.
 * 2. **Bayangan Dinding / Backdrop 2.5D:** proyeksi siluet lembut berlawanan cahaya di belakang Devil,
 *    Bot, NPC, Pohon, Gubuk, Meja Makan, Dermaga, & Pintu (ikut membesar dramatis saat melintas dekat obor!).
 * 3. **Bayangan Lantai & Platform Hasil Raycast (`raycastReceiverGroundY`):** selalu menempel pada lantai/platform
 *    nyata di bawah entitas — **tidak pernah ikut terangkat ke udara saat double jump** — untuk seluruh properti
 *    (Pohon, Gubuk, Sarang, Meja Makan, Dermaga, Rak Pancing, White Door, World Lock, seluruh Pintu Bilik,
 *    Obor, Semak/Bunga, Snowman) maupun seluruh karakter!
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
    private val skewMatrix = Matrix()
    private val fallbackShaftPath = Path()
    private val silhouetteFilterEarth = ColorFilter.tint(Color(0xFF0A0D20))
    private val silhouetteFilterWinter = ColorFilter.tint(Color(0xFF142446))
    private val silhouetteFilterHell = ColorFilter.tint(Color(0xFF150612))
    private val silhouetteFilterHeaven = ColorFilter.tint(Color(0xFF181C32))

    fun drawAllShadows(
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
        elapsedMs: Long
    ) {
        val tier = ctx.features.shadowQualityTier
        if (tier <= 0) return

        val useAgsl = tier >= 2 && agslBridge != null
        val allowDualShadow = tier >= 2
        val drawWallShadows = tier >= 2 || (tier == 1 && spriteBundle != null)
        val drawProjectedFloorSilhouettes = tier >= 2 && spriteBundle != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // =========================================================================
        // A. BERKAS BAYANGAN VOLUMETRIK DIAGONAL (Pohon, Gubuk, Platform Bilik, World Lock)
        // =========================================================================
        drawArchitecturalVolumetricShafts(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            tier = tier,
            useAgsl = useAgsl,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )

        // =========================================================================
        // B. BAYANGAN PROPERTI & STRUKTUR DUNIA (Pohon, Gubuk, Sarang, Meja, Dermaga, Rak, Pintu, Obor, Semak)
        // =========================================================================

        // 1. Pohon Raksasa Yggdrasil (bayangan lantai + siluet kanopi + bayangan dinding/backdrop megah).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            entityFeetY = world.yggdrasilY,
            receiverGroundY = world.yggdrasilY,
            casterHeightWorld = 164f,
            baseRadiusWorldX = 48f,
            baseRadiusWorldY = 8.5f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            floorSilhouetteAtlas = if (tier >= 2) spriteBundle?.yggdrasilAtlas else null,
            wallSilhouetteAtlas = if (drawWallShadows) spriteBundle?.yggdrasilAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.18f,
            wallAlphaScale = 0.85f
        )

        // 2. Gubuk Kayu Sarang NPC & Sarang (bayangan atap miring + dinding backdrop + bayangan lantai).
        val shelterAnim = if (isWinterSnow || isSnowstormActive) "back_snow" else "back_normal"
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            entityFeetY = world.nestY,
            receiverGroundY = world.nestY,
            casterHeightWorld = 104f,
            baseRadiusWorldX = 104f,
            baseRadiusWorldY = 8.0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            floorSilhouetteAtlas = if (tier >= 2) spriteBundle?.npcNestShelterAtlas else null,
            wallSilhouetteAtlas = if (drawWallShadows) spriteBundle?.npcNestShelterAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = shelterAnim,
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.16f,
            wallAlphaScale = 0.72f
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
            baseRadiusWorldX = 64f,
            baseRadiusWorldY = 6.2f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.npcDiningAtlas else null,
            wallSilhouetteAtlas = if (tier >= 2) spriteBundle?.npcDiningAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.18f,
            wallAlphaScale = 0.65f
        )

        // 4. Dermaga Kayu Danau (`lake_dock`) & Rak Pancingan (`fishing_rack`).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.lakeDockX,
            entityFeetY = world.lakeDockY,
            receiverGroundY = world.lakeDockY,
            casterHeightWorld = 38f,
            baseRadiusWorldX = 28f,
            baseRadiusWorldY = 5.0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.lakeDockAtlas else null,
            wallSilhouetteAtlas = if (tier >= 2) spriteBundle?.lakeDockAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.18f,
            wallAlphaScale = 0.60f
        )
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.fishingRackX,
            entityFeetY = world.fishingRackY,
            receiverGroundY = world.fishingRackY,
            casterHeightWorld = 46f,
            baseRadiusWorldX = 16f,
            baseRadiusWorldY = 4.0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.fishingRackAtlas else null,
            wallSilhouetteAtlas = if (tier >= 2) spriteBundle?.fishingRackAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "with_rod",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.20f,
            wallAlphaScale = 0.65f
        )

        // 5. White Door (pusat Bumi) & seluruh Pintu Gerbang Bilik (Hell Gate / Earth Door / Pearly Gate).
        drawDoorShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            doorX = world.whiteDoorX,
            doorY = world.whiteDoorY,
            doorWidthWorld = 28f,
            doorHeightWorld = 46f,
            tier = tier,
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
                doorHeightWorld = 44f,
                tier = tier,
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
        drawSimplePropShadow(drawScope, ctx, world, earthStartX, surfaceY, 24f, 14f, 4.0f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthStartX + tileSize, surfaceY, 16f, 8f, 3.0f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX - tileSize, surfaceY, 16f, 8f, 3.0f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX, surfaceY, 24f, 14f, 4.0f, useAgsl, isSnowstormActive, isWinterSnow)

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
                heightWorld = if (t.isBrazier) 28f else 22f,
                radiusWorldX = if (t.isBrazier) 10f else 6f,
                radiusWorldY = 3.0f,
                useAgsl = useAgsl,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
        }

        // =========================================================================
        // C. BAYANGAN KARAKTER, BOT, NPC, & SNOWMAN (Dengan Raycast Lantai Anti-Bug Double Jump!)
        // =========================================================================

        // 7. NPC Butler Ratatoskr & Erebus.
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.butlerX,
            entityFeetY = world.butlerY,
            receiverGroundY = world.butlerY,
            casterHeightWorld = 44f,
            baseRadiusWorldX = 12f,
            baseRadiusWorldY = 3.6f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.butlerAtlas else null,
            wallSilhouetteAtlas = if (drawWallShadows) spriteBundle?.butlerAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.butlerX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs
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
            baseRadiusWorldY = 3.8f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.erebusAtlas else null,
            wallSilhouetteAtlas = if (drawWallShadows) spriteBundle?.erebusAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.erebusX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs
        )

        // 8. Hearth Bot (saat badai salju aktif).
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
                baseRadiusWorldY = 3.8f,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = false,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.hearthBotAtlas else null,
                wallSilhouetteAtlas = if (tier >= 2) spriteBundle?.hearthBotAtlas else null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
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
                baseRadiusWorldY = 3.6f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) botAtlas else null,
                wallSilhouetteAtlas = if (drawWallShadows) botAtlas else null,
                silhouetteFacingRight = playerPose.x >= node.pedestalX,
                silhouetteAnimName = botAnim,
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 10. Seluruh Hewan NPC Roaming (bayangan lantai di-raycast ke lantai nyata di bawahnya!).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val npcHeight = if (npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot") 42f else 28f
            val npcRadius = if (npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot") 15f else 10f
            val npcAtlas = spriteBundle?.ambientAnimalAtlas(npc.spriteId)
            val clearance = (receiverY - npc.y).coerceAtLeast(0f)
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
                allowDualShadow = allowDualShadow && tier >= 3,
                floorSilhouetteAtlas = if (tier >= 3 && clearance < 24f) npcAtlas else null,
                wallSilhouetteAtlas = if (tier >= 2) npcAtlas else null,
                silhouetteFacingRight = npc.facingRight,
                silhouetteAnimName = npc.animName,
                silhouetteElapsedMs = npc.animElapsedMs,
                floorSilhouetteScaleY = 0.20f,
                wallAlphaScale = 0.78f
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
                baseRadiusWorldY = 4.0f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                floorSilhouetteAtlas = null,
                wallSilhouetteAtlas = null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 12. Pemain Devil — FIX BUG DOUBLE JUMP:
        // Raycast lurus ke bawah menemukan lantai/platform nyata di bawah Devil (tidak pernah ikut terangkat ke udara!),
        // sementara bayangan dinding/backdrop 2.5D tetap melayang sinematik di latar belakang berlawanan cahaya!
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
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = playerPose.x,
                entityFeetY = playerPose.y,
                receiverGroundY = receiverGroundY,
                casterHeightWorld = 54f,
                baseRadiusWorldX = 14f,
                baseRadiusWorldY = 3.8f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) devilAtlas else null,
                wallSilhouetteAtlas = if (drawWallShadows) devilAtlas else null,
                silhouetteFacingRight = playerPose.facingRight,
                silhouetteAnimName = playerPose.animName,
                silhouetteElapsedMs = playerPose.animElapsedMs,
                floorSilhouetteScaleY = if (tier >= 3) 0.22f else 0.18f,
                wallAlphaScale = 1.0f
            )
        }
    }

    /**
     * Menggambar berkas bayangan volumetrik diagonal bergaya film (bukan hanya di lantai):
     * - Kanopi Pohon Yggdrasil menyapu miring ke lantai & atmosfer belakang.
     * - Atap Gubuk kayu Sarang NPC membentuk ruang teduh interior + bayangan miring atap.
     * - Setiap Platform Bilik melayang (`LOWER_BOOTH_ROW` & `UPPER_BOOTH_ROW`) memproyeksikan tirai bayangan
     *   miring ke lantai/platform di bawahnya berlawanan arah sumber cahaya!
     * - Blok World Lock melayang di atas White Door memproyeksikan bayangan ke pintu & lantai di bawahnya.
     */
    private fun drawArchitecturalVolumetricShafts(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tier: Int,
        useAgsl: Boolean,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val surfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val shaftStrength = when (tier) {
            1 -> 0.55f
            2 -> 0.85f
            else -> 1.0f
        }

        // 1. Berkas bayangan kanopi Pohon Yggdrasil (diagonal dramatis dari tajuk hingga lantai Bumi).
        solveAmbientShaftSlope(
            world = world,
            ctx = ctx,
            anchorX = world.yggdrasilX,
            groundY = world.yggdrasilY,
            heightWorld = 180f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        drawVolumetricShaftWorld(
            drawScope = drawScope,
            ctx = ctx,
            useAgsl = useAgsl,
            topLeftWorldX = world.yggdrasilX - 66f,
            topRightWorldX = world.yggdrasilX + 66f,
            topWorldY = world.yggdrasilY - 178f,
            bottomWorldY = world.yggdrasilY + 2f,
            castShiftWorldX = (scratchProjection.primarySlopeX * 92f).coerceIn(-128f, 128f),
            alpha = (0.20f * shaftStrength).coerceIn(0.05f, 0.24f),
            softness = 0.65f,
            tintR = scratchProjection.primaryTintR,
            tintG = scratchProjection.primaryTintG,
            tintB = scratchProjection.primaryTintB
        )

        // 2. Naungan interior & berkas bayangan miring atap Gubuk kayu Sarang NPC.
        val shelter = world.nestShelter
        solveAmbientShaftSlope(
            world = world,
            ctx = ctx,
            anchorX = shelter.centerX,
            groundY = shelter.floorY,
            heightWorld = 104f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        // Di dalam gubuk teduh pekat; sedikit menghangat bila tungku Hearth Bot menyala saat badai salju.
        val shelterShadeAlpha = (if (isSnowstormActive) 0.18f else 0.28f) * shaftStrength
        drawVolumetricShaftWorld(
            drawScope = drawScope,
            ctx = ctx,
            useAgsl = useAgsl,
            topLeftWorldX = shelter.roofLeftX + 6f,
            topRightWorldX = shelter.roofRightX - 6f,
            topWorldY = shelter.roofEavesY,
            bottomWorldY = shelter.floorY + 2f,
            castShiftWorldX = (scratchProjection.primarySlopeX * 48f).coerceIn(-76f, 76f),
            alpha = shelterShadeAlpha.coerceIn(0.06f, 0.30f),
            softness = 0.42f,
            tintR = scratchProjection.primaryTintR,
            tintG = scratchProjection.primaryTintG,
            tintB = scratchProjection.primaryTintB
        )

        // 3. Bayangan overhang blok World Lock melayang (row 18) jatuh ke White Door & lantai (row 20).
        val worldLockTopY = (RealmLayout.GROUND_SURFACE_ROW - 1) * RealmLayout.TILE_SIZE.toFloat()
        solveAmbientShaftSlope(
            world = world,
            ctx = ctx,
            anchorX = world.whiteDoorX,
            groundY = surfaceWorldY,
            heightWorld = 64f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
        drawVolumetricShaftWorld(
            drawScope = drawScope,
            ctx = ctx,
            useAgsl = useAgsl,
            topLeftWorldX = world.whiteDoorX - 16f,
            topRightWorldX = world.whiteDoorX + 16f,
            topWorldY = worldLockTopY,
            bottomWorldY = surfaceWorldY + 2f,
            castShiftWorldX = (scratchProjection.primarySlopeX * 34f).coerceIn(-56f, 56f),
            alpha = (0.24f * shaftStrength).coerceIn(0.06f, 0.28f),
            softness = 0.36f,
            tintR = scratchProjection.primaryTintR,
            tintG = scratchProjection.primaryTintG,
            tintB = scratchProjection.primaryTintB
        )

        // 4. Bayangan overhang miring di bawah seluruh Platform Bilik Melayang (`LOWER_BOOTH_ROW` & `UPPER_BOOTH_ROW`).
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= surfaceWorldY - 12f) continue
            val centerScreenX = (booth.x - ctx.cameraOriginX) * scale
            if (centerScreenX < -boothHalfW * scale * 2.2f || centerScreenX > ctx.viewportW + boothHalfW * scale * 2.2f) {
                continue
            }
            val dropH = (surfaceWorldY - booth.y).coerceAtLeast(32f)
            solveAmbientShaftSlope(
                world = world,
                ctx = ctx,
                anchorX = booth.x,
                groundY = surfaceWorldY,
                heightWorld = dropH,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow
            )
            drawVolumetricShaftWorld(
                drawScope = drawScope,
                ctx = ctx,
                useAgsl = useAgsl,
                topLeftWorldX = booth.x - boothHalfW + 4f,
                topRightWorldX = booth.x + boothHalfW - 4f,
                topWorldY = booth.y + 8f,
                bottomWorldY = surfaceWorldY + 2f,
                castShiftWorldX = (scratchProjection.primarySlopeX * dropH * 0.58f).coerceIn(-96f, 96f),
                alpha = (0.22f * shaftStrength).coerceIn(0.05f, 0.26f),
                softness = 0.48f,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }
    }

    private fun solveAmbientShaftSlope(
        world: RealmWorld,
        ctx: HdFrameContext,
        anchorX: Float,
        groundY: Float,
        heightWorld: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val zone = world.zoneBounds.zoneAtWorldX(anchorX)
        DirectionalShadowMath.solveProjection(
            casterX = anchorX,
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
            out = scratchProjection
        )
    }

    private fun drawVolumetricShaftWorld(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        useAgsl: Boolean,
        topLeftWorldX: Float,
        topRightWorldX: Float,
        topWorldY: Float,
        bottomWorldY: Float,
        castShiftWorldX: Float,
        alpha: Float,
        softness: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ) {
        val scale = ctx.worldScale
        val topLeftPx = (topLeftWorldX - ctx.cameraOriginX) * scale
        val topRightPx = (topRightWorldX - ctx.cameraOriginX) * scale
        val topPy = (topWorldY - ctx.cameraOriginY) * scale
        val bottomPy = (bottomWorldY - ctx.cameraOriginY) * scale
        val shiftPx = castShiftWorldX * scale

        val minX = min(topLeftPx, topLeftPx + shiftPx) - 48f * scale
        val maxX = max(topRightPx, topRightPx + shiftPx) + 48f * scale
        if (maxX <= 0f || minX >= ctx.viewportW || bottomPy <= 0f || topPy >= ctx.viewportH) return

        val bridge = if (useAgsl) agslBridge else null
        if (bridge != null) {
            val ok = bridge.drawVolumetricShadowShaft(
                drawScope = drawScope,
                topLeftScreenX = topLeftPx,
                topRightScreenX = topRightPx,
                topScreenY = topPy,
                bottomScreenY = bottomPy,
                castShiftScreenX = shiftPx,
                alpha = alpha,
                softness = softness,
                tintR = tintR,
                tintG = tintG,
                tintB = tintB
            )
            if (ok) return
        }

        // Fallback Canvas berlapis (trapesium miring luar lembut + inti dalam agar bebas tepi keras).
        val tintColor = Color(tintR.coerceIn(0f, 1f), tintG.coerceIn(0f, 1f), tintB.coerceIn(0f, 1f), 1f)
        val padOuter = (8f + softness * 14f) * scale
        fallbackShaftPath.reset()
        fallbackShaftPath.moveTo(topLeftPx, topPy)
        fallbackShaftPath.lineTo(topRightPx, topPy)
        fallbackShaftPath.lineTo(topRightPx + shiftPx + padOuter, bottomPy)
        fallbackShaftPath.lineTo(topLeftPx + shiftPx - padOuter, bottomPy)
        fallbackShaftPath.close()
        drawScope.drawPath(path = fallbackShaftPath, color = tintColor, alpha = (alpha * 0.45f).coerceIn(0.02f, 0.16f))

        fallbackShaftPath.reset()
        fallbackShaftPath.moveTo(topLeftPx + 2f, topPy)
        fallbackShaftPath.lineTo(topRightPx - 2f, topPy)
        fallbackShaftPath.lineTo(topRightPx + shiftPx, bottomPy)
        fallbackShaftPath.lineTo(topLeftPx + shiftPx, bottomPy)
        fallbackShaftPath.close()
        drawScope.drawPath(path = fallbackShaftPath, color = tintColor, alpha = (alpha * 0.62f).coerceIn(0.03f, 0.22f))
    }

    private fun drawDoorShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        doorX: Float,
        doorY: Float,
        doorWidthWorld: Float,
        doorHeightWorld: Float,
        tier: Int,
        useAgsl: Boolean,
        allowDualShadow: Boolean,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val scale = ctx.worldScale
        val sx = (doorX - ctx.cameraOriginX) * scale
        val sy = (doorY - ctx.cameraOriginY) * scale
        if (sx < -140f * scale || sx > ctx.viewportW + 140f * scale) return
        if (sy < -120f * scale || sy > ctx.viewportH + 120f * scale) return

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
            out = scratchProjection
        )

        // 1. Bayangan bingkai pintu melengkung pada dinding/backdrop di belakang pintu (berlawanan cahaya!).
        if (scratchProjection.wallActive) {
            val tint = Color(
                scratchProjection.primaryTintR.coerceIn(0f, 1f),
                scratchProjection.primaryTintG.coerceIn(0f, 1f),
                scratchProjection.primaryTintB.coerceIn(0f, 1f),
                1f
            )
            val wPx = doorWidthWorld * scale * scratchProjection.wallScale
            val hPx = doorHeightWorld * scale * scratchProjection.wallScale
            val wx = sx + scratchProjection.wallOffsetX * scale * 0.62f
            val wy = sy + scratchProjection.wallOffsetY * scale * 0.35f
            val doorWallAlpha = (scratchProjection.wallAlpha * if (tier >= 2) 0.95f else 0.65f).coerceIn(0.03f, 0.30f)
            // Lengkungan atas pintu + badan persegi.
            drawScope.drawOval(
                color = tint,
                topLeft = Offset(wx - wPx * 0.5f, wy - hPx),
                size = Size(wPx, wPx * 0.85f),
                alpha = doorWallAlpha
            )
            drawScope.drawRect(
                color = tint,
                topLeft = Offset(wx - wPx * 0.5f, wy - hPx + wPx * 0.42f),
                size = Size(wPx, (hPx - wPx * 0.42f).coerceAtLeast(2f)),
                alpha = doorWallAlpha
            )
        }

        // 2. Bayangan lantai terarah di kaki pintu (termasuk dual-light pada EXTREME/MAX).
        if (!scratchProjection.primaryActive) return
        val rxPx = doorWidthWorld * 0.52f * scale
        val ryPx = 4.2f * scale
        if (scratchProjection.secondaryActive) {
            drawSingleCastPatch(
                drawScope = drawScope,
                useAgslPenumbra = useAgsl,
                originScreenX = sx,
                originScreenY = sy,
                castVecScreenX = scratchProjection.secondaryCastOffsetX * scale,
                castVecScreenY = 0f,
                baseRadiusScreenX = rxPx * 0.92f,
                baseRadiusScreenY = ryPx * 0.92f,
                softness = scratchProjection.secondarySoftness,
                alpha = scratchProjection.secondaryAlpha,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }
        drawSingleCastPatch(
            drawScope = drawScope,
            useAgslPenumbra = useAgsl,
            originScreenX = sx,
            originScreenY = sy,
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
            out = scratchProjection
        )
        if (!scratchProjection.primaryActive) return

        drawSingleCastPatch(
            drawScope = drawScope,
            useAgslPenumbra = useAgsl,
            originScreenX = sx,
            originScreenY = sy,
            castVecScreenX = scratchProjection.primaryCastOffsetX * scale,
            castVecScreenY = 0f,
            baseRadiusScreenX = radiusWorldX * scale,
            baseRadiusScreenY = radiusWorldY * scale,
            softness = scratchProjection.primarySoftness,
            alpha = (scratchProjection.primaryAlpha * 0.85f).coerceIn(0.03f, 0.44f),
            tintR = scratchProjection.primaryTintR,
            tintG = scratchProjection.primaryTintG,
            tintB = scratchProjection.primaryTintB
        )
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
        floorSilhouetteAtlas: LoadedCharacterAtlas?,
        wallSilhouetteAtlas: LoadedCharacterAtlas?,
        silhouetteFacingRight: Boolean,
        silhouetteAnimName: String,
        silhouetteElapsedMs: Long,
        floorSilhouetteScaleY: Float = 0.20f,
        wallAlphaScale: Float = 1.0f
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val entityScreenY = (entityFeetY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 1.9f + baseRadiusWorldX * 2.2f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -140f * scale && entityScreenY < -140f * scale) return
        if (receiverScreenY > ctx.viewportH + 120f * scale && entityScreenY > ctx.viewportH + 120f * scale) return

        val clearance = (receiverGroundY - entityFeetY).coerceAtLeast(0f)
        val entityZone = world.zoneBounds.zoneAtWorldX(worldX)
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

        val silFilter = resolveSilhouetteFilter(entityZone, isWinterSnow)

        // 1. Bayangan Dinding / Backdrop 2.5D Sinematik (bukan hanya di lantai — terasa seperti film!).
        // Mengikuti posisi tubuh aktual di udara & bergeser tegas berlawanan sumber cahaya (termasuk obor!).
        if (wallSilhouetteAtlas != null && scratchProjection.wallActive) {
            val wallAlpha = (scratchProjection.wallAlpha * wallAlphaScale).coerceIn(0.025f, 0.30f)
            drawWallBackdropSilhouette(
                drawScope = drawScope,
                loaded = wallSilhouetteAtlas,
                anchorScreenX = footScreenX + scratchProjection.wallOffsetX * scale,
                anchorScreenY = entityScreenY + scratchProjection.wallOffsetY * scale,
                scale = scale * scratchProjection.wallScale,
                facingRight = silhouetteFacingRight,
                animName = silhouetteAnimName,
                animElapsedMs = silhouetteElapsedMs,
                alpha = wallAlpha,
                colorFilter = silFilter
            )
        }

        if (!scratchProjection.primaryActive) return

        val rxPx = baseRadiusWorldX * scale
        val ryPx = baseRadiusWorldY * scale

        // 2. Bayangan Lantai Sekunder (dual-light EXTREME/MAX) — menempel ketat di `receiverScreenY`!
        if (scratchProjection.secondaryActive) {
            val secOriginX = footScreenX + scratchProjection.secondaryOriginShiftX * scale
            val secCastX = scratchProjection.secondaryCastOffsetX * scale
            val secCastY = scratchProjection.secondaryCastOffsetY * scale
            drawSingleCastPatch(
                drawScope = drawScope,
                useAgslPenumbra = useAgslPenumbra,
                originScreenX = secOriginX,
                originScreenY = receiverScreenY,
                castVecScreenX = secCastX,
                castVecScreenY = secCastY,
                baseRadiusScreenX = rxPx * 0.92f,
                baseRadiusScreenY = ryPx * 0.92f,
                softness = scratchProjection.secondarySoftness,
                alpha = scratchProjection.secondaryAlpha,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )
        }

        // 3. Bayangan Lantai Primer (umbra kontak + penumbra terarah berlawanan cahaya di `receiverScreenY`).
        val priOriginX = footScreenX + scratchProjection.primaryOriginShiftX * scale
        val priCastX = scratchProjection.primaryCastOffsetX * scale
        val priCastY = scratchProjection.primaryCastOffsetY * scale
        drawSingleCastPatch(
            drawScope = drawScope,
            useAgslPenumbra = useAgslPenumbra,
            originScreenX = priOriginX,
            originScreenY = receiverScreenY,
            castVecScreenX = priCastX,
            castVecScreenY = priCastY,
            baseRadiusScreenX = rxPx,
            baseRadiusScreenY = ryPx,
            softness = scratchProjection.primarySoftness,
            alpha = scratchProjection.primaryAlpha,
            tintR = scratchProjection.primaryTintR,
            tintG = scratchProjection.primaryTintG,
            tintB = scratchProjection.primaryTintB
        )

        // 4. Proyeksi siluet sprite miring terhampar di lantai `receiverScreenY` berlawanan arah cahaya.
        if (floorSilhouetteAtlas != null && abs(scratchProjection.primarySkewX) > 0.08f && clearance < 96f) {
            val airSilFade = (1f - clearance / 96f).coerceIn(0f, 1f)
            val silAlpha = (scratchProjection.primaryAlpha * 0.44f * airSilFade).coerceIn(0.02f, 0.26f)
            drawSkewedSpriteSilhouette(
                drawScope = drawScope,
                loaded = floorSilhouetteAtlas,
                anchorScreenX = priOriginX,
                anchorScreenY = receiverScreenY + 1f,
                scale = scale,
                facingRight = silhouetteFacingRight,
                animName = silhouetteAnimName,
                animElapsedMs = silhouetteElapsedMs,
                skewX = scratchProjection.primarySkewX,
                verticalSquash = floorSilhouetteScaleY,
                alpha = silAlpha,
                colorFilter = silFilter
            )
        }
    }

    private fun resolveSilhouetteFilter(zone: WorldZone, isWinterSnow: Boolean): ColorFilter = when {
        isWinterSnow && zone == WorldZone.EARTH -> silhouetteFilterWinter
        zone == WorldZone.HELL -> silhouetteFilterHell
        zone == WorldZone.HEAVEN -> silhouetteFilterHeaven
        else -> silhouetteFilterEarth
    }

    private fun drawWallBackdropSilhouette(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        anchorScreenX: Float,
        anchorScreenY: Float,
        scale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        alpha: Float,
        colorFilter: ColorFilter
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val dstW = (atlas.frameWidth * scale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * scale).roundToInt().coerceAtLeast(1)
        val dstLeft = (anchorScreenX - atlas.anchor.x * scale).roundToInt()
        val dstTop = (anchorScreenY - atlas.anchor.y * scale).roundToInt()

        // Gambar 2 lapis sedikit tergeser agar bayangan dinding punya tepi penumbra sinematik lembut!
        val softShift = maxOf(1.2f, scale * 0.65f)
        drawScope.withTransform({
            if (!facingRight) {
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(anchorScreenX, anchorScreenY))
            }
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset((dstLeft + softShift).roundToInt(), (dstTop + softShift * 0.5f).roundToInt()),
                dstSize = IntSize(dstW, dstH),
                alpha = (alpha * 0.45f).coerceIn(0.015f, 0.16f),
                colorFilter = colorFilter,
                filterQuality = FilterQuality.Low
            )
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                alpha = (alpha * 0.72f).coerceIn(0.02f, 0.24f),
                colorFilter = colorFilter,
                filterQuality = FilterQuality.Low
            )
        }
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
        val penumbraH = baseRadiusScreenY * (2.35f + softness * 0.90f)
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(midX - penumbraW * 0.5f, originScreenY - penumbraH * 0.42f),
            size = Size(penumbraW, penumbraH),
            alpha = (alpha * 0.38f).coerceIn(0.02f, 0.24f)
        )

        val umbraX = originScreenX + castVecScreenX * 0.36f
        val umbraW = baseRadiusScreenX * 1.85f + castAbs * 0.72f
        val umbraH = baseRadiusScreenY * 1.75f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(umbraX - umbraW * 0.5f, originScreenY - umbraH * 0.44f),
            size = Size(umbraW, umbraH),
            alpha = (alpha * 0.62f).coerceIn(0.04f, 0.36f)
        )

        val coreW = baseRadiusScreenX * 1.65f
        val coreH = baseRadiusScreenY * 1.40f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(originScreenX - coreW * 0.5f, originScreenY - coreH * 0.45f),
            size = Size(coreW, coreH),
            alpha = (alpha * 0.54f).coerceIn(0.03f, 0.32f)
        )
    }

    private fun drawSkewedSpriteSilhouette(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        anchorScreenX: Float,
        anchorScreenY: Float,
        scale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        skewX: Float,
        verticalSquash: Float,
        alpha: Float,
        colorFilter: ColorFilter
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val dstW = (atlas.frameWidth * scale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * scale).roundToInt().coerceAtLeast(1)
        val localLeft = -(atlas.anchor.x * scale).roundToInt()
        val localTop = -(atlas.anchor.y * scale).roundToInt()

        skewMatrix.reset()
        val flip = if (facingRight) 1f else -1f
        val m = skewMatrix.values
        m[0] = flip
        m[1] = 0f
        m[4] = -skewX
        m[5] = -verticalSquash
        m[12] = anchorScreenX
        m[13] = anchorScreenY

        drawScope.withTransform({
            transform(skewMatrix)
        }) {
            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(localLeft, localTop),
                dstSize = IntSize(dstW, dstH),
                alpha = alpha,
                colorFilter = colorFilter,
                filterQuality = FilterQuality.None
            )
        }
    }
}
