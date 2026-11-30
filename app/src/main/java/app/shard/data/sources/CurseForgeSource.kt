package app.shard.data.sources

import app.shard.data.CategoryOption
import app.shard.data.Creator
import app.shard.data.DependencyRef
import app.shard.data.DependencyType
import app.shard.data.GalleryItem
import app.shard.data.LinkKind
import app.shard.data.MissingApiKeyException
import app.shard.data.ProjectDetail
import app.shard.data.ProjectLink
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.ProjectVersion
import app.shard.data.SearchFilters
import app.shard.data.SearchPage
import app.shard.data.Source
import app.shard.data.VersionFileInfo
import app.shard.data.api.CfFile
import app.shard.data.api.CfMod
import app.shard.data.api.CfModsRequest
import app.shard.data.api.CurseForgeApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * CurseForge (Minecraft) via the official API. Needs a user-supplied API key; [hasKey] lets
 * calls fail fast with [MissingApiKeyException] instead of a 403.
 */
class CurseForgeSource(private val api: CurseForgeApi, private val hasKey: () -> Boolean) : ContentSource {

    override val source = Source.CurseForge

    private fun requireKey() {
        if (!hasKey()) throw MissingApiKeyException()
    }

    override suspend fun search(query: String, filters: SearchFilters, offset: Int, limit: Int): SearchPage {
        requireKey()
        val pageSize = limit.coerceIn(1, CurseForgeApi.MAX_PAGE)
        // The API only serves results where index + pageSize <= 10,000.
        if (offset + pageSize > MAX_RESULTS) return SearchPage(emptyList(), MAX_RESULTS)
        val loaderNames = filters.loaders.mapNotNull { CurseForgeApi.LOADER_NAMES[it] }
        val result = api.search(
            classId = filters.type.curseForgeClassId,
            searchFilter = query.trim().ifEmpty { null },
            sortField = filters.sort.curseForgeField ?: SORT_POPULARITY,
            // The single-value modLoaderType only works together with one gameVersion, so loaders
            // always use the list form, e.g. modLoaderTypes=[Fabric,NeoForge].
            modLoaderType = null,
            modLoaderTypes = loaderNames.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(",", "[", "]"),
            gameVersions = filters.gameVersions.takeIf { it.isNotEmpty() }?.let { set ->
                JsonArray(set.sorted().map(::JsonPrimitive)).toString()
            },
            categoryIds = filters.categories.mapNotNull(String::toIntOrNull).take(MAX_CATEGORIES)
                .takeIf { it.isNotEmpty() }?.joinToString(",", "[", "]"),
            index = offset,
            pageSize = pageSize,
        )
        val total = result.pagination.totalCount.coerceAtMost(MAX_RESULTS.toLong()).toInt()
        return SearchPage(result.data.map { it.toPreview() }, total)
    }

    override suspend fun project(idOrSlug: String): ProjectDetail {
        requireKey()
        val id = idOrSlug.toIntOrNull() ?: throw IllegalArgumentException("CurseForge projects are opened by numeric id")
        val mod = api.mod(id).data
        val body = runCatching { api.description(id).data }.getOrDefault(mod.summary)
        return mod.toDetail(body)
    }

    override suspend fun versions(projectId: String): List<ProjectVersion> {
        requireKey()
        val id = projectId.toInt()
        val files = mutableListOf<CfFile>()
        // Up to four pages (200 files); large modpacks can have thousands.
        for (page in 0 until MAX_FILE_PAGES) {
            val result = api.files(id, index = page * CurseForgeApi.MAX_PAGE)
            files += result.data
            val total = result.pagination.totalCount
            if (result.data.size < CurseForgeApi.MAX_PAGE || files.size >= total) break
        }
        return files.filter { it.isAvailable }
            .sortedByDescending { it.fileDate.orEmpty() }
            .map { it.toVersion() }
    }

    override suspend fun changelog(projectId: String, versionId: String): String? {
        requireKey()
        return api.changelog(projectId.toInt(), versionId.toInt()).data
    }

    override suspend fun projects(ids: List<String>): List<ProjectPreview> {
        requireKey()
        val numeric = ids.mapNotNull(String::toIntOrNull)
        if (numeric.isEmpty()) return emptyList()
        return api.mods(CfModsRequest(numeric)).data.map { it.toPreview() }
    }

    override suspend fun creators(detail: ProjectDetail): List<Creator> = detail.authors

    override suspend fun categories(type: ProjectType): List<CategoryOption> {
        requireKey()
        return api.categories(classId = type.curseForgeClassId).data
            .filter { it.isClass != true && it.id != type.curseForgeClassId }
            .map { CategoryOption(id = it.id.toString(), label = it.name, group = "categories") }
            .distinctBy { it.id }
            .sortedBy { it.label }
    }

    private companion object {
        const val MAX_RESULTS = 10_000
        const val MAX_CATEGORIES = 10
        const val MAX_FILE_PAGES = 4
        const val SORT_POPULARITY = 2
    }
}

/** CurseForge loader names as they appear in file game-version lists, mapped to loader keys. */
private val FILE_LOADERS = mapOf(
    "forge" to "forge",
    "fabric" to "fabric",
    "quilt" to "quilt",
    "neoforge" to "neoforge",
    "liteloader" to "liteloader",
)

private val LOADER_BY_ID: Map<Int, String> = CurseForgeApi.LOADER_IDS.entries.associate { (key, id) -> id to key }

private fun Int.toReleaseType(): String = when (this) {
    2 -> "beta"
    3 -> "alpha"
    else -> "release"
}

fun CfMod.toPreview() = ProjectPreview(
    source = Source.CurseForge,
    id = id.toString(),
    slug = slug,
    title = name,
    description = summary,
    iconUrl = logo?.thumbnailUrl ?: logo?.url,
    author = authors.firstOrNull()?.name,
    projectType = ProjectType.fromCurseForgeClass(classId).facet,
    downloads = downloadCount,
    follows = null,
    color = null,
    bannerUrl = screenshots.firstOrNull()?.let { it.thumbnailUrl ?: it.url },
    categories = categories.map { it.name },
    updated = dateReleased ?: dateModified,
)

fun CfMod.toDetail(body: String): ProjectDetail {
    val type = ProjectType.fromCurseForgeClass(classId)
    val banner = screenshots.firstOrNull()
    val webUrl = links?.websiteUrl?.takeIf { it.isNotBlank() }
        ?: "https://www.curseforge.com/minecraft/${type.curseForgePath}/$slug"
    val projectLinks = buildList {
        links?.sourceUrl?.takeIf(String::isNotBlank)?.let { add(ProjectLink(LinkKind.Source, "Source code", it)) }
        links?.issuesUrl?.takeIf(String::isNotBlank)?.let { add(ProjectLink(LinkKind.Issues, "Report issues", it)) }
        links?.wikiUrl?.takeIf(String::isNotBlank)?.let { add(ProjectLink(LinkKind.Wiki, "Wiki", it)) }
    }
    return ProjectDetail(
        source = Source.CurseForge,
        id = id.toString(),
        slug = slug,
        title = name,
        description = summary,
        body = body,
        iconUrl = logo?.thumbnailUrl ?: logo?.url,
        bannerThumbUrl = banner?.let { it.thumbnailUrl ?: it.url },
        bannerUrl = banner?.let { it.url ?: it.thumbnailUrl },
        color = null,
        projectType = type.facet,
        downloads = downloadCount,
        followers = null,
        published = dateCreated,
        updated = dateReleased ?: dateModified,
        licenseName = null,
        licenseUrl = null,
        categories = categories.map { it.name },
        loaders = latestFilesIndexes.mapNotNull { idx -> idx.modLoader?.let(LOADER_BY_ID::get) }.distinct(),
        gameVersions = latestFilesIndexes.map { it.gameVersion }.filter { it.firstOrNull()?.isDigit() == true }.distinct(),
        links = projectLinks,
        gallery = screenshots.mapNotNull { shot ->
            val full = shot.url ?: shot.thumbnailUrl ?: return@mapNotNull null
            GalleryItem(thumbUrl = shot.thumbnailUrl ?: full, fullUrl = full, title = shot.title, description = shot.description)
        },
        clientSide = null,
        serverSide = null,
        webUrl = webUrl,
        authors = authors.map { Creator(name = it.name, role = null, avatarUrl = null, url = it.url) },
        downloadsBlockedReason = if (allowModDistribution == false) {
            "The author only allows downloads on curseforge.com."
        } else {
            null
        },
    )
}

fun CfFile.toVersion() = ProjectVersion(
    id = id.toString(),
    name = displayName.ifBlank { fileName },
    versionNumber = fileName,
    type = releaseType.toReleaseType(),
    datePublished = fileDate,
    downloads = downloadCount,
    loaders = gameVersions.mapNotNull { FILE_LOADERS[it.lowercase()] }.distinct(),
    gameVersions = gameVersions.filter { it.firstOrNull()?.isDigit() == true },
    files = listOf(VersionFileInfo(url = downloadUrl, filename = fileName, size = fileLength, primary = true)),
    dependencies = dependencies.mapNotNull { dep ->
        val type = when (dep.relationType) {
            1 -> DependencyType.Embedded
            2 -> DependencyType.Optional
            3 -> DependencyType.Required
            4 -> DependencyType.Tool
            5 -> DependencyType.Incompatible
            6 -> DependencyType.Include
            else -> return@mapNotNull null
        }
        DependencyRef(dep.modId.toString(), type)
    },
)
