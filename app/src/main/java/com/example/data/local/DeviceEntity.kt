package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "devices_cache")
data class DeviceEntity(
    @PrimaryKey
    val deviceIdentifier: String,
    val name: String,
    val sublocation: String?,
    val machineType: String?,
    val isOnline: Boolean = false,
    val lastSeen: Long = System.currentTimeMillis()
)
