package com.roxymayford.roxterm.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.AgentReconciler
import com.roxymayford.roxterm.domain.model.AgentRosterEntry
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.ReconciliationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.io.IOException

/**
 * Penyimpanan lokal berbasis `PreferencesDataStore` untuk daftar agen, pilihan skin, varian palet,
 * dan status visibilitas ruangan 2D menggunakan serialisasi JSON deterministik.
 */
class RosterDataStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val ownedScope: CoroutineScope? = null
) : Closeable {

    private class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope?
    )

    private constructor(
        holder: StoreHolder,
        dispatchers: AppDispatchers
    ) : this(
        dataStore = holder.dataStore,
        dispatchers = dispatchers,
        ownedScope = holder.ownedScope
    )

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        fileName: String = DEFAULT_DATASTORE_FILE
    ) : this(
        holder = buildStore(
            produceFile = {
                File(context.applicationContext.filesDir, "datastore/$fileName").also { target ->
                    target.parentFile?.mkdirs()
                }
            },
            dispatchers = dispatchers,
            externalScope = null
        ),
        dispatchers = dispatchers
    )

    constructor(
        produceFile: () -> File,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        scope: CoroutineScope? = null
    ) : this(
        holder = buildStore(
            produceFile = {
                produceFile().also { target ->
                    target.parentFile?.mkdirs()
                }
            },
            dispatchers = dispatchers,
            externalScope = scope
        ),
        dispatchers = dispatchers
    )

    companion object {
        private const val TAG = "RosterDataStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_agent_roster.preferences_pb"
        private const val CURRENT_SCHEMA_VERSION = 1
        private val ROSTER_JSON_KEY = stringPreferencesKey("agent_roster_json")
        private val RATATOSKR_BUBBLE_HIDDEN_KEY = booleanPreferencesKey("ratatoskr_bubble_hidden")

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        /**
         * Membuat [RosterDataStore] dengan path DataStore standar aplikasi serta scope yang dapat ditutup.
         */
        fun create(
            context: Context,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            fileName: String = DEFAULT_DATASTORE_FILE
        ): RosterDataStore = RosterDataStore(
            context = context,
            dispatchers = dispatchers,
            fileName = fileName
        )

        /**
         * Membuat [RosterDataStore] dengan penyedia path file kustom (berguna untuk pengujian unit JVM).
         */
        fun create(
            produceFile: () -> File,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            scope: CoroutineScope? = null
        ): RosterDataStore = RosterDataStore(
            produceFile = produceFile,
            dispatchers = dispatchers,
            scope = scope
        )

        private fun buildStore(
            produceFile: () -> File,
            dispatchers: AppDispatchers,
            externalScope: CoroutineScope?
        ): StoreHolder {
            val owned = if (externalScope == null) {
                CoroutineScope(SupervisorJob() + dispatchers.io)
            } else {
                null
            }
            val targetScope = externalScope ?: owned ?: CoroutineScope(SupervisorJob() + dispatchers.io)
            return StoreHolder(
                dataStore = createDataStore(produceFile = produceFile, scope = targetScope),
                ownedScope = owned
            )
        }

        private fun createDataStore(
            produceFile: () -> File,
            scope: CoroutineScope
        ): DataStore<Preferences> {
            return PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { error ->
                    SafeLogger.w(TAG, "Corrupted roster preferences detected; resetting to empty", error)
                    emptyPreferences()
                },
                scope = scope,
                produceFile = produceFile
            )
        }
    }

    @Serializable
    private data class StoredRosterEnvelope(
        val version: Int = CURRENT_SCHEMA_VERSION,
        val entries: List<AgentRosterEntry> = emptyList()
    )

    /**
     * Aliran reaktif daftar [AgentRosterEntry] yang tersimpan lokal.
     */
    val entriesFlow: Flow<List<AgentRosterEntry>> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "Failed to read roster DataStore; emitting empty preferences", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> decodeEntries(prefs[ROSTER_JSON_KEY]) }
        .distinctUntilChanged()
        .flowOn(dispatchers.io)

    /**
     * Membaca daftar roster terkini satu kali di [AppDispatchers.io].
     */
    suspend fun loadRoster(): List<AgentRosterEntry> = withContext(dispatchers.io) {
        entriesFlow.first()
    }

    /**
     * Menyimpan seluruh daftar [entries] secara atomik ke dalam PreferencesDataStore.
     */
    suspend fun saveRoster(entries: List<AgentRosterEntry>) {
        withContext(dispatchers.io) {
            val encoded = encodeEntries(entries)
            dataStore.edit { prefs ->
                prefs[ROSTER_JSON_KEY] = encoded
            }
        }
    }

    /**
     * Merekonsiliasi roster tersimpan dengan daftar [liveSessions] secara atomik dan menyimpannya ke disk.
     */
    suspend fun reconcileAndSave(
        liveSessions: List<AgentSession>,
        nowEpochSeconds: Long = (System.currentTimeMillis() / 1_000L).coerceAtLeast(0L)
    ): ReconciliationResult = withContext(dispatchers.io) {
        var result: ReconciliationResult? = null
        dataStore.edit { prefs ->
            val current = decodeEntries(prefs[ROSTER_JSON_KEY])
            val reconciled = AgentReconciler.reconcile(
                persistedRoster = current,
                liveSessions = liveSessions,
                nowEpochSeconds = nowEpochSeconds
            )
            prefs[ROSTER_JSON_KEY] = encodeEntries(reconciled.updatedRoster)
            result = reconciled
        }
        result ?: AgentReconciler.reconcile(emptyList(), liveSessions, nowEpochSeconds)
    }

    /**
     * Memperbarui skin, varian palet, atau visibilitas ruangan untuk sesi [sessionName].
     */
    suspend fun updateEntryPreferences(
        sessionName: String,
        assignedSkin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null,
        isVisibleInRoom: Boolean? = null
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeEntries(prefs[ROSTER_JSON_KEY])
                val updated = AgentReconciler.updateEntryPreferences(
                    persistedRoster = current,
                    sessionName = sessionName,
                    assignedSkin = assignedSkin,
                    paletteVariant = paletteVariant,
                    isVisibleInRoom = isVisibleInRoom
                )
                prefs[ROSTER_JSON_KEY] = encodeEntries(updated)
            }
        }
    }

    /**
     * Memperbarui atau menyisipkan preferensi entri agen baru sebelum polling pertama berjalan.
     */
    suspend fun upsertEntryPreferences(
        sessionName: String,
        assignedSkin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null,
        isVisibleInRoom: Boolean? = null,
        preferredSlotIndex: Int? = null,
        workdir: String? = null,
        nowEpochSeconds: Long = (System.currentTimeMillis() / 1_000L).coerceAtLeast(0L)
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeEntries(prefs[ROSTER_JSON_KEY])
                val updated = AgentReconciler.upsertEntryPreferences(
                    persistedRoster = current,
                    sessionName = sessionName,
                    assignedSkin = assignedSkin,
                    paletteVariant = paletteVariant,
                    isVisibleInRoom = isVisibleInRoom,
                    preferredSlotIndex = preferredSlotIndex,
                    workdir = workdir,
                    nowEpochSeconds = nowEpochSeconds
                )
                prefs[ROSTER_JSON_KEY] = encodeEntries(updated)
            }
        }
    }

    /**
     * Aliran reaktif apakah bubble chat NPC Butler Ratatoskr sedang disembunyikan secara persisten.
     */
    val ratatoskrBubbleHiddenFlow: Flow<Boolean> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "Failed to read ratatoskrBubbleHiddenFlow; emitting false", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> prefs[RATATOSKR_BUBBLE_HIDDEN_KEY] ?: false }
        .distinctUntilChanged()
        .flowOn(dispatchers.io)

    /**
     * Menyimpan status sembunyikan/tampilkan bubble chat NPC Butler Ratatoskr secara persisten.
     */
    suspend fun setRatatoskrBubbleHidden(hidden: Boolean) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                prefs[RATATOSKR_BUBBLE_HIDDEN_KEY] = hidden
            }
        }
    }

    /**
     * Menandai sesi [sessionName] sebagai aktif kembali setelah dihidupkan ulang di server.
     */
    suspend fun markSessionRevived(
        sessionName: String,
        nowEpochSeconds: Long = (System.currentTimeMillis() / 1_000L).coerceAtLeast(0L)
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeEntries(prefs[ROSTER_JSON_KEY])
                val updated = AgentReconciler.markRevived(
                    persistedRoster = current,
                    sessionName = sessionName,
                    nowEpochSeconds = nowEpochSeconds
                )
                prefs[ROSTER_JSON_KEY] = encodeEntries(updated)
            }
        }
    }

    /**
     * Menghapus entri sesi secara eksplisit dari penyimpanan lokal.
     */
    suspend fun removeSession(sessionName: String) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeEntries(prefs[ROSTER_JSON_KEY])
                val updated = AgentReconciler.removeSession(current, sessionName)
                prefs[ROSTER_JSON_KEY] = encodeEntries(updated)
            }
        }
    }

    /**
     * Mengosongkan seluruh daftar roster tersimpan.
     */
    suspend fun clearAll() {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                prefs.remove(ROSTER_JSON_KEY)
            }
        }
    }

    override fun close() {
        ownedScope?.cancel()
    }

    private fun decodeEntries(rawJson: String?): List<AgentRosterEntry> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val envelope = json.decodeFromString(StoredRosterEnvelope.serializer(), rawJson)
            deduplicate(envelope.entries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            SafeLogger.w(TAG, "Failed to decode persisted agent roster JSON", e)
            emptyList()
        } catch (e: IllegalArgumentException) {
            SafeLogger.w(TAG, "Invalid persisted agent roster payload", e)
            emptyList()
        }
    }

    private fun encodeEntries(entries: List<AgentRosterEntry>): String {
        val normalized = deduplicate(entries)
        return json.encodeToString(
            StoredRosterEnvelope.serializer(),
            StoredRosterEnvelope(version = CURRENT_SCHEMA_VERSION, entries = normalized)
        )
    }

    private fun deduplicate(entries: List<AgentRosterEntry>): List<AgentRosterEntry> {
        if (entries.isEmpty()) return emptyList()
        val seen = HashSet<String>(entries.size)
        val result = ArrayList<AgentRosterEntry>(entries.size)
        for (entry in entries) {
            if (seen.add(entry.sessionName)) {
                result.add(entry)
            }
        }
        return result
    }
}
