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
import tachiyomi.domain.panel.PanelIdentity
import tachiyomi.domain.party.PartyChatRequest
import tachiyomi.domain.party.PartyChatResponse
import tachiyomi.domain.party.PartyCreateRequest
import tachiyomi.domain.party.PartyErrorResponse
import tachiyomi.domain.party.PartyJoinRequest
import tachiyomi.domain.party.PartyKickRequest
import tachiyomi.domain.party.PartyOkResponse
import tachiyomi.domain.party.PartyPreviewResponse
import tachiyomi.domain.party.PartyReactRequest
import tachiyomi.domain.party.PartyRoomResponse
import tachiyomi.domain.party.PartySettingsRequest
import tachiyomi.domain.party.PartySimpleRequest
import tachiyomi.domain.party.PartyStateResponse
import tachiyomi.domain.party.PartySyncRequest
import java.io.IOException
import java.net.URLEncoder

/** Typed party failure; [errorCode] is the backend `error` field. */
class VersePartyException(
    val statusCode: Int,
    val errorCode: String,
    val retryAfterMs: Long = 0L,
    /** Host chapter/episode on a spoiler-ack refusal (409). */
    val hostChapter: Double? = null,
) : IOException("Verse party error $statusCode: $errorCode") {
    val isSignInRequired: Boolean get() = statusCode == 401
    val isAdultBlocked: Boolean get() = errorCode == "adult_blocked"
    val isSpoilerAckRequired: Boolean
        get() = errorCode == "party_spoiler_ack_required" ||
            errorCode == "spoiler_ack_required"
    val isKicked: Boolean get() = errorCode == "party_kicked"
    val isKickedLocal: Boolean get() = errorCode == "party_kicked_local"
    val isEnded: Boolean get() = statusCode == 410
    val isFull: Boolean get() = errorCode == "party_full"
    val isNotFound: Boolean get() = statusCode == 404 || errorCode == "party_not_found"
    val isRateLimited: Boolean get() = statusCode == 429
    val isChatBanned: Boolean get() = errorCode == "comment_banned"
    val isChatDuplicate: Boolean get() = errorCode == "party_chat_duplicate"
    val isChatDailyLimit: Boolean get() = errorCode == "party_chat_daily_limit"

    /** Poll-terminal: retrying can never succeed as-is. */
    val isTerminal: Boolean
        get() = isSignInRequired || isNotFound || isEnded || isKicked ||
            isAdultBlocked || statusCode == 403
}

/**
 * HTTP client for party rooms (/party endpoints). Mirrors
 * [VersePanelApi]'s contract: bearer token, proactive refresh,
 * one refresh + retry after 401, X-Verse-Device hash header.
 * Transport is short polling against D1; the API shape (state seq
 * + event/message cursors) is what a Durable Object WebSocket
 * transport would carry, so the client contract survives that swap.
 */
class VersePartyApi(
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

    suspend fun create(request: PartyCreateRequest): PartyRoomResponse = decode(
        execute(
            "POST",
            "/party/create",
            json.encodeToString(PartyCreateRequest.serializer(), request),
        ),
    )

    suspend fun preview(code: String, adultAllowed: Boolean): PartyPreviewResponse = decode(
        execute("GET", "/party/${encode(code)}/preview?adultAllowed=$adultAllowed", null),
    )

    suspend fun join(code: String, request: PartyJoinRequest): PartyStateResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/join",
            json.encodeToString(PartyJoinRequest.serializer(), request),
        ),
    )

    suspend fun state(
        code: String,
        adultAllowed: Boolean,
        sinceEvent: Long,
        sinceMessage: Long,
    ): PartyStateResponse = decode(
        execute(
            "GET",
            "/party/${encode(code)}/state?adultAllowed=$adultAllowed" +
                "&sinceEvent=$sinceEvent&sinceMessage=$sinceMessage",
            null,
        ),
    )

    suspend fun sync(code: String, request: PartySyncRequest): PartyRoomResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/sync",
            json.encodeToString(PartySyncRequest.serializer(), request),
        ),
    )

    suspend fun settings(code: String, request: PartySettingsRequest): PartyRoomResponse =
        decode(
            execute(
                "POST",
                "/party/${encode(code)}/settings",
                json.encodeToString(PartySettingsRequest.serializer(), request),
            ),
        )

    suspend fun chat(code: String, request: PartyChatRequest): PartyChatResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/chat",
            json.encodeToString(PartyChatRequest.serializer(), request),
        ),
    )

    suspend fun react(code: String, request: PartyReactRequest): PartyOkResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/react",
            json.encodeToString(PartyReactRequest.serializer(), request),
        ),
    )

    suspend fun kick(code: String, request: PartyKickRequest): PartyOkResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/kick",
            json.encodeToString(PartyKickRequest.serializer(), request),
        ),
    )

    /**
     * Leave bypasses the adult gate server-side, so a tier
     * lowering can always exit an adult room; [adultAllowed] is
     * still sent for contract uniformity.
     */
    suspend fun leave(code: String, adultAllowed: Boolean): PartyOkResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/leave",
            json.encodeToString(
                PartySimpleRequest.serializer(),
                PartySimpleRequest(adultAllowed),
            ),
        ),
    )

    suspend fun end(code: String, adultAllowed: Boolean): PartyOkResponse = decode(
        execute(
            "POST",
            "/party/${encode(code)}/end",
            json.encodeToString(
                PartySimpleRequest.serializer(),
                PartySimpleRequest(adultAllowed),
            ),
        ),
    )

    private suspend inline fun <reified T> decode(body: String): T =
        json.decodeFromString(body)

    private suspend fun execute(method: String, path: String, bodyJson: String?): String {
        if (!config.isConfigured) throw VersePartyException(0, "not_configured")
        var retried = false
        while (true) {
            val session = validSession()
                ?: throw VersePartyException(401, "sign_in_required")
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
                json.decodeFromString<PartyErrorResponse>(errorBody)
            } catch (_: Exception) {
                null
            }
            throw VersePartyException(
                statusCode = status,
                errorCode = parsed?.error?.takeIf { it.isNotBlank() } ?: "unknown_error",
                retryAfterMs = parsed?.retryAfterMs ?: 0L,
                hostChapter = parsed?.hostChapter,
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

    /** Shared rotation: one lock for party + panel + main API. */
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
            "POST" -> builder.post(body ?: EMPTY_BODY)
            else -> builder.method(method, body)
        }
        return client.newCall(builder.build()).await()
    }

    private fun encode(segment: String): String =
        URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    private companion object {
        const val JSON_MEDIA_TYPE = "application/json"
        val EMPTY_BODY = ByteArray(0).toRequestBody(JSON_MEDIA_TYPE.toMediaType())
    }
}
