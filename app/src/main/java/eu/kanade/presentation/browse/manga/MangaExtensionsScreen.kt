package eu.kanade.presentation.browse.manga

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.browse.BaseBrowseItem
import eu.kanade.presentation.browse.manga.components.MangaExtensionIcon
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.entries.components.DotSeparatorNoSpaceText
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.MangaExtensionStoresScreen
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.animateItemFastScroll
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.extension.ExtensionLoadFailure
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.manga.extension.MangaExtensionsScreenModel
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import kotlinx.collections.immutable.persistentListOf
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.action_settings
import tachiyomi.i18n.communityStores_title
import tachiyomi.i18n.ext_add_store_and_trust
import tachiyomi.i18n.ext_add_store_named_and_trust
import tachiyomi.i18n.ext_counts_available
import tachiyomi.i18n.ext_counts_hidden_content
import tachiyomi.i18n.ext_counts_hidden_language
import tachiyomi.i18n.ext_downloading
import tachiyomi.i18n.ext_install
import tachiyomi.i18n.ext_installing
import tachiyomi.i18n.ext_no_stores_message
import tachiyomi.i18n.ext_nsfw_short
import tachiyomi.i18n.ext_obsolete
import tachiyomi.i18n.ext_pending
import tachiyomi.i18n.ext_permission_install_apps_warning
import tachiyomi.i18n.ext_remove
import tachiyomi.i18n.ext_trust
import tachiyomi.i18n.ext_uninstall
import tachiyomi.i18n.ext_untrusted
import tachiyomi.i18n.ext_update
import tachiyomi.i18n.ext_update_all
import tachiyomi.i18n.ext_updates_pending
import tachiyomi.i18n.label_extension_repos
import tachiyomi.i18n.no_results_found
import tachiyomi.i18n.store_fetch_failed_title
import tachiyomi.i18n.store_match_banner_message
import tachiyomi.i18n.store_match_banner_title
import tachiyomi.i18n.untrusted_extension
import tachiyomi.i18n.untrusted_extension_explanation
import tachiyomi.i18n.untrusted_store_match_message
import tachiyomi.i18n.verse_ext_failed_broken
import tachiyomi.i18n.verse_ext_failed_unsigned
import tachiyomi.i18n.verse_ext_failed_unsupported_lib
import tachiyomi.i18n.verse_tier_mixed
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha

@Composable
fun MangaExtensionScreen(
    state: MangaExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    searchQuery: String?,
    onLongClickItem: (MangaExtension) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onInstallExtension: (MangaExtension.Available) -> Unit,
    onUninstallExtension: (MangaExtension) -> Unit,
    onUpdateExtension: (MangaExtension.Installed) -> Unit,
    onTrustExtension: (MangaExtension.Untrusted) -> Unit,
    onOpenExtension: (MangaExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onRefresh: () -> Unit,
    onAddStoreAndTrust: (MangaExtension.Untrusted) -> Unit = {},
) {
    val navigator = LocalNavigator.currentOrThrow

    PullRefresh(
        refreshing = state.isRefreshing,
        onRefresh = onRefresh,
        enabled = !state.isLoading,
    ) {
        when {
            state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))

            state.isEmpty -> {
                when {
                    !searchQuery.isNullOrEmpty() -> {
                        EmptyScreen(
                            stringRes = MR.strings.no_results_found,
                            modifier = Modifier.padding(contentPadding),
                        )
                    }

                    state.storeFailures.isNotEmpty() -> {
                        EmptyScreen(
                            stringRes = MR.strings.store_fetch_failed_title,
                            modifier = Modifier.padding(contentPadding),
                            actions = persistentListOf(
                                EmptyScreenAction(
                                    stringRes = MR.strings.action_retry,
                                    icon = Icons.Outlined.Refresh,
                                    onClick = onRefresh,
                                ),
                            ),
                        )
                    }

                    else -> {
                        EmptyScreen(
                            stringRes = MR.strings.ext_no_stores_message,
                            modifier = Modifier.padding(contentPadding),
                            actions = persistentListOf(
                                EmptyScreenAction(
                                    stringRes = MR.strings.communityStores_title,
                                    icon = Icons.Outlined.Public,
                                    onClick = { navigator.push(CommunityStoresScreen()) },
                                ),
                                EmptyScreenAction(
                                    stringRes = MR.strings.label_extension_repos,
                                    icon = Icons.Outlined.Settings,
                                    onClick = { navigator.push(MangaExtensionStoresScreen()) },
                                ),
                            ),
                        )
                    }
                }
            }

            else -> {
                ExtensionContent(
                    state = state,
                    contentPadding = contentPadding,
                    onLongClickItem = onLongClickItem,
                    onClickItemCancel = onClickItemCancel,
                    onInstallExtension = onInstallExtension,
                    onUninstallExtension = onUninstallExtension,
                    onUpdateExtension = onUpdateExtension,
                    onTrustExtension = onTrustExtension,
                    onOpenExtension = onOpenExtension,
                    onClickUpdateAll = onClickUpdateAll,
                    onAddStoreAndTrust = onAddStoreAndTrust,
                    onRefreshExtensions = onRefresh,
                )
            }
        }
    }
}

@Composable
private fun ExtensionContent(
    state: MangaExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    onLongClickItem: (MangaExtension) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onInstallExtension: (MangaExtension.Available) -> Unit,
    onUninstallExtension: (MangaExtension) -> Unit,
    onUpdateExtension: (MangaExtension.Installed) -> Unit,
    onTrustExtension: (MangaExtension.Untrusted) -> Unit,
    onOpenExtension: (MangaExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onAddStoreAndTrust: (MangaExtension.Untrusted) -> Unit,
    onRefreshExtensions: () -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    var trustState by remember { mutableStateOf<MangaExtension.Untrusted?>(null) }
    val installGranted = rememberRequestPackageInstallsPermissionState(initialValue = true)

    FastScrollLazyColumn(
        contentPadding = contentPadding + topSmallPaddingValues,
    ) {
        state.storeFailures.forEach { failure ->
            item(key = "store-failure-${failure.indexUrl}") {
                StoreFailureBanner(
                    storeName = failure.storeName,
                    onRetry = onRefreshExtensions,
                )
            }
        }

        if (state.storeMatches.isNotEmpty()) {
            item(key = "store-match-banner") {
                StoreMatchBanner(
                    matches = state.storeMatches,
                    onAddStoreAndTrust = { pkgName ->
                        state.items.values.flatten()
                            .map { it.extension }
                            .filterIsInstance<MangaExtension.Untrusted>()
                            .firstOrNull { it.pkgName == pkgName }
                            ?.let(onAddStoreAndTrust)
                    },
                )
            }
        }

        if (state.availableCount > 0 || state.hiddenByContentFilter > 0 || state.hiddenByLanguage > 0) {
            item(key = "extension-counts") {
                ExtensionCountsLine(
                    availableCount = state.availableCount,
                    hiddenByContentFilter = state.hiddenByContentFilter,
                    hiddenByLanguage = state.hiddenByLanguage,
                    onOpenSettings = { navigator.push(SettingsBrowseScreen) },
                )
            }
        }

        if (!installGranted && state.installer?.requiresSystemPermission == true) {
            item(key = "extension-permissions-warning") {
                WarningBanner(
                    textRes = MR.strings.ext_permission_install_apps_warning,
                    modifier = Modifier.clickable {
                        context.launchRequestPackageInstallsPermission()
                    },
                )
            }
        }

        state.items.forEach { (header, items) ->
            item(
                contentType = "header",
                // Stable identity keys, never hashCode: equal
                // items or a 32-bit collision must not crash
                // composition with a duplicate-key error.
                key = when (header) {
                    is MangaExtensionUiModel.Header.Resource ->
                        "extensionHeader-resource-${header.textRes.resourceId}"

                    is MangaExtensionUiModel.Header.Text ->
                        "extensionHeader-text-${header.text}"
                },
            ) {
                when (header) {
                    is MangaExtensionUiModel.Header.Resource -> {
                        val action: @Composable RowScope.() -> Unit =
                            if (header.textRes == MR.strings.ext_updates_pending) {
                                {
                                    Button(onClick = { onClickUpdateAll() }) {
                                        Text(
                                            text = stringResource(MR.strings.ext_update_all),
                                            style = LocalTextStyle.current.copy(
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            ),
                                        )
                                    }
                                }
                            } else {
                                {}
                            }
                        ExtensionHeader(
                            textRes = header.textRes,
                            modifier = Modifier.animateItemFastScroll(),
                            action = action,
                        )
                    }

                    is MangaExtensionUiModel.Header.Text -> {
                        ExtensionHeader(
                            text = header.text,
                            modifier = Modifier.animateItemFastScroll(),
                        )
                    }
                }
            }

            items(
                items = items,
                contentType = { "item" },
                key = { item ->
                    // pkgName is the stable unique identity (the
                    // available explosion encodes the source id
                    // in it, deduped at derivation).
                    when (item.extension) {
                        is MangaExtension.Untrusted -> "extension-untrusted-${item.extension.pkgName}"
                        is MangaExtension.Installed -> "extension-installed-${item.extension.pkgName}"
                        is MangaExtension.Available -> "extension-available-${item.extension.pkgName}"
                        is MangaExtension.Failed -> "extension-failed-${item.extension.pkgName}"
                    }
                },
            ) { item ->
                ExtensionItem(
                    modifier = Modifier.animateItemFastScroll(),
                    item = item,
                    onClickItem = {
                        when (it) {
                            is MangaExtension.Available -> onInstallExtension(it)

                            is MangaExtension.Installed -> onOpenExtension(it)

                            is MangaExtension.Untrusted -> {
                                trustState = it
                            }

                            is MangaExtension.Failed -> {}
                        }
                    },
                    onLongClickItem = onLongClickItem,
                    onClickItemSecondaryAction = {
                        when (it) {
                            is MangaExtension.Installed -> onOpenExtension(it)
                            else -> {}
                        }
                    },
                    onClickItemCancel = onClickItemCancel,
                    onClickItemAction = {
                        when (it) {
                            is MangaExtension.Available -> onInstallExtension(it)

                            is MangaExtension.Installed -> {
                                if (it.hasUpdate) {
                                    onUpdateExtension(it)
                                } else {
                                    onOpenExtension(it)
                                }
                            }

                            is MangaExtension.Untrusted -> {
                                trustState = it
                            }

                            is MangaExtension.Failed -> onUninstallExtension(it)
                        }
                    },
                )
            }
        }
    }
    if (trustState != null) {
        ExtensionTrustDialog(
            matchedStore = state.storeMatches[trustState!!.pkgName],
            onClickAddStoreAndTrust = {
                onAddStoreAndTrust(trustState!!)
                trustState = null
            },
            onClickConfirm = {
                onTrustExtension(trustState!!)
                trustState = null
            },
            onClickDismiss = {
                onUninstallExtension(trustState!!)
                trustState = null
            },
            onDismissRequest = {
                trustState = null
            },
        )
    }
}

@Composable
private fun ExtensionItem(
    item: MangaExtensionUiModel.Item,
    onClickItem: (MangaExtension) -> Unit,
    onLongClickItem: (MangaExtension) -> Unit,
    onClickItemCancel: (MangaExtension) -> Unit,
    onClickItemAction: (MangaExtension) -> Unit,
    onClickItemSecondaryAction: (MangaExtension) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (extension, installStep) = item
    BaseBrowseItem(
        modifier = modifier
            .combinedClickable(
                onClick = { onClickItem(extension) },
                onLongClick = { onLongClickItem(extension) },
            ),
        onClickItem = { onClickItem(extension) },
        onLongClickItem = { onLongClickItem(extension) },
        icon = {
            Box(
                modifier = Modifier
                    .size(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                val idle = installStep.isCompleted()
                if (!idle) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(40.dp),
                        strokeWidth = 2.dp,
                    )
                }

                val padding by animateDpAsState(
                    targetValue = if (idle) 0.dp else 8.dp,
                    label = "iconPadding",
                )
                MangaExtensionIcon(
                    extension = extension,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(padding),
                )
            }
        },
        action = {
            ExtensionItemActions(
                extension = extension,
                installStep = installStep,
                onClickItemCancel = onClickItemCancel,
                onClickItemAction = onClickItemAction,
                onClickItemSecondaryAction = onClickItemSecondaryAction,
            )
        },
    ) {
        ExtensionItemContent(
            extension = extension,
            installStep = installStep,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExtensionItemContent(
    extension: MangaExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(start = MaterialTheme.padding.medium),
    ) {
        Text(
            text = extension.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        // Won't look good but it's not like we can ellipsize overflowing content
        FlowRow(
            modifier = Modifier.secondaryItemAlpha(),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            ProvideTextStyle(value = MaterialTheme.typography.bodySmall) {
                if (extension is MangaExtension.Installed && extension.lang.isNotEmpty()) {
                    Text(
                        text = LocaleHelper.getSourceDisplayName(
                            extension.lang,
                            LocalContext.current,
                        ),
                    )
                }

                if (extension.versionName.isNotEmpty()) {
                    Text(
                        text = extension.versionName,
                    )
                }

                val warning = when {
                    extension is MangaExtension.Failed -> when (extension.failure) {
                        ExtensionLoadFailure.UNSUPPORTED_LIB ->
                            MR.strings.verse_ext_failed_unsupported_lib

                        ExtensionLoadFailure.UNSIGNED -> MR.strings.verse_ext_failed_unsigned

                        ExtensionLoadFailure.BROKEN -> MR.strings.verse_ext_failed_broken
                    }

                    extension is MangaExtension.Untrusted -> MR.strings.ext_untrusted

                    extension is MangaExtension.Installed && extension.isObsolete -> MR.strings.ext_obsolete

                    // Only a declared-NSFW extension wears
                    // 18+; a MIXED one (mature works beside
                    // regular ones) is labeled Mixed, never
                    // 18+ (owner policy 2026-12-25).
                    extension.contentWarning == MangaContentWarning.NSFW ->
                        MR.strings.ext_nsfw_short

                    extension.contentWarning == MangaContentWarning.MIXED ->
                        MR.strings.verse_tier_mixed

                    else -> null
                }
                if (warning != null) {
                    Text(
                        text = stringResource(warning).uppercase(),
                        // Mixed is information, not an error:
                        // only the 18+ badge takes error color.
                        color = if (
                            extension.contentWarning == MangaContentWarning.MIXED
                        ) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!installStep.isCompleted()) {
                    DotSeparatorNoSpaceText()
                    Text(
                        text = when (installStep) {
                            InstallStep.Pending -> stringResource(MR.strings.ext_pending)
                            InstallStep.Downloading -> stringResource(MR.strings.ext_downloading)
                            InstallStep.Installing -> stringResource(MR.strings.ext_installing)
                            else -> error("Must not show non-install process text")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtensionItemActions(
    extension: MangaExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
    onClickItemCancel: (MangaExtension) -> Unit = {},
    onClickItemAction: (MangaExtension) -> Unit = {},
    onClickItemSecondaryAction: (MangaExtension) -> Unit = {},
) {
    val isIdle = installStep.isCompleted()

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        when {
            !isIdle -> {
                IconButton(onClick = { onClickItemCancel(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(MR.strings.action_cancel),
                    )
                }
            }

            installStep == InstallStep.Error -> {
                IconButton(onClick = { onClickItemAction(extension) }) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(MR.strings.action_retry),
                    )
                }
            }

            installStep == InstallStep.Idle -> {
                when (extension) {
                    is MangaExtension.Installed -> {
                        IconButton(onClick = { onClickItemSecondaryAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(MR.strings.action_settings),
                            )
                        }

                        if (extension.hasUpdate) {
                            IconButton(onClick = { onClickItemAction(extension) }) {
                                Icon(
                                    imageVector = Icons.Outlined.GetApp,
                                    contentDescription = stringResource(MR.strings.ext_update),
                                )
                            }
                        }
                    }

                    is MangaExtension.Untrusted -> {
                        Button(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(MR.strings.ext_trust),
                                modifier = Modifier.padding(start = MaterialTheme.padding.extraSmall),
                            )
                        }
                    }

                    is MangaExtension.Failed -> {
                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(MR.strings.ext_remove),
                            )
                        }
                    }

                    is MangaExtension.Available -> {
                        Button(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.GetApp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(MR.strings.ext_install),
                                modifier = Modifier.padding(start = MaterialTheme.padding.extraSmall),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ExtensionHeader(
    textRes: StringResource,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    ExtensionHeader(
        text = stringResource(textRes),
        modifier = modifier,
        action = action,
    )
}

@Composable
fun ExtensionHeader(
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.padding(horizontal = MaterialTheme.padding.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .padding(vertical = 8.dp)
                .weight(1f),
            style = MaterialTheme.typography.header,
        )
        action()
    }
}

@Composable
fun ExtensionTrustDialog(
    onClickConfirm: () -> Unit,
    onClickDismiss: () -> Unit,
    onDismissRequest: () -> Unit,
    matchedStore: CommunityStore? = null,
    onClickAddStoreAndTrust: () -> Unit = {},
) {
    AlertDialog(
        title = {
            Text(text = stringResource(MR.strings.untrusted_extension))
        },
        text = {
            // The M3 AlertDialog text slot does not scroll: at
            // fontScale 1.6 and above the store-match guidance
            // fell below the slot and was clipped away. The
            // slot's height is finite, so a scrolling column
            // wraps when the text fits and scrolls when it does
            // not; the guidance stays reachable. (Shared with
            // the anime extensions screen, which imports this
            // dialog.)
            Column(
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(text = stringResource(MR.strings.untrusted_extension_explanation))
                if (matchedStore != null) {
                    Text(
                        text = stringResource(
                            MR.strings.untrusted_store_match_message,
                            matchedStore.name,
                        ),
                    )
                }
            }
        },
        confirmButton = {
            if (matchedStore != null) {
                Button(
                    onClick = onClickAddStoreAndTrust,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.ext_add_store_and_trust))
                }
            } else {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = onClickConfirm,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.ext_trust))
                }
            }
        },
        dismissButton = {
            Row {
                if (matchedStore != null) {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = onClickConfirm,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(MR.strings.ext_trust))
                    }
                }
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = onClickDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.ext_uninstall))
                }
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

@Composable
internal fun StoreFailureBanner(
    storeName: String,
    onRetry: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Row(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(MR.strings.store_fetch_failed_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                if (storeName.isNotEmpty()) {
                    Text(
                        text = storeName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
            Button(onClick = onRetry) {
                Text(text = stringResource(MR.strings.action_retry))
            }
        }
    }
}

@Composable
internal fun StoreMatchBanner(
    matches: Map<String, CommunityStore>,
    onAddStoreAndTrust: (String) -> Unit,
) {
    val stores = matches.values.distinctBy { it.id }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(MR.strings.store_match_banner_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = stringResource(MR.strings.store_match_banner_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            stores.forEach { store ->
                val pkgName = matches.entries.first { it.value.id == store.id }.key
                Button(
                    onClick = { onAddStoreAndTrust(pkgName) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            MR.strings.ext_add_store_named_and_trust,
                            store.name,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ExtensionCountsLine(
    availableCount: Int,
    hiddenByContentFilter: Int,
    hiddenByLanguage: Int,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium, vertical = MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildString {
                append(stringResource(MR.strings.ext_counts_available, availableCount))
                if (hiddenByContentFilter > 0) {
                    append(" · ")
                    append(stringResource(MR.strings.ext_counts_hidden_content, hiddenByContentFilter))
                }
                if (hiddenByLanguage > 0) {
                    append(" · ")
                    append(stringResource(MR.strings.ext_counts_hidden_language, hiddenByLanguage))
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (hiddenByContentFilter > 0 || hiddenByLanguage > 0) {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = onOpenSettings,
            ) {
                Text(text = stringResource(MR.strings.action_settings))
            }
        }
    }
}
