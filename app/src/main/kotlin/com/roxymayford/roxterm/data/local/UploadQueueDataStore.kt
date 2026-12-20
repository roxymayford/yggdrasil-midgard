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
import com.roxymayford.roxterm.domain.model.UploadErrorCode
import com.roxymayford.roxterm.domain.model.UploadState
import com.roxymayford.roxterm.domain.model.UploadTaskItem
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
private data class UploadQueueSnapshot(
    val schemaVersion: Int = 1,
    val items: List<UploadTaskItem> = emptyList()
)

/**
 * Penyimpanan persisten daftar antrean unggahan ([UploadTaskItem]) di perangkat melalui
 * Jetpack DataStore Preferences agar progres, path `.part`, dan hash SHA-256 bertahan melewati
 * *process death* maupun perpindahan jaringan.
 */
class UploadQueueDataStore private constructor(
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
     * Aliran reaktif daftar seluruh item antrean upload (urut terbaru di atas / atau sesuai penyisipan).
     */
    val tasksFlow: Flow<List<UploadTaskItem>> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                SafeLogger.w(TAG, "I/O failure reading upload queue; falling back to empty", error)
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
        }

    /**
     * Mengambil potret antrean upload saat ini secara sinkron di IO dispatcher.
     */
    suspend fun getTasksSnapshot(): List<UploadTaskItem> = withContext(dispatchers.io) {
        tasksFlow.first()
    }

    /**
     * Memasukkan batch tugas baru ke antrean persisten (hingga maks 200 entri terbaru tetap terjaga).
     */
    suspend fun enqueueTasks(newItems: List<UploadTaskItem>) {
        if (newItems.isEmpty()) return
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
                val newIds = newItems.map { it.taskId }.toSet()
                val merged = (current.filterNot { it.taskId in newIds } + newItems)
                    .takeLast(MAX_STORED_ITEMS)
                prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = merged))
            }
        }
    }

    /**
     * Memperbarui satu entri tugas berdasarkan `taskId` (atau menyisipkannya bila belum ada).
     */
    suspend fun upsertTask(item: UploadTaskItem) {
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
                    UploadQueueSnapshot(items = current.takeLast(MAX_STORED_ITEMS))
                )
            }
        }
    }

    /**
     * Memperbarui sekumpulan tugas yang cocok dengan [taskIds] dalam satu transaksi atomik.
     */
    suspend fun updateTasksById(
        taskIds: Set<String>,
        transform: (UploadTaskItem) -> UploadTaskItem
    ) {
        if (taskIds.isEmpty()) return
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
                val updated = current.map { item ->
                    if (item.taskId in taskIds) transform(item) else item
                }
                prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = updated))
            }
        }
    }

    /**
     * Mengembalikan tugas gagal/dibatalkan/menunggu Wi-Fi menjadi [UploadState.QUEUED] agar siap di-resume.
     */
    suspend fun markQueuedForRetry(
        taskId: String,
        forceBypassWifiOnly: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): UploadTaskItem? = withContext(dispatchers.io) {
        var resultItem: UploadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val updated = current.map { item ->
                if (item.taskId == taskId) {
                    val next = item.copy(
                        state = UploadState.QUEUED,
                        forceBypassWifiOnly = item.forceBypassWifiOnly || forceBypassWifiOnly,
                        retryAttempt = 0,
                        errorMessage = null,
                        errorCode = null,
                        updatedAtEpochMs = nowMs
                    )
                    resultItem = next
                    next
                } else {
                    item
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = updated))
        }
        resultItem
    }

    /**
     * Menandai tugas dibatalkan oleh pengguna tanpa memblokir antrean lain.
     */
    suspend fun markCancelled(
        taskId: String,
        reason: String = "Unggahan dibatalkan oleh pengguna.",
        nowMs: Long = System.currentTimeMillis()
    ): UploadTaskItem? = withContext(dispatchers.io) {
        var cancelledItem: UploadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val updated = current.map { item ->
                if (item.taskId == taskId && item.state != UploadState.SENT_TO_CHAT) {
                    val next = item.copy(
                        state = UploadState.CANCELLED,
                        errorMessage = reason,
                        errorCode = UploadErrorCode.CANCELLED,
                        updatedAtEpochMs = nowMs
                    )
                    cancelledItem = next
                    next
                } else {
                    item
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = updated))
        }
        cancelledItem
    }

    /**
     * Memulihkan tugas yang terputus paksa akibat *process death* (`PREPARING`/`UPLOADING`/`VERIFYING`)
     * kembali menjadi `QUEUED` supaya dapat di-resume dari offset `.part`.
     */
    suspend fun resetInterruptedActiveTasksToQueued(
        nowMs: Long = System.currentTimeMillis()
    ) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
                var changed = false
                val updated = current.map { item ->
                    if (item.state == UploadState.PREPARING ||
                        item.state == UploadState.UPLOADING ||
                        item.state == UploadState.VERIFYING
                    ) {
                        changed = true
                        item.copy(
                            state = UploadState.QUEUED,
                            errorMessage = "Melanjutkan unggahan setelah jeda sistem...",
                            updatedAtEpochMs = nowMs
                        )
                    } else {
                        item
                    }
                }
                if (changed) {
                    prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = updated))
                }
            }
        }
    }

    /**
     * Menghapus satu item dari antrean dan mengembalikan salinan item yang dihapus untuk pembersihan staging.
     */
    suspend fun removeTask(taskId: String): UploadTaskItem? = withContext(dispatchers.io) {
        var removed: UploadTaskItem? = null
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val next = mutableListOf<UploadTaskItem>()
            for (item in current) {
                if (item.taskId == taskId) {
                    removed = item
                } else {
                    next.add(item)
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = next))
        }
        removed
    }

    /**
     * Membersihkan seluruh item yang sudah selesai (`SENT_TO_CHAT` dan `CANCELLED`).
     */
    suspend fun clearFinishedTasks(): List<UploadTaskItem> = withContext(dispatchers.io) {
        val cleared = mutableListOf<UploadTaskItem>()
        dataStore.edit { prefs ->
            val current = decodeSnapshot(prefs[KEY_QUEUE_JSON]).items
            val remaining = mutableListOf<UploadTaskItem>()
            for (item in current) {
                if (item.state == UploadState.SENT_TO_CHAT || item.state == UploadState.CANCELLED) {
                    cleared.add(item)
                } else {
                    remaining.add(item)
                }
            }
            prefs[KEY_QUEUE_JSON] = encodeSnapshot(UploadQueueSnapshot(items = remaining))
        }
        cleared
    }

    fun close() {
        ownedScope?.cancel()
    }

    private fun decodeSnapshot(rawJson: String?): UploadQueueSnapshot {
        if (rawJson.isNullOrBlank()) return UploadQueueSnapshot()
        return runCatching {
            jsonCodec.decodeFromString<UploadQueueSnapshot>(rawJson)
        }.getOrElse { error ->
            SafeLogger.w(TAG, "Failed to decode upload queue snapshot; resetting", error)
            UploadQueueSnapshot()
        }
    }

    private fun encodeSnapshot(snapshot: UploadQueueSnapshot): String {
        return jsonCodec.encodeToString(UploadQueueSnapshot.serializer(), snapshot)
    }

    private data class StoreHolder(
        val dataStore: DataStore<Preferences>,
        val ownedScope: CoroutineScope
    )

    companion object {
        private const val TAG = "UploadQueueDataStore"
        private const val DEFAULT_DATASTORE_FILE = "roxterm_upload_queue.preferences_pb"
        private const val MAX_STORED_ITEMS = 200
        private val KEY_QUEUE_JSON = stringPreferencesKey("upload_queue_json")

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
                    SafeLogger.w(TAG, "Corrupted upload queue detected; resetting", error)
                    emptyPreferences()
                },
                scope = owned,
                produceFile = { File(appCtx.filesDir, "datastore/$fileName") }
            )
            return StoreHolder(dataStore = dataStore, ownedScope = owned)
        }
    }
}
