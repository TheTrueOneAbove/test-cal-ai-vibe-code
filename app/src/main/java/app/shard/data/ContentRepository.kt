package app.shard.data

import android.util.LruCache
import app.shard.data.sources.ContentSource
import app.shard.data.sources.CurseForgeSource
import app.shard.data.sources.ModrinthSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Caching front for both platforms. Keys are "source:idOrSlug" so ids never collide. */
class ContentRepository(
    private val modrinth: ModrinthSource,
    private val curseForge: CurseForgeSource,
) {
    private val previews = ConcurrentHashMap<String, ProjectPreview>()
    private val projects = LruCache<String, ProjectDetail>(48)
    private val versions = LruCache<String, List<ProjectVersion>>(16)
    private val creators = LruCache<String, List<Creator>>(32)
    private val categories = ConcurrentHashMap<String, List<CategoryOption>>()

    private val versionsMutex = Mutex()
    private var gameVersions: List<String>? = null

    fun source(source: Source): ContentSource = when (source) {
        Source.Modrinth -> modrinth
        Source.CurseForge -> curseForge
    }

    private fun key(source: Source, idOrSlug: String) = "${source.id}:$idOrSlug"

    suspend fun search(query: String, filters: SearchFilters, offset: Int, limit: Int = PAGE_SIZE): SearchPage =
        source(filters.source).search(query, filters, offset, limit)

    fun rememberPreview(preview: ProjectPreview) {
        previews[key(preview.source, preview.slug)] = preview
        previews[key(preview.source, preview.id)] = preview
    }

    fun preview(source: Source, idOrSlug: String): ProjectPreview? = previews[key(source, idOrSlug)]

    fun cachedProject(source: Source, idOrSlug: String): ProjectDetail? = projects.get(key(source, idOrSlug))

    suspend fun project(source: Source, idOrSlug: String, refresh: Boolean = false): ProjectDetail {
        if (!refresh) projects.get(key(source, idOrSlug))?.let { return it }
        val project = source(source).project(idOrSlug)
        projects.put(key(source, project.id), project)
        if (project.slug.isNotBlank()) projects.put(key(source, project.slug), project)
        projects.put(key(source, idOrSlug), project)
        return project
    }

    suspend fun versions(source: Source, projectId: String, refresh: Boolean = false): List<ProjectVersion> {
        val k = key(source, projectId)
        if (!refresh) versions.get(k)?.let { return it }
        return source(source).versions(projectId).also { versions.put(k, it) }
    }

    suspend fun changelog(source: Source, projectId: String, versionId: String): String? =
        source(source).changelog(projectId, versionId)

    suspend fun projects(source: Source, ids: List<String>): List<ProjectPreview> =
        if (ids.isEmpty()) emptyList() else source(source).projects(ids)

    suspend fun creators(detail: ProjectDetail): List<Creator> {
        val k = detail.key
        creators.get(k)?.let { return it }
        return source(detail.source).creators(detail).also { creators.put(k, it) }
    }

    suspend fun categories(source: Source, type: ProjectType): List<CategoryOption> {
        val k = "${source.id}:${type.facet}"
        categories[k]?.let { return it }
        return source(source).categories(type).also { categories[k] = it }
    }

    /** Minecraft release versions, newest first (the same names are used by both platforms). */
    suspend fun releaseGameVersions(): List<String> = versionsMutex.withLock {
        gameVersions ?: modrinth.releaseGameVersions().also { gameVersions = it }
    }

    companion object {
        const val PAGE_SIZE = 20
    }
}
