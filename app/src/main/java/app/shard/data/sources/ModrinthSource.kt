package app.shard.data.sources

import app.shard.data.CategoryOption
import app.shard.data.Creator
import app.shard.data.DependencyRef
import app.shard.data.DependencyType
import app.shard.data.GalleryItem
import app.shard.data.LinkKind
import app.shard.data.ProjectDetail
import app.shard.data.ProjectLink
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.ProjectVersion
import app.shard.data.SearchFilters
import app.shard.data.SearchPage
import app.shard.data.Source
import app.shard.data.VersionFileInfo
import app.shard.data.api.CategoryTag
import app.shard.data.api.ModrinthApi
import app.shard.data.api.Project
import app.shard.data.api.SearchHit
import app.shard.data.api.Version
import app.shard.util.Format
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

class ModrinthSource(private val api: ModrinthApi) : ContentSource {

    override val source = Source.Modrinth

    private val tagsMutex = Mutex()
    private var categoryTags: List<CategoryTag>? = null

    override suspend fun search(query: String, filters: SearchFilters, offset: Int, limit: Int): SearchPage {
        val result = api.search(
            query = query.trim().ifEmpty { null },
            facets = filters.toModrinthFacets(),
            index = filters.sort.modrinthIndex ?: "relevance",
            offset = offset,
            limit = limit,
        )
        return SearchPage(result.hits.map { it.toPreview() }, result.totalHits)
    }

    override suspend fun project(idOrSlug: String): ProjectDetail = api.project(idOrSlug).toDetail()

    override suspend fun versions(projectId: String): List<ProjectVersion> = api.versions(projectId).map { it.toVersion() }

    override suspend fun changelog(projectId: String, versionId: String): String? = api.version(versionId).changelog

    override suspend fun projects(ids: List<String>): List<ProjectPreview> {
        if (ids.isEmpty()) return emptyList()
        return api.projects(JsonArray(ids.map(::JsonPrimitive)).toString()).map { it.toDetail().toPreview(author = null) }
    }

    override suspend fun creators(detail: ProjectDetail): List<Creator> =
        api.members(detail.id).sortedBy { it.ordering }.map { member ->
            Creator(
                name = member.user.username,
                role = member.role.ifBlank { null },
                avatarUrl = member.user.avatarUrl,
                url = "${ModrinthApi.SITE_URL}/user/${member.user.username}",
            )
        }

    override suspend fun categories(type: ProjectType): List<CategoryOption> {
        val tags = tagsMutex.withLock { categoryTags ?: api.categories().also { categoryTags = it } }
        return tags.filter { it.projectType == type.categoryType }
            .map { CategoryOption(id = it.name, label = Format.tag(it.name), group = it.header) }
            .sortedBy { it.label }
    }

    suspend fun releaseGameVersions(): List<String> =
        api.gameVersions().filter { it.versionType == "release" }.map { it.version }
}

fun SearchHit.toPreview() = ProjectPreview(
    source = Source.Modrinth,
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
    categories = displayCategories.map(Format::tag),
    updated = dateModified,
)

fun Project.toDetail(): ProjectDetail {
    val images = gallery.sortedBy { it.ordering }
    val banner = images.firstOrNull { it.featured } ?: images.firstOrNull()
    val type = ProjectType.fromApi(projectType)
    val links = buildList {
        sourceUrl?.let { add(ProjectLink(LinkKind.Source, "Source code", it)) }
        issuesUrl?.let { add(ProjectLink(LinkKind.Issues, "Report issues", it)) }
        wikiUrl?.let { add(ProjectLink(LinkKind.Wiki, "Wiki", it)) }
        discordUrl?.let { add(ProjectLink(LinkKind.Discord, "Discord", it)) }
        donationUrls.forEach { d ->
            add(ProjectLink(LinkKind.Donate, "Donate · ${Format.tag(d.platform.ifBlank { d.id })}", d.url))
        }
    }
    return ProjectDetail(
        source = Source.Modrinth,
        id = id,
        slug = slug,
        title = title,
        description = description,
        body = body,
        iconUrl = iconUrl,
        bannerThumbUrl = banner?.url,
        bannerUrl = banner?.let { it.rawUrl ?: it.url },
        color = color,
        projectType = projectType,
        downloads = downloads,
        followers = followers,
        published = published,
        updated = updated,
        licenseName = license?.let { it.name?.takeIf(String::isNotBlank) ?: it.id.takeIf(String::isNotBlank) },
        licenseUrl = license?.url,
        categories = (categories + additionalCategories).distinct().map(Format::tag),
        loaders = loaders,
        gameVersions = gameVersions,
        links = links,
        gallery = images.map { GalleryItem(thumbUrl = it.url, fullUrl = it.rawUrl ?: it.url, title = it.title, description = it.description) },
        clientSide = clientSide,
        serverSide = serverSide,
        webUrl = "${ModrinthApi.SITE_URL}/${type.sitePath}/$slug",
        authors = emptyList(),
    )
}

fun Version.toVersion() = ProjectVersion(
    id = id,
    name = name,
    versionNumber = versionNumber,
    type = versionType,
    datePublished = datePublished,
    downloads = downloads,
    loaders = loaders,
    gameVersions = gameVersions,
    files = files.map { VersionFileInfo(url = it.url, filename = it.filename, size = it.size, primary = it.primary) },
    dependencies = dependencies.mapNotNull { dep ->
        val projectId = dep.projectId ?: return@mapNotNull null
        val type = when (dep.dependencyType) {
            "required" -> DependencyType.Required
            "optional" -> DependencyType.Optional
            "incompatible" -> DependencyType.Incompatible
            "embedded" -> DependencyType.Embedded
            else -> return@mapNotNull null
        }
        DependencyRef(projectId, type)
    },
    changelog = changelog,
)
