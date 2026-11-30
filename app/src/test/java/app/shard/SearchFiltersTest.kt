package app.shard

import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.SortIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFiltersTest {

    @Test
    fun `type only produces a single facet group`() {
        assertEquals("""[["project_type:mod"]]""", SearchFilters().toFacets())
        assertEquals("""[["project_type:shader"]]""", SearchFilters(type = ProjectType.Shader).toFacets())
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
            filters.toFacets(),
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
    fun `api project types map back to enum values`() {
        assertEquals(ProjectType.ResourcePack, ProjectType.fromApi("resourcepack"))
        assertEquals(ProjectType.Mod, ProjectType.fromApi("something-new"))
        assertEquals(ProjectType.Mod, ProjectType.fromApi(null))
    }
}
