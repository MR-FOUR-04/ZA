package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import mihon.domain.extension.manga.interactor.AddMangaExtensionStore
import mihon.domain.extension.manga.interactor.GetMangaExtensionStores
import mihon.domain.extension.manga.interactor.RemoveMangaExtensionStore
import mihon.domain.extension.manga.interactor.UpdateMangaExtensionStores
import mihon.domain.extension.manga.model.MangaExtensionStore
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionStoresScreenModel(
    private val getExtensionStores: GetMangaExtensionStores = Injekt.get(),
    private val addExtensionStore: AddMangaExtensionStore = Injekt.get(),
    private val removeExtensionStore: RemoveMangaExtensionStore = Injekt.get(),
    private val updateExtensionStores: UpdateMangaExtensionStores = Injekt.get(),
    private val extensionManager: MangaExtensionManager = Injekt.get(),
) : StateScreenModel<MangaExtensionStoreScreenState>(MangaExtensionStoreScreenState.Loading) {

    private inline fun updateSuccessState(
        func: (MangaExtensionStoreScreenState.Success) -> MangaExtensionStoreScreenState.Success,
    ) {
        mutableState.update {
            when (it) {
                MangaExtensionStoreScreenState.Loading -> it
                is MangaExtensionStoreScreenState.Success -> func(it)
            }
        }
    }

    init {
        screenModelScope.launchIO {
            try {
                getExtensionStores.subscribe()
                    .collectLatest { stores ->
                        mutableState.update {
                            when (it) {
                                MangaExtensionStoreScreenState.Loading -> MangaExtensionStoreScreenState.Success(
                                    stores = stores,
                                )

                                is MangaExtensionStoreScreenState.Success -> it.copy(stores = stores)
                            }
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No dedicated error state on this screen; a
                // dead collector leaves Loading instead of
                // crashing the settings screen.
                logcat(LogPriority.ERROR, e) { "Stores list collector failed" }
            }
        }
    }

    /**
     * Creates and adds a new repo to the database.
     *
     * @param baseUrl The baseUrl of the repo to create.
     */
    fun createRepo(baseUrl: String) {
        screenModelScope.launchIO {
            updateSuccessState {
                it.copy(
                    dialog = when (it.dialog) {
                        is MangaExtensionStoreDialog.Create -> it.dialog.copy(processing = true)
                        is MangaExtensionStoreDialog.Confirm -> it.dialog.copy(processing = true)
                        else -> it.dialog
                    },
                )
            }
            addExtensionStore(baseUrl)
                .onSuccess {
                    // The refresh runs store-index fetch and
                    // derivations: a failure must land in
                    // the dialog error, never escape the
                    // launch.
                    try {
                        extensionManager.findAvailableExtensions()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Store refresh after add failed" }
                        updateSuccessState {
                            it.copy(
                                dialog = when (it.dialog) {
                                    is MangaExtensionStoreDialog.Create -> it.dialog.copy(
                                        processing = false,
                                        errorMessage = e.message ?: "unknown error",
                                    )

                                    is MangaExtensionStoreDialog.Confirm -> it.dialog.copy(
                                        processing = false,
                                        errorMessage = e.message ?: "unknown error",
                                    )

                                    else -> it.dialog
                                },
                            )
                        }
                        return@onSuccess
                    }
                    dismissDialog()
                }
                .onFailure { throwable ->
                    updateSuccessState {
                        it.copy(
                            dialog = when (it.dialog) {
                                is MangaExtensionStoreDialog.Create -> it.dialog.copy(
                                    processing = false,
                                    errorMessage = throwable.message ?: "unknown error",
                                )

                                is MangaExtensionStoreDialog.Confirm -> it.dialog.copy(
                                    processing = false,
                                    errorMessage = throwable.message ?: "unknown error",
                                )

                                else -> it.dialog
                            },
                        )
                    }
                }
        }
    }

    /**
     * Refreshes information for each repository.
     */
    fun refreshRepos() {
        val status = state.value

        if (status is MangaExtensionStoreScreenState.Success) {
            screenModelScope.launchIO {
                try {
                    updateExtensionStores()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Stores refresh failed" }
                }
            }
        }
    }

    /**
     * Deletes the given repo from the database
     */
    fun deleteRepo(baseUrl: String) {
        screenModelScope.launchIO {
            try {
                removeExtensionStore(baseUrl)
                extensionManager.findAvailableExtensions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Store removal failed" }
            }
        }
    }

    fun addFromDeeplink(storeIndexUrl: String) {
        updateSuccessState { state ->
            state.copy(
                dialog = MangaExtensionStoreDialog.Confirm(
                    url = storeIndexUrl,
                    alreadyExists = state.stores.any { it.indexUrl == storeIndexUrl },
                ),
            )
        }
    }

    fun showDialog(dialog: MangaExtensionStoreDialog) {
        updateSuccessState { state ->
            state.copy(dialog = dialog)
        }
    }

    fun dismissDialog() {
        updateSuccessState {
            it.copy(dialog = null)
        }
    }
}

sealed class MangaExtensionStoreDialog {
    data class Create(val processing: Boolean = false, val errorMessage: String? = null) : MangaExtensionStoreDialog()
    data class Delete(val store: MangaExtensionStore) : MangaExtensionStoreDialog()
    data class Confirm(
        val url: String,
        val alreadyExists: Boolean = false,
        val processing: Boolean = false,
        val errorMessage: String? = null,
    ) : MangaExtensionStoreDialog()
}

sealed class MangaExtensionStoreScreenState {

    @Immutable
    data object Loading : MangaExtensionStoreScreenState()

    @Immutable
    data class Success(
        val stores: List<MangaExtensionStore>,
        val dialog: MangaExtensionStoreDialog? = null,
    ) : MangaExtensionStoreScreenState() {

        val isEmpty: Boolean
            get() = stores.isEmpty()
    }
}
