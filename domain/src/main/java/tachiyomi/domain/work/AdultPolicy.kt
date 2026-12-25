package tachiyomi.domain.work

import java.util.Locale

/**
 * Owner adult policy (2026-12-25), the single predicate every
 * surface gates on: works with some adult scenes, mature themes,
 * ecchi, excess violence or a +18 rating are ALLOWED everywhere;
 * only literally hentai/pornographic works are forbidden below
 * the ALL tier. Unknown verdicts are allowed too — nothing here
 * fails closed.
 *
 * A work is explicit hentai only on:
 * - an explicit tag (hentai / pornographic / porn / xxx) in the
 *   entry's own genres, or in provider metadata genres on a
 *   confident identity match (matchConfidence >= 3);
 * - the combination of a strong-but-not-explicit signal —
 *   AniList isAdult on a confident match, or an entry tag of
 *   exactly adult / smut / erotica / r18 — with an NSFW source.
 *
 * AniList isAdult alone, an NSFW source alone, mature/ecchi/
 * violence/adult-genre tags alone and absent data all allow.
 * "Adult Cast" (a cast tag, not a content rating) never matches.
 */
object AdultPolicy {

    private val EXPLICIT_TOKENS = listOf(
        "hentai",
        "pornographic",
        "porn",
        "xxx",
        "هنتاي",
        "إباحي",
        "اباحي",
    )

    /**
     * Strong entry tags that only count together with an NSFW
     * source. Matched exact-ish (whole normalized tag), so
     * "Adult Romance" and "Adult Cast" do not match "adult".
     */
    private val STRONG_EXACT_TAGS = setOf(
        "adult",
        "adults only",
        "smut",
        "erotica",
        "r18",
        "r 18",
    )

    /** True when any genre carries an explicit hentai token. */
    fun hasExplicitTag(genres: Collection<String>?): Boolean =
        genres.orEmpty().any { genre ->
            val normalized = genre.trim().lowercase(Locale.ROOT)
            normalized != "adult cast" &&
                EXPLICIT_TOKENS.any { token -> token in normalized }
        }

    fun isExplicitHentai(
        entryGenres: Collection<String>? = null,
        metadataGenres: Collection<String>? = null,
        metadataIsAdult: Boolean = false,
        metadataConfidence: Int = 0,
        sourceIsNsfw: Boolean = false,
    ): Boolean {
        if (hasExplicitTag(entryGenres)) return true
        val confident = metadataConfidence >= 3
        if (confident && hasExplicitTag(metadataGenres)) return true
        if (!sourceIsNsfw) return false
        return (metadataIsAdult && confident) || hasStrongTag(entryGenres)
    }

    private fun hasStrongTag(genres: Collection<String>?): Boolean =
        genres.orEmpty().any { genre ->
            normalizeTag(genre) in STRONG_EXACT_TAGS
        }

    /** Lowercase, punctuation to spaces, collapsed: "R-18" -> "r 18". */
    private fun normalizeTag(genre: String): String =
        genre.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
