package tachiyomi.domain.work

import io.kotest.matchers.shouldBe
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import org.junit.jupiter.api.Test
import tachiyomi.domain.work.model.ManualMatchIdentity
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.TitleNormalizer
import tachiyomi.domain.work.model.UnifiedSearchLanguage
import tachiyomi.domain.work.model.UnifiedSearchRules
import tachiyomi.domain.work.model.WorkType

class WorkIdentityTest {

    @Test
    fun `normalization folds case accents and punctuation`() {
        TitleNormalizer.normalize("Solo Leveling: Ragnarök!") shouldBe "solo leveling ragnarok"
        TitleNormalizer.normalize("  ONE   PIECE ") shouldBe "one piece"
    }

    @Test
    fun `normalization folds Arabic letters and drops the article`() {
        TitleNormalizer.normalize("المدرسة") shouldBe TitleNormalizer.normalize("مدرسه")
        TitleNormalizer.normalize("الفتى") shouldBe TitleNormalizer.normalize("فتي")
        TitleNormalizer.normalize("إمبراطور") shouldBe TitleNormalizer.normalize("امبراطور")
    }

    @Test
    fun `match score ranks exact above prefix above containment`() {
        TitleNormalizer.matchScore("One Piece", "One Piece") shouldBe 3
        TitleNormalizer.matchScore("One Piece", "One Piece Film Red") shouldBe 2
        TitleNormalizer.matchScore("Piece", "One Piece") shouldBe 1
        TitleNormalizer.matchScore("Naruto", "One Piece") shouldBe 0
    }

    @Test
    fun `confident score rejects a longer franchise title`() {
        TitleNormalizer.confidentScore("Naruto", listOf("Naruto Shippuden")) shouldBe null
        TitleNormalizer.confidentScore("Naruto Shippuden", listOf("Naruto")) shouldBe null
    }

    @Test
    fun `confident score rejects a bare trailing numeral mismatch`() {
        TitleNormalizer.confidentScore("Solo Leveling 2", listOf("Solo Leveling")) shouldBe null
        TitleNormalizer.confidentScore("Solo Leveling", listOf("Solo Leveling 2")) shouldBe null
        TitleNormalizer.confidentScore("Solo Leveling 2", listOf("Solo Leveling 3")) shouldBe null
    }

    @Test
    fun `confident score rejects a final season mismatch`() {
        TitleNormalizer.confidentScore(
            "Attack on Titan",
            listOf("Attack on Titan Final Season"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Attack on Titan Final Season",
            listOf("Attack on Titan"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Attack on Titan Season 2",
            listOf("Attack on Titan Season 3"),
        ) shouldBe null
    }

    @Test
    fun `confident score rejects a roman numeral mismatch`() {
        TitleNormalizer.confidentScore("Shadow II", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow II")) shouldBe null
        TitleNormalizer.confidentScore("Shadow III", listOf("Shadow II")) shouldBe null
    }

    @Test
    fun `confident score rejects bare ordinal and side installment words`() {
        // A bare ordinal with no kind word numbers the installment:
        // "…Another World 2nd" is not the base work.
        TitleNormalizer.confidentScore(
            "Summoned to Another World 2nd",
            listOf("Summoned to Another World"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Summoned to Another World",
            listOf("Summoned to Another World 2nd"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Summoned to Another World 3rd",
            listOf("Summoned to Another World 2nd"),
        ) shouldBe null
        // "EX" and "Zero" name side installments, never the base work.
        TitleNormalizer.confidentScore(
            "Summoned to Another World EX",
            listOf("Summoned to Another World"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Summoned to Another World",
            listOf("Summoned to Another World EX"),
        ) shouldBe null
        val slime = "That Time I Got Reincarnated as a Slime"
        TitleNormalizer.confidentScore("$slime Zero", listOf(slime)) shouldBe null
        TitleNormalizer.confidentScore(slime, listOf("$slime Zero")) shouldBe null
    }

    @Test
    fun `confident score keeps exact matches at three`() {
        TitleNormalizer.confidentScore("Naruto", listOf("Naruto")) shouldBe 3
        TitleNormalizer.confidentScore("Solo Leveling 2", listOf("Solo Leveling 2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow II", listOf("Shadow II")) shouldBe 3
        TitleNormalizer.confidentScore(
            "Attack on Titan Final Season",
            listOf("Attack on Titan Final Season"),
        ) shouldBe 3
    }

    @Test
    fun `confident score rejects movie and format installment mismatches`() {
        val slime = "That Time I Got Reincarnated as a Slime"
        TitleNormalizer.confidentScore(slime, listOf("$slime Movie")) shouldBe null
        TitleNormalizer.confidentScore("$slime Movie", listOf(slime)) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow OVA")) shouldBe null
        TitleNormalizer.confidentScore("Shadow OVA", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow ONA")) shouldBe null
        TitleNormalizer.confidentScore("Shadow ONA", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow Special")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Special", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Naruto", listOf("Naruto Gaiden")) shouldBe null
        TitleNormalizer.confidentScore("Naruto Gaiden", listOf("Naruto")) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow Recap")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Recap", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Movie", listOf("Shadow Movie 2")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Movie 2", listOf("Shadow Movie")) shouldBe null
    }

    @Test
    fun `confident score unifies installment spellings of the same work`() {
        TitleNormalizer.confidentScore(
            "Solo Leveling Season 2",
            listOf("Solo Leveling 2nd Season"),
        ) shouldBe 3
        TitleNormalizer.confidentScore(
            "Solo Leveling 2nd Season",
            listOf("Solo Leveling Season 2"),
        ) shouldBe 3
        TitleNormalizer.confidentScore("Shadow S2", listOf("Shadow Season 2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow Season 2", listOf("Shadow S2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow 2", listOf("Shadow II")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow II", listOf("Shadow 2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow Season2", listOf("Shadow Season 2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow Season 2", listOf("Shadow Season2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow Season II", listOf("Shadow Season 2")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow Vol 2", listOf("Shadow Volume 2")) shouldBe 3
        // A bare ordinal numbers the installment like a bare numeral
        // or roman numeral, so the spellings unify.
        TitleNormalizer.confidentScore("Shadow 2nd", listOf("Shadow II")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow II", listOf("Shadow 2nd")) shouldBe 3
        TitleNormalizer.confidentScore("Shadow 2nd", listOf("Shadow 2")) shouldBe 3
    }

    @Test
    fun `confident score still rejects the attack suite after unification`() {
        TitleNormalizer.confidentScore("Jujutsu Kaisen 0", listOf("Jujutsu Kaisen")) shouldBe null
        TitleNormalizer.confidentScore("Jujutsu Kaisen", listOf("Jujutsu Kaisen 0")) shouldBe null
        TitleNormalizer.confidentScore(
            "Hunter x Hunter 2011",
            listOf("Hunter x Hunter"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Hunter x Hunter",
            listOf("Hunter x Hunter 2011"),
        ) shouldBe null
        TitleNormalizer.confidentScore("Shadow Part 2", listOf("Shadow Season 2")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Season 2", listOf("Shadow Part 2")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Season2", listOf("Shadow")) shouldBe null
        TitleNormalizer.confidentScore("Shadow", listOf("Shadow Season2")) shouldBe null
        TitleNormalizer.confidentScore("Shadow S3", listOf("Shadow Season 2")) shouldBe null
        TitleNormalizer.confidentScore("Shadow Cour 2", listOf("Shadow Season 2")) shouldBe null
    }

    @Test
    fun `confident score survives unparseable installment numbers`() {
        TitleNormalizer.confidentScore(
            "Shadow S999999999999",
            listOf("Shadow Season 2"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Shadow Season 999999999999",
            listOf("Shadow Season 2"),
        ) shouldBe null
        TitleNormalizer.confidentScore(
            "Shadow S999999999999",
            listOf("Shadow S999999999999"),
        ) shouldBe 3
    }

    @Test
    fun `confident score allows a guarded near-identical prefix`() {
        // The prefix must end at a token boundary: whole tokens
        // agree and only a short trailing token differs.
        TitleNormalizer.confidentScore(
            "abcdefghij klmnopqr",
            listOf("abcdefghij klmnopqr s"),
        ) shouldBe 2
        TitleNormalizer.confidentScore(
            "abcdefghij klmnopqr s",
            listOf("abcdefghij klmnopqr"),
        ) shouldBe 2
    }

    @Test
    fun `confident score rejects franchise suffix installments`() {
        // Long titles where the length guard alone would pass:
        // only the installment markers reject these, in both
        // directions. "Tales", "Chronicles", "Returns", and
        // "Side Story" name companion or sequel works, never the
        // base work.
        val base = "alpha bravo charlie delta echo foxtrot golf hotel india juliet"
        for (suffix in listOf("Tales", "Chronicles", "Returns", "Side Story")) {
            TitleNormalizer.confidentScore(base, listOf("$base $suffix")) shouldBe null
            TitleNormalizer.confidentScore("$base $suffix", listOf(base)) shouldBe null
        }
        val slime = "That Time I Got Reincarnated as a Slime"
        TitleNormalizer.confidentScore(slime, listOf("$slime Tales")) shouldBe null
        TitleNormalizer.confidentScore("$slime Tales", listOf(slime)) shouldBe null
        // The suffixed work still matches itself exactly.
        TitleNormalizer.confidentScore("$base Tales", listOf("$base Tales")) shouldBe 3
        TitleNormalizer.confidentScore("$base Side Story", listOf("$base Side Story")) shouldBe 3
    }

    @Test
    fun `confident score rejects a glued sidestory suffix`() {
        // "Sidestory" as one token names the same side installment
        // as the "Side Story" pair: the length guard passes on
        // these long titles, so only the marker guard can reject.
        val base = "alpha bravo charlie delta echo foxtrot golf hotel india juliet kilo"
        TitleNormalizer.confidentScore(base, listOf("$base Sidestory")) shouldBe null
        TitleNormalizer.confidentScore("$base Sidestory", listOf(base)) shouldBe null
        // The glued and pair spellings are the same work.
        TitleNormalizer.confidentScore(
            "$base Sidestory",
            listOf("$base Side Story"),
        ) shouldBe 3
        TitleNormalizer.confidentScore(
            "$base Side Story",
            listOf("$base Sidestory"),
        ) shouldBe 3
        // The glued title still matches itself exactly.
        TitleNormalizer.confidentScore("$base Sidestory", listOf("$base Sidestory")) shouldBe 3
    }

    @Test
    fun `confident score counts repeated marker words`() {
        // The base already carries "Tales", so a set comparison
        // would see the same markers on both sides and let the
        // added installment word through. Counts must differ.
        val base = "tales alpha bravo charlie delta echo foxtrot golf"
        TitleNormalizer.confidentScore(base, listOf("$base Tales")) shouldBe null
        TitleNormalizer.confidentScore("$base Tales", listOf(base)) shouldBe null
        // A guarded near-identical prefix still fires when the
        // marker counts truly agree.
        TitleNormalizer.confidentScore(base, listOf("$base s")) shouldBe 2
        TitleNormalizer.confidentScore("$base s", listOf(base)) shouldBe 2
        // Self-matches stay exact either way.
        TitleNormalizer.confidentScore(base, listOf(base)) shouldBe 3
        TitleNormalizer.confidentScore("$base Tales", listOf("$base Tales")) shouldBe 3
    }

    @Test
    fun `blank titles are unprovable by title`() {
        // No title text means nothing to validate against: search
        // can never confirm, whatever the candidate.
        TitleNormalizer.confidentScore("", listOf("Alpha")) shouldBe null
        TitleNormalizer.confidentScore("   ", listOf("Alpha")) shouldBe null
        TitleNormalizer.confidentScore("Alpha", listOf("")) shouldBe null
        // The blank title key carries no title information, so key
        // equality alone proves nothing — not for a legacy record,
        // and not for an identity-less caller.
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey(""),
            recordedSourceId = null,
            recordedEntryUrl = null,
            currentTitleKey = mangaKey(""),
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe 0
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey(""),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey(""),
            entrySourceId = null,
            entryUrl = null,
        ) shouldBe 0
        ManualMatchIdentity.provesIdentity(
            recordedTitleKey = mangaKey(""),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey(""),
            entrySourceId = 2L,
            entryUrl = "/beta",
        ) shouldBe false
        // A proven record bound to this exact entry still confirms
        // a blank title: the user's own tap is the proof.
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey(""),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey(""),
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe 2
    }

    @Test
    fun `confident score rejects glued numeral suffixes`() {
        // A numeral glued onto the last token names an installment:
        // the prefix ends mid-token, so it is not a guarded prefix
        // of the base title in either direction.
        TitleNormalizer.confidentScore("Solo Leveling", listOf("Solo Leveling2")) shouldBe null
        TitleNormalizer.confidentScore("Solo Leveling2", listOf("Solo Leveling")) shouldBe null
        val base = "alpha bravo charlie delta echo foxtrot golf hotel india juliet"
        TitleNormalizer.confidentScore(base, listOf("${base}2")) shouldBe null
        TitleNormalizer.confidentScore("${base}2", listOf(base)) shouldBe null
        // A glued letter suffix is not a token-boundary prefix
        // either: near-identical spellings differ by whole tokens.
        TitleNormalizer.confidentScore("abcdefghij", listOf("abcdefghijk")) shouldBe null
        TitleNormalizer.confidentScore("abcdefghijk", listOf("abcdefghij")) shouldBe null
        // The glued title still matches itself exactly.
        TitleNormalizer.confidentScore("Solo Leveling2", listOf("Solo Leveling2")) shouldBe 3
    }

    // Manual-match proof fixtures: entry A (source 1) was manually
    // matched to work W under the title "Alpha"; entry B (source 2)
    // is a different entry whose stored id was poisoned to W by a
    // legacy fuzzy persist. Keys mirror the service's title keys.
    private fun mangaKey(title: String): String = "manga-${TitleNormalizer.normalize(title)}"

    @Test
    fun `manual match proof rejects a poisoned stored id from another entry`() {
        // B opens carrying W's id: the record belongs to A, so the
        // by-id proof fails closed instead of confirming B as W.
        ManualMatchIdentity.provesIdentity(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Beta"),
            entrySourceId = 2L,
            entryUrl = "/beta",
        ) shouldBe false
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Beta"),
            entrySourceId = 2L,
            entryUrl = "/beta",
        ) shouldBe 0
    }

    @Test
    fun `manual match proof survives a source title rename via identity`() {
        // A was renamed after confirming: identity still proves the
        // match, at the strongest rank, so the record can re-key.
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Alpha Kai"),
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe 2
        ManualMatchIdentity.canRekey(
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe true
    }

    @Test
    fun `manual match proof trusts a legacy record under its recorded title and backfills`() {
        // A legacy record has no identity: under its recorded title
        // it proves, and its first proven caller may backfill.
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = null,
            recordedEntryUrl = null,
            currentTitleKey = mangaKey("Alpha"),
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe 1
        ManualMatchIdentity.canRekey(
            recordedSourceId = null,
            recordedEntryUrl = null,
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe true
        // A rename before that first load fails closed to the
        // manual prompt instead of guessing.
        ManualMatchIdentity.provesIdentity(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = null,
            recordedEntryUrl = null,
            currentTitleKey = mangaKey("Alpha Kai"),
            entrySourceId = 1L,
            entryUrl = "/alpha",
        ) shouldBe false
    }

    @Test
    fun `manual match proof never cross-confirms a same-title different entry`() {
        // B shares A's normalized title but is a different entry:
        // the matching title key does not override the identity
        // mismatch, and B cannot rekey A's record.
        ManualMatchIdentity.provesIdentity(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Alpha"),
            entrySourceId = 2L,
            entryUrl = "/alpha",
        ) shouldBe false
        ManualMatchIdentity.canRekey(
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            entrySourceId = 2L,
            entryUrl = "/alpha",
        ) shouldBe false
        // A caller with no entry identity relies on the title it
        // supplied: the recorded title proves, another title does
        // not.
        ManualMatchIdentity.proofRank(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Alpha"),
            entrySourceId = null,
            entryUrl = null,
        ) shouldBe 1
        ManualMatchIdentity.provesIdentity(
            recordedTitleKey = mangaKey("Alpha"),
            recordedSourceId = 1L,
            recordedEntryUrl = "/alpha",
            currentTitleKey = mangaKey("Beta"),
            entrySourceId = null,
            entryUrl = null,
        ) shouldBe false
    }

    @Test
    fun `exact match uses normalized titles`() {
        TitleNormalizer.isExactMatch("solo leveling", listOf("Solo Leveling", "Na Honjaman Level-Up")) shouldBe true
        TitleNormalizer.isExactMatch("Solo Leveling Ragnarok", listOf("Solo Leveling")) shouldBe false
    }

    @Test
    fun `work type maps AniList fields`() {
        WorkType.fromAniList("ANIME", "TV", "JP") shouldBe WorkType.ANIME
        WorkType.fromAniList("MANGA", "MANGA", "KR") shouldBe WorkType.MANHWA
        WorkType.fromAniList("MANGA", "MANGA", "CN") shouldBe WorkType.MANHUA
        WorkType.fromAniList("MANGA", "NOVEL", "JP") shouldBe WorkType.NOVEL
        WorkType.fromAniList("MANGA", "MANGA", "JP") shouldBe WorkType.MANGA
        WorkType.fromAniList(null, null, null) shouldBe WorkType.OTHER
    }

    @Test
    fun `relation kinds map from AniList strings`() {
        RelationKind.fromAniList("SEQUEL") shouldBe RelationKind.SEQUEL
        RelationKind.fromAniList("ADAPTATION") shouldBe RelationKind.ADAPTATION
        RelationKind.fromAniList("SOURCE") shouldBe RelationKind.OTHER
        RelationKind.fromAniList(null) shouldBe RelationKind.OTHER
    }

    @Test
    fun `language tabs filter source languages`() {
        UnifiedSearchLanguage.ALL.includes("ar") shouldBe true
        UnifiedSearchLanguage.ALL.includes("ja") shouldBe true
        UnifiedSearchLanguage.ARABIC.includes("ar") shouldBe true
        UnifiedSearchLanguage.ARABIC.includes("en") shouldBe false
        UnifiedSearchLanguage.ENGLISH.includes("EN") shouldBe true
        UnifiedSearchLanguage.ENGLISH.includes("ar") shouldBe false
    }

    @Test
    fun `manga source visibility follows the content tier`() {
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.SAFE,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe false
        UnifiedSearchRules.isMangaSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.ALL,
        ) shouldBe true
        // Unknown warning fails closed: hidden below ALL, never
        // visible on a guess. The local source is whitelisted.
        UnifiedSearchRules.isMangaSourceVisible(null, MangaContentTier.SAFE_ONLY) shouldBe false
        UnifiedSearchRules.isMangaSourceVisible(null, MangaContentTier.SAFE_AND_MIXED) shouldBe false
        UnifiedSearchRules.isMangaSourceVisible(null, MangaContentTier.ALL) shouldBe true
        UnifiedSearchRules.isMangaSourceVisible(
            null,
            MangaContentTier.SAFE_ONLY,
            isLocalSource = true,
        ) shouldBe true
    }

    @Test
    fun `anime source visibility follows the content tier`() {
        UnifiedSearchRules.isAnimeSourceVisible(
            MangaContentWarning.SAFE,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe true
        // MIXED anime participates at SAFE_ONLY, like manga.
        UnifiedSearchRules.isAnimeSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe true
        UnifiedSearchRules.isAnimeSourceVisible(
            MangaContentWarning.MIXED,
            MangaContentTier.SAFE_AND_MIXED,
        ) shouldBe true
        UnifiedSearchRules.isAnimeSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.SAFE_ONLY,
        ) shouldBe false
        UnifiedSearchRules.isAnimeSourceVisible(
            MangaContentWarning.NSFW,
            MangaContentTier.ALL,
        ) shouldBe true
        // Unknown warning fails closed; the local source is whitelisted.
        UnifiedSearchRules.isAnimeSourceVisible(null, MangaContentTier.SAFE_ONLY) shouldBe false
        UnifiedSearchRules.isAnimeSourceVisible(null, MangaContentTier.ALL) shouldBe true
        UnifiedSearchRules.isAnimeSourceVisible(
            null,
            MangaContentTier.SAFE_ONLY,
            isLocalSource = true,
        ) shouldBe true
    }

    @Test
    fun `exact match indices find normalized matches only`() {
        val items = listOf("Solo Leveling", "Solo Leveling: Ragnarok", "Tower of God")
        UnifiedSearchRules.exactMatchIndices(items, listOf("solo leveling")) shouldBe setOf(0)
        UnifiedSearchRules.exactMatchIndices(items, emptyList()) shouldBe emptySet()
    }
}
