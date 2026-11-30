package app.shard.data

import androidx.compose.runtime.Immutable
import app.shard.data.api.CurseForgeApi
import app.shard.data.api.ModrinthApi
import app.shard.data.sources.toDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import retrofit2.HttpException

/** A Modrinth account, signed in with a personal access token. */
@Immutable
@Serializable
data class ModrinthAccount(
    val token: String,
    val userId: String,
    val username: String,
    val displayName: String? = null,
    val avatarUrl: String? = null,
)

/**
 * Modrinth has no OAuth flow a client app can use without a server-side secret, so "signing in"
 * uses a personal access token. CurseForge has no user sign-in for third-party apps at all; its
 * API is unlocked with an API key from the CurseForge for Studios console.
 */
class AccountManager(
    private val secrets: SecretStore,
    private val modrinthApi: ModrinthApi,
    private val curseForgeApi: CurseForgeApi,
    private val json: Json,
    private val scope: CoroutineScope,
) {
    val modrinth: StateFlow<ModrinthAccount?> = secrets.observe(KEY_MODRINTH)
        .map { raw -> raw?.let { runCatching { json.decodeFromString(ModrinthAccount.serializer(), it) }.getOrNull() } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val curseForgeKey: StateFlow<String?> = secrets.observe(KEY_CURSEFORGE)
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Modrinth project ids the signed-in user follows. */
    private val _following = MutableStateFlow<List<ProjectPreview>?>(null)
    val following: StateFlow<List<ProjectPreview>?> = _following.asStateFlow()

    private val _followingError = MutableStateFlow<String?>(null)
    val followingError: StateFlow<String?> = _followingError.asStateFlow()

    init {
        scope.launch {
            modrinth.distinctUntilChangedBy { it?.userId }.collect { account ->
                _following.value = null
                _followingError.value = null
                if (account != null) refreshFollowing()
            }
        }
    }

    /** Checks the token with Modrinth, then stores it. */
    suspend fun signInModrinth(rawToken: String): Result<ModrinthAccount> = attempt {
        val token = rawToken.trim()
        require(token.isNotEmpty()) { "Paste a personal access token first." }
        val user = try {
            modrinthApi.currentUser(token)
        } catch (e: HttpException) {
            if (e.code() == 401) throw IllegalArgumentException("Modrinth rejected that token. Check it was copied completely and includes the USER_READ scope.")
            throw e
        }
        val account = ModrinthAccount(token, user.id, user.username, user.name, user.avatarUrl)
        secrets.put(KEY_MODRINTH, json.encodeToString(ModrinthAccount.serializer(), account))
        account
    }

    suspend fun signOutModrinth() = secrets.put(KEY_MODRINTH, null)

    /** Checks the key with CurseForge, then stores it. */
    suspend fun connectCurseForge(rawKey: String): Result<Unit> = attempt {
        val key = rawKey.trim()
        require(key.isNotEmpty()) { "Paste an API key first." }
        try {
            curseForgeApi.game(apiKey = key)
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 403) throw IllegalArgumentException("CurseForge rejected that API key.")
            throw e
        }
        secrets.put(KEY_CURSEFORGE, key)
    }

    suspend fun disconnectCurseForge() = secrets.put(KEY_CURSEFORGE, null)

    suspend fun refreshFollowing(): Result<List<ProjectPreview>> {
        val account = modrinth.value ?: return Result.failure(IllegalStateException("Not signed in"))
        return attempt {
            try {
                modrinthApi.follows(account.userId).map { it.toDetail().toPreview(author = null) }
            } catch (e: HttpException) {
                if (e.code() == 401) throw IllegalStateException("Your token needs the USER_READ scope to list followed projects.")
                throw e
            }
        }.onSuccess {
            _following.value = it
            _followingError.value = null
        }.onFailure { _followingError.value = it.message }
    }

    fun isFollowing(projectId: String): Boolean = _following.value?.any { it.id == projectId } == true

    /** Follows or unfollows a Modrinth project for the signed-in user. */
    suspend fun setFollowing(project: ProjectPreview, follow: Boolean): Result<Unit> = attempt {
        check(modrinth.value != null) { "Sign in to Modrinth first." }
        val response = if (follow) modrinthApi.follow(project.id) else modrinthApi.unfollow(project.id)
        if (!response.isSuccessful) {
            if (response.code() == 401) throw IllegalStateException("Your token needs the USER_WRITE scope to follow projects.")
            throw HttpException(response)
        }
        _following.update { list ->
            val current = list.orEmpty().filterNot { it.id == project.id }
            if (follow) listOf(project) + current else current
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val KEY_MODRINTH = "modrinth_account"
        const val KEY_CURSEFORGE = "curseforge_key"
    }
}
