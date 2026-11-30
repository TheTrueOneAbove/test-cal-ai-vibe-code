package app.shard.ui.discover

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shard.data.ModrinthRepository
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.api.CategoryTag
import app.shard.data.api.SearchHit
import app.shard.ui.components.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class DiscoverState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val items: List<SearchHit> = emptyList(),
    val totalHits: Int = 0,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val pageError: String? = null,
    val endReached: Boolean = false,
)

@Immutable
data class FilterOptions(
    val categories: List<CategoryTag> = emptyList(),
    val gameVersions: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
) {
    /** Category header (e.g. "categories", "features") -> category names for [type]. */
    fun categoriesFor(type: ProjectType): Map<String, List<String>> = categories
        .filter { it.projectType == type.categoryType }
        .groupBy({ it.header }, { it.name })
        .mapValues { (_, names) -> names.sorted() }
        .toSortedMap(compareBy { HEADER_ORDER.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } })

    private companion object {
        val HEADER_ORDER = listOf("categories", "features", "resolutions", "performance impact")
    }
}

class DiscoverViewModel(private val repo: ModrinthRepository) : ViewModel() {

    private val _state = MutableStateFlow(DiscoverState())
    val state: StateFlow<DiscoverState> = _state.asStateFlow()

    private val _options = MutableStateFlow(FilterOptions())
    val options: StateFlow<FilterOptions> = _options.asStateFlow()

    private var searchJob: Job? = null
    private var pageJob: Job? = null
    private var optionsJob: Job? = null

    init {
        search()
    }

    fun onQueryChange(query: String) {
        if (query == _state.value.query) return
        _state.update { it.copy(query = query) }
        search(debounceMs = 320)
    }

    fun selectType(type: ProjectType) {
        val filters = _state.value.filters.withType(type)
        if (filters == _state.value.filters) return
        _state.update { it.copy(filters = filters, items = emptyList(), totalHits = 0) }
        search()
    }

    fun applyFilters(filters: SearchFilters) {
        if (filters == _state.value.filters) return
        val typeChanged = filters.type != _state.value.filters.type
        _state.update { it.copy(filters = filters, items = if (typeChanged) emptyList() else it.items) }
        search()
    }

    fun refresh() {
        _state.update { it.copy(refreshing = true) }
        search()
    }

    fun retry() = search()

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.loadingMore || s.endReached || s.items.isEmpty() || s.pageError != null) return
        _state.update { it.copy(loadingMore = true) }
        pageJob = viewModelScope.launch {
            try {
                val result = repo.search(s.query, s.filters, offset = s.items.size)
                _state.update { cur ->
                    val merged = (cur.items + result.hits).distinctBy { it.projectId }
                    cur.copy(
                        items = merged,
                        totalHits = result.totalHits,
                        loadingMore = false,
                        endReached = result.hits.isEmpty() || merged.size >= result.totalHits,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingMore = false, pageError = e.friendlyMessage()) }
            }
        }
    }

    fun retryPage() {
        _state.update { it.copy(pageError = null) }
        loadMore()
    }

    /** Lazily fetches the category and game version lists shown in the filter sheet. */
    fun loadFilterOptions(force: Boolean = false) {
        val current = _options.value
        if (!force && (current.loading || current.categories.isNotEmpty())) return
        optionsJob?.cancel()
        _options.update { it.copy(loading = true, error = null) }
        optionsJob = viewModelScope.launch {
            try {
                val categories = async { repo.categories() }
                val versions = async { repo.releaseGameVersions() }
                _options.value = FilterOptions(categories = categories.await(), gameVersions = versions.await(), loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _options.update { it.copy(loading = false, error = e.friendlyMessage()) }
            }
        }
    }

    private fun search(debounceMs: Long = 0) {
        searchJob?.cancel()
        pageJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            _state.update { it.copy(loading = true, error = null, pageError = null, loadingMore = false) }
            val s = _state.value
            try {
                val result = repo.search(s.query, s.filters, offset = 0)
                _state.update {
                    it.copy(
                        items = result.hits.distinctBy { hit -> hit.projectId },
                        totalHits = result.totalHits,
                        loading = false,
                        refreshing = false,
                        endReached = result.hits.isEmpty() || result.hits.size >= result.totalHits,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.friendlyMessage()) }
            }
        }
    }

}
