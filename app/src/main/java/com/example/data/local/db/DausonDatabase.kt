package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MediaAssetEntity::class,
        ProjectMediaCrossRef::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class DausonDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun mediaAssetDao(): MediaAssetDao

    companion object {
        private const val DB_NAME = "dauson_studio_v1.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN status TEXT NOT NULL DEFAULT 'DRAFT'"
                )
            }
        }

        fun create(context: Context): DausonDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                DausonDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
