package com.luminatv.app.feature.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.ThemeMode

@Composable
fun SetupScreen(
    isAddProfileMode: Boolean,
    editingProfileId: String? = null,
    onNavigateBack: (() -> Unit)? = null,
    onSetupComplete: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel()
) {
    LaunchedEffect(isAddProfileMode, editingProfileId) {
        viewModel.configure(
            isAddProfileMode = isAddProfileMode,
            editingProfileId = editingProfileId
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SetupEvent.Completed -> onSetupComplete()
            }
        }
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SetupScreenContent(
        state = state,
        onProfileNameChange = viewModel::updateProfileName,
        onSourceModeChange = viewModel::updateSourceMode,
        onBaseUrlChange = viewModel::updateBaseUrl,
        onPasteBaseUrl = viewModel::pasteUrlFromClipboard,
        onEpgUrlChange = viewModel::updateEpgUrl,
        onApiKeyChange = viewModel::updateApiKey,
        onPasteApiKey = viewModel::pasteApiKeyFromClipboard,
        onAuthPlacementChange = viewModel::updateAuthPlacement,
        onCustomHeaderNameChange = viewModel::updateCustomHeaderName,
        onQueryParamNameChange = viewModel::updateQueryParamName,
        onUsernameChange = viewModel::updateUsername,
        onPasswordChange = viewModel::updatePassword,
        onToggleAdvanced = viewModel::toggleAdvancedExpanded,
        onJsonFieldMappingChange = viewModel::updateJsonFieldMapping,
        onAddCustomHeader = viewModel::addCustomHeader,
        onUpdateCustomHeader = viewModel::updateCustomHeader,
        onRemoveCustomHeader = viewModel::removeCustomHeader,
        onTestConnection = viewModel::testConnection,
        onToggleLanguage = viewModel::toggleLanguage,
        onToggleShowAllGlobalLanguages = viewModel::toggleShowAllGlobalLanguages,
        onSaveProfile = viewModel::saveProfile,
        onNavigateBack = if (isAddProfileMode) onNavigateBack else null
    )
}

@Composable
fun SetupScreenContent(
    state: SetupUiState,
    onProfileNameChange: (String) -> Unit,
    onSourceModeChange: (SourceMode) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onPasteBaseUrl: (String) -> Unit,
    onEpgUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onPasteApiKey: (String) -> Unit,
    onAuthPlacementChange: (AuthPlacement) -> Unit,
    onCustomHeaderNameChange: (String) -> Unit,
    onQueryParamNameChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onToggleAdvanced: () -> Unit,
    onJsonFieldMappingChange: ((JsonFieldMapping) -> JsonFieldMapping) -> Unit,
    onAddCustomHeader: () -> Unit,
    onUpdateCustomHeader: (String, String, String) -> Unit,
    onRemoveCustomHeader: (String) -> Unit,
    onTestConnection: () -> Unit,
    onToggleLanguage: (LanguageCode) -> Unit,
    onToggleShowAllGlobalLanguages: () -> Unit,
    onSaveProfile: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .safeDrawingPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onNavigateBack != null) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = when {
                                state.editingProfileId != null -> "Edit IPTV Profile"
                                state.isAddProfileMode -> "Add IPTV Profile"
                                else -> "Connect Your IPTV Source"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary
                        )
                        LiveDot(showLabel = false)
                    }
                    Text(
                        text = if (state.isAddProfileMode) {
                            "Configure REST JSON, M3U / XMLTV, or Xtream Codes credentials."
                        } else {
                            "Obsidian Broadcast • India-first live TV & EPG setup"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                }
            }

            ProfileFormContent(
                state = state,
                onProfileNameChange = onProfileNameChange,
                onSourceModeChange = onSourceModeChange,
                onBaseUrlChange = onBaseUrlChange,
                onPasteBaseUrl = onPasteBaseUrl,
                onEpgUrlChange = onEpgUrlChange,
                onApiKeyChange = onApiKeyChange,
                onPasteApiKey = onPasteApiKey,
                onAuthPlacementChange = onAuthPlacementChange,
                onCustomHeaderNameChange = onCustomHeaderNameChange,
                onQueryParamNameChange = onQueryParamNameChange,
                onUsernameChange = onUsernameChange,
                onPasswordChange = onPasswordChange,
                onToggleAdvanced = onToggleAdvanced,
                onJsonFieldMappingChange = onJsonFieldMappingChange,
                onAddCustomHeader = onAddCustomHeader,
                onUpdateCustomHeader = onUpdateCustomHeader,
                onRemoveCustomHeader = onRemoveCustomHeader,
                onTestConnection = onTestConnection,
                onToggleLanguage = onToggleLanguage,
                onToggleShowAllGlobalLanguages = onToggleShowAllGlobalLanguages,
                onSaveProfile = onSaveProfile,
                onCancel = onNavigateBack
            )
        }
    }
}

private fun sampleSetupState(withPreview: Boolean = false): SetupUiState = SetupUiState(
    sourceMode = SourceMode.REST_JSON,
    profileName = "India Live Sports & News",
    baseUrl = "https://iptv.example.in/api/v1/channels",
    apiKey = "lumina-demo-key",
    selectedLanguages = if (withPreview) setOf(LanguageCode.HINDI, LanguageCode.TAMIL) else emptySet(),
    connectionPreview = if (withPreview) {
        ConnectionPreview(
            isSuccess = true,
            latencyMs = 48L,
            totalChannels = 43,
            indiaChannelCount = 39,
            detectedLanguageCount = 14,
            detectedLanguages = listOf(
                LanguageCode.HINDI,
                LanguageCode.ENGLISH,
                LanguageCode.TAMIL,
                LanguageCode.TELUGU,
                LanguageCode.MALAYALAM,
                LanguageCode.BENGALI
            ),
            hasEpg = true,
            sampleChannelNames = listOf("Star Sports 1 Dual", "Aaj Tak", "Sun TV HD", "DD National")
        )
    } else null
)

@Preview(name = "Setup Onboarding Dark", showBackground = true, widthDp = 412)
@Composable
private fun SetupOnboardingDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        SetupScreenContent(
            state = sampleSetupState(withPreview = true),
            onProfileNameChange = {},
            onSourceModeChange = {},
            onBaseUrlChange = {},
            onPasteBaseUrl = {},
            onEpgUrlChange = {},
            onApiKeyChange = {},
            onPasteApiKey = {},
            onAuthPlacementChange = {},
            onCustomHeaderNameChange = {},
            onQueryParamNameChange = {},
            onUsernameChange = {},
            onPasswordChange = {},
            onToggleAdvanced = {},
            onJsonFieldMappingChange = {},
            onAddCustomHeader = {},
            onUpdateCustomHeader = { _, _, _ -> },
            onRemoveCustomHeader = {},
            onTestConnection = {},
            onToggleLanguage = {},
            onToggleShowAllGlobalLanguages = {},
            onSaveProfile = {}
        )
    }
}

@Preview(name = "Setup Onboarding Light", showBackground = true, widthDp = 412)
@Composable
private fun SetupOnboardingLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        SetupScreenContent(
            state = sampleSetupState(withPreview = true),
            onProfileNameChange = {},
            onSourceModeChange = {},
            onBaseUrlChange = {},
            onPasteBaseUrl = {},
            onEpgUrlChange = {},
            onApiKeyChange = {},
            onPasteApiKey = {},
            onAuthPlacementChange = {},
            onCustomHeaderNameChange = {},
            onQueryParamNameChange = {},
            onUsernameChange = {},
            onPasswordChange = {},
            onToggleAdvanced = {},
            onJsonFieldMappingChange = {},
            onAddCustomHeader = {},
            onUpdateCustomHeader = { _, _, _ -> },
            onRemoveCustomHeader = {},
            onTestConnection = {},
            onToggleLanguage = {},
            onToggleShowAllGlobalLanguages = {},
            onSaveProfile = {}
        )
    }
}

@Preview(name = "Setup Tablet Dark", showBackground = true, widthDp = 900, heightDp = 640)
@Composable
private fun SetupTabletDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        SetupScreenContent(
            state = sampleSetupState(withPreview = false),
            onProfileNameChange = {},
            onSourceModeChange = {},
            onBaseUrlChange = {},
            onPasteBaseUrl = {},
            onEpgUrlChange = {},
            onApiKeyChange = {},
            onPasteApiKey = {},
            onAuthPlacementChange = {},
            onCustomHeaderNameChange = {},
            onQueryParamNameChange = {},
            onUsernameChange = {},
            onPasswordChange = {},
            onToggleAdvanced = {},
            onJsonFieldMappingChange = {},
            onAddCustomHeader = {},
            onUpdateCustomHeader = { _, _, _ -> },
            onRemoveCustomHeader = {},
            onTestConnection = {},
            onToggleLanguage = {},
            onToggleShowAllGlobalLanguages = {},
            onSaveProfile = {},
            onNavigateBack = {}
        )
    }
}
