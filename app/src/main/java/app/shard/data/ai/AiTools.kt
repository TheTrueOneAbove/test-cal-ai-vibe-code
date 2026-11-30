package app.shard.data.ai

import app.shard.data.ContentRepository
import app.shard.data.MissingApiKeyException
import app.shard.data.ProjectPreview
import app.shard.data.ProjectType
import app.shard.data.SearchFilters
import app.shard.data.SortIndex
import app.shard.data.Source
import app.shard.util.Format
import app.shard.util.MarkdownCleaner
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import retrofit2.HttpException

/** A tool the model can call, described with a JSON Schema for its input. */
data class AiToolSpec(
    val name: String,
    val description: String,
    val properties: JsonObject,
    val required: List<String>,
) {
    val inputSchema: JsonObject
        get() = buildJsonObject {
            put("type", "object")
            put("properties", properties)
            putJsonArray("required") { required.forEach { add(it) } }
        }
}

/** What a tool call produced: text for the model, plus a label and cards for the chat UI. */
data class ToolOutcome(
    val content: String,
    val isError: Boolean,
    val label: String,
    val projects: List<ProjectPreview> = emptyList(),
)

/** Runs a tool call by name. */
fun interface ToolExecutor {
    suspend fun execute(name: String, argumentsJson: String?): ToolOutcome
}

/** Tools that let the assistant look up real projects instead of guessing. */
class AiToolbox(
    private val repository: ContentRepository,
    private val curseForgeConnected: () -> Boolean,
    private val json: Json,
) : ToolExecutor {
    val specs: List<AiToolSpec> = listOf(
        AiToolSpec(
            name = SEARCH,
            description = "Search Minecraft projects (mods, modpacks, resource packs, shaders, data packs, plugins) on Modrinth or CurseForge. " +
                "Returns titles, ids, authors, short descriptions, download counts and categories. Use short keyword queries.",
            properties = buildJsonObject {
                putJsonObject("query") { put("type", "string"); put("description", "Keywords, e.g. \"performance\" or \"minimap\". May be empty to browse.") }
                putJsonObject("project_type") { put("type", "string"); putJsonArray("enum") { ProjectType.entries.forEach { add(it.facet) } }; put("description", "Defaults to mod.") }
                putJsonObject("source") { put("type", "string"); putJsonArray("enum") { Source.entries.forEach { add(it.id) } }; put("description", "Defaults to modrinth.") }
                putJsonObject("loader") { put("type", "string"); put("description", "Optional loader filter, e.g. fabric, neoforge, forge, quilt, iris, optifine, paper.") }
                putJsonObject("game_version") { put("type", "string"); put("description", "Optional Minecraft version, e.g. 1.21.1.") }
                putJsonObject("sort") { put("type", "string"); putJsonArray("enum") { listOf("relevance", "downloads", "newest", "updated").forEach { add(it) } } }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", MAX_RESULTS); put("description", "Number of results, default 6.") }
            },
            required = listOf("query"),
        ),
        AiToolSpec(
            name = GET_PROJECT,
            description = "Get details about one project: description, supported loaders and Minecraft versions, categories, links, and an excerpt of its full description.",
            properties = buildJsonObject {
                putJsonObject("source") { put("type", "string"); putJsonArray("enum") { Source.entries.forEach { add(it.id) } } }
                putJsonObject("id") { put("type", "string"); put("description", "Project id (or slug on Modrinth) from search results.") }
            },
            required = listOf("source", "id"),
        ),
        AiToolSpec(
            name = GET_VERSIONS,
            description = "List a project's newest versions (files), optionally filtered by loader and Minecraft version. Use it to check compatibility.",
            properties = buildJsonObject {
                putJsonObject("source") { put("type", "string"); putJsonArray("enum") { Source.entries.forEach { add(it.id) } } }
                putJsonObject("id") { put("type", "string"); put("description", "Project id from search results.") }
                putJsonObject("loader") { put("type", "string") }
                putJsonObject("game_version") { put("type", "string") }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", MAX_VERSIONS) }
            },
            required = listOf("source", "id"),
        ),
    )

    /** Runs a tool. [argumentsJson] is the raw input the model produced (may be invalid). */
    override suspend fun execute(name: String, argumentsJson: String?): ToolOutcome {
        val args = argumentsJson?.let { raw ->
            runCatching { json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject }.getOrNull()
        } ?: return error("The tool input was not valid JSON. Call the tool again with a JSON object.", "Tool input was malformed")
        return try {
            when (name) {
                SEARCH -> search(args)
                GET_PROJECT -> getProject(args)
                GET_VERSIONS -> getVersions(args)
                else -> error("Unknown tool \"$name\".", "Unknown tool")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MissingApiKeyException) {
            error(
                "CurseForge isn't connected in Shard. Tell the user they can add a CurseForge API key in Settings → Accounts, and use Modrinth meanwhile.",
                "CurseForge isn't connected",
            )
        } catch (e: HttpException) {
            error(if (e.code() == 404) "Not found." else "The request failed with HTTP ${e.code()}.", "Lookup failed")
        } catch (e: IllegalArgumentException) {
            error(e.message ?: "Invalid input.", "Tool input was invalid")
        } catch (e: Exception) {
            error("The lookup failed: ${e.message ?: e::class.simpleName}.", "Lookup failed")
        }
    }

    private suspend fun search(args: JsonObject): ToolOutcome {
        val query = args.string("query") ?: throw IllegalArgumentException("\"query\" is required.")
        val source = parseSource(args.string("source"))
        val type = args.string("project_type")?.let { value ->
            ProjectType.entries.firstOrNull { it.facet == value } ?: throw IllegalArgumentException("Unknown project_type \"$value\".")
        } ?: ProjectType.Mod
        val sort = when (args.string("sort")) {
            "downloads" -> SortIndex.Downloads
            "newest" -> SortIndex.Newest
            "updated" -> SortIndex.Updated
            else -> source.defaultSort
        }
        val loader = args.string("loader")?.lowercase()?.takeIf { it in type.loadersFor(source) }
        val gameVersion = args.string("game_version")
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, MAX_RESULTS) ?: DEFAULT_RESULTS
        val filters = SearchFilters(
            source = source,
            type = type,
            sort = if (sort in source.sorts) sort else source.defaultSort,
            loaders = setOfNotNull(loader),
            gameVersions = setOfNotNull(gameVersion),
        )
        val page = repository.search(query, filters, offset = 0, limit = limit)
        val results = page.items.take(limit)
        results.forEach(repository::rememberPreview)
        val content = buildJsonObject {
            put("source", source.id)
            put("total_matches", page.total)
            putJsonArray("results") {
                results.forEach { p ->
                    add(buildJsonObject {
                        put("id", p.id)
                        put("slug", p.slug)
                        put("title", p.title)
                        put("author", p.author)
                        put("type", p.projectType)
                        put("description", p.description)
                        put("downloads", p.downloads)
                        p.follows?.let { put("followers", it) }
                        putJsonArray("categories") { p.categories.forEach { add(it) } }
                        p.updated?.let { put("updated", it) }
                    })
                }
            }
        }
        val where = if (query.isBlank()) source.label else "${source.label} for “$query”"
        return ToolOutcome(content.toString(), isError = false, label = "Searched $where", projects = results)
    }

    private suspend fun getProject(args: JsonObject): ToolOutcome {
        val source = parseSource(args.string("source"))
        val id = args.string("id") ?: throw IllegalArgumentException("\"id\" is required.")
        val detail = repository.project(source, id)
        val body = MarkdownCleaner.clean(detail.body)
        val excerpt = if (body.length > BODY_LIMIT) body.take(BODY_LIMIT) + "\n[description truncated]" else body
        val content = buildJsonObject {
            put("source", source.id)
            put("id", detail.id)
            put("slug", detail.slug)
            put("title", detail.title)
            put("type", detail.projectType)
            put("summary", detail.description)
            put("downloads", detail.downloads)
            detail.followers?.let { put("followers", it) }
            putJsonArray("categories") { detail.categories.forEach { add(it) } }
            putJsonArray("loaders") { detail.loaders.forEach { add(it) } }
            put("minecraft_versions", Format.gameVersionRange(detail.gameVersions))
            detail.updated?.let { put("updated", it) }
            detail.licenseName?.let { put("license", it) }
            detail.clientSide?.let { put("client_side", it) }
            detail.serverSide?.let { put("server_side", it) }
            detail.downloadsBlockedReason?.let { put("downloads_note", it) }
            put("web_url", detail.webUrl)
            put("description", excerpt)
        }
        val preview = detail.toPreview(author = null)
        repository.rememberPreview(preview)
        return ToolOutcome(content.toString(), isError = false, label = "Read about ${detail.title}", projects = listOf(preview))
    }

    private suspend fun getVersions(args: JsonObject): ToolOutcome {
        val source = parseSource(args.string("source"))
        val id = args.string("id") ?: throw IllegalArgumentException("\"id\" is required.")
        val loader = args.string("loader")?.lowercase()
        val gameVersion = args.string("game_version")
        val limit = (args["limit"] as? JsonPrimitive)?.intOrNull?.coerceIn(1, MAX_VERSIONS) ?: DEFAULT_VERSIONS
        val detail = repository.project(source, id)
        val all = repository.versions(source, detail.id)
        val matching = all.filter { v ->
            (loader == null || loader in v.loaders) && (gameVersion == null || gameVersion in v.gameVersions)
        }
        val content = buildJsonObject {
            put("project", detail.title)
            put("total_versions", all.size)
            put("matching_versions", matching.size)
            putJsonArray("versions") {
                matching.take(limit).forEach { v ->
                    add(buildJsonObject {
                        put("name", v.name)
                        put("version_number", v.versionNumber)
                        put("type", v.type)
                        putJsonArray("loaders") { v.loaders.forEach { add(it) } }
                        put("minecraft_versions", Format.gameVersionRange(v.gameVersions))
                        v.datePublished?.let { put("published", it) }
                        put("downloads", v.downloads)
                    })
                }
            }
        }
        return ToolOutcome(content.toString(), isError = false, label = "Checked versions of ${detail.title}")
    }

    private fun parseSource(value: String?): Source {
        val source = when (value) {
            null, "" -> Source.Modrinth
            else -> Source.entries.firstOrNull { it.id == value } ?: throw IllegalArgumentException("Unknown source \"$value\".")
        }
        if (source == Source.CurseForge && !curseForgeConnected()) throw MissingApiKeyException()
        return source
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()

    private fun error(forModel: String, label: String) = ToolOutcome(forModel, isError = true, label = label)

    companion object {
        const val SEARCH = "search_projects"
        const val GET_PROJECT = "get_project"
        const val GET_VERSIONS = "get_versions"
        private const val MAX_RESULTS = 10
        private const val DEFAULT_RESULTS = 6
        private const val MAX_VERSIONS = 25
        private const val DEFAULT_VERSIONS = 10
        private const val BODY_LIMIT = 6_000
    }
}

/** Converts a kotlinx JSON tree into plain Kotlin values (Map/List/String/Number/Boolean/null). */
fun JsonElement.toPlain(): Any? = when (this) {
    is JsonObject -> entries.associate { (k, v) -> k to v.toPlain() }
    is kotlinx.serialization.json.JsonArray -> map { it.toPlain() }
    is JsonPrimitive -> when {
        isString -> content
        content == "null" -> null
        content == "true" -> true
        content == "false" -> false
        else -> content.toLongOrNull() ?: content.toDoubleOrNull() ?: content
    }
}

/** Converts plain Kotlin/Java values (as produced by Jackson) back into a kotlinx JSON tree. */
fun plainToJson(value: Any?): JsonElement = when (value) {
    null -> kotlinx.serialization.json.JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to plainToJson(v) })
    is Iterable<*> -> kotlinx.serialization.json.JsonArray(value.map(::plainToJson))
    is Array<*> -> kotlinx.serialization.json.JsonArray(value.map(::plainToJson))
    else -> JsonPrimitive(value.toString())
}
