package com.example.data.local

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

class PreferencesManager(context: Context) {

    private val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)

    private val sharedPrefs = EncryptedSharedPreferences.create(
        "secret_shared_prefs",
        masterKeyAlias,
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    
    private val standardPrefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    var userJson: String?
        get() = sharedPrefs.getString("user_json", null)
        set(value) = sharedPrefs.edit().putString("user_json", value).apply()
        
    var jwtToken: String?
        get() = sharedPrefs.getString("jwt_token", null)
        set(value) = sharedPrefs.edit().putString("jwt_token", value).apply()
        
    var serverUrl: String
        get() = standardPrefs.getString("server_url", "https://app.emiliom.xyz/")?.trim() ?: "https://app.emiliom.xyz/"
        set(value) = standardPrefs.edit().putString("server_url", value.trim()).apply()
        
    // Sync & Network
    var batchSize: Int
        get() = standardPrefs.getInt("batch_size", 30)
        set(value) {
            val clamped = value.coerceIn(1..500)
            standardPrefs.edit().putInt("batch_size", clamped).apply()
        }

    var syncIntervalSecs: Int
        get() = standardPrefs.getInt("sync_interval_secs", 30)
        set(value) = standardPrefs.edit().putInt("sync_interval_secs", value).apply()

    var historyLimit: Int
        get() = standardPrefs.getInt("history_limit", 5000)
        set(value) = standardPrefs.edit().putInt("history_limit", value).apply()

    // Offline Storage
    var cacheMax: Int
        get() = standardPrefs.getInt("cache_max", 50000)
        set(value) = standardPrefs.edit().putInt("cache_max", value).apply()

    var retentionDays: Int
        get() = standardPrefs.getInt("retention_days", 7)
        set(value) = standardPrefs.edit().putInt("retention_days", value).apply()

    // Serial
    var defaultBaudRate: Int
        get() = standardPrefs.getInt("baud_rate", 115200)
        set(value) = standardPrefs.edit().putInt("baud_rate", value).apply()
        
    var dataBits: Int
        get() = standardPrefs.getInt("data_bits", 8)
        set(value) = standardPrefs.edit().putInt("data_bits", value).apply()

    var parity: String
        get() = standardPrefs.getString("parity", "none") ?: "none"
        set(value) = standardPrefs.edit().putString("parity", value).apply()
        
    var targetDeviceIdentifier: String
        get() = standardPrefs.getString("target_device_id", "DISP-9999")?.trim() ?: "DISP-9999"
        set(value) = standardPrefs.edit().putString("target_device_id", value.trim()).apply()
        
    var targetBluetoothMac: String
        get() = standardPrefs.getString("target_bt_mac", "00:11:22:33:44:55")?.trim() ?: "00:11:22:33:44:55"
        set(value) = standardPrefs.edit().putString("target_bt_mac", value.trim()).apply()

    // MQTT Configuration
    var mqttEnabled: Boolean
        get() = standardPrefs.getBoolean("mqtt_enabled", false)
        set(value) = standardPrefs.edit().putBoolean("mqtt_enabled", value).apply()

    var mqttDualMode: Boolean
        get() = standardPrefs.getBoolean("mqtt_dual_mode", false)
        set(value) = standardPrefs.edit().putBoolean("mqtt_dual_mode", value).apply()

    var mqttBrokerUrl: String
        get() = standardPrefs.getString("mqtt_broker_url", "ssl://mqtt.emiliom.xyz:8883")?.trim() ?: "ssl://mqtt.emiliom.xyz:8883"
        set(value) = standardPrefs.edit().putString("mqtt_broker_url", value.trim()).apply()

    var mqttTopic: String
        get() = standardPrefs.getString("mqtt_topic", "edgesync/readings")?.trim() ?: "edgesync/readings"
        set(value) = standardPrefs.edit().putString("mqtt_topic", value.trim()).apply()

    var mqttClientId: String
        get() = standardPrefs.getString("mqtt_client_id", "edgesync_mobile")?.trim() ?: "edgesync_mobile"
        set(value) = standardPrefs.edit().putString("mqtt_client_id", value.trim()).apply()

    var mqttUsername: String
        get() = standardPrefs.getString("mqtt_username", "")?.trim() ?: ""
        set(value) = standardPrefs.edit().putString("mqtt_username", value.trim()).apply()

    var mqttPassword: String
        get() = sharedPrefs.getString("mqtt_password", "")?.trim() ?: ""
        set(value) = sharedPrefs.edit().putString("mqtt_password", value.trim()).apply()

    var deviceToken: String?
        get() = sharedPrefs.getString("device_token", null)?.trim()?.replace("\\s".toRegex(), "")
        set(value) = sharedPrefs.edit().putString("device_token", value?.trim()?.replace("\\s".toRegex(), "")).apply()

    var hmacSecret: String?
        get() = sharedPrefs.getString("hmac_secret", null)?.trim()?.replace("\\s".toRegex(), "")
        set(value) = sharedPrefs.edit().putString("hmac_secret", value?.trim()?.replace("\\s".toRegex(), "")).apply()

    var activeRole: String?
        get() = sharedPrefs.getString("active_role", null)
        set(value) = sharedPrefs.edit().putString("active_role", value).apply()

    var activeOrganizationId: String?
        get() = sharedPrefs.getString("active_org_id", null)
        set(value) = sharedPrefs.edit().putString("active_org_id", value).apply()

    fun clearAuth() {
        sharedPrefs.edit().remove("jwt_token").remove("user_json").remove("active_role").remove("active_org_id").apply()
        // we might want to keep deviceToken, so not removing it here
    }

    fun saveOfflineCredentials(email: String, pass: String) {
        sharedPrefs.edit()
            .putString("offline_email", email.trim().lowercase())
            .putString("offline_password", pass)
            .apply()
    }

    val lastLoginEmail: String?
        get() = sharedPrefs.getString("offline_email", null)

    val lastLoginPassword: String?
        get() = sharedPrefs.getString("offline_password", null)

    fun verifyOfflineCredentials(email: String, pass: String): Boolean {
        val savedEmail = sharedPrefs.getString("offline_email", null) ?: return false
        val savedPass = sharedPrefs.getString("offline_password", null) ?: return false
        return savedEmail == email.trim().lowercase() && savedPass == pass
    }

    fun clearAll() {
        sharedPrefs.edit().clear().apply()
        standardPrefs.edit().clear().apply()
    }
}
