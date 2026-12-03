package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ContainerEntity::class, WindowsAppEntity::class, InputProfileEntity::class],
    version = 2,
    exportSchema = false
)
abstract class WinCoreDatabase : RoomDatabase() {
    abstract fun containerDao(): ContainerDao
    abstract fun windowsAppDao(): WindowsAppDao
    abstract fun inputProfileDao(): InputProfileDao

    companion object {
        @Volatile
        private var INSTANCE: WinCoreDatabase? = null

        fun getInstance(context: Context): WinCoreDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WinCoreDatabase::class.java,
                    "wincore_database.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
