package com.luminatv.app.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.sync.SyncStateStatus
import com.luminatv.app.data.sync.SyncStatus

@Composable
fun HomeScreen(
    isExpandedWidth: Boolean = false,
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    onNavigateToChannels: (ChannelFilterState?) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    HomeScreenContent(
        state = state,
        isExpandedWidth = isExpandedWidth,
        onSelectQuickFilter = viewModel::selectQuickFilter,
        onResetFilter = viewModel::resetQuickFilter,
        onPlayChannel = { channel, queue ->
            viewModel.recordWatch(channel.stableKey)
            onPlayChannel(
                channel.toPlaybackTarget(),
                queue.map { it.toPlaybackTarget() }
            )
        },
        onToggleFavorite = viewModel::toggleFavorite,
        onNavigateToChannels = onNavigateToChannels,
        onRefresh = viewModel::refreshNow,
        modifier = modifier
    )
}

@Composable
fun HomeScreenContent(
    state: HomeUiState,
    isExpandedWidth: Boolean = false,
    onSelectQuickFilter: (HomeQuickFilter) -> Unit,
    onResetFilter: () -> Unit,
    onPlayChannel: (ChannelSummary, List<ChannelSummary>) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onNavigateToChannels: (ChannelFilterState?) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val cardWidth = if (isExpandedWidth) 216.dp else 184.dp

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("home_screen"),
        contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header
        item(key = "header") {
            HomeTopHeader(
                state = state,
                onRefresh = onRefresh,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // Sync error banner
        if (state.syncStatus.status == SyncStateStatus.FAILED && !state.syncStatus.errorMessage.isNullOrBlank()) {
            item(key = "sync_error") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    borderColor = colors.error.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.syncStatus.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = onRefresh) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        // Quick-rail filters (All, India, Languages, 4K UHD, Favorites)
        item(key = "quick_rail") {
            IndiaLanguageQuickRail(
                quickFilter = state.quickFilter,
                languageFacets = state.languageFacets,
                onSelectQuickFilter = onSelectQuickFilter,
                onOpenFilteredInChannels = {
                    onNavigateToChannels(
                        state.quickFilter.toChannelFilterState(
                            hideAdultGroups = state.hideAdultGroups,
                            indiaFirstPriority = state.indiaFirstPriority
                        )
                    )
                }
            )
        }

        // Loading skeleton
        val isInitialSyncLoading = state.isLoading ||
            (state.syncStatus.status == SyncStateStatus.SYNCING && state.heroChannel == null && state.spotlightRows.isEmpty())
        if (isInitialSyncLoading) {
            items(4, key = { "skeleton_$it" }) {
                ChannelRowSkeleton(modifier = Modifier.padding(horizontal = 16.dp))
            }
        } else if (state.heroChannel == null && state.spotlightRows.isEmpty()) {
            // Empty state
            item(key = "empty") {
                HomeEmptyCard(
                    hasActiveQuickFilter = state.quickFilter.type != HomeQuickFilterType.ALL,
                    onResetFilter = onResetFilter,
                    onRefresh = onRefresh,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        } else {
            // Hero Live Card
            state.heroChannel?.let { hero ->
                item(key = "hero") {
                    HeroLiveCard(
                        channel = hero,
                        onWatchLive = {
                            val queue = state.heroQueue.ifEmpty { listOf(hero) }
                            onPlayChannel(hero, queue)
                        },
                        onToggleFavorite = { onToggleFavorite(hero.stableKey) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            // Recently Watched Carousel
            if (state.recentlyWatched.isNotEmpty()) {
                item(key = "recents_header") {
                    SectionHeaderRow(
                        title = "Recently Watched",
                        count = state.recentlyWatched.size,
                        onSeeAll = {
                            onNavigateToChannels(
                                ChannelFilterState(
                                    hideLockedOrAdult = state.hideAdultGroups,
                                    sortOrder = ChannelSortOrder.RECENTLY_WATCHED
                                )
                            )
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                item(key = "recents_carousel") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = state.recentlyWatched,
                            key = { "recent_${it.stableKey}" }
                        ) { channel ->
                            HomeChannelCard(
                                channel = channel,
                                onClick = { onPlayChannel(channel, state.recentlyWatched) },
                                onToggleFavorite = { onToggleFavorite(channel.stableKey) },
                                modifier = Modifier.width(cardWidth)
                            )
                        }
                    }
                }
            }

            // India Spotlight Category Rows
            state.spotlightRows.forEach { row ->
                item(key = "header_${row.category}") {
                    SectionHeaderRow(
                        title = row.category,
                        count = row.totalCountInCategory,
                        onSeeAll = {
                            onNavigateToChannels(
                                ChannelFilterState(
                                    selectedCategories = setOf(row.category),
                                    hideLockedOrAdult = state.hideAdultGroups,
                                    sortOrder = if (state.indiaFirstPriority) {
                                        ChannelSortOrder.INDIA_FIRST
                                    } else {
                                        ChannelSortOrder.CHANNEL_NUMBER
                                    }
                                )
                            )
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                item(key = "row_${row.category}") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = row.channels,
                            key = { "${row.category}_${it.stableKey}" }
                        ) { channel ->
                            HomeChannelCard(
                                channel = channel,
                                onClick = { onPlayChannel(channel, row.channels) },
                                onToggleFavorite = { onToggleFavorite(channel.stableKey) },
                                modifier = Modifier.width(cardWidth)
                            )
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HomeTopHeader(
    state: HomeUiState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LuminaTV",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary
                )
                LiveDot()
            }
            val subtitle = buildString {
                state.activeProfile?.name?.let { append(it) } ?: append("India-First Live TV")
                if (state.totalMatchingChannels > 0) {
                    append(" • ")
                    append("${state.totalMatchingChannels} channels")
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            shape = CircleShape,
            color = colors.glassSurface,
            border = BorderStroke(1.dp, colors.glassBorder)
        ) {
            IconButton(
                onClick = onRefresh,
                enabled = state.syncStatus.status != SyncStateStatus.SYNCING,
                modifier = Modifier.testTag("home_sync_btn")
            ) {
                if (state.syncStatus.status == SyncStateStatus.SYNCING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = "Sync channels",
                        tint = colors.accent
                    )
                }
            }
        }
    }
}

@Composable
private fun IndiaLanguageQuickRail(
    quickFilter: HomeQuickFilter,
    languageFacets: List<LanguageFacetCount>,
    onSelectQuickFilter: (HomeQuickFilter) -> Unit,
    onOpenFilteredInChannels: () -> Unit
) {
    val colors = ObsidianTheme.colors
    LazyRow(
        modifier = Modifier.testTag("home_quick_rail"),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "pill_all") {
            QuickChip(
                label = "All",
                selected = quickFilter.type == HomeQuickFilterType.ALL,
                onClick = { onSelectQuickFilter(HomeQuickFilter(HomeQuickFilterType.ALL)) }
            )
        }
        item(key = "pill_india") {
            QuickChip(
                label = "\uD83C\uDDEE\uD83C\uDDF3 India",
                selected = quickFilter.type == HomeQuickFilterType.INDIA,
                onClick = { onSelectQuickFilter(HomeQuickFilter(HomeQuickFilterType.INDIA)) }
            )
        }
        items(
            items = languageFacets,
            key = { "lang_${it.language.name}" }
        ) { facet ->
            LanguagePill(
                language = facet.language,
                count = facet.count,
                isPreferred = facet.isPreferred,
                isSelected = quickFilter.type == HomeQuickFilterType.LANGUAGE &&
                    quickFilter.language == facet.language,
                onClick = {
                    onSelectQuickFilter(
                        HomeQuickFilter(
                            type = HomeQuickFilterType.LANGUAGE,
                            language = facet.language
                        )
                    )
                }
            )
        }
        item(key = "pill_4k") {
            QuickChip(
                label = "4K UHD",
                selected = quickFilter.type == HomeQuickFilterType.UHD_4K,
                onClick = { onSelectQuickFilter(HomeQuickFilter(HomeQuickFilterType.UHD_4K)) }
            )
        }
        item(key = "pill_favorites") {
            QuickChip(
                label = "Favorites",
                selected = quickFilter.type == HomeQuickFilterType.FAVORITES,
                onClick = { onSelectQuickFilter(HomeQuickFilter(HomeQuickFilterType.FAVORITES)) }
            )
        }
        if (quickFilter.type != HomeQuickFilterType.ALL) {
            item(key = "pill_open_channels") {
                TextButton(onClick = onOpenFilteredInChannels) {
                    Text("Explore All", color = colors.accent)
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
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
private fun HeroLiveCard(
    channel: ChannelSummary,
    onWatchLive: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val heroGradient = Brush.linearGradient(
        colors = listOf(
            colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.10f),
            colors.glassSurface,
            colors.liveIndicator.copy(alpha = if (colors.isDark) 0.09f else 0.05f)
        )
    )
    GlassCard(
        onClick = onWatchLive,
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_hero_card"),
        shape = RoundedCornerShape(24.dp),
        borderColor = colors.accent.copy(alpha = 0.38f),
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroGradient)
                .padding(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.glassSurface,
                            border = BorderStroke(1.dp, colors.glassBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiveDot(showLabel = false, dotSize = 7.dp)
                                Text(
                                    text = "FEATURED",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textPrimary
                                )
                            }
                        }
                        if (channel.countryCode.equals("IN", ignoreCase = true)) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.glassSurface,
                                border = BorderStroke(1.dp, colors.glassBorder)
                            ) {
                                Text(
                                    text = "\uD83C\uDDEE\uD83C\uDDF3 INDIA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        QualityBadge(
                            qualityTier = channel.qualityTier,
                            isHevc = channel.isHevc,
                            is60Fps = channel.is60Fps
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.glassSurface,
                        border = BorderStroke(1.dp, colors.glassBorder)
                    ) {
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
                                contentDescription = if (channel.isFavorite) "Remove favorite" else "Add favorite",
                                tint = if (channel.isFavorite) colors.liveIndicator else colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Frosted glass overlay info panel
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelLogo(
                            name = channel.name,
                            logoUrl = channel.logoUrl,
                            size = 64.dp,
                            shape = RoundedCornerShape(16.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                channel.channelNumber?.let { number ->
                                    Text(
                                        text = "#$number",
                                        style = ObsidianTextStyles.channelNumber,
                                        color = colors.accent
                                    )
                                }
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            val programLine = channel.currentProgram?.title
                                ?: channel.category.ifBlank { "Live Broadcast" }
                            Text(
                                text = programLine,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (channel.languages.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    channel.languages.take(2).forEach { lang ->
                                        LanguagePill(language = lang)
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onWatchLive,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("home_watch_live_btn")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Watch Live", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    count: Int,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.surfaceVariant,
                border = BorderStroke(1.dp, colors.glassBorder)
            ) {
                Text(
                    text = count.toString(),
                    style = ObsidianTextStyles.badgeCount,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        TextButton(
            onClick = onSeeAll,
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = "See all",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun HomeChannelCard(
    channel: ChannelSummary,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ChannelLogo(
                    name = channel.name,
                    logoUrl = channel.logoUrl,
                    size = 44.dp
                )
                Column(horizontalAlignment = Alignment.End) {
                    QualityBadge(
                        qualityTier = channel.qualityTier,
                        isHevc = channel.isHevc,
                        is60Fps = channel.is60Fps
                    )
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

@Composable
private fun HomeEmptyCard(
    hasActiveQuickFilter: Boolean,
    onResetFilter: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (hasActiveQuickFilter) {
                    "No channels match this filter"
                } else {
                    "No channels synced yet"
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Text(
                text = if (hasActiveQuickFilter) {
                    "Reset your quick filter to explore all channels."
                } else {
                    "Sync your active IPTV profile to load live channels."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
            OutlinedButton(
                onClick = if (hasActiveQuickFilter) onResetFilter else onRefresh
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (hasActiveQuickFilter) "Reset Filter" else "Sync Now")
            }
        }
    }
}

private fun sampleHomeChannels(): List<ChannelSummary> {
    val sports = ChannelSummary(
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
            title = "IND vs AUS • Live Test Match",
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L
        ),
        isFavorite = true
    )
    val news = ChannelSummary(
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
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L
        )
    )
    val ent = ChannelSummary(
        stableKey = "sun_tv",
        profileId = "demo",
        name = "Sun TV HD",
        channelNumber = 301,
        streamUrl = "https://cdn.example.in/suntv.m3u8",
        category = "Entertainment",
        countryCode = "IN",
        languages = listOf(LanguageCode.TAMIL),
        qualityTier = QualityTier.FHD_1080P
    )
    return listOf(sports, news, ent)
}

private fun sampleHomeState(isLoading: Boolean = false): HomeUiState {
    val channels = sampleHomeChannels()
    return HomeUiState(
        isLoading = isLoading,
        activeProfile = IptvProfile(
            id = "demo",
            name = "India Fiber IPTV",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://iptv.example.in/api"
        ),
        syncStatus = SyncStatus(status = SyncStateStatus.SUCCEEDED, syncedChannels = 43),
        languageFacets = listOf(
            LanguageFacetCount(LanguageCode.HINDI, 18, isPreferred = true),
            LanguageFacetCount(LanguageCode.ENGLISH, 10, isPreferred = true),
            LanguageFacetCount(LanguageCode.TAMIL, 8),
            LanguageFacetCount(LanguageCode.TELUGU, 6)
        ),
        heroChannel = channels.first(),
        heroQueue = channels,
        recentlyWatched = channels,
        spotlightRows = listOf(
            SpotlightCategoryRow("Cricket & Sports", listOf(channels[0]), 12),
            SpotlightCategoryRow("News", listOf(channels[1]), 9),
            SpotlightCategoryRow("Entertainment", listOf(channels[2]), 14)
        ),
        totalMatchingChannels = 43
    )
}

@Preview(name = "Home Dark", showBackground = true, widthDp = 412, heightDp = 840)
@Composable
private fun HomeDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        HomeScreenContent(
            state = sampleHomeState(),
            onSelectQuickFilter = {},
            onResetFilter = {},
            onPlayChannel = { _, _ -> },
            onToggleFavorite = {},
            onNavigateToChannels = {},
            onRefresh = {}
        )
    }
}

@Preview(name = "Home Light", showBackground = true, widthDp = 412, heightDp = 840)
@Composable
private fun HomeLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        HomeScreenContent(
            state = sampleHomeState(),
            onSelectQuickFilter = {},
            onResetFilter = {},
            onPlayChannel = { _, _ -> },
            onToggleFavorite = {},
            onNavigateToChannels = {},
            onRefresh = {}
        )
    }
}

@Preview(name = "Home Tablet Dark", showBackground = true, widthDp = 900, heightDp = 640)
@Composable
private fun HomeTabletDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        HomeScreenContent(
            state = sampleHomeState(),
            isExpandedWidth = true,
            onSelectQuickFilter = {},
            onResetFilter = {},
            onPlayChannel = { _, _ -> },
            onToggleFavorite = {},
            onNavigateToChannels = {},
            onRefresh = {}
        )
    }
}

@Preview(name = "Home Loading Skeleton Dark", showBackground = true, widthDp = 412, heightDp = 640)
@Composable
private fun HomeLoadingSkeletonDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        HomeScreenContent(
            state = HomeUiState(isLoading = true),
            onSelectQuickFilter = {},
            onResetFilter = {},
            onPlayChannel = { _, _ -> },
            onToggleFavorite = {},
            onNavigateToChannels = {},
            onRefresh = {}
        )
    }
}
