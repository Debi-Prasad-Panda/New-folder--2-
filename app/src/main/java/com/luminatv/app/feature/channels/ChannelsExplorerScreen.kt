package com.luminatv.app.feature.channels

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TableRows
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.ChannelRowSkeleton
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.core.model.ThemeMode

@Composable
fun ChannelsExplorerScreen(
    initialFilter: ChannelFilterState? = null,
    onConsumeInitialFilter: () -> Unit = {},
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ChannelsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialFilter) {
        if (initialFilter != null) {
            viewModel.applyInitialFilter(initialFilter)
            onConsumeInitialFilter()
        }
    }

    ChannelsExplorerContent(
        state = state,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onToggleLanguage = viewModel::toggleLanguage,
        onSetLanguageMatchMode = viewModel::setLanguageMatchMode,
        onToggleCountry = viewModel::toggleCountry,
        onToggleCategory = viewModel::toggleCategory,
        onToggleQuality = viewModel::toggleQuality,
        onToggleRequireHevc = viewModel::toggleRequireHevc,
        onToggleRequire60Fps = viewModel::toggleRequire60Fps,
        onToggleFavoritesOnly = viewModel::toggleFavoritesOnly,
        onToggleHasEpgOnly = viewModel::toggleHasEpgOnly,
        onToggleVerifiedOnlineOnly = viewModel::toggleVerifiedOnlineOnly,
        onToggleHideLockedOrAdult = viewModel::toggleHideLockedOrAdult,
        onSetSortOrder = viewModel::setSortOrder,
        onClearQuickLanguageAndCountry = viewModel::clearQuickLanguageAndCountry,
        onClearAllFilters = viewModel::clearAllFilters,
        onSetViewMode = viewModel::setViewMode,
        onToggleFavorite = viewModel::toggleFavorite,
        onSavePreset = viewModel::savePreset,
        onApplyPreset = viewModel::applyPreset,
        onSetManualLanguageOverride = viewModel::setManualLanguageOverride,
        onClearManualLanguageOverride = viewModel::clearManualLanguageOverride,
        onPlayChannel = { channel, queue ->
            viewModel.recordWatch(channel.stableKey)
            onPlayChannel(
                channel.toPlaybackTarget(),
                queue.map { it.toPlaybackTarget() }
            )
        },
        modifier = modifier
    )
}

@Composable
fun ChannelsExplorerContent(
    state: ChannelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleLanguage: (LanguageCode) -> Unit,
    onSetLanguageMatchMode: (LanguageMatchMode) -> Unit,
    onToggleCountry: (String) -> Unit,
    onToggleCategory: (String) -> Unit,
    onToggleQuality: (QualityTier) -> Unit,
    onToggleRequireHevc: () -> Unit,
    onToggleRequire60Fps: () -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onToggleHasEpgOnly: () -> Unit,
    onToggleVerifiedOnlineOnly: () -> Unit,
    onToggleHideLockedOrAdult: () -> Unit,
    onSetSortOrder: (ChannelSortOrder) -> Unit,
    onClearQuickLanguageAndCountry: () -> Unit,
    onClearAllFilters: () -> Unit,
    onSetViewMode: (ChannelViewMode) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSavePreset: (String, Boolean) -> Unit,
    onApplyPreset: (SavedFilterPreset) -> Unit,
    onSetManualLanguageOverride: (String, Set<LanguageCode>) -> Unit,
    onClearManualLanguageOverride: (String) -> Unit,
    onPlayChannel: (ChannelSummary, List<ChannelSummary>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    var showFilterSheet by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var languageOverrideTarget by remember { mutableStateOf<ChannelSummary?>(null) }
    var localSearchQuery by remember { mutableStateOf(state.filter.searchQuery) }

    LaunchedEffect(state.filter.searchQuery) {
        if (state.filter.searchQuery != localSearchQuery) {
            localSearchQuery = state.filter.searchQuery
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("channels_explorer_screen")
    ) {
        // Sticky Top Bar
        Surface(
            color = colors.glassSurface,
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = localSearchQuery,
                        onValueChange = { updated ->
                            localSearchQuery = updated
                            onSearchQueryChange(updated)
                        },
                        placeholder = {
                            Text(
                                text = "Search channels, #, category...",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = colors.textMuted
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = colors.textSecondary
                            )
                        },
                        trailingIcon = {
                            if (localSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        localSearchQuery = ""
                                        onSearchQueryChange("")
                                    },
                                    modifier = Modifier.testTag("channels_search_clear")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Clear,
                                        contentDescription = "Clear search",
                                        tint = colors.textSecondary
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceVariant.copy(alpha = 0.72f),
                            unfocusedContainerColor = colors.surfaceVariant.copy(alpha = 0.52f),
                            focusedBorderColor = colors.accent.copy(alpha = 0.7f),
                            unfocusedBorderColor = colors.glassBorder,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("channels_search_input")
                    )

                    // Filter button with active badge
                    Surface(
                        shape = CircleShape,
                        color = if (state.filter.activeFilterCount > 0) {
                            colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
                        } else {
                            colors.surfaceVariant.copy(alpha = 0.65f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (state.filter.activeFilterCount > 0) {
                                colors.accent.copy(alpha = 0.55f)
                            } else {
                                colors.glassBorder
                            }
                        )
                    ) {
                        IconButton(
                            onClick = { showFilterSheet = true },
                            modifier = Modifier.testTag("channels_filter_btn")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (state.filter.activeFilterCount > 0) {
                                        Badge(
                                            containerColor = colors.accent,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ) {
                                            Text(
                                                text = state.filter.activeFilterCount.toString(),
                                                style = ObsidianTextStyles.badgeCount
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Open filters",
                                    tint = if (state.filter.activeFilterCount > 0) {
                                        colors.accent
                                    } else {
                                        colors.textPrimary
                                    }
                                )
                            }
                        }
                    }

                    // View mode cycle toggle
                    ViewModeToggleButton(
                        viewMode = state.viewMode,
                        onSetViewMode = onSetViewMode
                    )

                    // Save preset button
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, colors.glassBorder)
                    ) {
                        IconButton(
                            onClick = { showSavePresetDialog = true },
                            modifier = Modifier.testTag("channels_save_preset_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BookmarkAdd,
                                contentDescription = "Save filter preset",
                                tint = colors.textPrimary
                            )
                        }
                    }
                }

                // Quick Language & India-first Country horizontal chip rail
                QuickLanguageAndCountryRail(
                    filter = state.filter,
                    languageFacets = state.languageFacets,
                    countryFacets = state.countryFacets,
                    onSelectAll = onClearQuickLanguageAndCountry,
                    onToggleCountry = onToggleCountry,
                    onToggleLanguage = onToggleLanguage
                )

                // Status row: "Showing X of Y channels" + 1-tap Reset Filters
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Showing ${state.channels.size} of ${state.totalChannelCount} channels",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("channels_status_count")
                    )
                    if (state.hasActiveFiltersOrSearch) {
                        TextButton(
                            onClick = onClearAllFilters,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.testTag("channels_reset_filters_btn")
                        ) {
                            Text(
                                text = "Reset Filters",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = colors.glassBorder)

        // Content Area
        when {
            state.isLoading -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(6, key = { "skeleton_$it" }) {
                        ChannelRowSkeleton()
                    }
                }
            }

            state.channels.isEmpty() -> {
                ChannelsEmptyState(
                    hasActiveFilters = state.hasActiveFiltersOrSearch,
                    onResetFilters = onClearAllFilters,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                )
            }

            else -> {
                val nowEpochMs = System.currentTimeMillis()
                when (state.viewMode) {
                    ChannelViewMode.LIST -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("channels_list_view"),
                            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = state.channels,
                                key = { it.stableKey }
                            ) { channel ->
                                ChannelListCard(
                                    channel = channel,
                                    nowEpochMs = nowEpochMs,
                                    onClick = { onPlayChannel(channel, state.channels) },
                                    onToggleFavorite = { onToggleFavorite(channel.stableKey) },
                                    onOpenLanguageOverride = { languageOverrideTarget = channel }
                                )
                            }
                        }
                    }

                    ChannelViewMode.GRID -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 164.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("channels_grid_view"),
                            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = state.channels,
                                key = { it.stableKey }
                            ) { channel ->
                                ChannelGridCard(
                                    channel = channel,
                                    onClick = { onPlayChannel(channel, state.channels) },
                                    onToggleFavorite = { onToggleFavorite(channel.stableKey) },
                                    onOpenLanguageOverride = { languageOverrideTarget = channel }
                                )
                            }
                        }
                    }

                    ChannelViewMode.COMPACT_EPG -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("channels_compact_epg_view"),
                            contentPadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(
                                items = state.channels,
                                key = { it.stableKey }
                            ) { channel ->
                                ChannelCompactEpgRow(
                                    channel = channel,
                                    nowEpochMs = nowEpochMs,
                                    onClick = { onPlayChannel(channel, state.channels) },
                                    onToggleFavorite = { onToggleFavorite(channel.stableKey) },
                                    onOpenLanguageOverride = { languageOverrideTarget = channel }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        FilterBottomSheet(
            filter = state.filter,
            languageFacets = state.languageFacets,
            countryFacets = state.countryFacets,
            categoryFacets = state.categoryFacets,
            savedPresets = state.savedPresets,
            onToggleLanguage = onToggleLanguage,
            onSetLanguageMatchMode = onSetLanguageMatchMode,
            onToggleCountry = onToggleCountry,
            onToggleCategory = onToggleCategory,
            onToggleQuality = onToggleQuality,
            onToggleRequireHevc = onToggleRequireHevc,
            onToggleRequire60Fps = onToggleRequire60Fps,
            onToggleFavoritesOnly = onToggleFavoritesOnly,
            onToggleHasEpgOnly = onToggleHasEpgOnly,
            onToggleVerifiedOnlineOnly = onToggleVerifiedOnlineOnly,
            onToggleHideLockedOrAdult = onToggleHideLockedOrAdult,
            onSetSortOrder = onSetSortOrder,
            onApplyPreset = onApplyPreset,
            onClearAll = onClearAllFilters,
            onDismiss = { showFilterSheet = false }
        )
    }

    languageOverrideTarget?.let { targetChannel ->
        LanguageOverrideSheet(
            channel = targetChannel,
            onSaveOverride = onSetManualLanguageOverride,
            onClearOverride = onClearManualLanguageOverride,
            onDismiss = { languageOverrideTarget = null }
        )
    }

    if (showSavePresetDialog) {
        SavePresetDialog(
            onSave = { name, isPinned ->
                onSavePreset(name, isPinned)
                showSavePresetDialog = false
            },
            onDismiss = { showSavePresetDialog = false }
        )
    }
}

@Composable
private fun ViewModeToggleButton(
    viewMode: ChannelViewMode,
    onSetViewMode: (ChannelViewMode) -> Unit
) {
    val colors = ObsidianTheme.colors
    val nextMode = when (viewMode) {
        ChannelViewMode.LIST -> ChannelViewMode.GRID
        ChannelViewMode.GRID -> ChannelViewMode.COMPACT_EPG
        ChannelViewMode.COMPACT_EPG -> ChannelViewMode.LIST
    }
    val icon = when (viewMode) {
        ChannelViewMode.LIST -> Icons.AutoMirrored.Rounded.FormatListBulleted
        ChannelViewMode.GRID -> Icons.Rounded.GridView
        ChannelViewMode.COMPACT_EPG -> Icons.Rounded.TableRows
    }
    val label = when (viewMode) {
        ChannelViewMode.LIST -> "List view"
        ChannelViewMode.GRID -> "Grid view"
        ChannelViewMode.COMPACT_EPG -> "Compact EPG view"
    }

    Surface(
        shape = CircleShape,
        color = colors.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        IconButton(
            onClick = { onSetViewMode(nextMode) },
            modifier = Modifier.testTag("channels_view_mode_btn")
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = colors.accent
            )
        }
    }
}

@Composable
private fun QuickLanguageAndCountryRail(
    filter: ChannelFilterState,
    languageFacets: List<LanguageFacetCount>,
    countryFacets: List<CountryFacetCount>,
    onSelectAll: () -> Unit,
    onToggleCountry: (String) -> Unit,
    onToggleLanguage: (LanguageCode) -> Unit
) {
    val colors = ObsidianTheme.colors
    val nonZeroCountries = remember(countryFacets) {
        countryFacets
            .filter { it.count > 0 }
            .sortedByDescending { it.isIndia }
    }
    val nonZeroLanguages = remember(languageFacets) {
        languageFacets.filter { it.count > 0 }
    }
    val isAllSelected = filter.selectedLanguages.isEmpty() && filter.selectedCountries.isEmpty()

    LazyRow(
        modifier = Modifier.testTag("channels_quick_rail"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "quick_all") {
            FilterChip(
                selected = isAllSelected,
                onClick = onSelectAll,
                shape = RoundedCornerShape(999.dp),
                label = { Text("All", maxLines = 1, style = MaterialTheme.typography.labelLarge) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                    selectedLabelColor = colors.accent,
                    containerColor = colors.surfaceVariant.copy(alpha = 0.6f),
                    labelColor = colors.textSecondary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isAllSelected,
                    borderColor = colors.glassBorder,
                    selectedBorderColor = colors.accent.copy(alpha = 0.6f)
                )
            )
        }

        items(
            items = nonZeroCountries,
            key = { "country_${it.countryCode}" }
        ) { country ->
            val prefix = if (country.isIndia) "\uD83C\uDDEE\uD83C\uDDF3 " else ""
            val isCountrySelected = country.countryCode in filter.selectedCountries
            FilterChip(
                selected = isCountrySelected,
                onClick = { onToggleCountry(country.countryCode) },
                shape = RoundedCornerShape(999.dp),
                label = {
                    Text(
                        text = "$prefix${country.countryCode} (${country.count})",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                    selectedLabelColor = colors.accent,
                    containerColor = colors.surfaceVariant.copy(alpha = 0.6f),
                    labelColor = colors.textSecondary
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isCountrySelected,
                    borderColor = colors.glassBorder,
                    selectedBorderColor = colors.accent.copy(alpha = 0.6f)
                )
            )
        }

        items(
            items = nonZeroLanguages,
            key = { "lang_${it.language.name}" }
        ) { facet ->
            LanguagePill(
                language = facet.language,
                count = facet.count,
                isSelected = facet.language in filter.selectedLanguages,
                isPreferred = facet.isPreferred,
                onClick = { onToggleLanguage(facet.language) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelListCard(
    channel: ChannelSummary,
    nowEpochMs: Long,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLanguageOverride: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        borderColor = if (channel.isFavorite) colors.accent.copy(alpha = 0.35f) else colors.glassBorder,
        contentPadding = PaddingValues(0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onOpenLanguageOverride
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelLogo(
                    name = channel.name,
                    logoUrl = channel.logoUrl,
                    size = 50.dp
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        channel.channelNumber?.let { chNum ->
                            Text(
                                text = chNum.toString(),
                                style = ObsidianTextStyles.channelNumber,
                                color = colors.accent
                            )
                        }
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (channel.category.isNotBlank()) {
                            Text(
                                text = channel.category,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        QualityBadge(
                            qualityTier = channel.qualityTier,
                            isHevc = channel.isHevc,
                            is60Fps = channel.is60Fps
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (channel.isFavorite) {
                                Icons.Rounded.Favorite
                            } else {
                                Icons.Rounded.FavoriteBorder
                            },
                            contentDescription = "Toggle favorite",
                            tint = if (channel.isFavorite) colors.liveIndicator else colors.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenLanguageOverride,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Language override",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (channel.currentProgram != null) {
                val program = channel.currentProgram
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiveDot(showLabel = false, dotSize = 6.dp)
                        Text(
                            text = program.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    LinearProgressIndicator(
                        progress = { program.progressFractionAt(nowEpochMs) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = colors.accent,
                        trackColor = colors.surfaceHigh
                    )
                }
            }

            if (channel.languages.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    channel.languages.take(3).forEach { lang ->
                        LanguagePill(language = lang)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelGridCard(
    channel: ChannelSummary,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLanguageOverride: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        borderColor = if (channel.isFavorite) colors.accent.copy(alpha = 0.35f) else colors.glassBorder,
        contentPadding = PaddingValues(0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onOpenLanguageOverride
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ChannelLogo(
                    name = channel.name,
                    logoUrl = channel.logoUrl,
                    size = 42.dp
                )
                Column(horizontalAlignment = Alignment.End) {
                    QualityBadge(
                        qualityTier = channel.qualityTier,
                        isHevc = channel.isHevc,
                        is60Fps = channel.is60Fps
                    )
                    Row {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = if (channel.isFavorite) {
                                    Icons.Rounded.Favorite
                                } else {
                                    Icons.Rounded.FavoriteBorder
                                },
                                contentDescription = "Toggle favorite",
                                tint = if (channel.isFavorite) colors.liveIndicator else colors.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenLanguageOverride,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Language override",
                                tint = colors.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    channel.channelNumber?.let { chNum ->
                        Text(
                            text = chNum.toString(),
                            style = ObsidianTextStyles.channelNumber,
                            color = colors.accent
                        )
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = channel.currentProgram?.title ?: channel.category.ifBlank { "Live TV" },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            channel.languages.firstOrNull()?.let { primaryLang ->
                LanguagePill(
                    language = primaryLang,
                    count = if (channel.languages.size > 1) channel.languages.size else null
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelCompactEpgRow(
    channel: ChannelSummary,
    nowEpochMs: Long,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenLanguageOverride: () -> Unit
) {
    val colors = ObsidianTheme.colors
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.glassSurface,
        border = BorderStroke(
            1.dp,
            if (channel.isFavorite) colors.accent.copy(alpha = 0.35f) else colors.glassBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onOpenLanguageOverride
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            channel.channelNumber?.let { chNum ->
                Text(
                    text = chNum.toString(),
                    style = ObsidianTextStyles.channelNumber,
                    color = colors.accent,
                    modifier = Modifier.width(36.dp)
                )
            }
            ChannelLogo(
                name = channel.name,
                logoUrl = channel.logoUrl,
                size = 32.dp,
                shape = RoundedCornerShape(8.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    QualityBadge(
                        qualityTier = channel.qualityTier,
                        isHevc = channel.isHevc,
                        is60Fps = channel.is60Fps
                    )
                }
                Text(
                    text = channel.currentProgram?.title ?: channel.category.ifBlank { "Live Broadcast" },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                channel.currentProgram?.let { program ->
                    LinearProgressIndicator(
                        progress = { program.progressFractionAt(nowEpochMs) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = colors.accent,
                        trackColor = colors.surfaceHigh
                    )
                }
            }

            channel.languages.firstOrNull()?.let { lang ->
                Text(
                    text = lang.iso1.ifBlank { lang.iso2 }.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = if (channel.isFavorite) {
                        Icons.Rounded.Favorite
                    } else {
                        Icons.Rounded.FavoriteBorder
                    },
                    contentDescription = "Toggle favorite",
                    tint = if (channel.isFavorite) colors.liveIndicator else colors.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(
                onClick = onOpenLanguageOverride,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Language override",
                    tint = colors.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ChannelsEmptyState(
    hasActiveFilters: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (hasActiveFilters) {
                        "No channels match your filters"
                    } else {
                        "No channels available"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = if (hasActiveFilters) {
                        "Try clearing search or active filters to see all channels."
                    } else {
                        "Sync your IPTV profile to load channels."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                if (hasActiveFilters) {
                    OutlinedButton(onClick = onResetFilters) {
                        Text("Reset Filters")
                    }
                }
            }
        }
    }
}

@Composable
private fun SavePresetDialog(
    onSave: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var isPinned by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Smart View Preset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset name") },
                    placeholder = { Text("e.g. Hindi 4K Sports") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pin to Library",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = isPinned,
                        onCheckedChange = { isPinned = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, isPinned) },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ObsidianTheme.colors.accent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun sampleChannelsExplorerState(): ChannelsUiState {
    val now = System.currentTimeMillis()
    val channels = listOf(
        ChannelSummary(
            stableKey = "star_sports_1",
            profileId = "demo",
            name = "Star Sports 1 Dual",
            channelNumber = 101,
            streamUrl = "https://cdn.example.in/ss1.m3u8",
            category = "Cricket & Sports",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            qualityTier = QualityTier.UHD_4K,
            isHevc = true,
            is60Fps = true,
            currentProgram = EpgProgram(
                epgChannelId = "ss1",
                title = "IND vs AUS • Test Match Day 3",
                startTimeEpochMs = now - 1_800_000L,
                endTimeEpochMs = now + 3_600_000L
            ),
            isFavorite = true
        ),
        ChannelSummary(
            stableKey = "aaj_tak",
            profileId = "demo",
            name = "Aaj Tak HD",
            channelNumber = 201,
            streamUrl = "https://cdn.example.in/aajtak.m3u8",
            category = "News",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI),
            qualityTier = QualityTier.FHD_1080P,
            currentProgram = EpgProgram(
                epgChannelId = "aajtak",
                title = "Prime Time Bulletin",
                startTimeEpochMs = now - 900_000L,
                endTimeEpochMs = now + 900_000L
            )
        ),
        ChannelSummary(
            stableKey = "sun_tv",
            profileId = "demo",
            name = "Sun TV HD",
            channelNumber = 301,
            streamUrl = "https://cdn.example.in/suntv.m3u8",
            category = "Entertainment",
            countryCode = "IN",
            languages = listOf(LanguageCode.TAMIL),
            qualityTier = QualityTier.HD_720P
        )
    )
    return ChannelsUiState(
        isLoading = false,
        filter = ChannelFilterState(selectedLanguages = setOf(LanguageCode.HINDI)),
        viewMode = ChannelViewMode.LIST,
        channels = channels,
        totalChannelCount = 312,
        languageFacets = listOf(
            LanguageFacetCount(LanguageCode.HINDI, 180, isPreferred = true),
            LanguageFacetCount(LanguageCode.ENGLISH, 92, isPreferred = true),
            LanguageFacetCount(LanguageCode.TAMIL, 40)
        ),
        countryFacets = listOf(
            CountryFacetCount("IN", "India", 260, isIndia = true),
            CountryFacetCount("US", "United States", 52, isIndia = false)
        ),
        categoryFacets = listOf(
            CategoryFacetCount("Cricket & Sports", 24),
            CategoryFacetCount("News", 65),
            CategoryFacetCount("Entertainment", 110)
        )
    )
}

@Preview(showBackground = true, name = "Channels Explorer - Dark")
@Composable
private fun ChannelsExplorerDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        ChannelsExplorerContent(
            state = sampleChannelsExplorerState(),
            onSearchQueryChange = {},
            onToggleLanguage = {},
            onSetLanguageMatchMode = {},
            onToggleCountry = {},
            onToggleCategory = {},
            onToggleQuality = {},
            onToggleRequireHevc = {},
            onToggleRequire60Fps = {},
            onToggleFavoritesOnly = {},
            onToggleHasEpgOnly = {},
            onToggleVerifiedOnlineOnly = {},
            onToggleHideLockedOrAdult = {},
            onSetSortOrder = {},
            onClearQuickLanguageAndCountry = {},
            onClearAllFilters = {},
            onSetViewMode = {},
            onToggleFavorite = {},
            onSavePreset = { _, _ -> },
            onApplyPreset = {},
            onSetManualLanguageOverride = { _, _ -> },
            onClearManualLanguageOverride = {},
            onPlayChannel = { _, _ -> }
        )
    }
}

@Preview(showBackground = true, name = "Channels Explorer - Light")
@Composable
private fun ChannelsExplorerLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        ChannelsExplorerContent(
            state = sampleChannelsExplorerState().copy(viewMode = ChannelViewMode.GRID),
            onSearchQueryChange = {},
            onToggleLanguage = {},
            onSetLanguageMatchMode = {},
            onToggleCountry = {},
            onToggleCategory = {},
            onToggleQuality = {},
            onToggleRequireHevc = {},
            onToggleRequire60Fps = {},
            onToggleFavoritesOnly = {},
            onToggleHasEpgOnly = {},
            onToggleVerifiedOnlineOnly = {},
            onToggleHideLockedOrAdult = {},
            onSetSortOrder = {},
            onClearQuickLanguageAndCountry = {},
            onClearAllFilters = {},
            onSetViewMode = {},
            onToggleFavorite = {},
            onSavePreset = { _, _ -> },
            onApplyPreset = {},
            onSetManualLanguageOverride = { _, _ -> },
            onClearManualLanguageOverride = {},
            onPlayChannel = { _, _ -> }
        )
    }
}
