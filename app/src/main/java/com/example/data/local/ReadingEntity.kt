package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "pending_readings")
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val deviceIdentifier: String,
    val batchId: String? = null,
    val timestamp: String,
    val variable: String,
    val value: Double,
    val synced: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
