package eu.kanade.presentation.theme.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.home_see_all
import tachiyomi.i18n.loading
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale
import kotlin.math.roundToInt

/*
 * Shared Verse components (UI rebuild). Every builder codes against
 * these signatures; keep them stable.
 *
 * - [SectionHeader]: section title with an optional action.
 * - [CoverCard]: premium cover card (cover, badge, rating, title).
 * - [SkeletonRow]: shimmering placeholder row for loading states.
 * - [EmptyState]: one plain sentence + one action button.
 * - [ErrorState]: one plain sentence + Retry.
 * - [VersePrimaryButton] / [VerseSecondaryButton]: DESIGN.md §4
 *   buttons (gold pill 52dp / Navy Raised pill). One primary per
 *   screen, in the thumb zone.
 * - [VerseFilterChip]: DESIGN.md §4 chip (pill, Navy Raised,
 *   selected = gold fill on-gold text, 48dp touch target).
 */

/**
 * Section title row. Shows [actionLabel] (defaults to "See all") as a
 * gold text action only when [onAction] is provided, so every action
 * navigates somewhere real. [subtitle] adds a muted explanation
 * under the title for rows that need one; it wraps in full and
 * never truncates. [actionGold]
 * turns the action neutral when another element already owns the
 * screen state's one gold primary (an add-sources banner, say), so
 * gold text never competes with it.
 *
 * Title and action share the row without starving each other.
 * Uncapped, the action was measured first at full intrinsic
 * width and the weighted title took the remainder: at 320dp
 * and fontScale 2.0 the German action took 216dp of the
 * 296dp row and the title ellipsized inside 62dp. The action
 * is now capped at 45% of the row, so the title always keeps
 * at least 55%. A fixed
 * split alone cannot keep both intact everywhere — ported
 * with real Roboto/Noto metrics over all 67 locales, the
 * widest title needs 229dp and the widest action 168dp at
 * fontScale 1.0, more than a 320dp row holds — so the split
 * is measured, not guessed: the real title and label are
 * measured with a [TextMeasurer], side by side survives only
 * where the title fits two lines with no word broken, the
 * subtitle (when present) fits two lines whole in the
 * title column, and the label fits two lines whole, and
 * everywhere else the action stacks below the title at the
 * start edge, where all three get the full row and the
 * title and subtitle wrap unbounded. TalkBack
 * order is title, then action, in both shapes; the action
 * keeps its gold styling and its 48dp layout floor — only
 * its width is capped.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    subtitle: String? = null,
    actionGold: Boolean = true,
    topPadding: Dp = VerseSpacing.sectionGap,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = VerseSpacing.screen,
                end = VerseSpacing.sm,
                top = topPadding,
                bottom = VerseSpacing.md,
            ),
    ) {
        val titleStyle = MaterialTheme.typography.titleLarge
        val subtitleStyle = MaterialTheme.typography.bodySmall
        val actionStyle = MaterialTheme.typography.labelLarge
        val actionText = if (onAction != null) {
            actionLabel ?: stringResource(MR.strings.home_see_all)
        } else {
            null
        }
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val plan = remember(
            title,
            subtitle,
            actionText,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            titleStyle,
            subtitleStyle,
            actionStyle,
        ) {
            sectionHeaderPlan(
                measurer = measurer,
                density = density,
                layoutDirection = layoutDirection,
                title = title,
                titleStyle = titleStyle,
                subtitle = subtitle,
                subtitleStyle = subtitleStyle,
                actionText = actionText,
                actionStyle = actionStyle,
                rowWidth = maxWidth,
            )
        }
        val actionColor = if (actionGold) {
            verseGoldTextColor()
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
        if (plan.stacked) {
            Column {
                SectionHeaderTitle(
                    title = title,
                    titleStyle = titleStyle,
                    subtitle = subtitle,
                    subtitleStyle = subtitleStyle,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onAction != null && actionText != null) {
                    // Explicit optical gap: without it the only
                    // separation was the button's centered 48dp
                    // target, which tightens at large fontScale
                    // as the label grows into the target.
                    Spacer(modifier = Modifier.height(4.dp))
                    SectionHeaderAction(
                        text = actionText,
                        color = actionColor,
                        onClick = onAction,
                        maxWidth = plan.buttonMaxWidth,
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeaderTitle(
                    title = title,
                    titleStyle = titleStyle,
                    subtitle = subtitle,
                    subtitleStyle = subtitleStyle,
                    modifier = Modifier.weight(1f),
                )
                if (onAction != null && actionText != null) {
                    SectionHeaderAction(
                        text = actionText,
                        color = actionColor,
                        onClick = onAction,
                        maxWidth = plan.buttonMaxWidth,
                    )
                }
            }
        }
    }
}

/**
 * The header's title and optional subtitle. Neither
 * truncates: the plan keeps the title within two lines
 * side by side, and stacked (or with no action) it gets
 * the full row and wraps whole — shipped static titles
 * need three to four lines at 320dp and fontScale 2.0,
 * and dynamic titles (a seed work, a source name) can
 * need more, so a two-line cap ellipsized real titles.
 * Every call site sits in a lazy item or a plain column,
 * so the header grows instead of losing glyphs.
 */
@Composable
private fun SectionHeaderTitle(
    title: String,
    titleStyle: TextStyle,
    subtitle: String?,
    subtitleStyle: TextStyle,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = titleStyle,
            maxLines = Int.MAX_VALUE,
            // TalkBack heading navigation lands on section
            // titles, so users can jump row to row.
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            // No line cap: a subtitle is real content (the
            // self-hosted stores intro lost its last sentence
            // to a two-line ellipsis at 320dp), and the plan
            // already stacks whenever it would need more than
            // two lines in the title column, so side by side
            // it still renders within two lines whole.
            Text(
                text = subtitle,
                style = subtitleStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * The header's gold text action. [maxWidth] caps the button so
 * the title keeps its share; the label is weighted inside the
 * button so the chevron keeps its 18dp and the label wraps
 * into what remains, three lines before ellipsis like the
 * Verse buttons. The 48dp height floor is explicit, like
 * [VerseSecondaryButton]: the TextButton container alone
 * measures 40dp on one line, so without it the layout
 * height — and the ripple bounds — would sit below the
 * 48dp touch target the DESIGN.md floor requires, held up
 * only by the minimum-interactive reserve around it.
 */
@Composable
private fun SectionHeaderAction(
    text: String,
    color: Color,
    onClick: () -> Unit,
    maxWidth: Dp,
) {
    TextButton(
        colors = ButtonDefaults.textButtonColors(contentColor = color),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = VerseSpacing.sm),
        modifier = Modifier.widthIn(max = maxWidth).heightIn(min = 48.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** How [SectionHeader] lays out: stacked, or side by side under a cap. */
private class SectionHeaderPlan(
    val stacked: Boolean,
    val buttonMaxWidth: Dp,
)

/**
 * Measures the real title, subtitle and label and picks the
 * shape where all stay intact: side by side with the action
 * at natural width when the title column still fits, side
 * by side with the action capped at 45% of the row when the
 * capped split keeps all three whole, stacked otherwise.
 * The subtitle shares the title column, so it is measured
 * against the same column width: needing more than two
 * lines there is a reason to stack, where it renders
 * unbounded at full width and never truncates. An absent
 * subtitle adds no constraint, so headers without one plan
 * exactly as before. The cap is 45% so
 * the title keeps at least 55% of the row. An unbounded row
 * (no call site has one) keeps the old uncapped shape.
 */
private fun sectionHeaderPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    title: String,
    titleStyle: TextStyle,
    subtitle: String?,
    subtitleStyle: TextStyle,
    actionText: String?,
    actionStyle: TextStyle,
    rowWidth: Dp,
): SectionHeaderPlan {
    if (actionText == null || !rowWidth.isFinite) {
        return SectionHeaderPlan(stacked = false, buttonMaxWidth = Dp.Infinity)
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    // Button chrome around the label: horizontal padding on
    // both sides plus the 18dp chevron.
    val chromePx = with(density) { (VerseSpacing.sm * 2 + 18.dp).roundToPx() }
    val capPx = (rowPx * 0.45f).roundToInt()
    val labelPx = measurer.measure(
        text = AnnotatedString(actionText),
        style = actionStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val buttonPx = labelPx + chromePx
    fun fits(text: String, style: TextStyle, widthPx: Int): Boolean {
        return sectionTextFits(measurer, density, layoutDirection, text, style, widthPx, 2)
    }

    // The subtitle renders under the title inside the same
    // column; more than two lines there stacks the header,
    // where the subtitle wraps unbounded at full width.
    // Absent, it constrains nothing.
    fun subtitleFits(widthPx: Int): Boolean {
        return subtitle == null || fits(subtitle, subtitleStyle, widthPx)
    }
    if (buttonPx <= capPx) {
        val columnPx = rowPx - buttonPx
        val columnFits = fits(title, titleStyle, columnPx) && subtitleFits(columnPx)
        return SectionHeaderPlan(stacked = !columnFits, buttonMaxWidth = Dp.Infinity)
    }
    val splitFits = fits(actionText, actionStyle, capPx - chromePx) &&
        fits(title, titleStyle, rowPx - capPx) &&
        subtitleFits(rowPx - capPx)
    return if (splitFits) {
        SectionHeaderPlan(
            stacked = false,
            buttonMaxWidth = with(density) { capPx.toDp() },
        )
    } else {
        SectionHeaderPlan(stacked = true, buttonMaxWidth = Dp.Infinity)
    }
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
private fun sectionTextFits(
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
    return text.split(SECTION_SEGMENT_REGEX).all { segment ->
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
private val SECTION_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

/**
 * Premium cover card: 2:3 cover with [VerseRadius.cover] corners,
 * the title below (2 lines max) and exactly ONE metadata line under
 * the title — star + [rating], then [badge] (the work type), then
 * [subtitle] (e.g. year) — matching VerseLibraryCard's pattern. No
 * overlay pills on the artwork: covers supply the color, chrome
 * stays off them, and gold appears only on the rating star.
 *
 * [coverData] accepts a cover URL string or a library cover object;
 * it is rendered through ItemCover so placeholders and error art stay
 * consistent app-wide. [width] sizes the card inside horizontal rows;
 * pass null to fill a grid cell. [rating] takes the app-wide format
 * from [formatVerseRating] ("8.5" beside a star).
 */
@Composable
fun CoverCard(
    coverData: Any?,
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    badge: String? = null,
    rating: String? = null,
    subtitle: String? = null,
    width: Dp? = VerseCover.rowWidth,
) {
    val cardDescription = listOfNotNull(title, rating, badge, subtitle)
        .joinToString(", ")
    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .clip(RoundedCornerShape(VerseRadius.cover))
            // A null onClick renders a plain, non-interactive card (e.g.
            // the current work inside its own franchise strip): no
            // ripple, no button role, nothing that pretends to act.
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = cardDescription
                        }
                        .clickable(onClick = onClick)
                } else {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = cardDescription
                    }
                },
            ),
    ) {
        // No cover content description: the merged card semantics
        // already name the card (title + rating) for TalkBack.
        ItemCover.Book(
            data = coverData,
            shape = RoundedCornerShape(VerseRadius.cover),
            modifier = Modifier.fillMaxWidth(),
            title = title,
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // Reserve two title lines so cards in a row or grid stay
            // aligned whether the title takes one line or two.
            modifier = Modifier
                .padding(top = VerseSpacing.sm)
                .heightIn(min = 40.dp),
        )
        CoverMetadataLine(rating = rating, type = badge, detail = subtitle)
    }
}

/**
 * The one metadata line under a cover title: gold star + rating when
 * known, then the type, then one detail (year/genre). Segments that
 * do not apply are absent; the height is reserved so rows align.
 *
 * The full line is wider than the card it sits on: rating + type +
 * year measures 133dp in English at fontScale 1.0 against the
 * 104dp cover row, so the year was squeezed to a few dp and lost
 * to an ellipsis in every locale. The segments are now measured
 * and the least important one is omitted until every shown
 * segment fits whole: the detail (year) goes first, then the
 * type, keeping the rating. An omitted segment is not lost —
 * the card's TalkBack description already carries rating, type
 * and detail in full. A lone segment wider than the card (a
 * long type word at fontScale 2.0) wraps unbounded instead of
 * ellipsizing, so its glyphs all show and the card grows.
 */
@Composable
private fun CoverMetadataLine(
    rating: String?,
    type: String?,
    detail: String?,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
    ) {
        val style = MaterialTheme.typography.bodySmall
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val plan = remember(
            rating,
            type,
            detail,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
            style,
        ) {
            // Fast path: zero or one short segment always fits a
            // cover card whole, so skip the text measurement that
            // otherwise runs for every card composed while scrolling
            // a grid. Multi-segment lines (the overflow case the
            // plan exists for) still measure exactly as before.
            val segmentCount = listOf(rating, type, detail).count { it != null }
            val longestSegment = listOfNotNull(rating, type, detail).maxOfOrNull { it.length } ?: 0
            if (segmentCount <= 1 && longestSegment <= 14) {
                CoverMetadataPlan(
                    showRating = rating != null,
                    showType = type != null,
                    showDetail = detail != null,
                    wrapType = false,
                    wrapDetail = false,
                )
            } else {
                coverMetadataPlan(
                    measurer = measurer,
                    density = density,
                    layoutDirection = layoutDirection,
                    style = style,
                    rating = rating,
                    type = type,
                    detail = detail,
                    rowWidth = maxWidth,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
            modifier = Modifier
                // Minimum height keeps rows aligned; the line may grow
                // at large font scales instead of clipping.
                .heightIn(min = 18.dp),
        ) {
            if (rating != null && plan.showRating) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = verseGoldTextColor(),
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = rating,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (type != null && plan.showType) {
                if (rating != null && plan.showRating) CoverMetadataSeparator()
                Text(
                    text = type,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (plan.wrapType) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (plan.wrapType) Modifier.weight(1f) else Modifier,
                )
            }
            if (detail != null && plan.showDetail) {
                if (plan.showRating || plan.showType) CoverMetadataSeparator()
                Text(
                    text = detail,
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (plan.wrapDetail) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (plan.wrapDetail) Modifier.weight(1f) else Modifier,
                )
            }
        }
    }
}

/** Which metadata segments [CoverMetadataLine] shows, and how. */
private class CoverMetadataPlan(
    val showRating: Boolean,
    val showType: Boolean,
    val showDetail: Boolean,
    val wrapType: Boolean,
    val wrapDetail: Boolean,
)

/**
 * Measures the metadata segments in px and omits the least
 * important (detail, then type) until the shown segments fit
 * the row whole. A single remaining segment wider than the
 * row wraps instead of omitting the line's last content.
 * An unbounded row (no call site has one) shows everything.
 */
private fun coverMetadataPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    style: TextStyle,
    rating: String?,
    type: String?,
    detail: String?,
    rowWidth: Dp,
): CoverMetadataPlan {
    if (!rowWidth.isFinite) {
        return CoverMetadataPlan(
            showRating = rating != null,
            showType = type != null,
            showDetail = detail != null,
            wrapType = false,
            wrapDetail = false,
        )
    }
    fun textWidthPx(text: String): Int {
        return measurer.measure(
            text = AnnotatedString(text),
            style = style,
            softWrap = false,
            layoutDirection = layoutDirection,
            density = density,
        ).size.width
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    val gapPx = with(density) { VerseSpacing.xs.roundToPx() }
    val starPx = with(density) { 14.dp.roundToPx() }
    val separatorPx = textWidthPx("·")
    val ratingPx = rating?.let { textWidthPx(it) }
    val typePx = type?.let { textWidthPx(it) }
    val detailPx = detail?.let { textWidthPx(it) }

    fun totalPx(showRating: Boolean, showType: Boolean, showDetail: Boolean): Int {
        var items = 0
        var width = 0
        if (showRating && ratingPx != null) {
            width += starPx + ratingPx
            items += 2
        }
        if (showType && typePx != null) {
            if (items > 0) {
                width += separatorPx
                items += 1
            }
            width += typePx
            items += 1
        }
        if (showDetail && detailPx != null) {
            if (items > 0) {
                width += separatorPx
                items += 1
            }
            width += detailPx
            items += 1
        }
        if (items > 1) width += gapPx * (items - 1)
        return width
    }

    var showRating = rating != null
    var showType = type != null
    var showDetail = detail != null
    while (totalPx(showRating, showType, showDetail) > rowPx) {
        when {
            showDetail && (showRating || showType) -> showDetail = false
            showType && showRating -> showType = false
            else -> break
        }
    }
    val shownCount = listOf(showRating, showType, showDetail).count { it }
    val overflows = totalPx(showRating, showType, showDetail) > rowPx
    return CoverMetadataPlan(
        showRating = showRating,
        showType = showType,
        showDetail = showDetail,
        wrapType = overflows && shownCount == 1 && showType,
        wrapDetail = overflows && shownCount == 1 && showDetail,
    )
}

@Composable
private fun CoverMetadataSeparator() {
    Text(
        text = "·",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/**
 * Loading placeholder that mirrors a cover row: a section-title bar
 * plus [itemCount] shimmering covers with title lines. Items scroll
 * in a LazyRow so the placeholder never overflows narrow screens.
 *
 * TalkBack hears one polite "Loading…" status for the whole row:
 * the shimmer cells merge into a single live-region node instead
 * of passing in silence (or chattering cell by cell). Screens
 * stacking several skeletons pass [announce] false on all but
 * the first, so one loading state announces once instead of
 * stacking duplicate "Loading…" statuses; the merged semantics
 * stay intact either way.
 */
@Composable
fun SkeletonRow(
    modifier: Modifier = Modifier,
    itemCount: Int = 3,
    itemWidth: Dp = VerseCover.rowWidth,
    showTitle: Boolean = true,
    announce: Boolean = true,
) {
    val loadingDescription = stringResource(MR.strings.loading)
    // One shared shimmer transition for the whole skeleton row.
    VerseShimmerProvider {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    if (announce) {
                        contentDescription = loadingDescription
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        ) {
            if (showTitle) {
                Box(
                    modifier = Modifier
                        .padding(
                            start = VerseSpacing.screen,
                            top = VerseSpacing.sectionGap,
                            bottom = VerseSpacing.md,
                        )
                        .width(140.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .verseShimmer(),
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                userScrollEnabled = false,
            ) {
                items(itemCount) {
                    Column(modifier = Modifier.width(itemWidth)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(VerseCover.ASPECT_RATIO)
                                .clip(RoundedCornerShape(VerseRadius.cover))
                                .verseShimmer(),
                        )
                        Box(
                            modifier = Modifier
                                .padding(top = VerseSpacing.sm)
                                .fillMaxWidth(0.8f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .verseShimmer(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The one app-wide rating format: an AniList 0–100 score rendered as
 * "8.5" (always shown beside a star). Null in, null out.
 */
fun formatVerseRating(score: Int?): String? {
    return score?.let { String.format(Locale.US, "%.1f", it / 10f) }
}

/**
 * Empty state: one plain sentence and one obvious action button.
 * Pass [title] only when a short headline genuinely helps.
 * [actionIcon] rides on the action button when the action has a
 * plain icon of its own (Tune for "Change content setting", say)
 * so label and icon never tell different stories.
 */
@Composable
fun EmptyState(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector = Icons.Outlined.Explore,
    actionIcon: ImageVector? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = verseGoldTextColor(),
            modifier = Modifier.size(64.dp),
        )
        if (title != null) {
            Spacer(modifier = Modifier.height(VerseSpacing.lg))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.xl))
        VersePrimaryButton(
            text = actionLabel,
            onClick = onAction,
            icon = actionIcon,
        )
    }
}

/**
 * Error state: one plain sentence and a Retry button. [retryLabel]
 * defaults to the shared "Retry" string.
 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    retryLabel: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(64.dp),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.lg))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            // Errors replace content in place; announce the message
            // instead of leaving TalkBack on a vanished screen.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(modifier = Modifier.height(VerseSpacing.xl))
        VersePrimaryButton(
            text = retryLabel ?: stringResource(MR.strings.action_retry),
            onClick = onRetry,
        )
    }
}

/**
 * The one primary action of a screen (DESIGN.md §4): gold pill,
 * 52dp tall, on-gold label. Exactly one per screen; place it in the
 * thumb zone (bottom half). [icon] is optional and always paired
 * with the text label.
 */
@Composable
fun VersePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(VerseRadius.pill),
        // Gold on the light canvas needs a visible edge; on navy
        // the fill already separates itself, so no border there.
        border = BorderStroke(1.dp, versePrimaryButtonBorderColor()),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier.heightIn(min = 52.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(VerseSpacing.sm))
        }
        // No line cap: a button label is real content and
        // must never lose glyphs to an ellipsis. Ported over
        // all shipped labels in 67 locales, several need
        // four lines at 320dp/fontScale 2.0 and the widest
        // (Download all sources, Malayalam) needs six inside
        // a store card, so any fixed cap truncates somewhere.
        // Every call site sits in a lazy item or a plain
        // column, so the button grows instead; the heightIn
        // floor grows only where wrapping engages.
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = Int.MAX_VALUE,
            textAlign = TextAlign.Center,
        )
    }
}

/** Deep-gold edge in the light theme, transparent on navy. */
@Composable
private fun versePrimaryButtonBorderColor(): Color {
    return if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
        Color.Transparent
    } else {
        verseGoldTextColor()
    }
}

/**
 * Secondary action (DESIGN.md §4): Navy Raised pill, white label.
 * Sits beside the primary; never competes with it.
 */
@Composable
fun VerseSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(VerseRadius.pill),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(VerseSpacing.sm))
        }
        // No line cap: a button label is real content and
        // must never lose glyphs to an ellipsis. Ported over
        // all shipped labels in 67 locales, several need
        // four lines at 320dp/fontScale 2.0 and the widest
        // (Download all sources, Malayalam) needs six inside
        // a store card, so any fixed cap truncates somewhere.
        // Every call site sits in a lazy item or a plain
        // column, so the button grows instead; the heightIn
        // floor grows only where wrapping engages.
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = Int.MAX_VALUE,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Filter chip (DESIGN.md §4): pill, Navy Raised fill, 13/600 label;
 * selected = gold fill with on-gold text. 48dp minimum touch
 * target. One chip system app-wide — never style FilterChip ad hoc.
 *
 * The label wraps to two lines instead of ellipsizing on one:
 * ported over every shipped chip label in 67 locales (control,
 * genre, type, and language labels) at 320dp and fontScale 2.0,
 * the widest bounded labels outgrow a one-line chip inside the
 * row cap and lost glyphs to the ellipsis, while every one of
 * them fits two lines with all glyphs visible — measured with
 * the chip's real chrome (content padding and arrangement
 * spacing, plus a selected checkmark's icon and spacing as a
 * defensive bound) inside the available width. The ellipsis
 * stays only as a last resort past two lines, which no shipped
 * bounded label reaches; unbounded content (popular-search work
 * titles, raw source genre names) still truncates there, with
 * the full text on its card and in the chip's accessibility
 * label. The Material chip container is a minimum height, not
 * a fixed one, so a two-line chip grows — to at most 72dp at
 * fontScale 2.0 — and every call site sits in a lazy row, a
 * flow row, or a scrolling sheet column that grows with it;
 * the 48dp touch-target floor below is unchanged.
 */
@Composable
fun VerseFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        shape = RoundedCornerShape(VerseRadius.pill),
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    )
}
