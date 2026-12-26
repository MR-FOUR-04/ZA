package eu.kanade.presentation.updates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VerseFilterChip
import tachiyomi.domain.updates.UpdatesDayFilter
import tachiyomi.i18n.MR
import tachiyomi.i18n.relative_time_today
import tachiyomi.i18n.updates_filter_all
import tachiyomi.i18n.updates_filter_this_week
import tachiyomi.i18n.updates_filter_yesterday
import tachiyomi.presentation.core.i18n.stringResource

/** Day buckets above the day-grouped updates list (calendar filter). */
@Composable
fun UpdatesDayFilterChips(
    selected: UpdatesDayFilter,
    onSelect: (UpdatesDayFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    // One chip system app-wide (VerseFilterChip): pill, gold when
    // selected, 48dp target. LazyRow scrolls instead of squeezing
    // long localized labels, and reverses with layout direction.
    val options = listOf(
        UpdatesDayFilter.ALL to stringResource(MR.strings.updates_filter_all),
        UpdatesDayFilter.TODAY to stringResource(MR.strings.relative_time_today),
        UpdatesDayFilter.YESTERDAY to stringResource(MR.strings.updates_filter_yesterday),
        UpdatesDayFilter.THIS_WEEK to stringResource(MR.strings.updates_filter_this_week),
    )
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(
            horizontal = VerseSpacing.screen,
            vertical = VerseSpacing.sm,
        ),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        items(options, key = { it.first.name }) { (filter, label) ->
            VerseFilterChip(
                label = label,
                selected = selected == filter,
                onClick = { onSelect(filter) },
            )
        }
    }
}
