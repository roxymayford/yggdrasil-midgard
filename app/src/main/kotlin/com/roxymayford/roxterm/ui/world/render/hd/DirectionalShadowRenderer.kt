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
 * Kontrak AGSL agnostik API untuk menggambar bayangan lantai penumbra lembut berlawanan arah cahaya
 * (API 33+) tanpa memicu pelanggaran Android Lint `NewApi`.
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
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDirectionalShadowBackend : DirectionalShadowShaderBridge {
    private val groundShader: RuntimeShader? = compile("directional_shadow", HdShaderSources.DIRECTIONAL_SHADOW_AGSL)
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
 * Perender bayangan terarah bergaya film yang bersih, akurat secara fisika, dan bebas artefak
 * (0 alokasi per frame pada jalur 60 Hz):
 * 1. **Bayangan Permukaan Arsitektural Paralel:**
 *    - Setiap platform bilik melayang memproyeksikan **AO tipis tepat di bawah pelat platform** sekaligus
 *      **bayangan nyata mendarat di atas permukaan lantai di bawahnya** (bukan tirai abu-abu mengambang
 *      di langit kosong!) dengan sudut 100% paralel mengikuti arah cahaya zona.
 *    - Blok *World Lock* memproyeksikan AO kontak halus ke puncak lengkungan *White Door* di bawahnya.
 *    - Kanopi Pohon *Yggdrasil* memproyeksikan bayangan tajuk lebar ke padang rumput/salju Bumi.
 * 2. **Bayangan Lantai & Platform Ter-clip Presisi (*Surface-Clipped Cast Shadows*):**
 *    - Seluruh properti (Pohon, Gubuk, Meja Makan, Dermaga, Rak Pancing, White Door, Pintu Bilik,
 *      Obor, Semak, Snowman) dan seluruh karakter (Devil, Bot, Butler, Erebus, Hearth Bot, NPC Hewan)
 *      di-raycast ke permukaan nyata di bawahnya (bayangan tidak pernah ikut melompat saat *double jump*)
 *      dan di-clip rapi pada bidang pijakan atas serta batas tepi platform bilik agar tidak pernah
 *      tumpah ke dinding tanah bawah atau menjulur ke udara kosong.
 * 3. **Naungan Interior Fisik Gubuk Kayu (`drawShelterInteriorShade`):**
 *    - Satu-satunya struktur berdinding belakang nyata menerima naungan atap kayu yang hangat & sinematik
 *      secara ketat di dalam ruang gubuk.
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
        val drawProjectedFloorSilhouettes = tier >= 2 && spriteBundle != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // =========================================================================
        // A. BAYANGAN ARSITEKTURAL PARALEL (Platform Bilik ke Lantai, World Lock, Kanopi Yggdrasil)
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
        // B. BAYANGAN PROPERTI & STRUKTUR DUNIA (Seluruh Prop di Permukaan Lantai & Platform)
        // =========================================================================

        // 1. Pohon Raksasa Yggdrasil (bayangan akar kontak + proyeksi batang & kanopi di lantai Bumi).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            entityFeetY = world.yggdrasilY,
            receiverGroundY = world.yggdrasilY,
            casterHeightWorld = 152f,
            baseRadiusWorldX = 46f,
            baseRadiusWorldY = 5.2f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = true,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.yggdrasilAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.06f
        )

        // 2. Gubuk Kayu Sarang NPC (bayangan lantai lebar meluas berlawanan arah Matahari/Bulan).
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            entityFeetY = world.nestY,
            receiverGroundY = world.nestY,
            casterHeightWorld = 96f,
            baseRadiusWorldX = 104f,
            baseRadiusWorldY = 5.0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = true,
            floorSilhouetteAtlas = null,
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
            casterHeightWorld = 46f,
            baseRadiusWorldX = 58f,
            baseRadiusWorldY = 4.4f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.npcDiningAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.08f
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
            baseRadiusWorldY = 3.8f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.lakeDockAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.08f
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
            baseRadiusWorldY = 3.2f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = false,
            useArchitecturalParallelSlope = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.fishingRackAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "with_rod",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.08f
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
        drawSimplePropShadow(drawScope, ctx, world, earthStartX, surfaceY, 22f, 13f, 3.2f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthStartX + tileSize, surfaceY, 15f, 7.5f, 2.6f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX - tileSize, surfaceY, 15f, 7.5f, 2.6f, useAgsl, isSnowstormActive, isWinterSnow)
        drawSimplePropShadow(drawScope, ctx, world, earthEndX, surfaceY, 22f, 13f, 3.2f, useAgsl, isSnowstormActive, isWinterSnow)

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
                radiusWorldY = 2.6f,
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
            baseRadiusWorldY = 3.2f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.butlerAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.butlerX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.085f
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
            baseRadiusWorldY = 3.4f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgsl,
            allowDualShadow = allowDualShadow,
            useArchitecturalParallelSlope = false,
            floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.erebusAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.erebusX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            floorSilhouetteScaleY = 0.085f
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
                baseRadiusWorldY = 3.4f,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = false,
                useArchitecturalParallelSlope = false,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) spriteBundle.hearthBotAtlas else null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs,
                floorSilhouetteScaleY = 0.08f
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
                baseRadiusWorldY = 3.2f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                useArchitecturalParallelSlope = false,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) botAtlas else null,
                silhouetteFacingRight = playerPose.x >= node.pedestalX,
                silhouetteAnimName = botAnim,
                silhouetteElapsedMs = elapsedMs,
                floorSilhouetteScaleY = 0.085f
            )
        }

        // 10. Seluruh Hewan NPC Roaming (bayangan di-raycast ke lantai/platform nyata di bawahnya).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            val npcHeight = if (isDragon) 42f else 26f
            val npcRadius = if (isDragon) 15f else 9.5f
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
                baseRadiusWorldY = 2.9f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow && tier >= 3,
                useArchitecturalParallelSlope = false,
                floorSilhouetteAtlas = if (tier >= 2 && clearance < 24f) npcAtlas else null,
                silhouetteFacingRight = npc.facingRight,
                silhouetteAnimName = npc.animName,
                silhouetteElapsedMs = npc.animElapsedMs,
                floorSilhouetteScaleY = 0.09f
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
                baseRadiusWorldY = 3.5f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                useArchitecturalParallelSlope = false,
                floorSilhouetteAtlas = null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 12. Pemain Devil — Raycast ke lantai/platform nyata (anti-bug double jump!).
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
                baseRadiusWorldY = 3.4f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgsl,
                allowDualShadow = allowDualShadow,
                useArchitecturalParallelSlope = false,
                floorSilhouetteAtlas = if (drawProjectedFloorSilhouettes) devilAtlas else null,
                silhouetteFacingRight = playerPose.facingRight,
                silhouetteAnimName = playerPose.animName,
                silhouetteElapsedMs = playerPose.animElapsedMs,
                floorSilhouetteScaleY = if (tier >= 3) 0.095f else 0.08f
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
            1 -> 0.70f
            2 -> 0.90f
            else -> 1.0f
        }
        val topAlpha = (if (isSnowstormActive) 0.24f else 0.34f) * tierMul
        val midAlpha = (if (isSnowstormActive) 0.08f else 0.14f) * tierMul
        val shadeColor = if (isWinterSnow) Color(0xFF0E1830) else Color(0xFF090C1C)
        val widthPx = rightPx - leftPx
        val heightPx = bottomPx - topPx
        // 4 pita horizontal tanpa alokasi Brush/List pada loop 60 Hz (paling teduh di bawah balok atap).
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
     * Menggambar bayangan arsitektural paralel yang realistis (100% mendarat pada permukaan fisik —
     * tanpa tirai abu-abu melayang di langit kosong!):
     * 1. **Kanopi Pohon Yggdrasil:** bayangan tajuk lembut di padang rumput/salju Bumi berlawanan cahaya.
     * 2. **Blok World Lock:** AO tipis tepat di bawah blok + naungan lembut di puncak White Door.
     * 3. **Platform Bilik Melayang (`LOWER_BOOTH_ROW` & `UPPER_BOOTH_ROW`):**
     *    - AO kontak tipis tepat menempel di sisi bawah pelat platform (`~7 px` dunia).
     *    - Bayangan proyeksi nyata mendarat di **permukaan lantai bawah** (`GROUND_SURFACE_ROW`), bergeser
     *      secara paralel sejauh `zoneSlopeX * dropH * 0.68f` sehingga langit di antaranya tetap bersih!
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
            1 -> 0.68f
            2 -> 0.90f
            else -> 1.0f
        }

        // 1. Bayangan tajuk kanopi Pohon Yggdrasil di atas permukaan rumput/salju Bumi.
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
            val canopyShiftPx = (scratchProjection.primarySlopeX * 72f).coerceIn(-108f, 108f) * scale
            val yggGroundScreenY = (world.yggdrasilY - ctx.cameraOriginY) * scale
            drawScope.clipRect(
                left = 0f,
                top = yggGroundScreenY - 3.5f * scale,
                right = ctx.viewportW,
                bottom = yggGroundScreenY + 6.0f * scale
            ) {
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = useAgsl,
                    originScreenX = yggScreenX + canopyShiftPx * 0.45f,
                    originScreenY = yggGroundScreenY + 0.8f * scale,
                    castVecScreenX = canopyShiftPx * 0.72f,
                    castVecScreenY = 0f,
                    baseRadiusScreenX = 66f * scale,
                    baseRadiusScreenY = 5.4f * scale,
                    softness = (scratchProjection.primarySoftness + 0.24f).coerceIn(0.32f, 0.82f),
                    alpha = (scratchProjection.primaryAlpha * 0.78f * tierMul).coerceIn(0.06f, 0.36f),
                    tintR = scratchProjection.primaryTintR,
                    tintG = scratchProjection.primaryTintG,
                    tintB = scratchProjection.primaryTintB
                )
            }
        }

        // 2. AO kontak tipis di bawah blok World Lock melayang + bayangan halus pada atap lengkung White Door.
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
            val aoHeightPx = 7.5f * scale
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

        // 3. Seluruh Platform Bilik Melayang: AO pelat bawah tipis + bayangan proyeksi nyata di lantai bawah!
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= surfaceWorldY - 12f) continue

            val boothCenterPx = (booth.x - ctx.cameraOriginX) * scale
            val halfWPx = boothHalfW * scale
            if (boothCenterPx < -halfWPx * 2.6f || boothCenterPx > ctx.viewportW + halfWPx * 2.6f) {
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

            // 3a. AO kontak tipis tepat di bawah pelat platform (memberi bobot 3D tanpa tirai langit).
            val slabUndersidePx = (booth.y + 7.5f - ctx.cameraOriginY) * scale
            val undersideFadePx = 7.5f * scale
            if (slabUndersidePx + undersideFadePx > 0f && slabUndersidePx < ctx.viewportH) {
                val slabLeft = boothCenterPx - halfWPx + 2f * scale
                val slabW = (halfWPx * 2f - 4f * scale).coerceAtLeast(2f)
                val slabAlpha = (0.28f * tierMul).coerceIn(0.06f, 0.30f)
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

            // 3b. Bayangan proyeksi nyata platform mendarat pada lantai dasar (bergeser sesuai arah sinar!).
            val dropH = (surfaceWorldY - booth.y).coerceAtLeast(24f)
            val castShiftWorldX = (scratchProjection.primarySlopeX * dropH * 0.68f).coerceIn(-128f, 128f)
            val projectedCenterPx = (booth.x + castShiftWorldX - ctx.cameraOriginX) * scale
            val dropFade = (1f - (dropH / 260f).coerceIn(0f, 0.45f))
            val groundShadowAlpha = (scratchProjection.primaryAlpha * 0.82f * dropFade * tierMul)
                .coerceIn(0.06f, 0.34f)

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
                        baseRadiusScreenY = 4.6f * scale,
                        softness = (scratchProjection.primarySoftness + 0.22f).coerceIn(0.32f, 0.82f),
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
            out = scratchProjection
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

        val rxPx = doorWidthWorld * 0.50f * scale
        val ryPx = 3.4f * scale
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
        floorSilhouetteAtlas: LoadedCharacterAtlas?,
        silhouetteFacingRight: Boolean,
        silhouetteAnimName: String,
        silhouetteElapsedMs: Long,
        floorSilhouetteScaleY: Float = 0.085f
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 1.9f + baseRadiusWorldX * 2.2f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -64f * scale || receiverScreenY > ctx.viewportH + 64f * scale) return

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
        val silFilter = resolveSilhouetteFilter(entityZone, isWinterSnow)

        drawScope.clipRect(
            left = clipLeft,
            top = receiverScreenY - 3.5f * scale,
            right = clipRight,
            bottom = receiverScreenY + 5.5f * scale
        ) {
            // 1. Bayangan Lantai Sekunder (dual-light EXTREME/MAX) — menempel ketat di permukaan nyata.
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

            // 2. Bayangan Lantai Primer (umbra kontak tegas + penumbra terarah berlawanan cahaya).
            val priOriginX = footScreenX + scratchProjection.primaryOriginShiftX * scale
            val priCastX = scratchProjection.primaryCastOffsetX * scale
            val priCastY = scratchProjection.primaryCastOffsetY * scale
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
                alpha = scratchProjection.primaryAlpha,
                tintR = scratchProjection.primaryTintR,
                tintG = scratchProjection.primaryTintG,
                tintB = scratchProjection.primaryTintB
            )

            // 3. Proyeksi siluet sprite miring rata di atas bidang lantai (ter-clip ketat pada bidang pijakan!).
            if (floorSilhouetteAtlas != null && abs(scratchProjection.primarySkewX) > 0.08f && clearance < 84f) {
                val airSilFade = (1f - clearance / 84f).coerceIn(0f, 1f)
                val silAlpha = (scratchProjection.primaryAlpha * 0.62f * airSilFade).coerceIn(0.04f, 0.30f)
                drawSkewedSpriteSilhouette(
                    drawScope = this,
                    loaded = floorSilhouetteAtlas,
                    anchorScreenX = priOriginX,
                    anchorScreenY = receiverScreenY + 0.6f * scale,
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
