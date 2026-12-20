package eu.kanade.presentation.entries.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.LabelOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Input
import androidx.compose.material.icons.outlined.NewLabel
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.EntryDownloadDropdownMenu
import eu.kanade.presentation.entries.DownloadAction
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_bookmark
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_mark_as_read
import tachiyomi.i18n.action_mark_as_unread
import tachiyomi.i18n.action_mark_previous_as_read
import tachiyomi.i18n.action_move_category
import tachiyomi.i18n.action_remove_bookmark
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.action_bookmark_episode
import tachiyomi.i18n.aniyomi.action_fillermark_episode
import tachiyomi.i18n.aniyomi.action_mark_as_seen
import tachiyomi.i18n.aniyomi.action_mark_as_unseen
import tachiyomi.i18n.aniyomi.action_mark_previous_as_seen
import tachiyomi.i18n.aniyomi.action_play_externally
import tachiyomi.i18n.aniyomi.action_play_internally
import tachiyomi.i18n.aniyomi.action_remove_bookmark_episode
import tachiyomi.i18n.aniyomi.action_remove_fillermark_episode
import tachiyomi.i18n.verse_work_more
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.time.Duration.Companion.seconds

@Composable
fun EntryBottomActionMenu(
    visible: Boolean,
    isManga: Boolean,
    modifier: Modifier = Modifier,
    onBookmarkClicked: (() -> Unit)? = null,
    onRemoveBookmarkClicked: (() -> Unit)? = null,
    onFillermarkClicked: (() -> Unit)? = null,
    onRemoveFillermarkClicked: (() -> Unit)? = null,
    onMarkAsViewedClicked: (() -> Unit)? = null,
    onMarkAsUnviewedClicked: (() -> Unit)? = null,
    onMarkPreviousAsViewedClicked: (() -> Unit)? = null,
    onDownloadClicked: (() -> Unit)? = null,
    onDeleteClicked: (() -> Unit)? = null,
    onExternalClicked: (() -> Unit)? = null,
    onInternalClicked: (() -> Unit)? = null,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(expandFrom = Alignment.Bottom),
        exit = shrinkVertically(shrinkTowards = Alignment.Bottom),
    ) {
        val scope = rememberCoroutineScope()
        val playerPreferences: PlayerPreferences = Injekt.get()
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.large.copy(
                bottomEnd = ZeroCornerSize,
                bottomStart = ZeroCornerSize,
            ),
            // Sheet shade (Raised) + heavy soft shadow on dark (DESIGN.md §5).
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 16.dp,
        ) {
            val haptic = LocalHapticFeedback.current
            val confirm =
                remember {
                    mutableStateListOf(false, false, false, false, false, false, false, false, false, false, false)
                }
            val confirmRange = 0..<11
            var resetJob: Job? = remember { null }
            val onLongClickItem: (Int) -> Unit = { toConfirmIndex ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                (confirmRange).forEach { i -> confirm[i] = i == toConfirmIndex }
                resetJob?.cancel()
                resetJob = scope.launch {
                    delay(1.seconds)
                    if (isActive) confirm[toConfirmIndex] = false
                }
            }
            // At most five labeled actions stay visible; the rest move
            // into a More sheet so every label stays readable.
            val actions = buildList {
                if (onBookmarkClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(
                                if (isManga) {
                                    MR.strings.action_bookmark
                                } else {
                                    AYMR.strings.action_bookmark_episode
                                },
                            ),
                            icon = Icons.Outlined.BookmarkAdd,
                            confirmIndex = 0,
                            onClick = onBookmarkClicked,
                        ),
                    )
                }
                if (onRemoveBookmarkClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(
                                if (isManga) {
                                    MR.strings.action_remove_bookmark
                                } else {
                                    AYMR.strings.action_remove_bookmark_episode
                                },
                            ),
                            icon = Icons.Outlined.BookmarkRemove,
                            confirmIndex = 1,
                            onClick = onRemoveBookmarkClicked,
                        ),
                    )
                }
                if (onFillermarkClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(AYMR.strings.action_fillermark_episode),
                            icon = Icons.Outlined.NewLabel,
                            confirmIndex = 2,
                            onClick = onFillermarkClicked,
                        ),
                    )
                }
                if (onRemoveFillermarkClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(AYMR.strings.action_remove_fillermark_episode),
                            icon = Icons.AutoMirrored.Outlined.LabelOff,
                            confirmIndex = 3,
                            onClick = onRemoveFillermarkClicked,
                        ),
                    )
                }
                if (onMarkAsViewedClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(
                                if (isManga) {
                                    MR.strings.action_mark_as_read
                                } else {
                                    AYMR.strings.action_mark_as_seen
                                },
                            ),
                            icon = Icons.Outlined.DoneAll,
                            confirmIndex = 4,
                            onClick = onMarkAsViewedClicked,
                        ),
                    )
                }
                if (onMarkAsUnviewedClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(
                                if (isManga) {
                                    MR.strings.action_mark_as_unread
                                } else {
                                    AYMR.strings.action_mark_as_unseen
                                },
                            ),
                            icon = Icons.Outlined.RemoveDone,
                            confirmIndex = 5,
                            onClick = onMarkAsUnviewedClicked,
                        ),
                    )
                }
                if (onMarkPreviousAsViewedClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(
                                if (isManga) {
                                    MR.strings.action_mark_previous_as_read
                                } else {
                                    AYMR.strings.action_mark_previous_as_seen
                                },
                            ),
                            icon = ImageVector.vectorResource(R.drawable.ic_done_prev_24dp),
                            confirmIndex = 6,
                            onClick = onMarkPreviousAsViewedClicked,
                        ),
                    )
                }
                if (onDownloadClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(MR.strings.action_download),
                            icon = Icons.Outlined.Download,
                            confirmIndex = 7,
                            onClick = onDownloadClicked,
                        ),
                    )
                }
                if (onDeleteClicked != null) {
                    add(
                        BottomMenuAction(
                            title = stringResource(MR.strings.action_delete),
                            icon = Icons.Outlined.Delete,
                            confirmIndex = 8,
                            onClick = onDeleteClicked,
                        ),
                    )
                }
                if (!isManga && onExternalClicked != null && !playerPreferences.alwaysUseExternalPlayer().get()) {
                    add(
                        BottomMenuAction(
                            title = stringResource(AYMR.strings.action_play_externally),
                            icon = Icons.Outlined.OpenInNew,
                            confirmIndex = 9,
                            onClick = onExternalClicked,
                        ),
                    )
                }
                if (!isManga && onInternalClicked != null && playerPreferences.alwaysUseExternalPlayer().get()) {
                    add(
                        BottomMenuAction(
                            title = stringResource(AYMR.strings.action_play_internally),
                            icon = Icons.Outlined.Input,
                            confirmIndex = 10,
                            onClick = onInternalClicked,
                        ),
                    )
                }
            }
            val visibleActions = if (actions.size <= MAX_VISIBLE_ACTIONS) {
                actions
            } else {
                actions.take(MAX_VISIBLE_ACTIONS - 1)
            }
            val overflowActions = actions.drop(visibleActions.size)
            var showMoreSheet by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .padding(
                        WindowInsets.navigationBars
                            .only(WindowInsetsSides.Bottom)
                            .asPaddingValues(),
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                visibleActions.forEach { action ->
                    Button(
                        title = action.title,
                        icon = action.icon,
                        toConfirm = confirm[action.confirmIndex],
                        onLongClick = { onLongClickItem(action.confirmIndex) },
                        onClick = action.onClick,
                    )
                }
                if (overflowActions.isNotEmpty()) {
                    Button(
                        title = stringResource(MR.strings.verse_work_more),
                        icon = Icons.Filled.MoreVert,
                        toConfirm = false,
                        onLongClick = {},
                        onClick = { showMoreSheet = true },
                    )
                }
            }
            if (showMoreSheet) {
                MoreActionsSheet(
                    actions = overflowActions,
                    onDismiss = { showMoreSheet = false },
                )
            }
        }
    }
}

private const val MAX_VISIBLE_ACTIONS = 5

private data class BottomMenuAction(
    val title: String,
    val icon: ImageVector,
    val confirmIndex: Int,
    val onClick: () -> Unit,
)

/** Overflow actions as full-width labeled rows, one tap each. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreActionsSheet(
    actions: List<BottomMenuAction>,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            actions.forEach { action ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) {
                            onDismiss()
                            action.onClick()
                        }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = action.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.Button(
    title: String,
    icon: ImageVector,
    toConfirm: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    content: (@Composable () -> Unit)? = null,
) {
    val animatedWeight by animateFloatAsState(
        targetValue = if (toConfirm) 2f else 1f,
        label = "weight",
    )
    Column(
        modifier = Modifier
            .heightIn(min = 56.dp)
            .weight(animatedWeight)
            .combinedClickable(
                interactionSource = null,
                indication = ripple(bounded = false),
                role = Role.Button,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            // One TalkBack stop per action: icon and label merge
            // into the button instead of announcing the title
            // twice (icon description + label text).
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            // Gold marks the armed confirm state; rest is plain white.
            tint = if (toConfirm) {
                verseGoldTextColor()
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
        // Labels are always visible: nobody should have to long-press an
        // icon to learn what it does. The confirm expansion only widens
        // the pressed item.
        Text(
            text = title,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            color = if (toConfirm) {
                verseGoldTextColor()
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
        content?.invoke()
    }
}

@Composable
fun LibraryBottomActionMenu(
    visible: Boolean,
    onChangeCategoryClicked: () -> Unit,
    onMarkAsViewedClicked: () -> Unit,
    onMarkAsUnviewedClicked: () -> Unit,
    onDownloadClicked: ((DownloadAction) -> Unit)?,
    onDeleteClicked: () -> Unit,
    isManga: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = tween(delayMillis = 300)),
        exit = shrinkVertically(animationSpec = tween()),
    ) {
        val scope = rememberCoroutineScope()
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.large.copy(
                bottomEnd = ZeroCornerSize,
                bottomStart = ZeroCornerSize,
            ),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 16.dp,
        ) {
            val haptic = LocalHapticFeedback.current
            val confirm = remember { mutableStateListOf(false, false, false, false, false) }
            var resetJob: Job? = remember { null }
            val onLongClickItem: (Int) -> Unit = { toConfirmIndex ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                (0..<5).forEach { i -> confirm[i] = i == toConfirmIndex }
                resetJob?.cancel()
                resetJob = scope.launch {
                    delay(1.seconds)
                    if (isActive) confirm[toConfirmIndex] = false
                }
            }
            Row(
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .only(WindowInsetsSides.Bottom),
                    )
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            ) {
                Button(
                    title = stringResource(MR.strings.action_move_category),
                    icon = Icons.AutoMirrored.Outlined.Label,
                    toConfirm = confirm[0],
                    onLongClick = { onLongClickItem(0) },
                    onClick = onChangeCategoryClicked,
                )
                val viewed = if (isManga) MR.strings.action_mark_as_read else AYMR.strings.action_mark_as_seen
                Button(
                    title = stringResource(viewed),
                    icon = Icons.Outlined.DoneAll,
                    toConfirm = confirm[1],
                    onLongClick = { onLongClickItem(1) },
                    onClick = onMarkAsViewedClicked,
                )
                val unviewed = if (isManga) MR.strings.action_mark_as_unread else AYMR.strings.action_mark_as_unseen
                Button(
                    title = stringResource(unviewed),
                    icon = Icons.Outlined.RemoveDone,
                    toConfirm = confirm[2],
                    onLongClick = { onLongClickItem(2) },
                    onClick = onMarkAsUnviewedClicked,
                )
                if (onDownloadClicked != null) {
                    var downloadExpanded by remember { mutableStateOf(false) }
                    Button(
                        title = stringResource(MR.strings.action_download),
                        icon = Icons.Outlined.Download,
                        toConfirm = confirm[3],
                        onLongClick = { onLongClickItem(3) },
                        onClick = { downloadExpanded = !downloadExpanded },
                    ) {
                        val onDismissRequest = { downloadExpanded = false }
                        EntryDownloadDropdownMenu(
                            expanded = downloadExpanded,
                            onDismissRequest = onDismissRequest,
                            onDownloadClicked = onDownloadClicked,
                            isManga = isManga,
                        )
                    }
                }
                Button(
                    title = stringResource(MR.strings.action_delete),
                    icon = Icons.Outlined.Delete,
                    toConfirm = confirm[4],
                    onLongClick = { onLongClickItem(4) },
                    onClick = onDeleteClicked,
                )
            }
        }
    }
}
