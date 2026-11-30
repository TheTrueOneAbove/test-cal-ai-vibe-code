package app.shard.data

import androidx.compose.runtime.Immutable

// Source-agnostic models the UI works with. Each ContentSource maps its API into these.

/**
 * Summary of a project, known from a search result, the library or a related-projects lookup,
 * so detail screens can render instantly before the full project loads.
 */
@Immutable
data class ProjectPreview(
    val source: Source = Source.Modrinth,
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val iconUrl: String?,
    val author: String?,
    /** [ProjectType.facet] value. */
    val projectType: String,
    val downloads: Long,
    /** Followers (Modrinth). CurseForge has no follower count. */
    val follows: Long?,
    val color: Int?,
    val bannerUrl: String?,
    /** Display-ready category names. */
    val categories: List<String> = emptyList(),
    val updated: String? = null,
) {
    /** Unique across sources. */
    val key: String get() = "${source.id}:$id"
}

enum class LinkKind { Website, Source, Issues, Wiki, Discord, Donate }

@Immutable
data class ProjectLink(val kind: LinkKind, val label: String, val url: String)

@Immutable
data class GalleryItem(
    /** Small image for lists and placeholders. */
    val thumbUrl: String,
    /** Full-resolution image. */
    val fullUrl: String,
    val title: String?,
    val description: String?,
)

@Immutable
data class Creator(val name: String, val role: String?, val avatarUrl: String?, val url: String?)

@Immutable
data class ProjectDetail(
    val source: Source,
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    /** Markdown and/or HTML. */
    val body: String,
    val iconUrl: String?,
    val bannerThumbUrl: String?,
    val bannerUrl: String?,
    val color: Int?,
    val projectType: String,
    val downloads: Long,
    val followers: Long?,
    val published: String?,
    val updated: String?,
    val licenseName: String?,
    val licenseUrl: String?,
    /** Display-ready category names. */
    val categories: List<String>,
    /** Loader keys (e.g. "fabric"). */
    val loaders: List<String>,
    val gameVersions: List<String>,
    val links: List<ProjectLink>,
    val gallery: List<GalleryItem>,
    val clientSide: String?,
    val serverSide: String?,
    val webUrl: String,
    val authors: List<Creator>,
    /** When set, the author disallows downloads outside the website; files open in the browser instead. */
    val downloadsBlockedReason: String? = null,
) {
    val key: String get() = "${source.id}:$id"

    fun toPreview(author: String?) = ProjectPreview(
        source = source,
        id = id,
        slug = slug,
        title = title,
        description = description,
        iconUrl = iconUrl,
        author = author ?: authors.firstOrNull()?.name,
        projectType = projectType,
        downloads = downloads,
        follows = followers,
        color = color,
        bannerUrl = bannerThumbUrl,
        categories = categories,
        updated = updated,
    )
}

enum class DependencyType(val label: String) {
    Required("Required"),
    Optional("Optional"),
    Embedded("Embedded"),
    Incompatible("Incompatible"),
    Tool("Tool"),
    Include("Included"),
}

@Immutable
data class DependencyRef(val projectId: String, val type: DependencyType)

@Immutable
data class VersionFileInfo(
    /** Null when the file can't be downloaded outside the website. */
    val url: String?,
    val filename: String,
    val size: Long,
    val primary: Boolean,
)

@Immutable
data class ProjectVersion(
    val id: String,
    val name: String,
    val versionNumber: String,
    /** "release", "beta" or "alpha". */
    val type: String,
    val datePublished: String?,
    val downloads: Long,
    val loaders: List<String>,
    val gameVersions: List<String>,
    val files: List<VersionFileInfo>,
    val dependencies: List<DependencyRef>,
    val changelog: String? = null,
) {
    val primaryFile: VersionFileInfo? get() = files.firstOrNull { it.primary } ?: files.firstOrNull()
}

@Immutable
data class SearchPage(val items: List<ProjectPreview>, val total: Int)

@Immutable
data class CategoryOption(val id: String, val label: String, val group: String)

/** Thrown when CurseForge is used without an API key. */
class MissingApiKeyException : IllegalStateException("A CurseForge API key is required.")
