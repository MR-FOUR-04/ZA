package eu.kanade.presentation.more.settings.screen.browse.components.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoresState
import eu.kanade.presentation.more.settings.screen.browse.EnableFailure
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.net.URI

@Composable
fun CommunityStoresContent(
    state: CommunityStoresState.Success,
    paddingValues: PaddingValues,
    onEnable: (CommunityStore) -> Unit,
    onEnableAll: (CommunityStore.Side) -> Unit,
    onOpenMangaRepos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        contentPadding = paddingValues,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        modifier = modifier,
    ) {
        item {
            Text(
                text = stringResource(MR.strings.communityStores_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = MaterialTheme.padding.small),
            )
        }

        for (side in CommunityStore.Side.entries) {
            val entries = CommunityStoreCatalog.bySide(side)
            val allEnabled = entries.all { it.id in state.enabledIds }
            item(key = "header-$side") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MaterialTheme.padding.medium),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(
                            if (side == CommunityStore.Side.ANIME) {
                                MR.strings.communityStores_sectionAnime
                            } else {
                                MR.strings.communityStores_sectionManga
                            },
                        ),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    OutlinedButton(
                        onClick = { onEnableAll(side) },
                        enabled = !allEnabled && state.enablingIds.isEmpty(),
                    ) {
                        Text(text = stringResource(MR.strings.communityStores_enableAll))
                    }
                }
            }
            items(entries, key = { it.id }) { entry ->
                CommunityStoreCard(
                    entry = entry,
                    enabled = entry.id in state.enabledIds,
                    enabling = entry.id in state.enablingIds,
                    failure = state.failures[entry.id],
                    onEnable = { onEnable(entry) },
                    onOpenMangaRepos = onOpenMangaRepos,
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun CommunityStoreCard(
    entry: CommunityStore,
    enabled: Boolean,
    enabling: Boolean,
    failure: EnableFailure?,
    onEnable: () -> Unit,
    onOpenMangaRepos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(entry.contentTier.labelRes()),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = stringResource(entry.descriptionRes()),
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = stringResource(
                    MR.strings.communityStores_languages,
                    entry.languages.joinToString(" · "),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (entry.hasVerifiedArabic) {
                Text(
                    text = stringResource(MR.strings.communityStores_arabicVerified),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = stringResource(MR.strings.communityStores_origin, originHost(entry.storeUrl)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            entry.signingKeyFingerprint?.let { fingerprint ->
                Text(
                    text = stringResource(
                        MR.strings.communityStores_fingerprint,
                        fingerprint.take(12) + "…",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (entry.selfHosted) {
                Text(
                    text = stringResource(MR.strings.communityStores_selfHostedNote),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (entry.requiresStoreUpgrade) {
                Text(
                    text = stringResource(MR.strings.communityStores_upgradeNote),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Text(
                text = stringResource(MR.strings.communityStores_thirdPartyWarning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )

            if (failure != null && !enabled) {
                Text(
                    text = stringResource(failure.messageRes(), failure.messageArg()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                if (entry.id == "kavita") {
                    TextButton(onClick = onOpenMangaRepos) {
                        Text(text = stringResource(MR.strings.communityStores_openMangaRepos))
                    }
                }
                when {
                    enabled -> Text(
                        text = stringResource(MR.strings.communityStores_enabled),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    enabling -> CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    else -> Button(onClick = onEnable) {
                        Text(text = stringResource(MR.strings.communityStores_enable))
                    }
                }
            }
        }
    }
}

private fun originHost(url: String): String {
    return try {
        URI(url).host ?: url
    } catch (_: Exception) {
        url
    }
}

private fun CommunityStore.ContentTier.labelRes(): StringResource {
    return when (this) {
        CommunityStore.ContentTier.SAFE -> MR.strings.communityStores_tierSafe
        CommunityStore.ContentTier.MIXED -> MR.strings.communityStores_tierMixed
        CommunityStore.ContentTier.MIXED_18PLUS -> MR.strings.communityStores_tierMixed18
    }
}

private fun CommunityStore.descriptionRes(): StringResource {
    return when (id) {
        "yuzono-anime" -> MR.strings.communityStores_descYuzonoAnime
        "secozzi" -> MR.strings.communityStores_descSecozzi
        "salmanbappi-anime" -> MR.strings.communityStores_descSalmanbappi
        "project-nox-anime" -> MR.strings.communityStores_descProjectNox
        "amrkmn-x-anime" -> MR.strings.communityStores_descAmrkmn
        "keiyoushi" -> MR.strings.communityStores_descKeiyoushi
        "bilalmesk" -> MR.strings.communityStores_descBilalmesk
        "kavita" -> MR.strings.communityStores_descKavita
        "mhrepo" -> MR.strings.communityStores_descMhrepo
        "nyora" -> MR.strings.communityStores_descNyora
        else -> MR.strings.communityStores_descGeneric
    }
}

private fun EnableFailure.messageRes(): StringResource {
    return when (this) {
        is EnableFailure.Network -> MR.strings.communityStores_errorNetwork
        EnableFailure.InvalidUrl -> MR.strings.communityStores_errorInvalidUrl
        EnableFailure.DuplicateFingerprint -> MR.strings.communityStores_errorDuplicateFingerprint
        EnableFailure.NeedsStoreUpgrade -> MR.strings.communityStores_errorNeedsUpgrade
    }
}

private fun EnableFailure.messageArg(): String {
    return (this as? EnableFailure.Network)?.message ?: ""
}
