package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val email: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class LoginResponse(
    @Json(name = "access_token") val accessToken: String,
    val user: UserDto? = null
)

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: String?,
    val email: String?,
    @Json(name = "full_name") val fullName: String?,
    @Json(name = "is_super_admin") val isSuperAdmin: Boolean?,
    @Json(name = "telegram_chat_id") val telegramChatId: String?,
    @Json(name = "telegram_bot_token") val telegramBotToken: String?,
    @Json(name = "created_at") val createdAt: String?
)

@JsonClass(generateAdapter = true)
data class SyncRequest(
    @Json(name = "device_identifier") val deviceIdentifier: String,
    @Json(name = "batch_id") val batchId: String,
    val readings: List<ReadingDto>
)

@JsonClass(generateAdapter = true)
data class ReadingDto(
    val ts: String, // ISO 8601
    val data: Map<String, Double>
)

@JsonClass(generateAdapter = true)
data class DeviceDto(
    @Json(name = "id") val id: String?,
    @Json(name = "device_identifier") val deviceIdentifier: String,
    @Json(name = "plant_id") val plantId: String? = null,
    @Json(name = "company_id") val companyId: String? = null,
    val name: String?,
    val sublocation: String?,
    @Json(name = "machine_type") val machineType: String?,
    @Json(name = "mac_address") val macAddress: String? = null,
    val brand: String? = null,
    val model: String? = null,
    @Json(name = "is_active") val isActive: Boolean?,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "is_online") val isOnline: Boolean?,
    @Json(name = "last_seen") val lastSeen: String?,
    @Json(name = "readings_count") val readingsCount: Int?,
    @Json(name = "can_edit") val canEdit: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class LatestReadingDto(
    val value: Double,
    val ts: String
)

@JsonClass(generateAdapter = true)
data class OrganizationDto(
    val id: String?,
    val name: String?,
    @Json(name = "my_role") val myRole: String?
)

@JsonClass(generateAdapter = true)
data class ReadingPoint(
    @Json(name = "x") val timestamp: String,
    @Json(name = "y") val value: Double
)

@JsonClass(generateAdapter = true)
data class ReadingsResponse(
    @Json(name = "device_identifier") val deviceIdentifier: String,
    @Json(name = "variables") val variables: Map<String, List<ReadingPoint>>,
    @Json(name = "count") val count: Int,
    @Json(name = "bucket") val bucket: String?,
    @Json(name = "agg_func") val aggFunc: String?
)
