package app.shard.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

enum class ProjectType(
    val facet: String,
    val label: String,
    val singular: String,
    /** Project type whose category tags apply (data packs and plugins reuse mod categories). */
    val categoryType: String,
    val loaders: List<String>,
) {
    Mod("mod", "Mods", "Mod", "mod", listOf("fabric", "neoforge", "forge", "quilt")),
    Modpack("modpack", "Modpacks", "Modpack", "modpack", listOf("fabric", "neoforge", "forge", "quilt")),
    ResourcePack("resourcepack", "Resource Packs", "Resource Pack", "resourcepack", emptyList()),
    Shader("shader", "Shaders", "Shader", "shader", listOf("iris", "optifine", "canvas", "vanilla")),
    DataPack("datapack", "Data Packs", "Data Pack", "mod", emptyList()),
    Plugin(
        "plugin", "Plugins", "Plugin", "mod",
        listOf("paper", "purpur", "spigot", "bukkit", "folia", "velocity", "bungeecord", "waterfall", "sponge"),
    );

    /** Path segment used on modrinth.com for this type. */
    val sitePath: String get() = facet

    companion object {
        fun fromApi(value: String?): ProjectType =
            entries.firstOrNull { it.facet == value } ?: Mod
    }
}

enum class SortIndex(val apiValue: String, val label: String) {
    Relevance("relevance", "Relevance"),
    Downloads("downloads", "Downloads"),
    Follows("follows", "Followers"),
    Newest("newest", "Newest"),
    Updated("updated", "Recently updated"),
}

@Immutable
data class SearchFilters(
    val type: ProjectType = ProjectType.Mod,
    val sort: SortIndex = SortIndex.Relevance,
    val loaders: Set<String> = emptySet(),
    val gameVersions: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
) {
    /** Number of narrowing filters applied, excluding the project type and the sort order. */
    val activeCount: Int get() = loaders.size + gameVersions.size + categories.size

    /**
     * Modrinth facets: the outer array is AND, each inner array is OR.
     * Loaders and game versions are OR-ed, while every category must match (as on modrinth.com).
     */
    fun toFacets(): String {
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
}
