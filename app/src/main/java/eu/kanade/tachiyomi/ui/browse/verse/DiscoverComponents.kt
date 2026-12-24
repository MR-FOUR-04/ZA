package eu.kanade.tachiyomi.ui.browse.verse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.loading
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/*
 * Discover-only building blocks. Section headers, cover cards, rows,
 * and full empty/error states come from the shared Verse components
 * (eu.kanade.presentation.theme.components); what stays here is the
 * grid-shaped skeleton and the compact one-line rows Discover uses
 * inside a section, where a full error state would shout.
 */

/**
 * Shimmering cover grid placeholder, covers at 2:3. Three rows at
 * the same adaptive ~110dp column width as the real grids, so
 * content does not jump when it arrives.
 *
 * TalkBack hears one polite "Loading…" status for the whole
 * grid: the shimmer cells merge into a single live-region node
 * instead of passing in silence. Screens stacking several
 * skeletons pass [announce] false on all but the first, so one
 * loading state announces once; the merged semantics stay
 * intact either way.
 */
@Composable
internal fun SkeletonGrid(
    modifier: Modifier = Modifier,
    announce: Boolean = true,
) {
    val loadingDescription = stringResource(MR.strings.loading)
    VerseShimmerProvider {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen)
                .semantics(mergeDescendants = true) {
                    if (announce) {
                        contentDescription = loadingDescription
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        ) {
            val columns = maxOf(3, (maxWidth / 110.dp).toInt())
            Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg)) {
                repeat(3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                    ) {
                        repeat(columns) {
                            SkeletonCoverCell(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/**
 * One shimmering cover cell; also fills blank paging cells.
 * Carries no semantics of its own: loading status is announced
 * once by the containing grid or append row, never per cell,
 * so the cell never becomes an empty TalkBack stop inside a
 * grid of real covers.
 */
@Composable
internal fun SkeletonCoverCell(
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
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
                .fillMaxWidth(0.85f)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .verseShimmer(),
        )
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .fillMaxWidth(0.55f)
                .height(12.dp)
                .clip(RoundedCornerShape(4.dp))
                .verseShimmer(),
        )
    }
}

/**
 * One-line section failure: a plain sentence and a Retry action,
 * sized for a source row instead of a whole screen. The retry is
 * neutral by default — per-section retries never multiply gold;
 * [goldRetry] is only for a screen state whose single recovery
 * action this row is.
 */
@Composable
internal fun CompactErrorRow(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    goldRetry: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(
                start = VerseSpacing.md,
                end = VerseSpacing.sm,
                top = VerseSpacing.sm,
                bottom = VerseSpacing.sm,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(VerseSpacing.sm))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (goldRetry) {
                        verseGoldTextColor()
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ),
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.action_retry))
            }
        }
    }
}

/**
 * One-line "nothing for this genre here yet" row with the way into
 * the full catalogue, so a genre tap explains itself per source.
 * [actionIcon] rides on the action when it has a plain icon of
 * its own (Tune for "Change content setting", say), matching
 * the same action's treatment app-wide.
 */
@Composable
internal fun CompactEmptyRow(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionIcon: ImageVector? = null,
) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(
                start = VerseSpacing.md,
                end = VerseSpacing.sm,
                top = VerseSpacing.sm,
                bottom = VerseSpacing.sm,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (actionIcon != null) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(VerseSpacing.xs))
                }
                Text(text = actionLabel)
            }
        }
    }
}
