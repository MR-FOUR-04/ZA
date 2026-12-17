package tachiyomi.domain.work.model

import java.text.Normalizer

/**
 * Title matching for work identity (phase 7): source entries are matched to
 * AniList media and related-work taps find exact matches across sources by
 * comparing normalized titles.
 *
 * Normalization: case folding, diacritic stripping (Latin and Arabic
 * harakat), Arabic letter folding (ة→ه, ى→ي, إ/أ/آ→ا), dropping the Arabic
 * definite article token "ال", punctuation removal, and whitespace
 * collapsing.
 */
object TitleNormalizer {

    fun normalize(title: String): String {
        val decomposed = Normalizer.normalize(title, Normalizer.Form.NFD)
        val folded = buildString {
            for (char in decomposed) {
                when {
                    // Combining marks: Latin accents and Arabic harakat/tanwin.
                    char.category == CharCategory.NON_SPACING_MARK -> Unit
                    char == 'ة' -> append('ه')
                    char == 'ى' -> append('ي')
                    char == 'إ' || char == 'أ' || char == 'آ' -> append('ا')
                    char.isLetterOrDigit() -> append(char.lowercaseChar())
                    else -> append(' ')
                }
            }
        }
        return folded
            .split(' ')
            .filter { it.isNotEmpty() && it != "ال" }
            .map { token ->
                // Drop the Arabic definite-article prefix so "المدرسة" and
                // "مدرسة" match; both sides normalize identically.
                if (token.length > 3 && token.startsWith("ال")) token.removePrefix("ال") else token
            }
            .joinToString(" ")
    }

    /**
     * Match strength of [query] against a candidate title:
     * 3 exact, 2 prefix (either direction), 1 containment, 0 no match.
     * Both sides are normalized first.
     */
    fun matchScore(query: String, candidate: String): Int {
        val normalizedQuery = normalize(query)
        val normalizedCandidate = normalize(candidate)
        if (normalizedQuery.isEmpty() || normalizedCandidate.isEmpty()) return 0
        return when {
            normalizedQuery == normalizedCandidate -> 3
            normalizedCandidate.startsWith(normalizedQuery) ||
                normalizedQuery.startsWith(normalizedCandidate) -> 2
            normalizedCandidate.contains(normalizedQuery) ||
                normalizedQuery.contains(normalizedCandidate) -> 1
            else -> 0
        }
    }

    /** Best [matchScore] of [query] across [candidates]; 0 when none match. */
    fun bestScore(query: String, candidates: Iterable<String>): Int {
        return candidates.maxOfOrNull { matchScore(query, it) } ?: 0
    }

    /** True when [candidate] exactly matches any of [titles] after normalization. */
    fun isExactMatch(candidate: String, titles: Iterable<String>): Boolean {
        val normalizedCandidate = normalize(candidate)
        if (normalizedCandidate.isEmpty()) return false
        return titles.any { normalize(it) == normalizedCandidate }
    }
}
