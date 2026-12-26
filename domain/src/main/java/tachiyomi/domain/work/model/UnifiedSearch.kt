package tachiyomi.domain.work.model

import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning

/** Language tab of the unified search screen; persisted as the user's default. */
enum class UnifiedSearchLanguage {
    ALL,
    ARABIC,
    ENGLISH,
    ;

    fun includes(sourceLang: String): Boolean = when (this) {
        ALL -> true
        ARABIC -> sourceLang.equals("ar", ignoreCase = true)
        ENGLISH -> sourceLang.equals("en", ignoreCase = true)
    }
}

/** One source's slice of a unified search: a section in the results list. */
data class UnifiedSearchSection<T>(
    val sourceId: Long,
    val sourceName: String,
    val sourceLang: String,
    val isAnime: Boolean,
    val status: SectionStatus,
    val items: List<T> = emptyList(),
) {
    val isLoading: Boolean
        get() = status == SectionStatus.LOADING
}

enum class SectionStatus {
    LOADING,
    RESULTS,
    EMPTY,
    ERROR,
}

/**
 * Pure helpers for unified search: NSFW tier filtering of sources and
 * exact-match detection for the related-work tap flow.
 */
object UnifiedSearchRules {

    /**
     * A manga source participates in unified search when its extension's
     * content warning is enabled at the user's tier (phase 5; MIXED
     * participates at SAFE_ONLY, NSFW only at ALL). Tier
     * safety fails closed: a source whose extension warning is not
     * known yet (just installed, warning not landed) is treated as the
     * most restrictive level and stays hidden below the ALL tier. The
     * local source has no extension and is whitelisted explicitly.
     */
    fun isMangaSourceVisible(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        isLocalSource: Boolean = false,
    ): Boolean {
        if (isLocalSource) return true
        val effective = warning ?: MangaContentWarning.NSFW
        return effective in tier.enabledWarnings()
    }

    /**
     * Anime sources follow the same warning rule as manga
     * sources: a declared MIXED source participates at
     * SAFE_ONLY, an NSFW source only at ALL. An unknown warning
     * fails closed (treated as NSFW, hidden below ALL); the
     * local source is whitelisted explicitly.
     */
    fun isAnimeSourceVisible(
        warning: MangaContentWarning?,
        tier: MangaContentTier,
        isLocalSource: Boolean = false,
    ): Boolean {
        if (isLocalSource) return true
        val effective = warning ?: MangaContentWarning.NSFW
        return effective in tier.enabledWarnings()
    }

    /**
     * Indices of items whose title exactly matches one of [titles] after
     * normalization. Used to highlight related-work matches in results.
     */
    fun exactMatchIndices(itemTitles: List<String>, titles: List<String>): Set<Int> {
        if (titles.isEmpty()) return emptySet()
        return itemTitles.indices
            .filter { TitleNormalizer.isExactMatch(itemTitles[it], titles) }
            .toSet()
    }

    /** Base language code: "en-US" -> "en", " AR " -> "ar". */
    fun baseLanguage(language: String?): String {
        return language?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
    }

    /**
     * Whether an installed source may be searched at all. English,
     * Arabic and multi-language ("all") sources always may: the
     * user installed them on purpose, and a stored enabled-languages
     * set narrowed by an old backup or a regional code ("en-US",
     * "ar-EG") must not silently drop them from search — that made
     * works the sources plainly carry unfindable. Other languages
     * participate only when explicitly enabled. The per-source
     * on/off switch and the content tier still gate participation
     * in the caller.
     */
    fun isSearchableLanguage(language: String?, enabledLanguages: Set<String>): Boolean {
        val base = baseLanguage(language)
        if (base.isEmpty()) return false
        if (base == "en" || base == "ar" || base == "all") return true
        return enabledLanguages.any { baseLanguage(it) == base }
    }

    /** True when [text] contains Arabic-script letters. */
    fun containsArabic(text: String): Boolean {
        return text.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' }
    }

    /**
     * Ordered query spellings worth trying against a source, most
     * faithful first: the query as typed, known alternate titles
     * (metadata/highlight variants the caller already holds), an
     * apostrophe-free spelling ("Reader's" -> "Readers", which many
     * source indexes store), a punctuation-free spelling, and the
     * query without a leading "the". Arabic diacritics/tatweel are
     * stripped in every spelling. Deduped case-insensitively and
     * capped so a dead source is not hammered.
     */
    fun queryVariants(query: String, alternateTitles: List<String> = emptyList()): List<String> {
        val seeds = (listOf(query) + alternateTitles)
            .map { stripArabicMarks(it).trim() }
            .filter { it.isNotEmpty() }
        val variants = mutableListOf<String>()
        fun add(candidate: String) {
            val cleaned = candidate.replace(Regex("\\s+"), " ").trim()
            if (cleaned.length >= 2 && variants.none { it.equals(cleaned, ignoreCase = true) }) {
                variants += cleaned
            }
        }
        seeds.forEach(::add)
        seeds.forEach { seed ->
            add(seed.replace("'", "").replace("\u2019", ""))
            add(seed.map { if (it.isLetterOrDigit() || it.isWhitespace()) it else ' ' }.joinToString(""))
            if (seed.startsWith("the ", ignoreCase = true)) add(seed.substring(4))
        }
        return variants.take(MAX_QUERY_VARIANTS)
    }

    /**
     * Whether at least one result title is plausibly about the
     * query. Some sources answer a no-match search with their
     * popular/latest list instead of an empty page (field report
     * 2026-12-25: searching "My Disciples Are All Villains", one
     * Arabic source returned 16 unrelated works); a section where
     * NOTHING overlaps the query is that junk fallback and the
     * caller hides it like a failed source. One relevant result
     * keeps the whole section.
     *
     * [queryTitles] must carry every spelling actually sent,
     * including the translated variant: an Arabic-titled work
     * found through the Arabic translation overlaps that variant
     * even though it shares no token with the typed query.
     *
     * Relevance is exact-token overlap after [TitleNormalizer]
     * folding (apostrophes removed first, so "Reader's" and
     * "readers" share a token), counting only meaningful tokens:
     * length >= 3 and not a stopword — "all"/"the" overlap alone
     * ("All Hail the Sect Leader") proves nothing, and a shared
     * prefix is not a shared token ("villainous" does not match
     * "villains"). A glued installment numeral still counts
     * ("leveling2" ~ "leveling"). Exact/contained normalized
     * titles always count, which also covers queries made only
     * of short/stopword tokens.
     *
     * When no query title shares a script with any result title
     * (Latin query, all-Arabic results, translation unavailable)
     * relevance cannot be judged from titles, so the section is
     * kept rather than hiding a work the source matched through
     * its own index.
     */
    fun hasRelevantResult(itemTitles: List<String>, queryTitles: List<String>): Boolean {
        val queries = queryTitles.map { relevanceTokens(it) }.filter { it.isNotEmpty() }
        if (queries.isEmpty() || itemTitles.isEmpty()) return true
        val items = itemTitles.map { relevanceTokens(it) }
        val queryScripts = queries.flatten().map { tokenScript(it) }.toSet()
        val itemScripts = items.flatten().map { tokenScript(it) }.toSet()
        if (queryScripts.intersect(itemScripts).isEmpty()) return true
        val meaningful = queries.flatten()
            .filter { it.length >= 3 && it !in RELEVANCE_STOPWORDS }
            .toSet()
        return items.any { itemTokens ->
            itemTokens.isNotEmpty() && (
                queries.any { queryTokens ->
                    val queryTitle = queryTokens.joinToString(" ")
                    val itemTitle = itemTokens.joinToString(" ")
                    queryTitle == itemTitle ||
                        itemTitle.contains(queryTitle) ||
                        queryTitle.contains(itemTitle)
                } || itemTokens.any { token ->
                    token in meaningful || meaningful.any { queryToken ->
                        isGluedNumeralVariant(token, queryToken) ||
                            isGluedNumeralVariant(queryToken, token)
                    }
                }
                )
        }
    }

    /**
     * Per-item relevance 0..100 with Arabic<->Latin transliteration,
     * so an Arabic query can judge English titles (and vice versa)
     * instead of keeping a source's popular-list junk unjudged.
     */
    fun relevanceScore(itemTitle: String, queryTitles: List<String>): Int {
        val itemTokens = relevanceTokens(itemTitle) +
            relevanceTokens(transliterate(itemTitle))
        var best = 0
        for (query in queryTitles) {
            for (variant in listOf(query, transliterate(query))) {
                val queryTokens = relevanceTokens(variant)
                    .filter { it.length >= 2 && it !in RELEVANCE_STOPWORDS }
                if (queryTokens.isEmpty()) continue
                val queryTitle = queryTokens.joinToString(" ")
                val itemTitleJoined = itemTokens.joinToString(" ")
                if (itemTitleJoined == queryTitle) return 100
                var score = 0
                if (itemTitleJoined.contains(queryTitle)) score = maxOf(score, 85)
                val matched = queryTokens.count { qt ->
                    itemTokens.any { token ->
                        token == qt || isGluedNumeralVariant(token, qt) ||
                            isGluedNumeralVariant(qt, token) ||
                            (
                                qt.length >= 4 && token.startsWith(qt.take(4)) &&
                                    kotlin.math.abs(token.length - qt.length) <= 2
                                )
                    }
                }
                if (matched > 0) {
                    score = maxOf(score, matched * 70 / queryTokens.size)
                    if (matched == queryTokens.size) score = maxOf(score, 75)
                }
                best = maxOf(best, score)
            }
        }
        return best
    }

    /** Indices of items to keep, best first; empty = junk section. */
    fun filterAndRankIndices(itemTitles: List<String>, queryTitles: List<String>): List<Int> {
        if (itemTitles.isEmpty()) return emptyList()
        val scored = itemTitles.mapIndexed { index, title ->
            index to relevanceScore(title, queryTitles)
        }
        val best = scored.maxOf { it.second }
        return when {
            best >= 45 -> scored.filter { it.second >= 25 }
                .sortedByDescending { it.second }.map { it.first }

            best >= 10 -> scored.filter { it.second >= 10 }
                .sortedByDescending { it.second }.take(8).map { it.first }

            // Unjudgeable script mix: keep capped, never whole junk list.
            !hasRelevantResult(itemTitles, queryTitles) -> emptyList()

            else -> scored.take(10).map { it.first }
        }
    }

    private fun transliterate(text: String): String {
        val map = mapOf(
            'ا' to "a", 'ب' to "b", 'ت' to "t", 'ث' to "th", 'ج' to "j",
            'ح' to "h", 'خ' to "kh", 'د' to "d", 'ذ' to "z", 'ر' to "r",
            'ز' to "z", 'س' to "s", 'ش' to "sh", 'ص' to "s", 'ض' to "d",
            'ط' to "t", 'ظ' to "z", 'ع' to "a", 'غ' to "gh", 'ف' to "f",
            'ق' to "q", 'ك' to "k", 'ل' to "l", 'م' to "m", 'ن' to "n",
            'ه' to "h", 'و' to "o", 'ي' to "i", 'ة' to "a", 'ى' to "a",
            'إ' to "i", 'أ' to "a", 'آ' to "a", 'ؤ' to "o", 'ئ' to "i",
            'ء' to "", 'پ' to "p", 'چ' to "ch", 'گ' to "g", 'ڤ' to "v",
        )
        return text.map { map[it] ?: it.toString() }.joinToString("")
    }

    /** Normalized title tokens; apostrophes join instead of splitting. */
    private fun relevanceTokens(title: String): List<String> {
        val joined = title.replace("'", "").replace("\u2019", "").replace("`", "")
        return TitleNormalizer.normalize(joined).split(' ').filter { it.isNotEmpty() }
    }

    /** "leveling2" is "leveling" with a glued installment numeral. */
    private fun isGluedNumeralVariant(token: String, base: String): Boolean {
        return token.length > base.length && token.startsWith(base) &&
            token.substring(base.length).all { it.isDigit() }
    }

    private enum class TokenScript { ARABIC, LATIN, OTHER }

    private fun tokenScript(token: String): TokenScript = when {
        token.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' } ->
            TokenScript.ARABIC

        token.any { it in 'a'..'z' } -> TokenScript.LATIN

        else -> TokenScript.OTHER
    }

    // Normalized forms (TitleNormalizer folds ة->ه, إ/أ/آ->ا, ى->ي
    // and drops the ال prefix), so Arabic entries are written folded.
    private val RELEVANCE_STOPWORDS = setOf(
        "the", "a", "an", "of", "to", "in", "on", "at", "by", "for",
        "with", "and", "or", "my", "are", "is", "all", "no", "wa",
        "في", "من", "الي", "علي", "ان", "ما", "لا", "هو", "هي",
    )

    private fun stripArabicMarks(text: String): String {
        return text.filterNot { char ->
            char in '\u064B'..'\u0652' || char == '\u0640' || char == '\u0670'
        }
    }

    const val MAX_QUERY_VARIANTS = 5
}
