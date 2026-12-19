package eu.kanade.presentation.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tachiyomi.domain.updates.UpdatesDayFilter
import tachiyomi.i18n.MR
import tachiyomi.i18n.relative_time_today
import tachiyomi.i18n.updates_filter_all
import tachiyomi.i18n.updates_filter_this_week
import tachiyomi.i18n.updates_filter_yesterday
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/** Day buckets above the day-grouped updates list (calendar filter). */
@Composable
fun UpdatesDayFilterChips(
    selected: UpdatesDayFilter,
    onSelect: (UpdatesDayFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(
            horizontal = MaterialTheme.padding.medium,
            vertical = MaterialTheme.padding.small,
        ),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        item {
            FilterChip(
                selected = selected == UpdatesDayFilter.ALL,
                onClick = { onSelect(UpdatesDayFilter.ALL) },
                label = { Text(text = stringResource(MR.strings.updates_filter_all)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UpdatesDayFilter.TODAY,
                onClick = { onSelect(UpdatesDayFilter.TODAY) },
                label = { Text(text = stringResource(MR.strings.relative_time_today)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UpdatesDayFilter.YESTERDAY,
                onClick = { onSelect(UpdatesDayFilter.YESTERDAY) },
                label = { Text(text = stringResource(MR.strings.updates_filter_yesterday)) },
            )
        }
        item {
            FilterChip(
                selected = selected == UpdatesDayFilter.THIS_WEEK,
                onClick = { onSelect(UpdatesDayFilter.THIS_WEEK) },
                label = { Text(text = stringResource(MR.strings.updates_filter_this_week)) },
            )
        }
    }
}
