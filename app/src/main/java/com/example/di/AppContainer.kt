package com.example.di

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesManager
import com.example.data.remote.ApiClient
import com.example.data.repository.SyncRepository
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.LinkedList

class AppContainer(val context: Context) {

    val preferencesManager: PreferencesManager by lazy {
        PreferencesManager(context)
    }

    val apiClient: ApiClient by lazy {
        ApiClient(preferencesManager)
    }

    val mqttManager: com.example.data.remote.MqttManager by lazy {
        com.example.data.remote.MqttManager(context, preferencesManager)
    }

    val appDatabase: AppDatabase by lazy {
        AppDatabase.getDatabase(context)
    }

    val syncRepository: SyncRepository by lazy {
        val repo = SyncRepository(appDatabase.appDao(), apiClient, preferencesManager, mqttManager)
        mqttManager.logCallback = { repo.log(it) }
        repo
    }
    
    // Live Serial Monitor Data (in-memory) to prevent SQLite from choking
    private val _serialLogs = MutableStateFlow<List<String>>(emptyList())
    val serialLogs: kotlinx.coroutines.flow.StateFlow<List<String>> = _serialLogs
    private val logsQueue = LinkedList<String>()

    fun addSerialLog(log: String) {
        synchronized(logsQueue) {
            logsQueue.addFirst(log) // Add to top
            if (logsQueue.size > 100) {
                logsQueue.removeLast()
            }
            _serialLogs.value = logsQueue.toList()
        }
    }

    fun clearSerialLogs() {
        synchronized(logsQueue) {
            logsQueue.clear()
            _serialLogs.value = emptyList()
        }
    }
}
