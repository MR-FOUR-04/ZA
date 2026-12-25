package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.provider.Settings
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.backend.model.VerseAuthLogic
import tachiyomi.domain.panel.PanelCommentCreateRequest
import tachiyomi.domain.panel.PanelCommentEditRequest
import tachiyomi.domain.panel.PanelCommentResponse
import tachiyomi.domain.panel.PanelCommentsResponse
import tachiyomi.domain.panel.PanelErrorResponse
import tachiyomi.domain.panel.PanelIdentity
import tachiyomi.domain.panel.PanelLikeResponse
import tachiyomi.domain.panel.PanelReactionRequest
import tachiyomi.domain.panel.PanelReactionResponse
import tachiyomi.domain.panel.PanelReportRequest
import tachiyomi.domain.panel.PanelSummaryResponse
import java.io.IOException
import java.net.URLEncoder

/** Typed panel failure; [errorCode] is the backend `error` field. */
class VersePanelException(
    val statusCode: Int,
    val errorCode: String,
    val retryAfterMs: Long = 0L,
    /** Epoch ms when a comment ban lifts (403 `comment_banned`). */
    val bannedUntilMs: Long = 0L,
) : IOException("Verse panel error $statusCode: $errorCode") {
    val isBanned: Boolean get() = statusCode == 403 && errorCode == "comment_banned"
    val isDuplicate: Boolean get() = statusCode == 409
    val isRateLimited: Boolean get() = statusCode == 429
    val isSignInRequired: Boolean get() = statusCode == 401
    val isAdultBlocked: Boolean get() = errorCode == "adult_blocked"
}

/** Client-side list scope; the backend always serves the chapter. */
enum class PanelCommentScope { PAGE, CHAPTER }
enum class PanelCommentSort { TOP, NEW, OLD }

/**
 * HTTP client for panel comments/reactions (the /panels endpoints).
 *
 * Deliberately separate from [VerseBackendApi] (owned by another work
 * stream this batch) but mirrors its contract exactly: bearer access
 * token, proactive refresh near expiry, exactly one refresh + retry
 * after a 401, and the `X-Verse-Device` header carrying the SHA-256
 * hex of ANDROID_ID (never the raw id) so comment/reaction limits can
 * bind to the device as well as the account.
 *
 * Unlike [VerseBackendApi] a definitively rejected refresh does not
 * clear the stored session here: that class owns the
 * session-invalidated callback into the auth layer, and clearing
 * tokens behind its back would leave a zombie signed-in UI. Panel
 * calls simply fail as sign-in-required until the main API next
 * settles the session.
 */
class VersePanelApi(
    context: Context,
    private val config: VerseBackendConfig,
    private val tokenStore: VerseTokenStore,
    networkHelper: NetworkHelper,
    private val json: Json,
    private val backendApi: VerseBackendApi,
) {

    private val client = networkHelper.client

    private val deviceIdHash: String = PanelIdentity.sha256Hex(
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            .orEmpty(),
    )

    val isConfigured: Boolean get() = config.isConfigured

    /**
     * Chapter comment counts + reaction tallies. With [page] given,
     * reactions/myReaction are scoped to that page's panel; byPage
     * always covers the whole chapter (reader badge + page dots).
     */
    suspend fun summary(
        workKey: String,
        chapter: Double,
        page: Int? = null,
        isAdult: Boolean = true,
        adultAllowed: Boolean = false,
    ): PanelSummaryResponse {
        val path = "/panels/summary" + query(
            "workKey" to workKey,
            "chapter" to PanelIdentity.formatChapterNumber(chapter),
            "page" to page?.let { PanelIdentity.clampPageIndex(it).toString() },
            "isAdult" to isAdult.toString(),
            "adultAllowed" to adultAllowed.toString(),
        )
        return decode(execute("GET", path, null))
    }

    /**
     * One cursor page (30) of the chapter's flat comment list.
     * Chapter scope is server-enforced; page scoping is a client
     * filter on `pageIndex`. [currentPage] drives the spoiler
     * shield (later-page and spoiler-flagged bodies withheld);
     * [revealId] unshields exactly one comment. Note the shielded
     * comment must fall inside the fetched cursor page to come
     * back revealed.
     */
    suspend fun comments(
        workKey: String,
        chapter: Double,
        currentPage: Int,
        sort: PanelCommentSort,
        cursor: String? = null,
        revealId: String? = null,
        isAdult: Boolean = true,
        adultAllowed: Boolean = false,
    ): PanelCommentsResponse {
        val path = "/panels/comments" + query(
            "workKey" to workKey,
            "chapter" to PanelIdentity.formatChapterNumber(chapter),
            "page" to PanelIdentity.clampPageIndex(currentPage).toString(),
            "isAdult" to isAdult.toString(),
            "adultAllowed" to adultAllowed.toString(),
            "sort" to when (sort) {
                PanelCommentSort.TOP -> "top"
                PanelCommentSort.NEW -> "new"
                PanelCommentSort.OLD -> "old"
            },
            "cursor" to cursor,
            "reveal" to revealId,
        )
        return decode(execute("GET", path, null))
    }

    suspend fun postComment(request: PanelCommentCreateRequest): PanelCommentResponse =
        decode(
            execute(
                "POST",
                "/panels/comments",
                json.encodeToString(
                    PanelCommentCreateRequest.serializer(),
                    request.copy(page = PanelIdentity.clampPageIndex(request.page)),
                ),
            ),
        )

    suspend fun editComment(id: String, request: PanelCommentEditRequest): PanelCommentResponse =
        decode(
            execute(
                "PATCH",
                "/panels/comments/${encode(id)}",
                json.encodeToString(PanelCommentEditRequest.serializer(), request),
            ),
        )

    suspend fun deleteComment(id: String) {
        execute("DELETE", "/panels/comments/${encode(id)}", null)
    }

    suspend fun likeComment(id: String): PanelLikeResponse =
        decode(execute("POST", "/panels/comments/${encode(id)}/like", null))

    /**
     * Sets my reaction, or clears it when the same code is sent
     * again (server toggle; null is rejected). Response carries
     * the panel's fresh tallies and my resulting reaction.
     */
    suspend fun react(request: PanelReactionRequest): PanelReactionResponse =
        decode(
            execute(
                "POST",
                "/panels/reactions",
                json.encodeToString(
                    PanelReactionRequest.serializer(),
                    request.copy(page = PanelIdentity.clampPageIndex(request.page)),
                ),
            ),
        )

    suspend fun reportComment(id: String, reason: String) {
        execute(
            "POST",
            "/reports",
            json.encodeToString(
                PanelReportRequest.serializer(),
                PanelReportRequest(targetType = "comment", targetId = id, reason = reason),
            ),
        )
    }

    /**
     * Reports a party chat message through the same /reports API.
     * [targetId] is the server message id when the payload carries
     * one, else "<code>:<seq>" which identifies the message
     * uniquely inside its room.
     */
    suspend fun reportPartyMessage(targetId: String, reason: String) {
        execute(
            "POST",
            "/reports",
            json.encodeToString(
                PanelReportRequest.serializer(),
                PanelReportRequest(
                    targetType = "party_message",
                    targetId = targetId,
                    reason = reason,
                ),
            ),
        )
    }

    /**
     * Backend block (POST /blocks/:userId): blocked users' comments
     * and reactions are excluded server-side in both directions.
     * The controller also keeps a local set for instant filtering
     * of already-fetched lists and offline use.
     */
    suspend fun blockUser(userId: String) {
        execute("POST", "/blocks/${encode(userId)}", null)
    }

    suspend fun unblockUser(userId: String) {
        execute("DELETE", "/blocks/${encode(userId)}", null)
    }

    private suspend inline fun <reified T> decode(body: String): T =
        json.decodeFromString(body)

    private suspend fun execute(method: String, path: String, bodyJson: String?): String {
        if (!config.isConfigured) throw VersePanelException(0, "not_configured")
        var retried = false
        while (true) {
            val session = validSession()
                ?: throw VersePanelException(401, "sign_in_required")
            val response = rawCall(method, path, bodyJson, session.accessToken)
            if (response.isSuccessful) {
                return response.body?.string().orEmpty()
            }
            val status = response.code
            val errorBody = response.body?.string().orEmpty()
            response.close()
            if (VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (refreshSession(force = true, failedAccessToken = session.accessToken)) {
                    continue
                }
            }
            val parsed = try {
                json.decodeFromString<PanelErrorResponse>(errorBody)
            } catch (_: Exception) {
                null
            }
            throw VersePanelException(
                statusCode = status,
                errorCode = parsed?.error?.takeIf { it.isNotBlank() } ?: "unknown_error",
                retryAfterMs = parsed?.retryAfterMs ?: 0L,
                bannedUntilMs = parsed?.until ?: 0L,
            )
        }
    }

    private suspend fun validSession(): StoredVerseSession? {
        val session = tokenStore.load() ?: return null
        if (!VerseAuthLogic.shouldRefresh(session.accessExpiresAtMs, System.currentTimeMillis())) {
            return session
        }
        return if (refreshSession()) tokenStore.load() else session
    }

    /** Shared rotation: one lock for panel + main API (see class doc). */
    private suspend fun refreshSession(
        force: Boolean = false,
        failedAccessToken: String? = null,
    ): Boolean = backendApi.refreshSessionShared(force, failedAccessToken)

    private suspend fun rawCall(
        method: String,
        path: String,
        bodyJson: String?,
        accessToken: String?,
    ): okhttp3.Response {
        val builder = Request.Builder()
            .url(config.baseUrl + path)
            .header("Accept", JSON_MEDIA_TYPE)
            .header("X-Verse-Device", deviceIdHash)
        if (accessToken != null) {
            builder.header("Authorization", "Bearer $accessToken")
        }
        val body = bodyJson?.toByteArray(Charsets.UTF_8)
            ?.toRequestBody(JSON_MEDIA_TYPE.toMediaType())
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
            "POST" -> builder.post(body ?: EMPTY_BODY)
            "PATCH" -> builder.patch(body ?: EMPTY_BODY)
            else -> builder.method(method, body)
        }
        return client.newCall(builder.build()).await()
    }

    private fun query(vararg params: Pair<String, String?>): String {
        val parts = params
            .filter { !it.second.isNullOrBlank() }
            .map { "${it.first}=${encode(it.second!!)}" }
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    private fun encode(segment: String): String =
        URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    private companion object {
        const val JSON_MEDIA_TYPE = "application/json"
        val EMPTY_BODY = ByteArray(0).toRequestBody(JSON_MEDIA_TYPE.toMediaType())
    }
}
