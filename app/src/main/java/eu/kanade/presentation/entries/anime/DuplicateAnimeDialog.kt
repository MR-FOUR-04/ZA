package eu.kanade.presentation.entries.anime

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.components.TabbedDialogPaddings
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_add_anyway
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_migrate_duplicate
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.action_show_anime
import tachiyomi.i18n.are_you_sure
import tachiyomi.i18n.confirm_add_duplicate_manga
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun DuplicateAnimeDialog(
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    onOpenAnime: () -> Unit,
    onMigrate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AdaptiveSheet(
        modifier = modifier,
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .padding(
                    vertical = TabbedDialogPaddings.Vertical,
                    horizontal = TabbedDialogPaddings.Horizontal,
                )
                .fillMaxWidth(),
        ) {
            // The sheet bounds its height to the window but does
            // not scroll its content, so the title, body, and
            // choices scroll in this weighted region: every
            // choice stays reachable by touch at any window
            // height or font scale instead of being clipped
            // past the sheet bound. Cancel sits below the
            // region, outside the scroll, and is always
            // reachable. With fill = false the region wraps
            // its content when it fits, so the sheet keeps its
            // old height and no phantom scroll appears.
            // TalkBack order follows the composition: title,
            // body, choices, then Cancel.
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(
                        rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) },
                    ),
            ) {
                Text(
                    modifier = Modifier.padding(TitlePadding),
                    text = stringResource(MR.strings.are_you_sure),
                    style = MaterialTheme.typography.headlineMedium,
                )

                Text(
                    text = stringResource(MR.strings.confirm_add_duplicate_manga),
                    style = MaterialTheme.typography.bodyMedium,
                )

                Spacer(Modifier.height(PaddingSize))

                TextPreferenceWidget(
                    title = stringResource(AYMR.strings.action_show_anime),
                    icon = Icons.Outlined.Book,
                    onPreferenceClick = {
                        onDismissRequest()
                        onOpenAnime()
                    },
                )

                HorizontalDivider()

                TextPreferenceWidget(
                    title = stringResource(MR.strings.action_migrate_duplicate),
                    icon = Icons.Outlined.SwapVert,
                    onPreferenceClick = {
                        onDismissRequest()
                        onMigrate()
                    },
                )

                HorizontalDivider()

                TextPreferenceWidget(
                    title = stringResource(MR.strings.action_add_anyway),
                    icon = Icons.Outlined.Add,
                    onPreferenceClick = {
                        onDismissRequest()
                        onConfirm()
                    },
                )
            }

            VerseSecondaryButton(
                text = stringResource(MR.strings.action_cancel),
                onClick = onDismissRequest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(ButtonPadding),
            )
        }
    }
}

private val PaddingSize = 16.dp

private val ButtonPadding = PaddingValues(top = 16.dp, bottom = 16.dp)
private val TitlePadding = PaddingValues(bottom = 16.dp, top = 8.dp)
