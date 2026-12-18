package com.example.camscanner.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CameraScannerDao {

    @Query("SELECT * FROM saved_cameras ORDER BY updatedAtMs DESC")
    fun observeSavedCameras(): Flow<List<SavedCameraEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedCamera(camera: SavedCameraEntity)

    @Query("DELETE FROM saved_cameras WHERE ip = :ip")
    suspend fun deleteSavedCamera(ip: String)

    @Query("SELECT * FROM scan_history ORDER BY timestampMs DESC LIMIT 100")
    fun observeScanHistory(): Flow<List<ScanHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanHistory(history: ScanHistoryEntity): Long

    @Query("DELETE FROM scan_history WHERE id = :id")
    suspend fun deleteScanHistory(id: Long)
}
