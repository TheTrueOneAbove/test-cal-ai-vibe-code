package app.shard

import app.shard.data.DependencyType
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.api.ModrinthApi
import app.shard.data.api.Project
import app.shard.data.api.SearchResponse
import app.shard.data.api.ShardJson
import app.shard.data.api.Version
import app.shard.data.sources.ModrinthSource
import app.shard.data.sources.toDetail
import app.shard.data.sources.toVersion
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Parses trimmed-down real API payloads (including fields the app ignores and explicit nulls). */
class ApiParsingTest {

    private val server = MockWebServer()
    private lateinit var source: ModrinthSource

    @Before
    fun setUp() {
        server.start()
        val api = Retrofit.Builder()
            .baseUrl(server.url("/v2/"))
            .addConverterFactory(ShardJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ModrinthApi::class.java)
        source = ModrinthSource(api)
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `search request sends facets and index and parses hits`() = runTest {
        server.enqueue(MockResponse(body = SEARCH_JSON))
        val result = source.search(
            query = "  sodium ",
            filters = SearchFilters(type = ProjectType.Mod, loaders = setOf("fabric")),
            offset = 20,
            limit = 20,
        )
        val request = server.takeRequest()
        val url = request.url
        assertEquals("/v2/search", url.encodedPath)
        assertEquals("sodium", url.queryParameter("query"))
        assertEquals("relevance", url.queryParameter("index"))
        assertEquals("20", url.queryParameter("offset"))
        assertEquals("""[["project_type:mod"],["categories:fabric"]]""", url.queryParameter("facets"))

        assertEquals(171070, result.total)
        val hit = result.items.single()
        assertEquals("fabric-api", hit.slug)
        assertEquals(listOf("Fabric", "Library"), hit.categories)
        assertNull(hit.bannerUrl)
        assertEquals(15435287, hit.color)
        assertEquals(25000L, hit.follows)
    }

    @Test
    fun `blank query is omitted`() = runTest {
        server.enqueue(MockResponse(body = """{"hits":[],"offset":0,"limit":20,"total_hits":0}"""))
        source.search("   ", SearchFilters(), offset = 0, limit = 20)
        assertNull(server.takeRequest().url.queryParameter("query"))
    }

    @Test
    fun `project with nulls and unknown fields maps to the shared model`() {
        val project = ShardJson.decodeFromString(Project.serializer(), PROJECT_JSON)
        assertEquals("sodium", project.slug)
        assertNull(project.wikiUrl)
        val detail = project.toDetail()
        assertEquals(258588659L, detail.downloads)
        assertEquals("GNU Lesser General Public License v3.0 only", detail.licenseName)
        // The featured image is the banner, and its full-size URL is used for the hero.
        assertEquals("https://cdn.modrinth.com/data/AANobbMI/images/b.webp", detail.bannerThumbUrl)
        assertEquals("https://modrinth.com/mod/sodium", detail.webUrl)
        assertEquals(listOf("Source code", "Report issues", "Discord"), detail.links.map { it.label })
    }

    @Test
    fun `version without changelog maps to the shared model`() {
        val version = ShardJson.decodeFromString(Version.serializer(), VERSION_JSON).toVersion()
        assertNull(version.changelog)
        assertEquals("beta", version.type)
        assertEquals("sodium-neoforge-0.8.14-beta.3+mc1.21.1.jar", version.primaryFile?.filename)
        val dependency = version.dependencies.single()
        assertEquals("P7dR8mSH", dependency.projectId)
        assertEquals(DependencyType.Required, dependency.type)
    }

    @Test
    fun `search response tolerates missing optional fields`() {
        val response = ShardJson.decodeFromString(
            SearchResponse.serializer(),
            """{"hits":[{"project_id":"x","slug":"x","title":"X","icon_url":null,"color":null}],"total_hits":1}""",
        )
        assertEquals(1, response.hits.size)
        assertEquals(0L, response.hits.first().downloads)
    }

    private companion object {
        val SEARCH_JSON = """
            {"hits":[{"project_id":"P7dR8mSH","project_type":"mod","all_project_types":["mod"],"slug":"fabric-api",
            "author":"modmuss50","author_id":"JZA4dW8o","organization":null,"title":"Fabric API",
            "description":"Lightweight and modular API.","categories":["fabric","library"],
            "display_categories":["fabric","library"],"versions":["1.21.1"],"downloads":154000000,"follows":25000,
            "icon_url":"https://cdn.modrinth.com/data/P7dR8mSH/icon.png","date_created":"2019-04-24T00:00:00Z",
            "date_modified":"2026-11-28T00:00:00Z","latest_version":"1.21.1","license":"Apache-2.0",
            "client_side":"optional","server_side":"optional","gallery":[],"featured_gallery":null,"color":15435287}],
            "offset":20,"limit":20,"total_hits":171070}
        """.trimIndent()

        val PROJECT_JSON = """
            {"client_side":"required","server_side":"unsupported","game_versions":["1.21.1"],"id":"AANobbMI",
            "slug":"sodium","project_type":"mod","team":"4reLOAKe","organization":"LjcZDkRW","title":"Sodium",
            "description":"A rendering engine replacement.","body":"**Hi**","body_url":null,
            "published":"2021-01-03T00:53:34.185936Z","updated":"2026-11-28T21:19:38.555140Z","status":"approved",
            "moderator_message":null,"license":{"id":"LGPL-3.0-only","name":"GNU Lesser General Public License v3.0 only","url":null},
            "downloads":258588659,"followers":43215,"categories":["optimization"],"additional_categories":[],
            "loaders":["fabric","neoforge"],"versions":["a"],"icon_url":"https://cdn.modrinth.com/data/AANobbMI/icon.webp",
            "issues_url":"https://github.com/CaffeineMC/sodium/issues","source_url":"https://github.com/CaffeineMC/sodium",
            "wiki_url":null,"discord_url":"https://caffeinemc.net/discord","donation_urls":[],
            "gallery":[{"url":"https://cdn.modrinth.com/data/AANobbMI/images/a.webp","featured":false,"title":"A","description":null,"created":"2023-06-25T21:35:39Z","ordering":1},
                       {"url":"https://cdn.modrinth.com/data/AANobbMI/images/b.webp","featured":true,"title":"B","description":null,"created":"2023-06-25T21:35:39Z","ordering":2}],
            "color":8703084,"thread_id":"AANobbMI","monetization_status":"monetized"}
        """.trimIndent()

        val VERSION_JSON = """
            {"game_versions":["1.21.1"],"loaders":["neoforge"],"id":"sDssEy9Z","project_id":"AANobbMI",
            "author_id":"TEZXhE2U","featured":false,"name":"Sodium 0.8.14-beta.3 for NeoForge 1.21.1",
            "version_number":"mc1.21.1-0.8.14-beta.3-neoforge","changelog_url":null,
            "date_published":"2026-11-28T21:19:38.555140Z","downloads":15684,"version_type":"beta","status":"listed",
            "requested_status":null,"files":[{"id":"EedGqvyO","hashes":{"sha1":"cce5"},
            "url":"https://cdn.modrinth.com/data/AANobbMI/versions/sDssEy9Z/sodium-neoforge-0.8.14-beta.3%2Bmc1.21.1.jar",
            "filename":"sodium-neoforge-0.8.14-beta.3+mc1.21.1.jar","primary":true,"size":1298413,"file_type":null}],
            "dependencies":[{"version_id":null,"project_id":"P7dR8mSH","file_name":null,"dependency_type":"required"}]}
        """.trimIndent()
    }
}
