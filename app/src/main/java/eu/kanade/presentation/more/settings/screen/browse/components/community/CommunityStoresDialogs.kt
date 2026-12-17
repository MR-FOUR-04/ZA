package eu.kanade.presentation.more.settings.screen.browse.components.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import eu.kanade.presentation.more.settings.screen.browse.CommunityStoreEnableOutcome
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun CommunityStoresEnableAllDialog(
    side: CommunityStore.Side,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(MR.strings.communityStores_enableAllDialogTitle))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small)) {
                Text(
                    text = stringResource(
                        if (side == CommunityStore.Side.ANIME) {
                            MR.strings.communityStores_enableAllDialogBodyAnime
                        } else {
                            MR.strings.communityStores_enableAllDialogBodyManga
                        },
                    ),
                )
                Text(text = stringResource(MR.strings.communityStores_enableAllDialogBodyNsfw))
                Text(text = stringResource(MR.strings.communityStores_enableAllDialogBodyResponsibility))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(MR.strings.communityStores_enableAllConfirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}

@Composable
fun CommunityStoresSummaryDialog(
    outcomes: List<CommunityStoreEnableOutcome>,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(MR.strings.communityStores_summaryTitle))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall)) {
                outcomes.forEach { outcome ->
                    val entry = CommunityStoreCatalog.entries.firstOrNull { it.id == outcome.entryId }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (outcome.success) Icons.Outlined.Check else Icons.Outlined.Close,
                            contentDescription = null,
                            tint = if (outcome.success) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        Text(
                            text = stringResource(
                                if (outcome.success) {
                                    MR.strings.communityStores_summarySuccess
                                } else {
                                    MR.strings.communityStores_summaryFailed
                                },
                                entry?.name ?: outcome.entryId,
                            ),
                            modifier = Modifier.padding(start = MaterialTheme.padding.small),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}
