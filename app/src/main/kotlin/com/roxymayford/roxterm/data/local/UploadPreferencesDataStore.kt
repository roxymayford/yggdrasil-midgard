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
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.AgentUploadConfig
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.UploadPreferencesState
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
 * Penyimpanan persisten preferensi upload (template & auto-enter per agent, kebijakan jaringan,
 * serta opsi media) di perangkat menggunakan Jetpack DataStore Preferences.
 */
class UploadPreferencesDataStore private constructor(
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
     * Aliran reaktif snapshot [UploadPreferencesState] dari penyimpanan lokal.
     */
    val preferencesFlow: Flow<UploadPreferencesState> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "I/O failure reading upload preferences; falling back to defaults", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            decodePreferences(prefs[KEY_PREFERENCES_JSON])
        }

    /**
     * Mengambil snapshot preferensi upload saat ini secara sinkron di IO dispatcher.
     */
    suspend fun getPreferencesSnapshot(): UploadPreferencesState = withContext(dispatchers.io) {
        preferencesFlow.first()
    }

    /**
     * Memperbarui konfigurasi template, `Auto-Enter`, dan penanda data tak tepercaya untuk satu sesi agent.
     */
    suspend fun updateAgentConfig(config: AgentUploadConfig) {
        val cleanSession = config.sessionName.trim()
        if (cleanSession.isEmpty()) return

        val sanitizedTemplate = if (config.customTemplate.isBlank()) {
            AgentUploadConfig.DEFAULT_CUSTOM_TEMPLATE
        } else {
            ShellQuoteEscaper.sanitizeCustomUploadTemplate(config.customTemplate)
        }

        val normalized = config.copy(
            sessionName = cleanSession,
            customTemplate = sanitizedTemplate
        )

        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodePreferences(prefs[KEY_PREFERENCES_JSON])
                val updatedMap = current.perAgentConfigs.toMutableMap()
                updatedMap[cleanSession] = normalized
                prefs[KEY_PREFERENCES_JSON] = encodePreferences(
                    current.copy(perAgentConfigs = updatedMap)
                )
            }
        }
    }

    /**
     * Memperbarui pengaturan default global untuk upload baru.
     */
    suspend fun updateGlobalDefaults(
        defaultPreset: AgentUploadPreset? = null,
        defaultAutoEnter: Boolean? = null,
        networkPolicy: UploadNetworkPolicy? = null,
        resizeImages1568: Boolean? = null,
        stripExifAndGps: Boolean? = null
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodePreferences(prefs[KEY_PREFERENCES_JSON])
                val updated = current.copy(
                    defaultPreset = defaultPreset ?: current.defaultPreset,
                    defaultAutoEnter = defaultAutoEnter ?: current.defaultAutoEnter,
                    networkPolicy = networkPolicy ?: current.networkPolicy,
                    resizeImages1568 = resizeImages1568 ?: current.resizeImages1568,
                    stripExifAndGps = stripExifAndGps ?: current.stripExifAndGps
                )
                prefs[KEY_PREFERENCES_JSON] = encodePreferences(updated)
            }
        }
    }

    /**
     * Menutup scope internal jika instans dibuat langsung dari [Context].
     */
    fun close() {
        ownedScope?.cancel()
    }

    private fun decodePreferences(rawJson: String?): UploadPreferencesState {
        if (rawJson.isNullOrBlank()) return UploadPreferencesState()
        return runCatching {
            jsonCodec.decodeFromString<UploadPreferencesState>(rawJson)
        }.getOrElse { error ->
            SafeLogger.w(TAG, "Failed to decode upload preferences JSON; falling back to defaults", error)
            UploadPreferencesState()
        }
    }

    private fun encodePreferences(state: UploadPreferencesState): String {
        return jsonCodec.encodeToString(UploadPreferencesState.serializer(), state)
    }

    private data class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope
    )

    companion object {
        private const val TAG = "UploadPrefsDataStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_upload_preferences.preferences_pb"
        private val KEY_PREFERENCES_JSON = stringPreferencesKey("upload_preferences_json")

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
                    SafeLogger.w(TAG, "Corrupted upload preferences detected; resetting", error)
                    emptyPreferences()
                },
                scope = owned,
                produceFile = { File(appCtx.filesDir, "datastore/$fileName") }
            )
            return StoreHolder(dataStore = dataStore, ownedScope = owned)
        }
    }
}
