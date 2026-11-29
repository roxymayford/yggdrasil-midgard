package com.roxymayford.roxterm.data.local.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Basis data lokal SQLite Room untuk asisten Royal Butler (daftar To-Do, antrean agent,
 * progres XP/Gems/Streak, dan jadwal ringkasan harian).
 */
@Database(
    entities = [
        ButlerTodoEntity::class,
        ButlerProfileEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ButlerDatabase : RoomDatabase() {

    abstract fun todoDao(): ButlerTodoDao

    abstract fun profileDao(): ButlerProfileDao

    companion object {
        private const val DATABASE_NAME = "roxterm_butler.db"

        /**
         * Membuka instans [ButlerDatabase] milik aplikasi.
         */
        fun create(context: Context): ButlerDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                ButlerDatabase::class.java,
                DATABASE_NAME
            ).build()
        }
    }
}
