package eu.kanade.presentation.entries.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DisabledByDefault
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.tachiyomi.util.system.isReleaseBuildType
import kotlinx.collections.immutable.toImmutableList
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.entries.anime.interactor.AnimeFetchInterval
import tachiyomi.domain.entries.manga.interactor.MangaFetchInterval
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_delete
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.anime_interval_expected_update
import tachiyomi.i18n.aniyomi.anime_interval_expected_update_null
import tachiyomi.i18n.aniyomi.confirm_delete_episodes
import tachiyomi.i18n.confirm_delete_chapters
import tachiyomi.i18n.day
import tachiyomi.i18n.label_default
import tachiyomi.i18n.manga_interval_custom_amount
import tachiyomi.i18n.manga_interval_expected_update
import tachiyomi.i18n.manga_interval_expected_update_null
import tachiyomi.i18n.pref_library_update_smart_update
import tachiyomi.i18n.verse_work_delete_chapters_count
import tachiyomi.i18n.verse_work_delete_episodes_count
import tachiyomi.i18n.verse_work_filter_any
import tachiyomi.i18n.verse_work_filter_exclude
import tachiyomi.i18n.verse_work_filter_include
import tachiyomi.presentation.core.components.WheelTextPicker
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.absoluteValue

/**
 * Tri-state filter row with the state named in words beside the icon:
 * Include (only matching), Exclude (hide matching), or Any (no
 * filtering). Nobody has to decode a checkbox glyph to use a filter.
 */
@Composable
fun VerseTriStateItem(
    label: String,
    state: TriState,
    onClick: ((TriState) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val enabled = onClick != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button) {
                        onClick?.invoke(
                            when (state) {
                                TriState.DISABLED ->
                                    TriState.ENABLED_IS

                                TriState.ENABLED_IS ->
                                    TriState.ENABLED_NOT

                                TriState.ENABLED_NOT ->
                                    TriState.DISABLED
                            },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Icon(
            imageVector = when (state) {
                TriState.DISABLED ->
                    Icons.Rounded.CheckBoxOutlineBlank

                TriState.ENABLED_IS ->
                    Icons.Rounded.CheckBox

                TriState.ENABLED_NOT ->
                    Icons.Rounded.DisabledByDefault
            },
            contentDescription = null,
            tint = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant

                state == TriState.DISABLED ->
                    MaterialTheme.colorScheme.onSurfaceVariant

                else -> verseGoldTextColor()
            },
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(
                when (state) {
                    TriState.DISABLED -> MR.strings.verse_work_filter_any
                    TriState.ENABLED_IS -> MR.strings.verse_work_filter_include
                    TriState.ENABLED_NOT -> MR.strings.verse_work_filter_exclude
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (state == TriState.DISABLED) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                verseGoldTextColor()
            },
        )
    }
}

@Composable
fun DeleteItemsDialog(
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    isManga: Boolean,
    count: Int,
) {
    val subtitle = if (isManga) MR.strings.confirm_delete_chapters else AYMR.strings.confirm_delete_episodes
    AlertDialog(
        onDismissRequest = onDismissRequest,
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
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = {
                    onDismissRequest()
                    onConfirm()
                },
            ) {
                Text(text = stringResource(MR.strings.action_delete))
            }
        },
        title = {
            Text(
                text = stringResource(
                    if (isManga) {
                        MR.strings.verse_work_delete_chapters_count
                    } else {
                        MR.strings.verse_work_delete_episodes_count
                    },
                    count,
                ),
            )
        },
        text = {
            Text(text = stringResource(subtitle))
        },
    )
}

@Composable
fun SetIntervalDialog(
    interval: Int,
    nextUpdate: Instant?,
    onDismissRequest: () -> Unit,
    isManga: Boolean,
    onValueChanged: ((Int) -> Unit)? = null,
) {
    var selectedInterval by rememberSaveable { mutableIntStateOf(if (interval < 0) -interval else 0) }

    val nextUpdateDays = remember(nextUpdate) {
        return@remember if (nextUpdate != null) {
            val now = Instant.now()
            now.until(nextUpdate, ChronoUnit.DAYS).toInt().coerceAtLeast(0)
        } else {
            null
        }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(MR.strings.pref_library_update_smart_update)) },
        text = {
            Column {
                if (nextUpdateDays != null && nextUpdateDays >= 0 && interval >= 0) {
                    Text(
                        stringResource(
                            if (isManga) {
                                MR.strings.manga_interval_expected_update
                            } else {
                                AYMR.strings.anime_interval_expected_update
                            },
                            pluralStringResource(
                                MR.plurals.day,
                                count = nextUpdateDays,
                                nextUpdateDays,
                            ),
                            pluralStringResource(
                                MR.plurals.day,
                                count = interval.absoluteValue,
                                interval.absoluteValue,
                            ),
                        ),
                    )
                } else {
                    Text(
                        stringResource(
                            if (isManga) {
                                MR.strings.manga_interval_expected_update_null
                            } else {
                                AYMR.strings.anime_interval_expected_update_null
                            },
                        ),
                    )
                }
                Spacer(Modifier.height(VerseSpacing.sm))

                if (onValueChanged != null && (!isReleaseBuildType)) {
                    Text(stringResource(MR.strings.manga_interval_custom_amount))

                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val size = DpSize(width = maxWidth / 2, height = 128.dp)
                        val maxInterval = if (isManga) {
                            MangaFetchInterval.MAX_INTERVAL
                        } else {
                            AnimeFetchInterval.MAX_INTERVAL
                        }
                        val items = (0..maxInterval)
                            .map {
                                if (it == 0) {
                                    stringResource(MR.strings.label_default)
                                } else {
                                    it.toString()
                                }
                            }
                            .toImmutableList()
                        WheelTextPicker(
                            items = items,
                            size = size,
                            startIndex = selectedInterval,
                            onSelectionChanged = { selectedInterval = it },
                        )
                    }
                }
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
                    onValueChanged?.invoke(selectedInterval)
                    onDismissRequest()
                },
            ) {
                Text(text = stringResource(MR.strings.action_ok))
            }
        },
    )
}
