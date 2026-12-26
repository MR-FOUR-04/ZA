package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.provider.Settings
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.backend.model.VerseAuthLogic
import tachiyomi.domain.panel.PanelIdentity
import java.io.IOException

@Serializable
data class SystemEquipped(
    val theme: String = "theme_verse_gold",
    val banner: String = "banner_dark_library",
    val frame: String = "frame_bronze",
    val title: String = "title_awakened",
)

@Serializable
data class SystemCatalogItem(
    val id: String,
    val slot: String,
    val unlockXp: Long,
    val unlocked: Boolean = false,
)

@Serializable
data class SystemDaily(
    val xp: Int = 100,
    val claimed: Boolean = false,
    val extraXp: Int = 175,
    val extraClaimed: Boolean = false,
    val resetAtMs: Long = 0,
)

@Serializable
data class SystemLedgerEntry(
    val kind: String,
    val xp: Int,
    @SerialName("created_at") val createdAt: Long = 0,
)

@Serializable
data class SystemState(
    val rank: String = "E",
    val rankIndex: Int = 0,
    val grade: Int = 1,
    val xp: Long = 0,
    val rankXp: Long = 0,
    val nextRank: String? = null,
    val nextRankXp: Long? = null,
    val gradeNextXp: Long? = null,
    val progress: Double = 0.0,
    val username: String? = null,
    val isAdmin: Boolean = false,
    val equipped: SystemEquipped = SystemEquipped(),
    val catalog: List<SystemCatalogItem> = emptyList(),
    val daily: SystemDaily = SystemDaily(),
    val donationXpPerUsd: Int = 150,
    val recent: List<SystemLedgerEntry> = emptyList(),
)

@Serializable
data class SystemAdStart(
    val nonce: String,
    val kind: String,
    val xp: Int,
    val minWatchMs: Long = 20_000,
    val expiresAtMs: Long = 0,
)

@Serializable
data class SystemAdComplete(
    val ok: Boolean = false,
    val xpGained: Int = 0,
    val rankUp: Boolean = false,
    val state: SystemState = SystemState(),
)

@Serializable
data class SystemEquipResult(
    val ok: Boolean = false,
    val state: SystemState = SystemState(),
)

@Serializable
data class SystemLeaderboardEntry(
    val position: Int = 0,
    val username: String = "",
    val avatarUrl: String? = null,
    val xp: Long = 0,
    val rank: String = "E",
    val grade: Int = 1,
    val equipped: SystemEquipped = SystemEquipped(),
    val isMe: Boolean = false,
)

@Serializable
data class SystemLeaderboard(
    val top: List<SystemLeaderboardEntry> = emptyList(),
    val me: SystemLeaderboardEntry? = null,
    val updatedAtMs: Long = 0,
    val nextUpdateMs: Long = 0,
)

@Serializable
data class AdminUser(
    val id: String = "",
    val username: String? = null,
    val email: String? = null,
    val xp: Long = 0,
    val rank: String = "E",
    val banned: Boolean = false,
    val avatarUrl: String? = null,
)

@Serializable
data class AdminUsers(val users: List<AdminUser> = emptyList())

@Serializable
data class AdminOverview(
    val users: Long = 0,
    val totalXp: Long = 0,
    val pendingDonations: Long = 0,
)

@Serializable
data class AdminDonation(
    val id: String = "",
    val username: String = "",
    val amountUsd: Double? = null,
    val xp: Int? = null,
    val status: String = "pending",
)

@Serializable
data class AdminDonations(val donations: List<AdminDonation> = emptyList())

@Serializable
data class AdminAuditEntry(
    val action: String = "",
    val target: String? = null,
    val detail: String? = null,
    val createdAt: Long = 0,
)

@Serializable
data class AdminAudit(val entries: List<AdminAuditEntry> = emptyList())

@Serializable
private data class AdminXpRequest(
    val username: String,
    val delta: Int,
    val reason: String? = null,
    val confirm: Boolean = false,
)

@Serializable
private data class AdminUnlockRequest(
    val username: String,
    val itemId: String? = null,
    val all: Boolean = false,
)

@Serializable
private data class AdminBanRequest(
    val username: String,
    val banned: Boolean,
    val reason: String? = null,
    val confirm: Boolean = false,
)

@Serializable
private data class AdminDonationReviewRequest(
    val id: String,
    val approve: Boolean,
)

@Serializable
private data class AdminAnnouncementRequest(
    val title: String,
    val body: String,
)

@Serializable
private data class SystemKindRequest(
    val kind: String,
)

@Serializable
private data class SystemNonceRequest(
    val nonce: String,
)

@Serializable
private data class SystemEquipRequest(
    val itemId: String,
)

@Serializable
private data class SystemErrorBody(
    val error: String? = null,
)

class VerseSystemException(
    val statusCode: Int,
    val errorCode: String,
) : IOException("Verse system error $statusCode: $errorCode") {
    val isSignInRequired: Boolean get() = statusCode == 401
    val isAlreadyClaimed: Boolean get() = errorCode == "already_claimed"
}

/**
 * HTTP client for the Verse System dashboard (/system endpoints).
 * Mirrors [VersePanelApi]: bearer token, one refresh + retry after 401,
 * X-Verse-Device SHA-256 hash so daily ad caps bind to device + account.
 * XP is server-accounted; the client never grants XP locally.
 */
class VerseSystemApi(
    context: Context,
    private val config: VerseBackendConfig,
    private val tokenStore: VerseTokenStore,
    networkHelper: NetworkHelper,
    private val json: Json,
    private val backendApi: VerseBackendApi,
) {
    private val client = networkHelper.client
    private val deviceIdHash: String =
        PanelIdentity.sha256Hex(
            Settings.Secure
                .getString(context.contentResolver, Settings.Secure.ANDROID_ID)
                .orEmpty(),
        )

    val isConfigured: Boolean get() = config.isConfigured
    val isSignedIn: Boolean get() = tokenStore.load() != null

    suspend fun state(): SystemState = decode(execute("GET", "/system/me", null))

    suspend fun leaderboard(): SystemLeaderboard =
        decode(execute("GET", "/system/leaderboard", null))

    // Admin: server verifies role from the signed-in Google account;
    // the app holds no secret and never asserts admin itself.
    suspend fun adminOverview(): AdminOverview =
        decode(execute("GET", "/admin/overview", null))

    suspend fun adminUsers(query: String): AdminUsers =
        decode(execute("GET", "/admin/users?q=" + java.net.URLEncoder.encode(query, "UTF-8"), null))

    suspend fun adminXp(
        username: String,
        delta: Int,
        reason: String?,
    ) {
        execute(
            "POST",
            "/admin/xp",
            json.encodeToString(AdminXpRequest(username, delta, reason, confirm = true)),
        )
    }

    suspend fun adminUnlockAll(username: String) {
        execute(
            "POST",
            "/admin/unlock",
            json.encodeToString(AdminUnlockRequest(username, all = true)),
        )
    }

    suspend fun adminBan(
        username: String,
        banned: Boolean,
        reason: String?,
    ) {
        execute(
            "POST",
            "/admin/ban",
            json.encodeToString(AdminBanRequest(username, banned, reason, confirm = true)),
        )
    }

    suspend fun adminDonations(): AdminDonations =
        decode(execute("GET", "/admin/donations", null))

    suspend fun adminReviewDonation(
        id: String,
        approve: Boolean,
    ) {
        execute(
            "POST",
            "/admin/donations/review",
            json.encodeToString(AdminDonationReviewRequest(id, approve)),
        )
    }

    suspend fun adminAnnouncement(
        title: String,
        body: String,
    ) {
        execute(
            "POST",
            "/admin/announcement",
            json.encodeToString(AdminAnnouncementRequest(title, body)),
        )
    }

    suspend fun adminAudit(): AdminAudit =
        decode(execute("GET", "/admin/audit", null))

    suspend fun adStart(kind: String): SystemAdStart =
        decode(
            execute("POST", "/system/ad/start", json.encodeToString(SystemKindRequest(kind))),
        )

    suspend fun adComplete(nonce: String): SystemAdComplete =
        decode(
            execute("POST", "/system/ad/complete", json.encodeToString(SystemNonceRequest(nonce))),
        )

    suspend fun equip(itemId: String): SystemEquipResult =
        decode(
            execute("POST", "/system/equip", json.encodeToString(SystemEquipRequest(itemId))),
        )

    private suspend inline fun <reified T> decode(body: String): T = json.decodeFromString(body)

    private suspend fun execute(
        method: String,
        path: String,
        bodyJson: String?,
    ): String {
        if (!config.isConfigured) throw VerseSystemException(0, "not_configured")
        var retried = false
        while (true) {
            val session =
                validSession()
                    ?: throw VerseSystemException(401, "sign_in_required")
            val response = rawCall(method, path, bodyJson, session.accessToken)
            if (response.isSuccessful) {
                return response.body?.string().orEmpty()
            }
            val status = response.code
            val errorBody = response.body?.string().orEmpty()
            response.close()
            if (VerseAuthLogic.shouldRetryAfterRefresh(status, retried)) {
                retried = true
                if (backendApi.refreshSessionShared(force = true, failedAccessToken = session.accessToken)) {
                    continue
                }
            }
            val parsed =
                try {
                    json.decodeFromString<SystemErrorBody>(errorBody)
                } catch (_: Exception) {
                    null
                }
            throw VerseSystemException(status, parsed?.error?.takeIf { it.isNotBlank() } ?: "unknown_error")
        }
    }

    private suspend fun validSession(): StoredVerseSession? {
        val session = tokenStore.load() ?: return null
        if (!VerseAuthLogic.shouldRefresh(session.accessExpiresAtMs, System.currentTimeMillis())) {
            return session
        }
        return if (backendApi.refreshSessionShared()) tokenStore.load() else session
    }

    private suspend fun rawCall(
        method: String,
        path: String,
        bodyJson: String?,
        accessToken: String?,
    ): okhttp3.Response {
        val builder =
            Request
                .Builder()
                .url(config.baseUrl + path)
                .header("Accept", JSON_MEDIA_TYPE)
                .header("X-Verse-Device", deviceIdHash)
        if (accessToken != null) {
            builder.header("Authorization", "Bearer $accessToken")
        }
        val body =
            bodyJson
                ?.toByteArray(Charsets.UTF_8)
                ?.toRequestBody(JSON_MEDIA_TYPE.toMediaType())
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: EMPTY_BODY)
            else -> builder.method(method, body)
        }
        return client.newCall(builder.build()).await()
    }

    private companion object {
        const val JSON_MEDIA_TYPE = "application/json"
        val EMPTY_BODY = ByteArray(0).toRequestBody(JSON_MEDIA_TYPE.toMediaType())
    }
}
