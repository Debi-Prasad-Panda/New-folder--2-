package com.luminatv.app.feature.library

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.repository.CustomChannelList

@Composable
fun LibraryScreen(
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    onApplySmartView: (ChannelFilterState) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LibraryScreenContent(
        state = state,
        onSelectTab = viewModel::selectTab,
        onPlayChannel = onPlayChannel,
        onMoveFavoriteUp = viewModel::moveFavoriteUp,
        onMoveFavoriteDown = viewModel::moveFavoriteDown,
        onRemoveFavorite = viewModel::removeFavorite,
        onClearHistory = viewModel::clearHistory,
        onApplySmartView = onApplySmartView,
        onTogglePresetPinned = viewModel::togglePresetPinned,
        onRenamePreset = viewModel::renamePreset,
        onDeletePreset = viewModel::deletePreset,
        onToggleListExpanded = viewModel::toggleListExpanded,
        onCreateList = viewModel::createList,
        onRenameList = viewModel::renameList,
        onDeleteList = viewModel::deleteList,
        onRemoveChannelFromList = viewModel::removeChannelFromList,
        modifier = modifier
    )
}

@Composable
internal fun LibraryScreenContent(
    state: LibraryUiState,
    onSelectTab: (LibraryTab) -> Unit,
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    onMoveFavoriteUp: (String) -> Unit,
    onMoveFavoriteDown: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onClearHistory: () -> Unit,
    onApplySmartView: (ChannelFilterState) -> Unit,
    onTogglePresetPinned: (Long, Boolean) -> Unit,
    onRenamePreset: (Long, String) -> Unit,
    onDeletePreset: (Long) -> Unit,
    onToggleListExpanded: (Long) -> Unit,
    onCreateList: (String) -> Unit,
    onRenameList: (Long, String) -> Unit,
    onDeleteList: (Long) -> Unit,
    onRemoveChannelFromList: (Long, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors

    var presetToRename by remember { mutableStateOf<SavedFilterPreset?>(null) }
    var listToRename by remember { mutableStateOf<CustomChannelList?>(null) }
    var showCreateListDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("library_screen")
    ) {
        LibraryHeader(
            selectedTab = state.selectedTab,
            favoritesCount = state.favorites.size,
            historyCount = state.history.size,
            presetsCount = state.savedPresets.size,
            listsCount = state.customLists.size,
            onSelectTab = onSelectTab
        )

        if (state.isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                repeat(5) {
                    ChannelRowSkeleton()
                }
            }
        } else {
            when (state.selectedTab) {
                LibraryTab.FAVORITES -> FavoritesTabContent(
                    favorites = state.favorites,
                    onPlayChannel = { channel ->
                        onPlayChannel(
                            channel.toPlaybackTarget(),
                            state.favorites.map { it.toPlaybackTarget() }
                        )
                    },
                    onMoveUp = onMoveFavoriteUp,
                    onMoveDown = onMoveFavoriteDown,
                    onRemoveFavorite = onRemoveFavorite
                )

                LibraryTab.HISTORY -> HistoryTabContent(
                    history = state.history,
                    onPlayChannel = { channel ->
                        onPlayChannel(
                            channel.toPlaybackTarget(),
                            state.history.map { it.toPlaybackTarget() }
                        )
                    },
                    onClearHistory = onClearHistory
                )

                LibraryTab.SMART_VIEWS -> SmartViewsTabContent(
                    presets = state.savedPresets,
                    onApplySmartView = onApplySmartView,
                    onTogglePinned = onTogglePresetPinned,
                    onRequestRename = { presetToRename = it },
                    onDeletePreset = onDeletePreset
                )

                LibraryTab.LISTS -> ListsTabContent(
                    lists = state.customLists,
                    expandedListId = state.expandedListId,
                    expandedChannels = state.expandedListChannels,
                    onRequestCreateList = { showCreateListDialog = true },
                    onToggleExpanded = onToggleListExpanded,
                    onRequestRename = { listToRename = it },
                    onDeleteList = onDeleteList,
                    onPlayChannel = { channel ->
                        onPlayChannel(
                            channel.toPlaybackTarget(),
                            state.expandedListChannels.map { it.toPlaybackTarget() }
                        )
                    },
                    onRemoveChannelFromList = onRemoveChannelFromList
                )
            }
        }
    }

    presetToRename?.let { preset ->
        NameInputDialog(
            title = "Rename Smart View",
            initialName = preset.name,
            confirmLabel = "Rename",
            onDismiss = { presetToRename = null },
            onConfirm = { newName ->
                onRenamePreset(preset.id, newName)
                presetToRename = null
            }
        )
    }

    listToRename?.let { list ->
        NameInputDialog(
            title = "Rename List",
            initialName = list.name,
            confirmLabel = "Rename",
            onDismiss = { listToRename = null },
            onConfirm = { newName ->
                onRenameList(list.id, newName)
                listToRename = null
            }
        )
    }

    if (showCreateListDialog) {
        NameInputDialog(
            title = "Create Custom List",
            initialName = "",
            confirmLabel = "Create",
            onDismiss = { showCreateListDialog = false },
            onConfirm = { name ->
                onCreateList(name)
                showCreateListDialog = false
            }
        )
    }
}

@Composable
private fun LibraryHeader(
    selectedTab: LibraryTab,
    favoritesCount: Int,
    historyCount: Int,
    presetsCount: Int,
    listsCount: Int,
    onSelectTab: (LibraryTab) -> Unit
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary
            )
            Text(
                text = "Favorites, recent history, saved smart views & custom lists",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryTab.entries, key = { it.name }) { tab ->
                val count = when (tab) {
                    LibraryTab.FAVORITES -> favoritesCount
                    LibraryTab.HISTORY -> historyCount
                    LibraryTab.SMART_VIEWS -> presetsCount
                    LibraryTab.LISTS -> listsCount
                }
                val isSelected = tab == selectedTab
                val tag = when (tab) {
                    LibraryTab.FAVORITES -> "library_tab_favorites"
                    LibraryTab.HISTORY -> "library_tab_history"
                    LibraryTab.SMART_VIEWS -> "library_tab_smart_views"
                    LibraryTab.LISTS -> "library_tab_lists"
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    modifier = Modifier.testTag(tag),
                    label = {
                        Text(
                            text = if (count > 0) "${tab.label} ($count)" else tab.label,
                            style = MaterialTheme.typography.labelLarge
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f),
                        selectedLabelColor = colors.accent,
                        containerColor = colors.surfaceVariant,
                        labelColor = colors.textSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = colors.glassBorder,
                        selectedBorderColor = colors.accent.copy(alpha = 0.65f)
                    )
                )
            }
        }
    }
}

@Composable
private fun FavoritesTabContent(
    favorites: List<ChannelSummary>,
    onPlayChannel: (ChannelSummary) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit
) {
    if (favorites.isEmpty()) {
        LibraryEmptyState(
            icon = Icons.Rounded.Favorite,
            title = "No favorite channels yet",
            subtitle = "Tap the heart icon on any channel in Home or Channels to pin it here."
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(
            items = favorites,
            key = { _, item -> item.stableKey }
        ) { index, channel ->
            FavoriteChannelCard(
                channel = channel,
                canMoveUp = index > 0,
                canMoveDown = index < favorites.lastIndex,
                onPlay = { onPlayChannel(channel) },
                onMoveUp = { onMoveUp(channel.stableKey) },
                onMoveDown = { onMoveDown(channel.stableKey) },
                onRemove = { onRemoveFavorite(channel.stableKey) }
            )
        }
    }
}

@Composable
private fun FavoriteChannelCard(
    channel: ChannelSummary,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        onClick = onPlay,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("favorite_item_${channel.stableKey}"),
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChannelLogo(name = channel.name, logoUrl = channel.logoUrl, size = 44.dp)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    channel.channelNumber?.let { number ->
                        Text(
                            text = number.toString(),
                            style = ObsidianTextStyles.channelNumber,
                            color = colors.accent
                        )
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (channel.currentProgram != null) {
                        LiveDot()
                        Text(
                            text = channel.currentProgram.title,
                            style = ObsidianTextStyles.epgTime,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else if (channel.category.isNotBlank()) {
                        Text(
                            text = channel.category,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("favorite_up_${channel.stableKey}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Move up",
                        tint = if (canMoveUp) colors.textSecondary else colors.textMuted.copy(alpha = 0.35f)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("favorite_down_${channel.stableKey}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Move down",
                        tint = if (canMoveDown) colors.textSecondary else colors.textMuted.copy(alpha = 0.35f)
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("favorite_remove_${channel.stableKey}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = "Remove favorite",
                        tint = colors.liveIndicator
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryTabContent(
    history: List<ChannelSummary>,
    onPlayChannel: (ChannelSummary) -> Unit,
    onClearHistory: () -> Unit
) {
    val colors = ObsidianTheme.colors
    if (history.isEmpty()) {
        LibraryEmptyState(
            icon = Icons.Rounded.History,
            title = "No watch history",
            subtitle = "Channels you watch will appear here for quick resuming."
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "history_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${history.size} recently watched",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary
                )
                OutlinedButton(
                    onClick = onClearHistory,
                    modifier = Modifier.testTag("library_clear_history"),
                    border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Clear History")
                }
            }
        }

        items(history, key = { it.stableKey }) { channel ->
            CompactPlayableChannelCard(
                channel = channel,
                onPlay = { onPlayChannel(channel) },
                trailingContent = {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${channel.name}",
                        tint = colors.accent
                    )
                }
            )
        }
    }
}

@Composable
private fun SmartViewsTabContent(
    presets: List<SavedFilterPreset>,
    onApplySmartView: (ChannelFilterState) -> Unit,
    onTogglePinned: (Long, Boolean) -> Unit,
    onRequestRename: (SavedFilterPreset) -> Unit,
    onDeletePreset: (Long) -> Unit
) {
    val colors = ObsidianTheme.colors
    if (presets.isEmpty()) {
        LibraryEmptyState(
            icon = Icons.Rounded.FilterList,
            title = "No Smart Views saved",
            subtitle = "Save any filter combination in the Channels tab to access it with one tap here."
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(presets, key = { it.id }) { preset ->
            GlassCard(
                onClick = { onApplySmartView(preset.filterState) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_view_${preset.id}"),
                borderColor = if (preset.isPinned) colors.accent.copy(alpha = 0.55f) else colors.glassBorder,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (preset.isPinned) Icons.Rounded.Star else Icons.Rounded.FilterList,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = summarizeFilterState(preset.filterState),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onTogglePinned(preset.id, !preset.isPinned) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("smart_view_pin_${preset.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = if (preset.isPinned) "Unpin" else "Pin",
                                tint = if (preset.isPinned) colors.accent else colors.textMuted
                            )
                        }
                        IconButton(
                            onClick = { onRequestRename(preset) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("smart_view_rename_${preset.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename",
                                tint = colors.textSecondary
                            )
                        }
                        IconButton(
                            onClick = { onDeletePreset(preset.id) },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("smart_view_delete_${preset.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete",
                                tint = colors.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListsTabContent(
    lists: List<CustomChannelList>,
    expandedListId: Long?,
    expandedChannels: List<ChannelSummary>,
    onRequestCreateList: () -> Unit,
    onToggleExpanded: (Long) -> Unit,
    onRequestRename: (CustomChannelList) -> Unit,
    onDeleteList: (Long) -> Unit,
    onPlayChannel: (ChannelSummary) -> Unit,
    onRemoveChannelFromList: (Long, String) -> Unit
) {
    val colors = ObsidianTheme.colors
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "lists_header_action") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (lists.isEmpty()) "Custom Lists" else "${lists.size} custom lists",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary
                )
                Button(
                    onClick = onRequestCreateList,
                    modifier = Modifier.testTag("library_create_list"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "New List")
                }
            }
        }

        if (lists.isEmpty()) {
            item(key = "lists_empty") {
                LibraryEmptyState(
                    icon = Icons.Rounded.FolderSpecial,
                    title = "No custom lists yet",
                    subtitle = "Create a custom list to group channels for cricket, regional news, or family viewing."
                )
            }
        } else {
            items(lists, key = { it.id }) { customList ->
                val isExpanded = customList.id == expandedListId
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_list_${customList.id}"),
                    borderColor = if (isExpanded) colors.accent.copy(alpha = 0.55f) else colors.glassBorder,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconButton(
                                onClick = { onToggleExpanded(customList.id) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("custom_list_expand_${customList.id}")
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                                    tint = colors.accent
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = customList.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${customList.channelCount} channels",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }

                            IconButton(
                                onClick = { onRequestRename(customList) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("custom_list_rename_${customList.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Rename list",
                                    tint = colors.textSecondary
                                )
                            }

                            IconButton(
                                onClick = { onDeleteList(customList.id) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("custom_list_delete_${customList.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Delete list",
                                    tint = colors.error
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = colors.glassBorder)
                                if (expandedChannels.isEmpty()) {
                                    Text(
                                        text = "No channels in this list yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textMuted,
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                } else {
                                    expandedChannels.forEach { channel ->
                                        CompactPlayableChannelCard(
                                            channel = channel,
                                            onPlay = { onPlayChannel(channel) },
                                            trailingContent = {
                                                IconButton(
                                                    onClick = {
                                                        onRemoveChannelFromList(
                                                            customList.id,
                                                            channel.stableKey
                                                        )
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                                        contentDescription = "Remove from list",
                                                        tint = colors.textMuted
                                                    )
                                                }
                                            }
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
}

@Composable
private fun CompactPlayableChannelCard(
    channel: ChannelSummary,
    onPlay: () -> Unit,
    trailingContent: @Composable () -> Unit
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        onClick = onPlay,
        modifier = Modifier.fillMaxWidth(),
        containerColor = colors.surfaceVariant.copy(alpha = 0.6f),
        contentPadding = PaddingValues(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ChannelLogo(name = channel.name, logoUrl = channel.logoUrl, size = 40.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
            trailingContent()
        }
    }
}

@Composable
private fun LibraryEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(24.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun summarizeFilterState(filter: ChannelFilterState): String {
    val parts = buildList {
        if (filter.selectedLanguages.isNotEmpty()) {
            add(filter.selectedLanguages.joinToString(", ") { it.displayName })
        }
        if (filter.selectedCountries.isNotEmpty()) {
            add("Countries: ${filter.selectedCountries.joinToString(", ")}")
        }
        if (filter.selectedCategories.isNotEmpty()) {
            add(filter.selectedCategories.joinToString(", "))
        }
        if (filter.selectedQualities.isNotEmpty()) {
            add(filter.selectedQualities.joinToString("/") { it.shortLabel })
        }
        if (filter.favoritesOnly) add("Favorites only")
        if (filter.verifiedOnlineOnly) add("Verified online")
        if (filter.hasEpgOnly) add("Has EPG")
        if (filter.searchQuery.isNotBlank()) add("\"${filter.searchQuery}\"")
    }
    return if (parts.isEmpty()) {
        "All channels • ${filter.sortOrder.name.lowercase().replace('_', ' ')}"
    } else {
        parts.joinToString(" • ")
    }
}

private fun sampleLibraryState(): LibraryUiState = LibraryUiState(
    selectedTab = LibraryTab.FAVORITES,
    isLoading = false,
    favorites = listOf(
        ChannelSummary(
            stableKey = "ch_1",
            profileId = "p1",
            name = "Star Sports 1 Hindi",
            channelNumber = 101,
            streamUrl = "https://example.in/ss1.m3u8",
            category = "Cricket & Sports",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI),
            qualityTier = QualityTier.UHD_4K,
            isHevc = true,
            is60Fps = true,
            isFavorite = true,
            currentProgram = EpgProgram(
                epgChannelId = "ss1",
                title = "IND vs AUS • Live Test",
                startTimeEpochMs = 0L,
                endTimeEpochMs = 10_000L
            )
        ),
        ChannelSummary(
            stableKey = "ch_2",
            profileId = "p1",
            name = "Sun TV HD",
            channelNumber = 204,
            streamUrl = "https://example.in/suntv.m3u8",
            category = "Entertainment",
            countryCode = "IN",
            languages = listOf(LanguageCode.TAMIL),
            qualityTier = QualityTier.FHD_1080P,
            isFavorite = true
        )
    ),
    savedPresets = listOf(
        SavedFilterPreset(
            id = 1L,
            name = "4K Cricket & Hindi",
            filterState = ChannelFilterState(
                selectedLanguages = setOf(LanguageCode.HINDI),
                selectedQualities = setOf(QualityTier.UHD_4K)
            ),
            isPinned = true
        )
    ),
    customLists = listOf(
        CustomChannelList(
            id = 1L,
            name = "Weekend Sports",
            sortOrder = 0,
            channelCount = 8,
            createdAtEpochMs = 0L
        )
    )
)

@Preview(name = "Library - Dark", showBackground = true, widthDp = 412, heightDp = 820)
@Composable
private fun LibraryScreenDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        LibraryScreenContent(
            state = sampleLibraryState(),
            onSelectTab = {},
            onPlayChannel = { _, _ -> },
            onMoveFavoriteUp = {},
            onMoveFavoriteDown = {},
            onRemoveFavorite = {},
            onClearHistory = {},
            onApplySmartView = {},
            onTogglePresetPinned = { _, _ -> },
            onRenamePreset = { _, _ -> },
            onDeletePreset = {},
            onToggleListExpanded = {},
            onCreateList = {},
            onRenameList = { _, _ -> },
            onDeleteList = {},
            onRemoveChannelFromList = { _, _ -> }
        )
    }
}

@Preview(name = "Library - Light", showBackground = true, widthDp = 412, heightDp = 820)
@Composable
private fun LibraryScreenLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        LibraryScreenContent(
            state = sampleLibraryState().copy(selectedTab = LibraryTab.SMART_VIEWS),
            onSelectTab = {},
            onPlayChannel = { _, _ -> },
            onMoveFavoriteUp = {},
            onMoveFavoriteDown = {},
            onRemoveFavorite = {},
            onClearHistory = {},
            onApplySmartView = {},
            onTogglePresetPinned = { _, _ -> },
            onRenamePreset = { _, _ -> },
            onDeletePreset = {},
            onToggleListExpanded = {},
            onCreateList = {},
            onRenameList = { _, _ -> },
            onDeleteList = {},
            onRemoveChannelFromList = { _, _ -> }
        )
    }
}
