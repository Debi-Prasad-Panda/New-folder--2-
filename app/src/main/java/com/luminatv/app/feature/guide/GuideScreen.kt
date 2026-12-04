package com.luminatv.app.feature.guide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.ChannelRowSkeleton
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch

private val StickyChannelColumnWidth = 132.dp
private val TimeRulerHeight = 40.dp
private val ChannelRowHeight = 78.dp
private val DpPerMinute = 4.dp
private val NowIndicatorColor = Color(0xFFF43F5E)
private const val IntervalMinutes = 30L
private const val MillisPerMinute = 60_000L

@Composable
fun GuideScreen(
    onPlayChannel: (ChannelPlaybackTarget, List<ChannelPlaybackTarget>) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GuideViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    GuideScreenContent(
        state = state,
        onPlayChannel = { channel ->
            viewModel.recordWatch(channel.stableKey)
            val queue = state.channels.map { it.toPlaybackTarget() }
            onPlayChannel(channel.toPlaybackTarget(), queue)
        },
        onSelectLanguage = viewModel::selectLanguage,
        onSelectCategory = viewModel::selectCategory,
        onClearFilters = viewModel::clearFilters,
        onJumpToNow = viewModel::jumpToNow,
        onSelectProgram = viewModel::selectProgram,
        onDismissProgramDetail = viewModel::dismissProgramDetail,
        onToggleReminder = viewModel::toggleReminder,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreenContent(
    state: GuideUiState,
    onPlayChannel: (ChannelSummary) -> Unit,
    onSelectLanguage: (LanguageCode?) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onClearFilters: () -> Unit,
    onJumpToNow: () -> Unit,
    onSelectProgram: (ChannelSummary, EpgProgram) -> Unit,
    onDismissProgramDetail: () -> Unit,
    onToggleReminder: (EpgProgram) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val horizontalScrollState = rememberScrollState()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val totalMinutes = remember(state.windowStartEpochMs, state.windowEndEpochMs) {
        ((state.windowEndEpochMs - state.windowStartEpochMs) / MillisPerMinute).coerceAtLeast(60L)
    }
    val timelineWidth = remember(totalMinutes) { DpPerMinute * totalMinutes.toInt() }
    val nowOffsetDp = remember(state.nowEpochMs, state.windowStartEpochMs, state.windowEndEpochMs) {
        val clampedNow = state.nowEpochMs.coerceIn(state.windowStartEpochMs, state.windowEndEpochMs)
        val minutesFromStart = (clampedNow - state.windowStartEpochMs).toFloat() / MillisPerMinute.toFloat()
        DpPerMinute * minutesFromStart
    }

    LaunchedEffect(state.jumpToNowSignal, state.windowStartEpochMs) {
        if (state.windowEndEpochMs > state.windowStartEpochMs) {
            val targetPx = with(density) {
                (nowOffsetDp - 56.dp).coerceAtLeast(0.dp).roundToPx()
            }
            horizontalScrollState.animateScrollTo(targetPx)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .testTag("guide_screen"),
        containerColor = colors.canvas,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            GuideHeaderBar(
                timezoneLabel = state.timezoneLabel,
                onJumpToNow = onJumpToNow
            )

            GuideFilterPillsRow(
                availableLanguages = state.availableLanguages,
                availableCategories = state.availableCategories,
                selectedLanguage = state.selectedLanguage,
                selectedCategory = state.selectedCategory,
                onSelectLanguage = onSelectLanguage,
                onSelectCategory = onSelectCategory,
                onClearFilters = onClearFilters
            )

            HorizontalDivider(color = colors.glassBorder)

            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        repeat(6) {
                            ChannelRowSkeleton()
                        }
                    }
                }

                state.channels.isEmpty() -> {
                    GuideEmptyState(
                        hasActiveFilter = state.selectedLanguage != null || state.selectedCategory != null,
                        onClearFilters = onClearFilters,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    )
                }

                else -> {
                    GuideTimelineGrid(
                        channels = state.channels,
                        programsByChannelId = state.programsByChannelId,
                        windowStartEpochMs = state.windowStartEpochMs,
                        windowEndEpochMs = state.windowEndEpochMs,
                        nowEpochMs = state.nowEpochMs,
                        timelineWidth = timelineWidth,
                        nowOffsetDp = nowOffsetDp,
                        horizontalScrollState = horizontalScrollState,
                        onPlayChannel = onPlayChannel,
                        onSelectProgram = onSelectProgram,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    val detail = state.selectedProgramDetail
    if (detail != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissProgramDetail,
            sheetState = sheetState,
            containerColor = colors.surface,
            contentColor = colors.textPrimary
        ) {
            ProgramDetailSheetContent(
                detail = detail,
                onWatchChannel = {
                    onDismissProgramDetail()
                    onPlayChannel(detail.channel)
                },
                onToggleReminder = {
                    val willBeSet = !detail.isReminderSet
                    onToggleReminder(detail.program)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(
                            if (willBeSet) {
                                "Reminder set for ${detail.program.title}"
                            } else {
                                "Reminder removed"
                            }
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun GuideHeaderBar(
    timezoneLabel: String,
    onJumpToNow: () -> Unit
) {
    val colors = ObsidianTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "TV Guide",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.textPrimary
            )
            Text(
                text = timezoneLabel,
                style = ObsidianTextStyles.epgTime,
                color = colors.textSecondary
            )
        }

        Surface(
            onClick = onJumpToNow,
            shape = RoundedCornerShape(999.dp),
            color = NowIndicatorColor.copy(alpha = if (colors.isDark) 0.18f else 0.12f),
            border = BorderStroke(1.dp, NowIndicatorColor.copy(alpha = 0.65f)),
            modifier = Modifier.testTag("guide_jump_to_now_btn")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveDot(showLabel = false, dotSize = 7.dp)
                Text(
                    text = "Jump to NOW",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = NowIndicatorColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun GuideFilterPillsRow(
    availableLanguages: List<LanguageFacetCount>,
    availableCategories: List<CategoryFacetCount>,
    selectedLanguage: LanguageCode?,
    selectedCategory: String?,
    onSelectLanguage: (LanguageCode?) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onClearFilters: () -> Unit
) {
    val colors = ObsidianTheme.colors
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item(key = "filter_all") {
            val isAllSelected = selectedLanguage == null && selectedCategory == null
            FilterChip(
                selected = isAllSelected,
                onClick = onClearFilters,
                label = { Text("All") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent.copy(alpha = 0.18f),
                    selectedLabelColor = colors.accent
                )
            )
        }

        items(
            items = availableLanguages,
            key = { "lang_${it.language.name}" }
        ) { facet ->
            LanguagePill(
                language = facet.language,
                count = facet.count,
                isSelected = selectedLanguage == facet.language,
                isPreferred = facet.isPreferred,
                onClick = { onSelectLanguage(facet.language) }
            )
        }

        if (availableLanguages.isNotEmpty() && availableCategories.isNotEmpty()) {
            item(key = "filter_divider") {
                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = colors.glassBorder
                )
            }
        }

        items(
            items = availableCategories,
            key = { "cat_${it.category}" }
        ) { facet ->
            val isSelected = selectedCategory.equals(facet.category, ignoreCase = true)
            FilterChip(
                selected = isSelected,
                onClick = { onSelectCategory(facet.category) },
                label = {
                    Text(
                        text = "${facet.category} (${facet.count})",
                        maxLines = 1
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.accent.copy(alpha = 0.18f),
                    selectedLabelColor = colors.accent
                )
            )
        }
    }
}

@Composable
private fun GuideTimelineGrid(
    channels: List<ChannelSummary>,
    programsByChannelId: Map<String, List<EpgProgram>>,
    windowStartEpochMs: Long,
    windowEndEpochMs: Long,
    nowEpochMs: Long,
    timelineWidth: Dp,
    nowOffsetDp: Dp,
    horizontalScrollState: ScrollState,
    onPlayChannel: (ChannelSummary) -> Unit,
    onSelectProgram: (ChannelSummary, EpgProgram) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors

    Column(modifier = modifier.fillMaxWidth()) {
        // Top Header: Sticky Corner + Synchronized Time Ruler
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TimeRulerHeight)
                .background(colors.surface)
        ) {
            Box(
                modifier = Modifier
                    .width(StickyChannelColumnWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "${channels.size} Channels",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }

            VerticalDivider(color = colors.glassBorder)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(horizontalScrollState)
            ) {
                TimeRulerRow(
                    windowStartEpochMs = windowStartEpochMs,
                    windowEndEpochMs = windowEndEpochMs,
                    timelineWidth = timelineWidth,
                    nowOffsetDp = nowOffsetDp
                )
            }
        }

        HorizontalDivider(color = colors.glassBorder)

        // Body: Synchronized rows + continuous NOW vertical indicator line
        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = channels,
                    key = { it.stableKey }
                ) { channel ->
                    val channelPrograms = channel.epgChannelId
                        ?.let { programsByChannelId[it] }
                        .orEmpty()

                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(ChannelRowHeight)
                        ) {
                            StickyChannelCell(
                                channel = channel,
                                onClick = { onPlayChannel(channel) },
                                modifier = Modifier
                                    .width(StickyChannelColumnWidth)
                                    .fillMaxHeight()
                            )

                            VerticalDivider(color = colors.glassBorder)

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .horizontalScroll(horizontalScrollState)
                            ) {
                                ChannelProgramsRow(
                                    channel = channel,
                                    programs = channelPrograms,
                                    windowStartEpochMs = windowStartEpochMs,
                                    windowEndEpochMs = windowEndEpochMs,
                                    nowEpochMs = nowEpochMs,
                                    timelineWidth = timelineWidth,
                                    onSelectProgram = onSelectProgram
                                )
                            }
                        }
                        HorizontalDivider(color = colors.glassBorder)
                    }
                }
            }

            // Continuous #F43F5E vertical NOW indicator line across the timeline
            Row(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.width(StickyChannelColumnWidth + 1.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(horizontalScrollState, enabled = false)
                ) {
                    Box(modifier = Modifier.width(timelineWidth).fillMaxHeight()) {
                        Box(
                            modifier = Modifier
                                .offset(x = nowOffsetDp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(NowIndicatorColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeRulerRow(
    windowStartEpochMs: Long,
    windowEndEpochMs: Long,
    timelineWidth: Dp,
    nowOffsetDp: Dp
) {
    val colors = ObsidianTheme.colors
    val intervalMs = IntervalMinutes * MillisPerMinute
    val slotWidth = DpPerMinute * IntervalMinutes.toInt()
    val ticks = remember(windowStartEpochMs, windowEndEpochMs) {
        buildList {
            var current = windowStartEpochMs
            while (current < windowEndEpochMs) {
                add(current)
                current += intervalMs
            }
        }
    }

    Box(
        modifier = Modifier
            .width(timelineWidth)
            .fillMaxHeight()
    ) {
        ticks.forEachIndexed { index, tickMs ->
            val xOffset = slotWidth * index
            Row(
                modifier = Modifier
                    .offset(x = xOffset)
                    .width(slotWidth)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VerticalDivider(
                    modifier = Modifier.height(14.dp),
                    color = colors.glassBorder
                )
                Text(
                    text = GuideTimeFormatter.formatLocalTime(tickMs),
                    style = ObsidianTextStyles.epgTime,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(start = 6.dp),
                    maxLines = 1
                )
            }
        }

        // NOW pill marker on the ruler
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = NowIndicatorColor,
            modifier = Modifier
                .offset(x = (nowOffsetDp - 18.dp).coerceAtLeast(0.dp), y = 4.dp)
        ) {
            Text(
                text = "NOW",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp
                ),
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StickyChannelCell(
    channel: ChannelSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val primaryLanguage = channel.languages.firstOrNull() ?: LanguageCode.UNSPECIFIED

    Row(
        modifier = modifier
            .background(colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("guide_channel_${channel.stableKey}"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelLogo(
            name = channel.name,
            logoUrl = channel.logoUrl,
            size = 34.dp,
            shape = RoundedCornerShape(8.dp)
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (channel.channelNumber != null) {
                    Text(
                        text = channel.channelNumber.toString(),
                        style = ObsidianTextStyles.channelNumber.copy(fontSize = 11.sp),
                        color = colors.accent,
                        maxLines = 1
                    )
                }
                if (primaryLanguage != LanguageCode.UNSPECIFIED) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = colors.surfaceVariant
                    ) {
                        Text(
                            text = primaryLanguage.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = channel.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChannelProgramsRow(
    channel: ChannelSummary,
    programs: List<EpgProgram>,
    windowStartEpochMs: Long,
    windowEndEpochMs: Long,
    nowEpochMs: Long,
    timelineWidth: Dp,
    onSelectProgram: (ChannelSummary, EpgProgram) -> Unit
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = Modifier
            .width(timelineWidth)
            .fillMaxHeight()
            .background(colors.canvas)
    ) {
        if (programs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "No schedule available • Tap channel to watch",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            programs.forEach { program ->
                val clampedStart = max(program.startTimeEpochMs, windowStartEpochMs)
                val clampedEnd = min(program.endTimeEpochMs, windowEndEpochMs)
                if (clampedEnd > clampedStart) {
                    val startMinutes = (clampedStart - windowStartEpochMs).toFloat() / MillisPerMinute.toFloat()
                    val durationMinutes = (clampedEnd - clampedStart).toFloat() / MillisPerMinute.toFloat()
                    val xOffset = DpPerMinute * startMinutes
                    val cellWidth = (DpPerMinute * durationMinutes).coerceAtLeast(36.dp)
                    val isLive = program.isLiveAt(nowEpochMs)

                    ProgramCell(
                        program = program,
                        isLive = isLive,
                        progress = if (isLive) program.progressFractionAt(nowEpochMs) else 0f,
                        onClick = { onSelectProgram(channel, program) },
                        modifier = Modifier
                            .offset(x = xOffset)
                            .width(cellWidth)
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgramCell(
    program: EpgProgram,
    isLive: Boolean,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    val containerColor = if (isLive) {
        colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.10f)
    } else {
        colors.surfaceVariant
    }
    val borderColor = if (isLive) {
        colors.accent.copy(alpha = 0.70f)
    } else {
        colors.glassBorder
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLive) {
                    LiveDot(showLabel = false, dotSize = 6.dp)
                }
                Text(
                    text = program.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = GuideTimeFormatter.formatTimeRange(
                        startEpochMs = program.startTimeEpochMs,
                        endEpochMs = program.endTimeEpochMs
                    ),
                    style = ObsidianTextStyles.epgTime.copy(fontSize = 10.sp),
                    color = if (isLive) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isLive) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = colors.accent,
                        trackColor = colors.surfaceHigh
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgramDetailSheetContent(
    detail: GuideProgramDetail,
    onWatchChannel: () -> Unit,
    onToggleReminder: () -> Unit
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(
                name = detail.channel.name,
                logoUrl = detail.channel.logoUrl,
                size = 44.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.channel.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = detail.program.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }
            if (detail.isLive) {
                LiveDot(showLabel = true)
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = detail.formattedTimeRange,
                style = ObsidianTextStyles.epgTime,
                color = colors.textPrimary
            )
            val category = detail.program.category
            if (!category.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.surfaceVariant
                ) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Text(
            text = detail.program.description?.takeIf { it.isNotBlank() }
                ?: "No programme synopsis provided by the broadcaster.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (detail.isLive) {
                Button(
                    onClick = onWatchChannel,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Watch Channel")
                }
            }

            OutlinedButton(
                onClick = onToggleReminder,
                modifier = Modifier.weight(1f),
                border = BorderStroke(
                    1.dp,
                    if (detail.isReminderSet) colors.accent else colors.glassBorder
                )
            ) {
                Icon(
                    imageVector = if (detail.isReminderSet) {
                        Icons.Rounded.NotificationsActive
                    } else {
                        Icons.Rounded.NotificationsNone
                    },
                    contentDescription = null,
                    tint = if (detail.isReminderSet) colors.accent else colors.textPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (detail.isReminderSet) "Reminder Set" else "Set Reminder",
                    color = if (detail.isReminderSet) colors.accent else colors.textPrimary
                )
            }
        }
    }
}

@Composable
private fun GuideEmptyState(
    hasActiveFilter: Boolean,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (hasActiveFilter) {
                        "No channels match your guide filters"
                    } else {
                        "No channels available for TV Guide"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = if (hasActiveFilter) {
                        "Try clearing the selected language or category filter to see all channels."
                    } else {
                        "Add or sync an IPTV profile to populate the 2D EPG timeline."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                if (hasActiveFilter) {
                    Button(
                        onClick = onClearFilters,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Clear Filters")
                    }
                }
            }
        }
    }
}

private fun sampleGuidePreviewState(): GuideUiState {
    val nowMs = 1_733_328_000_000L // fixed preview timestamp
    val windowStart = nowMs - 60 * MillisPerMinute
    val windowEnd = windowStart + 7 * 60 * MillisPerMinute
    val channels = listOf(
        ChannelSummary(
            stableKey = "ch_ss1",
            profileId = "p1",
            name = "Star Sports 1 Hindi",
            channelNumber = 101,
            streamUrl = "https://example.in/ss1.m3u8",
            category = "Cricket & Sports",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            qualityTier = QualityTier.UHD_4K,
            epgChannelId = "ss1.in"
        ),
        ChannelSummary(
            stableKey = "ch_aajtak",
            profileId = "p1",
            name = "Aaj Tak",
            channelNumber = 201,
            streamUrl = "https://example.in/aajtak.m3u8",
            category = "News",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI),
            qualityTier = QualityTier.FHD_1080P,
            epgChannelId = "aajtak.in"
        ),
        ChannelSummary(
            stableKey = "ch_suntv",
            profileId = "p1",
            name = "Sun TV HD",
            channelNumber = 301,
            streamUrl = "https://example.in/suntv.m3u8",
            category = "Entertainment",
            countryCode = "IN",
            languages = listOf(LanguageCode.TAMIL),
            qualityTier = QualityTier.FHD_1080P,
            epgChannelId = "suntv.in"
        )
    )
    val programs = mapOf(
        "ss1.in" to listOf(
            EpgProgram(
                id = 1L,
                epgChannelId = "ss1.in",
                title = "Pre-Match Cricket Live",
                category = "Sports",
                startTimeEpochMs = windowStart,
                endTimeEpochMs = nowMs - 15 * MillisPerMinute
            ),
            EpgProgram(
                id = 2L,
                epgChannelId = "ss1.in",
                title = "IND vs AUS 2nd Test • Day 2",
                description = "Live ball-by-ball coverage from Adelaide Oval.",
                category = "Cricket",
                startTimeEpochMs = nowMs - 15 * MillisPerMinute,
                endTimeEpochMs = nowMs + 105 * MillisPerMinute
            ),
            EpgProgram(
                id = 3L,
                epgChannelId = "ss1.in",
                title = "Post-Match Analysis",
                category = "Sports",
                startTimeEpochMs = nowMs + 105 * MillisPerMinute,
                endTimeEpochMs = nowMs + 165 * MillisPerMinute
            )
        ),
        "aajtak.in" to listOf(
            EpgProgram(
                id = 4L,
                epgChannelId = "aajtak.in",
                title = "Halla Bol",
                category = "News",
                startTimeEpochMs = nowMs - 30 * MillisPerMinute,
                endTimeEpochMs = nowMs + 30 * MillisPerMinute
            ),
            EpgProgram(
                id = 5L,
                epgChannelId = "aajtak.in",
                title = "Black & White",
                category = "News",
                startTimeEpochMs = nowMs + 30 * MillisPerMinute,
                endTimeEpochMs = nowMs + 90 * MillisPerMinute
            )
        )
    )
    return GuideUiState(
        isLoading = false,
        channels = channels,
        programsByChannelId = programs,
        availableLanguages = listOf(
            LanguageFacetCount(LanguageCode.HINDI, 2, isPreferred = true),
            LanguageFacetCount(LanguageCode.TAMIL, 1)
        ),
        availableCategories = listOf(
            CategoryFacetCount("Cricket & Sports", 1),
            CategoryFacetCount("News", 1),
            CategoryFacetCount("Entertainment", 1)
        ),
        windowStartEpochMs = windowStart,
        windowEndEpochMs = windowEnd,
        nowEpochMs = nowMs,
        timezoneLabel = "IST • UTC+05:30"
    )
}

@Preview(name = "Guide Screen Dark", showBackground = true, widthDp = 412, heightDp = 820)
@Composable
private fun GuideScreenDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        GuideScreenContent(
            state = sampleGuidePreviewState(),
            onPlayChannel = {},
            onSelectLanguage = {},
            onSelectCategory = {},
            onClearFilters = {},
            onJumpToNow = {},
            onSelectProgram = { _, _ -> },
            onDismissProgramDetail = {},
            onToggleReminder = {}
        )
    }
}

@Preview(name = "Guide Screen Light", showBackground = true, widthDp = 412, heightDp = 820)
@Composable
private fun GuideScreenLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        GuideScreenContent(
            state = sampleGuidePreviewState(),
            onPlayChannel = {},
            onSelectLanguage = {},
            onSelectCategory = {},
            onClearFilters = {},
            onJumpToNow = {},
            onSelectProgram = { _, _ -> },
            onDismissProgramDetail = {},
            onToggleReminder = {}
        )
    }
}
