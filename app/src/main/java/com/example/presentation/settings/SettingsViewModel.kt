package com.example.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.di.AppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class ConnectionResult {
    object Success : ConnectionResult()
    data class Failure(val message: String) : ConnectionResult()
}

data class SettingsState(
    val serverUrl: String = "",
    val serverUrlError: String? = null,
    val connectionTestResult: ConnectionResult? = null,
    val testingConnection: Boolean = false,

    val batchSize: Int = 30,
    val syncIntervalSecs: Int = 30,
    val historyLimit: Int = 5000,

    val cacheMax: Int = 50000,
    val retentionDays: Int = 7,

    val baudRate: Int = 115200,
    val dataBits: Int = 8,
    val parity: String = "none",

    val userEmail: String = "",
    val userRole: String = "Usuario",

    val deviceToken: String = "",
    val hmacSecret: String = "",
    val targetDeviceIdentifier: String = "DISP-9999",

    val mqttEnabled: Boolean = false,
    val mqttDualMode: Boolean = false,
    val mqttBrokerUrl: String = "",
    val mqttTopic: String = "",
    val mqttClientId: String = "",
    val mqttUsername: String = "",
    val mqttPassword: String = ""
)

sealed class SettingsEvent {
    object LoggedOut : SettingsEvent()
    data class Saved(val field: String) : SettingsEvent()
}

class SettingsViewModel(private val appContainer: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsState())
    val uiState: StateFlow<SettingsState> = _uiState.asStateFlow()

    private val _eventFlow = MutableSharedFlow<SettingsEvent>()
    val eventFlow = _eventFlow.asSharedFlow()

    private val saveJobs = mutableMapOf<String, Job>()
    
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    init {
        loadSettings()
    }

    private fun loadSettings() {
        val prefs = appContainer.preferencesManager
        var email = ""
        var role = "Usuario"
        try {
            val userJsonStr = prefs.userJson
            if (userJsonStr != null) {
                val userObj = JSONObject(userJsonStr)
                email = userObj.optString("email", "")
                
                // Try snake_case and camelCase for boolean
                val isSuperAdmin = if (userObj.has("is_superadmin")) {
                    userObj.optBoolean("is_superadmin", false)
                } else {
                    userObj.optBoolean("isSuperAdmin", false)
                }
                
                val rawRole = prefs.activeRole
                role = when (rawRole) {
                    "company_admin", "admin" -> "Administrador de Organización"
                    "analyst" -> "Analista"
                    null -> if (isSuperAdmin) "Administrador / Superadmin" else "Usuario Estándar"
                    else -> rawRole.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.getDefault()) else it.toString() } 
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        _uiState.update {
            it.copy(
                serverUrl = prefs.serverUrl,
                batchSize = prefs.batchSize,
                syncIntervalSecs = prefs.syncIntervalSecs,
                historyLimit = prefs.historyLimit,
                cacheMax = prefs.cacheMax,
                retentionDays = prefs.retentionDays,
                baudRate = prefs.defaultBaudRate,
                dataBits = prefs.dataBits,
                parity = prefs.parity,
                userEmail = email,
                userRole = role,
                deviceToken = prefs.deviceToken ?: "",
                hmacSecret = prefs.hmacSecret ?: "",
                targetDeviceIdentifier = prefs.targetDeviceIdentifier,
                mqttEnabled = prefs.mqttEnabled,
                mqttDualMode = prefs.mqttDualMode,
                mqttBrokerUrl = prefs.mqttBrokerUrl,
                mqttTopic = prefs.mqttTopic,
                mqttClientId = prefs.mqttClientId,
                mqttUsername = prefs.mqttUsername,
                mqttPassword = prefs.mqttPassword
            )
        }
    }

    fun updateServerUrl(url: String) {
        val trimmedUrl = url.trim()
        val error = if (!trimmedUrl.startsWith("http://") && !trimmedUrl.startsWith("https://") || trimmedUrl.endsWith("/")) {
            "Formato inválido. Ejemplo: http://192.168.1.10:8000"
        } else {
            null
        }
        _uiState.update { it.copy(serverUrl = trimmedUrl, serverUrlError = error, connectionTestResult = null) }
        if (error == null) autoSave("server") { 
            appContainer.preferencesManager.serverUrl = trimmedUrl
            appContainer.apiClient.rebuild()
            emitEvent("Conexión al servidor")
        }
    }

    fun testConnection() {
        if (_uiState.value.serverUrlError != null) return
        
        _uiState.update { it.copy(testingConnection = true, connectionTestResult = null) }
        
        viewModelScope.launch {
            try {
                val url = _uiState.value.serverUrl + "/health"
                val request = Request.Builder().url(url).build()
                val response = kotlinx.coroutines.Dispatchers.IO.let {
                    kotlinx.coroutines.withContext(it) {
                        httpClient.newCall(request).execute()
                    }
                }
                
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: ""
                    if (body.contains("\"status\":\"ok\"")) {
                        _uiState.update { it.copy(connectionTestResult = ConnectionResult.Success) }
                    } else {
                        _uiState.update { it.copy(connectionTestResult = ConnectionResult.Failure("Respuesta incorrecta")) }
                    }
                } else {
                    _uiState.update { it.copy(connectionTestResult = ConnectionResult.Failure("Error: ${response.code}")) }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(connectionTestResult = ConnectionResult.Failure("Sin respuesta (timeout)")) }
            } finally {
                _uiState.update { it.copy(testingConnection = false) }
            }
        }
    }

    fun updateBatchSize(size: Int) {
        _uiState.update { it.copy(batchSize = size) }
        if (size in 5..500) {
            autoSave("batchSize") { 
                appContainer.preferencesManager.batchSize = size 
                emitEvent("Lecturas por batch")
            }
        }
    }

    fun updateSyncInterval(seconds: Int) {
        _uiState.update { it.copy(syncIntervalSecs = seconds) }
        if (seconds in 15..3600) {
            autoSave("syncInterval") { 
                appContainer.preferencesManager.syncIntervalSecs = seconds
                rescheduleSyncWorker(seconds)
                emitEvent("Intervalo entre sincronizaciones")
            }
        }
    }
    
    private fun rescheduleSyncWorker(intervalSecs: Int) {
        val constraints = androidx.work.Constraints.Builder()
            .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
            .build()
            
        val syncWorkRequest = androidx.work.OneTimeWorkRequestBuilder<com.example.service.SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(intervalSecs.toLong(), TimeUnit.SECONDS)
            .build()
            
        androidx.work.WorkManager.getInstance(appContainer.context).enqueueUniqueWork(
            "EdgeSyncWorker_Periodic",
            androidx.work.ExistingWorkPolicy.REPLACE,
            syncWorkRequest
        )
    }

    fun updateHistoryLimit(limit: Int) {
        _uiState.update { it.copy(historyLimit = limit) }
        if (limit in 100..10000) {
            autoSave("historyLimit") { 
                appContainer.preferencesManager.historyLimit = limit 
                emitEvent("Límite de historial")
            }
        }
    }

    fun updateCacheMax(max: Int) {
        _uiState.update { it.copy(cacheMax = max) }
        if (max in 1000..100000) {
            autoSave("cacheMax") { 
                appContainer.preferencesManager.cacheMax = max 
                emitEvent("Caché offline")
            }
        }
    }

    fun updateRetentionDays(days: Int) {
        _uiState.update { it.copy(retentionDays = days) }
        if (days in 1..30) {
            autoSave("retentionDays") { 
                appContainer.preferencesManager.retentionDays = days 
                emitEvent("Retención offline")
            }
        }
    }

    fun updateBaudRate(rate: Int) {
        _uiState.update { it.copy(baudRate = rate) }
        autoSave("baudRate") { 
            appContainer.preferencesManager.defaultBaudRate = rate 
            emitEvent("Baud rate")
        }
    }

    fun updateDataBits(bits: Int) {
        _uiState.update { it.copy(dataBits = bits) }
        autoSave("dataBits") { 
            appContainer.preferencesManager.dataBits = bits 
            emitEvent("Bits de datos")
        }
    }

    fun updateParity(p: String) {
        _uiState.update { it.copy(parity = p) }
        autoSave("parity") { 
            appContainer.preferencesManager.parity = p 
            emitEvent("Paridad")
        }
    }

    fun updateDeviceToken(token: String) {
        val cleanToken = token.trim().replace("\\s".toRegex(), "")
        _uiState.update { it.copy(deviceToken = cleanToken) }
        autoSave("deviceToken") {
            appContainer.preferencesManager.deviceToken = cleanToken
            emitEvent("Token de dispositivo")
        }
    }

    fun updateHmacSecret(secret: String) {
        val cleanSecret = secret.trim().replace("\\s".toRegex(), "")
        _uiState.update { it.copy(hmacSecret = cleanSecret) }
        autoSave("hmacSecret") {
            appContainer.preferencesManager.hmacSecret = cleanSecret
            emitEvent("Secreto HMAC")
        }
    }

    fun updateTargetDeviceIdentifier(id: String) {
        val cleanId = id.trim()
        _uiState.update { it.copy(targetDeviceIdentifier = cleanId) }
        autoSave("targetDeviceIdentifier") {
            appContainer.preferencesManager.targetDeviceIdentifier = cleanId
            emitEvent("ID de Dispositivo")
        }
    }

    fun updateMqttEnabled(enabled: Boolean) {
        _uiState.update { it.copy(mqttEnabled = enabled) }
        autoSave("mqttEnabled") {
            appContainer.preferencesManager.mqttEnabled = enabled
            if (enabled) {
                appContainer.mqttManager.getClient()
            } else {
                appContainer.mqttManager.disconnect()
            }
            emitEvent("MQTT Habilitado")
        }
    }

    fun updateMqttDualMode(enabled: Boolean) {
        _uiState.update { it.copy(mqttDualMode = enabled) }
        autoSave("mqttDualMode") {
            appContainer.preferencesManager.mqttDualMode = enabled
            emitEvent("MQTT Modo Dual Habilitado")
        }
    }

    fun updateMqttBrokerUrl(url: String) {
        val cleanUrl = url.trim()
        _uiState.update { it.copy(mqttBrokerUrl = cleanUrl) }
        autoSave("mqttBrokerUrl") {
            appContainer.preferencesManager.mqttBrokerUrl = cleanUrl
            emitEvent("Broker MQTT")
        }
    }

    fun updateMqttTopic(topic: String) {
        val cleanTopic = topic.trim()
        _uiState.update { it.copy(mqttTopic = cleanTopic) }
        autoSave("mqttTopic") {
            appContainer.preferencesManager.mqttTopic = cleanTopic
            emitEvent("Tema MQTT")
        }
    }

    fun updateMqttClientId(id: String) {
        val cleanId = id.trim()
        _uiState.update { it.copy(mqttClientId = cleanId) }
        autoSave("mqttClientId") {
            appContainer.preferencesManager.mqttClientId = cleanId
            emitEvent("Cliente ID MQTT")
        }
    }

    fun updateMqttUsername(usr: String) {
        val cleanUser = usr.trim()
        _uiState.update { it.copy(mqttUsername = cleanUser) }
        autoSave("mqttUsername") {
            appContainer.preferencesManager.mqttUsername = cleanUser
            emitEvent("Usuario MQTT")
        }
    }

    fun updateMqttPassword(pass: String) {
        val cleanPass = pass.trim()
        _uiState.update { it.copy(mqttPassword = cleanPass) }
        autoSave("mqttPassword") {
            appContainer.preferencesManager.mqttPassword = cleanPass
            emitEvent("Contraseña MQTT")
        }
    }

    val pendingCount: kotlinx.coroutines.flow.StateFlow<Int> = appContainer.syncRepository.pendingCount
        .stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    fun deletePendingReadings() {
        viewModelScope.launch {
            appContainer.syncRepository.clearPendingReadings()
            emitEvent("Datos locales pendientes eliminados")
        }
    }

    fun factoryReset(onCompleted: () -> Unit) {
        viewModelScope.launch {
            appContainer.syncRepository.factoryReset()
            emitEvent("Ajustes restablecidos de fábrica")
            delay(500)
            onCompleted()
        }
    }

    fun exportData(context: android.content.Context, format: String) {
        viewModelScope.launch {
            try {
                val readings = appContainer.syncRepository.getAllReadingsList()
                if (readings.isEmpty()) {
                    android.widget.Toast.makeText(context, "No hay lecturas disponibles para exportar", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                
                val content: String
                val mimeType: String
                
                if (format.equals("csv", ignoreCase = true)) {
                    mimeType = "text/csv"
                    val sb = java.lang.StringBuilder()
                    sb.append("id,device_identifier,batch_id,timestamp,variable,value,synced,created_at\n")
                    for (r in readings) {
                        sb.append("${r.id},\"${r.deviceIdentifier}\",\"${r.batchId ?: ""}\",\"${r.timestamp}\",\"${r.variable}\",${r.value},${if (r.synced) 1 else 0},${r.createdAt}\n")
                    }
                    content = sb.toString()
                } else {
                    mimeType = "application/json"
                    val arr = org.json.JSONArray()
                    for (r in readings) {
                        val obj = org.json.JSONObject()
                        obj.put("id", r.id)
                        obj.put("device_identifier", r.deviceIdentifier)
                        obj.put("batch_id", r.batchId)
                        obj.put("timestamp", r.timestamp)
                        obj.put("variable", r.variable)
                        obj.put("value", r.value)
                        obj.put("synced", r.synced)
                        obj.put("created_at", r.createdAt)
                        arr.put(obj)
                    }
                    content = arr.toString(2)
                }
                
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Exportación de Lecturas")
                    putExtra(android.content.Intent.EXTRA_TEXT, content)
                }
                val chooser = android.content.Intent.createChooser(intent, "Descargar/Compartir Exportación")
                chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            } catch (e: Exception) {
                android.widget.Toast.makeText(context, "Error al exportar: ${e.localizedMessage}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun logout() {
        appContainer.preferencesManager.clearAuth()
        viewModelScope.launch {
            _eventFlow.emit(SettingsEvent.LoggedOut)
        }
    }

    private fun autoSave(key: String, action: suspend () -> Unit) {
        saveJobs[key]?.cancel()
        saveJobs[key] = viewModelScope.launch {
            delay(500)
            action()
        }
    }
    
    private suspend fun emitEvent(field: String) {
         _eventFlow.emit(SettingsEvent.Saved(field))
    }
}

class SettingsViewModelFactory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(appContainer) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
