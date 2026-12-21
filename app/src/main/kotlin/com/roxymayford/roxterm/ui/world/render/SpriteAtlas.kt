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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.WorldSeason
import java.io.IOException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONObject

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
 * Bundel lembar ikon kotak Inventory bergaya Growtopia & sprite joran pancing (`assets/items/`).
 */
@Immutable
data class LoadedInventoryItemsAtlas(
    val spec: InventoryItemsAtlasSpec,
    val itemsSheet: ImageBitmap,
    val heldRodBitmap: ImageBitmap?,
    val heldRodBitmaps: Map<FishingRodTier, ImageBitmap> = emptyMap(),
    val sharkWorldBitmap: ImageBitmap? = null,
    val tunaWorldBitmap: ImageBitmap? = null,
    val megalodonWorldBitmap: ImageBitmap? = null,
    val mosasaurusWorldBitmap: ImageBitmap? = null,
    val mobyDickWorldBitmap: ImageBitmap? = null
) {
    /** Mengembalikan sprite joran di tangan Devil sesuai [tier], fallback ke joran bambu default. */
    fun heldRodBitmapFor(tier: FishingRodTier): ImageBitmap? = heldRodBitmaps[tier] ?: heldRodBitmap
    /** Mengembalikan koordinat potongan `srcOffset` untuk [itemId] di `items_sheet.png`, atau `null` bila tak ada. */
    fun iconSrcOffset(itemId: String): IntOffset? {
        val index = spec.icons[itemId] ?: return null
        val cols = spec.columns.coerceAtLeast(1)
        val col = index % cols
        val row = index / cols
        val sz = spec.iconSize
        return IntOffset(col * sz, row * sz)
    }

    /** Ukuran sumber satu ikon item pada lembar `items_sheet.png`. */
    fun iconSrcSize(): IntSize = IntSize(spec.iconSize, spec.iconSize)
}

/**
 * Bundel 3 lapisan latar parallax (`sky`, `far`, `near`) + langit atas untuk satu zona alam.
 */
@Immutable
data class LoadedZoneBackground(
    val sky: ImageBitmap,
    val far: ImageBitmap,
    val near: ImageBitmap,
    val upperSky: ImageBitmap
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
    val ditherSeamMask: ImageBitmap,
    val celestialSun: LoadedCharacterAtlas? = null,
    val celestialMoon: LoadedCharacterAtlas? = null,
    val earthSeasons: Map<WorldSeason, LoadedZoneBackground> = emptyMap()
) {
    /** Mengembalikan lapisan latar Bumi sesuai [season], atau fallback ke [earth]. */
    fun earthForSeason(season: WorldSeason): LoadedZoneBackground = earthSeasons[season] ?: earth
}

/**
 * Satu strip animasi VFX Boss MITOS/SAGA yang dipaket horizontal di `assets/fx/boss_vfx/`.
 * Atribusi aset VFX: "Super Pixel Effects Gigapack - Will Tice / unTied Games".
 */
@Immutable
data class LoadedBossVfxStrip(
    val sheet: ImageBitmap,
    val frameWidth: Int,
    val frameHeight: Int,
    val frameCount: Int,
    val fps: Float
)

/**
 * Bundel seluruh strip VFX animasi pixel-art khusus Boss MITOS & SAGA (zero-allocation 60 Hz).
 */
@Immutable
data class LoadedBossVfxBundle(
    val strips: Map<String, LoadedBossVfxStrip>
) {
    operator fun get(id: String): LoadedBossVfxStrip? = strips[id]
}

/**
 * Definisi satu klip animasi pada sprite sheet multi-baris Hell Battleground (`assets/hell/actors/`).
 */
@Immutable
data class LoadedHellActorClip(
    val row: Int,
    val frameCount: Int,
    val fps: Float,
    val loop: Boolean
)

/**
 * Sprite sheet multi-baris satu aktor Hell Battleground (NightBorne, Hell Knight, Skeleton, Evil Wizard, Demon Lord).
 */
@Immutable
data class LoadedHellActorSheet(
    val id: String,
    val sheet: ImageBitmap,
    val frameWidth: Int,
    val frameHeight: Int,
    val footY: Int,
    val clips: Map<String, LoadedHellActorClip>
) {
    operator fun get(clipName: String): LoadedHellActorClip? = clips[clipName]
}

/**
 * Bundel seluruh aktor Hell Battleground yang dimuat sekali pada `Dispatchers.IO`.
 */
@Immutable
data class LoadedHellActorsBundle(
    val actors: Map<String, LoadedHellActorSheet>
) {
    operator fun get(id: String): LoadedHellActorSheet? = actors[id]
}

/**
 * Satu prop statis biome Stringstar siap-render bersama dimensi dan titik jangkar (`1x` piksel logis).
 */
@Immutable
data class LoadedStringstarProp(
    val id: String,
    val spec: StringstarPropSpec,
    val bitmap: ImageBitmap
)

/**
 * Bundel seluruh prop biome Stringstar (`assets/props/stringstar/stringstar_props.json`).
 */
@Immutable
data class LoadedStringstarPropsBundle(
    val props: Map<String, LoadedStringstarProp>
) {
    operator fun get(id: String): LoadedStringstarProp? = props[id]
}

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
    val yggdrasil: LoadedCharacterAtlas? = null,
    val npcNest: LoadedCharacterAtlas? = null,
    val npcNestShelter: LoadedCharacterAtlas? = null,
    val npcDining: LoadedCharacterAtlas? = null,
    val fishingRack: LoadedCharacterAtlas? = null,
    val lakeDock: LoadedCharacterAtlas? = null,
    val baitShop: LoadedCharacterAtlas? = null,
    val baitShopFrontSheet: ImageBitmap? = null,
    val krakenBoss: LoadedCharacterAtlas? = null,
    val umibozuBoss: LoadedCharacterAtlas? = null,
    val hydraBoss: LoadedCharacterAtlas? = null,
    val leviathanBoss: LoadedCharacterAtlas? = null,
    val aspidocheloneBoss: LoadedCharacterAtlas? = null,
    val umibozuFull: LoadedCharacterAtlas? = null,
    val hydraFull: LoadedCharacterAtlas? = null,
    val leviathanFull: LoadedCharacterAtlas? = null,
    val aspidocheloneFull: LoadedCharacterAtlas? = null,
    val umibozuIntro: LoadedCharacterAtlas? = null,
    val hydraIntro: LoadedCharacterAtlas? = null,
    val leviathanIntro: LoadedCharacterAtlas? = null,
    val aspidocheloneIntro: LoadedCharacterAtlas? = null,
    val bossVfx: LoadedBossVfxBundle? = null,
    val pvfx: LoadedBossVfxBundle? = null,
    val hellActors: LoadedHellActorsBundle? = null,
    val inventoryItems: LoadedInventoryItemsAtlas? = null,
    val animatedFish: Map<String, LoadedCharacterAtlas> = emptyMap(),
    val chibiPetIcons: Map<FishSpecies, ImageBitmap> = emptyMap(),
    val stringstarProps: LoadedStringstarPropsBundle? = null
) {
    /** Mengembalikan atlas Devil tanpa pedang default (dipakai saat memegang Pancingan atau Ikan). */
    val devilUnarmedAtlas: LoadedCharacterAtlas?
        get() = characters["devil_unarmed"]

    /** Mengembalikan atlas karakter Butler Ratatoskr untuk papan To-Do & reminder. */
    val butlerAtlas: LoadedCharacterAtlas?
        get() = characters["butler_npc"]

    /** Mengembalikan atlas karakter Erebus penjaga brankas file Outbox & transfer. */
    val erebusAtlas: LoadedCharacterAtlas?
        get() = characters["erebus_npc"]

    /** Mengembalikan atlas NPC Pak Nelayan penjaga Bait Shop tepi Danau Bumi. */
    val fishermanAtlas: LoadedCharacterAtlas?
        get() = characters["fisherman_npc"]

    /** Mengembalikan atlas prop Bait Shop (`112×80`, animasi `open` dan `closed`). */
    val baitShopAtlas: LoadedCharacterAtlas?
        get() = baitShop

    /** Mengembalikan atlas Hearth Bot (bot penghangat musim dingin yang menyala saat snowstorm). */
    val hearthBotAtlas: LoadedCharacterAtlas?
        get() = characters["hearth_bot"]

    /** Mengembalikan atlas hewan NPC (`bat_bot`, `cat_bot`, `dog_bot`, `dragon_bot`, `wild_dragon`). */
    fun ambientAnimalAtlas(spriteId: String): LoadedCharacterAtlas? = characters[spriteId]

    /** Mengembalikan atlas prop Pohon Dunia Raksasa Yggdrasil (`192×224`) untuk visualisasi branch Git. */
    val yggdrasilAtlas: LoadedCharacterAtlas?
        get() = yggdrasil

    /** Mengembalikan atlas prop Sarang NPC (`192×72`) tempat seluruh hewan NPC tidur malam & berteduh badai salju. */
    val npcNestAtlas: LoadedCharacterAtlas?
        get() = npcNest

    /** Mengembalikan atlas prop gubuk atap & dinding kayu Sarang NPC (`240×120`). */
    val npcNestShelterAtlas: LoadedCharacterAtlas?
        get() = npcNestShelter

    /** Mengembalikan atlas prop Tempat Makan NPC (`160×64`) untuk sarapan pagi (06:00–06:30). */
    val npcDiningAtlas: LoadedCharacterAtlas?
        get() = npcDining

    /** Mengembalikan atlas prop Rak Pancingan (`48×64`) di sisi kiri dalam Sarang NPC. */
    val fishingRackAtlas: LoadedCharacterAtlas?
        get() = fishingRack

    /** Mengembalikan atlas prop Dermaga Kayu & Lentera tepi Danau Bumi (`64×48`). */
    val lakeDockAtlas: LoadedCharacterAtlas?
        get() = lakeDock

    /** Mengembalikan atlas karakter yang sesuai dengan [skin], atau fallback `devil`. */
    fun characterForSkin(skin: CharacterSkin): LoadedCharacterAtlas? = when (skin) {
        CharacterSkin.DEVIL -> characters["devil"]
        CharacterSkin.ENGINEER -> characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.CYBORG -> characters["greed_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.COMMANDER -> characters["commander_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.GLUTTONY -> characters["gluttony_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.WRATH -> characters["wrath_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.ENVY -> characters["envy_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.LUST -> characters["lust_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
        CharacterSkin.PRIDE -> characters["pride_bot"] ?: characters["sloth_bot"] ?: characters["devil"]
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
        val devilUnarmed = loadCharacterOrFallback(appContext, "devil_unarmed", devil)
        val sloth = loadCharacterInternal(appContext, "sloth_bot")
        val greed = loadCharacterInternal(appContext, "greed_bot")
        val commander = loadCharacterOrFallback(appContext, "commander_bot", sloth)
        val gluttony = loadCharacterOrFallback(appContext, "gluttony_bot", sloth)
        val wrath = loadCharacterOrFallback(appContext, "wrath_bot", sloth)
        val envy = loadCharacterOrFallback(appContext, "envy_bot", sloth)
        val lust = loadCharacterOrFallback(appContext, "lust_bot", sloth)
        val pride = loadCharacterOrFallback(appContext, "pride_bot", sloth)
        val butler = loadCharacterOrFallback(appContext, "butler_npc", commander)
        val erebus = loadCharacterInternal(appContext, "erebus_npc")
        val hearthBot = loadCharacterInternal(appContext, "hearth_bot")
        val batBot = loadCharacterInternal(appContext, "bat_bot")
        val catBot = loadCharacterInternal(appContext, "cat_bot")
        val dogBot = loadCharacterInternal(appContext, "dog_bot")
        val dragonBot = loadCharacterInternal(appContext, "dragon_bot")
        val wildDragon = loadCharacterInternal(appContext, "wild_dragon")
        val fishermanNpc = loadCharacterInternal(appContext, "fisherman_npc")

        val characters = linkedMapOf(
            "devil" to devil,
            "devil_unarmed" to devilUnarmed,
            "sloth_bot" to sloth,
            "greed_bot" to greed,
            "commander_bot" to commander,
            "gluttony_bot" to gluttony,
            "wrath_bot" to wrath,
            "envy_bot" to envy,
            "lust_bot" to lust,
            "pride_bot" to pride,
            "butler_npc" to butler,
            "erebus_npc" to erebus,
            "hearth_bot" to hearthBot,
            "bat_bot" to batBot,
            "cat_bot" to catBot,
            "dog_bot" to dogBot,
            "dragon_bot" to dragonBot,
            "wild_dragon" to wildDragon,
            "fisherman_npc" to fishermanNpc
        )

        val chibiPetIconsMap = LinkedHashMap<FishSpecies, ImageBitmap>(FishSpecies.CHIBI_PET_SPECIES.size)
        for (species in FishSpecies.CHIBI_PET_SPECIES) {
            val petId = species.chibiPetSpriteId ?: continue
            val petAtlas = loadCharacterInternal(appContext, petId)
            characters[petId] = petAtlas
            petAtlas.iconBitmap?.let { chibiPetIconsMap[species] = it }
        }

        val icons = linkedMapOf<CharacterSkin, ImageBitmap>()
        devil.iconBitmap?.let { icons[CharacterSkin.DEVIL] = it }
        sloth.iconBitmap?.let { icons[CharacterSkin.ENGINEER] = it }
        greed.iconBitmap?.let { icons[CharacterSkin.CYBORG] = it }
        (commander.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.COMMANDER] = it }
        (gluttony.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.GLUTTONY] = it }
        (wrath.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.WRATH] = it }
        (envy.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.ENVY] = it }
        (lust.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.LUST] = it }
        (pride.iconBitmap ?: sloth.iconBitmap)?.let { icons[CharacterSkin.PRIDE] = it }

        val animatedFishMap = LinkedHashMap<String, LoadedCharacterAtlas>(ANIMATED_FISH_IDS.size)
        for (fishId in ANIMATED_FISH_IDS) {
            loadFishAtlasInternal(appContext, fishId)?.let { animatedFishMap[fishId] = it }
        }

        val baitShopOptions = BitmapFactory.Options().apply { inScaled = false }
        val baitShopFront = decodeBitmapOrNull(appContext, "props/bait_shop/front_sheet.png", baitShopOptions)?.asImageBitmap()

        WorldSpriteBundle(
            characters = characters,
            tileset = loadTilesetInternal(appContext),
            ui = loadUiInternal(appContext),
            fx = loadFxInternal(appContext),
            characterIcons = icons,
            backgrounds = loadBackgroundsInternal(appContext),
            yggdrasil = loadPropAtlasInternal(appContext, "yggdrasil"),
            npcNest = loadPropAtlasInternal(appContext, "npc_nest"),
            npcNestShelter = loadPropAtlasInternal(appContext, "npc_nest_shelter"),
            npcDining = loadPropAtlasInternal(appContext, "npc_dining"),
            fishingRack = loadPropAtlasInternal(appContext, "fishing_rack"),
            lakeDock = loadPropAtlasInternal(appContext, "lake_dock"),
            baitShop = loadPropAtlasInternal(appContext, "bait_shop"),
            baitShopFrontSheet = baitShopFront,
            krakenBoss = loadPropAtlasInternal(appContext, "kraken_boss"),
            umibozuBoss = loadPropAtlasInternal(appContext, "umibozu_boss"),
            hydraBoss = loadPropAtlasInternal(appContext, "hydra_boss"),
            leviathanBoss = loadPropAtlasInternal(appContext, "leviathan_boss"),
            aspidocheloneBoss = loadPropAtlasInternal(appContext, "aspidochelone_boss"),
            umibozuFull = loadPropAtlasInternal(appContext, "umibozu_full"),
            hydraFull = loadPropAtlasInternal(appContext, "hydra_full"),
            leviathanFull = loadPropAtlasInternal(appContext, "leviathan_full"),
            aspidocheloneFull = loadPropAtlasInternal(appContext, "aspidochelone_full"),
            umibozuIntro = loadPropAtlasInternal(appContext, "umibozu_intro"),
            hydraIntro = loadPropAtlasInternal(appContext, "hydra_intro"),
            leviathanIntro = loadPropAtlasInternal(appContext, "leviathan_intro"),
            aspidocheloneIntro = loadPropAtlasInternal(appContext, "aspidochelone_intro"),
            bossVfx = loadVfxBundleInternal(appContext, "fx/boss_vfx", "boss_vfx.json"),
            pvfx = loadVfxBundleInternal(appContext, "fx/pvfx", "pvfx_pack.json"),
            hellActors = loadHellActorsInternal(appContext),
            inventoryItems = loadInventoryItemsInternal(appContext),
            animatedFish = animatedFishMap,
            chibiPetIcons = chibiPetIconsMap,
            stringstarProps = loadStringstarPropsInternal(appContext)
        )
    }

    private fun loadStringstarPropsInternal(context: Context): LoadedStringstarPropsBundle? {
        val jsonPath = "props/stringstar/stringstar_props.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val manifest = SpriteAtlasParser.parseStringstarPropsManifest(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val loadedMap = LinkedHashMap<String, LoadedStringstarProp>(manifest.props.size)
            for ((propId, spec) in manifest.props) {
                val bmp = decodeBitmapOrNull(context, "props/stringstar/${spec.image}", options)?.asImageBitmap()
                    ?: continue
                loadedMap[propId] = LoadedStringstarProp(
                    id = propId,
                    spec = spec,
                    bitmap = bmp
                )
            }
            if (loadedMap.isEmpty()) null else LoadedStringstarPropsBundle(props = loadedMap)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    private fun loadVfxBundleInternal(
        context: Context,
        dirPath: String,
        manifestFile: String
    ): LoadedBossVfxBundle? {
        val jsonPath = "$dirPath/$manifestFile"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(rawJson)
            val effectsObj = root.optJSONObject("effects") ?: return null
            val options = BitmapFactory.Options().apply { inScaled = false }
            val strips = LinkedHashMap<String, LoadedBossVfxStrip>()
            val keys = effectsObj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = effectsObj.optJSONObject(id) ?: continue
                val imgName = obj.optString("image", "")
                if (imgName.isBlank()) continue
                val bmp = decodeBitmapOrNull(context, "$dirPath/$imgName", options)?.asImageBitmap()
                    ?: continue
                val fw = obj.optInt("frameWidth", 64).coerceAtLeast(1)
                val fh = obj.optInt("frameHeight", 64).coerceAtLeast(1)
                val fc = obj.optInt("frameCount", 1).coerceAtLeast(1)
                val fps = obj.optDouble("fps", 12.0).toFloat().coerceAtLeast(1f)
                strips[id] = LoadedBossVfxStrip(
                    sheet = bmp,
                    frameWidth = fw,
                    frameHeight = fh,
                    frameCount = fc,
                    fps = fps
                )
            }
            if (strips.isEmpty()) null else LoadedBossVfxBundle(strips = strips)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    private fun loadHellActorsInternal(context: Context): LoadedHellActorsBundle? {
        val jsonPath = "hell/actors/hell_actors.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(rawJson)
            val actorsObj = root.optJSONObject("actors") ?: return null
            val options = BitmapFactory.Options().apply { inScaled = false }
            val map = LinkedHashMap<String, LoadedHellActorSheet>()
            val keys = actorsObj.keys()
            while (keys.hasNext()) {
                val actorId = keys.next()
                val obj = actorsObj.optJSONObject(actorId) ?: continue
                val imgName = obj.optString("image", "")
                if (imgName.isBlank()) continue
                val bmp = decodeBitmapOrNull(context, "hell/actors/$imgName", options)?.asImageBitmap()
                    ?: continue
                val fw = obj.optInt("frameWidth", 80).coerceAtLeast(1)
                val fh = obj.optInt("frameHeight", 80).coerceAtLeast(1)
                val footY = obj.optInt("footY", fh).coerceIn(1, fh)
                val animsObj = obj.optJSONObject("animations") ?: continue
                val clips = LinkedHashMap<String, LoadedHellActorClip>()
                val animKeys = animsObj.keys()
                while (animKeys.hasNext()) {
                    val clipName = animKeys.next()
                    val cObj = animsObj.optJSONObject(clipName) ?: continue
                    clips[clipName] = LoadedHellActorClip(
                        row = cObj.optInt("row", 0).coerceAtLeast(0),
                        frameCount = cObj.optInt("frameCount", 1).coerceAtLeast(1),
                        fps = cObj.optDouble("fps", 10.0).toFloat().coerceAtLeast(1f),
                        loop = cObj.optBoolean("loop", true)
                    )
                }
                if (clips.isNotEmpty()) {
                    map[actorId] = LoadedHellActorSheet(
                        id = actorId,
                        sheet = bmp,
                        frameWidth = fw,
                        frameHeight = fh,
                        footY = footY,
                        clips = clips
                    )
                }
            }
            if (map.isEmpty()) null else LoadedHellActorsBundle(actors = map)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    private fun loadFishAtlasInternal(context: Context, fishId: String): LoadedCharacterAtlas? {
        val jsonPath = "fish/$fishId/$fishId.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val atlas = SpriteAtlasParser.parseCharacterAtlas(rawJson, expectedId = fishId)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val sheet = decodeBitmapOrNull(context, "fish/$fishId/${atlas.image}", options)?.asImageBitmap()
                ?: return null
            LoadedCharacterAtlas(
                atlas = atlas,
                bodySheet = sheet,
                backWearables = emptyList(),
                frontWearables = emptyList(),
                iconBitmap = null
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    private fun loadInventoryItemsInternal(context: Context): LoadedInventoryItemsAtlas? {
        val jsonPath = "items/inventory_items.json"
        if (!assetExists(context, jsonPath)) return null
        return try {
            val rawJson = context.assets.open(jsonPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val spec = SpriteAtlasParser.parseInventoryItemsAtlas(rawJson)
            val options = BitmapFactory.Options().apply { inScaled = false }
            val sheet = decodeBitmapOrNull(context, "items/${spec.image}", options)?.asImageBitmap()
                ?: return null
            val rod = decodeBitmapOrNull(context, "items/${spec.heldRodImage}", options)?.asImageBitmap()
            val heldRodBitmaps = LinkedHashMap<FishingRodTier, ImageBitmap>(FishingRodTier.entries.size)
            if (rod != null) {
                heldRodBitmaps[FishingRodTier.BAMBOO] = rod
            }
            for (tier in FishingRodTier.SHOP_RODS) {
                val fileName = spec.heldRods[tier.itemId] ?: "held_${tier.itemId}.png"
                decodeBitmapOrNull(context, "items/$fileName", options)?.asImageBitmap()?.let {
                    heldRodBitmaps[tier] = it
                }
            }
            val sharkWorld = decodeBitmapOrNull(context, "items/shark_world.png", options)?.asImageBitmap()
            val tunaWorld = decodeBitmapOrNull(context, "items/tuna_world.png", options)?.asImageBitmap()
            val megalodonWorld = decodeBitmapOrNull(context, "items/megalodon_world.png", options)?.asImageBitmap()
            val mosasaurusWorld = decodeBitmapOrNull(context, "items/mosasaurus_world.png", options)?.asImageBitmap()
            val mobyDickWorld = decodeBitmapOrNull(context, "items/moby_dick_world.png", options)?.asImageBitmap()
            LoadedInventoryItemsAtlas(
                spec = spec,
                itemsSheet = sheet,
                heldRodBitmap = rod,
                heldRodBitmaps = heldRodBitmaps,
                sharkWorldBitmap = sharkWorld,
                tunaWorldBitmap = tunaWorld,
                megalodonWorldBitmap = megalodonWorld,
                mosasaurusWorldBitmap = mosasaurusWorld,
                mobyDickWorldBitmap = mobyDickWorld
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.w(TAG, "Gagal memuat $jsonPath: ${ex.message}")
            null
        }
    }

    /** Memuat hanya bundel sprite Pohon Dunia Yggdrasil secara asinkron di `Dispatchers.IO`. */
    suspend fun loadYggdrasilAtlas(context: Context): LoadedCharacterAtlas? = withContext(dispatchers.io) {
        loadPropAtlasInternal(context.applicationContext, "yggdrasil")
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
     * Memuat satu karakter (`devil`, `sloth_bot`, `greed_bot`, `commander_bot`, `gluttony_bot`,
     * `wrath_bot`, `envy_bot`, `lust_bot`, `pride_bot`, `butler_npc`, atau `erebus_npc`)
     * secara asinkron di `Dispatchers.IO`.
     */
    suspend fun loadCharacter(
        context: Context,
        characterId: String
    ): LoadedCharacterAtlas = withContext(dispatchers.io) {
        val appContext = context.applicationContext
        if (characterId == "commander_bot" ||
            characterId == "gluttony_bot" ||
            characterId == "wrath_bot" ||
            characterId == "envy_bot" ||
            characterId == "lust_bot" ||
            characterId == "pride_bot"
        ) {
            val sloth = loadCharacterInternal(appContext, "sloth_bot")
            loadCharacterOrFallback(appContext, characterId, sloth)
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

            val bgWidth = spec.width.coerceAtLeast(1)
            val upperSkyH = ParallaxBackgroundMath.UPPER_SKY_HEIGHT_PX

            fun loadZone(key: String): LoadedZoneBackground? {
                val entry = spec.zones[key] ?: return null
                val sky = decodeBitmapOrNull(context, "backgrounds/${entry.sky}", options)?.asImageBitmap() ?: return null
                val far = decodeBitmapOrNull(context, "backgrounds/${entry.far}", options)?.asImageBitmap() ?: return null
                val near = decodeBitmapOrNull(context, "backgrounds/${entry.near}", options)?.asImageBitmap() ?: return null
                val upperSky = buildUpperSkyBitmap(
                    zoneKey = key,
                    width = bgWidth,
                    height = upperSkyH
                ).asImageBitmap()
                return LoadedZoneBackground(sky = sky, far = far, near = near, upperSky = upperSky)
            }

            val hell = loadZone("hell") ?: return null
            val earth = loadZone("earth") ?: return null
            val heaven = loadZone("heaven") ?: return null
            val loadedEarthSeasons = linkedMapOf<WorldSeason, LoadedZoneBackground>()
            for (season in WorldSeason.entries) {
                val entry = spec.earthSeasons[season.storageValue] ?: continue
                val sky = decodeBitmapOrNull(context, "backgrounds/${entry.sky}", options)?.asImageBitmap()
                    ?: continue
                val far = decodeBitmapOrNull(context, "backgrounds/${entry.far}", options)?.asImageBitmap()
                    ?: continue
                val near = decodeBitmapOrNull(context, "backgrounds/${entry.near}", options)?.asImageBitmap()
                    ?: continue
                val upperSky = buildEarthSeasonalUpperSkyBitmap(
                    season = season,
                    width = bgWidth,
                    height = upperSkyH
                ).asImageBitmap()
                loadedEarthSeasons[season] = LoadedZoneBackground(
                    sky = sky,
                    far = far,
                    near = near,
                    upperSky = upperSky
                )
            }
            val maskW = spec.transitionWidthPx.coerceAtLeast(16)
            val ditherMask = buildBayerSeamMaskBitmap(width = maskW, height = spec.height).asImageBitmap()
            val celestialSun = loadPropAtlasInternal(context, "celestial_sun")
            val celestialMoon = loadPropAtlasInternal(context, "celestial_moon")
            LoadedBackgroundAtlas(
                spec = spec,
                hell = hell,
                earth = earth,
                heaven = heaven,
                ditherSeamMask = ditherMask,
                celestialSun = celestialSun,
                celestialMoon = celestialMoon,
                earthSeasons = loadedEarthSeasons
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
        val halfSpan = width * 0.5f
        for (y in 0 until height) {
            val waveShift = ParallaxBackgroundMath.bayerWaveShift(y = y, periodHeight = height)
            val rowOffset = y * width
            for (x in 0 until width) {
                val threshold = bayer8Threshold(x = x, y = y)
                val t = ((x + 0.5f - (halfSpan + waveShift)) / (width * 0.72f) + 0.5f).coerceIn(0f, 1f)
                pixels[rowOffset + x] = if (t > threshold) 0xFFFFFFFF.toInt() else 0x00000000
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun buildUpperSkyBitmap(zoneKey: String, width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        when (zoneKey) {
            "hell" -> fillHellUpperSky(pixels, width, height)
            "heaven" -> fillHeavenUpperSky(pixels, width, height)
            else -> fillEarthUpperSky(pixels, width, height)
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun buildEarthSeasonalUpperSkyBitmap(
        season: WorldSeason,
        width: Int,
        height: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        fillEarthUpperSkyForSeason(season, pixels, width, height)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun fillEarthUpperSky(pixels: IntArray, width: Int, height: Int) {
        fillEarthUpperSkyForSeason(WorldSeason.SPRING, pixels, width, height)
    }

    private fun fillEarthUpperSkyForSeason(
        season: WorldSeason,
        pixels: IntArray,
        width: Int,
        height: Int
    ) {
        val topDeep: Int
        val upperMid: Int
        val lowerMid: Int
        val earthHorizon: Int
        val cloudShadow: Int
        val cloudBody: Int
        when (season) {
            WorldSeason.SPRING -> {
                topDeep = 0xFF121E48.toInt()
                upperMid = 0xFF162E6B.toInt()
                lowerMid = 0xFF1D4494.toInt()
                earthHorizon = 0xFF265BB8.toInt()
                cloudShadow = 0xFFC8EFFF.toInt()
                cloudBody = 0xFFF7F8FC.toInt()
            }
            WorldSeason.SUMMER -> {
                topDeep = 0xFF0E235C.toInt()
                upperMid = 0xFF13327A.toInt()
                lowerMid = 0xFF184094.toInt()
                earthHorizon = 0xFF1C4BA8.toInt()
                cloudShadow = 0xFFBCE4FA.toInt()
                cloudBody = 0xFFFFF8E6.toInt()
            }
            WorldSeason.AUTUMN -> {
                topDeep = 0xFF171E38.toInt()
                upperMid = 0xFF1F2B4D.toInt()
                lowerMid = 0xFF27365E.toInt()
                earthHorizon = 0xFF2F426E.toInt()
                cloudShadow = 0xFFD9B29C.toInt()
                cloudBody = 0xFFFFF0DC.toInt()
            }
            WorldSeason.WINTER -> {
                topDeep = 0xFF0D1B36.toInt()
                upperMid = 0xFF132444.toInt()
                lowerMid = 0xFF182C4C.toInt()
                earthHorizon = 0xFF1D3354.toInt()
                cloudShadow = 0xFF9CBAD6.toInt()
                cloudBody = 0xFFE3F0FA.toInt()
            }
        }
        val starWhite = 0xFFF7F8FC.toInt()
        val starIce = 0xFFC8EFFF.toInt()
        val auroraCyan = 0xFF6CE6D2.toInt()
        val auroraBright = 0xFF9AF5E8.toInt()

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                var color = when {
                    y < 148 -> bayerBand(x, y, 16, 144, topDeep, upperMid)
                    y < 260 -> bayerBand(x, y, 152, 256, upperMid, lowerMid)
                    y < 352 -> bayerBand(x, y, 264, 348, lowerMid, earthHorizon)
                    else -> earthHorizon
                }
                if (season == WorldSeason.WINTER && y in 86..240) {
                    val ribbonCenter = 162.0 +
                        sin(x * 2.0 * PI / 320.0) * 24.0 +
                        cos(x * 2.0 * PI / 160.0) * 11.0
                    val dist = abs(y - ribbonCenter).toFloat()
                    if (dist < 22f) {
                        val density = (1f - dist / 22f) * 0.34f
                        if (density > bayer8Threshold(x, y)) {
                            color = if (dist < 7f) auroraBright else auroraCyan
                        }
                    }
                }
                pixels[rowOffset + x] = color
            }
        }

        val starCount = if (season == WorldSeason.WINTER) 40 else 28
        for (idx in 0 until starCount) {
            val sx = (idx * 97 + 31) % width
            val sy = 14 + ((idx * 53) % 140)
            if (sy in 0 until height) {
                pixels[sy * width + sx] = if (idx % 3 == 0) starWhite else starIce
            }
        }

        val cloudPuffsWide = arrayOf(
            intArrayOf(0, 0, 14),
            intArrayOf(-14, 4, 10),
            intArrayOf(15, 5, 11),
            intArrayOf(26, 7, 8)
        )
        val cloudPuffsMid = arrayOf(
            intArrayOf(0, 0, 13),
            intArrayOf(-13, 4, 9),
            intArrayOf(14, 4, 10)
        )
        val cloudPuffsSmall = arrayOf(
            intArrayOf(0, 0, 11),
            intArrayOf(-11, 3, 8),
            intArrayOf(12, 4, 9)
        )

        drawPixelCloudWrapped(pixels, width, height, 68, 292, cloudPuffsWide, cloudShadow, cloudBody)
        drawPixelCloudWrapped(pixels, width, height, 218, 224, cloudPuffsWide, cloudShadow, cloudBody)
        drawPixelCloudWrapped(pixels, width, height, 388, 306, cloudPuffsMid, cloudShadow, cloudBody)
        drawPixelCloudWrapped(pixels, width, height, 534, 240, cloudPuffsWide, cloudShadow, cloudBody)
        drawPixelCloudWrapped(pixels, width, height, 148, 138, cloudPuffsSmall, cloudShadow, cloudBody)
        drawPixelCloudWrapped(pixels, width, height, 462, 152, cloudPuffsSmall, cloudShadow, cloudBody)
    }

    private fun fillHellUpperSky(pixels: IntArray, width: Int, height: Int) {
        val apexTwilight = 0xFF29466E.toInt()
        val midTwilight = 0xFF2D507C.toInt()
        val steelTwilight = 0xFF325380.toInt()
        val bg0TopBlue = 0xFF2E5A89.toInt()
        val stripeBlue = 0xFF3B6B9C.toInt()
        val starBright = 0xFF4E89C6.toInt()
        val starSoft = 0xFF6B9FD4.toInt()

        // Lanjutkan langit senja baja-biru (#29466E -> #325380 -> #2E5A89) secara mulus
        // ke baris atas `background_0.png` (`hell_sky.png`) tanpa garis sambungan gelap.
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                var color = when {
                    y < 140 -> bayerBand(x, y, 16, 136, apexTwilight, midTwilight)
                    y < 276 -> bayerBand(x, y, 144, 272, midTwilight, steelTwilight)
                    y < 372 -> bayerBand(x, y, 280, 368, steelTwilight, bg0TopBlue)
                    else -> bg0TopBlue
                }
                if (y in 188..191 || y in 214..221 || y in 252..255) {
                    val density = if (y in 214..221) 0.42f else 0.28f
                    if (density > bayer8Threshold(x, y)) {
                        color = stripeBlue
                    }
                }
                pixels[rowOffset + x] = color
            }
        }

        // Bintang piksel & lingkaran atmosfer #4E89C6 tersebar acak deterministik (bukan garis diagonal).
        for (idx in 0 until 64) {
            var h = (idx + 1) * 0x45D9F3B
            h = ((h ushr 16) xor h) * 0x45D9F3B
            h = (h ushr 16) xor h
            val sx = (h and 0x7FFFFFFF) % width
            var hy = (idx + 17) * 0x27D4EB2D
            hy = ((hy ushr 15) xor hy) * 0x165667B1
            hy = (hy ushr 16) xor hy
            val sy = 16 + ((hy and 0x7FFFFFFF) % (height - 40))
            val starColor = if (idx % 5 == 0) starSoft else starBright
            if (idx % 13 == 0) {
                // Bokah lingkaran bintang lembut 2x2/4x4 khas background_0.png.
                drawPixelCircleWrapped(pixels, width, height, sx, sy, 2, starBright)
            } else if (idx % 4 == 0) {
                drawPixelCircleWrapped(pixels, width, height, sx, sy, 1, starColor)
            } else {
                pixels[sy * width + sx] = starColor
            }
        }
    }

    private fun fillHeavenUpperSky(pixels: IntArray, width: Int, height: Int) {
        val apexBlue = 0xFF1D4494.toInt()
        val upperSkyBlue = 0xFF265BB8.toInt()
        val midSkyBlue = 0xFF3B86E8.toInt()
        val heavenHorizon = 0xFF54A8FF.toInt()
        val rayCream = 0xFFFFF2CE.toInt()
        val starGold = 0xFFFFF394.toInt()
        val cloudShadow = 0xFFC8EFFF.toInt()
        val cloudWhite = 0xFFF7F8FC.toInt()

        for (y in 0 until height) {
            val rowOffset = y * width
            val topFade = (y / 48f).coerceIn(0f, 1f)
            val bottomFade = ((height - 16 - y) / 64f).coerceIn(0f, 1f)
            for (x in 0 until width) {
                var color = when {
                    y < 135 -> bayerBand(x, y, 16, 130, apexBlue, upperSkyBlue)
                    y < 250 -> bayerBand(x, y, 140, 245, upperSkyBlue, midSkyBlue)
                    y < 352 -> bayerBand(x, y, 255, 348, midSkyBlue, heavenHorizon)
                    else -> heavenHorizon
                }
                val diag = (((x + y - height) % 150) + 150) % 150
                if (diag in 20..44) {
                    val edgeDist = min(diag - 20, 44 - diag) / 12f
                    val strength = min(1f, edgeDist) * topFade * bottomFade * 0.40f
                    if (strength > bayer8Threshold(x, y)) {
                        color = rayCream
                    }
                }
                pixels[rowOffset + x] = color
            }
        }

        for (idx in 0 until 26) {
            val sx = (idx * 89 + 43) % width
            val sy = 18 + ((idx * 47) % 126)
            if (sy in 0 until height) {
                pixels[sy * width + sx] = if (idx % 2 == 0) starGold else rayCream
            }
        }

        val heavenPuffsA = arrayOf(
            intArrayOf(0, 0, 14),
            intArrayOf(-14, 4, 10),
            intArrayOf(15, 4, 10)
        )
        val heavenPuffsB = arrayOf(
            intArrayOf(0, 0, 12),
            intArrayOf(-12, 3, 9),
            intArrayOf(12, 4, 9)
        )
        drawPixelCloudWrapped(pixels, width, height, 112, 274, heavenPuffsA, cloudShadow, cloudWhite)
        drawPixelCloudWrapped(pixels, width, height, 326, 214, heavenPuffsA, cloudShadow, cloudWhite)
        drawPixelCloudWrapped(pixels, width, height, 514, 286, heavenPuffsB, cloudShadow, cloudWhite)
        drawPixelCloudWrapped(pixels, width, height, 194, 152, heavenPuffsB, cloudShadow, rayCream)
    }

    private fun bayer8Threshold(x: Int, y: Int): Float {
        val x4 = x and 3
        val y4 = y and 3
        val xSub = (x shr 2) and 1
        val ySub = (y shr 2) and 1
        val quad = when {
            ySub == 0 && xSub == 0 -> 0
            ySub == 0 && xSub == 1 -> 2
            ySub == 1 && xSub == 0 -> 3
            else -> 1
        }
        return (4 * BAYER_4X4[y4 * 4 + x4] + quad + 0.5f) / 64f
    }

    private fun bayerBand(x: Int, y: Int, yStart: Int, yEnd: Int, topArgb: Int, botArgb: Int): Int {
        if (y <= yStart) return topArgb
        if (y >= yEnd) return botArgb
        val t = (y - yStart).toFloat() / (yEnd - yStart).coerceAtLeast(1)
        return if (t > bayer8Threshold(x, y)) botArgb else topArgb
    }

    private fun drawPixelCloudWrapped(
        pixels: IntArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        puffs: Array<IntArray>,
        shadowArgb: Int,
        bodyArgb: Int
    ) {
        for (i in puffs.indices) {
            val puff = puffs[i]
            drawPixelCircleWrapped(pixels, width, height, cx + puff[0], cy + puff[1] + 2, puff[2], shadowArgb)
        }
        for (i in puffs.indices) {
            val puff = puffs[i]
            drawPixelCircleWrapped(pixels, width, height, cx + puff[0], cy + puff[1], puff[2], bodyArgb)
        }
    }

    private fun drawPixelCircleWrapped(
        pixels: IntArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        radius: Int,
        argb: Int
    ) {
        val r2 = radius * radius
        for (dy in -radius..radius) {
            val yy = cy + dy
            if (yy !in 0 until height) continue
            val rowOffset = yy * width
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= r2) {
                    val xx = ((cx + dx) % width + width) % width
                    pixels[rowOffset + xx] = argb
                }
            }
        }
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
            "devil", "wrath_bot" -> 0xFFE6253A.toInt()
            "sloth_bot", "gluttony_bot" -> 0xFF52999B.toInt()
            "greed_bot" -> 0xFFFFC82E.toInt()
            "envy_bot" -> 0xFF499E3D.toInt()
            "lust_bot" -> 0xFFFF5CA8.toInt()
            "pride_bot" -> 0xFFFFF2CE.toInt()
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
        private val ANIMATED_FISH_IDS = listOf(
            "fish_minnow",
            "fish_sardine",
            "fish_catfish",
            "fish_carp",
            "fish_goldfish",
            "fish_tuna",
            "fish_shark",
            "fish_mosasaurus",
            "fish_megalodon",
            "fish_moby_dick",
            "fish_jormungandr"
        )
        private val BAYER_4X4 = intArrayOf(
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5
        )
    }
}
