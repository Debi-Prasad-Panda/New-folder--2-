package com.luminatv.app.feature.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.LanguageCode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LanguageOverrideSheet(
    channel: ChannelSummary,
    onSaveOverride: (stableKey: String, languages: Set<LanguageCode>) -> Unit,
    onClearOverride: (stableKey: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedLanguages by remember(channel.stableKey) {
        mutableStateOf(
            channel.languages
                .filter { it != LanguageCode.UNSPECIFIED }
                .toSet()
        )
    }

    val indianLanguages = remember { LanguageCode.indianRegionalLanguages }
    val globalLanguages = remember {
        LanguageCode.entries.filter {
            !it.isIndianRegional && it != LanguageCode.UNSPECIFIED
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        modifier = modifier.testTag("language_override_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Set Channel Language",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (channel.hasManualLanguageOverride) {
                        "Manual override active • Select one or more languages"
                    } else {
                        "Select one or more languages to override auto-detection"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Indian Regional",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    indianLanguages.forEach { lang ->
                        LanguagePill(
                            language = lang,
                            isSelected = lang in selectedLanguages,
                            onClick = {
                                selectedLanguages = if (lang in selectedLanguages) {
                                    selectedLanguages - lang
                                } else {
                                    selectedLanguages + lang
                                }
                            }
                        )
                    }
                }

                Text(
                    text = "Global",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    globalLanguages.forEach { lang ->
                        LanguagePill(
                            language = lang,
                            isSelected = lang in selectedLanguages,
                            onClick = {
                                selectedLanguages = if (lang in selectedLanguages) {
                                    selectedLanguages - lang
                                } else {
                                    selectedLanguages + lang
                                }
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onClearOverride(channel.stableKey)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear Override")
                }
                Button(
                    onClick = {
                        if (selectedLanguages.isNotEmpty()) {
                            onSaveOverride(channel.stableKey, selectedLanguages)
                            onDismiss()
                        }
                    },
                    enabled = selectedLanguages.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
