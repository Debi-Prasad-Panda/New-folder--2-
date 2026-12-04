package com.luminatv.app.feature.setup

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.data.sync.SyncResult
import java.util.UUID

@Immutable
data class CustomHeaderDraft(
    val id: String = UUID.randomUUID().toString(),
    val key: String = "",
    val value: String = ""
)

@Immutable
data class SetupUiState(
    val isAddProfileMode: Boolean = false,
    val editingProfileId: String? = null,
    val profileName: String = "",
    val sourceMode: SourceMode = SourceMode.REST_JSON,
    val baseUrl: String = "",
    val epgUrl: String = "",
    val apiKey: String = "",
    val authPlacement: AuthPlacement = AuthPlacement.HEADER_X_API_KEY,
    val customHeaderName: String = "X-API-Key",
    val queryParamName: String = "api_key",
    val username: String = "",
    val password: String = "",
    val jsonFieldMapping: JsonFieldMapping = JsonFieldMapping(),
    val customHeaders: List<CustomHeaderDraft> = emptyList(),
    val isAdvancedExpanded: Boolean = false,
    val showAllGlobalLanguages: Boolean = false,
    val selectedLanguages: Set<LanguageCode> = emptySet(),
    val isTesting: Boolean = false,
    val connectionPreview: ConnectionPreview? = null,
    val testErrorMessage: String? = null,
    val isSaving: Boolean = false,
    val saveErrorMessage: String? = null
) {
    val canTestOrSave: Boolean
        get() {
            val trimmedUrl = baseUrl.trim()
            if (trimmedUrl.isEmpty()) return false
            val validUrlOrInlineM3u = trimmedUrl.startsWith("http://", ignoreCase = true) ||
                trimmedUrl.startsWith("https://", ignoreCase = true) ||
                (sourceMode == SourceMode.M3U_XMLTV && trimmedUrl.startsWith("#EXTM3U", ignoreCase = true))
            if (!validUrlOrInlineM3u) return false
            return when (sourceMode) {
                SourceMode.XTREAM_CODES -> username.isNotBlank() && password.isNotBlank()
                SourceMode.REST_JSON, SourceMode.M3U_XMLTV -> true
            }
        }
}

sealed interface SetupEvent {
    data class Completed(val profileId: String, val syncResult: SyncResult) : SetupEvent
}
