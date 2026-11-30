package app.shard.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A project the user saved to their library, stored locally. */
@Immutable
@Serializable
data class SavedProject(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val iconUrl: String? = null,
    val author: String? = null,
    val projectType: String = "mod",
    val downloads: Long = 0,
    val follows: Long = 0,
    val color: Int? = null,
    val bannerUrl: String? = null,
    val savedAt: Long = 0,
) {
    fun toPreview() = ProjectPreview(
        id = id,
        slug = slug,
        title = title,
        description = description,
        iconUrl = iconUrl,
        author = author,
        projectType = projectType,
        downloads = downloads,
        follows = follows,
        color = color,
        bannerUrl = bannerUrl,
    )
}

fun ProjectPreview.toSaved(now: Long = System.currentTimeMillis()) = SavedProject(
    id = id,
    slug = slug,
    title = title,
    description = description,
    iconUrl = iconUrl,
    author = author,
    projectType = projectType,
    downloads = downloads,
    follows = follows,
    color = color,
    bannerUrl = bannerUrl,
    savedAt = now,
)

private val Context.libraryDataStore: DataStore<Preferences> by preferencesDataStore(name = "library")

class LibraryStore(context: Context, private val json: Json) {

    private val store = context.applicationContext.libraryDataStore
    private val key = stringPreferencesKey("saved_projects")
    private val serializer = ListSerializer(SavedProject.serializer())

    /** Saved projects, most recently saved first. */
    val saved: Flow<List<SavedProject>> = store.data
        .map { prefs -> decode(prefs[key]) }
        .distinctUntilChanged()

    fun isSaved(projectId: String): Flow<Boolean> =
        saved.map { list -> list.any { it.id == projectId } }.distinctUntilChanged()

    suspend fun save(project: SavedProject) = update { list ->
        listOf(project) + list.filterNot { it.id == project.id }
    }

    suspend fun remove(projectId: String) = update { list -> list.filterNot { it.id == projectId } }

    /** Toggles membership and returns true when the project is now saved. */
    suspend fun toggle(preview: ProjectPreview): Boolean {
        var nowSaved = false
        update { list ->
            if (list.any { it.id == preview.id }) {
                list.filterNot { it.id == preview.id }
            } else {
                nowSaved = true
                listOf(preview.toSaved()) + list
            }
        }
        return nowSaved
    }

    /** Refreshes stored stats (downloads, icons...) without changing order. */
    suspend fun refreshFrom(previews: Map<String, ProjectPreview>) = update { list ->
        list.map { saved ->
            previews[saved.id]?.toSaved(now = saved.savedAt)?.copy(author = saved.author ?: previews[saved.id]?.author)
                ?: saved
        }
    }

    private suspend fun update(transform: (List<SavedProject>) -> List<SavedProject>) {
        store.edit { prefs -> prefs[key] = json.encodeToString(serializer, transform(decode(prefs[key]))) }
    }

    private fun decode(raw: String?): List<SavedProject> =
        if (raw.isNullOrBlank()) emptyList() else runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
}
