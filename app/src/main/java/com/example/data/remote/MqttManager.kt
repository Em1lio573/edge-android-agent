package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.data.local.PreferencesManager
import com.example.data.local.ReadingEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject

class MqttManager(
    private val context: Context,
    private val prefs: PreferencesManager
) {
    private var client: MqttAsyncClient? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private var lastFailedConnectTime = 0L
    private val CONNECT_COOLDOWN_MS = 15000L // 15 seconds cooldown
    private var lastConfigKey: String = ""

    // Callback used to log events directly to the system logs view of the app
    @Volatile
    var logCallback: ((String) -> Unit)? = null

    @Synchronized
    fun isConnectionCooldownActive(): Boolean {
        if (!prefs.mqttEnabled) return false
        val now = System.currentTimeMillis()
        return now - lastFailedConnectTime < CONNECT_COOLDOWN_MS
    }

    @Synchronized
    fun getOrConnectClient(): MqttAsyncClient {
        if (!prefs.mqttEnabled) {
            throw IllegalStateException("MQTT deshabilitado en configuración")
        }
        
        var broker = prefs.mqttBrokerUrl.trim()
        if (broker.isBlank()) {
            throw IllegalStateException("La URL del Broker MQTT está vacía [CONFIG_ERR]")
        }

        // Auto-fix protocol and port for robust connection:
        if (!broker.contains("://")) {
            broker = "tcp://$broker"
        }
        val protocolIndex = broker.indexOf("://")
        if (protocolIndex != -1) {
            val rest = broker.substring(protocolIndex + 3)
            if (!rest.contains(":")) {
                broker = "$broker:1883"
            }
        }

        val usernameToUse = prefs.mqttUsername.trim().ifBlank { prefs.targetDeviceIdentifier.trim() }
        val passwordToUse = prefs.mqttPassword.trim().ifBlank { prefs.deviceToken?.trim() ?: "" }

        // Compare current configuration with last attempted configuration to reset cooldown on changes
        val currentConfigKey = "$broker|$usernameToUse|$passwordToUse"
        if (currentConfigKey != lastConfigKey) {
            lastConfigKey = currentConfigKey
            lastFailedConnectTime = 0L // Reset cooldown when settings are changed!
        }

        val currentClient = client
        if (currentClient != null && currentClient.isConnected) {
            return currentClient
        }

        val now = System.currentTimeMillis()
        if (now - lastFailedConnectTime < CONNECT_COOLDOWN_MS) {
            val waitSecs = ((CONNECT_COOLDOWN_MS - (now - lastFailedConnectTime)) / 1000).coerceAtLeast(1)
            throw IllegalStateException("Enfriamiento activo (cooldown MQTT). Espera $waitSecs s para reintentar.")
        }

        try {
            if (currentClient != null) {
                try { currentClient.close() } catch (e: Exception) {}
            }
            val persistence = MemoryPersistence()
            
            // Build client ID
            val clientIdToUse = prefs.mqttClientId.trim().ifBlank { "edgesync_mobile_${System.currentTimeMillis() % 10000}" }
            val newClient = MqttAsyncClient(broker, clientIdToUse, persistence)
            client = newClient
            
            val options = MqttConnectOptions().apply {
                isCleanSession = true
                connectionTimeout = 5
                keepAliveInterval = 30
                
                if (usernameToUse.isNotBlank()) {
                    userName = usernameToUse
                }
                if (passwordToUse.isNotBlank()) {
                    password = passwordToUse.toCharArray()
                }
            }
            
            logCallback?.invoke("MQTT: Intentando conectar al broker en $broker...")
            Log.d("MqttManager", "Conectando al broker MQTT: $broker con usuario: $usernameToUse")
            val token = newClient.connect(options)
            token.waitForCompletion(5000) // Wait up to 5 seconds
            
            if (newClient.isConnected) {
                logCallback?.invoke("MQTT: ¡Conectado con éxito al broker $broker! ✅")
                Log.d("MqttManager", "Conectado exitosamente al Broker MQTT: $broker")
                lastFailedConnectTime = 0L // Reset cooldown on success
                return newClient
            } else {
                lastFailedConnectTime = now
                throw IllegalStateException("No se pudo conectar al Broker MQTT (tiempo de espera de handshaking agotado)")
            }
        } catch (e: Exception) {
            lastFailedConnectTime = now
            val detailedError = getMqttErrorDetail(e)
            logCallback?.invoke("MQTT Error: Conexión fallida. $detailedError ❌")
            throw e
        }
    }

    @Synchronized
    fun getClient(): MqttAsyncClient? {
        return try {
            getOrConnectClient()
        } catch (e: Exception) {
            null
        }
    }

    fun publishReading(reading: ReadingEntity) {
        if (!prefs.mqttEnabled) return
        scope.launch {
            try {
                val mqttClient = getClient() ?: return@launch
                if (!mqttClient.isConnected) {
                    return@launch
                }
                
                // Server expected JSON: { "ts": "...", "variable": valor }
                val jsonPayload = JSONObject().apply {
                    put("ts", reading.timestamp)
                    put(reading.variable, reading.value)
                }
                
                val message = MqttMessage(jsonPayload.toString().toByteArray(Charsets.UTF_8)).apply {
                    qos = 1
                }
                
                val usernameToUse = prefs.mqttUsername.trim().ifBlank { prefs.targetDeviceIdentifier.trim() }
                val topic = "v1/devices/$usernameToUse/telemetry"
                
                val token = mqttClient.publish(topic, message)
                token.waitForCompletion(4000)
                Log.d("MqttManager", "Published reading asynchronously to $topic: ${reading.variable}")
            } catch (e: Exception) {
                Log.e("MqttManager", "Exception during asynchronous publish", e)
            }
        }
    }

    suspend fun publishReadingSync(reading: ReadingEntity): Boolean {
        if (!prefs.mqttEnabled) return false
        val mqttClient = getOrConnectClient()
        if (!mqttClient.isConnected) {
            throw IllegalStateException("El cliente MQTT no está conectado al Broker [DISCONNECTED]")
        }
        
        // Server expected JSON: { "ts": "...", "variable": valor }
        val jsonPayload = JSONObject().apply {
            put("ts", reading.timestamp)
            put(reading.variable, reading.value)
        }
        
        val message = MqttMessage(jsonPayload.toString().toByteArray(Charsets.UTF_8)).apply {
            qos = 1
        }
        
        val usernameToUse = prefs.mqttUsername.trim().ifBlank { prefs.targetDeviceIdentifier.trim() }
        val topic = "v1/devices/$usernameToUse/telemetry"
        
        val token = mqttClient.publish(topic, message)
        token.waitForCompletion(4000) // Wait up to 4 seconds
        Log.d("MqttManager", "Published reading synchronously to $topic: ${reading.variable}")
        return true
    }

    @Synchronized
    fun disconnect() {
        lastFailedConnectTime = 0L // Reset cooldown when manually requested
        client?.let {
            if (it.isConnected) {
                try {
                    it.disconnect()
                    logCallback?.invoke("MQTT: Desconectado del Broker por comando del sistema.")
                } catch (e: Exception) {
                    Log.e("MqttManager", "Error disconnecting client", e)
                }
            }
            try {
                it.close()
            } catch (e: Exception) {
                Log.e("MqttManager", "Error closing client", e)
            }
            client = null
        }
    }

    fun getMqttErrorDetail(e: Throwable): String {
        val rootCause = e.cause ?: e
        val className = rootCause::class.java.simpleName
        if (rootCause is org.eclipse.paho.client.mqttv3.MqttException) {
            val code = rootCause.reasonCode
            val meaning = when (code.toInt()) {
                0 -> "0 [Falla Genérica] - Error del cliente o interrupción de la red"
                1 -> "1 [Protocolo No Aceptado] - El Broker no reconoce la versión de MQTT"
                2 -> "2 [Cliente ID Rechazado] - Identificador de cliente no permitido"
                3 -> "3 [Servidor No Disponible] - Broker apagado, puerto 1883 cerrado o filtro de red bloqueando la conexión"
                4 -> "4 [Credenciales Rechazadas] - El device_username (ID de dispositivo) o el device_password (Token) son inválidos para este broker"
                5 -> "5 [No Autorizado] - Credenciales válidas, pero el broker denegó la conexión o publicación en este tópico"
                128 -> "128 [Firma de Tópico Falló] - Suscripción o publicación no autorizada"
                32000 -> "32000 [Error del Sistema] - Excepción interna en librería de red Paho"
                32100 -> "32100 [Ya Conectado] - El socket ya está activo actualmente"
                32101 -> "32101 [Desconectado] - No se puede mandar datos porque la conexión no se ha establecido"
                32102 -> "32102 [Desconectándose] - Operación en progreso de cierre"
                32103 -> "32103 [Envío Pendiente] - El buffer está rebasando antes de completarse"
                33100 -> "33100 [SSL Handshake Fallido] - Error de certificados de seguridad"
                else -> "Código $code de Paho"
            }
            return "MqttException (Razón $meaning) | Detalle: ${rootCause.message}"
        }
        
        val desc = when (rootCause) {
            is java.net.UnknownHostException -> "Servidor inalcanzable (DNS fallido, IP incorrecta o sin acceso a la red)"
            is java.net.ConnectException -> "Conexión rechazada: El broker en el puerto está apagado o es inaccesible en la dirección indicada"
            is java.net.SocketTimeoutException -> "Tiempo de espera agotado (¿el broker o puerto están bloqueados por firewall?)"
            is java.io.IOException -> "Error general de E/S de red en socket"
            else -> rootCause.message ?: "Error desconocido"
        }
        return "[$className] $desc"
    }
}
