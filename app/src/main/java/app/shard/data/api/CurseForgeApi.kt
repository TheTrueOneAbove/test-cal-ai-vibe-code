package app.shard.data.api

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Subset of the CurseForge for Studios REST API (https://docs.curseforge.com/rest-api/).
 * Every request needs an `x-api-key` header, added by an interceptor from the user's saved key.
 */
interface CurseForgeApi {

    @GET("v1/mods/search")
    suspend fun search(
        @Query("gameId") gameId: Int = MINECRAFT,
        @Query("classId") classId: Int,
        @Query("searchFilter") searchFilter: String?,
        @Query("sortField") sortField: Int,
        @Query("sortOrder") sortOrder: String = "desc",
        @Query("modLoaderType") modLoaderType: Int?,
        @Query("modLoaderTypes") modLoaderTypes: String?,
        @Query("gameVersions") gameVersions: String?,
        @Query("categoryIds") categoryIds: String?,
        @Query("index") index: Int,
        @Query("pageSize") pageSize: Int,
    ): CfPage<CfMod>

    @GET("v1/mods/{modId}")
    suspend fun mod(@Path("modId") modId: Int): CfData<CfMod>

    @POST("v1/mods")
    suspend fun mods(@Body body: CfModsRequest): CfData<List<CfMod>>

    /** HTML description. */
    @GET("v1/mods/{modId}/description")
    suspend fun description(@Path("modId") modId: Int): CfData<String>

    @GET("v1/mods/{modId}/files")
    suspend fun files(
        @Path("modId") modId: Int,
        @Query("index") index: Int,
        @Query("pageSize") pageSize: Int = 50,
    ): CfPage<CfFile>

    /** HTML changelog. */
    @GET("v1/mods/{modId}/files/{fileId}/changelog")
    suspend fun changelog(@Path("modId") modId: Int, @Path("fileId") fileId: Int): CfData<String>

    @GET("v1/categories")
    suspend fun categories(
        @Query("gameId") gameId: Int = MINECRAFT,
        @Query("classId") classId: Int,
    ): CfData<List<CfCategory>>

    /** Cheap authenticated call used to check a candidate API key before it is saved. */
    @GET("v1/games/{gameId}")
    suspend fun game(@Header("x-api-key") apiKey: String, @Path("gameId") gameId: Int = MINECRAFT): CfData<CfGame>

    companion object {
        const val BASE_URL = "https://api.curseforge.com/"
        const val MINECRAFT = 432
        const val MAX_PAGE = 50

        /** CurseForge ModLoaderType values. */
        val LOADER_IDS = mapOf("forge" to 1, "liteloader" to 3, "fabric" to 4, "quilt" to 5, "neoforge" to 6)

        /** Names the search endpoint accepts in `modLoaderTypes=[...]`. */
        val LOADER_NAMES = mapOf("forge" to "Forge", "fabric" to "Fabric", "quilt" to "Quilt", "neoforge" to "NeoForge")
    }
}

@Serializable
data class CfData<T>(val data: T)

@Serializable
data class CfPage<T>(val data: List<T> = emptyList(), val pagination: CfPagination = CfPagination())

@Serializable
data class CfPagination(
    val index: Int = 0,
    val pageSize: Int = 0,
    val resultCount: Int = 0,
    val totalCount: Long = 0,
)

@Serializable
data class CfModsRequest(val modIds: List<Int>)

@Serializable
data class CfGame(val id: Int = 0, val name: String = "")

@Immutable
@Serializable
data class CfMod(
    val id: Int,
    val gameId: Int = 0,
    val name: String,
    val slug: String = "",
    val links: CfLinks? = null,
    val summary: String = "",
    val downloadCount: Long = 0,
    val classId: Int? = null,
    val categories: List<CfCategory> = emptyList(),
    val authors: List<CfAuthor> = emptyList(),
    val logo: CfAsset? = null,
    val screenshots: List<CfAsset> = emptyList(),
    val latestFilesIndexes: List<CfFileIndex> = emptyList(),
    val dateCreated: String? = null,
    val dateModified: String? = null,
    val dateReleased: String? = null,
    val allowModDistribution: Boolean? = null,
    val thumbsUpCount: Long = 0,
)

@Immutable
@Serializable
data class CfLinks(
    val websiteUrl: String? = null,
    val wikiUrl: String? = null,
    val issuesUrl: String? = null,
    val sourceUrl: String? = null,
)

@Immutable
@Serializable
data class CfCategory(
    val id: Int,
    val name: String,
    val slug: String = "",
    val classId: Int? = null,
    val parentCategoryId: Int? = null,
    val isClass: Boolean? = null,
)

@Immutable
@Serializable
data class CfAuthor(val id: Int = 0, val name: String, val url: String? = null)

@Immutable
@Serializable
data class CfAsset(
    val id: Int = 0,
    val title: String? = null,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val url: String? = null,
)

@Immutable
@Serializable
data class CfFileIndex(
    val gameVersion: String = "",
    val fileId: Int = 0,
    val filename: String = "",
    val releaseType: Int = 1,
    val modLoader: Int? = null,
)

@Immutable
@Serializable
data class CfFile(
    val id: Int,
    val modId: Int = 0,
    val isAvailable: Boolean = true,
    val displayName: String = "",
    val fileName: String = "",
    val releaseType: Int = 1,
    val fileDate: String? = null,
    val fileLength: Long = 0,
    val downloadCount: Long = 0,
    val downloadUrl: String? = null,
    val gameVersions: List<String> = emptyList(),
    val dependencies: List<CfDependency> = emptyList(),
)

@Immutable
@Serializable
data class CfDependency(val modId: Int, val relationType: Int)
