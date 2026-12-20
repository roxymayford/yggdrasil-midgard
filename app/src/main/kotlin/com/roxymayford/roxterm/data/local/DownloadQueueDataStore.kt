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
import com.roxymayford.roxterm.domain.model.DownloadErrorCode
import com.roxymayford.roxterm.domain.model.DownloadState
import com.roxymayford.roxterm.domain.model.DownloadTaskItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

@Serializable
private data class DownloadQueueSnapshot(
    val schemaVersion: Int = 1,
    val items: List<DownloadTaskItem> = emptyList()
)

/**
 * Penyimpanan persisten daftar antrean & riwayat unduhan Outbox ([DownloadTaskItem]) menggunakan
 * Jetpack DataStore Preferences agar progres, path `.part`, dan verifikasi SHA-256 bertahan
 * melewati *process death* maupun perpindahan jaringan.
 */
class DownloadQueueDataStore private constructor(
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

    val tasksFlow: Flow<List<DownloadTaskItem>> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "I/O failure reading download queue; falling back to empty", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
        }

    suspend fun getTasksSnapshot(): List<DownloadTaskItem> = withContext(dispatchers.io) {
        tasksFlow.first()
    }

    suspend fun enqueueTasks(newItems: List<DownloadTaskItem>) {
        if (newItems.isEmpty()) return
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
                val newIds = newItems.map { it.taskId }.toSet()
                val merged = (current.filterNot { it.taskId in newIds } + newItems)
                    .takeLast(MAX_STORED_ITEMS)
                prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = merged))
            }
        }
    }

    suspend fun upsertTask(item: DownloadTaskItem) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items.toMutableList()
                val idx = current.indexOfFirst { it.taskId == item.taskId }
                if (idx >= 0) {
                    current[idx] = item
                } else {
                    current.add(item)
                }
                prefs[KEY_QUEUE_JSON] = encodeSnapshot(
                    DownloadQueueSnapshot(items = current.takeLast(MAX_STORED_ITEMS))
                )
            }
        }
    }

    suspend fun markQueuedForRetry(
        taskId: String,
        forceBypassWifiOnly: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): DownloadTaskItem? = withContext(dispatchers.io) {
        var updatedItem: DownloadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val updated = current.map { item ->
                if (item.taskId == taskId && item.state != DownloadState.SAVED) {
                    val next = item.copy(
                        state = DownloadState.QUEUED,
                        forceBypassWifiOnly = item.forceBypassWifiOnly || forceBypassWifiOnly,
                        retryAttempt = 0,
                        errorCode = null,
                        errorMessage = null,
                        updatedAtEpochMs = nowMs
                    )
                    updatedItem = next
                    next
                } else {
                    item
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = updated))
        }
        updatedItem
    }

    suspend fun markCancelled(
        taskId: String,
        reason: String = "Unduhan dibatalkan oleh pengguna.",
        nowMs: Long = System.currentTimeMillis()
    ): DownloadTaskItem? = withContext(dispatchers.io) {
        var cancelledItem: DownloadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val updated = current.map { item ->
                if (item.taskId == taskId && item.state != DownloadState.SAVED) {
                    val next = item.copy(
                        state = DownloadState.CANCELLED,
                        errorCode = DownloadErrorCode.CANCELLED,
                        errorMessage = reason,
                        updatedAtEpochMs = nowMs
                    )
                    cancelledItem = next
                    next
                } else {
                    item
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = updated))
        }
        cancelledItem
    }

    /**
     * Mengembalikan tugas yang terputus di tengah eksekusi (`DOWNLOADING`/`VERIFYING`) akibat
     * penghentian sistem/jaringan ke `QUEUED` sehingga `.part` dapat dilanjutkan otomatis.
     */
    suspend fun resetInterruptedActiveTasksToQueued(
        nowMs: Long = System.currentTimeMillis()
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
                var changed = false
                val updated = current.map { item ->
                    if (item.state == DownloadState.DOWNLOADING || item.state == DownloadState.VERIFYING) {
                        changed = true
                        item.copy(
                            state = DownloadState.QUEUED,
                            errorMessage = "Melanjutkan unduhan dari posisi .part tersimpan...",
                            updatedAtEpochMs = nowMs
                        )
                    } else {
                        item
                    }
                }
                if (changed) {
                    prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = updated))
                }
            }
        }
    }

    suspend fun removeTask(taskId: String): DownloadTaskItem? = withContext(dispatchers.io) {
        var removed: DownloadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val next = ArrayList<DownloadTaskItem>(current.size)
            for (item in current) {
                if (item.taskId == taskId) {
                    removed = item
                } else {
                    next.add(item)
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = next))
        }
        removed
    }

    /**
     * Membersihkan tugas antrean `CANCELLED` & `FAILED` (tetap menjaga `SAVED` di Riwayat Unduhan).
     */
    suspend fun clearFinishedQueueTasks(): List<DownloadTaskItem> = withContext(dispatchers.io) {
        val cleared = mutableListOf<DownloadTaskItem>()
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val remaining = ArrayList<DownloadTaskItem>(current.size)
            for (item in current) {
                if (item.state == DownloadState.CANCELLED || item.state == DownloadState.FAILED) {
                    cleared.add(item)
                } else {
                    remaining.add(item)
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = remaining))
        }
        cleared
    }

    /**
     * Menghapus seluruh catatan berkas `SAVED` dari tab Riwayat Unduhan (berkas di Downloads HP tidak ikut dihapus).
     */
    suspend fun clearSavedHistory(): Int = withContext(dispatchers.io) {
        var removedCount = 0
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val remaining = ArrayList<DownloadTaskItem>(current.size)
            for (item in current) {
                if (item.state == DownloadState.SAVED) {
                    removedCount += 1
                } else {
                    remaining.add(item)
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(DownloadQueueSnapshot(items = remaining))
        }
        removedCount
    }

    fun close() {
        ownedScope?.cancel()
    }

    private fun decodeSnapshot(rawJson: String?): DownloadQueueSnapshot {
        if (rawJson.isNullOrBlank()) return DownloadQueueSnapshot()
        return runCatching {
            jsonCodec.decodeFromString<DownloadQueueSnapshot>(rawJson)
        }.getOrElse { error ->
            SafeLogger.w(TAG, "Failed to decode download queue snapshot; resetting", error)
            DownloadQueueSnapshot()
        }
    }

    private fun encodeSnapshot(snapshot: DownloadQueueSnapshot): String {
        return jsonCodec.encodeToString(DownloadQueueSnapshot.serializer(), snapshot)
    }

    private data class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope
    )

    companion object {
        private const val TAG = "DownloadQueueStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_download_queue.preferences_pb"
        private const val MAX_STORED_ITEMS = 200
        private val KEY_QUEUE_JSON = stringPreferencesKey("download_queue_json")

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
                    SafeLogger.w(TAG, "Corrupted download queue detected; resetting", error)
                    emptyPreferences()
                },
                scope = owned,
                produceFile = { File(appCtx.filesDir, "datastore/$fileName") }
            )
            return StoreHolder(dataStore = dataStore, ownedScope = owned)
        }
    }
}
