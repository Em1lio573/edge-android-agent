package com.example.data.repository

import android.util.Log
import com.example.data.local.AppDao
import com.example.data.local.PreferencesManager
import com.example.data.local.ReadingEntity
import com.example.data.remote.ApiClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SyncStats(
    val generated: Int = 0,
    val uploaded: Int = 0,
    val errors: Int = 0
)

class SyncRepository(
    private val appDao: AppDao,
    private val apiClient: ApiClient,
    private val prefs: PreferencesManager,
    private val mqttManager: com.example.data.remote.MqttManager
) {
    val pendingCount: Flow<Int> = appDao.getPendingReadingsCount()
    private val mqttMutex = Mutex()

    private val _stats = MutableStateFlow(SyncStats())
    val stats: StateFlow<SyncStats> = _stats.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

    fun log(message: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        val formatted = "[$time] $message"
        _logs.update { (listOf(formatted) + it).take(300) }
    }

    suspend fun clearPendingReadings() {
        appDao.deletePendingReadings()
        log("Todos los datos pendientes eliminados localmente 🗑️")
    }

    suspend fun factoryReset() {
        appDao.deleteAllReadings()
        appDao.deleteAllSessionLogs()
        appDao.clearCachedDevices()
        prefs.clearAll()
        _logs.value = emptyList()
        _stats.update { SyncStats() }
    }

    suspend fun getAllReadingsList(): List<ReadingEntity> {
        return appDao.getAllReadingsList()
    }

    suspend fun saveReading(reading: ReadingEntity) {
        // Save to DB initially with synced = false with trimmed device identifier
        val trimmedReading = reading.copy(synced = false, deviceIdentifier = reading.deviceIdentifier.trim())
        val insertedId = appDao.insertReading(trimmedReading)
        val insertedReading = trimmedReading.copy(id = insertedId.toInt())
        _stats.update { it.copy(generated = it.generated + 1) }
        log("Gen: +1 | variable: ${insertedReading.variable} = ${insertedReading.value}")

        if (prefs.mqttEnabled) {
            if (prefs.mqttDualMode) {
                // Dual Mode: Store & Forward
                triggerMqttForwardingBackground()
            } else {
                // Modo MQTT Directo (Sin Store & Forward persistido, intenta enviar en segundo plano)
                if (!mqttManager.isConnectionCooldownActive()) {
                    scope.launch {
                        try {
                            val success = mqttManager.publishReadingSync(insertedReading)
                            if (success) {
                                appDao.updateReading(insertedReading.copy(synced = true))
                                log("MQTT Directo: ${insertedReading.variable} enviado con éxito ✅")
                            } else {
                                log("MQTT Directo: Broker desconectado o cooldown activo ❌")
                            }
                        } catch (e: Exception) {
                            _stats.update { it.copy(errors = it.errors + 1) }
                            log("MQTT Directo Error [${insertedReading.variable}]: ${getMqttErrorDetail(e)} ❌")
                        }
                    }
                }
            }
        }
    }

    fun triggerMqttForwardingBackground() {
        if (!prefs.mqttEnabled || !prefs.mqttDualMode) return
        if (mqttManager.isConnectionCooldownActive()) {
            return // Skip connection attempts during cooldown silently to avoid UI-logs flooding / blocking
        }
        scope.launch {
            if (mqttMutex.tryLock()) {
                try {
                    val forwarded = forwardPendingMqttUnlocked()
                    if (forwarded > 0) {
                        log("MQTT S&F: ¡$forwarded lecturas acumuladas enviadas con éxito! ✅")
                    }
                } finally {
                    mqttMutex.unlock()
                }
            }
        }
    }

    suspend fun forwardPendingMqtt(): Int {
        if (!prefs.mqttEnabled || !prefs.mqttDualMode) return 0
        return mqttMutex.withLock {
            forwardPendingMqttUnlocked()
        }
    }

    private suspend fun forwardPendingMqttUnlocked(): Int {
        var totalSentCount = 0
        while (true) {
            val pending = appDao.getPendingReadings()
            if (pending.isEmpty()) break

            var sentCountInThisBatch = 0
            for (reading in pending) {
                if (mqttManager.isConnectionCooldownActive()) {
                    return totalSentCount
                }
                try {
                    val success = mqttManager.publishReadingSync(reading)
                    if (success) {
                        appDao.updateReading(reading.copy(synced = true))
                        sentCountInThisBatch++
                        totalSentCount++
                        _stats.update { it.copy(uploaded = it.uploaded + 1) }
                    } else {
                        log("MQTT S&F: Envío pausado. Broker desconectado.")
                        return totalSentCount
                    }
                } catch (e: Exception) {
                    _stats.update { it.copy(errors = it.errors + 1) }
                    log("MQTT S&F Error [${reading.variable}]: ${getMqttErrorDetail(e)}")
                    return totalSentCount
                }
            }
            if (sentCountInThisBatch == 0) {
                break
            }
        }
        return totalSentCount
    }

    private fun signContent(payload: String, secret: String): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    suspend fun syncPendingReadings(): String {
        val pending = appDao.getPendingReadings()
        if (pending.isEmpty()) {
            log("Sync skip: Sin lecturas pendientes para sincronizar")
            return "Nothing to sync"
        }

        val hmacSecret = prefs.hmacSecret
        if (hmacSecret.isNullOrBlank()) {
            val errDetail = "CONFIG_ERR: HMAC secret no configurado en ajustes"
            log("Sync error: $errDetail ❌")
            return errDetail
        }

        val groupedByDevice = pending.groupBy { it.deviceIdentifier }
        var resultMessage = "Sync successful"
        log("Sincronizando ${pending.size} lecturas pendientes en lotes...")

        for ((deviceId, deviceReadings) in groupedByDevice) {
            val chunks = deviceReadings.chunked(prefs.batchSize)
            
            for (chunk in chunks) {
                val batchId = UUID.randomUUID().toString()
                
                val groupedByTs = chunk.groupBy { it.timestamp }
                
                val payloadJson = JSONObject()
                payloadJson.put("device_identifier", deviceId.trim())
                payloadJson.put("batch_id", batchId)
                
                val readingsArray = JSONArray()
                for ((ts, vars) in groupedByTs) {
                    val readObj = JSONObject()
                    readObj.put("ts", ts)
                    val dataObj = JSONObject()
                    for (v in vars) {
                        dataObj.put(v.variable, v.value)
                    }
                    readObj.put("data", dataObj)
                    readingsArray.put(readObj)
                }
                
                payloadJson.put("readings", readingsArray)
                
                val payloadStr = payloadJson.toString()
                val signature = signContent(payloadStr, hmacSecret)
                
                val requestBody = payloadStr.toRequestBody("application/json".toMediaType())
                
                try {
                    val response = apiClient.apiService.syncEdgeData(signature, requestBody)
                    
                    if (response.isSuccessful) {
                        val syncedReadings = chunk.map { it.copy(synced = true, batchId = batchId) }
                        appDao.updateReadings(syncedReadings)
                        _stats.update { it.copy(uploaded = it.uploaded + chunk.size) }
                        log("Lote subido: ${chunk.size} lecturas (batchId=${batchId.take(8)}) ✅")
                    } else {
                        val errorStr = response.errorBody()?.string() ?: ""
                        resultMessage = "HTTP ${response.code()}: $errorStr"
                        _stats.update { it.copy(errors = it.errors + 1) }
                        log("Error HTTP en lote: ${getHttpErrorDetail(response.code(), errorStr)} ❌")
                        return resultMessage
                    }
                } catch (e: Exception) {
                    _stats.update { it.copy(errors = it.errors + 1) }
                    log("Error de red en lote: ${getNetworkErrorDetail(e)} ❌")
                    return "Error: ${e.message}"
                }
            }
        }
        log("Sincronización API completada con éxito. 🚀")
        return resultMessage
    }

    private fun getHttpErrorDetail(code: Int, errorBody: String): String {
        val category = when (code) {
            400 -> "400 Bad Request [Solicitud Incorrecta - Datos mal formados o firma inválida]"
            401 -> "401 Unauthorized [No Autorizado - Token de acceso incorrecto o expirado]"
            403 -> "403 Forbidden [Prohibido - Firma HMAC incorrecta, clave secreta inválida]"
            404 -> "404 Not Found [No Encontrado - Endpoint o recurso inexistente]"
            409 -> "409 Conflict [Conflicto - Lote o lote duplicado detectado]"
            422 -> "422 Unprocessable Entity [Error de Validación - Campos o tipos inválidos]"
            429 -> "429 Too Many Requests [Rate Limit - Límite de tráfico superado en el servidor]"
            500 -> "500 Internal Server Error [Falla del Servidor - Error interno en base de datos/API]"
            502 -> "502 Bad Gateway [Pasarela Incorrecta - Servidor apagado o caída intermedia]"
            503 -> "503 Service Unavailable [Servicio No Disponible - Sobrecarga temporal]"
            504 -> "504 Gateway Timeout [Tiempo de espera de Pasarela Agotado]"
            else -> "$code Error HTTP"
        }
        val preview = if (errorBody.length > 100) errorBody.take(100) + "..." else errorBody
        return "$category | Body: $preview"
    }

    private fun getNetworkErrorDetail(e: Throwable): String {
        val rootCause = e.cause ?: e
        val className = rootCause::class.java.simpleName
        val desc = when (rootCause) {
            is java.net.UnknownHostException -> "Servidor inalcanzable (DNS fallido/¿Falta de conexión real?)"
            is java.net.ConnectException -> "Conexión rechazada por el servidor o puerto cerrado"
            is java.net.SocketTimeoutException -> "Tiempo de espera de conexión agotado (Timeout de red)"
            is java.io.InterruptedIOException -> "Lectura/escritura de datos interrumpida o rebasó timeout"
            is javax.net.ssl.SSLHandshakeException -> "Falla de negociación SSL/TLS (Certificado SSL no confiable/inválido)"
            is java.io.IOException -> if (rootCause.message?.contains("Offline", ignoreCase = true) == true) "Modo Offline Activo (API bloqueada)" else "Error general de entrada/salida de red"
            else -> rootCause.message ?: "Error desconocido"
        }
        return "[$className] $desc (${rootCause.message})"
    }

    private fun getMqttErrorDetail(e: Throwable): String {
        return mqttManager.getMqttErrorDetail(e)
    }
}
