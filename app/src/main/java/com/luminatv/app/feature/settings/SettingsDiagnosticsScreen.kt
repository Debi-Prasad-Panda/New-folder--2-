package com.luminatv.app.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.BuildConfig
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.updater.AppUpdateManager
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.sync.HealthCheckProgress
import com.luminatv.app.data.sync.SyncStateStatus

@Composable
fun SettingsDiagnosticsScreen(
    onNavigateToAddProfile: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsDiagnosticsContent(
        state = state,
        onSelectThemeMode = viewModel::setThemeMode,
        onNavigateToAddProfile = onNavigateToAddProfile,
        onSwitchProfile = viewModel::switchProfile,
        onDeleteProfile = viewModel::deleteProfile,
        onSyncNow = viewModel::syncNow,
        onSelectSyncInterval = viewModel::setSyncInterval,
        onToggleIndiaFirst = viewModel::setIndiaFirstPriority,
        onTogglePreferredLanguage = viewModel::togglePreferredLanguage,
        onSelectBufferProfile = viewModel::setBufferProfile,
        onSelectDataSaverCap = viewModel::setDataSaverCap,
        onToggleAudioSoftwareFallback = viewModel::setAudioSoftwareFallback,
        onSaveCustomUserAgent = viewModel::saveCustomUserAgent,
        onUpsertCustomHeader = viewModel::upsertCustomHeader,
        onRemoveCustomHeader = viewModel::removeCustomHeader,
        onToggleHideAdultGroups = viewModel::setHideAdultGroups,
        onSetOrChangePin = viewModel::setOrChangePin,
        onClearPin = viewModel::clearPin,
        onDismissPinMessages = viewModel::dismissPinMessages,
        onRunBulkHealthCheck = viewModel::runBulkHealthCheck,
        initialUpdateManifestUrl = AppUpdateManager.DEFAULT_UPDATE_MANIFEST_URL,
        isCheckingUpdates = state.isCheckingUpdates,
        updateStatusMessage = state.updateStatusMessage,
        onCheckForUpdates = viewModel::checkForUpdates,
        modifier = modifier
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsDiagnosticsContent(
    state: SettingsUiState,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onNavigateToAddProfile: () -> Unit,
    onSwitchProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSelectSyncInterval: (SyncInterval) -> Unit,
    onToggleIndiaFirst: (Boolean) -> Unit,
    onTogglePreferredLanguage: (LanguageCode) -> Unit,
    onSelectBufferProfile: (BufferProfile) -> Unit,
    onSelectDataSaverCap: (DataSaverCap) -> Unit,
    onToggleAudioSoftwareFallback: (Boolean) -> Unit,
    onSaveCustomUserAgent: (String) -> Unit,
    onUpsertCustomHeader: (String, String) -> Unit,
    onRemoveCustomHeader: (String) -> Unit,
    onToggleHideAdultGroups: (Boolean) -> Unit,
    onSetOrChangePin: (String?, String) -> Unit,
    onClearPin: (String) -> Unit,
    onDismissPinMessages: () -> Unit,
    onRunBulkHealthCheck: () -> Unit,
    modifier: Modifier = Modifier,
    appVersionName: String = BuildConfig.VERSION_NAME,
    appVersionCode: Int = BuildConfig.VERSION_CODE,
    initialUpdateManifestUrl: String = DEFAULT_UPDATE_MANIFEST_URL,
    isCheckingUpdates: Boolean = false,
    updateStatusMessage: String? = null,
    onCheckForUpdates: (String) -> Unit = {}
) {
    val colors = ObsidianTheme.colors
    var showPinDialog by remember { mutableStateOf(false) }
    var showClearPinDialog by remember { mutableStateOf(false) }
    var showAddHeaderDialog by remember { mutableStateOf(false) }
    var updateManifestUrlDraft by remember(initialUpdateManifestUrl) {
        mutableStateOf(initialUpdateManifestUrl)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("settings_screen"),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings & Diagnostics",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                Text(
                    text = "Appearance, IPTV profiles, playback tuning, parental lock & stream health",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        // 1. Appearance
        item(key = "appearance") {
            SettingsSectionCard(
                icon = Icons.Rounded.Palette,
                title = "Appearance",
                subtitle = "Obsidian Broadcast dark mode is default"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeModeChip(
                        label = "Dark",
                        selected = state.themeMode == ThemeMode.DARK,
                        testTag = "settings_theme_dark",
                        onClick = { onSelectThemeMode(ThemeMode.DARK) }
                    )
                    ThemeModeChip(
                        label = "Light",
                        selected = state.themeMode == ThemeMode.LIGHT,
                        testTag = "settings_theme_light",
                        onClick = { onSelectThemeMode(ThemeMode.LIGHT) }
                    )
                    ThemeModeChip(
                        label = "System",
                        selected = state.themeMode == ThemeMode.SYSTEM,
                        testTag = "settings_theme_system",
                        onClick = { onSelectThemeMode(ThemeMode.SYSTEM) }
                    )
                }
            }
        }

        // 2. IPTV API Profiles & Sync
        item(key = "profiles_sync") {
            SettingsSectionCard(
                icon = Icons.Rounded.Sync,
                title = "IPTV API Profiles & Sync",
                subtitle = "Manage playlist sources and background refresh"
            ) {
                if (state.profiles.isEmpty()) {
                    Text(
                        text = "No IPTV profiles configured yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.profiles.forEach { profile ->
                            val isActive = profile.id == state.activeProfileId || profile.isActive
                            ProfileRowCard(
                                profile = profile,
                                isActive = isActive,
                                onSelect = { onSwitchProfile(profile.id) },
                                onDelete = { onDeleteProfile(profile.id) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onNavigateToAddProfile,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_add_profile")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Profile")
                    }

                    val isSyncing = state.syncStatus.status == SyncStateStatus.SYNCING
                    Button(
                        onClick = onSyncNow,
                        enabled = state.activeProfileId != null && !isSyncing,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_sync_now")
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sync Now")
                        }
                    }
                }

                state.actionMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent
                    )
                }

                HorizontalDivider(color = colors.glassBorder)

                Text(
                    text = "Background Sync Interval",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyncInterval.entries.forEach { interval ->
                        val label = when (interval) {
                            SyncInterval.MANUAL -> "Manual"
                            SyncInterval.HOURS_6 -> "6 Hours"
                            SyncInterval.HOURS_12 -> "12 Hours"
                            SyncInterval.HOURS_24 -> "24 Hours"
                        }
                        SelectableOptionChip(
                            label = label,
                            selected = state.syncInterval == interval,
                            testTag = "settings_sync_interval_${interval.name.lowercase()}",
                            onClick = { onSelectSyncInterval(interval) }
                        )
                    }
                }
            }
        }

        // 3. India & Language Preferences
        item(key = "india_languages") {
            SettingsSectionCard(
                icon = Icons.Rounded.Translate,
                title = "India & Language Preferences",
                subtitle = "Prioritize Indian feeds and regional audio tracks"
            ) {
                SettingsSwitchRow(
                    title = "India-First Priority",
                    subtitle = "Rank Indian channels and regional languages first",
                    checked = state.indiaFirstPriority,
                    testTag = "settings_india_first_switch",
                    onCheckedChange = onToggleIndiaFirst
                )

                HorizontalDivider(color = colors.glassBorder)

                Text(
                    text = "Preferred Languages",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LanguageCode.indianRegionalLanguages.forEach { language ->
                        val selected = language in state.preferredLanguages
                        LanguagePill(
                            language = language,
                            isSelected = selected,
                            isPreferred = selected,
                            onClick = { onTogglePreferredLanguage(language) },
                            modifier = Modifier.testTag("settings_lang_${language.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // 4. Player & Network
        item(key = "player_network") {
            var userAgentDraft by remember(state.customUserAgent) {
                mutableStateOf(state.customUserAgent)
            }
            SettingsSectionCard(
                icon = Icons.Rounded.Tune,
                title = "Player & Network",
                subtitle = "Buffering, data saver, decoder fallback & HTTP headers"
            ) {
                Text(
                    text = "Buffer Profile",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BufferProfile.entries.forEach { profile ->
                        val label = when (profile) {
                            BufferProfile.FAST_ZAP -> "Fast Zap"
                            BufferProfile.BALANCED -> "Balanced"
                            BufferProfile.ANTI_FREEZE -> "Anti-Freeze"
                        }
                        SelectableOptionChip(
                            label = label,
                            selected = state.bufferProfile == profile,
                            testTag = "settings_buffer_${profile.name.lowercase()}",
                            onClick = { onSelectBufferProfile(profile) }
                        )
                    }
                }

                Text(
                    text = "Data Saver Resolution Cap",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DataSaverCap.entries.forEach { cap ->
                        val label = when (cap) {
                            DataSaverCap.OFF -> "Off (Max)"
                            DataSaverCap.CAP_720P -> "720p Cap"
                            DataSaverCap.CAP_480P -> "480p Cap"
                        }
                        SelectableOptionChip(
                            label = label,
                            selected = state.dataSaverCap == cap,
                            testTag = "settings_datasaver_${cap.name.lowercase()}",
                            onClick = { onSelectDataSaverCap(cap) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "Audio Software Fallback",
                    subtitle = "Use FFmpeg/software audio decoding when hardware AC3/EAC3 fails",
                    checked = state.audioSoftwareFallback,
                    testTag = "settings_audio_fallback_switch",
                    onCheckedChange = onToggleAudioSoftwareFallback
                )

                HorizontalDivider(color = colors.glassBorder)

                OutlinedTextField(
                    value = userAgentDraft,
                    onValueChange = { userAgentDraft = it },
                    label = { Text("Custom User-Agent") },
                    placeholder = { Text("LuminaTV/1.0 (Android)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_user_agent_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { onSaveCustomUserAgent(userAgentDraft) },
                        modifier = Modifier.testTag("settings_save_user_agent")
                    ) {
                        Text("Save User-Agent")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Custom HTTP Headers (${state.customHeaders.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary
                    )
                    TextButton(
                        onClick = { showAddHeaderDialog = true },
                        modifier = Modifier.testTag("settings_add_header")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Header")
                    }
                }

                state.customHeaders.forEach { (key, value) ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surfaceVariant,
                        border = BorderStroke(1.dp, colors.glassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onRemoveCustomHeader(key) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Remove header $key",
                                    tint = colors.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Parental Control
        item(key = "parental_control") {
            SettingsSectionCard(
                icon = Icons.Rounded.Lock,
                title = "Parental Control",
                subtitle = "Hide adult/locked groups and protect with a 4-digit PIN"
            ) {
                SettingsSwitchRow(
                    title = "Hide Adult & Locked Groups",
                    subtitle = "Exclude adult-marked channels from Home, Channels & Library",
                    checked = state.hideAdultGroups,
                    testTag = "settings_hide_adult_switch",
                    onCheckedChange = onToggleHideAdultGroups
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onDismissPinMessages()
                            showPinDialog = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_set_pin_button")
                    ) {
                        Text(if (state.isPinSet) "Change PIN" else "Set 4-Digit PIN")
                    }

                    if (state.isPinSet) {
                        OutlinedButton(
                            onClick = {
                                onDismissPinMessages()
                                showClearPinDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_clear_pin_button"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                            border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f))
                        ) {
                            Text("Clear PIN")
                        }
                    }
                }

                state.pinFeedbackMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.success,
                        modifier = Modifier.testTag("settings_pin_feedback")
                    )
                }
                state.pinErrorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.testTag("settings_pin_error")
                    )
                }
            }
        }

        // 6. Stream Diagnostics
        item(key = "stream_diagnostics") {
            SettingsSectionCard(
                icon = Icons.Rounded.HealthAndSafety,
                title = "Stream Diagnostics",
                subtitle = "Probe channels in the active profile for online/offline status"
            ) {
                val progress = state.healthCheckProgress
                Button(
                    onClick = onRunBulkHealthCheck,
                    enabled = state.activeProfileId != null && !progress.isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_run_health_check")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HealthAndSafety,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (progress.isRunning) "Checking Streams…" else "Run Bulk Health Check"
                    )
                }

                if (progress.isRunning || progress.totalCount > 0 || progress.lastCompletedEpochMs != null) {
                    HealthCheckProgressCard(progress = progress)
                }
            }
        }

        // 7. App Updates
        item(key = "app_updates") {
            SettingsSectionCard(
                icon = Icons.Rounded.SystemUpdate,
                title = "App Updates",
                subtitle = "Current version and in-app release manifest",
                modifier = Modifier.testTag("settings_app_updates_card")
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Installed Version",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary
                            )
                            Text(
                                text = "v$appVersionName (build $appVersionCode)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.textPrimary,
                                modifier = Modifier.testTag("settings_app_version_text")
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                            border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "RELEASE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = updateManifestUrlDraft,
                    onValueChange = { updateManifestUrlDraft = it },
                    label = { Text("Update Manifest URL") },
                    placeholder = { Text(DEFAULT_UPDATE_MANIFEST_URL) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceVariant.copy(alpha = 0.65f),
                        unfocusedContainerColor = colors.surfaceVariant.copy(alpha = 0.45f),
                        focusedBorderColor = colors.accent.copy(alpha = 0.7f),
                        unfocusedBorderColor = colors.glassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_update_manifest_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (updateManifestUrlDraft != DEFAULT_UPDATE_MANIFEST_URL) {
                        OutlinedButton(
                            onClick = { updateManifestUrlDraft = DEFAULT_UPDATE_MANIFEST_URL },
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Reset")
                        }
                    }
                    Button(
                        onClick = { onCheckForUpdates(updateManifestUrlDraft.trim()) },
                        enabled = !isCheckingUpdates && updateManifestUrlDraft.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_check_updates_btn")
                    ) {
                        if (isCheckingUpdates) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Checking…")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Check for Updates", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                updateStatusMessage?.let { statusMsg ->
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent,
                        modifier = Modifier.testTag("settings_update_status_text")
                    )
                }
            }
        }
    }

    if (showPinDialog) {
        PinEntryDialog(
            isPinCurrentlySet = state.isPinSet,
            errorMessage = state.pinErrorMessage,
            onDismiss = {
                showPinDialog = false
                onDismissPinMessages()
            },
            onConfirm = { currentPin, newPin ->
                onSetOrChangePin(currentPin, newPin)
            }
        )
        LaunchedEffect(state.pinFeedbackMessage) {
            if (state.pinFeedbackMessage != null) {
                showPinDialog = false
            }
        }
    }

    if (showClearPinDialog) {
        ClearPinDialog(
            errorMessage = state.pinErrorMessage,
            onDismiss = {
                showClearPinDialog = false
                onDismissPinMessages()
            },
            onConfirm = { currentPin ->
                onClearPin(currentPin)
            }
        )
        LaunchedEffect(state.isPinSet) {
            if (!state.isPinSet) {
                showClearPinDialog = false
            }
        }
    }

    if (showAddHeaderDialog) {
        AddCustomHeaderDialog(
            onDismiss = { showAddHeaderDialog = false },
            onConfirm = { key, value ->
                onUpsertCustomHeader(key, value)
                showAddHeaderDialog = false
            }
        )
    }
}

private const val DEFAULT_UPDATE_MANIFEST_URL =
    "https://api.github.com/repos/luminatv/luminatv/releases/latest"

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.10f),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.35f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun ThemeModeChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    SelectableOptionChip(
        label = label,
        selected = selected,
        testTag = testTag,
        onClick = onClick
    )
}

@Composable
private fun SelectableOptionChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.testTag(testTag),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
            selectedLabelColor = colors.accent,
            containerColor = colors.surfaceVariant.copy(alpha = 0.65f),
            labelColor = colors.textSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.glassBorder,
            selectedBorderColor = colors.accent.copy(alpha = 0.65f)
        )
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = ObsidianTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ProfileRowCard(
    profile: IptvProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = ObsidianTheme.colors
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) colors.accent.copy(alpha = if (colors.isDark) 0.14f else 0.08f) else colors.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            if (isActive) colors.accent.copy(alpha = 0.6f) else colors.glassBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_profile_${profile.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isActive) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isActive) "Active profile" else "Inactive profile",
                tint = if (isActive) colors.accent else colors.textMuted
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${profile.sourceMode.name} • ${profile.lastChannelCount} channels",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(34.dp)
                    .testTag("settings_delete_profile_${profile.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Delete profile ${profile.name}",
                    tint = colors.error
                )
            }
        }
    }
}

@Composable
private fun HealthCheckProgressCard(progress: HealthCheckProgress) {
    val colors = ObsidianTheme.colors
    val fraction = if (progress.totalCount > 0) {
        (progress.checkedCount.toFloat() / progress.totalCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.glassBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_health_progress_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (progress.isRunning) {
                        "Probing ${progress.checkedCount} / ${progress.totalCount}"
                    } else {
                        "Checked ${progress.checkedCount} / ${progress.totalCount}"
                    },
                    style = ObsidianTextStyles.telemetry,
                    color = colors.textPrimary
                )
                if (!progress.isRunning && progress.totalCount > 0) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Complete",
                        tint = colors.success,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = colors.accent,
                trackColor = colors.surfaceHigh
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Online: ${progress.onlineCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.success
                )
                Text(
                    text = "Offline: ${progress.offlineCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.error
                )
            }
        }
    }
}

@Composable
private fun PinEntryDialog(
    isPinCurrentlySet: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (currentPin: String?, newPin: String) -> Unit
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isPinCurrentlySet) "Change Parental PIN" else "Set 4-Digit Parental PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isPinCurrentlySet) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { if (it.length <= 4) currentPin = it },
                        label = { Text("Current 4-digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 4) newPin = it },
                    label = { Text("New 4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTheme.colors.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(if (isPinCurrentlySet) currentPin else null, newPin) },
                enabled = newPin.length == 4
            ) {
                Text("Save PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ClearPinDialog(
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (currentPin: String) -> Unit
) {
    var currentPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear Parental PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { if (it.length <= 4) currentPin = it },
                    label = { Text("Enter current 4-digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObsidianTheme.colors.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentPin) },
                enabled = currentPin.length == 4
            ) {
                Text("Clear PIN")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun AddCustomHeaderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var key by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom HTTP Header") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Header Name") },
                    placeholder = { Text("Referer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Header Value") },
                    placeholder = { Text("https://example.in/") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(key, value) },
                enabled = key.isNotBlank()
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun sampleSettingsState(): SettingsUiState = SettingsUiState(
    isLoading = false,
    themeMode = ThemeMode.DARK,
    profiles = listOf(
        IptvProfile(
            id = "p1",
            name = "India Broadcast Pro",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://iptv.example.in/api",
            isActive = true,
            lastChannelCount = 420
        ),
        IptvProfile(
            id = "p2",
            name = "Backup M3U",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = "https://backup.example.in/playlist.m3u",
            isActive = false,
            lastChannelCount = 180
        )
    ),
    activeProfileId = "p1",
    syncInterval = SyncInterval.HOURS_12,
    indiaFirstPriority = true,
    preferredLanguages = setOf(LanguageCode.HINDI, LanguageCode.ENGLISH, LanguageCode.TAMIL),
    bufferProfile = BufferProfile.BALANCED,
    dataSaverCap = DataSaverCap.CAP_720P,
    audioSoftwareFallback = true,
    customUserAgent = "LuminaTV/1.0",
    customHeaders = mapOf("Referer" to "https://iptv.example.in/"),
    hideAdultGroups = true,
    isPinSet = true,
    healthCheckProgress = HealthCheckProgress(
        isRunning = false,
        checkedCount = 420,
        totalCount = 420,
        onlineCount = 398,
        offlineCount = 22,
        lastCompletedEpochMs = 1_700_000_000_000L
    )
)

@Preview(name = "Settings - Dark", showBackground = true, widthDp = 412, heightDp = 1200)
@Composable
private fun SettingsDiagnosticsDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        SettingsDiagnosticsContent(
            state = sampleSettingsState(),
            onSelectThemeMode = {},
            onNavigateToAddProfile = {},
            onSwitchProfile = {},
            onDeleteProfile = {},
            onSyncNow = {},
            onSelectSyncInterval = {},
            onToggleIndiaFirst = {},
            onTogglePreferredLanguage = {},
            onSelectBufferProfile = {},
            onSelectDataSaverCap = {},
            onToggleAudioSoftwareFallback = {},
            onSaveCustomUserAgent = {},
            onUpsertCustomHeader = { _, _ -> },
            onRemoveCustomHeader = {},
            onToggleHideAdultGroups = {},
            onSetOrChangePin = { _, _ -> },
            onClearPin = {},
            onDismissPinMessages = {},
            onRunBulkHealthCheck = {}
        )
    }
}

@Preview(name = "Settings - Light", showBackground = true, widthDp = 412, heightDp = 1200)
@Composable
private fun SettingsDiagnosticsLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        SettingsDiagnosticsContent(
            state = sampleSettingsState().copy(themeMode = ThemeMode.LIGHT),
            onSelectThemeMode = {},
            onNavigateToAddProfile = {},
            onSwitchProfile = {},
            onDeleteProfile = {},
            onSyncNow = {},
            onSelectSyncInterval = {},
            onToggleIndiaFirst = {},
            onTogglePreferredLanguage = {},
            onSelectBufferProfile = {},
            onSelectDataSaverCap = {},
            onToggleAudioSoftwareFallback = {},
            onSaveCustomUserAgent = {},
            onUpsertCustomHeader = { _, _ -> },
            onRemoveCustomHeader = {},
            onToggleHideAdultGroups = {},
            onSetOrChangePin = { _, _ -> },
            onClearPin = {},
            onDismissPinMessages = {},
            onRunBulkHealthCheck = {}
        )
    }
}
