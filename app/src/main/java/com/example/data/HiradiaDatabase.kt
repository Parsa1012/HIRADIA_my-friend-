package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProjectEntity::class, ExportRecordEntity::class],
    version = 2,
    exportSchema = false
)
abstract class HiradiaDatabase : RoomDatabase() {
    abstract fun hiradiaDao(): HiradiaDao

    companion object {
        @Volatile
        private var INSTANCE: HiradiaDatabase? = null

        fun getInstance(context: Context): HiradiaDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HiradiaDatabase::class.java,
                    "hiradia_academic.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
