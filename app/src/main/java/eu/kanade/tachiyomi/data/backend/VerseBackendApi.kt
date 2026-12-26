package eu.kanade.tachiyomi.data.backend

import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.ai.VerseAiChatRequest
import tachiyomi.domain.ai.VerseAiChatResponse
import tachiyomi.domain.ai.VerseAiLimitErrorResponse
import tachiyomi.domain.ai.VerseAiSyncPullResponse
import tachiyomi.domain.ai.VerseAiSyncPushRequest
import tachiyomi.domain.ai.VerseAskWorkRequest
import tachiyomi.domain.ai.VerseAskWorkResponse
import tachiyomi.domain.ai.VerseRecapFeedbackRequest
import tachiyomi.domain.ai.VerseRecapLimitErrorResponse
import tachiyomi.domain.ai.VerseRecapRequest
import tachiyomi.domain.ai.VerseRecapResponse
import tachiyomi.domain.ai.VerseTranslateBubble
import tachiyomi.domain.ai.VerseTranslateLimitErrorResponse
import tachiyomi.domain.ai.VerseTranslatePageRequest
import tachiyomi.domain.ai.VerseTranslatePageResponse
import tachiyomi.domain.backend.model.AddListItemRequest
import tachiyomi.domain.backend.model.AnilistStatsResponse
import tachiyomi.domain.backend.model.AvatarResponse
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.CreateListResponse
import tachiyomi.domain.backend.model.GoogleAuthRequest
import tachiyomi.domain.backend.model.GoogleAuthResponse
import tachiyomi.domain.backend.model.LogoutRequest
import tachiyomi.domain.backend.model.MeResponse
import tachiyomi.domain.backend.model.OkResponse
import tachiyomi.domain.backend.model.PublicProfileResponse
import tachiyomi.domain.backend.model.RatingRequest
import tachiyomi.domain.backend.model.RatingResponse
import tachiyomi.domain.backend.model.RefreshRequest
import tachiyomi.domain.backend.model.RegisterDeviceRequest
import tachiyomi.domain.backend.model.SyncPullResponse
import tachiyomi.domain.backend.model.SyncPushRequest
import tachiyomi.domain.backend.model.SyncPushResponse
import tachiyomi.domain.backend.model.UpdateProfileRequest
import tachiyomi.domain.backend.model.UsersResponse
import tachiyomi.domain.backend.model.VerseAuthLogic
import tachiyomi.domain.backend.model.VerseErrorResponse
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseRemoteConfig
import tachiyomi.domain.backend.model.VerseSession
import tachiyomi.domain.backend.model.WorkAggregate
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

sealed interface VerseAiChatResult {
    data class Success(val response: VerseAiChatResponse) : VerseAiChatResult
    data class DailyLimitReached(val resetAtMs: Long) : VerseAiChatResult
    data object Unavailable : VerseAiChatResult
}

sealed interface VerseTranslateResult {
    data class Success(
        val bubbles: List<VerseTranslateBubble>,
        /** Legacy pages-based quota, parsed for back-compat; callers ignore it. */
        val pagesRemaining: Int? = null,
        val pagesUsedToday: Int? = null,
        /** 50 chapters/day per user+device quota, when the backend reports it. */
        val chaptersUsedToday: Int? = null,
        val chaptersRemaining: Int? = null,
        val resetAtMs: Long = 0L,
    ) : VerseTranslateResult

    /**
     * 50 chapters/day per user+device reached; queue pauses until
     * [resetAtMs], reader shows a light notice.
     */
    data class DailyLimitReached(
        val resetAtMs: Long,
        val chaptersUsedToday: Int? = null,
        val chaptersRemaining: Int? = 0,
    ) : VerseTranslateResult

    /** Burst anti-abuse limit; callers back off [retryAfterMs] and retry. */
    data class RateLimited(val retryAfterMs: Long = 0L) : VerseTranslateResult
    data object SignInRequired : VerseTranslateResult

    /** Server explicit gate: isAdult && !adultAllowed. Never retry as-is. */
    data object AdultBlocked : VerseTranslateResult
    data object Unavailable : VerseTranslateResult
}

sealed interface VerseRecapResult {
    data class Success(val response: VerseRecapResponse) : VerseRecapResult

    /** Tier C abstention: not enough spoiler-safe evidence to recap honestly. */
    data object InsufficientEvidence : VerseRecapResult
    data class DailyLimitReached(val resetAtMs: Long) : VerseRecapResult
    data class RateLimited(val retryAfterMs: Long = 0L) : VerseRecapResult
    data object SignInRequired : VerseRecapResult

    /** Server adult gate: isAdult && !adultAllowed. Never retry as-is. */
    data object AdultBlocked : VerseRecapResult

    /** 400 invalid_request: the request itself is wrong; retry is futile. */
    data object InvalidRequest : VerseRecapResult
    data object Unavailable : VerseRecapResult
}

sealed interface VerseAskWorkResult {
    data class Success(val response: VerseAskWorkResponse) : VerseAskWorkResult
    data object InsufficientEvidence : VerseAskWorkResult
    data class DailyLimitReached(val resetAtMs: Long) : VerseAskWorkResult
    data class RateLimited(val retryAfterMs: Long = 0L) : VerseAskWorkResult
    data object SignInRequired : VerseAskWorkResult

    /** Server adult gate: isAdult && !adultAllowed. Never retry as-is. */
    data object AdultBlocked : VerseAskWorkResult

    /** 400 invalid_request: the request itself is wrong; retry is futile. */
    data object InvalidRequest : VerseAskWorkResult
    data object Unavailable : VerseAskWorkResult
}

class VerseBackendException(
    val statusCode: Int,
    val errorCode: String,
) : IOException("Verse backend error $statusCode: $errorCode")

/**
 * HTTP client for the Verse backend. Authenticated calls attach the access
 * token, refresh proactively near expiry, and retry exactly once after a
 * 401-driven refresh (backend contract). All failures surface as
 * [VerseBackendException] or [IOException]; callers decide how to degrade.
 */
class VerseBackendApi(
    private val config: VerseBackendConfig,
    private val tokenStore: VerseTokenStore,
    networkHelper: NetworkHelper,
    private val json: Json,
) {

    private val client = networkHelper.client
    private val refreshMutex = Mutex()

    /**
     * Invoked when the backend definitively rejects the stored
     * refresh token (401/403) and the local session is cleared, so
     * the auth layer can drop its signed-in state instead of
     * leaving a zombie session every call fails under. Wired by
     * VerseAuthManager; transient refresh failures never fire it.
     */
    var onSessionInvalidated: (suspend () -> Unit)? = null

    // region Auth

    suspend fun signInWithGoogle(idToken: String, consentEmail: Boolean, nonce: String? = null): GoogleAuthResponse {
        val response = execute(
            method = "POST",
            path = "/auth/google",
            bodyJson = json.encodeToString(
                GoogleAuthRequest.serializer(),
                GoogleAuthRequest(idToken = idToken, consentEmail = consentEmail, nonce = nonce),
            ),
            authenticated = false,
        )
        return json.decodeFromString<GoogleAuthResponse>(response)
    }

    /**
     * Revokes this device's refresh token server-side. The token sent is
     * always the currently stored one (after any refresh rotation), so the
     * live session is the one revoked. Best-effort: local sign-out proceeds
     * even when the network call fails.
     */
    suspend fun logoutCurrent() {
        runCatching {
            var session = validSession() ?: return
            if (logoutCall(session)) return
            if (refreshSession(force = true, failedAccessToken = session.accessToken)) {
                session = tokenStore.load() ?: return
                logoutCall(session)
            }
        }
    }

    private suspend fun logoutCall(session: StoredVerseSession): Boolean {
        val response = rawCall(
            method = "POST",
            path = "/auth/logout",
            bodyBytes = json.encodeToString(
                LogoutRequest.serializer(),
                LogoutRequest(refreshToken = session.refreshToken),
            ).toByteArray(Charsets.UTF_8),
            contentType = JSON_MEDIA_TYPE,
            accessToken = session.accessToken,
        )
        val success = response.isSuccessful
        response.close()
        return success
    }

    suspend fun deleteAccount() {
        execute(method = "DELETE", path = "/account", bodyJson = null, authenticated = true)
    }

    // endregion

    // region Profile

    suspend fun getMe(): MeResponse {
        return decode(execute("GET", "/me", null, authenticated = true))
    }

    suspend fun updateMe(request: UpdateProfileRequest): MeResponse {
        return decode(
            execute(
                "PUT",
                "/me",
                json.encodeToString(UpdateProfileRequest.serializer(), request),
                authenticated = true,
            ),
        )
    }

    suspend fun uploadAvatar(bytes: ByteArray, contentType: String): AvatarResponse {
        val response = executeRaw(
            method = "PUT",
            path = "/me/avatar",
            bodyBytes = bytes,
            contentType = contentType,
            authenticated = true,
        )
        return json.decodeFromString<AvatarResponse>(response)
    }

    suspend fun getPublicProfile(username: String): PublicProfileResponse {
        return decode(
            execute("GET", "/users/${encode(username)}", null, authenticated = false),
        )
    }

    suspend fun follow(userId: String) {
        execute("POST", "/follows/${encode(userId)}", null, authenticated = true)
    }

    suspend fun unfollow(userId: String) {
        execute("DELETE", "/follows/${encode(userId)}", null, authenticated = true)
    }

    suspend fun getFollowers(userId: String): UsersResponse {
        return decode(execute("GET", "/users/${encode(userId)}/followers", null, authenticated = false))
    }

    suspend fun getFollowing(userId: String): UsersResponse {
        return decode(execute("GET", "/users/${encode(userId)}/following", null, authenticated = false))
    }

    // endregion

    // region Sync

    suspend fun pushLibrary(request: SyncPushRequest): SyncPushResponse {
        return decode(
            execute(
                "PUT",
                "/sync/library",
                json.encodeToString(SyncPushRequest.serializer(), request),
                authenticated = true,
            ),
        )
    }

    suspend fun pullLibrary(since: Long): SyncPullResponse {
        return decode(execute("GET", "/sync/library?since=$since", null, authenticated = true))
    }

    /**
     * Pulls deltas after the server-assigned sequence [sinceSeq]. Unlike
     * the legacy timestamp cursor, seq ordering delivers writes stamped
     * behind this device's timestamp cursor (offline edits pushed late
     * by another device).
     */
    suspend fun pullLibrarySeq(sinceSeq: Long): SyncPullResponse {
        return decode(execute("GET", "/sync/library?sinceSeq=$sinceSeq", null, authenticated = true))
    }

    // endregion

    // region Social

    suspend fun createList(request: CreateListRequest): CreateListResponse {
        return decode(
            execute(
                "POST",
                "/lists",
                json.encodeToString(CreateListRequest.serializer(), request),
                authenticated = true,
            ),
        )
    }

    suspend fun getList(listId: String): VerseListResponse {
        return decode(execute("GET", "/lists/${encode(listId)}", null, authenticated = true))
    }

    suspend fun addListItem(listId: String, request: AddListItemRequest): OkResponse {
        return decode(
            execute(
                "POST",
                "/lists/${encode(listId)}/items",
                json.encodeToString(AddListItemRequest.serializer(), request),
                authenticated = true,
            ),
        )
    }

    suspend fun putRating(request: RatingRequest): RatingResponse {
        return decode(
            execute(
                "PUT",
                "/ratings",
                json.encodeToString(RatingRequest.serializer(), request),
                authenticated = true,
            ),
        )
    }

    suspend fun getAggregate(workKey: String): WorkAggregate {
        return decode(
            execute("GET", "/works/${encode(workKey)}/aggregate", null, authenticated = false),
        )
    }

    suspend fun getAnilistStats(anilistId: Long): AnilistStatsResponse {
        return decode(execute("GET", "/stats/anilist/$anilistId", null, authenticated = false))
    }

    /** Public remote config for update control; no auth required. */
    suspend fun getRemoteConfig(): VerseRemoteConfig {
        return decode(execute("GET", "/config", null, authenticated = false))
    }

    suspend fun registerDevice(fcmToken: String): OkResponse {
        return decode(
            execute(
                "POST",
                "/devices",
                json.encodeToString(
                    RegisterDeviceRequest.serializer(),
                    RegisterDeviceRequest(fcmToken = fcmToken),
                ),
                authenticated = true,
            ),
        )
    }

    // endregion

    // region AI

    private val aiClient by lazy {
        client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun aiChat(request: VerseAiChatRequest): VerseAiChatResult {
        if (!config.isConfigured) return VerseAiChatResult.Unavailable
        val bodyBytes = json.encodeToString(VerseAiChatRequest.serializer(), request)
            .toByteArray(Charsets.UTF_8)
        var retried = false
        while (true) {
            val session = validSession() ?: return VerseAiChatResult.Unavailable
            val httpReq = Request.Builder()
                .url(config.baseUrl + "/ai/chat")
                .header("Accept", JSON_MEDIA_TYPE)
                .header("Authorization", "Bearer ${session.accessToken}")
                .post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
                .build()
            val (status, rawBody) = try {
                aiClient.newCall(httpReq).await().use { response ->
                    response.code to response.body?.string().orEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return VerseAiChatResult.Unavailable
            }
            if (status in 200..299) {
                return try {
                    VerseAiChatResult.Success(json.decodeFromString(rawBody))
                } catch (_: Exception) {
                    VerseAiChatResult.Unavailable
                }
            }
            if (VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (refreshSession(force = true, failedAccessToken = session.accessToken)) continue
            }
            if (status == 429) {
                val parsed = try {
                    json.decodeFromString<VerseAiLimitErrorResponse>(rawBody)
                } catch (_: Exception) {
                    null
                }
                if (parsed?.error == "ai_daily_limit") {
                    return VerseAiChatResult.DailyLimitReached(parsed.resetAt)
                }
            }
            return VerseAiChatResult.Unavailable
        }
    }

    private val translateClient by lazy {
        client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Translates one reader page image server-side (vision model).
     * Mirrors [aiChat] auth/refresh handling; unlike chat, a missing or
     * rejected session surfaces as [VerseTranslateResult.SignInRequired]
     * so the reader can tell the user to sign in.
     */
    suspend fun translatePage(
        request: VerseTranslatePageRequest,
        deviceIdHash: String? = null,
    ): VerseTranslateResult {
        if (!config.isConfigured) return VerseTranslateResult.Unavailable
        val bodyBytes = json.encodeToString(VerseTranslatePageRequest.serializer(), request)
            .toByteArray(Charsets.UTF_8)
        var retried = false
        while (true) {
            val session = validSession() ?: return VerseTranslateResult.SignInRequired
            val httpReq = Request.Builder()
                .url(config.baseUrl + "/ai/translate-page")
                .header("Accept", JSON_MEDIA_TYPE)
                .header("Authorization", "Bearer ${session.accessToken}")
                // Device-bound limiting: SHA-256 hex of ANDROID_ID computed
                // by the caller; the raw device id is never sent.
                .apply {
                    if (!deviceIdHash.isNullOrBlank()) header("X-Verse-Device", deviceIdHash)
                }
                .post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
                .build()
            val (status, rawBody) = try {
                translateClient.newCall(httpReq).await().use { response ->
                    response.code to response.body?.string().orEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return VerseTranslateResult.Unavailable
            }
            if (status in 200..299) {
                return try {
                    val parsed = json.decodeFromString<VerseTranslatePageResponse>(rawBody)
                    if (parsed.ok) {
                        VerseTranslateResult.Success(
                            bubbles = parsed.bubbles,
                            pagesRemaining = parsed.pagesRemaining,
                            pagesUsedToday = parsed.pagesUsedToday,
                            chaptersUsedToday = parsed.chaptersUsedToday,
                            chaptersRemaining = parsed.chaptersRemaining,
                            resetAtMs = parsed.resetAt,
                        )
                    } else {
                        VerseTranslateResult.Unavailable
                    }
                } catch (_: Exception) {
                    VerseTranslateResult.Unavailable
                }
            }
            if (VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (refreshSession(force = true, failedAccessToken = session.accessToken)) continue
            }
            if (status == 403) {
                val parsed = try {
                    json.decodeFromString<VerseTranslateLimitErrorResponse>(rawBody)
                } catch (_: Exception) {
                    null
                }
                if (parsed?.error == "adult_blocked") {
                    return VerseTranslateResult.AdultBlocked
                }
                return VerseTranslateResult.SignInRequired
            }
            if (status == 401) {
                return VerseTranslateResult.SignInRequired
            }
            if (status == 429) {
                val parsed = try {
                    json.decodeFromString<VerseTranslateLimitErrorResponse>(rawBody)
                } catch (_: Exception) {
                    null
                }
                return if (parsed?.error == "translate_daily_limit") {
                    VerseTranslateResult.DailyLimitReached(
                        resetAtMs = parsed.resetAt,
                        chaptersUsedToday = parsed.chaptersUsedToday,
                        chaptersRemaining = parsed.chaptersRemaining ?: 0,
                    )
                } else {
                    VerseTranslateResult.RateLimited(parsed?.retryAfterMs ?: 0L)
                }
            }
            return VerseTranslateResult.Unavailable
        }
    }

    private val recapClient by lazy {
        client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * AI "previously on" recap up to a spoiler boundary. Evidence in
     * [request] is already boundary-filtered client-side; the backend may
     * still abstain with [VerseRecapResult.InsufficientEvidence] rather
     * than invent plot. Mirrors [translatePage] auth/refresh handling.
     */
    suspend fun recap(
        request: VerseRecapRequest,
        deviceIdHash: String? = null,
    ): VerseRecapResult {
        if (!config.isConfigured) return VerseRecapResult.Unavailable
        val bodyBytes = json.encodeToString(VerseRecapRequest.serializer(), request)
            .toByteArray(Charsets.UTF_8)
        val (status, rawBody) = recapRawCall("/ai/recap", bodyBytes, deviceIdHash)
            ?: return VerseRecapResult.SignInRequired
        if (status in 200..299) {
            return try {
                val parsed = json.decodeFromString<VerseRecapResponse>(rawBody)
                when {
                    parsed.ok && parsed.recap != null -> VerseRecapResult.Success(parsed)

                    // Backend abstention is a 200: insufficient_evidence or
                    // spoiler_guard both land on the honest-abstain UI.
                    parsed.ok && parsed.abstained -> VerseRecapResult.InsufficientEvidence

                    else -> VerseRecapResult.Unavailable
                }
            } catch (_: Exception) {
                VerseRecapResult.Unavailable
            }
        }
        return when (val error = recapError(status, rawBody)) {
            RecapCallError.SignIn -> VerseRecapResult.SignInRequired
            RecapCallError.Insufficient -> VerseRecapResult.InsufficientEvidence
            is RecapCallError.DailyLimit -> VerseRecapResult.DailyLimitReached(error.resetAtMs)
            is RecapCallError.RateLimited -> VerseRecapResult.RateLimited(error.retryAfterMs)
            RecapCallError.AdultBlocked -> VerseRecapResult.AdultBlocked
            RecapCallError.Invalid -> VerseRecapResult.InvalidRequest
            RecapCallError.Unavailable -> VerseRecapResult.Unavailable
        }
    }

    /** Spoiler-safe Q&A about a work, bounded exactly like [recap]. */
    suspend fun askWork(
        request: VerseAskWorkRequest,
        deviceIdHash: String? = null,
    ): VerseAskWorkResult {
        if (!config.isConfigured) return VerseAskWorkResult.Unavailable
        val bodyBytes = json.encodeToString(VerseAskWorkRequest.serializer(), request)
            .toByteArray(Charsets.UTF_8)
        val (status, rawBody) = recapRawCall("/ai/ask-work", bodyBytes, deviceIdHash)
            ?: return VerseAskWorkResult.SignInRequired
        if (status in 200..299) {
            return try {
                val parsed = json.decodeFromString<VerseAskWorkResponse>(rawBody)
                when {
                    // Spoiler-guard abstention is a refusal turn, not an
                    // error: Success with spoilerRefusal=true, blank answer.
                    parsed.ok && (parsed.answer.isNotBlank() || parsed.spoilerRefusal) ->
                        VerseAskWorkResult.Success(parsed)

                    parsed.ok && parsed.abstained ->
                        VerseAskWorkResult.InsufficientEvidence

                    else -> VerseAskWorkResult.Unavailable
                }
            } catch (_: Exception) {
                VerseAskWorkResult.Unavailable
            }
        }
        return when (val error = recapError(status, rawBody)) {
            RecapCallError.SignIn -> VerseAskWorkResult.SignInRequired
            RecapCallError.Insufficient -> VerseAskWorkResult.InsufficientEvidence
            is RecapCallError.DailyLimit -> VerseAskWorkResult.DailyLimitReached(error.resetAtMs)
            is RecapCallError.RateLimited -> VerseAskWorkResult.RateLimited(error.retryAfterMs)
            RecapCallError.AdultBlocked -> VerseAskWorkResult.AdultBlocked
            RecapCallError.Invalid -> VerseAskWorkResult.InvalidRequest
            RecapCallError.Unavailable -> VerseAskWorkResult.Unavailable
        }
    }

    /**
     * Best-effort quality feedback against a cached recap. UI kinds map
     * to the backend enum here (wrong -> inaccurate); spoiler passes
     * through. Never surfaces an error to the reader.
     */
    suspend fun recapFeedback(
        cacheKey: String,
        kind: String,
        boundaryChapter: Double,
        lang: String,
    ): Boolean {
        if (!config.isConfigured || cacheKey.isBlank()) return false
        val wireKind = when (kind) {
            "wrong" -> "inaccurate"
            "spoiler", "helpful", "inaccurate", "other" -> kind
            else -> return false
        }
        val bodyBytes = json.encodeToString(
            VerseRecapFeedbackRequest.serializer(),
            VerseRecapFeedbackRequest(
                cacheKey = cacheKey,
                kind = wireKind,
                boundaryChapter = boundaryChapter,
                lang = lang,
            ),
        ).toByteArray(Charsets.UTF_8)
        val (status, _) = recapRawCall("/ai/recap-feedback", bodyBytes) ?: return false
        return status in 200..299
    }

    /**
     * Authenticated POST shared by recap/ask/feedback: attaches the access
     * token, refreshes once after a 401 (same contract as [aiChat]), and
     * returns status + body. Null means no usable session (sign-in needed);
     * transport failures collapse to status -1 so callers map them to
     * Unavailable. Cancellation always propagates.
     */
    private suspend fun recapRawCall(
        path: String,
        bodyBytes: ByteArray,
        deviceIdHash: String? = null,
    ): Pair<Int, String>? {
        var retried = false
        while (true) {
            val session = validSession() ?: return null
            val httpReq = Request.Builder()
                .url(config.baseUrl + path)
                .header("Accept", JSON_MEDIA_TYPE)
                .header("Authorization", "Bearer ${session.accessToken}")
                // Device-bound quota: SHA-256 hex of ANDROID_ID computed
                // by the caller; the raw device id is never sent. The
                // backend buckets recap/ask limits per user AND device.
                .apply {
                    if (!deviceIdHash.isNullOrBlank()) header("X-Verse-Device", deviceIdHash)
                }
                .post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
                .build()
            val (status, rawBody) = try {
                recapClient.newCall(httpReq).await().use { response ->
                    response.code to response.body?.string().orEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return -1 to ""
            }
            if (VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (refreshSession(force = true, failedAccessToken = session.accessToken)) {
                    continue
                }
            }
            return status to rawBody
        }
    }

    private sealed interface RecapCallError {
        data object SignIn : RecapCallError
        data object Insufficient : RecapCallError
        data class DailyLimit(val resetAtMs: Long) : RecapCallError
        data class RateLimited(val retryAfterMs: Long) : RecapCallError
        data object AdultBlocked : RecapCallError
        data object Invalid : RecapCallError
        data object Unavailable : RecapCallError
    }

    /**
     * Maps recap-family HTTP errors. The error CODE wins over the status
     * where they disagree: adult_blocked may arrive as 403 and must not
     * be mistaken for a sign-in problem, and a 400 is a malformed
     * request that retrying verbatim can never fix.
     */
    private fun recapError(status: Int, rawBody: String): RecapCallError {
        val parsed = try {
            json.decodeFromString<VerseRecapLimitErrorResponse>(rawBody)
        } catch (_: Exception) {
            null
        }
        val code = parsed?.error?.takeIf { it.isNotBlank() } ?: parseErrorCode(rawBody)
        return when {
            code == "adult_blocked" -> RecapCallError.AdultBlocked

            code == "insufficient_evidence" -> RecapCallError.Insufficient

            code.endsWith("daily_limit") ->
                RecapCallError.DailyLimit(parsed?.resetAt ?: 0L)

            status == 400 || code == "invalid_request" -> RecapCallError.Invalid

            status == 401 || status == 403 -> RecapCallError.SignIn

            status == 429 -> RecapCallError.RateLimited(parsed?.retryAfterMs ?: 0L)

            // 502 recap_unavailable and everything else stay Unavailable.
            else -> RecapCallError.Unavailable
        }
    }

    /**
     * Pulls the signed-in account's AI chat history snapshot
     * (conversations, memories, deletion tombstones). Throws
     * [VerseBackendException] when signed out or the endpoint is not
     * deployed yet; callers treat sync as best-effort.
     */
    suspend fun pullAiChats(): VerseAiSyncPullResponse {
        return decode(execute("GET", "/sync/ai-chats", null, authenticated = true))
    }

    /** Pushes the local AI chat history snapshot for server-side merge. */
    suspend fun pushAiChats(request: VerseAiSyncPushRequest) {
        execute(
            method = "PUT",
            path = "/sync/ai-chats",
            bodyJson = json.encodeToString(VerseAiSyncPushRequest.serializer(), request),
            authenticated = true,
        )
    }

    // endregion

    private suspend inline fun <reified T> decode(body: String): T {
        return json.decodeFromString(body)
    }

    private suspend fun execute(
        method: String,
        path: String,
        bodyJson: String?,
        authenticated: Boolean,
    ): String {
        return executeRaw(
            method = method,
            path = path,
            bodyBytes = bodyJson?.toByteArray(Charsets.UTF_8),
            contentType = JSON_MEDIA_TYPE,
            authenticated = authenticated,
        )
    }

    private suspend fun executeRaw(
        method: String,
        path: String,
        bodyBytes: ByteArray?,
        contentType: String,
        authenticated: Boolean,
    ): String {
        check(config.isConfigured) { "Verse backend is not configured" }
        var retried = false
        while (true) {
            val session = if (authenticated) validSession() else null
            val response = rawCall(method, path, bodyBytes, contentType, session?.accessToken)
            if (response.isSuccessful) {
                return response.body?.string().orEmpty()
            }
            val status = response.code
            val errorBody = response.body?.string().orEmpty()
            response.close()
            if (authenticated && VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (refreshSession(force = true, failedAccessToken = session?.accessToken)) continue
            }
            throw VerseBackendException(status, parseErrorCode(errorBody))
        }
    }

    /** Returns a session with a non-expired access token, refreshing if needed. */
    private suspend fun validSession(): StoredVerseSession? {
        val session = tokenStore.load() ?: return null
        if (!VerseAuthLogic.shouldRefresh(session.accessExpiresAtMs, System.currentTimeMillis())) {
            return session
        }
        return if (refreshSession()) tokenStore.load() else session
    }

    /**
     * Shared entry for sibling clients (panel comments) so every
     * Verse call rotates the refresh token under this one lock.
     */
    suspend fun refreshSessionShared(
        force: Boolean = false,
        failedAccessToken: String? = null,
    ): Boolean = refreshSession(force, failedAccessToken)

    /**
     * Rotates the refresh token once; concurrent callers share the result.
     * With [force] (after a 401) the token is rotated even when it has not
     * reached its expiry window; if another caller already rotated past
     * [failedAccessToken], the fresh session is reused as-is.
     */
    private suspend fun refreshSession(
        force: Boolean = false,
        failedAccessToken: String? = null,
    ): Boolean {
        var invalidated = false
        val result = refreshMutex.withLock {
            val session = tokenStore.load() ?: return@withLock false
            if (failedAccessToken != null && session.accessToken != failedAccessToken) {
                return@withLock true
            }
            if (!force &&
                !VerseAuthLogic.shouldRefresh(session.accessExpiresAtMs, System.currentTimeMillis())
            ) {
                return@withLock true
            }
            try {
                val body = rawCall(
                    method = "POST",
                    path = "/auth/refresh",
                    bodyBytes = json.encodeToString(
                        RefreshRequest.serializer(),
                        RefreshRequest(refreshToken = session.refreshToken),
                    ).toByteArray(Charsets.UTF_8),
                    contentType = JSON_MEDIA_TYPE,
                    accessToken = null,
                )
                if (!body.isSuccessful) {
                    val status = body.code
                    body.close()
                    // Only a definitive auth rejection (401/403:
                    // refresh token revoked/expired/rotated away)
                    // destroys the local session. A transient
                    // 429/5xx keeps the tokens so the next call
                    // can refresh again instead of forcing a
                    // full Google sign-in after a server hiccup.
                    if (status == 401 || status == 403) {
                        tokenStore.clear()
                        invalidated = true
                    }
                    return@withLock false
                }
                val refreshed = json.decodeFromString<VerseSession>(body.body?.string().orEmpty())
                tokenStore.save(
                    session.copy(
                        accessToken = refreshed.accessToken,
                        refreshToken = refreshed.refreshToken,
                        accessExpiresAtMs = System.currentTimeMillis() + refreshed.expiresIn * 1000,
                    ),
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
        // Outside the mutex: the callback stops sync and clears
        // per-account data, which must not run (or cancel the
        // calling sync) while the refresh lock is held.
        if (invalidated) {
            try {
                onSessionInvalidated?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Cleanup failure must not mask the auth result.
            }
        }
        return result
    }

    private suspend fun rawCall(
        method: String,
        path: String,
        bodyBytes: ByteArray?,
        contentType: String,
        accessToken: String?,
    ): okhttp3.Response {
        val builder = Request.Builder()
            .url(config.baseUrl + path)
            .header("Accept", JSON_MEDIA_TYPE)
        if (accessToken != null) {
            builder.header("Authorization", "Bearer $accessToken")
        }
        val body = bodyBytes?.toRequestBody(contentType.toMediaType())
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
            "POST" -> builder.post(body ?: EMPTY_BODY)
            "PUT" -> builder.put(body ?: EMPTY_BODY)
            else -> builder.method(method, body)
        }
        return client.newCall(builder.build()).await()
    }

    private fun parseErrorCode(body: String): String {
        return try {
            json.decodeFromString<VerseErrorResponse>(body).error
        } catch (_: Exception) {
            "unknown_error"
        }
    }

    private fun encode(segment: String): String {
        return URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
    }

    suspend fun getCuratedSourcesCatalog(): List<CuratedSourceDto>? {
        return try {
            val request = Request.Builder()
                .url(config.baseUrl + "/api/sources/catalog")
                .header("Accept", JSON_MEDIA_TYPE)
                .header("Cache-Control", "no-cache")
                .cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
                .get()
                .build()
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body.string()
                json.decodeFromString<CuratedSourcesCatalogResponse>(body).sources
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val JSON_MEDIA_TYPE = "application/json"
        val EMPTY_BODY = ByteArray(0).toRequestBody(JSON_MEDIA_TYPE.toMediaType())
    }
}

@kotlinx.serialization.Serializable
data class CuratedSourcesCatalogResponse(
    val ok: Boolean = false,
    val count: Int = 0,
    val sources: List<CuratedSourceDto> = emptyList(),
)

@kotlinx.serialization.Serializable
data class CuratedSourceDto(
    val pkg: String,
    val name: String,
    @kotlinx.serialization.SerialName("media_type")
    val mediaType: String,
    @kotlinx.serialization.SerialName("display_lang")
    val displayLang: String,
    val version: String = "",
    val code: Long = 0,
    val apk: String = "",
    val iconUrl: String = "",
    @kotlinx.serialization.SerialName("sort_order")
    val sortOrder: Int = 100,
)
