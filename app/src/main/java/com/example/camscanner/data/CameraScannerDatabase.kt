package com.example.camscanner.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SavedCameraEntity::class, ScanHistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CameraScannerDatabase : RoomDatabase() {
    abstract fun cameraScannerDao(): CameraScannerDao

    companion object {
        @Volatile
        private var instance: CameraScannerDatabase? = null

        fun getInstance(context: Context): CameraScannerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CameraScannerDatabase::class.java,
                    "highway_eye_camera_scanner.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
