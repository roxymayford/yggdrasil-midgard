package com.roxymayford.roxterm.ui.world.render.hd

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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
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
import com.roxymayford.roxterm.ui.world.render.LoadedTilesetAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TileType
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.ArrayDeque
import java.util.IdentityHashMap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Perender bayangan **Volumetrik 2D murni (`(x, y)`) bergaya RDR2 & HD-2D** (`BlendMode.MULTIPLY`):
 * 1. **Pass 1 (`drawEnvironmentAndPropShadows`)**: Bayangan prop & lingkungan (Yggdrasil, pondok &
 *    sarang NPC, meja makan, dermaga, rak pancing, booth Neraka/Surga melayang, Dirt Lock, pintu
 *    portal, semak Bumi, serta tiang obor).
 * 2. **Pass 2 (`drawCharacterAndEntityShadows`)**: Bayangan Butler Ratatoskr, Erebus, Hearth Bot,
 *    Agent Bots, hewan NPC (termasuk naga terbang melayang di atas rumput), Snowman, dan Player Devil.
 * 3. **Pass 3 (`drawPostLightShadowOcclusion`)**: Proyeksi radial pasca-penerangan khusus sumber cahaya
 *    titik lokal (obor menyala & api unggun Hearth Bot) dengan `includeDirectionalLight = false` dan
 *    `excludeSelf = true` agar siluet tidak menggelapkan tubuh karakter sendiri.
 * 4. **Zero Hard Cutoffs / Zero Grey Veil**: Seluruh bayangan memakai `BlendMode.MULTIPLY` dengan tint
 *    suasana zona (`resolveMultiplyAmbientTint`) dan hanya menerapkan *soft platform feather* pada
 *    lapisan tanah (`groundDepth > 0.0`) tanpa `clipRect` horizontal pemotong kerucut cahaya di udara.
 */
class DirectionalShadowRenderer(
    private val apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslExecutor: VolumetricShadowBackend? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val backend = AgslVolumetricExecutor()
            if (backend.isReady) backend else null
        } else {
            null
        }

    // Buffer pre-allocated bebas-alokasi pada loop render 60 Hz.
    private val scratchLights = ResolvedShadowLights()
    private val scratchPlatBounds = FloatArray(2)
    private val scratchAmbientRgb = FloatArray(3)
    private val scratchBeamRgb = FloatArray(3)
    private val scratchQualityParams = FloatArray(4)
    private val scratchSweepBounds = FloatArray(4)
    private val scratchShelterWall = FloatArray(4)
    private val scratchFallbackPath = Path()
    private val scratchShelterPath = Path()

    /** Membersihkan cache shader bitmap apabila bundle atlas sprite dimuat ulang. */
    fun clearCaches() {
        agslExecutor?.clearCaches()
    }

    /**
     * Pass 1 bayangan: seluruh prop statis & interaktif dunia (`yggdrasil`, `npc_nest_shelter`,
     * `npc_nest`, `npc_dining`, `lake_dock`, `fishing_rack`, booth melayang, `world_lock`, pintu,
     * semak, dan dudukan obor).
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
        if (!ctx.features.dynamicCastShadows || tier <= 0) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale.coerceAtLeast(0.25f)
        val rainLenScale = DirectionalShadowMath.computeRainShadowLengthScale(ctx.weatherRainIntensity)
        val rainSoftBoost = ctx.weatherRainIntensity.coerceIn(0f, 1f) * 0.25f
        val maxPointLights = when {
            tier >= 3 -> 2
            tier == 2 -> 1
            else -> 0
        }
        val secondaryPropPointLights = if (tier >= 3) maxPointLights else 0
        val emitSecondaryAo = tier >= 3
        val hearthActive = isWinterSnow || isSnowstormActive
        val camX = ctx.cameraOriginX
        val visibleW = viewportW / scale

        // 1. Platform booth melayang (Neraka & Surga di atas lantai dasar).
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= world.spawnY - 16f) continue
            val slabLeft = booth.doorX - BOOTH_LEFT_OFFSET_WORLD
            val slabRight = booth.doorX + BOOTH_RIGHT_OFFSET_WORLD
            if (slabRight + SHADOW_CULL_PAD_WORLD < camX ||
                slabLeft - SHADOW_CULL_PAD_WORLD > camX + visibleW
            ) {
                continue
            }
            val slabCenterX = (slabLeft + slabRight) * 0.5f
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = slabCenterX,
                feetWorldY = booth.y + BOOTH_SLAB_THICKNESS_WORLD + 4f,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = slabLeft,
                boxTopWorld = booth.y,
                boxWWorld = BOOTH_WIDTH_WORLD,
                boxHWorld = BOOTH_SLAB_THICKNESS_WORLD,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = true,
                excludeSelf = true,
                clipToShelterInterior = false,
                lengthMultiplier = 1.12f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 2. Pintu portal setiap booth agen & White Door utama.
        val tileset = spriteBundle?.tileset
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.doorX + SHADOW_CULL_PAD_WORLD < camX ||
                booth.doorX - SHADOW_CULL_PAD_WORLD > camX + visibleW
            ) {
                continue
            }
            val doorKey = when (booth.zone) {
                WorldZone.HEAVEN -> "pearly_door"
                WorldZone.EARTH -> "earth_door"
                WorldZone.HELL -> "door"
            }
            drawDoorShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                tileset = tileset,
                doorPropKey = doorKey,
                doorX = booth.doorX,
                doorY = booth.doorY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = secondaryPropPointLights,
                emitContactAo = emitSecondaryAo,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }
        if (world.whiteDoorX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.whiteDoorX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            drawDoorShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                tileset = tileset,
                doorPropKey = "white_door",
                doorX = world.whiteDoorX,
                doorY = world.whiteDoorY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = secondaryPropPointLights,
                emitContactAo = emitSecondaryAo,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 3. Blok Dirt Lock / World Lock di atas White Door.
        val lockTx = floor((world.whiteDoorX / RealmLayout.TILE_SIZE).toDouble()).toInt()
        val lockTy = RealmLayout.GROUND_SURFACE_ROW - 2
        if (world.tileMap.tileAt(lockTx, lockTy) == TileType.WORLD_LOCK &&
            world.whiteDoorX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.whiteDoorX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val tileSize = RealmLayout.TILE_SIZE.toFloat()
            val lockLeft = lockTx * tileSize
            val lockTop = lockTy * tileSize
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.whiteDoorX,
                feetWorldY = lockTop + tileSize,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = lockLeft,
                boxTopWorld = lockTop,
                boxWWorld = tileSize,
                boxHWorld = tileSize,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = secondaryPropPointLights,
                includeDirectionalLight = true,
                excludeSelf = true,
                clipToShelterInterior = false,
                lengthMultiplier = 1.25f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost,
                emitContactAo = emitSecondaryAo
            )
        }

        // 4. Pohon Raksasa Yggdrasil (puncak penghasil forest light shafts RDR2 di Bumi).
        if (world.yggdrasilX + TREE_CULL_PAD_WORLD >= camX &&
            world.yggdrasilX - TREE_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val yggAtlas = spriteBundle?.yggdrasilAtlas
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.yggdrasilX,
                feetWorldY = world.yggdrasilY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            if (yggAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = yggAtlas,
                    worldX = world.yggdrasilX,
                    worldY = world.yggdrasilY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = receiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.48f,
                    contactRadiusScale = 0.42f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            } else {
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = world.yggdrasilX - 68f,
                    boxTopWorld = world.yggdrasilY - 196f,
                    boxWWorld = 136f,
                    boxHWorld = 196f,
                    receiverGroundY = receiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.45f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            }
            val executor = agslExecutor
            if (tier >= 3 &&
                executor != null &&
                executor.isReady &&
                scratchLights.dirActive &&
                ctx.sunElev > 0.04f &&
                ctx.weatherRainIntensity < 0.85f
            ) {
                val elevFade = ((ctx.sunElev - 0.04f) / 0.22f).coerceIn(0f, 1f)
                val rainFade = (1f - ctx.weatherRainIntensity * 0.75f).coerceIn(0f, 1f)
                val beamIntensity = (0.34f * elevFade * rainFade).coerceIn(0f, 0.36f)
                if (beamIntensity > 0.01f) {
                    resolveCrepuscularBeamColor(ctx = ctx, outRgb = scratchBeamRgb)
                    val camY = ctx.cameraOriginY
                    val canopyCenterX = (world.yggdrasilX + 4f - camX) * scale
                    val canopyCenterY = (world.yggdrasilY - 158f - camY) * scale
                    val groundScreenY = (receiverY - camY) * scale
                    val sunLeft = (canopyCenterX - 360f * scale).coerceIn(0f, viewportW)
                    val sunTop = 0f
                    val sunRight = (canopyCenterX + 360f * scale).coerceIn(0f, viewportW)
                    val sunBottom = min(viewportH, groundScreenY + 24f * scale).coerceAtLeast(0f)
                    if (sunRight > sunLeft + 2f && sunBottom > sunTop + 2f) {
                        scratchSweepBounds[0] = sunLeft
                        scratchSweepBounds[1] = sunTop
                        scratchSweepBounds[2] = sunRight
                        scratchSweepBounds[3] = sunBottom
                        val timeSec = if (ctx.features.allowPulsingEffects) {
                            (ctx.elapsedMs % 600_000L) * 0.001f
                        } else {
                            0f
                        }
                        executor.drawCrepuscularSunbeams(
                            drawScope = drawScope,
                            canopyCenterX = canopyCenterX,
                            canopyCenterY = canopyCenterY,
                            worldScale = scale,
                            groundScreenY = groundScreenY,
                            rayDirX = scratchLights.dirX,
                            rayDirY = scratchLights.dirY,
                            beamIntensity = beamIntensity,
                            timeSec = timeSec,
                            beamRgb = scratchBeamRgb,
                            drawBounds = scratchSweepBounds
                        )
                    }
                }
            }
        }

        // 5. Gubuk & Sarang NPC, Tempat Makan, Dermaga Danau, serta Rak Pancing.
        drawSanctuaryAndShoreProps(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            spriteBundle = spriteBundle,
            hearthActive = hearthActive,
            isWinterSnow = isWinterSnow,
            maxPointLights = maxPointLights,
            elapsedMs = elapsedMs,
            camX = camX,
            visibleW = visibleW,
            rainLenScale = rainLenScale,
            rainSoftBoost = rainSoftBoost
        )

        // 6. Semak-semak Bumi (`TileType.BUSH`) pada grid terlihat.
        val tileSize = world.tileMap.tileSize.toFloat()
        val startCol = floor(((camX - SHADOW_CULL_PAD_WORLD) / tileSize).toDouble()).toInt()
            .coerceIn(0, world.tileMap.width - 1)
        val endCol = floor(((camX + visibleW + SHADOW_CULL_PAD_WORLD) / tileSize).toDouble()).toInt()
            .coerceIn(0, world.tileMap.width - 1)
        val scanTopRow = (RealmLayout.GROUND_SURFACE_ROW - 4).coerceIn(0, world.tileMap.height - 1)
        val scanBotRow = (RealmLayout.GROUND_SURFACE_ROW - 1).coerceIn(scanTopRow, world.tileMap.height - 1)
        val bushEntry = tileset?.spec?.tiles?.get("earth_bush")
        for (ty in scanTopRow..scanBotRow) {
            for (tx in startCol..endCol) {
                if (world.tileMap.tileAt(tx, ty) != TileType.BUSH) continue
                val bushLeft = tx * tileSize
                val bushTop = ty * tileSize
                val bushCenterX = bushLeft + tileSize * 0.5f
                val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                    tileMap = world.tileMap,
                    worldX = bushCenterX,
                    feetWorldY = bushTop + tileSize,
                    isWaterFrozen = ctx.isLakeFrozen
                )
                if (tier >= 3) {
                    if (tileset != null && bushEntry != null) {
                        val idx = bushEntry.firstFrameIndex()
                        val cols = maxOf(1, tileset.spec.columns)
                        val col = idx % cols
                        val row = idx / cols
                        val ts = tileset.spec.tileSize
                        emitAtlasCellEntityShadows(
                            drawScope = drawScope,
                            ctx = ctx,
                            world = world,
                            sheet = tileset.tilesSheet,
                            srcX = col * ts,
                            srcY = row * ts,
                            srcW = ts,
                            srcH = ts,
                            worldLeft = bushLeft,
                            worldTop = bushTop,
                            worldW = tileSize,
                            worldH = tileSize,
                            anchorWorldX = bushCenterX,
                            anchorWorldY = bushTop + tileSize,
                            flipXSign = 1f,
                            receiverGroundY = receiverY,
                            hearthActive = hearthActive,
                            isWinterSnow = isWinterSnow,
                            maxPointLights = maxPointLights,
                            includeDirectionalLight = true,
                            excludeSelf = true,
                            clipToShelterInterior = false,
                            lengthMultiplier = 1.15f,
                            contactRadiusScale = 0.42f,
                            rainLenScale = rainLenScale,
                            rainSoftBoost = rainSoftBoost
                        )
                    } else {
                        emitBoxEntityShadows(
                            drawScope = drawScope,
                            ctx = ctx,
                            world = world,
                            boxLeftWorld = bushLeft + 3f,
                            boxTopWorld = bushTop + 10f,
                            boxWWorld = tileSize - 6f,
                            boxHWorld = tileSize - 10f,
                            receiverGroundY = receiverY,
                            hearthActive = hearthActive,
                            isWinterSnow = isWinterSnow,
                            maxPointLights = maxPointLights,
                            includeDirectionalLight = true,
                            excludeSelf = true,
                            clipToShelterInterior = false,
                            lengthMultiplier = 1.10f,
                            rainLenScale = rainLenScale,
                            rainSoftBoost = rainSoftBoost
                        )
                    }
                } else {
                    drawLightweightBushShadow(
                        drawScope = drawScope,
                        ctx = ctx,
                        world = world,
                        bushCenterX = bushCenterX,
                        receiverGroundY = receiverY,
                        tileSize = tileSize,
                        isWinterSnow = isWinterSnow,
                        scale = scale,
                        rainLenScale = rainLenScale,
                        tier = tier
                    )
                }
            }
        }

        // 7. Tiang Obor & Lentera (hanya aktif pada MAX Tier 3 agar Ultra/Extreme tetap 60 fps).
        if (tier >= 3) {
            for (i in world.torches.indices) {
                val torch = world.torches[i]
                if (torch.x + SHADOW_CULL_PAD_WORLD < camX ||
                    torch.x - SHADOW_CULL_PAD_WORLD > camX + visibleW
                ) {
                    continue
                }
                val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                    tileMap = world.tileMap,
                    worldX = torch.x,
                    feetWorldY = torch.y + 14f,
                    isWaterFrozen = ctx.isLakeFrozen
                )
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = torch.x - 4f,
                    boxTopWorld = torch.y - 8f,
                    boxWWorld = 8f,
                    boxHWorld = 22f,
                    receiverGroundY = receiverY,
                    hearthActive = false,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = 0,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.0f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            }
        }
    }

    /**
     * Pass 2 bayangan: seluruh karakter hidup, NPC hewan, bot agen, dan Snowman sebelum render sprite.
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
        drawAllLivingEntities(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            spriteBundle = spriteBundle,
            playerPose = playerPose,
            isHoldingDefaultSwords = isHoldingDefaultSwords,
            agentNodes = agentNodes,
            animalNpcs = animalNpcs,
            snowmen = snowmen,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            elapsedMs = elapsedMs,
            butlerWorldX = butlerWorldX,
            butlerWorldY = butlerWorldY,
            butlerFacingRight = butlerFacingRight,
            butlerAnimName = butlerAnimName,
            butlerAnimElapsedMs = butlerAnimElapsedMs,
            includeDirectionalLight = true,
            includePointLights = false,
            excludeSelf = false
        )
    }

    /**
     * Pass 3 bayangan: oklusi radial khusus obor menyala & api unggun pasca-lampu (`excludeSelf = true`)
     * supaya sinar obor di samping karakter menyorotkan bayangan tajam menjauhi api ke lantai/dinding
     * tanpa menggelapkan bagian depan tubuh karakter itu sendiri.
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
        drawAllLivingEntities(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            spriteBundle = spriteBundle,
            playerPose = playerPose,
            isHoldingDefaultSwords = isHoldingDefaultSwords,
            agentNodes = agentNodes,
            animalNpcs = animalNpcs,
            snowmen = emptyList(),
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            elapsedMs = elapsedMs,
            butlerWorldX = butlerWorldX,
            butlerWorldY = butlerWorldY,
            butlerFacingRight = butlerFacingRight,
            butlerAnimName = butlerAnimName,
            butlerAnimElapsedMs = butlerAnimElapsedMs,
            includeDirectionalLight = false,
            includePointLights = true,
            excludeSelf = true
        )
    }

    /**
     * Teduhan lembut bagian dalam gubuk kayu (`world.nestShelter`) memakai `BlendMode.Multiply`
     * sehingga karakter & tempat tidur NPC di dalam kabin terbayang atap sirap secara halus.
     */
    fun drawShelterInteriorShade(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val tier = ctx.features.shadowQualityTier
        if (!ctx.features.dynamicCastShadows || tier <= 0) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale.coerceAtLeast(0.25f)
        val shelter = world.nestShelter
        val camX = ctx.cameraOriginX
        val camY = ctx.cameraOriginY
        val leftPx = (shelter.leftWallX + 4f - camX) * scale
        val rightPx = (shelter.rightWallX - 4f - camX) * scale
        if (rightPx <= 0f || leftPx >= viewportW) return

        val peakY = (shelter.roofPeakY + 6f - camY) * scale
        val eavesY = (shelter.roofEavesY - camY) * scale
        val floorY = (shelter.floorY - camY) * scale
        val centerX = (shelter.centerX - camX) * scale
        if (floorY <= 0f || peakY >= viewportH) return

        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = WorldZone.EARTH,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )
        val baseShadeAlpha = if (isSnowstormActive) 0.24f else 0.34f
        val tintColor = Color(
            red = scratchAmbientRgb[0],
            green = scratchAmbientRgb[1],
            blue = scratchAmbientRgb[2],
            alpha = baseShadeAlpha
        )

        scratchShelterPath.reset()
        scratchShelterPath.moveTo(leftPx, eavesY)
        scratchShelterPath.lineTo(centerX, peakY)
        scratchShelterPath.lineTo(rightPx, eavesY)
        scratchShelterPath.lineTo(rightPx, floorY)
        scratchShelterPath.lineTo(leftPx, floorY)
        scratchShelterPath.close()

        drawScope.drawPath(
            path = scratchShelterPath,
            color = tintColor,
            blendMode = BlendMode.Multiply
        )
    }

    private fun drawAllLivingEntities(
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
        butlerWorldX: Float,
        butlerWorldY: Float,
        butlerFacingRight: Boolean,
        butlerAnimName: String,
        butlerAnimElapsedMs: Long,
        includeDirectionalLight: Boolean,
        includePointLights: Boolean,
        excludeSelf: Boolean
    ) {
        val tier = ctx.features.shadowQualityTier
        if (!ctx.features.dynamicCastShadows || tier <= 0) return
        val viewportW = ctx.viewportW
        val viewportH = ctx.viewportH
        if (viewportW <= 1f || viewportH <= 1f) return

        val scale = ctx.worldScale.coerceAtLeast(0.25f)
        val rainLenScale = DirectionalShadowMath.computeRainShadowLengthScale(ctx.weatherRainIntensity)
        val rainSoftBoost = ctx.weatherRainIntensity.coerceIn(0f, 1f) * 0.25f
        val tierPointLights = if (tier >= 3) 2 else 1
        val maxPointLights = if (includePointLights) tierPointLights else 0
        val isPostLightPass = !includeDirectionalLight && includePointLights
        val hearthActive = isWinterSnow || isSnowstormActive
        val camX = ctx.cameraOriginX
        val visibleW = viewportW / scale

        if (!isPostLightPass || tier >= 2) {
            drawSecondaryLivingEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                spriteBundle = spriteBundle,
                playerPose = playerPose,
                agentNodes = agentNodes,
                animalNpcs = animalNpcs,
                snowmen = snowmen,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                elapsedMs = elapsedMs,
                butlerWorldX = butlerWorldX,
                butlerWorldY = butlerWorldY,
                butlerFacingRight = butlerFacingRight,
                butlerAnimName = butlerAnimName,
                butlerAnimElapsedMs = butlerAnimElapsedMs,
                camX = camX,
                visibleW = visibleW,
                tier = tier,
                tierPointLights = tierPointLights,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                includePointLights = includePointLights,
                excludeSelf = excludeSelf,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 7. Karakter Pemain utama (Devil).
        val playerAtlas = if (isHoldingDefaultSwords) {
            spriteBundle?.characters?.get("devil")
        } else {
            spriteBundle?.devilUnarmedAtlas ?: spriteBundle?.characters?.get("devil")
        }
        val playerReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = playerPose.x,
            feetWorldY = playerPose.y,
            isWaterFrozen = ctx.isLakeFrozen
        )
        emitLivingCharacterShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            atlas = playerAtlas,
            worldX = playerPose.x,
            worldY = playerPose.y,
            facingRight = playerPose.facingRight,
            animName = playerPose.animName,
            animElapsedMs = playerPose.animElapsedMs,
            fallbackWWorld = 34f,
            fallbackHWorld = 50f,
            receiverGroundY = playerReceiverY,
            hearthActive = hearthActive,
            isWinterSnow = isWinterSnow,
            maxPointLights = maxPointLights,
            includeDirectionalLight = includeDirectionalLight,
            excludeSelf = excludeSelf,
            clipToShelterInterior = world.nestShelter.isInsideShelter(playerPose.x, playerPose.y - 8f),
            rainLenScale = rainLenScale,
            rainSoftBoost = rainSoftBoost
        )
    }

    private fun drawSecondaryLivingEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        agentNodes: List<WorldAgentNode>,
        animalNpcs: List<AmbientAnimalNpc>,
        snowmen: List<SnowmanEntity>,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        elapsedMs: Long,
        butlerWorldX: Float,
        butlerWorldY: Float,
        butlerFacingRight: Boolean,
        butlerAnimName: String,
        butlerAnimElapsedMs: Long,
        camX: Float,
        visibleW: Float,
        tier: Int,
        tierPointLights: Int,
        maxPointLights: Int,
        includeDirectionalLight: Boolean,
        includePointLights: Boolean,
        excludeSelf: Boolean,
        rainLenScale: Float,
        rainSoftBoost: Float
    ) {
        // 1. Butler Ratatoskr.
        if (butlerWorldX + SHADOW_CULL_PAD_WORLD >= camX &&
            butlerWorldX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val butlerReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = butlerWorldX,
                feetWorldY = butlerWorldY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitLivingCharacterShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                atlas = spriteBundle?.butlerAtlas,
                worldX = butlerWorldX,
                worldY = butlerWorldY,
                facingRight = butlerFacingRight,
                animName = butlerAnimName,
                animElapsedMs = butlerAnimElapsedMs,
                fallbackWWorld = 34f,
                fallbackHWorld = 48f,
                receiverGroundY = butlerReceiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = world.nestShelter.isInsideShelter(butlerWorldX, butlerWorldY - 8f),
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 2. Erebus penjaga Outbox.
        if (world.erebusX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.erebusX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val erebusReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.erebusX,
                feetWorldY = world.erebusY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitLivingCharacterShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                atlas = spriteBundle?.erebusAtlas,
                worldX = world.erebusX,
                worldY = world.erebusY,
                facingRight = playerPose.x >= world.erebusX,
                animName = "idle",
                animElapsedMs = elapsedMs,
                fallbackWWorld = 38f,
                fallbackHWorld = 54f,
                receiverGroundY = erebusReceiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = false,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 3. Hearth Bot penghangat musim salju.
        if (hearthActive &&
            world.hearthBotX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.hearthBotX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val hearthReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.hearthBotX,
                feetWorldY = world.hearthBotY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitLivingCharacterShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                atlas = spriteBundle?.hearthBotAtlas,
                worldX = world.hearthBotX,
                worldY = world.hearthBotY,
                facingRight = true,
                animName = "idle",
                animElapsedMs = elapsedMs,
                fallbackWWorld = 36f,
                fallbackHWorld = 46f,
                receiverGroundY = hearthReceiverY,
                hearthActive = true,
                isWinterSnow = isWinterSnow,
                maxPointLights = 0,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = world.nestShelter.isInsideShelter(
                    world.hearthBotX,
                    world.hearthBotY - 8f
                ),
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 4. Bot agen di seluruh bilik Neraka, Bumi, & Surga.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            if (node.pedestalX + SHADOW_CULL_PAD_WORLD < camX ||
                node.pedestalX - SHADOW_CULL_PAD_WORLD > camX + visibleW
            ) {
                continue
            }
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = node.pedestalX,
                feetWorldY = node.pedestalY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val botAtlas = spriteBundle?.characterForSkin(node.assignedSkin)
            val animKey = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
            emitLivingCharacterShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                atlas = botAtlas,
                worldX = node.pedestalX,
                worldY = node.pedestalY,
                facingRight = node.doorX >= node.pedestalX,
                animName = animKey,
                animElapsedMs = elapsedMs + node.slotIndex * 170L,
                fallbackWWorld = 34f,
                fallbackHWorld = 48f,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = false,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 5. Seluruh hewan NPC (daratan & naga terbang).
        for (i in animalNpcs.indices) {
            val animal = animalNpcs[i]
            if (animal.x + SHADOW_CULL_PAD_WORLD < camX ||
                animal.x - SHADOW_CULL_PAD_WORLD > camX + visibleW
            ) {
                continue
            }
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = animal.x,
                feetWorldY = animal.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val animalAtlas = spriteBundle?.ambientAnimalAtlas(animal.spriteId)
            val isDragon = animal.spriteId.contains("dragon")
            emitLivingCharacterShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                atlas = animalAtlas,
                worldX = animal.x,
                worldY = animal.y,
                facingRight = animal.facingRight,
                animName = animal.animName,
                animElapsedMs = animal.animElapsedMs,
                fallbackWWorld = if (isDragon) 54f else 28f,
                fallbackHWorld = if (isDragon) 38f else 26f,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = world.nestShelter.isInsideShelter(animal.x, animal.y - 6f),
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }

        // 6. Entitas Snowman aktif di Bumi.
        val snowmanPointLights = if (tier >= 3) tierPointLights else if (includePointLights && tier == 2) 1 else 0
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active || sm.buildProgress <= 0.05f) continue
            if (sm.x + SHADOW_CULL_PAD_WORLD < camX ||
                sm.x - SHADOW_CULL_PAD_WORLD > camX + visibleW
            ) {
                continue
            }
            val sizeScale = sm.buildProgress.coerceIn(0.42f, 1f) * (1f - sm.meltProgress.coerceIn(0f, 0.78f))
            val smW = 26f * sizeScale
            val smH = 44f * sizeScale
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = sm.x,
                feetWorldY = sm.groundY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            emitBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = sm.x - smW * 0.5f,
                boxTopWorld = sm.groundY - smH,
                boxWWorld = smW,
                boxHWorld = smH,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = snowmanPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = world.nestShelter.isInsideShelter(sm.x, sm.groundY - 6f),
                lengthMultiplier = 1.15f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }
    }

    private fun drawDoorShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tileset: LoadedTilesetAtlas?,
        doorPropKey: String,
        doorX: Float,
        doorY: Float,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        emitContactAo: Boolean = true,
        rainLenScale: Float,
        rainSoftBoost: Float
    ) {
        val doorEntry = tileset?.spec?.props?.get(doorPropKey) ?: tileset?.spec?.props?.get("door")
        val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = doorX,
            feetWorldY = doorY,
            isWaterFrozen = ctx.isLakeFrozen
        )
        if (tileset != null && doorEntry != null && doorEntry.frames.isNotEmpty()) {
            val frameIndex = doorEntry.frames[0]
            val propW = doorEntry.w
            val propH = doorEntry.h
            val propsCols = maxOf(1, tileset.propsSheet.width / maxOf(1, propW))
            val col = frameIndex % propsCols
            val row = frameIndex / propsCols
            val leftWorld = doorX - doorEntry.anchor.x.toFloat()
            val topWorld = doorY - doorEntry.anchor.y.toFloat()
            emitAtlasCellEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                sheet = tileset.propsSheet,
                srcX = col * propW,
                srcY = row * propH,
                srcW = propW,
                srcH = propH,
                worldLeft = leftWorld,
                worldTop = topWorld,
                worldW = propW.toFloat(),
                worldH = propH.toFloat(),
                anchorWorldX = doorX,
                anchorWorldY = doorY,
                flipXSign = 1f,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = true,
                excludeSelf = true,
                clipToShelterInterior = false,
                lengthMultiplier = 1.15f,
                contactRadiusScale = 0.44f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost,
                emitContactAo = emitContactAo
            )
        } else {
            emitBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = doorX - 14f,
                boxTopWorld = doorY - 44f,
                boxWWorld = 28f,
                boxHWorld = 44f,
                receiverGroundY = receiverY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = true,
                excludeSelf = true,
                clipToShelterInterior = false,
                lengthMultiplier = 1.12f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost,
                emitContactAo = emitContactAo
            )
        }
    }

    private fun drawSanctuaryAndShoreProps(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        elapsedMs: Long,
        camX: Float,
        visibleW: Float,
        rainLenScale: Float,
        rainSoftBoost: Float
    ) {
        val tier = ctx.features.shadowQualityTier
        val secondaryPropPointLights = if (tier >= 3) maxPointLights else 0
        val emitSecondaryAo = tier >= 3

        if (world.nestX + SANCTUARY_CULL_PAD_WORLD >= camX &&
            world.nestX - SANCTUARY_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val shelterReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.nestX,
                feetWorldY = world.nestY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val shelterAtlas = spriteBundle?.npcNestShelterAtlas
            if (shelterAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = shelterAtlas,
                    worldX = world.nestX,
                    worldY = world.nestY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = shelterReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.24f,
                    contactRadiusScale = 0.45f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            } else {
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = world.nestX - 110f,
                    boxTopWorld = world.nestY - 104f,
                    boxWWorld = 220f,
                    boxHWorld = 104f,
                    receiverGroundY = shelterReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.20f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            }

            val nestAtlas = spriteBundle?.npcNestAtlas
            if (nestAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = nestAtlas,
                    worldX = world.nestX,
                    worldY = world.nestY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = shelterReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = secondaryPropPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = true,
                    lengthMultiplier = 1.0f,
                    contactRadiusScale = 0.45f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost,
                    emitContactAo = emitSecondaryAo
                )
            }
        }

        if (world.diningX + SANCTUARY_CULL_PAD_WORLD >= camX &&
            world.diningX - SANCTUARY_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val diningReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.diningX,
                feetWorldY = world.diningY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val diningAtlas = spriteBundle?.npcDiningAtlas
            if (diningAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = diningAtlas,
                    worldX = world.diningX,
                    worldY = world.diningY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = diningReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.15f,
                    contactRadiusScale = 0.45f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            } else {
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = world.diningX - 70f,
                    boxTopWorld = world.diningY - 40f,
                    boxWWorld = 140f,
                    boxHWorld = 40f,
                    receiverGroundY = diningReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = maxPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.12f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost
                )
            }
        }

        if (world.lakeDockX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.lakeDockX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val dockReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.lakeDockX,
                feetWorldY = world.lakeDockY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val dockAtlas = spriteBundle?.lakeDockAtlas
            if (dockAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = dockAtlas,
                    worldX = world.lakeDockX,
                    worldY = world.lakeDockY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = dockReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = secondaryPropPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.12f,
                    contactRadiusScale = 0.45f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost,
                    emitContactAo = emitSecondaryAo
                )
            } else {
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = world.lakeDockX - 32f,
                    boxTopWorld = world.lakeDockY - 24f,
                    boxWWorld = 64f,
                    boxHWorld = 24f,
                    receiverGroundY = dockReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = secondaryPropPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = false,
                    lengthMultiplier = 1.10f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost,
                    emitContactAo = emitSecondaryAo
                )
            }
        }

        if (world.fishingRackX + SHADOW_CULL_PAD_WORLD >= camX &&
            world.fishingRackX - SHADOW_CULL_PAD_WORLD <= camX + visibleW
        ) {
            val rackReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = world.fishingRackX,
                feetWorldY = world.fishingRackY,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val rackInsideShelter = world.nestShelter.isInsideShelter(
                world.fishingRackX,
                world.fishingRackY - 8f
            )
            val rackAtlas = spriteBundle?.fishingRackAtlas
            if (rackAtlas != null) {
                emitSpriteEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    loaded = rackAtlas,
                    worldX = world.fishingRackX,
                    worldY = world.fishingRackY,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    receiverGroundY = rackReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = secondaryPropPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = rackInsideShelter,
                    lengthMultiplier = 1.08f,
                    contactRadiusScale = 0.42f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost,
                    emitContactAo = emitSecondaryAo
                )
            } else {
                emitBoxEntityShadows(
                    drawScope = drawScope,
                    ctx = ctx,
                    world = world,
                    boxLeftWorld = world.fishingRackX - 22f,
                    boxTopWorld = world.fishingRackY - 58f,
                    boxWWorld = 44f,
                    boxHWorld = 58f,
                    receiverGroundY = rackReceiverY,
                    hearthActive = hearthActive,
                    isWinterSnow = isWinterSnow,
                    maxPointLights = secondaryPropPointLights,
                    includeDirectionalLight = true,
                    excludeSelf = true,
                    clipToShelterInterior = rackInsideShelter,
                    lengthMultiplier = 1.08f,
                    rainLenScale = rainLenScale,
                    rainSoftBoost = rainSoftBoost,
                    emitContactAo = emitSecondaryAo
                )
            }
        }
    }

    private fun drawLightweightBushShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        bushCenterX: Float,
        receiverGroundY: Float,
        tileSize: Float,
        isWinterSnow: Boolean,
        scale: Float,
        rainLenScale: Float,
        tier: Int
    ) {
        val zone = world.zoneBounds.zoneAtWorldX(bushCenterX)
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = bushCenterX,
            occluderMidY = receiverGroundY - tileSize * 0.4f,
            groundClearanceWorld = 0f,
            zone = zone,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = false,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY,
            maxPointLights = 0,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = true
        )
        if (!scratchLights.dirActive || scratchLights.dirAlpha <= 0.01f) return
        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = zone,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )
        applyTierAmbientRichness(tier = tier, outRgb = scratchAmbientRgb)
        val castOffset = scratchLights.dirSlopeX * 8f * rainLenScale * scale
        drawSingleCastPatch(
            drawScope = drawScope,
            centerX = (bushCenterX - ctx.cameraOriginX) * scale + castOffset,
            groundScreenY = (receiverGroundY - ctx.cameraOriginY) * scale,
            radiusX = tileSize * 0.48f * scale,
            radiusY = 5.5f * scale,
            alpha = (scratchLights.dirAlpha * tierAlphaMultiplier(tier) * 0.65f).coerceIn(0f, 0.56f),
            ambientRgb = scratchAmbientRgb,
            platLeftPx = UNBOUNDED_CLIP_LEFT,
            platRightPx = UNBOUNDED_CLIP_RIGHT,
            isFloating = false
        )
    }

    private fun emitLivingCharacterShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        atlas: LoadedCharacterAtlas?,
        worldX: Float,
        worldY: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        fallbackWWorld: Float,
        fallbackHWorld: Float,
        receiverGroundY: Float,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        includeDirectionalLight: Boolean,
        excludeSelf: Boolean,
        clipToShelterInterior: Boolean,
        rainLenScale: Float,
        rainSoftBoost: Float
    ) {
        if (atlas != null) {
            emitSpriteEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = atlas,
                worldX = worldX,
                worldY = worldY,
                facingRight = facingRight,
                animName = animName,
                animElapsedMs = animElapsedMs,
                receiverGroundY = receiverGroundY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = clipToShelterInterior,
                lengthMultiplier = 1.12f,
                contactRadiusScale = 0.28f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        } else {
            emitBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = worldX - fallbackWWorld * 0.5f,
                boxTopWorld = worldY - fallbackHWorld,
                boxWWorld = fallbackWWorld,
                boxHWorld = fallbackHWorld,
                receiverGroundY = receiverGroundY,
                hearthActive = hearthActive,
                isWinterSnow = isWinterSnow,
                maxPointLights = maxPointLights,
                includeDirectionalLight = includeDirectionalLight,
                excludeSelf = excludeSelf,
                clipToShelterInterior = clipToShelterInterior,
                lengthMultiplier = 1.12f,
                rainLenScale = rainLenScale,
                rainSoftBoost = rainSoftBoost
            )
        }
    }

    private fun emitSpriteEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        worldY: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        receiverGroundY: Float,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        includeDirectionalLight: Boolean,
        excludeSelf: Boolean,
        clipToShelterInterior: Boolean,
        lengthMultiplier: Float,
        contactRadiusScale: Float,
        rainLenScale: Float,
        rainSoftBoost: Float,
        emitContactAo: Boolean = true
    ) {
        val atlas = loaded.atlas
        val clip = selectAnimation(atlas, animName)
        val frameIndex = if (clip != null) {
            SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs)
        } else {
            0
        }
        val cols = maxOf(1, atlas.columns)
        val col = frameIndex % cols
        val row = frameIndex / cols
        val frameW = atlas.frameWidth
        val frameH = atlas.frameHeight
        val worldLeft = if (facingRight) {
            worldX - atlas.anchor.x.toFloat()
        } else {
            worldX - (frameW - atlas.anchor.x).toFloat()
        }
        val worldTop = worldY - atlas.anchor.y.toFloat()

        emitAtlasCellEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            sheet = loaded.bodySheet,
            srcX = col * frameW,
            srcY = row * frameH,
            srcW = frameW,
            srcH = frameH,
            worldLeft = worldLeft,
            worldTop = worldTop,
            worldW = frameW.toFloat(),
            worldH = frameH.toFloat(),
            anchorWorldX = worldX,
            anchorWorldY = worldY,
            flipXSign = if (facingRight) 1f else -1f,
            receiverGroundY = receiverGroundY,
            hearthActive = hearthActive,
            isWinterSnow = isWinterSnow,
            maxPointLights = maxPointLights,
            includeDirectionalLight = includeDirectionalLight,
            excludeSelf = excludeSelf,
            clipToShelterInterior = clipToShelterInterior,
            lengthMultiplier = lengthMultiplier,
            contactRadiusScale = contactRadiusScale,
            rainLenScale = rainLenScale,
            rainSoftBoost = rainSoftBoost,
            emitContactAo = emitContactAo
        )
    }

    private fun emitAtlasCellEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        sheet: ImageBitmap,
        srcX: Int,
        srcY: Int,
        srcW: Int,
        srcH: Int,
        worldLeft: Float,
        worldTop: Float,
        worldW: Float,
        worldH: Float,
        anchorWorldX: Float,
        anchorWorldY: Float,
        flipXSign: Float,
        receiverGroundY: Float,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        includeDirectionalLight: Boolean,
        excludeSelf: Boolean,
        clipToShelterInterior: Boolean,
        lengthMultiplier: Float,
        contactRadiusScale: Float,
        rainLenScale: Float,
        rainSoftBoost: Float,
        emitContactAo: Boolean = true
    ) {
        val zone = world.zoneBounds.zoneAtWorldX(anchorWorldX)
        val groundClearance = (receiverGroundY - anchorWorldY).coerceAtLeast(0f)
        val midY = worldTop + worldH * 0.52f

        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = anchorWorldX,
            occluderMidY = midY,
            groundClearanceWorld = groundClearance,
            zone = zone,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = hearthActive,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY - 12f,
            maxPointLights = maxPointLights,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = includeDirectionalLight
        )

        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = zone,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )

        val scale = ctx.worldScale.coerceAtLeast(0.25f)
        val camX = ctx.cameraOriginX
        val camY = ctx.cameraOriginY
        val bMinX = (worldLeft - camX) * scale
        val bMinY = (worldTop - camY) * scale
        val bW = worldW * scale
        val bH = worldH * scale
        val anchorScreenX = (anchorWorldX - camX) * scale
        val receiverScreenY = (receiverGroundY - camY) * scale
        val tier = ctx.features.shadowQualityTier
        resolveQualityParams(ctx = ctx, tier = tier, outParams = scratchQualityParams)
        applyTierAmbientRichness(tier = tier, outRgb = scratchAmbientRgb)
        val tierReachScale = tierReachMultiplier(tier)
        val conePadScale = tierConePadMultiplier(tier)
        val alphaMult = tierAlphaMultiplier(tier)
        val groundStripScale = tierGroundStripWorld(tier) * scale
        val featherPx = PLATFORM_FEATHER_WORLD_PX * scale

        val isFloating = DirectionalShadowMath.findFloatingPlatformBounds(
            world = world,
            worldX = anchorWorldX,
            receiverGroundY = receiverGroundY,
            outBounds = scratchPlatBounds
        )
        val platLeftPx = if (isFloating) (scratchPlatBounds[0] - camX) * scale else UNBOUNDED_CLIP_LEFT
        val platRightPx = if (isFloating) (scratchPlatBounds[1] - camX) * scale else UNBOUNDED_CLIP_RIGHT

        val elevFactor = 1f + (1f - ctx.sunElev.coerceIn(0f, 1f)) * 0.85f
        val maxDirectionalCastPx = (bH * lengthMultiplier * elevFactor * rainLenScale * tierReachScale)
            .coerceIn(MIN_CAST_LEN_WORLD * scale, MAX_CAST_LEN_WORLD * scale * tierReachScale)

        val shelterClip = if (clipToShelterInterior) {
            val s = world.nestShelter
            scratchShelterWall[0] = (s.leftWallX + 4f - camX) * scale
            scratchShelterWall[1] = (s.roofPeakY + 4f - camY) * scale
            scratchShelterWall[2] = (s.rightWallX - 4f - camX) * scale
            scratchShelterWall[3] = (s.floorY + groundStripScale - camY) * scale
            scratchShelterWall
        } else {
            null
        }

        val executor = agslExecutor
        if (executor != null && executor.isReady) {
            if (scratchLights.dirActive && scratchLights.dirAlpha > 0.01f) {
                val softness = (scratchLights.dirSoftness + rainSoftBoost).coerceIn(0.10f, 0.95f)
                computeDirectionalSweepBounds(
                    bMinX = bMinX,
                    bMinY = bMinY,
                    bW = bW,
                    bH = bH,
                    rayDirX = scratchLights.dirX,
                    rayDirY = scratchLights.dirY,
                    maxCastLenPx = maxDirectionalCastPx,
                    groundScreenY = receiverScreenY,
                    groundStripScale = groundStripScale,
                    padPx = MAX_CONE_PAD_WORLD * scale * conePadScale,
                    viewportW = ctx.viewportW,
                    viewportH = ctx.viewportH,
                    outBounds = scratchSweepBounds
                )
                if (scratchSweepBounds[2] > scratchSweepBounds[0] + 1f &&
                    scratchSweepBounds[3] > scratchSweepBounds[1] + 1f
                ) {
                    executor.drawVolumetricSpriteShadow(
                        drawScope = drawScope,
                        sheet = sheet,
                        srcX = srcX.toFloat(),
                        srcY = srcY.toFloat(),
                        srcW = srcW.toFloat(),
                        srcH = srcH.toFloat(),
                        bMinX = bMinX,
                        bMinY = bMinY,
                        bW = bW,
                        bH = bH,
                        lightVecX = scratchLights.dirX,
                        lightVecY = scratchLights.dirY,
                        maxCastLenPx = maxDirectionalCastPx,
                        groundScreenY = receiverScreenY,
                        isRadial = false,
                        minTFloorPx = if (excludeSelf) 1.5f * scale else 0f,
                        flipXSign = flipXSign,
                        excludeSelf = excludeSelf,
                        baseAlpha = (scratchLights.dirAlpha * alphaMult).coerceIn(0f, 0.94f),
                        softness = softness,
                        lightRadiusPx = maxDirectionalCastPx,
                        worldScale = scale,
                        platLeftPx = platLeftPx,
                        platRightPx = platRightPx,
                        featherPx = featherPx,
                        groundStripScale = groundStripScale,
                        ambientRgb = scratchAmbientRgb,
                        qualityParams = scratchQualityParams,
                        drawBounds = scratchSweepBounds,
                        shelterClip = shelterClip
                    )
                }

                // Oklusi kontak halus tepat di telapak agar entitas terasa menapak lantai solid (EXTREME & MAX).
                if (emitContactAo && tier >= 2 && groundClearance < MAX_CONTACT_CLEARANCE_WORLD) {
                    val contactFactor = 1f - (groundClearance / MAX_CONTACT_CLEARANCE_WORLD).coerceIn(0f, 1f)
                    val rx = max(bW * contactRadiusScale, 12f * scale)
                    val ry = max(rx * 0.28f, 4.5f * scale)
                    val castVecX = scratchLights.dirSlopeX * 14f * scale
                    val castVecY = 3.5f * scale
                    val contactAlpha = (scratchLights.dirAlpha * tierContactAoFactor(tier) * contactFactor)
                        .coerceIn(0f, 0.78f)
                    drawContactAoPatch(
                        drawScope = drawScope,
                        executor = executor,
                        originX = anchorScreenX,
                        originY = receiverScreenY,
                        castVecX = castVecX,
                        castVecY = castVecY,
                        rx = rx,
                        ry = ry,
                        softness = softness,
                        alpha = contactAlpha,
                        ambientRgb = scratchAmbientRgb,
                        platLeftPx = platLeftPx,
                        platRightPx = platRightPx,
                        isFloating = isFloating,
                        viewportW = ctx.viewportW,
                        viewportH = ctx.viewportH
                    )
                }
            }

            // Proyeksi radial sumber cahaya lokal (Obor menyala & Api Unggun Hearth Bot).
            drawPointLightsForSprite(
                drawScope = drawScope,
                executor = executor,
                lights = scratchLights,
                sheet = sheet,
                srcX = srcX.toFloat(),
                srcY = srcY.toFloat(),
                srcW = srcW.toFloat(),
                srcH = srcH.toFloat(),
                bMinX = bMinX,
                bMinY = bMinY,
                bW = bW,
                bH = bH,
                camX = camX,
                camY = camY,
                scale = scale,
                groundScreenY = receiverScreenY,
                flipXSign = flipXSign,
                excludeSelf = excludeSelf,
                platLeftPx = platLeftPx,
                platRightPx = platRightPx,
                featherPx = featherPx,
                groundStripScale = groundStripScale,
                ambientRgb = scratchAmbientRgb,
                qualityParams = scratchQualityParams,
                tierReachScale = tierReachScale,
                conePadScale = conePadScale,
                viewportW = ctx.viewportW,
                viewportH = ctx.viewportH,
                shelterClip = shelterClip
            )
            return
        }

        // Jalur fallback Canvas (API < 33 atau shader unavailable): BlendMode.Multiply murni.
        if (scratchLights.dirActive && scratchLights.dirAlpha > 0.01f) {
            drawFallbackVolumetricWedge(
                drawScope = drawScope,
                bMinX = bMinX,
                bMinY = bMinY,
                bW = bW,
                bH = bH,
                dirX = scratchLights.dirX,
                dirY = scratchLights.dirY,
                castLenPx = maxDirectionalCastPx,
                groundScreenY = receiverScreenY,
                alpha = scratchLights.dirAlpha,
                ambientRgb = scratchAmbientRgb,
                platLeftPx = platLeftPx,
                platRightPx = platRightPx,
                isFloating = isFloating,
                scale = scale
            )
        }
        drawFallbackPointLights(
            drawScope = drawScope,
            lights = scratchLights,
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            camX = camX,
            camY = camY,
            groundScreenY = receiverScreenY,
            ambientRgb = scratchAmbientRgb,
            platLeftPx = platLeftPx,
            platRightPx = platRightPx,
            isFloating = isFloating,
            scale = scale
        )
    }

    private fun emitBoxEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        boxLeftWorld: Float,
        boxTopWorld: Float,
        boxWWorld: Float,
        boxHWorld: Float,
        receiverGroundY: Float,
        hearthActive: Boolean,
        isWinterSnow: Boolean,
        maxPointLights: Int,
        includeDirectionalLight: Boolean,
        excludeSelf: Boolean,
        clipToShelterInterior: Boolean,
        lengthMultiplier: Float,
        rainLenScale: Float,
        rainSoftBoost: Float,
        emitContactAo: Boolean = true
    ) {
        val centerX = boxLeftWorld + boxWWorld * 0.5f
        val botY = boxTopWorld + boxHWorld
        val midY = boxTopWorld + boxHWorld * 0.5f
        val zone = world.zoneBounds.zoneAtWorldX(centerX)
        val groundClearance = (receiverGroundY - botY).coerceAtLeast(0f)

        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = centerX,
            occluderMidY = midY,
            groundClearanceWorld = groundClearance,
            zone = zone,
            sunAngleRad = ctx.sunAngleRad,
            sunElev = ctx.sunElev,
            rainIntensity = ctx.weatherRainIntensity,
            isWinterSnow = isWinterSnow,
            torches = world.torches,
            hearthLightActive = hearthActive,
            hearthLightX = world.hearthBotX,
            hearthLightY = world.hearthBotY - 12f,
            maxPointLights = maxPointLights,
            out = scratchLights,
            torchLitStates = ctx.torchLitStates,
            includeDirectionalLight = includeDirectionalLight
        )

        DirectionalShadowMath.resolveMultiplyAmbientTint(
            zone = zone,
            sunElev = ctx.sunElev,
            isWinterSnow = isWinterSnow,
            outRgb = scratchAmbientRgb
        )

        val scale = ctx.worldScale.coerceAtLeast(0.25f)
        val camX = ctx.cameraOriginX
        val camY = ctx.cameraOriginY
        val bMinX = (boxLeftWorld - camX) * scale
        val bMinY = (boxTopWorld - camY) * scale
        val bW = boxWWorld * scale
        val bH = boxHWorld * scale
        val anchorScreenX = (centerX - camX) * scale
        val receiverScreenY = (receiverGroundY - camY) * scale
        val tier = ctx.features.shadowQualityTier
        resolveQualityParams(ctx = ctx, tier = tier, outParams = scratchQualityParams)
        applyTierAmbientRichness(tier = tier, outRgb = scratchAmbientRgb)
        val tierReachScale = tierReachMultiplier(tier)
        val conePadScale = tierConePadMultiplier(tier)
        val alphaMult = tierAlphaMultiplier(tier)
        val groundStripScale = tierGroundStripWorld(tier) * scale
        val featherPx = PLATFORM_FEATHER_WORLD_PX * scale

        val isFloating = DirectionalShadowMath.findFloatingPlatformBounds(
            world = world,
            worldX = centerX,
            receiverGroundY = receiverGroundY,
            outBounds = scratchPlatBounds
        )
        val platLeftPx = if (isFloating) (scratchPlatBounds[0] - camX) * scale else UNBOUNDED_CLIP_LEFT
        val platRightPx = if (isFloating) (scratchPlatBounds[1] - camX) * scale else UNBOUNDED_CLIP_RIGHT

        val elevFactor = 1f + (1f - ctx.sunElev.coerceIn(0f, 1f)) * 0.85f
        val maxDirectionalCastPx = (max(bH, 42f * scale) * lengthMultiplier * elevFactor * rainLenScale * tierReachScale)
            .coerceIn(MIN_CAST_LEN_WORLD * scale, MAX_CAST_LEN_WORLD * scale * tierReachScale)

        val shelterClip = if (clipToShelterInterior) {
            val s = world.nestShelter
            scratchShelterWall[0] = (s.leftWallX + 4f - camX) * scale
            scratchShelterWall[1] = (s.roofPeakY + 4f - camY) * scale
            scratchShelterWall[2] = (s.rightWallX - 4f - camX) * scale
            scratchShelterWall[3] = (s.floorY + groundStripScale - camY) * scale
            scratchShelterWall
        } else {
            null
        }

        val executor = agslExecutor
        if (executor != null && executor.isReady) {
            if (scratchLights.dirActive && scratchLights.dirAlpha > 0.01f) {
                val softness = (scratchLights.dirSoftness + rainSoftBoost).coerceIn(0.10f, 0.95f)
                computeDirectionalSweepBounds(
                    bMinX = bMinX,
                    bMinY = bMinY,
                    bW = bW,
                    bH = bH,
                    rayDirX = scratchLights.dirX,
                    rayDirY = scratchLights.dirY,
                    maxCastLenPx = maxDirectionalCastPx,
                    groundScreenY = receiverScreenY,
                    groundStripScale = groundStripScale,
                    padPx = MAX_CONE_PAD_WORLD * scale * conePadScale,
                    viewportW = ctx.viewportW,
                    viewportH = ctx.viewportH,
                    outBounds = scratchSweepBounds
                )
                if (scratchSweepBounds[2] > scratchSweepBounds[0] + 1f &&
                    scratchSweepBounds[3] > scratchSweepBounds[1] + 1f
                ) {
                    executor.drawVolumetricBoxShadow(
                        drawScope = drawScope,
                        bMinX = bMinX,
                        bMinY = bMinY,
                        bW = bW,
                        bH = bH,
                        lightVecX = scratchLights.dirX,
                        lightVecY = scratchLights.dirY,
                        maxCastLenPx = maxDirectionalCastPx,
                        groundScreenY = receiverScreenY,
                        isRadial = false,
                        minTFloorPx = if (excludeSelf) 1.5f * scale else 0f,
                        excludeSelf = excludeSelf,
                        baseAlpha = (scratchLights.dirAlpha * alphaMult).coerceIn(0f, 0.94f),
                        softness = softness,
                        lightRadiusPx = maxDirectionalCastPx,
                        worldScale = scale,
                        platLeftPx = platLeftPx,
                        platRightPx = platRightPx,
                        featherPx = featherPx,
                        groundStripScale = groundStripScale,
                        ambientRgb = scratchAmbientRgb,
                        qualityParams = scratchQualityParams,
                        drawBounds = scratchSweepBounds,
                        shelterClip = shelterClip
                    )
                }

                if (emitContactAo && tier >= 2 && groundClearance < MAX_CONTACT_CLEARANCE_WORLD) {
                    val contactFactor = 1f - (groundClearance / MAX_CONTACT_CLEARANCE_WORLD).coerceIn(0f, 1f)
                    val rx = max(bW * 0.48f, 12f * scale)
                    val ry = max(4.5f * scale, min(bW * 0.14f, 10f * scale))
                    val contactAlpha = (scratchLights.dirAlpha * tierContactAoFactor(tier) * 0.92f * contactFactor)
                        .coerceIn(0f, 0.74f)
                    drawContactAoPatch(
                        drawScope = drawScope,
                        executor = executor,
                        originX = anchorScreenX,
                        originY = receiverScreenY,
                        castVecX = scratchLights.dirSlopeX * 14f * scale,
                        castVecY = 3.5f * scale,
                        rx = rx,
                        ry = ry,
                        softness = softness,
                        alpha = contactAlpha,
                        ambientRgb = scratchAmbientRgb,
                        platLeftPx = platLeftPx,
                        platRightPx = platRightPx,
                        isFloating = isFloating,
                        viewportW = ctx.viewportW,
                        viewportH = ctx.viewportH
                    )
                }
            }

            drawPointLightsForBox(
                drawScope = drawScope,
                executor = executor,
                lights = scratchLights,
                bMinX = bMinX,
                bMinY = bMinY,
                bW = bW,
                bH = bH,
                camX = camX,
                camY = camY,
                scale = scale,
                groundScreenY = receiverScreenY,
                excludeSelf = excludeSelf,
                platLeftPx = platLeftPx,
                platRightPx = platRightPx,
                featherPx = featherPx,
                groundStripScale = groundStripScale,
                ambientRgb = scratchAmbientRgb,
                qualityParams = scratchQualityParams,
                tierReachScale = tierReachScale,
                conePadScale = conePadScale,
                viewportW = ctx.viewportW,
                viewportH = ctx.viewportH,
                shelterClip = shelterClip
            )
            return
        }

        if (scratchLights.dirActive && scratchLights.dirAlpha > 0.01f) {
            drawFallbackVolumetricWedge(
                drawScope = drawScope,
                bMinX = bMinX,
                bMinY = bMinY,
                bW = bW,
                bH = bH,
                dirX = scratchLights.dirX,
                dirY = scratchLights.dirY,
                castLenPx = maxDirectionalCastPx,
                groundScreenY = receiverScreenY,
                alpha = scratchLights.dirAlpha,
                ambientRgb = scratchAmbientRgb,
                platLeftPx = platLeftPx,
                platRightPx = platRightPx,
                isFloating = isFloating,
                scale = scale
            )
        }
        drawFallbackPointLights(
            drawScope = drawScope,
            lights = scratchLights,
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            camX = camX,
            camY = camY,
            groundScreenY = receiverScreenY,
            ambientRgb = scratchAmbientRgb,
            platLeftPx = platLeftPx,
            platRightPx = platRightPx,
            isFloating = isFloating,
            scale = scale
        )
    }

    private fun drawPointLightsForSprite(
        drawScope: DrawScope,
        executor: VolumetricShadowBackend,
        lights: ResolvedShadowLights,
        sheet: ImageBitmap,
        srcX: Float,
        srcY: Float,
        srcW: Float,
        srcH: Float,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        camX: Float,
        camY: Float,
        scale: Float,
        groundScreenY: Float,
        flipXSign: Float,
        excludeSelf: Boolean,
        platLeftPx: Float,
        platRightPx: Float,
        featherPx: Float,
        groundStripScale: Float,
        ambientRgb: FloatArray,
        qualityParams: FloatArray,
        tierReachScale: Float,
        conePadScale: Float,
        viewportW: Float,
        viewportH: Float,
        shelterClip: FloatArray?
    ) {
        if (lights.pointCount <= 0) return
        drawSinglePointLightSprite(
            drawScope, executor, lights.point0, sheet, srcX, srcY, srcW, srcH,
            bMinX, bMinY, bW, bH, camX, camY, scale, groundScreenY, flipXSign, excludeSelf,
            platLeftPx, platRightPx, featherPx, groundStripScale, ambientRgb, qualityParams,
            tierReachScale, conePadScale, viewportW, viewportH, shelterClip
        )
        if (lights.pointCount >= 2) {
            drawSinglePointLightSprite(
                drawScope, executor, lights.point1, sheet, srcX, srcY, srcW, srcH,
                bMinX, bMinY, bW, bH, camX, camY, scale, groundScreenY, flipXSign, excludeSelf,
                platLeftPx, platRightPx, featherPx, groundStripScale, ambientRgb, qualityParams,
                tierReachScale, conePadScale, viewportW, viewportH, shelterClip
            )
        }
    }

    private fun drawSinglePointLightSprite(
        drawScope: DrawScope,
        executor: VolumetricShadowBackend,
        pt: ResolvedPointLight,
        sheet: ImageBitmap,
        srcX: Float,
        srcY: Float,
        srcW: Float,
        srcH: Float,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        camX: Float,
        camY: Float,
        scale: Float,
        groundScreenY: Float,
        flipXSign: Float,
        excludeSelf: Boolean,
        platLeftPx: Float,
        platRightPx: Float,
        featherPx: Float,
        groundStripScale: Float,
        ambientRgb: FloatArray,
        qualityParams: FloatArray,
        tierReachScale: Float,
        conePadScale: Float,
        viewportW: Float,
        viewportH: Float,
        shelterClip: FloatArray?
    ) {
        if (!pt.active || pt.alpha <= 0.01f) return
        val lx = (pt.lightWorldX - camX) * scale
        val ly = (pt.lightWorldY - camY) * scale
        val lightRadiusPx = max(pt.radiusWorld * scale, 36f * scale)
        val maxCastLenPx = min(lightRadiusPx * 0.92f, max(bH * 1.40f, 110f * scale) * tierReachScale)
        computeRadialSweepBounds(
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            lightX = lx,
            lightY = ly,
            lightRadiusPx = lightRadiusPx,
            maxCastLenPx = maxCastLenPx,
            groundScreenY = groundScreenY,
            groundStripScale = groundStripScale,
            padPx = MAX_CONE_PAD_WORLD * scale * conePadScale,
            viewportW = viewportW,
            viewportH = viewportH,
            outBounds = scratchSweepBounds
        )
        if (scratchSweepBounds[2] <= scratchSweepBounds[0] + 1f ||
            scratchSweepBounds[3] <= scratchSweepBounds[1] + 1f
        ) {
            return
        }
        executor.drawVolumetricSpriteShadow(
            drawScope = drawScope,
            sheet = sheet,
            srcX = srcX,
            srcY = srcY,
            srcW = srcW,
            srcH = srcH,
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            lightVecX = lx,
            lightVecY = ly,
            maxCastLenPx = maxCastLenPx,
            groundScreenY = groundScreenY,
            isRadial = true,
            minTFloorPx = 0f,
            flipXSign = flipXSign,
            excludeSelf = excludeSelf,
            baseAlpha = (pt.alpha * tierAlphaMultiplier(qualityParams[0].toInt())).coerceIn(0f, 0.94f),
            softness = pt.softness,
            lightRadiusPx = lightRadiusPx,
            worldScale = scale,
            platLeftPx = platLeftPx,
            platRightPx = platRightPx,
            featherPx = featherPx,
            groundStripScale = groundStripScale,
            ambientRgb = ambientRgb,
            qualityParams = qualityParams,
            drawBounds = scratchSweepBounds,
            shelterClip = shelterClip
        )
    }

    private fun drawPointLightsForBox(
        drawScope: DrawScope,
        executor: VolumetricShadowBackend,
        lights: ResolvedShadowLights,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        camX: Float,
        camY: Float,
        scale: Float,
        groundScreenY: Float,
        excludeSelf: Boolean,
        platLeftPx: Float,
        platRightPx: Float,
        featherPx: Float,
        groundStripScale: Float,
        ambientRgb: FloatArray,
        qualityParams: FloatArray,
        tierReachScale: Float,
        conePadScale: Float,
        viewportW: Float,
        viewportH: Float,
        shelterClip: FloatArray?
    ) {
        if (lights.pointCount <= 0) return
        drawSinglePointLightBox(
            drawScope, executor, lights.point0, bMinX, bMinY, bW, bH,
            camX, camY, scale, groundScreenY, excludeSelf, platLeftPx, platRightPx,
            featherPx, groundStripScale, ambientRgb, qualityParams, tierReachScale,
            conePadScale, viewportW, viewportH, shelterClip
        )
        if (lights.pointCount >= 2) {
            drawSinglePointLightBox(
                drawScope, executor, lights.point1, bMinX, bMinY, bW, bH,
                camX, camY, scale, groundScreenY, excludeSelf, platLeftPx, platRightPx,
                featherPx, groundStripScale, ambientRgb, qualityParams, tierReachScale,
                conePadScale, viewportW, viewportH, shelterClip
            )
        }
    }

    private fun drawSinglePointLightBox(
        drawScope: DrawScope,
        executor: VolumetricShadowBackend,
        pt: ResolvedPointLight,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        camX: Float,
        camY: Float,
        scale: Float,
        groundScreenY: Float,
        excludeSelf: Boolean,
        platLeftPx: Float,
        platRightPx: Float,
        featherPx: Float,
        groundStripScale: Float,
        ambientRgb: FloatArray,
        qualityParams: FloatArray,
        tierReachScale: Float,
        conePadScale: Float,
        viewportW: Float,
        viewportH: Float,
        shelterClip: FloatArray?
    ) {
        if (!pt.active || pt.alpha <= 0.01f) return
        val lx = (pt.lightWorldX - camX) * scale
        val ly = (pt.lightWorldY - camY) * scale
        val lightRadiusPx = max(pt.radiusWorld * scale, 36f * scale)
        val maxCastLenPx = min(lightRadiusPx * 0.92f, max(bH * 1.40f, 110f * scale) * tierReachScale)
        computeRadialSweepBounds(
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            lightX = lx,
            lightY = ly,
            lightRadiusPx = lightRadiusPx,
            maxCastLenPx = maxCastLenPx,
            groundScreenY = groundScreenY,
            groundStripScale = groundStripScale,
            padPx = MAX_CONE_PAD_WORLD * scale * conePadScale,
            viewportW = viewportW,
            viewportH = viewportH,
            outBounds = scratchSweepBounds
        )
        if (scratchSweepBounds[2] <= scratchSweepBounds[0] + 1f ||
            scratchSweepBounds[3] <= scratchSweepBounds[1] + 1f
        ) {
            return
        }
        executor.drawVolumetricBoxShadow(
            drawScope = drawScope,
            bMinX = bMinX,
            bMinY = bMinY,
            bW = bW,
            bH = bH,
            lightVecX = lx,
            lightVecY = ly,
            maxCastLenPx = maxCastLenPx,
            groundScreenY = groundScreenY,
            isRadial = true,
            minTFloorPx = 0f,
            excludeSelf = excludeSelf,
            baseAlpha = (pt.alpha * tierAlphaMultiplier(qualityParams[0].toInt())).coerceIn(0f, 0.94f),
            softness = pt.softness,
            lightRadiusPx = lightRadiusPx,
            worldScale = scale,
            platLeftPx = platLeftPx,
            platRightPx = platRightPx,
            featherPx = featherPx,
            groundStripScale = groundStripScale,
            ambientRgb = ambientRgb,
            qualityParams = qualityParams,
            drawBounds = scratchSweepBounds,
            shelterClip = shelterClip
        )
    }

    private fun drawContactAoPatch(
        drawScope: DrawScope,
        executor: VolumetricShadowBackend,
        originX: Float,
        originY: Float,
        castVecX: Float,
        castVecY: Float,
        rx: Float,
        ry: Float,
        softness: Float,
        alpha: Float,
        ambientRgb: FloatArray,
        platLeftPx: Float,
        platRightPx: Float,
        isFloating: Boolean,
        viewportW: Float,
        viewportH: Float
    ) {
        if (alpha <= 0.01f) return
        val padX = rx * 1.8f + abs(castVecX)
        val padY = ry * 2.2f + abs(castVecY)
        var left = (originX - padX).coerceIn(0f, viewportW)
        var right = (originX + padX).coerceIn(0f, viewportW)
        if (isFloating) {
            left = max(left, platLeftPx + 2f)
            right = min(right, platRightPx - 2f)
        }
        val top = (originY - padY).coerceIn(0f, viewportH)
        val bottom = (originY + padY).coerceIn(0f, viewportH)
        if (right <= left + 1f || bottom <= top + 1f) return

        executor.drawContactAo(
            drawScope = drawScope,
            originX = originX,
            originY = originY,
            castVecX = castVecX,
            castVecY = castVecY,
            rx = rx,
            ry = ry,
            softness = softness,
            alpha = alpha,
            ambientRgb = ambientRgb,
            left = left,
            top = top,
            right = right,
            bottom = bottom
        )
    }

    private fun drawFallbackPointLights(
        drawScope: DrawScope,
        lights: ResolvedShadowLights,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        camX: Float,
        camY: Float,
        groundScreenY: Float,
        ambientRgb: FloatArray,
        platLeftPx: Float,
        platRightPx: Float,
        isFloating: Boolean,
        scale: Float
    ) {
        if (lights.pointCount <= 0) return
        val pts = arrayOf(lights.point0, lights.point1)
        val count = min(lights.pointCount, 2)
        for (i in 0 until count) {
            val pt = pts[i]
            if (!pt.active || pt.alpha <= 0.01f) continue
            val lightScreenX = (pt.lightWorldX - camX) * scale
            val lightScreenY = (pt.lightWorldY - camY) * scale
            val centerX = bMinX + bW * 0.5f
            val centerY = bMinY + bH * 0.55f
            val dx = centerX - lightScreenX
            val dy = centerY - lightScreenY
            val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (len <= 2f) continue
            val castLen = min(pt.radiusWorld * scale * 0.85f, max(bH * 1.25f, 90f * scale))
            drawFallbackVolumetricWedge(
                drawScope = drawScope,
                bMinX = bMinX,
                bMinY = bMinY,
                bW = bW,
                bH = bH,
                dirX = dx / len,
                dirY = dy / len,
                castLenPx = castLen,
                groundScreenY = groundScreenY,
                alpha = pt.alpha,
                ambientRgb = ambientRgb,
                platLeftPx = platLeftPx,
                platRightPx = platRightPx,
                isFloating = isFloating,
                scale = scale
            )
        }
    }

    private fun drawFallbackVolumetricWedge(
        drawScope: DrawScope,
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        dirX: Float,
        dirY: Float,
        castLenPx: Float,
        groundScreenY: Float,
        alpha: Float,
        ambientRgb: FloatArray,
        platLeftPx: Float,
        platRightPx: Float,
        isFloating: Boolean,
        scale: Float
    ) {
        val clampedAlpha = alpha.coerceIn(0f, 0.72f)
        if (clampedAlpha <= 0.01f) return
        val cx = bMinX + bW * 0.5f
        val topY = bMinY + bH * 0.20f
        val baseY = min(bMinY + bH, groundScreenY)
        val endDx = dirX * castLenPx
        val endDy = dirY * castLenPx

        val baseColorOuter = Color(ambientRgb[0], ambientRgb[1], ambientRgb[2], clampedAlpha * 0.24f)
        val baseColorInner = Color(ambientRgb[0], ambientRgb[1], ambientRgb[2], clampedAlpha * 0.42f)

        // Lapis penumbra terluar yang melunak tanpa tepi kotak keras.
        scratchFallbackPath.reset()
        scratchFallbackPath.moveTo(cx - bW * 0.34f, baseY)
        scratchFallbackPath.lineTo(cx + bW * 0.34f, baseY)
        scratchFallbackPath.lineTo(cx + endDx + bW * 0.46f, min(groundScreenY + 12f * scale, topY + endDy + bH * 0.78f))
        scratchFallbackPath.lineTo(cx + endDx * 0.72f - bW * 0.40f, max(topY, topY + endDy * 0.72f))
        scratchFallbackPath.close()
        drawScope.drawPath(
            path = scratchFallbackPath,
            color = baseColorOuter,
            blendMode = BlendMode.Multiply
        )

        // Lapis inti bayangan di dekat siluet occluder.
        scratchFallbackPath.reset()
        scratchFallbackPath.moveTo(cx - bW * 0.24f, baseY)
        scratchFallbackPath.lineTo(cx + bW * 0.24f, baseY)
        scratchFallbackPath.lineTo(cx + endDx * 0.52f + bW * 0.30f, min(groundScreenY + 8f * scale, baseY + endDy * 0.52f))
        scratchFallbackPath.lineTo(cx + endDx * 0.42f - bW * 0.26f, max(topY + bH * 0.2f, baseY + endDy * 0.42f))
        scratchFallbackPath.close()
        drawScope.drawPath(
            path = scratchFallbackPath,
            color = baseColorInner,
            blendMode = BlendMode.Multiply
        )

        drawSingleCastPatch(
            drawScope = drawScope,
            centerX = cx + endDx * 0.16f,
            groundScreenY = groundScreenY,
            radiusX = max(bW * 0.32f, 12f * scale),
            radiusY = max(5f * scale, bW * 0.09f),
            alpha = clampedAlpha * 0.52f,
            ambientRgb = ambientRgb,
            platLeftPx = platLeftPx,
            platRightPx = platRightPx,
            isFloating = isFloating
        )
    }

    private fun drawSingleCastPatch(
        drawScope: DrawScope,
        centerX: Float,
        groundScreenY: Float,
        radiusX: Float,
        radiusY: Float,
        alpha: Float,
        ambientRgb: FloatArray,
        platLeftPx: Float,
        platRightPx: Float,
        isFloating: Boolean
    ) {
        var left = centerX - radiusX
        var right = centerX + radiusX
        if (isFloating) {
            left = max(left, platLeftPx + 2f)
            right = min(right, platRightPx - 2f)
        }
        val w = right - left
        if (w <= 2f || alpha <= 0.01f) return
        drawScope.drawOval(
            color = Color(ambientRgb[0], ambientRgb[1], ambientRgb[2], alpha.coerceIn(0f, 0.72f)),
            topLeft = Offset(left, groundScreenY - radiusY * 0.65f),
            size = Size(w, radiusY * 1.35f),
            blendMode = BlendMode.Multiply
        )
    }

    private fun computeDirectionalSweepBounds(
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        rayDirX: Float,
        rayDirY: Float,
        maxCastLenPx: Float,
        groundScreenY: Float,
        groundStripScale: Float,
        padPx: Float,
        viewportW: Float,
        viewportH: Float,
        outBounds: FloatArray
    ) {
        val len = hypot(rayDirX.toDouble(), rayDirY.toDouble()).toFloat().coerceAtLeast(0.0001f)
        val dx = (rayDirX / len) * maxCastLenPx
        val dy = (rayDirY / len) * maxCastLenPx
        val bMaxX = bMinX + bW
        val bMaxY = bMinY + bH
        val minX = min(bMinX, bMinX + dx) - padPx
        val maxX = max(bMaxX, bMaxX + dx) + padPx
        val minY = min(bMinY, bMinY + dy) - padPx
        val maxY = max(max(bMaxY, bMaxY + dy) + padPx, groundScreenY + groundStripScale)

        outBounds[0] = minX.coerceIn(0f, viewportW)
        outBounds[1] = minY.coerceIn(0f, viewportH)
        outBounds[2] = maxX.coerceIn(0f, viewportW)
        outBounds[3] = min(viewportH, min(maxY, groundScreenY + groundStripScale + 2f)).coerceAtLeast(0f)
    }

    private fun computeRadialSweepBounds(
        bMinX: Float,
        bMinY: Float,
        bW: Float,
        bH: Float,
        lightX: Float,
        lightY: Float,
        lightRadiusPx: Float,
        maxCastLenPx: Float,
        groundScreenY: Float,
        groundStripScale: Float,
        padPx: Float,
        viewportW: Float,
        viewportH: Float,
        outBounds: FloatArray
    ) {
        val boxL = bMinX - padPx
        val boxT = bMinY - padPx
        val boxR = bMinX + bW + padPx
        val boxB = bMinY + bH + padPx

        var minX = boxL
        var minY = boxT
        var maxX = boxR
        var maxY = boxB

        for (c in 0..3) {
            val cx = if ((c and 1) == 0) boxL else boxR
            val cy = if ((c and 2) == 0) boxT else boxB
            val vx = cx - lightX
            val vy = cy - lightY
            val d = sqrt((vx * vx + vy * vy).toDouble()).toFloat().coerceAtLeast(1f)
            val push = min(maxCastLenPx, max(lightRadiusPx - d + padPx, 16f))
            val px = cx + (vx / d) * push
            val py = cy + (vy / d) * push
            if (px < minX) minX = px
            if (py < minY) minY = py
            if (px > maxX) maxX = px
            if (py > maxY) maxY = py
        }

        val reach = lightRadiusPx * 1.10f + padPx
        minX = max(minX, lightX - reach)
        maxX = min(maxX, lightX + reach)
        minY = max(minY, lightY - reach)
        maxY = min(maxY, min(lightY + reach, groundScreenY + groundStripScale + 2f))

        outBounds[0] = minX.coerceIn(0f, viewportW)
        outBounds[1] = minY.coerceIn(0f, viewportH)
        outBounds[2] = maxX.coerceIn(0f, viewportW)
        outBounds[3] = maxY.coerceIn(0f, viewportH)
    }

    private fun selectAnimation(
        atlas: com.roxymayford.roxterm.ui.world.render.CharacterAtlas,
        requestedName: String
    ): com.roxymayford.roxterm.ui.world.render.AtlasAnimation? {
        val anims = atlas.animations
        anims[requestedName]?.let { return it }
        return when (requestedName) {
            "working" -> anims["walk"] ?: anims["idle"]
            "waiting_input" -> anims["waiting_approval"] ?: anims["action"] ?: anims["idle"]
            "disconnected" -> anims["offline"] ?: anims["idle"]
            "error" -> anims["action"] ?: anims["idle"]
            "jump_up", "fall", "land", "action" -> anims["idle"]
            else -> anims["idle"] ?: anims.values.firstOrNull()
        }
    }

    private fun resolveQualityParams(ctx: HdFrameContext, tier: Int, outParams: FloatArray) {
        when {
            tier >= 3 -> {
                val timeSec = if (ctx.features.allowPulsingEffects) {
                    (ctx.elapsedMs % 600_000L) * 0.001f
                } else {
                    0f
                }
                outParams[0] = 3f
                outParams[1] = 0.90f
                outParams[2] = 0.95f
                outParams[3] = timeSec
            }
            tier == 2 -> {
                outParams[0] = 2f
                outParams[1] = 0.75f
                outParams[2] = 0.65f
                outParams[3] = 0f
            }
            else -> {
                outParams[0] = 1f
                outParams[1] = 0.55f
                outParams[2] = 0f
                outParams[3] = 0f
            }
        }
    }

    private fun tierReachMultiplier(tier: Int): Float = when {
        tier >= 3 -> 1.22f
        tier == 2 -> 0.96f
        else -> 0.78f
    }

    private fun tierConePadMultiplier(tier: Int): Float = when {
        tier >= 3 -> 1.65f
        tier == 2 -> 0.95f
        else -> 0.55f
    }

    private fun tierGroundStripWorld(tier: Int): Float = when {
        tier >= 3 -> 33f
        tier == 2 -> 30f
        else -> 20f
    }

    private fun tierAlphaMultiplier(tier: Int): Float = when {
        tier >= 3 -> 1.16f
        tier == 2 -> 1.08f
        else -> 0.78f
    }

    private fun tierContactAoFactor(tier: Int): Float = when {
        tier >= 3 -> 0.76f
        tier == 2 -> 0.62f
        else -> 0.42f
    }

    private fun applyTierAmbientRichness(tier: Int, outRgb: FloatArray) {
        for (i in 0..2) {
            val c = outRgb[i]
            val refined = when {
                tier >= 3 -> c * 0.66f
                tier == 2 -> c * 0.72f
                else -> c + (0.55f - c) * 0.22f
            }
            outRgb[i] = refined.coerceIn(0.12f, 0.95f)
        }
    }

    private fun resolveCrepuscularBeamColor(ctx: HdFrameContext, outRgb: FloatArray) {
        val sunset = ctx.sunsetFactor.coerceIn(0f, 1f)
        val dawn = ctx.dawnFactor.coerceIn(0f, 1f)
        val r = 1.00f
        var g = 0.92f
        var b = 0.68f
        if (sunset > 0.01f) {
            g += (0.76f - g) * sunset
            b += (0.44f - b) * sunset
        } else if (dawn > 0.01f) {
            g += (0.82f - g) * dawn
            b += (0.66f - b) * dawn
        }
        outRgb[0] = r
        outRgb[1] = g
        outRgb[2] = b
    }

    /**
     * Kontrak agnostik API untuk backend bayangan volumetrik supaya Lint `NewApi` aman di API 29–32.
     */
    private interface VolumetricShadowBackend {
        val isReady: Boolean

        fun clearCaches()

        fun drawVolumetricSpriteShadow(
            drawScope: DrawScope,
            sheet: ImageBitmap,
            srcX: Float,
            srcY: Float,
            srcW: Float,
            srcH: Float,
            bMinX: Float,
            bMinY: Float,
            bW: Float,
            bH: Float,
            lightVecX: Float,
            lightVecY: Float,
            maxCastLenPx: Float,
            groundScreenY: Float,
            isRadial: Boolean,
            minTFloorPx: Float,
            flipXSign: Float,
            excludeSelf: Boolean,
            baseAlpha: Float,
            softness: Float,
            lightRadiusPx: Float,
            worldScale: Float,
            platLeftPx: Float,
            platRightPx: Float,
            featherPx: Float,
            groundStripScale: Float,
            ambientRgb: FloatArray,
            qualityParams: FloatArray,
            drawBounds: FloatArray,
            shelterClip: FloatArray?
        )

        fun drawVolumetricBoxShadow(
            drawScope: DrawScope,
            bMinX: Float,
            bMinY: Float,
            bW: Float,
            bH: Float,
            lightVecX: Float,
            lightVecY: Float,
            maxCastLenPx: Float,
            groundScreenY: Float,
            isRadial: Boolean,
            minTFloorPx: Float,
            excludeSelf: Boolean,
            baseAlpha: Float,
            softness: Float,
            lightRadiusPx: Float,
            worldScale: Float,
            platLeftPx: Float,
            platRightPx: Float,
            featherPx: Float,
            groundStripScale: Float,
            ambientRgb: FloatArray,
            qualityParams: FloatArray,
            drawBounds: FloatArray,
            shelterClip: FloatArray?
        )

        fun drawContactAo(
            drawScope: DrawScope,
            originX: Float,
            originY: Float,
            castVecX: Float,
            castVecY: Float,
            rx: Float,
            ry: Float,
            softness: Float,
            alpha: Float,
            ambientRgb: FloatArray,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float
        )

        fun drawCrepuscularSunbeams(
            drawScope: DrawScope,
            canopyCenterX: Float,
            canopyCenterY: Float,
            worldScale: Float,
            groundScreenY: Float,
            rayDirX: Float,
            rayDirY: Float,
            beamIntensity: Float,
            timeSec: Float,
            beamRgb: FloatArray,
            drawBounds: FloatArray
        )
    }

    /**
     * Eksekutor AGSL API 33+ terisolasi untuk `VOLUMETRIC_2D_SPRITE_SHADOW_AGSL`,
     * `VOLUMETRIC_2D_BOX_SHADOW_AGSL`, `VOLUMETRIC_2D_SUNBEAM_AGSL`, dan `DIRECTIONAL_SHADOW_AGSL`.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class AgslVolumetricExecutor : VolumetricShadowBackend {
        private val spriteShader: RuntimeShader? = compileShader(
            "volumetric_2d_sprite_shadow",
            HdShaderSources.VOLUMETRIC_2D_SPRITE_SHADOW_AGSL
        )
        private val boxShader: RuntimeShader? = compileShader(
            "volumetric_2d_box_shadow",
            HdShaderSources.VOLUMETRIC_2D_BOX_SHADOW_AGSL
        )
        private val sunbeamShader: RuntimeShader? = compileShader(
            "volumetric_2d_sunbeam",
            HdShaderSources.VOLUMETRIC_2D_SUNBEAM_AGSL
        )
        private val contactAoShader: RuntimeShader? = compileShader(
            "directional_contact_ao",
            HdShaderSources.DIRECTIONAL_SHADOW_AGSL
        )

        private val multiplyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            blendMode = AndroidBlendMode.MULTIPLY
        }
        private val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            blendMode = AndroidBlendMode.SCREEN
        }

        private val bitmapShaderCache = IdentityHashMap<ImageBitmap, BitmapShader>(32)
        private val bitmapShaderOrder = ArrayDeque<ImageBitmap>(32)

        override val isReady: Boolean
            get() = spriteShader != null && boxShader != null

        override fun clearCaches() {
            bitmapShaderCache.clear()
            bitmapShaderOrder.clear()
        }

        override fun drawVolumetricSpriteShadow(
            drawScope: DrawScope,
            sheet: ImageBitmap,
            srcX: Float,
            srcY: Float,
            srcW: Float,
            srcH: Float,
            bMinX: Float,
            bMinY: Float,
            bW: Float,
            bH: Float,
            lightVecX: Float,
            lightVecY: Float,
            maxCastLenPx: Float,
            groundScreenY: Float,
            isRadial: Boolean,
            minTFloorPx: Float,
            flipXSign: Float,
            excludeSelf: Boolean,
            baseAlpha: Float,
            softness: Float,
            lightRadiusPx: Float,
            worldScale: Float,
            platLeftPx: Float,
            platRightPx: Float,
            featherPx: Float,
            groundStripScale: Float,
            ambientRgb: FloatArray,
            qualityParams: FloatArray,
            drawBounds: FloatArray,
            shelterClip: FloatArray?
        ) {
            val shader = spriteShader ?: return
            val texShader = getOrCreateBitmapShader(sheet)
            shader.setInputShader("iSprite", texShader)
            shader.setFloatUniform("iSrcRect", srcX, srcY, srcW, srcH)
            shader.setFloatUniform("iSpriteScreen", bMinX, bMinY, bW, bH)
            shader.setFloatUniform("iLightVec", lightVecX, lightVecY, maxCastLenPx, groundScreenY)
            shader.setFloatUniform(
                "iLightMode",
                if (isRadial) 1f else 0f,
                minTFloorPx,
                flipXSign,
                if (excludeSelf) 1f else 0f
            )
            shader.setFloatUniform("iShadowStyle", baseAlpha, softness, lightRadiusPx, worldScale)
            shader.setFloatUniform("iPlatformClip", platLeftPx, platRightPx, featherPx, groundStripScale)
            shader.setFloatUniform("iAmbientRgb", ambientRgb[0], ambientRgb[1], ambientRgb[2])
            shader.setFloatUniform(
                "iQualityParams",
                qualityParams[0],
                qualityParams[1],
                qualityParams[2],
                qualityParams[3]
            )

            multiplyPaint.shader = shader
            val nativeCanvas = drawScope.drawContext.canvas.nativeCanvas
            if (shelterClip != null) {
                val saveCount = nativeCanvas.save()
                try {
                    nativeCanvas.clipRect(shelterClip[0], shelterClip[1], shelterClip[2], shelterClip[3])
                    nativeCanvas.drawRect(drawBounds[0], drawBounds[1], drawBounds[2], drawBounds[3], multiplyPaint)
                } finally {
                    nativeCanvas.restoreToCount(saveCount)
                }
            } else {
                nativeCanvas.drawRect(drawBounds[0], drawBounds[1], drawBounds[2], drawBounds[3], multiplyPaint)
            }
        }

        override fun drawVolumetricBoxShadow(
            drawScope: DrawScope,
            bMinX: Float,
            bMinY: Float,
            bW: Float,
            bH: Float,
            lightVecX: Float,
            lightVecY: Float,
            maxCastLenPx: Float,
            groundScreenY: Float,
            isRadial: Boolean,
            minTFloorPx: Float,
            excludeSelf: Boolean,
            baseAlpha: Float,
            softness: Float,
            lightRadiusPx: Float,
            worldScale: Float,
            platLeftPx: Float,
            platRightPx: Float,
            featherPx: Float,
            groundStripScale: Float,
            ambientRgb: FloatArray,
            qualityParams: FloatArray,
            drawBounds: FloatArray,
            shelterClip: FloatArray?
        ) {
            val shader = boxShader ?: return
            shader.setFloatUniform("iBoxRect", bMinX, bMinY, bW, bH)
            shader.setFloatUniform("iLightVec", lightVecX, lightVecY, maxCastLenPx, groundScreenY)
            shader.setFloatUniform(
                "iLightMode",
                if (isRadial) 1f else 0f,
                minTFloorPx,
                0f,
                if (excludeSelf) 1f else 0f
            )
            shader.setFloatUniform("iShadowStyle", baseAlpha, softness, lightRadiusPx, worldScale)
            shader.setFloatUniform("iPlatformClip", platLeftPx, platRightPx, featherPx, groundStripScale)
            shader.setFloatUniform("iAmbientRgb", ambientRgb[0], ambientRgb[1], ambientRgb[2])
            shader.setFloatUniform(
                "iQualityParams",
                qualityParams[0],
                qualityParams[1],
                qualityParams[2],
                qualityParams[3]
            )

            multiplyPaint.shader = shader
            val nativeCanvas = drawScope.drawContext.canvas.nativeCanvas
            if (shelterClip != null) {
                val saveCount = nativeCanvas.save()
                try {
                    nativeCanvas.clipRect(shelterClip[0], shelterClip[1], shelterClip[2], shelterClip[3])
                    nativeCanvas.drawRect(drawBounds[0], drawBounds[1], drawBounds[2], drawBounds[3], multiplyPaint)
                } finally {
                    nativeCanvas.restoreToCount(saveCount)
                }
            } else {
                nativeCanvas.drawRect(drawBounds[0], drawBounds[1], drawBounds[2], drawBounds[3], multiplyPaint)
            }
        }

        override fun drawContactAo(
            drawScope: DrawScope,
            originX: Float,
            originY: Float,
            castVecX: Float,
            castVecY: Float,
            rx: Float,
            ry: Float,
            softness: Float,
            alpha: Float,
            ambientRgb: FloatArray,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float
        ) {
            val shader = contactAoShader ?: return
            shader.setFloatUniform("iOrigin", originX, originY)
            shader.setFloatUniform("iCastVec", castVecX, castVecY)
            shader.setFloatUniform("iBaseRadii", rx, ry)
            shader.setFloatUniform("iSoftness", softness)
            shader.setFloatUniform("iAlpha", alpha)
            shader.setFloatUniform("iShadowTint", ambientRgb[0], ambientRgb[1], ambientRgb[2])

            multiplyPaint.shader = shader
            drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, multiplyPaint)
        }

        override fun drawCrepuscularSunbeams(
            drawScope: DrawScope,
            canopyCenterX: Float,
            canopyCenterY: Float,
            worldScale: Float,
            groundScreenY: Float,
            rayDirX: Float,
            rayDirY: Float,
            beamIntensity: Float,
            timeSec: Float,
            beamRgb: FloatArray,
            drawBounds: FloatArray
        ) {
            val shader = sunbeamShader ?: return
            shader.setFloatUniform("iCanopyCenter", canopyCenterX, canopyCenterY, worldScale, groundScreenY)
            shader.setFloatUniform("iRayParams", rayDirX, rayDirY, beamIntensity, timeSec)
            shader.setFloatUniform("iBeamRgb", beamRgb[0], beamRgb[1], beamRgb[2])

            screenPaint.shader = shader
            drawScope.drawContext.canvas.nativeCanvas.drawRect(
                drawBounds[0],
                drawBounds[1],
                drawBounds[2],
                drawBounds[3],
                screenPaint
            )
        }

        private fun getOrCreateBitmapShader(image: ImageBitmap): BitmapShader {
            val existing = bitmapShaderCache[image]
            if (existing != null) return existing

            val created = BitmapShader(
                image.asAndroidBitmap(),
                Shader.TileMode.CLAMP,
                Shader.TileMode.CLAMP
            ).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            if (bitmapShaderOrder.size >= MAX_CACHED_BITMAP_SHADERS) {
                val evicted = bitmapShaderOrder.pollFirst()
                if (evicted != null) {
                    bitmapShaderCache.remove(evicted)
                }
            }
            bitmapShaderCache[image] = created
            bitmapShaderOrder.addLast(image)
            return created
        }

        private fun compileShader(name: String, source: String): RuntimeShader? {
            return try {
                RuntimeShader(source)
            } catch (error: RuntimeException) {
                SafeLogger.w(TAG, "Gagal kompilasi AGSL '$name', jatuh ke BlendMode.Multiply fallback", error)
                null
            }
        }
    }

    private companion object {
        private const val TAG = "DirectionalShadowRenderer"
        private const val MAX_CACHED_BITMAP_SHADERS = 48

        private const val BOOTH_LEFT_OFFSET_WORLD = 48f
        private const val BOOTH_RIGHT_OFFSET_WORLD = 176f
        private const val BOOTH_WIDTH_WORLD = BOOTH_LEFT_OFFSET_WORLD + BOOTH_RIGHT_OFFSET_WORLD
        private const val BOOTH_SLAB_THICKNESS_WORLD = 32f

        private const val SHADOW_CULL_PAD_WORLD = 260f
        private const val TREE_CULL_PAD_WORLD = 480f
        private const val SANCTUARY_CULL_PAD_WORLD = 360f

        private const val PLATFORM_FEATHER_WORLD_PX = 14f
        private const val MAX_CONE_PAD_WORLD = 36f
        private const val MIN_CAST_LEN_WORLD = 42f
        private const val MAX_CAST_LEN_WORLD = 440f
        private const val MAX_CONTACT_CLEARANCE_WORLD = 44f

        private const val UNBOUNDED_CLIP_LEFT = -100_000f
        private const val UNBOUNDED_CLIP_RIGHT = 100_000f
    }
}
