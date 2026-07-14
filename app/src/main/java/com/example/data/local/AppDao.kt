package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM pending_readings ORDER BY timestamp DESC")
    fun getAllReadings(): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM pending_readings ORDER BY timestamp DESC")
    suspend fun getAllReadingsList(): List<ReadingEntity>

    @Query("SELECT * FROM pending_readings WHERE synced = 0 ORDER BY createdAt ASC")
    suspend fun getPendingReadings(): List<ReadingEntity>

    @Query("SELECT COUNT(*) FROM pending_readings WHERE synced = 0")
    fun getPendingReadingsCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReading(reading: ReadingEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReadings(readings: List<ReadingEntity>)

    @Update
    suspend fun updateReading(reading: ReadingEntity)

    @Update
    suspend fun updateReadings(readings: List<ReadingEntity>)

    @Query("DELETE FROM pending_readings WHERE synced = 1")
    suspend fun clearSyncedReadings()

    // Devices Cache
    @Query("SELECT * FROM devices_cache ORDER BY lastSeen DESC")
    fun getCachedDevices(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices_cache ORDER BY lastSeen DESC")
    suspend fun getCachedDevicesList(): List<DeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevice(device: DeviceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevices(devices: List<DeviceEntity>)

    @Query("DELETE FROM devices_cache")
    suspend fun clearCachedDevices()

    @androidx.room.Transaction
    suspend fun replaceCachedDevices(devices: List<DeviceEntity>) {
        clearCachedDevices()
        insertDevices(devices)
    }

    // Sessions
    @Query("SELECT * FROM session_log ORDER BY timestamp DESC")
    fun getSessionLogs(): Flow<List<SessionLogEntity>>

    @Insert
    suspend fun insertSessionLog(log: SessionLogEntity)

    @Query("DELETE FROM pending_readings")
    suspend fun deleteAllReadings()

    @Query("DELETE FROM pending_readings WHERE synced = 0")
    suspend fun deletePendingReadings()

    @Query("DELETE FROM session_log")
    suspend fun deleteAllSessionLogs()
}
