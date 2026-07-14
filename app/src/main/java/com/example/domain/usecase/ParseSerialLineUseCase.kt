package com.example.domain.usecase

import android.util.Log
import com.example.data.local.ReadingEntity
import org.json.JSONObject
import java.time.Instant

object ParseSerialLineUseCase {

    fun parseLine(line: String, deviceIdentifier: String): List<ReadingEntity> {
        val result = mutableListOf<ReadingEntity>()
        try {
            val json = JSONObject(line.trim())
            
            // Format 2: {"ts": "...", "data": {"temp": 25.4, "hum": 60.1}} (Wrapper format)
            if (json.has("data")) {
                val tsString = if (json.has("ts")) json.getString("ts") else Instant.now().toString()
                val dataObj = json.getJSONObject("data")
                dataObj.keys().forEach { key ->
                    result.add(
                        ReadingEntity(
                            deviceIdentifier = deviceIdentifier,
                            timestamp = tsString,
                            variable = key,
                            value = dataObj.getDouble(key)
                        )
                    )
                }
            } 
            // Format 1: {"temp": 25.4, "hum": 60.1} (Flat object with variables)
            else {
                val tsString = Instant.now().toString()
                json.keys().forEach { key ->
                    result.add(
                        ReadingEntity(
                            deviceIdentifier = deviceIdentifier,
                            timestamp = tsString,
                            variable = key,
                            value = json.getDouble(key)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("ParseSerial", "Failed to parse: $line")
        }
        return result
    }
}
