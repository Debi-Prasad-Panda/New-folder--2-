package com.luminatv.app.feature.vod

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("vod_explorer_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Movies & Web Series",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            IconButton(
                onClick = viewModel::syncVod,
                enabled = !state.isSyncing
            ) {
                if (state.isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Sync Movies & Series",
                        tint = colors.accent
                    )
                }
            }
        }

        TabRow(
            selectedTabIndex = state.selectedTab.ordinal,
            containerColor = colors.surface,
            contentColor = colors.accent
        ) {
            Tab(
                selected = state.selectedTab == VodMediaType.MOVIE,
                onClick = { viewModel.selectTab(VodMediaType.MOVIE) },
                text = { Text("Movies (${state.movies.size})") },
                icon = { Icon(Icons.Rounded.Movie, contentDescription = null) }
            )
            Tab(
                selected = state.selectedTab == VodMediaType.SERIES,
                onClick = { viewModel.selectTab(VodMediaType.SERIES) },
                text = { Text("Web Series (${state.series.size})") },
                icon = { Icon(Icons.Rounded.Tv, contentDescription = null) }
            )
        }

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = viewModel::updateSearchQuery,
            placeholder = { Text("Search titles...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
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
                    FilterChip(
                        selected = state.selectedCategory == null,
                        onClick = { viewModel.selectCategory(null) },
                        label = { Text("All") }
                    )
                }
                items(state.categories) { cat ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.selectCategory(cat) },
                        label = { Text(cat) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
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
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
private fun VodMovieRow(
    movie: VodItem,
    onClick: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(name = movie.title, logoUrl = movie.posterUrl, size = 52.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(movie.category, movie.year, movie.rating?.let { "★ $it" })
                        .joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play movie",
                tint = colors.accent
            )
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
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(name = series.title, logoUrl = series.posterUrl, size = 52.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = series.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(series.category, series.year, series.rating?.let { "★ $it" })
                        .joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.Tv,
                contentDescription = "View episodes",
                tint = colors.accent
            )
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
