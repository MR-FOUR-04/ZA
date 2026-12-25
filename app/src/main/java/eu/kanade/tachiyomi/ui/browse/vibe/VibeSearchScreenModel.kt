package eu.kanade.tachiyomi.ui.browse.vibe

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.ai.VerseAiImageEncoder
import eu.kanade.tachiyomi.data.ai.VerseAiSourceIndex
import eu.kanade.tachiyomi.data.ai.VerseAiStore
import eu.kanade.tachiyomi.data.backend.VerseAiChatResult
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.ai.VerseAiApiMessage
import tachiyomi.domain.ai.VerseAiCandidate
import tachiyomi.domain.ai.VerseAiChatRequest
import tachiyomi.domain.ai.VerseVibeSearch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Vibe (mood/plot) search + cover identification on top of the existing
 * Verse AI chat endpoint. No new backend contract: vibe sends the same
 * candidate pool the AI tab gathers (library + installed sources) with a
 * strict ranking prompt, cover sends one downscaled image (the AI tab's
 * encoder) with an identification prompt.
 *
 * Both flows need the signed-in Verse account, exactly like the AI tab;
 * signed-out users get the sign-in gate in the screen, never a dead call.
 */
class VibeSearchScreenModel(
    private val backendApi: VerseBackendApi = Injekt.get(),
    private val store: VerseAiStore = Injekt.get(),
    private val sourceIndex: VerseAiSourceIndex = Injekt.get(),
    val authManager: VerseAuthManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
) : StateScreenModel<VibeSearchScreenModel.State>(State()) {

    // One AI request at a time across both flows: vibe and cover share
    // the daily AI quota and the screen, so a second run never starts
    // while one is in flight.
    private var activeJob: Job? = null

    // Set the moment the user searches or clears recents, so the init
    // load landing late can never resurrect cleared recents or drop a
    // just-saved one. Written from UI and IO threads alike.
    @Volatile
    private var recentsTouched = false

    // Clear/save ordering: clearing bumps the generation, so a save
    // that started before the clear can neither resurrect the cleared
    // list in state nor land its stale write after the clear's write.
    // The mutex serializes the writes themselves.
    private val recentsGeneration = AtomicInteger(0)
    private val recentsWriteMutex = Mutex()

    init {
        screenModelScope.launchIO {
            val recents = runCatchingCancellable { store.loadVibeRecents() }
                .getOrDefault(emptyList())
                .map(VerseVibeSearch::decodeRecent)
            if (!recentsTouched) {
                mutableState.update { it.copy(recents = recents) }
            }
        }
    }

    fun updateQuery(query: String) {
        mutableState.update {
            it.copy(query = query.take(VerseVibeSearch.MAX_QUERY_CHARS))
        }
    }

    /**
     * Runs a vibe search for [rawQuery] (typed text or a mood chip's
     * canonical query). [rememberLabel] is the chip text stored as the
     * recent's label while [rawQuery] stays what re-tapping sends;
     * null skips remembering (retries).
     */
    fun searchVibe(rawQuery: String, rememberLabel: String? = rawQuery) {
        val query = rawQuery.trim()
        if (query.isBlank() || activeJob?.isActive == true) return
        if (authManager.state.value !is VerseAuthState.SignedIn) {
            mutableState.update { it.copy(phase = Phase.SIGN_IN_REQUIRED) }
            return
        }
        mutableState.update {
            it.copy(
                phase = Phase.LOADING,
                picks = emptyList(),
                searchedQuery = query,
                errorResetAtMs = 0L,
            )
        }
        activeJob = screenModelScope.launchIO {
            try {
                val userLanguage = Locale.getDefault().language.ifBlank { "en" }
                // Real candidate pool from library + installed sources so
                // most picks are works the user can open immediately.
                val candidates = filterKnownAdultCandidates(
                    runCatchingCancellable {
                        sourceIndex.gatherCandidates(query)
                    }.getOrDefault(emptyList()),
                )
                val request = VerseAiChatRequest(
                    messages = listOf(
                        VerseAiApiMessage(
                            role = "user",
                            content = VerseVibeSearch.buildVibePrompt(query, userLanguage),
                        ),
                    ),
                    candidates = candidates,
                    memories = emptyList(),
                    userLanguage = userLanguage,
                    isRecommendationIntent = true,
                    adultAllowed = sourcePreferences.animeNsfwVisible(),
                )
                val result = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                    backendApi.aiChat(request)
                } ?: VerseAiChatResult.Unavailable
                when (result) {
                    is VerseAiChatResult.Success -> {
                        val picks = VerseVibeSearch.parseVibePicks(
                            reply = result.response.reply,
                            candidates = candidates,
                            recommendedIds = result.response.recommendedIds,
                        )
                        if (picks.isEmpty()) {
                            mutableState.update { it.copy(phase = Phase.NO_RESULTS) }
                        } else {
                            mutableState.update {
                                it.copy(phase = Phase.RESULTS, picks = picks)
                            }
                            rememberLabel?.let { label -> saveRecent(label, query) }
                        }
                    }

                    is VerseAiChatResult.DailyLimitReached -> {
                        mutableState.update {
                            it.copy(
                                phase = Phase.DAILY_LIMIT,
                                errorResetAtMs = result.resetAtMs,
                            )
                        }
                    }

                    VerseAiChatResult.Unavailable -> {
                        mutableState.update { it.copy(phase = Phase.ERROR) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(phase = Phase.ERROR) }
            }
        }
    }

    fun retryVibe() {
        // No immediate retry against the daily limit: the state shows
        // the reset time and retry only re-arms after it.
        if (state.value.phase == Phase.DAILY_LIMIT &&
            System.currentTimeMillis() < state.value.errorResetAtMs
        ) {
            return
        }
        val query = state.value.searchedQuery
        if (query.isNotBlank()) searchVibe(query, rememberLabel = null)
    }

    /**
     * Drops explicit-hentai candidates from the pool before it
     * reaches the model, below the ALL content tier (explicit tag,
     * or strong tag on an NSFW source). Mature/ecchi/unknown and
     * NSFW-source-alone works stay in the pool per owner policy.
     */
    private fun filterKnownAdultCandidates(
        candidates: List<VerseAiCandidate>,
    ): List<VerseAiCandidate> {
        if (sourcePreferences.animeNsfwVisible()) return candidates
        val nsfwSourceIds = buildSet {
            mangaExtensionManager.installedExtensionsFlow.value.forEach { extension ->
                if (extension.contentWarning == MangaContentWarning.NSFW) {
                    extension.sources.forEach { source ->
                        runCatching { source.id }.getOrNull()?.let(::add)
                    }
                }
            }
            animeExtensionManager.installedExtensionsFlow.value.forEach { extension ->
                if (extension.contentWarning == MangaContentWarning.NSFW) {
                    extension.sources.forEach { source ->
                        runCatching { source.id }.getOrNull()?.let(::add)
                    }
                }
            }
        }
        return candidates.filterNot { candidate ->
            VerseVibeSearch.isKnownAdultCandidate(
                genres = candidate.genres,
                sourceIsNsfw = candidate.sourceId in nsfwSourceIds,
            )
        }
    }

    /** Identifies the work in a picked cover/panel image. */
    fun identifyCover(context: Context, uri: Uri) {
        if (activeJob?.isActive == true) return
        // Same daily-limit gate as vibe retry: re-picking a cover
        // must not burn a request the limit will only refuse.
        if (state.value.coverPhase == CoverPhase.DAILY_LIMIT &&
            System.currentTimeMillis() < state.value.coverErrorResetAtMs
        ) {
            return
        }
        if (authManager.state.value !is VerseAuthState.SignedIn) {
            mutableState.update { it.copy(phase = Phase.SIGN_IN_REQUIRED) }
            return
        }
        val appContext = context.applicationContext
        mutableState.update {
            it.copy(
                coverPhase = CoverPhase.LOADING,
                coverImageUri = uri.toString(),
                identified = null,
                coverErrorResetAtMs = 0L,
            )
        }
        activeJob = screenModelScope.launchIO {
            try {
                val encoded = when (val res = VerseAiImageEncoder.encode(appContext, uri)) {
                    is VerseAiImageEncoder.Result.Encoded -> res.dataUrl

                    else -> {
                        mutableState.update {
                            it.copy(coverPhase = CoverPhase.IMAGE_ERROR)
                        }
                        return@launchIO
                    }
                }
                val userLanguage = Locale.getDefault().language.ifBlank { "en" }
                val request = VerseAiChatRequest(
                    messages = listOf(
                        VerseAiApiMessage(
                            role = "user",
                            content = VerseVibeSearch.buildCoverPrompt(userLanguage),
                            images = listOf(encoded),
                        ),
                    ),
                    candidates = emptyList(),
                    memories = emptyList(),
                    userLanguage = userLanguage,
                    isRecommendationIntent = false,
                    adultAllowed = sourcePreferences.animeNsfwVisible(),
                )
                val result = withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                    backendApi.aiChat(request)
                } ?: VerseAiChatResult.Unavailable
                when (result) {
                    is VerseAiChatResult.Success -> {
                        val identified = VerseVibeSearch.parseCoverIdentification(
                            result.response.reply,
                        )
                        if (identified == null) {
                            mutableState.update { it.copy(coverPhase = CoverPhase.UNKNOWN) }
                        } else {
                            mutableState.update {
                                it.copy(
                                    coverPhase = CoverPhase.IDENTIFIED,
                                    identified = identified,
                                )
                            }
                        }
                    }

                    is VerseAiChatResult.DailyLimitReached -> {
                        mutableState.update {
                            it.copy(
                                coverPhase = CoverPhase.DAILY_LIMIT,
                                coverErrorResetAtMs = result.resetAtMs,
                            )
                        }
                    }

                    VerseAiChatResult.Unavailable -> {
                        mutableState.update { it.copy(coverPhase = CoverPhase.ERROR) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(coverPhase = CoverPhase.ERROR) }
            }
        }
    }

    fun clearRecents() {
        recentsTouched = true
        // Bump first: any save already in flight now holds a stale
        // generation and will skip both its state update and write.
        recentsGeneration.incrementAndGet()
        mutableState.update { it.copy(recents = emptyList()) }
        screenModelScope.launchIO {
            recentsWriteMutex.withLock {
                runCatchingCancellable { store.saveVibeRecents(emptyList()) }
            }
        }
    }

    private suspend fun saveRecent(label: String, query: String) {
        recentsTouched = true
        val generation = recentsGeneration.get()
        recentsWriteMutex.withLock {
            // A clear landed while this save waited: the cleared
            // list wins, in state and on disk.
            if (generation != recentsGeneration.get()) return
            val merged = VerseVibeSearch.mergeRecentSearches(
                existing = state.value.recents,
                label = label,
                query = query,
            )
            mutableState.update { it.copy(recents = merged) }
            runCatchingCancellable {
                store.saveVibeRecents(merged.map(VerseVibeSearch::encodeRecent))
            }
        }
    }

    enum class Phase {
        IDLE,
        LOADING,
        RESULTS,
        NO_RESULTS,
        ERROR,
        DAILY_LIMIT,
        SIGN_IN_REQUIRED,
    }

    enum class CoverPhase {
        IDLE,
        LOADING,
        IDENTIFIED,
        UNKNOWN,
        ERROR,
        IMAGE_ERROR,
        DAILY_LIMIT,
    }

    @Immutable
    data class State(
        val query: String = "",
        val phase: Phase = Phase.IDLE,
        val picks: List<VerseVibeSearch.VibePick> = emptyList(),
        val searchedQuery: String = "",
        val recents: List<VerseVibeSearch.RecentSearch> = emptyList(),
        val errorResetAtMs: Long = 0L,
        val coverPhase: CoverPhase = CoverPhase.IDLE,
        val coverImageUri: String? = null,
        val identified: VerseVibeSearch.IdentifiedWork? = null,
        val coverErrorResetAtMs: Long = 0L,
    )

    private companion object {
        const val TOTAL_TIMEOUT_MS = 52_000L
    }
}

/**
 * [runCatching] that never swallows cancellation: a cancelled screen
 * must not dispatch the AI call after a swallowed gather failure, nor
 * resurrect recents the user just cleared.
 */
private suspend inline fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
