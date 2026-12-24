package eu.kanade.presentation.entries.manga.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.no_scanlators_found
import tachiyomi.i18n.verse_work_scanlator_hidden
import tachiyomi.i18n.verse_work_scanlator_hide_all
import tachiyomi.i18n.verse_work_scanlator_show_all
import tachiyomi.i18n.verse_work_scanlator_shown
import tachiyomi.i18n.verse_work_scanlators_title
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ScanlatorFilterDialog(
    availableScanlators: Set<String>,
    excludedScanlators: Set<String>,
    onDismissRequest: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    val sortedAvailableScanlators = remember(availableScanlators) {
        availableScanlators.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
    }
    val mutableExcludedScanlators = remember(excludedScanlators) { excludedScanlators.toMutableStateList() }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        // The title matches the rows' language (Shown/Hidden), not
        // the exclusion the old title named.
        title = { Text(text = stringResource(MR.strings.verse_work_scanlators_title)) },
        text = textFunc@{
            if (sortedAvailableScanlators.isEmpty()) {
                Text(text = stringResource(MR.strings.no_scanlators_found))
                return@textFunc
            }
            Box {
                val state = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
                LazyColumn(state = state) {
                    sortedAvailableScanlators.forEach { scanlator ->
                        item {
                            val isExcluded = mutableExcludedScanlators.contains(scanlator)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable {
                                        if (isExcluded) {
                                            mutableExcludedScanlators.remove(scanlator)
                                        } else {
                                            mutableExcludedScanlators.add(scanlator)
                                        }
                                    }
                                    .minimumInteractiveComponentSize()
                                    .clip(MaterialTheme.shapes.small)
                                    .fillMaxWidth()
                                    .padding(horizontal = VerseSpacing.sm),
                            ) {
                                // Checked means Shown, everywhere: the
                                // checkbox, its gold tint, the row label,
                                // and the set OK returns all agree.
                                Icon(
                                    imageVector = if (isExcluded) {
                                        Icons.Rounded.CheckBoxOutlineBlank
                                    } else {
                                        Icons.Rounded.CheckBox
                                    },
                                    tint = if (isExcluded) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        verseGoldTextColor()
                                    },
                                    contentDescription = null,
                                )
                                Text(
                                    text = scanlator,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier
                                        .padding(start = 24.dp)
                                        .weight(1f),
                                )
                                Text(
                                    text = stringResource(
                                        if (isExcluded) {
                                            MR.strings.verse_work_scanlator_hidden
                                        } else {
                                            MR.strings.verse_work_scanlator_shown
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (state.canScrollBackward) HorizontalDivider(modifier = Modifier.align(Alignment.TopCenter))
                if (state.canScrollForward) HorizontalDivider(modifier = Modifier.align(Alignment.BottomCenter))
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = true,
        ),
        confirmButton = {
            if (sortedAvailableScanlators.isEmpty()) {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            } else {
                FlowRow {
                    // The buttons name what they do to the rows: Show
                    // all checks every scanlator (excludes none), Hide
                    // all unchecks every one (excludes all). OK is the
                    // one gold primary; the rest stay neutral.
                    TextButton(
                        onClick = mutableExcludedScanlators::clear,
                    ) {
                        Text(text = stringResource(MR.strings.verse_work_scanlator_show_all))
                    }
                    TextButton(
                        onClick = {
                            mutableExcludedScanlators.clear()
                            mutableExcludedScanlators.addAll(sortedAvailableScanlators)
                        },
                    ) {
                        Text(text = stringResource(MR.strings.verse_work_scanlator_hide_all))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismissRequest) {
                        Text(text = stringResource(MR.strings.action_cancel))
                    }
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = {
                            onConfirm(mutableExcludedScanlators.toSet())
                            onDismissRequest()
                        },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                }
            }
        },
    )
}
