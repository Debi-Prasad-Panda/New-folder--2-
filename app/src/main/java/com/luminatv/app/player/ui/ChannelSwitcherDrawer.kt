package com.luminatv.app.player.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode

/**
 * Slide-in translucent channel switcher drawer rendered over the live video player.
 * Supports instant search, language filter pills, category filter chips, and one-tap channel zapping.
 */
@Composable
fun ChannelSwitcherDrawer(
    channels: List<ChannelPlaybackTarget>,
    currentChannelKey: String?,
    onSelectChannel: (ChannelPlaybackTarget) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf<LanguageCode?>(null) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }

    val availableLanguages = remember(channels) {
        channels.map { it.primaryLanguage }
            .filter { it != LanguageCode.UNSPECIFIED }
            .distinct()
            .sortedBy { it.indianPriorityOrder }
    }

    val availableCategories = remember(channels) {
        channels.map { it.category.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    val filteredChannels = remember(channels, searchQuery, selectedLanguage, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        channels.filter { ch ->
            val matchesQuery = q.isEmpty() ||
                ch.name.lowercase().contains(q) ||
                (ch.channelNumber?.toString()?.contains(q) == true) ||
                (ch.currentProgramTitle?.lowercase()?.contains(q) == true)
            val matchesLanguage = selectedLanguage == null ||
                ch.primaryLanguage == selectedLanguage ||
                ch.languages.contains(selectedLanguage)
            val matchesCategory = selectedCategory == null ||
                ch.category.equals(selectedCategory, ignoreCase = true)
            matchesQuery && matchesLanguage && matchesCategory
        }
    }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .widthIn(min = 280.dp, max = 380.dp)
            .fillMaxWidth(0.84f),
        shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
        color = colors.glassSurface,
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Channel Switcher",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "${filteredChannels.size} of ${channels.size} channels",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close switcher",
                        tint = colors.textPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Search channel, number, or show") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp)
            )

            if (availableLanguages.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(availableLanguages, key = { it.name }) { lang ->
                        LanguagePill(
                            language = lang,
                            isSelected = selectedLanguage == lang,
                            onClick = {
                                selectedLanguage = if (selectedLanguage == lang) null else lang
                            }
                        )
                    }
                }
            }

            if (availableCategories.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(availableCategories, key = { it }) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = {
                                selectedCategory = if (selectedCategory == category) null else category
                            },
                            label = { Text(category, maxLines = 1) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = colors.glassBorder)
            Spacer(modifier = Modifier.height(8.dp))

            if (filteredChannels.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No matching channels",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(
                        items = filteredChannels,
                        key = { it.stableKey }
                    ) { channel ->
                        val isCurrent = channel.stableKey == currentChannelKey
                        SwitcherChannelRow(
                            channel = channel,
                            isCurrent = isCurrent,
                            onClick = { onSelectChannel(channel) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitcherChannelRow(
    channel: ChannelPlaybackTarget,
    isCurrent: Boolean,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (isCurrent) colors.accent.copy(alpha = 0.16f) else colors.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isCurrent) colors.accent.copy(alpha = 0.75f) else colors.glassBorder
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (channel.channelNumber != null) {
                Text(
                    text = channel.channelNumber.toString().padStart(3, '0'),
                    style = ObsidianTextStyles.channelNumber,
                    color = if (isCurrent) colors.accent else colors.textSecondary,
                    modifier = Modifier.width(34.dp)
                )
            }

            ChannelLogo(
                name = channel.name,
                logoUrl = channel.logoUrl,
                size = 40.dp,
                shape = RoundedCornerShape(10.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCurrent) {
                        LiveDot(showLabel = false, dotSize = 7.dp)
                    }
                }

                val subtitle = channel.currentProgramTitle ?: channel.category.ifBlank { "Live TV" }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (channel.primaryLanguage != LanguageCode.UNSPECIFIED) {
                        Text(
                            text = channel.primaryLanguage.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accent
                        )
                    }
                    QualityBadge(qualityTier = channel.qualityTier)
                }
            }
        }
    }
}

private val previewSwitcherChannels = listOf(
    ChannelPlaybackTarget(
        stableKey = "ch_1",
        name = "DD National HD",
        channelNumber = 101,
        streamUrl = "https://example.com/101.m3u8",
        category = "Entertainment",
        primaryLanguage = LanguageCode.HINDI,
        qualityTier = QualityTier.FHD_1080P,
        currentProgramTitle = "Evening News"
    ),
    ChannelPlaybackTarget(
        stableKey = "ch_2",
        name = "Sun TV 4K",
        channelNumber = 204,
        streamUrl = "https://example.com/204.m3u8",
        category = "Entertainment",
        primaryLanguage = LanguageCode.TAMIL,
        qualityTier = QualityTier.UHD_4K,
        currentProgramTitle = "Prime Cinema"
    ),
    ChannelPlaybackTarget(
        stableKey = "ch_3",
        name = "BBC World News",
        channelNumber = 305,
        streamUrl = "https://example.com/305.m3u8",
        category = "News",
        primaryLanguage = LanguageCode.ENGLISH,
        qualityTier = QualityTier.HD_720P,
        currentProgramTitle = "Global Horizon"
    )
)

@Preview(name = "ChannelSwitcher - Dark", showBackground = true, backgroundColor = 0xFF0A0C12)
@Composable
private fun ChannelSwitcherDrawerDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.fillMaxSize().background(ObsidianTheme.colors.canvas)) {
            ChannelSwitcherDrawer(
                channels = previewSwitcherChannels,
                currentChannelKey = "ch_1",
                onSelectChannel = {},
                onDismiss = {},
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

@Preview(name = "ChannelSwitcher - Light", showBackground = true, backgroundColor = 0xFFF8FAFC)
@Composable
private fun ChannelSwitcherDrawerLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        Box(modifier = Modifier.fillMaxSize().background(ObsidianTheme.colors.canvas)) {
            ChannelSwitcherDrawer(
                channels = previewSwitcherChannels,
                currentChannelKey = "ch_2",
                onSelectChannel = {},
                onDismiss = {},
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}
