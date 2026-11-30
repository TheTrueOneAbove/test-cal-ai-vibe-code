package app.shard.ui.project

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shard.data.AccountManager
import app.shard.data.ContentRepository
import app.shard.data.Creator
import app.shard.data.DependencyRef
import app.shard.data.Downloader
import app.shard.data.LibraryStore
import app.shard.data.ProjectDetail
import app.shard.data.ProjectPreview
import app.shard.data.ProjectVersion
import app.shard.data.SavedProject
import app.shard.data.Source
import app.shard.data.VersionFileInfo
import app.shard.ui.components.MarkdownChunker
import app.shard.ui.components.friendlyMessage
import app.shard.util.Format
import app.shard.util.VersionComparator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class ProjectState(
    val source: Source,
    val preview: ProjectPreview? = null,
    val project: ProjectDetail? = null,
    val loading: Boolean = true,
    val error: String? = null,
    /** Description split into lazily rendered chunks; null until prepared. */
    val bodyChunks: List<String>? = null,
    val versions: List<ProjectVersion>? = null,
    val versionsError: String? = null,
    val creators: List<Creator> = emptyList(),
    val saved: Boolean = false,
) {
    val title: String get() = project?.title ?: preview?.title.orEmpty()
    val iconUrl: String? get() = project?.iconUrl ?: preview?.iconUrl
    val color: Int? get() = project?.color ?: preview?.color
    val projectId: String? get() = project?.id ?: preview?.id
    val key: String? get() = projectId?.let { "${source.id}:$it" }
    val author: String?
        get() = creators.firstOrNull { it.role.equals("Owner", ignoreCase = true) }?.name
            ?: creators.firstOrNull()?.name
            ?: preview?.author
            ?: project?.authors?.firstOrNull()?.name
}

@Immutable
data class VersionFilter(val loader: String? = null, val gameVersion: String? = null)

@Immutable
data class DependencyInfo(val dependency: DependencyRef, val project: ProjectPreview?)

@Immutable
data class VersionDetail(
    val version: ProjectVersion,
    val changelog: String? = null,
    val loading: Boolean = true,
    val dependencies: List<DependencyInfo> = emptyList(),
)

sealed interface DownloadResult {
    data class Started(val filename: String, val folder: String) : DownloadResult
    /** The platform doesn't allow downloads outside its website; open this page instead. */
    data class OpenInBrowser(val url: String, val reason: String) : DownloadResult
    data object Failed : DownloadResult
}

class ProjectViewModel(
    private val source: Source,
    private val idOrSlug: String,
    private val repo: ContentRepository,
    private val library: LibraryStore,
    private val downloader: Downloader,
    private val accounts: AccountManager,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ProjectState(
            source = source,
            preview = repo.preview(source, idOrSlug),
            project = repo.cachedProject(source, idOrSlug),
        ),
    )
    val state: StateFlow<ProjectState> = _state.asStateFlow()

    private val _filter = MutableStateFlow(VersionFilter())
    val filter: StateFlow<VersionFilter> = _filter.asStateFlow()

    val filteredVersions: StateFlow<List<ProjectVersion>> = combine(_state, _filter) { s, f ->
        s.versions.orEmpty().filter { v ->
            (f.loader == null || f.loader in v.loaders) && (f.gameVersion == null || f.gameVersion in v.gameVersions)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Null when following doesn't apply (CurseForge, or not signed in to Modrinth). */
    val following: StateFlow<Boolean?> = combine(accounts.modrinth, accounts.following, _state) { account, list, s ->
        if (source != Source.Modrinth || account == null) null
        else list?.any { it.id == s.projectId } ?: false
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _versionDetail = MutableStateFlow<VersionDetail?>(null)
    val versionDetail: StateFlow<VersionDetail?> = _versionDetail.asStateFlow()

    private var savedList: List<SavedProject> = emptyList()
    private var detailJob: Job? = null

    init {
        _state.value.project?.let { prepareBody(it) }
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
                val project = repo.project(source, idOrSlug)
                _state.update { it.copy(project = project, loading = false) }
                updateSaved()
                prepareBody(project)
                launch { loadVersions(project.id) }
                launch {
                    runCatching { repo.creators(project) }.onSuccess { list -> _state.update { it.copy(creators = list) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.friendlyMessage()) }
            }
        }
    }

    private fun prepareBody(project: ProjectDetail) {
        viewModelScope.launch {
            val chunks = withContext(Dispatchers.Default) {
                if (project.body.isBlank()) emptyList() else MarkdownChunker.chunks(project.body)
            }
            _state.update { it.copy(bodyChunks = chunks) }
        }
    }

    fun retryVersions() {
        val id = _state.value.projectId ?: return
        _state.update { it.copy(versionsError = null) }
        viewModelScope.launch { loadVersions(id) }
    }

    private suspend fun loadVersions(projectId: String) {
        try {
            val versions = repo.versions(source, projectId)
            _state.update { it.copy(versions = versions, versionsError = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(versionsError = e.friendlyMessage()) }
        }
    }

    private fun updateSaved() {
        val key = _state.value.key
        _state.update { it.copy(saved = savedList.any { p -> p.key == key || (p.source == source.id && p.slug == idOrSlug) }) }
    }

    /** Release game versions this project supports, newest first. */
    fun gameVersionOptions(project: ProjectDetail): List<String> =
        project.gameVersions.filter { Format.RELEASE_VERSION.matches(it) }.distinct().sortedWith(VersionComparator.reversed())

    fun setLoaderFilter(loader: String?) = _filter.update { it.copy(loader = loader) }
    fun setGameVersionFilter(version: String?) = _filter.update { it.copy(gameVersion = version) }

    /** The version the big Download button offers: newest release matching the filters. */
    fun suggestedVersion(): ProjectVersion? {
        val list = filteredVersions.value.ifEmpty { _state.value.versions.orEmpty() }
        return list.firstOrNull { it.type == "release" } ?: list.firstOrNull()
    }

    fun currentPreview(): ProjectPreview? {
        val s = _state.value
        return s.project?.toPreview(s.author) ?: s.preview
    }

    fun toggleSaved(onResult: (saved: Boolean) -> Unit) {
        val preview = currentPreview() ?: return
        viewModelScope.launch { onResult(library.toggle(preview)) }
    }

    fun toggleFollow(onResult: (Result<Boolean>) -> Unit) {
        val preview = currentPreview() ?: return
        val follow = following.value != true
        viewModelScope.launch {
            onResult(accounts.setFollowing(preview, follow).map { follow })
        }
    }

    fun openVersion(version: ProjectVersion) {
        detailJob?.cancel()
        _versionDetail.value = VersionDetail(version = version, changelog = version.changelog, loading = true)
        val projectId = _state.value.projectId ?: return
        detailJob = viewModelScope.launch {
            val changelog = version.changelog ?: runCatching { repo.changelog(source, projectId, version.id) }.getOrNull()
            val ids = version.dependencies.map { it.projectId }.distinct()
            val projects = runCatching { repo.projects(source, ids) }.getOrDefault(emptyList()).associateBy { it.id }
            _versionDetail.update { current ->
                if (current?.version?.id != version.id) current
                else current.copy(
                    changelog = changelog,
                    loading = false,
                    dependencies = version.dependencies
                        .sortedBy { it.type.ordinal }
                        .map { DependencyInfo(it, projects[it.projectId]?.also(repo::rememberPreview)) },
                )
            }
        }
    }

    fun closeVersion() {
        detailJob?.cancel()
        _versionDetail.value = null
    }

    fun download(version: ProjectVersion, file: VersionFileInfo? = version.primaryFile): DownloadResult {
        val project = _state.value.project
        val target = file ?: return DownloadResult.Failed
        if (target.url == null || project?.downloadsBlockedReason != null) {
            val page = project?.webUrl ?: return DownloadResult.Failed
            val url = if (source == Source.CurseForge) "$page/files/${version.id}" else page
            return DownloadResult.OpenInBrowser(url, project.downloadsBlockedReason ?: "This file can only be downloaded from the website.")
        }
        val folder = downloader.download(target, _state.value.title.ifEmpty { version.name }) ?: return DownloadResult.Failed
        return DownloadResult.Started(target.filename, folder)
    }
}
