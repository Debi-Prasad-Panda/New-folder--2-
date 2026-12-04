package com.luminatv.app.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class JsonFieldMapping(
    val itemsKey: String? = null,
    val idField: String = "id",
    val nameField: String = "name",
    val streamUrlField: String = "stream_url",
    val logoField: String = "logo",
    val categoryField: String = "category",
    val countryField: String = "country",
    val languageField: String = "language",
    val qualityField: String = "quality",
    val epgIdField: String = "epg_id",
    val channelNumberField: String = "number",
    val headersField: String = "headers",
    val backupUrlsField: String = "backup_urls"
)

@Immutable
@Serializable
data class IptvProfile(
    val id: String,
    val name: String,
    val sourceMode: SourceMode,
    val baseUrl: String,
    val epgUrl: String? = null,
    val authPlacement: AuthPlacement = AuthPlacement.HEADER_X_API_KEY,
    val queryParamName: String = "api_key",
    val customHeaderName: String = "X-API-Key",
    val jsonFieldMapping: JsonFieldMapping = JsonFieldMapping(),
    val isActive: Boolean = false,
    val lastSyncedEpochMs: Long? = null,
    val lastChannelCount: Int = 0,
    val createdAtEpochMs: Long = 0L
)

@Immutable
@Serializable
data class ProfileSecret(
    val apiKey: String = "",
    val username: String = "",
    val password: String = "",
    val customHeaders: Map<String, String> = emptyMap()
)

@Immutable
data class ConnectionPreview(
    val isSuccess: Boolean,
    val latencyMs: Long,
    val totalChannels: Int,
    val indiaChannelCount: Int = 0,
    val detectedLanguageCount: Int = 0,
    val detectedLanguages: List<LanguageCode> = emptyList(),
    val hasEpg: Boolean = false,
    val sampleChannelNames: List<String> = emptyList(),
    val serverMessage: String? = null
)

@Immutable
data class PlaylistFetchResult(
    val channels: List<RawChannel>,
    val discoveredEpgUrl: String? = null,
    val serverTimestampEpochMs: Long? = null
)
