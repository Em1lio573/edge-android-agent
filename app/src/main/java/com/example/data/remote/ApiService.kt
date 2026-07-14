package com.example.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface ApiService {
    @POST("/api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @GET("/api/v1/auth/me")
    suspend fun getMe(): Response<UserDto>

    @POST("/api/v1/auth/logout")
    suspend fun logout(): Response<Unit>

    @POST("/api/v1/edge/sync")
    suspend fun syncEdgeData(
        @retrofit2.http.Header("X-HMAC-Signature") signature: String,
        @Body requestBody: okhttp3.RequestBody
    ): Response<okhttp3.ResponseBody>

    @GET("/api/v1/devices/")
    suspend fun getDevices(): Response<List<DeviceDto>>
    
    @GET("/api/v1/readings/{device_identifier}/latest")
    suspend fun getLatestReading(@Path("device_identifier") deviceId: String): Response<Map<String, LatestReadingDto>>

    @GET("/api/v1/organizations/")
    suspend fun getOrganizations(): Response<List<OrganizationDto>>

    @GET("/api/v1/readings/{device_identifier}")
    suspend fun getRawReadings(
        @Path("device_identifier") deviceIdentifier: String,
        @retrofit2.http.Query("start_time") startTime: String,
        @retrofit2.http.Query("end_time") endTime: String,
        @retrofit2.http.Query("variables") variables: String? = null,
        @retrofit2.http.Query("limit") limit: Int? = null
    ): Response<ReadingsResponse>

    @GET("/api/v1/readings/{device_identifier}/aggregate")
    suspend fun getAggregatedReadings(
        @Path("device_identifier") deviceIdentifier: String,
        @retrofit2.http.Query("start_time") startTime: String,
        @retrofit2.http.Query("end_time") endTime: String,
        @retrofit2.http.Query("bucket") bucket: String = "1h",
        @retrofit2.http.Query("agg_func") aggFunc: String = "avg",
        @retrofit2.http.Query("variables") variables: String? = null
    ): Response<ReadingsResponse>
}
