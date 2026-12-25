package tachiyomi.domain.ai

import tachiyomi.domain.work.AdultPolicy
import kotlin.math.abs
import kotlin.math.floor

/**
 * Pure spoiler-boundary and evidence-capping logic for AI recap / Q&A.
 *
 * The one invariant everything else serves: evidence sent to the backend
 * never crosses the boundary. Chapter titles, translated dialogue and
 * character roles are filtered/capped here, in testable code, before any
 * request is built — the UI and network layers only assemble what this
 * object already approved.
 */
object VerseRecapLogic {

    /** Float tolerance for chapter-number comparisons (10.5 specials, gaps). */
    const val EPSILON = 0.001

    const val MAX_CHAPTER_TITLES = 300
    const val MAX_TITLE_CHARS = 120
    const val MAX_SYNOPSIS_CHARS = 600
    const val MAX_CHARACTERS = 30
    const val MAX_GENRES = 12
    const val MAX_DIALOGUE_CHARS_PER_CHAPTER = 6_000
    const val MAX_DIALOGUE_CHARS_TOTAL = 48_000
    const val MAX_DIALOGUE_CHAPTERS = 40
    const val MAX_HISTORY_TURNS = 6
    const val MAX_QUESTION_CHARS = 500
    const val MAX_WORK_TITLE_CHARS = 300

    /** Daily-reset instants further out than this are clamped, never trusted. */
    const val MAX_DAILY_RESET_WAIT_MS = 25L * 60L * 60L * 1000L

    /** Backend dialogue cap; it keeps the tail, so we pre-cap the same way. */
    const val MAX_WIRE_DIALOGUE_CHARS = 24_000

    /** Backend per-turn history content cap. */
    const val MAX_HISTORY_CHARS = 1_000

    enum class Confidence { HIGH, MEDIUM, LOW, UNKNOWN }

    /** Distinct recognized chapter/episode numbers, ascending. */
    fun availableNumbers(chapters: List<VerseRecapChapterRef>): List<Double> =
        chapters.filter { it.isRecognized }
            .map { it.number }
            .distinctBy { normalizeNumber(it) }
            .sorted()

    /** Chapters the user finished (read flag), recognized or not. */
    fun readCount(chapters: List<VerseRecapChapterRef>): Int =
        chapters.count { it.read }

    /**
     * Furthest finished chapter: highest recognized number marked read.
     * A chapter merely opened (lastPageRead > 0, not read) does not count —
     * its ending is still a spoiler. Null when nothing recognized is read.
     */
    fun progressBoundary(chapters: List<VerseRecapChapterRef>): Double? =
        chapters.filter { it.isRecognized && it.read }
            .maxOfOrNull { it.number }

    /**
     * Default boundary for the detail page: the user's recognized
     * progress ONLY. Unnumbered chapters never fabricate a boundary
     * from the read count: sending boundaryChapter=<count> with an
     * AniList identity would claim a numbered position the user may
     * not have reached and pull titles/recap past their real place.
     * No recognized progress = null = honest insufficient state.
     */
    fun defaultBoundary(chapters: List<VerseRecapChapterRef>): Double? =
        progressBoundary(chapters)

    /**
     * Pure initial-boundary decision shared by every entry point.
     *
     * Reader entry ([readerEntry] true) anchors strictly before the
     * open chapter: a null/unnumbered current chapter (raw number
     * < 0), the first chapter, or no recognized previous chapter all
     * yield null (NO_PROGRESS) — never furthest progress, which could
     * spoil the open chapter after a reread or source reorder.
     *
     * Detail entry uses [requestedBoundary] when given, else progress;
     * with no recognized chapters at all there is no honest boundary
     * and the result is null regardless of the request.
     */
    fun initialBoundary(
        chapters: List<VerseRecapChapterRef>,
        readerEntry: Boolean,
        currentChapterNumber: Double?,
        requestedBoundary: Double?,
    ): Double? {
        if (availableNumbers(chapters).isEmpty()) return null
        val requested = if (readerEntry) {
            val current = currentChapterNumber ?: return null
            if (current < 0.0) return null
            boundaryBeforeChapter(chapters, current) ?: return null
        } else {
            requestedBoundary ?: defaultBoundary(chapters) ?: return null
        }
        return clampBoundary(requested, chapters)
    }

    /**
     * Reader entry boundary: the chapter before the one being read, so the
     * recap can never spoil the open chapter. Null on the first chapter.
     */
    fun boundaryBeforeChapter(
        chapters: List<VerseRecapChapterRef>,
        currentChapterNumber: Double,
    ): Double? {
        // Reader entry NEVER falls through to furthest progress: on the
        // first chapter (or an unnumbered one) there is no safe previous
        // boundary, and the caller must show NO_PROGRESS instead of
        // recapping up to a later chapter the user may have finished in
        // another session/source ordering.
        if (currentChapterNumber < 0.0) return null
        return availableNumbers(chapters)
            .lastOrNull { normalizeNumber(it) < normalizeNumber(currentChapterNumber) }
    }

    /**
     * Snaps a requested boundary down to the nearest existing chapter
     * (numbering gaps: asking for 12 in a 10, 11, 13 list lands on 11,
     * never silently including 13). Below the first chapter — or with
     * no recognized chapters at all — it returns null: there is no
     * honest numbered boundary to clamp to, and passing the request
     * through would fabricate one. The result is never above
     * [requested].
     */
    fun clampBoundary(requested: Double, chapters: List<VerseRecapChapterRef>): Double? {
        val available = availableNumbers(chapters)
        if (available.isEmpty()) return null
        // Never return a boundary above the requested one: below the
        // first existing chapter there is no safe boundary at all.
        return available.lastOrNull { normalizeNumber(it) <= normalizeNumber(requested) }
    }

    /** Next/previous existing chapter from [current]; null at the ends. */
    fun stepBoundary(
        current: Double,
        chapters: List<VerseRecapChapterRef>,
        direction: Int,
    ): Double? {
        val available = availableNumbers(chapters)
        if (available.isEmpty() || direction == 0) return null
        return if (direction > 0) {
            available.firstOrNull { it > current + EPSILON }
        } else {
            available.lastOrNull { it < current - EPSILON }
        }
    }

    /**
     * Raising the boundary above what the user finished can spoil them;
     * the UI must confirm explicitly. Lowering is always free.
     */
    fun needsSpoilerConfirm(boundary: Double, progress: Double?): Boolean =
        progress != null && boundary > progress + EPSILON

    /**
     * Chapter titles at or below [boundary] ONLY — the core spoiler rule.
     * Duplicate numbers (multiple scanlators) collapse to the first
     * non-blank title, generic blank titles drop, and when more than
     * [MAX_CHAPTER_TITLES] qualify the most recent ones win (still all
     * <= boundary). Unrecognized numbers never contribute a title: their
     * position relative to the boundary is unknowable.
     */
    fun filterChapterTitles(
        chapters: List<VerseRecapChapterRef>,
        boundary: Double,
        cap: Int = MAX_CHAPTER_TITLES,
    ): List<VerseRecapChapterTitle> {
        val byNumber = LinkedHashMap<Double, String>()
        for (chapter in chapters) {
            if (!chapter.isRecognized) continue
            if (normalizeNumber(chapter.number) > normalizeNumber(boundary)) continue
            val title = chapter.title.trim().take(MAX_TITLE_CHARS)
            if (title.isBlank()) continue
            val key = normalizeNumber(chapter.number)
            if (key !in byNumber) byNumber[key] = title
        }
        return byNumber.entries
            .sortedBy { it.key }
            .takeLast(cap.coerceAtLeast(0))
            .map { VerseRecapChapterTitle(n = it.key, title = it.value) }
    }

    /**
     * Caps Tier A dialogue: drops chapters past [boundary], merges
     * duplicates of one chapter, truncates each chapter to
     * [MAX_DIALOGUE_CHARS_PER_CHAPTER] and the whole payload to
     * [MAX_DIALOGUE_CHARS_TOTAL] / [MAX_DIALOGUE_CHAPTERS], preferring the
     * most recent chapters when space runs out (the recap's "last ended
     * with" needs them most). Returned ascending for the model.
     */
    fun capDialogue(
        entries: List<VerseRecapDialogue>,
        boundary: Double,
        perChapterCap: Int = MAX_DIALOGUE_CHARS_PER_CHAPTER,
        totalCap: Int = MAX_DIALOGUE_CHARS_TOTAL,
        maxChapters: Int = MAX_DIALOGUE_CHAPTERS,
    ): List<VerseRecapDialogue> {
        val merged = LinkedHashMap<Double, StringBuilder>()
        for (entry in entries) {
            if (entry.chapter < 0.0 || normalizeNumber(entry.chapter) > normalizeNumber(boundary)) continue
            val text = entry.text.trim()
            if (text.isBlank()) continue
            val key = normalizeNumber(entry.chapter)
            val builder = merged.getOrPut(key) { StringBuilder() }
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(text)
        }
        val capped = merged.entries
            .map { (chapter, text) ->
                VerseRecapDialogue(chapter, truncateHeadTail(text.toString(), perChapterCap))
            }
            .sortedByDescending { it.chapter }

        val kept = mutableListOf<VerseRecapDialogue>()
        var remaining = totalCap
        for (entry in capped) {
            if (kept.size >= maxChapters || remaining <= 0) break
            if (entry.text.length <= remaining) {
                kept += entry
                remaining -= entry.text.length
            } else if (remaining >= MIN_DIALOGUE_SLICE) {
                kept += entry.copy(text = truncateHeadTail(entry.text, remaining))
                remaining = 0
            }
        }
        return kept.sortedBy { it.chapter }
    }

    /**
     * Premise-only synopsis: the first paragraph only, capped at
     * [MAX_SYNOPSIS_CHARS] and cut at a sentence end when possible.
     * Provider synopses often narrate later arcs; the premise is all
     * Tier B may claim.
     */
    fun capSynopsis(synopsis: String?, cap: Int = MAX_SYNOPSIS_CHARS): String? {
        val clean = synopsis?.trim()?.takeIf { it.isNotBlank() } ?: return null
        // First paragraph only, always: later paragraphs of provider
        // synopses routinely narrate arcs past the boundary.
        val firstParagraph = clean.split(Regex("\\n\\s*\\n"), limit = 2).first().trim()
            .replace(Regex("\\s+"), " ")
        if (firstParagraph.length <= cap) return firstParagraph
        val head = firstParagraph.take(cap)
        val sentenceEnd = head.lastIndexOfAny(charArrayOf('.', '!', '?', '。', '؟'))
        return if (sentenceEnd >= cap / 2) {
            head.take(sentenceEnd + 1).trim()
        } else {
            truncateAtBoundary(firstParagraph, cap)
        }
    }

    /**
     * Characters as name + MAIN/SUPPORTING only. BACKGROUND and unknown
     * roles drop (their mere presence can spoil), names dedupe
     * case-insensitively, MAIN sorts before SUPPORTING.
     */
    fun filterCharacters(
        characters: List<VerseRecapCharacter>,
        cap: Int = MAX_CHARACTERS,
    ): List<VerseRecapCharacter> {
        val seen = HashSet<String>()
        return characters
            .mapNotNull { character ->
                val role = character.role.trim().uppercase()
                val name = character.name.trim()
                if (name.isBlank() || (role != "MAIN" && role != "SUPPORTING")) {
                    null
                } else {
                    VerseRecapCharacter(name = name, role = role)
                }
            }
            .filter { seen.add(it.name.lowercase()) }
            .sortedBy { if (it.role == "MAIN") 0 else 1 }
            .take(cap.coerceAtLeast(0))
    }

    fun capGenres(genres: List<String>, cap: Int = MAX_GENRES): List<String> =
        genres.map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(cap.coerceAtLeast(0))

    fun capHistory(history: List<VerseAskHistoryTurn>): List<VerseAskHistoryTurn> =
        history.filter { it.content.isNotBlank() }
            .takeLast(MAX_HISTORY_TURNS)
            .map { it.copy(content = it.content.trim().take(MAX_HISTORY_CHARS)) }

    /**
     * Aggregates capped per-chapter dialogue into the single wire string
     * the backend reads, each chapter headed by an English marker the
     * model can anchor on ("[Chapter 12.5]"). Ascending order; when the
     * total exceeds the backend cap the OLDEST chapters drop first (the
     * backend tail-keeps too, but sending 48k to be halved server-side
     * wastes the user's bandwidth). A single oversized chapter keeps its
     * tail, mirroring the server.
     */
    fun aggregateDialogue(
        entries: List<VerseRecapDialogue>,
        boundaryKind: String = "chapter",
        cap: Int = MAX_WIRE_DIALOGUE_CHARS,
    ): String {
        if (cap <= 0) return ""
        val label = if (boundaryKind == "episode") "Episode" else "Chapter"
        val blocks = entries
            .filter { it.text.isNotBlank() }
            .sortedBy { it.chapter }
            .map { "[%s %s]\n%s".format(label, formatBoundary(it.chapter), it.text.trim()) }
        if (blocks.isEmpty()) return ""
        val kept = mutableListOf<String>()
        var remaining = cap
        for (block in blocks.asReversed()) {
            val cost = block.length + if (kept.isEmpty()) 0 else 2
            when {
                cost <= remaining -> {
                    kept += block
                    remaining -= cost
                }

                kept.isEmpty() -> kept += block.takeLast(cap)

                else -> break
            }
        }
        return kept.asReversed().joinToString("\n\n")
    }

    /** UI length choice -> backend length enum. Unknown falls to standard. */
    fun wireLength(uiLength: String): String = when (uiLength.trim().lowercase()) {
        "short" -> "short"
        "full", "detailed" -> "detailed"
        else -> "standard"
    }

    /**
     * Evidence tier sent explicitly: A only when dialogue actually goes
     * on the wire, else B (titles + synopsis). Never C client-side: C is
     * the backend's synopsis/model-knowledge fallback, and claiming it
     * would also forfeit the shared cache the backend grants B.
     */
    fun tierForDialogue(wireDialogue: String): String =
        if (wireDialogue.isNotBlank()) "A" else "B"

    fun cleanQuestion(question: String): String =
        question.trim().take(MAX_QUESTION_CHARS)

    /**
     * Names a suggested question may mention. A recap character name
     * is NOT trusted on its own (the model can hallucinate or leak a
     * future character): it qualifies only when it is also in the
     * known characters list ([candidateNames]) or actually evidenced
     * in boundary-safe text. Candidate names always need evidence —
     * a metadata MAIN role alone never introduces a character the
     * user has not met.
     *
     * Evidence means the full name appears, or ONE distinctive token
     * (length >= 4, not a common word/title) that is unique across
     * the whole candidate set: "Jinwoo" evidences "Sung Jinwoo" only
     * when no other candidate shares that token, and a shared surname
     * mention evidences nobody. Common tokens ("dark", "king") and
     * short tokens ("Wei") never count alone.
     */
    fun evidencedNames(
        recapNames: List<String>,
        candidateNames: List<String>,
        evidenceText: String,
        cap: Int = 4,
    ): List<String> {
        val candidates = candidateNames.map { it.trim() }.filter { it.isNotBlank() }
        val candidateKeys = candidates.mapTo(HashSet()) { it.lowercase() }
        // Token -> how many distinct candidate/recap names carry it.
        // A token shared by two names cannot evidence either one.
        val allNames = (recapNames + candidates)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val tokenOwners = HashMap<String, Int>()
        for (name in allNames) {
            for (token in nameTokens(name).distinct()) {
                tokenOwners[token] = (tokenOwners[token] ?: 0) + 1
            }
        }
        val seen = HashSet<String>()
        val names = mutableListOf<String>()
        fun consider(raw: String, trustedByCharactersList: Boolean) {
            val clean = raw.trim()
            if (clean.isBlank() || !seen.add(clean.lowercase())) return
            if (trustedByCharactersList ||
                nameAppearsIn(clean, evidenceText, tokenOwners)
            ) {
                names += clean
            }
        }
        for (name in recapNames) {
            if (names.size >= cap) return names
            consider(name, trustedByCharactersList = name.trim().lowercase() in candidateKeys)
        }
        for (name in candidates) {
            if (names.size >= cap) break
            consider(name, trustedByCharactersList = false)
        }
        return names
    }

    /** Lowercase name tokens, punctuation trimmed. */
    private fun nameTokens(name: String): List<String> =
        name.split(Regex("\\s+"))
            .map { it.trim(',', '.', '(', ')', '[', ']', '"', '\'').lowercase() }
            .filter { it.isNotBlank() }

    private fun isDistinctiveToken(token: String): Boolean =
        token.length >= 4 && token !in COMMON_NAME_TOKENS

    private fun nameAppearsIn(
        name: String,
        evidenceText: String,
        tokenOwners: Map<String, Int>,
    ): Boolean {
        if (evidenceText.isBlank()) return false
        if (evidenceText.contains(name, ignoreCase = true)) return true
        // Single-token evidence: distinctive AND unique to this name
        // across the candidate set (given name or surname alike).
        return nameTokens(name)
            .filter { isDistinctiveToken(it) && tokenOwners[it] == 1 }
            .any { token ->
                Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(token) + "(?![\\p{L}\\p{N}])")
                    .containsMatchIn(evidenceText)
            }
    }

    /** Words that appear in countless names/titles; never evidence alone. */
    private val COMMON_NAME_TOKENS = setOf(
        "the", "and", "for", "with", "from", "that", "this",
        "king", "queen", "prince", "princess", "lord", "lady",
        "master", "teacher", "doctor", "captain", "elder", "young",
        "black", "white", "red", "blue", "green", "gold", "golden",
        "silver", "dark", "light", "shadow", "blade", "sword",
        "moon", "sun", "star", "fire", "water", "earth", "wind",
        "storm", "dragon", "wolf", "tiger", "lion", "bear", "fox",
        "san", "chan", "kun", "sama", "senpai", "sensei",
        "von", "van", "der", "den", "bin", "ibn",
    )

    /**
     * Answer-language normalization from a BCP-47 tag: legacy codes map
     * to modern ones (in -> id, iw -> he), Chinese keeps its script
     * (zh-Hant / zh-TW -> zh-Hant, zh-Hans / zh-CN -> zh-Hans), other
     * regions drop to the base language.
     */
    fun normalizeAnswerLang(tag: String?): String {
        val parts = tag.orEmpty().trim().replace('_', '-').split('-')
            .filter { it.isNotBlank() }
        if (parts.isEmpty()) return "en"
        val language = when (val raw = parts[0].lowercase()) {
            "in" -> "id"
            "iw" -> "he"
            "ji" -> "yi"
            else -> raw
        }
        if (language == "zh") {
            val script = parts.drop(1).firstOrNull { it.length == 4 }
                ?.lowercase()?.replaceFirstChar { it.uppercase() }
            if (script == "Hant" || script == "Hans") return "zh-$script"
            val region = parts.drop(1).firstOrNull { it.length == 2 }?.uppercase()
            return if (region in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
        }
        val script = parts.drop(1).firstOrNull { it.length == 4 }
            ?.lowercase()?.replaceFirstChar { it.uppercase() }
        return if (script != null) "$language-$script" else language
    }

    /**
     * Wire cache identity: boundary kind suffix keeps a manga and an
     * anime that share source/entry ids from colliding server-side.
     */
    fun wireWorkKey(workKey: String, boundaryKind: String): String =
        "$workKey#${if (boundaryKind == "episode") "episode" else "chapter"}"

    /**
     * Explicit-hentai verdict for recap. [isAdult] here is only ever
     * set from a confidence-3 metadata identity (callers enforce
     * that), and [genres] is the entry+identity union, so an
     * explicit tag in either list counts. Owner policy: mature,
     * ecchi, violence, 18+, strong tags alone, an NSFW source
     * alone and unknown identity are all ALLOWED; only literal
     * hentai blocks (explicit tag, or confirmed isAdult / strong
     * tag combined with an NSFW source).
     */
    fun explicitHentai(
        isAdult: Boolean?,
        genres: List<String> = emptyList(),
        sourceIsNsfw: Boolean = false,
    ): Boolean = AdultPolicy.isExplicitHentai(
        entryGenres = genres,
        metadataGenres = emptyList(),
        metadataIsAdult = isAdult == true,
        metadataConfidence = if (isAdult != null) 3 else 0,
        sourceIsNsfw = sourceIsNsfw,
    )

    /** Adult gate: explicit hentai only, below the ALL tier. */
    fun adultBlocked(
        isAdult: Boolean?,
        showAdult: Boolean,
        genres: List<String> = emptyList(),
        sourceIsNsfw: Boolean = false,
    ): Boolean = !showAdult && explicitHentai(isAdult, genres, sourceIsNsfw)

    /** True only on an explicit hentai/pornographic genre tag. */
    fun hasAdultSignal(genres: List<String>, sourceIsNsfw: Boolean): Boolean =
        AdultPolicy.hasExplicitTag(genres)

    /** Work title for the wire, capped; blank stays blank. */
    fun capWorkTitle(title: String): String =
        title.trim().take(MAX_WORK_TITLE_CHARS)

    /**
     * A response only counts when it echoes the exact requested
     * boundary. A missing boundary is a rejection, not a pass: an
     * unlabelled recap could have been generated past the boundary.
     */
    fun boundaryMatches(responseBoundary: Double?, requested: Double): Boolean =
        responseBoundary != null &&
            normalizeNumber(responseBoundary) == normalizeNumber(requested)

    /**
     * Daily-reset clamp: a reset instant absurdly far out (bad server
     * clock, hostile payload) must not park the sheet for days. Past
     * or near resets pass through; far ones clamp to now + 25h.
     */
    fun clampDailyReset(resetAtMs: Long, nowMs: Long): Long = when {
        resetAtMs <= 0L -> 0L
        resetAtMs > nowMs + MAX_DAILY_RESET_WAIT_MS -> nowMs + MAX_DAILY_RESET_WAIT_MS
        else -> resetAtMs
    }

    /** Backend evidence tier -> confidence chip: A high, B medium, C low. */
    fun confidenceFromTier(tier: String?): Confidence = when (tier?.trim()?.uppercase()) {
        "A" -> Confidence.HIGH
        "B" -> Confidence.MEDIUM
        "C" -> Confidence.LOW
        else -> Confidence.UNKNOWN
    }

    fun confidenceTier(raw: String?): Confidence = when (raw?.trim()?.lowercase()) {
        "high" -> Confidence.HIGH
        "medium", "med", "moderate" -> Confidence.MEDIUM
        "low" -> Confidence.LOW
        else -> Confidence.UNKNOWN
    }

    /**
     * Boundary label with Western digits always (app rule, even in Arabic
     * UI): 12 -> "12", 10.5 -> "10.5", 10.25 -> "10.25".
     */
    fun formatBoundary(number: Double): String {
        if (number.isNaN() || number.isInfinite()) return "0"
        val normalized = normalizeNumber(number)
        return if (abs(normalized - floor(normalized)) < EPSILON) {
            floor(normalized).toLong().toString()
        } else {
            normalized.toString().trimEnd('0').trimEnd('.')
        }
    }

    /** Rounds to 3 decimals so 10.5000001 and 10.5 are the same chapter. */
    fun normalizeNumber(number: Double): Double =
        kotlin.math.round(number * 1000.0) / 1000.0

    /**
     * Per-chapter dialogue truncation keeps head AND tail: the opening
     * sets the scene and the ending is what "last ended with" needs.
     */
    fun truncateHeadTail(text: String, cap: Int): String {
        if (cap <= 0) return ""
        if (text.length <= cap) return text
        val separator = "\n…\n"
        if (cap <= separator.length + 2) return truncateAtBoundary(text, cap)
        val budget = cap - separator.length
        val headCap = budget * 3 / 5
        val tailCap = budget - headCap
        val head = truncateAtBoundary(text.take(headCap + 200), headCap)
        val tailRaw = text.takeLast(tailCap + 200)
        val tailCut = tailRaw.indexOfAny(charArrayOf('\n', ' '))
        val tail = if (tailCut in 1..200) {
            tailRaw.drop(tailCut + 1).takeLast(tailCap).trim()
        } else {
            tailRaw.takeLast(tailCap).trim()
        }
        return head + separator + tail
    }

    private fun truncateAtBoundary(text: String, cap: Int): String {
        if (cap <= 0) return ""
        if (text.length <= cap) return text
        val head = text.take(cap)
        val cut = head.lastIndexOfAny(charArrayOf('\n', ' ', '。', '.', '!', '?', '؟'))
        return if (cut >= cap / 2) head.take(cut).trim() else head.trim()
    }

    private const val MIN_DIALOGUE_SLICE = 400
}
