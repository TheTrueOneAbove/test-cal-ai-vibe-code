package app.shard

import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.SortIndex
import app.shard.data.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFiltersTest {

    @Test
    fun `type only produces a single facet group`() {
        assertEquals("""[["project_type:mod"]]""", SearchFilters().toModrinthFacets())
        assertEquals("""[["project_type:shader"]]""", SearchFilters(type = ProjectType.Shader).toModrinthFacets())
    }

    @Test
    fun `loaders and versions are OR-ed while categories are AND-ed`() {
        val filters = SearchFilters(
            type = ProjectType.Mod,
            loaders = setOf("forge", "fabric"),
            gameVersions = setOf("1.21.1"),
            categories = setOf("optimization", "utility"),
        )
        assertEquals(
            """[["project_type:mod"],["categories:fabric","categories:forge"],["versions:1.21.1"],["categories:optimization"],["categories:utility"]]""",
            filters.toModrinthFacets(),
        )
        assertEquals(5, filters.activeCount)
    }

    @Test
    fun `switching type clears loaders and categories but keeps sort and versions`() {
        val filters = SearchFilters(
            type = ProjectType.Mod,
            sort = SortIndex.Downloads,
            loaders = setOf("fabric"),
            gameVersions = setOf("1.20.1"),
            categories = setOf("magic"),
        )
        val switched = filters.withType(ProjectType.Shader)
        assertEquals(ProjectType.Shader, switched.type)
        assertEquals(SortIndex.Downloads, switched.sort)
        assertEquals(setOf("1.20.1"), switched.gameVersions)
        assertEquals(emptySet<String>(), switched.loaders)
        assertEquals(emptySet<String>(), switched.categories)
        assertEquals(filters, filters.withType(ProjectType.Mod))
    }

    @Test
    fun `switching source keeps compatible loaders and resets the sort when unsupported`() {
        val filters = SearchFilters(
            source = Source.Modrinth,
            type = ProjectType.Shader,
            sort = SortIndex.Follows,
            loaders = setOf("iris"),
            categories = setOf("realistic"),
        )
        val cf = filters.withSource(Source.CurseForge)
        assertEquals(Source.CurseForge, cf.source)
        assertEquals(SortIndex.Popularity, cf.sort) // Followers doesn't exist on CurseForge
        assertEquals(emptySet<String>(), cf.loaders) // CurseForge has no shader loader filter
        assertEquals(emptySet<String>(), cf.categories)
        val mod = SearchFilters(type = ProjectType.Mod, sort = SortIndex.Downloads, loaders = setOf("fabric")).withSource(Source.CurseForge)
        assertEquals(SortIndex.Downloads, mod.sort)
        assertEquals(setOf("fabric"), mod.loaders)
    }

    @Test
    fun `default sort follows the source`() {
        assertEquals(SortIndex.Relevance, SearchFilters().sort)
        assertEquals(SortIndex.Popularity, SearchFilters(source = Source.CurseForge).sort)
    }

    @Test
    fun `api project types map back to enum values`() {
        assertEquals(ProjectType.ResourcePack, ProjectType.fromApi("resourcepack"))
        assertEquals(ProjectType.Mod, ProjectType.fromApi("something-new"))
        assertEquals(ProjectType.Mod, ProjectType.fromApi(null))
        assertEquals(ProjectType.Shader, ProjectType.fromCurseForgeClass(6552))
        assertEquals(ProjectType.Modpack, ProjectType.fromCurseForgeClass(4471))
    }
}
