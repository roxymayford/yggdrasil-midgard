package com.roxymayford.roxterm.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldInventoryCodec
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * Snapshot preferensi visual & aksesibilitas Dunia Game yang dipersistensikan antar sesi aplikasi.
 */
@Immutable
data class WorldPreferencesSnapshot(
    val hdShaderLevel: HdShaderLevel = HdShaderLevel.DEFAULT,
    val reduceFlashing: Boolean = false,
    val reduceCameraShake: Boolean = false,
    val leftHandedDpad: Boolean = false,
    val cinematicPostFxEnabled: Boolean = true,
    val weatherOverrideMode: WeatherOverrideMode = WeatherOverrideMode.DEFAULT,
    val seasonOverrideMode: SeasonOverrideMode = SeasonOverrideMode.DEFAULT,
    val seasonAnchorEpochMs: Long = 0L,
    val inventoryState: WorldInventoryState = WorldInventoryState(),
    val worldHeaderHiddenByDefault: Boolean = true,
    val worldInventoryHiddenByDefault: Boolean = true,
    val settingsLastTab: String = WorldPreferencesDataStore.DEFAULT_SETTINGS_TAB_NAME
)

/**
 * Penyimpanan lokal berbasis Preferences DataStore untuk preferensi dunia 2D:
 * tingkat HD Shader (`Off / Balanced / Ultra`), redupkan kedipan (`reduceFlashing`),
 * kurangi getaran kamera (`reduceCameraShake`), dan tata letak D-Pad kidal (`leftHandedDpad`).
 */
class WorldPreferencesDataStore private constructor(
    private val dataStore: DataStore<Preferences>,
    private val ownedScope: CoroutineScope?
) : Closeable {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        produceFile = { File(context.applicationContext.filesDir, "datastore/$STORE_FILE_NAME") },
        dispatchers = dispatchers
    )

    internal constructor(
        produceFile: () -> File,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        scope: CoroutineScope? = null
    ) : this(
        dataStoreAndScope = createDataStore(produceFile, dispatchers, scope)
    )

    private constructor(
        dataStoreAndScope: Pair<DataStore<Preferences>, CoroutineScope?>
    ) : this(dataStoreAndScope.first, dataStoreAndScope.second)

    /** Aliran preferensi dunia 2D yang tahan terhadap korupsi berkas DataStore. */
    val preferencesFlow: Flow<WorldPreferencesSnapshot> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "Gagal membaca world preferences, kembali ke default", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            val hasRod = prefs[KEY_HAS_FISHING_ROD] ?: false
            val fishCounts = WorldInventoryCodec.decodeFishCounts(prefs[KEY_FISH_INVENTORY])
            val ownedShopRods = WorldInventoryCodec.decodeOwnedShopRods(prefs[KEY_OWNED_SHOP_RODS])
            val stowedRods = WorldInventoryCodec.decodeOwnedShopRods(prefs[KEY_STOWED_RODS])
                .filterTo(LinkedHashSet()) { it in ownedShopRods }
            val coins = (prefs[KEY_WORLD_COINS] ?: 0).coerceIn(0, WorldInventoryState.MAX_COINS)
            val baitCounts = WorldInventoryCodec.decodeBaitCounts(prefs[KEY_BAIT_INVENTORY])
            val selectedBait = WorldInventoryCodec.decodeSelectedBait(prefs[KEY_SELECTED_BAIT], baitCounts)
            val lastFreeBaitResetKey = prefs[KEY_LAST_FREE_BAIT_RESET_KEY] ?: ""
            val unlockedChibiPets = WorldInventoryCodec.decodeChibiPets(prefs[KEY_UNLOCKED_CHIBI_PETS])
            val activeChibiPets = WorldInventoryCodec.decodeChibiPets(prefs[KEY_ACTIVE_CHIBI_PETS])
                .filterTo(LinkedHashSet()) { it in unlockedChibiPets }
            val equippedId = WorldInventoryCodec.sanitizeEquippedId(
                rawId = prefs[KEY_EQUIPPED_ITEM_ID],
                hasFishingRod = hasRod,
                fishCounts = fishCounts,
                ownedShopRods = ownedShopRods,
                stowedRods = stowedRods
            )
            WorldPreferencesSnapshot(
                hdShaderLevel = HdShaderLevel.fromStorageValue(prefs[KEY_HD_SHADER_LEVEL]),
                reduceFlashing = prefs[KEY_REDUCE_FLASHING] ?: false,
                reduceCameraShake = prefs[KEY_REDUCE_CAMERA_SHAKE] ?: false,
                leftHandedDpad = prefs[KEY_LEFT_HANDED_DPAD] ?: false,
                cinematicPostFxEnabled = prefs[KEY_CINEMATIC_POST_FX] ?: true,
                weatherOverrideMode = WeatherOverrideMode.fromStorageValue(prefs[KEY_WEATHER_OVERRIDE_MODE]),
                seasonOverrideMode = SeasonOverrideMode.fromStorageValue(prefs[KEY_SEASON_OVERRIDE_MODE]),
                seasonAnchorEpochMs = prefs[KEY_SEASON_ANCHOR_EPOCH_MS] ?: 0L,
                inventoryState = WorldInventoryState(
                    hasFishingRod = hasRod,
                    equippedItemId = equippedId,
                    fishCounts = fishCounts,
                    coins = coins,
                    ownedShopRods = ownedShopRods,
                    stowedRods = stowedRods,
                    baitCounts = baitCounts,
                    selectedBait = selectedBait,
                    lastFreeBaitResetKey = lastFreeBaitResetKey,
                    unlockedChibiPets = unlockedChibiPets,
                    activeChibiPets = activeChibiPets
                ),
                worldHeaderHiddenByDefault = prefs[KEY_WORLD_HEADER_HIDDEN_DEFAULT] ?: true,
                worldInventoryHiddenByDefault = prefs[KEY_WORLD_INVENTORY_HIDDEN_DEFAULT] ?: true,
                settingsLastTab = prefs[KEY_SETTINGS_LAST_TAB] ?: DEFAULT_SETTINGS_TAB_NAME
            )
        }

    /** Menyimpan pilihan tingkat HD Shader pengguna secara persisten. */
    suspend fun setHdShaderLevel(level: HdShaderLevel) {
        dataStore.edit { prefs ->
            prefs[KEY_HD_SHADER_LEVEL] = level.storageValue
        }
    }

    /** Menyimpan preferensi aksesibilitas redupkan kedipan. */
    suspend fun setReduceFlashing(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_REDUCE_FLASHING] = enabled
        }
    }

    /** Menyimpan preferensi aksesibilitas kurangi getaran kamera. */
    suspend fun setReduceCameraShake(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_REDUCE_CAMERA_SHAKE] = enabled
        }
    }

    /** Menyimpan preferensi tata letak D-Pad kidal. */
    suspend fun setLeftHandedDpad(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LEFT_HANDED_DPAD] = enabled
        }
    }

    /** Menyimpan opsi chromatic aberration & film grain sinematik pada level `MAX`. */
    suspend fun setCinematicPostFxEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_CINEMATIC_POST_FX] = enabled
        }
    }

    /** Menyimpan mode cuaca dinamis (`Auto / Cerah / Hujan`) untuk level `ULTRA` & `MAX`. */
    suspend fun setWeatherOverrideMode(mode: WeatherOverrideMode) {
        dataStore.edit { prefs ->
            prefs[KEY_WEATHER_OVERRIDE_MODE] = mode.storageValue
        }
    }

    /** Menyimpan mode pilihan musim (`Auto (2 hari) / Semi / Kemarau / Gugur / Salju`). */
    suspend fun setSeasonOverrideMode(mode: SeasonOverrideMode) {
        dataStore.edit { prefs ->
            prefs[KEY_SEASON_OVERRIDE_MODE] = mode.storageValue
        }
    }

    /**
     * Memastikan timestamp jangkar kalender musim 7-hari tertulis satu kali secara permanen
     * agar menutup HP atau memulai ulang aplikasi tidak pernah mengubah musim secara mendadak.
     */
    suspend fun ensureSeasonAnchorInitialized(nowEpochMs: Long): Long {
        var resolved = nowEpochMs
        dataStore.edit { prefs ->
            val existing = prefs[KEY_SEASON_ANCHOR_EPOCH_MS]
            if (existing != null && existing > 0L) {
                resolved = existing
            } else {
                prefs[KEY_SEASON_ANCHOR_EPOCH_MS] = nowEpochMs
                resolved = nowEpochMs
            }
        }
        return resolved
    }

    /** Menyimpan seluruh status kotak Inventory (pancingan, joran toko, koin, stok umpan, & ikan) secara atomik. */
    suspend fun setInventoryState(inventory: WorldInventoryState) {
        dataStore.edit { prefs ->
            prefs[KEY_HAS_FISHING_ROD] = inventory.hasFishingRod
            prefs[KEY_EQUIPPED_ITEM_ID] = inventory.equippedItem.itemId
            prefs[KEY_FISH_INVENTORY] = WorldInventoryCodec.encodeFishCounts(inventory.fishCounts)
            prefs[KEY_WORLD_COINS] = inventory.coins.coerceIn(0, WorldInventoryState.MAX_COINS)
            prefs[KEY_OWNED_SHOP_RODS] = WorldInventoryCodec.encodeOwnedShopRods(inventory.ownedShopRods)
            prefs[KEY_STOWED_RODS] = WorldInventoryCodec.encodeOwnedShopRods(inventory.stowedRods)
            prefs[KEY_BAIT_INVENTORY] = WorldInventoryCodec.encodeBaitCounts(inventory.baitCounts)
            prefs[KEY_SELECTED_BAIT] = inventory.selectedBait.itemId
            prefs[KEY_LAST_FREE_BAIT_RESET_KEY] = inventory.lastFreeBaitResetKey
            prefs[KEY_UNLOCKED_CHIBI_PETS] = WorldInventoryCodec.encodeChibiPets(inventory.unlockedChibiPets)
            prefs[KEY_ACTIVE_CHIBI_PETS] = WorldInventoryCodec.encodeChibiPets(inventory.activeChibiPets)
        }
    }

    /** Menyimpan preferensi apakah header HUD dunia mulai tersembunyi secara default. */
    suspend fun setWorldHeaderHiddenByDefault(hidden: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_WORLD_HEADER_HIDDEN_DEFAULT] = hidden
        }
    }

    /** Menyimpan preferensi apakah kotak Inventory dunia mulai tersembunyi (tab panah ▲) secara default. */
    suspend fun setWorldInventoryHiddenByDefault(hidden: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_WORLD_INVENTORY_HIDDEN_DEFAULT] = hidden
        }
    }

    /** Menyimpan nama tab terakhir yang dibuka pengguna di layar Pengaturan Hub. */
    suspend fun setSettingsLastTab(tabName: String) {
        dataStore.edit { prefs ->
            prefs[KEY_SETTINGS_LAST_TAB] = tabName
        }
    }

    override fun close() {
        ownedScope?.cancel()
    }

    companion object {
        const val DEFAULT_SETTINGS_TAB_NAME = "GRAFIK"
        private const val TAG = "WorldPrefsDataStore"
        private const val STORE_FILE_NAME = "roxterm_world_prefs.preferences_pb"
        private val KEY_HD_SHADER_LEVEL = stringPreferencesKey("hd_shader_level")
        private val KEY_REDUCE_FLASHING = booleanPreferencesKey("reduce_flashing")
        private val KEY_REDUCE_CAMERA_SHAKE = booleanPreferencesKey("reduce_camera_shake")
        private val KEY_LEFT_HANDED_DPAD = booleanPreferencesKey("left_handed_dpad")
        private val KEY_CINEMATIC_POST_FX = booleanPreferencesKey("cinematic_post_fx_enabled")
        private val KEY_WEATHER_OVERRIDE_MODE = stringPreferencesKey("weather_override_mode")
        private val KEY_SEASON_OVERRIDE_MODE = stringPreferencesKey("season_override_mode")
        private val KEY_SEASON_ANCHOR_EPOCH_MS = longPreferencesKey("season_anchor_epoch_ms")
        private val KEY_HAS_FISHING_ROD = booleanPreferencesKey("world_has_fishing_rod")
        private val KEY_EQUIPPED_ITEM_ID = stringPreferencesKey("world_equipped_item_id")
        private val KEY_FISH_INVENTORY = stringPreferencesKey("world_fish_inventory")
        private val KEY_WORLD_COINS = intPreferencesKey("world_coins")
        private val KEY_OWNED_SHOP_RODS = stringPreferencesKey("world_owned_shop_rods")
        private val KEY_STOWED_RODS = stringPreferencesKey("world_stowed_rods")
        private val KEY_BAIT_INVENTORY = stringPreferencesKey("world_bait_inventory")
        private val KEY_SELECTED_BAIT = stringPreferencesKey("world_selected_bait")
        private val KEY_LAST_FREE_BAIT_RESET_KEY = stringPreferencesKey("world_last_free_bait_reset_key")
        private val KEY_UNLOCKED_CHIBI_PETS = stringPreferencesKey("world_unlocked_chibi_pets")
        private val KEY_ACTIVE_CHIBI_PETS = stringPreferencesKey("world_active_chibi_pets")
        private val KEY_WORLD_HEADER_HIDDEN_DEFAULT = booleanPreferencesKey("world_header_hidden_default")
        private val KEY_WORLD_INVENTORY_HIDDEN_DEFAULT = booleanPreferencesKey("world_inventory_hidden_default")
        private val KEY_SETTINGS_LAST_TAB = stringPreferencesKey("settings_last_tab")

        private fun createDataStore(
            produceFile: () -> File,
            dispatchers: AppDispatchers,
            externalScope: CoroutineScope?
        ): Pair<DataStore<Preferences>, CoroutineScope?> {
            val ownScope = if (externalScope == null) {
                CoroutineScope(SupervisorJob() + dispatchers.io)
            } else {
                null
            }
            val effectiveScope = externalScope ?: ownScope ?: CoroutineScope(SupervisorJob() + dispatchers.io)
            val store = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { error ->
                    SafeLogger.w(TAG, "DataStore world preferences korup, reset ke default", error)
                    emptyPreferences()
                },
                scope = effectiveScope,
                produceFile = produceFile
            )
            return store to ownScope
        }
    }
}
