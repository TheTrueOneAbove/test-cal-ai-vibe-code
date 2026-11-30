package app.shard.data.api

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Data models for the public Modrinth v2 API (https://docs.modrinth.com/api/).
// Only the fields the app uses are declared; the JSON parser ignores the rest.

@Serializable
data class SearchResponse(
    val hits: List<SearchHit> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 0,
    @SerialName("total_hits") val totalHits: Int = 0,
)

@Immutable
@Serializable
data class SearchHit(
    @SerialName("project_id") val projectId: String,
    @SerialName("project_type") val projectType: String = "mod",
    val slug: String,
    val author: String = "",
    val title: String,
    val description: String = "",
    val categories: List<String> = emptyList(),
    @SerialName("display_categories") val displayCategories: List<String> = emptyList(),
    val downloads: Long = 0,
    val follows: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
    @SerialName("date_modified") val dateModified: String? = null,
    @SerialName("featured_gallery") val featuredGallery: String? = null,
    val gallery: List<String> = emptyList(),
    val color: Int? = null,
)

@Immutable
@Serializable
data class Project(
    val id: String,
    val slug: String,
    @SerialName("project_type") val projectType: String = "mod",
    val team: String = "",
    val organization: String? = null,
    val title: String,
    val description: String = "",
    val body: String = "",
    val published: String? = null,
    val updated: String? = null,
    val license: License? = null,
    val downloads: Long = 0,
    val followers: Long = 0,
    val categories: List<String> = emptyList(),
    @SerialName("additional_categories") val additionalCategories: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    @SerialName("icon_url") val iconUrl: String? = null,
    @SerialName("issues_url") val issuesUrl: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("wiki_url") val wikiUrl: String? = null,
    @SerialName("discord_url") val discordUrl: String? = null,
    @SerialName("donation_urls") val donationUrls: List<DonationUrl> = emptyList(),
    val gallery: List<GalleryImage> = emptyList(),
    val color: Int? = null,
    @SerialName("client_side") val clientSide: String? = null,
    @SerialName("server_side") val serverSide: String? = null,
)

@Immutable
@Serializable
data class License(val id: String = "", val name: String? = null, val url: String? = null)

@Immutable
@Serializable
data class DonationUrl(val id: String = "", val platform: String = "", val url: String)

@Immutable
@Serializable
data class GalleryImage(
    val url: String,
    @SerialName("raw_url") val rawUrl: String? = null,
    val featured: Boolean = false,
    val title: String? = null,
    val description: String? = null,
    val ordering: Long = 0,
)

@Immutable
@Serializable
data class Version(
    val id: String,
    @SerialName("project_id") val projectId: String,
    val name: String,
    @SerialName("version_number") val versionNumber: String = "",
    val changelog: String? = null,
    @SerialName("date_published") val datePublished: String? = null,
    val downloads: Long = 0,
    @SerialName("version_type") val versionType: String = "release",
    val featured: Boolean = false,
    val loaders: List<String> = emptyList(),
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val files: List<VersionFile> = emptyList(),
    val dependencies: List<Dependency> = emptyList(),
) {
    val primaryFile: VersionFile? get() = files.firstOrNull { it.primary } ?: files.firstOrNull()
}

@Immutable
@Serializable
data class VersionFile(
    val url: String,
    val filename: String,
    val primary: Boolean = false,
    val size: Long = 0,
)

@Immutable
@Serializable
data class Dependency(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("dependency_type") val dependencyType: String = "required",
)

@Immutable
@Serializable
data class TeamMember(
    val role: String = "",
    val user: User,
    val ordering: Long = 0,
)

@Immutable
@Serializable
data class User(
    val id: String,
    val username: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Immutable
@Serializable
data class ModrinthUser(
    val id: String,
    val username: String,
    val name: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Immutable
@Serializable
data class CategoryTag(
    val name: String,
    @SerialName("project_type") val projectType: String,
    val header: String = "categories",
)

@Immutable
@Serializable
data class GameVersionTag(
    val version: String,
    @SerialName("version_type") val versionType: String = "release",
    val major: Boolean = false,
)
