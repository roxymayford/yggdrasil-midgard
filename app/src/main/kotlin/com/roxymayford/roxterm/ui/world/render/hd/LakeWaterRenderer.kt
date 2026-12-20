package com.roxymayford.roxterm.ui.world.render.hd

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.ui.world.AmbientAnimalNpc
import com.roxymayford.roxterm.ui.world.WorldPlayerPose
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.render.LoadedCharacterAtlas
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasParser
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Kontrak backend AGSL agnostik API untuk merender permukaan Air Danau HD & Es Beku Musim Salju
 * agar pemanggil di `WorldScreen` bebas pelanggaran Android Lint `NewApi`.
 */
private interface LakeShaderBridge {
    val isAvailable: Boolean

    fun drawLiquidWater(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        pulseScale: Float,
        dawnFactor: Float,
        sunsetFactor: Float,
        nightFactor: Float,
        rippleNormX: Float,
        rippleAgeSec: Float,
        pixelSize: Float,
        quality: Float,
        playerNormX: Float,
        playerHeightNorm: Float,
        playerReflStrength: Float
    ): Boolean

    fun drawFrozenIce(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        pulseScale: Float,
        nightFactor: Float,
        stormIntensity: Float,
        pixelSize: Float,
        quality: Float
    ): Boolean
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslLakeShaderBackend : LakeShaderBridge {
    private val waterShader: RuntimeShader? = compile("lake_water", HdShaderSources.LAKE_WATER_AGSL)
    private val iceShader: RuntimeShader? = compile("frozen_lake_ice", HdShaderSources.FROZEN_LAKE_ICE_AGSL)
    private val paint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }

    override val isAvailable: Boolean = waterShader != null && iceShader != null

    override fun drawLiquidWater(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        pulseScale: Float,
        dawnFactor: Float,
        sunsetFactor: Float,
        nightFactor: Float,
        rippleNormX: Float,
        rippleAgeSec: Float,
        pixelSize: Float,
        quality: Float,
        playerNormX: Float,
        playerHeightNorm: Float,
        playerReflStrength: Float
    ): Boolean {
        val shader = waterShader ?: return false
        shader.setFloatUniform("iRect", left, top, right, bottom)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        shader.setFloatUniform("iDawnFactor", dawnFactor)
        shader.setFloatUniform("iSunsetFactor", sunsetFactor)
        shader.setFloatUniform("iNightFactor", nightFactor)
        shader.setFloatUniform("iRippleNormX", rippleNormX)
        shader.setFloatUniform("iRippleAge", rippleAgeSec)
        shader.setFloatUniform("iPixelSize", pixelSize)
        shader.setFloatUniform("iQuality", quality)
        shader.setFloatUniform("iPlayerNormX", playerNormX)
        shader.setFloatUniform("iPlayerHeightNorm", playerHeightNorm)
        shader.setFloatUniform("iPlayerReflStrength", playerReflStrength)
        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    override fun drawFrozenIce(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        timeSec: Float,
        pulseScale: Float,
        nightFactor: Float,
        stormIntensity: Float,
        pixelSize: Float,
        quality: Float
    ): Boolean {
        val shader = iceShader ?: return false
        shader.setFloatUniform("iRect", left, top, right, bottom)
        shader.setFloatUniform("iTime", timeSec)
        shader.setFloatUniform("iPulseScale", pulseScale)
        shader.setFloatUniform("iNightFactor", nightFactor)
        shader.setFloatUniform("iStormIntensity", stormIntensity)
        shader.setFloatUniform("iPixelSize", pixelSize)
        shader.setFloatUniform("iQuality", quality)
        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(left, top, right, bottom, paint)
        return true
    }

    private fun compile(name: String, source: String): RuntimeShader? {
        return try {
            RuntimeShader(source)
        } catch (error: RuntimeException) {
            SafeLogger.w(TAG, "Gagal kompilasi AGSL shader danau '$name', pakai fallback Canvas", error)
            null
        }
    }

    companion object {
        private const val TAG = "AgslLakeShader"
    }
}

/**
 * Perender Danau Bumi nol-alokasi 60 fps yang berskala langsung dengan opsi grafik (`OFF..MAX`):
 * - **Musim Semi / Kemarau / Gugur:** Shader air dinamis (AGSL HD GPU pada API 33+, fallback Canvas
 *   halus pada API 29–32) yang 100% transparan di atas puncak ombak agar latar belakang padang Bumi
 *   menyambung mulus tanpa garis potong horizontal.
 * - **Musim Salju (`isFrozen = true`):** Membeku penuh menjadi permukaan es kristal glasial padat
 *   dengan kilau diagonal, retakan organik, gelembung beku, dan kilau prismatik di mode `MAX`.
 */
class LakeWaterRenderer(
    apiLevel: Int = Build.VERSION.SDK_INT
) {
    private val agslBridge: LakeShaderBridge? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            apiLevel >= Build.VERSION_CODES.TIRAMISU
        ) {
            val candidate = AgslLakeShaderBackend()
            if (candidate.isAvailable) candidate else null
        } else {
            null
        }

    private val basinPebbleDark = Color(0xFF2B3552)
    private val basinPebbleLight = Color(0xFF4D5D7C)
    private val ambientFishColor = Color(0xFF1A4278)
    private val ambientFishGoldColor = Color(0xFF9C7230)

    private val waterSurfDay = Color(0xFF3DC7F5)
    private val waterUpperMidDay = Color(0xFF1F8AD6)
    private val waterLowerMidDay = Color(0xFF14569E)
    private val waterDeepDay = Color(0xFF0A2963)
    private val waterSurfNight = Color(0xFF173D7A)
    private val waterUpperMidNight = Color(0xFF0F2C5E)
    private val waterLowerMidNight = Color(0xFF0A1F47)
    private val waterDeepNight = Color(0xFF05102E)
    private val waterFoamColor = Color(0xFFE6FAFF)
    private val waterCausticColor = Color(0xFF8FF5FF)
    private val waterLanternGlow = Color(0xFFFFC757)
    private val waterSunsetReflect = Color(0xFFFF8F4D)
    private val waterDawnReflect = Color(0xFFFFA8B8)
    private val waterRayColor = Color(0xFFC2F5FF)

    private val iceTopCrust = Color(0xFFEDF8FF)
    private val iceMidBody = Color(0xFF66C7F2)
    private val iceDeepBody = Color(0xFF215794)
    private val iceSheenColor = Color(0xFFD8F4FF)
    private val iceCrackColor = Color(0xFFF7FCFF)
    private val iceOutlineColor = Color(0xFF233E63)

    /**
     * Lapisan belakang danau (digambar SEBELUM karakter & dermaga):
     * - Saat cair: hanya menggambar kerikil dasar danau serta siluet ikan ambien yang terklip ketat
     *   di bawah palung gelombang (tanpa persegi gelap di atas ombak sehingga latar padang Bumi tidak terpotong!).
     * - Saat musim Salju: menggambar lapisan es kristal padat penuh dari `top` ke `bottom`.
     */
    fun drawLakeBack(
        drawScope: DrawScope,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        daySeconds: Float,
        elapsedMs: Long,
        isFrozen: Boolean,
        stormIntensity: Float,
        reduceFlashing: Boolean,
        hdShaderLevel: HdShaderLevel = HdShaderLevel.BALANCED,
        animatedFish: Map<String, LoadedCharacterAtlas> = emptyMap()
    ) {
        if (world.lakeWidthTiles <= 0) return
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        val left = (world.lakeLeftWorldX - cameraOriginX) * worldScale
        val right = (world.lakeRightWorldX - cameraOriginX) * worldScale
        val top = (world.lakeSurfaceWorldY - cameraOriginY) * worldScale
        val bottom = (world.lakeBottomWorldY - cameraOriginY) * worldScale
        if (right <= 0f || left >= viewportW || bottom <= 0f || top >= viewportH) return

        val lakeW = right - left
        val lakeH = bottom - top
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val quality = qualityTierFor(hdShaderLevel)

        // 1. Kerikil dasar bedrock di lantai cekungan danau (aman di dasar bawah, tidak pernah menyentuh permukaan).
        for (i in 0 until world.lakeWidthTiles) {
            val pebbleX = left + (i + 0.25f) * 32f * worldScale
            val pebbleW = (6f + (i % 3) * 3f) * worldScale
            val pebbleH = (3f + (i % 2) * 1.5f) * worldScale
            drawScope.drawRect(
                color = if (i % 2 == 0) basinPebbleDark else basinPebbleLight,
                topLeft = Offset(pebbleX, bottom - pebbleH),
                size = Size(pebbleW, pebbleH)
            )
        }

        // 2. Siluet ikan ambien & kaustik dasar danau beranimasi (terklip aman di bawah palung gelombang).
        if (!isFrozen) {
            if (hdShaderLevel != HdShaderLevel.OFF) {
                val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
                val sunElev = sin(sunAngle.toDouble()).toFloat()
                val dawnFactor = CelestialOrbitMath.earthDawnFactor(sunAngle)
                val sunsetFactor = CelestialOrbitMath.earthSunsetFactor(sunAngle)
                val nightFactor = CelestialOrbitMath.earthNightFactor(sunElev)
                drawLakebedFloorCausticsBack(
                    drawScope = drawScope,
                    left = left,
                    top = top,
                    lakeW = lakeW,
                    lakeH = lakeH,
                    worldScale = worldScale,
                    elapsedMs = elapsedMs,
                    reduceFlashing = reduceFlashing,
                    causticAlpha = floorCausticIntensity(
                        nightFactor = nightFactor,
                        dawnFactor = dawnFactor,
                        sunsetFactor = sunsetFactor,
                        quality = quality
                    ),
                    sunsetFactor = sunsetFactor
                )
            }
            drawAmbientUnderwaterFish(
                drawScope = drawScope,
                left = left,
                top = top,
                lakeW = lakeW,
                lakeH = lakeH,
                worldScale = worldScale,
                elapsedMs = elapsedMs,
                reduceFlashing = reduceFlashing,
                animatedFish = animatedFish
            )
        }

        // 3. Jika musim Salju: gambar lapisan ES BEKU PADAT penuh di pass belakang agar Devil menapak di atasnya.
        if (isFrozen) {
            val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
            val sunElev = sin(sunAngle.toDouble()).toFloat()
            val nightFactor = CelestialOrbitMath.earthNightFactor(sunElev)
            val timeSec = (elapsedMs % 600_000L) / 1000f
            val pulseScale = if (reduceFlashing) 0f else 1f

            val handled = agslBridge?.drawFrozenIce(
                drawScope = drawScope,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                timeSec = timeSec,
                pulseScale = pulseScale,
                nightFactor = nightFactor,
                stormIntensity = stormIntensity.coerceIn(0f, 1f),
                pixelSize = px,
                quality = quality
            ) == true

            if (!handled) {
                drawFrozenIceFallback(
                    drawScope = drawScope,
                    left = left,
                    top = top,
                    lakeW = lakeW,
                    lakeH = lakeH,
                    worldScale = worldScale,
                    nightFactor = nightFactor,
                    stormIntensity = stormIntensity,
                    quality = quality
                )
            }
        }
    }

    /**
     * Lapisan depan shader air danau cair (digambar SETELAH karakter, dermaga, & pelampung)
     * agar kaki pemain, tiang dermaga, dan kail pancing terlihat benar-benar terendam di bawah
     * permukaan air HD yang berkilau dan menyambung mulus dengan latar padang Bumi di atas ombak.
     */
    fun drawLakeWaterFront(
        drawScope: DrawScope,
        world: RealmWorld,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        daySeconds: Float,
        elapsedMs: Long,
        isFrozen: Boolean,
        reduceFlashing: Boolean,
        rippleWorldX: Float,
        rippleAgeSec: Float,
        hdShaderLevel: HdShaderLevel = HdShaderLevel.BALANCED,
        playerWorldX: Float = Float.NaN,
        playerWorldY: Float = Float.NaN,
        playerInWater: Boolean = false
    ) {
        if (isFrozen || world.lakeWidthTiles <= 0) return
        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        val left = (world.lakeLeftWorldX - cameraOriginX) * worldScale
        val right = (world.lakeRightWorldX - cameraOriginX) * worldScale
        val top = (world.lakeSurfaceWorldY - cameraOriginY) * worldScale
        val bottom = (world.lakeBottomWorldY - cameraOriginY) * worldScale
        if (right <= 0f || left >= viewportW || bottom <= 0f || top >= viewportH) return

        val sunAngle = CelestialOrbitMath.sunAngleRad(daySeconds)
        val sunElev = sin(sunAngle.toDouble()).toFloat()
        val dawnFactor = CelestialOrbitMath.earthDawnFactor(sunAngle)
        val sunsetFactor = CelestialOrbitMath.earthSunsetFactor(sunAngle)
        val nightFactor = CelestialOrbitMath.earthNightFactor(sunElev)
        val timeSec = (elapsedMs % 600_000L) / 1000f
        val pulseScale = if (reduceFlashing) 0f else 1f
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val quality = qualityTierFor(hdShaderLevel)

        val lakeWorldW = (world.lakeRightWorldX - world.lakeLeftWorldX).coerceAtLeast(1f)
        val rippleNormX = ((rippleWorldX - world.lakeLeftWorldX) / lakeWorldW).coerceIn(0f, 1f)
        val playerNormX = playerReflectionNormX(playerWorldX, world.lakeLeftWorldX, world.lakeRightWorldX)
        val playerHeightNorm = if (playerWorldY.isNaN()) {
            0f
        } else {
            ((world.lakeSurfaceWorldY - playerWorldY) / 88f).coerceIn(0f, 1f)
        }
        val playerReflStrength = playerReflectionStrength(
            playerWorldX = playerWorldX,
            playerWorldY = playerWorldY,
            lakeLeftWorldX = world.lakeLeftWorldX,
            lakeRightWorldX = world.lakeRightWorldX,
            lakeSurfaceWorldY = world.lakeSurfaceWorldY,
            isFrozen = isFrozen,
            playerInWater = playerInWater,
            quality = quality
        )

        val handled = agslBridge?.drawLiquidWater(
            drawScope = drawScope,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            timeSec = timeSec,
            pulseScale = pulseScale,
            dawnFactor = dawnFactor,
            sunsetFactor = sunsetFactor,
            nightFactor = nightFactor,
            rippleNormX = rippleNormX,
            rippleAgeSec = rippleAgeSec,
            pixelSize = px,
            quality = quality,
            playerNormX = playerNormX,
            playerHeightNorm = playerHeightNorm,
            playerReflStrength = playerReflStrength
        ) == true

        if (!handled) {
            drawLiquidWaterFallback(
                drawScope = drawScope,
                left = left,
                top = top,
                lakeW = right - left,
                lakeH = bottom - top,
                worldScale = worldScale,
                timeSec = timeSec,
                pulseScale = pulseScale,
                dawnFactor = dawnFactor,
                sunsetFactor = sunsetFactor,
                nightFactor = nightFactor,
                rippleNormX = rippleNormX,
                rippleAgeSec = rippleAgeSec,
                quality = quality,
                playerNormX = playerNormX,
                playerReflStrength = playerReflStrength
            )
        }
    }

    /**
     * Menggambar pantulan sprite berombak di permukaan Danau Bumi cair (mode `ULTRA..MAX`):
     * dermaga kayu, siluet pemain Devil, dan hingga 3 hewan NPC terdekat di tepian danau.
     * Nol alokasi objek pada 60 fps dengan membagi sprite terbalik ke `4..6` pita horizontal beriak.
     */
    fun drawLakeSurfaceReflections(
        drawScope: DrawScope,
        world: RealmWorld,
        spriteBundle: WorldSpriteBundle?,
        playerPose: WorldPlayerPose,
        playerInWater: Boolean,
        isHoldingDefaultSwords: Boolean,
        animalNpcs: List<AmbientAnimalNpc>,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        hdShaderLevel: HdShaderLevel
    ) {
        if (spriteBundle == null || world.lakeWidthTiles <= 0) return
        val stripCount = reflectionStripCountFor(hdShaderLevel)
        if (stripCount <= 0) return

        val viewportW = drawScope.size.width
        val viewportH = drawScope.size.height
        val lakeLeft = (world.lakeLeftWorldX - cameraOriginX) * worldScale
        val lakeRight = (world.lakeRightWorldX - cameraOriginX) * worldScale
        val lakeWaveTop = (world.lakeSurfaceWorldY + 5f - cameraOriginY) * worldScale
        val lakeBottom = (world.lakeBottomWorldY - cameraOriginY) * worldScale
        if (lakeRight <= 0f || lakeLeft >= viewportW || lakeBottom <= 0f || lakeWaveTop >= viewportH) return
        if (lakeRight - lakeLeft <= 4f || lakeBottom - lakeWaveTop <= 4f) return

        val clippedLeft = lakeLeft.coerceIn(0f, viewportW)
        val clippedTop = lakeWaveTop.coerceIn(0f, viewportH)
        val clippedRight = lakeRight.coerceIn(clippedLeft, viewportW)
        val clippedBottom = lakeBottom.coerceIn(clippedTop, viewportH)
        if (clippedRight - clippedLeft <= 2f || clippedBottom - clippedTop <= 2f) return

        val groundSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val timeSec = (elapsedMs % 600_000L) / 1000f
        val allowPulsing = !reduceFlashing

        drawScope.clipRect(
            left = clippedLeft,
            top = clippedTop,
            right = clippedRight,
            bottom = clippedBottom
        ) {
            // 1. Pantulan berombak dermaga kayu di tepi kanan danau.
            val dockAtlas = spriteBundle.lakeDockAtlas
            if (dockAtlas != null) {
                drawRippledSpriteReflection(
                    drawScope = drawScope,
                    loaded = dockAtlas,
                    worldX = world.lakeDockX,
                    surfaceWorldY = groundSurfaceWorldY + 5f,
                    feetGapWorldY = 0f,
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    worldScale = worldScale,
                    facingRight = true,
                    animName = "idle",
                    animElapsedMs = elapsedMs,
                    baseAlpha = 0.22f,
                    verticalSquash = 0.62f,
                    stripCount = stripCount,
                    timeSec = timeSec,
                    allowPulsing = allowPulsing
                )
            }

            // 2. Pantulan berombak pemain Devil di tepi atau saat melompati permukaan danau.
            val devilKey = if (isHoldingDefaultSwords) "devil" else "devil_unarmed"
            val devilAtlas = spriteBundle.characters[devilKey] ?: spriteBundle.characters["devil"]
            val lakeMinWorldX = world.lakeLeftWorldX - 36f
            val lakeMaxWorldX = world.lakeRightWorldX + 48f
            if (devilAtlas != null &&
                !playerInWater &&
                playerPose.x in lakeMinWorldX..lakeMaxWorldX &&
                playerPose.y <= groundSurfaceWorldY + 6f &&
                (groundSurfaceWorldY - playerPose.y) < 88f
            ) {
                val heightFade = (1f - ((groundSurfaceWorldY - playerPose.y).coerceAtLeast(0f) / 88f) * 0.65f)
                drawRippledSpriteReflection(
                    drawScope = drawScope,
                    loaded = devilAtlas,
                    worldX = playerPose.x,
                    surfaceWorldY = groundSurfaceWorldY + 5f,
                    feetGapWorldY = (groundSurfaceWorldY - playerPose.y).coerceAtLeast(0f),
                    cameraOriginX = cameraOriginX,
                    cameraOriginY = cameraOriginY,
                    worldScale = worldScale,
                    facingRight = playerPose.facingRight,
                    animName = playerPose.animName,
                    animElapsedMs = playerPose.animElapsedMs,
                    baseAlpha = (0.28f * heightFade).coerceIn(0.06f, 0.30f),
                    verticalSquash = 0.62f,
                    stripCount = stripCount,
                    timeSec = timeSec,
                    allowPulsing = allowPulsing
                )
            }

            // 3. Pantulan berombak hingga 3 hewan NPC roaming terdekat di tepian danau (EXTREME & MAX).
            if (hdShaderLevel.isExtremeOrMax) {
                var reflectedAnimals = 0
                for (i in animalNpcs.indices) {
                    if (reflectedAnimals >= MAX_REFLECTED_ANIMALS) break
                    val npc = animalNpcs[i]
                    if (npc.x !in lakeMinWorldX..lakeMaxWorldX) continue
                    if (npc.y > groundSurfaceWorldY + 6f || (groundSurfaceWorldY - npc.y) >= 72f) continue
                    val npcAtlas = spriteBundle.ambientAnimalAtlas(npc.spriteId) ?: continue
                    val npcFade = (1f - ((groundSurfaceWorldY - npc.y).coerceAtLeast(0f) / 72f) * 0.65f)
                    drawRippledSpriteReflection(
                        drawScope = drawScope,
                        loaded = npcAtlas,
                        worldX = npc.x,
                        surfaceWorldY = groundSurfaceWorldY + 5f,
                        feetGapWorldY = (groundSurfaceWorldY - npc.y).coerceAtLeast(0f),
                        cameraOriginX = cameraOriginX,
                        cameraOriginY = cameraOriginY,
                        worldScale = worldScale,
                        facingRight = npc.facingRight,
                        animName = npc.animName,
                        animElapsedMs = npc.animElapsedMs,
                        baseAlpha = (0.22f * npcFade).coerceIn(0.05f, 0.24f),
                        verticalSquash = 0.58f,
                        stripCount = stripCount,
                        timeSec = timeSec,
                        allowPulsing = allowPulsing
                    )
                    reflectedAnimals++
                }
            }
        }
    }

    private fun drawRippledSpriteReflection(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        surfaceWorldY: Float,
        feetGapWorldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        baseAlpha: Float,
        verticalSquash: Float,
        stripCount: Int,
        timeSec: Float,
        allowPulsing: Boolean
    ) {
        val atlas = loaded.atlas
        val clip = atlas.animations[animName] ?: atlas.animations["idle"] ?: atlas.animations.values.firstOrNull()
        val frameIndex = if (clip != null) SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs) else 0
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        val anchorX = (worldX - cameraOriginX) * worldScale
        val surfaceY = (surfaceWorldY - cameraOriginY) * worldScale
        val gapPx = feetGapWorldY * worldScale * verticalSquash
        val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)
        val dstLeft = (anchorX - atlas.anchor.x * worldScale).roundToInt()
        val dstTop = (surfaceY - atlas.anchor.y * worldScale).roundToInt()
        val totalReflH = (atlas.anchor.y * worldScale * verticalSquash).coerceAtLeast(stripCount.toFloat())
        val stripH = totalReflH / stripCount.toFloat()
        val clipPadX = dstW * 0.75f + 12f * worldScale

        for (s in 0 until stripCount) {
            val stripTop = surfaceY + gapPx + s * stripH
            val stripBottom = stripTop + stripH + 0.5f
            val depthFrac = (s + 0.5f) / stripCount.toFloat()
            val stripAlpha = (baseAlpha * (1f - depthFrac * 0.72f)).coerceIn(0.03f, 0.32f)
            val waveShift = reflectionStripHorizontalShiftPx(
                stripIndex = s,
                timeSec = timeSec,
                worldScale = worldScale,
                allowPulsing = allowPulsing
            )

            drawScope.clipRect(
                left = anchorX - clipPadX + waveShift,
                top = stripTop,
                right = anchorX + clipPadX + waveShift,
                bottom = stripBottom
            ) {
                drawScope.withTransform({
                    translate(left = waveShift, top = gapPx)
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
                        alpha = stripAlpha,
                        filterQuality = FilterQuality.None
                    )
                }
            }
        }
    }

    private fun drawLakebedFloorCausticsBack(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        lakeW: Float,
        lakeH: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        causticAlpha: Float,
        sunsetFactor: Float
    ) {
        if (causticAlpha <= 0.01f) return
        val t = if (reduceFlashing) 0f else (elapsedMs % 120_000L) / 1000f
        val px = maxOf(1f, worldScale)
        val floorTop = (top + lakeH * 0.62f).coerceAtMost(top + lakeH - px * 2f)
        val floorColor = if (sunsetFactor > 0.25f) waterSunsetReflect else waterCausticColor
        val cellCount = 10
        val stepW = lakeW / cellCount.toFloat()
        drawScope.clipRect(
            left = left + px * 2f,
            top = floorTop,
            right = left + lakeW - px * 2f,
            bottom = top + lakeH - px
        ) {
            for (i in 0 until cellCount) {
                val u = (i + 0.5f) / cellCount.toFloat()
                val drift = sin((t * 1.15f + i * 1.37f).toDouble()).toFloat() * stepW * 0.22f
                val pulse = 0.55f + 0.45f * cos((t * 1.8f + i * 2.1f).toDouble()).toFloat()
                val cellX = left + u * lakeW + drift - stepW * 0.34f
                val cellY = floorTop + ((i % 3) * 0.12f) * (top + lakeH - floorTop)
                drawScope.drawRect(
                    color = floorColor,
                    topLeft = Offset(cellX, cellY),
                    size = Size(stepW * 0.68f, maxOf(1.5f, 2.0f * worldScale)),
                    alpha = (causticAlpha * 0.72f * pulse).coerceIn(0f, 0.38f),
                    blendMode = BlendMode.Plus
                )
            }
        }
    }

    private fun drawAmbientUnderwaterFish(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        lakeW: Float,
        lakeH: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        animatedFish: Map<String, LoadedCharacterAtlas>
    ) {
        val t = if (reduceFlashing) 0f else (elapsedMs % 120_000L) / 1000f
        val px = maxOf(1f, worldScale)
        // Klip ketat mulai `top + 10 * worldScale` agar ikan berenang aman di bawah puncak ombak.
        val fishClipTop = (top + 10f * worldScale).coerceAtMost(top + lakeH - px * 2f)
        drawScope.clipRect(
            left = left + px * 2f,
            top = fishClipTop,
            right = left + lakeW - px * 2f,
            bottom = top + lakeH - px * 2f
        ) {
            val schoolIds = AMBIENT_FISH_SPECIES
            val schoolWidths = AMBIENT_FISH_WIDTHS_WORLD
            val schoolHeights = AMBIENT_FISH_HEIGHTS_WORLD
            val schoolDepths = AMBIENT_FISH_DEPTHS
            val schoolSpeeds = AMBIENT_FISH_SPEEDS
            for (i in schoolIds.indices) {
                val speed = schoolSpeeds[i]
                val phase = (t * speed + i * 0.31f) % 2f
                val goingRight = phase < 1f
                val fracX = if (goingRight) phase else 2f - phase
                val fx = left + lakeW * (0.09f + fracX * 0.82f)
                val bobAmp = (2.2f + (i % 2) * 1.1f) * worldScale
                val fy = top + lakeH * schoolDepths[i] +
                    sin((t * (2.1f + i * 0.35f) + i * 1.7f).toDouble()).toFloat() * bobAmp

                val loaded = animatedFish[schoolIds[i]]
                val anim = loaded?.atlas?.animations?.get("swim")
                if (loaded != null && anim != null) {
                    val frameIdx = SpriteAtlasParser.resolveAnimationFrame(
                        anim,
                        if (reduceFlashing) 0L else elapsedMs + i * 240L
                    )
                    val cols = loaded.atlas.columns.coerceAtLeast(1)
                    val col = frameIdx % cols
                    val row = frameIdx / cols
                    val fw = loaded.atlas.frameWidth
                    val fh = loaded.atlas.frameHeight
                    val dstW = (schoolWidths[i] * worldScale).roundToInt().coerceAtLeast(4)
                    val dstH = (schoolHeights[i] * worldScale).roundToInt().coerceAtLeast(4)
                    val pitch = cos((t * (2.1f + i * 0.35f) + i * 1.7f).toDouble()).toFloat() * 7f
                    val drawAlpha = if (i == 5) 0.52f else 0.78f
                    drawScope.withTransform({
                        if (!goingRight) {
                            scale(scaleX = -1f, scaleY = 1f, pivot = Offset(fx, fy))
                        }
                        if (!reduceFlashing && abs(pitch) > 0.5f) {
                            rotate(degrees = pitch, pivot = Offset(fx, fy))
                        }
                    }) {
                        drawImage(
                            image = loaded.bodySheet,
                            srcOffset = IntOffset(col * fw, row * fh),
                            srcSize = IntSize(fw, fh),
                            dstOffset = IntOffset(
                                (fx - dstW * 0.5f).roundToInt(),
                                (fy - dstH * 0.5f).roundToInt()
                            ),
                            dstSize = IntSize(dstW, dstH),
                            alpha = drawAlpha,
                            filterQuality = FilterQuality.None
                        )
                    }
                } else {
                    val bodyW = (6f + (i % 2) * 3f) * worldScale
                    val bodyH = (3f + (i % 2) * 1f) * worldScale
                    val fishCol = if (i == 2) ambientFishGoldColor else ambientFishColor
                    drawScope.drawRect(
                        fishCol,
                        Offset(fx - bodyW * 0.5f, fy - bodyH * 0.5f),
                        Size(bodyW, bodyH),
                        alpha = 0.62f
                    )
                    val tailX = if (goingRight) fx - bodyW * 0.5f - px * 2f else fx + bodyW * 0.5f
                    drawScope.drawRect(
                        fishCol,
                        Offset(tailX, fy - bodyH * 0.65f),
                        Size(px * 2f, bodyH * 1.3f),
                        alpha = 0.52f
                    )
                }
            }
        }
    }

    private fun drawLiquidWaterFallback(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        lakeW: Float,
        lakeH: Float,
        worldScale: Float,
        timeSec: Float,
        pulseScale: Float,
        dawnFactor: Float,
        sunsetFactor: Float,
        nightFactor: Float,
        rippleNormX: Float,
        rippleAgeSec: Float,
        quality: Float,
        playerNormX: Float,
        playerReflStrength: Float
    ) {
        val isHd = quality >= 0.5f
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val waveBaseY = top + 4.48f * worldScale
        val bottom = top + lakeH
        val isNight = nightFactor > 0.45f
        val cSurf = if (isNight) waterSurfNight else waterSurfDay
        val cUpper = if (isNight) waterUpperMidNight else waterUpperMidDay
        val cLower = if (isNight) waterLowerMidNight else waterLowerMidDay
        val cDeep = if (isNight) waterDeepNight else waterDeepDay

        val slices = if (isHd) 64 else 36
        val stepPx = (lakeW / slices.toFloat()).coerceAtLeast(3f)
        val waveCount = (lakeW / stepPx).toInt().coerceAtLeast(1)
        val t = timeSec * pulseScale

        drawScope.clipRect(left = left, top = top, right = left + lakeW, bottom = bottom) {
            // Gambar tiap kolom air tepat mulai dari ketinggian puncak ombak `sy` (nol bagian di atas ombak!).
            for (s in 0 until waveCount) {
                val sx = left + s * stepPx
                val u = (s + 0.5f) / waveCount.toFloat()
                val wpX = u * 9f
                val w1 = sin((wpX * 2.7f + t * 2.2f).toDouble()).toFloat() * 1.02f * worldScale
                val w2 = sin((wpX * 5.6f - t * 3.0f + 1.35f).toDouble()).toFloat() * 0.51f * worldScale
                val sy = if (isHd) waveBaseY + w1 + w2 else (waveBaseY + w1 + w2).roundToInt().toFloat()
                val colH = (bottom - sy).coerceAtLeast(1f)
                val colW = stepPx + 0.75f

                // 4 strata absorpsi Beer-Lambert transparan mengikuti lengkung ombak secara persis.
                drawScope.drawRect(cSurf, Offset(sx, sy), Size(colW, colH * 0.22f), alpha = 0.72f)
                drawScope.drawRect(cUpper, Offset(sx, sy + colH * 0.20f), Size(colW, colH * 0.28f), alpha = 0.80f)
                drawScope.drawRect(cLower, Offset(sx, sy + colH * 0.46f), Size(colW, colH * 0.28f), alpha = 0.87f)
                drawScope.drawRect(cDeep, Offset(sx, sy + colH * 0.72f), Size(colW, colH * 0.28f), alpha = 0.93f)

                // Pantulan senja/fajar tepat mengikuti lengkung permukaan atas.
                if (sunsetFactor > 0.08f) {
                    drawScope.drawRect(
                        color = waterSunsetReflect,
                        topLeft = Offset(sx, sy),
                        size = Size(colW, colH * 0.24f),
                        alpha = sunsetFactor * 0.28f
                    )
                } else if (dawnFactor > 0.08f) {
                    drawScope.drawRect(
                        color = waterDawnReflect,
                        topLeft = Offset(sx, sy),
                        size = Size(colW, colH * 0.22f),
                        alpha = dawnFactor * 0.24f
                    )
                }

                // Meniskus puncak gelombang kristal tipis.
                val foamH = if (isHd) maxOf(1.5f, 1.3f * worldScale) else px * 1.4f
                drawScope.drawRect(waterFoamColor, Offset(sx, sy), Size(colW, foamH), alpha = 0.82f)

                // Pantulan hangat lentera dermaga di sisi kanan (BALANCED+).
                if (isHd && u > 0.82f) {
                    val lanternFade = ((u - 0.82f) / 0.18f).coerceIn(0f, 1f)
                    val shimmer = 0.6f + 0.4f * sin((u * 30f - t * 4.2f).toDouble()).toFloat()
                    drawScope.drawRect(
                        color = waterLanternGlow,
                        topLeft = Offset(sx, sy + foamH),
                        size = Size(colW, colH * 0.36f),
                        alpha = lanternFade * shimmer * (0.18f + nightFactor * 0.22f),
                        blendMode = BlendMode.Plus
                    )
                }

                // Filamen kaustik melengkung halus (ULTRA+).
                if (quality >= 1.5f && (s + (t * 2.2f).toInt()) % 4 == 0) {
                    val cy = sy + colH * (0.24f + 0.20f * (0.5f + 0.5f * sin((wpX * 2.1f - t * 1.8f).toDouble()).toFloat()))
                    drawScope.drawRect(
                        color = waterCausticColor,
                        topLeft = Offset(sx, cy),
                        size = Size(colW * 1.35f, maxOf(1.5f, 1.2f * worldScale)),
                        alpha = if (quality >= 3.5f) 0.34f else 0.24f,
                        blendMode = BlendMode.Plus
                    )
                }

                // Berkas cahaya diagonal lembut bawah air (EXTREME+).
                if (quality >= 2.5f && (s % 9 == 2 || s % 9 == 3)) {
                    val shift = ((s % 9) - 2) * 3f * worldScale
                    drawScope.drawRect(
                        color = waterRayColor,
                        topLeft = Offset(sx + shift, sy + colH * 0.12f),
                        size = Size(colW * 1.5f, colH * 0.52f),
                        alpha = (0.10f - nightFactor * 0.05f).coerceAtLeast(0.02f),
                        blendMode = BlendMode.Plus
                    )
                }

                // Refleksi siluet pemain & dermaga berombak di jalur fallback (ULTRA+).
                if (quality >= 1.5f && playerReflStrength > 0.01f && abs(u - playerNormX) < 0.055f) {
                    val env = 1f - (abs(u - playerNormX) / 0.055f).coerceIn(0f, 1f)
                    val sway = sin((wpX * 4.5f + t * 3.1f).toDouble()).toFloat() * 0.06f
                    drawScope.drawRect(
                        color = Color(0xFF4C1C36),
                        topLeft = Offset(sx, sy + colH * (0.10f + sway).coerceAtLeast(0.04f)),
                        size = Size(colW, colH * 0.36f),
                        alpha = (env * playerReflStrength * 0.32f).coerceIn(0f, 0.34f)
                    )
                }

                // Kaustik dasar danau terproyeksi di dasar cekungan (BALANCED+).
                if (isHd && (s + (t * 1.9f).toInt()) % 3 == 0) {
                    val floorPulse = 0.55f + 0.45f * cos((wpX * 2.4f - t * 1.6f).toDouble()).toFloat()
                    val fAlpha = floorCausticIntensity(nightFactor, dawnFactor, sunsetFactor, quality) * floorPulse * 0.65f
                    if (fAlpha > 0.01f) {
                        drawScope.drawRect(
                            color = waterCausticColor,
                            topLeft = Offset(sx, sy + colH * 0.78f),
                            size = Size(colW * 1.25f, maxOf(1.5f, 1.4f * worldScale)),
                            alpha = fAlpha.coerceIn(0f, 0.36f),
                            blendMode = BlendMode.Plus
                        )
                    }
                }
            }

            // Cincin riak saat melempar pancing / ikan menyambar / pemain masuk air.
            if (rippleAgeSec in 0f..1.8f) {
                val prog = (rippleAgeSec / 1.8f).coerceIn(0f, 1f)
                val cx = left + rippleNormX * lakeW
                val rad = (6f + prog * 34f) * worldScale
                val alpha = ((1f - prog) * 0.78f).coerceIn(0f, 0.8f)
                drawScope.drawRect(
                    color = waterFoamColor,
                    topLeft = Offset(cx - rad, waveBaseY + px * 0.8f),
                    size = Size(rad * 2f, maxOf(1.8f, px * 1.4f)),
                    alpha = alpha
                )
            }
        }
    }

    private fun drawFrozenIceFallback(
        drawScope: DrawScope,
        left: Float,
        top: Float,
        lakeW: Float,
        lakeH: Float,
        worldScale: Float,
        nightFactor: Float,
        stormIntensity: Float,
        quality: Float
    ) {
        val px = maxOf(1f, worldScale.roundToInt().toFloat())
        val alphaBoost = if (nightFactor > 0.5f) 0.88f else 0.96f
        drawScope.clipRect(left = left, top = top, right = left + lakeW, bottom = top + lakeH) {
            drawScope.drawRect(iceOutlineColor, Offset(left, top), Size(lakeW, px), alpha = 0.95f)
            val crustH = (5f + stormIntensity * 2f) * worldScale
            drawScope.drawRect(iceTopCrust, Offset(left, top + px), Size(lakeW, crustH), alpha = alphaBoost)
            drawScope.drawRect(iceMidBody, Offset(left, top + px + crustH), Size(lakeW, lakeH * 0.42f), alpha = 0.92f)
            drawScope.drawRect(iceDeepBody, Offset(left, top + lakeH * 0.52f), Size(lakeW, lakeH * 0.48f), alpha = 0.95f)

            val stripeStep = if (quality >= 1.5f) 28f * worldScale else 36f * worldScale
            var sx = left + 8f * worldScale
            while (sx < left + lakeW) {
                drawScope.drawRect(
                    color = iceSheenColor,
                    topLeft = Offset(sx, top + crustH + px * 2f),
                    size = Size(10f * worldScale, lakeH * 0.30f),
                    alpha = if (quality >= 1.5f) 0.32f else 0.24f
                )
                drawScope.drawRect(
                    color = iceCrackColor,
                    topLeft = Offset(sx + 16f * worldScale, top + crustH + 6f * worldScale),
                    size = Size(px, 12f * worldScale),
                    alpha = 0.42f
                )
                sx += stripeStep
            }
        }
    }

    companion object {
        private const val MAX_REFLECTED_ANIMALS = 3

        /**
         * Memetakan tingkat opsi grafik [HdShaderLevel] menjadi parameter `iQuality` shader air/es
         * (`0f = OFF`, `1f = BALANCED`, `2f = ULTRA`, `3f = EXTREME`, `4f = MAX`).
         */
        fun qualityTierFor(level: HdShaderLevel): Float = when (level) {
            HdShaderLevel.OFF -> 0f
            HdShaderLevel.BALANCED -> 1f
            HdShaderLevel.ULTRA -> 2f
            HdShaderLevel.EXTREME -> 3f
            HdShaderLevel.MAX -> 4f
        }

        /** Mengembalikan jumlah pita refleksi horizontal berombak per sprite pada permukaan danau. */
        fun reflectionStripCountFor(level: HdShaderLevel): Int = when (level) {
            HdShaderLevel.OFF,
            HdShaderLevel.BALANCED -> 0
            HdShaderLevel.ULTRA -> 4
            HdShaderLevel.EXTREME -> 5
            HdShaderLevel.MAX -> 6
        }

        /** Menghitung pergeseran gelombang horizontal tiap pita refleksi berombak. */
        fun reflectionStripHorizontalShiftPx(
            stripIndex: Int,
            timeSec: Float,
            worldScale: Float,
            allowPulsing: Boolean
        ): Float {
            if (!allowPulsing) return 0f
            val amp = (1.1f + stripIndex * 0.38f) * worldScale
            return sin((timeSec * 3.4f + stripIndex * 1.15f).toDouble()).toFloat() * amp
        }

        /** Posisi X ternormalisasi `[0f, 1f]` pemain di rentang lebar danau untuk uniform refleksi. */
        fun playerReflectionNormX(
            playerWorldX: Float,
            lakeLeftWorldX: Float,
            lakeRightWorldX: Float
        ): Float {
            if (playerWorldX.isNaN()) return 0.5f
            val lakeW = (lakeRightWorldX - lakeLeftWorldX).coerceAtLeast(1f)
            return ((playerWorldX - lakeLeftWorldX) / lakeW).coerceIn(-0.25f, 1.25f)
        }

        /** Kekuatan pantulan siluet pemain di air danau (`0f` bila jauh, tenggelam, beku, atau < ULTRA). */
        fun playerReflectionStrength(
            playerWorldX: Float,
            playerWorldY: Float,
            lakeLeftWorldX: Float,
            lakeRightWorldX: Float,
            lakeSurfaceWorldY: Float,
            isFrozen: Boolean,
            playerInWater: Boolean,
            quality: Float
        ): Float {
            if (isFrozen || playerInWater || quality < 1.5f) return 0f
            if (playerWorldX.isNaN() || playerWorldY.isNaN()) return 0f
            if (playerWorldX < lakeLeftWorldX - 36f || playerWorldX > lakeRightWorldX + 48f) return 0f
            if (playerWorldY > lakeSurfaceWorldY + 6f) return 0f
            val heightAbove = (lakeSurfaceWorldY - playerWorldY).coerceAtLeast(0f)
            if (heightAbove >= 88f) return 0f
            return (1f - heightAbove / 88f).coerceIn(0f, 1f)
        }

        /** Intensitas kaustik dasar danau berdasarkan fase waktu hari dan level kualitas shader. */
        fun floorCausticIntensity(
            nightFactor: Float,
            dawnFactor: Float,
            sunsetFactor: Float,
            quality: Float
        ): Float {
            if (quality < 0.5f) return 0f
            val tierBase = when {
                quality >= 3.5f -> 0.52f
                quality >= 2.5f -> 0.44f
                quality >= 1.5f -> 0.36f
                else -> 0.22f
            }
            val twilightBoost = 1f + maxOf(dawnFactor.coerceIn(0f, 1f), sunsetFactor.coerceIn(0f, 1f)) * 0.12f
            val nightScale = 1f - nightFactor.coerceIn(0f, 1f) * 0.38f
            return (tierBase * twilightBoost * nightScale).coerceIn(0f, 0.65f)
        }

        /** Menghitung tinggi ombak permukaan air pada [worldX] untuk mensinkronkan pelampung pancing. */
        fun surfaceWaveOffsetWorldY(worldX: Float, elapsedMs: Long, reduceFlashing: Boolean): Float {
            if (reduceFlashing) return 4.48f
            val t = (elapsedMs % 600_000L) / 1000f
            val w1 = sin((worldX * 0.084f + t * 2.2f).toDouble()).toFloat() * 1.02f
            val w2 = sin((worldX * 0.175f - t * 3.0f + 1.35f).toDouble()).toFloat() * 0.51f
            return 4.48f + w1 + w2
        }

        /** Memastikan intensitas riak berkurang halus dengan jarak horizontal [dxWorld]. */
        fun rippleFalloff(dxWorld: Float, rippleAgeSec: Float): Float {
            if (rippleAgeSec < 0f || rippleAgeSec > 1.8f) return 0f
            val fade = (1f - rippleAgeSec / 1.8f).coerceIn(0f, 1f)
            return fade * (1f / (1f + abs(dxWorld) * 0.025f))
        }

        private val AMBIENT_FISH_SPECIES = arrayOf(
            "fish_minnow",
            "fish_sardine",
            "fish_goldfish",
            "fish_carp",
            "fish_catfish",
            "fish_tuna"
        )
        private val AMBIENT_FISH_WIDTHS_WORLD = floatArrayOf(13f, 17f, 20f, 24f, 23f, 38f)
        private val AMBIENT_FISH_HEIGHTS_WORLD = floatArrayOf(10f, 13f, 15f, 18f, 17f, 19f)
        private val AMBIENT_FISH_DEPTHS = floatArrayOf(0.32f, 0.44f, 0.36f, 0.56f, 0.72f, 0.66f)
        private val AMBIENT_FISH_SPEEDS = floatArrayOf(0.085f, 0.068f, 0.056f, 0.050f, 0.044f, 0.036f)
    }
}
