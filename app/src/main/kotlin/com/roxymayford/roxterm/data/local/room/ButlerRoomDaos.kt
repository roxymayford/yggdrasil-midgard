package com.roxymayford.roxterm.data.local.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO akses tabel tugas To-Do Butler (`butler_todos`).
 */
@Dao
interface ButlerTodoDao {

    @Query("SELECT * FROM butler_todos")
    fun observeAll(): Flow<List<ButlerTodoEntity>>

    @Query("SELECT * FROM butler_todos")
    suspend fun getAllSnapshot(): List<ButlerTodoEntity>

    @Query("SELECT * FROM butler_todos WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ButlerTodoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ButlerTodoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ButlerTodoEntity>)

    @Query("DELETE FROM butler_todos WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM butler_todos WHERE completed = 1")
    suspend fun deleteCompleted(): Int

    @Query("DELETE FROM butler_todos")
    suspend fun deleteAll()

    @Query("SELECT MAX(queuePosition) FROM butler_todos WHERE linkedAgent = :agent AND taskStatus = 'QUEUED' AND completed = 0")
    suspend fun maxQueuePositionForAgent(agent: String): Int?
}

/**
 * DAO akses tabel profil tunggal Butler (`butler_profile`) untuk gamifikasi, briefing, dan stempel sync.
 */
@Dao
interface ButlerProfileDao {

    @Query("SELECT * FROM butler_profile WHERE id = 1 LIMIT 1")
    fun observeProfile(): Flow<ButlerProfileEntity?>

    @Query("SELECT * FROM butler_profile WHERE id = 1 LIMIT 1")
    suspend fun getProfile(): ButlerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ButlerProfileEntity)
}
