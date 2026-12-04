package com.luminatv.app.core.database.converter

import androidx.room.TypeConverter
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.StreamHealthStatus
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object LuminaTypeConverters {

    @TypeConverter
    @JvmStatic
    fun fromLanguageCode(value: LanguageCode): String = value.name

    @TypeConverter
    @JvmStatic
    fun toLanguageCode(value: String): LanguageCode = LanguageCode.fromStorageKey(value)

    @TypeConverter
    @JvmStatic
    fun fromLanguageResolutionSource(value: LanguageResolutionSource): String = value.name

    @TypeConverter
    @JvmStatic
    fun toLanguageResolutionSource(value: String): LanguageResolutionSource =
        readEnumOrDefault(value, LanguageResolutionSource.UNSPECIFIED)

    @TypeConverter
    @JvmStatic
    fun fromQualityTier(value: QualityTier): String = value.name

    @TypeConverter
    @JvmStatic
    fun toQualityTier(value: String): QualityTier =
        readEnumOrDefault(value, QualityTier.UNKNOWN)

    @TypeConverter
    @JvmStatic
    fun fromSourceMode(value: SourceMode): String = value.name

    @TypeConverter
    @JvmStatic
    fun toSourceMode(value: String): SourceMode =
        readEnumOrDefault(value, SourceMode.REST_JSON)

    @TypeConverter
    @JvmStatic
    fun fromAuthPlacement(value: AuthPlacement): String = value.name

    @TypeConverter
    @JvmStatic
    fun toAuthPlacement(value: String): AuthPlacement =
        readEnumOrDefault(value, AuthPlacement.HEADER_X_API_KEY)

    @TypeConverter
    @JvmStatic
    fun fromStreamHealthStatus(value: StreamHealthStatus): String = value.name

    @TypeConverter
    @JvmStatic
    fun toStreamHealthStatus(value: String): StreamHealthStatus =
        readEnumOrDefault(value, StreamHealthStatus.UNKNOWN)

    private inline fun <reified T : Enum<T>> readEnumOrDefault(raw: String, default: T): T {
        return runCatching { enumValueOf<T>(raw.trim()) }.getOrNull() ?: default
    }
}

object DatabaseJsonSerializer {
    @OptIn(ExperimentalSerializationApi::class)
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    fun encodeStringList(items: List<String>): String = json.encodeToString(items)

    fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeStringMap(map: Map<String, String>): String = json.encodeToString(map)

    fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }
            .getOrDefault(emptyMap())
    }

    fun encodeJsonFieldMapping(mapping: JsonFieldMapping): String = json.encodeToString(mapping)

    fun decodeJsonFieldMapping(raw: String?): JsonFieldMapping {
        if (raw.isNullOrBlank()) return JsonFieldMapping()
        return runCatching { json.decodeFromString<JsonFieldMapping>(raw) }
            .getOrDefault(JsonFieldMapping())
    }

    fun encodeFilterState(filterState: ChannelFilterState): String = json.encodeToString(filterState)

    fun decodeFilterState(raw: String?): ChannelFilterState {
        if (raw.isNullOrBlank()) return ChannelFilterState()
        return runCatching { json.decodeFromString<ChannelFilterState>(raw) }
            .getOrDefault(ChannelFilterState())
    }
}
