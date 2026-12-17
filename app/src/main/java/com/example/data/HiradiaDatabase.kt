package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, ExportRecordEntity::class],
    version = 3,
    exportSchema = false
)
abstract class HiradiaDatabase : RoomDatabase() {
    abstract fun hiradiaDao(): HiradiaDao

    companion object {
        @Volatile
        private var INSTANCE: HiradiaDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE export_records ADD COLUMN originalSizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE export_records ADD COLUMN compressionSavedPercent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE export_records SET originalSizeBytes = fileSizeBytes WHERE originalSizeBytes = 0")
            }
        }

        fun getInstance(context: Context): HiradiaDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HiradiaDatabase::class.java,
                    "hiradia_academic.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
