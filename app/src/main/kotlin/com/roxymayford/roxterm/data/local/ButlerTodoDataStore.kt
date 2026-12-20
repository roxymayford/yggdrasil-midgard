package com.roxymayford.roxterm.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.domain.model.ButlerTodoLogic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val CURRENT_SCHEMA_VERSION = 1

@Serializable
private data class ButlerTodoEnvelope(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val items: List<ButlerTodoItem> = emptyList()
)

/**
 * Penyimpanan lokal persisten berbasis Preferences DataStore untuk daftar To-Do & reminder Butler.
 * Bersifat offline-first agar tetap aktif sebelum atau tanpa koneksi SSH.
 */
class ButlerTodoDataStore private constructor(
    private val dataStore: DataStore<Preferences>,
    private val dispatchers: AppDispatchers,
    private val ownedExecutor: ExecutorService?
) : Closeable {

    constructor(
        context: Context,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        produceFile = {
            File(context.applicationContext.filesDir, "butler/$DATASTORE_FILE_NAME").also { file ->
                file.parentFile?.mkdirs()
            }
        },
        dispatchers = dispatchers,
        scope = null
    )

    internal constructor(
        produceFile: () -> File,
        dispatchers: AppDispatchers = DefaultAppDispatchers,
        scope: CoroutineScope? = null
    ) : this(
        dataStoreFactory = createOwnedDataStore(produceFile, scope),
        dispatchers = dispatchers
    )

    internal constructor(
        dataStore: DataStore<Preferences>,
        dispatchers: AppDispatchers = DefaultAppDispatchers
    ) : this(
        dataStore = dataStore,
        dispatchers = dispatchers,
        ownedExecutor = null
    )

    private constructor(
        dataStoreFactory: Pair<DataStore<Preferences>, ExecutorService?>,
        dispatchers: AppDispatchers
    ) : this(
        dataStore = dataStoreFactory.first,
        dispatchers = dispatchers,
        ownedExecutor = dataStoreFactory.second
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * Aliran reaktif daftar seluruh To-Do mentah yang tersimpan pada disk.
     */
    val todosFlow: Flow<List<ButlerTodoItem>> = dataStore.data
        .map { prefs -> decodeItems(prefs[KEY_TODOS_JSON]) }
        .flowOn(dispatchers.io)

    /**
     * Mengambil snapshot terbaru daftar To-Do saat ini secara sinkron-korutin.
     */
    suspend fun getTodosSnapshot(): List<ButlerTodoItem> = withContext(dispatchers.io) {
        decodeItems(dataStore.data.first()[KEY_TODOS_JSON])
    }

    /**
     * Menambahkan item To-Do baru atau memperbarui item dengan `id` yang sama.
     */
    suspend fun upsertTodo(item: ButlerTodoItem) {
        val sanitized = item.copy(
            title = ButlerTodoLogic.sanitizeTitle(item.title),
            notes = ButlerTodoLogic.sanitizeNotes(item.notes),
            linkedAgent = ButlerTodoLogic.sanitizeLinkedAgent(item.linkedAgent)
        )
        require(sanitized.title.isNotEmpty()) { "Judul To-Do tidak boleh kosong" }

        updateItems { current ->
            val index = current.indexOfFirst { it.id == sanitized.id }
            if (index >= 0) {
                current.toMutableList().apply { set(index, sanitized) }
            } else {
                listOf(sanitized) + current
            }
        }
    }

    /**
     * Mengubah status selesai/aktif suatu item To-Do.
     */
    suspend fun setCompleted(id: String, completed: Boolean, nowEpochMs: Long): ButlerTodoItem? {
        var updatedItem: ButlerTodoItem? = null
        updateItems { current ->
            current.map { item ->
                if (item.id == id) {
                    item.copy(
                        completed = completed,
                        completedAtEpochMs = if (completed) nowEpochMs else null
                    ).also { updatedItem = it }
                } else {
                    item
                }
            }
        }
        return updatedItem
    }

    /**
     * Menunda jadwal reminder ke [newDueAtEpochMs] dan mengatur ulang penanda notifikasi agar berbunyi lagi.
     */
    suspend fun snoozeTodo(id: String, newDueAtEpochMs: Long): ButlerTodoItem? {
        var updatedItem: ButlerTodoItem? = null
        updateItems { current ->
            current.map { item ->
                if (item.id == id) {
                    item.copy(
                        dueAtEpochMs = newDueAtEpochMs,
                        completed = false,
                        completedAtEpochMs = null,
                        lastNotifiedDueAtMs = null
                    ).also { updatedItem = it }
                } else {
                    item
                }
            }
        }
        return updatedItem
    }

    /**
     * Menandai bahwa item dalam [ids] telah memicu notifikasi pada [notifiedAtEpochMs].
     */
    suspend fun markReminderNotified(ids: Collection<String>, notifiedAtEpochMs: Long) {
        if (ids.isEmpty()) return
        val targetSet = ids.toSet()
        updateItems { current ->
            current.map { item ->
                if (item.id in targetSet) {
                    val markStamp = maxOf(notifiedAtEpochMs, item.dueAtEpochMs ?: notifiedAtEpochMs)
                    item.copy(lastNotifiedDueAtMs = markStamp)
                } else {
                    item
                }
            }
        }
    }

    /**
     * Menghapus satu item To-Do berdasarkan [id].
     */
    suspend fun deleteTodo(id: String) {
        updateItems { current -> current.filterNot { it.id == id } }
    }

    /**
     * Menghapus seluruh item yang sudah berstatus selesai.
     */
    suspend fun clearCompleted(): Int {
        var removedCount = 0
        updateItems { current ->
            val kept = current.filterNot { it.completed }
            removedCount = current.size - kept.size
            kept
        }
        return removedCount
    }

    /**
     * Mengambil item jatuh tempo yang belum pernah memicu notifikasi untuk jadwal saat ini.
     */
    suspend fun getDueItemsNeedingNotification(nowEpochMs: Long): List<ButlerTodoItem> {
        return getTodosSnapshot().filter { ButlerTodoLogic.needsReminderNotification(it, nowEpochMs) }
    }

    private suspend fun updateItems(transform: (List<ButlerTodoItem>) -> List<ButlerTodoItem>) {
        withContext(dispatchers.io) {
            dataStore.edit { prefs ->
                val current = decodeItems(prefs[KEY_TODOS_JSON])
                val updated = transform(current)
                prefs[KEY_TODOS_JSON] = encodeItems(updated)
            }
        }
    }

    private fun decodeItems(rawJson: String?): List<ButlerTodoItem> {
        if (rawJson.isNullOrBlank()) {
            return emptyList()
        }
        return try {
            json.decodeFromString<ButlerTodoEnvelope>(rawJson).items
        } catch (e: SerializationException) {
            SafeLogger.w(TAG, "Corrupt butler todos JSON detected; resetting empty view", e)
            emptyList()
        } catch (e: IllegalArgumentException) {
            SafeLogger.w(TAG, "Invalid butler todos JSON structure detected; resetting empty view", e)
            emptyList()
        }
    }

    private fun encodeItems(items: List<ButlerTodoItem>): String {
        return json.encodeToString(
            ButlerTodoEnvelope.serializer(),
            ButlerTodoEnvelope(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                items = items
            )
        )
    }

    override fun close() {
        ownedExecutor?.shutdown()
    }

    companion object {
        private const val TAG = "ButlerTodoDataStore"
        private const val DATASTORE_FILE_NAME = "butler_todos.preferences_pb"
        private val KEY_TODOS_JSON = stringPreferencesKey("butler_todos_json")

        private fun createOwnedDataStore(
            produceFile: () -> File,
            externalScope: CoroutineScope?
        ): Pair<DataStore<Preferences>, ExecutorService?> {
            if (externalScope != null) {
                val store = PreferenceDataStoreFactory.create(
                    scope = externalScope,
                    produceFile = produceFile
                )
                return store to null
            }
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "roxterm-butler-datastore").apply { isDaemon = true }
            }
            val ownedScope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())
            val store = PreferenceDataStoreFactory.create(
                scope = ownedScope,
                produceFile = produceFile
            )
            return store to executor
        }
    }
}
