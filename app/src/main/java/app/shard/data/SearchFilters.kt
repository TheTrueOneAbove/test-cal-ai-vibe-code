package app.shard.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** Where projects come from. */
enum class Source(val id: String, val label: String) {
    Modrinth("modrinth", "Modrinth"),
    CurseForge("curseforge", "CurseForge");

    val sorts: List<SortIndex>
        get() = when (this) {
            Modrinth -> listOf(SortIndex.Relevance, SortIndex.Downloads, SortIndex.Follows, SortIndex.Newest, SortIndex.Updated)
            CurseForge -> listOf(SortIndex.Popularity, SortIndex.Downloads, SortIndex.Newest, SortIndex.Updated)
        }

    val defaultSort: SortIndex get() = sorts.first()

    companion object {
        fun fromId(id: String?): Source = entries.firstOrNull { it.id == id } ?: Modrinth
    }
}

enum class ProjectType(
    val facet: String,
    val label: String,
    val singular: String,
    /** Modrinth project type whose category tags apply (data packs and plugins reuse mod categories). */
    val categoryType: String,
    private val modrinthLoaders: List<String>,
    /** CurseForge "class" (section) id for Minecraft. */
    val curseForgeClassId: Int,
    private val curseForgeLoaders: List<String>,
    /** URL path segment of this section on curseforge.com. */
    val curseForgePath: String,
) {
    Mod("mod", "Mods", "Mod", "mod", listOf("fabric", "neoforge", "forge", "quilt"), 6, listOf("fabric", "neoforge", "forge", "quilt"), "mc-mods"),
    Modpack("modpack", "Modpacks", "Modpack", "modpack", listOf("fabric", "neoforge", "forge", "quilt"), 4471, listOf("fabric", "neoforge", "forge", "quilt"), "modpacks"),
    ResourcePack("resourcepack", "Resource Packs", "Resource Pack", "resourcepack", emptyList(), 12, emptyList(), "texture-packs"),
    Shader("shader", "Shaders", "Shader", "shader", listOf("iris", "optifine", "canvas", "vanilla"), 6552, emptyList(), "shaders"),
    DataPack("datapack", "Data Packs", "Data Pack", "mod", emptyList(), 6945, emptyList(), "data-packs"),
    Plugin(
        "plugin", "Plugins", "Plugin", "mod",
        listOf("paper", "purpur", "spigot", "bukkit", "folia", "velocity", "bungeecord", "waterfall", "sponge"),
        5, emptyList(), "bukkit-plugins",
    );

    /** Modrinth path segment for this type on modrinth.com. */
    val sitePath: String get() = facet

    fun loadersFor(source: Source): List<String> = when (source) {
        Source.Modrinth -> modrinthLoaders
        Source.CurseForge -> curseForgeLoaders
    }

    companion object {
        fun fromApi(value: String?): ProjectType = entries.firstOrNull { it.facet == value } ?: Mod
        fun fromCurseForgeClass(classId: Int?): ProjectType = entries.firstOrNull { it.curseForgeClassId == classId } ?: Mod
    }
}

enum class SortIndex(val label: String, val modrinthIndex: String?, val curseForgeField: Int?) {
    Relevance("Relevance", "relevance", null),
    Popularity("Popular", null, 2),
    Downloads("Downloads", "downloads", 6),
    Follows("Followers", "follows", null),
    Newest("Newest", "newest", 11),
    Updated("Updated", "updated", 3),
}

@Immutable
data class SearchFilters(
    val source: Source = Source.Modrinth,
    val type: ProjectType = ProjectType.Mod,
    val sort: SortIndex = source.defaultSort,
    val loaders: Set<String> = emptySet(),
    val gameVersions: Set<String> = emptySet(),
    /** Modrinth: category names. CurseForge: category ids. */
    val categories: Set<String> = emptySet(),
) {
    /** Number of narrowing filters applied, excluding source, type and sort. */
    val activeCount: Int get() = loaders.size + gameVersions.size + categories.size

    /**
     * Modrinth facets: the outer array is AND, each inner array is OR.
     * Loaders and game versions are OR-ed, while every category must match (as on modrinth.com).
     */
    fun toModrinthFacets(): String {
        val groups = buildList {
            add(listOf("project_type:${type.facet}"))
            if (loaders.isNotEmpty()) add(loaders.sorted().map { "categories:$it" })
            if (gameVersions.isNotEmpty()) add(gameVersions.sorted().map { "versions:$it" })
            categories.sorted().forEach { add(listOf("categories:$it")) }
        }
        return JsonArray(groups.map { group -> JsonArray(group.map(::JsonPrimitive)) }).toString()
    }

    /** Switching type resets filters that may not exist for the new type. */
    fun withType(newType: ProjectType): SearchFilters =
        if (newType == type) this else copy(type = newType, loaders = emptySet(), categories = emptySet())

    /** Switching source keeps compatible choices and drops source-specific ones. */
    fun withSource(newSource: Source): SearchFilters =
        if (newSource == source) this else copy(
            source = newSource,
            sort = if (sort in newSource.sorts) sort else newSource.defaultSort,
            loaders = loaders.intersect(type.loadersFor(newSource).toSet()),
            categories = emptySet(),
        )
}
