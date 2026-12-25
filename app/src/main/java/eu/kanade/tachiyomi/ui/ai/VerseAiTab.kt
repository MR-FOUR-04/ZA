package eu.kanade.tachiyomi.ui.ai

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseBrickRed
import eu.kanade.presentation.theme.VerseBrickRedDeep
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.Tab
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.ai.VerseAiCardRef
import tachiyomi.domain.ai.VerseAiMessage
import tachiyomi.domain.ai.VerseAiParser
import tachiyomi.domain.ai.VerseAiSegment
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.verse_ai_attach_image
import tachiyomi.i18n.verse_ai_drawer_new_chat
import tachiyomi.i18n.verse_ai_empty_subtitle
import tachiyomi.i18n.verse_ai_empty_title
import tachiyomi.i18n.verse_ai_error_daily_limit
import tachiyomi.i18n.verse_ai_error_unavailable
import tachiyomi.i18n.verse_ai_input_placeholder
import tachiyomi.i18n.verse_ai_search_in_sources
import tachiyomi.i18n.verse_ai_send
import tachiyomi.i18n.verse_ai_sign_in_body
import tachiyomi.i18n.verse_ai_title
import tachiyomi.i18n.verse_ai_video_not_supported
import tachiyomi.i18n.verse_delete
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_nav_ai
import tachiyomi.i18n.verse_profile_sign_in_unavailable
import tachiyomi.i18n.verse_profile_signing_in
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Center bottom-navigation destination for Verse AI.
 *
 * Requires Google sign-in; signed-out users see a focused sign-in gate,
 * while signed-in users get the full source-grounded AI chat with drawer,
 * transparent memory, image attachment, and real thinking steps.
 */
data object VerseAiTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 5u,
            title = stringResource(MR.strings.verse_nav_ai),
            icon = rememberVectorPainter(Icons.Outlined.AutoAwesome),
        )

    @Composable
    override fun Content() {
        val authManager = remember { Injekt.get<VerseAuthManager>() }
        val backendConfig = remember { Injekt.get<VerseBackendConfig>() }
        val authState by authManager.state.collectAsState()

        when (authState) {
            is VerseAuthState.SignedOut -> {
                VerseAiSignInGate(
                    authManager = authManager,
                    backendConfig = backendConfig,
                )
            }

            is VerseAuthState.SignedIn -> {
                val screenModel = rememberScreenModel { VerseAiScreenModel() }
                VerseAiChatContent(screenModel = screenModel)
            }
        }
    }
}

@Composable
private fun VerseAiSignInGate(
    authManager: VerseAuthManager,
    backendConfig: VerseBackendConfig,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    val unavailableError = stringResource(MR.strings.verse_profile_sign_in_unavailable)
    val genericError = stringResource(MR.strings.verse_generic_error)

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = stringResource(MR.strings.verse_ai_title),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            VerseAiEmblem()
            Spacer(modifier = Modifier.height(VerseSpacing.xl))
            Text(
                text = stringResource(MR.strings.verse_ai_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            Text(
                text = stringResource(MR.strings.verse_ai_sign_in_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (signInError != null) {
                Spacer(modifier = Modifier.height(VerseSpacing.md))
                Text(
                    text = signInError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(VerseSpacing.xl))
            if (isSigningIn) {
                CircularProgressIndicator(
                    color = verseAccentTextColor(),
                    modifier = Modifier.size(32.dp),
                    strokeWidth = 3.dp,
                )
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                Text(
                    text = stringResource(MR.strings.verse_profile_signing_in),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                VersePrimaryButton(
                    text = stringResource(MR.strings.verse_sign_in_google),
                    icon = Icons.Outlined.Login,
                    enabled = backendConfig.isSignInConfigured,
                    onClick = {
                        val activity = context.findActivity()
                        if (activity == null || !backendConfig.isSignInConfigured) {
                            signInError = unavailableError
                            return@VersePrimaryButton
                        }
                        signInError = null
                        isSigningIn = true
                        scope.launch {
                            val result = try {
                                authManager.signIn(activity)
                            } finally {
                                isSigningIn = false
                            }
                            when (result) {
                                is VerseSignInResult.Success -> signInError = null

                                VerseSignInResult.Cancelled -> Unit

                                is VerseSignInResult.Failure -> {
                                    signInError = if (result.errorCode == "sign_in_not_configured") {
                                        unavailableError
                                    } else {
                                        genericError
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!backendConfig.isSignInConfigured) {
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    Text(
                        text = unavailableError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun VerseAiChatContent(
    screenModel: VerseAiScreenModel,
) {
    val state by screenModel.state.collectAsState()
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var showMemoriesDialog by remember { mutableStateOf(false) }

    val videoNotSupportedText = stringResource(MR.strings.verse_ai_video_not_supported)
    val imagesFailedText = stringResource(MR.strings.verse_generic_error)
    LaunchedEffect(screenModel) {
        screenModel.events.collect { event ->
            when (event) {
                VerseAiScreenModel.Event.VideoNotSupported -> {
                    snackbarHostState.showSnackbar(videoNotSupportedText)
                }

                VerseAiScreenModel.Event.ImagesFailed -> {
                    snackbarHostState.showSnackbar(imagesFailedText)
                }
            }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = VerseAiParser.MAX_IMAGES_PER_MESSAGE,
        ),
    ) { uris ->
        if (uris.isNotEmpty()) {
            screenModel.addImages(context, uris)
        }
    }

    val messages = state.activeConversation?.messages.orEmpty()
    val sendingHere = state.isSending &&
        state.sendingConversationId == state.activeConversationId
    val filteredConversations = remember(state.conversations, state.historyQuery) {
        state.filteredConversations
    }
    LaunchedEffect(messages.size, sendingHere, state.activeConversationId) {
        val total = messages.size + if (sendingHere) 1 else 0
        if (total > 0) {
            // Only follow new messages when already near the bottom, so
            // reading older history is never yanked away.
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (lastVisible >= total - 4 || sendingHere) {
                listState.animateScrollToItem(total - 1)
            }
        }
    }

    val openCard: (VerseAiCardRef) -> Unit = { card ->
        val localId = card.localId
        when {
            localId != null && card.type.equals("anime", ignoreCase = true) -> {
                navigator.push(AnimeScreen(localId))
            }

            localId != null -> {
                navigator.push(MangaScreen(localId))
            }

            else -> {
                navigator.push(
                    UnifiedSearchScreen(
                        initialQuery = card.title,
                        autoOpenSingleExact = true,
                    ),
                )
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            VerseAiDrawerContent(
                conversations = filteredConversations,
                activeConversationId = state.activeConversationId,
                historyQuery = state.historyQuery,
                memoriesCount = state.memories.size,
                onHistoryQueryChange = screenModel::updateHistoryQuery,
                onNewChat = {
                    screenModel.startNewChat()
                    scope.launch { drawerState.close() }
                },
                onSelectConversation = { id ->
                    screenModel.selectConversation(id)
                    scope.launch { drawerState.close() }
                },
                onDeleteConversation = screenModel::deleteConversation,
                onRenameConversation = screenModel::renameConversation,
                syncStatus = state.syncStatus,
                onOpenMemories = {
                    scope.launch { drawerState.close() }
                    showMemoriesDialog = true
                },
            )
        },
    ) {
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.verse_ai_title),
                    navigateUp = { scope.launch { drawerState.open() } },
                    navigationIcon = Icons.Outlined.Menu,
                    actions = {
                        IconButton(onClick = { screenModel.startNewChat() }) {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = stringResource(MR.strings.verse_ai_drawer_new_chat),
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .imePadding(),
            ) {
                if (messages.isEmpty() && !sendingHere) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        VerseAiEmblem()
                        Spacer(modifier = Modifier.height(VerseSpacing.lg))
                        Text(
                            text = stringResource(MR.strings.verse_ai_empty_title),
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(VerseSpacing.xs))
                        Text(
                            text = stringResource(MR.strings.verse_ai_empty_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(
                            horizontal = VerseSpacing.screen,
                            vertical = VerseSpacing.md,
                        ),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            VerseAiMessageItem(
                                message = msg,
                                onCardClick = openCard,
                                onSearchPickClick = { pickTitle ->
                                    navigator.push(
                                        UnifiedSearchScreen(
                                            initialQuery = pickTitle,
                                            autoOpenSingleExact = true,
                                        ),
                                    )
                                },
                                onSearchInSources = {
                                    scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) }
                                },
                                onRetry = { screenModel.retryLast(context) },
                                canRetry = !state.isSending &&
                                    msg.id == messages.lastOrNull()?.id,
                            )
                        }
                        if (sendingHere && state.thinkingSteps.isNotEmpty()) {
                            item(key = "thinking_indicator") {
                                VerseAiThinkingIndicator(steps = state.thinkingSteps)
                            }
                        }
                    }
                }

                // Bottom composer: keyboard stays usable for drafting; Send button locks gray while sending (NO Stop)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                    ) {
                        if (state.attachedImages.isNotEmpty()) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            ) {
                                itemsIndexed(state.attachedImages) { index, att ->
                                    Box(modifier = Modifier.size(64.dp)) {
                                        AsyncImage(
                                            model = att.uriString,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(VerseRadius.cover)),
                                        )
                                        IconButton(
                                            onClick = { screenModel.removeAttachedImage(index) },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(28.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f),
                                                    CircleShape,
                                                ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = stringResource(
                                                    MR.strings.verse_delete,
                                                ),
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            IconButton(
                                onClick = {
                                    mediaPicker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly,
                                        ),
                                    )
                                },
                                enabled = state.attachedImages.size < VerseAiParser.MAX_IMAGES_PER_MESSAGE,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = stringResource(MR.strings.verse_ai_attach_image),
                                    tint = if (state.attachedImages.size < VerseAiParser.MAX_IMAGES_PER_MESSAGE) {
                                        verseAccentTextColor()
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    },
                                )
                            }

                            OutlinedTextField(
                                value = state.draft,
                                onValueChange = screenModel::updateDraft,
                                placeholder = { Text(stringResource(MR.strings.verse_ai_input_placeholder)) },
                                maxLines = 4,
                                shape = RoundedCornerShape(VerseRadius.card),
                                modifier = Modifier.weight(1f),
                            )

                            val canSend = !state.isSending &&
                                (state.draft.isNotBlank() || state.attachedImages.isNotEmpty())
                            IconButton(
                                onClick = { screenModel.sendMessage(context) },
                                enabled = canSend,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (canSend) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = stringResource(MR.strings.verse_ai_send),
                                    tint = if (canSend) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMemoriesDialog) {
        VerseAiMemoriesDialog(
            memories = state.memories,
            onDeleteMemory = screenModel::deleteMemory,
            onDismiss = { showMemoriesDialog = false },
        )
    }
}

@Composable
private fun VerseAiMessageItem(
    message: VerseAiMessage,
    onCardClick: (VerseAiCardRef) -> Unit,
    onSearchPickClick: (String) -> Unit,
    onSearchInSources: () -> Unit,
    onRetry: () -> Unit,
    canRetry: Boolean,
) {
    if (message.role == "user") {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                shape = RoundedCornerShape(VerseRadius.card),
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.widthIn(max = 300.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                ) {
                    if (message.imageUris.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            message.imageUris.take(VerseAiParser.MAX_IMAGES_PER_MESSAGE).forEach { uri ->
                                AsyncImage(
                                    model = uri,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(RoundedCornerShape(VerseRadius.cover)),
                                )
                            }
                        }
                    }
                    if (message.content.isNotBlank()) {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        return
    }

    if (message.isError) {
        val noticeText = if (message.errorKind == VerseAiScreenModel.ERROR_DAILY_LIMIT) {
            val formattedTime = remember(message.resetAtMs) {
                VerseAiParser.formatResetTimeLocal(message.resetAtMs)
            }
            stringResource(MR.strings.verse_ai_error_daily_limit, formattedTime)
        } else {
            stringResource(MR.strings.verse_ai_error_unavailable)
        }
        Surface(
            shape = RoundedCornerShape(VerseRadius.card),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(VerseSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                Text(
                    text = noticeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (canRetry && message.errorKind != VerseAiScreenModel.ERROR_DAILY_LIMIT) {
                    VersePrimaryButton(
                        text = stringResource(MR.strings.action_retry),
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                VerseSecondaryButton(
                    text = stringResource(MR.strings.verse_ai_search_in_sources),
                    icon = Icons.Outlined.Explore,
                    onClick = onSearchInSources,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }

    val segments = remember(message.content, message.cards) {
        VerseAiParser.parseMessageSegments(message.content, message.cards)
    }
    val searchPickSubtitle = stringResource(MR.strings.verse_ai_search_in_sources)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        segments.forEach { segment ->
            when (segment) {
                is VerseAiSegment.Text -> {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = segment.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(VerseSpacing.md),
                        )
                    }
                }

                is VerseAiSegment.Card -> {
                    VerseAiWorkCard(
                        card = segment.card,
                        onClick = { onCardClick(segment.card) },
                    )
                }

                is VerseAiSegment.SearchPick -> {
                    VerseAiGatedSearchPick(
                        title = segment.title,
                        subtitle = searchPickSubtitle,
                        onClick = { onSearchPickClick(segment.title) },
                    )
                }
            }
        }
    }
}

/**
 * SEARCH pick gate: the pick carries only a title (no pool genres
 * ran), so it waits for a metadata verdict. Explicit hentai
 * (confidence-3 metadata) renders nothing below ALL; mature,
 * unknown and failed lookups render normally per owner policy.
 */
@Composable
private fun VerseAiGatedSearchPick(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val showAdult = rememberShowAdultContent()
    // null = verdict still out; true = explicit; false = allowed.
    val explicit by produceState<Boolean?>(initialValue = null, key1 = title) {
        val meta = withContext(Dispatchers.IO) {
            try {
                val service = Injekt.get<WorkMetadataService>()
                service.getMetadata(title, isAnime = false, anilistId = null)
                    ?: service.getMetadata(title, isAnime = true, anilistId = null)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        value = meta != null && AdultPolicy.isExplicitHentai(
            metadataGenres = meta.genres,
            metadataIsAdult = meta.isAdult,
            metadataConfidence = meta.matchConfidence,
        )
    }
    when {
        explicit == null -> Unit

        // verdict out: render nothing yet
        explicit == true && !showAdult -> Unit

        else -> VerseAiSearchPickCard(
            title = title,
            subtitle = subtitle,
            onClick = onClick,
        )
    }
}

@Composable
private fun VerseAiEmblem() {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(VerseBrickRed, VerseBrickRedDeep),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(36.dp),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
