package eu.kanade.tachiyomi.ui.profile

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.SystemEquippedStore
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.backend.VerseSyncState
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.ui.history.HistoriesTab
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.more.SettingsHubScreen
import eu.kanade.tachiyomi.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.ui.system.SystemAvatarFrame
import eu.kanade.tachiyomi.ui.system.SystemBannerArt
import eu.kanade.tachiyomi.ui.system.SystemRankEmblem
import eu.kanade.tachiyomi.ui.system.SystemVisuals
import eu.kanade.tachiyomi.ui.system.systemItemName
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.file_picker_error
import tachiyomi.i18n.history
import tachiyomi.i18n.label_settings
import tachiyomi.i18n.verse_bio
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_change_avatar
import tachiyomi.i18n.verse_choose_username
import tachiyomi.i18n.verse_create_list
import tachiyomi.i18n.verse_delete
import tachiyomi.i18n.verse_delete_account
import tachiyomi.i18n.verse_delete_account_confirm
import tachiyomi.i18n.verse_discover_offline_banner
import tachiyomi.i18n.verse_display_name
import tachiyomi.i18n.verse_downloads_see_titles
import tachiyomi.i18n.verse_edit_profile
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_library_create_list
import tachiyomi.i18n.verse_library_discover_titles
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.i18n.verse_list_private
import tachiyomi.i18n.verse_list_public
import tachiyomi.i18n.verse_list_title_hint
import tachiyomi.i18n.verse_my_lists
import tachiyomi.i18n.verse_profile
import tachiyomi.i18n.verse_profile_account
import tachiyomi.i18n.verse_profile_avatar_sign_in
import tachiyomi.i18n.verse_profile_avatar_too_large
import tachiyomi.i18n.verse_profile_avatar_type_invalid
import tachiyomi.i18n.verse_profile_creating_list
import tachiyomi.i18n.verse_profile_deleting_account
import tachiyomi.i18n.verse_profile_error_no_google_account
import tachiyomi.i18n.verse_profile_error_username_unavailable
import tachiyomi.i18n.verse_profile_following_empty
import tachiyomi.i18n.verse_profile_following_title
import tachiyomi.i18n.verse_profile_last_synced
import tachiyomi.i18n.verse_profile_list_checking_count
import tachiyomi.i18n.verse_profile_list_checking_one
import tachiyomi.i18n.verse_profile_list_more_title_one
import tachiyomi.i18n.verse_profile_list_more_titles
import tachiyomi.i18n.verse_profile_load_error_sentence
import tachiyomi.i18n.verse_profile_no_lists_sentence
import tachiyomi.i18n.verse_profile_not_synced_yet
import tachiyomi.i18n.verse_profile_open_profile
import tachiyomi.i18n.verse_profile_open_reader
import tachiyomi.i18n.verse_profile_retry
import tachiyomi.i18n.verse_profile_saving
import tachiyomi.i18n.verse_profile_sign_in_sentence
import tachiyomi.i18n.verse_profile_sign_in_unavailable
import tachiyomi.i18n.verse_profile_sign_out_confirm
import tachiyomi.i18n.verse_profile_signing_in
import tachiyomi.i18n.verse_profile_sources
import tachiyomi.i18n.verse_profile_stats_chapters
import tachiyomi.i18n.verse_profile_stats_episodes
import tachiyomi.i18n.verse_profile_stats_titles
import tachiyomi.i18n.verse_profile_unnamed_reader
import tachiyomi.i18n.verse_profile_updates
import tachiyomi.i18n.verse_profile_uploading_avatar
import tachiyomi.i18n.verse_save
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.i18n.verse_sign_out
import tachiyomi.i18n.verse_sync_failed
import tachiyomi.i18n.verse_sync_now
import tachiyomi.i18n.verse_synced
import tachiyomi.i18n.verse_syncing
import tachiyomi.i18n.verse_username_hint
import tachiyomi.i18n.verse_username_label
import tachiyomi.i18n.verse_username_rules
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import java.text.DateFormat
import java.util.Date

/**
 * Verse profile: who you are in Verse, and the one place sign-in is
 * offered. The app is fully usable signed out — every entry below works
 * without an account; signing in only adds sync, lists and people.
 */
class VerseProfileScreen(
    private val openEditProfile: Boolean = false,
) : Screen() {
    @Composable
    override fun Content() {
        val screenModel = rememberScreenModel { VerseProfileScreenModel() }
        VerseProfileContent(
            showBackButton = true,
            openEditProfile = openEditProfile,
            screenModel = screenModel,
        )
    }
}

/**
 * Verse text field: Line hairline border at rest, gold border while
 * focused (gold = active state), 16dp corners.
 *
 * The label sits above the field instead of in the field's label
 * slot: the slot ellipsizes a long label at narrow widths and large
 * font scales, while a label above wraps in full. TalkBack keeps
 * the association through the field's content description, and the
 * visible label is cleared from semantics so it is not announced
 * twice.
 */
@Composable
internal fun VerseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    singleLine: Boolean = false,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {},
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            supportingText = supportingText?.let { text -> { Text(text = text) } },
            singleLine = singleLine,
            shape = RoundedCornerShape(VerseRadius.card),
            colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedBorderColor = verseGoldTextColor(),
            ),
            modifier =
            Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label },
        )
    }
}

/**
 * One metadata line under a cover title (DESIGN.md §4): gold star +
 * rating when the AniList score is known, then the work type. The
 * line height is reserved so grid rows stay aligned.
 */
@Composable
internal fun WorkMetadataLine(
    type: WorkType,
    score: Int?,
) {
    val rating = formatVerseRating(score)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        modifier = Modifier.heightIn(min = 18.dp),
    ) {
        if (rating != null) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = verseGoldTextColor(),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = rating,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            text = workTypeLabel(type),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
internal fun VerseProfileContent(
    showBackButton: Boolean,
    openEditProfile: Boolean = false,
    screenModel: VerseProfileScreenModel,
) {
    val navigator = LocalNavigator.currentOrThrow
    val state by screenModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var listsExpanded by remember { mutableStateOf(false) }
    var findPeopleVisible by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }

    // One session per dialog opening: fields start fresh from the
    // current profile (or empty) on every open, so cancelled edits
    // never resurface, while a save failure inside the same
    // opening keeps what the user typed.
    var editProfileSession by rememberSaveable { mutableStateOf(0) }
    var createListSession by rememberSaveable { mutableStateOf(0) }
    val openEditProfileDialog: () -> Unit = {
        if (!screenModel.state.value.showEditProfile) editProfileSession += 1
        screenModel.setShowEditProfile(true)
    }
    val openCreateListDialog: () -> Unit = {
        if (!screenModel.state.value.showCreateList) createListSession += 1
        screenModel.setShowCreateList(true)
    }

    // The read and upload run in the screen-model scope, so
    // rotation mid-read cannot drop the pick.
    val avatarPicker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) {
                screenModel.onAvatarPicked(context, uri)
            }
        }
    val launchAvatarPicker: () -> Unit = {
        try {
            avatarPicker.launch("image/*")
        } catch (_: ActivityNotFoundException) {
            context.toast(MR.strings.file_picker_error)
        }
    }

    // "Edit profile" from the public profile lands here with the
    // editor already open — one push, no hunting for the row again.
    LaunchedEffect(openEditProfile, state.user) {
        if (openEditProfile && state.user != null) {
            openEditProfileDialog()
        }
    }

    // Tab jumps from a pushed profile must pop back to the root
    // first, or the tab switches invisibly underneath this screen.
    val goToTab: (HomeScreen.Tab) -> Unit = { tab ->
        if (showBackButton) {
            navigator.popUntilRoot()
        }
        scope.launch { HomeScreen.openTab(tab) }
    }

    // A stuck operation must never trap the user: after 30 seconds
    // the working dialog gives up and says so.
    LaunchedEffect(state.isWorking) {
        if (state.isWorking) {
            delay(30_000)
            if (screenModel.state.value.isWorking) {
                screenModel.cancelWorking(timedOut = true)
            }
        }
    }

    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                navigateUp = if (showBackButton) ({ navigator.pop() }) else null,
                title = stringResource(MR.strings.verse_profile),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        if (state.isLoading) {
            ProfileSkeleton(
                modifier =
                Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier =
            Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = VerseSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
        ) {
            item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }

            val user = state.user
            item {
                Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg)) {
                    if (user == null) {
                        SignedOutHeader(
                            isWorking = state.isWorking,
                            signInConfigured = state.signInConfigured,
                            onSignIn = {
                                (context as? Activity)?.let { screenModel.signIn(it) }
                            },
                            onDiscover = { goToTab(HomeScreen.Tab.Browse()) },
                        )
                    } else {
                        SignedInHeader(
                            user = user,
                            onChangeAvatar = launchAvatarPicker,
                        )
                        if (state.needsUsername) {
                            ChooseUsernameContent(onSave = screenModel::saveUsername)
                        }
                    }
                    StatsCard(
                        localStats = state.localStats,
                        onTitlesClick = { goToTab(HomeScreen.Tab.Library()) },
                        onHistoryClick = { navigator.push(HistoriesTab) },
                    )
                }
            }

            item {
                EntryListCard {
                    if (user != null) {
                        ProfileEntryRow(
                            icon = Icons.Outlined.CollectionsBookmark,
                            label = stringResource(MR.strings.verse_my_lists),
                            onClick = { listsExpanded = !listsExpanded },
                            chevronRotated = listsExpanded,
                        )
                        if (listsExpanded) {
                            MyListsSection(
                                state = state,
                                onRetry = screenModel::retrySignedInData,
                                onCreateList = openCreateListDialog,
                                onOpenList = { listId, title ->
                                    navigator.push(VerseListDetailScreen(listId, title))
                                },
                            )
                        }
                    }
                    ProfileEntryRow(
                        icon = Icons.Outlined.Download,
                        label = stringResource(MR.strings.verse_downloads_see_titles),
                        onClick = { navigator.push(DownloadsTab) },
                    )
                    ProfileEntryRow(
                        icon = Icons.Outlined.Notifications,
                        label = stringResource(MR.strings.verse_profile_updates),
                        onClick = { goToTab(HomeScreen.Tab.Updates) },
                    )
                    ProfileEntryRow(
                        icon = Icons.Outlined.History,
                        label = stringResource(MR.strings.history),
                        onClick = { navigator.push(HistoriesTab) },
                    )
                    ProfileEntryRow(
                        icon = Icons.Outlined.Extension,
                        label = stringResource(MR.strings.verse_profile_sources),
                        onClick = { navigator.push(SourcesScreen()) },
                    )
                    ProfileEntryRow(
                        icon = Icons.Outlined.Settings,
                        label = stringResource(MR.strings.label_settings),
                        onClick = { navigator.push(SettingsHubScreen()) },
                        showDivider = false,
                    )
                }
            }

            if (user != null) {
                item {
                    Column {
                        SectionHeader(
                            text = stringResource(MR.strings.verse_profile_following_title),
                        )
                        Spacer(modifier = Modifier.height(VerseSpacing.sm))
                        if (state.followingError) {
                            LoadErrorRow(onRetry = screenModel::retrySignedInData)
                        } else if (state.following.isEmpty()) {
                            EmptyState(
                                message =
                                stringResource(
                                    MR.strings.verse_profile_following_empty,
                                ),
                                actionLabel =
                                stringResource(
                                    MR.strings.verse_profile_open_reader,
                                ),
                                onAction = { findPeopleVisible = true },
                                icon = Icons.Outlined.People,
                            )
                        } else {
                            EntryListCard {
                                state.following.forEachIndexed { index, followed ->
                                    FollowedUserRow(
                                        user = followed,
                                        showDivider = index < state.following.lastIndex,
                                        onClick = {
                                            followed.username?.let {
                                                navigator.push(VersePublicProfileScreen(it))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (findPeopleVisible || state.following.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(VerseSpacing.lg))
                            FindPeopleRow(
                                resetKey = findPeopleVisible,
                                // While Choose-username holds the one
                                // primary, Find-people steps back.
                                demotePrimary = state.needsUsername,
                                onOpenProfile = { username ->
                                    navigator.push(VersePublicProfileScreen(username))
                                },
                            )
                        }
                    }
                }

                item {
                    Column {
                        SectionHeader(text = stringResource(MR.strings.verse_profile_account))
                        Spacer(modifier = Modifier.height(VerseSpacing.sm))
                        EntryListCard {
                            SyncEntryRow(
                                syncState = state.syncState,
                                onSyncNow = screenModel::syncNow,
                            )
                            ProfileEntryRow(
                                icon = Icons.Outlined.Edit,
                                label = stringResource(MR.strings.verse_edit_profile),
                                onClick = openEditProfileDialog,
                            )
                            ProfileEntryRow(
                                icon = Icons.Outlined.Logout,
                                label = stringResource(MR.strings.verse_sign_out),
                                onClick = { showSignOutConfirm = true },
                            )
                            ProfileEntryRow(
                                icon = Icons.Outlined.Delete,
                                label = stringResource(MR.strings.verse_delete_account),
                                onClick = { screenModel.setShowDeleteConfirm(true) },
                                isDestructive = true,
                                showDivider = false,
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
        }
    }

    if (state.isWorking) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {
                TextButton(
                    onClick = { screenModel.cancelWorking() },
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = verseGoldTextColor(),
                    ),
                ) {
                    Text(stringResource(MR.strings.verse_cancel))
                }
            },
            text = {
                // The dialog's text slot is finite: at short
                // heights and large font scales the status line
                // outgrew it. Scrolling the slot keeps every
                // line reachable; when it fits there is no
                // scroll range.
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        // Weighted so the status wraps inside the
                        // width the spinner leaves it instead of
                        // painting past the dialog edge; the
                        // scroll slot above bounds the height.
                        Text(
                            stringResource(
                                when (state.workingOp) {
                                    VerseWorkingOp.SigningIn -> MR.strings.verse_profile_signing_in
                                    VerseWorkingOp.SavingProfile -> MR.strings.verse_profile_saving
                                    VerseWorkingOp.UploadingAvatar -> MR.strings.verse_profile_uploading_avatar
                                    VerseWorkingOp.CreatingList -> MR.strings.verse_profile_creating_list
                                    VerseWorkingOp.DeletingAccount -> MR.strings.verse_profile_deleting_account
                                    null -> MR.strings.verse_syncing
                                },
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            },
        )
    }

    state.error?.let { errorCode ->
        val retryAction: (() -> Unit)? =
            when (errorCode) {
                "profile_update_failed", "username_unavailable" -> {
                    {
                        screenModel.dismissError()
                        openEditProfileDialog()
                    }
                }

                "avatar_upload_failed", "avatar_too_large", "avatar_type_invalid", "avatar_sign_in_required" -> {
                    {
                        screenModel.dismissError()
                        launchAvatarPicker()
                    }
                }

                "list_create_failed" -> {
                    {
                        screenModel.dismissError()
                        openCreateListDialog()
                    }
                }

                "delete_failed" -> {
                    {
                        screenModel.dismissError()
                        screenModel.setShowDeleteConfirm(true)
                    }
                }

                else -> {
                    if (state.user == null) {
                        {
                            screenModel.dismissError()
                            (context as? Activity)?.let { screenModel.signIn(it) }
                        }
                    } else {
                        null
                    }
                }
            }
        AlertDialog(
            onDismissRequest = screenModel::dismissError,
            confirmButton = {
                // OK stays neutral: Retry is the one gold action.
                TextButton(
                    onClick = screenModel::dismissError,
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(stringResource(MR.strings.action_ok))
                }
            },
            dismissButton =
            if (retryAction != null) {
                {
                    TextButton(
                        onClick = retryAction,
                        colors =
                        ButtonDefaults.textButtonColors(
                            contentColor = verseGoldTextColor(),
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_profile_retry))
                    }
                }
            } else {
                null
            },
            text = {
                // The dialog's text slot is finite: at short
                // heights and large font scales the message's
                // last lines were clipped. Scrolling the slot
                // keeps every line reachable; when the text
                // fits there is no scroll range.
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            when (errorCode) {
                                "avatar_too_large" -> {
                                    MR.strings.verse_profile_avatar_too_large
                                }

                                "avatar_type_invalid" -> {
                                    MR.strings.verse_profile_avatar_type_invalid
                                }

                                "avatar_sign_in_required" -> {
                                    MR.strings.verse_profile_avatar_sign_in
                                }

                                "no_google_account" -> {
                                    MR.strings.verse_profile_error_no_google_account
                                }

                                "network_error" -> {
                                    MR.strings.verse_discover_offline_banner
                                }

                                "sign_in_not_configured" -> {
                                    MR.strings.verse_profile_sign_in_unavailable
                                }

                                "username_unavailable" -> {
                                    MR.strings.verse_profile_error_username_unavailable
                                }

                                else -> {
                                    MR.strings.verse_generic_error
                                }
                            },
                        ),
                    )
                }
            },
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            text = {
                // The title scrolls with the body instead of
                // sitting in the dialog's title slot: at short
                // heights and large font scales the fixed
                // chrome (title lines plus stacked buttons)
                // squeezed the text slot to nothing and clipped
                // the dismiss button. With the title as the
                // first scroll item the buttons stay pinned and
                // fully visible, and every line stays reachable;
                // when everything fits there is no scroll range.
                Column(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(MR.strings.verse_sign_out),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(stringResource(MR.strings.verse_profile_sign_out_confirm))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirm = false
                        screenModel.signOut()
                    },
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = verseGoldTextColor(),
                    ),
                ) {
                    Text(stringResource(MR.strings.verse_sign_out))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutConfirm = false },
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(stringResource(MR.strings.verse_cancel))
                }
            },
        )
    }

    if (state.showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { screenModel.setShowDeleteConfirm(false) },
            text = {
                // The title scrolls with the body instead of
                // sitting in the dialog's title slot: at short
                // heights and large font scales the fixed
                // chrome (title lines plus stacked buttons)
                // squeezed the text slot to nothing and clipped
                // the dismiss button. With the title as the
                // first scroll item the buttons stay pinned and
                // fully visible, and every line stays reachable;
                // when everything fits there is no scroll range.
                Column(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(MR.strings.verse_delete_account),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(stringResource(MR.strings.verse_delete_account_confirm))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = screenModel::deleteAccount,
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Text(text = stringResource(MR.strings.verse_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { screenModel.setShowDeleteConfirm(false) },
                    colors =
                    ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Text(stringResource(MR.strings.verse_cancel))
                }
            },
        )
    }

    if (state.showEditProfile) {
        state.user?.let { user ->
            key(editProfileSession) {
                EditProfileDialog(
                    user = user,
                    onDismiss = { screenModel.setShowEditProfile(false) },
                    onSave = screenModel::saveProfile,
                )
            }
        }
    }

    if (state.showCreateList) {
        key(createListSession) {
            CreateListDialog(
                onDismiss = { screenModel.setShowCreateList(false) },
                onCreate = screenModel::createList,
            )
        }
    }
}

/** Shimmering placeholder mirroring the profile layout while auth loads. */
@Composable
private fun ProfileSkeleton(modifier: Modifier = Modifier) {
    VerseShimmerProvider { ProfileSkeletonContent(modifier) }
}

@Composable
private fun ProfileSkeletonContent(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
        modifier =
        modifier.padding(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.xl,
        ),
    ) {
        Box(
            modifier =
            Modifier
                .size(88.dp)
                .clip(CircleShape)
                .verseShimmer(),
        )
        Box(
            modifier =
            Modifier
                .fillMaxWidth(0.5f)
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .verseShimmer(),
        )
        Box(
            modifier =
            Modifier
                .fillMaxWidth(0.35f)
                .height(14.dp)
                .clip(RoundedCornerShape(6.dp))
                .verseShimmer(),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Box(
            modifier =
            Modifier
                .fillMaxWidth()
                .height(76.dp)
                .clip(RoundedCornerShape(VerseRadius.card))
                .verseShimmer(),
        )
        Box(
            modifier =
            Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(VerseRadius.card))
                .verseShimmer(),
        )
    }
}

@Composable
private fun SignedOutHeader(
    isWorking: Boolean,
    signInConfigured: Boolean,
    onSignIn: () -> Unit,
    onDiscover: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier =
            Modifier.padding(
                horizontal = VerseSpacing.xl,
                vertical = VerseSpacing.xl,
            ),
        ) {
            Box(
                modifier =
                Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccountCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(52.dp),
                )
            }
            Text(
                text =
                stringResource(
                    if (signInConfigured) {
                        MR.strings.verse_profile_sign_in_sentence
                    } else {
                        MR.strings.verse_profile_sign_in_unavailable
                    },
                ),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            if (signInConfigured) {
                VersePrimaryButton(
                    text = stringResource(MR.strings.verse_sign_in_google),
                    onClick = onSignIn,
                    enabled = !isWorking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tourTarget(VerseTourController.TARGET_SIGN_IN),
                )
            } else {
                VersePrimaryButton(
                    text = stringResource(MR.strings.verse_library_discover_titles),
                    onClick = onDiscover,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SignedInHeader(
    user: VerseUser,
    onChangeAvatar: () -> Unit,
) {
    val context = LocalContext.current
    SystemEquippedStore.load(context)
    val equipped by SystemEquippedStore.state.collectAsState()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .tourTarget(VerseTourController.TARGET_PROFILE_HEADER),
    ) {
        // Equipped System banner + frame + rank/title identity.
        Box(
            modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp)),
        ) {
            SystemBannerArt(
                SystemVisuals.of(equipped.banner),
                Modifier.fillMaxWidth().height(120.dp),
            )
            Row(
                modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SystemAvatarFrame(
                        SystemVisuals.of(equipped.frame),
                        user.displayName.ifBlank { user.username.orEmpty() }.ifBlank { "V" },
                        modifier = Modifier.size(72.dp),
                    )
                    if (user.avatarUrl != null) {
                        AvatarImage(
                            avatarUrl = user.avatarUrl,
                            displayName = user.displayName,
                            size = 58.dp,
                        )
                    }
                }
                Column {
                    Text(
                        text = systemItemName(equipped.title),
                        color = SystemVisuals.of(equipped.title).primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = equipped.rank,
                        color = SystemVisuals.textPrimary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
            SystemRankEmblem(
                equipped.rank,
                equipped.grade,
                Modifier.align(Alignment.TopEnd).padding(10.dp),
            )
        }
        Text(
            text =
            user.displayName
                .ifBlank { user.username.orEmpty() }
                .ifBlank { stringResource(MR.strings.verse_profile_unnamed_reader) },
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        user.username?.let { username ->
            Text(
                text = "@$username",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (user.bio.isNotBlank()) {
            Text(
                text = user.bio,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        TextButton(
            onClick = onChangeAvatar,
            colors =
            ButtonDefaults.textButtonColors(
                contentColor = verseGoldTextColor(),
            ),
        ) {
            Text(stringResource(MR.strings.verse_change_avatar))
        }
    }
}

@Composable
internal fun AvatarImage(
    avatarUrl: String?,
    displayName: String,
    size: androidx.compose.ui.unit.Dp,
) {
    if (avatarUrl != null) {
        AsyncImage(
            model = avatarUrl,
            contentDescription = displayName,
            contentScale = ContentScale.Crop,
            modifier =
            Modifier
                .size(size)
                .clip(CircleShape),
        )
    } else {
        Box(
            modifier =
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.6f),
            )
        }
    }
}

@Composable
private fun StatsCard(
    localStats: VerseLocalStats,
    onTitlesClick: () -> Unit,
    onHistoryClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = VerseSpacing.lg),
        ) {
            StatItem(
                value = localStats.titlesFollowed.toString(),
                label = stringResource(MR.strings.verse_profile_stats_titles),
                onClick = onTitlesClick,
                modifier = Modifier.weight(1f),
            )
            StatItem(
                value = localStats.chaptersRead.toString(),
                label = stringResource(MR.strings.verse_profile_stats_chapters),
                onClick = onHistoryClick,
                modifier = Modifier.weight(1f),
            )
            StatItem(
                value = localStats.episodesWatched.toString(),
                label = stringResource(MR.strings.verse_profile_stats_episodes),
                onClick = onHistoryClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun StatItem(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
        modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "$value $label" }
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            ).padding(vertical = VerseSpacing.xs),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        // No line cap: a capped label ellipsized in several
        // locales even at fontScale 1.0. The stats card grows
        // in the profile's LazyColumn instead.
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
internal fun EntryListCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
internal fun ProfileEntryRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    showDivider: Boolean = true,
    chevronRotated: Boolean = false,
) {
    val contentColor =
        if (isDestructive) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    role = Role.Button
                }.clickable(onClick = onClick)
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            Box(
                modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDestructive) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint =
                    if (isDestructive) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            // No line cap: the label is real content and must
            // never lose glyphs to an ellipsis (several locales
            // overflowed one line at 320dp even at fontScale
            // 1.0). The row sits in a LazyColumn item with only
            // a height floor, so it grows.
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(if (chevronRotated) 90f else 0f),
            )
        }
        if (showDivider) {
            Box(
                modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = VerseSpacing.lg + 40.dp + VerseSpacing.md,
                        end = VerseSpacing.lg,
                    ).height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

/** A load failure in plain words, with the way back. */
@Composable
internal fun LoadErrorRow(onRetry: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(MR.strings.verse_profile_load_error_sentence),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        VerseSecondaryButton(
            text = stringResource(MR.strings.verse_profile_retry),
            onClick = onRetry,
        )
    }
}

@Composable
private fun MyListsSection(
    state: VerseProfileUiState,
    onRetry: () -> Unit,
    onCreateList: () -> Unit,
    onOpenList: (listId: String, title: String) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        modifier =
        Modifier.padding(
            horizontal = VerseSpacing.lg,
            vertical = VerseSpacing.md,
        ),
    ) {
        if (state.listsError) {
            LoadErrorRow(onRetry = onRetry)
        } else if (state.lists.isEmpty()) {
            Text(
                text = stringResource(MR.strings.verse_profile_no_lists_sentence),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            state.lists.forEach { listResponse ->
                // Only tier-visible titles reach the preview
                // (and its TalkBack description below): the
                // model filters known-adult titles out, an
                // all-hidden list names the tier count
                // instead of titles, and while previews are
                // resolving no titles show at all.
                val listPreview = state.listPreviews[listResponse.list.id]
                val tierHiddenText =
                    when {
                        listPreview == null -> {
                            null
                        }

                        // Pre-init counts spike against fail-closed
                        // warnings: show no count until ready.
                        !listPreview.extensionsReady -> {
                            null
                        }

                        listPreview.hiddenCount == 1 -> {
                            stringResource(
                                MR.strings.verse_library_tier_hidden_one,
                            )
                        }

                        listPreview.hiddenCount > 1 -> {
                            stringResource(
                                MR.strings.verse_library_tier_hidden_count,
                                listPreview.hiddenCount,
                            )
                        }

                        else -> {
                            null
                        }
                    }
                // Titles hidden only while their identity is
                // being re-checked are named as checking, so
                // a list never silently loses a title the
                // tier has not proven adult.
                val checkingText =
                    when {
                        listPreview == null -> {
                            null
                        }

                        !listPreview.extensionsReady -> {
                            null
                        }

                        listPreview.checkingCount == 1 -> {
                            stringResource(
                                MR.strings.verse_profile_list_checking_one,
                            )
                        }

                        listPreview.checkingCount > 1 -> {
                            stringResource(
                                MR.strings.verse_profile_list_checking_count,
                                listPreview.checkingCount,
                            )
                        }

                        else -> {
                            null
                        }
                    }
                // Cap the spoken titles at three plus a count:
                // a long list must not read every title aloud.
                val moreTitlesText =
                    when {
                        listPreview == null -> {
                            null
                        }

                        listPreview.visibleTitles.size == 4 -> {
                            stringResource(
                                MR.strings.verse_profile_list_more_title_one,
                            )
                        }

                        listPreview.visibleTitles.size > 4 -> {
                            stringResource(
                                MR.strings.verse_profile_list_more_titles,
                                listPreview.visibleTitles.size - 3,
                            )
                        }

                        else -> {
                            null
                        }
                    }
                val preview =
                    when {
                        listPreview == null -> {
                            ""
                        }

                        listPreview.visibleTitles.isNotEmpty() -> {
                            listOfNotNull(
                                (
                                    listPreview.visibleTitles.take(3) +
                                        listOfNotNull(moreTitlesText)
                                    ).joinToString(),
                                checkingText,
                            ).joinToString(" · ")
                        }

                        listPreview.totalCount > 0 -> {
                            listOfNotNull(
                                tierHiddenText,
                                checkingText,
                            ).joinToString(" · ")
                        }

                        else -> {
                            listResponse.list.description
                        }
                    }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription =
                                listOf(
                                    listResponse.list.title,
                                    preview,
                                    // A mixed list names its hidden
                                    // count aloud too, not only when
                                    // every title is hidden.
                                    if (listPreview?.visibleTitles?.isNotEmpty() == true) {
                                        tierHiddenText
                                    } else {
                                        null
                                    },
                                ).filterNotNull()
                                    .filter { it.isNotBlank() }
                                    .joinToString(". ")
                            role = Role.Button
                        }.clickable {
                            onOpenList(listResponse.list.id, listResponse.list.title)
                        }.padding(vertical = VerseSpacing.sm),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = listResponse.list.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (preview.isNotBlank()) {
                            Text(
                                text = preview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        VerseSecondaryButton(
            text = stringResource(MR.strings.verse_create_list),
            onClick = onCreateList,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FollowedUserRow(
    user: VerseUser,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val displayName =
        user.displayName
            .ifBlank { user.username.orEmpty() }
            .ifBlank { stringResource(MR.strings.verse_profile_unnamed_reader) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    contentDescription =
                        listOfNotNull(
                            displayName,
                            user.username?.let { "@$it" },
                        ).joinToString(". ")
                    if (user.username != null) {
                        role = Role.Button
                    }
                }.then(
                    if (user.username != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                ).padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            AvatarImage(
                avatarUrl = user.avatarUrl,
                displayName = user.displayName,
                size = 48.dp,
            )
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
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
                modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = VerseSpacing.lg + 48.dp + VerseSpacing.md,
                        end = VerseSpacing.lg,
                    ).height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

/**
 * Sync status + its one action. Side by side only where
 * both stay whole (the Home note pattern): inline needs
 * the 52dp icon block, the button at its widest measured
 * locale (DE "Jetzt synchronisieren" ≈195dp at
 * fontScale 1.0) and ≥120dp of status — 367dp of inner
 * width — so below 400dp, or at any raised font scale,
 * the button stacks full-width under the status instead
 * of squeezing it to nothing. Height grows; nothing
 * clips. The status wraps to two lines before ellipsis
 * so a long locale stays readable stacked.
 */
@Composable
private fun SyncEntryRow(
    syncState: VerseSyncState,
    onSyncNow: () -> Unit,
) {
    Column {
        BoxWithConstraints(
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            val stacked = maxWidth < 400.dp || LocalDensity.current.fontScale > 1f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SyncEntryIcon()
                        Spacer(modifier = Modifier.size(VerseSpacing.md))
                        SyncStatusColumn(
                            syncState = syncState,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_sync_now),
                        onClick = onSyncNow,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SyncEntryIcon()
                    Spacer(modifier = Modifier.size(VerseSpacing.md))
                    SyncStatusColumn(
                        syncState = syncState,
                        modifier = Modifier.weight(1f),
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_sync_now),
                        onClick = onSyncNow,
                    )
                }
            }
        }
        Box(
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    start = VerseSpacing.lg + 40.dp + VerseSpacing.md,
                    end = VerseSpacing.lg,
                ).height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

@Composable
private fun SyncEntryIcon() {
    Box(
        modifier =
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Sync,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun SyncStatusColumn(
    syncState: VerseSyncState,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text =
            when (syncState) {
                VerseSyncState.Syncing -> {
                    stringResource(MR.strings.verse_syncing)
                }

                is VerseSyncState.Synced -> {
                    stringResource(MR.strings.verse_synced)
                }

                VerseSyncState.Failed -> {
                    stringResource(MR.strings.verse_sync_failed)
                }

                VerseSyncState.Idle -> {
                    stringResource(
                        MR.strings.verse_profile_not_synced_yet,
                    )
                }
            },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (syncState is VerseSyncState.Synced) {
            Text(
                text =
                stringResource(
                    MR.strings.verse_profile_last_synced,
                    DateFormat
                        .getDateTimeInstance(
                            DateFormat.SHORT,
                            DateFormat.SHORT,
                        ).format(Date(syncState.atMs)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChooseUsernameContent(onSave: (String) -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    val cleaned = username.trim().removePrefix("@").trim()
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .tourTarget(VerseTourController.TARGET_USERNAME),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier.padding(VerseSpacing.lg),
        ) {
            Text(
                text = stringResource(MR.strings.verse_choose_username),
                style = MaterialTheme.typography.titleLarge,
            )
            VerseTextField(
                value = username,
                // Letters, digits and underscore only.
                onValueChange = { input ->
                    username = input.removePrefix("@")
                        .filter { (it.isLetterOrDigit() && it.code < 128) || it == '_' }
                        .take(20)
                },
                label = stringResource(MR.strings.verse_username_label),
                supportingText = stringResource(MR.strings.verse_username_rules),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_save),
                onClick = { onSave(cleaned) },
                enabled = cleaned.matches(Regex("^[A-Za-z0-9_]{3,20}$")) &&
                    cleaned.any { it.isLetter() } &&
                    !cleaned.startsWith("_") && !cleaned.endsWith("_") &&
                    !cleaned.contains("__"),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FindPeopleRow(
    resetKey: Boolean,
    demotePrimary: Boolean,
    onOpenProfile: (String) -> Unit,
) {
    var username by remember(resetKey) { mutableStateOf("") }
    val cleaned = username.trim().removePrefix("@").trim()
    Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
        Text(
            text = stringResource(MR.strings.verse_profile_open_reader),
            style = MaterialTheme.typography.titleMedium,
        )
        // Field + button side by side only where the field
        // stays usable (the Home note pattern): the button
        // at its widest measured locale ≈134dp at
        // fontScale 1.0 plus the 8dp gap leaves the field
        // ≥120dp only above ~262dp, and 400dp keeps that
        // margin for longer locales. Below 400dp, or at
        // any raised font scale, the button stacks
        // full-width under a full-width field instead of
        // squeezing the field to a sliver.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 400.dp || LocalDensity.current.fontScale > 1f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                    VerseTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = stringResource(MR.strings.verse_username_label),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OpenProfileButton(
                        demotePrimary = demotePrimary,
                        enabled = cleaned.isNotBlank(),
                        onClick = {
                            onOpenProfile(cleaned)
                            username = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    // Bottom, not center: the field's label now
                    // sits above the field, so the button aligns
                    // with the field itself.
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    VerseTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = stringResource(MR.strings.verse_username_label),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OpenProfileButton(
                        demotePrimary = demotePrimary,
                        enabled = cleaned.isNotBlank(),
                        onClick = {
                            onOpenProfile(cleaned)
                            username = ""
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun OpenProfileButton(
    demotePrimary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (demotePrimary) {
        VerseSecondaryButton(
            text = stringResource(MR.strings.verse_profile_open_profile),
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
        )
    } else {
        VersePrimaryButton(
            text = stringResource(MR.strings.verse_profile_open_profile),
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
        )
    }
}

@Composable
private fun EditProfileDialog(
    user: VerseUser,
    onDismiss: () -> Unit,
    onSave: (username: String, displayName: String, bio: String) -> Unit,
) {
    // Saveable within one opening (the caller keys this dialog by
    // session), so a failed save or a rotation never eats edits,
    // and a cancelled edit never resurfaces on the next open.
    var username by rememberSaveable { mutableStateOf(user.username.orEmpty()) }
    var displayName by rememberSaveable { mutableStateOf(user.displayName) }
    var bio by rememberSaveable { mutableStateOf(user.bio) }
    val cleanedUsername = username.trim().removePrefix("@").trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            // The title scrolls with the fields instead of
            // sitting in the dialog's title slot: at short
            // heights and large font scales the fixed chrome
            // (title lines plus stacked buttons) squeezed the
            // text slot to nothing and clipped the dismiss
            // button. With the title as the first scroll item
            // the buttons stay pinned and fully visible, and
            // every field keeps its natural height and stays
            // reachable; when everything fits there is no
            // scroll range.
            Column(
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_edit_profile),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                VerseTextField(
                    value = username,
                    onValueChange = { username = it.trimStart().removePrefix("@").take(30) },
                    label = stringResource(MR.strings.verse_username_label),
                    supportingText = stringResource(MR.strings.verse_username_hint),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                VerseTextField(
                    value = displayName,
                    onValueChange = { displayName = it.take(50) },
                    label = stringResource(MR.strings.verse_display_name),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                VerseTextField(
                    value = bio,
                    onValueChange = { bio = it.take(300) },
                    label = stringResource(MR.strings.verse_bio),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(cleanedUsername, displayName, bio) },
                colors =
                ButtonDefaults.textButtonColors(
                    contentColor = verseGoldTextColor(),
                ),
            ) {
                Text(stringResource(MR.strings.verse_save))
            }
        },
        dismissButton = {
            // Cancel stays neutral: the confirm is the one gold
            // primary in this dialog.
            TextButton(
                onClick = onDismiss,
                colors =
                ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(stringResource(MR.strings.verse_cancel))
            }
        },
    )
}

@Composable
private fun CreateListDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, isPublic: Boolean) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var isPublic by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            // The title scrolls with the body instead of
            // sitting in the dialog's title slot, and the slot
            // scrolls: at short heights and large font scales
            // the fixed chrome squeezed the slot until the
            // public/private switch fell out of reach. With
            // the title as the first scroll item the buttons
            // stay pinned and fully visible, and the field
            // and switch stay reachable; when everything fits
            // there is no scroll range.
            Column(
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_create_list),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                VerseTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = stringResource(MR.strings.verse_list_title_hint),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text =
                        stringResource(
                            if (isPublic) MR.strings.verse_list_public else MR.strings.verse_list_private,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
            }
        },
        confirmButton = {
            // The short "Create" label, not the dialog title:
            // the full title as a button label stacks tall at
            // large font scales and starves the scroll slot.
            TextButton(
                onClick = { onCreate(title, isPublic) },
                enabled = title.isNotBlank(),
                colors =
                ButtonDefaults.textButtonColors(
                    contentColor = verseGoldTextColor(),
                ),
            ) {
                Text(stringResource(MR.strings.verse_library_create_list))
            }
        },
        dismissButton = {
            // Cancel stays neutral: the confirm is the one gold
            // primary in this dialog.
            TextButton(
                onClick = onDismiss,
                colors =
                ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(stringResource(MR.strings.verse_cancel))
            }
        },
    )
}
