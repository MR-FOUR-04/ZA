package tachiyomi.domain.work.model

import java.text.Normalizer

/**
 * Title matching for work identity (phase 7): source entries are matched to
 * AniList media and related-work taps find exact matches across sources by
 * comparing normalized titles.
 *
 * Normalization: case folding, diacritic stripping (Latin and Arabic
 * harakat), Arabic letter folding (ة→ه, ى→ي, إ/أ/آ→ا, ؤ→و, ئ→ي), dropping the Arabic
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

                    char == 'ؤ' -> append('و')

                    char == 'ئ' -> append('ي')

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

    /**
     * Confidence-gated match for work identity. Returns 3 only for exact
     * normalized equality, 2 only for a token-boundary prefix match
     * passing both guards (the candidate length is within 85%–118% of
     * the query length in either direction, and neither side carries
     * an installment marker the other lacks), and null when no
     * candidate is trustworthy. Fuzzy containment (score 1) never
     * counts as identity: "Naruto" must not claim "Naruto Shippuden",
     * a season-2 entry must not claim season 1, and "Solo Leveling 2"
     * must not claim "Solo Leveling". A prefix ending mid-token is
     * not a prefix match either: "Solo Leveling2" glues its numeral
     * onto the last token, so it names a different installment, not
     * a near-identical spelling of the base title.
     */
    fun confidentScore(query: String, candidates: Iterable<String>): Int? {
        val normalizedQuery = normalize(query)
        if (normalizedQuery.isEmpty()) return null
        val queryMarkers = partMarkers(normalizedQuery)
        val queryCanonical = canonicalTitle(normalizedQuery)
        var guardedPrefix = false
        for (candidate in candidates) {
            val normalizedCandidate = normalize(candidate)
            if (normalizedCandidate.isEmpty()) continue
            when {
                normalizedCandidate == normalizedQuery -> return 3

                // Same work, different marker spelling: "Season 2",
                // "2nd Season", "S2", and "II" all canonicalize to the
                // same installment token, so canonical equality is
                // exact identity too.
                canonicalTitle(normalizedCandidate) == queryCanonical -> return 3

                isTokenPrefix(normalizedQuery, normalizedCandidate) ||
                    isTokenPrefix(normalizedCandidate, normalizedQuery) -> {
                    // Symmetric length guard: a candidate far longer
                    // than the query is a different, longer title
                    // ("Naruto" vs "Naruto Shippuden"), and one far
                    // shorter drops words the query carries.
                    val candidateLength = normalizedCandidate.length * 100
                    val withinLength = candidateLength >= normalizedQuery.length * 85 &&
                        candidateLength <= normalizedQuery.length * 118
                    if (withinLength && partMarkers(normalizedCandidate) == queryMarkers) {
                        guardedPrefix = true
                    }
                }
            }
        }
        return if (guardedPrefix) 2 else null
    }

    /**
     * True when [shorter] is a whole-token prefix of [longer]: the
     * titles agree token for token and [longer] continues with a new
     * token. A prefix ending mid-token ("leveling" inside
     * "leveling2") glues a suffix onto the last token and names a
     * different installment, so it never counts.
     */
    private fun isTokenPrefix(shorter: String, longer: String): Boolean {
        if (!longer.startsWith(shorter)) return false
        return longer.length == shorter.length || longer[shorter.length] == ' '
    }

    /**
     * Installment markers of a normalized title as "kind:number" tokens
     * ("season:2", "part:1", "volume:3", "cour:2", "movie:present"),
     * counted as a multiset. Bare trailing numerals ("Solo Leveling 2"),
     * standalone roman numerals ("Shadow II"), standalone installment
     * words ("Final Season", "Slime Movie"), and glued forms ("S2",
     * "season2") are markers too: each names a specific installment.
     * Two titles whose marker counts differ are different installments
     * of a franchise, never the same work. Counts, not sets: a base
     * title that already carries a marker word ("Tales of …") must
     * still differ from itself plus that word again ("… Tales"), or
     * the added installment word would pass the guard unseen.
     */
    private fun partMarkers(normalizedTitle: String): Map<String, Int> {
        return canonicalTokens(normalizedTitle)
            .filter { it in MARKER_TOKENS || ':' in it }
            .groupingBy { it }
            .eachCount()
    }

    /** Canonical title with every installment marker spelled one way. */
    private fun canonicalTitle(normalizedTitle: String): String {
        return canonicalTokens(normalizedTitle).joinToString(" ")
    }

    /**
     * Rewrites installment spellings to one canonical token each:
     * "Season 2", "2nd Season", "S2", and "season2" all become
     * "season:2"; a bare trailing numeral, a bare ordinal ("2nd"
     * with no kind word), and a standalone roman numeral all become
     * "number:N". A numeral consumed by a kind
     * word is not counted twice, and a kind word whose number came
     * from a preceding ordinal does not also claim "kind:present".
     */
    private fun canonicalTokens(normalizedTitle: String): List<String> {
        val tokens = normalizedTitle.split(' ')
        val canonical = mutableListOf<String>()
        var index = 0
        while (index < tokens.size) {
            val token = tokens[index]
            val kind = KIND_WORDS[token]
            val ordinal = ORDINAL_REGEX.matchEntire(token)
            when {
                kind != null -> {
                    val number = tokens.getOrNull(index + 1)?.let { markerNumber(it) }
                    if (number != null) {
                        canonical += "$kind:$number"
                        index += 2
                    } else {
                        canonical += "$kind:present"
                        index++
                    }
                }

                ordinal != null -> {
                    // "2nd season" / "3rd part": the ordinal supplies
                    // the kind word's number, so the pair is one marker.
                    // A bare ordinal with no kind word ("…Another
                    // World 2nd") numbers the installment exactly like
                    // a bare numeral or roman numeral does.
                    val ordinalKind = tokens.getOrNull(index + 1)?.let { KIND_WORDS[it] }
                    if (ordinalKind != null) {
                        canonical += "$ordinalKind:${safeNumber(ordinal.groupValues[1])}"
                        index += 2
                    } else {
                        canonical += "number:${safeNumber(ordinal.groupValues[1])}"
                        index++
                    }
                }

                token == "final" -> {
                    canonical += "final"
                    index++
                }

                // "Side Story" is a two-token installment name: the
                // pair is one marker, so a side story never claims
                // the main work on a shared prefix.
                token == "side" && tokens.getOrNull(index + 1) == "story" -> {
                    canonical += "sidestory:present"
                    index += 2
                }

                token in PRESENT_MARKER_WORDS -> {
                    canonical += "$token:present"
                    index++
                }

                token in STANDALONE_ROMAN_NUMERALS -> {
                    canonical += "number:${ROMAN_NUMERALS.getValue(token)}"
                    index++
                }

                else -> {
                    val glued = gluedMarker(token)
                    when {
                        glued != null -> canonical += glued

                        // A bare trailing numeral numbers the
                        // installment even without a kind word:
                        // "Solo Leveling 2" is not "Solo Leveling".
                        index == tokens.lastIndex &&
                            tokens.size > 1 &&
                            token.all { it.isDigit() } ->
                            canonical += "number:${safeNumber(token)}"

                        else -> canonical += token
                    }
                    index++
                }
            }
        }
        return canonical
    }

    /** Glued installment forms ("s2", "season2", "part1") as markers. */
    private fun gluedMarker(token: String): String? {
        S_SEASON_REGEX.matchEntire(token)?.let { return "season:${safeNumber(it.groupValues[1])}" }
        SEASON_REGEX.matchEntire(token)?.let { return "season:${safeNumber(it.groupValues[1])}" }
        PART_REGEX.matchEntire(token)?.let { return "part:${safeNumber(it.groupValues[1])}" }
        VOLUME_REGEX.matchEntire(token)?.let { return "volume:${safeNumber(it.groupValues[1])}" }
        COUR_REGEX.matchEntire(token)?.let { return "cour:${safeNumber(it.groupValues[1])}" }
        return null
    }

    /**
     * Number for a marker token: arabic digits, a roman numeral, or a
     * raw marker for digit strings too large to parse. An unparseable
     * number becomes a distinct marker that matches only itself, so a
     * title like "S999999999999" can never crash or falsely match.
     */
    private fun markerNumber(token: String): String? {
        token.toIntOrNull()?.let { return it.toString() }
        ROMAN_NUMERALS[token]?.let { return it.toString() }
        if (token.isNotEmpty() && token.all { it.isDigit() }) return "raw$token"
        return null
    }

    private fun safeNumber(digits: String): String {
        return digits.toIntOrNull()?.toString() ?: "raw$digits"
    }

    private val KIND_WORDS = mapOf(
        "season" to "season",
        "part" to "part",
        "volume" to "volume",
        "vol" to "volume",
        "cour" to "cour",
    )

    /**
     * Standalone words that name a different installment or format of
     * the same franchise: a movie, OVA, or gaiden is never the main
     * work, however long the shared title prefix is.
     */
    private val PRESENT_MARKER_WORDS = setOf(
        "movie",
        "ova",
        "ona",
        "special",
        "gaiden",
        "recap",
        // "…World EX" and "…Slime Zero" name side installments of
        // their franchise, never the base work.
        "ex",
        "zero",
        // Franchise suffixes that name a companion or sequel work:
        // "…Tales", "…Chronicles", and "…Returns" are never the
        // base work, however long the shared title prefix is.
        "tales",
        "chronicles",
        "returns",
        // The glued one-token spelling of the "Side Story" pair
        // above: "…Sidestory" names the same side installment and
        // must not slip past the pair marker as an ordinary word.
        "sidestory",
    )

    private val MARKER_TOKENS = setOf("final")

    private val S_SEASON_REGEX = Regex("s(\\d+)")
    private val SEASON_REGEX = Regex("season(\\d+)")
    private val PART_REGEX = Regex("part(\\d+)")
    private val VOLUME_REGEX = Regex("(?:volume|vol)(\\d+)")
    private val COUR_REGEX = Regex("cour(\\d+)")
    private val ORDINAL_REGEX = Regex("(\\d+)(?:st|nd|rd|th)")
    private val ROMAN_NUMERALS = mapOf(
        "i" to 1,
        "ii" to 2,
        "iii" to 3,
        "iv" to 4,
        "v" to 5,
        "vi" to 6,
        "vii" to 7,
        "viii" to 8,
        "ix" to 9,
        "x" to 10,
        "xi" to 11,
        "xii" to 12,
    )

    /**
     * Roman numerals that count as installment markers when they stand
     * alone as a token. "i" is excluded: it is the English pronoun in
     * countless titles, never an installment number on its own.
     */
    private val STANDALONE_ROMAN_NUMERALS = setOf(
        "ii",
        "iii",
        "iv",
        "v",
        "vi",
        "vii",
        "viii",
        "ix",
        "x",
        "xi",
        "xii",
    )

    /** True when [candidate] exactly matches any of [titles] after normalization. */
    fun isExactMatch(candidate: String, titles: Iterable<String>): Boolean {
        val normalizedCandidate = normalize(candidate)
        if (normalizedCandidate.isEmpty()) return false
        return titles.any { normalize(it) == normalizedCandidate }
    }
}

/**
 * Proof rules for user-confirmed manual matches.
 *
 * A stored AniList id alone never proves a manual match: legacy
 * fuzzy persistence left poisoned ids on entries that were never
 * matched by hand, so an id that happens to have a manual record
 * from another entry must not confirm this one. A by-id record
 * proves identity for the entry being loaded only when:
 *
 * - the recorded entry identity (source id + entry URL) equals
 *   this entry's identity — the rename-proof case, where the
 *   source edited the title after the user confirmed; or
 * - the recorded title key equals the current title key, when
 *   identity cannot decide: a legacy record with no recorded
 *   identity is trusted on first load under its recorded title
 *   (and backfills identity then), and a caller with no entry
 *   identity of its own relies on the title it supplied.
 *
 * When both sides carry an identity and they differ, the record
 * belongs to another entry — even under the same title — and the
 * proof fails closed: the load continues as an ordinary stored-id
 * validation, which rejects a poisoned id and offers the manual
 * prompt instead of dressing the wrong work in this page. A legacy
 * record whose title was renamed before its first load likewise
 * fails closed to the prompt rather than guessing.
 */
object ManualMatchIdentity {

    /**
     * Strength of the proof that a manual record names the entry
     * being loaded: 2 for an entry-identity match, 1 for a
     * title-key match where identity cannot decide, 0 for no proof.
     * Callers pick the strongest record for an id, so the identity
     * owner wins over a same-id title-key record.
     */
    fun proofRank(
        recordedTitleKey: String,
        recordedSourceId: Long?,
        recordedEntryUrl: String?,
        currentTitleKey: String,
        entrySourceId: Long?,
        entryUrl: String?,
    ): Int {
        val recordedHasIdentity = recordedSourceId != null && recordedEntryUrl != null
        val callerHasIdentity = entrySourceId != null && entryUrl != null
        if (recordedHasIdentity && callerHasIdentity) {
            val sameEntry = recordedSourceId == entrySourceId && recordedEntryUrl == entryUrl
            return if (sameEntry) 2 else 0
        }
        // A blank title is unprovable by title: its key carries no
        // title information, so key equality alone would let any
        // blank-titled caller claim the record by id. Only the
        // identity proof above may confirm a blank title.
        val titleProves = recordedTitleKey == currentTitleKey &&
            currentTitleKey.substringAfter('-').isNotEmpty()
        return if (titleProves) 1 else 0
    }

    /** True when the record proves identity for this entry. */
    fun provesIdentity(
        recordedTitleKey: String,
        recordedSourceId: Long?,
        recordedEntryUrl: String?,
        currentTitleKey: String,
        entrySourceId: Long?,
        entryUrl: String?,
    ): Boolean = proofRank(
        recordedTitleKey,
        recordedSourceId,
        recordedEntryUrl,
        currentTitleKey,
        entrySourceId,
        entryUrl,
    ) > 0

    /**
     * True when the caller may re-key or backfill the record: only
     * the identity owner rewrites its record, so duplicate entries
     * for the same work cannot flip-flop one record's title key
     * between their spellings. A legacy record with no identity is
     * backfilled by its first proven caller that has one.
     */
    fun canRekey(
        recordedSourceId: Long?,
        recordedEntryUrl: String?,
        entrySourceId: Long?,
        entryUrl: String?,
    ): Boolean {
        val recordedHasIdentity = recordedSourceId != null && recordedEntryUrl != null
        if (!recordedHasIdentity) return entrySourceId != null && entryUrl != null
        return recordedSourceId == entrySourceId && recordedEntryUrl == entryUrl
    }
}
