package app.shard.data.api

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/** Read-only subset of the public Modrinth v2 API. No authentication is needed. */
interface ModrinthApi {

    @GET("search")
    suspend fun search(
        @Query("query") query: String?,
        @Query("facets") facets: String?,
        @Query("index") index: String,
        @Query("offset") offset: Int,
        @Query("limit") limit: Int,
    ): SearchResponse

    @GET("project/{id}")
    suspend fun project(@Path("id") idOrSlug: String): Project

    @GET("projects")
    suspend fun projects(@Query("ids") idsJson: String): List<Project>

    @GET("project/{id}/version")
    suspend fun versions(
        @Path("id") idOrSlug: String,
        @Query("include_changelog") includeChangelog: Boolean = false,
    ): List<Version>

    @GET("version/{id}")
    suspend fun version(@Path("id") id: String): Version

    @GET("project/{id}/members")
    suspend fun members(@Path("id") idOrSlug: String): List<TeamMember>

    @GET("tag/category")
    suspend fun categories(): List<CategoryTag>

    @GET("tag/game_version")
    suspend fun gameVersions(): List<GameVersionTag>

    companion object {
        const val BASE_URL = "https://api.modrinth.com/v2/"
        const val SITE_URL = "https://modrinth.com"
    }
}
