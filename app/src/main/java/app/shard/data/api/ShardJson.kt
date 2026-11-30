package app.shard.data.api

import kotlinx.serialization.json.Json

/** JSON settings shared by the API client and local storage; tolerant of API additions. */
val ShardJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}
