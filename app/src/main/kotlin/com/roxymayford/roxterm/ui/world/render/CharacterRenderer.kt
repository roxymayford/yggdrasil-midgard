package com.roxymayford.roxterm.ui.world.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.FishHoldStyle
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.WorldEquippedItem
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.navigation.RoxPaletteVariants
import com.roxymayford.roxterm.ui.world.DiningFeastController
import com.roxymayford.roxterm.ui.world.FishingController
import com.roxymayford.roxterm.ui.world.FishingPhase
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Perender karakter, wearables berlapis (`zOrder`), dan prop interaktif (*Hell Gate Door*)
 * bebas-alokasi pada 60 Hz menggunakan `FilterQuality.None` dan *horizontal flip* di sekitar `anchor.x`.
 */
object CharacterRenderer {

    private val shadowColor = Color(0x7806070D)
    private val doorOuterColor = Color(0xFF120D18)
    private val doorArchColor = Color(0xFF5E3696)
    private val doorTrimGold = Color(0xFFFFC82E)
    private val doorPortalClosed = Color(0xFF211A2E)
    private val doorPortalOpen = Color(0xFF54A8FF)
    private val doorPortalMissing = Color(0xFFE6253A)
    private val emptySlotDashColor = Color(0xFFFFC82E)
    private val emptySlotDashFocusColor = Color(0xFFFFF394)
    private val emptySlotFillColor = Color(0xFFFFC82E)
    private val emptySlotOutlineColor = Color(0xFF120D18)
    private val nameplateOuterColor = Color(0xFF120D18)
    private val nameplateBorderColor = Color(0xFFFFC82E)
    private val nameplateFillColor = Color(0xDE181124)
    private val nameplateHighlightColor = Color(0xFF352C47)
    private val nameplateTextColor = Color(0xFFF7F8FC)
    private val nameplateCrownRubyColor = Color(0xFFE6253A)
    private val yggdrasilAuraColor = Color(0xFF7BF08C)
    private val yggdrasilSpringAuraColor = Color(0xFFFFA8D6)
    private val yggdrasilAutumnAuraColor = Color(0xFFFFD566)
    private val yggdrasilWinterAuraColor = Color(0xFF8CEBFF)
    private val yggdrasilTrunkFallbackColor = Color(0xFF966246)
    private val yggdrasilCanopyFallbackColor = Color(0xFF499E3D)
    private val nestStrawFallbackColor = Color(0xFFFFF2CE)

    private val commanderFilter = ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.96f, 0.12f, 0.16f, 0f, 6f,
                0.06f, 0.78f, 0.12f, 0f, -4f,
                0.18f, 0.16f, 1.14f, 0f, 14f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    private val errorPulseFilter = ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                1.26f, 0.10f, 0.06f, 0f, 22f,
                0.02f, 0.72f, 0.04f, 0f, -6f,
                0.02f, 0.04f, 0.72f, 0f, -6f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )

    /**
     * Menggambar prop pintu gerbang bilik agen (`32 × 48`, anchor `(16, 48)`) dengan efek portal
     * menyala saat pemain berdiri di depan pintu (`door` di Neraka atau `pearly_door` di Surga).
     */
    fun drawDoorProp(
        drawScope: DrawScope,
        tileset: LoadedTilesetAtlas?,
        doorX: Float,
        doorY: Float,
        isHighlighted: Boolean,
        isMissing: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        doorPropKey: String = "door"
    ) {
        val doorEntry = tileset?.spec?.props?.get(doorPropKey) ?: tileset?.spec?.props?.get("door")
        val isHeavenDoor = doorPropKey == "pearly_door"
        val isEarthDoor = doorPropKey == "earth_door"
        val doorW = doorEntry?.w ?: 32
        val doorH = doorEntry?.h ?: 48
        val anchorX = doorEntry?.anchor?.x ?: 16
        val anchorY = doorEntry?.anchor?.y ?: 48

        val dstX = ((doorX - anchorX - cameraOriginX) * worldScale).roundToInt()
        val dstY = ((doorY - anchorY - cameraOriginY) * worldScale).roundToInt()
        val dstW = (doorW * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (doorH * worldScale).roundToInt().coerceAtLeast(1)

        if (tileset != null && doorEntry != null && doorEntry.frames.isNotEmpty()) {
            val frameIndex = if (isHighlighted && doorEntry.frames.size > 1) {
                doorEntry.frames[1]
            } else {
                doorEntry.frames[0]
            }
            drawIndexedPropFrame(
                drawScope = drawScope,
                tileset = tileset,
                frameIndex = frameIndex,
                propW = doorW,
                propH = doorH,
                dstX = dstX,
                dstY = dstY,
                dstW = dstW,
                dstH = dstH
            )
        } else {
            val sx = dstX.toFloat()
            val sy = dstY.toFloat()
            val sw = dstW.toFloat()
            val sh = dstH.toFloat()
            val frameColor = when {
                isHeavenDoor -> Color(0xFFF7F8FC)
                isEarthDoor -> Color(0xFF966246)
                else -> doorArchColor
            }
            val coreColor = if (isHighlighted) {
                when {
                    isMissing -> doorPortalMissing
                    isHeavenDoor -> Color(0xFF3FD8FF)
                    isEarthDoor -> Color(0xFF7BF08C)
                    else -> doorPortalOpen
                }
            } else {
                when {
                    isHeavenDoor -> Color(0xFFFFF2CE)
                    isEarthDoor -> Color(0xFF6A4131)
                    else -> doorPortalClosed
                }
            }
            drawScope.drawRect(color = doorOuterColor, topLeft = Offset(sx + sw * 0.08f, sy + sh * 0.04f), size = Size(sw * 0.84f, sh * 0.96f))
            drawScope.drawRect(color = frameColor, topLeft = Offset(sx + sw * 0.14f, sy + sh * 0.09f), size = Size(sw * 0.72f, sh * 0.89f))
            drawScope.drawRect(
                color = coreColor,
                topLeft = Offset(sx + sw * 0.24f, sy + sh * 0.20f),
                size = Size(sw * 0.52f, sh * 0.78f)
            )
            drawScope.drawRect(color = doorTrimGold, topLeft = Offset(sx + sw * 0.22f, sy + sh * 0.05f), size = Size(sw * 0.56f, sh * 0.06f))
        }

        if (isHighlighted) {
            val pulseAlpha = if (reduceFlashing) {
                0.35f
            } else {
                0.24f + 0.16f * sin(elapsedMs * 0.008).toFloat()
            }
            drawScope.drawRect(
                color = if (isMissing) doorPortalMissing else doorTrimGold,
                topLeft = Offset(dstX + dstW * 0.25f, dstY + dstH * 0.20f),
                size = Size(dstW * 0.50f, dstH * 0.76f),
                alpha = pulseAlpha.coerceIn(0.1f, 0.55f)
            )
        }
    }

    /**
     * Menggambar kotak hitbox garis kuning patah-patah (`36 × 44 px`, anchor kaki `(boothX, boothY)`)
     * dengan simbol `+` piksel di tengah pada setiap bilik kosong tempat bot baru dapat ditambahkan.
     */
    fun drawEmptyBoothHitbox(
        drawScope: DrawScope,
        boothX: Float,
        boothY: Float,
        isFocused: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val boxW = EMPTY_SLOT_HITBOX_W * worldScale
        val boxH = EMPTY_SLOT_HITBOX_H * worldScale
        val left = ((boothX - EMPTY_SLOT_HITBOX_W * 0.5f - cameraOriginX) * worldScale).roundToInt().toFloat()
        val top = ((boothY - EMPTY_SLOT_HITBOX_H - cameraOriginY) * worldScale).roundToInt().toFloat()
        val right = left + boxW
        val bottom = top + boxH

        val strokePx = maxOf(2f, worldScale.roundToInt().toFloat())
        val dashPx = maxOf(4f, (4f * worldScale).roundToInt().toFloat())
        val gapPx = maxOf(3f, (3f * worldScale).roundToInt().toFloat())
        val pulseAlpha = when {
            reduceFlashing -> if (isFocused) 0.95f else 0.78f
            isFocused -> 0.78f + 0.22f * (0.5f + 0.5f * sin(elapsedMs * 0.007).toFloat())
            else -> 0.68f + 0.20f * (0.5f + 0.5f * sin(elapsedMs * 0.0035).toFloat())
        }
        val dashColor = if (isFocused) emptySlotDashFocusColor else emptySlotDashColor
        val fillAlpha = if (isFocused) 0.16f else 0.08f

        // Latar tipis hangat agar area kotak penempatan bot mudah terbaca di atas BG_WALL gelap.
        drawScope.drawRect(
            color = emptySlotFillColor,
            topLeft = Offset(left, top),
            size = Size(boxW, boxH),
            alpha = fillAlpha
        )

        val cornerLen = minOf(dashPx + strokePx, boxW * 0.30f, boxH * 0.30f)
        val step = dashPx + gapPx

        // Siku sudut tegas tanpa tumpang tindih alpha di keempat sudut kotak hitbox.
        drawScope.drawRect(dashColor, Offset(left, top), Size(cornerLen, strokePx), alpha = pulseAlpha)
        drawScope.drawRect(dashColor, Offset(right - cornerLen, top), Size(cornerLen, strokePx), alpha = pulseAlpha)
        drawScope.drawRect(dashColor, Offset(left, bottom - strokePx), Size(cornerLen, strokePx), alpha = pulseAlpha)
        drawScope.drawRect(dashColor, Offset(right - cornerLen, bottom - strokePx), Size(cornerLen, strokePx), alpha = pulseAlpha)

        val vertStart = top + strokePx
        val vertCornerH = (cornerLen - strokePx).coerceAtLeast(0f)
        if (vertCornerH > 0f) {
            drawScope.drawRect(dashColor, Offset(left, vertStart), Size(strokePx, vertCornerH), alpha = pulseAlpha)
            drawScope.drawRect(dashColor, Offset(right - strokePx, vertStart), Size(strokePx, vertCornerH), alpha = pulseAlpha)
            drawScope.drawRect(dashColor, Offset(left, bottom - cornerLen), Size(strokePx, vertCornerH), alpha = pulseAlpha)
            drawScope.drawRect(dashColor, Offset(right - strokePx, bottom - cornerLen), Size(strokePx, vertCornerH), alpha = pulseAlpha)
        }

        // Garis patah-patah horizontal di antara kedua siku sudut.
        val hStart = left + cornerLen + gapPx
        val hLimit = right - cornerLen - gapPx
        var x = hStart
        while (x < hLimit) {
            val segW = minOf(dashPx, hLimit - x)
            if (segW > 0f) {
                drawScope.drawRect(
                    color = dashColor,
                    topLeft = Offset(x, top),
                    size = Size(segW, strokePx),
                    alpha = pulseAlpha
                )
                drawScope.drawRect(
                    color = dashColor,
                    topLeft = Offset(x, bottom - strokePx),
                    size = Size(segW, strokePx),
                    alpha = pulseAlpha
                )
            }
            x += step
        }

        // Garis patah-patah vertikal di antara kedua siku sudut.
        val vStart = top + cornerLen + gapPx
        val vLimit = bottom - cornerLen - gapPx
        var y = vStart
        while (y < vLimit) {
            val segH = minOf(dashPx, vLimit - y)
            if (segH > 0f) {
                drawScope.drawRect(
                    color = dashColor,
                    topLeft = Offset(left, y),
                    size = Size(strokePx, segH),
                    alpha = pulseAlpha
                )
                drawScope.drawRect(
                    color = dashColor,
                    topLeft = Offset(right - strokePx, y),
                    size = Size(strokePx, segH),
                    alpha = pulseAlpha
                )
            }
            y += step
        }

        // Simbol `+` piksel di pusat kotak hitbox sebagai penanda tambah bot.
        val centerX = (left + boxW * 0.5f).roundToInt().toFloat()
        val centerY = (top + boxH * 0.5f).roundToInt().toFloat()
        val armLen = (5f * worldScale).roundToInt().coerceAtLeast(3).toFloat()
        val thickness = maxOf(2f, worldScale.roundToInt().toFloat())
        val pad = maxOf(1f, (worldScale * 0.5f).roundToInt().toFloat())

        drawScope.drawRect(
            color = emptySlotOutlineColor,
            topLeft = Offset(centerX - armLen - pad, centerY - thickness * 0.5f - pad),
            size = Size(armLen * 2f + pad * 2f, thickness + pad * 2f)
        )
        drawScope.drawRect(
            color = emptySlotOutlineColor,
            topLeft = Offset(centerX - thickness * 0.5f - pad, centerY - armLen - pad),
            size = Size(thickness + pad * 2f, armLen * 2f + pad * 2f)
        )
        drawScope.drawRect(
            color = dashColor,
            topLeft = Offset(centerX - armLen, centerY - thickness * 0.5f),
            size = Size(armLen * 2f, thickness),
            alpha = pulseAlpha
        )
        drawScope.drawRect(
            color = dashColor,
            topLeft = Offset(centerX - thickness * 0.5f, centerY - armLen),
            size = Size(thickness, armLen * 2f),
            alpha = pulseAlpha
        )
    }

    /**
     * Menggambar prop *Dirt Lock* untuk layar latar masuk bergaya *Growtopia*.
     */
    fun drawWorldLockProp(
        drawScope: DrawScope,
        tileset: LoadedTilesetAtlas?,
        lockX: Float,
        lockY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val lockEntry = tileset?.spec?.props?.get("world_lock") ?: return
        if (lockEntry.frames.isEmpty()) return
        val lockW = lockEntry.w
        val lockH = lockEntry.h
        val dstX = ((lockX - lockEntry.anchor.x - cameraOriginX) * worldScale).roundToInt()
        val dstY = ((lockY - lockEntry.anchor.y - cameraOriginY) * worldScale).roundToInt()
        val dstW = (lockW * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (lockH * worldScale).roundToInt().coerceAtLeast(1)
        drawIndexedPropFrame(
            drawScope = drawScope,
            tileset = tileset,
            frameIndex = lockEntry.frames[0],
            propW = lockW,
            propH = lockH,
            dstX = dstX,
            dstY = dstY,
            dstW = dstW,
            dstH = dstH
        )
    }

    /**
     * Menggambar prop **White Door** spawn utama di pusat zona Bumi di atas ubin Bedrock,
     * tepat di bawah blok solid *Dirt Lock*.
     */
    fun drawWhiteDoorProp(
        drawScope: DrawScope,
        tileset: LoadedTilesetAtlas?,
        doorX: Float,
        doorY: Float,
        isHighlighted: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val doorEntry = tileset?.spec?.props?.get("white_door")
        val doorW = doorEntry?.w ?: 32
        val doorH = doorEntry?.h ?: 48
        val anchorX = doorEntry?.anchor?.x ?: 16
        val anchorY = doorEntry?.anchor?.y ?: 48

        val dstX = ((doorX - anchorX - cameraOriginX) * worldScale).roundToInt()
        val dstY = ((doorY - anchorY - cameraOriginY) * worldScale).roundToInt()
        val dstW = (doorW * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (doorH * worldScale).roundToInt().coerceAtLeast(1)

        if (tileset != null && doorEntry != null && doorEntry.frames.isNotEmpty()) {
            drawIndexedPropFrame(
                drawScope = drawScope,
                tileset = tileset,
                frameIndex = doorEntry.frames[0],
                propW = doorW,
                propH = doorH,
                dstX = dstX,
                dstY = dstY,
                dstW = dstW,
                dstH = dstH
            )
        } else {
            val sx = dstX.toFloat()
            val sy = dstY + dstH * (16f / 48f)
            val sw = dstW.toFloat()
            val sh = dstH * (32f / 48f)
            drawScope.drawRect(
                color = doorOuterColor,
                topLeft = Offset(sx + sw * 0.12f, sy + sh * 0.03f),
                size = Size(sw * 0.76f, sh * 0.97f)
            )
            drawScope.drawRect(
                color = Color(0xFFF7F8FC),
                topLeft = Offset(sx + sw * 0.18f, sy + sh * 0.09f),
                size = Size(sw * 0.64f, sh * 0.91f)
            )
            drawScope.drawRect(
                color = Color(0xFFFFF2CE),
                topLeft = Offset(sx + sw * 0.25f, sy + sh * 0.16f),
                size = Size(sw * 0.50f, sh * 0.78f)
            )
            drawScope.drawRect(
                color = doorTrimGold,
                topLeft = Offset(sx + sw * 0.62f, sy + sh * 0.50f),
                size = Size(sw * 0.10f, sh * 0.12f)
            )
        }

        if (isHighlighted) {
            val pulseAlpha = if (reduceFlashing) {
                0.30f
            } else {
                0.20f + 0.14f * sin(elapsedMs * 0.008).toFloat()
            }
            drawScope.drawRect(
                color = doorTrimGold,
                topLeft = Offset(dstX + dstW * 0.20f, dstY + dstH * 0.38f),
                size = Size(dstW * 0.60f, dstH * 0.60f),
                alpha = pulseAlpha.coerceIn(0.1f, 0.45f)
            )
        }
    }

    private fun drawIndexedPropFrame(
        drawScope: DrawScope,
        tileset: LoadedTilesetAtlas,
        frameIndex: Int,
        propW: Int,
        propH: Int,
        dstX: Int,
        dstY: Int,
        dstW: Int,
        dstH: Int
    ) {
        val propsCols = maxOf(1, tileset.propsSheet.width / propW)
        val col = frameIndex % propsCols
        val row = frameIndex / propsCols
        drawScope.drawImage(
            image = tileset.propsSheet,
            srcOffset = IntOffset(col * propW, row * propH),
            srcSize = IntSize(propW, propH),
            dstOffset = IntOffset(dstX, dstY),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.None
        )
    }

    /**
     * Memilih nama klip animasi Yggdrasil sesuai [season] dan status sorot [isHighlighted],
     * dengan fallback aman ke `"glow"` atau `"idle"` bila klip musiman belum terdaftar.
     */
    fun resolveYggdrasilAnimName(
        season: WorldSeason,
        isHighlighted: Boolean,
        availableAnimations: Map<String, AtlasAnimation>?
    ): String {
        val primary = when (season) {
            WorldSeason.SPRING -> if (isHighlighted) "spring_glow" else "spring_idle"
            WorldSeason.SUMMER -> if (isHighlighted) "glow" else "idle"
            WorldSeason.AUTUMN -> if (isHighlighted) "autumn_glow" else "autumn_idle"
            WorldSeason.WINTER -> if (isHighlighted) "winter_glow" else "winter_idle"
        }
        if (availableAnimations == null || availableAnimations.containsKey(primary)) {
            return primary
        }
        if (isHighlighted && availableAnimations.containsKey("glow")) {
            return "glow"
        }
        return "idle"
    }

    /** Mengembalikan warna cincin sorot interaktif Yggdrasil yang selaras dengan [season]. */
    fun resolveYggdrasilAuraColor(season: WorldSeason): Color = when (season) {
        WorldSeason.SPRING -> yggdrasilSpringAuraColor
        WorldSeason.SUMMER -> yggdrasilAuraColor
        WorldSeason.AUTUMN -> yggdrasilAutumnAuraColor
        WorldSeason.WINTER -> yggdrasilWinterAuraColor
    }

    /**
     * Menggambar prop **Pohon Dunia Raksasa Yggdrasil** (`192×224`, anchor `(96, 220)`) di zona Bumi dengan
     * klip musiman [season] & animasi `idle` / `glow` saat pemain berada dalam jangkauan interaksi, serta
     * fallback prosedural bila atlas aset belum tersedia.
     */
    fun drawYggdrasilTreeProp(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas?,
        worldX: Float,
        worldY: Float,
        isHighlighted: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean,
        season: WorldSeason = WorldSeason.SUMMER
    ) {
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val spriteW = (loaded?.atlas?.frameWidth ?: 192).toFloat()
        val spriteH = (loaded?.atlas?.frameHeight ?: 224).toFloat()

        val shadowW = (spriteW * 0.68f * worldScale).roundToInt().toFloat()
        val shadowH = (12f * worldScale).roundToInt().toFloat()
        drawScope.drawOval(
            color = shadowColor,
            topLeft = Offset(anchorScreenX - shadowW * 0.5f, anchorScreenY - shadowH * 0.45f),
            size = Size(shadowW, shadowH)
        )

        if (isHighlighted) {
            val pulseAlpha = if (reduceFlashing) {
                0.75f
            } else {
                0.50f + 0.38f * (0.5f + 0.5f * sin(elapsedMs * 0.006).toFloat())
            }
            val ringW = (spriteW * 0.72f * worldScale).roundToInt().toFloat()
            val ringH = (14f * worldScale).roundToInt().toFloat()
            val borderPx = maxOf(2f, worldScale.roundToInt().toFloat())
            val ringLeft = anchorScreenX - ringW * 0.5f
            val ringTop = anchorScreenY - ringH * 0.5f
            val auraColor = resolveYggdrasilAuraColor(season)
            drawScope.drawRect(auraColor, Offset(ringLeft, ringTop), Size(ringW, borderPx), alpha = pulseAlpha)
            drawScope.drawRect(auraColor, Offset(ringLeft, ringTop + ringH), Size(ringW, borderPx), alpha = pulseAlpha)
            drawScope.drawRect(auraColor, Offset(ringLeft, ringTop), Size(borderPx, ringH + borderPx), alpha = pulseAlpha)
            drawScope.drawRect(
                color = auraColor,
                topLeft = Offset(ringLeft + ringW - borderPx, ringTop),
                size = Size(borderPx, ringH + borderPx),
                alpha = pulseAlpha
            )
        }

        if (loaded != null) {
            val atlas = loaded.atlas
            val clipKey = resolveYggdrasilAnimName(
                season = season,
                isHighlighted = isHighlighted,
                availableAnimations = atlas.animations
            )
            val clip = selectAnimation(atlas = atlas, requestedName = clipKey)
            val frameIndex = if (clip != null) {
                SpriteAtlasParser.resolveAnimationFrame(clip, elapsedMs)
            } else {
                0
            }
            val col = frameIndex % atlas.columns
            val row = frameIndex / atlas.columns
            val dstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt()
            val dstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt()
            val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
            val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)

            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.None
            )
            return
        }

        val w = (spriteW * worldScale).roundToInt().toFloat()
        val h = (spriteH * worldScale).roundToInt().toFloat()
        val left = (anchorScreenX - w * 0.5f).roundToInt().toFloat()
        val top = (anchorScreenY - h).roundToInt().toFloat()
        drawScope.drawRect(doorOuterColor, Offset(left + w * 0.36f, top + h * 0.42f), Size(w * 0.28f, h * 0.56f))
        drawScope.drawRect(yggdrasilTrunkFallbackColor, Offset(left + w * 0.39f, top + h * 0.44f), Size(w * 0.22f, h * 0.52f))
        drawScope.drawRect(doorOuterColor, Offset(left + w * 0.12f, top + h * 0.10f), Size(w * 0.76f, h * 0.36f))
        drawScope.drawRect(yggdrasilCanopyFallbackColor, Offset(left + w * 0.15f, top + h * 0.13f), Size(w * 0.70f, h * 0.30f))
        drawScope.drawRect(doorTrimGold, Offset(left + w * 0.47f, top + h * 0.22f), Size(w * 0.06f, h * 0.06f))
    }

    /**
     * Menggambar prop area sanctuary (`npc_nest` atau `npc_dining`) di padang rumput Bumi
     * sebelah Yggdrasil dengan `FilterQuality.None` dan nol alokasi di `60 Hz`.
     */
    fun drawSanctuaryProp(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas?,
        worldX: Float,
        worldY: Float,
        animName: String,
        fallbackWidthPx: Float,
        fallbackHeightPx: Float,
        isNestFallback: Boolean,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        if (loaded != null) {
            val atlas = loaded.atlas
            val clip = selectAnimation(atlas = atlas, requestedName = animName)
            val frameIndex = if (clip != null) {
                SpriteAtlasParser.resolveAnimationFrame(clip, elapsedMs)
            } else {
                0
            }
            val col = frameIndex % atlas.columns
            val row = frameIndex / atlas.columns
            val dstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt()
            val dstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt()
            val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
            val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)

            drawScope.drawImage(
                image = loaded.bodySheet,
                srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.None
            )
            return
        }

        val w = (fallbackWidthPx * worldScale).roundToInt().toFloat()
        val h = (fallbackHeightPx * worldScale).roundToInt().toFloat()
        val left = (anchorScreenX - w * 0.5f).roundToInt().toFloat()
        val top = (anchorScreenY - h).roundToInt().toFloat()
        drawScope.drawRect(doorOuterColor, Offset(left + w * 0.08f, top + h * 0.62f), Size(w * 0.84f, h * 0.36f))
        drawScope.drawRect(yggdrasilTrunkFallbackColor, Offset(left + w * 0.11f, top + h * 0.65f), Size(w * 0.78f, h * 0.30f))
        if (isNestFallback) {
            drawScope.drawRect(nestStrawFallbackColor, Offset(left + w * 0.16f, top + h * 0.68f), Size(w * 0.68f, h * 0.16f))
        } else {
            drawScope.drawRect(doorTrimGold, Offset(left + w * 0.18f, top + h * 0.30f), Size(w * 0.64f, h * 0.08f))
        }
    }

    /**
     * Menggambar karakter beserta seluruh lapisan *wearables* sesuai urutan `zOrder` (`< 0`, bodi, `>= 0`),
     * menerapkan `ColorFilter` varian palet & status tanpa alokasi heap di fase Draw.
     */
    fun drawCharacter(
        drawScope: DrawScope,
        loaded: LoadedCharacterAtlas,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        facingRight: Boolean,
        animName: String,
        animElapsedMs: Long,
        status: AgentStatus,
        skin: CharacterSkin,
        paletteVariant: PaletteVariant,
        isHighlighted: Boolean,
        squashScaleX: Float = 1f,
        squashScaleY: Float = 1f,
        reduceFlashing: Boolean = false,
        enabledWearableMask: Int = ALL_WEARABLES_MASK,
        drawShadow: Boolean = true
    ) {
        val atlas = loaded.atlas
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        if (drawShadow) {
            val shadowW = (24f * worldScale).roundToInt().toFloat()
            val shadowH = (6f * worldScale).roundToInt().toFloat()
            drawScope.drawOval(
                color = shadowColor,
                topLeft = Offset(anchorScreenX - shadowW * 0.5f, anchorScreenY - shadowH * 0.4f),
                size = Size(shadowW, shadowH)
            )
        }

        if (isHighlighted ||
            status == AgentStatus.WORKING ||
            status == AgentStatus.WAITING_APPROVAL ||
            status == AgentStatus.ERROR
        ) {
            drawProximityRing(
                drawScope = drawScope,
                anchorScreenX = anchorScreenX,
                anchorScreenY = anchorScreenY,
                worldScale = worldScale,
                status = status,
                isHighlighted = isHighlighted,
                elapsedMs = animElapsedMs,
                reduceFlashing = reduceFlashing
            )
        }

        val clip = selectAnimation(atlas = atlas, requestedName = animName)
        val frameIndex = if (clip != null) {
            SpriteAtlasParser.resolveAnimationFrame(clip, animElapsedMs)
        } else {
            0
        }
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns
        val srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight)
        val srcSize = IntSize(atlas.frameWidth, atlas.frameHeight)

        val dstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt()
        val dstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt()
        val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)

        val errorFlashHigh = if (status == AgentStatus.ERROR && !reduceFlashing) {
            sin(animElapsedMs * 0.0138).toFloat() > 0f
        } else {
            false
        }
        val colorFilter = resolveColorFilter(
            skin = skin,
            paletteVariant = paletteVariant,
            status = status,
            errorFlashHigh = errorFlashHigh
        )

        val flipX = if (facingRight) 1f else -1f
        val dstOffset = IntOffset(dstLeft, dstTop)
        val dstSize = IntSize(dstW, dstH)

        drawScope.withTransform({
            scale(
                scaleX = flipX * squashScaleX,
                scaleY = squashScaleY,
                pivot = Offset(anchorScreenX, anchorScreenY)
            )
        }) {
            val back = loaded.backWearables
            for (i in back.indices) {
                if ((enabledWearableMask and (1 shl i)) != 0) {
                    drawImage(
                        image = back[i].sheet,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        colorFilter = colorFilter,
                        filterQuality = FilterQuality.None
                    )
                }
            }

            drawImage(
                image = loaded.bodySheet,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = dstOffset,
                dstSize = dstSize,
                colorFilter = colorFilter,
                filterQuality = FilterQuality.None
            )

            val frontOffset = back.size
            val front = loaded.frontWearables
            for (i in front.indices) {
                val maskBit = frontOffset + i
                if ((enabledWearableMask and (1 shl maskBit)) != 0) {
                    drawImage(
                        image = front[i].sheet,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        colorFilter = colorFilter,
                        filterQuality = FilterQuality.None
                    )
                }
            }
        }
    }

    /**
     * Menggambar badge username di atas kepala player menggunakan hasil ukur [textLayout]
     * yang sudah di-cache di luar fase Draw agar loop `60 Hz` bebas alokasi heap.
     */
    fun drawPlayerNameplate(
        drawScope: DrawScope,
        textLayout: TextLayoutResult,
        worldX: Float,
        worldY: Float,
        spriteHeadHeightWorldPx: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val textW = textLayout.size.width.toFloat()
        val textH = textLayout.size.height.toFloat()
        if (textW <= 0f || textH <= 0f) return

        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        val crownUnit = (textH / 5f).roundToInt().coerceAtLeast(2).toFloat()
        val crownW = crownUnit * 5f
        val crownH = crownUnit * 4f
        val innerGap = (crownUnit * 1.5f).roundToInt().toFloat()
        val padH = (crownUnit * 2.5f).roundToInt().toFloat()
        val padV = (crownUnit * 1.25f).roundToInt().toFloat()

        val boxW = (padH * 2f + crownW + innerGap + textW).roundToInt().toFloat()
        val boxH = (padV * 2f + maxOf(textH, crownH)).roundToInt().toFloat()
        val maxLeft = (drawScope.size.width - boxW - 4f).coerceAtLeast(4f)
        val boxLeft = (anchorScreenX - boxW * 0.5f).roundToInt().toFloat().coerceIn(4f, maxLeft)
        val boxTop = (anchorScreenY - spriteHeadHeightWorldPx * worldScale - boxH)
            .roundToInt()
            .toFloat()
            .coerceAtLeast(4f)

        if (boxLeft > drawScope.size.width || boxLeft + boxW < 0f || boxTop > drawScope.size.height) {
            return
        }

        val strokePx = 2f
        drawScope.drawRect(
            color = nameplateOuterColor,
            topLeft = Offset(boxLeft - strokePx, boxTop - strokePx),
            size = Size(boxW + strokePx * 2f, boxH + strokePx * 2f)
        )
        drawScope.drawRect(
            color = nameplateBorderColor,
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxW, boxH)
        )
        drawScope.drawRect(
            color = nameplateFillColor,
            topLeft = Offset(boxLeft + strokePx, boxTop + strokePx),
            size = Size(boxW - strokePx * 2f, boxH - strokePx * 2f)
        )
        drawScope.drawRect(
            color = nameplateHighlightColor,
            topLeft = Offset(boxLeft + strokePx, boxTop + strokePx),
            size = Size((boxW - strokePx * 2f).coerceAtLeast(0f), strokePx)
        )

        val crownLeft = boxLeft + padH
        val crownTop = (boxTop + (boxH - crownH) * 0.5f).roundToInt().toFloat()
        drawScope.drawRect(
            color = nameplateOuterColor,
            topLeft = Offset(crownLeft, crownTop + crownUnit),
            size = Size(crownW, crownUnit * 3f)
        )
        drawScope.drawRect(
            color = nameplateBorderColor,
            topLeft = Offset(crownLeft, crownTop + crownUnit),
            size = Size(crownUnit, crownUnit * 2f)
        )
        drawScope.drawRect(
            color = nameplateBorderColor,
            topLeft = Offset(crownLeft + crownUnit * 2f, crownTop),
            size = Size(crownUnit, crownUnit * 3f)
        )
        drawScope.drawRect(
            color = nameplateBorderColor,
            topLeft = Offset(crownLeft + crownUnit * 4f, crownTop + crownUnit),
            size = Size(crownUnit, crownUnit * 2f)
        )
        drawScope.drawRect(
            color = nameplateBorderColor,
            topLeft = Offset(crownLeft, crownTop + crownUnit * 3f),
            size = Size(crownW, crownUnit)
        )
        drawScope.drawRect(
            color = nameplateCrownRubyColor,
            topLeft = Offset(crownLeft + crownUnit * 2f, crownTop + crownUnit * 2f),
            size = Size(crownUnit, crownUnit)
        )

        val textLeft = crownLeft + crownW + innerGap
        val textTop = (boxTop + (boxH - textH) * 0.5f).roundToInt().toFloat()
        drawScope.drawText(
            textLayoutResult = textLayout,
            color = nameplateOuterColor,
            topLeft = Offset(textLeft + 1.5f, textTop + 1.5f)
        )
        drawScope.drawText(
            textLayoutResult = textLayout,
            color = nameplateTextColor,
            topLeft = Offset(textLeft, textTop)
        )
    }

    /**
     * Menggambar bilah progres pelepasan diri (*tap/hold to break free*) di atas Devil saat digigit naga.
     */
    fun drawEscapePromptGauge(
        drawScope: DrawScope,
        promptLayout: TextLayoutResult,
        progress: Float,
        worldX: Float,
        worldY: Float,
        spriteHeadHeightWorldPx: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val clampedProgress = progress.coerceIn(0f, 1f)
        val textW = promptLayout.size.width.toFloat()
        val textH = promptLayout.size.height.toFloat()
        val barH = maxOf(6f, (3.2f * worldScale).roundToInt().toFloat())
        val padX = 10f
        val padY = 5f
        val boxW = maxOf(textW + padX * 2f, 128f)
        val boxH = padY * 2f + textH + 4f + barH
        val maxLeft = (drawScope.size.width - boxW - 4f).coerceAtLeast(4f)
        val boxLeft = (anchorScreenX - boxW * 0.5f).roundToInt().toFloat().coerceIn(4f, maxLeft)
        val boxTop = (anchorScreenY - spriteHeadHeightWorldPx * worldScale - boxH - 28f)
            .roundToInt()
            .toFloat()
            .coerceAtLeast(4f)

        val border = 2f
        drawScope.drawRect(
            color = nameplateOuterColor,
            topLeft = Offset(boxLeft - border, boxTop - border),
            size = Size(boxW + border * 2f, boxH + border * 2f)
        )
        drawScope.drawRect(
            color = doorPortalMissing,
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxW, boxH)
        )
        drawScope.drawRect(
            color = nameplateFillColor,
            topLeft = Offset(boxLeft + border, boxTop + border),
            size = Size(boxW - border * 2f, boxH - border * 2f)
        )
        val textLeft = (boxLeft + (boxW - textW) * 0.5f).roundToInt().toFloat()
        val textTop = (boxTop + padY).roundToInt().toFloat()
        drawScope.drawText(
            textLayoutResult = promptLayout,
            color = nameplateBorderColor,
            topLeft = Offset(textLeft, textTop)
        )
        val trackW = boxW - padX * 2f
        val trackLeft = boxLeft + padX
        val trackTop = textTop + textH + 4f
        drawScope.drawRect(
            color = nameplateOuterColor,
            topLeft = Offset(trackLeft, trackTop),
            size = Size(trackW, barH)
        )
        if (clampedProgress > 0.01f) {
            drawScope.drawRect(
                color = nameplateBorderColor,
                topLeft = Offset(trackLeft + 1f, trackTop + 1f),
                size = Size(((trackW - 2f) * clampedProgress).coerceAtLeast(2f), (barH - 2f).coerceAtLeast(2f))
            )
        }
    }

    /**
     * Memetakan status agen & nama animasi target ke klip animasi yang tersedia pada [atlas].
     */
    fun resolveAgentAnimationName(status: AgentStatus, isSessionMissing: Boolean): String = when {
        isSessionMissing || status == AgentStatus.OFFLINE -> "disconnected"
        status == AgentStatus.ERROR -> "error"
        status == AgentStatus.WAITING_APPROVAL -> "waiting_input"
        status == AgentStatus.WORKING -> "working"
        else -> "idle"
    }

    private fun selectAnimation(atlas: CharacterAtlas, requestedName: String): AtlasAnimation? {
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

    private fun resolveColorFilter(
        skin: CharacterSkin,
        paletteVariant: PaletteVariant,
        status: AgentStatus,
        errorFlashHigh: Boolean
    ): ColorFilter? {
        if (status == AgentStatus.OFFLINE) {
            return RoxPaletteVariants.colorFilterFor(paletteVariant, AgentStatus.OFFLINE)
        }
        if (status == AgentStatus.ERROR && errorFlashHigh) {
            return errorPulseFilter
        }
        if (paletteVariant == PaletteVariant.DEFAULT && skin == CharacterSkin.COMMANDER) {
            return commanderFilter
        }
        return RoxPaletteVariants.colorFilterFor(paletteVariant, status)
    }

    private fun drawProximityRing(
        drawScope: DrawScope,
        anchorScreenX: Float,
        anchorScreenY: Float,
        worldScale: Float,
        status: AgentStatus,
        isHighlighted: Boolean,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val haloColor = when (status) {
            AgentStatus.WAITING_APPROVAL -> Color(0xFFFFC82E)
            AgentStatus.ERROR -> Color(0xFFE6253A)
            AgentStatus.WORKING -> Color(0xFF7BF08C)
            AgentStatus.OFFLINE -> Color(0xFF708090)
            AgentStatus.IDLE -> Color(0xFF54A8FF)
        }
        val isActiveOrUrgent = status == AgentStatus.WORKING ||
            status == AgentStatus.WAITING_APPROVAL ||
            status == AgentStatus.ERROR
        val pulseAlpha = if (reduceFlashing) {
            if (isHighlighted || isActiveOrUrgent) 0.78f else 0.45f
        } else {
            val wave = 0.5f + 0.5f * sin(elapsedMs * 0.006).toFloat()
            if (isHighlighted || isActiveOrUrgent) 0.56f + wave * 0.38f else 0.28f + wave * 0.25f
        }
        val ringW = (36f * worldScale).roundToInt().toFloat()
        val ringH = (11f * worldScale).roundToInt().toFloat()
        val borderPx = if (isActiveOrUrgent) {
            maxOf(2f, (worldScale * 1.25f).roundToInt().toFloat())
        } else {
            maxOf(1f, worldScale.roundToInt().toFloat())
        }

        drawScope.drawRect(
            color = haloColor,
            topLeft = Offset(anchorScreenX - ringW * 0.5f, anchorScreenY - ringH * 0.5f),
            size = Size(ringW, borderPx),
            alpha = pulseAlpha
        )
        drawScope.drawRect(
            color = haloColor,
            topLeft = Offset(anchorScreenX - ringW * 0.5f, anchorScreenY + ringH * 0.5f),
            size = Size(ringW, borderPx),
            alpha = pulseAlpha
        )
        drawScope.drawRect(
            color = haloColor,
            topLeft = Offset(anchorScreenX - ringW * 0.5f, anchorScreenY - ringH * 0.5f),
            size = Size(borderPx, ringH + borderPx),
            alpha = pulseAlpha
        )
        drawScope.drawRect(
            color = haloColor,
            topLeft = Offset(anchorScreenX + ringW * 0.5f - borderPx, anchorScreenY - ringH * 0.5f),
            size = Size(borderPx, ringH + borderPx),
            alpha = pulseAlpha
        )
    }

    /**
     * Menggambar lencana hangat mini `"HANGAT +"` berikon api piksel di atas **Hearth Bot**
     * saat pemain Devil berdiri di dekatnya selama badai salju (0 alokasi heap).
     */
    fun drawWarmthBadge(
        drawScope: DrawScope,
        textLayout: TextLayoutResult,
        worldX: Float,
        worldY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        warmthLevel: Float
    ) {
        val alpha = ((warmthLevel - 0.12f) / 0.35f).coerceIn(0f, 1f)
        if (alpha <= 0.02f) return
        val textW = textLayout.size.width.toFloat()
        val textH = textLayout.size.height.toFloat()
        if (textW <= 0f || textH <= 0f) return

        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        val u = (textH / 5f).roundToInt().coerceAtLeast(2).toFloat()
        val flameW = u * 3f
        val flameH = u * 4f
        val gap = (u * 1.4f).roundToInt().toFloat()
        val padH = (u * 2.2f).roundToInt().toFloat()
        val padV = (u * 1.2f).roundToInt().toFloat()

        val boxW = (padH * 2f + flameW + gap + textW).roundToInt().toFloat()
        val boxH = (padV * 2f + maxOf(textH, flameH)).roundToInt().toFloat()
        val boxLeft = (anchorScreenX - boxW * 0.5f).roundToInt().toFloat()
        val boxTop = (anchorScreenY - 54f * worldScale - boxH).roundToInt().toFloat()

        if (boxLeft > drawScope.size.width || boxLeft + boxW < 0f || boxTop > drawScope.size.height || boxTop + boxH < 0f) {
            return
        }

        val strokePx = 2f
        drawScope.drawRect(nameplateOuterColor, Offset(boxLeft - strokePx, boxTop - strokePx), Size(boxW + strokePx * 2f, boxH + strokePx * 2f), alpha = alpha)
        drawScope.drawRect(Color(0xFFFF6A1A), Offset(boxLeft, boxTop), Size(boxW, boxH), alpha = alpha)
        drawScope.drawRect(Color(0xE82A1418), Offset(boxLeft + strokePx, boxTop + strokePx), Size(boxW - strokePx * 2f, boxH - strokePx * 2f), alpha = alpha)

        // Ikon api kecil 3 warna (oranye luar, emas tengah, kuning-putih inti).
        val fx = boxLeft + padH
        val fy = (boxTop + (boxH - flameH) * 0.5f).roundToInt().toFloat()
        drawScope.drawRect(Color(0xFFFF6A1A), Offset(fx, fy + u), Size(flameW, u * 3f), alpha = alpha)
        drawScope.drawRect(Color(0xFFFFC82E), Offset(fx + u * 0.5f, fy), Size(u * 2f, u * 3.5f), alpha = alpha)
        drawScope.drawRect(Color(0xFFFFF394), Offset(fx + u, fy + u * 1.6f), Size(u, u * 1.8f), alpha = alpha)

        val textX = fx + flameW + gap
        val textY = (boxTop + (boxH - textH) * 0.5f).roundToInt().toFloat()
        drawScope.drawText(
            textLayoutResult = textLayout,
            color = Color(0xFFFFF394).copy(alpha = alpha),
            topLeft = Offset(textX, textY)
        )
    }

    /**
     * Menggambar sorotan alas piksel di bawah prop interaktif (mis. Rak Pancingan atau Tempat Makan)
     * saat pemain berdiri dalam jarak interaksi tanpa alokasi memori.
     */
    fun drawPropProximityHighlight(
        drawScope: DrawScope,
        worldX: Float,
        worldY: Float,
        widthWorldPx: Float,
        accentColor: Color,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val anchorX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val ringW = (widthWorldPx * worldScale).roundToInt().toFloat()
        val ringH = (9f * worldScale).roundToInt().toFloat()
        val borderPx = maxOf(2f, worldScale.roundToInt().toFloat())
        val alpha = if (reduceFlashing) {
            0.72f
        } else {
            0.46f + 0.36f * (0.5f + 0.5f * sin(elapsedMs * 0.007).toFloat())
        }
        val left = anchorX - ringW * 0.5f
        val top = anchorY - ringH * 0.5f
        drawScope.drawRect(accentColor, Offset(left, top), Size(ringW, borderPx), alpha = alpha)
        drawScope.drawRect(accentColor, Offset(left, top + ringH), Size(ringW, borderPx), alpha = alpha)
        drawScope.drawRect(accentColor, Offset(left, top), Size(borderPx, ringH + borderPx), alpha = alpha)
        drawScope.drawRect(accentColor, Offset(left + ringW - borderPx, top), Size(borderPx, ringH + borderPx), alpha = alpha)
    }

    /**
     * Menggambar **Bait Shop (Toko Umpan & Pancingan)** dan **NPC Pak Nelayan** dengan kedalaman 2.5D:
     * - Saat **BUKA** (`03:00–24:00`): dinding & atap belakang -> Pak Nelayan (`idle`/`greet`/`offer_bait`)
     *   terpotong rapi di belakang meja -> meja depan & barang dagangan (`frontSheet`).
     * - Saat **TUTUP** (`00:00–03:00`): shutter kayu turun bertuliskan `CLOSED`, lentera padam, Pak Nelayan istirahat.
     */
    fun drawBaitShopWithFisherman(
        drawScope: DrawScope,
        shopAtlas: LoadedCharacterAtlas?,
        shopFrontSheet: ImageBitmap?,
        fishermanAtlas: LoadedCharacterAtlas?,
        worldX: Float,
        worldY: Float,
        isOpen: Boolean,
        fishermanAnimName: String,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long
    ) {
        if (shopAtlas == null) return
        val atlas = shopAtlas.atlas
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val dstLeft = (anchorScreenX - atlas.anchor.x * worldScale).roundToInt()
        val dstTop = (anchorScreenY - atlas.anchor.y * worldScale).roundToInt()
        val dstW = (atlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (atlas.frameHeight * worldScale).roundToInt().coerceAtLeast(1)

        val clipName = if (isOpen) "open" else "closed"
        val clip = selectAnimation(atlas = atlas, requestedName = clipName)
        val frameIndex = if (clip != null) {
            SpriteAtlasParser.resolveAnimationFrame(clip, elapsedMs)
        } else {
            if (isOpen) 0 else 4
        }
        val col = frameIndex % atlas.columns
        val row = frameIndex / atlas.columns

        // 1. Lapisan belakang toko (atau shutter tertutup penuh saat jam 00:00-03:00).
        drawScope.drawImage(
            image = shopAtlas.bodySheet,
            srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
            srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.None
        )

        if (!isOpen) return

        // 2. NPC Pak Nelayan berdiri rapi di balik jendela meja kios (dipotong bawah pada y=74 lokal kios).
        if (fishermanAtlas != null) {
            val fAtlas = fishermanAtlas.atlas
            val fClip = selectAnimation(atlas = fAtlas, requestedName = fishermanAnimName)
            val fIdx = if (fClip != null) {
                SpriteAtlasParser.resolveAnimationFrame(fClip, elapsedMs)
            } else {
                0
            }
            val fCol = fIdx % fAtlas.columns
            val fRow = fIdx / fAtlas.columns
            val fOffsetX = 32f
            val fOffsetY = 26f
            val maxVisH = (74 - 26).coerceAtMost(fAtlas.frameHeight)
            val fDstLeft = (dstLeft + fOffsetX * worldScale).roundToInt()
            val fDstTop = (dstTop + fOffsetY * worldScale).roundToInt()
            val fDstW = (fAtlas.frameWidth * worldScale).roundToInt().coerceAtLeast(1)
            val fDstH = (maxVisH * worldScale).roundToInt().coerceAtLeast(1)
            drawScope.drawImage(
                image = fishermanAtlas.bodySheet,
                srcOffset = IntOffset(fCol * fAtlas.frameWidth, fRow * fAtlas.frameHeight),
                srcSize = IntSize(fAtlas.frameWidth, maxVisH),
                dstOffset = IntOffset(fDstLeft, fDstTop),
                dstSize = IntSize(fDstW, fDstH),
                filterQuality = FilterQuality.None
            )
        }

        // 3. Lapisan meja depan + kotak cacing + toples umpan menyala + pelampung di depan pinggang Pak Nelayan.
        if (shopFrontSheet != null) {
            drawScope.drawImage(
                image = shopFrontSheet,
                srcOffset = IntOffset(col * atlas.frameWidth, 0),
                srcSize = IntSize(atlas.frameWidth, atlas.frameHeight),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH),
                filterQuality = FilterQuality.None
            )
        }
    }

    /**
     * Menggambar item yang sedang dipegang di tangan depan Devil (Joran Pancingan 8-tier atau Ikan hasil tangkapan)
     * saat pemain memilih item non-Pedang Default di kotak Inventory bergaya Growtopia.
     */
    fun drawHeldItemForDevil(
        drawScope: DrawScope,
        equippedItem: WorldEquippedItem,
        inventoryItems: LoadedInventoryItemsAtlas?,
        animatedFish: Map<String, LoadedCharacterAtlas> = emptyMap(),
        krakenBoss: LoadedCharacterAtlas? = null,
        umibozuBoss: LoadedCharacterAtlas? = null,
        hydraBoss: LoadedCharacterAtlas? = null,
        leviathanBoss: LoadedCharacterAtlas? = null,
        aspidocheloneBoss: LoadedCharacterAtlas? = null,
        umibozuFull: LoadedCharacterAtlas? = null,
        hydraFull: LoadedCharacterAtlas? = null,
        leviathanFull: LoadedCharacterAtlas? = null,
        aspidocheloneFull: LoadedCharacterAtlas? = null,
        playerX: Float,
        playerY: Float,
        facingRight: Boolean,
        fishingPhase: FishingPhase,
        isCatchCelebrating: Boolean = false,
        isFailRecovering: Boolean = false,
        fishingAnimElapsedMs: Long = 0L,
        playerAnimName: String = "idle",
        playerAnimElapsedMs: Long = 0L,
        isFishSurging: Boolean = false,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (equippedItem is WorldEquippedItem.DefaultSwords || inventoryItems == null) return
        val dir = if (facingRight) 1f else -1f
        val walkBob = if (fishingPhase == FishingPhase.IDLE && !isCatchCelebrating && !isFailRecovering && !reduceFlashing) {
            sin(elapsedMs * 0.006).toFloat() * 1.1f
        } else {
            0f
        }
        when (equippedItem) {
            is WorldEquippedItem.FishingRod -> {
                val rodBmp = inventoryItems.heldRodBitmapFor(equippedItem.tier) ?: return
                val biteShake = if ((fishingPhase == FishingPhase.BITE || fishingPhase == FishingPhase.FIGHTING) &&
                    !reduceFlashing
                ) {
                    val freq = if (isFishSurging) 0.072 else if (fishingPhase == FishingPhase.FIGHTING) 0.055 else 0.045
                    val amp = if (isFishSurging) 1.6f else if (fishingPhase == FishingPhase.FIGHTING) 1.1f else 0.8f
                    sin(elapsedMs * freq).toFloat() * amp
                } else {
                    0f
                }
                // Koordinat persis 1:1 dengan kepalan tangan pada 36 frame memancing & jalan-bawa-rod `devil_unarmed`!
                val castStep = ((fishingAnimElapsedMs / 92L).toInt()).coerceIn(0, 3)
                val waitStep = ((fishingAnimElapsedMs / 265L).toInt()) % 4
                val biteStep = ((fishingAnimElapsedMs / 110L).toInt()) % 4
                val fightStep = ((fishingAnimElapsedMs / 105L).toInt()) % 4
                val catchStep = ((fishingAnimElapsedMs / 165L).toInt()) % 4
                val failStep = ((fishingAnimElapsedMs / 250L).toInt()) % 4
                val rodWalkStep = ((playerAnimElapsedMs / 105L).toInt()) % 6
                val rodIdleStep = ((playerAnimElapsedMs / 260L).toInt()) % 4
                val rodJumpStep = ((playerAnimElapsedMs / 180L).toInt()).coerceIn(0, 1)
                val handDx = when {
                    fishingPhase == FishingPhase.CASTING -> when (castStep) {
                        0 -> 7f
                        1 -> 4f
                        2 -> 16f
                        else -> 14f
                    }
                    fishingPhase == FishingPhase.WAITING -> 14f
                    fishingPhase == FishingPhase.BITE -> when (biteStep) {
                        1 -> 10f
                        3 -> 13f
                        else -> 12f
                    }
                    fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING -> when (fightStep) {
                        0 -> 10f
                        1 -> 7f
                        2 -> 13f
                        else -> 8f
                    }
                    isCatchCelebrating -> if (catchStep in 1..2) 13f else 14f
                    isFailRecovering -> 13f
                    playerAnimName == "rod_jump" -> if (rodJumpStep == 0) 11f else 12f
                    else -> 12f
                }
                val handDy = when {
                    fishingPhase == FishingPhase.CASTING -> when (castStep) {
                        0 -> -32f
                        1 -> -36f
                        2 -> -28f
                        else -> -24f
                    }
                    fishingPhase == FishingPhase.WAITING -> if (waitStep in 1..2) -23f else -24f
                    fishingPhase == FishingPhase.BITE -> when (biteStep) {
                        1 -> -30f
                        3 -> -26f
                        else -> -28f
                    }
                    fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING -> when (fightStep) {
                        0 -> -25f
                        1 -> -27f
                        2 -> -24f
                        else -> -27f
                    }
                    isCatchCelebrating -> when (catchStep) {
                        0 -> -26f
                        1 -> -30f
                        2 -> -29f
                        else -> -25f
                    }
                    isFailRecovering -> if (failStep in 1..2) -20f else -21f
                    playerAnimName == "rod_walk" -> if (rodWalkStep == 1 || rodWalkStep == 4) -25f else -24f
                    playerAnimName == "rod_jump" -> if (rodJumpStep == 0) -28f else -26f
                    playerAnimName == "rod_idle" -> if (rodIdleStep in 1..2) -23f else -24f
                    else -> -24f
                }
                val tiltDeg = when {
                    fishingPhase == FishingPhase.CASTING -> when (castStep) {
                        0 -> -36f
                        1 -> -62f
                        2 -> 20f
                        else -> 4f
                    }
                    fishingPhase == FishingPhase.WAITING -> if (waitStep in 1..2) 1f else 0f
                    fishingPhase == FishingPhase.BITE -> when (biteStep) {
                        0 -> -18f
                        1 -> -26f
                        2 -> -16f
                        else -> -10f
                    } + biteShake * 1.8f
                    fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING -> when (fightStep) {
                        0 -> -18f
                        1 -> -32f
                        2 -> 4f
                        else -> -28f
                    } + biteShake * (if (isFishSurging) 3.2f else 2.0f)
                    isCatchCelebrating -> when (catchStep) {
                        0 -> -10f
                        1 -> -22f
                        2 -> -18f
                        else -> -6f
                    }
                    isFailRecovering -> if (failStep in 1..2) 21f else 18f
                    playerAnimName == "rod_walk" -> when (rodWalkStep) {
                        0 -> -14f
                        1 -> -16f
                        2 -> -12f
                        3 -> -10f
                        4 -> -12f
                        else -> -14f
                    }
                    playerAnimName == "rod_jump" -> if (rodJumpStep == 0) -18f else -6f
                    playerAnimName == "rod_idle" -> if (rodIdleStep in 1..2) -7f else -8f
                    else -> -8f
                }
                // Pivot gagang joran di PNG 48×48 berada pada piksel (10, 36), ujung joran di (44, 6).
                val handWorldX = playerX + dir * handDx
                val handWorldY = playerY + handDy + biteShake * 0.5f
                val handScreenX = ((handWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
                val handScreenY = ((handWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
                val spriteW = (48f * worldScale).roundToInt().coerceAtLeast(1)
                val spriteH = (48f * worldScale).roundToInt().coerceAtLeast(1)
                val handleLocalX = 10f * worldScale
                val handleLocalY = 36f * worldScale
                drawScope.withTransform({
                    scale(
                        scaleX = dir,
                        scaleY = 1f,
                        pivot = Offset(handScreenX, handScreenY)
                    )
                    if (tiltDeg != 0f) {
                        rotate(degrees = tiltDeg, pivot = Offset(handScreenX, handScreenY))
                    }
                }) {
                    drawImage(
                        image = rodBmp,
                        dstOffset = IntOffset(
                            (handScreenX - handleLocalX).roundToInt(),
                            (handScreenY - handleLocalY).roundToInt()
                        ),
                        dstSize = IntSize(spriteW, spriteH),
                        filterQuality = FilterQuality.None
                    )
                }
                // Kepalan jari depan menggenggam MENUTUPI gagang joran (3D grip nyata!).
                val px = maxOf(1f, worldScale.roundToInt().toFloat())
                val fx = (handScreenX - px * 1.5f).roundToInt().toFloat()
                val fy = (handScreenY - px * 1.5f).roundToInt().toFloat()
                drawScope.drawRect(nameplateOuterColor, Offset(fx - px, fy - px), Size(px * 5f, px * 4f))
                drawScope.drawRect(Color(0xFFD68E68), Offset(fx, fy), Size(px * 3f, px * 2f))
                drawScope.drawRect(Color(0xFFF3BC91), Offset(fx, fy), Size(px * 2f, px))
            }
            is WorldEquippedItem.HeldFish -> {
                val species = equippedItem.species
                val dstW = (species.worldHeldWidthPx * worldScale).roundToInt().coerceAtLeast(1)
                val dstH = (species.worldHeldHeightPx * worldScale).roundToInt().coerceAtLeast(1)
                val px = maxOf(1f, worldScale.roundToInt().toFloat())
                // Ikan yang dipegang Devil ikut menggelepar hidup berkala (wiggle & flop sesuai ukuran aslinya!).
                val flopCycle = (elapsedMs % 2_600L)
                val isFlopping = !reduceFlashing && flopCycle < 550L
                val wiggleClip = if (isFlopping) "struggle" else "swim"
                when (species.holdStyle) {
                    FishHoldStyle.ONE_HAND_SMALL -> {
                        val flopTilt = if (isFlopping) sin(elapsedMs * 0.034).toFloat() * 16f else if (!reduceFlashing) {
                            sin(elapsedMs * 0.010).toFloat() * 5f
                        } else {
                            0f
                        }
                        val handWorldX = playerX + dir * 15f
                        val handWorldY = playerY - 25f + walkBob
                        val fishWorldX = handWorldX + dir * (species.worldHeldWidthPx * 0.18f)
                        val fishWorldY = handWorldY - 1f
                        val screenX = ((fishWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
                        val screenY = ((fishWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
                        drawScaledWorldFish(
                            drawScope = drawScope,
                            species = species,
                            inventoryItems = inventoryItems,
                            animatedFish = animatedFish,
                            animClip = wiggleClip,
                            animElapsedMs = if (reduceFlashing) 0L else elapsedMs,
                            centerScreenX = screenX,
                            centerScreenY = screenY,
                            dstW = dstW,
                            dstH = dstH,
                            facingRight = facingRight,
                            pitchDeg = flopTilt
                        )
                        // Jari depan menggenggam halus ikan kecil (3D grip!)
                        val fx = ((handWorldX - cameraOriginX) * worldScale - px * 1.5f).roundToInt().toFloat()
                        val fy = ((handWorldY - cameraOriginY) * worldScale - px).roundToInt().toFloat()
                        drawScope.drawRect(nameplateOuterColor, Offset(fx - px, fy - px), Size(px * 4.5f, px * 3.5f))
                        drawScope.drawRect(Color(0xFFD68E68), Offset(fx, fy), Size(px * 2.5f, px * 1.8f))
                        drawScope.drawRect(Color(0xFFF3BC91), Offset(fx, fy), Size(px * 1.6f, px))
                    }
                    FishHoldStyle.TWO_HAND_HUG -> {
                        val flopTilt = if (isFlopping) sin(elapsedMs * 0.026).toFloat() * 10f else if (!reduceFlashing) {
                            sin(elapsedMs * 0.008).toFloat() * 3.5f
                        } else {
                            0f
                        }
                        val fishWorldX = playerX + dir * 7f
                        val fishWorldY = playerY - 26f + walkBob
                        val screenX = ((fishWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
                        val screenY = ((fishWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
                        drawScaledWorldFish(
                            drawScope = drawScope,
                            species = species,
                            inventoryItems = inventoryItems,
                            animatedFish = animatedFish,
                            animClip = wiggleClip,
                            animElapsedMs = if (reduceFlashing) 0L else elapsedMs,
                            centerScreenX = screenX,
                            centerScreenY = screenY,
                            dstW = dstW,
                            dstH = dstH,
                            facingRight = facingRight,
                            pitchDeg = flopTilt
                        )
                        // Kedua kepalan tangan memeluk bagian depan perut Tuna / Hiu untuk kedalaman 3D!
                        val frontHandX = ((playerX + dir * 13f - cameraOriginX) * worldScale - px * 1.5f).roundToInt().toFloat()
                        val frontHandY = ((playerY - 24f + walkBob - cameraOriginY) * worldScale - px).roundToInt().toFloat()
                        drawScope.drawRect(nameplateOuterColor, Offset(frontHandX - px, frontHandY - px), Size(px * 5f, px * 4f))
                        drawScope.drawRect(Color(0xFFD68E68), Offset(frontHandX, frontHandY), Size(px * 3f, px * 2f))
                        drawScope.drawRect(Color(0xFFF3BC91), Offset(frontHandX, frontHandY), Size(px * 2f, px))
                    }
                    FishHoldStyle.OVERHEAD_COLOSSAL -> {
                        val flopTilt = if (isFlopping) sin(elapsedMs * 0.022).toFloat() * 7.5f else if (!reduceFlashing) {
                            sin(elapsedMs * 0.006).toFloat() * 2.8f
                        } else {
                            0f
                        }
                        val walkBounce = if (playerAnimName == "hold_giant_walk") {
                            val step = ((playerAnimElapsedMs / 130L).toInt()) % 6
                            if (step == 1 || step == 4) -2f else 0f
                        } else {
                            walkBob * 0.8f
                        }
                        val fishWorldX = playerX + dir * 3f
                        val fishWorldY = playerY - 60f - species.worldHeldHeightPx * 0.40f + walkBounce
                        val screenX = ((fishWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
                        val screenY = ((fishWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
                        drawScaledWorldFish(
                            drawScope = drawScope,
                            species = species,
                            inventoryItems = inventoryItems,
                            animatedFish = animatedFish,
                            animClip = wiggleClip,
                            animElapsedMs = if (reduceFlashing) 0L else elapsedMs,
                            centerScreenX = screenX,
                            centerScreenY = screenY,
                            dstW = dstW,
                            dstH = dstH,
                            facingRight = facingRight,
                            pitchDeg = flopTilt
                        )
                        // Dua kepalan tangan terangkat menahan perut bawah Monster Laut raksasa di atas kepala!
                        for (hxOff in floatArrayOf(-7f, 7f)) {
                            val fx = ((playerX + hxOff - cameraOriginX) * worldScale - px * 1.5f).roundToInt().toFloat()
                            val fy = ((playerY - 61f + walkBounce - cameraOriginY) * worldScale - px).roundToInt().toFloat()
                            drawScope.drawRect(nameplateOuterColor, Offset(fx - px, fy - px), Size(px * 5f, px * 4f))
                            drawScope.drawRect(Color(0xFFD68E68), Offset(fx, fy), Size(px * 3f, px * 2f))
                            drawScope.drawRect(Color(0xFFF3BC91), Offset(fx, fy), Size(px * 2f, px))
                        }
                    }
                    FishHoldStyle.KRAKEN_ATLAS -> {
                        val fullAtlas = when (species) {
                            FishSpecies.ASPIDOCHELONE -> aspidocheloneFull
                            FishSpecies.UMIBOZU -> umibozuFull
                            FishSpecies.HYDRA -> hydraFull
                            FishSpecies.LEVIATHAN -> leviathanFull
                            else -> null
                        }
                        val bossAtlas = fullAtlas ?: when (species) {
                            FishSpecies.ASPIDOCHELONE -> aspidocheloneBoss
                            FishSpecies.UMIBOZU -> umibozuBoss
                            FishSpecies.HYDRA -> hydraBoss
                            FishSpecies.LEVIATHAN -> leviathanBoss
                            else -> krakenBoss
                        }
                        drawHeldColossalKraken(
                            drawScope = drawScope,
                            bossAtlas = bossAtlas,
                            isFullBodyDrySprite = fullAtlas != null,
                            inventoryItems = inventoryItems,
                            species = species,
                            playerX = playerX,
                            playerY = playerY,
                            playerAnimName = playerAnimName,
                            playerAnimElapsedMs = playerAnimElapsedMs,
                            cameraOriginX = cameraOriginX,
                            cameraOriginY = cameraOriginY,
                            worldScale = worldScale,
                            elapsedMs = elapsedMs,
                            reduceFlashing = reduceFlashing
                        )
                    }
                }
            }
            WorldEquippedItem.DefaultSwords -> Unit
        }
    }

    /**
     * Merender **Boss Danau Kolosal** (`Umibozu`, `Hydra`, `Leviathan`, atau `Kraken`) saat
     * diangkat/dipanggul Devil bergaya Raja Iblis di daratan dengan garis buih air dipotong bersih
     * disertai tentakel/sulur/ekor organik yang melilit kedua lengan terangkat Devil!
     */
    private fun drawHeldColossalKraken(
        drawScope: DrawScope,
        bossAtlas: LoadedCharacterAtlas?,
        isFullBodyDrySprite: Boolean = false,
        inventoryItems: LoadedInventoryItemsAtlas,
        species: FishSpecies,
        playerX: Float,
        playerY: Float,
        playerAnimName: String,
        playerAnimElapsedMs: Long,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        val tSec = if (reduceFlashing) 0f else elapsedMs / 1_000f
        val walkBounce = if (playerAnimName == "hold_kraken_walk") {
            val step = ((playerAnimElapsedMs / 135L).toInt()) % 6
            if (step == 1 || step == 4) -2.2f else 0f
        } else {
            sin((tSec * 2.2f).toDouble()).toFloat() * 1.8f
        }
        val swayDeg = if (reduceFlashing) 0f else sin((tSec * 1.9f).toDouble()).toFloat() * 3.2f
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        val croppedRatio = if (isFullBodyDrySprite) {
            1.0f
        } else {
            when (species) {
                FishSpecies.UMIBOZU -> 146f / 176f
                FishSpecies.HYDRA -> 132f / 160f
                FishSpecies.LEVIATHAN -> 116f / 144f
                else -> 124f / 144f
            }
        }
        val baseWWorld = if (isFullBodyDrySprite && bossAtlas != null) {
            maxOf(bossAtlas.atlas.frameWidth.toFloat(), species.worldHeldWidthPx)
        } else {
            species.worldHeldWidthPx
        }
        val baseHWorld = if (isFullBodyDrySprite && bossAtlas != null) {
            baseWWorld * (bossAtlas.atlas.frameHeight.toFloat() / bossAtlas.atlas.frameWidth.toFloat())
        } else {
            species.worldHeldHeightPx * croppedRatio
        }
        val holdLiftWorldY = if (isFullBodyDrySprite) {
            baseHWorld * 0.5f + 56f
        } else {
            when (species) {
                FishSpecies.UMIBOZU -> 138f
                FishSpecies.HYDRA -> 130f
                FishSpecies.LEVIATHAN -> 120f
                else -> 114f
            }
        }
        val dstW = (baseWWorld * worldScale).roundToInt().coerceAtLeast(1)
        val dstH = (baseHWorld * worldScale).roundToInt().coerceAtLeast(1)
        val centerWorldX = playerX
        val centerWorldY = playerY - holdLiftWorldY + walkBounce
        val centerScreenX = ((centerWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val centerScreenY = ((centerWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        // 1. Sprite full-body (Umibozu/Hydra/Leviathan) atau Kraken Atlas kolosal utuh di atas kepala Devil!
        if (bossAtlas != null) {
            val atlas = bossAtlas.atlas
            val clip = selectAnimation(atlas = atlas, requestedName = "idle")
                ?: selectAnimation(atlas = atlas, requestedName = "emerge")
            val frameIdx = if (clip != null) {
                SpriteAtlasParser.resolveAnimationFrame(clip, if (reduceFlashing) 0L else elapsedMs)
            } else {
                0
            }
            val col = frameIdx % atlas.columns
            val row = frameIdx / atlas.columns
            val drySrcH = ((atlas.frameHeight * croppedRatio).roundToInt()).coerceIn(1, atlas.frameHeight)
            drawScope.withTransform({
                if (swayDeg != 0f) {
                    rotate(degrees = swayDeg, pivot = Offset(centerScreenX, centerScreenY))
                }
            }) {
                drawImage(
                    image = bossAtlas.bodySheet,
                    srcOffset = IntOffset(col * atlas.frameWidth, row * atlas.frameHeight),
                    srcSize = IntSize(atlas.frameWidth, drySrcH),
                    dstOffset = IntOffset(
                        (centerScreenX - dstW * 0.5f).roundToInt(),
                        (centerScreenY - dstH * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            }
        } else {
            val srcOffset = inventoryItems.iconSrcOffset(species.itemId)
            if (srcOffset != null) {
                drawScope.drawImage(
                    image = inventoryItems.itemsSheet,
                    srcOffset = srcOffset,
                    srcSize = inventoryItems.iconSrcSize(),
                    dstOffset = IntOffset(
                        (centerScreenX - dstW * 0.5f).roundToInt(),
                        (centerScreenY - dstH * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )
            }
        }

        // Untuk sprite full-body utuh (Umibozu/Hydra/Leviathan), gambar kedua kepalan tangan Devil menahan bawahnya
        // tanpa menimpa ekor/jubah asli dengan tentakel palsu!
        if (isFullBodyDrySprite) {
            for (side in floatArrayOf(-1f, 1f)) {
                val gx = ((playerX + side * 14f - cameraOriginX) * worldScale - px * 1.5f).roundToInt().toFloat()
                val gy = ((playerY - 56f + walkBounce - cameraOriginY) * worldScale - px).roundToInt().toFloat()
                drawScope.drawRect(nameplateOuterColor, Offset(gx - px, gy - px), Size(px * 5f, px * 4f))
                drawScope.drawRect(Color(0xFFD68E68), Offset(gx, gy), Size(px * 3f, px * 2f))
                drawScope.drawRect(Color(0xFFF3BC91), Offset(gx, gy), Size(px * 2f, px))
            }
            return
        }

        // 2. Empat sulur/ekor/tentakel organik sesuai palet boss menjuntai & melilit kedua tangan Devil!
        val tentacleDark = when (species) {
            FishSpecies.UMIBOZU -> Color(0xFF0E0E1C)
            FishSpecies.HYDRA -> Color(0xFF0E222E)
            FishSpecies.LEVIATHAN -> Color(0xFF220E1E)
            else -> Color(0xFF3E1032)
        }
        val tentacleMid = when (species) {
            FishSpecies.UMIBOZU -> Color(0xFF26224C)
            FishSpecies.HYDRA -> Color(0xFF246668)
            FishSpecies.LEVIATHAN -> Color(0xFF781B30)
            else -> Color(0xFF7D1B44)
        }
        val tentacleLit = when (species) {
            FishSpecies.UMIBOZU -> Color(0xFF564E98)
            FishSpecies.HYDRA -> Color(0xFF4FB896)
            FishSpecies.LEVIATHAN -> Color(0xFFE65638)
            else -> Color(0xFFC23052)
        }
        val suckerCream = when (species) {
            FishSpecies.UMIBOZU -> Color(0xFF84FCE8)
            FishSpecies.HYDRA -> Color(0xFFEC4456)
            FishSpecies.LEVIATHAN -> Color(0xFFFFD044)
            else -> Color(0xFFFFF2CE)
        }
        val steps = 14
        for (side in floatArrayOf(-1f, 1f)) {
            val sway = sin((tSec * 3.1f + side * 1.4f).toDouble()).toFloat() * 3.5f
            // Tentakel luar menjuntai panjang melengkung keluar di kiri & kanan Devil
            val o0x = playerX + side * 42f
            val o0y = playerY - 78f + walkBounce
            val o1x = playerX + side * 56f
            val o1y = playerY - 62f + walkBounce
            val o2x = playerX + side * (62f + sway)
            val o2y = playerY - 40f + walkBounce
            val o3x = playerX + side * (48f + sway * 1.4f)
            val o3y = playerY - 26f + walkBounce

            // Tentakel dalam melilit bahu & dicengkeram kedua tangan terangkat Devil
            val p0x = playerX + side * 20f
            val p0y = playerY - 76f + walkBounce
            val p1x = playerX + side * 18f
            val p1y = playerY - 60f + walkBounce
            val p2x = playerX + side * (15f + sway * 0.45f)
            val p2y = playerY - 46f + walkBounce
            val p3x = playerX + side * (22f + sway * 0.85f)
            val p3y = playerY - 32f + walkBounce

            val curves = arrayOf(
                floatArrayOf(o0x, o0y, o1x, o1y, o2x, o2y, o3x, o3y, 6.2f),
                floatArrayOf(p0x, p0y, p1x, p1y, p2x, p2y, p3x, p3y, 7.2f)
            )
            for (c in curves) {
                for (pass in 0..1) {
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val u = 1f - t
                        val wx = u * u * u * c[0] + 3f * u * u * t * c[2] + 3f * u * t * t * c[4] + t * t * t * c[6]
                        val wy = u * u * u * c[1] + 3f * u * u * t * c[3] + 3f * u * t * t * c[5] + t * t * t * c[7]
                        val rad = (c[8] * (1f - t * 0.68f)) * worldScale
                        val sx = ((wx - cameraOriginX) * worldScale).roundToInt().toFloat()
                        val sy = ((wy - cameraOriginY) * worldScale).roundToInt().toFloat()
                        if (pass == 0) {
                            drawScope.drawOval(
                                color = nameplateOuterColor,
                                topLeft = Offset(sx - rad - px, sy - rad - px),
                                size = Size((rad + px) * 2f, (rad + px) * 2f)
                            )
                        } else {
                            drawScope.drawOval(
                                color = tentacleDark,
                                topLeft = Offset(sx - rad, sy - rad),
                                size = Size(rad * 2f, rad * 2f)
                            )
                            drawScope.drawOval(
                                color = tentacleMid,
                                topLeft = Offset(sx - rad * 0.85f, sy - rad * 0.85f),
                                size = Size(rad * 1.55f, rad * 1.50f)
                            )
                            if (i % 3 == 0) {
                                drawScope.drawOval(
                                    color = tentacleLit,
                                    topLeft = Offset(sx - rad * 0.6f, sy - rad * 0.6f),
                                    size = Size(rad * 0.85f, rad * 0.7f)
                                )
                                val sr = (rad * 0.34f).coerceAtLeast(px)
                                drawScope.drawOval(
                                    color = suckerCream,
                                    topLeft = Offset(sx - side * rad * 0.45f - sr * 0.5f, sy),
                                    size = Size(sr, sr)
                                )
                            }
                        }
                    }
                }
            }
            // Kepalan tangan Devil mencengkeram erat pangkal tentakel Kraken!
            val gx = ((playerX + side * 14f - cameraOriginX) * worldScale - px * 1.5f).roundToInt().toFloat()
            val gy = ((playerY - 55f + walkBounce - cameraOriginY) * worldScale - px).roundToInt().toFloat()
            drawScope.drawRect(nameplateOuterColor, Offset(gx - px, gy - px), Size(px * 5f, px * 4f))
            drawScope.drawRect(Color(0xFFD68E68), Offset(gx, gy), Size(px * 3f, px * 2f))
            drawScope.drawRect(Color(0xFFF3BC91), Offset(gx, gy), Size(px * 2f, px))
        }
    }

    /**
     * Menggambar pendaran cahaya surgawi **God Rod** di atas lapisan malam (`nightFactor`: `0f` siang .. `1f` malam)
     * sehingga tongkat pancing Dewa menyala terang menerangi sekitar Devil, ujung kristal, & pelampung di danau!
     * Nol alokasi objek di dalam `Canvas.onDraw` pada 60 Hz.
     */
    fun drawGodRodNightGlow(
        drawScope: DrawScope,
        equippedRodTier: FishingRodTier?,
        fishing: FishingController,
        playerX: Float,
        playerY: Float,
        facingRight: Boolean,
        playerAnimName: String,
        playerAnimElapsedMs: Long,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        nightFactor: Float,
        isHellZone: Boolean,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (equippedRodTier != FishingRodTier.GOD) return
        val dir = if (facingRight) 1f else -1f
        val fishingPhase = fishing.phase
        val isCatchCelebrating = fishing.catchCelebrateRemainingSec > 0f
        val isFailRecovering = fishing.failRecoverRemainingSec > 0f
        val fishingAnimElapsedMs = fishing.fishingAnimElapsedMs
        val isFishSurging = fishing.isFishSurging

        val castStep = ((fishingAnimElapsedMs / 92L).toInt()).coerceIn(0, 3)
        val waitStep = ((fishingAnimElapsedMs / 265L).toInt()) % 4
        val biteStep = ((fishingAnimElapsedMs / 110L).toInt()) % 4
        val fightStep = ((fishingAnimElapsedMs / 105L).toInt()) % 4
        val catchStep = ((fishingAnimElapsedMs / 165L).toInt()) % 4
        val failStep = ((fishingAnimElapsedMs / 250L).toInt()) % 4
        val rodWalkStep = ((playerAnimElapsedMs / 105L).toInt()) % 6
        val rodIdleStep = ((playerAnimElapsedMs / 260L).toInt()) % 4
        val rodJumpStep = ((playerAnimElapsedMs / 180L).toInt()).coerceIn(0, 1)

        val handDx = when {
            fishingPhase == FishingPhase.CASTING -> when (castStep) {
                0 -> 7f
                1 -> 4f
                2 -> 16f
                else -> 14f
            }
            fishingPhase == FishingPhase.WAITING -> 14f
            fishingPhase == FishingPhase.BITE -> if (biteStep == 1) 10f else if (biteStep == 3) 13f else 12f
            fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING -> when (fightStep) {
                0 -> 10f
                1 -> 7f
                2 -> 13f
                else -> 8f
            }
            isCatchCelebrating -> if (catchStep in 1..2) 13f else 14f
            isFailRecovering -> 13f
            playerAnimName == "rod_jump" -> if (rodJumpStep == 0) 11f else 12f
            else -> 12f
        }
        val handDy = when {
            fishingPhase == FishingPhase.CASTING -> when (castStep) {
                0 -> -32f
                1 -> -36f
                2 -> -28f
                else -> -24f
            }
            fishingPhase == FishingPhase.WAITING -> if (waitStep in 1..2) -23f else -24f
            fishingPhase == FishingPhase.BITE -> if (biteStep == 1) -30f else if (biteStep == 3) -26f else -28f
            fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING ->
                if (fightStep == 1 || fightStep == 3) -27f else if (fightStep == 2) -24f else -25f
            isCatchCelebrating -> if (catchStep in 1..2) -29f else -26f
            isFailRecovering -> if (failStep in 1..2) -20f else -21f
            playerAnimName == "rod_walk" -> if (rodWalkStep == 1 || rodWalkStep == 4) -25f else -24f
            playerAnimName == "rod_jump" -> if (rodJumpStep == 0) -28f else -26f
            playerAnimName == "rod_idle" -> if (rodIdleStep in 1..2) -23f else -24f
            else -> -24f
        }
        val tiltDeg = when {
            fishingPhase == FishingPhase.CASTING -> when (castStep) {
                0 -> -36f
                1 -> -62f
                2 -> 20f
                else -> 4f
            }
            fishingPhase == FishingPhase.WAITING -> if (waitStep in 1..2) 1f else 0f
            fishingPhase == FishingPhase.BITE -> when (biteStep) {
                0 -> -18f
                1 -> -26f
                2 -> -16f
                else -> -10f
            }
            fishingPhase == FishingPhase.FIGHTING || fishingPhase == FishingPhase.REELING -> when (fightStep) {
                0 -> -18f
                1 -> -32f
                2 -> 4f
                else -> -28f
            }
            isCatchCelebrating -> if (catchStep in 1..2) -20f else -8f
            isFailRecovering -> 19f
            playerAnimName == "rod_walk" -> if (rodWalkStep == 1) -16f else -12f
            playerAnimName == "rod_jump" -> if (rodJumpStep == 0) -18f else -6f
            else -> -8f
        }

        // Hitung posisi ujung kristal God Rod (lokal +34, -30 dari gagang (10,36)) & tengah batang
        val rad = Math.toRadians(tiltDeg.toDouble())
        val ca = cos(rad).toFloat()
        val sa = sin(rad).toFloat()
        val rotTipX = 34f * ca - (-30f) * sa
        val rotTipY = 34f * sa + (-30f) * ca
        val handWorldX = playerX + dir * handDx
        val handWorldY = playerY + handDy
        val tipWorldX = handWorldX + dir * rotTipX
        val tipWorldY = handWorldY + rotTipY
        val midWorldX = (handWorldX + tipWorldX) * 0.5f
        val midWorldY = (handWorldY + tipWorldY) * 0.5f

        val tipSx = ((tipWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val tipSy = ((tipWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val midSx = ((midWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val midSy = ((midWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
        val handSx = ((handWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val handSy = ((handWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        // Siang hari tetap berkilau halus (0.22), malam hari / Neraka menyala terang benderang (1.0)!
        val darkBoost = maxOf(nightFactor.coerceIn(0f, 1f), if (isHellZone) 0.72f else 0f)
        val intensity = (0.22f + darkBoost * 0.78f).coerceIn(0.22f, 1f)
        val pulse = if (reduceFlashing) 1f else (0.88f + 0.12f * sin(elapsedMs * 0.0052).toFloat())
        val a = intensity * pulse
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        // 1. Pendaran cahaya malam luas di sekitar ujung & batang God Rod (menerangi area gelap malam!)
        if (darkBoost > 0.04f) {
            drawScope.drawCircle(
                color = Color(0xFFFFD864).copy(alpha = (0.14f * darkBoost * pulse).coerceIn(0f, 0.22f)),
                radius = 68f * worldScale,
                center = Offset(tipSx, tipSy),
                blendMode = BlendMode.Plus
            )
            drawScope.drawCircle(
                color = Color(0xFFFFE58A).copy(alpha = (0.18f * darkBoost * pulse).coerceIn(0f, 0.28f)),
                radius = 40f * worldScale,
                center = Offset(midSx, midSy),
                blendMode = BlendMode.Plus
            )
        }
        drawScope.drawCircle(
            color = Color(0xFFFFCE36).copy(alpha = (0.24f * a).coerceIn(0f, 0.34f)),
            radius = 28f * worldScale,
            center = Offset(tipSx, tipSy),
            blendMode = BlendMode.Plus
        )
        drawScope.drawCircle(
            color = Color(0xFF4ADAFC).copy(alpha = (0.34f * a).coerceIn(0f, 0.45f)),
            radius = 15f * worldScale,
            center = Offset(tipSx, tipSy),
            blendMode = BlendMode.Plus
        )
        drawScope.drawCircle(
            color = Color(0xFFFFFFFF).copy(alpha = (0.48f * a).coerceIn(0f, 0.62f)),
            radius = 6.5f * worldScale,
            center = Offset(tipSx, tipSy),
            blendMode = BlendMode.Plus
        )
        // Pendaran permata surya di reel (tangan)
        drawScope.drawCircle(
            color = Color(0xFF4ADAFC).copy(alpha = (0.24f * a).coerceIn(0f, 0.34f)),
            radius = 11f * worldScale,
            center = Offset(handSx, handSy),
            blendMode = BlendMode.Plus
        )

        // 2. Kilau salib bintang 4-arah tajam bergaya pixel art di ujung kristal God Rod!
        val flareLen = (7f + 5f * darkBoost) * worldScale * pulse
        val flareThick = (1.6f * px).coerceAtLeast(2f)
        val starCol = Color(0xFFFFF8C8).copy(alpha = (0.78f * a).coerceIn(0f, 0.92f))
        drawScope.drawRect(
            color = starCol,
            topLeft = Offset(tipSx - flareLen, tipSy - flareThick * 0.5f),
            size = Size(flareLen * 2f, flareThick),
            blendMode = BlendMode.Plus
        )
        drawScope.drawRect(
            color = starCol,
            topLeft = Offset(tipSx - flareThick * 0.5f, tipSy - flareLen),
            size = Size(flareThick, flareLen * 2f),
            blendMode = BlendMode.Plus
        )

        // 3. 6 partikel bintang prismatik mengorbit lembut di sekitar tongkat saat malam!
        if (!reduceFlashing && darkBoost > 0.08f) {
            val tSec = elapsedMs * 0.0022
            for (k in 0 until 6) {
                val ang = tSec * (if (k % 2 == 0) 1.0 else -0.82) + k * 1.047
                val orbitR = (10f + (k % 3) * 7.5f) * worldScale
                val baseX = if (k < 4) tipSx else midSx
                val baseY = if (k < 4) tipSy else midSy
                val mx = (baseX + cos(ang).toFloat() * orbitR).roundToInt().toFloat()
                val my = (baseY + sin(ang).toFloat() * orbitR * 0.72f).roundToInt().toFloat()
                val mCol = when (k % 3) {
                    0 -> Color(0xFFFFE56E)
                    1 -> Color(0xFF7AF2FF)
                    else -> Color(0xFFE4B0FF)
                }.copy(alpha = (0.72f * darkBoost).coerceIn(0f, 0.85f))
                drawScope.drawRect(
                    color = mCol,
                    topLeft = Offset(mx - px * 0.5f, my - px * 0.5f),
                    size = Size(px * 1.4f, px * 1.4f),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // 4. Jika sedang memancing di malam hari, pelampung & senar God Rod juga menyala di atas danau gelap!
        if (fishing.isActive && darkBoost > 0.06f) {
            val bobSx = ((fishing.bobberX - cameraOriginX) * worldScale).roundToInt().toFloat()
            val bobSy = ((fishing.bobberY - cameraOriginY) * worldScale).roundToInt().toFloat()
            drawScope.drawCircle(
                color = Color(0xFF4ADAFC).copy(alpha = (0.28f * darkBoost * pulse).coerceIn(0f, 0.40f)),
                radius = 22f * worldScale,
                center = Offset(bobSx, bobSy),
                blendMode = BlendMode.Plus
            )
            drawScope.drawCircle(
                color = Color(0xFFFFF3A8).copy(alpha = (0.42f * darkBoost * pulse).coerceIn(0f, 0.55f)),
                radius = 9f * worldScale,
                center = Offset(bobSx, bobSy),
                blendMode = BlendMode.Plus
            )
            if (isFishSurging) {
                drawScope.drawCircle(
                    color = Color(0xFFFF78B4).copy(alpha = (0.32f * darkBoost).coerceIn(0f, 0.45f)),
                    radius = 30f * worldScale,
                    center = Offset(bobSx, bobSy),
                    blendMode = BlendMode.Plus
                )
            }
        }
    }

    /**
     * Menggambar senar pancing melengkung, pelampung merah-putih di air danau, tanda `!` saat ikan
     * menyambar (`FishingPhase.BITE`), serta ikan melompat ke tangan pemain saat `FishingPhase.REELING`.
     */
    fun drawFishingLineAndBobber(
        drawScope: DrawScope,
        fishing: FishingController,
        inventoryItems: LoadedInventoryItemsAtlas?,
        animatedFish: Map<String, LoadedCharacterAtlas> = emptyMap(),
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long,
        reduceFlashing: Boolean
    ) {
        if (!fishing.isActive) return
        val tipX = (fishing.rodTipX - cameraOriginX) * worldScale
        val tipY = (fishing.rodTipY - cameraOriginY) * worldScale
        val bobX = (fishing.bobberX - cameraOriginX) * worldScale
        val bobY = (fishing.bobberY - cameraOriginY) * worldScale
        val px = maxOf(1f, worldScale.roundToInt().toFloat())

        // Senar pancing 8 segmen sedikit kendur saat menunggu, menegang lurus saat ikan menyambar/dilawan/ditarik.
        val sag = when (fishing.phase) {
            FishingPhase.WAITING -> 10f * worldScale
            FishingPhase.CASTING -> 4f * worldScale
            FishingPhase.FIGHTING -> if (fishing.isFishSurging) 0.5f * worldScale else 1.8f * worldScale
            FishingPhase.BITE,
            FishingPhase.REELING -> 1.5f * worldScale
            FishingPhase.IDLE -> 0f
        }
        val rodTier = fishing.activeRodTier
        val lineColor = when {
            fishing.phase == FishingPhase.FIGHTING && fishing.isFishSurging -> Color(0xFFFF4242)
            fishing.phase == FishingPhase.FIGHTING && fishing.lineTension > 0.45f -> Color(0xFFFF9636)
            fishing.phase == FishingPhase.FIGHTING && fishing.isFishInZone -> Color(0xFF7BF08C)
            fishing.phase == FishingPhase.BITE -> Color(0xFFFFF394)
            else -> Color(rodTier.lineColorArgb)
        }
        val lineStroke = if (fishing.phase == FishingPhase.FIGHTING && fishing.isFishSurging) {
            maxOf(2.2f, px * 1.0f)
        } else {
            maxOf(1.5f, px * 0.7f)
        }
        val segments = 8
        var prevX = tipX
        var prevY = tipY
        for (s in 1..segments) {
            val t = s.toFloat() / segments
            val nx = tipX + (bobX - tipX) * t
            val ny = tipY + (bobY - tipY) * t + sin(t * kotlin.math.PI).toFloat() * sag
            drawScope.drawLine(
                color = lineColor,
                start = Offset(prevX, prevY),
                end = Offset(nx, ny),
                strokeWidth = lineStroke,
                alpha = 0.92f
            )
            prevX = nx
            prevY = ny
        }

        if (fishing.phase == FishingPhase.REELING) {
            val fish = fishing.reelingFish
            // Boss danau kolosal (Umibozu/Hydra/Leviathan/Kraken) dirender langsung selebar danau oleh KrakenBossRenderer!
            if (fish != null && !fish.isLakeBoss && inventoryItems != null) {
                val dstW = (fish.worldReelingWidthPx * worldScale).roundToInt().coerceAtLeast(1)
                val dstH = (fish.worldReelingHeightPx * worldScale).roundToInt().coerceAtLeast(1)
                drawScaledWorldFish(
                    drawScope = drawScope,
                    species = fish,
                    inventoryItems = inventoryItems,
                    animatedFish = animatedFish,
                    animClip = "struggle",
                    animElapsedMs = if (reduceFlashing) 0L else fishing.liveFishAnimElapsedMs,
                    centerScreenX = bobX,
                    centerScreenY = bobY,
                    dstW = dstW,
                    dstH = dstH,
                    facingRight = fishing.liveFishFacingRight,
                    pitchDeg = if (reduceFlashing) 0f else fishing.liveFishPitchDeg
                )
            }
            return
        }

        // Senar bawah air + kail + umpan cacing merah di bawah pelampung saat menunggu / disambar!
        if (fishing.phase == FishingPhase.WAITING || fishing.phase == FishingPhase.BITE) {
            val hookY = bobY + 9f * worldScale
            drawScope.drawLine(
                color = Color(0xFFAAD9F8),
                start = Offset(bobX, bobY + px * 2f),
                end = Offset(bobX, hookY),
                strokeWidth = maxOf(1f, px * 0.55f),
                alpha = 0.72f
            )
            // Umpan berkilau mungil (bait) sesuai jenis bait aktif yang dipakai pemain!
            drawScope.drawRect(
                color = Color(fishing.activeBaitType.hookColorArgb),
                topLeft = Offset(bobX - px * 1.5f, hookY - px),
                size = Size(px * 3f, px * 2f),
                alpha = 0.94f
            )
        }

        // Ikan hidup berenang mendekati umpan (`WAITING`), menerkam & menggigit umpan (`BITE`),
        // serta meronta keras di dalam air saat pertarungan tarik-ulur (`FIGHTING`)!
        val liveFish = fishing.liveFishSpecies
        if (fishing.isLiveFishVisibleInWater &&
            liveFish != null &&
            !liveFish.isLakeBoss &&
            inventoryItems != null
        ) {
            val fishSx = (fishing.liveFishX - cameraOriginX) * worldScale
            val fishSy = (fishing.liveFishY - cameraOriginY) * worldScale
            // Di dalam air saat mendekat/fight, monster kolosal di-skala proporsional agar tetap muat alami di danau.
            val inWaterScale = when {
                FishingController.isSeaMonster(liveFish) -> 0.62f
                liveFish == FishSpecies.SHARK -> 0.80f
                else -> 1.0f
            }
            val dstW = (liveFish.worldReelingWidthPx * inWaterScale * worldScale).roundToInt().coerceAtLeast(8)
            val dstH = (liveFish.worldReelingHeightPx * inWaterScale * worldScale).roundToInt().coerceAtLeast(6)
            drawScaledWorldFish(
                drawScope = drawScope,
                species = liveFish,
                inventoryItems = inventoryItems,
                animatedFish = animatedFish,
                animClip = fishing.liveFishAnimClip,
                animElapsedMs = if (reduceFlashing) 0L else fishing.liveFishAnimElapsedMs,
                centerScreenX = fishSx,
                centerScreenY = fishSy,
                dstW = dstW,
                dstH = dstH,
                facingRight = fishing.liveFishFacingRight,
                pitchDeg = if (reduceFlashing) 0f else fishing.liveFishPitchDeg,
                alpha = if (fishing.phase == FishingPhase.WAITING) 0.86f else 0.96f
            )
        }

        // Pelampung piksel bertema tier joran mengapung di air danau.
        val bw = px * 4f
        val bh = px * 5f
        val bl = (bobX - bw * 0.5f).roundToInt().toFloat()
        val bt = (bobY - bh * 0.65f).roundToInt().toFloat()
        drawScope.drawRect(nameplateOuterColor, Offset(bl - px, bt - px), Size(bw + px * 2f, bh + px * 2f))
        drawScope.drawRect(Color(rodTier.bobberTopColorArgb), Offset(bl, bt), Size(bw, bh * 0.52f))
        drawScope.drawRect(Color(rodTier.bobberBotColorArgb), Offset(bl, bt + bh * 0.52f), Size(bw, bh * 0.48f))

        // Tanda seru `!` berkedip di atas pelampung saat ikan menyambar kail!
        if (fishing.phase == FishingPhase.BITE) {
            val bounce = if (reduceFlashing) 0f else sin(elapsedMs * 0.025).toFloat() * 3f * worldScale
            val bx = (bobX - px * 5f).roundToInt().toFloat()
            val by = (bobY - 26f * worldScale + bounce).roundToInt().toFloat()
            val badgeW = px * 10f
            val badgeH = px * 13f
            drawScope.drawRect(nameplateOuterColor, Offset(bx - px, by - px), Size(badgeW + px * 2f, badgeH + px * 2f))
            drawScope.drawRect(Color(0xFFFFC82E), Offset(bx, by), Size(badgeW, badgeH))
            drawScope.drawRect(Color(0xFFE6253A), Offset(bx + px, by + px), Size(badgeW - px * 2f, badgeH - px * 2f))
            // Batang tanda seru `!` putih-emas tajam di tengah lencana.
            drawScope.drawRect(Color(0xFFFFF394), Offset(bx + px * 4f, by + px * 2f), Size(px * 2f, px * 6f))
            drawScope.drawRect(Color(0xFFFFF394), Offset(bx + px * 4f, by + px * 9.5f), Size(px * 2f, px * 2f))
        }
    }

    /**
     * Menggambar seluruh ikan hasil pancingan yang diletakkan pemain di atas meja Tempat Makan NPC
     * (`npc_dining`) agar terlihat jelas saat hewan roaming datang menyantapnya.
     */
    fun drawPlacedDiningFish(
        drawScope: DrawScope,
        diningFeast: DiningFeastController,
        inventoryItems: LoadedInventoryItemsAtlas?,
        animatedFish: Map<String, LoadedCharacterAtlas> = emptyMap(),
        diningX: Float,
        diningY: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        elapsedMs: Long = 0L,
        reduceFlashing: Boolean = false
    ) {
        if (!diningFeast.hasFish || inventoryItems == null) return
        for (slotIdx in 0 until DiningFeastController.MAX_PLACED_FISH) {
            val placed = diningFeast.fishAtSlot(slotIdx) ?: continue
            val biteRatio = (placed.bitesRemaining.toFloat() / placed.maxBites.coerceAtLeast(1).toFloat())
                .coerceIn(0.45f, 1f)
            val scaleFactor = 0.76f + 0.24f * biteRatio
            val fishWorldX = diningX + placed.offsetX
            val fishWorldY = diningY - 21f - (placed.species.worldDiningHeightPx - 18f).coerceAtLeast(0f) * 0.25f
            val sx = ((fishWorldX - cameraOriginX) * worldScale).roundToInt().toFloat()
            val sy = ((fishWorldY - cameraOriginY) * worldScale).roundToInt().toFloat()
            val dstW = (placed.species.worldDiningWidthPx * scaleFactor * worldScale).roundToInt().coerceAtLeast(1)
            val dstH = (placed.species.worldDiningHeightPx * scaleFactor * worldScale).roundToInt().coerceAtLeast(1)
            val freshWiggle = !reduceFlashing && placed.bitesRemaining == placed.maxBites
            drawScaledWorldFish(
                drawScope = drawScope,
                species = placed.species,
                inventoryItems = inventoryItems,
                animatedFish = animatedFish,
                animClip = "swim",
                animElapsedMs = if (freshWiggle) elapsedMs + slotIdx * 310L else 0L,
                centerScreenX = sx,
                centerScreenY = sy,
                dstW = dstW,
                dstH = dstH,
                facingRight = true
            )
        }
    }

    /**
     * Merender sprite ikan hidup beranimasi 12-frame (`swim`, `bite`, `struggle`) sesuai skala aslinya,
     * dengan fallback aman ke sprite HD statis / lembar ikon bila atlas animasi belum tersedia.
     */
    private fun drawScaledWorldFish(
        drawScope: DrawScope,
        species: FishSpecies,
        inventoryItems: LoadedInventoryItemsAtlas,
        animatedFish: Map<String, LoadedCharacterAtlas>,
        animClip: String,
        animElapsedMs: Long,
        centerScreenX: Float,
        centerScreenY: Float,
        dstW: Int,
        dstH: Int,
        facingRight: Boolean,
        pitchDeg: Float = 0f,
        alpha: Float = 1f
    ) {
        val dir = if (facingRight) 1f else -1f
        val loadedAnim = animatedFish[species.itemId]
        val clipSpec = loadedAnim?.atlas?.animations?.get(animClip)
            ?: loadedAnim?.atlas?.animations?.values?.firstOrNull()
        val hiResBitmap = when (species) {
            FishSpecies.MOBY_DICK -> inventoryItems.mobyDickWorldBitmap
            FishSpecies.MEGALODON -> inventoryItems.megalodonWorldBitmap
            FishSpecies.MOSASAURUS -> inventoryItems.mosasaurusWorldBitmap
            FishSpecies.SHARK -> inventoryItems.sharkWorldBitmap
            FishSpecies.TUNA -> inventoryItems.tunaWorldBitmap
            else -> null
        }
        drawScope.withTransform({
            if (pitchDeg != 0f) {
                rotate(degrees = pitchDeg, pivot = Offset(centerScreenX, centerScreenY))
            }
            if (dir < 0f) {
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(centerScreenX, centerScreenY))
            }
        }) {
            if (loadedAnim != null && clipSpec != null) {
                val frameIdx = SpriteAtlasParser.resolveAnimationFrame(clipSpec, animElapsedMs)
                val cols = loadedAnim.atlas.columns.coerceAtLeast(1)
                val col = frameIdx % cols
                val row = frameIdx / cols
                val fw = loadedAnim.atlas.frameWidth
                val fh = loadedAnim.atlas.frameHeight
                drawImage(
                    image = loadedAnim.bodySheet,
                    srcOffset = IntOffset(col * fw, row * fh),
                    srcSize = IntSize(fw, fh),
                    dstOffset = IntOffset(
                        (centerScreenX - dstW * 0.5f).roundToInt(),
                        (centerScreenY - dstH * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    filterQuality = FilterQuality.None
                )
            } else if (hiResBitmap != null) {
                drawImage(
                    image = hiResBitmap,
                    dstOffset = IntOffset(
                        (centerScreenX - dstW * 0.5f).roundToInt(),
                        (centerScreenY - dstH * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    filterQuality = FilterQuality.None
                )
            } else {
                val srcOffset = inventoryItems.iconSrcOffset(species.itemId) ?: return@withTransform
                drawImage(
                    image = inventoryItems.itemsSheet,
                    srcOffset = srcOffset,
                    srcSize = inventoryItems.iconSrcSize(),
                    dstOffset = IntOffset(
                        (centerScreenX - dstW * 0.5f).roundToInt(),
                        (centerScreenY - dstH * 0.5f).roundToInt()
                    ),
                    dstSize = IntSize(dstW, dstH),
                    alpha = alpha,
                    filterQuality = FilterQuality.None
                )
            }
        }
    }

    /**
     * Menggambar popup perayaan melayang di atas kepala Devil saat baru berhasil memancing ikan,
     * memakai [labelLayout] yang sudah diukur sebelumnya agar jalur render `60 Hz` nol alokasi.
     */
    fun drawFishCatchPopup(
        drawScope: DrawScope,
        fish: FishSpecies,
        remainingSec: Float,
        labelLayout: TextLayoutResult,
        inventoryItems: LoadedInventoryItemsAtlas?,
        worldX: Float,
        worldY: Float,
        spriteHeadHeightWorldPx: Float,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float
    ) {
        val alpha = (remainingSec / 0.45f).coerceIn(0f, 1f)
        if (alpha <= 0.02f) return

        val liftProgress = (1f - (remainingSec / FishingController.CATCH_POPUP_DURATION_SEC).coerceIn(0f, 1f))
        val anchorScreenX = ((worldX - cameraOriginX) * worldScale).roundToInt().toFloat()
        val anchorScreenY = ((worldY - cameraOriginY) * worldScale).roundToInt().toFloat()

        val iconSide = maxOf(22f, (14f * worldScale).roundToInt().toFloat())
        val textW = labelLayout.size.width.toFloat()
        val textH = labelLayout.size.height.toFloat()
        val padH = 8f
        val padV = 5f
        val gap = 6f
        val boxW = (padH * 2f + iconSide + gap + textW).roundToInt().toFloat()
        val boxH = (padV * 2f + maxOf(iconSide, textH)).roundToInt().toFloat()
        val maxLeft = (drawScope.size.width - boxW - 4f).coerceAtLeast(4f)
        val boxLeft = (anchorScreenX - boxW * 0.5f).roundToInt().toFloat().coerceIn(4f, maxLeft)
        val floatUpPx = liftProgress * 14f
        val boxTop = (anchorScreenY - spriteHeadHeightWorldPx * worldScale - boxH - 28f - floatUpPx)
            .roundToInt()
            .toFloat()
            .coerceAtLeast(4f)

        val borderCol = Color(fish.rarity.borderColorArgb)
        val fillCol = Color(fish.rarity.badgeBgArgb)
        val stroke = 2f
        drawScope.drawRect(nameplateOuterColor, Offset(boxLeft - stroke, boxTop - stroke), Size(boxW + stroke * 2f, boxH + stroke * 2f), alpha = alpha)
        drawScope.drawRect(borderCol, Offset(boxLeft, boxTop), Size(boxW, boxH), alpha = alpha)
        drawScope.drawRect(fillCol, Offset(boxLeft + stroke, boxTop + stroke), Size(boxW - stroke * 2f, boxH - stroke * 2f), alpha = alpha * 0.94f)

        val iconLeft = (boxLeft + padH).roundToInt()
        val iconTop = (boxTop + (boxH - iconSide) * 0.5f).roundToInt()
        if (inventoryItems != null) {
            val srcOffset = inventoryItems.iconSrcOffset(fish.itemId)
            if (srcOffset != null) {
                drawScope.drawImage(
                    image = inventoryItems.itemsSheet,
                    srcOffset = srcOffset,
                    srcSize = inventoryItems.iconSrcSize(),
                    dstOffset = IntOffset(iconLeft, iconTop),
                    dstSize = IntSize(iconSide.roundToInt(), iconSide.roundToInt()),
                    alpha = alpha,
                    filterQuality = FilterQuality.None
                )
            }
        }
        val textX = boxLeft + padH + iconSide + gap
        val textY = (boxTop + (boxH - textH) * 0.5f).roundToInt().toFloat()
        drawScope.drawText(
            textLayoutResult = labelLayout,
            color = Color(0xFFF7F8FC).copy(alpha = alpha),
            topLeft = Offset(textX, textY)
        )
    }

    const val ALL_WEARABLES_MASK = -1
    const val EMPTY_SLOT_HITBOX_W = 36f
    const val EMPTY_SLOT_HITBOX_H = 44f
}
