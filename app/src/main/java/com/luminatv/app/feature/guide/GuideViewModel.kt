package com.luminatv.app.feature.guide

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.EpgRepository
import com.luminatv.app.data.repository.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GuideViewModel internal constructor(
    private val channelRepository: ChannelRepository,
    private val epgRepository: EpgRepository,
    private val profileRepository: ProfileRepository,
    computationDispatcher: CoroutineDispatcher,
    private val clock: () -> Long,
    private val zoneId: ZoneId
) : ViewModel() {

    @Inject
    constructor(
        channelRepository: ChannelRepository,
        epgRepository: EpgRepository,
        profileRepository: ProfileRepository
    ) : this(
        channelRepository = channelRepository,
        epgRepository = epgRepository,
        profileRepository = profileRepository,
        computationDispatcher = Dispatchers.Default,
        clock = System::currentTimeMillis,
        zoneId = ZoneId.systemDefault()
    )

    private val selectedLanguageFlow = MutableStateFlow<LanguageCode?>(null)
    private val selectedCategoryFlow = MutableStateFlow<String?>(null)
    private val selectedProgramTargetFlow = MutableStateFlow<Pair<ChannelSummary, EpgProgram>?>(null)
    private val remindedProgramKeysFlow = MutableStateFlow<Set<String>>(emptySet())
    private val jumpToNowSignalFlow = MutableStateFlow(0)
    private val windowBoundsFlow = MutableStateFlow(computeAlignedWindow(clock()))

    private val tickerNowFlow: Flow<Long> = flow {
        emit(clock())
        while (true) {
            delay(TICK_INTERVAL_MS)
            emit(clock())
        }
    }

    private val baseFacetFilter = ChannelFilterState(
        hideLockedOrAdult = true,
        sortOrder = ChannelSortOrder.INDIA_FIRST
    )

    private val filterFlow: Flow<ChannelFilterState> = combine(
        selectedLanguageFlow,
        selectedCategoryFlow
    ) { language, category ->
        ChannelFilterState(
            selectedLanguages = setOfNotNull(language),
            selectedCategories = setOfNotNull(category),
            hideLockedOrAdult = true,
            sortOrder = ChannelSortOrder.INDIA_FIRST
        )
    }

    private val channelsAndEpgFlow = combine(
        profileRepository.observeActiveProfile(),
        filterFlow.flatMapLatest { filter -> channelRepository.observeFilteredChannels(filter) },
        windowBoundsFlow
    ) { profile, channels, window ->
        Triple(profile, channels, window)
    }.flatMapLatest { (profile, channels, window) ->
        val profileId = profile?.id ?: channels.firstOrNull()?.profileId.orEmpty()
        val epgIds = channels
            .mapNotNull { it.epgChannelId?.takeIf(String::isNotBlank) }
            .distinct()

        val epgFlow = if (epgIds.isEmpty()) {
            flowOf(emptyMap())
        } else {
            epgRepository.observeEpgWindow(
                profileId = profileId,
                epgChannelIds = epgIds,
                windowStartEpochMs = window.first,
                windowEndEpochMs = window.second
            )
        }

        epgFlow.map { programsByChannel ->
            ChannelEpgBundle(
                channels = channels,
                programsByChannelId = programsByChannel,
                windowStartEpochMs = window.first,
                windowEndEpochMs = window.second
            )
        }
    }

    private val facetsFlow = combine(
        channelRepository.observeLanguageFacets(baseFacetFilter),
        channelRepository.observeCategoryFacets(baseFacetFilter)
    ) { languages, categories ->
        languages to categories
    }

    private val interactionFlow = combine(
        tickerNowFlow,
        selectedProgramTargetFlow,
        remindedProgramKeysFlow,
        jumpToNowSignalFlow
    ) { nowMs, selectedTarget, remindedKeys, jumpSignal ->
        InteractionState(
            nowEpochMs = nowMs,
            selectedTarget = selectedTarget,
            remindedKeys = remindedKeys,
            jumpToNowSignal = jumpSignal
        )
    }

    val uiState: StateFlow<GuideUiState> = combine(
        channelsAndEpgFlow,
        facetsFlow,
        selectedLanguageFlow,
        selectedCategoryFlow,
        interactionFlow
    ) { bundle, (languages, categories), selectedLang, selectedCat, interaction ->
        val nowMs = interaction.nowEpochMs
        val detail = interaction.selectedTarget?.let { (channel, program) ->
            val key = GuideTimeFormatter.programReminderKey(program)
            GuideProgramDetail(
                channel = channel,
                program = program,
                isLive = program.isLiveAt(nowMs),
                formattedTimeRange = GuideTimeFormatter.formatTimeRange(
                    startEpochMs = program.startTimeEpochMs,
                    endEpochMs = program.endTimeEpochMs,
                    zoneId = zoneId
                ),
                isReminderSet = key in interaction.remindedKeys
            )
        }

        GuideUiState(
            isLoading = false,
            channels = bundle.channels,
            programsByChannelId = bundle.programsByChannelId,
            selectedLanguage = selectedLang,
            selectedCategory = selectedCat,
            availableLanguages = languages,
            availableCategories = categories,
            windowStartEpochMs = bundle.windowStartEpochMs,
            windowEndEpochMs = bundle.windowEndEpochMs,
            nowEpochMs = nowMs,
            selectedProgramDetail = detail,
            remindedProgramKeys = interaction.remindedKeys,
            jumpToNowSignal = interaction.jumpToNowSignal,
            timezoneLabel = GuideTimeFormatter.formatTimezoneBadge(zoneId)
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = GuideUiState(
                isLoading = true,
                windowStartEpochMs = windowBoundsFlow.value.first,
                windowEndEpochMs = windowBoundsFlow.value.second,
                nowEpochMs = clock(),
                timezoneLabel = GuideTimeFormatter.formatTimezoneBadge(zoneId)
            )
        )

    fun selectLanguage(language: LanguageCode?) {
        selectedLanguageFlow.update { current ->
            if (language == null || current == language) null else language
        }
    }

    fun selectCategory(category: String?) {
        selectedCategoryFlow.update { current ->
            if (category == null || current.equals(category, ignoreCase = true)) null else category
        }
    }

    fun clearFilters() {
        selectedLanguageFlow.value = null
        selectedCategoryFlow.value = null
    }

    fun jumpToNow() {
        val nowMs = clock()
        windowBoundsFlow.value = computeAlignedWindow(nowMs)
        jumpToNowSignalFlow.update { it + 1 }
    }

    fun selectProgram(channel: ChannelSummary, program: EpgProgram) {
        selectedProgramTargetFlow.value = channel to program
    }

    fun dismissProgramDetail() {
        selectedProgramTargetFlow.value = null
    }

    fun toggleReminder(program: EpgProgram) {
        val key = GuideTimeFormatter.programReminderKey(program)
        remindedProgramKeysFlow.update { current ->
            if (key in current) current - key else current + key
        }
    }

    fun recordWatch(channelStableKey: String) {
        viewModelScope.launch {
            channelRepository.recordWatch(channelStableKey = channelStableKey)
        }
    }

    private fun computeAlignedWindow(nowMs: Long): Pair<Long, Long> {
        val rawStartZoned = Instant.ofEpochMilli(nowMs - LOOKBACK_MS)
            .atZone(zoneId)
            .truncatedTo(ChronoUnit.MINUTES)
        val alignedMinute = if (rawStartZoned.minute < 30) 0 else 30
        val alignedStart = rawStartZoned
            .withMinute(alignedMinute)
            .withSecond(0)
            .withNano(0)
        val startMs = alignedStart.toInstant().toEpochMilli()
        val endMs = startMs + TOTAL_WINDOW_MS
        return startMs to endMs
    }

    private data class ChannelEpgBundle(
        val channels: List<ChannelSummary>,
        val programsByChannelId: Map<String, List<EpgProgram>>,
        val windowStartEpochMs: Long,
        val windowEndEpochMs: Long
    )

    private data class InteractionState(
        val nowEpochMs: Long,
        val selectedTarget: Pair<ChannelSummary, EpgProgram>?,
        val remindedKeys: Set<String>,
        val jumpToNowSignal: Int
    )

    companion object {
        private const val LOOKBACK_MS = 1L * 3_600_000L
        private const val TOTAL_WINDOW_MS = 7L * 3_600_000L // -1h to +6h
        private const val TICK_INTERVAL_MS = 30_000L
    }
}
