package eu.kanade.tachiyomi.ui.ai

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.ai.VerseAiChatSync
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.ai.VerseAiApiMessage
import tachiyomi.domain.ai.VerseAiCandidate
import tachiyomi.domain.ai.VerseAiCardRef
import tachiyomi.domain.ai.VerseAiChatRequest
import tachiyomi.domain.ai.VerseAiConversation
import tachiyomi.domain.ai.VerseAiMemory
import tachiyomi.domain.ai.VerseAiMessage
import tachiyomi.domain.ai.VerseAiParser
import tachiyomi.domain.ai.VerseAiStepKind
import tachiyomi.domain.ai.VerseAiStepStatus
import tachiyomi.domain.ai.VerseAiThinkingStep
import tachiyomi.domain.ai.VerseVibeSearch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.UUID

class VerseAiScreenModel(
    private val backendApi: VerseBackendApi = Injekt.get(),
    private val store: VerseAiStore = Injekt.get(),
    private val sourceIndex: VerseAiSourceIndex = Injekt.get(),
    private val authManager: VerseAuthManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val chatSync: VerseAiChatSync = VerseAiChatSync(store, backendApi),
) : StateScreenModel<VerseAiScreenModel.State>(State()) {

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private val stateMutex = Mutex()
    private val syncMutex = Mutex()
    private var pushJob: Job? = null
    private var sendJob: Job? = null

    init {
        screenModelScope.launchIO {
            stateMutex.withLock {
                val diskConversations = store.loadConversations()
                val diskMemories = store.loadMemories()
                mutableState.update { current ->
                    val mergedConvs = (current.conversations + diskConversations)
                        .distinctBy { it.id }
                        .sortedByDescending { it.updatedAtMs }
                    val mergedMems = (current.memories + diskMemories)
                        .distinctBy { it.id }
                        .sortedByDescending { it.createdAtMs }
                    current.copy(
                        conversations = mergedConvs,
                        activeConversationId = current.activeConversationId ?: mergedConvs.firstOrNull()?.id,
                        memories = mergedMems,
                        isLoaded = true,
                    )
                }
            }
            // Account sync: restore history after clear-data/reinstall and
            // upload chats created before sign-in. Fires immediately when
            // already signed in, and again on every later sign-in.
            authManager.state
                .map { (it as? VerseAuthState.SignedIn)?.user?.id }
                .distinctUntilChanged()
                .collect { userId ->
                    if (userId != null) syncWithAccount()
                }
        }
    }

    /**
     * Pulls the account snapshot, merges it with local history, and
     * applies the result. Best-effort: offline or a backend without the
     * sync endpoints leaves local history untouched.
     */
    private suspend fun syncWithAccount() {
        syncMutex.withLock {
            mutableState.update { it.copy(syncStatus = SyncStatus.SYNCING) }
            val current = state.value
            val merged = chatSync.sync(current.conversations, current.memories)
            if (merged == null) {
                mutableState.update { it.copy(syncStatus = SyncStatus.FAILED) }
                return
            }
            stateMutex.withLock {
                mutableState.update { cur ->
                    // Keep anything created while the sync was in flight.
                    val conversations = VerseAiChatSync.mergeConversations(
                        cur.conversations,
                        merged.conversations,
                        merged.tombstones.conversations,
                    )
                    val memories = VerseAiChatSync.mergeMemories(
                        cur.memories,
                        merged.memories,
                        merged.tombstones.memories,
                    )
                    cur.copy(
                        conversations = conversations,
                        memories = memories,
                        activeConversationId = cur.activeConversationId
                            ?.takeIf { id -> conversations.any { it.id == id } }
                            ?: conversations.firstOrNull()?.id,
                        syncStatus = SyncStatus.SYNCED,
                    )
                }
            }
        }
    }

    /** Debounced best-effort push of the current snapshot to the account. */
    private fun schedulePush() {
        if (!authManager.isSignedIn) return
        pushJob?.cancel()
        pushJob = screenModelScope.launchIO {
            delay(PUSH_DEBOUNCE_MS)
            val current = state.value
            val ok = chatSync.push(current.conversations, current.memories)
            mutableState.update {
                it.copy(syncStatus = if (ok) SyncStatus.SYNCED else SyncStatus.FAILED)
            }
        }
    }

    fun updateDraft(text: String) {
        val capped = text.take(MAX_DRAFT_CHARS)
        mutableState.update { cur ->
            cur.copy(
                draft = capped,
                drafts = cur.drafts + (draftKey(cur.activeConversationId) to capped),
            )
        }
    }

    private fun draftKey(conversationId: String?): String = conversationId ?: NEW_CHAT_DRAFT_KEY

    fun updateHistoryQuery(query: String) {
        mutableState.update { it.copy(historyQuery = query) }
    }

    fun startNewChat() {
        mutableState.update {
            it.copy(
                activeConversationId = null,
                attachedImages = emptyList(),
                draft = it.drafts[NEW_CHAT_DRAFT_KEY].orEmpty(),
            )
        }
    }

    fun selectConversation(id: String) {
        mutableState.update {
            it.copy(
                activeConversationId = id,
                attachedImages = emptyList(),
                draft = it.drafts[id].orEmpty(),
            )
        }
    }

    fun renameConversation(id: String, title: String) {
        val clean = title.replace(Regex("\\s+"), " ").trim().take(80)
        if (clean.isEmpty()) return
        screenModelScope.launchIO {
            stateMutex.withLock {
                var toSave: List<VerseAiConversation> = emptyList()
                mutableState.update { cur ->
                    // Bump updatedAtMs so the rename wins sync merges.
                    val updated = cur.conversations.map { conv ->
                        if (conv.id == id) {
                            conv.copy(title = clean, updatedAtMs = System.currentTimeMillis())
                        } else {
                            conv
                        }
                    }.sortedByDescending { it.updatedAtMs }
                    toSave = updated
                    cur.copy(conversations = updated)
                }
                store.saveConversations(toSave)
            }
            schedulePush()
        }
    }

    fun deleteConversation(id: String) {
        if (state.value.sendingConversationId == id) {
            sendJob?.cancel()
        }
        screenModelScope.launchIO {
            stateMutex.withLock {
                var updatedToSave: List<VerseAiConversation> = emptyList()
                mutableState.update { current ->
                    val updated = current.conversations.filterNot { it.id == id }
                    updatedToSave = updated
                    current.copy(
                        conversations = updated,
                        drafts = current.drafts - id,
                        draft = if (current.activeConversationId == id) {
                            current.drafts[updated.firstOrNull()?.id ?: NEW_CHAT_DRAFT_KEY].orEmpty()
                        } else {
                            current.draft
                        },
                        activeConversationId = if (current.activeConversationId == id) {
                            updated.firstOrNull()?.id
                        } else {
                            current.activeConversationId
                        },
                    )
                }
                store.addConversationTombstone(id)
                store.saveConversations(updatedToSave)
            }
            schedulePush()
        }
    }

    fun deleteMemory(id: String) {
        screenModelScope.launchIO {
            stateMutex.withLock {
                var updatedToSave: List<VerseAiMemory> = emptyList()
                mutableState.update { current ->
                    val updated = current.memories.filterNot { it.id == id }
                    updatedToSave = updated
                    current.copy(memories = updated)
                }
                store.addMemoryTombstone(id)
                store.saveMemories(updatedToSave)
            }
            schedulePush()
        }
    }

    fun removeAttachedImage(index: Int) {
        mutableState.update { current ->
            if (index !in current.attachedImages.indices) return@update current
            current.copy(
                attachedImages = current.attachedImages.toMutableList().apply { removeAt(index) },
            )
        }
    }

    fun addImages(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        screenModelScope.launchIO {
            var sawVideo = false
            var sawUnsupported = false
            val validUris = mutableListOf<String>()
            for (uri in uris) {
                val mime = appContext.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
                when {
                    mime.startsWith("video/") -> sawVideo = true
                    mime.isNotEmpty() && !mime.startsWith("image/") -> sawUnsupported = true
                    else -> validUris.add(uri.toString())
                }
            }
            if (validUris.isNotEmpty()) {
                mutableState.update { current ->
                    val merged = current.attachedImages.toMutableList()
                    for (u in validUris) {
                        if (merged.size >= VerseAiParser.MAX_IMAGES_PER_MESSAGE) break
                        if (merged.none { it.uriString == u }) {
                            merged.add(AttachedImage(uriString = u))
                        }
                    }
                    current.copy(attachedImages = merged)
                }
            }
            if (sawVideo) {
                _events.send(Event.VideoNotSupported)
            } else if (sawUnsupported) {
                _events.send(Event.ImagesFailed)
            }
        }
    }

    /**
     * Re-sends the last user message after a failed reply. The failed
     * error bubble and the original user bubble are removed first so the
     * retry does not duplicate the question in history.
     */
    fun retryLast(context: Context) {
        val current = state.value
        if (current.isSending) return
        val conv = current.activeConversation ?: return
        val last = conv.messages.lastOrNull() ?: return
        if (!last.isError || last.errorKind == ERROR_DAILY_LIMIT) return
        val lastUser = conv.messages.dropLast(1).lastOrNull { it.role == "user" } ?: return
        val savedDraft = current.draft
        val appContext = context.applicationContext
        screenModelScope.launchIO {
            stateMutex.withLock {
                var toSave: List<VerseAiConversation> = emptyList()
                mutableState.update { cur ->
                    val updated = cur.conversations.map { c ->
                        if (c.id == conv.id) {
                            c.copy(
                                messages = c.messages.filterNot {
                                    it.id == last.id || it.id == lastUser.id
                                },
                            )
                        } else {
                            c
                        }
                    }
                    toSave = updated
                    cur.copy(
                        conversations = updated,
                        draft = lastUser.content,
                        attachedImages = lastUser.imageUris.map { AttachedImage(it) },
                    )
                }
                store.saveConversations(toSave)
            }
            sendMessage(appContext)
            if (savedDraft.isNotEmpty()) {
                mutableState.update { cur ->
                    cur.copy(
                        draft = savedDraft,
                        drafts = cur.drafts + (draftKey(cur.activeConversationId) to savedDraft),
                    )
                }
            }
        }
    }

    fun sendMessage(context: Context) {
        val currentState = state.value
        if (currentState.isSending) return
        val prompt = currentState.draft.trim()
        val imagesToSend = currentState.attachedImages
        if (prompt.isEmpty() && imagesToSend.isEmpty()) return

        val appContext = context.applicationContext
        val recentUserMessages = currentState.activeConversation
            ?.messages
            .orEmpty()
            .filter { it.role == "user" && !it.isError }
            .map { it.content }
            .takeLast(3)
        val isRecIntent = VerseAiParser.detectRecommendationIntent(prompt, recentUserMessages)
        val searchQueryForSources = if (VerseAiParser.detectRecommendationIntent(prompt)) {
            prompt
        } else {
            recentUserMessages.lastOrNull { VerseAiParser.detectRecommendationIntent(it) } ?: prompt
        }
        val initialSteps = buildSteps(
            includeSearch = isRecIntent,
            understanding = VerseAiStepStatus.ACTIVE,
            searching = VerseAiStepStatus.PENDING,
            writing = VerseAiStepStatus.PENDING,
        )

        val now = System.currentTimeMillis()
        val userMsg = VerseAiMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = prompt,
            imageUris = imagesToSend.map { it.uriString },
            timestampMs = now,
        )

        val convId = currentState.activeConversationId ?: UUID.randomUUID().toString()

        mutableState.update {
            it.copy(
                draft = "",
                drafts = it.drafts - draftKey(it.activeConversationId),
                attachedImages = emptyList(),
                isSending = true,
                sendingConversationId = convId,
                thinkingSteps = initialSteps,
            )
        }

        sendJob = screenModelScope.launchIO {
            try {
                // Persist the user message FIRST, before image encoding or
                // any network work, so process death mid-reply can never
                // lose a sent message.
                // Atomically persist user message
                val updatedConv = stateMutex.withLock {
                    var resultConv: VerseAiConversation? = null
                    var toSave: List<VerseAiConversation> = emptyList()
                    mutableState.update { cur ->
                        val existing = cur.conversations.firstOrNull { it.id == convId }
                        val convTitle = existing?.title?.takeIf { it.isNotBlank() }
                            ?: prompt.replace(Regex("\\s+"), " ").trim().take(48)
                                .ifBlank { "Verse AI" }
                        val next = VerseAiConversation(
                            id = convId,
                            title = convTitle,
                            updatedAtMs = now,
                            messages = existing?.messages.orEmpty() + userMsg,
                        )
                        resultConv = next
                        val nextList = listOf(next) + cur.conversations.filterNot { it.id == convId }
                        toSave = nextList
                        cur.copy(
                            conversations = nextList,
                            activeConversationId = convId,
                        )
                    }
                    store.saveConversations(toSave)
                    resultConv!!
                }

                schedulePush()

                // Encode attached images on-device (rejecting videos if any slipped through)
                val encodedImages = mutableListOf<String>()
                var sawVideo = false
                var sawImageFailure = false
                for (att in imagesToSend.take(VerseAiParser.MAX_IMAGES_PER_MESSAGE)) {
                    when (val res = VerseAiImageEncoder.encode(appContext, Uri.parse(att.uriString))) {
                        is VerseAiImageEncoder.Result.Encoded -> encodedImages.add(res.dataUrl)
                        VerseAiImageEncoder.Result.VideoNotSupported -> sawVideo = true
                        VerseAiImageEncoder.Result.Failed -> sawImageFailure = true
                    }
                }
                if (sawVideo) {
                    _events.send(Event.VideoNotSupported)
                } else if (sawImageFailure && (prompt.isNotEmpty() || encodedImages.isNotEmpty())) {
                    // Some attached images could not be read; the text
                    // still goes through, but never silently.
                    _events.send(Event.ImagesFailed)
                }
                if (prompt.isEmpty() && encodedImages.isEmpty()) {
                    appendAssistantMessage(
                        convId,
                        VerseAiMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = "",
                            timestampMs = System.currentTimeMillis(),
                            isError = true,
                            errorKind = ERROR_UNAVAILABLE,
                        ),
                    )
                    return@launchIO
                }

                // Step 2: Gather real candidates from user's installed sources ONLY for recommendation intent
                val candidates: List<VerseAiCandidate> = if (isRecIntent) {
                    mutableState.update {
                        it.copy(
                            thinkingSteps = buildSteps(
                                includeSearch = true,
                                understanding = VerseAiStepStatus.DONE,
                                searching = VerseAiStepStatus.ACTIVE,
                                writing = VerseAiStepStatus.PENDING,
                            ),
                        )
                    }
                    filterExplicitCandidates(
                        sourceIndex.gatherCandidates(searchQueryForSources),
                    )
                } else {
                    emptyList()
                }

                // Step 3: Call Verse Backend /ai/chat with strict timeout so user is never trapped
                mutableState.update {
                    it.copy(
                        thinkingSteps = buildSteps(
                            includeSearch = isRecIntent,
                            understanding = VerseAiStepStatus.DONE,
                            searching = VerseAiStepStatus.DONE,
                            writing = VerseAiStepStatus.ACTIVE,
                        ),
                    )
                }

                val recent = updatedConv.messages
                    .filterNot { it.isError }
                    .takeLast(14)
                val historyForApi = recent.mapIndexed { idx, msg ->
                    val isLast = idx == recent.lastIndex
                    VerseAiApiMessage(
                        role = msg.role,
                        content = msg.content,
                        images = if (isLast && msg.role == "user") encodedImages else emptyList(),
                    )
                }

                val memoriesText = state.value.memories.take(50).map { it.text.take(300) }
                val userLocale = Locale.getDefault().language.ifBlank { "en" }
                val apiRequest = VerseAiChatRequest(
                    messages = historyForApi,
                    candidates = candidates,
                    memories = memoriesText,
                    userLanguage = userLocale,
                    isRecommendationIntent = isRecIntent,
                    adultAllowed = sourcePreferences.animeNsfwVisible(),
                )

                val chatResult = withTimeoutOrNull(TOTAL_REPLY_TIMEOUT_MS) {
                    backendApi.aiChat(apiRequest)
                } ?: VerseAiChatResult.Unavailable

                val assistantMsg = when (chatResult) {
                    is VerseAiChatResult.Success -> {
                        val resp = chatResult.response
                        if (resp.reply.isBlank() && resp.recommendedIds.isEmpty()) {
                            appendAssistantMessage(
                                convId,
                                VerseAiMessage(
                                    id = UUID.randomUUID().toString(),
                                    role = "assistant",
                                    content = "",
                                    timestampMs = System.currentTimeMillis(),
                                    isError = true,
                                    errorKind = ERROR_UNAVAILABLE,
                                ),
                            )
                            return@launchIO
                        }
                        val candidateById = candidates.associateBy { it.id }
                        val cards = resp.recommendedIds.mapNotNull { id ->
                            candidateById[id]?.let { c ->
                                VerseAiCardRef(
                                    id = c.id,
                                    title = c.title,
                                    type = c.type,
                                    status = c.status,
                                    chapters = c.chapters,
                                    sourceId = c.sourceId,
                                    sourceName = c.sourceName,
                                    url = c.url,
                                    thumbnailUrl = c.thumbnailUrl,
                                    localId = c.localId,
                                )
                            }
                        }
                        if (resp.newMemories.isNotEmpty()) {
                            persistNewMemories(resp.newMemories)
                        }
                        VerseAiMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = resp.reply,
                            cards = cards,
                            timestampMs = System.currentTimeMillis(),
                        )
                    }

                    is VerseAiChatResult.DailyLimitReached -> {
                        VerseAiMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = "",
                            timestampMs = System.currentTimeMillis(),
                            isError = true,
                            errorKind = ERROR_DAILY_LIMIT,
                            resetAtMs = chatResult.resetAtMs,
                        )
                    }

                    VerseAiChatResult.Unavailable -> {
                        VerseAiMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = "",
                            timestampMs = System.currentTimeMillis(),
                            isError = true,
                            errorKind = ERROR_UNAVAILABLE,
                        )
                    }
                }

                appendAssistantMessage(convId, assistantMsg)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                appendAssistantMessage(
                    convId,
                    VerseAiMessage(
                        id = UUID.randomUUID().toString(),
                        role = "assistant",
                        content = "",
                        timestampMs = System.currentTimeMillis(),
                        isError = true,
                        errorKind = ERROR_UNAVAILABLE,
                    ),
                )
            } finally {
                mutableState.update {
                    it.copy(
                        isSending = false,
                        sendingConversationId = null,
                        thinkingSteps = emptyList(),
                    )
                }
            }
        }
    }

    /**
     * Drops explicit-hentai candidates from the pool (and therefore
     * from any CARD the reply can reference) below the ALL tier:
     * explicit tag, or strong tag on an NSFW source. Mature/ecchi/
     * unknown and NSFW-source-alone works stay, per owner policy.
     * SEARCH picks carry no genres; they are gated at render time
     * in the tab by the same explicit verdict on metadata.
     */
    private fun filterExplicitCandidates(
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

    private suspend fun persistNewMemories(newItems: List<String>) {
        stateMutex.withLock {
            var toSave: List<VerseAiMemory>? = null
            mutableState.update { cur ->
                val list = cur.memories.toMutableList()
                val existingNormalized = list.map { it.text.lowercase(Locale.ROOT).trim() }.toMutableSet()
                val now = System.currentTimeMillis()
                var changed = false
                for (raw in newItems) {
                    val clean = raw.trim()
                    val norm = clean.lowercase(Locale.ROOT)
                    if (clean.length >= 3 && existingNormalized.add(norm)) {
                        list.add(
                            0,
                            VerseAiMemory(
                                id = UUID.randomUUID().toString(),
                                text = clean,
                                createdAtMs = now,
                            ),
                        )
                        changed = true
                    }
                }
                if (changed) {
                    toSave = list
                    cur.copy(memories = list)
                } else {
                    cur
                }
            }
            toSave?.let { store.saveMemories(it) }
        }
        schedulePush()
    }

    private suspend fun appendAssistantMessage(convId: String, message: VerseAiMessage) {
        stateMutex.withLock {
            var toSave: List<VerseAiConversation> = emptyList()
            mutableState.update { cur ->
                val updated = cur.conversations.map { conv ->
                    if (conv.id == convId) {
                        conv.copy(
                            updatedAtMs = message.timestampMs,
                            messages = conv.messages + message,
                        )
                    } else {
                        conv
                    }
                }.sortedByDescending { it.updatedAtMs }
                toSave = updated
                cur.copy(conversations = updated)
            }
            store.saveConversations(toSave)
        }
        schedulePush()
    }

    private fun buildSteps(
        includeSearch: Boolean,
        understanding: VerseAiStepStatus,
        searching: VerseAiStepStatus,
        writing: VerseAiStepStatus,
    ): List<VerseAiThinkingStep> {
        return buildList {
            add(VerseAiThinkingStep(VerseAiStepKind.UNDERSTANDING, understanding))
            if (includeSearch) {
                add(VerseAiThinkingStep(VerseAiStepKind.SEARCHING_SOURCES, searching))
            }
            add(VerseAiThinkingStep(VerseAiStepKind.WRITING_REPLY, writing))
        }
    }

    @Immutable
    data class AttachedImage(
        val uriString: String,
    )

    @Immutable
    data class State(
        val conversations: List<VerseAiConversation> = emptyList(),
        val activeConversationId: String? = null,
        val memories: List<VerseAiMemory> = emptyList(),
        val draft: String = "",
        val historyQuery: String = "",
        val attachedImages: List<AttachedImage> = emptyList(),
        val drafts: Map<String, String> = emptyMap(),
        val isSending: Boolean = false,
        val sendingConversationId: String? = null,
        val syncStatus: SyncStatus = SyncStatus.IDLE,
        val thinkingSteps: List<VerseAiThinkingStep> = emptyList(),
        val isLoaded: Boolean = false,
    ) {
        val activeConversation: VerseAiConversation?
            get() = conversations.firstOrNull { it.id == activeConversationId }

        val filteredConversations: List<VerseAiConversation>
            get() {
                val q = historyQuery.trim()
                if (q.isEmpty()) return conversations
                return conversations.filter { conv ->
                    conv.title.contains(q, ignoreCase = true) ||
                        conv.messages.any { it.content.contains(q, ignoreCase = true) }
                }
            }
    }

    enum class SyncStatus { IDLE, SYNCING, SYNCED, FAILED }

    sealed interface Event {
        data object VideoNotSupported : Event
        data object ImagesFailed : Event
    }

    companion object {
        const val ERROR_DAILY_LIMIT = "daily_limit"
        const val ERROR_UNAVAILABLE = "unavailable"
        private const val TOTAL_REPLY_TIMEOUT_MS = 52_000L
        private const val PUSH_DEBOUNCE_MS = 1_200L
        private const val MAX_DRAFT_CHARS = 4_000
        private const val NEW_CHAT_DRAFT_KEY = "__new_chat__"
    }
}
