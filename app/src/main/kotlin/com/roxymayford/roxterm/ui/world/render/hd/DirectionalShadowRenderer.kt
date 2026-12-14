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
 * Kontrak AGSL agnostik API untuk menggambar bayangan proyeksi berpenumbra lembut (API 33+)
 * tanpa memicu pelanggaran Android Lint `NewApi`.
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
    private val shader: RuntimeShader? = try {
        RuntimeShader(HdShaderSources.DIRECTIONAL_SHADOW_AGSL)
    } catch (error: RuntimeException) {
        SafeLogger.w(TAG, "Gagal kompilasi DIRECTIONAL_SHADOW_AGSL, fallback ke Canvas", error)
        null
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override val isAvailable: Boolean = shader != null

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
        val runtimeShader = shader ?: return false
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

    companion object {
        private const val TAG = "AgslDirectionalShadow"
    }
}

/**
 * Perender bayangan proyeksi 2D dinamis berlawanan arah sumber cahaya (nol alokasi di jalur 60 Hz):
 * - **Tier 1 (`ULTRA`):** Bayangan proyeksi berlawanan arah cahaya tunggal + siluet terproyeksi ringan.
 * - **Tier 2 (`EXTREME`):** Bayangan shader AGSL contact-hardening penumbra lembut + dukungan dual-light.
 * - **Tier 3 (`MAX`):** Penuh — shader AGSL penumbra halus multi-cahaya + proyeksi siluet sprite miring
 *   sesuai sudut cahaya untuk Devil, Bot, Butler, Erebus, Hearth Bot, Hewan NPC, Snowman, & Yggdrasil.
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
    private val silhouetteColorFilterDefault = ColorFilter.tint(Color(0xFF0A0C1F))
    private val silhouetteColorFilterWinter = ColorFilter.tint(Color(0xFF152548))
    private val silhouetteColorFilterHell = ColorFilter.tint(Color(0xFF140712))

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

        val useAgslPenumbra = tier >= 2 && agslBridge != null
        val allowDualShadow = tier >= 2
        val drawProjectedSilhouettes = tier >= 2 && spriteBundle != null
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 1. Pohon Raksasa Yggdrasil.
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.yggdrasilX,
            groundWorldY = world.yggdrasilY,
            casterHeightWorld = 136f,
            baseRadiusWorldX = 42f,
            baseRadiusWorldY = 7.5f,
            groundClearanceWorld = 0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgslPenumbra,
            allowDualShadow = allowDualShadow,
            silhouetteAtlas = if (tier >= 3) spriteBundle?.yggdrasilAtlas else null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs,
            silhouetteScaleY = 0.16f
        )

        // 2. Gubuk kayu Sarang NPC & Meja Makan.
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.nestX,
            groundWorldY = world.nestY,
            casterHeightWorld = 96f,
            baseRadiusWorldX = 96f,
            baseRadiusWorldY = 7f,
            groundClearanceWorld = 0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgslPenumbra,
            allowDualShadow = false,
            silhouetteAtlas = null,
            silhouetteFacingRight = true,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs
        )

        // 3. NPC Butler Ratatoskr & Erebus.
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.butlerX,
            groundWorldY = world.butlerY,
            casterHeightWorld = 44f,
            baseRadiusWorldX = 12f,
            baseRadiusWorldY = 3.6f,
            groundClearanceWorld = 0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgslPenumbra,
            allowDualShadow = allowDualShadow,
            silhouetteAtlas = if (drawProjectedSilhouettes) spriteBundle?.butlerAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.butlerX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs
        )
        drawEntityShadow(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            worldX = world.erebusX,
            groundWorldY = world.erebusY,
            casterHeightWorld = 52f,
            baseRadiusWorldX = 13f,
            baseRadiusWorldY = 3.8f,
            groundClearanceWorld = 0f,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            useAgslPenumbra = useAgslPenumbra,
            allowDualShadow = allowDualShadow,
            silhouetteAtlas = if (drawProjectedSilhouettes) spriteBundle?.erebusAtlas else null,
            silhouetteFacingRight = playerPose.x >= world.erebusX,
            silhouetteAnimName = "idle",
            silhouetteElapsedMs = elapsedMs
        )

        // 4. Hearth Bot (saat badai salju aktif).
        if (isSnowstormActive) {
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = world.hearthBotX,
                groundWorldY = world.hearthBotY,
                casterHeightWorld = 42f,
                baseRadiusWorldX = 13f,
                baseRadiusWorldY = 3.8f,
                groundClearanceWorld = 0f,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgslPenumbra,
                allowDualShadow = false,
                silhouetteAtlas = null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 5. Seluruh Bot Agen aktif.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            val botAtlas = if (drawProjectedSilhouettes) {
                spriteBundle?.characterForSkin(node.assignedSkin)
            } else {
                null
            }
            val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = node.pedestalX,
                groundWorldY = node.pedestalY,
                casterHeightWorld = 46f,
                baseRadiusWorldX = 13f,
                baseRadiusWorldY = 3.6f,
                groundClearanceWorld = 0f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgslPenumbra,
                allowDualShadow = allowDualShadow,
                silhouetteAtlas = botAtlas,
                silhouetteFacingRight = playerPose.x >= node.pedestalX,
                silhouetteAnimName = botAnim,
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 6. Seluruh Hewan NPC Roaming (termasuk bayangan jatuh dari NPC terbang di udara!).
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val groundY = if (npc.isFlying || npc.canSoar) surfaceY else npc.surfaceY
            val clearance = (groundY - npc.y).coerceIn(0f, 150f)
            val npcHeight = if (npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot") 42f else 28f
            val npcRadius = if (npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot") 15f else 10f
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = npc.x,
                groundWorldY = groundY,
                casterHeightWorld = npcHeight,
                baseRadiusWorldX = npcRadius,
                baseRadiusWorldY = 3.2f,
                groundClearanceWorld = clearance,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgslPenumbra,
                allowDualShadow = allowDualShadow && tier >= 3,
                silhouetteAtlas = if (tier >= 3 && clearance < 24f) spriteBundle?.ambientAnimalAtlas(npc.spriteId) else null,
                silhouetteFacingRight = npc.facingRight,
                silhouetteAnimName = npc.animName,
                silhouetteElapsedMs = npc.animElapsedMs,
                silhouetteScaleY = 0.20f
            )
        }

        // 7. Seluruh Snowman yang sedang dibangun maupun sudah selesai.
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
                groundWorldY = sm.groundY,
                casterHeightWorld = effectiveHeight,
                baseRadiusWorldX = effectiveRadius,
                baseRadiusWorldY = 4.0f,
                groundClearanceWorld = 0f,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgslPenumbra,
                allowDualShadow = allowDualShadow,
                silhouetteAtlas = null,
                silhouetteFacingRight = true,
                silhouetteAnimName = "idle",
                silhouetteElapsedMs = elapsedMs
            )
        }

        // 8. Pemain Devil (disembunyikan saat terendam air danau cair; bergeser & memudar saat melompat).
        val submergedInLiquidLake = !ctx.isLakeFrozen &&
            world.lakeWidthTiles > 0 &&
            playerPose.x in world.lakeLeftWorldX..world.lakeRightWorldX &&
            playerPose.y > surfaceY + 2f
        if (!submergedInLiquidLake) {
            val clearance = if (playerPose.grounded) 0f else (surfaceY - playerPose.y).coerceIn(0f, 140f)
            val shadowGroundY = if (playerPose.grounded) {
                playerPose.y
            } else {
                minOf(playerPose.y + clearance, surfaceY)
            }
            val devilKey = if (isHoldingDefaultSwords) "devil" else "devil_unarmed"
            val devilAtlas = if (drawProjectedSilhouettes) {
                spriteBundle?.characters?.get(devilKey) ?: spriteBundle?.characters?.get("devil")
            } else {
                null
            }
            drawEntityShadow(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                worldX = playerPose.x,
                groundWorldY = shadowGroundY,
                casterHeightWorld = 54f,
                baseRadiusWorldX = 14f,
                baseRadiusWorldY = 3.8f,
                groundClearanceWorld = clearance,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                useAgslPenumbra = useAgslPenumbra,
                allowDualShadow = allowDualShadow,
                silhouetteAtlas = devilAtlas,
                silhouetteFacingRight = playerPose.facingRight,
                silhouetteAnimName = playerPose.animName,
                silhouetteElapsedMs = playerPose.animElapsedMs,
                silhouetteScaleY = if (tier >= 3) 0.22f else 0.18f
            )
        }
    }

    private fun drawEntityShadow(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        groundWorldY: Float,
        casterHeightWorld: Float,
        baseRadiusWorldX: Float,
        baseRadiusWorldY: Float,
        groundClearanceWorld: Float,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        useAgslPenumbra: Boolean,
        allowDualShadow: Boolean,
        silhouetteAtlas: LoadedCharacterAtlas?,
        silhouetteFacingRight: Boolean,
        silhouetteAnimName: String,
        silhouetteElapsedMs: Long,
        silhouetteScaleY: Float = 0.20f
    ) {
        val scale = ctx.worldScale
        val footScreenX = (worldX - ctx.cameraOriginX) * scale
        val footScreenY = (groundWorldY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 1.8f + baseRadiusWorldX * 2f) * scale
        if (footScreenX < -cullMargin || footScreenX > ctx.viewportW + cullMargin) return
        if (footScreenY < -96f * scale || footScreenY > ctx.viewportH + 96f * scale) return

        val entityZone = world.zoneBounds.zoneAtWorldX(worldX)
        DirectionalShadowMath.solveProjection(
            casterX = worldX,
            casterGroundY = groundWorldY,
            casterHeightWorld = casterHeightWorld,
            groundClearanceWorld = groundClearanceWorld,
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
        if (!scratchProjection.primaryActive) return

        val rxPx = baseRadiusWorldX * scale
        val ryPx = baseRadiusWorldY * scale

        // Bayangan sekunder digambar lebih dulu di bawah primer.
        if (scratchProjection.secondaryActive) {
            val secOriginX = footScreenX + scratchProjection.secondaryOriginShiftX * scale
            val secCastX = scratchProjection.secondaryCastOffsetX * scale
            val secCastY = scratchProjection.secondaryCastOffsetY * scale
            drawSingleCastPatch(
                drawScope = drawScope,
                useAgslPenumbra = useAgslPenumbra,
                originScreenX = secOriginX,
                originScreenY = footScreenY,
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

        // Bayangan utama (umbra kontak + proyeksi terarah berlawanan cahaya).
        val priOriginX = footScreenX + scratchProjection.primaryOriginShiftX * scale
        val priCastX = scratchProjection.primaryCastOffsetX * scale
        val priCastY = scratchProjection.primaryCastOffsetY * scale
        drawSingleCastPatch(
            drawScope = drawScope,
            useAgslPenumbra = useAgslPenumbra,
            originScreenX = priOriginX,
            originScreenY = footScreenY,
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

        // Proyeksi siluet sprite miring sepanjang lantai berlawanan arah cahaya (EXTREME & MAX).
        if (silhouetteAtlas != null && abs(scratchProjection.primarySkewX) > 0.08f) {
            val filter = when {
                isWinterSnow && entityZone == WorldZone.EARTH -> silhouetteColorFilterWinter
                entityZone == WorldZone.HELL -> silhouetteColorFilterHell
                else -> silhouetteColorFilterDefault
            }
            val silAlpha = (scratchProjection.primaryAlpha * 0.42f).coerceIn(0.03f, 0.24f)
            drawSkewedSpriteSilhouette(
                drawScope = drawScope,
                loaded = silhouetteAtlas,
                anchorScreenX = priOriginX,
                anchorScreenY = footScreenY + 1f,
                scale = scale,
                facingRight = silhouetteFacingRight,
                animName = silhouetteAnimName,
                animElapsedMs = silhouetteElapsedMs,
                skewX = scratchProjection.primarySkewX,
                verticalSquash = silhouetteScaleY,
                alpha = silAlpha,
                colorFilter = filter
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
        if (useAgslPenumbra && agslBridge != null) {
            val ok = agslBridge.drawCastShadow(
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

        // Fallback Canvas berlapis (penumbra luar halus + umbra terarah + oklusi kontak kaki).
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

        // Oklusi kontak inti tepat di telapak kaki agar tidak terasa melayang.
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

        // Matriks 2D affine di sekitar pivot kaki (0, 0): proyeksikan pipih ke permukaan lantai di bawah kaki
        // lalu miringkan sepanjang arah bayangan! Karena lokal sprite di y < 0 (di atas kaki):
        // x' = flip*x + (-skewX)*y -> saat skewX > 0 (cahaya kiri), ujung kepala bergeser ke +X (kanan),
        // dan y' = (-verticalSquash)*y -> terhampar di permukaan tanah di bawah telapak kaki!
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
