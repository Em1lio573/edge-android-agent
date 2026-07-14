package com.example.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.DeviceDto
import com.example.data.remote.LatestReadingDto
import com.example.data.remote.UserDto
import com.example.di.AppContainer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeviceWithReadings(
    val device: DeviceDto,
    val latest: Map<String, LatestReadingDto>
)

data class DashboardUiState(
    val loading: Boolean = true,
    val devices: List<DeviceWithReadings> = emptyList(),
    val user: UserDto? = null
)

class DashboardViewModel(private val appContainer: AppContainer) : ViewModel() {
    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        loadData()
        startPeriodicRefresh()
    }

    private fun loadUser() {
        try {
            val userStr = appContainer.preferencesManager.userJson
            if (userStr != null) {
                val moshi = com.squareup.moshi.Moshi.Builder().build()
                val adapter = moshi.adapter(UserDto::class.java)
                val user = adapter.fromJson(userStr)
                _uiState.update { it.copy(user = user) }
            }
        } catch (e: Exception) {}
    }

    fun loadData() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            if (_uiState.value.user == null) loadUser()
            
            try {
                // If offline mode is enabled via a mock jwt token or no network, this might fail, which naturally triggers fallback to DB
                val devicesRes = appContainer.apiClient.apiService.getDevices()
                if (devicesRes.isSuccessful) {
                    val devices = devicesRes.body() ?: emptyList()
                    
                    // Cache the received devices on DB, replacing previously cached ones (handles deletion)
                    val localDevices = devices.map { device ->
                        com.example.data.local.DeviceEntity(
                            deviceIdentifier = device.deviceIdentifier,
                            name = device.name ?: device.deviceIdentifier,
                            sublocation = device.sublocation,
                            machineType = device.machineType,
                            isOnline = device.isOnline ?: false
                        )
                    }
                    try {
                        appContainer.appDatabase.appDao().replaceCachedDevices(localDevices)
                    } catch (e: Exception) {}

                    val result = coroutineScope {
                        devices.map { device ->
                            async {
                                try {
                                    val rt = appContainer.apiClient.apiService.getLatestReading(device.deviceIdentifier)
                                    DeviceWithReadings(
                                        device = device,
                                        latest = if (rt.isSuccessful) rt.body() ?: emptyMap() else emptyMap()
                                    )
                                } catch (e: Exception) {
                                    DeviceWithReadings(device, emptyMap())
                                }
                            }
                        }.awaitAll()
                    }
                    _uiState.update { it.copy(loading = false, devices = result) }
                } else {
                    loadFromLocalDb()
                }
            } catch (e: Exception) {
                loadFromLocalDb()
            }
        }
    }

    private suspend fun loadFromLocalDb() {
        try {
            val cached = appContainer.appDatabase.appDao().getCachedDevicesList()
            val result = cached.map { entity ->
                DeviceWithReadings(
                    device = DeviceDto(
                        id = null,
                        deviceIdentifier = entity.deviceIdentifier,
                        name = entity.name,
                        sublocation = entity.sublocation,
                        machineType = entity.machineType,
                        isActive = true,
                        isOnline = entity.isOnline,
                        lastSeen = null,
                        readingsCount = null
                    ),
                    latest = emptyMap()
                )
            }
            _uiState.update { it.copy(loading = false, devices = result) }
        } catch (e: Exception) {
            _uiState.update { it.copy(loading = false) }
        }
    }

    private fun startPeriodicRefresh() {
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                refreshOnlineStatus()
            }
        }
    }

    private suspend fun refreshOnlineStatus() {
        val currentDevices = _uiState.value.devices
        if (currentDevices.isEmpty()) return
        
        try {
            val devicesRes = appContainer.apiClient.apiService.getDevices()
            if (devicesRes.isSuccessful) {
                val serverDevices = devicesRes.body() ?: emptyList()
                val serverDeviceIds = serverDevices.map { it.deviceIdentifier }.toSet()
                
                // Cache the received devices on DB, replacing previously cached ones (handles deletion)
                val localDevices = serverDevices.map { device ->
                    com.example.data.local.DeviceEntity(
                        deviceIdentifier = device.deviceIdentifier,
                        name = device.name ?: device.deviceIdentifier,
                        sublocation = device.sublocation,
                        machineType = device.machineType,
                        isOnline = device.isOnline ?: false
                    )
                }
                try {
                    appContainer.appDatabase.appDao().replaceCachedDevices(localDevices)
                } catch (e: Exception) {}

                // Filter out any device that is no longer on the server
                val filteredDevices = currentDevices.filter { it.device.deviceIdentifier in serverDeviceIds }

                val result = coroutineScope {
                    filteredDevices.map { dw ->
                        async {
                            try {
                                val rt = appContainer.apiClient.apiService.getLatestReading(dw.device.deviceIdentifier)
                                val latest = if (rt.isSuccessful) rt.body() ?: emptyMap() else emptyMap()
                                
                                val hasRecent = latest.values.any { 
                                    try {
                                        val time = java.time.Instant.parse(it.ts).toEpochMilli()
                                        System.currentTimeMillis() - time < 90_000
                                    } catch(e:Exception) { false }
                                }
                                val sDev = serverDevices.find { it.deviceIdentifier == dw.device.deviceIdentifier }
                                dw.copy(
                                    latest = latest,
                                    device = dw.device.copy(
                                        isOnline = hasRecent,
                                        name = sDev?.name ?: dw.device.name,
                                        sublocation = sDev?.sublocation ?: dw.device.sublocation,
                                        machineType = sDev?.machineType ?: dw.device.machineType
                                    )
                                )
                            } catch (e: Exception) {
                                dw
                            }
                        }
                    }.awaitAll()
                }
                _uiState.update { it.copy(devices = result) }
            } else {
                performStatusRefreshFallback(currentDevices)
            }
        } catch (e: Exception) {
            performStatusRefreshFallback(currentDevices)
        }
    }

    private suspend fun performStatusRefreshFallback(currentDevices: List<com.example.presentation.dashboard.DeviceWithReadings>) {
        try {
            val result = coroutineScope {
                currentDevices.map { dw ->
                    async {
                        try {
                            val rt = appContainer.apiClient.apiService.getLatestReading(dw.device.deviceIdentifier)
                            val latest = if (rt.isSuccessful) rt.body() ?: emptyMap() else emptyMap()
                            
                            val hasRecent = latest.values.any { 
                                try {
                                    val time = java.time.Instant.parse(it.ts).toEpochMilli()
                                    System.currentTimeMillis() - time < 90_000
                                } catch(e:Exception) { false }
                            }
                            dw.copy(
                                latest = latest,
                                device = dw.device.copy(isOnline = hasRecent)
                            )
                        } catch (e: Exception) {
                            dw
                        }
                    }
                }.awaitAll()
            }
            _uiState.update { it.copy(devices = result) }
        } catch (e: Exception) {}
    }

    fun logout() {
        viewModelScope.launch {
            try {
                appContainer.apiClient.apiService.logout() // Fire and forget
            } catch (e: Exception) {}
            appContainer.preferencesManager.clearAuth()
            appContainer.apiClient.sessionExpiredFlow.tryEmit(Unit)
        }
    }
}

class DashboardViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DashboardViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return DashboardViewModel(container) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
