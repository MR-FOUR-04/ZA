package tachiyomi.domain.backend.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire models for the Verse Launch-2 backend (Cloudflare Worker).
 * Field names mirror backend/src/handlers.ts and backend/src/sync.ts.
 */

@Serializable
data class VerseUser(
    val id: String,
    val username: String? = null,
    val displayName: String = "",
    val avatarUrl: String? = null,
    val bio: String = "",
    val createdAt: Long = 0,
)

@Serializable
data class VerseSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
)

@Serializable
data class GoogleAuthRequest(
    val idToken: String,
    val consentEmail: Boolean = false,
    val nonce: String? = null,
)

@Serializable
data class GoogleAuthResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val user: VerseUser,
    val needsUsername: Boolean = false,
)

@Serializable
data class RefreshRequest(
    val refreshToken: String,
)

@Serializable
data class LogoutRequest(
    val refreshToken: String? = null,
)

@Serializable
data class MeResponse(
    val user: VerseUser,
)

@Serializable
data class UpdateProfileRequest(
    val username: String? = null,
    val displayName: String? = null,
    val bio: String? = null,
)

@Serializable
data class AvatarResponse(
    val avatarUrl: String,
)

@Serializable
data class PublicProfileStats(
    val works: Long = 0,
    val completed: Long = 0,
    val followers: Long = 0,
    val following: Long = 0,
    val lists: Long = 0,
)

@Serializable
data class PublicProfileResponse(
    val user: VerseUser,
    val stats: PublicProfileStats = PublicProfileStats(),
)

@Serializable
data class UsersResponse(
    val users: List<VerseUser> = emptyList(),
)

@Serializable
data class OkResponse(
    val ok: Boolean = true,
)

@Serializable
data class VerseErrorResponse(
    val error: String,
)

@Serializable
data class SyncProgress(
    val number: Double = 0.0,
    val position: Double = 0.0,
)

@Serializable
data class SyncLibraryEntry(
    val sourceId: String,
    val url: String,
    val title: String,
    /** "anime" or "manga" (backend contract). */
    val type: String,
    /** reading/watching/completed/paused/dropped/planned. */
    val status: String,
    val progress: SyncProgress = SyncProgress(),
    val anilistId: Long? = null,
    val deleted: Boolean = false,
    val updatedAt: Long,
) {
    /** Backend entry key: sourceId + '|' + url. */
    val key: String
        get() = "$sourceId|$url"

    val isAnime: Boolean
        get() = type == TYPE_ANIME

    companion object {
        const val TYPE_ANIME = "anime"
        const val TYPE_MANGA = "manga"

        const val STATUS_READING = "reading"
        const val STATUS_WATCHING = "watching"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_PAUSED = "paused"
        const val STATUS_DROPPED = "dropped"
        const val STATUS_PLANNED = "planned"
    }
}

@Serializable
data class SyncPushRequest(
    val entries: List<SyncLibraryEntry>,
)

@Serializable
data class SyncPushResponse(
    val applied: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    /**
     * Effective (post-clamp) stored updatedAt per applied entry key.
     * Empty against older backends; the client then falls back to
     * capping merged stamps at serverTime + skew.
     */
    val appliedStamps: Map<String, Long> = emptyMap(),
    val serverTime: Long = 0,
)

@Serializable
data class SyncPullResponse(
    val entries: List<SyncLibraryEntry> = emptyList(),
    /** Legacy timestamp cursor; in seq mode the server mirrors [seqCursor] here. */
    val cursor: Long = 0,
    /** Server-assigned monotonic sequence cursor (seq pull mode). */
    val seqCursor: Long = 0,
    /** Server wall clock at response time, for client clock correction. */
    val serverTime: Long = 0,
)

@Serializable
data class CreateListRequest(
    val title: String,
    val description: String = "",
    val visibility: String = VISIBILITY_PUBLIC,
) {
    companion object {
        const val VISIBILITY_PUBLIC = "public"
        const val VISIBILITY_PRIVATE = "private"
    }
}

@Serializable
data class CreateListResponse(
    val id: String,
)

@Serializable
data class VerseList(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val title: String = "",
    val description: String = "",
    val visibility: String = CreateListRequest.VISIBILITY_PUBLIC,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class VerseListItem(
    @SerialName("list_id") val listId: String = "",
    @SerialName("work_key") val workKey: String = "",
    val title: String = "",
    val type: String = SyncLibraryEntry.TYPE_MANGA,
    @SerialName("anilist_id") val anilistId: Long? = null,
    val note: String = "",
    @SerialName("added_at") val addedAt: Long = 0,
)

@Serializable
data class VerseListResponse(
    val list: VerseList,
    val items: List<VerseListItem> = emptyList(),
)

@Serializable
data class AddListItemRequest(
    val title: String,
    val type: String,
    val anilistId: Long? = null,
    val note: String = "",
)

@Serializable
data class RatingRequest(
    val title: String,
    val type: String,
    val anilistId: Long? = null,
    val score: Int? = null,
    val reaction: String? = null,
)

@Serializable
data class RatingResponse(
    val ok: Boolean = true,
    val workKey: String = "",
)

@Serializable
data class WorkAggregate(
    val workKey: String,
    val count: Int = 0,
    val average: Double? = null,
    val reactions: Map<String, Int> = emptyMap(),
)

@Serializable
data class AnilistStats(
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val favourites: Int? = null,
    val trending: Int? = null,
    val format: String? = null,
    val status: String? = null,
    val seasonYear: Int? = null,
)

@Serializable
data class AnilistStatsResponse(
    val anilistId: Long,
    val stats: AnilistStats? = null,
)

@Serializable
data class RegisterDeviceRequest(
    val fcmToken: String,
)

/** Reaction values accepted by the backend (ratings.reaction check). */
object VerseReactions {
    const val LOVE = "love"
    const val LIKE = "like"
    const val MEH = "meh"
    const val DISLIKE = "dislike"
    const val FIRE = "fire"
    const val CRY = "cry"

    val all: List<String> = listOf(LOVE, LIKE, FIRE, CRY, MEH, DISLIKE)
}

/**
 * Public remote config (`GET /config`) polled on launch for update control.
 * Builds below [minSupportedVersionCode] are blocked until they update;
 * builds below [latestVersionCode] get a dismissible prompt. Zero values
 * mean "no constraint" (the safe default before the owner sets them).
 */
@Serializable
data class VerseRemoteConfig(
    val latestVersionCode: Int = 0,
    val minSupportedVersionCode: Int = 0,
    val downloadUrl: String = "",
    val updateMessage: String = "",
    /**
     * SHA-256 (hex) of the published update APK, used to verify a
     * downloaded update before it is offered for install. Empty means
     * the backend has not published one yet; the update then proceeds
     * unverified rather than being blocked on a missing server value.
     */
    val apkSha256: String = "",
    /** Optional VDLT1 binary delta patch URL for small in-app updates. */
    val deltaUrl: String = "",
    /** Base version code required to apply [deltaUrl]. */
    val deltaFromVersionCode: Int = 0,
    /** Target version code produced by [deltaUrl]. */
    val deltaToVersionCode: Int = 0,
    /** SHA-256 (hex) of the `.vpatch` file at [deltaUrl]. */
    val deltaSha256: String = "",
    /** Size in bytes of the `.vpatch` file at [deltaUrl]. */
    val deltaSizeBytes: Long = 0L,
)
