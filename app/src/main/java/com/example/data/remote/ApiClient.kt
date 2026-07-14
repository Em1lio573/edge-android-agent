package com.example.data.remote

import com.example.data.local.PreferencesManager
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class ApiClient(private val prefs: PreferencesManager) {

    val sessionExpiredFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val authInterceptor = Interceptor { chain ->
        val req = chain.request()
        val path = req.url.encodedPath
        
        val token = if (path.endsWith("/edge/sync")) {
            prefs.deviceToken
        } else {
            prefs.jwtToken
        }

        if (token == "offline" && !path.contains("/auth/login")) {
            throw java.io.IOException("Offline Mode Active")
        }
        
        if (token != null) {
            val trimmedToken = token.trim().replace("\\s".toRegex(), "")
            val newReq = req.newBuilder()
                .addHeader("Authorization", "Bearer $trimmedToken")
                .build()
            chain.proceed(newReq)
        } else {
            chain.proceed(req)
        }
    }

    private val authAuthenticator = okhttp3.Authenticator { _, response ->
        if (response.code == 401 && !response.request.url.encodedPath.endsWith("/edge/sync")) {
            if (prefs.jwtToken != "offline") {
                prefs.clearAuth()
                sessionExpiredFlow.tryEmit(Unit)
            }
        }
        null
    }

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private var okHttpClient: OkHttpClient = createHttpClient()
    private var retrofit: Retrofit = createRetrofit()
    var apiService: ApiService = retrofit.create(ApiService::class.java)

    private fun createHttpClient() = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .addInterceptor(loggingInterceptor)
        .authenticator(authAuthenticator)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun createRetrofit(): Retrofit {
        var base = try {
            val url = prefs.serverUrl.trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                if (url.endsWith("/")) url else "$url/"
            } else {
                "http://127.0.0.1/"
            }
        } catch (e: Exception) {
            "http://127.0.0.1/"
        }
        
        return try {
            Retrofit.Builder()
                .baseUrl(base)
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create())
                .build()
        } catch (e: Exception) {
            android.util.Log.e("ApiClient", "Invalid Base URL: $base, falling back to 127.0.0.1", e)
            Retrofit.Builder()
                .baseUrl("http://127.0.0.1/")
                .client(okHttpClient)
                .addConverterFactory(MoshiConverterFactory.create())
                .build()
        }
    }

    // Used to re-initialize if the user changes the server URL in settings
    fun rebuild() {
        okHttpClient = createHttpClient()
        retrofit = createRetrofit()
        apiService = retrofit.create(ApiService::class.java)
    }
}
