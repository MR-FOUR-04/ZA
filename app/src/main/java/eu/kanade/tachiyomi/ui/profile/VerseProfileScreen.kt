package eu.kanade.tachiyomi.ui.profile

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backend.VerseSyncState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Verse profile: the only place sign-in is offered. The app is fully
 * usable signed-out; this screen adds sync, backup, follows, lists and
 * ratings for users who choose an account.
 */
class VerseProfileScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { VerseProfileScreenModel() }
        val state by screenModel.state.collectAsState()
        val context = LocalContext.current

        val scope = rememberCoroutineScope()
        val avatarPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent(),
        ) { uri ->
            if (uri != null) {
                scope.launch(Dispatchers.IO) {
                    val type = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                    if (bytes != null) {
                        screenModel.uploadAvatar(bytes, type)
                    }
                }
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = stringResource(MR.strings.verse_profile),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .padding(paddingValues)
                    .padding(horizontal = MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                val user = state.user
                if (user == null) {
                    item {
                        SignedOutContent(
                            signInConfigured = state.signInConfigured,
                            isWorking = state.isWorking,
                            onSignIn = {
                                (context as? Activity)?.let { screenModel.signIn(it) }
                            },
                        )
                    }
                } else {
                    item {
                        SignedInHeader(
                            user = user,
                            onChangeAvatar = { avatarPicker.launch("image/*") },
                        )
                    }
                    if (state.needsUsername) {
                        item {
                            ChooseUsernameContent(onSave = screenModel::saveUsername)
                        }
                    }
                    state.stats?.let { stats ->
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                StatItem(stats.works.toString(), stringResource(MR.strings.verse_stats_works))
                                StatItem(
                                    stats.completed.toString(),
                                    stringResource(MR.strings.verse_stats_completed),
                                )
                                StatItem(
                                    stats.followers.toString(),
                                    stringResource(MR.strings.verse_followers),
                                )
                                StatItem(
                                    stats.following.toString(),
                                    stringResource(MR.strings.verse_following),
                                )
                            }
                        }
                    }
                    item {
                        SyncRow(
                            syncState = state.syncState,
                            onSyncNow = screenModel::syncNow,
                        )
                    }
                    item { HorizontalDivider() }
                    item {
                        Text(
                            text = stringResource(MR.strings.verse_my_lists),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (state.lists.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(MR.strings.verse_no_lists_yet),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(state.lists) { listResponse ->
                        ListItem(
                            headlineContent = { Text(listResponse.list.title) },
                            supportingContent = {
                                Text(
                                    text = listResponse.items.joinToString { it.title }
                                        .ifBlank { listResponse.list.description },
                                )
                            },
                        )
                    }
                    item {
                        OutlinedButton(
                            onClick = { screenModel.setShowCreateList(true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(MR.strings.verse_create_list))
                        }
                    }
                    item { HorizontalDivider() }
                    item {
                        FindPeopleRow(
                            onOpenProfile = { username ->
                                navigator.push(VersePublicProfileScreen(username))
                            },
                        )
                    }
                    item { HorizontalDivider() }
                    item {
                        OutlinedButton(
                            onClick = { screenModel.setShowEditProfile(true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null)
                            Spacer(Modifier.size(MaterialTheme.padding.small))
                            Text(stringResource(MR.strings.verse_edit_profile))
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = screenModel::signOut,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Logout, contentDescription = null)
                            Spacer(Modifier.size(MaterialTheme.padding.small))
                            Text(stringResource(MR.strings.verse_sign_out))
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { screenModel.setShowDeleteConfirm(true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.size(MaterialTheme.padding.small))
                            Text(
                                text = stringResource(MR.strings.verse_delete_account),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                item {
                    Text(
                        text = stringResource(MR.strings.verse_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item { Spacer(Modifier.height(MaterialTheme.padding.large)) }
            }
        }

        if (state.isWorking) {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(MR.strings.verse_syncing))
                    }
                },
            )
        }

        state.error?.let {
            AlertDialog(
                onDismissRequest = screenModel::dismissError,
                confirmButton = {
                    TextButton(onClick = screenModel::dismissError) {
                        Text(stringResource(MR.strings.verse_save))
                    }
                },
                text = { Text(stringResource(MR.strings.verse_generic_error)) },
            )
        }

        if (state.showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { screenModel.setShowDeleteConfirm(false) },
                title = { Text(stringResource(MR.strings.verse_delete_account)) },
                text = { Text(stringResource(MR.strings.verse_delete_account_confirm)) },
                confirmButton = {
                    TextButton(onClick = screenModel::deleteAccount) {
                        Text(
                            text = stringResource(MR.strings.verse_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { screenModel.setShowDeleteConfirm(false) }) {
                        Text(stringResource(MR.strings.verse_cancel))
                    }
                },
            )
        }

        if (state.showEditProfile) {
            state.user?.let { user ->
                EditProfileDialog(
                    user = user,
                    onDismiss = { screenModel.setShowEditProfile(false) },
                    onSave = screenModel::saveProfile,
                )
            }
        }

        if (state.showCreateList) {
            CreateListDialog(
                onDismiss = { screenModel.setShowCreateList(false) },
                onCreate = screenModel::createList,
            )
        }
    }
}

@Composable
private fun SignedOutContent(
    signInConfigured: Boolean,
    isWorking: Boolean,
    onSignIn: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            Icons.Outlined.AccountCircle,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(MR.strings.verse_profile_signed_out_title),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = stringResource(MR.strings.verse_profile_signed_out_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onSignIn,
            enabled = signInConfigured && !isWorking,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (signInConfigured) {
                    stringResource(MR.strings.verse_sign_in_google)
                } else {
                    stringResource(MR.strings.verse_sign_in_coming_soon)
                },
            )
        }
    }
}

@Composable
private fun SignedInHeader(
    user: VerseUser,
    onChangeAvatar: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (user.avatarUrl != null) {
            AsyncImage(
                model = user.avatarUrl,
                contentDescription = user.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape),
            )
        } else {
            Icon(
                Icons.Outlined.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(88.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = user.displayName.ifBlank { user.username.orEmpty() },
            style = MaterialTheme.typography.titleLarge,
        )
        user.username?.let { username ->
            Text(
                text = "@$username",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (user.bio.isNotBlank()) {
            Text(
                text = user.bio,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        TextButton(onClick = onChangeAvatar) {
            Text(stringResource(MR.strings.verse_change_avatar))
        }
    }
}

@Composable
private fun ChooseUsernameContent(onSave: (String) -> Unit) {
    var username by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
        Text(
            text = stringResource(MR.strings.verse_choose_username),
            style = MaterialTheme.typography.titleMedium,
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text(stringResource(MR.strings.verse_username_search_hint)) },
            supportingText = { Text(stringResource(MR.strings.verse_username_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { onSave(username) },
            enabled = username.trim().length >= 3,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(MR.strings.verse_save))
        }
    }
}

@Composable
private fun StatItem(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleMedium)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SyncRow(
    syncState: VerseSyncState,
    onSyncNow: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = when (syncState) {
                VerseSyncState.Syncing -> stringResource(MR.strings.verse_syncing)
                is VerseSyncState.Synced -> stringResource(MR.strings.verse_synced)
                VerseSyncState.Failed -> stringResource(MR.strings.verse_sync_failed)
                VerseSyncState.Idle -> stringResource(MR.strings.verse_synced)
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onSyncNow) {
            Icon(Icons.Outlined.Sync, contentDescription = null)
            Spacer(Modifier.size(MaterialTheme.padding.small))
            Text(stringResource(MR.strings.verse_sync_now))
        }
    }
}

@Composable
private fun FindPeopleRow(onOpenProfile: (String) -> Unit) {
    var username by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
        Text(
            text = stringResource(MR.strings.verse_find_people),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(MR.strings.verse_username_search_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { onOpenProfile(username.trim()) },
                enabled = username.isNotBlank(),
            ) {
                Text(stringResource(MR.strings.verse_find_people))
            }
        }
    }
}

@Composable
private fun EditProfileDialog(
    user: VerseUser,
    onDismiss: () -> Unit,
    onSave: (username: String, displayName: String, bio: String) -> Unit,
) {
    var username by remember { mutableStateOf(user.username.orEmpty()) }
    var displayName by remember { mutableStateOf(user.displayName) }
    var bio by remember { mutableStateOf(user.bio) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_edit_profile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(MR.strings.verse_username_search_hint)) },
                    supportingText = { Text(stringResource(MR.strings.verse_username_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(stringResource(MR.strings.verse_display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text(stringResource(MR.strings.verse_bio)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(username, displayName, bio) }) {
                Text(stringResource(MR.strings.verse_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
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
    var title by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_create_list)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(MR.strings.verse_list_title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            if (isPublic) MR.strings.verse_list_public else MR.strings.verse_list_private,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(title, isPublic) },
                enabled = title.isNotBlank(),
            ) {
                Text(stringResource(MR.strings.verse_create_list))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MR.strings.verse_cancel))
            }
        },
    )
}
