package app.shard.data.sources

import app.shard.data.CategoryOption
import app.shard.data.Creator
import app.shard.data.ProjectDetail
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.ProjectVersion
import app.shard.data.SearchFilters
import app.shard.data.SearchPage
import app.shard.data.Source

/** One project platform (Modrinth or CurseForge), mapped to the app's shared models. */
interface ContentSource {
    val source: Source

    suspend fun search(query: String, filters: SearchFilters, offset: Int, limit: Int): SearchPage

    suspend fun project(idOrSlug: String): ProjectDetail

    /** Versions (files), newest first. */
    suspend fun versions(projectId: String): List<ProjectVersion>

    suspend fun changelog(projectId: String, versionId: String): String?

    suspend fun projects(ids: List<String>): List<ProjectPreview>

    suspend fun creators(detail: ProjectDetail): List<Creator>

    suspend fun categories(type: ProjectType): List<CategoryOption>
}
