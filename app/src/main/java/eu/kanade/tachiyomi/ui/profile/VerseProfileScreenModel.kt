package eu.kanade.tachiyomi.ui.profile

import android.app.Activity
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseSyncManager
import eu.kanade.tachiyomi.data.backend.VerseSyncState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.PublicProfileStats
import tachiyomi.domain.backend.model.UpdateProfileRequest
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseUser
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

data class VerseProfileUiState(
    val backendConfigured: Boolean = false,
    val signInConfigured: Boolean = false,
    val user: VerseUser? = null,
    val needsUsername: Boolean = false,
    val stats: PublicProfileStats? = null,
    val lists: List<VerseListResponse> = emptyList(),
    val syncState: VerseSyncState = VerseSyncState.Idle,
    val isWorking: Boolean = false,
    val error: String? = null,
    val showDeleteConfirm: Boolean = false,
    val showEditProfile: Boolean = false,
    val showCreateList: Boolean = false,
)

class VerseProfileScreenModel(
    private val config: VerseBackendConfig = Injekt.get(),
    private val authManager: VerseAuthManager = Injekt.get(),
    private val socialRepository: VerseSocialRepository = Injekt.get(),
    private val syncManager: VerseSyncManager = Injekt.get(),
) : ScreenModel {

    private val _state = MutableStateFlow(
        VerseProfileUiState(
            backendConfigured = config.isConfigured,
            signInConfigured = config.isSignInConfigured,
        ),
    )
    val state: StateFlow<VerseProfileUiState> = _state.asStateFlow()

    init {
        screenModelScope.launch {
            authManager.state.collect { auth ->
                when (auth) {
                    is VerseAuthState.SignedIn -> {
                        _state.update {
                            it.copy(user = auth.user, needsUsername = auth.needsUsername)
                        }
                        refreshSignedInData()
                    }
                    VerseAuthState.SignedOut -> {
                        _state.update {
                            it.copy(user = null, needsUsername = false, stats = null, lists = emptyList())
                        }
                    }
                }
            }
        }
        screenModelScope.launch {
            syncManager.state.collect { sync ->
                _state.update { it.copy(syncState = sync) }
            }
        }
        if (authManager.isSignedIn) {
            screenModelScope.launchIO { authManager.refreshProfile() }
        }
    }

    private fun refreshSignedInData() {
        screenModelScope.launchIO {
            val user = authManager.currentUser ?: return@launchIO
            val stats = user.username?.let { socialRepository.publicProfile(it)?.stats }
            val lists = socialRepository.myLists()
            _state.update { it.copy(stats = stats, lists = lists) }
        }
    }

    fun signIn(activity: Activity) {
        if (_state.value.isWorking) return
        _state.update { it.copy(isWorking = true, error = null) }
        screenModelScope.launch {
            when (val result = authManager.signIn(activity)) {
                is VerseSignInResult.Success -> {
                    _state.update { it.copy(isWorking = false) }
                }
                VerseSignInResult.Cancelled -> {
                    _state.update { it.copy(isWorking = false) }
                }
                is VerseSignInResult.Failure -> {
                    _state.update { it.copy(isWorking = false, error = result.errorCode) }
                }
            }
        }
    }

    fun saveUsername(username: String) {
        updateProfile(UpdateProfileRequest(username = username.trim()))
    }

    fun saveProfile(username: String, displayName: String, bio: String) {
        updateProfile(
            UpdateProfileRequest(
                username = username.trim().ifBlank { null },
                displayName = displayName.trim(),
                bio = bio.trim(),
            ),
        )
    }

    private fun updateProfile(request: UpdateProfileRequest) {
        _state.update { it.copy(isWorking = true, error = null) }
        screenModelScope.launchIO {
            try {
                authManager.updateProfile(request)
                _state.update { it.copy(isWorking = false, showEditProfile = false) }
                refreshSignedInData()
            } catch (_: Exception) {
                _state.update { it.copy(isWorking = false, error = "profile_update_failed") }
            }
        }
    }

    fun uploadAvatar(bytes: ByteArray, contentType: String) {
        _state.update { it.copy(isWorking = true, error = null) }
        screenModelScope.launchIO {
            try {
                authManager.uploadAvatar(bytes, contentType)
                _state.update { it.copy(isWorking = false) }
            } catch (_: Exception) {
                _state.update { it.copy(isWorking = false, error = "avatar_upload_failed") }
            }
        }
    }

    fun createList(title: String, isPublic: Boolean) {
        _state.update { it.copy(isWorking = true, error = null) }
        screenModelScope.launchIO {
            val id = socialRepository.createList(
                title = title.trim(),
                visibility = if (isPublic) {
                    CreateListRequest.VISIBILITY_PUBLIC
                } else {
                    CreateListRequest.VISIBILITY_PRIVATE
                },
            )
            _state.update {
                it.copy(
                    isWorking = false,
                    showCreateList = false,
                    error = if (id == null) "list_create_failed" else null,
                )
            }
            if (id != null) refreshSignedInData()
        }
    }

    fun syncNow() {
        syncManager.syncNow()
    }

    fun signOut() {
        screenModelScope.launchIO { authManager.signOut() }
    }

    fun deleteAccount() {
        _state.update { it.copy(isWorking = true, error = null, showDeleteConfirm = false) }
        screenModelScope.launchIO {
            try {
                authManager.deleteAccount()
                _state.update { it.copy(isWorking = false) }
            } catch (_: Exception) {
                _state.update { it.copy(isWorking = false, error = "delete_failed") }
            }
        }
    }

    fun setShowDeleteConfirm(show: Boolean) {
        _state.update { it.copy(showDeleteConfirm = show) }
    }

    fun setShowEditProfile(show: Boolean) {
        _state.update { it.copy(showEditProfile = show) }
    }

    fun setShowCreateList(show: Boolean) {
        _state.update { it.copy(showCreateList = show) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }
}
