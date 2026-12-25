package eu.kanade.tachiyomi.ui.library.unified

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.presentation.core.i18n.stringResource

/**
 * One plain line naming how many titles the content tier hides
 * on this screen, with the way to change it. Shared by Library,
 * History and Updates so the tier speaks with one voice.
 * Neutral surface: the notice informs, the screen's own actions
 * keep the gold.
 *
 * Renders nothing when [hiddenCount] is zero — a "0 titles
 * hidden" line is noise — and nothing before the extension
 * managers are ready: pre-init the source-warning arm of
 * the explicit-hentai rule is still unknown, so the count
 * can only grow once warnings land; the notice waits for
 * the settled number instead of printing an undercount.
 * Titles themselves are never hidden pre-init on unknown
 * warnings — only proven-explicit ones leave the list.
 *
 * Stacked (count line, then a full-width button below) whenever
 * the notice's row is under 512dp wide or the font scale is
 * above 1.0 — the same threshold Home's HiddenByTierNoteRow
 * uses. Side by side, the unweighted button takes its wrapped
 * width first and starves the weighted count (at 320dp and
 * fontScale 2.0 the button wraps to the full row and the count
 * collapses to nothing; at fontScale 1.0 the old 400dp line
 * still left the count 40–96dp in ten locales, words broken
 * mid-word), so side by side survives only where both stay
 * intact. 512dp is the widest locale pair's price, ported
 * with real Roboto/Noto metrics over all 67 locales: Tamil's
 * button label measures 277dp, so label + button padding
 * (48dp) + row gap (8dp) + a count reserve of 145dp — the
 * widest count word in any locale, above the 140dp
 * readability floor — needs 478dp of row here, and 504dp on
 * Home, whose count line also carries an 18dp icon and its
 * gap; both notes share Home's 512dp line (the sum on the
 * 8dp grid) so the tier speaks with one shape everywhere.
 * The row width here is the width handed to the notice minus
 * this notice's own horizontal padding (screen padding, 16dp
 * a side), so on the standard call sites stacked means a
 * screen under 544dp wide at fontScale 1.0; call sites that
 * add their own horizontal padding (ListDetail adds 16dp a
 * side) stack below a 576dp screen, and the add-titles
 * dialog's narrow text slot always stacks.
 * In a container under 320dp wide (the dialog's text slot,
 * ListDetail on a 320dp screen) the notice's own padding
 * steps down — 8dp a side, then 4dp under 280dp: the
 * container already pads its content, and at fontScale 2.0
 * the German count's longest word needs the reclaimed width
 * to stay unbroken. The count wraps unbounded in both
 * shapes; the button stays the secondary pill and the only
 * clickable.
 */
@Composable
fun VerseTierHiddenNotice(
    hiddenCount: Int,
    onChangeSetting: () -> Unit,
    modifier: Modifier = Modifier,
    extensionsReady: Boolean = true,
) {
    if (hiddenCount <= 0 || !extensionsReady) return
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val horizontalPadding = when {
            maxWidth < 280.dp -> VerseSpacing.xs
            maxWidth < 320.dp -> VerseSpacing.sm
            else -> VerseSpacing.screen
        }
        val rowWidth = maxWidth - horizontalPadding * 2
        val stacked = rowWidth < 512.dp || LocalDensity.current.fontScale > 1f
        Box(
            modifier = Modifier.padding(
                horizontal = horizontalPadding,
                vertical = VerseSpacing.xs,
            ),
        ) {
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                    TierHiddenCountText(
                        hiddenCount = hiddenCount,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_discover_change_content_setting),
                        onClick = onChangeSetting,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    TierHiddenCountText(
                        hiddenCount = hiddenCount,
                        modifier = Modifier.weight(1f),
                    )
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_discover_change_content_setting),
                        onClick = onChangeSetting,
                    )
                }
            }
        }
    }
}

/** The notice's count line; wraps unbounded in both shapes. */
@Composable
private fun TierHiddenCountText(hiddenCount: Int, modifier: Modifier = Modifier) {
    Text(
        text = if (hiddenCount == 1) {
            stringResource(MR.strings.verse_library_tier_hidden_one)
        } else {
            stringResource(MR.strings.verse_library_tier_hidden_count, hiddenCount)
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
