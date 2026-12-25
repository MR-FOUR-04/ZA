package eu.kanade.tachiyomi.ui.browse.anime.source.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_filter
import tachiyomi.i18n.action_reset
import tachiyomi.i18n.source_settings
import tachiyomi.i18n.verse_discover_filters
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.CollapsibleBox
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SelectItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TextItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
fun SourceFilterAnimeDialog(
    onDismissRequest: () -> Unit,
    filters: AnimeFilterList,
    onReset: () -> Unit,
    onFilter: () -> Unit,
    onUpdate: (AnimeFilterList) -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    val updateFilters = { onUpdate(filters) }
    // Owner policy: explicit genre options hide below the
    // ALL tier; mature/ecchi options always show. Read once
    // per sheet opening — the tier cannot change under it.
    val hideExplicit = remember {
        !Injekt.get<SourcePreferences>().animeNsfwVisible()
    }

    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        LazyColumn {
            stickyHeader {
                SourceFilterHeader(
                    onReset = onReset,
                    onApply = {
                        onFilter()
                        onDismissRequest()
                    },
                )
                HorizontalDivider()
            }

            items(filters) {
                FilterItem(it, updateFilters, hideExplicit)
            }

            // Source settings live here, labeled, instead of an
            // unlabeled gear in the catalogue top bar.
            if (onOpenSettings != null) {
                item {
                    HorizontalDivider()
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        onClick = onOpenSettings,
                        modifier = Modifier.padding(8.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.source_settings),
                            style = LocalTextStyle.current.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The sheet's sticky header: the "Filters" title, Reset and the
 * gold Filter (apply) button. Reset was measured first at full
 * intrinsic width and Filter took the remainder, so at 320dp and
 * large font scales Filter starved — ported over all 67 locales,
 * its Malayalam label needed 7 lines inside 25dp, and in 16
 * cells Reset's intrinsic width alone consumed the row, leaving
 * Filter measured at ~0dp. The split is now measured from the
 * real labels (the SectionHeader pattern): side by side survives
 * only where the title fits two lines with no word broken in
 * its column and both labels fit three lines whole in theirs;
 * otherwise the actions stack below the title, first in an
 * end-aligned row, then full width each. TalkBack order is
 * title, Reset, Filter in every shape, and the header stays
 * sticky, so both actions stay reachable however far the
 * filter list scrolls. The clicks are untouched — only widths
 * change.
 */
@Composable
private fun SourceFilterHeader(
    onReset: () -> Unit,
    onApply: () -> Unit,
) {
    val title = stringResource(MR.strings.verse_discover_filters)
    val resetText = stringResource(MR.strings.action_reset)
    val filterText = stringResource(MR.strings.action_filter)
    BoxWithConstraints(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm),
    ) {
        val titleStyle = MaterialTheme.typography.titleLarge
        val labelStyle = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val plan = remember(
            title,
            resetText,
            filterText,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            titleStyle,
            labelStyle,
        ) {
            sourceFilterHeaderPlan(
                measurer = measurer,
                density = density,
                layoutDirection = layoutDirection,
                title = title,
                titleStyle = titleStyle,
                resetText = resetText,
                filterText = filterText,
                labelStyle = labelStyle,
                rowWidth = maxWidth,
            )
        }
        when (plan.shape) {
            SourceFilterHeaderShape.SideBySide -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceFilterTitle(
                        title = title,
                        titleStyle = titleStyle,
                        maxLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(VerseSpacing.sm))
                    SourceFilterResetButton(
                        text = resetText,
                        onClick = onReset,
                        modifier = Modifier.widthIn(max = plan.resetMaxWidth),
                    )
                    Spacer(modifier = Modifier.width(VerseSpacing.sm))
                    VersePrimaryButton(
                        text = filterText,
                        onClick = onApply,
                        modifier = Modifier.widthIn(max = plan.filterMaxWidth),
                    )
                }
            }

            SourceFilterHeaderShape.StackedRow -> {
                Column {
                    SourceFilterTitle(
                        title = title,
                        titleStyle = titleStyle,
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceFilterResetButton(
                            text = resetText,
                            onClick = onReset,
                            modifier = Modifier.widthIn(max = plan.resetMaxWidth),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        VersePrimaryButton(
                            text = filterText,
                            onClick = onApply,
                            modifier = Modifier.widthIn(max = plan.filterMaxWidth),
                        )
                    }
                }
            }

            SourceFilterHeaderShape.StackedColumn -> {
                Column {
                    SourceFilterTitle(
                        title = title,
                        titleStyle = titleStyle,
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    SourceFilterResetButton(
                        text = resetText,
                        onClick = onReset,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(VerseSpacing.sm))
                    VersePrimaryButton(
                        text = filterText,
                        onClick = onApply,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * The header's title. Side by side the plan keeps it whole
 * inside two lines, so the two-line cap never ellipsizes;
 * stacked it takes the full row and wraps unbounded, so no
 * glyph is ever lost.
 */
@Composable
private fun SourceFilterTitle(
    title: String,
    titleStyle: TextStyle,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = titleStyle,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * Reset, with its 48dp touch target held in every shape.
 * The width floor matters as much as the height: the
 * shortest Reset labels (Chinese, two glyphs) measure
 * 40dp wide with padding, under the target minimum.
 */
@Composable
private fun SourceFilterResetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).widthIn(min = 48.dp),
    ) {
        Text(
            text = text,
            style = LocalTextStyle.current.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
}

/** How the filter header lays out. */
private enum class SourceFilterHeaderShape {
    SideBySide,
    StackedRow,
    StackedColumn,
}

private class SourceFilterHeaderPlan(
    val shape: SourceFilterHeaderShape,
    val resetMaxWidth: Dp,
    val filterMaxWidth: Dp,
)

/**
 * Measures the real title and labels and picks the shape where
 * all stay intact. Each element's minimum is the smallest width
 * where it fits its line budget with no word broken (title two
 * lines, labels three), and Reset's minimum also holds its
 * 48dp touch-target width. Side by side needs all three minima
 * plus the two 8dp gaps inside the row; Reset then takes its
 * natural width or what the title and Filter minima leave,
 * Filter takes the rest, and the weighted title keeps at
 * least its minimum. Failing that, the actions share a row
 * below the title under the same minima; failing that, each
 * action takes the full row, where the unbounded labels wrap
 * losslessly. An unbounded row (no call site has one) keeps
 * the side-by-side shape.
 */
private fun sourceFilterHeaderPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    title: String,
    titleStyle: TextStyle,
    resetText: String,
    filterText: String,
    labelStyle: TextStyle,
    rowWidth: Dp,
): SourceFilterHeaderPlan {
    if (!rowWidth.isFinite) {
        return SourceFilterHeaderPlan(
            shape = SourceFilterHeaderShape.SideBySide,
            resetMaxWidth = Dp.Infinity,
            filterMaxWidth = Dp.Infinity,
        )
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    // Button chrome around the labels: Reset's TextButton pads
    // 12dp a side; the gold Filter button pads 24dp a side and
    // its 1dp border eats 2dp more of the label's width, so
    // the plan budgets 50dp around the Filter label, not 48.
    // Reset also holds a 48dp minimum width (its touch
    // target), which the shortest labels do not reach alone.
    val resetChromePx = with(density) { 24.dp.roundToPx() }
    val filterChromePx = with(density) { 50.dp.roundToPx() }
    val resetFloorPx = with(density) { 48.dp.roundToPx() }
    fun labelWidthPx(text: String): Int = measurer.measure(
        text = AnnotatedString(text),
        style = labelStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    fun minWidthPx(text: String, style: TextStyle, maxLines: Int): Int {
        return sourceFilterMinWidthPx(
            measurer = measurer,
            density = density,
            layoutDirection = layoutDirection,
            text = text,
            style = style,
            maxLines = maxLines,
            rowPx = rowPx,
        )
    }
    val titleMinPx = minWidthPx(title, titleStyle, 2)
    val resetMinPx = maxOf(
        resetFloorPx,
        minWidthPx(resetText, labelStyle, 3) + resetChromePx,
    )
    val filterMinPx = minWidthPx(filterText, labelStyle, 3) + filterChromePx
    if (titleMinPx + gapPx + resetMinPx + gapPx + filterMinPx <= rowPx) {
        val resetAllocPx = minOf(
            maxOf(labelWidthPx(resetText) + resetChromePx, resetFloorPx),
            rowPx - titleMinPx - filterMinPx - 2 * gapPx,
        )
        val filterAllocPx = rowPx - titleMinPx - resetAllocPx - 2 * gapPx
        return SourceFilterHeaderPlan(
            shape = SourceFilterHeaderShape.SideBySide,
            resetMaxWidth = with(density) { resetAllocPx.toDp() },
            filterMaxWidth = with(density) { filterAllocPx.toDp() },
        )
    }
    if (resetMinPx + gapPx + filterMinPx <= rowPx) {
        val resetAllocPx = minOf(
            maxOf(labelWidthPx(resetText) + resetChromePx, resetFloorPx),
            rowPx - filterMinPx - gapPx,
        )
        val filterAllocPx = rowPx - resetAllocPx - gapPx
        return SourceFilterHeaderPlan(
            shape = SourceFilterHeaderShape.StackedRow,
            resetMaxWidth = with(density) { resetAllocPx.toDp() },
            filterMaxWidth = with(density) { filterAllocPx.toDp() },
        )
    }
    return SourceFilterHeaderPlan(
        shape = SourceFilterHeaderShape.StackedColumn,
        resetMaxWidth = Dp.Infinity,
        filterMaxWidth = Dp.Infinity,
    )
}

/**
 * The smallest width where [text] fits [maxLines] lines with
 * no word broken, by binary search (fit only improves as the
 * width grows). Returns rowPx + 1 when even the full row
 * cannot keep it whole, which fails every side-by-side sum
 * and lands the header in a stacked shape.
 */
private fun sourceFilterMinWidthPx(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxLines: Int,
    rowPx: Int,
): Int {
    fun fits(widthPx: Int): Boolean = sourceFilterTextFits(
        measurer = measurer,
        density = density,
        layoutDirection = layoutDirection,
        text = text,
        style = style,
        maxWidthPx = widthPx,
        maxLines = maxLines,
    )
    if (!fits(rowPx)) return rowPx + 1
    var lo = 1
    var hi = rowPx
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (fits(mid)) {
            hi = mid
        } else {
            lo = mid + 1
        }
    }
    return lo
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines]
 * lines with no word broken: the wrapped line count covers
 * ellipsis, and the widest unbreakable segment (split after
 * spaces, hyphens and slashes, where line breaking may
 * split) covers mid-word breaks the line count hides.
 * Scripts without spaces read as one segment and fail safe
 * toward stacking.
 */
private fun sourceFilterTextFits(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
    maxLines: Int,
): Boolean {
    if (maxWidthPx <= 0) return false
    val layout = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = maxWidthPx),
        layoutDirection = layoutDirection,
        density = density,
    )
    if (layout.lineCount > maxLines) return false
    return text.split(SOURCE_FILTER_SEGMENT_REGEX).all { segment ->
        val word = segment.trimEnd()
        word.isEmpty() ||
            measurer.measure(
                text = AnnotatedString(word),
                style = style,
                softWrap = false,
                layoutDirection = layoutDirection,
                density = density,
            ).size.width <= maxWidthPx
    }
}

/** Split points for unbreakable segments: after space, hyphen, slash. */
private val SOURCE_FILTER_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

@Composable
private fun FilterItem(filter: AnimeFilter<*>, onUpdate: () -> Unit, hideExplicit: Boolean) {
    when (filter) {
        is AnimeFilter.Header -> {
            HeadingItem(filter.name)
        }

        is AnimeFilter.Separator -> {
            HorizontalDivider()
        }

        is AnimeFilter.CheckBox -> {
            if (hideExplicit && AdultPolicy.hasExplicitTag(listOf(filter.name))) return
            CheckboxItem(
                label = filter.name,
                checked = filter.state,
            ) {
                filter.state = !filter.state
                onUpdate()
            }
        }

        is AnimeFilter.TriState -> {
            if (hideExplicit && AdultPolicy.hasExplicitTag(listOf(filter.name))) return
            TriStateItem(
                label = filter.name,
                state = filter.state.toTriStateFilter(),
            ) {
                filter.state = filter.state.toTriStateFilter().next().toTriStateInt()
                onUpdate()
            }
        }

        is AnimeFilter.Text -> {
            TextItem(
                label = filter.name,
                value = filter.state,
            ) {
                filter.state = it
                onUpdate()
            }
        }

        is AnimeFilter.Select<*> -> {
            // Explicit values leave the dropdown below ALL;
            // indices map back to the filter's own values.
            val visibleIndices = filter.values.indices.filter { index ->
                !hideExplicit ||
                    !AdultPolicy.hasExplicitTag(listOf(filter.values[index].toString()))
            }
            if (visibleIndices.isNotEmpty()) {
                SelectItem(
                    label = filter.name,
                    options = visibleIndices.map { filter.values[it] }.toTypedArray(),
                    selectedIndex = visibleIndices.indexOf(filter.state).coerceAtLeast(0),
                    onSelect = {
                        filter.state = visibleIndices[it]
                        onUpdate()
                    },
                )
            }
        }

        is AnimeFilter.Sort -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.values.mapIndexed { index, item ->
                        SortItem(
                            label = item,
                            sortDescending = filter.state?.ascending?.not()
                                ?.takeIf { index == filter.state?.index },
                        ) {
                            val ascending = if (index == filter.state?.index) {
                                !(filter.state?.ascending ?: true)
                            } else {
                                true
                            }
                            filter.state = AnimeFilter.Sort.Selection(
                                index = index,
                                ascending = ascending,
                            )
                            onUpdate()
                        }
                    }
                }
            }
        }

        is AnimeFilter.Group<*> -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.state
                        .filterIsInstance<AnimeFilter<*>>()
                        .map {
                            FilterItem(
                                filter = it,
                                onUpdate = onUpdate,
                                hideExplicit = hideExplicit,
                            )
                        }
                }
            }
        }
    }
}

private fun Int.toTriStateFilter(): TriState {
    return when (this) {
        AnimeFilter.TriState.STATE_IGNORE -> TriState.DISABLED
        AnimeFilter.TriState.STATE_INCLUDE -> TriState.ENABLED_IS
        AnimeFilter.TriState.STATE_EXCLUDE -> TriState.ENABLED_NOT
        else -> throw IllegalStateException("Unknown TriState state: $this")
    }
}

private fun TriState.toTriStateInt(): Int {
    return when (this) {
        TriState.DISABLED -> AnimeFilter.TriState.STATE_IGNORE
        TriState.ENABLED_IS -> AnimeFilter.TriState.STATE_INCLUDE
        TriState.ENABLED_NOT -> AnimeFilter.TriState.STATE_EXCLUDE
    }
}
