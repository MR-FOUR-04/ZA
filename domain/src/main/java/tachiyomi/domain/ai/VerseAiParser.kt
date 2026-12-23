package tachiyomi.domain.ai

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Pure domain helpers for Verse AI: message segment parsing, multilingual
 * recommendation intent detection, candidate ranking, and reset-time formatting.
 */
object VerseAiParser {

    const val MAX_CANDIDATES = 40
    const val MAX_IMAGES_PER_MESSAGE = 3

    private val INLINE_MARKER_REGEX = Regex("""\[\[(CARD|SEARCH):([^\]]+)]]""")
    private val TOKEN_SPLIT_REGEX = Regex("""[^\p{L}\p{N}]+""")

    private val RECOMMENDATION_KEYWORDS = listOf(
        // English
        "recommend", "recommendation", "suggest", "similar to", "something like", "anime", "manga",
        "manhwa", "manhua", "webtoon", "read", "watch", "isekai", "shonen", "shounen",
        "seinen", "shojo", "shoujo", "murim", "regression", "hunter", "dungeon", "chapter",
        "episode", "completed", "ongoing", "action", "fantasy", "thriller", "romance",
        "cultivation", "chinese", "martial", "source", "sources",
        // Arabic
        "رشح", "اقترح", "اقتراح", "ترشيح", "أنمي", "انمي", "مانجا", "مانغا", "مانهوا",
        "مانها", "ويبتون", "أقرأ", "اقرأ", "أشاهد", "اشاهد", "أتابع", "اتابع", "مكتمل",
        "مكتملة", "شبيه", "مثل ", "يشبه", "فصل", "فصول", "حلقة", "حلقات", "أكشن", "اكشن",
        "صيني", "صينية", "كوري", "كورية", "ياباني", "يابانية", "مصدر", "مصادر", "اعمال", "أعمال",
        // French / Spanish / Portuguese / German / Italian / Turkish / Indonesian / Russian / CJK
        "recommande", "conseille", "recomienda", "parecido", "empfiehl", "consiglia",
        "öner", "rekomendasi", "посоветуй", "порекомендуй", "аниме", "манга", "манхва",
        "おすすめ", "アニメ", "マンガ", "漫画", "추천", "애니", "웹툰", "만화", "推荐", "动漫",
    )

    /**
     * Splits an AI reply containing `[[CARD:id]]` and `[[SEARCH:title]]` markers
     * into ordered text, source-card, and search-pick segments.
     */
    fun parseMessageSegments(
        reply: String,
        cards: List<VerseAiCardRef>,
    ): List<VerseAiSegment> {
        if (reply.isBlank() && cards.isEmpty()) return emptyList()
        val cardById = cards.associateBy { it.id }
        val segments = mutableListOf<VerseAiSegment>()
        val emittedIds = mutableSetOf<String>()
        val emittedSearches = mutableSetOf<String>()

        var lastIndex = 0
        for (match in INLINE_MARKER_REGEX.findAll(reply)) {
            val before = reply.substring(lastIndex, match.range.first).trim()
            if (before.isNotEmpty()) {
                segments.add(VerseAiSegment.Text(before))
            }
            val kind = match.groupValues[1]
            val value = match.groupValues[2].trim()
            if (kind == "CARD") {
                val card = cardById[value]
                if (card != null && emittedIds.add(value)) {
                    segments.add(VerseAiSegment.Card(card))
                }
            } else if (kind == "SEARCH") {
                val normalized = value.lowercase(Locale.ROOT)
                if (value.length >= 2 && emittedSearches.add(normalized)) {
                    segments.add(VerseAiSegment.SearchPick(value))
                }
            }
            lastIndex = match.range.last + 1
        }
        val tail = reply.substring(lastIndex).trim()
        if (tail.isNotEmpty()) {
            segments.add(VerseAiSegment.Text(tail))
        }

        // If the server returned validated cards that had no inline marker, append them once.
        for (card in cards) {
            if (emittedIds.add(card.id)) {
                segments.add(VerseAiSegment.Card(card))
            }
        }
        return segments
    }

    /**
     * Returns true when the user's message (or recent follow-up context) looks like a
     * request for anime/manga/manhwa/manhua recommendations or title discovery.
     */
    fun detectRecommendationIntent(
        userMessage: String,
        recentUserMessages: List<String> = emptyList(),
    ): Boolean {
        val normalized = userMessage.lowercase(Locale.ROOT).trim()
        if (normalized.isEmpty()) return false
        if (RECOMMENDATION_KEYWORDS.any { normalized.contains(it) }) return true
        // Short follow-ups (e.g. "ولحين", "more", "what about now") inherit recent rec intent
        if (normalized.length <= 60 && recentUserMessages.isNotEmpty()) {
            return recentUserMessages.takeLast(2).any { prev ->
                val p = prev.lowercase(Locale.ROOT)
                RECOMMENDATION_KEYWORDS.any { p.contains(it) }
            }
        }
        return false
    }

    /**
     * Ranks and deduplicates candidates from the user's installed sources and library,
     * keeping at most [limit] best matches for the prompt context.
     */
    fun rankCandidates(
        query: String,
        candidates: List<VerseAiCandidate>,
        limit: Int = MAX_CANDIDATES,
    ): List<VerseAiCandidate> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val queryTokens = query
            .lowercase(Locale.ROOT)
            .split(TOKEN_SPLIT_REGEX)
            .filter { it.length >= 2 }
            .toSet()

        val seenTitles = mutableSetOf<String>()
        val deduped = candidates.filter { c ->
            val key = "${c.type.lowercase(Locale.ROOT)}::${c.title.lowercase(Locale.ROOT).trim()}"
            c.title.isNotBlank() && seenTitles.add(key)
        }

        if (queryTokens.isEmpty()) {
            return deduped.take(limit)
        }

        return deduped
            .sortedByDescending { candidate ->
                val titleLower = candidate.title.lowercase(Locale.ROOT)
                val genresLower = candidate.genres.joinToString(" ").lowercase(Locale.ROOT)
                val typeLower = candidate.type.lowercase(Locale.ROOT)
                var score = 0
                for (tok in queryTokens) {
                    if (titleLower.contains(tok)) score += 6
                    if (genresLower.contains(tok)) score += 4
                    if (typeLower.contains(tok)) score += 3
                }
                if (candidate.localId != null) score += 1
                score
            }
            .take(limit)
    }

    /**
     * Formats an epoch-ms UTC reset timestamp in the user's local timezone as a short time
     * string (e.g., "01:00" or "1:00 AM") for the daily-limit notice.
     */
    fun formatResetTimeLocal(
        resetAtEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        if (resetAtEpochMs <= 0L) return "00:00"
        val zoned = Instant.ofEpochMilli(resetAtEpochMs).atZone(zoneId)
        val formatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        return formatter.format(zoned)
    }
}
