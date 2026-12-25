package eu.kanade.tachiyomi.ui.reader.panel

import android.app.Activity
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.data.backend.PanelCommentScope
import eu.kanade.tachiyomi.data.backend.PanelCommentSort
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VersePanelApi
import eu.kanade.tachiyomi.data.backend.VersePanelException
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import tachiyomi.domain.panel.PanelCommentCreateRequest
import tachiyomi.domain.panel.PanelCommentDto
import tachiyomi.domain.panel.PanelCommentEditRequest
import tachiyomi.domain.panel.PanelCommentsResponse
import tachiyomi.domain.panel.PanelReactionRequest
import tachiyomi.domain.panel.PanelReactions
import tachiyomi.domain.panel.PanelSpoiler
import tachiyomi.domain.panel.PanelSummaryResponse
import tachiyomi.domain.panel.PanelThreads
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_remove
import tachiyomi.i18n.unified_search_show_more
import tachiyomi.i18n.verse_panel_action_failed
import tachiyomi.i18n.verse_panel_adult_gate
import tachiyomi.i18n.verse_panel_banned
import tachiyomi.i18n.verse_panel_banned_until
import tachiyomi.i18n.verse_panel_block
import tachiyomi.i18n.verse_panel_blocked
import tachiyomi.i18n.verse_panel_chars_count
import tachiyomi.i18n.verse_panel_comments_count
import tachiyomi.i18n.verse_panel_comments_title
import tachiyomi.i18n.verse_panel_composer_context
import tachiyomi.i18n.verse_panel_composer_hint
import tachiyomi.i18n.verse_panel_delete
import tachiyomi.i18n.verse_panel_delete_confirm
import tachiyomi.i18n.verse_panel_deleted_comment
import tachiyomi.i18n.verse_panel_duplicate
import tachiyomi.i18n.verse_panel_edit
import tachiyomi.i18n.verse_panel_edit_expired
import tachiyomi.i18n.verse_panel_edited
import tachiyomi.i18n.verse_panel_empty_chapter
import tachiyomi.i18n.verse_panel_empty_page
import tachiyomi.i18n.verse_panel_like
import tachiyomi.i18n.verse_panel_load_failed
import tachiyomi.i18n.verse_panel_nearby
import tachiyomi.i18n.verse_panel_offline_cached
import tachiyomi.i18n.verse_panel_post
import tachiyomi.i18n.verse_panel_rate_limited
import tachiyomi.i18n.verse_panel_reaction_angry
import tachiyomi.i18n.verse_panel_reaction_cry
import tachiyomi.i18n.verse_panel_reaction_fire
import tachiyomi.i18n.verse_panel_reaction_heart
import tachiyomi.i18n.verse_panel_reaction_laugh
import tachiyomi.i18n.verse_panel_reaction_shock
import tachiyomi.i18n.verse_panel_reaction_skull
import tachiyomi.i18n.verse_panel_reactions
import tachiyomi.i18n.verse_panel_reply
import tachiyomi.i18n.verse_panel_replying_to
import tachiyomi.i18n.verse_panel_report
import tachiyomi.i18n.verse_panel_report_abuse
import tachiyomi.i18n.verse_panel_report_other
import tachiyomi.i18n.verse_panel_report_spam
import tachiyomi.i18n.verse_panel_report_spoiler
import tachiyomi.i18n.verse_panel_report_title
import tachiyomi.i18n.verse_panel_reported
import tachiyomi.i18n.verse_panel_save_edit
import tachiyomi.i18n.verse_panel_sign_in
import tachiyomi.i18n.verse_panel_sign_in_failed
import tachiyomi.i18n.verse_panel_sign_in_required
import tachiyomi.i18n.verse_panel_sort_new
import tachiyomi.i18n.verse_panel_sort_top
import tachiyomi.i18n.verse_panel_spoiler_shielded
import tachiyomi.i18n.verse_panel_spoiler_toggle
import tachiyomi.i18n.verse_panel_tab_chapter
import tachiyomi.i18n.verse_panel_tab_page
import tachiyomi.i18n.verse_panel_tap_reveal
import tachiyomi.i18n.verse_panel_under_review
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger

/** Identity of the panel thread currently open in the reader. */
data class PanelThreadIdentity(
    val workKey: String,
    /** Local identity (drafts/cache); never sent to the backend. */
    val chapterKey: String,
    /** Local identity (drafts/cache); backend derives its own key. */
    val panelKey: String,
    /** Backend chapter number; 0.0 for unnumbered chapters. */
    val chapterNumber: Double,
    val pageIndex: Int,
    val title: String,
    val chapterLabel: String,
    /**
     * False for unnumbered chapters: the backend addresses chapters
     * by number only, so comments/reactions are disabled (every
     * unnumbered chapter would collide on chapter 0). Sharing the
     * panel card stays allowed.
     */
    val chapterRecognized: Boolean = true,
)

enum class PanelUiError {
    BANNED,
    DUPLICATE,
    RATE_LIMITED,
    SIGN_IN,
    GENERIC,
    LOAD_FAILED,
    EDIT_EXPIRED,
    NOT_FOUND,
    FORBIDDEN,
    CANNOT_LIKE_OWN,
    TARGET_INVALID,
    ADULT_BLOCKED,
}

data class PanelCommentsState(
    val summary: PanelSummaryResponse? = null,
    /** Threaded roots for the active scope (exact page, or chapter). */
    val comments: List<PanelCommentDto> = emptyList(),
    /** Page scope only: threaded roots from the neighbouring pages. */
    val nearbyComments: List<PanelCommentDto> = emptyList(),
    val nextCursor: String? = null,
    val loadingMore: Boolean = false,
    val scope: PanelCommentScope = PanelCommentScope.PAGE,
    val sort: PanelCommentSort = PanelCommentSort.TOP,
    val loading: Boolean = false,
    val loadedOnce: Boolean = false,
    val offline: Boolean = false,
    val banned: Boolean = false,
    /** Epoch ms the comment ban lifts, when the backend sent it. */
    val bannedUntilMs: Long = 0L,
    /** 401 after refresh: session expired, show sign-in UI. */
    val sessionExpired: Boolean = false,
    /** Server answered adult_blocked: gate UI until tier/verdict changes. */
    val adultBlockedByServer: Boolean = false,
    /** Backend retry hint on 429 (burst and daily caps), ms. */
    val retryAfterMs: Long = 0L,
    /** Locally blocked users (id to display name), for unblock UI. */
    val blockedUsers: List<Pair<String, String>> = emptyList(),
    val posting: Boolean = false,
    val error: PanelUiError? = null,
    val errorSeq: Int = 0,
    val noticeSeq: Int = 0,
    val notice: PanelNotice? = null,
)

enum class PanelNotice { REPORTED, BLOCKED, UNBLOCKED }

/**
 * State holder for one panel thread: summary badge, comments list,
 * reactions, composer draft, offline cache, and blocked users.
 *
 * Offline behavior: the last successful comments response per
 * panel/scope/sort is cached on disk; when a fetch fails the cached
 * list renders read-only with an offline banner, and the composer
 * draft (persisted per panel) survives process death and offline
 * periods instead of being lost.
 */
class PanelCommentsController(
    context: Context,
    private val api: VersePanelApi,
    val authManager: VerseAuthManager,
    val identity: PanelThreadIdentity,
    isAdultWork: Boolean,
    adultVerdictKnown: Boolean = false,
    adultAllowed: Boolean = false,
) {
    /**
     * Recomputed by the reader (metadata/source verdicts can land
     * after creation, and the content tier can change); the sheet
     * and summary fetch read the current value, never a stale one.
     */
    var isAdultWork: Boolean = isAdultWork

    /**
     * False while the metadata verdict is still loading (or
     * unavailable): the work is treated as adult-hidden and the
     * wire verdict fails closed until a verdict lands.
     */
    var adultVerdictKnown: Boolean = adultVerdictKnown

    /** True only when the content tier shows adult works (ALL). */
    var adultAllowed: Boolean = adultAllowed

    /** Wire verdict: unknown counts as adult, never as safe. */
    val wireIsAdult: Boolean get() = isAdultWork || !adultVerdictKnown

    fun adultBlockedNow(): Boolean = wireIsAdult && !adultAllowed

    /** Tier/verdict now allows panels: drop a stale server block. */
    fun clearAdultServerBlock() {
        if (_state.value.adultBlockedByServer) {
            _state.update { it.copy(adultBlockedByServer = false) }
        }
    }

    /** True while adult-hidden: no summary fetch, no sheet content. */
    var adultGateBlocked: Boolean = false
        set(value) {
            field = value
            if (value) {
                // Badge/counts must not linger past a verdict flip.
                _state.update { it.copy(summary = null) }
            }
        }
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(PanelCommentsState())
    val state: StateFlow<PanelCommentsState> = _state.asStateFlow()

    /**
     * Bumped whenever the list context changes (load, sort) so a
     * slow earlier request can never overwrite a newer list, and
     * in-flight reveal/post results from a stale context are
     * dropped instead of merged into the wrong list.
     */
    private val generation = AtomicInteger(0)

    /**
     * Accumulated flat comments from the backend (chapter scope,
     * cursor pages merged). Threading, page filtering and blocked
     * filtering are derived views over this list; the backend has
     * no page filter, so page scope narrows client-side and deeper
     * pages arrive via [loadMore].
     */
    private var flatComments: List<PanelCommentDto> = emptyList()


    /** Cancels every in-flight panel request; call on dispose. */
    fun close() {
        scope.cancel()
    }

    private fun userNamespace(): String =
        authManager.currentUser?.id?.takeIf { it.isNotBlank() } ?: "anon"

    init {
        adultGateBlocked = adultBlockedNow()
        // Purge other accounts' panel data left on this device
        // (previous sign-out with the reader closed, account
        // switch, anon leftovers); keep only the current user.
        purgeOtherUsers(appContext, authManager.currentUser?.id)
        // Per-account storage: when the signed-in account goes away
        // (sign-out or session invalidation), its cached comments,
        // drafts and local blocks are cleared from this device.
        var lastUserId = authManager.currentUser?.id
        scope.launch {
            authManager.state.collect { auth ->
                val currentId = (auth as? VerseAuthState.SignedIn)?.user?.id
                val previousId = lastUserId
                if (currentId != previousId) {
                    purgeOtherUsers(appContext, currentId)
                }
                if (currentId == null && previousId != null) {
                    clearUserData(previousId)
                    flatComments = emptyList()
                    _state.update {
                        it.copy(
                            comments = emptyList(),
                            nearbyComments = emptyList(),
                            summary = null,
                            loadedOnce = false,
                            blockedUsers = emptyList(),
                        )
                    }
                }
                if (currentId != null && currentId != previousId) {
                    _state.update {
                        it.copy(blockedUsers = blockedUsers(), sessionExpired = false)
                    }
                }
                lastUserId = currentId
            }
        }
        _state.update { it.copy(blockedUsers = blockedUsers()) }
    }

    private fun clearUserData(userId: String) {
        val prefix = "$userId:"
        val editor = prefs.edit()
        for (key in prefs.all.keys) {
            if (key.startsWith(KEY_BLOCKED_PREFIX + prefix) ||
                key.startsWith(KEY_DRAFT_PREFIX + prefix) ||
                key.startsWith(KEY_CACHE_PREFIX + prefix)
            ) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    val authState: StateFlow<VerseAuthState> = authManager.state
    val isSignedIn: Boolean get() = authManager.isSignedIn

    private fun blockedKey(): String = KEY_BLOCKED_PREFIX + userNamespace()

    /** Blocked entries as `userId\tdisplayName` (name may be empty). */
    private fun blockedEntries(): List<Pair<String, String>> =
        prefs.getStringSet(blockedKey(), emptySet()).orEmpty().map { entry ->
            val sep = entry.indexOf('\t')
            if (sep < 0) entry to "" else entry.substring(0, sep) to entry.substring(sep + 1)
        }.filter { it.first.isNotBlank() }

    private fun blockedIds(): Set<String> = blockedEntries().mapTo(HashSet()) { it.first }

    fun blockedUsers(): List<Pair<String, String>> = blockedEntries()

    private fun saveBlocked(entries: List<Pair<String, String>>) {
        prefs.edit()
            .putStringSet(
                blockedKey(),
                entries.mapTo(HashSet()) { (id, name) -> "$id\t${name.replace('\t', ' ')}" },
            )
            .apply()
        _state.update { it.copy(blockedUsers = entries) }
    }

    /** Rebuilds the threaded scope views from [flatComments]. */
    private fun deriveViews(
        scopeValue: PanelCommentScope,
    ): Pair<List<PanelCommentDto>, List<PanelCommentDto>> {
        val blocked = blockedIds()
        val visibleFlat = if (blocked.isEmpty()) {
            flatComments
        } else {
            flatComments.filter { it.userId !in blocked }
        }
        val threads = PanelThreads.build(visibleFlat)
        if (scopeValue == PanelCommentScope.CHAPTER) return threads to emptyList()
        val page = identity.pageIndex
        val exact = threads.filter { it.pageIndex == page }
        val nearby = threads.filter { it.pageIndex == page - 1 || it.pageIndex == page + 1 }
        return exact to nearby
    }

    private fun publishViews() {
        val (comments, nearby) = deriveViews(_state.value.scope)
        _state.update { it.copy(comments = comments, nearbyComments = nearby) }
    }

    /** Badge summary; silent on any failure, signed-out included. */
    fun refreshSummary() {
        if (!api.isConfigured || !isSignedIn) return
        // Adult-hidden and unnumbered chapters never hit the
        // backend for a badge the UI must not show anyway.
        if (adultGateBlocked || adultBlockedNow() || !identity.chapterRecognized) return
        val gen = generation.get()
        scope.launch {
            try {
                val summary = api.summary(
                    identity.workKey,
                    identity.chapterNumber,
                    identity.pageIndex,
                    isAdult = wireIsAdult,
                    adultAllowed = adultAllowed,
                )
                if (gen == generation.get() && !adultGateBlocked && !adultBlockedNow()) {
                    _state.update { it.copy(summary = summary) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VersePanelException) {
                if (e.isAdultBlocked) {
                    adultGateBlocked = true
                    _state.update {
                        it.copy(summary = null, adultBlockedByServer = true)
                    }
                } else if (e.isSignInRequired) {
                    _state.update { it.copy(sessionExpired = true) }
                }
            } catch (_: Exception) {
                // Badge only: stay silent.
            }
        }
    }

    fun load(preserveMerged: Boolean = false) {
        if (!isSignedIn || !identity.chapterRecognized) return
        if (adultGateBlocked || adultBlockedNow()) return
        // Cache writes belong to the account that started the
        // fetch; a mid-fetch sign-out/switch must not write the
        // anon (or new account's) bucket.
        val fetchOwner = userNamespace()
        val current = _state.value
        val gen = generation.incrementAndGet()
        _state.update { it.copy(loading = true) }
        scope.launch {
            try {
                var response = api.comments(
                    workKey = identity.workKey,
                    chapter = identity.chapterNumber,
                    currentPage = identity.pageIndex,
                    sort = current.sort,
                    isAdult = wireIsAdult,
                    adultAllowed = adultAllowed,
                )
                var flat = response.comments
                var cursor = response.nextCursor
                // Page scope: the backend serves the whole chapter,
                // so exact-page comments can sit deeper than the
                // first cursor page. Walk a bounded number of extra
                // pages before declaring this page empty.
                var extraPages = 0
                while (current.scope == PanelCommentScope.PAGE &&
                    cursor != null &&
                    extraPages < MAX_AUTO_FETCH_PAGES &&
                    flat.none { it.parentId == null && it.pageIndex == identity.pageIndex }
                ) {
                    response = api.comments(
                        workKey = identity.workKey,
                        chapter = identity.chapterNumber,
                        currentPage = identity.pageIndex,
                        sort = current.sort,
                        cursor = cursor,
                        isAdult = wireIsAdult,
                        adultAllowed = adultAllowed,
                    )
                    flat = PanelThreads.merge(flat, response.comments)
                    cursor = response.nextCursor
                    extraPages++
                }
                if (gen != generation.get()) return@launch
                // Scope-switch reloads keep deeper cursor pages
                // already merged instead of shrinking the list.
                flatComments = if (preserveMerged) {
                    PanelThreads.merge(flatComments, flat)
                } else {
                    flat
                }
                if (userNamespace() == fetchOwner) {
                    cacheResponse(
                        current.sort,
                        PanelCommentsResponse(flatComments, cursor),
                        fetchOwner,
                    )
                }
                val (comments, nearby) = deriveViews(current.scope)
                _state.update {
                    it.copy(
                        comments = comments,
                        nearbyComments = nearby,
                        nextCursor = cursor,
                        loading = false,
                        loadedOnce = true,
                        offline = false,
                        sessionExpired = false,
                    )
                }
                refreshSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation.get()) return@launch
                // Offline cache is only for transport failures. A
                // typed backend answer (401 expired, 429, ban, 5xx)
                // must surface as itself, never as stale comments.
                val cached = if (e is IOException && e !is VersePanelException) {
                    cachedResponse(current.sort)
                } else {
                    null
                }
                if (cached != null) {
                    flatComments = cached.comments
                    val (comments, nearby) = deriveViews(current.scope)
                    _state.update {
                        it.copy(
                            comments = comments,
                            nearbyComments = nearby,
                            nextCursor = null,
                            loading = false,
                            loadedOnce = true,
                            offline = true,
                        )
                    }
                } else {
                    val error = errorOf(e, load = true)
                    _state.update {
                        it.copy(
                            loading = false,
                            loadedOnce = true,
                            error = error,
                            errorSeq = it.errorSeq + 1,
                            sessionExpired = it.sessionExpired ||
                                error == PanelUiError.SIGN_IN,
                            adultBlockedByServer = it.adultBlockedByServer ||
                                error == PanelUiError.ADULT_BLOCKED,
                            summary = if (error == PanelUiError.ADULT_BLOCKED) {
                                null
                            } else {
                                it.summary
                            },
                            banned = it.banned || error == PanelUiError.BANNED,
                            bannedUntilMs = bannedUntilOf(e) ?: it.bannedUntilMs,
                            retryAfterMs = retryAfterOf(e),
                        )
                    }
                }
            }
        }
    }

    /** Next cursor page (30 more chapter comments), merged in. */
    fun loadMore() {
        val current = _state.value
        val cursor = current.nextCursor ?: return
        if (current.loadingMore || current.loading || current.offline) return
        if (adultGateBlocked || adultBlockedNow()) return
        val gen = generation.get()
        _state.update { it.copy(loadingMore = true) }
        scope.launch {
            try {
                val response = api.comments(
                    workKey = identity.workKey,
                    chapter = identity.chapterNumber,
                    currentPage = identity.pageIndex,
                    sort = current.sort,
                    cursor = cursor,
                    isAdult = wireIsAdult,
                    adultAllowed = adultAllowed,
                )
                if (gen != generation.get()) return@launch
                flatComments = PanelThreads.merge(flatComments, response.comments)
                val (comments, nearby) = deriveViews(current.scope)
                _state.update {
                    it.copy(
                        comments = comments,
                        nearbyComments = nearby,
                        nextCursor = response.nextCursor,
                        loadingMore = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation.get()) return@launch
                _state.update { it.copy(loadingMore = false) }
                fail(e)
            }
        }
    }

    fun setScope(scopeValue: PanelCommentScope) {
        if (_state.value.scope == scopeValue) return
        // Scope is a client filter over the same chapter list; no
        // refetch (and no extra rate-limit spend) when already loaded.
        _state.update { it.copy(scope = scopeValue) }
        if (!_state.value.loadedOnce) {
            load()
        } else {
            publishViews()
            // Switching to page scope with nothing exact yet: walk
            // deeper instead of showing a false empty page.
            if (scopeValue == PanelCommentScope.PAGE &&
                _state.value.comments.isEmpty() &&
                _state.value.nextCursor != null &&
                !_state.value.offline
            ) {
                load(preserveMerged = true)
            }
        }
    }

    fun setSort(sort: PanelCommentSort) {
        if (_state.value.sort == sort) return
        flatComments = emptyList()
        _state.update {
            it.copy(
                sort = sort,
                comments = emptyList(),
                nearbyComments = emptyList(),
                nextCursor = null,
                loadedOnce = false,
            )
        }
        load()
    }

    private fun draftKey(): String =
        KEY_DRAFT_PREFIX + userNamespace() + ":" + identity.panelKey

    fun loadDraft(): String {
        val raw = prefs.getString(draftKey(), null) ?: return ""
        val (savedAt, text) = splitTimestamped(raw) ?: return raw
        if (System.currentTimeMillis() - savedAt > STORAGE_TTL_MS) {
            prefs.edit().remove(draftKey()).apply()
            return ""
        }
        return text
    }

    fun saveDraft(text: String) {
        if (text.isEmpty()) {
            clearDraft()
            return
        }
        prefs.edit()
            .putString(draftKey(), "${System.currentTimeMillis()}\n$text")
            .apply()
        pruneTimestamped(KEY_DRAFT_PREFIX + userNamespace() + ":", MAX_DRAFT_ENTRIES)
    }

    fun clearDraft() {
        prefs.edit().remove(draftKey()).apply()
    }

    /** Splits a `epochMs\nvalue` storage entry; null if untimestamped. */
    private fun splitTimestamped(raw: String): Pair<Long, String>? {
        val sep = raw.indexOf('\n')
        if (sep <= 0) return null
        val savedAt = raw.substring(0, sep).toLongOrNull() ?: return null
        return savedAt to raw.substring(sep + 1)
    }

    /** Drops expired entries under [prefix], then oldest beyond [cap]. */
    private fun pruneTimestamped(prefix: String, cap: Int) {
        val now = System.currentTimeMillis()
        val entries = prefs.all.entries
            .filter { it.key.startsWith(prefix) && it.value is String }
            .map { it.key to (splitTimestamped(it.value as String)?.first ?: 0L) }
        val expired = entries.filter { now - it.second > STORAGE_TTL_MS }.map { it.first }
        val alive = entries.filter { it.first !in expired }.sortedBy { it.second }
        val overflow = alive.dropLast(cap).map { it.first }
        val doomed = expired + overflow
        if (doomed.isNotEmpty()) {
            val editor = prefs.edit()
            doomed.forEach { editor.remove(it) }
            editor.apply()
        }
    }

    fun post(body: String, parentId: String?, spoiler: Boolean, onDone: () -> Unit) {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || _state.value.posting) return
        if (adultGateBlocked || adultBlockedNow()) return
        val gen = generation.get()
        _state.update { it.copy(posting = true) }
        scope.launch {
            try {
                val created = api.postComment(
                    PanelCommentCreateRequest(
                        workKey = identity.workKey,
                        workTitle = identity.title,
                        chapter = identity.chapterNumber,
                        page = identity.pageIndex,
                        parentId = parentId,
                        body = trimmed.take(MAX_BODY),
                        spoiler = spoiler,
                        isAdult = wireIsAdult,
                        adultAllowed = adultAllowed,
                    ),
                ).comment
                if (created != null && gen == generation.get()) {
                    // Replies append under their root; a new root goes
                    // first except in oldest-first order.
                    flatComments = if (parentId != null || _state.value.sort == PanelCommentSort.OLD) {
                        PanelThreads.merge(flatComments, listOf(created))
                    } else {
                        PanelThreads.merge(listOf(created), flatComments)
                    }
                    publishViews()
                }
                _state.update { it.copy(posting = false) }
                clearDraft()
                onDone()
                refreshSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = errorOf(e)
                _state.update {
                    it.copy(
                        posting = false,
                        banned = it.banned || error == PanelUiError.BANNED,
                        bannedUntilMs = bannedUntilOf(e) ?: it.bannedUntilMs,
                        retryAfterMs = retryAfterOf(e),
                        sessionExpired = it.sessionExpired ||
                            error == PanelUiError.SIGN_IN,
                        adultBlockedByServer = it.adultBlockedByServer ||
                            error == PanelUiError.ADULT_BLOCKED,
                        error = error,
                        errorSeq = it.errorSeq + 1,
                    )
                }
            }
        }
    }

    fun edit(comment: PanelCommentDto, body: String, spoiler: Boolean, onDone: () -> Unit) {
        if (_state.value.posting) return
        val gen = generation.get()
        _state.update { it.copy(posting = true) }
        scope.launch {
            try {
                // Backend PATCH accepts body + spoiler within the
                // edit window and re-moderates the result.
                val updated = api.editComment(
                    comment.id,
                    PanelCommentEditRequest(
                        body = body.trim().take(MAX_BODY),
                        spoiler = spoiler,
                    ),
                ).comment
                if (updated != null && gen == generation.get()) {
                    flatComments = PanelThreads.merge(flatComments, listOf(updated))
                    publishViews()
                }
                _state.update { it.copy(posting = false) }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun delete(comment: PanelCommentDto) {
        scope.launch {
            try {
                api.deleteComment(comment.id)
                flatComments = flatComments.filter { it.id != comment.id }
                publishViews()
                refreshSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun like(comment: PanelCommentDto) {
        // Optimistic toggle with rollback. Own comments cannot be
        // liked server-side (400 cannot_like_own); the UI still
        // offers the heart, so guard here instead of erroring.
        if (comment.mine) return
        val optimistic = comment.copy(
            likedByMe = !comment.likedByMe,
            likeCount = (comment.likeCount + if (comment.likedByMe) -1 else 1)
                .coerceAtLeast(0),
            replies = emptyList(),
        )
        replaceFlat(optimistic)
        scope.launch {
            try {
                val result = api.likeComment(comment.id)
                replaceFlat(
                    optimistic.copy(likeCount = result.likeCount, likedByMe = result.liked),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                replaceFlat(comment.copy(replies = emptyList()))
                fail(e)
            }
        }
    }

    fun react(code: String) {
        if (adultGateBlocked || adultBlockedNow()) return
        val previous = _state.value.summary
        val nextCode = if (previous?.myReaction == code) null else code
        if (previous != null) {
            val counts = previous.reactions.toMutableMap()
            previous.myReaction?.let {
                counts[it] = ((counts[it] ?: 1) - 1).coerceAtLeast(0)
            }
            nextCode?.let { counts[it] = (counts[it] ?: 0) + 1 }
            _state.update {
                it.copy(summary = previous.copy(reactions = counts, myReaction = nextCode))
            }
        }
        scope.launch {
            try {
                // Always send the tapped code: the backend toggles
                // off when it matches my current reaction.
                val result = api.react(
                    PanelReactionRequest(
                        workKey = identity.workKey,
                        workTitle = identity.title,
                        chapter = identity.chapterNumber,
                        page = identity.pageIndex,
                        reaction = code,
                        isAdult = wireIsAdult,
                        adultAllowed = adultAllowed,
                    ),
                )
                if (_state.value.summary != null) {
                    _state.update { state ->
                        state.copy(
                            summary = state.summary?.copy(
                                reactions = result.reactions,
                                myReaction = result.myReaction,
                            ),
                        )
                    }
                } else {
                    refreshSummary()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(summary = previous) }
                fail(e)
            }
        }
    }

    fun report(comment: PanelCommentDto, reason: String) {
        scope.launch {
            try {
                api.reportComment(comment.id, reason)
                _state.update {
                    it.copy(notice = PanelNotice.REPORTED, noticeSeq = it.noticeSeq + 1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun block(comment: PanelCommentDto) {
        if (comment.userId.isBlank()) return
        // Local set first: instant filtering + offline persistence.
        val name = comment.displayName.ifBlank { comment.username.orEmpty() }
        saveBlocked(blockedEntries().filter { it.first != comment.userId } + (comment.userId to name))
        publishViews()
        // Backend block: server excludes them both ways from now on.
        // A backend failure is surfaced (the local block still
        // protects this device, but the user is told it is local).
        scope.launch {
            try {
                api.blockUser(comment.userId)
                _state.update {
                    it.copy(notice = PanelNotice.BLOCKED, noticeSeq = it.noticeSeq + 1)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun unblock(userId: String) {
        val previous = blockedEntries()
        if (previous.none { it.first == userId }) return
        saveBlocked(previous.filter { it.first != userId })
        scope.launch {
            try {
                api.unblockUser(userId)
                _state.update {
                    it.copy(notice = PanelNotice.UNBLOCKED, noticeSeq = it.noticeSeq + 1)
                }
                // Their comments were excluded server-side; reload
                // so unblocking actually brings them back.
                if (_state.value.loadedOnce) load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Roll the local block back: a failed unblock must
                // not silently diverge from the server state.
                saveBlocked(previous)
                publishViews()
                fail(e)
            }
        }
    }

    /**
     * Asks the server to unshield one comment body via `reveal=<id>`.
     * The revealed copy only returns inside its cursor page, so walk
     * pages (bounded) until it appears, merging what we fetch.
     */
    fun reveal(comment: PanelCommentDto, onResult: (Boolean) -> Unit = {}) {
        val current = _state.value
        val gen = generation.get()
        scope.launch {
            try {
                var cursor: String? = null
                var found: PanelCommentDto? = null
                var pages = 0
                while (found == null && pages < MAX_REVEAL_PAGES) {
                    val response = api.comments(
                        workKey = identity.workKey,
                        chapter = identity.chapterNumber,
                        currentPage = identity.pageIndex,
                        sort = current.sort,
                        cursor = cursor,
                        revealId = comment.id,
                        isAdult = wireIsAdult,
                        adultAllowed = adultAllowed,
                    )
                    if (gen != generation.get()) {
                        onResult(false)
                        return@launch
                    }
                    flatComments = PanelThreads.merge(flatComments, response.comments)
                    found = response.comments.firstOrNull { it.id == comment.id }
                    cursor = response.nextCursor
                    pages++
                    if (cursor == null) break
                }
                publishViews()
                if (found?.body != null) {
                    // Only now may the UI drop the shield.
                    onResult(true)
                } else {
                    onResult(false)
                    fail(VersePanelException(0, "reveal_not_found"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onResult(false)
                fail(e)
            }
        }
    }

    private fun fail(e: Exception) {
        val error = errorOf(e)
        _state.update {
            it.copy(
                posting = false,
                banned = it.banned || error == PanelUiError.BANNED,
                bannedUntilMs = bannedUntilOf(e) ?: it.bannedUntilMs,
                retryAfterMs = retryAfterOf(e),
                sessionExpired = it.sessionExpired || error == PanelUiError.SIGN_IN,
                adultBlockedByServer = it.adultBlockedByServer ||
                    error == PanelUiError.ADULT_BLOCKED,
                summary = if (error == PanelUiError.ADULT_BLOCKED) null else it.summary,
                error = error,
                errorSeq = it.errorSeq + 1,
            )
        }
    }

    private fun retryAfterOf(e: Exception): Long =
        (e as? VersePanelException)?.retryAfterMs?.coerceAtLeast(0L) ?: 0L

    private fun bannedUntilOf(e: Exception): Long? =
        (e as? VersePanelException)?.bannedUntilMs?.takeIf { it > 0 }

    private fun errorOf(e: Exception, load: Boolean = false): PanelUiError {
        if (e is VersePanelException) {
            return when {
                e.isAdultBlocked -> PanelUiError.ADULT_BLOCKED

                e.isBanned -> PanelUiError.BANNED

                e.isDuplicate -> PanelUiError.DUPLICATE

                // Burst and daily caps share the rate-limit wording.
                e.isRateLimited -> PanelUiError.RATE_LIMITED

                e.isSignInRequired -> PanelUiError.SIGN_IN

                e.errorCode == "edit_window_expired" -> PanelUiError.EDIT_EXPIRED

                e.errorCode == "cannot_like_own" -> PanelUiError.CANNOT_LIKE_OWN

                e.errorCode == "panel_target_invalid" -> PanelUiError.TARGET_INVALID

                e.statusCode == 404 || e.errorCode == "not_found" -> PanelUiError.NOT_FOUND

                e.statusCode == 403 || e.errorCode == "forbidden" -> PanelUiError.FORBIDDEN

                load -> PanelUiError.LOAD_FAILED

                else -> PanelUiError.GENERIC
            }
        }
        return if (load) PanelUiError.LOAD_FAILED else PanelUiError.GENERIC
    }

    private fun replaceFlat(updated: PanelCommentDto) {
        flatComments = PanelThreads.merge(flatComments, listOf(updated))
        publishViews()
    }

    private fun cacheKey(sort: PanelCommentSort, owner: String = userNamespace()): String =
        KEY_CACHE_PREFIX + owner + ":" + identity.panelKey + "|" + sort.name

    private fun cacheResponse(
        sort: PanelCommentSort,
        response: PanelCommentsResponse,
        owner: String = userNamespace(),
    ) {
        try {
            prefs.edit()
                .putString(
                    cacheKey(sort, owner),
                    "${System.currentTimeMillis()}\n" +
                        json.encodeToString(PanelCommentsResponse.serializer(), response),
                )
                .apply()
            pruneTimestamped(KEY_CACHE_PREFIX + owner + ":", MAX_CACHE_ENTRIES)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cache is best-effort; a failed write never fails load.
        }
    }

    private fun cachedResponse(sort: PanelCommentSort): PanelCommentsResponse? {
        val raw = prefs.getString(cacheKey(sort), null) ?: return null
        val (savedAt, payload) = splitTimestamped(raw) ?: return null
        if (System.currentTimeMillis() - savedAt > STORAGE_TTL_MS) {
            prefs.edit().remove(cacheKey(sort)).apply()
            return null
        }
        return try {
            json.decodeFromString<PanelCommentsResponse>(payload)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /**
         * Removes every account's panel cache/drafts/blocks except
         * [currentUserId]'s (null = signed out: remove all, anon
         * included). Called at app start, on auth changes, and on
         * controller init, so sign-out with the reader closed
         * still purges.
         */
        fun purgeOtherUsers(context: Context, currentUserId: String?) {
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val prefixes = listOf(KEY_BLOCKED_PREFIX, KEY_DRAFT_PREFIX, KEY_CACHE_PREFIX)
            val editor = prefs.edit()
            var changed = false
            for (key in prefs.all.keys) {
                val prefix = prefixes.firstOrNull { key.startsWith(it) } ?: continue
                val rest = key.removePrefix(prefix)
                // draft/cache: "<userId>:<panelKey>...";
                // blocked: "<userId>" exactly.
                val owner = if (prefix == KEY_BLOCKED_PREFIX) {
                    rest
                } else {
                    rest.substringBefore(':')
                }
                if (owner != currentUserId) {
                    editor.remove(key)
                    changed = true
                }
            }
            if (changed) editor.apply()
        }

        const val MAX_BODY = 500
        const val EDIT_WINDOW_MS = 15 * 60 * 1000L
        private const val MAX_REVEAL_PAGES = 10
        private const val MAX_AUTO_FETCH_PAGES = 3
        private const val STORAGE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_CACHE_ENTRIES = 20
        private const val MAX_DRAFT_ENTRIES = 50
        private const val PREFS = "verse_panel"
        private const val KEY_BLOCKED_PREFIX = "blocked:"
        private const val KEY_DRAFT_PREFIX = "draft:"
        private const val KEY_CACHE_PREFIX = "cache:"
    }
}

/**
 * Builds a controller around the shared DI [VersePanelApi]
 * singleton (one refresh lock with the main API).
 */
fun createPanelCommentsController(
    context: Context,
    identity: PanelThreadIdentity,
    isAdultWork: Boolean,
    adultVerdictKnown: Boolean = false,
    adultAllowed: Boolean = false,
): PanelCommentsController {
    return PanelCommentsController(
        context = context,
        api = Injekt.get<VersePanelApi>(),
        authManager = Injekt.get<VerseAuthManager>(),
        identity = identity,
        isAdultWork = isAdultWork,
        adultVerdictKnown = adultVerdictKnown,
        adultAllowed = adultAllowed,
    )
}

private val REACTION_EMOJI = mapOf(
    "love" to "❤️",
    "laugh" to "😂",
    "shock" to "😱",
    "sad" to "😭",
    "angry" to "😡",
    "fire" to "🔥",
)

@Composable
fun PanelCommentsSheet(
    controller: PanelCommentsController,
    onDismissRequest: () -> Unit,
    /**
     * Current adult verdict from the reader, recomputed on every
     * open (metadata/source/tier may have changed since the
     * controller was created).
     */
    isAdultWork: Boolean = controller.isAdultWork,
    /** False while metadata verdict loading/unavailable: fail closed. */
    adultVerdictKnown: Boolean = controller.adultVerdictKnown,
) {
    val context = LocalContext.current
    val state by controller.state.collectAsState()
    val authState by controller.authState.collectAsState()
    val signedIn = authState is VerseAuthState.SignedIn && !state.sessionExpired
    val showAdult = rememberShowAdultContent()
    // Unknown verdict counts as adult-hidden until it lands;
    // a server adult_blocked answer gates too.
    val adultBlocked = ((isAdultWork || !adultVerdictKnown) && !showAdult) ||
        state.adultBlockedByServer
    // Keep the controller's fetch gate in sync with the live tier.
    LaunchedEffect(adultBlocked, isAdultWork, adultVerdictKnown, showAdult) {
        controller.isAdultWork = isAdultWork
        controller.adultVerdictKnown = adultVerdictKnown
        controller.adultAllowed = showAdult
        if (showAdult || (adultVerdictKnown && !isAdultWork)) {
            controller.clearAdultServerBlock()
        }
        controller.adultGateBlocked = adultBlocked &&
            !(showAdult || (adultVerdictKnown && !isAdultWork))
    }
    val scope = rememberCoroutineScope()

    var draft by remember(controller.identity.panelKey) {
        mutableStateOf(controller.loadDraft())
    }
    var replyTo by remember { mutableStateOf<PanelCommentDto?>(null) }
    var editing by remember { mutableStateOf<PanelCommentDto?>(null) }
    var spoiler by remember { mutableStateOf(false) }
    var reportTarget by remember { mutableStateOf<PanelCommentDto?>(null) }
    var deleteTarget by remember { mutableStateOf<PanelCommentDto?>(null) }
    var blockTarget by remember { mutableStateOf<PanelCommentDto?>(null) }
    var showBlockedList by remember { mutableStateOf(false) }
    val revealedIds = remember { mutableStateOf<Set<String>>(emptySet()) }

    val bannedText = if (state.bannedUntilMs > 0) {
        stringResource(
            MR.strings.verse_panel_banned_until,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(state.bannedUntilMs)),
        )
    } else {
        stringResource(MR.strings.verse_panel_banned)
    }
    val duplicateText = stringResource(MR.strings.verse_panel_duplicate)
    val rateLimitedText = stringResource(MR.strings.verse_panel_rate_limited)
    val signInText = stringResource(MR.strings.verse_panel_sign_in_required)
    val genericText = stringResource(MR.strings.verse_panel_action_failed)
    val loadFailedText = stringResource(MR.strings.verse_panel_load_failed)
    val reportedText = stringResource(MR.strings.verse_panel_reported)
    val blockedText = stringResource(MR.strings.verse_panel_blocked)
    val signInFailedText = stringResource(MR.strings.verse_panel_sign_in_failed)
    val editExpiredText = stringResource(MR.strings.verse_panel_edit_expired)
    val adultGateText = stringResource(MR.strings.verse_panel_adult_gate)
    val underReviewText = stringResource(MR.strings.verse_panel_under_review)

    LaunchedEffect(signedIn, adultBlocked) {
        if (signedIn && !adultBlocked) controller.load()
    }
    LaunchedEffect(state.errorSeq) {
        if (state.errorSeq == 0) return@LaunchedEffect
        val text = when (state.error) {
            PanelUiError.BANNED -> bannedText

            PanelUiError.DUPLICATE -> duplicateText

            PanelUiError.RATE_LIMITED -> if (state.retryAfterMs > 0) {
                val seconds = (state.retryAfterMs + 999) / 1000
                "$rateLimitedText (${seconds}s)"
            } else {
                rateLimitedText
            }

            PanelUiError.SIGN_IN -> signInText

            PanelUiError.ADULT_BLOCKED -> adultGateText

            PanelUiError.LOAD_FAILED -> loadFailedText

            PanelUiError.EDIT_EXPIRED -> editExpiredText

            // No dedicated copy yet for these; the typed mapping in
            // the controller keeps them distinct for future strings.
            PanelUiError.NOT_FOUND,
            PanelUiError.FORBIDDEN,
            PanelUiError.CANNOT_LIKE_OWN,
            PanelUiError.TARGET_INVALID,
            PanelUiError.GENERIC,
            null,
            -> genericText
        }
        context.toast(text)
    }
    LaunchedEffect(state.noticeSeq) {
        if (state.noticeSeq == 0) return@LaunchedEffect
        context.toast(
            when (state.notice) {
                PanelNotice.BLOCKED -> blockedText
                PanelNotice.UNBLOCKED, PanelNotice.REPORTED, null -> reportedText
            },
        )
    }

    // One root comment plus its replies; shared by the exact-page
    // list and the nearby-pages section below the divider.
    val panelThread: @Composable (PanelCommentDto) -> Unit = { comment ->
        Column {
            PanelCommentItem(
                comment = comment,
                currentPage = controller.identity.pageIndex,
                rootPage = comment.pageIndex,
                revealed = comment.id in revealedIds.value,
                onReveal = {
                    if (comment.body == null || comment.withheld) {
                        // Shield drops only when the body actually
                        // arrives; a failed reveal keeps it up.
                        controller.reveal(comment) { success ->
                            if (success) revealedIds.value += comment.id
                        }
                    } else {
                        revealedIds.value += comment.id
                    }
                },
                onLike = { controller.like(comment) },
                onReply = {
                    if (comment.underReview) {
                        context.toast(underReviewText)
                    } else {
                        replyTo = comment
                        editing = null
                    }
                },
                onEdit = {
                    if (System.currentTimeMillis() - comment.createdAt >
                        PanelCommentsController.EDIT_WINDOW_MS
                    ) {
                        context.toast(editExpiredText)
                    } else {
                        editing = comment
                        replyTo = null
                        draft = comment.body.orEmpty()
                        spoiler = comment.spoiler
                    }
                },
                onDelete = { deleteTarget = comment },
                onReport = { reportTarget = comment },
                onBlock = { blockTarget = comment },
            )
            for (reply in comment.replies) {
                Box(modifier = Modifier.padding(start = 40.dp, top = 10.dp)) {
                    PanelCommentItem(
                        comment = reply,
                        currentPage = controller.identity.pageIndex,
                        rootPage = comment.pageIndex,
                        revealed = reply.id in revealedIds.value,
                        onReveal = {
                            if (reply.body == null || reply.withheld) {
                                controller.reveal(reply) { success ->
                                    if (success) revealedIds.value += reply.id
                                }
                            } else {
                                revealedIds.value += reply.id
                            }
                        },
                        onLike = { controller.like(reply) },
                        // One reply level: replying to a reply
                        // joins the top thread.
                        onReply = {
                            if (comment.underReview) {
                                context.toast(underReviewText)
                            } else {
                                replyTo = comment
                                editing = null
                            }
                        },
                        onEdit = {
                            if (System.currentTimeMillis() - reply.createdAt >
                                PanelCommentsController.EDIT_WINDOW_MS
                            ) {
                                context.toast(editExpiredText)
                            } else {
                                editing = reply
                                replyTo = null
                                draft = reply.body.orEmpty()
                                spoiler = reply.spoiler
                            }
                        },
                        onDelete = { deleteTarget = reply },
                        onReport = { reportTarget = reply },
                        onBlock = { blockTarget = reply },
                    )
                }
            }
        }
    }

    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(MR.strings.verse_panel_comments_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (state.blockedUsers.isNotEmpty()) {
                    TextButton(onClick = { showBlockedList = true }) {
                        Text(
                            stringResource(MR.strings.verse_panel_block) +
                                " (${state.blockedUsers.size})",
                        )
                    }
                }
            }
            Text(
                text = stringResource(
                    MR.strings.verse_panel_composer_context,
                    controller.identity.chapterLabel.ifBlank { "?" },
                    controller.identity.pageIndex + 1,
                ) + " · " + controller.identity.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )

            when {
                !controller.identity.chapterRecognized -> {
                    // Unnumbered chapter: comments/reactions are
                    // disabled (backend keys by chapter number);
                    // sharing the panel card still works.
                    Text(
                        text = stringResource(MR.strings.verse_panel_empty_chapter),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                adultBlocked -> {
                    Text(
                        text = stringResource(MR.strings.verse_panel_adult_gate),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                !signedIn -> {
                    Text(
                        text = stringResource(MR.strings.verse_panel_sign_in_required),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = {
                            val activity = context as? Activity ?: return@Button
                            scope.launch {
                                val result = controller.authManager.signIn(activity)
                                if (result is eu.kanade.tachiyomi.data.backend.VerseSignInResult.Failure) {
                                    context.toast(signInFailedText)
                                }
                            }
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_panel_sign_in))
                    }
                }

                else -> {
                    // Reactions row.
                    Text(
                        text = stringResource(MR.strings.verse_panel_reactions),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (code in PanelReactions.CODES) {
                            val count = state.summary?.reactions?.get(code) ?: 0
                            val selected = state.summary?.myReaction == code
                            val reactionLabel = stringResource(
                                when (code) {
                                    "love" -> MR.strings.verse_panel_reaction_heart
                                    "laugh" -> MR.strings.verse_panel_reaction_laugh
                                    "shock" -> MR.strings.verse_panel_reaction_shock
                                    "sad" -> MR.strings.verse_panel_reaction_cry
                                    "angry" -> MR.strings.verse_panel_reaction_angry
                                    "fire" -> MR.strings.verse_panel_reaction_fire
                                    else -> MR.strings.verse_panel_reaction_skull
                                },
                            )
                            FilterChip(
                                selected = selected,
                                onClick = { controller.react(code) },
                                modifier = Modifier.semantics {
                                    contentDescription = reactionLabel
                                },
                                label = {
                                    Text(
                                        text = (REACTION_EMOJI[code] ?: code) +
                                            if (count > 0) " $count" else "",
                                    )
                                },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.scope == PanelCommentScope.PAGE,
                                onClick = { controller.setScope(PanelCommentScope.PAGE) },
                                label = { Text(stringResource(MR.strings.verse_panel_tab_page)) },
                            )
                            FilterChip(
                                selected = state.scope == PanelCommentScope.CHAPTER,
                                onClick = { controller.setScope(PanelCommentScope.CHAPTER) },
                                label = {
                                    Text(stringResource(MR.strings.verse_panel_tab_chapter))
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = state.sort == PanelCommentSort.TOP,
                                onClick = { controller.setSort(PanelCommentSort.TOP) },
                                label = { Text(stringResource(MR.strings.verse_panel_sort_top)) },
                            )
                            FilterChip(
                                selected = state.sort == PanelCommentSort.NEW,
                                onClick = { controller.setSort(PanelCommentSort.NEW) },
                                label = { Text(stringResource(MR.strings.verse_panel_sort_new)) },
                            )
                        }
                    }

                    if (state.offline) {
                        Text(
                            text = stringResource(MR.strings.verse_panel_offline_cached),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (state.banned) {
                        Text(
                            text = bannedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when {
                            state.loading && state.comments.isEmpty() -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }

                            state.loadedOnce && state.comments.isEmpty() &&
                                state.nearbyComments.isEmpty() -> {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (state.scope == PanelCommentScope.PAGE) {
                                                MR.strings.verse_panel_empty_page
                                            } else {
                                                MR.strings.verse_panel_empty_chapter
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    // Deeper cursor pages may still hold
                                    // this page's comments.
                                    if (state.nextCursor != null) {
                                        if (state.loadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                            )
                                        } else {
                                            TextButton(onClick = { controller.loadMore() }) {
                                                Text(
                                                    stringResource(
                                                        MR.strings.unified_search_show_more,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    items(state.comments, key = { "c:" + it.id }) { comment ->
                                        panelThread(comment)
                                    }
                                    if (state.nearbyComments.isNotEmpty()) {
                                        item(key = "nearby-divider") {
                                            Text(
                                                text = stringResource(
                                                    MR.strings.verse_panel_nearby,
                                                ) + " · " + stringResource(
                                                    MR.strings.verse_panel_comments_count,
                                                    state.nearbyComments.sumOf {
                                                        1 + it.replies.size
                                                    },
                                                ),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                        items(
                                            state.nearbyComments,
                                            key = { "n:" + it.id },
                                        ) { comment ->
                                            panelThread(comment)
                                        }
                                    }
                                    if (state.nextCursor != null) {
                                        item(key = "load-more") {
                                            Box(
                                                modifier = Modifier.fillMaxWidth(),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                if (state.loadingMore) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(24.dp),
                                                    )
                                                } else {
                                                    TextButton(
                                                        onClick = { controller.loadMore() },
                                                    ) {
                                                        Text(
                                                            stringResource(
                                                                MR.strings
                                                                    .unified_search_show_more,
                                                            ),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Composer.
                    replyTo?.let { target ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_panel_replying_to,
                                    target.displayName.ifBlank { target.username.orEmpty() },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { replyTo = null }) {
                                Text(stringResource(MR.strings.action_cancel))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            draft = it.take(PanelCommentsController.MAX_BODY)
                            if (editing == null) controller.saveDraft(draft)
                        },
                        placeholder = {
                            Text(stringResource(MR.strings.verse_panel_composer_hint))
                        },
                        supportingText = {
                            Text(
                                stringResource(
                                    MR.strings.verse_panel_chars_count,
                                    draft.length,
                                    PanelCommentsController.MAX_BODY,
                                ),
                            )
                        },
                        enabled = !state.offline && !state.banned,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(MR.strings.verse_panel_spoiler_toggle),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Switch(
                                checked = spoiler,
                                onCheckedChange = { spoiler = it },
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        if (editing != null) {
                            TextButton(
                                onClick = {
                                    editing = null
                                    draft = controller.loadDraft()
                                },
                            ) {
                                Text(stringResource(MR.strings.action_cancel))
                            }
                        }
                        Button(
                            enabled = draft.isNotBlank() && !state.posting &&
                                !state.offline && !state.banned,
                            onClick = {
                                val editingComment = editing
                                if (editingComment != null) {
                                    controller.edit(editingComment, draft, spoiler) {
                                        editing = null
                                        draft = controller.loadDraft()
                                        spoiler = false
                                    }
                                } else {
                                    controller.post(draft, replyTo?.id, spoiler) {
                                        draft = ""
                                        replyTo = null
                                        spoiler = false
                                    }
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    if (editing != null) {
                                        MR.strings.verse_panel_save_edit
                                    } else {
                                        MR.strings.verse_panel_post
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    blockTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text(stringResource(MR.strings.verse_panel_block)) },
            text = {
                Text(
                    target.displayName.ifBlank { target.username.orEmpty() }
                        .ifBlank { "Verse" },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.block(target)
                        blockTarget = null
                    },
                ) {
                    Text(stringResource(MR.strings.verse_panel_block))
                }
            },
            dismissButton = {
                TextButton(onClick = { blockTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    if (showBlockedList) {
        AlertDialog(
            onDismissRequest = { showBlockedList = false },
            title = { Text(stringResource(MR.strings.verse_panel_block)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((userId, name) in state.blockedUsers) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name.ifBlank { userId },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { controller.unblock(userId) }) {
                                Text(stringResource(MR.strings.action_remove))
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBlockedList = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    reportTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reportTarget = null },
            title = { Text(stringResource(MR.strings.verse_panel_report_title)) },
            text = {
                Column {
                    val reasons = listOf(
                        "spam" to MR.strings.verse_panel_report_spam,
                        "abuse" to MR.strings.verse_panel_report_abuse,
                        "spoiler" to MR.strings.verse_panel_report_spoiler,
                        "other" to MR.strings.verse_panel_report_other,
                    )
                    for ((code, label) in reasons) {
                        TextButton(
                            onClick = {
                                controller.report(target, code)
                                reportTarget = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(label),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reportTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            text = { Text(stringResource(MR.strings.verse_panel_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.delete(target)
                        deleteTarget = null
                    },
                ) {
                    Text(stringResource(MR.strings.verse_panel_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun PanelCommentItem(
    comment: PanelCommentDto,
    currentPage: Int,
    rootPage: Int = comment.pageIndex,
    revealed: Boolean,
    onReveal: () -> Unit,
    onLike: () -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val name = comment.displayName.ifBlank { comment.username.orEmpty() }.ifBlank { "Verse" }
    // A reply is shielded by its root's page too: under a
    // later-page root it stays hidden regardless of its own page.
    val laterPage = tachiyomi.domain.panel.PanelSpoiler
        .effectivePage(comment.pageIndex, rootPage) > currentPage
    val shielded = !revealed && (comment.withheld || comment.body == null || laterPage)
    val spoilerHidden = !revealed && !shielded &&
        (comment.spoiler || PanelSpoiler.hasSpan(comment.body.orEmpty()))

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!comment.avatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = comment.avatarUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name.take(1).uppercase(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = relativeTime(comment.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (comment.editedAt != null) {
                    Text(
                        text = "· " + stringResource(MR.strings.verse_panel_edited),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (comment.underReview) {
                    Text(
                        text = "· " + stringResource(MR.strings.verse_panel_under_review),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (laterPage) {
                    Text(
                        text = "· p." + (comment.pageIndex + 1),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when {
                comment.deleted -> Text(
                    text = stringResource(MR.strings.verse_panel_deleted_comment),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                shielded -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onReveal() }
                        .padding(10.dp),
                ) {
                    Column {
                        Text(
                            text = "████████████████████",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.blur(6.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(MR.strings.verse_panel_spoiler_shielded) +
                                " — " + stringResource(MR.strings.verse_panel_tap_reveal),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                spoilerHidden -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onReveal() }
                        .padding(10.dp),
                ) {
                    Column {
                        Text(
                            text = if (comment.spoiler) {
                                "████████████████████"
                            } else {
                                PanelSpoiler.masked(comment.body.orEmpty())
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.blur(4.dp),
                        )
                        Text(
                            text = stringResource(MR.strings.verse_panel_tap_reveal),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> Text(
                    text = PanelSpoiler.revealed(comment.body.orEmpty()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (!comment.deleted) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(onClick = onLike, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (comment.likedByMe) {
                                Icons.Outlined.Favorite
                            } else {
                                Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = stringResource(MR.strings.verse_panel_like),
                            tint = if (comment.likedByMe) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (comment.likeCount > 0) {
                        Text(
                            text = comment.likeCount.toString(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = onReply, enabled = !comment.underReview) {
                        Text(stringResource(MR.strings.verse_panel_reply))
                    }
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            if (comment.mine) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(MR.strings.verse_panel_edit)) },
                                    onClick = {
                                        menuOpen = false
                                        onEdit()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(MR.strings.verse_panel_delete)) },
                                    onClick = {
                                        menuOpen = false
                                        onDelete()
                                    },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(MR.strings.verse_panel_report)) },
                                    onClick = {
                                        menuOpen = false
                                        onReport()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(MR.strings.verse_panel_block)) },
                                    onClick = {
                                        menuOpen = false
                                        onBlock()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun relativeTime(epochMs: Long): String {
    if (epochMs <= 0) return ""
    return DateUtils.getRelativeTimeSpanString(
        epochMs,
        System.currentTimeMillis(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}
