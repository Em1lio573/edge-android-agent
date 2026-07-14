package com.example.presentation.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.remote.LoginRequest
import com.example.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Headers
import org.json.JSONObject
import java.net.ConnectException
import java.net.UnknownHostException
import com.squareup.moshi.Moshi
import java.text.SimpleDateFormat
import java.util.*

data class LoginUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val lockedMinutes: Int? = null,
    val requiresOrganizationSelection: Boolean = false,
    val organizations: List<com.example.data.remote.OrganizationDto> = emptyList()
)

class LoginViewModel(private val appContainer: AppContainer) : ViewModel() {
    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun selectOrganization(org: com.example.data.remote.OrganizationDto, onSuccess: () -> Unit) {
        appContainer.preferencesManager.activeOrganizationId = org.id
        appContainer.preferencesManager.activeRole = org.myRole
        onSuccess()
    }

    fun login(email: String, pass: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null, lockedMinutes = null, requiresOrganizationSelection = false) }
            try {
                val response = appContainer.apiClient.apiService.login(LoginRequest(email, pass))
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body != null) {
                        appContainer.preferencesManager.jwtToken = body.accessToken
                        val moshi = Moshi.Builder().build()
                        val adapter = moshi.adapter(com.example.data.remote.UserDto::class.java)
                        body.user?.let { 
                            appContainer.preferencesManager.userJson = adapter.toJson(it)
                            // Clean login - save credentials for offline retry
                            appContainer.preferencesManager.saveOfflineCredentials(email, pass)
                        }
                        
                        try {
                            val orgResponse = appContainer.apiClient.apiService.getOrganizations()
                            if (orgResponse.isSuccessful) {
                                val orgs = orgResponse.body() ?: emptyList()
                                if (orgs.isEmpty()) {
                                    onSuccess()
                                } else if (orgs.size == 1) {
                                    selectOrganization(orgs[0], onSuccess)
                                } else {
                                    _uiState.update { it.copy(
                                        loading = false,
                                        requiresOrganizationSelection = true,
                                        organizations = orgs
                                    ) }
                                }
                            } else {
                                onSuccess()
                            }
                        } catch(e: Exception) {
                            onSuccess()
                        }
                    } else {
                        _uiState.update { it.copy(error = "Error desconocido", loading = false) }
                    }
                } else {
                    handleError(response.code(), response.errorBody()?.string(), response.headers())
                }
            } catch (e: Exception) {
                if (e is ConnectException || e is UnknownHostException || e is java.io.IOException) {
                    // Fallback: Check offline credentials
                    val isOfflineSuccessful = appContainer.preferencesManager.verifyOfflineCredentials(email, pass)
                    if (isOfflineSuccessful) {
                        appContainer.preferencesManager.jwtToken = "offline"
                        _uiState.update { it.copy(loading = false) }
                        onSuccess()
                    } else {
                        _uiState.update { it.copy(error = "Sin conexión al servidor y credenciales offline no encontradas/incorrectas", loading = false) }
                    }
                } else {
                    _uiState.update { it.copy(error = "Error: ${e.message}", loading = false) }
                }
            }
        }
    }

    private fun handleError(code: Int, errorBody: String?, headers: Headers?) {
        when (code) {
            401 -> _uiState.update { it.copy(error = "Email o contraseña incorrectos", loading = false) }
            423 -> {
                var mins: Int? = null
                var errorMsg = "Cuenta bloqueada"
                
                // Intentar leer de encabezado X-Locked-Until
                val lockedUntil = headers?.get("X-Locked-Until")
                if (!lockedUntil.isNullOrEmpty()) {
                    try {
                        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.getDefault()).apply {
                            timeZone = TimeZone.getTimeZone("UTC")
                        }
                        val unlockedDate = sdf.parse(lockedUntil)
                        if (unlockedDate != null) {
                            val now = Date()
                            val diff = unlockedDate.time - now.time
                            if (diff > 0) {
                                mins = (diff / 60000).toInt() + 1
                                errorMsg = "Cuenta bloqueada. Intenta en $mins min"
                            }
                        }
                    } catch (e: Exception) {}
                }
                
                if (mins == null) {
                    try {
                        val json = errorBody?.let { JSONObject(it) }
                        val detail = json?.getString("detail") ?: ""
                        val regex = Regex("(\\d+)")
                        val match = regex.find(detail)
                        if (match != null) {
                            mins = match.value.toInt()
                            errorMsg = "Cuenta bloqueada. Intenta en $mins min"
                        }
                    } catch (e: Exception) {}
                }
                
                _uiState.update { 
                    it.copy(
                        error = errorMsg, 
                        lockedMinutes = mins, 
                        loading = false
                    ) 
                }
            }
            429 -> _uiState.update { it.copy(error = "Demasiados intentos. Por favor espera y vuelve a intentarlo.", loading = false) }
            else -> _uiState.update { it.copy(error = "Error del servidor: $code", loading = false) }
        }
    }
}

class LoginViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LoginViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LoginViewModel(container) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
