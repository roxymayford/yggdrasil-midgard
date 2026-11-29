package com.roxymayford.roxterm.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.text.OutboxPathValidator
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.ExportPreferencesState
import com.roxymayford.roxterm.domain.model.OutboxPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * Penyimpanan persisten preferensi fitur Export/Outbox (tampilkan file tersembunyi,
 * segarkan otomatis 30 dtk, peringatan sensitif/berisiko, verifikasi SHA-256, dan allowlist folder proyek)
 * menggunakan Jetpack DataStore Preferences.
 */
class ExportPreferencesDataStore private constructor(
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

    /**
     * Aliran reaktif snapshot [ExportPreferencesState] dari penyimpanan lokal.
     */
    val preferencesFlow: Flow<ExportPreferencesState> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "I/O failure reading export preferences; falling back to defaults", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            decodePreferences(prefs[KEY_PREFERENCES_JSON])
        }

    /**
     * Mengambil snapshot preferensi export saat ini secara sinkron di IO dispatcher.
     */
    suspend fun getPreferencesSnapshot(): ExportPreferencesState = withContext(dispatchers.io) {
        preferencesFlow.first()
    }

    /**
     * Memperbarui toggle preferensi export yang tidak null secara atomik.
     */
    suspend fun updatePreferences(
        showHiddenFiles: Boolean? = null,
        autoRefreshEnabled: Boolean? = null,
        warnSensitiveAndRisky: Boolean? = null,
        verifySha256: Boolean? = null,
        savePerAgentSubfolder: Boolean? = null,
        networkPolicy: DownloadNetworkPolicy? = null
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodePreferences(prefs[KEY_PREFERENCES_JSON])
                val updated = current.copy(
                    showHiddenFiles = showHiddenFiles ?: current.showHiddenFiles,
                    autoRefreshEnabled = autoRefreshEnabled ?: current.autoRefreshEnabled,
                    warnSensitiveAndRisky = warnSensitiveAndRisky ?: current.warnSensitiveAndRisky,
                    verifySha256 = verifySha256 ?: current.verifySha256,
                    savePerAgentSubfolder = savePerAgentSubfolder ?: current.savePerAgentSubfolder,
                    networkPolicy = networkPolicy ?: current.networkPolicy
                )
                prefs[KEY_PREFERENCES_JSON] = encodePreferences(updated)
            }
        }
    }

    /**
     * Memvalidasi dan menambahkan folder proyek allowlist di bawah [homeRealPath] (`$HOME/...`).
     */
    suspend fun addAllowedProjectRoot(
        rawPath: String,
        homeRealPath: String
    ): Result<String> = withContext(dispatchers.io) {
        val normalized = runCatching {
            OutboxPathValidator.normalizeAllowlistProjectRoot(
                rawInput = rawPath,
                homeRealPath = homeRealPath
            )
        }.getOrElse { error ->
            return@withContext Result.failure(error)
        }

        dataStore.edit { prefs ->
            val current = decodePreferences(prefs[KEY_PREFERENCES_JSON])
            val merged = (current.allowedProjectRoots + normalized)
                .distinct()
                .take(OutboxPolicy.MAX_ALLOWLIST_ROOTS)
            prefs[KEY_PREFERENCES_JSON] = encodePreferences(
                current.copy(allowedProjectRoots = merged)
            )
        }
        Result.success(normalized)
    }

    /**
     * Menghapus satu folder proyek dari daftar allowlist.
     */
    suspend fun removeAllowedProjectRoot(pathToRemove: String) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodePreferences(prefs[KEY_PREFERENCES_JSON])
                val updated = current.allowedProjectRoots.filterNot { it == pathToRemove }
                prefs[KEY_PREFERENCES_JSON] = encodePreferences(
                    current.copy(allowedProjectRoots = updated)
                )
            }
        }
    }

    /**
     * Menutup scope internal jika instans dibuat langsung dari [Context].
     */
    fun close() {
        ownedScope?.cancel()
    }

    private fun decodePreferences(rawJson: String?): ExportPreferencesState {
        if (rawJson.isNullOrBlank()) return ExportPreferencesState()
        return runCatching {
            jsonCodec.decodeFromString<ExportPreferencesState>(rawJson)
        }.getOrElse { error ->
            SafeLogger.w(TAG, "Failed to decode export preferences JSON; falling back to defaults", error)
            ExportPreferencesState()
        }
    }

    private fun encodePreferences(state: ExportPreferencesState): String {
        return jsonCodec.encodeToString(ExportPreferencesState.serializer(), state)
    }

    private data class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope
    )

    companion object {
        private const val TAG = "ExportPrefsDataStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_export_preferences.preferences_pb"
        private val KEY_PREFERENCES_JSON = stringPreferencesKey("export_preferences_json")

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun createOwnedStore(
            context: Context,
            dispatchers: AppDispatchers,
            fileName: String
        ): StoreHolder {
            val appCtx = context.applicationContext
            val owned = CoroutineScope(SupervisorJob() + dispatchers.io)
            val dataStore = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { error ->
                    SafeLogger.w(TAG, "Corrupted export preferences detected; resetting", error)
                    emptyPreferences()
                },
                scope = owned,
                produceFile = { File(appCtx.filesDir, "datastore/$fileName") }
            )
            return StoreHolder(dataStore = dataStore, ownedScope = owned)
        }
    }
}
