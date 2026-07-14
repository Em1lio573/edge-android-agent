package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "session_log")
data class SessionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val source: String, // usb, bluetooth, manual
    val deviceIdentifier: String,
    val rawJson: String,
    val parsed: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)
