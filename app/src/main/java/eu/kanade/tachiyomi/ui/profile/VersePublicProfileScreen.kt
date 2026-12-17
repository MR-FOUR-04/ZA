package eu.kanade.tachiyomi.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.backend.model.PublicProfileResponse
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data class VersePublicProfileUiState(
    val isLoading: Boolean = true,
    val profile: PublicProfileResponse? = null,
    val followers: List<VerseUser> = emptyList(),
    val following: List<VerseUser> = emptyList(),
    val isFollowing: Boolean = false,
    val isSelf: Boolean = false,
    val canFollow: Boolean = false,
)

class VersePublicProfileScreenModel(
    private val username: String,
    private val socialRepository: VerseSocialRepository = Injekt.get(),
    private val authManager: VerseAuthManager = Injekt.get(),
) : ScreenModel {

    private val _state = MutableStateFlow(VersePublicProfileUiState())
    val state: StateFlow<VersePublicProfileUiState> = _state.asStateFlow()

    init {
        load()
    }

    private fun load() {
        screenModelScope.launchIO {
            val profile = socialRepository.publicProfile(username)
            if (profile == null) {
                _state.update { it.copy(isLoading = false, profile = null) }
                return@launchIO
            }
            val userId = profile.user.id
            val followers = socialRepository.followers(userId)
            val following = socialRepository.following(userId)
            val me = authManager.currentUser
            _state.update {
                it.copy(
                    isLoading = false,
                    profile = profile,
                    followers = followers,
                    following = following,
                    isFollowing = me != null && followers.any { user -> user.id == me.id },
                    isSelf = me?.id == userId,
                    canFollow = authManager.isSignedIn,
                )
            }
        }
    }

    fun toggleFollow() {
        val profile = _state.value.profile ?: return
        val target = !_state.value.isFollowing
        _state.update { it.copy(isFollowing = target) }
        screenModelScope.launchIO {
            val ok = socialRepository.setFollowing(profile.user.id, target)
            if (!ok) {
                _state.update { it.copy(isFollowing = !target) }
            } else {
                load()
            }
        }
    }
}

class VersePublicProfileScreen(
    private val username: String,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { VersePublicProfileScreenModel(username) }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = "@$username",
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            if (state.isLoading) {
                LoadingScreen()
                return@Scaffold
            }
            val profile = state.profile
            if (profile == null) {
                Text(
                    text = stringResource(MR.strings.verse_user_not_found),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(paddingValues).padding(MaterialTheme.padding.medium),
                )
                return@Scaffold
            }
            LazyColumn(
                modifier = Modifier
                    .padding(paddingValues)
                    .padding(horizontal = MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (profile.user.avatarUrl != null) {
                            AsyncImage(
                                model = profile.user.avatarUrl,
                                contentDescription = profile.user.displayName,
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
                            text = profile.user.displayName.ifBlank { username },
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (profile.user.bio.isNotBlank()) {
                            Text(
                                text = profile.user.bio,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            PublicStat(profile.stats.works.toString(), stringResource(MR.strings.verse_stats_works))
                            PublicStat(
                                profile.stats.completed.toString(),
                                stringResource(MR.strings.verse_stats_completed),
                            )
                            PublicStat(profile.stats.followers.toString(), stringResource(MR.strings.verse_followers))
                            PublicStat(profile.stats.following.toString(), stringResource(MR.strings.verse_following))
                        }
                        if (!state.isSelf && state.canFollow) {
                            if (state.isFollowing) {
                                OutlinedButton(
                                    onClick = screenModel::toggleFollow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(MR.strings.verse_unfollow))
                                }
                            } else {
                                Button(
                                    onClick = screenModel::toggleFollow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(MR.strings.verse_follow))
                                }
                            }
                        }
                    }
                }
                item {
                    Text(
                        text = stringResource(MR.strings.verse_followers),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(state.followers) { user ->
                    UserRow(user) { user.username?.let { navigator.push(VersePublicProfileScreen(it)) } }
                }
                item {
                    Text(
                        text = stringResource(MR.strings.verse_following),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(state.following) { user ->
                    UserRow(user) { user.username?.let { navigator.push(VersePublicProfileScreen(it)) } }
                }
            }
        }
    }
}

@Composable
private fun PublicStat(value: String, label: String) {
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
private fun UserRow(
    user: VerseUser,
    onClick: () -> Unit,
) {
    Column {
        ListItem(
            headlineContent = { Text(user.displayName.ifBlank { user.username.orEmpty() }) },
            supportingContent = { Text("@${user.username.orEmpty()}") },
            leadingContent = {
                if (user.avatarUrl != null) {
                    AsyncImage(
                        model = user.avatarUrl,
                        contentDescription = user.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape),
                    )
                } else {
                    Icon(Icons.Outlined.AccountCircle, contentDescription = null)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Text("@${user.username.orEmpty()}")
        }
    }
}
