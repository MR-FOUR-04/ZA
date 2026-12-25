package tachiyomi.domain.ai

import kotlinx.serialization.Serializable

/*
 * Wire models for idea 4: AI "previously on" recap + spoiler-safe Q&A,
 * aligned to the deployed backend contract (verse-backend recap.js).
 *
 * The backend reads ONLY: workTitle, anilistId, workKey,
 * identityConfidence ("high" | anything else = low), boundaryChapter
 * (or boundary.chapter/episode), lang, length (short|standard|detailed),
 * tier (A|B|C), chapterTitles [{n,title}], dialogue (one string),
 * synopsis, plus question/history [{role,content}] for ask-work.
 * Adult gate fields [VerseRecapRequest.isAdult] (explicit-hentai
 * verdict only; mature/unknown send false) and
 * [VerseRecapRequest.adultAllowed] (true only
 * at the ALL content tier) ARE read server-side: isAdult && !adultAllowed
 * is rejected with `adult_blocked`. Other client-only evidence
 * (characters, genres, title variants) is never sent.
 *
 * Spoiler discipline is enforced client-side before anything is sent:
 * chapter titles and translated dialogue are filtered to
 * `chapter <= boundary` by [VerseRecapLogic], and the synopsis is capped
 * to its premise. The backend additionally drops titles past the
 * boundary and abstains (`abstained: true`) instead of inventing plot.
 */

/** One chapter/episode title at or below the boundary. Never a future title. */
@Serializable
data class VerseRecapChapterTitle(
    /** Chapter/episode number; fractional specials keep their fraction (10.5). */
    val n: Double,
    val title: String,
)

/**
 * Translated dialogue the user already produced, for one chapter
 * <= boundary. Client-side evidence only: aggregated into the single
 * wire `dialogue` string by [VerseRecapLogic.aggregateDialogue].
 */
data class VerseRecapDialogue(
    val chapter: Double,
    val text: String,
)

/**
 * Character evidence: name and role only, never a biography.
 * Client-side only (suggested-question names); not part of the wire
 * contract — the backend does not read it.
 */
data class VerseRecapCharacter(
    val name: String,
    /** MAIN or SUPPORTING; BACKGROUND/unknown roles are dropped client-side. */
    val role: String,
)

@Serializable
data class VerseRecapRequest(
    val workTitle: String,
    /** AniList media id; null/omitted when identity is not proven. */
    val anilistId: Long? = null,
    /** "$sourceId/$mangaId" — per-user cache identity fallback. */
    val workKey: String,
    /** "high" only for a confidence-3 metadata AniList match, else "low". */
    val identityConfidence: String,
    /** Spoiler boundary: nothing past this chapter/episode may be used. */
    val boundaryChapter: Double,
    /** Answer language code; backend normalizes to the base subtag. */
    val lang: String,
    /** short | standard | detailed (UI Full maps to detailed). */
    val length: String,
    /** A = dialogue evidence present, B = titles/synopsis only. */
    val tier: String,
    /** At most 300 titles, all <= [boundaryChapter]. */
    val chapterTitles: List<VerseRecapChapterTitle> = emptyList(),
    /** Aggregated Tier A dialogue with chapter markers; empty = omitted. */
    val dialogue: String = "",
    /** Premise-capped synopsis, never the full provider text. */
    val synopsis: String? = null,
    /**
     * Fail-closed: true unless identity proves the work non-adult and
     * no adult genre/source signal overrides it. No default: the
     * field must always serialize (encodeDefaults is off).
     */
    val isAdult: Boolean,
    /** True only when the user's content tier is ALL (showAdult). */
    val adultAllowed: Boolean,
    /** chapter | episode — part of the server cache identity. */
    val boundaryKind: String,
    /** manga | anime — part of the server cache identity. */
    val workKind: String,
)

@Serializable
data class VerseRecapCharacterNote(
    val name: String = "",
    val note: String = "",
)

@Serializable
data class VerseRecapContent(
    val summary: String = "",
    val keyEvents: List<String> = emptyList(),
    val characters: List<VerseRecapCharacterNote> = emptyList(),
    val endingState: String = "",
) {
    /** UI-facing aliases over the wire fields. */
    val story: String get() = summary
    val openThreads: List<String> get() = keyEvents
    val lastEndedWith: String get() = endingState
}

/** Daily quota view returned on every recap/ask success and abstention. */
@Serializable
data class VerseRecapQuota(
    val usedToday: Int = 0,
    val remaining: Int = 0,
    val limit: Int = 0,
    val resetAt: Long = 0L,
)

@Serializable
data class VerseRecapResponse(
    val ok: Boolean = false,
    val recap: VerseRecapContent? = null,
    val boundaryChapter: Double? = null,
    /** Evidence tier the backend used: A | B | C. Drives confidence UI. */
    val tier: String? = null,
    val cached: Boolean = false,
    val charged: Boolean = false,
    /** Opaque key echoed back in feedback; absent on abstentions. */
    val cacheKey: String? = null,
    val model: String? = null,
    /** True when the backend abstained instead of inventing plot. */
    val abstained: Boolean = false,
    /** insufficient_evidence | spoiler_guard when [abstained]. */
    val reason: String? = null,
    val quota: VerseRecapQuota? = null,
)

@Serializable
data class VerseAskHistoryTurn(
    /** user | assistant */
    val role: String,
    val content: String,
)

@Serializable
data class VerseAskWorkRequest(
    val workTitle: String,
    val anilistId: Long? = null,
    val workKey: String,
    /** "high" only for a confidence-3 metadata AniList match, else "low". */
    val identityConfidence: String,
    val boundaryChapter: Double,
    val lang: String,
    /** A = dialogue evidence present, B = titles/synopsis only. */
    val tier: String,
    val chapterTitles: List<VerseRecapChapterTitle> = emptyList(),
    val dialogue: String = "",
    val synopsis: String? = null,
    val question: String,
    /** At most 6 prior turns, oldest first. */
    val history: List<VerseAskHistoryTurn> = emptyList(),
    /** Fail-closed: true unless identity proves the work non-adult. */
    val isAdult: Boolean,
    /** True only when the user's content tier is ALL (showAdult). */
    val adultAllowed: Boolean,
    /** chapter | episode — part of the server cache identity. */
    val boundaryKind: String,
    /** manga | anime — part of the server cache identity. */
    val workKind: String,
)

@Serializable
data class VerseAskWorkResponse(
    val ok: Boolean = false,
    val answer: String = "",
    /** True when the backend abstained (thin evidence or spoiler guard). */
    val abstained: Boolean = false,
    /** insufficient_evidence | spoiler_guard when [abstained]. */
    val reason: String? = null,
    val charged: Boolean = false,
    val boundaryChapter: Double? = null,
    val tier: String? = null,
    val model: String? = null,
    /** Ask answers are not cached server-side; normally absent. */
    val cacheKey: String? = null,
    val quota: VerseRecapQuota? = null,
) {
    /** True when the abstention is a spoiler refusal, not a real answer. */
    val spoilerRefusal: Boolean get() = abstained && reason == "spoiler_guard"
}

@Serializable
data class VerseRecapFeedbackRequest(
    val cacheKey: String,
    /** spoiler | helpful | inaccurate | other (UI "wrong" maps to inaccurate). */
    val kind: String,
    /**
     * Boundary the rated recap/answer was generated at. Required by the
     * server (bare cacheKey is rejected 400 feedback_invalid) and must
     * match the cached entry; entries are owner-only per user.
     */
    val boundaryChapter: Double,
    /** Answer language the rated entry was generated in. Required. */
    val lang: String,
)

@Serializable
data class VerseRecapLimitErrorResponse(
    val error: String = "",
    val resetAt: Long = 0L,
    val retryAfterMs: Long = 0L,
    val usedToday: Int? = null,
    val remaining: Int? = null,
    val limit: Int? = null,
)

/**
 * One chapter/episode as the recap logic sees it. [number] < 0 means the
 * source never recognized a number; such entries count for progress but
 * never anchor a boundary or leak a title past it.
 */
data class VerseRecapChapterRef(
    val number: Double,
    val title: String,
    val read: Boolean,
    val lastPageRead: Long = 0L,
) {
    val isRecognized: Boolean get() = number >= 0.0
}
