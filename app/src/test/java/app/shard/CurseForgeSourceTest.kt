package app.shard

import app.shard.data.DependencyType
import app.shard.data.MissingApiKeyException
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.SortIndex
import app.shard.data.Source
import app.shard.data.api.CurseForgeApi
import app.shard.data.api.ShardJson
import app.shard.data.sources.CurseForgeSource
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Fixtures follow the documented CurseForge schemas (docs.curseforge.com/rest-api). */
class CurseForgeSourceTest {

    private val server = MockWebServer()
    private var hasKey = true
    private lateinit var source: CurseForgeSource

    @Before
    fun setUp() {
        server.start()
        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(ShardJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(CurseForgeApi::class.java)
        source = CurseForgeSource(api, hasKey = { hasKey })
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `search sends class, sort, loader, version and category filters`() = runTest {
        server.enqueue(MockResponse(body = SEARCH_JSON))
        val page = source.search(
            query = " jei ",
            filters = SearchFilters(
                source = Source.CurseForge,
                type = ProjectType.Mod,
                sort = SortIndex.Downloads,
                loaders = setOf("neoforge", "fabric"),
                gameVersions = setOf("1.21.1"),
                categories = setOf("423", "not-a-number"),
            ),
            offset = 40,
            limit = 20,
        )
        val url = server.takeRequest().url
        assertEquals("/v1/mods/search", url.encodedPath)
        assertEquals("432", url.queryParameter("gameId"))
        assertEquals("6", url.queryParameter("classId"))
        assertEquals("jei", url.queryParameter("searchFilter"))
        assertEquals("6", url.queryParameter("sortField"))
        assertEquals("desc", url.queryParameter("sortOrder"))
        assertNull(url.queryParameter("modLoaderType"))
        assertEquals("[Fabric,NeoForge]", url.queryParameter("modLoaderTypes"))
        assertEquals("""["1.21.1"]""", url.queryParameter("gameVersions"))
        assertEquals("[423]", url.queryParameter("categoryIds"))
        assertEquals("40", url.queryParameter("index"))
        assertEquals("20", url.queryParameter("pageSize"))

        assertEquals(2, page.total)
        val first = page.items.first()
        assertEquals(Source.CurseForge, first.source)
        assertEquals("238222", first.id)
        assertEquals("Just Enough Items (JEI)", first.title)
        assertEquals("mezz", first.author)
        assertEquals("https://media.forgecdn.net/avatars/thumbnails/29/69/256/256/635838945588716414.jpeg", first.iconUrl)
        assertEquals(listOf("API and Library", "Map and Information"), first.categories)
        assertNull(first.follows)
        assertEquals("mod", first.projectType)
        assertEquals("curseforge:238222", first.key)
    }

    @Test
    fun `search past the 10k window returns nothing instead of an error`() = runTest {
        val page = source.search("", SearchFilters(source = Source.CurseForge), offset = 9_990, limit = 20)
        assertTrue(page.items.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test(expected = MissingApiKeyException::class)
    fun `without a key nothing is requested`() = runTest {
        hasKey = false
        source.search("", SearchFilters(source = Source.CurseForge), offset = 0, limit = 20)
    }

    @Test
    fun `project uses the description endpoint and respects distribution settings`() = runTest {
        server.enqueue(MockResponse(body = """{"data": ${MOD_RESTRICTED}}"""))
        server.enqueue(MockResponse(body = """{"data": "<p>Hello <b>world</b></p>"}"""))
        val detail = source.project("12345")
        assertEquals("/v1/mods/12345", server.takeRequest().url.encodedPath)
        assertEquals("/v1/mods/12345/description", server.takeRequest().url.encodedPath)
        assertEquals("<p>Hello <b>world</b></p>", detail.body)
        assertNotNull(detail.downloadsBlockedReason)
        assertEquals("https://www.curseforge.com/minecraft/modpacks/restricted-pack", detail.webUrl)
        assertEquals("modpack", detail.projectType)
        assertEquals(listOf("forge", "fabric"), detail.loaders)
        assertEquals(listOf("1.20.1"), detail.gameVersions)
        assertEquals("https://media.forgecdn.net/attachments/1/2/full.png", detail.gallery.single().fullUrl)
    }

    @Test
    fun `files map loaders, versions, release types and dependencies`() = runTest {
        server.enqueue(MockResponse(body = FILES_JSON))
        val versions = source.versions("238222")
        assertEquals("/v1/mods/238222/files", server.takeRequest().url.encodedPath)
        // Newest first.
        assertEquals(listOf("4567", "4500"), versions.map { it.id })
        val newest = versions.first()
        assertEquals("beta", newest.type)
        assertEquals(listOf("neoforge"), newest.loaders)
        assertEquals(listOf("1.21.1"), newest.gameVersions)
        assertEquals("jei-1.21.1-neoforge-19.0.0.1.jar", newest.primaryFile?.filename)
        assertEquals(DependencyType.Required, newest.dependencies.single().type)
        // Files whose author disallows third-party downloads come without a URL.
        assertNull(versions.last().primaryFile?.url)
    }

    private companion object {
        val SEARCH_JSON = """
            {"data":[{"id":238222,"gameId":432,"name":"Just Enough Items (JEI)","slug":"jei",
            "links":{"websiteUrl":"https://www.curseforge.com/minecraft/mc-mods/jei","wikiUrl":"","issuesUrl":"https://github.com/mezz/JustEnoughItems/issues","sourceUrl":"https://github.com/mezz/JustEnoughItems"},
            "summary":"View Items and Recipes","status":4,"downloadCount":400000000,"isFeatured":false,"primaryCategoryId":421,
            "categories":[{"id":421,"gameId":432,"name":"API and Library","slug":"library-api","url":"","iconUrl":"","dateModified":"2014-05-23T03:21:44.06Z","isClass":false,"classId":6,"parentCategoryId":6},
                          {"id":423,"gameId":432,"name":"Map and Information","slug":"map-information","url":"","iconUrl":"","dateModified":"2014-05-08T17:42:23.74Z","isClass":false,"classId":6,"parentCategoryId":6}],
            "classId":6,"authors":[{"id":17072262,"name":"mezz","url":"https://www.curseforge.com/members/mezz"}],
            "logo":{"id":29069,"modId":238222,"title":"635838945588716414.jpeg","description":"","thumbnailUrl":"https://media.forgecdn.net/avatars/thumbnails/29/69/256/256/635838945588716414.jpeg","url":"https://media.forgecdn.net/avatars/29/69/635838945588716414.jpeg"},
            "screenshots":[],"mainFileId":4567,"latestFiles":[],"latestFilesIndexes":[{"gameVersion":"1.21.1","fileId":4567,"filename":"jei.jar","releaseType":2,"gameVersionTypeId":77784,"modLoader":6}],
            "latestEarlyAccessFilesIndexes":[],"dateCreated":"2015-11-23T16:29:34.003Z","dateModified":"2026-11-20T10:00:00Z","dateReleased":"2026-11-19T09:00:00Z",
            "allowModDistribution":true,"gamePopularityRank":1,"isAvailable":true,"thumbsUpCount":0,"rating":null},
            {"id":2,"gameId":432,"name":"Second","slug":"second","summary":"","downloadCount":1,"classId":6,"categories":[],"authors":[],"logo":null,"screenshots":[]}],
            "pagination":{"index":40,"pageSize":20,"resultCount":2,"totalCount":2}}
        """.trimIndent()

        val MOD_RESTRICTED = """
            {"id":12345,"gameId":432,"name":"Restricted Pack","slug":"restricted-pack","links":{"websiteUrl":"https://www.curseforge.com/minecraft/modpacks/restricted-pack"},
            "summary":"A pack","downloadCount":10,"classId":4471,"categories":[],"authors":[{"id":1,"name":"someone","url":"https://www.curseforge.com/members/someone"}],
            "logo":null,"screenshots":[{"id":1,"modId":12345,"title":"Shot","description":"A view","thumbnailUrl":"https://media.forgecdn.net/attachments/thumbnails/1/2/thumb.png","url":"https://media.forgecdn.net/attachments/1/2/full.png"}],
            "latestFilesIndexes":[{"gameVersion":"1.20.1","fileId":1,"filename":"a.zip","releaseType":1,"modLoader":1},{"gameVersion":"1.20.1","fileId":2,"filename":"b.zip","releaseType":1,"modLoader":4}],
            "dateCreated":"2024-01-01T00:00:00Z","dateModified":"2026-01-01T00:00:00Z","dateReleased":"2026-01-01T00:00:00Z","allowModDistribution":false}
        """.trimIndent()

        val FILES_JSON = """
            {"data":[
             {"id":4500,"gameId":432,"modId":238222,"isAvailable":true,"displayName":"jei-1.20.1-forge-15.0.0.1.jar","fileName":"jei-1.20.1-forge-15.0.0.1.jar",
              "releaseType":1,"fileStatus":4,"hashes":[{"value":"abc","algo":1}],"fileDate":"2025-05-01T00:00:00Z","fileLength":1200000,"downloadCount":5000,
              "downloadUrl":null,"gameVersions":["Forge","1.20.1","Client","Java 17"],"sortableGameVersions":[],"dependencies":[],"fileFingerprint":1,"modules":[]},
             {"id":4567,"gameId":432,"modId":238222,"isAvailable":true,"displayName":"jei-1.21.1-neoforge-19.0.0.1.jar","fileName":"jei-1.21.1-neoforge-19.0.0.1.jar",
              "releaseType":2,"fileStatus":4,"hashes":[],"fileDate":"2026-11-19T09:00:00Z","fileLength":1300000,"downloadCount":900,
              "downloadUrl":"https://edge.forgecdn.net/files/4567/jei.jar","gameVersions":["1.21.1","NeoForge"],"sortableGameVersions":[],
              "dependencies":[{"modId":306612,"relationType":3}],"fileFingerprint":2,"modules":[]}],
             "pagination":{"index":0,"pageSize":50,"resultCount":2,"totalCount":2}}
        """.trimIndent()
    }
}
