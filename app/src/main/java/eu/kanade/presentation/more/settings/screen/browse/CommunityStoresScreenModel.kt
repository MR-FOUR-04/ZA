package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.CommunityStoreMatcher
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.anime.interactor.AddAnimeExtensionStore
import mihon.domain.extension.anime.interactor.GetAnimeExtensionStores
import mihon.domain.extensionrepo.manga.interactor.CreateMangaExtensionRepo
import mihon.domain.extensionrepo.manga.interactor.GetMangaExtensionRepo
import tachiyomi.core.common.util.lang.launchIO
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CommunityStoresScreenModel(
    private val getAnimeExtensionStores: GetAnimeExtensionStores = Injekt.get(),
    private val getMangaExtensionRepo: GetMangaExtensionRepo = Injekt.get(),
    private val addAnimeExtensionStore: AddAnimeExtensionStore = Injekt.get(),
    private val createMangaExtensionRepo: CreateMangaExtensionRepo = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
) : StateScreenModel<CommunityStoresState>(CommunityStoresState.Loading) {

    init {
        screenModelScope.launchIO {
            combine(
                getAnimeExtensionStores.subscribe(),
                getMangaExtensionRepo.subscribeAll(),
            ) { animeStores, mangaRepos ->
                CommunityStoreMatcher.enabledIds(
                    CommunityStoreCatalog.entries,
                    animeStores,
                    mangaRepos,
                )
            }.collect { enabledIds ->
                mutableState.update { state ->
                    when (state) {
                        CommunityStoresState.Loading -> CommunityStoresState.Success(enabledIds = enabledIds)
                        is CommunityStoresState.Success -> state.copy(enabledIds = enabledIds)
                    }
                }
            }
        }
    }

    fun enable(entry: CommunityStore) {
        screenModelScope.launchIO {
            val result = enableInternal(entry)
            updateSuccessState { state ->
                state.copy(
                    enablingIds = state.enablingIds - entry.id,
                    failures = if (result is EnableResult.Failed) {
                        state.failures + (entry.id to result.failure)
                    } else {
                        state.failures - entry.id
                    },
                )
            }
        }
    }

    fun showEnableAllDialog(side: CommunityStore.Side) {
        updateSuccessState { it.copy(dialog = CommunityStoresDialog.ConfirmEnableAll(side)) }
    }

    fun confirmEnableAll() {
        val state = state.value as? CommunityStoresState.Success ?: return
        val dialog = state.dialog as? CommunityStoresDialog.ConfirmEnableAll ?: return
        val plan = CommunityStoreMatcher.planEnableAll(
            CommunityStoreCatalog.bySide(dialog.side),
            state.enabledIds,
        )
        updateSuccessState { it.copy(dialog = null, enablingIds = it.enablingIds + plan.map { entry -> entry.id }) }
        screenModelScope.launchIO {
            val results = plan.map { entry -> entry to enableInternal(entry) }
            updateSuccessState { current ->
                current.copy(
                    enablingIds = current.enablingIds - plan.map { it.id }.toSet(),
                    failures = current.failures +
                        results.mapNotNull { (entry, result) ->
                            (result as? EnableResult.Failed)?.let { entry.id to it.failure }
                        },
                    dialog = CommunityStoresDialog.Summary(
                        results.map { (entry, result) ->
                            CommunityStoreEnableOutcome(entry.id, result is EnableResult.Success)
                        },
                    ),
                )
            }
        }
    }

    fun dismissDialog() {
        updateSuccessState { it.copy(dialog = null) }
    }

    private suspend fun enableInternal(entry: CommunityStore): EnableResult {
        updateSuccessState { it.copy(enablingIds = it.enablingIds + entry.id) }
        return when (entry.side) {
            CommunityStore.Side.ANIME -> {
                addAnimeExtensionStore(entry.storeUrl).fold(
                    onSuccess = {
                        animeExtensionManager.findAvailableExtensions()
                        EnableResult.Success
                    },
                    onFailure = { throwable ->
                        EnableResult.Failed(
                            EnableFailure.Network(throwable.message ?: "unknown error"),
                        )
                    },
                )
            }
            CommunityStore.Side.MANGA -> {
                when (val result = createMangaExtensionRepo.await(entry.storeUrl)) {
                    CreateMangaExtensionRepo.Result.Success,
                    CreateMangaExtensionRepo.Result.RepoAlreadyExists,
                    -> EnableResult.Success
                    is CreateMangaExtensionRepo.Result.DuplicateFingerprint ->
                        EnableResult.Failed(EnableFailure.DuplicateFingerprint)
                    CreateMangaExtensionRepo.Result.InvalidUrl ->
                        EnableResult.Failed(
                            if (entry.requiresStoreUpgrade) {
                                EnableFailure.NeedsStoreUpgrade
                            } else {
                                EnableFailure.InvalidUrl
                            },
                        )
                    CreateMangaExtensionRepo.Result.Error ->
                        EnableResult.Failed(EnableFailure.Network("unknown error"))
                }
            }
        }
    }

    private inline fun updateSuccessState(
        func: (CommunityStoresState.Success) -> CommunityStoresState.Success,
    ) {
        mutableState.update {
            when (it) {
                CommunityStoresState.Loading -> it
                is CommunityStoresState.Success -> func(it)
            }
        }
    }
}

sealed interface EnableResult {
    data object Success : EnableResult
    data class Failed(val failure: EnableFailure) : EnableResult
}

sealed interface EnableFailure {
    data class Network(val message: String) : EnableFailure
    data object InvalidUrl : EnableFailure
    data object DuplicateFingerprint : EnableFailure
    data object NeedsStoreUpgrade : EnableFailure
}

@Immutable
data class CommunityStoreEnableOutcome(
    val entryId: String,
    val success: Boolean,
)

sealed class CommunityStoresDialog {
    data class ConfirmEnableAll(val side: CommunityStore.Side) : CommunityStoresDialog()
    data class Summary(val outcomes: List<CommunityStoreEnableOutcome>) : CommunityStoresDialog()
}

sealed class CommunityStoresState {

    @Immutable
    data object Loading : CommunityStoresState()

    @Immutable
    data class Success(
        val enabledIds: Set<String> = emptySet(),
        val enablingIds: Set<String> = emptySet(),
        val failures: Map<String, EnableFailure> = emptyMap(),
        val dialog: CommunityStoresDialog? = null,
    ) : CommunityStoresState()
}
