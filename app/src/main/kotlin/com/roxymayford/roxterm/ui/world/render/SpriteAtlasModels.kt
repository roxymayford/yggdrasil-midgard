package com.roxymayford.roxterm.ui.world.render

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.ui.world.tile.TileMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * Koordinat piksel 2D (`1x`) di dalam kontrak atlas sprite.
 */
@Serializable
@Immutable
data class AtlasPoint(
    val x: Int,
    val y: Int
)

/**
 * Persegi panjang sumber pada lembar sprite (`x, y, w, h` dalam piksel `1x`).
 */
@Serializable
@Immutable
data class AtlasRect(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

/**
 * Definisi satu klip animasi berbasis indeks sel grid dan durasi eksplisit per frame.
 */
@Serializable
@Immutable
data class AtlasAnimation(
    val frames: List<Int>,
    val durationsMs: List<Int> = emptyList(),
    val fps: Float = 8.0f,
    val loop: Boolean = true
)

/**
 * Spesifikasi satu lapisan *wearable* sejajar `1:1` terhadap `body_sheet.png` karakter.
 */
@Serializable
@Immutable
data class WearableSpec(
    val id: String,
    val slot: String,
    val zOrder: Int,
    val sheet: String
)

/**
 * Kontrak atlas runtime karakter (`assets/characters/<id>/<id>.json`) sesuai `ATLAS_CONTRACT.md`.
 */
@Serializable
@Immutable
data class CharacterAtlas(
    val schemaVersion: Int = 1,
    val id: String,
    val image: String = "body_sheet.png",
    val compositeImage: String? = null,
    val frameWidth: Int,
    val frameHeight: Int,
    val columns: Int,
    val anchor: AtlasPoint,
    val animations: Map<String, AtlasAnimation>,
    val wearables: List<WearableSpec> = emptyList(),
    val sheet: String? = null
)

/**
 * Entri satu jenis ubin dalam `tiles/tiles.json`.
 */
@Serializable
@Immutable
data class TileAtlasEntry(
    val index: Int? = null,
    val frames: List<Int> = emptyList(),
    val durationsMs: List<Int> = emptyList(),
    val loop: Boolean = true,
    val collision: String = "NONE",
    val alpha: Boolean = false,
    val topSurfaceY: Int = 0
) {
    /** Mengembalikan indeks sel pertama pada sheets ubin (`0` jika belum didefinisikan). */
    fun firstFrameIndex(): Int = index ?: frames.firstOrNull() ?: 0
}

/**
 * Aturan autotile 4-arah cardinal (`N=1, E=2, S=4, W=8`) dari `tiles/tiles.json`.
 */
@Serializable
@Immutable
data class AutotileRule(
    val mode: String = "cardinal_4bit",
    val bitWeights: Map<String, Int> = emptyMap(),
    val maskToIndex: Map<String, Int> = emptyMap()
)

/**
 * Entri prop dunia (`door`, `torch`, `sign`) dalam `tiles/tiles.json`.
 */
@Serializable
@Immutable
data class PropAtlasEntry(
    val frames: List<Int>,
    val durationsMs: List<Int> = emptyList(),
    val w: Int,
    val h: Int,
    val anchor: AtlasPoint,
    val interactive: Boolean = false,
    val light: Boolean = false
)

/**
 * Kontrak atlas tileset, autotile bitmask, dan prop dunia (`assets/tiles/tiles.json`).
 */
@Serializable
@Immutable
data class TilesetAtlas(
    val schemaVersion: Int = 1,
    val tileSize: Int,
    val columns: Int = 8,
    val tilesSheet: String = "realm_tiles_sheet.png",
    val propsSheet: String = "props_sheet.png",
    val tiles: Map<String, TileAtlasEntry>,
    val autotile: Map<String, AutotileRule> = emptyMap(),
    val props: Map<String, PropAtlasEntry> = emptyMap()
) {
    /**
     * Memetakan bitmask cardinal 4-bit (`0..15`) untuk grup autotile [ruleKey]
     * (`"obsidian"`, `"earth"`, atau `"cloud"`) ke indeks sel di sheet tileset.
     */
    fun resolveAutotileIndex(ruleKey: String, mask: Int, fallbackTileKey: String): Int {
        val rule = autotile[ruleKey]
        val mapped = rule?.maskToIndex?.get(mask.toString())
        if (mapped != null) return mapped
        return tiles[fallbackTileKey]?.firstFrameIndex() ?: 0
    }

    /**
     * Memetakan bitmask cardinal 4-bit (`0..15`) untuk obsidian ke indeks sel di sheet tileset.
     */
    fun resolveObsidianTileIndex(mask: Int): Int {
        val fallbackKey = if ((mask and TileMap.MASK_NORTH) == 0) {
            "obsidian_top"
        } else {
            "obsidian_brick"
        }
        return resolveAutotileIndex("obsidian", mask, fallbackKey)
    }
}

/**
 * Kecepatan gulir parallax per lapisan latar (`sky = 0.0`, `far = 0.2`, `near = 0.5`).
 */
@Serializable
@Immutable
data class ParallaxSpeeds(
    val sky: Float = 0.0f,
    val far: Float = 0.2f,
    val near: Float = 0.5f
)

/**
 * Jalur berkas gambar untuk satu zona pada `assets/backgrounds/backgrounds.json`.
 */
@Serializable
@Immutable
data class ZoneBackgroundPaths(
    val sky: String,
    val far: String,
    val near: String
)

/**
 * Kontrak metadata latar belakang parallax 3 zona (`assets/backgrounds/backgrounds.json`).
 */
@Serializable
@Immutable
data class BackgroundAtlasSpec(
    val schemaVersion: Int = 1,
    val width: Int = 640,
    val height: Int = 360,
    val transitionWidthPx: Int = 48,
    val parallaxSpeeds: ParallaxSpeeds = ParallaxSpeeds(),
    val zones: Map<String, ZoneBackgroundPaths> = emptyMap(),
    val earthSeasons: Map<String, ZoneBackgroundPaths> = emptyMap()
)

/**
 * Margin non-regang untuk panel 9-slice (`1x` piksel).
 */
@Serializable
@Immutable
data class NineSliceMargins(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * Definisi satu panel 9-slice beserta ekor opsional untuk *Speech Bubble*.
 */
@Serializable
@Immutable
data class NineSliceSpec(
    val frame: AtlasRect,
    val margins: NineSliceMargins,
    val tail: AtlasRect? = null
)

/**
 * Definisi state gambar tombol virtual (`normal`, `pressed`, dan opsional `disabled`).
 */
@Serializable
@Immutable
data class ButtonFramesSpec(
    val normal: AtlasRect,
    val pressed: AtlasRect,
    val disabled: AtlasRect? = null
)

/**
 * Kontrak atlas komponen UI 9-slice dan tombol sentuh (`assets/ui/ui.json`).
 */
@Serializable
@Immutable
data class UiAtlasSpec(
    val schemaVersion: Int = 1,
    val image: String = "ui_sheet.png",
    val nineSlices: Map<String, NineSliceSpec> = emptyMap(),
    val buttons: Map<String, ButtonFramesSpec> = emptyMap()
)

/**
 * Kontrak atlas efek partikel piksel (`assets/fx/fx.json`).
 */
@Serializable
@Immutable
data class FxAtlasSpec(
    val schemaVersion: Int = 1,
    val image: String = "fx_sheet.png",
    val frameWidth: Int = 16,
    val frameHeight: Int = 16,
    val columns: Int = 4,
    val animations: Map<String, AtlasAnimation> = emptyMap(),
    val frames: Map<String, AtlasRect> = emptyMap()
)

/**
 * Kontrak atlas ikon kotak Inventory bergaya Growtopia dan sprite joran pancing (`assets/items/inventory_items.json`).
 */
@Serializable
@Immutable
data class InventoryItemsAtlasSpec(
    val schemaVersion: Int = 1,
    val id: String = "inventory_items",
    val image: String = "items_sheet.png",
    val heldRodImage: String = "held_fishing_rod.png",
    val heldRods: Map<String, String> = emptyMap(),
    val iconSize: Int = 32,
    val columns: Int = 4,
    val icons: Map<String, Int> = emptyMap()
)

/**
 * Spesifikasi satu prop statis biome Stringstar (`assets/props/stringstar/stringstar_props.json`).
 */
@Serializable
@Immutable
data class StringstarPropSpec(
    val image: String,
    val width: Int,
    val height: Int,
    val anchorX: Int,
    val anchorY: Int
)

/**
 * Kontrak manifest seluruh prop biome Stringstar (`assets/props/stringstar/stringstar_props.json`).
 */
@Serializable
@Immutable
data class StringstarPropsManifest(
    val schemaVersion: Int = 1,
    val props: Map<String, StringstarPropSpec> = emptyMap()
)

/**
 * Parser dan validator JSON murni Kotlin (zero Android dependencies) untuk seluruh atlas runtime
 * `characters/<id>/<id>.json`, `tiles/tiles.json`, `ui/ui.json`, dan `fx/fx.json`.
 */
object SpriteAtlasParser {

    private val VALID_ID_REGEX = Regex("^[a-z0-9_]+$")

    val DefaultJson: Json = Json {
        ignoreUnknownKeys = true
    }

    /**
     * Mem-parse dan memvalidasi JSON atlas karakter menjadi [CharacterAtlas] dengan daftar wearable terurut `zOrder`.
     */
    fun parseCharacterAtlas(
        rawJson: String,
        expectedId: String? = null
    ): CharacterAtlas {
        val parsed = try {
            DefaultJson.decodeFromString(CharacterAtlas.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON atlas karakter tidak valid", ex)
        }

        require(parsed.id.isNotBlank() && VALID_ID_REGEX.matches(parsed.id)) {
            "ID karakter tidak valid: '${parsed.id}'"
        }
        if (expectedId != null) {
            require(parsed.id == expectedId) {
                "ID karakter '${parsed.id}' tidak cocok dengan '$expectedId'"
            }
        }
        require(parsed.frameWidth > 0 && parsed.frameHeight > 0) {
            "Dimensi frame tidak valid: ${parsed.frameWidth}x${parsed.frameHeight}"
        }
        require(parsed.columns > 0) {
            "Jumlah kolom sheet harus > 0, diterima ${parsed.columns}"
        }
        require(
            parsed.anchor.x in 0..parsed.frameWidth &&
                parsed.anchor.y in 0..parsed.frameHeight
        ) {
            "Anchor (${parsed.anchor.x}, ${parsed.anchor.y}) di luar frame ${parsed.frameWidth}x${parsed.frameHeight}"
        }
        val effectiveImage = if (parsed.image == "body_sheet.png" && !parsed.sheet.isNullOrBlank()) {
            parsed.sheet
        } else {
            parsed.image
        }
        requireSafeRelativeFile(effectiveImage, "image")
        parsed.compositeImage?.let { requireSafeRelativeFile(it, "compositeImage") }
        require(parsed.animations.isNotEmpty()) { "Daftar animasi karakter tidak boleh kosong" }

        for ((animName, anim) in parsed.animations) {
            require(animName.isNotBlank()) { "Nama animasi tidak boleh kosong" }
            validateAnimation(animName, anim)
        }

        val seenWearableIds = HashSet<String>(parsed.wearables.size)
        for (wearable in parsed.wearables) {
            require(wearable.id.isNotBlank()) { "ID wearable tidak boleh kosong" }
            require(seenWearableIds.add(wearable.id)) { "ID wearable duplikat: '${wearable.id}'" }
            require(wearable.slot.isNotBlank()) { "Slot wearable '${wearable.id}' tidak boleh kosong" }
            requireSafeRelativeFile(wearable.sheet, "wearable '${wearable.id}'")
        }

        return parsed.copy(
            image = effectiveImage,
            wearables = parsed.wearables.sortedBy { it.zOrder }
        )
    }

    /**
     * Mem-parse dan memvalidasi JSON tileset dunia menjadi [TilesetAtlas].
     */
    fun parseTilesetAtlas(rawJson: String): TilesetAtlas {
        val parsed = try {
            DefaultJson.decodeFromString(TilesetAtlas.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON tileset tidak valid", ex)
        }

        require(parsed.tileSize > 0) { "tileSize harus > 0, diterima ${parsed.tileSize}" }
        require(parsed.columns > 0) { "columns tileset harus > 0, diterima ${parsed.columns}" }
        requireSafeRelativeFile(parsed.tilesSheet, "tilesSheet")
        requireSafeRelativeFile(parsed.propsSheet, "propsSheet")
        require(parsed.tiles.isNotEmpty()) { "Daftar ubin tileset tidak boleh kosong" }

        for ((name, tile) in parsed.tiles) {
            require(name.isNotBlank()) { "Nama ubin tidak boleh kosong" }
            tile.index?.let { idx ->
                require(idx >= 0) { "Indeks ubin '$name' tidak boleh negatif: $idx" }
            }
            for (frameIdx in tile.frames) {
                require(frameIdx >= 0) { "Frame ubin '$name' tidak boleh negatif: $frameIdx" }
            }
            for (dur in tile.durationsMs) {
                require(dur > 0) { "Durasi animasi ubin '$name' harus > 0, diterima $dur" }
            }
        }

        for ((ruleName, rule) in parsed.autotile) {
            require(ruleName.isNotBlank()) { "Nama aturan autotile tidak boleh kosong" }
            for ((maskKey, tileIdx) in rule.maskToIndex) {
                val parsedMask = maskKey.toIntOrNull()
                require(parsedMask != null && parsedMask in 0..15) {
                    "Kunci mask autotile '$maskKey' tidak valid pada '$ruleName'"
                }
                require(tileIdx >= 0) { "Indeks autotile negatif pada '$ruleName': $tileIdx" }
            }
        }

        for ((propName, prop) in parsed.props) {
            require(propName.isNotBlank()) { "Nama prop tidak boleh kosong" }
            require(prop.frames.isNotEmpty()) { "Prop '$propName' wajib memiliki minimal 1 frame" }
            require(prop.w > 0 && prop.h > 0) { "Dimensi prop '$propName' tidak valid: ${prop.w}x${prop.h}" }
            require(prop.anchor.x in 0..prop.w && prop.anchor.y in 0..prop.h) {
                "Anchor prop '$propName' di luar batas ${prop.w}x${prop.h}"
            }
            for (frameIdx in prop.frames) {
                require(frameIdx >= 0) { "Frame prop '$propName' negatif: $frameIdx" }
            }
            for (dur in prop.durationsMs) {
                require(dur > 0) { "Durasi prop '$propName' harus > 0, diterima $dur" }
            }
        }

        return parsed
    }

    /**
     * Mem-parse dan memvalidasi JSON komponen UI 9-slice & tombol menjadi [UiAtlasSpec].
     */
    fun parseUiAtlas(rawJson: String): UiAtlasSpec {
        val parsed = try {
            DefaultJson.decodeFromString(UiAtlasSpec.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON UI atlas tidak valid", ex)
        }

        requireSafeRelativeFile(parsed.image, "ui.image")
        for ((name, slice) in parsed.nineSlices) {
            validateRect("nineSlices.$name.frame", slice.frame)
            require(
                slice.margins.left >= 0 &&
                    slice.margins.top >= 0 &&
                    slice.margins.right >= 0 &&
                    slice.margins.bottom >= 0
            ) {
                "Margin 9-slice '$name' tidak boleh negatif"
            }
            require(
                slice.margins.left + slice.margins.right < slice.frame.w &&
                    slice.margins.top + slice.margins.bottom < slice.frame.h
            ) {
                "Margin 9-slice '$name' melebihi ukuran frame ${slice.frame.w}x${slice.frame.h}"
            }
            slice.tail?.let { validateRect("nineSlices.$name.tail", it) }
        }
        for ((name, btn) in parsed.buttons) {
            validateRect("buttons.$name.normal", btn.normal)
            validateRect("buttons.$name.pressed", btn.pressed)
            btn.disabled?.let { validateRect("buttons.$name.disabled", it) }
        }
        return parsed
    }

    /**
     * Mem-parse dan memvalidasi JSON efek partikel menjadi [FxAtlasSpec].
     */
    fun parseFxAtlas(rawJson: String): FxAtlasSpec {
        val parsed = try {
            DefaultJson.decodeFromString(FxAtlasSpec.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON FX atlas tidak valid", ex)
        }

        requireSafeRelativeFile(parsed.image, "fx.image")
        require(parsed.frameWidth > 0 && parsed.frameHeight > 0) {
            "Dimensi FX frame tidak valid: ${parsed.frameWidth}x${parsed.frameHeight}"
        }
        require(parsed.columns > 0) { "columns FX harus > 0, diterima ${parsed.columns}" }
        for ((name, rect) in parsed.frames) {
            validateRect("fx.frames.$name", rect)
        }
        for ((animName, anim) in parsed.animations) {
            validateAnimation("fx.$animName", anim)
        }
        return parsed
    }

    /**
     * Mem-parse dan memvalidasi JSON atlas ikon item Inventory & pancing (`assets/items/inventory_items.json`).
     */
    fun parseInventoryItemsAtlas(rawJson: String): InventoryItemsAtlasSpec {
        val parsed = try {
            DefaultJson.decodeFromString(InventoryItemsAtlasSpec.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON inventory items atlas tidak valid", ex)
        }

        require(parsed.id.isNotBlank() && VALID_ID_REGEX.matches(parsed.id)) {
            "ID inventory items atlas tidak valid: '${parsed.id}'"
        }
        requireSafeRelativeFile(parsed.image, "items.image")
        requireSafeRelativeFile(parsed.heldRodImage, "items.heldRodImage")
        require(parsed.iconSize > 0) { "iconSize harus > 0, diterima ${parsed.iconSize}" }
        require(parsed.columns > 0) { "columns inventory items harus > 0, diterima ${parsed.columns}" }
        require(parsed.icons.isNotEmpty()) { "Daftar ikon inventory items tidak boleh kosong" }
        for ((itemId, idx) in parsed.icons) {
            require(itemId.isNotBlank() && VALID_ID_REGEX.matches(itemId)) {
                "ID ikon item tidak valid: '$itemId'"
            }
            require(idx >= 0) { "Indeks ikon '$itemId' tidak boleh negatif: $idx" }
        }
        return parsed
    }

    /**
     * Mem-parse dan memvalidasi JSON latar belakang parallax 3 zona menjadi [BackgroundAtlasSpec].
     */
    fun parseBackgroundAtlas(rawJson: String): BackgroundAtlasSpec {
        val parsed = try {
            DefaultJson.decodeFromString(BackgroundAtlasSpec.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON background atlas tidak valid", ex)
        }

        require(parsed.width > 0 && parsed.height > 0) {
            "Dimensi background tidak valid: ${parsed.width}x${parsed.height}"
        }
        require(parsed.transitionWidthPx >= 0) {
            "transitionWidthPx tidak boleh negatif: ${parsed.transitionWidthPx}"
        }
        for ((zoneKey, paths) in parsed.zones) {
            require(zoneKey.isNotBlank()) { "Nama zona background tidak boleh kosong" }
            requireSafeRelativeFile(paths.sky, "backgrounds.$zoneKey.sky")
            requireSafeRelativeFile(paths.far, "backgrounds.$zoneKey.far")
            requireSafeRelativeFile(paths.near, "backgrounds.$zoneKey.near")
        }
        for ((seasonKey, paths) in parsed.earthSeasons) {
            require(seasonKey.isNotBlank()) { "Nama musim background tidak boleh kosong" }
            requireSafeRelativeFile(paths.sky, "backgrounds.earthSeasons.$seasonKey.sky")
            requireSafeRelativeFile(paths.far, "backgrounds.earthSeasons.$seasonKey.far")
            requireSafeRelativeFile(paths.near, "backgrounds.earthSeasons.$seasonKey.near")
        }
        return parsed
    }

    /**
     * Mem-parse dan memvalidasi JSON manifest prop biome Stringstar (`assets/props/stringstar/stringstar_props.json`).
     */
    fun parseStringstarPropsManifest(rawJson: String): StringstarPropsManifest {
        val parsed = try {
            DefaultJson.decodeFromString(StringstarPropsManifest.serializer(), rawJson)
        } catch (ex: SerializationException) {
            throw IllegalArgumentException("Format JSON stringstar props manifest tidak valid", ex)
        }
        for ((propId, spec) in parsed.props) {
            require(propId.isNotBlank()) { "ID prop Stringstar tidak boleh kosong" }
            requireSafeRelativeFile(spec.image, "stringstarProps.$propId.image")
            require(spec.width > 0 && spec.height > 0) {
                "Dimensi prop Stringstar '$propId' tidak valid: ${spec.width}x${spec.height}"
            }
            require(spec.anchorX in 0..spec.width && spec.anchorY in 0..spec.height) {
                "Anchor prop Stringstar '$propId' (${spec.anchorX}, ${spec.anchorY}) di luar ${spec.width}x${spec.height}"
            }
        }
        return parsed
    }

    /**
     * Memilih indeks frame aktif dalam klip [animation] pada waktu [elapsedMs] tanpa alokasi memori.
     */
    fun resolveAnimationFrame(animation: AtlasAnimation, elapsedMs: Long): Int {
        val frames = animation.frames
        if (frames.isEmpty()) return 0
        if (frames.size == 1) return frames[0]

        val durations = animation.durationsMs
        val fallbackMs = (1000f / animation.fps.coerceAtLeast(1f)).roundToInt().coerceAtLeast(16)
        var totalDurationMs = 0L
        for (i in frames.indices) {
            val dur = if (i < durations.size && durations[i] > 0) durations[i] else fallbackMs
            totalDurationMs += dur.toLong()
        }
        if (totalDurationMs <= 0L) return frames[0]

        val clampedElapsed = elapsedMs.coerceAtLeast(0L)
        val localTimeMs = if (animation.loop) {
            clampedElapsed % totalDurationMs
        } else {
            if (clampedElapsed >= totalDurationMs) return frames[frames.lastIndex]
            clampedElapsed
        }

        var cursor = 0L
        for (i in frames.indices) {
            val dur = if (i < durations.size && durations[i] > 0) durations[i] else fallbackMs
            cursor += dur.toLong()
            if (localTimeMs < cursor) {
                return frames[i]
            }
        }
        return frames[frames.lastIndex]
    }

    private fun validateAnimation(name: String, anim: AtlasAnimation) {
        require(anim.frames.isNotEmpty()) { "Animasi '$name' tidak boleh kosong" }
        for (idx in anim.frames) {
            require(idx >= 0) { "Indeks frame animasi '$name' tidak boleh negatif: $idx" }
        }
        for (dur in anim.durationsMs) {
            require(dur > 0) { "Durasi frame animasi '$name' harus > 0, diterima $dur" }
        }
    }

    private fun validateRect(label: String, rect: AtlasRect) {
        require(rect.x >= 0 && rect.y >= 0 && rect.w > 0 && rect.h > 0) {
            "Persegi panjang tidak valid pada $label: (${rect.x}, ${rect.y}, ${rect.w}x${rect.h})"
        }
    }

    private fun requireSafeRelativeFile(fileName: String, label: String) {
        require(fileName.isNotBlank() && !fileName.contains("..") && !fileName.startsWith("/")) {
            "Path file tidak aman pada $label: '$fileName'"
        }
    }
}
