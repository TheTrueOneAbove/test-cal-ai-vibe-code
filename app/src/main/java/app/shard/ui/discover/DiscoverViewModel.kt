package app.shard.ui.discover

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shard.data.CategoryOption
import app.shard.data.ContentRepository
import app.shard.data.MissingApiKeyException
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.Source
import app.shard.ui.components.friendlyMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class DiscoverState(
    val query: String = "",
    val filters: SearchFilters = SearchFilters(),
    val items: List<ProjectPreview> = emptyList(),
    val totalHits: Int = 0,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    /** True when CurseForge is selected but no API key is saved. */
    val needsCurseForgeKey: Boolean = false,
    val pageError: String? = null,
    val endReached: Boolean = false,
)

@Immutable
data class FilterOptions(
    val source: Source? = null,
    val type: ProjectType? = null,
    val categories: List<CategoryOption> = emptyList(),
    val gameVersions: List<String> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
) {
    /** Category group (e.g. "categories", "features") -> options, in display order. */
    val grouped: Map<String, List<CategoryOption>>
        get() = categories.groupBy { it.group }
            .toSortedMap(compareBy { HEADER_ORDER.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } })

    private companion object {
        val HEADER_ORDER = listOf("categories", "features", "resolutions", "performance impact")
    }
}

class DiscoverViewModel(
    private val repo: ContentRepository,
    curseForgeKey: StateFlow<String?>,
) : ViewModel() {

    private val _state = MutableStateFlow(DiscoverState())
    val state: StateFlow<DiscoverState> = _state.asStateFlow()

    private val _options = MutableStateFlow(FilterOptions())
    val options: StateFlow<FilterOptions> = _options.asStateFlow()

    private var searchJob: Job? = null
    private var pageJob: Job? = null
    private var optionsJob: Job? = null

    init {
        search()
        // When a CurseForge key is added (or removed) while CurseForge is showing, search again.
        viewModelScope.launch {
            curseForgeKey.map { it != null }.distinctUntilChanged().drop(1).collect {
                if (_state.value.filters.source == Source.CurseForge) {
                    _options.value = FilterOptions()
                    search()
                }
            }
        }
    }

    fun onQueryChange(query: String) {
        if (query == _state.value.query) return
        _state.update { it.copy(query = query) }
        search(debounceMs = 320)
    }

    fun selectType(type: ProjectType) = applyFilters(_state.value.filters.withType(type))

    fun selectSource(source: Source) = applyFilters(_state.value.filters.withSource(source))

    fun applyFilters(filters: SearchFilters) {
        val current = _state.value.filters
        if (filters == current) return
        val reset = filters.type != current.type || filters.source != current.source
        _state.update { it.copy(filters = filters, items = if (reset) emptyList() else it.items, totalHits = if (reset) 0 else it.totalHits) }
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
                val page = repo.search(s.query, s.filters, offset = s.items.size)
                _state.update { cur ->
                    val merged = (cur.items + page.items).distinctBy { it.key }
                    cur.copy(
                        items = merged,
                        totalHits = page.total,
                        loadingMore = false,
                        endReached = page.items.isEmpty() || merged.size >= page.total,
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

    /** Loads categories (per platform and type) and Minecraft versions for the filter sheet. */
    fun loadFilterOptions(source: Source, type: ProjectType, force: Boolean = false) {
        val current = _options.value
        if (!force && current.source == source && current.type == type && (current.loading || current.categories.isNotEmpty())) return
        optionsJob?.cancel()
        _options.value = current.copy(source = source, type = type, categories = emptyList(), loading = true, error = null)
        optionsJob = viewModelScope.launch {
            val versions = async { runCatching { repo.releaseGameVersions() }.getOrDefault(emptyList()) }
            try {
                val categories = repo.categories(source, type)
                _options.value = FilterOptions(source, type, categories, versions.await(), loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _options.value = FilterOptions(source, type, emptyList(), versions.await(), loading = false, error = e.friendlyMessage())
            }
        }
    }

    private fun search(debounceMs: Long = 0) {
        searchJob?.cancel()
        pageJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounceMs > 0) delay(debounceMs)
            _state.update { it.copy(loading = true, error = null, pageError = null, loadingMore = false, needsCurseForgeKey = false) }
            val s = _state.value
            try {
                val page = repo.search(s.query, s.filters, offset = 0)
                _state.update {
                    it.copy(
                        items = page.items.distinctBy { p -> p.key },
                        totalHits = page.total,
                        loading = false,
                        refreshing = false,
                        endReached = page.items.isEmpty() || page.items.size >= page.total,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MissingApiKeyException) {
                _state.update { it.copy(loading = false, refreshing = false, items = emptyList(), needsCurseForgeKey = true) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.friendlyMessage()) }
            }
        }
    }
}
