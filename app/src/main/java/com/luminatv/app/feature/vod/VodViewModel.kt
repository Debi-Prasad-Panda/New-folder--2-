package com.luminatv.app.feature.vod

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.SeriesEpisode
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem
import com.luminatv.app.core.model.VodMediaType
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.data.repository.VodRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VodUiState(
    val selectedTab: VodMediaType = VodMediaType.MOVIE,
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val movies: List<VodItem> = emptyList(),
    val series: List<SeriesItem> = emptyList(),
    val categories: List<String> = emptyList(),
    val isSyncing: Boolean = false,
    val selectedSeries: SeriesItem? = null,
    val selectedSeriesEpisodes: List<SeriesEpisode> = emptyList(),
    val isLoadingEpisodes: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class VodViewModel @Inject constructor(
    private val vodRepository: VodRepository,
    private val profileRepository: ProfileRepository
) : ViewModel() {

    private val selectedTabFlow = MutableStateFlow(VodMediaType.MOVIE)
    private val searchQueryFlow = MutableStateFlow("")
    private val selectedCategoryFlow = MutableStateFlow<String?>(null)
    private val isSyncingFlow = MutableStateFlow(false)
    private val selectedSeriesFlow = MutableStateFlow<SeriesItem?>(null)
    private val episodesFlow = MutableStateFlow<List<SeriesEpisode>>(emptyList())
    private val isLoadingEpisodesFlow = MutableStateFlow(false)
    private val errorFlow = MutableStateFlow<String?>(null)

    private val activeProfileFlow = profileRepository.observeActiveProfile()

    private val moviesFlow = activeProfileFlow.flatMapLatest { profile ->
        if (profile == null) flowOf(emptyList()) else vodRepository.observeMovies(profile.id)
    }

    private val seriesFlow = activeProfileFlow.flatMapLatest { profile ->
        if (profile == null) flowOf(emptyList()) else vodRepository.observeSeries(profile.id)
    }

    val uiState: StateFlow<VodUiState> = combine(
        selectedTabFlow,
        searchQueryFlow,
        selectedCategoryFlow,
        moviesFlow,
        seriesFlow,
        isSyncingFlow,
        selectedSeriesFlow,
        episodesFlow,
        isLoadingEpisodesFlow,
        errorFlow
    ) { values ->
        val tab = values[0] as VodMediaType
        val query = values[1] as String
        val category = values[2] as String?
        @Suppress("UNCHECKED_CAST")
        val allMovies = values[3] as List<VodItem>
        @Suppress("UNCHECKED_CAST")
        val allSeries = values[4] as List<SeriesItem>
        val syncing = values[5] as Boolean
        val activeSeries = values[6] as SeriesItem?
        @Suppress("UNCHECKED_CAST")
        val episodes = values[7] as List<SeriesEpisode>
        val loadingEp = values[8] as Boolean
        val error = values[9] as String?

        val categories = when (tab) {
            VodMediaType.MOVIE -> allMovies.map { it.category }.distinct().sorted()
            VodMediaType.SERIES -> allSeries.map { it.category }.distinct().sorted()
        }

        val filteredMovies = allMovies.filter { item ->
            (category == null || item.category == category) &&
                (query.isBlank() || item.title.contains(query, ignoreCase = true))
        }

        val filteredSeries = allSeries.filter { item ->
            (category == null || item.category == category) &&
                (query.isBlank() || item.title.contains(query, ignoreCase = true))
        }

        VodUiState(
            selectedTab = tab,
            searchQuery = query,
            selectedCategory = category,
            movies = filteredMovies,
            series = filteredSeries,
            categories = categories,
            isSyncing = syncing,
            selectedSeries = activeSeries,
            selectedSeriesEpisodes = episodes,
            isLoadingEpisodes = loadingEp,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = VodUiState()
    )

    fun selectTab(tab: VodMediaType) {
        selectedTabFlow.value = tab
        selectedCategoryFlow.value = null
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun selectCategory(category: String?) {
        selectedCategoryFlow.update { current ->
            if (category == null || current == category) null else category
        }
    }

    fun syncVod() {
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile() ?: return@launch
            isSyncingFlow.value = true
            errorFlow.value = null
            vodRepository.syncVodAndSeries(profile.id)
                .onFailure { errorFlow.value = it.localizedMessage ?: "Failed to sync Movies & Series" }
            isSyncingFlow.value = false
        }
    }

    fun openSeries(series: SeriesItem) {
        selectedSeriesFlow.value = series
        episodesFlow.value = emptyList()
        isLoadingEpisodesFlow.value = true
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile()
            if (profile != null) {
                vodRepository.fetchSeriesEpisodes(profile.id, series.seriesId)
                    .onSuccess { episodesFlow.value = it }
                    .onFailure { errorFlow.value = it.localizedMessage ?: "Failed to load episodes" }
            }
            isLoadingEpisodesFlow.value = false
        }
    }

    fun dismissSeries() {
        selectedSeriesFlow.value = null
        episodesFlow.value = emptyList()
    }
}
