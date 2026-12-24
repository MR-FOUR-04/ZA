package eu.kanade.presentation.more.settings.widget

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DisabledByDefault
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.verseGoldTextColor
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.not_selected
import tachiyomi.i18n.verse_work_filter_exclude
import tachiyomi.i18n.verse_work_filter_include
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

private enum class State {
    CHECKED,
    INVERSED,
    UNCHECKED,
}

@SuppressLint("ComposeParameterOrder")
@Composable
fun <T> TriStateListDialog(
    title: String,
    message: String? = null,
    items: List<T>,
    initialChecked: List<T>,
    initialInversed: List<T>,
    itemLabel: @Composable (T) -> String,
    onDismissRequest: () -> Unit,
    onValueChanged: (newIncluded: List<T>, newExcluded: List<T>) -> Unit,
) {
    val selected = remember {
        items
            .map {
                when (it) {
                    in initialChecked -> State.CHECKED
                    in initialInversed -> State.INVERSED
                    else -> State.UNCHECKED
                }
            }
            .toMutableStateList()
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        text = {
            // The title scrolls with the rows instead of sitting
            // in the dialog's title slot: at short heights and
            // large font scales the fixed chrome (the capped
            // title box plus stacked buttons) squeezed the text
            // slot to a sliver. With the title as the first
            // scroll item the buttons stay pinned and fully
            // visible, and the whole title stays reachable; when
            // everything fits there is no scroll range.
            Box {
                val scrollState = rememberScrollState()
                Column(modifier = Modifier.verticalScroll(scrollState)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (message != null) {
                        Text(
                            text = message,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }

                    items.forEachIndexed { index, item ->
                        val state = selected[index]
                        // The row speaks its state in words: the
                        // three glyphs alone cannot tell a TalkBack
                        // user include from exclude from off, so
                        // the toggleable row carries a distinct
                        // state description per state and the icon
                        // itself stays decorative.
                        val stateText = stringResource(
                            when (state) {
                                State.CHECKED -> MR.strings.verse_work_filter_include
                                State.INVERSED -> MR.strings.verse_work_filter_exclude
                                State.UNCHECKED -> MR.strings.not_selected
                            },
                        )
                        Row(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .triStateToggleable(
                                    state = when (state) {
                                        State.CHECKED -> ToggleableState.On
                                        State.INVERSED -> ToggleableState.Indeterminate
                                        State.UNCHECKED -> ToggleableState.Off
                                    },
                                    role = Role.Checkbox,
                                    onClick = {
                                        selected[index] = when (state) {
                                            State.UNCHECKED -> State.CHECKED
                                            State.CHECKED -> State.INVERSED
                                            State.INVERSED -> State.UNCHECKED
                                        }
                                    },
                                )
                                .semantics { stateDescription = stateText }
                                .defaultMinSize(minHeight = 48.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                modifier = Modifier.padding(end = 20.dp),
                                imageVector = when (state) {
                                    State.UNCHECKED -> Icons.Rounded.CheckBoxOutlineBlank
                                    State.CHECKED -> Icons.Rounded.CheckBox
                                    State.INVERSED -> Icons.Rounded.DisabledByDefault
                                },
                                tint = if (state == State.UNCHECKED) {
                                    LocalContentColor.current
                                } else {
                                    verseGoldTextColor()
                                },
                                contentDescription = null,
                            )
                            Text(
                                text = itemLabel(item),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                if (scrollState.canScrollBackward) HorizontalDivider(modifier = Modifier.align(Alignment.TopCenter))
                if (scrollState.canScrollForward) HorizontalDivider(modifier = Modifier.align(Alignment.BottomCenter))
            }
        },
        dismissButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = onDismissRequest,
            ) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                onClick = {
                    val included = items.mapIndexedNotNull { index, category ->
                        if (selected[index] == State.CHECKED) category else null
                    }
                    val excluded = items.mapIndexedNotNull { index, category ->
                        if (selected[index] == State.INVERSED) category else null
                    }
                    onValueChanged(included, excluded)
                },
            ) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}
