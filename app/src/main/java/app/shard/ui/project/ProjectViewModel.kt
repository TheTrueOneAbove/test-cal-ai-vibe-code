package app.shard.ui.project

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shard.data.Downloader
import app.shard.data.LibraryStore
import app.shard.data.ModrinthRepository
import app.shard.data.ProjectPreview
import app.shard.data.SavedProject
import app.shard.data.api.Dependency
import app.shard.data.api.Project
import app.shard.data.api.TeamMember
import app.shard.data.api.Version
import app.shard.data.api.VersionFile
import app.shard.data.toPreview
import app.shard.ui.components.friendlyMessage
import app.shard.util.Format
import app.shard.util.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ProjectState(
    val preview: ProjectPreview? = null,
    val project: Project? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val versions: List<Version>? = null,
    val versionsError: String? = null,
    val members: List<TeamMember> = emptyList(),
    val saved: Boolean = false,
) {
    val title: String get() = project?.title ?: preview?.title.orEmpty()
    val iconUrl: String? get() = project?.iconUrl ?: preview?.iconUrl
    val color: Int? get() = project?.color ?: preview?.color
    val projectId: String? get() = project?.id ?: preview?.id
    val author: String?
        get() = members.firstOrNull { it.role.equals("Owner", ignoreCase = true) }?.user?.username
            ?: members.firstOrNull()?.user?.username
            ?: preview?.author
}

@Immutable
data class VersionFilter(val loader: String? = null, val gameVersion: String? = null)

@Immutable
data class DependencyInfo(val dependency: Dependency, val project: Project?)

@Immutable
data class VersionDetail(
    val version: Version,
    val changelog: String? = null,
    val loading: Boolean = true,
    val dependencies: List<DependencyInfo> = emptyList(),
)

class ProjectViewModel(
    private val idOrSlug: String,
    private val repo: ModrinthRepository,
    private val library: LibraryStore,
    private val downloader: Downloader,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ProjectState(
            preview = repo.preview(idOrSlug),
            project = repo.cachedProject(idOrSlug),
        ),
    )
    val state: StateFlow<ProjectState> = _state.asStateFlow()

    private val _filter = MutableStateFlow(VersionFilter())
    val filter: StateFlow<VersionFilter> = _filter.asStateFlow()

    val filteredVersions: StateFlow<List<Version>> = combine(_state, _filter) { s, f ->
        s.versions.orEmpty().filter { v ->
            (f.loader == null || f.loader in v.loaders) && (f.gameVersion == null || f.gameVersion in v.gameVersions)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _versionDetail = MutableStateFlow<VersionDetail?>(null)
    val versionDetail: StateFlow<VersionDetail?> = _versionDetail.asStateFlow()

    private var savedList: List<SavedProject> = emptyList()
    private var detailJob: Job? = null

    init {
        load()
        viewModelScope.launch {
            library.saved.collect { list ->
                savedList = list
                updateSaved()
            }
        }
    }

    fun load() {
        _state.update { it.copy(loading = it.project == null, error = null) }
        viewModelScope.launch {
            try {
                val project = repo.project(idOrSlug)
                _state.update { it.copy(project = project, loading = false) }
                updateSaved()
                launch { loadVersions(project.id) }
                launch {
                    runCatching { repo.members(project.id) }.onSuccess { members -> _state.update { it.copy(members = members) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.friendlyMessage()) }
            }
        }
    }

    fun retryVersions() {
        val id = _state.value.projectId ?: return
        _state.update { it.copy(versionsError = null) }
        viewModelScope.launch { loadVersions(id) }
    }

    private suspend fun loadVersions(projectId: String) {
        try {
            val versions = repo.versions(projectId)
            _state.update { it.copy(versions = versions, versionsError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(versionsError = e.friendlyMessage()) }
        }
    }

    private fun updateSaved() {
        val s = _state.value
        val id = s.projectId
        _state.update { it.copy(saved = savedList.any { p -> p.id == id || p.slug == idOrSlug }) }
    }

    /** Release game versions this project supports, newest first. */
    fun gameVersionOptions(project: Project): List<String> =
        project.gameVersions.filter { Format.RELEASE_VERSION.matches(it) }.sortedWith(VersionComparator.reversed())

    fun setLoaderFilter(loader: String?) = _filter.update { it.copy(loader = loader) }
    fun setGameVersionFilter(version: String?) = _filter.update { it.copy(gameVersion = version) }

    /** The version the big Download button should offer: newest release matching the filters. */
    fun suggestedVersion(): Version? {
        val list = filteredVersions.value.ifEmpty { _state.value.versions.orEmpty() }
        return list.firstOrNull { it.versionType == "release" } ?: list.firstOrNull()
    }

    fun toggleSaved(onResult: (saved: Boolean) -> Unit) {
        val s = _state.value
        val preview = s.project?.toPreview(s.author) ?: s.preview ?: return
        viewModelScope.launch { onResult(library.toggle(preview)) }
    }

    fun openVersion(version: Version) {
        detailJob?.cancel()
        _versionDetail.value = VersionDetail(version = version, changelog = version.changelog, loading = true)
        detailJob = viewModelScope.launch {
            val full = runCatching { repo.version(version.id) }.getOrNull()
            val deps = (full ?: version).dependencies
            val projectIds = deps.mapNotNull { it.projectId }.distinct()
            val projects = if (projectIds.isEmpty()) emptyMap() else {
                runCatching { repo.projects(projectIds) }.getOrDefault(emptyList()).associateBy { it.id }
            }
            _versionDetail.update { current ->
                if (current?.version?.id != version.id) current
                else current.copy(
                    changelog = full?.changelog ?: version.changelog,
                    loading = false,
                    dependencies = deps
                        .sortedBy { DEPENDENCY_ORDER.indexOf(it.dependencyType) }
                        .map { DependencyInfo(it, it.projectId?.let(projects::get)) },
                )
            }
        }
    }

    fun closeVersion() {
        detailJob?.cancel()
        _versionDetail.value = null
    }

    /** Starts a download; returns the destination folder, or null on failure. */
    fun download(version: Version, file: VersionFile? = version.primaryFile): String? {
        val target = file ?: return null
        return downloader.download(target, _state.value.title.ifEmpty { version.name })
    }

    private companion object {
        val DEPENDENCY_ORDER = listOf("required", "optional", "embedded", "incompatible")
    }
}
