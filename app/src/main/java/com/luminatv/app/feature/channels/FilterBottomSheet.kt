package com.luminatv.app.feature.channels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterBottomSheet(
    filter: ChannelFilterState,
    languageFacets: List<LanguageFacetCount>,
    countryFacets: List<CountryFacetCount>,
    categoryFacets: List<CategoryFacetCount>,
    savedPresets: List<SavedFilterPreset>,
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
    onApplyPreset: (SavedFilterPreset) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var categoryQuery by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        modifier = modifier.testTag("filter_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Filter & Sort",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (filter.activeFilterCount > 0) {
                            "${filter.activeFilterCount} active filters"
                        } else {
                            "Refine by language, country, category, or stream"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
                if (filter.activeFilterCount > 0) {
                    OutlinedButton(onClick = onClearAll) {
                        Text("Clear All")
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (savedPresets.isNotEmpty()) {
                    FilterSectionHeader("Saved Presets")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        savedPresets.forEach { preset ->
                            FilterChip(
                                selected = filter == preset.filterState,
                                onClick = { onApplyPreset(preset) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmark,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(preset.name, maxLines = 1) },
                                colors = filterChipColors()
                            )
                        }
                    }
                    HorizontalDivider(color = colors.glassBorder)
                }

                // Sort Order
                FilterSectionHeader("Sort Order")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChannelSortOrder.entries.forEach { sort ->
                        FilterChip(
                            selected = filter.sortOrder == sort,
                            onClick = { onSetSortOrder(sort) },
                            label = { Text(sort.displayLabel(), maxLines = 1) },
                            colors = filterChipColors()
                        )
                    }
                }

                HorizontalDivider(color = colors.glassBorder)

                // Language multi-select + Match mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterSectionHeader("Language")
                    SingleChoiceSegmentedButtonRow {
                        LanguageMatchMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = filter.languageMatchMode == mode,
                                onClick = { onSetLanguageMatchMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = LanguageMatchMode.entries.size
                                ),
                                label = {
                                    Text(
                                        text = when (mode) {
                                            LanguageMatchMode.ANY -> "Match Any"
                                            LanguageMatchMode.ONLY_PREFERRED -> "Only Preferred"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            )
                        }
                    }
                }

                val visibleLanguages = remember(languageFacets) {
                    languageFacets.filter { it.count > 0 }
                }
                if (visibleLanguages.isEmpty()) {
                    Text(
                        text = "No language facets available",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleLanguages.forEach { facet ->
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

                HorizontalDivider(color = colors.glassBorder)

                // Country
                FilterSectionHeader("Country")
                val visibleCountries = remember(countryFacets) {
                    countryFacets
                        .filter { it.count > 0 }
                        .sortedByDescending { it.isIndia }
                }
                if (visibleCountries.isEmpty()) {
                    Text(
                        text = "No country facets available",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        visibleCountries.forEach { country ->
                            val prefix = if (country.isIndia) "\uD83C\uDDEE\uD83C\uDDF3 " else ""
                            FilterChip(
                                selected = country.countryCode in filter.selectedCountries,
                                onClick = { onToggleCountry(country.countryCode) },
                                label = {
                                    Text(
                                        text = "$prefix${country.displayName} (${country.count})",
                                        maxLines = 1
                                    )
                                },
                                colors = filterChipColors()
                            )
                        }
                    }
                }

                HorizontalDivider(color = colors.glassBorder)

                // Category (Searchable)
                FilterSectionHeader("Category")
                OutlinedTextField(
                    value = categoryQuery,
                    onValueChange = { categoryQuery = it },
                    placeholder = { Text("Search categories...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (categoryQuery.isNotEmpty()) {
                            IconButton(onClick = { categoryQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear category search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val filteredCategories = remember(categoryFacets, categoryQuery) {
                    val trimmed = categoryQuery.trim()
                    categoryFacets.filter { facet ->
                        facet.count > 0 &&
                            (trimmed.isEmpty() || facet.category.contains(trimmed, ignoreCase = true))
                    }
                }
                if (filteredCategories.isEmpty()) {
                    Text(
                        text = "No matching categories",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        filteredCategories.forEach { facet ->
                            FilterChip(
                                selected = facet.category in filter.selectedCategories,
                                onClick = { onToggleCategory(facet.category) },
                                label = { Text("${facet.category} (${facet.count})", maxLines = 1) },
                                colors = filterChipColors()
                            )
                        }
                    }
                }

                HorizontalDivider(color = colors.glassBorder)

                // Quality / HEVC / 60fps
                FilterSectionHeader("Stream Quality & Codec")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        QualityTier.UHD_4K,
                        QualityTier.FHD_1080P,
                        QualityTier.HD_720P,
                        QualityTier.SD
                    ).forEach { tier ->
                        FilterChip(
                            selected = tier in filter.selectedQualities,
                            onClick = { onToggleQuality(tier) },
                            label = { Text(tier.shortLabel, maxLines = 1) },
                            colors = filterChipColors()
                        )
                    }
                    FilterChip(
                        selected = filter.requireHevc,
                        onClick = onToggleRequireHevc,
                        label = { Text("HEVC", maxLines = 1) },
                        colors = filterChipColors()
                    )
                    FilterChip(
                        selected = filter.require60Fps,
                        onClick = onToggleRequire60Fps,
                        label = { Text("60 FPS", maxLines = 1) },
                        colors = filterChipColors()
                    )
                }

                HorizontalDivider(color = colors.glassBorder)

                // Availability & Health
                FilterSectionHeader("Availability & Safety")
                FilterSwitchRow(
                    label = "Favorites only",
                    checked = filter.favoritesOnly,
                    onCheckedChange = { onToggleFavoritesOnly() }
                )
                FilterSwitchRow(
                    label = "Has EPG guide data",
                    checked = filter.hasEpgOnly,
                    onCheckedChange = { onToggleHasEpgOnly() }
                )
                FilterSwitchRow(
                    label = "Verified online streams only",
                    checked = filter.verifiedOnlineOnly,
                    onCheckedChange = { onToggleVerifiedOnlineOnly() }
                )
                FilterSwitchRow(
                    label = "Hide adult or locked groups",
                    checked = filter.hideLockedOrAdult,
                    onCheckedChange = { onToggleHideLockedOrAdult() }
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onClearAll,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Reset")
                }
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun FilterSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = ObsidianTheme.colors.textPrimary,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun FilterSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = ObsidianTheme.colors.textPrimary
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun filterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = ObsidianTheme.colors.accent.copy(
        alpha = if (ObsidianTheme.colors.isDark) 0.22f else 0.14f
    ),
    selectedLabelColor = ObsidianTheme.colors.accent
)

private fun ChannelSortOrder.displayLabel(): String = when (this) {
    ChannelSortOrder.INDIA_FIRST -> "India First"
    ChannelSortOrder.CHANNEL_NUMBER -> "Channel #"
    ChannelSortOrder.NAME_ASC -> "A–Z"
    ChannelSortOrder.RECENTLY_WATCHED -> "Recently Watched"
    ChannelSortOrder.MOST_WATCHED -> "Most Watched"
    ChannelSortOrder.QUALITY_DESC -> "Highest Quality"
}
