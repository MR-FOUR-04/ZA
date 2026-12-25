package eu.kanade.presentation.browse.anime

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.browse.BaseBrowseItem
import eu.kanade.presentation.browse.anime.components.AnimeExtensionIcon
import eu.kanade.presentation.browse.manga.ExtensionCountsLine
import eu.kanade.presentation.browse.manga.ExtensionHeader
import eu.kanade.presentation.browse.manga.ExtensionTrustDialog
import eu.kanade.presentation.browse.manga.StoreFailureBanner
import eu.kanade.presentation.browse.manga.StoreMatchBanner
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.entries.components.DotSeparatorNoSpaceText
import eu.kanade.presentation.more.settings.screen.SettingsBrowseScreen
import eu.kanade.presentation.more.settings.screen.browse.AnimeExtensionStoresScreen
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresScreen
import eu.kanade.presentation.util.animateItemFastScroll
import eu.kanade.presentation.util.rememberRequestPackageInstallsPermissionState
import eu.kanade.tachiyomi.extension.ExtensionLoadFailure
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionUiModel
import eu.kanade.tachiyomi.ui.browse.anime.extension.AnimeExtensionsScreenModel
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import kotlinx.collections.immutable.persistentListOf
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.action_settings
import tachiyomi.i18n.communityStores_title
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
import tachiyomi.i18n.ext_untrusted
import tachiyomi.i18n.ext_update
import tachiyomi.i18n.ext_update_all
import tachiyomi.i18n.ext_updates_pending
import tachiyomi.i18n.extensionStores
import tachiyomi.i18n.no_results_found
import tachiyomi.i18n.store_fetch_failed_title
import tachiyomi.i18n.verse_ext_failed_broken
import tachiyomi.i18n.verse_ext_failed_unsigned
import tachiyomi.i18n.verse_ext_failed_unsupported_lib
import tachiyomi.i18n.verse_tier_mixed
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.components.material.topSmallPaddingValues
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.icons.CustomIcons
import tachiyomi.presentation.core.icons.Magnet
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus
import tachiyomi.presentation.core.util.secondaryItemAlpha

@Composable
fun AnimeExtensionScreen(
    state: AnimeExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    searchQuery: String?,
    onLongClickItem: (AnimeExtension) -> Unit,
    onClickItemCancel: (AnimeExtension) -> Unit,
    onInstallExtension: (AnimeExtension.Available) -> Unit,
    onUninstallExtension: (AnimeExtension) -> Unit,
    onUpdateExtension: (AnimeExtension.Installed) -> Unit,
    onTrustExtension: (AnimeExtension.Untrusted) -> Unit,
    onOpenExtension: (AnimeExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onRefresh: () -> Unit,
    onAddStoreAndTrust: (AnimeExtension.Untrusted) -> Unit = {},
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
                                    stringRes = MR.strings.extensionStores,
                                    icon = Icons.Outlined.Settings,
                                    onClick = { navigator.push(AnimeExtensionStoresScreen()) },
                                ),
                            ),
                        )
                    }
                }
            }

            else -> {
                AnimeExtensionContent(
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
private fun AnimeExtensionContent(
    state: AnimeExtensionsScreenModel.State,
    contentPadding: PaddingValues,
    onLongClickItem: (AnimeExtension) -> Unit,
    onClickItemCancel: (AnimeExtension) -> Unit,
    onInstallExtension: (AnimeExtension.Available) -> Unit,
    onUninstallExtension: (AnimeExtension) -> Unit,
    onUpdateExtension: (AnimeExtension.Installed) -> Unit,
    onTrustExtension: (AnimeExtension.Untrusted) -> Unit,
    onOpenExtension: (AnimeExtension.Installed) -> Unit,
    onClickUpdateAll: () -> Unit,
    onAddStoreAndTrust: (AnimeExtension.Untrusted) -> Unit,
    onRefreshExtensions: () -> Unit,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.currentOrThrow
    var trustState by remember { mutableStateOf<AnimeExtension.Untrusted?>(null) }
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
                            .filterIsInstance<AnimeExtension.Untrusted>()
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
                    is AnimeExtensionUiModel.Header.Resource ->
                        "extensionHeader-resource-${header.textRes.resourceId}"

                    is AnimeExtensionUiModel.Header.Text ->
                        "extensionHeader-text-${header.text}"
                },
            ) {
                when (header) {
                    is AnimeExtensionUiModel.Header.Resource -> {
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

                    is AnimeExtensionUiModel.Header.Text -> {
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
                        is AnimeExtension.Untrusted -> "extension-untrusted-${item.extension.pkgName}"
                        is AnimeExtension.Installed -> "extension-installed-${item.extension.pkgName}"
                        is AnimeExtension.Available -> "extension-available-${item.extension.pkgName}"
                        is AnimeExtension.Failed -> "extension-failed-${item.extension.pkgName}"
                    }
                },
            ) { item ->
                AnimeExtensionItem(
                    item = item,
                    modifier = Modifier.animateItemFastScroll(),
                    onClickItem = {
                        when (it) {
                            is AnimeExtension.Available -> onInstallExtension(it)

                            is AnimeExtension.Installed -> onOpenExtension(it)

                            is AnimeExtension.Untrusted -> {
                                trustState = it
                            }

                            is AnimeExtension.Failed -> {}
                        }
                    },
                    onLongClickItem = onLongClickItem,
                    onClickItemSecondaryAction = {
                        when (it) {
                            is AnimeExtension.Installed -> onOpenExtension(it)
                            else -> {}
                        }
                    },
                    onClickItemCancel = onClickItemCancel,
                    onClickItemAction = {
                        when (it) {
                            is AnimeExtension.Available -> onInstallExtension(it)

                            is AnimeExtension.Installed -> {
                                if (it.hasUpdate) {
                                    onUpdateExtension(it)
                                } else {
                                    onOpenExtension(it)
                                }
                            }

                            is AnimeExtension.Untrusted -> {
                                trustState = it
                            }

                            is AnimeExtension.Failed -> onUninstallExtension(it)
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
private fun AnimeExtensionItem(
    item: AnimeExtensionUiModel.Item,
    onClickItem: (AnimeExtension) -> Unit,
    onLongClickItem: (AnimeExtension) -> Unit,
    onClickItemCancel: (AnimeExtension) -> Unit,
    onClickItemAction: (AnimeExtension) -> Unit,
    modifier: Modifier = Modifier,
    onClickItemSecondaryAction: (AnimeExtension) -> Unit,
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
                AnimeExtensionIcon(
                    extension = extension,
                    modifier = Modifier
                        .matchParentSize()
                        .padding(padding),
                )
            }
        },
        action = {
            AnimeExtensionItemActions(
                extension = extension,
                installStep = installStep,
                onClickItemCancel = onClickItemCancel,
                onClickItemAction = onClickItemAction,
                onClickItemSecondaryAction = onClickItemSecondaryAction,
            )
        },
    ) {
        AnimeExtensionItemContent(
            extension = extension,
            installStep = installStep,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AnimeExtensionItemContent(
    extension: AnimeExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(start = MaterialTheme.padding.medium),
    ) {
        val text = buildAnnotatedString {
            if (extension.isTorrent) {
                appendInlineContent(TORRENT_ICON, "(Torrent)")
                append(" ")
            }
            append(extension.name)
        }

        val inlineContent = mapOf(
            Pair(
                TORRENT_ICON,
                InlineTextContent(
                    Placeholder(
                        width = MaterialTheme.typography.bodyMedium.fontSize,
                        height = MaterialTheme.typography.bodyMedium.fontSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                    ),
                ) {
                    Icon(CustomIcons.Magnet, "")
                },
            ),
        )

        Text(
            text = text,
            inlineContent = inlineContent,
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
                if (extension is AnimeExtension.Installed && extension.lang.isNotEmpty()) {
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
                    extension is AnimeExtension.Failed -> when (extension.failure) {
                        ExtensionLoadFailure.UNSUPPORTED_LIB ->
                            MR.strings.verse_ext_failed_unsupported_lib

                        ExtensionLoadFailure.UNSIGNED -> MR.strings.verse_ext_failed_unsigned

                        ExtensionLoadFailure.BROKEN -> MR.strings.verse_ext_failed_broken
                    }

                    extension is AnimeExtension.Untrusted -> MR.strings.ext_untrusted

                    extension is AnimeExtension.Installed && extension.isObsolete -> MR.strings.ext_obsolete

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
private fun AnimeExtensionItemActions(
    extension: AnimeExtension,
    installStep: InstallStep,
    modifier: Modifier = Modifier,
    onClickItemCancel: (AnimeExtension) -> Unit = {},
    onClickItemAction: (AnimeExtension) -> Unit = {},
    onClickItemSecondaryAction: (AnimeExtension) -> Unit = {},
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
                    is AnimeExtension.Installed -> {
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

                    is AnimeExtension.Untrusted -> {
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

                    is AnimeExtension.Failed -> {
                        IconButton(onClick = { onClickItemAction(extension) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(MR.strings.ext_remove),
                            )
                        }
                    }

                    is AnimeExtension.Available -> {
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

private const val TORRENT_ICON = "torrentIcon"
