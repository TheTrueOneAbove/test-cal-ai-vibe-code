package app.shard.data

import android.util.LruCache
import androidx.compose.runtime.Immutable
import app.shard.data.api.CategoryTag
import app.shard.data.api.GameVersionTag
import app.shard.data.api.ModrinthApi
import app.shard.data.api.Project
import app.shard.data.api.SearchHit
import app.shard.data.api.SearchResponse
import app.shard.data.api.TeamMember
import app.shard.data.api.Version
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight project summary that is already known before the full project loads
 * (from a search hit or the library), so detail screens can render instantly.
 */
@Immutable
data class ProjectPreview(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val iconUrl: String?,
    val author: String?,
    val projectType: String,
    val downloads: Long,
    val follows: Long,
    val color: Int?,
    val bannerUrl: String?,
)

fun SearchHit.toPreview() = ProjectPreview(
    id = projectId,
    slug = slug,
    title = title,
    description = description,
    iconUrl = iconUrl,
    author = author,
    projectType = projectType,
    downloads = downloads,
    follows = follows,
    color = color,
    bannerUrl = featuredGallery ?: gallery.firstOrNull(),
)

fun Project.toPreview(author: String?) = ProjectPreview(
    id = id,
    slug = slug,
    title = title,
    description = description,
    iconUrl = iconUrl,
    author = author,
    projectType = projectType,
    downloads = downloads,
    follows = followers,
    color = color,
    bannerUrl = bannerUrl,
)

val Project.bannerUrl: String?
    get() = (gallery.firstOrNull { it.featured } ?: gallery.minByOrNull { it.ordering })?.url

class ModrinthRepository(private val api: ModrinthApi) {

    private val previews = ConcurrentHashMap<String, ProjectPreview>()
    private val projects = LruCache<String, Project>(48)
    private val versions = LruCache<String, List<Version>>(16)
    private val members = LruCache<String, List<TeamMember>>(32)

    private val tagsMutex = Mutex()
    private var categories: List<CategoryTag>? = null
    private var gameVersions: List<GameVersionTag>? = null

    suspend fun search(query: String, filters: SearchFilters, offset: Int, limit: Int = PAGE_SIZE): SearchResponse =
        api.search(
            query = query.trim().ifEmpty { null },
            facets = filters.toFacets(),
            index = filters.sort.apiValue,
            offset = offset,
            limit = limit,
        )

    fun rememberPreview(preview: ProjectPreview) {
        previews[preview.slug] = preview
        previews[preview.id] = preview
    }

    fun preview(idOrSlug: String): ProjectPreview? = previews[idOrSlug]

    fun cachedProject(idOrSlug: String): Project? = projects.get(idOrSlug)

    suspend fun project(idOrSlug: String, refresh: Boolean = false): Project {
        if (!refresh) projects.get(idOrSlug)?.let { return it }
        val project = api.project(idOrSlug)
        projects.put(project.id, project)
        projects.put(project.slug, project)
        projects.put(idOrSlug, project)
        return project
    }

    suspend fun projects(ids: Collection<String>): List<Project> {
        if (ids.isEmpty()) return emptyList()
        return api.projects(JsonArray(ids.map(::JsonPrimitive)).toString()).onEach {
            projects.put(it.id, it)
            projects.put(it.slug, it)
        }
    }

    suspend fun versions(projectId: String, refresh: Boolean = false): List<Version> {
        if (!refresh) versions.get(projectId)?.let { return it }
        return api.versions(projectId).also { versions.put(projectId, it) }
    }

    /** Full version, including its changelog. */
    suspend fun version(versionId: String): Version = api.version(versionId)

    suspend fun members(projectId: String): List<TeamMember> {
        members.get(projectId)?.let { return it }
        return api.members(projectId).sortedBy { it.ordering }.also { members.put(projectId, it) }
    }

    suspend fun categories(): List<CategoryTag> = tagsMutex.withLock {
        categories ?: api.categories().also { categories = it }
    }

    /** Release game versions, newest first. */
    suspend fun releaseGameVersions(): List<String> = tagsMutex.withLock {
        (gameVersions ?: api.gameVersions().also { gameVersions = it })
            .filter { it.versionType == "release" }
            .map { it.version }
    }

    companion object {
        const val PAGE_SIZE = 20
    }
}
