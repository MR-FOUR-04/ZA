package tachiyomi.domain.work

import java.util.Locale

/**
 * Owner adult policy (2026-12-25, expanded 2026-12-26), the
 * single predicate every surface gates on: works with some
 * adult scenes, mature themes, ecchi, excess violence or a +18
 * rating are ALLOWED everywhere; only literally
 * hentai/pornographic works and yuri/yaoi (BL/GL) works are
 * forbidden below the ALL tier. Unknown verdicts are allowed
 * too — nothing here fails closed.
 *
 * A work is forbidden only on:
 * - an explicit tag (hentai / pornographic / porn / xxx, or a
 *   yuri/yaoi tag: yuri, yaoi, boys love, girls love,
 *   shounen-ai, shoujo-ai, BL, GL and Arabic equivalents) in
 *   the entry's own genres, or in provider metadata genres on
 *   a confident identity match (matchConfidence >= 3);
 * - the combination of a strong-but-not-explicit signal —
 *   AniList isAdult on a confident match, or an entry tag of
 *   exactly adult / smut / erotica / r18 — with an NSFW source.
 *
 * AniList isAdult alone, an NSFW source alone, mature/ecchi/
 * violence/adult-genre tags alone and absent data all allow.
 * "Adult Cast" (a cast tag, not a content rating) never matches.
 * BL/GL match as whole tokens only, so titles or tags merely
 * containing those letters never match.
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
     * Yuri/yaoi phrases (owner expansion 2026-12-26), matched as
     * whole normalized tokens/phrases only — never as substrings,
     * so "BL" inside another word and lookalike tags stay allowed.
     * Apostrophes normalize to spaces, hence "boy s love" for
     * "Boy's Love" and "boys love" for "Boys' Love".
     */
    private val FORBIDDEN_PHRASES = listOf(
        "yuri",
        "yaoi",
        "boys love",
        "boy s love",
        "boy love",
        "girls love",
        "girl s love",
        "girl love",
        "shounen ai",
        "shonen ai",
        "shoujo ai",
        "shojo ai",
        "bl",
        "gl",
        "يوري",
        "ياوي",
        "حب الفتيان",
        "حب الفتيات",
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

    /**
     * True when any genre carries an explicit hentai token or a
     * forbidden yuri/yaoi phrase. Name kept for existing callers;
     * semantics are the owner's full forbidden set.
     */
    fun hasExplicitTag(genres: Collection<String>?): Boolean =
        genres.orEmpty().any { genre ->
            val normalized = genre.trim().lowercase(Locale.ROOT)
            if (normalized == "adult cast") {
                false
            } else if (EXPLICIT_TOKENS.any { token -> token in normalized }) {
                true
            } else {
                val words = " " + normalizeWords(genre) + " "
                FORBIDDEN_PHRASES.any { phrase -> " $phrase " in words }
            }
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

    /**
     * Like [normalizeTag] but keeps Arabic letters, so Arabic
     * forbidden phrases match as whole words too:
     * "Boys' Love" -> "boys love", "حب الفتيان" stays intact.
     */
    private fun normalizeWords(genre: String): String =
        genre.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\u0600-\\u06FF]+"), " ")
            .trim()
            .replace(Regex(" +"), " ")
}
