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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Kontrak AGSL agnostik API untuk seluruh shader bayangan volumetrik 2D (API 33+):
 * 1. `VOLUMETRIC_CAST_SHADOW_AGSL`: ray-marching siluet sprite sejati untuk cahaya arah (Matahari/Bulan/Zona)
 *    maupun titik cahaya radial (Obor/Brazier/Hearth Bot) dengan gradasi titik gelap (*umbra → penumbra*).
 * 2. `VOLUMETRIC_BOX_SHADOW_AGSL`: volume bayangan analitik nol-tekstur untuk platform bilik, blok Dirt Lock,
 *    pintu gerbang, snowman, & semak menggunakan fisika sinar 2D yang identik.
 * 3. `DIRECTIONAL_SHADOW_AGSL`: oklusi kontak lantai rapat di pangkal pijakan (*contact shadow*).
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

    fun drawVolumetricSpriteShadow(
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
        facingRight: Boolean,
        isPointLight: Boolean,
        lightVecX: Float,
        lightVecY: Float,
        maxRayDistPx: Float,
        groundScreenY: Float,
        lightRadiusPx: Float,
        alpha: Float,
        softness: Float,
        excludeSelf: Boolean,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean

    fun drawVolumetricBoxShadow(
        drawScope: DrawScope,
        boxLeftPx: Float,
        boxTopPx: Float,
        boxRightPx: Float,
        boxBottomPx: Float,
        isRounded: Boolean,
        isPointLight: Boolean,
        lightVecX: Float,
        lightVecY: Float,
        maxRayDistPx: Float,
        groundScreenY: Float,
        lightRadiusPx: Float,
        alpha: Float,
        softness: Float,
        excludeSelf: Boolean,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean

    fun clearCaches()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslDirectionalShadowBackend : DirectionalShadowShaderBridge {
    private val groundShader: RuntimeShader? = compile("directional_shadow", HdShaderSources.DIRECTIONAL_SHADOW_AGSL)
    private val volumetricSpriteShader: RuntimeShader? = compile(
        "volumetric_cast_shadow",
        HdShaderSources.VOLUMETRIC_CAST_SHADOW_AGSL
    )
    private val volumetricBoxShader: RuntimeShader? = compile(
        "volumetric_box_shadow",
        HdShaderSources.VOLUMETRIC_BOX_SHADOW_AGSL
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linearShaderCache = IdentityHashMap<Bitmap, BitmapShader>()
    private val scratchRect = FloatArray(4)

    override val isAvailable: Boolean = volumetricSpriteShader != null && volumetricBoxShader != null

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

    override fun drawVolumetricSpriteShadow(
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
        facingRight: Boolean,
        isPointLight: Boolean,
        lightVecX: Float,
        lightVecY: Float,
        maxRayDistPx: Float,
        groundScreenY: Float,
        lightRadiusPx: Float,
        alpha: Float,
        softness: Float,
        excludeSelf: Boolean,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean {
        val shader = volumetricSpriteShader ?: return false
        if (spriteBitmap.isRecycled || srcW <= 0 || srcH <= 0 || alpha <= 0.008f) return false

        val groundStripH = (spriteHeightPx * 0.11f).coerceIn(7f, 20f)
        val hasBounds = computeShadowVolumeBounds(
            boxLeft = spriteLeftPx,
            boxTop = spriteTopPx,
            boxRight = spriteLeftPx + spriteWidthPx,
            boxBottom = spriteTopPx + spriteHeightPx,
            isPointLight = isPointLight,
            lightVecX = lightVecX,
            lightVecY = lightVecY,
            maxRayDistPx = maxRayDistPx,
            groundScreenY = groundScreenY,
            groundStripH = groundStripH,
            lightRadiusPx = lightRadiusPx,
            softness = softness,
            viewportW = drawScope.size.width,
            viewportH = drawScope.size.height,
            outRect = scratchRect
        )
        if (!hasBounds) return true

        val spriteShader = obtainLinearBitmapShader(spriteBitmap)
        shader.setInputShader("iSprite", spriteShader)
        shader.setFloatUniform("iSrcRect", srcLeft.toFloat(), srcTop.toFloat(), srcW.toFloat(), srcH.toFloat())
        shader.setFloatUniform("iSpriteScreen", spriteLeftPx, spriteTopPx, spriteWidthPx, spriteHeightPx)
        shader.setFloatUniform("iLightVec", lightVecX, lightVecY)
        shader.setFloatUniform(
            "iLightMode",
            if (isPointLight) 1f else 0f,
            maxRayDistPx,
            groundScreenY,
            if (facingRight) 1f else -1f
        )
        shader.setFloatUniform(
            "iShadowStyle",
            alpha,
            softness,
            if (excludeSelf) 1f else 0f,
            lightRadiusPx
        )
        shader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(
            scratchRect[0],
            scratchRect[1],
            scratchRect[2],
            scratchRect[3],
            paint
        )
        return true
    }

    override fun drawVolumetricBoxShadow(
        drawScope: DrawScope,
        boxLeftPx: Float,
        boxTopPx: Float,
        boxRightPx: Float,
        boxBottomPx: Float,
        isRounded: Boolean,
        isPointLight: Boolean,
        lightVecX: Float,
        lightVecY: Float,
        maxRayDistPx: Float,
        groundScreenY: Float,
        lightRadiusPx: Float,
        alpha: Float,
        softness: Float,
        excludeSelf: Boolean,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ): Boolean {
        val shader = volumetricBoxShader ?: return false
        if (boxRightPx <= boxLeftPx + 0.5f || boxBottomPx <= boxTopPx + 0.5f || alpha <= 0.008f) return false

        val boxH = (boxBottomPx - boxTopPx).coerceAtLeast(2f)
        val groundStripH = (boxH * 0.16f).coerceIn(6f, 16f)
        val hasBounds = computeShadowVolumeBounds(
            boxLeft = boxLeftPx,
            boxTop = boxTopPx,
            boxRight = boxRightPx,
            boxBottom = boxBottomPx,
            isPointLight = isPointLight,
            lightVecX = lightVecX,
            lightVecY = lightVecY,
            maxRayDistPx = maxRayDistPx,
            groundScreenY = groundScreenY,
            groundStripH = groundStripH,
            lightRadiusPx = lightRadiusPx,
            softness = softness,
            viewportW = drawScope.size.width,
            viewportH = drawScope.size.height,
            outRect = scratchRect
        )
        if (!hasBounds) return true

        shader.setFloatUniform("iBoxRect", boxLeftPx, boxTopPx, boxRightPx, boxBottomPx)
        shader.setFloatUniform("iLightVec", lightVecX, lightVecY)
        shader.setFloatUniform(
            "iLightMode",
            if (isPointLight) 1f else 0f,
            maxRayDistPx,
            groundScreenY,
            if (isRounded) 1f else 0f
        )
        shader.setFloatUniform(
            "iShadowStyle",
            alpha,
            softness,
            if (excludeSelf) 1f else 0f,
            lightRadiusPx
        )
        shader.setFloatUniform("iShadowTint", tintR, tintG, tintB)

        paint.shader = shader
        drawScope.drawContext.canvas.nativeCanvas.drawRect(
            scratchRect[0],
            scratchRect[1],
            scratchRect[2],
            scratchRect[3],
            paint
        )
        return true
    }

    override fun clearCaches() {
        linearShaderCache.clear()
    }

    private fun computeShadowVolumeBounds(
        boxLeft: Float,
        boxTop: Float,
        boxRight: Float,
        boxBottom: Float,
        isPointLight: Boolean,
        lightVecX: Float,
        lightVecY: Float,
        maxRayDistPx: Float,
        groundScreenY: Float,
        groundStripH: Float,
        lightRadiusPx: Float,
        softness: Float,
        viewportW: Float,
        viewportH: Float,
        outRect: FloatArray
    ): Boolean {
        val pad = 22f + softness * 18f
        val groundBottom = groundScreenY + groundStripH + 2f
        var left: Float
        var top: Float
        var right: Float
        var bottom: Float

        if (!isPointLight) {
            val dyTop = (groundScreenY - boxTop).coerceAtLeast(0f)
            val safeDirY = lightVecY.coerceAtLeast(0.22f)
            val rayToGround = min(maxRayDistPx, dyTop / safeDirY)
            val shiftX = lightVecX * rayToGround
            val shiftY = lightVecY * rayToGround
            left = min(boxLeft, boxLeft + shiftX) - pad
            right = max(boxRight, boxRight + shiftX) + pad
            top = min(boxTop, boxTop + shiftY) - pad * 0.45f
            bottom = min(max(boxBottom, boxTop + shiftY) + groundStripH + pad * 0.35f, groundBottom)
        } else {
            left = boxLeft
            right = boxRight
            top = boxTop
            bottom = boxBottom
            for (c in 0..3) {
                val cx = if ((c and 1) == 0) boxLeft else boxRight
                val cy = if ((c and 2) == 0) boxTop else boxBottom
                val vx = cx - lightVecX
                val vy = cy - lightVecY
                val dist = sqrt((vx * vx + vy * vy).toDouble()).toFloat().coerceAtLeast(1f)
                val travel = min(maxRayDistPx, (lightRadiusPx - dist).coerceAtLeast(0f))
                val px = cx + (vx / dist) * travel
                val py = cy + (vy / dist) * travel
                if (px < left) left = px
                if (px > right) right = px
                if (py < top) top = py
                if (py > bottom) bottom = py
            }
            left = max(left - pad, lightVecX - lightRadiusPx)
            right = min(right + pad, lightVecX + lightRadiusPx)
            top = max(top - pad * 0.6f, lightVecY - lightRadiusPx)
            bottom = min(min(bottom + pad * 0.6f, lightVecY + lightRadiusPx), groundBottom)
        }

        val cLeft = left.coerceIn(0f, viewportW)
        val cTop = top.coerceIn(0f, viewportH)
        val cRight = right.coerceIn(0f, viewportW)
        val cBottom = bottom.coerceIn(0f, viewportH)
        if (cRight <= cLeft + 0.5f || cBottom <= cTop + 0.5f) {
            return false
        }
        outRect[0] = cLeft
        outRect[1] = cTop
        outRect[2] = cRight
        outRect[3] = cBottom
        return true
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
 * Perender bayangan volumetrik 2D berbasis fisika sinar sejati (0 alokasi per frame di jalur 60 Hz):
 * 1. **Fisika Sinar Arah & Titik Cahaya Obor (`VOLUMETRIC_CAST_SHADOW_AGSL` & `VOLUMETRIC_BOX_SHADOW_AGSL`):**
 *    - Matahari, Bulan, Sinar Surga, Celah Neraka, **serta setiap Obor/Brazier/Hearth Bot yang menyala**
 *      semuanya menjadi sumber arah cahaya nyata.
 *    - Membentuk **volume bayangan diagonal penuh (umbra / titik gelap bayangan)** dari siluet pohon, gubuk,
 *      karakter, platform bilik, blok, dan pintu meluncur sepanjang sinar cahaya (mis. 120° ke kiri bawah)
 *      hingga menyatu mulus ke permukaan tanah (*bayangan lantai*) dengan **gradasi titik gelap → penumbra**.
 * 2. **Dua Pass Z-Order + Pass Ukir Obor Pasca-Cahaya:**
 *    - Pass 1 (sebelum prop latar): bayangan platform bilik, Dirt Lock, Pohon Yggdrasil, Gubuk Kayu, Meja,
 *      Dermaga, Rak Pancing, Pintu Gerbang, Semak, & Tiang Obor.
 *    - Pass 2 (setelah prop latar, sebelum karakter): bayangan Devil, Bot Agen, Butler Ratatoskr, Erebus,
 *      Hearth Bot, Hewan NPC (Naga/Kucing/Kelelawar), & Snowman jatuh nyata ke dinding kayu Gubuk & batang Yggdrasil.
 *    - Pass 3 (`drawPostLightShadowOcclusion`, tepat setelah `drawWorldNightAndTorchLighting`): mengukir kerucut
 *      bayangan radial obor langsung menembus pendaran jingga obor dengan `excludeSelf = true` sehingga
 *      bayangan obor malam/senja tampil dramatis tanpa menggelapkan sisi terang karakter/pohon!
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
    private val fallbackPath = Path()

    fun clearCaches() {
        agslBridge?.clearCaches()
    }

    /**
     * Pass 1 (sebelum prop latar): bayangan volumetrik arsitektural (platform bilik melayang, blok Dirt Lock)
     * serta bayangan seluruh properti latar (Pohon Yggdrasil, Gubuk Kayu, Meja Makan, Dermaga, Rak, Pintu, Obor, Semak).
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
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // =========================================================================
        // A. BAYANGAN ARSITEKTURAL VOLUMETRIK (Platform Bilik Melayang & Blok Dirt Lock)
        // =========================================================================
        drawFloatingBoothPlatformShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            tierMul = tierMul,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow
        )

        // Blok Dirt Lock melayang (tepat 2 ubin di atas White Door) memproyeksikan bayangan volumetrik diagonal ke pintu & rumput.
        val dirtLockBottomY = (RealmLayout.GROUND_SURFACE_ROW - 1) * RealmLayout.TILE_SIZE.toFloat()
        val dirtLockTopY = dirtLockBottomY - RealmLayout.TILE_SIZE.toFloat()
        drawBoxEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            boxLeftWorld = world.whiteDoorX - 16f,
            boxTopWorld = dirtLockTopY,
            boxRightWorld = world.whiteDoorX + 16f,
            boxBottomWorld = dirtLockBottomY,
            receiverGroundY = surfaceY,
            isRounded = false,
            tierMul = tierMul * 0.92f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            drawContactBase = false
        )

        // =========================================================================
        // B. BAYANGAN VOLUMETRIK PROPERTI & STRUKTUR DUNIA (Pohon Yggdrasil, Gubuk, Meja, Dermaga, Rak, Pintu)
        // =========================================================================

        // 1. Pohon Raksasa Yggdrasil — kanopi & batang memproyeksikan volume bayangan penuh sepanjang arah Matahari/Bulan/Obor!
        drawSpriteEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.yggdrasilAtlas,
            worldX = world.yggdrasilX,
            entityFeetY = world.yggdrasilY,
            receiverGroundY = world.yggdrasilY,
            facingRight = true,
            animName = "idle",
            animElapsedMs = elapsedMs,
            casterHeightWorld = 196f,
            contactRadiusWorldX = 46f,
            contactRadiusWorldY = 5.4f,
            tierMul = tierMul * 1.08f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )

        // 2. Gubuk Kayu Sarang NPC — atap sirap & dinding kayu kini memproyeksikan bayangan volumetrik sejati!
        val shelterAnim = if (isWinterSnow || isSnowstormActive) "back_snow" else "back_normal"
        drawSpriteEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.npcNestShelterAtlas,
            worldX = world.nestX,
            entityFeetY = world.nestY,
            receiverGroundY = world.nestY,
            facingRight = true,
            animName = shelterAnim,
            animElapsedMs = elapsedMs,
            casterHeightWorld = 112f,
            contactRadiusWorldX = 96f,
            contactRadiusWorldY = 5.2f,
            tierMul = tierMul * 0.98f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )

        // 3. Meja Makan Pagi (`npc_dining`).
        drawSpriteEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.npcDiningAtlas,
            worldX = world.diningX,
            entityFeetY = world.diningY,
            receiverGroundY = world.diningY,
            facingRight = true,
            animName = "idle",
            animElapsedMs = elapsedMs,
            casterHeightWorld = 52f,
            contactRadiusWorldX = 56f,
            contactRadiusWorldY = 4.4f,
            tierMul = tierMul * 0.92f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )

        // 4. Dermaga Kayu Danau (`lake_dock`) & Rak Pancingan (`fishing_rack`).
        drawSpriteEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.lakeDockAtlas,
            worldX = world.lakeDockX,
            entityFeetY = world.lakeDockY,
            receiverGroundY = world.lakeDockY,
            facingRight = true,
            animName = "idle",
            animElapsedMs = elapsedMs,
            casterHeightWorld = 40f,
            contactRadiusWorldX = 24f,
            contactRadiusWorldY = 3.8f,
            tierMul = tierMul * 0.88f,
            maxPointLights = 1,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )
        drawSpriteEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            loaded = spriteBundle?.fishingRackAtlas,
            worldX = world.fishingRackX,
            entityFeetY = world.fishingRackY,
            receiverGroundY = world.fishingRackY,
            facingRight = true,
            animName = "with_rod",
            animElapsedMs = elapsedMs,
            casterHeightWorld = 44f,
            contactRadiusWorldX = 13f,
            contactRadiusWorldY = 3.2f,
            tierMul = tierMul * 0.88f,
            maxPointLights = 1,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )

        // 5. White Door (pusat Bumi) & seluruh Pintu Gerbang Bilik (Hell Gate / Earth Door / Pearly Gate).
        drawBoxEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            boxLeftWorld = world.whiteDoorX - 13f,
            boxTopWorld = world.whiteDoorY - 38f,
            boxRightWorld = world.whiteDoorX + 13f,
            boxBottomWorld = world.whiteDoorY,
            receiverGroundY = world.whiteDoorY,
            isRounded = false,
            tierMul = tierMul * 0.90f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            drawContactBase = true
        )
        for (i in world.booths.indices) {
            val booth = world.booths[i]
            drawBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = booth.doorX - 12f,
                boxTopWorld = booth.doorY - 36f,
                boxRightWorld = booth.doorX + 12f,
                boxBottomWorld = booth.doorY,
                receiverGroundY = booth.doorY,
                isRounded = false,
                tierMul = tierMul * 0.88f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                drawContactBase = true
            )
        }

        // 6. Semak & Bunga di tepi Bumi + Tiang Obor/Brazier (tiang obor hanya dari cahaya global agar tak memblokir apinya sendiri).
        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        val earthStartX = (world.zoneBounds.hellEndTileX + 1) * tileSize + 16f
        val earthEndX = (world.zoneBounds.heavenStartTileX - 1) * tileSize + 16f
        drawSimpleBoxProp(drawScope, ctx, world, earthStartX, surfaceY, 24f, 20f, tierMul * 0.82f, maxPointLights, isSnowstormActive, isWinterSnow)
        drawSimpleBoxProp(drawScope, ctx, world, earthStartX + tileSize, surfaceY, 14f, 14f, tierMul * 0.78f, maxPointLights, isSnowstormActive, isWinterSnow)
        drawSimpleBoxProp(drawScope, ctx, world, earthEndX - tileSize, surfaceY, 14f, 14f, tierMul * 0.78f, maxPointLights, isSnowstormActive, isWinterSnow)
        drawSimpleBoxProp(drawScope, ctx, world, earthEndX, surfaceY, 24f, 20f, tierMul * 0.82f, maxPointLights, isSnowstormActive, isWinterSnow)

        for (i in world.torches.indices) {
            val t = world.torches[i]
            val torchGroundY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = t.x,
                feetWorldY = t.y + 8f,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val halfW = if (t.isBrazier) 9f else 4.5f
            val propH = if (t.isBrazier) 22f else 18f
            drawBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = t.x - halfW,
                boxTopWorld = torchGroundY - propH,
                boxRightWorld = t.x + halfW,
                boxBottomWorld = torchGroundY,
                receiverGroundY = torchGroundY,
                isRounded = true,
                tierMul = tierMul * 0.74f,
                maxPointLights = 0,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                drawContactBase = true
            )
        }
    }

    /**
     * Pass 2 (**SETELAH seluruh prop latar `yggdrasil`, dinding kayu `npc_nest_shelter`, `npc_nest`,
     * `npc_dining`, `lake_dock`, & pintu; SEBELUM karakter, NPC, & Snowman**):
     * Menjamin volume bayangan Devil, Naga, Kucing, Kelelawar, Butler Ratatoskr, Erebus, Hearth Bot,
     * & Bot Agen jatuh nyata **DI ATAS** dinding kayu Gubuk, batang Pohon Yggdrasil, Meja Makan, Pintu, dan lantai!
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
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 1. NPC Butler Ratatoskr & Erebus.
        val butlerReceiverGroundY = DirectionalShadowMath.raycastReceiverGroundY(
            tileMap = world.tileMap,
            worldX = butlerWorldX,
            feetWorldY = butlerWorldY,
            isWaterFrozen = isWinterSnow
        )
        drawSpriteEntityShadows(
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
            contactRadiusWorldX = 12f,
            contactRadiusWorldY = 3.4f,
            tierMul = tierMul * 0.98f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = world.nestShelter.isInsideShelter(butlerWorldX, butlerWorldY - 8f),
            excludeSelf = false,
            includeDirectionalLight = true
        )
        drawSpriteEntityShadows(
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
            contactRadiusWorldX = 13f,
            contactRadiusWorldY = 3.6f,
            tierMul = tierMul * 0.98f,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            clipToShelterInterior = false,
            excludeSelf = false,
            includeDirectionalLight = true
        )

        // 2. Hearth Bot saat badai salju aktif.
        if (isSnowstormActive) {
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = 13f,
                contactRadiusWorldY = 3.6f,
                tierMul = tierMul * 0.92f,
                maxPointLights = maxPointLights,
                isSnowstormActive = false,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = world.nestShelter.isInsideShelter(world.hearthBotX, world.hearthBotY - 8f),
                excludeSelf = false,
                includeDirectionalLight = true
            )
        }

        // 3. Seluruh Bot Agen aktif.
        for (i in agentNodes.indices) {
            val node = agentNodes[i]
            val botAtlas = spriteBundle?.characterForSkin(node.assignedSkin)
            val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = 13f,
                contactRadiusWorldY = 3.4f,
                tierMul = tierMul * 0.98f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = false,
                excludeSelf = false,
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
            val npcHeight = if (isDragon) 46f else 30f
            val npcRadius = if (isDragon) 16f else 10f
            val npcAtlas = spriteBundle?.ambientAnimalAtlas(npc.spriteId)
            val inShelter = world.nestShelter.isInsideShelter(npc.x, npc.y - 6f)
            drawSpriteEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = npcAtlas,
                worldX = npc.x,
                entityFeetY = npc.y,
                receiverGroundY = receiverY,
                facingRight = npc.facingRight,
                animName = npc.animName,
                animElapsedMs = npc.animElapsedMs,
                casterHeightWorld = npcHeight,
                contactRadiusWorldX = npcRadius,
                contactRadiusWorldY = 3.2f,
                tierMul = tierMul * 1.00f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = inShelter,
                excludeSelf = false,
                includeDirectionalLight = true
            )
        }

        // 5. Seluruh Snowman aktif.
        for (i in snowmen.indices) {
            val sm = snowmen[i]
            if (!sm.active || sm.buildProgress <= 0.05f) continue
            val meltScale = (1f - sm.meltProgress).coerceIn(0f, 1f)
            val effectiveHeight = (14f + sm.buildProgress * 30f) * meltScale
            val effectiveRadius = (8f + sm.buildProgress * 6.5f) * (0.65f + 0.35f * meltScale)
            drawBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = sm.x - effectiveRadius,
                boxTopWorld = sm.groundY - effectiveHeight,
                boxRightWorld = sm.x + effectiveRadius,
                boxBottomWorld = sm.groundY,
                receiverGroundY = sm.groundY,
                isRounded = true,
                tierMul = tierMul * 0.94f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                drawContactBase = true
            )
        }

        // 6. Pemain Devil — volume bayangan jatuh nyata ke dinding Gubuk, batang Yggdrasil, Meja, Pintu, & Lantai!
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
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = 14.5f,
                contactRadiusWorldY = 3.8f,
                tierMul = tierMul * 1.08f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = inShelter,
                excludeSelf = false,
                includeDirectionalLight = true
            )
        }
    }

    /**
     * Pass 3 (*Post-Lighting Torch Shadow Occlusion*, dipanggil tepat setelah
     * `ParallaxBackgroundRenderer.drawWorldNightAndTorchLighting`): mengukir kerucut bayangan radial
     * langsung menembus pendaran jingga obor aktif (dengan `excludeSelf = true` agar sisi objek yang
     * menghadap api tetap terang benderang, sementara ruang di belakang objek gelap bergradasi dramatis!).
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
        val surfaceY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()

        // 1. Pohon Yggdrasil & Gubuk Kayu: kerucut bayangan menembus pendaran obor Sanctuary di dekatnya!
        if (spriteBundle != null) {
            drawSpriteEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle.yggdrasilAtlas,
                worldX = world.yggdrasilX,
                entityFeetY = world.yggdrasilY,
                receiverGroundY = world.yggdrasilY,
                facingRight = true,
                animName = "idle",
                animElapsedMs = elapsedMs,
                casterHeightWorld = 196f,
                contactRadiusWorldX = 46f,
                contactRadiusWorldY = 5.4f,
                tierMul = postMul * 0.90f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = false,
                excludeSelf = true,
                includeDirectionalLight = false
            )

            val shelterAnim = if (isWinterSnow || isSnowstormActive) "back_snow" else "back_normal"
            drawSpriteEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                loaded = spriteBundle.npcNestShelterAtlas,
                worldX = world.nestX,
                entityFeetY = world.nestY,
                receiverGroundY = world.nestY,
                facingRight = true,
                animName = shelterAnim,
                animElapsedMs = elapsedMs,
                casterHeightWorld = 112f,
                contactRadiusWorldX = 96f,
                contactRadiusWorldY = 5.2f,
                tierMul = postMul * 0.84f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = false,
                excludeSelf = true,
                includeDirectionalLight = false
            )

            // 2. Butler Ratatoskr (sangat terasa saat berjalan menyalakan obor di sore/malam!).
            val butlerReceiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = butlerWorldX,
                feetWorldY = butlerWorldY,
                isWaterFrozen = isWinterSnow
            )
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = 12f,
                contactRadiusWorldY = 3.4f,
                tierMul = postMul,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = world.nestShelter.isInsideShelter(butlerWorldX, butlerWorldY - 8f),
                excludeSelf = true,
                includeDirectionalLight = false
            )

            // 3. Bot Agen yang berdiri di dekat obor menyala.
            for (i in agentNodes.indices) {
                val node = agentNodes[i]
                val botAtlas = spriteBundle.characterForSkin(node.assignedSkin) ?: continue
                val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
                drawSpriteEntityShadows(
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
                    contactRadiusWorldX = 13f,
                    contactRadiusWorldY = 3.4f,
                    tierMul = postMul * 0.92f,
                    maxPointLights = maxPointLights,
                    isSnowstormActive = isSnowstormActive,
                    isWinterSnow = isWinterSnow,
                    clipToShelterInterior = false,
                    excludeSelf = true,
                    includeDirectionalLight = false
                )
            }
        }

        // 4. Pemain Devil di dekat obor menyala / Hearth Bot.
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
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = 14.5f,
                contactRadiusWorldY = 3.8f,
                tierMul = postMul * 1.08f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = world.nestShelter.isInsideShelter(playerPose.x, playerPose.y - 8f),
                excludeSelf = true,
                includeDirectionalLight = false
            )
        }

        // 5. Hewan NPC (Naga, Kucing, dll) di dekat obor aktif.
        for (i in animalNpcs.indices) {
            val npc = animalNpcs[i]
            val receiverY = DirectionalShadowMath.raycastReceiverGroundY(
                tileMap = world.tileMap,
                worldX = npc.x,
                feetWorldY = npc.y,
                isWaterFrozen = ctx.isLakeFrozen
            )
            val isDragon = npc.spriteId == "wild_dragon" || npc.spriteId == "dragon_bot"
            drawSpriteEntityShadows(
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
                contactRadiusWorldX = if (isDragon) 16f else 10f,
                contactRadiusWorldY = 3.2f,
                tierMul = postMul,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                clipToShelterInterior = world.nestShelter.isInsideShelter(npc.x, npc.y - 6f),
                excludeSelf = true,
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

    private fun drawFloatingBoothPlatformShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        tierMul: Float,
        maxPointLights: Int,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        val surfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val boothHalfW = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f

        for (i in world.booths.indices) {
            val booth = world.booths[i]
            if (booth.y >= surfaceWorldY - 12f) continue

            val scale = ctx.worldScale
            val boothCenterPx = (booth.x - ctx.cameraOriginX) * scale
            val halfWPx = boothHalfW * scale
            if (boothCenterPx < -halfWPx * 3.5f || boothCenterPx > ctx.viewportW + halfWPx * 3.5f) {
                continue
            }

            drawBoxEntityShadows(
                drawScope = drawScope,
                ctx = ctx,
                world = world,
                boxLeftWorld = booth.x - boothHalfW + 3f,
                boxTopWorld = booth.y,
                boxRightWorld = booth.x + boothHalfW - 3f,
                boxBottomWorld = booth.y + 10f,
                receiverGroundY = surfaceWorldY,
                isRounded = false,
                tierMul = tierMul * 0.78f,
                maxPointLights = maxPointLights,
                isSnowstormActive = isSnowstormActive,
                isWinterSnow = isWinterSnow,
                drawContactBase = false
            )
        }
    }

    private fun drawSimpleBoxProp(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        worldX: Float,
        groundY: Float,
        widthWorld: Float,
        heightWorld: Float,
        tierMul: Float,
        maxPointLights: Int,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean
    ) {
        drawBoxEntityShadows(
            drawScope = drawScope,
            ctx = ctx,
            world = world,
            boxLeftWorld = worldX - widthWorld * 0.5f,
            boxTopWorld = groundY - heightWorld,
            boxRightWorld = worldX + widthWorld * 0.5f,
            boxBottomWorld = groundY,
            receiverGroundY = groundY,
            isRounded = true,
            tierMul = tierMul,
            maxPointLights = maxPointLights,
            isSnowstormActive = isSnowstormActive,
            isWinterSnow = isWinterSnow,
            drawContactBase = true
        )
    }

    private fun drawSpriteEntityShadows(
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
        contactRadiusWorldX: Float,
        contactRadiusWorldY: Float,
        tierMul: Float,
        maxPointLights: Int,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        clipToShelterInterior: Boolean,
        excludeSelf: Boolean,
        includeDirectionalLight: Boolean
    ) {
        val scale = ctx.worldScale
        val anchorScreenX = ((worldX - ctx.cameraOriginX) * scale).roundToInt().toFloat()
        val anchorScreenY = ((entityFeetY - ctx.cameraOriginY) * scale).roundToInt().toFloat()
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val cullMargin = (casterHeightWorld * 2.6f + contactRadiusWorldX * 2.4f) * scale
        if (anchorScreenX < -cullMargin || anchorScreenX > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -140f * scale || anchorScreenY - casterHeightWorld * scale > ctx.viewportH + 96f * scale) {
            return
        }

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

        val clipLeft: Float
        val clipRight: Float
        val clipTop: Float
        if (clipToShelterInterior) {
            val shelter = world.nestShelter
            clipLeft = ((shelter.leftWallX + 4f - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
            clipRight = ((shelter.rightWallX - 4f - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
            clipTop = ((shelter.roofEavesY - ctx.cameraOriginY) * scale).coerceIn(0f, ctx.viewportH)
        } else if (DirectionalShadowMath.findFloatingPlatformBounds(world, worldX, receiverGroundY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
            clipTop = 0f
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
            clipTop = 0f
        }
        if (clipRight <= clipLeft + 1f) return

        val groundStripPad = (casterHeightWorld * 0.14f * scale).coerceIn(8f, 22f)
        val clipBottom = (receiverScreenY + groundStripPad).coerceIn(clipTop, ctx.viewportH)
        if (clipBottom <= clipTop + 1f) return

        val bridge = agslBridge

        drawScope.clipRect(left = clipLeft, top = clipTop, right = clipRight, bottom = clipBottom) {
            if (loaded != null) {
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
                val spriteW = (atlas.frameWidth * scale).coerceAtLeast(1f)
                val spriteH = (atlas.frameHeight * scale).coerceAtLeast(1f)
                val spriteLeftPx = if (facingRight) {
                    anchorScreenX - atlas.anchor.x * scale
                } else {
                    anchorScreenX - (atlas.frameWidth - atlas.anchor.x) * scale
                }
                val spriteTopPx = anchorScreenY - atlas.anchor.y * scale
                val bitmap = loaded.bodySheet.asAndroidBitmap()
                val totalHeightPx = (casterHeightWorld + clearance) * scale

                // A. Sumber cahaya arah global (Matahari / Bulan / Sinar Surga / Celah Neraka).
                if (scratchLights.dirActive) {
                    val safeDirY = scratchLights.dirY.coerceAtLeast(0.32f)
                    val maxRayDistPx = ((totalHeightPx / safeDirY) * 1.24f)
                        .coerceIn(36f * scale, (casterHeightWorld * 2.65f + clearance * 1.8f) * scale)
                    val dirAlpha = (scratchLights.dirAlpha * tierMul).coerceIn(0.05f, 0.78f)
                    val drawn = bridge?.drawVolumetricSpriteShadow(
                        drawScope = this,
                        spriteBitmap = bitmap,
                        srcLeft = srcLeft,
                        srcTop = srcTop,
                        srcW = atlas.frameWidth,
                        srcH = atlas.frameHeight,
                        spriteLeftPx = spriteLeftPx,
                        spriteTopPx = spriteTopPx,
                        spriteWidthPx = spriteW,
                        spriteHeightPx = spriteH,
                        facingRight = facingRight,
                        isPointLight = false,
                        lightVecX = scratchLights.dirX,
                        lightVecY = scratchLights.dirY,
                        maxRayDistPx = maxRayDistPx,
                        groundScreenY = receiverScreenY,
                        lightRadiusPx = maxRayDistPx,
                        alpha = dirAlpha,
                        softness = scratchLights.dirSoftness,
                        excludeSelf = excludeSelf,
                        tintR = scratchLights.tintR,
                        tintG = scratchLights.tintG,
                        tintB = scratchLights.tintB
                    ) == true
                    if (!drawn && !excludeSelf) {
                        drawFallbackVolumetricWedge(
                            drawScope = this,
                            boxLeftPx = anchorScreenX - contactRadiusWorldX * 0.92f * scale,
                            boxTopPx = anchorScreenY - casterHeightWorld * scale,
                            boxRightPx = anchorScreenX + contactRadiusWorldX * 0.92f * scale,
                            boxBottomPx = anchorScreenY,
                            groundScreenY = receiverScreenY,
                            rayDirX = scratchLights.dirX,
                            rayDirY = scratchLights.dirY,
                            maxRayDistPx = maxRayDistPx,
                            alpha = dirAlpha,
                            tintR = scratchLights.tintR,
                            tintG = scratchLights.tintG,
                            tintB = scratchLights.tintB
                        )
                    }
                }

                // B. Sumber titik cahaya lokal aktif (Obor, Brazier, & Hearth Bot — hingga 2 terdekat!).
                for (pIdx in 0 until scratchLights.pointCount) {
                    val pl = if (pIdx == 0) scratchLights.point0 else scratchLights.point1
                    if (!pl.active) continue
                    val lightScreenX = (pl.lightWorldX - ctx.cameraOriginX) * scale
                    val lightScreenY = (pl.lightWorldY - ctx.cameraOriginY) * scale
                    val lightRadiusPx = pl.radiusWorld * scale
                    val maxRayDistPx = min(lightRadiusPx * 0.95f, (casterHeightWorld * 2.5f + 130f) * scale)
                    val ptAlpha = (pl.alpha * tierMul).coerceIn(0.05f, 0.76f)
                    val drawn = bridge?.drawVolumetricSpriteShadow(
                        drawScope = this,
                        spriteBitmap = bitmap,
                        srcLeft = srcLeft,
                        srcTop = srcTop,
                        srcW = atlas.frameWidth,
                        srcH = atlas.frameHeight,
                        spriteLeftPx = spriteLeftPx,
                        spriteTopPx = spriteTopPx,
                        spriteWidthPx = spriteW,
                        spriteHeightPx = spriteH,
                        facingRight = facingRight,
                        isPointLight = true,
                        lightVecX = lightScreenX,
                        lightVecY = lightScreenY,
                        maxRayDistPx = maxRayDistPx,
                        groundScreenY = receiverScreenY,
                        lightRadiusPx = lightRadiusPx,
                        alpha = ptAlpha,
                        softness = pl.softness,
                        excludeSelf = excludeSelf,
                        tintR = pl.tintR,
                        tintG = pl.tintG,
                        tintB = pl.tintB
                    ) == true
                    if (!drawn && !excludeSelf) {
                        drawFallbackVolumetricWedge(
                            drawScope = this,
                            boxLeftPx = anchorScreenX - contactRadiusWorldX * 0.92f * scale,
                            boxTopPx = anchorScreenY - casterHeightWorld * scale,
                            boxRightPx = anchorScreenX + contactRadiusWorldX * 0.92f * scale,
                            boxBottomPx = anchorScreenY,
                            groundScreenY = receiverScreenY,
                            rayDirX = pl.rayDirX,
                            rayDirY = pl.rayDirY.coerceAtLeast(0.25f),
                            maxRayDistPx = maxRayDistPx * 0.78f,
                            alpha = ptAlpha,
                            tintR = pl.tintR,
                            tintG = pl.tintG,
                            tintB = pl.tintB
                        )
                    }
                }
            }

            // C. Oklusi kontak rapat di pangkal kaki/batang agar entitas terasa menapak tanah dengan kuat.
            if (!excludeSelf && clearance < 24f) {
                val contactFade = (1f - clearance / 24f).coerceIn(0f, 1f)
                val primaryAlpha = max(
                    if (scratchLights.dirActive) scratchLights.dirAlpha else 0f,
                    if (scratchLights.pointCount > 0) scratchLights.point0.alpha else 0f
                )
                val contactSlope = if (scratchLights.dirActive) {
                    scratchLights.dirSlopeX
                } else {
                    scratchLights.point0.rayDirX / scratchLights.point0.rayDirY.coerceAtLeast(0.35f)
                }
                val contactAlpha = (primaryAlpha * 0.56f * contactFade * tierMul).coerceIn(0.05f, 0.44f)
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = bridge != null,
                    originScreenX = anchorScreenX,
                    originScreenY = receiverScreenY + 0.8f * scale,
                    castVecScreenX = (contactSlope * contactRadiusWorldX * 0.55f).coerceIn(-44f, 44f) * scale,
                    castVecScreenY = 0f,
                    baseRadiusScreenX = contactRadiusWorldX * scale,
                    baseRadiusScreenY = contactRadiusWorldY * scale,
                    softness = 0.28f,
                    alpha = contactAlpha,
                    tintR = scratchLights.tintR,
                    tintG = scratchLights.tintG,
                    tintB = scratchLights.tintB
                )
            }
        }
    }

    private fun drawBoxEntityShadows(
        drawScope: DrawScope,
        ctx: HdFrameContext,
        world: RealmWorld,
        boxLeftWorld: Float,
        boxTopWorld: Float,
        boxRightWorld: Float,
        boxBottomWorld: Float,
        receiverGroundY: Float,
        isRounded: Boolean,
        tierMul: Float,
        maxPointLights: Int,
        isSnowstormActive: Boolean,
        isWinterSnow: Boolean,
        drawContactBase: Boolean
    ) {
        val scale = ctx.worldScale
        val centerX = (boxLeftWorld + boxRightWorld) * 0.5f
        val midY = (boxTopWorld + boxBottomWorld) * 0.5f
        val boxWWorld = (boxRightWorld - boxLeftWorld).coerceAtLeast(4f)
        val boxHWorld = (boxBottomWorld - boxTopWorld).coerceAtLeast(4f)

        val boxLeftPx = (boxLeftWorld - ctx.cameraOriginX) * scale
        val boxTopPx = (boxTopWorld - ctx.cameraOriginY) * scale
        val boxRightPx = (boxRightWorld - ctx.cameraOriginX) * scale
        val boxBottomPx = (boxBottomWorld - ctx.cameraOriginY) * scale
        val receiverScreenY = (receiverGroundY - ctx.cameraOriginY) * scale
        val clearance = (receiverGroundY - boxBottomWorld).coerceAtLeast(0f)

        val cullMargin = (boxHWorld * 2.6f + boxWWorld * 1.8f + clearance * 2.0f) * scale
        if (boxRightPx < -cullMargin || boxLeftPx > ctx.viewportW + cullMargin) return
        if (receiverScreenY < -96f * scale || boxTopPx > ctx.viewportH + 96f * scale) return

        val zone = world.zoneBounds.zoneAtWorldX(centerX)
        DirectionalShadowMath.solveShadowLights(
            occluderCenterX = centerX,
            occluderMidY = midY,
            groundClearanceWorld = clearance * 0.35f,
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
            includeDirectionalLight = true
        )
        if (!scratchLights.dirActive && scratchLights.pointCount == 0) return

        val clipLeft: Float
        val clipRight: Float
        if (DirectionalShadowMath.findFloatingPlatformBounds(world, centerX, receiverGroundY, scratchPlatformBounds)) {
            clipLeft = ((scratchPlatformBounds[0] - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
            clipRight = ((scratchPlatformBounds[1] - ctx.cameraOriginX) * scale).coerceIn(0f, ctx.viewportW)
        } else {
            clipLeft = 0f
            clipRight = ctx.viewportW
        }
        if (clipRight <= clipLeft + 1f) return

        val groundStripPad = (boxHWorld * 0.18f * scale).coerceIn(7f, 18f)
        val clipBottom = (receiverScreenY + groundStripPad).coerceIn(0f, ctx.viewportH)
        if (clipBottom <= 1f) return

        val bridge = agslBridge
        val dropWorld = (receiverGroundY - boxTopWorld).coerceAtLeast(boxHWorld)

        drawScope.clipRect(left = clipLeft, top = 0f, right = clipRight, bottom = clipBottom) {
            if (scratchLights.dirActive) {
                val safeDirY = scratchLights.dirY.coerceAtLeast(0.32f)
                val maxRayDistPx = ((dropWorld * scale / safeDirY) * 1.24f)
                    .coerceIn(28f * scale, (dropWorld * 2.5f + 48f) * scale)
                val dirAlpha = (scratchLights.dirAlpha * tierMul).coerceIn(0.05f, 0.74f)
                val drawn = bridge?.drawVolumetricBoxShadow(
                    drawScope = this,
                    boxLeftPx = boxLeftPx,
                    boxTopPx = boxTopPx,
                    boxRightPx = boxRightPx,
                    boxBottomPx = boxBottomPx,
                    isRounded = isRounded,
                    isPointLight = false,
                    lightVecX = scratchLights.dirX,
                    lightVecY = scratchLights.dirY,
                    maxRayDistPx = maxRayDistPx,
                    groundScreenY = receiverScreenY,
                    lightRadiusPx = maxRayDistPx,
                    alpha = dirAlpha,
                    softness = scratchLights.dirSoftness,
                    excludeSelf = false,
                    tintR = scratchLights.tintR,
                    tintG = scratchLights.tintG,
                    tintB = scratchLights.tintB
                ) == true
                if (!drawn) {
                    drawFallbackVolumetricWedge(
                        drawScope = this,
                        boxLeftPx = boxLeftPx,
                        boxTopPx = boxTopPx,
                        boxRightPx = boxRightPx,
                        boxBottomPx = boxBottomPx,
                        groundScreenY = receiverScreenY,
                        rayDirX = scratchLights.dirX,
                        rayDirY = scratchLights.dirY,
                        maxRayDistPx = maxRayDistPx,
                        alpha = dirAlpha,
                        tintR = scratchLights.tintR,
                        tintG = scratchLights.tintG,
                        tintB = scratchLights.tintB
                    )
                }
            }

            for (pIdx in 0 until scratchLights.pointCount) {
                val pl = if (pIdx == 0) scratchLights.point0 else scratchLights.point1
                if (!pl.active) continue
                val lightScreenX = (pl.lightWorldX - ctx.cameraOriginX) * scale
                val lightScreenY = (pl.lightWorldY - ctx.cameraOriginY) * scale
                val lightRadiusPx = pl.radiusWorld * scale
                val maxRayDistPx = min(lightRadiusPx * 0.90f, (dropWorld * 2.3f + 90f) * scale)
                val ptAlpha = (pl.alpha * tierMul).coerceIn(0.05f, 0.72f)
                val drawn = bridge?.drawVolumetricBoxShadow(
                    drawScope = this,
                    boxLeftPx = boxLeftPx,
                    boxTopPx = boxTopPx,
                    boxRightPx = boxRightPx,
                    boxBottomPx = boxBottomPx,
                    isRounded = isRounded,
                    isPointLight = true,
                    lightVecX = lightScreenX,
                    lightVecY = lightScreenY,
                    maxRayDistPx = maxRayDistPx,
                    groundScreenY = receiverScreenY,
                    lightRadiusPx = lightRadiusPx,
                    alpha = ptAlpha,
                    softness = pl.softness,
                    excludeSelf = false,
                    tintR = pl.tintR,
                    tintG = pl.tintG,
                    tintB = pl.tintB
                ) == true
                if (!drawn) {
                    drawFallbackVolumetricWedge(
                        drawScope = this,
                        boxLeftPx = boxLeftPx,
                        boxTopPx = boxTopPx,
                        boxRightPx = boxRightPx,
                        boxBottomPx = boxBottomPx,
                        groundScreenY = receiverScreenY,
                        rayDirX = pl.rayDirX,
                        rayDirY = pl.rayDirY.coerceAtLeast(0.25f),
                        maxRayDistPx = maxRayDistPx * 0.78f,
                        alpha = ptAlpha,
                        tintR = pl.tintR,
                        tintG = pl.tintG,
                        tintB = pl.tintB
                    )
                }
            }

            if (drawContactBase && clearance < 8f) {
                val centerPx = (boxLeftPx + boxRightPx) * 0.5f
                val contactAlpha = (scratchLights.dirAlpha * 0.48f * tierMul).coerceIn(0.04f, 0.36f)
                drawSingleCastPatch(
                    drawScope = this,
                    useAgslPenumbra = bridge != null,
                    originScreenX = centerPx,
                    originScreenY = receiverScreenY + 0.6f * scale,
                    castVecScreenX = (scratchLights.dirSlopeX * boxWWorld * 0.42f).coerceIn(-36f, 36f) * scale,
                    castVecScreenY = 0f,
                    baseRadiusScreenX = boxWWorld * 0.54f * scale,
                    baseRadiusScreenY = 3.2f * scale,
                    softness = 0.30f,
                    alpha = contactAlpha,
                    tintR = scratchLights.tintR,
                    tintG = scratchLights.tintG,
                    tintB = scratchLights.tintB
                )
            }
        }
    }

    /**
     * Fallback Canvas 3-lapis tanpa alokasi (untuk API 29–32) yang mengikuti fisika ekstrusi sinar 2D yang sama:
     * inti titik gelap tepat di belakang objek lalu melebar & memudar sepanjang sinar cahaya hingga ke tanah.
     */
    private fun drawFallbackVolumetricWedge(
        drawScope: DrawScope,
        boxLeftPx: Float,
        boxTopPx: Float,
        boxRightPx: Float,
        boxBottomPx: Float,
        groundScreenY: Float,
        rayDirX: Float,
        rayDirY: Float,
        maxRayDistPx: Float,
        alpha: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float
    ) {
        val safeDirY = rayDirY.coerceAtLeast(0.28f)
        val dropTop = (groundScreenY - boxTopPx).coerceAtLeast(4f)
        val fullTravel = min(maxRayDistPx, dropTop / safeDirY)
        val tintColor = Color(
            red = tintR.coerceIn(0f, 1f),
            green = tintG.coerceIn(0f, 1f),
            blue = tintB.coerceIn(0f, 1f),
            alpha = 1f
        )

        // 3 lapis gradasi: penumbra penuh (1.0x), tubuh tengah (0.62x), dan titik gelap inti (0.30x).
        for (layer in 0..2) {
            val reachFrac = when (layer) {
                0 -> 1.00f
                1 -> 0.62f
                else -> 0.30f
            }
            val layerAlpha = when (layer) {
                0 -> alpha * 0.28f
                1 -> alpha * 0.30f
                else -> alpha * 0.34f
            }.coerceIn(0.02f, 0.34f)
            val travel = fullTravel * reachFrac
            val sx = rayDirX * travel
            val sy = rayDirY * travel
            val endTopY = min(boxTopPx + sy, groundScreenY)
            val endBotY = min(boxBottomPx + sy, groundScreenY + 4f)

            fallbackPath.rewind()
            if (rayDirX <= 0f) {
                // Cahaya dari kanan → volume bayangan meluncur ke KIRI bawah.
                fallbackPath.moveTo(boxLeftPx, boxTopPx)
                fallbackPath.lineTo(boxRightPx, boxTopPx)
                fallbackPath.lineTo(boxRightPx, boxBottomPx)
                fallbackPath.lineTo(boxRightPx + sx, endBotY)
                fallbackPath.lineTo(boxLeftPx + sx, endBotY)
                fallbackPath.lineTo(boxLeftPx + sx, endTopY)
            } else {
                // Cahaya dari kiri → volume bayangan meluncur ke KANAN bawah.
                fallbackPath.moveTo(boxLeftPx, boxTopPx)
                fallbackPath.lineTo(boxRightPx, boxTopPx)
                fallbackPath.lineTo(boxRightPx + sx, endTopY)
                fallbackPath.lineTo(boxRightPx + sx, endBotY)
                fallbackPath.lineTo(boxLeftPx + sx, endBotY)
                fallbackPath.lineTo(boxLeftPx, boxBottomPx)
            }
            fallbackPath.close()
            drawScope.drawPath(path = fallbackPath, color = tintColor, alpha = layerAlpha)
        }
    }

    private fun resolveTierIntensityScale(tier: Int): Float = when (tier) {
        1 -> 0.84f
        2 -> 0.96f
        else -> 1.06f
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
        val penumbraW = baseRadiusScreenX * 2.10f + castAbs * (1.00f + softness * 0.35f)
        val penumbraH = baseRadiusScreenY * (2.20f + softness * 0.75f)
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(midX - penumbraW * 0.5f, originScreenY - penumbraH * 0.42f),
            size = Size(penumbraW, penumbraH),
            alpha = (alpha * 0.44f).coerceIn(0.02f, 0.28f)
        )

        val coreW = baseRadiusScreenX * 1.65f
        val coreH = baseRadiusScreenY * 1.38f
        drawScope.drawOval(
            color = tintColor,
            topLeft = Offset(originScreenX - coreW * 0.5f, originScreenY - coreH * 0.45f),
            size = Size(coreW, coreH),
            alpha = (alpha * 0.62f).coerceIn(0.04f, 0.38f)
        )
    }
}
