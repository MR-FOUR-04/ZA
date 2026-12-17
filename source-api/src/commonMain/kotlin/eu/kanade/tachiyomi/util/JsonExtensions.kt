package eu.kanade.tachiyomi.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * App provided default [Json] instance. Configured as
 * ```
 * Json {
 *     ignoreUnknownKeys = true
 *     explicitNulls = false
 * }
 * ```
 *
 * @since extensions-lib 16
 */
val defaultJson: Json by lazy { Injekt.get<Json>() }

@PublishedApi
internal val emptyJsonObject = JsonObject(emptyMap())

/**
 * An empty [JsonObject], used as the default [eu.kanade.tachiyomi.source.model.SManga.memo].
 *
 * Defined locally because `source-api` only depends on `core:common`
 * (which carries the app's copy of this extension) from `androidMain`.
 */
val JsonObject.Companion.EMPTY: JsonObject
    inline get() = emptyJsonObject
