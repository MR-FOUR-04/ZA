package eu.kanade.presentation.more.settings.screen.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresContent
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresEnableAllDialog
import eu.kanade.presentation.more.settings.screen.browse.components.community.CommunityStoresSummaryDialog
import eu.kanade.presentation.util.Screen
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus

class CommunityStoresScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { CommunityStoresScreenModel() }
        val state by screenModel.state.collectAsState()

        if (state is CommunityStoresState.Loading) {
            LoadingScreen()
            return
        }

        val successState = state as CommunityStoresState.Success

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = stringResource(MR.strings.communityStores_title),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            CommunityStoresContent(
                state = successState,
                paddingValues = paddingValues +
                    topSmallPaddingValues +
                    PaddingValues(horizontal = MaterialTheme.padding.medium),
                onEnable = screenModel::enable,
                onEnableAll = screenModel::showEnableAllDialog,
                onOpenMangaRepos = { navigator.push(MangaExtensionStoresScreen()) },
            )
        }

        when (val dialog = successState.dialog) {
            null -> {}
            is CommunityStoresDialog.ConfirmEnableAll -> {
                CommunityStoresEnableAllDialog(
                    side = dialog.side,
                    onDismissRequest = screenModel::dismissDialog,
                    onConfirm = screenModel::confirmEnableAll,
                )
            }
            is CommunityStoresDialog.Summary -> {
                CommunityStoresSummaryDialog(
                    outcomes = dialog.outcomes,
                    onDismissRequest = screenModel::dismissDialog,
                )
            }
        }
    }
}
