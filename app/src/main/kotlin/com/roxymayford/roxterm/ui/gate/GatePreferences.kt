package com.roxymayford.roxterm.ui.gate

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.navigation.RoxRoutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Pilihan dunia pada gerbang awal **Bifröst Gate**.
 */
enum class GateRealm(val route: String) {
    YGGDRASIL(RoxRoutes.SETTINGS),
    MIDGARD(RoxRoutes.MIDGARD_HOME);

    companion object {
        fun fromStoredName(raw: String?): GateRealm? {
            if (raw.isNullOrBlank()) {
                return null
            }
            return entries.firstOrNull { it.name == raw }
        }
    }
}

/**
 * Snapshot preferensi pilihan dunia terakhir dan opsi auto-masuk dari DataStore.
 */
@Immutable
data class GatePreferencesState(
    val lastRealm: GateRealm? = null,
    val autoEnterLastRealm: Boolean = false
)

/**
 * Menentukan rute tujuan otomatis saat app dibuka pada Bifröst Gate.
 * Mengembalikan `null` bila auto-masuk nonaktif (default) atau belum pernah memilih dunia.
 */
fun resolveInitialGateAutoNavigation(state: GatePreferencesState): String? {
    if (!state.autoEnterLastRealm) {
        return null
    }
    return state.lastRealm?.route
}

/**
 * Penyimpanan preferensi **Bifröst Gate** (`lastRealm`, `autoEnterLastRealm`) berbasis Jetpack DataStore.
 */
class GatePreferencesDataStore private constructor(
    private val dataStore: DataStore<Preferences>,
    private val dispatchers: AppDispatchers,
    private val ownedScope: CoroutineScope?
) {

    constructor(
        dataStore: DataStore<Preferences>,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        dataStore = dataStore,
        dispatchers = dispatchers,
        ownedScope = null
    )

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        fileName: String = DEFAULT_DATASTORE_FILE
    ) : this(
        holder = createOwnedStore(context = context, dispatchers = dispatchers, fileName = fileName),
        dispatchers = dispatchers
    )

    private constructor(
        holder: StoreHolder,
        dispatchers: AppDispatchers
    ) : this(
        dataStore = holder.dataStore,
        dispatchers = dispatchers,
        ownedScope = holder.ownedScope
    )

    val preferencesFlow: Flow<GatePreferencesState> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "I/O failure reading gate preferences; falling back to defaults", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            GatePreferencesState(
                lastRealm = GateRealm.fromStoredName(prefs[KEY_LAST_REALM]),
                autoEnterLastRealm = prefs[KEY_AUTO_ENTER_LAST_REALM] ?: false
            )
        }

    suspend fun getSnapshot(): GatePreferencesState = withContext(dispatchers.io) {
        preferencesFlow.first()
    }

    suspend fun setLastRealm(realm: GateRealm) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                prefs[KEY_LAST_REALM] = realm.name
            }
        }
    }

    suspend fun setAutoEnterLastRealm(enabled: Boolean) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                prefs[KEY_AUTO_ENTER_LAST_REALM] = enabled
            }
        }
    }

    fun close() {
        ownedScope?.cancel()
    }

    private data class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope
    )

    companion object {
        private const val TAG = "GatePrefsDataStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_gate_preferences.preferences_pb"
        private val KEY_LAST_REALM = stringPreferencesKey("gate_last_realm")
        private val KEY_AUTO_ENTER_LAST_REALM = booleanPreferencesKey("gate_auto_enter_last_realm")

        private fun createOwnedStore(
            context: Context,
            dispatchers: AppDispatchers,
            fileName: String
        ): StoreHolder {
            val appCtx = context.applicationContext
            val owned = CoroutineScope(SupervisorJob() + dispatchers.io)
            val dataStore = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { error ->
                    SafeLogger.w(TAG, "Corrupted gate preferences detected; resetting", error)
                    emptyPreferences()
                },
                scope = owned,
                produceFile = { File(appCtx.filesDir, "datastore/$fileName") }
            )
            return StoreHolder(dataStore = dataStore, ownedScope = owned)
        }
    }
}
