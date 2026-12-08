package com.luminatv.app.feature.setup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode

/**
 * Reusable IPTV profile configuration form used by [SetupScreen] during onboarding and
 * Add/Edit Profile flows from Settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileFormContent(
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
    onUpdateCustomHeader: (id: String, key: String, value: String) -> Unit,
    onRemoveCustomHeader: (id: String) -> Unit,
    onTestConnection: () -> Unit,
    onToggleLanguage: (LanguageCode) -> Unit,
    onToggleShowAllGlobalLanguages: () -> Unit,
    onSaveProfile: () -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val clipboard = LocalClipboardManager.current
    var showApiKey by rememberSaveable { mutableStateOf(false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    val globalLanguages = remember {
        LanguageCode.entries.filter { !it.isIndianRegional && it != LanguageCode.UNSPECIFIED }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Source Mode selector
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Source Format",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SourceModeChip(
                        label = "REST JSON",
                        selected = state.sourceMode == SourceMode.REST_JSON,
                        onClick = { onSourceModeChange(SourceMode.REST_JSON) },
                        modifier = Modifier.testTag("setup_mode_rest_json")
                    )
                    SourceModeChip(
                        label = "M3U / XMLTV",
                        selected = state.sourceMode == SourceMode.M3U_XMLTV,
                        onClick = { onSourceModeChange(SourceMode.M3U_XMLTV) },
                        modifier = Modifier.testTag("setup_mode_m3u_xmltv")
                    )
                    SourceModeChip(
                        label = "Xtream Codes",
                        selected = state.sourceMode == SourceMode.XTREAM_CODES,
                        onClick = { onSourceModeChange(SourceMode.XTREAM_CODES) },
                        modifier = Modifier.testTag("setup_mode_xtream_codes")
                    )
                }

                HorizontalDivider(color = colors.glassBorder)
                Text(
                    text = "Quick Public Presets (Free-to-Air)",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onSourceModeChange(SourceMode.M3U_XMLTV)
                            onProfileNameChange("India Free TV")
                            onBaseUrlChange("https://iptv-org.github.io/iptv/countries/in.m3u")
                        }
                    ) {
                        Text("India Live TV")
                    }
                    OutlinedButton(
                        onClick = {
                            onSourceModeChange(SourceMode.M3U_XMLTV)
                            onProfileNameChange("Global Free TV")
                            onBaseUrlChange("https://iptv-org.github.io/iptv/index.m3u")
                        }
                    ) {
                        Text("Global Live TV")
                    }
                }

                OutlinedTextField(
                    value = state.profileName,
                    onValueChange = onProfileNameChange,
                    label = { Text("Profile Name (Optional)") },
                    placeholder = { Text("e.g. Home IPTV Feed") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_profile_name_input")
                )

                val urlLabel = when (state.sourceMode) {
                    SourceMode.REST_JSON -> "Base URL"
                    SourceMode.M3U_XMLTV -> "Playlist URL"
                    SourceMode.XTREAM_CODES -> "Server URL"
                }
                OutlinedTextField(
                    value = state.baseUrl,
                    onValueChange = onBaseUrlChange,
                    label = { Text(urlLabel) },
                    placeholder = {
                        Text(
                            when (state.sourceMode) {
                                SourceMode.REST_JSON -> "https://api.example.com/channels"
                                SourceMode.M3U_XMLTV -> "https://example.com/playlist.m3u8"
                                SourceMode.XTREAM_CODES -> "https://xtream.example.com:8080"
                            }
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                clipboard.getText()?.text?.let(onPasteBaseUrl)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "Paste URL"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_url_input")
                )

                when (state.sourceMode) {
                    SourceMode.REST_JSON -> {
                        OutlinedTextField(
                            value = state.apiKey,
                            onValueChange = onApiKeyChange,
                            label = { Text("API Key") },
                            placeholder = { Text("Enter provider API key") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                Row {
                                    IconButton(
                                        onClick = {
                                            clipboard.getText()?.text?.let(onPasteApiKey)
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentPaste,
                                            contentDescription = "Paste API Key"
                                        )
                                    }
                                    IconButton(onClick = { showApiKey = !showApiKey }) {
                                        Icon(
                                            imageVector = if (showApiKey) {
                                                Icons.Rounded.VisibilityOff
                                            } else {
                                                Icons.Rounded.Visibility
                                            },
                                            contentDescription = "Toggle API key visibility"
                                        )
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_api_key_input")
                        )

                        Text(
                            text = "API Key Placement",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SourceModeChip(
                                label = "X-API-Key",
                                selected = state.authPlacement == AuthPlacement.HEADER_X_API_KEY,
                                onClick = { onAuthPlacementChange(AuthPlacement.HEADER_X_API_KEY) }
                            )
                            SourceModeChip(
                                label = "Bearer",
                                selected = state.authPlacement == AuthPlacement.BEARER_TOKEN,
                                onClick = { onAuthPlacementChange(AuthPlacement.BEARER_TOKEN) }
                            )
                            SourceModeChip(
                                label = "Query Param",
                                selected = state.authPlacement == AuthPlacement.QUERY_PARAM,
                                onClick = { onAuthPlacementChange(AuthPlacement.QUERY_PARAM) }
                            )
                        }

                        if (state.authPlacement == AuthPlacement.HEADER_X_API_KEY) {
                            OutlinedTextField(
                                value = state.customHeaderName,
                                onValueChange = onCustomHeaderNameChange,
                                label = { Text("Header Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else if (state.authPlacement == AuthPlacement.QUERY_PARAM) {
                            OutlinedTextField(
                                value = state.queryParamName,
                                onValueChange = onQueryParamNameChange,
                                label = { Text("Query Parameter Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    SourceMode.M3U_XMLTV -> {
                        OutlinedTextField(
                            value = state.apiKey,
                            onValueChange = onApiKeyChange,
                            label = { Text("API Key / Token (Optional)") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = "Toggle token visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_api_key_input")
                        )
                    }

                    SourceMode.XTREAM_CODES -> {
                        OutlinedTextField(
                            value = state.username,
                            onValueChange = onUsernameChange,
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_username_input")
                        )
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = onPasswordChange,
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = if (showPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(
                                        imageVector = if (showPassword) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = "Toggle password visibility"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("setup_password_input")
                        )
                    }
                }

                OutlinedTextField(
                    value = state.epgUrl,
                    onValueChange = onEpgUrlChange,
                    label = { Text("EPG / XMLTV URL (Optional)") },
                    placeholder = { Text("Auto-detected from playlist if available") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_epg_url_input")
                )

                // Advanced expandable: custom HTTP headers + JSON field mapping overrides
                TextButton(
                    onClick = onToggleAdvanced,
                    modifier = Modifier.testTag("setup_advanced_toggle")
                ) {
                    Icon(
                        imageVector = if (state.isAdvancedExpanded) {
                            Icons.Rounded.ExpandLess
                        } else {
                            Icons.Rounded.ExpandMore
                        },
                        contentDescription = null
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Field Mapping & Custom Headers")
                }

                AnimatedVisibility(visible = state.isAdvancedExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(color = colors.glassBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom HTTP Headers",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary
                            )
                            TextButton(onClick = onAddCustomHeader) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Add Header")
                            }
                        }

                        state.customHeaders.forEach { header ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = header.key,
                                    onValueChange = { onUpdateCustomHeader(header.id, it, header.value) },
                                    label = { Text("Header") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = header.value,
                                    onValueChange = { onUpdateCustomHeader(header.id, header.key, it) },
                                    label = { Text("Value") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onRemoveCustomHeader(header.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Remove header",
                                        tint = colors.error
                                    )
                                }
                            }
                        }

                        if (state.sourceMode == SourceMode.REST_JSON) {
                            HorizontalDivider(color = colors.glassBorder)
                            Text(
                                text = "REST JSON Field Mapping Overrides",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary
                            )
                            val mapping = state.jsonFieldMapping
                            MappingPairRow(
                                leftLabel = "Items Envelope Key",
                                leftValue = mapping.itemsKey.orEmpty(),
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(itemsKey = v.ifBlank { null }) }
                                },
                                rightLabel = "ID Field",
                                rightValue = mapping.idField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(idField = v) }
                                }
                            )
                            MappingPairRow(
                                leftLabel = "Name Field",
                                leftValue = mapping.nameField,
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(nameField = v) }
                                },
                                rightLabel = "Stream URL Field",
                                rightValue = mapping.streamUrlField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(streamUrlField = v) }
                                }
                            )
                            MappingPairRow(
                                leftLabel = "Logo Field",
                                leftValue = mapping.logoField,
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(logoField = v) }
                                },
                                rightLabel = "Category Field",
                                rightValue = mapping.categoryField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(categoryField = v) }
                                }
                            )
                            MappingPairRow(
                                leftLabel = "Country Field",
                                leftValue = mapping.countryField,
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(countryField = v) }
                                },
                                rightLabel = "Language Field",
                                rightValue = mapping.languageField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(languageField = v) }
                                }
                            )
                            MappingPairRow(
                                leftLabel = "Quality Field",
                                leftValue = mapping.qualityField,
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(qualityField = v) }
                                },
                                rightLabel = "EPG ID Field",
                                rightValue = mapping.epgIdField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(epgIdField = v) }
                                }
                            )
                            MappingPairRow(
                                leftLabel = "Channel # Field",
                                leftValue = mapping.channelNumberField,
                                onLeftChange = { v ->
                                    onJsonFieldMappingChange { it.copy(channelNumberField = v) }
                                },
                                rightLabel = "Headers Field",
                                rightValue = mapping.headersField,
                                onRightChange = { v ->
                                    onJsonFieldMappingChange { it.copy(headersField = v) }
                                }
                            )
                            OutlinedTextField(
                                value = mapping.backupUrlsField,
                                onValueChange = { v ->
                                    onJsonFieldMappingChange { it.copy(backupUrlsField = v) }
                                },
                                label = { Text("Backup URLs Field") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        // Test & Preview button + live result card
        OutlinedButton(
            onClick = onTestConnection,
            enabled = state.canTestOrSave && !state.isTesting && !state.isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("setup_test_preview_btn")
        ) {
            if (state.isTesting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(8.dp))
                Text("Testing Connection...")
            } else {
                Icon(Icons.Rounded.NetworkCheck, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Test & Preview")
            }
        }

        state.connectionPreview?.let { preview ->
            ConnectionPreviewCard(preview = preview)
        }

        state.testErrorMessage?.let { errorMsg ->
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.error.copy(alpha = 0.5f)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colors.error
                    )
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error
                    )
                }
            }
        }

        // Step 2 (inline on same screen): Indian-first "Your Languages" quick picker
        if (!state.isAddProfileMode) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Your Languages",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Optional — pick your preferred languages for Home & default filters (defaults to Hindi & English if none selected).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LanguageCode.indianRegionalLanguages.forEach { lang ->
                            val tag = "lang_picker_${lang.iso1.ifBlank { lang.iso2 }}"
                            val isSelected = lang in state.selectedLanguages
                            LanguagePill(
                                language = lang,
                                isSelected = isSelected,
                                onClick = { onToggleLanguage(lang) },
                                modifier = Modifier.testTag(tag)
                            )
                        }
                    }

                    TextButton(onClick = onToggleShowAllGlobalLanguages) {
                        Text(
                            text = if (state.showAllGlobalLanguages) {
                                "Hide Global Languages"
                            } else {
                                "Show Global Languages"
                            }
                        )
                    }

                    AnimatedVisibility(visible = state.showAllGlobalLanguages) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            globalLanguages.forEach { lang ->
                                val tag = "lang_picker_${lang.iso1.ifBlank { lang.iso2 }}"
                                val isSelected = lang in state.selectedLanguages
                                LanguagePill(
                                    language = lang,
                                    isSelected = isSelected,
                                    onClick = { onToggleLanguage(lang) },
                                    modifier = Modifier.testTag(tag)
                                )
                            }
                        }
                    }
                }
            }
        }

        state.saveErrorMessage?.let { saveErr ->
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = colors.error.copy(alpha = 0.5f)
            ) {
                Text(
                    text = saveErr,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.error
                )
            }
        }

        // Save / Cancel row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (onCancel != null) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !state.isSaving,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
            }
            Button(
                onClick = onSaveProfile,
                enabled = state.canTestOrSave && !state.isSaving,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("setup_save_btn")
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Syncing...")
                } else {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SourceModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.accent.copy(alpha = 0.20f),
            selectedLabelColor = colors.accent
        ),
        modifier = modifier
    )
}

@Composable
private fun MappingPairRow(
    leftLabel: String,
    leftValue: String,
    onLeftChange: (String) -> Unit,
    rightLabel: String,
    rightValue: String,
    onRightChange: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = leftValue,
            onValueChange = onLeftChange,
            label = { Text(leftLabel) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = rightValue,
            onValueChange = onRightChange,
            label = { Text(rightLabel) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionPreviewCard(preview: ConnectionPreview) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setup_preview_card"),
        borderColor = colors.success.copy(alpha = 0.45f)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = colors.success
                    )
                    Text(
                        text = "Connection Verified",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.success
                    )
                }
                Text(
                    text = "${preview.latencyMs} ms",
                    style = ObsidianTextStyles.telemetry,
                    color = colors.textSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PreviewStatMetric(
                    value = preview.totalChannels.toString(),
                    label = "Channels",
                    modifier = Modifier.weight(1f)
                )
                PreviewStatMetric(
                    value = preview.indiaChannelCount.toString(),
                    label = "India",
                    modifier = Modifier.weight(1f)
                )
                PreviewStatMetric(
                    value = preview.detectedLanguageCount.toString(),
                    label = "Languages",
                    modifier = Modifier.weight(1f)
                )
                PreviewStatMetric(
                    value = if (preview.hasEpg) "Ready" else "None",
                    label = "EPG",
                    modifier = Modifier.weight(1f)
                )
            }

            if (preview.detectedLanguages.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    preview.detectedLanguages.take(8).forEach { lang ->
                        LanguagePill(language = lang)
                    }
                }
            }

            if (preview.sampleChannelNames.isNotEmpty()) {
                Text(
                    text = "Sample: ${preview.sampleChannelNames.take(4).joinToString(" • ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PreviewStatMetric(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary
        )
    }
}
