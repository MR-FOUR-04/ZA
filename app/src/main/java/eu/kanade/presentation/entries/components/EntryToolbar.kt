package eu.kanade.presentation.entries.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_select_all
import tachiyomi.i18n.action_select_inverse
import tachiyomi.i18n.verse_work_selected_count
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Work-page toolbar: back, fading title, and selection actions only.
 * Download and Filter live as labeled buttons in the list header; library
 * actions (categories, migrate, source settings, skip intro) live in the
 * page's labeled "More" menu. One place per action.
 */
@Composable
fun EntryToolbar(
    title: String,
    navigateUp: () -> Unit,
    // For action mode
    actionModeCounter: Int,
    onCancelActionMode: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    titleAlphaProvider: () -> Float,
    backgroundAlphaProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    val isActionMode = actionModeCounter > 0
    AppBar(
        titleContent = {
            if (isActionMode) {
                AppBarTitle(
                    stringResource(MR.strings.verse_work_selected_count, actionModeCounter),
                )
            } else {
                // While the bar title is transparent the hero title
                // below is the one TalkBack stop for it: clear the
                // bar title's semantics so it never lands as a
                // duplicate invisible stop.
                val titleAlpha = titleAlphaProvider()
                AppBarTitle(
                    title,
                    modifier = Modifier
                        .alpha(titleAlpha)
                        .then(
                            if (titleAlpha < 0.5f) {
                                Modifier.clearAndSetSemantics {}
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        },
        modifier = modifier,
        // Elevation by shade step (Navy), never a gold surface tint.
        backgroundColor = MaterialTheme.colorScheme.surfaceContainer
            .copy(alpha = if (isActionMode) 1f else backgroundAlphaProvider()),
        navigateUp = navigateUp,
        actions = {
            if (isActionMode) {
                val selectAllTitle = stringResource(MR.strings.action_select_all)
                val selectInverseTitle = stringResource(MR.strings.action_select_inverse)
                val actions = remember(selectAllTitle, selectInverseTitle, onSelectAll, onInvertSelection) {
                    persistentListOf<AppBar.AppBarAction>(
                        AppBar.Action(
                            title = selectAllTitle,
                            icon = Icons.Outlined.SelectAll,
                            onClick = onSelectAll,
                        ),
                        AppBar.Action(
                            title = selectInverseTitle,
                            icon = Icons.Outlined.FlipToBack,
                            onClick = onInvertSelection,
                        ),
                    )
                }
                AppBarActions(actions = actions)
            }
        },
        isActionMode = isActionMode,
        onCancelActionMode = onCancelActionMode,
    )
}
