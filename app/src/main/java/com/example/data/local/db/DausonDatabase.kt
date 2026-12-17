package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MediaAssetEntity::class,
        ProjectMediaCrossRef::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class DausonDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun mediaAssetDao(): MediaAssetDao

    companion object {
        private const val DB_NAME = "dauson_studio_v1.db"

        fun create(context: Context): DausonDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                DausonDatabase::class.java,
                DB_NAME,
            ).build()
    }
}
