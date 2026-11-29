package com.roxymayford.roxterm.ui.world.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.CharacterSkin
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Bundel bitmap karakter siap-render (`body_sheet` + daftar `wearables` terpisah menurut `zOrder`)
 * yang dimuat satu kali pada `Dispatchers.IO` untuk jalur gambar `60 Hz` bebas alokasi.
 */
@Immutable
data class LoadedCharacterAtlas(
    val atlas: CharacterAtlas,
    val bodySheet: ImageBitmap,
    val backWearables: List<LoadedWearableSheet>,
    val frontWearables: List<LoadedWearableSheet>,
    val iconBitmap: ImageBitmap?
) {
    /** Mengembalikan seluruh wearable (belakang lalu depan) dalam urutan zOrder menaik. */
    val allWearables: List<LoadedWearableSheet>
        get() = backWearables + frontWearables
}

/**
 * Satu lembar wearable terurai bersama spesifikasi `zOrder` dan `slot`-nya.
 */
@Immutable
data class LoadedWearableSheet(
    val spec: WearableSpec,
    val sheet: ImageBitmap
)

/**
 * Bundel tileset dan prop dunia *Hell Kingdom* yang telah dimuat dari `assets/tiles/`.
 */
@Immutable
data class LoadedTilesetAtlas(
    val spec: TilesetAtlas,
    val tilesSheet: ImageBitmap,
    val propsSheet: ImageBitmap
)

/**
 * Bundel UI 9-slice & tombol virtual yang dimuat dari `assets/ui/`.
 */
@Immutable
data class LoadedUiAtlas(
    val spec: UiAtlasSpec,
    val sheetBitmap: ImageBitmap
)

/**
 * Bundel FX partikel yang dimuat dari `assets/fx/`.
 */
@Immutable
data class LoadedFxAtlas(
    val spec: FxAtlasSpec,
    val sheetBitmap: ImageBitmap
)

/**
 * Bundel 3 lapisan latar parallax (`sky`, `far`, `near`) untuk satu zona alam.
 */
@Immutable
data class LoadedZoneBackground(
    val sky: ImageBitmap,
    val far: ImageBitmap,
    val near: ImageBitmap
)

/**
 * Bundel lengkap latar parallax 3 zona beserta masker transisi Bayer 8×8 siap-render.
 */
@Immutable
data class LoadedBackgroundAtlas(
    val spec: BackgroundAtlasSpec,
    val hell: LoadedZoneBackground,
    val earth: LoadedZoneBackground,
    val heaven: LoadedZoneBackground,
    val ditherSeamMask: ImageBitmap
)

/**
 * Kumpulan lengkap aset sprite dunia *Seven Sins Realm* (karakter, tileset, UI, FX, dan parallax).
 */
@Immutable
data class WorldSpriteBundle(
    val characters: Map<String, LoadedCharacterAtlas>,
    val tileset: LoadedTilesetAtlas?,
    val ui: LoadedUiAtlas?,
    val fx: LoadedFxAtlas?,
    val characterIcons: Map<CharacterSkin, ImageBitmap>,
    val backgrounds: LoadedBackgroundAtlas? = null,
    val yggdrasil: LoadedCharacterAtlas? = null
) {
    /** Mengembalikan atlas karakter Butler kerajaan untuk papan To-Do & reminder. */
    val butlerAtlas: LoadedCharacterAtlas?
        get() = characters["butler_npc"]

    /** Mengembalikan atlas prop Pohon Yggdrasil (`64×96`) untuk visualisasi branch Git. */
    val yggdrasilAtlas: LoadedCharacterAtlas?
        get() = yggdrasil

    /** Mengembalikan atlas karakter yang sesuai dengan [skin], atau fallback `devil`. */
    fun characterForSkin(skin: CharacterSkin): LoadedCharacterAtlas? = when (skin) {
        CharacterSkin.DEVIL -> characters["devil"]
        CharacterSkin.ENGINEER -> characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.CYBORG -> characters["greed_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.COMMANDER -> characters["commander_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
    }
}

/**
 * Pemuat atlas sprite runtime (`characters`, `tiles`, `ui`, `fx`) menggunakan `BitmapFactory`
 * pada `Dispatchers.IO` dengan fallback *greybox* aman apabila aset belum tersedia di APK.
 */
class SpriteAtlasLoader(
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {
    /**
     * Memuat seluruh bundel sprite dunia *Hell Kingdom* secara asinkron di `Dispatchers.IO`.
     */
    suspend fun loadWorldBundle(context: Context): WorldSpriteBundle = withContext(dispatchers.io) {
        val appContext = context.applicationContext
        val devil = loadCharacterInternal(appContext, "devil")
        val sloth = loadCharacterInternal(appContext, "sloth_bot")
        val greed = loadCharacterInternal(appContext, "greed_bot")
        val commander = loadCharacterOrFallback(appContext, "commander_bot", sloth)
        val butler = loadCharacterOrFallback(appContext, "butler_npc", commander)

        val characters = linkedMapOf(
            "devil" to devil,
            "sloth_bot" to sloth,
            "greed_bot" to greed,
            "commander_bot" to commander,
            "butler_npc" to butler
        )

        val icons = linkedMapOf<CharacterSkin, ImageBitmap>()
        devil.iconBitmap?.let { icons[CharacterSkin.DEVIL] = it }
        sloth.iconBitmap?.let { icons[CharacterSkin.ENGINEER] = it }
        greed.iconBitmap?.let { icons[CharacterSkin.CYBORG] = it }
        (commander.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.COMMANDER] = it }

        WorldSpriteBundle(
            characters = characters,
            tileset = loadTilesetInternal(appContext),
            ui = loadUiInternal(appContext),
            fx = loadFxInternal(appContext),
            characterIcons = icons,
            backgrounds = loadBackgroundsInternal(appContext),
            yggdrasil = loadPropAtlasInternal(appContext, "yggdrasil")
        )
    }

    private fun loadPropAtlasInternal(context: Context, propId: String): LoadedCharacterAtlas? {
        val jsonPath = "props/$propId/$propId.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val atlas = SpriteAtlasParser.parseCharacterAtlas(rawJson, expectedId = propId)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val sheet = decodeBitmapOrNull(context, "props/$propId/${atlas.image}", options)?.asImageBitmap()
                ?: return null
            val icon = decodeBitmapOrNull(context, "props/$propId/icon.png", options)?.asImageBitmap()
            LoadedCharacterAtlas(
                atlas = atlas,
                bodySheet = sheet,
                backWearables = emptyList(),
                frontWearables = emptyList(),
                iconBitmap = icon
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    /**
     * Memuat satu karakter (`devil`, `sloth_bot`, `greed_bot`, `commander_bot`, atau `butler_npc`)
     * secara asinkron di `Dispatchers.IO` untuk `SpriteSandboxScreen` atau pemuatan bertarget.
     */
    suspend fun loadCharacter(
        context: Context,
        characterId: String
    ): LoadedCharacterAtlas = withContext(dispatchers.io) {
        val appContext = context.applicationContext
        if (characterId == "commander_bot") {
            val sloth = loadCharacterInternal(appContext, "sloth_bot")
            loadCharacterOrFallback(appContext, "commander_bot", sloth)
        } else {
            loadCharacterInternal(appContext, characterId)
        }
    }

    private fun loadCharacterOrFallback(
        context: Context,
        characterId: String,
        fallbackBase: LoadedCharacterAtlas
    ): LoadedCharacterAtlas {
        val jsonPath = "characters/$characterId/$characterId.json"
        return if (assetExists(context, jsonPath)) {
            loadCharacterInternal(context, characterId)
        } else {
            fallbackBase.copy(atlas = fallbackBase.atlas.copy(id = characterId))
        }
    }

    private fun loadCharacterInternal(context: Context, characterId: String): LoadedCharacterAtlas {
        val jsonPath = "characters/$characterId/$characterId.json"
        val atlas = try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            SpriteAtlasParser.parseCharacterAtlas(rawJson, expectedId = characterId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Atlas $jsonPath belum tersedia atau gagal diurai; memakai fallback greybox: ${ex.message}")
            return buildGreyboxCharacter(characterId)
        }

        val options = BitmapFactory.Options().apply { inScaled = false }
        val bodyPath = "characters/$characterId/${atlas.image}"
        val bodySheet = decodeBitmapOrNull(context, bodyPath, options)?.asImageBitmap()
            ?: createGreyboxCharacterBitmap(characterId, atlas.frameWidth, atlas.frameHeight, atlas.columns).asImageBitmap()

        val backWearables = ArrayList<LoadedWearableSheet>(atlas.wearables.size)
        val frontWearables = ArrayList<LoadedWearableSheet>(atlas.wearables.size)
        for (i in atlas.wearables.indices) {
            val spec = atlas.wearables[i]
            val wearablePath = "characters/$characterId/${spec.sheet}"
            val wearableBmp = decodeBitmapOrNull(context, wearablePath, options)?.asImageBitmap()
            if (wearableBmp != null) {
                val entry = LoadedWearableSheet(spec = spec, sheet = wearableBmp)
                if (spec.zOrder < 0) {
                    backWearables.add(entry)
                } else {
                    frontWearables.add(entry)
                }
            } else {
                SafeLogger.w(TAG, "Wearable $wearablePath tidak ditemukan; dilewati.")
            }
        }

        val icon = composeIconBitmap(atlas, bodySheet, backWearables, frontWearables)
        return LoadedCharacterAtlas(
            atlas = atlas,
            bodySheet = bodySheet,
            backWearables = backWearables,
            frontWearables = frontWearables,
            iconBitmap = icon
        )
    }

    private fun loadTilesetInternal(context: Context): LoadedTilesetAtlas? {
        val jsonPath = "tiles/tiles.json"
        if (!assetExists(context, jsonPath)) {
            SafeLogger.w(TAG, "Atlas $jsonPath belum tersedia; TileMapRenderer memakai fallback prosedural.")
            return null
        }
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val spec = SpriteAtlasParser.parseTilesetAtlas(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val tilesBmp = decodeBitmapOrNull(context, "tiles/${spec.tilesSheet}", options)?.asImageBitmap()
            val propsBmp = decodeBitmapOrNull(context, "tiles/${spec.propsSheet}", options)?.asImageBitmap()
            if (tilesBmp == null) {
                SafeLogger.w(TAG, "Sheet tiles/${spec.tilesSheet} gagal didekode; memakai fallback prosedural.")
                null
            } else {
                val safePropsBmp = propsBmp ?: createGreyboxPropsBitmap().asImageBitmap()
                LoadedTilesetAtlas(spec = spec, tilesSheet = tilesBmp, propsSheet = safePropsBmp)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat tiles/tiles.json: ${ex.message}")
            null
        }
    }

    private fun loadUiInternal(context: Context): LoadedUiAtlas? {
        val jsonPath = "ui/ui.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val spec = SpriteAtlasParser.parseUiAtlas(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val sheetBmp = decodeBitmapOrNull(context, "ui/${spec.image}", options)?.asImageBitmap()
            if (sheetBmp == null) null else LoadedUiAtlas(spec = spec, sheetBitmap = sheetBmp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat ui/ui.json: ${ex.message}")
            null
        }
    }

    private fun loadFxInternal(context: Context): LoadedFxAtlas? {
        val jsonPath = "fx/fx.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val spec = SpriteAtlasParser.parseFxAtlas(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val sheetBmp = decodeBitmapOrNull(context, "fx/${spec.image}", options)?.asImageBitmap()
            if (sheetBmp == null) null else LoadedFxAtlas(spec = spec, sheetBitmap = sheetBmp)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat fx/fx.json: ${ex.message}")
            null
        }
    }

    private fun loadBackgroundsInternal(context: Context): LoadedBackgroundAtlas? {
        val jsonPath = "backgrounds/backgrounds.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val spec = SpriteAtlasParser.parseBackgroundAtlas(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }

            fun loadZone(key: String): LoadedZoneBackground? {
                val entry = spec.zones[key] ?: return null
                val sky = decodeBitmapOrNull(context, "backgrounds/${entry.sky}", options)?.asImageBitmap() ?: return null
                val far = decodeBitmapOrNull(context, "backgrounds/${entry.far}", options)?.asImageBitmap() ?: return null
                val near = decodeBitmapOrNull(context, "backgrounds/${entry.near}", options)?.asImageBitmap() ?: return null
                return LoadedZoneBackground(sky = sky, far = far, near = near)
            }

            val hell = loadZone("hell") ?: return null
            val earth = loadZone("earth") ?: return null
            val heaven = loadZone("heaven") ?: return null
            val maskW = spec.transitionWidthPx.coerceAtLeast(16)
            val ditherMask = buildBayerSeamMaskBitmap(width = maskW, height = spec.height).asImageBitmap()
            LoadedBackgroundAtlas(
                spec = spec,
                hell = hell,
                earth = earth,
                heaven = heaven,
                ditherSeamMask = ditherMask
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat backgrounds/backgrounds.json: ${ex.message}")
            null
        }
    }

    private fun buildBayerSeamMaskBitmap(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        val bayer4x4 = intArrayOf(
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5
        )
        val halfSpan = width * 0.5f
        for (y in 0 until height) {
            val waveShift = (kotlin.math.sin(y * 0.045) * 4.5 + kotlin.math.cos(y * 0.11) * 2.5).toFloat()
            val rowOffset = y * width
            val y4 = y and 3
            val ySub = (y shr 2) and 1
            for (x in 0 until width) {
                val x4 = x and 3
                val xSub = (x shr 2) and 1
                val quad = when {
                    ySub == 0 && xSub == 0 -> 0
                    ySub == 0 && xSub == 1 -> 2
                    ySub == 1 && xSub == 0 -> 3
                    else -> 1
                }
                val threshold = (4 * bayer4x4[y4 * 4 + x4] + quad + 0.5f) / 64f
                val t = ((x + 0.5f - (halfSpan + waveShift)) / (width * 0.72f) + 0.5f).coerceIn(0f, 1f)
                pixels[rowOffset + x] = if (t > threshold) 0xFFFFFFFF.toInt() else 0x00000000
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun assetExists(context: Context, assetPath: String): Boolean {
        return try {
            context.assets.open(assetPath).close()
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun decodeBitmapOrNull(
        context: Context,
        assetPath: String,
        options: BitmapFactory.Options
    ): Bitmap? {
        return try {
            context.assets.open(assetPath).use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun composeIconBitmap(
        atlas: CharacterAtlas,
        bodySheet: ImageBitmap,
        backWearables: List<LoadedWearableSheet>,
        frontWearables: List<LoadedWearableSheet>
    ): ImageBitmap? {
        val w = atlas.frameWidth
        val h = atlas.frameHeight
        if (w <= 0 || h <= 0) return null
        val idleFrame = atlas.animations["idle"]?.frames?.firstOrNull() ?: 0
        val col = idleFrame % atlas.columns
        val row = idleFrame / atlas.columns
        val srcRect = Rect(col * w, row * h, (col + 1) * w, (row + 1) * h)
        val dstRect = Rect(0, 0, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            isFilterBitmap = false
            isAntiAlias = false
        }
        for (i in backWearables.indices) {
            canvas.drawBitmap(backWearables[i].sheet.asAndroidBitmap(), srcRect, dstRect, paint)
        }
        canvas.drawBitmap(bodySheet.asAndroidBitmap(), srcRect, dstRect, paint)
        for (i in frontWearables.indices) {
            canvas.drawBitmap(frontWearables[i].sheet.asAndroidBitmap(), srcRect, dstRect, paint)
        }
        return out.asImageBitmap()
    }

    private fun buildGreyboxCharacter(characterId: String): LoadedCharacterAtlas {
        val atlas = CharacterAtlas(
            schemaVersion = 1,
            id = characterId,
            image = "body_sheet.png",
            frameWidth = 48,
            frameHeight = 48,
            columns = 1,
            anchor = AtlasPoint(24, 46),
            animations = mapOf(
                "idle" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(220), fps = 4.5f, loop = true),
                "walk" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(120), fps = 8.0f, loop = true),
                "jump_up" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(120), fps = 8.0f, loop = false),
                "fall" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(120), fps = 8.0f, loop = true),
                "land" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(90), fps = 10.0f, loop = false),
                "action" to AtlasAnimation(frames = listOf(0), durationsMs = listOf(110), fps = 9.0f, loop = false)
            ),
            wearables = emptyList()
        )
        val body = createGreyboxCharacterBitmap(characterId, 48, 48, 1).asImageBitmap()
        return LoadedCharacterAtlas(
            atlas = atlas,
            bodySheet = body,
            backWearables = emptyList(),
            frontWearables = emptyList(),
            iconBitmap = body
        )
    }

    private fun createGreyboxCharacterBitmap(
        characterId: String,
        frameW: Int,
        frameH: Int,
        columns: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(frameW * columns, frameH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val outline = Paint().apply { color = 0xFF120D18.toInt() }
        val fillColor = when (characterId) {
            "devil" -> 0xFFE6253A.toInt()
            "sloth_bot" -> 0xFF52999B.toInt()
            "greed_bot" -> 0xFFFFC82E.toInt()
            else -> 0xFF8F5CE6.toInt()
        }
        val fill = Paint().apply { color = fillColor }
        val highlight = Paint().apply { color = 0xFFF7F8FC.toInt() }

        for (c in 0 until columns) {
            val ox = c * frameW
            canvas.drawRect((ox + 14).toFloat(), 10f, (ox + 34).toFloat(), 46f, outline)
            canvas.drawRect((ox + 16).toFloat(), 12f, (ox + 32).toFloat(), 44f, fill)
            canvas.drawRect((ox + 18).toFloat(), 18f, (ox + 22).toFloat(), 22f, highlight)
            canvas.drawRect((ox + 26).toFloat(), 18f, (ox + 30).toFloat(), 22f, highlight)
        }
        return bmp
    }

    private fun createGreyboxPropsBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val border = Paint().apply { color = 0xFF120D18.toInt() }
        val arch = Paint().apply { color = 0xFF5E3696.toInt() }
        val trim = Paint().apply { color = 0xFFFFC82E.toInt() }
        canvas.drawRect(4f, 4f, 28f, 48f, border)
        canvas.drawRect(6f, 6f, 26f, 46f, arch)
        canvas.drawRect(8f, 8f, 24f, 10f, trim)
        return bmp
    }

    companion object {
        private const val TAG = "SpriteAtlasLoader"
    }
}
