package eu.kanade.tachiyomi.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseBackendException
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.backend.model.PublicProfileResponse
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_edit_profile
import tachiyomi.i18n.verse_follow
import tachiyomi.i18n.verse_followers
import tachiyomi.i18n.verse_following
import tachiyomi.i18n.verse_profile_back
import tachiyomi.i18n.verse_profile_follow_failed
import tachiyomi.i18n.verse_profile_go_to_sign_in
import tachiyomi.i18n.verse_profile_load_error_sentence
import tachiyomi.i18n.verse_profile_no_followers_sentence
import tachiyomi.i18n.verse_profile_no_following_sentence
import tachiyomi.i18n.verse_profile_retry
import tachiyomi.i18n.verse_profile_sign_in_sentence
import tachiyomi.i18n.verse_profile_unnamed_reader
import tachiyomi.i18n.verse_profile_user_not_found_sentence
import tachiyomi.i18n.verse_unfollow
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data class VersePublicProfileUiState(
    val isLoading: Boolean = true,
    val profile: PublicProfileResponse? = null,
    val notFound: Boolean = false,
    val loadError: Boolean = false,
    val followers: List<VerseUser> = emptyList(),
    val followersError: Boolean = false,
    val following: List<VerseUser> = emptyList(),
    val followingError: Boolean = false,
    val me: VerseUser? = null,
    val isSelf: Boolean = false,
    val canFollow: Boolean = false,
    val followError: Boolean = false,
    val followInFlight: Boolean = false,
) {
    /** Derived from the followers list, never a drifting flag. */
    val isFollowing: Boolean
        get() = me != null && followers.any { it.id == me.id }
}

class VersePublicProfileScreenModel(
    private val username: String,
    private val socialRepository: VerseSocialRepository = Injekt.get(),
    private val authManager: VerseAuthManager = Injekt.get(),
    private val api: VerseBackendApi = Injekt.get(),
    private val config: VerseBackendConfig = Injekt.get(),
) : ScreenModel {

    private val _state = MutableStateFlow(VersePublicProfileUiState())
    val state: StateFlow<VersePublicProfileUiState> = _state.asStateFlow()

    init {
        load()
        // me/canFollow/isSelf must follow the live session:
        // signing in or out (or the session expiring) while
        // this screen is open must not leave a Follow button
        // acting for a stale account, or hide it after sign-in.
        screenModelScope.launch {
            authManager.state.collect { auth ->
                val me = (auth as? VerseAuthState.SignedIn)?.user
                _state.update {
                    it.copy(
                        me = me,
                        isSelf = me != null && me.id == it.profile?.user?.id,
                        canFollow = me != null,
                    )
                }
            }
        }
    }

    fun retry() {
        _state.update { it.copy(isLoading = true, notFound = false, loadError = false) }
        load()
    }

    fun clearFollowError() {
        _state.update { it.copy(followError = false) }
    }

    /** Retries the followers/following loads after a failure. */
    fun retryPeople() {
        _state.update { it.copy(followersError = false, followingError = false) }
        load()
    }

    private fun load() {
        screenModelScope.launchIO {
            if (!config.isConfigured) {
                _state.update { it.copy(isLoading = false, loadError = true) }
                return@launchIO
            }
            val profile = try {
                api.getPublicProfile(username)
            } catch (e: VerseBackendException) {
                // 404 means the reader does not exist; anything else is a
                // load failure the user can retry.
                _state.update {
                    it.copy(
                        isLoading = false,
                        notFound = e.statusCode == 404,
                        loadError = e.statusCode != 404,
                    )
                }
                return@launchIO
            } catch (_: Exception) {
                _state.update { it.copy(isLoading = false, loadError = true) }
                return@launchIO
            }
            val userId = profile.user.id
            val followersResult = socialRepository.followersResult(userId)
            val followingResult = socialRepository.followingResult(userId)
            val followers = followersResult.getOrDefault(emptyList())
            val following = followingResult.getOrDefault(emptyList())
            val me = authManager.currentUser
            _state.update {
                it.copy(
                    isLoading = false,
                    profile = profile,
                    notFound = false,
                    loadError = false,
                    followers = followers,
                    followersError = followersResult.isFailure,
                    following = following,
                    followingError = followingResult.isFailure,
                    me = me,
                    isSelf = me?.id == userId,
                    canFollow = authManager.isSignedIn,
                    followInFlight = false,
                )
            }
        }
    }

    fun toggleFollow() {
        val state = _state.value
        val profile = state.profile ?: return
        val me = state.me ?: return
        // One toggle at a time: a second tap while the first is
        // still in flight must not race it.
        if (state.followInFlight) return
        val target = !state.isFollowing
        val previousFollowers = state.followers
        _state.update {
            it.copy(
                followInFlight = true,
                followError = false,
                followers = if (target) {
                    previousFollowers + me
                } else {
                    previousFollowers.filterNot { user -> user.id == me.id }
                },
            )
        }
        screenModelScope.launchIO {
            val ok = socialRepository.setFollowing(profile.user.id, target)
            if (!ok) {
                _state.update {
                    it.copy(
                        followInFlight = false,
                        followError = true,
                        followers = previousFollowers,
                    )
                }
            } else {
                load()
            }
        }
    }
}

/**
 * Another reader's public profile: who they are, who follows them, and
 * one clear Follow button. Empty sections say so in one plain
 * sentence; failed loads offer Retry instead of pretending to be
 * empty.
 */
class VersePublicProfileScreen(
    private val username: String,
) : Screen() {

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { VersePublicProfileScreenModel(username) }
        val state by screenModel.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val followFailedText = stringResource(MR.strings.verse_profile_follow_failed)

        LaunchedEffect(state.followError) {
            if (state.followError) {
                snackbarHostState.showSnackbar(followFailedText)
                screenModel.clearFollowError()
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = "@$username",
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { paddingValues ->
            when {
                state.isLoading -> {
                    PublicProfileSkeleton(modifier = Modifier.padding(paddingValues))
                    return@Scaffold
                }

                state.notFound -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyState(
                            message = stringResource(
                                MR.strings.verse_profile_user_not_found_sentence,
                            ),
                            actionLabel = stringResource(MR.strings.verse_profile_back),
                            onAction = navigator::pop,
                            icon = Icons.Outlined.PersonSearch,
                        )
                    }
                    return@Scaffold
                }

                state.loadError || state.profile == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentAlignment = Alignment.Center,
                    ) {
                        ErrorState(
                            message = stringResource(
                                MR.strings.verse_profile_load_error_sentence,
                            ),
                            onRetry = screenModel::retry,
                            retryLabel = stringResource(MR.strings.verse_profile_retry),
                        )
                    }
                    return@Scaffold
                }
            }
            val profile = state.profile ?: return@Scaffold
            // Item indices for the tappable stats: 0 spacer, 1 header,
            // 2 stats, 3 follow button, 4 followers, 5 following.
            val followersItemIndex = 4
            val followingItemIndex = 5
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AvatarImage(
                            avatarUrl = profile.user.avatarUrl,
                            displayName = profile.user.displayName,
                            size = 88.dp,
                        )
                        Text(
                            text = profile.user.displayName.ifBlank { username },
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        if (profile.user.bio.isNotBlank()) {
                            Text(
                                text = profile.user.bio,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                item {
                    // Only stats backed by real, tappable content are
                    // shown. The backend has no works or lists payload
                    // for other readers yet, so those numbers and the
                    // Lists section stay hidden until it does.
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = VerseSpacing.lg),
                        ) {
                            StatItem(
                                value = profile.stats.followers.toString(),
                                label = stringResource(MR.strings.verse_followers),
                                onClick = {
                                    scope.launch {
                                        listState.animateScrollToItem(followersItemIndex)
                                    }
                                },
                            )
                            StatItem(
                                value = profile.stats.following.toString(),
                                label = stringResource(MR.strings.verse_following),
                                onClick = {
                                    scope.launch {
                                        listState.animateScrollToItem(followingItemIndex)
                                    }
                                },
                            )
                        }
                    }
                }
                item {
                    when {
                        state.isSelf -> {
                            VerseSecondaryButton(
                                text = stringResource(MR.strings.verse_edit_profile),
                                onClick = {
                                    navigator.push(VerseProfileScreen(openEditProfile = true))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        state.canFollow && state.isFollowing -> {
                            VerseSecondaryButton(
                                text = stringResource(MR.strings.verse_unfollow),
                                onClick = screenModel::toggleFollow,
                                enabled = !state.followInFlight,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        state.canFollow -> {
                            VersePrimaryButton(
                                text = stringResource(MR.strings.verse_follow),
                                onClick = screenModel::toggleFollow,
                                enabled = !state.followInFlight,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        else -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_profile_sign_in_sentence,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                )
                                VersePrimaryButton(
                                    text = stringResource(MR.strings.verse_profile_go_to_sign_in),
                                    onClick = { navigator.push(VerseProfileScreen()) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                item {
                    Column {
                        SectionHeader(text = stringResource(MR.strings.verse_followers))
                        Spacer(modifier = Modifier.height(VerseSpacing.sm))
                        if (state.followersError) {
                            LoadErrorRow(onRetry = screenModel::retryPeople)
                        } else if (state.followers.isEmpty()) {
                            EmptySentence(
                                text = stringResource(
                                    MR.strings.verse_profile_no_followers_sentence,
                                ),
                            )
                        } else {
                            EntryListCard {
                                state.followers.forEachIndexed { index, user ->
                                    PublicUserRow(
                                        user = user,
                                        showDivider = index < state.followers.lastIndex,
                                    ) {
                                        user.username?.let {
                                            navigator.push(VersePublicProfileScreen(it))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Column {
                        SectionHeader(text = stringResource(MR.strings.verse_following))
                        Spacer(modifier = Modifier.height(VerseSpacing.sm))
                        if (state.followingError) {
                            LoadErrorRow(onRetry = screenModel::retryPeople)
                        } else if (state.following.isEmpty()) {
                            EmptySentence(
                                text = stringResource(
                                    MR.strings.verse_profile_no_following_sentence,
                                ),
                            )
                        } else {
                            EntryListCard {
                                state.following.forEachIndexed { index, user ->
                                    PublicUserRow(
                                        user = user,
                                        showDivider = index < state.following.lastIndex,
                                    ) {
                                        user.username?.let {
                                            navigator.push(VersePublicProfileScreen(it))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun PublicProfileSkeleton(modifier: Modifier = Modifier) {
    VerseShimmerProvider { PublicProfileSkeletonContent(modifier) }
}

@Composable
private fun PublicProfileSkeletonContent(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.xl),
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .verseShimmer(),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.5f)
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .verseShimmer(),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.35f)
                .height(14.dp)
                .clip(RoundedCornerShape(6.dp))
                .verseShimmer(),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .clip(RoundedCornerShape(VerseRadius.card))
                .verseShimmer(),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(VerseRadius.pill))
                .verseShimmer(),
        )
    }
}

/** A plain in-section sentence: no card chrome around empty text. */
@Composable
private fun EmptySentence(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VerseSpacing.md),
    )
}

@Composable
private fun PublicUserRow(
    user: VerseUser,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val readerName = user.displayName.ifBlank { user.username.orEmpty() }
        .ifBlank { stringResource(MR.strings.verse_profile_unnamed_reader) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                // One merged node naming the reader, like
                // ProfileEntryRow: TalkBack reads the person once,
                // not avatar and texts as separate stops.
                .semantics(mergeDescendants = true) {
                    contentDescription = readerName
                    if (user.username != null) {
                        role = Role.Button
                    }
                }
                .then(
                    if (user.username != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            AvatarImage(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName,
                size = 48.dp,
            )
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = readerName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                user.username?.let { username ->
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (user.username != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = VerseSpacing.lg + 48.dp + VerseSpacing.md,
                        end = VerseSpacing.lg,
                    )
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}
