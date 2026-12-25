package tachiyomi.domain.ai

import kotlinx.serialization.Serializable

/** One translated text region of a reader page, coordinates 0..1000 relative to the page image. */
@Serializable
data class VerseTranslateBubble(
    /** Id of the on-device OCR block this bubble came from, when matched. */
    val id: Int? = null,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = 0,
    val h: Int = 0,
    val original: String = "",
    val translation: String = "",
    val kind: String = "dialogue",
)

/** Exact on-device OCR text block; coordinates 0..1000 relative to the page image. */
@Serializable
data class VerseOcrBlock(
    val id: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val text: String,
)

@Serializable
data class VerseTranslatePageRequest(
    val image: String,
    val targetLang: String,
    val style: String = "formal",
    val context: String? = null,
    val workTitle: String? = null,
    val sourceLang: String? = null,
    val ocrBlocks: List<VerseOcrBlock> = emptyList(),
    /**
     * Stable chapter identity for the 50 chapters/day per user+device
     * quota: SHA-256 hex of "chapterKey|targetLang|style" computed by
     * the caller, so the backend counts each chapter once no matter how
     * many of its pages/segments are translated. No default on purpose:
     * with encodeDefaults off, a defaulted pageIndex/pagesTotal of 0
     * would be dropped from the JSON instead of sent.
     */
    val chapterKey: String,
    val pageIndex: Int,
    val pagesTotal: Int,
    /**
     * Explicit-hentai verdict only (owner policy: mature/unknown
     * send false). No defaults on purpose: with encodeDefaults off
     * a defaulted false would be dropped from the JSON. The backend
     * gate is isAdult && !adultAllowed -> adult_blocked; older
     * backends ignore both fields.
     */
    val isAdult: Boolean,
    /** True only at the ALL content tier. */
    val adultAllowed: Boolean,
)

@Serializable
data class VerseTranslatePageResponse(
    val ok: Boolean = false,
    val model: String = "",
    val bubbles: List<VerseTranslateBubble> = emptyList(),
    /** Daily quota (50 chapters/day per user+device): usage after this page, when known. */
    val chaptersUsedToday: Int? = null,
    val chaptersRemaining: Int? = null,
    /** Legacy pages-based quota fields, parsed for back-compat and ignored. */
    val pagesUsedToday: Int? = null,
    val pagesRemaining: Int? = null,
    val resetAt: Long = 0L,
)

@Serializable
data class VerseTranslateLimitErrorResponse(
    val error: String = "",
    val resetAt: Long = 0L,
    val chaptersUsedToday: Int? = null,
    val chaptersRemaining: Int? = null,
    /** Legacy pages-based quota fields, parsed for back-compat and ignored. */
    val pagesUsedToday: Int? = null,
    val pagesRemaining: Int? = null,
    val retryAfterMs: Long = 0L,
)
