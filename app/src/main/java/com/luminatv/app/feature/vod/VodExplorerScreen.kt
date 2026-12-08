package com.luminatv.app.feature.vod

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem
import com.luminatv.app.core.model.VodMediaType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VodExplorerScreen(
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VodViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = ObsidianTheme.colors
    var localSearchQuery by remember { mutableStateOf(state.searchQuery) }

    LaunchedEffect(state.searchQuery) {
        if (state.searchQuery != localSearchQuery) {
            localSearchQuery = state.searchQuery
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("vod_explorer_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Movies & Web Series",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                Text(
                    text = "On-demand cinema & binge-worthy series",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.glassSurface,
                border = BorderStroke(1.dp, colors.glassBorder)
            ) {
                IconButton(
                    onClick = viewModel::syncVod,
                    enabled = !state.isSyncing
                ) {
                    if (state.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sync Movies & Series",
                            tint = colors.accent
                        )
                    }
                }
            }
        }

        // BitChord-style frosted segmented tab switcher
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.glassSurface,
            border = BorderStroke(1.dp, colors.glassBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VodSegmentedTab(
                    label = "Movies (${state.movies.size})",
                    icon = Icons.Rounded.Movie,
                    selected = state.selectedTab == VodMediaType.MOVIE,
                    onClick = { viewModel.selectTab(VodMediaType.MOVIE) },
                    modifier = Modifier.weight(1f)
                )
                VodSegmentedTab(
                    label = "Web Series (${state.series.size})",
                    icon = Icons.Rounded.Tv,
                    selected = state.selectedTab == VodMediaType.SERIES,
                    onClick = { viewModel.selectTab(VodMediaType.SERIES) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        OutlinedTextField(
            value = localSearchQuery,
            onValueChange = { updated ->
                localSearchQuery = updated
                viewModel.updateSearchQuery(updated)
            },
            placeholder = { Text("Search titles...", color = colors.textMuted) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = colors.textSecondary
                )
            },
            trailingIcon = {
                if (localSearchQuery.isNotEmpty()) {
                    IconButton(onClick = {
                        localSearchQuery = ""
                        viewModel.updateSearchQuery("")
                    }) {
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
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )

        if (state.categories.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    VodFilterChip(
                        label = "All",
                        selected = state.selectedCategory == null,
                        onClick = { viewModel.selectCategory(null) }
                    )
                }
                items(state.categories) { cat ->
                    VodFilterChip(
                        label = cat,
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.selectCategory(cat) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        val isEmpty = when (state.selectedTab) {
            VodMediaType.MOVIE -> state.movies.isEmpty()
            VodMediaType.SERIES -> state.series.isEmpty()
        }

        if (isEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (state.selectedTab == VodMediaType.MOVIE) {
                            "No movies synced yet"
                        } else {
                            "No web series synced yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Tap Sync to fetch VOD & Series from your Xtream provider.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary
                    )
                    OutlinedButton(onClick = viewModel::syncVod, enabled = !state.isSyncing) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Now")
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (state.selectedTab == VodMediaType.MOVIE) {
                    items(state.movies, key = { it.stableKey }) { movie ->
                        VodMovieRow(
                            movie = movie,
                            onClick = {
                                val target = movie.toPlaybackTarget()
                                onPlayChannel(target, listOf(target))
                            }
                        )
                    }
                } else {
                    items(state.series, key = { it.stableKey }) { series ->
                        VodSeriesRow(
                            series = series,
                            onClick = { viewModel.openSeries(series) }
                        )
                    }
                }
            }
        }
    }

    state.selectedSeries?.let { series ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissSeries,
            sheetState = sheetState,
            containerColor = colors.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = series.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                series.plot?.let { plot ->
                    Text(
                        text = plot,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.isLoadingEpisodes) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (state.selectedSeriesEpisodes.isEmpty()) {
                    Text(
                        text = "No episodes available.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val queue = state.selectedSeriesEpisodes.map { ep ->
                            ChannelPlaybackTarget(
                                stableKey = "${series.stableKey}:ep:${ep.id}",
                                name = "${series.title} • S${ep.seasonNumber}E${ep.episodeNumber} ${ep.title}",
                                streamUrl = ep.streamUrl,
                                logoUrl = series.posterUrl,
                                primaryLanguage = series.primaryLanguage,
                                qualityTier = QualityTier.HD_720P
                            )
                        }
                        items(state.selectedSeriesEpisodes.indices.toList()) { idx ->
                            val ep = state.selectedSeriesEpisodes[idx]
                            val target = queue[idx]
                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.dismissSeries()
                                        onPlayChannel(target, queue)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "S${ep.seasonNumber} • E${ep.episodeNumber}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.accent
                                        )
                                        Text(
                                            text = ep.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play episode",
                                        tint = colors.accent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VodSegmentedTab(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) {
            colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
        } else {
            colors.surface.copy(alpha = 0f)
        },
        border = if (selected) {
            BorderStroke(1.dp, colors.accent.copy(alpha = 0.55f))
        } else {
            null
        },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) colors.accent else colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) colors.accent else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VodFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
            selectedLabelColor = colors.accent,
            containerColor = colors.glassSurface,
            labelColor = colors.textSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.glassBorder,
            selectedBorderColor = colors.accent.copy(alpha = 0.6f)
        )
    )
}

@Composable
private fun VodFrostedBadge(
    text: String,
    accentHighlight: Boolean = false
) {
    val colors = ObsidianTheme.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (accentHighlight) {
            colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
        } else {
            colors.surfaceVariant.copy(alpha = 0.72f)
        },
        border = BorderStroke(
            1.dp,
            if (accentHighlight) colors.accent.copy(alpha = 0.4f) else colors.glassBorder
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accentHighlight) colors.accent else colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun VodMovieRow(
    movie: VodItem,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(
                name = movie.title,
                logoUrl = movie.posterUrl,
                size = 58.dp,
                shape = RoundedCornerShape(14.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    movie.category?.takeIf { it.isNotBlank() }?.let { cat ->
                        VodFrostedBadge(text = cat)
                    }
                    movie.year?.takeIf { it.isNotBlank() }?.let { yr ->
                        VodFrostedBadge(text = yr)
                    }
                    movie.rating?.takeIf { it.isNotBlank() }?.let { r ->
                        VodFrostedBadge(text = "★ $r", accentHighlight = true)
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play movie",
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VodSeriesRow(
    series: SeriesItem,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(
                name = series.title,
                logoUrl = series.posterUrl,
                size = 58.dp,
                shape = RoundedCornerShape(14.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = series.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    series.category?.takeIf { it.isNotBlank() }?.let { cat ->
                        VodFrostedBadge(text = cat)
                    }
                    series.year?.takeIf { it.isNotBlank() }?.let { yr ->
                        VodFrostedBadge(text = yr)
                    }
                    series.rating?.takeIf { it.isNotBlank() }?.let { r ->
                        VodFrostedBadge(text = "★ $r", accentHighlight = true)
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tv,
                        contentDescription = "View episodes",
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun VodItem.toPlaybackTarget(): ChannelPlaybackTarget = ChannelPlaybackTarget(
    stableKey = stableKey,
    name = title,
    streamUrl = streamUrl,
    logoUrl = posterUrl,
    primaryLanguage = if (primaryLanguage == LanguageCode.UNSPECIFIED) LanguageCode.HINDI else primaryLanguage,
    qualityTier = QualityTier.FHD_1080P
)
