package eu.kanade.tachiyomi.ui.recap

import android.content.Context
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import eu.kanade.tachiyomi.data.backend.VerseAskWorkResult
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import eu.kanade.tachiyomi.data.backend.VerseRecapResult
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.ai.VerseAskHistoryTurn
import tachiyomi.domain.ai.VerseAskWorkRequest
import tachiyomi.domain.ai.VerseRecapCharacter
import tachiyomi.domain.ai.VerseRecapContent
import tachiyomi.domain.ai.VerseRecapDialogue
import tachiyomi.domain.ai.VerseRecapLogic
import tachiyomi.domain.ai.VerseRecapRequest
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.security.MessageDigest
import java.util.Locale

/** One Q&A exchange, tagged with the boundary it was answered under. */
data class RecapAskTurn(
    val question: String,
    val answer: String,
    val spoilerRefusal: Boolean,
    val confidence: VerseRecapLogic.Confidence,
    val cacheKey: String? = null,
    /** Spoiler boundary at ask time; lowering below it drops the turn. */
    val boundary: Double = 0.0,
)

enum class RecapPhase {
    LOADING_WORK,
    SIGN_IN,
    ADULT_BLOCKED,
    NO_PROGRESS,
    READY_TO_GENERATE,
    GENERATING,
    RECAP,
    INSUFFICIENT,
    DAILY_LIMIT,
    RATE_LIMITED,

    /** 400 invalid_request: distinct state, retrying verbatim is futile. */
    INVALID_REQUEST,
    UNAVAILABLE,
}

data class RecapSheetState(
    val phase: RecapPhase = RecapPhase.LOADING_WORK,
    val input: RecapWorkInput,
    val boundary: Double = 0.0,
    val length: String = "short",
    val recap: VerseRecapContent? = null,
    /** Boundary/length the shown recap was actually generated at. */
    val recapBoundary: Double? = null,
    val recapLength: String? = null,
    val confidence: VerseRecapLogic.Confidence = VerseRecapLogic.Confidence.UNKNOWN,
    val cached: Boolean = false,
    val cacheKey: String? = null,
    val generationsRemaining: Int? = null,
    val asksRemaining: Int? = null,
    val resetAtMs: Long = 0L,
    /** Generate stays gated until this instant (rate/daily backoff). */
    val retryNotBeforeMs: Long = 0L,
    /** Error shown as a banner over a retained recap, if any. */
    val errorBanner: RecapPhase? = null,
    val turns: List<RecapAskTurn> = emptyList(),
    val asking: Boolean = false,
    val askError: RecapPhase? = null,
    val askRetryNotBeforeMs: Long = 0L,
    val feedbackSent: Set<String> = emptySet(),
    /** Names evidenced at [suggestedNamesBoundary]; hidden below it. */
    val suggestedNames: List<String> = emptyList(),
    val suggestedNamesBoundary: Double? = null,
) {
    val progressBoundary: Double? get() = input.progressBoundary
    val isEpisode: Boolean get() = input.boundaryKind == "episode"

    /** Boundary/length moved away from the generated recap's settings. */
    val stale: Boolean
        get() = recap != null &&
            (
                recapBoundary == null ||
                    VerseRecapLogic.normalizeNumber(recapBoundary) !=
                    VerseRecapLogic.normalizeNumber(boundary) ||
                    recapLength != length
                )

    val visibleSuggestedNames: List<String>
        get() = if (
            suggestedNamesBoundary != null &&
            VerseRecapLogic.normalizeNumber(boundary) >=
            VerseRecapLogic.normalizeNumber(suggestedNamesBoundary)
        ) {
            suggestedNames
        } else {
            emptyList()
        }
}

/**
 * Sheet-scoped model: loads reader-entry work data, assembles
 * boundary-filtered evidence, and drives recap + Q&A calls.
 *
 * Discipline enforced here:
 * - Opening the sheet never generates (no quota charge on open); the
 *   first generation requires an explicit tap, including after sign-in.
 * - The adult gate is explicit-hentai only: mature/unknown works
 *   generate below ALL, and generate/ask/feedback all re-check it.
 *   The wire carries isAdult (explicit verdict) + adultAllowed
 *   (ALL tier only) so the server enforces the same gate.
 * - Every completion is generation-token checked and its boundary
 *   validated; moving the boundary cancels in-flight work and drops
 *   Q&A turns answered above the new boundary.
 * - Errors never destroy a shown recap: they surface as a banner over
 *   it, honoring server retryAfter/reset instants.
 */
class RecapSheetModel(
    initialInput: RecapWorkInput,
    private val showAdult: Boolean,
    context: Context,
    private val api: VerseBackendApi = Injekt.get(),
    val authManager: VerseAuthManager = Injekt.get(),
    private val getChapters: GetChaptersByMangaId = Injekt.get(),
    private val metadataService: WorkMetadataService = Injekt.get(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val dialogueSource = RecapDialogueSource(context)

    /**
     * SHA-256 hex of ANDROID_ID for the X-Verse-Device header (backend
     * buckets recap/ask quota per user AND device). Null — header
     * omitted entirely — when the id is blank or a known placeholder:
     * hashing "unknown" would bucket every such device together.
     */
    private val deviceIdHash: String? = run {
        val raw = runCatching {
            Settings.Secure.getString(
                context.applicationContext.contentResolver,
                Settings.Secure.ANDROID_ID,
            )
        }.getOrNull()?.trim().orEmpty()
        if (raw.isBlank() || raw.equals("unknown", ignoreCase = true) ||
            raw == "9774d56d682e549c" || raw.all { it == '0' }
        ) {
            null
        } else {
            MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }

    /** Answer language follows the app locale, falling back to device. */
    val answerLang: String = VerseRecapLogic.normalizeAnswerLang(
        AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag()
            ?: Locale.getDefault().toLanguageTag(),
    )

    private val _state = MutableStateFlow(RecapSheetState(input = initialInput))
    val state: StateFlow<RecapSheetState> = _state.asStateFlow()

    private var generateJob: Job? = null
    private var askJob: Job? = null
    private var started = false

    /** Monotonic tokens: stale completions can never land. */
    private var generationToken = 0
    private var askToken = 0

    /** Tier A evidence cache per work+boundary+language. */
    private val dialogueCache = mutableMapOf<String, List<VerseRecapDialogue>>()

    fun start() {
        if (started) return
        started = true
        scope.launch {
            var input = _state.value.input
            if (input.needsLoad) {
                input = loadWork(input)
            }
            val boundary = initialBoundary(input)
            _state.update {
                it.copy(
                    input = input,
                    boundary = boundary ?: 0.0,
                    phase = when {
                        input.adultBlocked(showAdult) -> RecapPhase.ADULT_BLOCKED

                        // Read chapters exist but none carry a number:
                        // no honest boundary can be sent, so this is
                        // insufficient evidence, not "no progress" and
                        // never a fabricated read-count boundary.
                        boundary == null && !input.readerEntry &&
                            input.readCount >= 1 &&
                            VerseRecapLogic.availableNumbers(input.chapters).isEmpty() ->
                            RecapPhase.INSUFFICIENT

                        boundary == null -> RecapPhase.NO_PROGRESS

                        authManager.state.value !is VerseAuthState.SignedIn ->
                            RecapPhase.SIGN_IN

                        // No auto-generate on open: quota is charged
                        // only on an explicit Generate tap.
                        else -> RecapPhase.READY_TO_GENERATE
                    },
                )
            }
            // Sign-in completing inside the sheet returns to the
            // Generate button; it does not spend quota by itself.
            authManager.state.collect { auth ->
                val current = _state.value
                if (auth is VerseAuthState.SignedIn && current.phase == RecapPhase.SIGN_IN) {
                    _state.update {
                        it.copy(
                            phase = if (it.recap != null) {
                                RecapPhase.RECAP
                            } else {
                                RecapPhase.READY_TO_GENERATE
                            },
                        )
                    }
                } else if (auth !is VerseAuthState.SignedIn &&
                    current.phase != RecapPhase.ADULT_BLOCKED &&
                    current.phase != RecapPhase.NO_PROGRESS &&
                    current.phase != RecapPhase.LOADING_WORK &&
                    current.phase != RecapPhase.SIGN_IN
                ) {
                    generationToken++
                    askToken++
                    generateJob?.cancel()
                    askJob?.cancel()
                    _state.update { it.copy(phase = RecapPhase.SIGN_IN, asking = false) }
                }
            }
        }
    }

    fun close() {
        generationToken++
        askToken++
        scope.cancel()
    }

    private suspend fun loadWork(input: RecapWorkInput): RecapWorkInput {
        val chapters = try {
            getChapters.await(input.mangaId, applyScanlatorFilter = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        val result = try {
            metadataService.getMetadataResult(
                title = input.title,
                isAnime = input.boundaryKind == "episode",
                anilistId = input.anilistId,
                entrySourceId = input.sourceId,
                entryUrl = input.mangaUrl,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        // Identity claims only from confidence 3; a confidence-2
        // neighbor proves nothing about adult status or synopsis.
        val metadata = (result as? WorkMetadataService.MetadataResult.Success)
            ?.metadata?.takeIf { it.matchConfidence == 3 }
        val identityResolved = result is WorkMetadataService.MetadataResult.Success ||
            result is WorkMetadataService.MetadataResult.NoMatch
        return input.copy(
            chapters = chapters.toRecapChapterRefs(),
            needsLoad = false,
            anilistId = metadata?.anilistId ?: input.anilistId,
            identityHighConfidence = metadata?.anilistId != null,
            titleVariants = metadata?.titleVariants.orEmpty()
                .filter { it.isNotBlank() && !it.equals(input.title, ignoreCase = true) }
                .distinct()
                .take(6),
            type = metadata?.type?.name?.lowercase() ?: input.type,
            synopsis = input.synopsis?.takeIf { it.isNotBlank() } ?: metadata?.description,
            // Union: an adult tag in either list must reach the gate.
            genres = (input.genres + metadata?.genres.orEmpty()).distinct(),
            characters = metadata?.characters.orEmpty().mapNotNull { character ->
                character.role?.let { VerseRecapCharacter(name = character.name, role = it) }
            },
            isAdult = metadata?.isAdult,
            identityResolved = identityResolved,
        )
    }

    private fun initialBoundary(input: RecapWorkInput): Double? =
        // Pure decision (unit-tested): reader entry with a null or
        // unnumbered (-1) open chapter is NO_PROGRESS, never a fall
        // through to furthest progress; unnumbered libraries get no
        // fabricated boundary either.
        VerseRecapLogic.initialBoundary(
            chapters = input.chapters,
            readerEntry = input.readerEntry,
            currentChapterNumber = input.currentChapterNumber,
            requestedBoundary = input.initialBoundary,
        )

    /** Stepper move; returns the target so the UI can confirm spoilers first. */
    fun stepTarget(direction: Int): Double? =
        VerseRecapLogic.stepBoundary(_state.value.boundary, _state.value.input.chapters, direction)

    fun applyBoundary(boundary: Double) {
        val clamped = VerseRecapLogic.clampBoundary(boundary, _state.value.input.chapters)
            ?: return
        if (VerseRecapLogic.normalizeNumber(clamped) ==
            VerseRecapLogic.normalizeNumber(_state.value.boundary)
        ) {
            return
        }
        generationToken++
        askToken++
        generateJob?.cancel()
        askJob?.cancel()
        _state.update { current ->
            current.copy(
                boundary = clamped,
                asking = false,
                askError = null,
                errorBanner = null,
                retryNotBeforeMs = 0L,
                // Turns answered above the new boundary may spoil it.
                turns = current.turns.filter {
                    VerseRecapLogic.normalizeNumber(it.boundary) <=
                        VerseRecapLogic.normalizeNumber(clamped)
                },
                phase = when (current.phase) {
                    RecapPhase.GENERATING,
                    RecapPhase.INSUFFICIENT,
                    RecapPhase.DAILY_LIMIT,
                    RecapPhase.RATE_LIMITED,
                    RecapPhase.INVALID_REQUEST,
                    RecapPhase.UNAVAILABLE,
                    -> if (current.recap != null) {
                        RecapPhase.RECAP
                    } else {
                        RecapPhase.READY_TO_GENERATE
                    }

                    else -> current.phase
                },
            )
        }
    }

    fun setLength(length: String) {
        if (length == _state.value.length) return
        _state.update { current ->
            current.copy(
                length = length,
                errorBanner = null,
                // Switching back to the generated length reuses the
                // cached recap on screen: stale clears by derivation.
                phase = if (current.phase == RecapPhase.INVALID_REQUEST) {
                    if (current.recap != null) {
                        RecapPhase.RECAP
                    } else {
                        RecapPhase.READY_TO_GENERATE
                    }
                } else {
                    current.phase
                },
            )
        }
    }

    fun generate() {
        val current = _state.value
        if (current.input.adultBlocked(showAdult)) {
            _state.update { it.copy(phase = RecapPhase.ADULT_BLOCKED) }
            return
        }
        if (current.phase == RecapPhase.NO_PROGRESS ||
            current.phase == RecapPhase.LOADING_WORK ||
            current.phase == RecapPhase.INVALID_REQUEST ||
            current.phase == RecapPhase.GENERATING ||
            // No honest numbered boundary: never send boundary 0 or a
            // fabricated count to the backend.
            current.boundary <= 0.0
        ) {
            return
        }
        if (System.currentTimeMillis() < current.retryNotBeforeMs) return
        if (authManager.state.value !is VerseAuthState.SignedIn) {
            _state.update { it.copy(phase = RecapPhase.SIGN_IN) }
            return
        }
        val token = ++generationToken
        val boundary = current.boundary
        val length = current.length
        generateJob?.cancel()
        _state.update { it.copy(phase = RecapPhase.GENERATING, askError = null) }
        generateJob = scope.launch {
            val snapshot = _state.value
            val (request, dialogueWire) = buildRecapRequest(snapshot)
            val result = api.recap(request, deviceIdHash)
            if (token != generationToken) return@launch
            when (result) {
                is VerseRecapResult.Success -> {
                    if (!boundaryMatches(result.response.boundaryChapter, boundary)) {
                        onGenerateError(RecapPhase.UNAVAILABLE)
                        return@launch
                    }
                    val recap = result.response.recap
                    _state.update {
                        it.copy(
                            phase = RecapPhase.RECAP,
                            recap = recap,
                            recapBoundary = boundary,
                            recapLength = length,
                            confidence = VerseRecapLogic.confidenceFromTier(
                                result.response.tier,
                            ),
                            cached = result.response.cached,
                            cacheKey = result.response.cacheKey,
                            generationsRemaining = result.response.quota?.remaining
                                ?: it.generationsRemaining,
                            resetAtMs = result.response.quota?.resetAt
                                ?.let { reset ->
                                    VerseRecapLogic.clampDailyReset(
                                        reset,
                                        System.currentTimeMillis(),
                                    )
                                } ?: it.resetAtMs,
                            errorBanner = null,
                            retryNotBeforeMs = 0L,
                            suggestedNames = evidencedNames(it.input, recap, dialogueWire, boundary),
                            suggestedNamesBoundary = boundary,
                        )
                    }
                }

                VerseRecapResult.InsufficientEvidence ->
                    onGenerateError(RecapPhase.INSUFFICIENT)

                is VerseRecapResult.DailyLimitReached -> {
                    val resetAtMs = VerseRecapLogic.clampDailyReset(
                        result.resetAtMs,
                        System.currentTimeMillis(),
                    )
                    onGenerateError(
                        RecapPhase.DAILY_LIMIT,
                        resetAtMs = resetAtMs,
                        retryNotBeforeMs = resetAtMs,
                    )
                }

                is VerseRecapResult.RateLimited -> onGenerateError(
                    RecapPhase.RATE_LIMITED,
                    retryNotBeforeMs = System.currentTimeMillis() + result.retryAfterMs,
                )

                VerseRecapResult.SignInRequired -> _state.update {
                    it.copy(phase = RecapPhase.SIGN_IN)
                }

                VerseRecapResult.AdultBlocked -> onAdultBlocked()

                VerseRecapResult.InvalidRequest ->
                    onGenerateError(RecapPhase.INVALID_REQUEST)

                VerseRecapResult.Unavailable -> onGenerateError(RecapPhase.UNAVAILABLE)
            }
        }
    }

    /**
     * Error landing: a shown recap is retained under a banner; without
     * one the error becomes the phase. Backoff instants gate retry and
     * clear themselves when they pass.
     */
    private fun onGenerateError(
        error: RecapPhase,
        resetAtMs: Long = 0L,
        retryNotBeforeMs: Long = 0L,
    ) {
        _state.update { current ->
            if (current.recap != null) {
                current.copy(
                    phase = RecapPhase.RECAP,
                    errorBanner = error,
                    resetAtMs = if (resetAtMs > 0L) resetAtMs else current.resetAtMs,
                    retryNotBeforeMs = retryNotBeforeMs,
                )
            } else {
                current.copy(
                    phase = error,
                    errorBanner = null,
                    resetAtMs = if (resetAtMs > 0L) resetAtMs else current.resetAtMs,
                    retryNotBeforeMs = retryNotBeforeMs,
                )
            }
        }
        scheduleRetryClear(retryNotBeforeMs)
    }

    private fun scheduleRetryClear(retryNotBeforeMs: Long) {
        val waitMs = retryNotBeforeMs - System.currentTimeMillis()
        if (waitMs <= 0L) return
        scope.launch {
            delay(waitMs.coerceAtMost(MAX_BACKOFF_WAIT_MS))
            _state.update { current ->
                if (current.retryNotBeforeMs in 1..System.currentTimeMillis()) {
                    current.copy(
                        retryNotBeforeMs = 0L,
                        errorBanner = if (
                            current.errorBanner == RecapPhase.RATE_LIMITED ||
                            current.errorBanner == RecapPhase.DAILY_LIMIT
                        ) {
                            null
                        } else {
                            current.errorBanner
                        },
                        phase = if (
                            current.phase == RecapPhase.RATE_LIMITED ||
                            current.phase == RecapPhase.DAILY_LIMIT
                        ) {
                            if (current.recap != null) {
                                RecapPhase.RECAP
                            } else {
                                RecapPhase.READY_TO_GENERATE
                            }
                        } else {
                            current.phase
                        },
                    )
                } else {
                    current
                }
            }
        }
    }

    private fun onAdultBlocked() {
        generationToken++
        askToken++
        generateJob?.cancel()
        askJob?.cancel()
        _state.update {
            it.copy(
                phase = RecapPhase.ADULT_BLOCKED,
                recap = null,
                recapBoundary = null,
                recapLength = null,
                turns = emptyList(),
                asking = false,
                errorBanner = null,
                suggestedNames = emptyList(),
                suggestedNamesBoundary = null,
            )
        }
    }

    fun cancelGenerate() {
        generationToken++
        generateJob?.cancel()
        _state.update {
            it.copy(
                phase = if (it.recap != null) RecapPhase.RECAP else RecapPhase.READY_TO_GENERATE,
            )
        }
    }

    /** Returns true when the question was accepted (UI may clear it). */
    fun ask(rawQuestion: String): Boolean {
        val question = VerseRecapLogic.cleanQuestion(rawQuestion)
        val current = _state.value
        if (question.isBlank() || current.asking) return false
        if (current.input.adultBlocked(showAdult)) {
            _state.update { it.copy(phase = RecapPhase.ADULT_BLOCKED) }
            return false
        }
        if (current.phase == RecapPhase.NO_PROGRESS ||
            current.phase == RecapPhase.LOADING_WORK ||
            current.phase == RecapPhase.ADULT_BLOCKED ||
            current.boundary <= 0.0
        ) {
            return false
        }
        if (System.currentTimeMillis() < current.askRetryNotBeforeMs) return false
        if (authManager.state.value !is VerseAuthState.SignedIn) {
            _state.update { it.copy(phase = RecapPhase.SIGN_IN) }
            return false
        }
        val token = ++askToken
        val boundary = current.boundary
        _state.update { it.copy(asking = true, askError = null) }
        askJob = scope.launch {
            val snapshot = _state.value
            // Only turns answered at or below the current boundary may
            // ride along; refusal turns carry no answer and would
            // corrupt the alternating history the backend expects.
            val history = snapshot.turns
                .filter { !it.spoilerRefusal }
                .filter {
                    VerseRecapLogic.normalizeNumber(it.boundary) <=
                        VerseRecapLogic.normalizeNumber(boundary)
                }
                .flatMap { turn ->
                    listOf(
                        VerseAskHistoryTurn(role = "user", content = turn.question),
                        VerseAskHistoryTurn(role = "assistant", content = turn.answer),
                    )
                }
            val request = buildAskRequest(snapshot, question, history)
            val result = api.askWork(request, deviceIdHash)
            // Boundary moved (or a newer ask superseded): drop silently.
            if (token != askToken ||
                VerseRecapLogic.normalizeNumber(_state.value.boundary) !=
                VerseRecapLogic.normalizeNumber(boundary)
            ) {
                return@launch
            }
            when (result) {
                is VerseAskWorkResult.Success -> {
                    if (!boundaryMatches(result.response.boundaryChapter, boundary)) {
                        _state.update {
                            it.copy(asking = false, askError = RecapPhase.UNAVAILABLE)
                        }
                        return@launch
                    }
                    _state.update {
                        it.copy(
                            asking = false,
                            asksRemaining = result.response.quota?.remaining
                                ?: it.asksRemaining,
                            resetAtMs = result.response.quota?.resetAt
                                ?.let { reset ->
                                    VerseRecapLogic.clampDailyReset(
                                        reset,
                                        System.currentTimeMillis(),
                                    )
                                } ?: it.resetAtMs,
                            turns = it.turns + RecapAskTurn(
                                question = question,
                                answer = result.response.answer,
                                spoilerRefusal = result.response.spoilerRefusal,
                                confidence = VerseRecapLogic.confidenceFromTier(
                                    result.response.tier,
                                ),
                                cacheKey = result.response.cacheKey,
                                boundary = boundary,
                            ),
                        )
                    }
                }

                VerseAskWorkResult.InsufficientEvidence -> _state.update {
                    it.copy(asking = false, askError = RecapPhase.INSUFFICIENT)
                }

                is VerseAskWorkResult.DailyLimitReached -> {
                    val resetAtMs = VerseRecapLogic.clampDailyReset(
                        result.resetAtMs,
                        System.currentTimeMillis(),
                    )
                    onAskError(
                        RecapPhase.DAILY_LIMIT,
                        resetAtMs = resetAtMs,
                        retryNotBeforeMs = resetAtMs,
                    )
                }

                is VerseAskWorkResult.RateLimited -> onAskError(
                    RecapPhase.RATE_LIMITED,
                    retryNotBeforeMs = System.currentTimeMillis() + result.retryAfterMs,
                )

                VerseAskWorkResult.SignInRequired -> _state.update {
                    it.copy(asking = false, phase = RecapPhase.SIGN_IN)
                }

                VerseAskWorkResult.AdultBlocked -> onAdultBlocked()

                VerseAskWorkResult.InvalidRequest -> _state.update {
                    it.copy(asking = false, askError = RecapPhase.INVALID_REQUEST)
                }

                VerseAskWorkResult.Unavailable -> _state.update {
                    it.copy(asking = false, askError = RecapPhase.UNAVAILABLE)
                }
            }
        }
        return true
    }

    private fun onAskError(
        error: RecapPhase,
        resetAtMs: Long = 0L,
        retryNotBeforeMs: Long = 0L,
    ) {
        _state.update { current ->
            current.copy(
                asking = false,
                askError = error,
                resetAtMs = if (resetAtMs > 0L) resetAtMs else current.resetAtMs,
                askRetryNotBeforeMs = retryNotBeforeMs,
            )
        }
        val waitMs = retryNotBeforeMs - System.currentTimeMillis()
        if (waitMs > 0L) {
            scope.launch {
                delay(waitMs.coerceAtMost(MAX_BACKOFF_WAIT_MS))
                _state.update { current ->
                    if (current.askRetryNotBeforeMs in 1..System.currentTimeMillis()) {
                        current.copy(askRetryNotBeforeMs = 0L, askError = null)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun cancelAsk() {
        askToken++
        askJob?.cancel()
        _state.update { it.copy(asking = false) }
    }

    /**
     * kind: wrong | spoiler. Optimistic mark, rolled back when the
     * server does not accept it so the user can retry honestly.
     */
    fun sendFeedback(cacheKey: String?, kind: String, boundaryChapter: Double) {
        if (_state.value.input.adultBlocked(showAdult)) return
        val key = cacheKey?.takeIf { it.isNotBlank() } ?: return
        val sentKey = "$key:$kind"
        if (sentKey in _state.value.feedbackSent) return
        _state.update { it.copy(feedbackSent = it.feedbackSent + sentKey) }
        scope.launch {
            val accepted = try {
                api.recapFeedback(key, kind, boundaryChapter, answerLang)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!accepted) {
                _state.update { it.copy(feedbackSent = it.feedbackSent - sentKey) }
            }
        }
    }

    private fun boundaryMatches(responseBoundary: Double?, requested: Double): Boolean =
        VerseRecapLogic.boundaryMatches(responseBoundary, requested)

    private fun evidencedNames(
        input: RecapWorkInput,
        recap: VerseRecapContent?,
        dialogueWire: String,
        boundary: Double,
    ): List<String> {
        val evidence = buildString {
            recap?.let {
                append(it.story).append('\n')
                it.openThreads.forEach { thread -> append(thread).append('\n') }
                append(it.lastEndedWith).append('\n')
                it.characters.forEach { character ->
                    // Note only, never the name: a recap character must
                    // not self-evidence its own suggested question.
                    append(character.note).append('\n')
                }
            }
            append(dialogueWire).append('\n')
            VerseRecapLogic.filterChapterTitles(input.chapters, boundary)
                .forEach { append(it.title).append('\n') }
        }
        return VerseRecapLogic.evidencedNames(
            recapNames = recap?.characters.orEmpty().map { it.name },
            candidateNames = VerseRecapLogic.filterCharacters(input.characters)
                .map { it.name },
            evidenceText = evidence,
        )
    }

    private suspend fun dialogueWire(state: RecapSheetState): String {
        val input = state.input
        // Anime has no translated pages; Tier A is manga-only.
        if (input.boundaryKind == "episode") return ""
        val cacheKey = "${input.workKey}|${VerseRecapLogic.normalizeNumber(state.boundary)}|$answerLang"
        val entries = dialogueCache[cacheKey] ?: dialogueSource
            .dialogueFor(input.workKey, state.boundary, answerLang)
            .also { dialogueCache[cacheKey] = it }
        return VerseRecapLogic.aggregateDialogue(entries, boundaryKind = input.boundaryKind)
    }

    private suspend fun buildRecapRequest(
        state: RecapSheetState,
    ): Pair<VerseRecapRequest, String> {
        val input = state.input
        val dialogue = dialogueWire(state)
        val request = VerseRecapRequest(
            workTitle = VerseRecapLogic.capWorkTitle(input.title),
            // AniList id only on proven (confidence-3) identity.
            anilistId = input.anilistId.takeIf { input.identityHighConfidence },
            workKey = VerseRecapLogic.wireWorkKey(input.workKey, input.boundaryKind),
            identityConfidence = identityConfidence(input),
            boundaryChapter = state.boundary,
            lang = answerLang,
            length = VerseRecapLogic.wireLength(state.length),
            tier = VerseRecapLogic.tierForDialogue(dialogue),
            chapterTitles = VerseRecapLogic.filterChapterTitles(input.chapters, state.boundary),
            dialogue = dialogue,
            synopsis = VerseRecapLogic.capSynopsis(input.synopsis),
            isAdult = input.wireIsAdult,
            adultAllowed = showAdult,
            boundaryKind = input.boundaryKind,
            workKind = if (input.boundaryKind == "episode") "anime" else "manga",
        )
        return request to dialogue
    }

    private suspend fun buildAskRequest(
        state: RecapSheetState,
        question: String,
        history: List<VerseAskHistoryTurn>,
    ): VerseAskWorkRequest {
        val input = state.input
        val dialogue = dialogueWire(state)
        return VerseAskWorkRequest(
            workTitle = VerseRecapLogic.capWorkTitle(input.title),
            anilistId = input.anilistId.takeIf { input.identityHighConfidence },
            workKey = VerseRecapLogic.wireWorkKey(input.workKey, input.boundaryKind),
            identityConfidence = identityConfidence(input),
            boundaryChapter = state.boundary,
            lang = answerLang,
            tier = VerseRecapLogic.tierForDialogue(dialogue),
            chapterTitles = VerseRecapLogic.filterChapterTitles(input.chapters, state.boundary),
            dialogue = dialogue,
            synopsis = VerseRecapLogic.capSynopsis(input.synopsis),
            question = question,
            history = VerseRecapLogic.capHistory(history),
            isAdult = input.wireIsAdult,
            adultAllowed = showAdult,
            boundaryKind = input.boundaryKind,
            workKind = if (input.boundaryKind == "episode") "anime" else "manga",
        )
    }

    /** "high" only for a confidence-3 metadata AniList identity. */
    private fun identityConfidence(input: RecapWorkInput): String =
        if (input.identityHighConfidence && input.anilistId != null) "high" else "low"

    private companion object {
        /** Backoff timers never park the sheet longer than a day. */
        const val MAX_BACKOFF_WAIT_MS = 25L * 60L * 60L * 1000L
    }
}
