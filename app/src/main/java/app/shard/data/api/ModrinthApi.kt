package app.shard.data.api

import retrofit2.Response
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Subset of the Modrinth v2 API. Browsing needs no authentication; the account endpoints need a
 * personal access token, which [app.shard.AppContainer] attaches when the user has signed in.
 */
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

    /** The signed-in user. [token] is passed explicitly so a token can be checked before it is saved. */
    @GET("user")
    suspend fun currentUser(@Header("Authorization") token: String): ModrinthUser

    @GET("user/{id}/follows")
    suspend fun follows(@Path("id") userId: String): List<Project>

    @POST("project/{id}/follow")
    suspend fun follow(@Path("id") projectId: String): Response<Unit>

    @DELETE("project/{id}/follow")
    suspend fun unfollow(@Path("id") projectId: String): Response<Unit>

    @GET("tag/category")
    suspend fun categories(): List<CategoryTag>

    @GET("tag/game_version")
    suspend fun gameVersions(): List<GameVersionTag>

    companion object {
        const val BASE_URL = "https://api.modrinth.com/v2/"
        const val SITE_URL = "https://modrinth.com"
    }
}
