package com.luminatv.app.feature.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.component.UpdateActionPill
import com.luminatv.app.core.designsystem.component.UpdatePillState
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.feature.channels.ChannelsExplorerScreen
import com.luminatv.app.feature.guide.GuideScreen
import com.luminatv.app.feature.home.HomeScreen
import com.luminatv.app.feature.library.LibraryScreen
import com.luminatv.app.feature.settings.SettingsDiagnosticsScreen
import com.luminatv.app.feature.vod.VodExplorerScreen

@Composable
fun LuminaNavShell(
    widthSizeClass: WindowWidthSizeClass,
    hasEpgData: Boolean,
    playerState: PlayerUiState,
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    onTogglePlayPause: () -> Unit,
    onZapNext: () -> Unit,
    onZapPrev: () -> Unit,
    onStopPlayback: () -> Unit,
    onExpandMiniPlayer: () -> Unit,
    onMinimizePlayer: () -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetAudioOnly: (Boolean) -> Unit,
    onNavigateToAddProfile: () -> Unit,
    modifier: Modifier = Modifier,
    updatePillState: UpdatePillState = UpdatePillState.Hidden,
    onStartUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    onRequestPip: () -> Unit = {},
    fullscreenPlayerContent: (@Composable (onRequestPip: () -> Unit) -> Unit)? = null,
    homeContent: @Composable (
        isExpandedWidth: Boolean,
        onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
        onNavigateToChannels: (ChannelFilterState?) -> Unit
    ) -> Unit = { expanded, play, navChannels ->
        HomeScreen(
            isExpandedWidth = expanded,
            onPlayChannel = play,
            onNavigateToChannels = navChannels
        )
    },
    channelsContent: @Composable (
        initialFilter: ChannelFilterState?,
        onConsumeInitialFilter: () -> Unit,
        onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit
    ) -> Unit = { initialFilter, onConsume, play ->
        ChannelsExplorerScreen(
            initialFilter = initialFilter,
            onConsumeInitialFilter = onConsume,
            onPlayChannel = play
        )
    },
    guideContent: @Composable (
        onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit
    ) -> Unit = { play ->
        GuideScreen(onPlayChannel = play)
    },
    vodContent: @Composable (
        onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit
    ) -> Unit = { play ->
        VodExplorerScreen(onPlayChannel = play)
    },
    libraryContent: @Composable (
        onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
        onApplySmartView: (ChannelFilterState) -> Unit
    ) -> Unit = { play, applySmartView ->
        LibraryScreen(
            onPlayChannel = play,
            onApplySmartView = applySmartView
        )
    },
    settingsContent: @Composable (
        onNavigateToAddProfile: () -> Unit
    ) -> Unit = { addProfile ->
        SettingsDiagnosticsScreen(onNavigateToAddProfile = addProfile)
    }
) {
    val colors = ObsidianTheme.colors
    var currentTab by rememberSaveable { mutableStateOf(TopLevelTab.HOME) }
    var pendingChannelFilter by remember { mutableStateOf<ChannelFilterState?>(null) }

    val visibleTabs = remember(hasEpgData) {
        TopLevelTab.entries.filter { tab ->
            tab != TopLevelTab.GUIDE || hasEpgData
        }
    }

    LaunchedEffect(hasEpgData, currentTab) {
        if (!hasEpgData && currentTab == TopLevelTab.GUIDE) {
            currentTab = TopLevelTab.HOME
        }
    }

    val navigateToChannels: (ChannelFilterState?) -> Unit = { filter ->
        pendingChannelFilter = filter
        currentTab = TopLevelTab.CHANNELS
    }

    val isExpanded = widthSizeClass != WindowWidthSizeClass.Compact

    val tabBody: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas)
        ) {
            when (currentTab) {
                TopLevelTab.HOME -> homeContent(
                    isExpanded,
                    onPlayChannel,
                    navigateToChannels
                )
                TopLevelTab.CHANNELS -> channelsContent(
                    pendingChannelFilter,
                    { pendingChannelFilter = null },
                    onPlayChannel
                )
                TopLevelTab.VOD -> vodContent(onPlayChannel)
                TopLevelTab.GUIDE -> if (hasEpgData) {
                    guideContent(onPlayChannel)
                } else {
                    homeContent(
                        isExpanded,
                        onPlayChannel,
                        navigateToChannels
                    )
                }
                TopLevelTab.LIBRARY -> libraryContent(
                    onPlayChannel,
                    navigateToChannels
                )
                TopLevelTab.SETTINGS -> settingsContent(onNavigateToAddProfile)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
    ) {
        if (isExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.canvas)
                    .safeDrawingPadding()
            ) {
                LuminaNavigationRail(
                    tabs = visibleTabs,
                    selectedTab = currentTab,
                    onSelectTab = { currentTab = it }
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        tabBody()
                    }
                    MiniPlayerBar(
                        playerState = playerState,
                        onTogglePlayPause = onTogglePlayPause,
                        onZapNext = onZapNext,
                        onStop = onStopPlayback,
                        onExpand = onExpandMiniPlayer
                    )
                }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = colors.canvas,
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        MiniPlayerBar(
                            playerState = playerState,
                            onTogglePlayPause = onTogglePlayPause,
                            onZapNext = onZapNext,
                            onStop = onStopPlayback,
                            onExpand = onExpandMiniPlayer
                        )
                        LuminaBottomNavigationBar(
                            tabs = visibleTabs,
                            selectedTab = currentTab,
                            onSelectTab = { currentTab = it }
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    tabBody()
                }
            }
        }

        UpdateActionPill(
            state = updatePillState,
            onStartUpdate = onStartUpdate,
            onInstallUpdate = onInstallUpdate,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(top = 10.dp, end = 14.dp)
        )
    }

    if (playerState.isFullscreen && playerState.currentChannel != null) {
        if (fullscreenPlayerContent != null) {
            fullscreenPlayerContent(onRequestPip)
        } else {
            M4PlaybackInfoSheet(
                playerState = playerState,
                onTogglePlayPause = onTogglePlayPause,
                onZapNext = onZapNext,
                onZapPrev = onZapPrev,
                onSetBufferProfile = onSetBufferProfile,
                onSetAspectRatio = onSetAspectRatio,
                onSetAudioOnly = onSetAudioOnly,
                onMinimize = onMinimizePlayer,
                onStop = onStopPlayback
            )
        }
    }
}

@Composable
private fun LuminaBottomNavigationBar(
    tabs: List<TopLevelTab>,
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit
) {
    val colors = ObsidianTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(26.dp),
        color = colors.floatingNavSurface,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        NavigationBar(
            modifier = Modifier.testTag("lumina_bottom_nav"),
            containerColor = Color.Transparent,
            contentColor = colors.textPrimary,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0)
        ) {
            tabs.forEach { tab ->
                NavigationBarItem(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = tab.icon(),
                            contentDescription = tab.label
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        indicatorColor = colors.accent.copy(alpha = 0.18f),
                        unselectedIconColor = colors.textSecondary,
                        unselectedTextColor = colors.textSecondary
                    ),
                    modifier = Modifier.testTag(tab.testTag)
                )
            }
        }
    }
}

@Composable
private fun LuminaNavigationRail(
    tabs: List<TopLevelTab>,
    selectedTab: TopLevelTab,
    onSelectTab: (TopLevelTab) -> Unit
) {
    val colors = ObsidianTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxHeight()
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
        shape = RoundedCornerShape(24.dp),
        color = colors.floatingNavSurface,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        NavigationRail(
            modifier = Modifier.testTag("lumina_nav_rail"),
            containerColor = Color.Transparent,
            contentColor = colors.textPrimary
        ) {
            tabs.forEach { tab ->
                NavigationRailItem(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        Icon(
                            imageVector = tab.icon(),
                            contentDescription = tab.label
                        )
                    },
                    label = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        indicatorColor = colors.accent.copy(alpha = 0.18f),
                        unselectedIconColor = colors.textSecondary,
                        unselectedTextColor = colors.textSecondary
                    ),
                    modifier = Modifier.testTag(tab.testTag)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun M4PlaybackInfoSheet(
    playerState: PlayerUiState,
    onTogglePlayPause: () -> Unit,
    onZapNext: () -> Unit,
    onZapPrev: () -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetAudioOnly: (Boolean) -> Unit,
    onMinimize: () -> Unit,
    onStop: () -> Unit
) {
    val channel = playerState.currentChannel ?: return
    val colors = ObsidianTheme.colors
    val queueIndex = playerState.queue.indexOfFirst { it.stableKey == channel.stableKey }
        .let { idx -> if (idx >= 0) "${idx + 1} / ${playerState.queue.size}" else "1 / 1" }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onMinimize,
        sheetState = sheetState,
        containerColor = colors.surface,
        modifier = Modifier.testTag("m4_playback_info_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    ChannelLogo(name = channel.name, logoUrl = channel.logoUrl, size = 48.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            channel.channelNumber?.let { num ->
                                Text(
                                    text = num.toString(),
                                    style = ObsidianTextStyles.channelNumber,
                                    color = colors.accent
                                )
                            }
                            Text(
                                text = channel.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiveDot()
                            QualityBadge(qualityTier = channel.qualityTier)
                            LanguagePill(language = channel.primaryLanguage)
                        }
                    }
                }
                IconButton(onClick = onMinimize) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize",
                        tint = colors.textSecondary
                    )
                }
            }

            Text(
                text = "Media3 fullscreen video decoding & PiP connect in Milestone M5. Queue position: $queueIndex",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )

            channel.currentProgramTitle?.let { show ->
                Text(
                    text = "Now: $show",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
            }

            Text(
                text = channel.streamUrl,
                style = ObsidianTextStyles.telemetry,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onZapPrev) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous channel")
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (playerState.isPlaying) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                    )
                }
                IconButton(onClick = onZapNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next channel")
                }
            }

            HorizontalDivider(color = colors.glassBorder)

            Text(
                text = "Buffer Profile",
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BufferProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = playerState.bufferProfile == profile,
                        onClick = { onSetBufferProfile(profile) },
                        label = { Text(profile.name.replace('_', ' ')) }
                    )
                }
            }

            Text(
                text = "Aspect Ratio",
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AspectRatioMode.entries.forEach { mode ->
                    FilterChip(
                        selected = playerState.aspectRatioMode == mode,
                        onClick = { onSetAspectRatio(mode) },
                        label = { Text(mode.name.replace('_', ' ')) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Audio-Only Mode",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
                Switch(
                    checked = playerState.isAudioOnly,
                    onCheckedChange = onSetAudioOnly,
                    modifier = Modifier.testTag("player_audio_only_btn")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onMinimize,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Minimize")
                }
                OutlinedButton(
                    onClick = onStop,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        }
    }
}

private fun TopLevelTab.icon(): ImageVector = when (this) {
    TopLevelTab.HOME -> Icons.Rounded.Home
    TopLevelTab.CHANNELS -> Icons.Rounded.LiveTv
    TopLevelTab.VOD -> Icons.Rounded.Movie
    TopLevelTab.GUIDE -> Icons.Rounded.CalendarMonth
    TopLevelTab.LIBRARY -> Icons.Rounded.Bookmark
    TopLevelTab.SETTINGS -> Icons.Rounded.Settings
}

private fun previewPlayerState(): PlayerUiState = PlayerUiState(
    currentChannel = ChannelPlaybackTarget(
        stableKey = "ss1",
        name = "Star Sports 1 Dual",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        primaryLanguage = LanguageCode.HINDI,
        qualityTier = QualityTier.UHD_4K,
        currentProgramTitle = "IND vs AUS Live"
    ),
    isPlaying = true,
    isMiniPlayerVisible = true
)

@Preview(name = "Nav Shell Compact Dark", showBackground = true, widthDp = 412, heightDp = 780)
@Composable
private fun LuminaNavShellCompactDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        LuminaNavShell(
            widthSizeClass = WindowWidthSizeClass.Compact,
            hasEpgData = true,
            playerState = previewPlayerState(),
            onPlayChannel = { _, _ -> },
            onTogglePlayPause = {},
            onZapNext = {},
            onZapPrev = {},
            onStopPlayback = {},
            onExpandMiniPlayer = {},
            onMinimizePlayer = {},
            onSetBufferProfile = {},
            onSetAspectRatio = {},
            onSetAudioOnly = {},
            onNavigateToAddProfile = {},
            homeContent = { _, _, _ ->
                ChannelsPlaceholderScreen()
            }
        )
    }
}

@Preview(name = "Nav Shell Tablet Light", showBackground = true, widthDp = 900, heightDp = 640)
@Composable
private fun LuminaNavShellTabletLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        LuminaNavShell(
            widthSizeClass = WindowWidthSizeClass.Expanded,
            hasEpgData = false,
            playerState = previewPlayerState(),
            onPlayChannel = { _, _ -> },
            onTogglePlayPause = {},
            onZapNext = {},
            onZapPrev = {},
            onStopPlayback = {},
            onExpandMiniPlayer = {},
            onMinimizePlayer = {},
            onSetBufferProfile = {},
            onSetAspectRatio = {},
            onSetAudioOnly = {},
            onNavigateToAddProfile = {},
            homeContent = { _, _, _ ->
                ChannelsPlaceholderScreen()
            }
        )
    }
}
