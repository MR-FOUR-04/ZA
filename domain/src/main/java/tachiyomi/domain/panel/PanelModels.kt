package tachiyomi.domain.panel

import kotlinx.serialization.Serializable
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.work.model.TitleNormalizer
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Identity for one reader panel (one page of one chapter of one work),
 * shared by the share-panel card and panel comments/reactions.
 *
 * Privacy contract: no source id and no source URL ever leave the
 * device. A work is addressed by the canonical Verse work key already
 * used by ratings ([VerseWorkKey.forWork]: `anilist:<id>` when the
 * AniList id is known, else `title:<normalized>|manga`), a chapter by
 * its recognized number (or a hash of its normalized name), and a
 * panel by the hash of work + chapter + page index. The same chapter
 * read from two different sources therefore lands on the same panel
 * thread, which is the whole point of the feature.
 */
object PanelIdentity {

    /**
     * Canonical Verse work key for a manga-side work. The canonical
     * key is kept byte-identical for normal titles; only fallback
     * cases change: a title that normalizes to nothing (symbols or
     * an unsupported script only) would otherwise collapse every
     * such work into one shared `title:|manga` thread, so it keys
     * by a hash of the raw title instead, and an over-long key
     * (>280 chars, rejected/truncated server-side) keys by a hash
     * of the full canonical key.
     */
    fun workKey(anilistId: Long?, title: String): String {
        if (anilistId != null && anilistId > 0) return "anilist:$anilistId"
        val normalized = VerseWorkKey.normalizeTitle(title)
        val key = if (normalized.isBlank()) {
            val raw = title.trim().lowercase().ifBlank { "untitled" }
            "title:hash:" + sha256Hex(raw) + "|" + SyncLibraryEntry.TYPE_MANGA
        } else {
            VerseWorkKey.forWork(null, title, SyncLibraryEntry.TYPE_MANGA)
        }
        return if (key.length > MAX_WORK_KEY_LENGTH) {
            "title:hash:" + sha256Hex(key) + "|" + SyncLibraryEntry.TYPE_MANGA
        } else {
            key
        }
    }

    const val MAX_WORK_KEY_LENGTH = 280
    const val MAX_PAGE_INDEX = 10000

    /** True when [chapterNumber] is a recognized chapter number. */
    fun isRecognizedChapter(chapterNumber: Double): Boolean =
        chapterNumber.isFinite() && chapterNumber >= 0.0

    /** Page indexes are clamped to the backend's accepted range. */
    fun clampPageIndex(pageIndex: Int): Int = pageIndex.coerceIn(0, MAX_PAGE_INDEX)

    /**
     * Chapter identity: the recognized chapter number when there is
     * one (`n:12`, `n:12.5`), otherwise a hash of the normalized
     * chapter name (`name:<sha256>`). The raw name itself is not sent
     * as identity, so scanlator decorations in names do not split a
     * thread more than the number already does.
     */
    fun chapterKey(chapterNumber: Double, chapterName: String): String {
        if (chapterNumber >= 0.0 && chapterNumber.isFinite()) {
            return "n:" + formatChapterNumber(chapterNumber)
        }
        val normalized = TitleNormalizer.normalize(chapterName).ifBlank { "chapter" }
        return "name:" + sha256Hex(normalized)
    }

    /**
     * Chapter number for the deployed backend, whose `chapter` field
     * is a REAL validated to `0..100000` (negatives are rejected with
     * `panel_target_invalid`). Recognized numbers pass through
     * rounded to 3 decimals (the server's own rounding). Unnumbered
     * chapters (no recognized number, name-only identity above) map
     * to `0.0`: the name hash cannot fit the numeric field, so all
     * unnumbered chapters of a work share the chapter-0 thread,
     * separated only by page. A genuine chapter 0 / prologue lands
     * in the same thread — an accepted, documented collision.
     */
    fun chapterNumber(chapterNumber: Double): Double {
        if (!chapterNumber.isFinite() || chapterNumber < 0.0) return 0.0
        // Clamp before scaling: huge inputs overflow Int when
        // multiplied by 1000 and would wrap negative.
        val clamped = chapterNumber.coerceIn(0.0, 100000.0)
        return (clamped * 1000).roundToInt() / 1000.0
    }

    /** `12.0 -> "12"`, `12.50 -> "12.5"`, Western digits always. */
    fun formatChapterNumber(chapterNumber: Double): String {
        if (!chapterNumber.isFinite()) return "0"
        val whole = chapterNumber.toLong()
        return if (chapterNumber == whole.toDouble()) {
            whole.toString()
        } else {
            // Trim binary noise: 12.5000000001 still keys as 12.5.
            val rounded = (chapterNumber * 1000).roundToInt() / 1000.0
            rounded.toString().trimEnd('0').trimEnd('.')
        }
    }

    /** Stable panel identity: hash of work + chapter + 0-based page. */
    fun panelKey(workKey: String, chapterKey: String, pageIndex: Int): String =
        sha256Hex("$workKey|$chapterKey|${pageIndex.coerceAtLeast(0)}")

    /**
     * URL slug for the public work link. Unicode letters/digits are
     * kept (Arabic titles stay Arabic), everything else collapses to
     * single hyphens. Decoding hyphens back to spaces approximates the
     * title closely enough for exact-match unified search, which
     * normalizes both sides anyway.
     */
    fun slug(title: String): String {
        val slug = buildString {
            var lastWasHyphen = true
            for (char in title.lowercase()) {
                when {
                    char.isLetterOrDigit() -> {
                        append(char)
                        lastWasHyphen = false
                    }

                    !lastWasHyphen -> {
                        append('-')
                        lastWasHyphen = true
                    }
                }
            }
        }.trim('-')
        return slug.ifBlank { "work" }
    }

    /** Title approximated back from a slug, for search. */
    fun titleFromSlug(slug: String): String =
        slug.replace('-', ' ').replace(Regex("\\s+"), " ").trim()

    /**
     * Public caption link for a shared panel card, e.g.
     * `https://asgardverse.com/w/solo-leveling?t=Solo%20Leveling`.
     * The exact title rides in `t` (the slug alone is lossy for
     * punctuation and non-Latin titles); chapter/page are not
     * emitted because nothing downstream consumes them yet.
     * [chapterNumber]/[pageIndex] stay in the signature so callers
     * do not churn when deep-opening lands.
     */
    fun deepLink(title: String, chapterNumber: Double, pageIndex: Int): String {
        val encodedSlug = URLEncoder.encode(slug(title), Charsets.UTF_8.name())
            .replace("+", "%20")
        val exactTitle = title.trim().take(200)
        val query = if (exactTitle.isBlank()) {
            ""
        } else {
            "?t=" + URLEncoder.encode(exactTitle, Charsets.UTF_8.name())
                .replace("+", "%20")
        }
        return "https://asgardverse.com/w/$encodedSlug$query"
    }

    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** Normalized crop rectangle, all components in 0..1 of the page. */
data class PanelCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val isUsable: Boolean get() = width >= MIN_SIZE && height >= MIN_SIZE

    /** Clamps into the page and guarantees a minimum usable size. */
    fun clamped(): PanelCropRect {
        var l = left.coerceIn(0f, 1f)
        var t = top.coerceIn(0f, 1f)
        var r = right.coerceIn(0f, 1f)
        var b = bottom.coerceIn(0f, 1f)
        if (r < l) {
            val tmp = l
            l = r
            r = tmp
        }
        if (b < t) {
            val tmp = t
            t = b
            b = tmp
        }
        if (r - l < MIN_SIZE) {
            val center = (l + r) / 2f
            l = (center - MIN_SIZE / 2f).coerceIn(0f, 1f - MIN_SIZE)
            r = (l + MIN_SIZE + EPSILON).coerceAtMost(1f)
        }
        if (b - t < MIN_SIZE) {
            val center = (t + b) / 2f
            t = (center - MIN_SIZE / 2f).coerceIn(0f, 1f - MIN_SIZE)
            b = (t + MIN_SIZE + EPSILON).coerceAtMost(1f)
        }
        return PanelCropRect(l, t, r, b)
    }

    /** Pixel rectangle inside an image of [imageWidth] x [imageHeight]. */
    fun toPixels(imageWidth: Int, imageHeight: Int): IntArray {
        val rect = clamped()
        val x = (rect.left * imageWidth).roundToInt().coerceIn(0, max(0, imageWidth - 1))
        val y = (rect.top * imageHeight).roundToInt().coerceIn(0, max(0, imageHeight - 1))
        val w = (rect.width * imageWidth).roundToInt().coerceIn(1, imageWidth - x)
        val h = (rect.height * imageHeight).roundToInt().coerceIn(1, imageHeight - y)
        return intArrayOf(x, y, w, h)
    }

    companion object {
        const val MIN_SIZE = 0.05f

        // Float guard so an expanded rect truly measures >= MIN_SIZE.
        private const val EPSILON = 0.0001f
        val WHOLE_PAGE = PanelCropRect(0f, 0f, 1f, 1f)

        /** Rect from two drag corners, in any order. */
        fun fromCorners(x1: Float, y1: Float, x2: Float, y2: Float): PanelCropRect =
            PanelCropRect(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)).clamped()

        /**
         * Smart crop: union of translation-bubble boxes (0..1000
         * page-relative coordinates, as the translate pipeline emits)
         * plus [padding] of page size on every side. Null when there
         * are no usable bubbles, so the caller can say so honestly
         * instead of guessing a crop.
         */
        fun smartCrop(
            bubbles: List<IntArray>,
            padding: Float = 0.06f,
        ): PanelCropRect? {
            val usable = bubbles.filter { it.size >= 4 && it[2] > 0 && it[3] > 0 }
            if (usable.isEmpty()) return null
            val left = usable.minOf { it[0] } / 1000f - padding
            val top = usable.minOf { it[1] } / 1000f - padding
            val right = usable.maxOf { it[0] + it[2] } / 1000f + padding
            val bottom = usable.maxOf { it[1] + it[3] } / 1000f + padding
            return PanelCropRect(left, top, right, bottom).clamped()
        }
    }
}

/**
 * The six panel reactions, in display order. Codes are exactly the
 * deployed backend's `PANEL_REACTION_CODES`; anything else is
 * rejected with `reaction_invalid`. Clearing a reaction is done by
 * POSTing the same code again (server toggle) — `null` is invalid.
 */
object PanelReactions {
    val CODES = listOf("love", "laugh", "shock", "sad", "angry", "fire")

    fun isValid(code: String?): Boolean = code in CODES
}

/**
 * Builds one-level threads from the backend's flat comment list.
 * Replies attach to their root (`parentId` always points at a root:
 * the server re-parents replies-to-replies). A reply whose root is
 * not in the fetched set (cursor page boundary, blocked or held
 * root) is promoted to a root so it never silently disappears.
 * Input order is preserved for roots and replies; duplicate ids
 * (overlapping cursor pages) keep the first occurrence.
 */
object PanelThreads {

    fun build(flat: List<PanelCommentDto>): List<PanelCommentDto> {
        val unique = flat.distinctBy { it.id }
        val rootIds = unique.filter { it.parentId == null }.mapTo(HashSet()) { it.id }
        val repliesByRoot = unique
            .filter { it.parentId != null && it.parentId in rootIds }
            .groupBy { it.parentId }
        return unique
            .filter { it.parentId == null || it.parentId !in rootIds }
            .map { root ->
                root.copy(replies = repliesByRoot[root.id].orEmpty().map { it.copy(replies = emptyList()) })
            }
    }

    /** Merges a newly fetched flat page into the accumulated list. */
    fun merge(existing: List<PanelCommentDto>, incoming: List<PanelCommentDto>): List<PanelCommentDto> {
        val byId = LinkedHashMap<String, PanelCommentDto>()
        for (comment in existing) byId[comment.id] = comment.copy(replies = emptyList())
        for (comment in incoming) {
            // Fresher copy wins (reveal/like/edit), position stays —
            // except a withheld (null-body) copy must never erase a
            // body an earlier reveal already delivered.
            val existing = byId[comment.id]
            byId[comment.id] = if (comment.body == null && existing?.body != null) {
                comment.copy(body = existing.body, withheld = false, replies = emptyList())
            } else {
                comment.copy(replies = emptyList())
            }
        }
        return byId.values.toList()
    }
}

/**
 * Spoiler text handling. Authors can wrap spans in `[spoiler]...[/spoiler]`
 * (or mark the whole comment); readers see blocks until they tap.
 */
object PanelSpoiler {
    private val SPAN = Regex("\\[spoiler](.*?)\\[/spoiler]", RegexOption.DOT_MATCHES_ALL)

    /** True when the body carries at least one spoiler span. */
    fun hasSpan(body: String): Boolean = SPAN.containsMatchIn(body)

    /** Body with spoiler spans replaced by blocks of the same rough size. */
    fun masked(body: String): String = SPAN.replace(body) { match ->
        val length = match.groupValues[1].trim().length.coerceIn(4, 40)
        "█".repeat(length)
    }

    /**
     * Page a comment is shielded by: a reply inherits its root's
     * page when that is later, so a reply posted from an early
     * page under a later-page root cannot leak the root's context
     * to readers who have not reached it.
     */
    fun effectivePage(commentPage: Int, rootPage: Int?): Int =
        max(commentPage, rootPage ?: commentPage)

    /** Body with spoiler markers removed, for the revealed state. */
    fun revealed(body: String): String = SPAN.replace(body) { it.groupValues[1] }
}

// region Wire models (deployed backend /panels/* contract, panels.js)
//
// Target addressing is workKey + chapter (number, decimals allowed,
// 0 for unnumbered) + page (0-based int) + optional region in
// 0..1000 coordinates. The panel_key is derived server-side
// (sha256 of the target); the client never sends chapterKey /
// panelKey. All DTO fields carry defaults so unknown/missing
// fields degrade instead of crashing decode.

/** Optional panel region, 0..1000 page-relative coordinates. */
@Serializable
data class PanelRegionDto(
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0,
)

@Serializable
data class PanelAuthorDto(
    val id: String = "",
    val username: String? = null,
    val displayName: String = "",
    val avatarUrl: String? = null,
)

/** One of the viewer's own reactions in the chapter (summary). */
@Serializable
data class PanelMyReactionDto(
    val pageIndex: Int = 0,
    val region: PanelRegionDto? = null,
    val reaction: String = "",
)

/**
 * GET /panels/summary: [total] visible comments in the chapter,
 * [byPage] counts keyed by page index as string, reaction tallies
 * (page-scoped when `page` was sent, chapter aggregate otherwise),
 * [myReaction] for the requested page and [myReactions] for the
 * whole chapter.
 */
@Serializable
data class PanelSummaryResponse(
    val total: Int = 0,
    val byPage: Map<String, Int> = emptyMap(),
    val reactions: Map<String, Int> = emptyMap(),
    val myReaction: String? = null,
    val myReactions: List<PanelMyReactionDto> = emptyList(),
) {
    /** Visible comments on one page, for the reader badge. */
    fun commentCountOnPage(pageIndex: Int): Int = byPage[pageIndex.toString()] ?: 0
}

@Serializable
data class PanelCommentDto(
    val id: String = "",
    val workKey: String = "",
    val workTitle: String = "",
    val chapter: Double = 0.0,
    val pageIndex: Int = 0,
    val region: PanelRegionDto? = null,
    val parentId: String? = null,
    /** Null when withheld by the spoiler shield ([withheld]). */
    val body: String? = null,
    /** Server shield: spoiler-flagged or later-page body withheld. */
    val withheld: Boolean = false,
    val spoiler: Boolean = false,
    /** "visible", or "under_review" for the author's held comment. */
    val status: String = "visible",
    val likeCount: Int = 0,
    val likedByMe: Boolean = false,
    val replyCount: Int = 0,
    val mine: Boolean = false,
    val createdAt: Long = 0,
    val editedAt: Long? = null,
    val author: PanelAuthorDto = PanelAuthorDto(),
    /** Client-side only: replies attached by [PanelThreads.build]. */
    val replies: List<PanelCommentDto> = emptyList(),
) {
    val userId: String get() = author.id
    val username: String? get() = author.username
    val displayName: String get() = author.displayName
    val avatarUrl: String? get() = author.avatarUrl

    /** Held by moderation; only ever returned to its author. */
    val underReview: Boolean get() = status == "under_review"

    /** Deleted comments are never returned by the backend. */
    val deleted: Boolean get() = status == "deleted"
}

/** GET /panels/comments: flat list, 30 per cursor page. */
@Serializable
data class PanelCommentsResponse(
    val comments: List<PanelCommentDto> = emptyList(),
    val nextCursor: String? = null,
)

/** POST /panels/comments. Body max 500 chars server-side. */
@Serializable
data class PanelCommentCreateRequest(
    val workKey: String,
    /** Public work title, for moderation context only. Never a source. */
    val workTitle: String = "",
    val chapter: Double,
    val page: Int,
    val region: PanelRegionDto? = null,
    val parentId: String? = null,
    val body: String,
    val spoiler: Boolean = false,
    /**
     * Adult verdict for server-side gating. Required (no default)
     * so it always serializes; fail-closed true while the
     * metadata verdict is unknown.
     */
    val isAdult: Boolean,
    /** True only when the user's content tier shows adult works. */
    val adultAllowed: Boolean,
)

/**
 * PATCH /panels/comments/:id, within the 15-minute edit window.
 * Body and spoiler flag are both optional server-side and the
 * edit is re-moderated; the client sends both.
 */
@Serializable
data class PanelCommentEditRequest(
    val body: String? = null,
    val spoiler: Boolean? = null,
)

@Serializable
data class PanelCommentResponse(
    val comment: PanelCommentDto? = null,
)

/** POST /panels/comments/:id/like (toggle). */
@Serializable
data class PanelLikeResponse(
    val liked: Boolean = false,
    val likeCount: Int = 0,
)

/**
 * POST /panels/reactions. [reaction] is one of
 * [PanelReactions.CODES]; sending my current code again clears it
 * (server toggle). `null` is rejected as `reaction_invalid`.
 */
@Serializable
data class PanelReactionRequest(
    val workKey: String,
    val workTitle: String = "",
    val chapter: Double,
    val page: Int,
    val region: PanelRegionDto? = null,
    val reaction: String,
    /** Required adult verdict; see [PanelCommentCreateRequest.isAdult]. */
    val isAdult: Boolean,
    /** True only when the user's content tier shows adult works. */
    val adultAllowed: Boolean,
)

@Serializable
data class PanelReactionResponse(
    val myReaction: String? = null,
    val reactions: Map<String, Int> = emptyMap(),
)

/**
 * POST /reports. [reason] is free text (1..500 chars); the client
 * sends its fixed reason codes ("spam"/"abuse"/"spoiler"/"other"),
 * which the backend stores verbatim. 3 distinct reporters hold a
 * comment for review.
 */
@Serializable
data class PanelReportRequest(
    /** Required: callers must name what they report, no default. */
    val targetType: String,
    val targetId: String,
    val reason: String,
)

@Serializable
data class PanelErrorResponse(
    val error: String = "",
    val retryAfterMs: Long = 0,
    /** Epoch ms, present on 403 `comment_banned`. */
    val until: Long = 0,
)

// endregion
