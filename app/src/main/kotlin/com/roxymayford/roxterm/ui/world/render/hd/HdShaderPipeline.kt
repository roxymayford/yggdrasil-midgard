package com.roxymayford.roxterm.ui.world.render.hd

import android.os.Build
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.roxymayford.roxterm.domain.model.HdShaderFeatureFlags
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.AmbientAnimalNpc
import com.roxymayford.roxterm.ui.world.SnowmanEntity
import com.roxymayford.roxterm.ui.world.WorldAgentNode
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.TorchLightMath
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Orkestrator HD Shader 2D untuk *Seven Sins Realm*.
 *
 * Diciptakan satu kali (`remember`) di `WorldScreen`, memakai ulang [frameContext] dan backend
 * pra-alokasi agar fase `onDraw` memiliki **0 alokasi objek** dan **0 `saveLayer` tambahan**.
 *
 * - API 33+: memakai [AgslShaderBackend] (dengan fallback otomatis ke [CanvasFallbackBackend] bila driver menolak).
 * - API 29–32: memakai [CanvasFallbackBackend] untuk seluruh efek non-AGSL; heat shimmer & dynamic rim-light dinonaktifkan.
 */
class HdShaderPipeline(
    private val apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val canvasBackend = CanvasFallbackBackend()
    private val agslBackend: HdRuntimeShaderBackend? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val backend = AgslShaderBackend()
            if (backend.isAvailable) backend else null
        } else {
            null
        }
    private val maxRenderEffectBackend: MaxRenderEffectBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val backend = AgslMaxRenderEffectBackend()
            if (backend.isAvailable) backend else null
        } else {
            null
        }

    val maxEffectsRenderer: MaxWorldEffectsRenderer = MaxWorldEffectsRenderer()
    val directionalShadowRenderer: DirectionalShadowRenderer = DirectionalShadowRenderer(apiLevel)
    val rainPuddleRenderer: RainPuddleRenderer = RainPuddleRenderer(apiLevel)
    val normalMapCache: ProceduralNormalMapCache = ProceduralNormalMapCache()
    val botStatusRenderer: BotStatusEffectsRenderer = BotStatusEffectsRenderer(apiLevel)
    val demonSwordGlowRenderer: DemonSwordGlowRenderer = DemonSwordGlowRenderer(apiLevel)
    val frameContext: HdFrameContext = HdFrameContext()
    private val scratchDir = FloatArray(2)

    val supportsAgslRuntime: Boolean
        get() = agslBackend != null

    val supportsMaxRenderEffects: Boolean
        get() = maxRenderEffectBackend != null

    fun releaseMaxCaches() {
        normalMapCache.clear()
        maxRenderEffectBackend?.clearShaderCaches()
        directionalShadowRenderer.clearCaches()
        botStatusRenderer.clearCaches()
        demonSwordGlowRenderer.clearCaches()
    }

    /**
     * Mempersiapkan seluruh parameter frame & daftar titik cahaya/rim-light sebelum pass draw dijalankan.
     * Mengembalikan `false` jika HD Shader dalam mode `OFF` (jalur cepat tanpa biaya).
     */
    fun prepareFrame(
        viewportW: Float,
        viewportH: Float,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        daySeconds: Float,
        elapsedMs: Long,
        currentZone: WorldZone,
        requestedLevel: HdShaderLevel,
        effectiveLevel: HdShaderLevel,
        reduceFlashing: Boolean,
        playerWorldX: Float,
        playerWorldY: Float,
        playerFacingRight: Boolean,
        agentNodes: List<WorldAgentNode>,
        booths: List<BoothSlot>,
        activeDoorSessionName: String?,
        isPlayerAtDoor: Boolean,
        cinematicPostFxEnabled: Boolean = true,
        isSnowstormActive: Boolean = false,
        hearthWarmthLevel: Float = 0f,
        isLakeFrozen: Boolean = false,
        isHoldingDefaultSwords: Boolean = true,
        weatherRainIntensity: Float = 0f,
        weatherDawnFogIntensity: Float = 0f,
        torchLitStates: BooleanArray? = null,
        butlerWorldX: Float = world.butlerX,
        butlerWorldY: Float = world.butlerY
    ): Boolean {
        val features = HdShaderFeatureResolver.resolve(
            requestedLevel = requestedLevel,
            effectiveLevel = effectiveLevel,
            apiLevel = if (agslBackend != null) apiLevel else minOf(apiLevel, Build.VERSION_CODES.S_V2),
            reduceFlashing = reduceFlashing,
            cinematicPostFxEnabled = cinematicPostFxEnabled
        )
        if (!features.isAnyHdEffectEnabled) {
            return false
        }

        val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
        val moonAngle = sunAngle + PI.toFloat()
        val sunElev = sin(sunAngle.toDouble()).toFloat()
        val dawnFactor = CelestialOrbitMath.earthDawnFactor(sunAngle)
        val sunsetFactor = CelestialOrbitMath.earthSunsetFactor(sunAngle)
        val nightFactor = CelestialOrbitMath.earthNightFactor(sunElev).coerceIn(0f, 1f)

        val zoneBounds = world.zoneBounds
        val hellSeamScreenX = (zoneBounds.hellEndWorldX - cameraOriginX) * worldScale
        val heavenSeamScreenX = (zoneBounds.heavenStartWorldX - cameraOriginX) * worldScale
        val lavaLeftScreenX = (world.lavaStartTileX * RealmLayout.TILE_SIZE - cameraOriginX) * worldScale
        val lavaRightScreenX = ((world.lavaStartTileX + world.lavaWidthTiles) * RealmLayout.TILE_SIZE - cameraOriginX) * worldScale
        val lavaTopScreenY = (RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE + 4f - cameraOriginY) * worldScale
        val lakeLeftScreenX = (world.lakeLeftWorldX - cameraOriginX) * worldScale
        val lakeRightScreenX = (world.lakeRightWorldX - cameraOriginX) * worldScale
        val lakeTopScreenY = (world.lakeSurfaceWorldY - cameraOriginY) * worldScale
        val lakeBottomScreenY = (world.lakeBottomWorldY - cameraOriginY) * worldScale
        val groundSurfaceScreenY = (RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE - cameraOriginY) * worldScale

        val sunScreenX = (CelestialOrbitMath.orbitWorldX(sunAngle, zoneBounds) - cameraOriginX) * worldScale
        val sunScreenY = (CelestialOrbitMath.orbitWorldY(sunAngle) - cameraOriginY) * worldScale
        val moonScreenX = (CelestialOrbitMath.orbitWorldX(moonAngle, zoneBounds) - cameraOriginX) * worldScale
        val moonScreenY = (CelestialOrbitMath.orbitWorldY(moonAngle) - cameraOriginY) * worldScale
        val yggScreenX = (world.yggdrasilX - cameraOriginX) * worldScale
        val yggScreenY = (world.yggdrasilY - 56f - cameraOriginY) * worldScale

        frameContext.beginFrame(
            viewportW = viewportW,
            viewportH = viewportH,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            elapsedMs = elapsedMs,
            daySeconds = daySeconds,
            sunAngleRad = sunAngle,
            sunElev = sunElev,
            dawnFactor = dawnFactor,
            sunsetFactor = sunsetFactor,
            nightFactor = nightFactor,
            hellSeamScreenX = hellSeamScreenX,
            heavenSeamScreenX = heavenSeamScreenX,
            lavaLeftScreenX = lavaLeftScreenX,
            lavaRightScreenX = lavaRightScreenX,
            lavaTopScreenY = lavaTopScreenY,
            lakeLeftScreenX = lakeLeftScreenX,
            lakeRightScreenX = lakeRightScreenX,
            lakeTopScreenY = lakeTopScreenY,
            lakeBottomScreenY = lakeBottomScreenY,
            isLakeFrozen = isLakeFrozen,
            groundSurfaceScreenY = groundSurfaceScreenY,
            weatherRainIntensity = weatherRainIntensity,
            weatherDawnFogIntensity = weatherDawnFogIntensity,
            sunScreenX = sunScreenX,
            sunScreenY = sunScreenY,
            moonScreenX = moonScreenX,
            moonScreenY = moonScreenY,
            yggdrasilScreenX = yggScreenX,
            yggdrasilScreenY = yggScreenY,
            currentZone = currentZone,
            features = features,
            torchLitStates = torchLitStates
        )

        if (features.selectiveBloom) {
            populateBloomEmitters(
                ctx = frameContext,
                world = world,
                booths = booths,
                agentNodes = agentNodes,
                activeDoorSessionName = activeDoorSessionName,
                isPlayerAtDoor = isPlayerAtDoor,
                playerWorldX = playerWorldX,
                playerWorldY = playerWorldY,
                playerFacingRight = playerFacingRight,
                sunElev = sunElev,
                features = features,
                isSnowstormActive = isSnowstormActive,
                hearthWarmthLevel = hearthWarmthLevel,
                isLakeFrozen = isLakeFrozen,
                isHoldingDefaultSwords = isHoldingDefaultSwords
            )
        }

        if (features.dynamicRimLight) {
            populateRimTargets(
                ctx = frameContext,
                torches = world.torches,
                playerWorldX = playerWorldX,
                playerWorldY = playerWorldY,
                agentNodes = agentNodes,
                butlerWorldX = butlerWorldX,
                butlerWorldY = butlerWorldY,
                erebusWorldX = world.erebusX,
                erebusWorldY = world.erebusY,
                hearthWorldX = if (isSnowstormActive) world.hearthBotX else Float.NaN,
                hearthWorldY = world.hearthBotY
            )
        }

        return true
    }

    /**
     * Pass A — Dipanggil tepat setelah `ParallaxBackgroundRenderer.draw(...)` dan sebelum tile dunia depan:
     * menggambar awan & asap volumetrik (MAX), atmospheric depth haze (Ultra/Max), dan volumetric god rays.
     */
    fun drawBackgroundEffects(
        drawScope: DrawScope,
        weather: WorldWeatherController? = null
    ) {
        val ctx = frameContext
        val features = ctx.features
        if (!features.isAnyHdEffectEnabled) return

        val agsl = if (features.usesAgslBackend) agslBackend else null

        if (features.volumetricCloudsAndSmoke && weather != null) {
            maxEffectsRenderer.drawVolumetricCloudsAndSmoke(drawScope, ctx, weather)
        }

        if (features.atmosphericHaze) {
            val handled = agsl?.drawAtmosphericHaze(drawScope, ctx) == true
            if (!handled) {
                canvasBackend.drawAtmosphericHaze(drawScope, ctx)
            }
        }

        if (features.godRays) {
            val handled = agsl?.drawGodRays(drawScope, ctx) == true
            if (!handled) {
                canvasBackend.drawGodRays(drawScope, ctx)
            }
        }
    }

    /** Menggambar pantulan planar di lantai marmer Surga & permukaan lava Neraka (khusus `MAX`). */
    fun drawPlanarReflections(
        drawScope: DrawScope,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        agentNodes: List<WorldAgentNode>,
        elapsedMs: Long
    ) {
        if (!frameContext.features.planarReflections) return
        maxEffectsRenderer.drawPlanarReflections(
            drawScope = drawScope,
            ctx = frameContext,
            world = world,
            spriteBundle = spriteBundle,
            playerPose = playerPose,
            agentNodes = agentNodes,
            elapsedMs = elapsedMs
        )
    }

    /**
     * Pass 1 bayangan (sebelum prop latar): bayangan arsitektural paralel (platform bilik, World Lock,
     * kanopi Yggdrasil) & bayangan seluruh properti latar (Pohon, Gubuk, Meja, Dermaga, Rak, Pintu, Obor).
     */
    fun drawEnvironmentAndPropShadows(
        drawScope: DrawScope,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        elapsedMs: Long
    ) {
        if (!frameContext.features.dynamicCastShadows) return
        directionalShadowRenderer.drawEnvironmentAndPropShadows(
            drawScope = drawScope,
            ctx = frameContext,
            world = world,
            spriteBundle = spriteBundle,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            elapsedMs = elapsedMs
        )
    }

    /**
     * Pass 2 bayangan (**SETELAH seluruh prop latar `yggdrasil`, dinding kayu `npc_nest_shelter`,
     * `npc_nest`, `npc_dining`, `lake_dock`, & pintu; SEBELUM karakter & NPC**):
     * agar bayangan Devil, Naga, Kucing, Butler, Erebus, & Bot jatuh nyata DI ATAS dinding kayu Gubuk,
     * batang Pohon Yggdrasil, Meja Makan, dan Pintu!
     */
    fun drawCharacterAndEntityShadows(
        drawScope: DrawScope,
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
        if (!frameContext.features.dynamicCastShadows) return
        directionalShadowRenderer.drawCharacterAndEntityShadows(
            drawScope = drawScope,
            ctx = frameContext,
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
            butlerAnimElapsedMs = butlerAnimElapsedMs
        )
    }

    /** Menggambar naungan atap kayu fisik secara ketat di dalam ruang interior Gubuk Sarang NPC. */
    fun drawShelterInteriorShade(
        drawScope: DrawScope,
        world: RealmWorld,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        if (!frameContext.features.dynamicCastShadows) return
        directionalShadowRenderer.drawShelterInteriorShade(
            drawScope = drawScope,
            ctx = frameContext,
            world = world,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )
    }

    /**
     * Mengukir kembali kerucut bayangan radial pasca-pendaran obor malam/senja/Neraka (dengan
     * `excludeSelf = true`) agar cahaya jingga obor tidak menghapus bayangan Pohon Yggdrasil, Gubuk,
     * Devil, Butler Ratatoskr, Bot Agen, maupun hewan NPC di dekatnya.
     */
    fun drawPostLightShadowOcclusion(
        drawScope: DrawScope,
        world: RealmWorld,
        playerPose: WorldPlayerPose,
        animalNpcs: List<AmbientAnimalNpc>,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        spriteBundle: WorldSpriteBundle? = null,
        isHoldingDefaultSwords: Boolean = true,
        agentNodes: List<WorldAgentNode> = emptyList(),
        elapsedMs: Long = frameContext.elapsedMs,
        butlerWorldX: Float = world.butlerX,
        butlerWorldY: Float = world.butlerY,
        butlerFacingRight: Boolean = playerPose.x >= world.butlerX,
        butlerAnimName: String = "idle",
        butlerAnimElapsedMs: Long = elapsedMs
    ) {
        if (!frameContext.features.dynamicCastShadows) return
        directionalShadowRenderer.drawPostLightShadowOcclusion(
            drawScope = drawScope,
            ctx = frameContext,
            world = world,
            playerPose = playerPose,
            animalNpcs = animalNpcs,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            spriteBundle = spriteBundle,
            isHoldingDefaultSwords = isHoldingDefaultSwords,
            agentNodes = agentNodes,
            elapsedMs = elapsedMs,
            butlerWorldX = butlerWorldX,
            butlerWorldY = butlerWorldY,
            butlerFacingRight = butlerFacingRight,
            butlerAnimName = butlerAnimName,
            butlerAnimElapsedMs = butlerAnimElapsedMs
        )
    }

    /**
     * Menggambar pendaran bilah **Demon Sword** sejati (mengikuti piksel magma bilah, nol lingkaran bulat)
     * setelah selubung malam agar bilah api Demon Sword menyala tajam menembus kegelapan malam.
     */
    fun drawDemonSwordGlow(
        drawScope: DrawScope,
        devilAtlas: LoadedCharacterAtlas?,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        squashScaleX: Float,
        squashScaleY: Float,
        nightFactor: Float,
        isHellZone: Boolean,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (devilAtlas == null) return
        demonSwordGlowRenderer.drawDemonSwordGlow(
            drawScope = drawScope,
            devilAtlas = devilAtlas,
            worldX = worldX,
            worldY = worldY,
            cameraOriginX = cameraOriginX,
            cameraOriginY = cameraOriginY,
            worldScale = worldScale,
            facingRight = facingRight,
            animName = animName,
            animElapsedMs = animElapsedMs,
            squashScaleX = squashScaleX,
            squashScaleY = squashScaleY,
            nightFactor = nightFactor,
            isHellZone = isHellZone,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing
        )
    }

    /** Menggambar genangan air hujan berfisika riak, pantulan planar, & jejak sepatu basah (khusus `EXTREME` & `MAX`). */
    fun drawRainPuddles(
        drawScope: DrawScope,
        puddles: RainPuddlePhysicsController,
        weather: WorldWeatherController,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        isHoldingDefaultSwords: Boolean,
        animalNpcs: List<AmbientAnimalNpc>,
        elapsedMs: Long
    ) {
        if (!frameContext.features.rainPuddles) return
        rainPuddleRenderer.drawPuddles(
            drawScope = drawScope,
            ctx = frameContext,
            puddles = puddles,
            weather = weather,
            world = world,
            spriteBundle = spriteBundle,
            playerPose = playerPose,
            isHoldingDefaultSwords = isHoldingDefaultSwords,
            animalNpcs = animalNpcs,
            elapsedMs = elapsedMs
        )
    }

    /**
     * Mencoba menggambar satu sprite (Devil, Yggdrasil, NPC, atau Bot) dengan shader per-pixel
     * Normal Map di mode `MAX` (Android 13+). Mengembalikan `false` jika fallback standar harus dipakai.
     */
    fun tryDrawNormalLitSprite(
        drawScope: DrawScope,
        normalCacheKey: String,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        worldY: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        torches: List<TorchAnchor>,
        squashScaleX: Float = 1f,
        squashScaleY: Float = 1f,
        world: RealmWorld? = null,
        isSnowstormActive: Boolean = false
    ): Boolean {
        val ctx = frameContext
        if (!ctx.features.normalMapPerPixelLighting) return false
        val maxBackend = maxRenderEffectBackend ?: return false
        val normalBmp = normalMapCache.getNormalBitmap(normalCacheKey) ?: return false

        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val scale = ctx.worldScale
        val anchorX = ((worldX - ctx.cameraOriginX) * scale).roundToInt().toFloat()
        val anchorY = ((worldY - ctx.cameraOriginY) * scale).roundToInt().toFloat()
        val dstW = (atlas.frameWidth * scale * squashScaleX).coerceAtLeast(1f)
        val dstH = (atlas.frameHeight * scale * squashScaleY).coerceAtLeast(1f)
        val anchorOffsetX = atlas.anchor.x * scale * squashScaleX
        val anchorOffsetY = atlas.anchor.y * scale * squashScaleY
        val dstLeft = anchorX - anchorOffsetX
        val dstTop = anchorY - anchorOffsetY
        val entityZone = world?.zoneBounds?.zoneAtWorldX(worldX) ?: ctx.currentZone
        val overheadShade = if (world != null && ctx.features.dynamicCastShadows && normalCacheKey != "yggdrasil") {
            DirectionalShadowMath.computeOverheadOcclusion(
                worldX = worldX,
                feetWorldY = worldY,
                world = world,
                sunAngleRad = ctx.sunAngleRad,
                sunElev = ctx.sunElev,
                isSnowstormActive = isSnowstormActive
            )
        } else {
            0f
        }

        return maxBackend.drawNormalLitSprite(
            drawScope = drawScope,
            albedoBitmap = loaded.bodySheet.asAndroidBitmap(),
            normalBitmap = normalBmp,
            srcLeft = col * atlas.frameWidth,
            srcTop = row * atlas.frameHeight,
            srcW = atlas.frameWidth,
            srcH = atlas.frameHeight,
            dstLeft = dstLeft,
            dstTop = dstTop,
            dstW = dstW,
            dstH = dstH,
            flipX = !facingRight,
            ctx = ctx,
            worldX = worldX,
            worldY = worldY,
            torches = torches,
            entityZone = entityZone,
            overheadShade = overheadShade
        )
    }

    /** Mengembalikan efek Depth of Field GPU untuk lapisan parallax latar (khusus `MAX` API 33+). */
    fun backdropDofRenderEffect(): ComposeRenderEffect? {
        if (!frameContext.features.depthOfFieldBlur) return null
        return maxRenderEffectBackend?.backdropDofEffect()
    }

    /** Membangun rantai GPU `RenderEffect` untuk mode `EXTREME` (1-pass) dan `MAX` (multi-pass HDR Bloom). */
    fun buildWorldChainRenderEffect(
        weather: WorldWeatherController,
        cinematicPostFxEnabled: Boolean,
        viewportWidthOverride: Float = frameContext.viewportW,
        viewportHeightOverride: Float = frameContext.viewportH
    ): ComposeRenderEffect? {
        if (!frameContext.features.requiresMultiLayerRenderEffect) return null
        if (viewportWidthOverride > 1f && viewportHeightOverride > 1f) {
            frameContext.viewportW = viewportWidthOverride
            frameContext.viewportH = viewportHeightOverride
        }
        return maxRenderEffectBackend?.buildWorldChainEffect(
            ctx = frameContext,
            wetness = weather.wetness,
            enablePostFx = cinematicPostFxEnabled
        )
    }

    /**
     * Pass B — Dipanggil setelah pencahayaan obor standar & partikel, sebelum nameplate player:
     * menggambar cuaca dinamis (MAX), selective bloom, dynamic 2D rim-light, heat shimmer (Ultra),
     * dan cinematic color grading + vignette (dilewati bila sudah ditangani oleh rantai `RenderEffect` MAX).
     */
    fun drawForegroundAndPostProcessEffects(
        drawScope: DrawScope,
        weather: WorldWeatherController? = null,
        world: RealmWorld? = null,
        skipColorGradeAndVignette: Boolean = false
    ) {
        val ctx = frameContext
        val features = ctx.features
        if (!features.isAnyHdEffectEnabled) return

        val agsl = if (features.usesAgslBackend) agslBackend else null

        if (features.dynamicWeather && weather != null && world != null) {
            maxEffectsRenderer.drawWeatherOverlay(drawScope, ctx, weather, world)
        }

        if (features.foregroundVolumetricMist) {
            val handled = agsl?.drawForegroundVolumetricMist(drawScope, ctx) == true
            if (!handled) {
                canvasBackend.drawForegroundVolumetricMist(drawScope, ctx)
            }
        }

        if (features.selectiveBloom) {
            canvasBackend.drawSelectiveBloom(drawScope, ctx)
        }

        if (features.dynamicRimLight && agsl != null) {
            agsl.drawDynamicRimLights(drawScope, ctx)
        }

        if (features.heatShimmer && agsl != null) {
            agsl.drawHeatShimmer(drawScope, ctx)
        }

        if (features.lensRaindrops && ctx.weatherRainIntensity > 0.08f) {
            val handled = agsl?.drawLensRaindrops(drawScope, ctx) == true
            if (!handled) {
                canvasBackend.drawLensRaindrops(drawScope, ctx)
            }
        }

        if (!skipColorGradeAndVignette && features.colorGradingAndVignette) {
            val handled = agsl?.drawColorGradingAndVignette(drawScope, ctx) == true
            if (!handled) {
                canvasBackend.drawColorGradingAndVignette(drawScope, ctx)
            }
        }
    }

    private fun populateBloomEmitters(
        ctx: HdFrameContext,
        world: RealmWorld,
        booths: List<BoothSlot>,
        agentNodes: List<WorldAgentNode>,
        activeDoorSessionName: String?,
        isPlayerAtDoor: Boolean,
        playerWorldX: Float,
        playerWorldY: Float,
        playerFacingRight: Boolean,
        sunElev: Float,
        features: HdShaderFeatureFlags,
        isSnowstormActive: Boolean = false,
        hearthWarmthLevel: Float = 0f,
        isLakeFrozen: Boolean = false,
        isHoldingDefaultSwords: Boolean = true
    ) {
        val scale = ctx.worldScale
        val camX = ctx.cameraOriginX
        val camY = ctx.cameraOriginY
        val bloomBoost = when (features.effectiveLevel) {
            HdShaderLevel.MAX -> 0.72f
            HdShaderLevel.EXTREME -> 1.08f
            HdShaderLevel.ULTRA -> 1.18f
            HdShaderLevel.BALANCED,
            HdShaderLevel.OFF -> 0.90f
        }

        // 1. Obor & lentera (halo bloom luar halus, hanya untuk obor yang menyala & ikut meredup bila tertutup badan pemain).
        val torches = world.torches
        for (i in torches.indices) {
            val torch = torches[i]
            val isLit = ctx.isTorchLit(i)
            val baseIntensity = CelestialOrbitMath.torchLightIntensity(torch.zone, sunElev, isLit = isLit)
            if (baseIntensity <= 0.08f) continue
            val cover = TorchLightMath.playerOcclusionCover(
                torchFlameX = torch.x,
                torchFlameY = torch.y - 10f,
                playerWorldX = playerWorldX,
                playerWorldY = playerWorldY
            )
            val occScale = TorchLightMath.occludedGlowAlphaScale(cover)
            val sx = (torch.x - camX) * scale
            val sy = (torch.y - 10f - camY) * scale
            val kind = if (torch.zone == WorldZone.HEAVEN) HdBloomKind.HEAVEN_HOLY else HdBloomKind.WARM_TORCH
            ctx.addBloomEmitter(
                screenX = sx,
                screenY = sy,
                radiusPx = 42f * scale * TorchLightMath.occludedRadiusScale(cover),
                alpha = 0.24f * baseIntensity * occScale * bloomBoost,
                kind = kind
            )
        }

        // 2. Permukaan kolam lava Neraka (2-3 titik bloom hangat sepanjang kolam lava).
        if (world.lavaWidthTiles > 0) {
            val tileSize = RealmLayout.TILE_SIZE.toFloat()
            val lavaLeftWorld = world.lavaStartTileX * tileSize
            val lavaWidthWorld = world.lavaWidthTiles * tileSize
            val lavaSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * tileSize + 8f
            val samples = 3
            for (s in 0 until samples) {
                val frac = (s + 0.5f) / samples.toFloat()
                val sx = (lavaLeftWorld + lavaWidthWorld * frac - camX) * scale
                val sy = (lavaSurfaceWorldY - camY) * scale
                ctx.addBloomEmitter(
                    screenX = sx,
                    screenY = sy,
                    radiusPx = 58f * scale,
                    alpha = 0.26f * bloomBoost,
                    kind = HdBloomKind.LAVA_EMBER
                )
            }
        }

        // 3. Pintu portal (White Door + gerbang bilik agen).
        val whiteDoorSx = (world.whiteDoorX - camX) * scale
        val whiteDoorSy = (world.whiteDoorY - 22f - camY) * scale
        ctx.addBloomEmitter(
            screenX = whiteDoorSx,
            screenY = whiteDoorSy,
            radiusPx = 38f * scale,
            alpha = 0.24f * bloomBoost,
            kind = HdBloomKind.HEAVEN_HOLY
        )

        for (i in booths.indices) {
            val booth = booths[i]
            var isHot = false
            if (isPlayerAtDoor && activeDoorSessionName != null) {
                for (j in agentNodes.indices) {
                    val node = agentNodes[j]
                    if (node.slotIndex == booth.slotIndex && node.sessionName == activeDoorSessionName) {
                        isHot = true
                        break
                    }
                }
            }
            val doorSx = (booth.doorX - camX) * scale
            val doorSy = (booth.doorY - 22f - camY) * scale
            val doorKind = when (booth.zone) {
                WorldZone.HEAVEN -> HdBloomKind.HEAVEN_HOLY
                WorldZone.HELL -> HdBloomKind.DEMON_CRIMSON
                WorldZone.EARTH -> HdBloomKind.PORTAL_ARCANA
            }
            ctx.addBloomEmitter(
                screenX = doorSx,
                screenY = doorSy,
                radiusPx = (if (isHot) 40f else 28f) * scale,
                alpha = (if (isHot) 0.30f else 0.16f) * bloomBoost,
                kind = doorKind
            )
        }

        // 4. Karakter Pemain Devil: tidak memakai bola bloom bulat (pendaran pedang kini ditangani
        //    secara presisi mengikuti kontur bilah Demon Sword melalui `DemonSwordGlowRenderer`).

        // 4b. Kilau pantulan air atau kristal es lembut di permukaan Danau Bumi (redup saat malam agar malam tetap gelap).
        if (world.lakeWidthTiles > 0) {
            val lakeMidSx = ((world.lakeLeftWorldX + world.lakeRightWorldX) * 0.5f - camX) * scale
            val lakeSurfSy = (world.lakeSurfaceWorldY + 6f - camY) * scale
            val nightDim = (1f - ctx.nightFactor * 0.72f).coerceIn(0.25f, 1f)
            ctx.addBloomEmitter(
                screenX = lakeMidSx,
                screenY = lakeSurfSy,
                radiusPx = 64f * scale,
                alpha = (if (isLakeFrozen) 0.16f else 0.14f) * bloomBoost * nightDim,
                kind = if (isLakeFrozen) HdBloomKind.EYE_GLINT else HdBloomKind.PORTAL_ARCANA
            )
        }

        // 5. Pendaran tungku hangat Hearth Bot saat badai salju aktif.
        if (isSnowstormActive) {
            val hearthSx = (world.hearthBotX - camX) * scale
            val hearthSy = (world.hearthBotY - 16f - camY) * scale
            val warmth = hearthWarmthLevel.coerceIn(0f, 1f)
            ctx.addBloomEmitter(
                screenX = hearthSx,
                screenY = hearthSy,
                radiusPx = (46f + warmth * 26f) * scale,
                alpha = (0.30f + warmth * 0.24f) * bloomBoost,
                kind = HdBloomKind.WARM_TORCH
            )
        }
    }

    private fun populateRimTargets(
        ctx: HdFrameContext,
        torches: List<TorchAnchor>,
        playerWorldX: Float,
        playerWorldY: Float,
        agentNodes: List<WorldAgentNode>,
        butlerWorldX: Float,
        butlerWorldY: Float,
        erebusWorldX: Float,
        erebusWorldY: Float,
        hearthWorldX: Float = Float.NaN,
        hearthWorldY: Float = 0f
    ) {
        addCharacterRimTarget(
            ctx = ctx,
            torches = torches,
            worldX = playerWorldX,
            worldY = playerWorldY - 26f,
            radiusWorldX = 18f,
            radiusWorldY = 24f,
            intensityBoost = 0.72f
        )

        addCharacterRimTarget(
            ctx = ctx,
            torches = torches,
            worldX = butlerWorldX,
            worldY = butlerWorldY - 22f,
            radiusWorldX = 16f,
            radiusWorldY = 22f,
            intensityBoost = 0.85f
        )

        addCharacterRimTarget(
            ctx = ctx,
            torches = torches,
            worldX = erebusWorldX,
            worldY = erebusWorldY - 26f,
            radiusWorldX = 18f,
            radiusWorldY = 26f,
            intensityBoost = 0.85f
        )

        if (!hearthWorldX.isNaN()) {
            addCharacterRimTarget(
                ctx = ctx,
                torches = torches,
                worldX = hearthWorldX,
                worldY = hearthWorldY - 22f,
                radiusWorldX = 16f,
                radiusWorldY = 22f,
                intensityBoost = 0.90f
            )
        }

        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            addCharacterRimTarget(
                ctx = ctx,
                torches = torches,
                worldX = node.pedestalX,
                worldY = node.pedestalY - 22f,
                radiusWorldX = 17f,
                radiusWorldY = 23f,
                intensityBoost = 0.80f
            )
        }
    }

    private fun addCharacterRimTarget(
        ctx: HdFrameContext,
        torches: List<TorchAnchor>,
        worldX: Float,
        worldY: Float,
        radiusWorldX: Float,
        radiusWorldY: Float,
        intensityBoost: Float
    ) {
        val scale = ctx.worldScale
        val cx = (worldX - ctx.cameraOriginX) * scale
        val cy = (worldY - ctx.cameraOriginY) * scale
        val rx = radiusWorldX * scale
        val ry = radiusWorldY * scale

        // Cari obor MENYALA terdekat dalam radius 220px dunia; jika tidak ada, gunakan arah Matahari/Bulan.
        var nearestTorch: TorchAnchor? = null
        var bestDistSq = 220f * 220f
        for (i in torches.indices) {
            val t = torches[i]
            if (!ctx.isTorchLit(i)) continue
            if (CelestialOrbitMath.torchLightIntensity(t.zone, ctx.sunElev, isLit = true) <= 0.08f) continue
            val dx = t.x - worldX
            val dy = (t.y - 10f) - worldY
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                nearestTorch = t
            }
        }

        val rimR: Float
        val rimG: Float
        val rimB: Float
        val baseIntensity: Float
        if (nearestTorch != null) {
            val torchSx = (nearestTorch.x - ctx.cameraOriginX) * scale
            val torchSy = (nearestTorch.y - 10f - ctx.cameraOriginY) * scale
            ctx.computeNormalizedDirection(torchSx, torchSy, cx, cy, scratchDir)
            val proximity = (1f - kotlin.math.sqrt(bestDistSq.toDouble()).toFloat() / 220f).coerceIn(0.25f, 1f)
            if (nearestTorch.zone == WorldZone.HEAVEN) {
                rimR = 1.00f
                rimG = 0.94f
                rimB = 0.72f
            } else {
                rimR = 1.00f
                rimG = 0.64f
                rimB = 0.28f
            }
            baseIntensity = 0.42f * proximity
        } else {
            val useMoon = ctx.currentZone == WorldZone.EARTH && ctx.sunElev <= 0.02f
            val lightX = if (useMoon) ctx.moonScreenX else ctx.sunScreenX
            val lightY = if (useMoon) ctx.moonScreenY else ctx.sunScreenY
            ctx.computeNormalizedDirection(lightX, lightY, cx, cy, scratchDir)
            when {
                ctx.currentZone == WorldZone.HELL -> {
                    rimR = 1.00f
                    rimG = 0.36f
                    rimB = 0.22f
                    baseIntensity = 0.30f
                }
                ctx.currentZone == WorldZone.HEAVEN -> {
                    rimR = 1.00f
                    rimG = 0.96f
                    rimB = 0.80f
                    baseIntensity = 0.32f
                }
                useMoon -> {
                    rimR = 0.42f
                    rimG = 0.56f
                    rimB = 0.84f
                    baseIntensity = 0.08f
                }
                ctx.sunsetFactor > 0.12f -> {
                    rimR = 1.00f
                    rimG = 0.62f
                    rimB = 0.28f
                    baseIntensity = 0.36f
                }
                ctx.dawnFactor > 0.12f -> {
                    rimR = 1.00f
                    rimG = 0.76f
                    rimB = 0.62f
                    baseIntensity = 0.32f
                }
                else -> {
                    rimR = 1.00f
                    rimG = 0.95f
                    rimB = 0.80f
                    baseIntensity = 0.24f
                }
            }
        }

        ctx.addRimTarget(
            centerScreenX = cx,
            centerScreenY = cy,
            radiusX = rx,
            radiusY = ry,
            lightDirX = scratchDir[0],
            lightDirY = scratchDir[1],
            r = rimR,
            g = rimG,
            b = rimB,
            intensity = baseIntensity * intensityBoost
        )
    }
}
