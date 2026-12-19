package eu.kanade.tachiyomi.ui.sources

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import coil3.compose.AsyncImage
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.more.settings.screen.browse.CuratedStoreCount
import eu.kanade.presentation.more.settings.screen.browse.DownloadAllManager
import eu.kanade.presentation.more.settings.screen.browse.DownloadAllProgress
import eu.kanade.presentation.more.settings.screen.browse.DownloadSummary
import eu.kanade.presentation.more.settings.screen.browse.EnableFailure
import eu.kanade.presentation.more.settings.screen.browse.StoreExtensionItem
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import mihon.domain.communitystore.model.CommunityStore
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.communityStores_arabicVerified
import tachiyomi.i18n.communityStores_descAmrkmn
import tachiyomi.i18n.communityStores_descBilalmesk
import tachiyomi.i18n.communityStores_descGeneric
import tachiyomi.i18n.communityStores_descKavita
import tachiyomi.i18n.communityStores_descKeiyoushi
import tachiyomi.i18n.communityStores_descMhrepo
import tachiyomi.i18n.communityStores_descNyora
import tachiyomi.i18n.communityStores_descProjectNox
import tachiyomi.i18n.communityStores_descSalmanbappi
import tachiyomi.i18n.communityStores_descSecozzi
import tachiyomi.i18n.communityStores_descYuzonoAnime
import tachiyomi.i18n.communityStores_fingerprint
import tachiyomi.i18n.communityStores_languages
import tachiyomi.i18n.communityStores_openMangaRepos
import tachiyomi.i18n.communityStores_origin
import tachiyomi.i18n.communityStores_selfHostedNote
import tachiyomi.i18n.communityStores_thirdPartyWarning
import tachiyomi.i18n.communityStores_upgradeNote
import tachiyomi.i18n.verse_details
import tachiyomi.i18n.verse_download_all_sources
import tachiyomi.i18n.verse_download_all_subtitle
import tachiyomi.i18n.verse_download_all_subtitle_count
import tachiyomi.i18n.verse_download_done
import tachiyomi.i18n.verse_download_done_failures
import tachiyomi.i18n.verse_download_done_skipped
import tachiyomi.i18n.verse_download_done_skipped_failures
import tachiyomi.i18n.verse_download_nothing_new
import tachiyomi.i18n.verse_download_progress
import tachiyomi.i18n.verse_download_run_error
import tachiyomi.i18n.verse_download_stopped
import tachiyomi.i18n.verse_download_stopped_skipped
import tachiyomi.i18n.verse_downloading_sources
import tachiyomi.i18n.verse_hide_details
import tachiyomi.i18n.verse_source_hidden_by_tier
import tachiyomi.i18n.verse_source_install
import tachiyomi.i18n.verse_source_installed
import tachiyomi.i18n.verse_source_installing
import tachiyomi.i18n.verse_source_queued
import tachiyomi.i18n.verse_sources_adding_stores
import tachiyomi.i18n.verse_sources_all_installed
import tachiyomi.i18n.verse_sources_all_off
import tachiyomi.i18n.verse_sources_choose_extensions
import tachiyomi.i18n.verse_sources_clear_search
import tachiyomi.i18n.verse_sources_hero_title
import tachiyomi.i18n.verse_sources_installed_count
import tachiyomi.i18n.verse_sources_manage_extensions
import tachiyomi.i18n.verse_sources_preparing
import tachiyomi.i18n.verse_sources_setup_needed
import tachiyomi.i18n.verse_store_backup_copy
import tachiyomi.i18n.verse_store_change_content_setting
import tachiyomi.i18n.verse_store_error_detail
import tachiyomi.i18n.verse_store_error_plain
import tachiyomi.i18n.verse_store_install_failed
import tachiyomi.i18n.verse_store_load_failed
import tachiyomi.i18n.verse_store_loading
import tachiyomi.i18n.verse_store_no_extension_match
import tachiyomi.i18n.verse_store_search_hint
import tachiyomi.i18n.verse_store_self_hosted_hint
import tachiyomi.i18n.verse_store_set_up
import tachiyomi.i18n.verse_store_short_amrkmn
import tachiyomi.i18n.verse_store_short_bilalmesk
import tachiyomi.i18n.verse_store_short_generic
import tachiyomi.i18n.verse_store_short_kavita
import tachiyomi.i18n.verse_store_short_keiyoushi
import tachiyomi.i18n.verse_store_short_mhrepo
import tachiyomi.i18n.verse_store_short_nyora
import tachiyomi.i18n.verse_store_short_project_nox
import tachiyomi.i18n.verse_store_short_salmanbappi
import tachiyomi.i18n.verse_store_short_secozzi
import tachiyomi.i18n.verse_store_short_yuzono
import tachiyomi.i18n.verse_store_tier_empty
import tachiyomi.i18n.verse_tier_mixed
import tachiyomi.i18n.verse_tier_safe
import tachiyomi.i18n.verse_tier_some_18plus
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import java.net.URI
import kotlin.math.roundToInt

/**
 * Beginner-first sources UI: a hero with one gold "Download all
 * sources" button and the exact source count, compact store cards
 * with one visible action each (everything else waits behind a tap
 * on the card), and a precise bottom progress bar with Cancel.
 * Technical details live behind a collapsed "Details" row, never
 * on the surface. Status is shown with neutral pills; gold belongs
 * to the primary action alone.
 */

private const val EXTENSIONS_SEARCH_THRESHOLD = 5

@Composable
fun DownloadAllCard(
    isDownloading: Boolean,
    summary: DownloadSummary?,
    allInstalled: Boolean,
    sourcesLoaded: Boolean,
    extensionsReady: Boolean,
    hasExtensionSources: Boolean,
    hasEnabledExtensionSources: Boolean,
    hasInstalledExtensionSources: Boolean,
    hiddenByTierCount: Int,
    tierBlocked: Boolean,
    tierEmptyPresent: Boolean,
    planCount: Int?,
    planStoreCount: Int,
    planComplete: Boolean,
    onDownloadAll: () -> Unit,
    onOpenTierSettings: () -> Unit,
    onOpenExtensions: () -> Unit,
    onDismissSummary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Every diagnosis keys on extension sources, never on "any
    // source": the built-in local sources are always present and
    // browsable, so they must not mask a user with no usable
    // extension source. "Setup needed" is claimed only when the
    // content setting is known to be the cause: installed
    // sources it hides, a download plan it empties, or a store
    // whose whole catalog it blocks (such stores count as
    // installed, so allInstalled alone must not turn that into
    // "sources turned off"). All stores installed, nothing
    // hidden, no extension source even enabled means the
    // sources are turned off — a different problem with a
    // different fix, never blamed on the content setting.
    // Enabled sources whose warnings have not landed yet are
    // neither: the diagnosis waits instead of guessing. The wait
    // is bounded by the extension managers' first load, exactly
    // as in Discover: once they are ready their warnings are
    // authoritative, so a warning that never lands cannot keep
    // the hero pending (and generic) forever. Both diagnoses
    // also wait for the sources list to load, so the hero never
    // flashes one while "no sources" means "not loaded yet".
    val diagnosisPending = hasEnabledExtensionSources &&
        !hasExtensionSources &&
        hiddenByTierCount == 0 &&
        !extensionsReady
    // "Turned off" needs only what it names: extension sources
    // are installed, none is enabled, and the content setting
    // hides none of them. Curated-set completeness is irrelevant
    // — with only some recommended stores installed, the fix is
    // still to turn the installed sources back on, and any
    // remaining download plan stays as the secondary action. A
    // coexisting tier-empty store does not suppress this: when
    // installed sources are waiting to be turned back on, that
    // is the actionable diagnosis, and the tier-empty store
    // keeps its own change-setting action on its card.
    // Setup-needed stays for genuinely tier-blocked states —
    // sources the setting hides, or nothing installed for it
    // to unblock.
    val allDisabled = sourcesLoaded &&
        !hasExtensionSources &&
        hasInstalledExtensionSources &&
        !hasEnabledExtensionSources &&
        hiddenByTierCount == 0
    val setupNeeded = sourcesLoaded &&
        !hasExtensionSources &&
        !diagnosisPending &&
        !allDisabled &&
        (hiddenByTierCount > 0 || (tierBlocked && (!allInstalled || tierEmptyPresent)))
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        shape = RoundedCornerShape(VerseRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.large),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            Text(
                text = stringResource(MR.strings.verse_sources_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = when {
                    // A live setup problem outranks a stale run
                    // summary: "done" must never sit over sources
                    // the setting now hides or the user turned off.
                    setupNeeded -> stringResource(MR.strings.verse_sources_setup_needed)

                    allDisabled -> stringResource(MR.strings.verse_sources_all_off)

                    // Skipped-by-setting targets are named as such:
                    // a mid-run tier lowering is the user's own
                    // choice, never reported as a failure.
                    summary != null &&
                        summary.stopped &&
                        summary.skippedByContentSetting > 0 -> stringResource(
                        MR.strings.verse_download_stopped_skipped,
                        summary.installed,
                        summary.skippedByContentSetting,
                    )

                    summary != null && summary.stopped -> stringResource(
                        MR.strings.verse_download_stopped,
                        summary.installed,
                    )

                    // The run itself failed before any install
                    // was attempted: a run error, never a
                    // failed-package count.
                    summary != null && summary.runError -> stringResource(
                        MR.strings.verse_download_run_error,
                        summary.installed,
                    )

                    summary != null &&
                        summary.failed > 0 &&
                        summary.skippedByContentSetting > 0 -> stringResource(
                        MR.strings.verse_download_done_skipped_failures,
                        summary.installed,
                        summary.skippedByContentSetting,
                        summary.failed,
                    )

                    summary != null && summary.skippedByContentSetting > 0 -> stringResource(
                        MR.strings.verse_download_done_skipped,
                        summary.installed,
                        summary.skippedByContentSetting,
                    )

                    summary != null && summary.failed > 0 -> stringResource(
                        MR.strings.verse_download_done_failures,
                        summary.installed,
                        summary.failed,
                    )

                    summary != null && summary.installed > 0 -> stringResource(
                        MR.strings.verse_download_done,
                        summary.installed,
                    )

                    // A run whose plan legitimately had nothing
                    // to install is not a connection problem.
                    summary != null -> stringResource(MR.strings.verse_download_nothing_new)

                    // Never claim "all installed" before the sources
                    // list itself has loaded (or while it failed),
                    // and never while no extension source can
                    // actually browse: stores counting as installed
                    // is not the same as sources working.
                    allInstalled && sourcesLoaded && hasExtensionSources -> stringResource(
                        MR.strings.verse_sources_all_installed,
                    )

                    planCount != null && planComplete && planCount > 0 -> stringResource(
                        MR.strings.verse_download_all_subtitle_count,
                        planCount,
                        planStoreCount,
                    )

                    else -> stringResource(MR.strings.verse_download_all_subtitle)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // A live diagnosis outranks the run summary above,
            // but it must not erase it: a finished run that
            // skipped targets because the setting dropped
            // mid-run keeps its accounting visible under the
            // diagnosis — under "sources turned off" exactly as
            // under setup-needed — so both facts stay on screen.
            if ((setupNeeded || allDisabled) &&
                summary != null &&
                summary.skippedByContentSetting > 0
            ) {
                Text(
                    text = when {
                        summary.stopped -> stringResource(
                            MR.strings.verse_download_stopped_skipped,
                            summary.installed,
                            summary.skippedByContentSetting,
                        )

                        summary.failed > 0 -> stringResource(
                            MR.strings.verse_download_done_skipped_failures,
                            summary.installed,
                            summary.skippedByContentSetting,
                            summary.failed,
                        )

                        else -> stringResource(
                            MR.strings.verse_download_done_skipped,
                            summary.installed,
                            summary.skippedByContentSetting,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                isDownloading -> StatusPill(
                    text = stringResource(MR.strings.verse_downloading_sources),
                    showSpinner = true,
                    modifier = Modifier.tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                )

                // Setup and turned-off states outrank the summary
                // pill: lowering the tier or disabling sources after
                // a run must surface the fix, not a stale "done".
                setupNeeded -> VersePrimaryButton(
                    text = stringResource(MR.strings.verse_store_change_content_setting),
                    onClick = onOpenTierSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                )

                allDisabled -> Column(
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    VersePrimaryButton(
                        text = stringResource(MR.strings.verse_sources_manage_extensions),
                        onClick = onOpenExtensions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                    )
                    // A download path stays unless the plan is known
                    // to be empty: new recommended sources may be
                    // waiting even while the current ones are off.
                    if (planCount != 0) {
                        VerseSecondaryButton(
                            text = stringResource(MR.strings.verse_download_all_sources),
                            onClick = onDownloadAll,
                            icon = Icons.Filled.Download,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                summary != null &&
                    summary.installed > 0 &&
                    summary.failed == 0 &&
                    !summary.stopped &&
                    !summary.runError -> StatusPill(
                    text = stringResource(MR.strings.verse_source_installed),
                    showCheck = true,
                    modifier = Modifier.tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                )

                allInstalled && hasExtensionSources && sourcesLoaded && summary == null -> StatusPill(
                    text = stringResource(MR.strings.verse_source_installed),
                    showCheck = true,
                    modifier = Modifier.tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                )

                else -> VersePrimaryButton(
                    text = stringResource(MR.strings.verse_download_all_sources),
                    onClick = onDownloadAll,
                    icon = Icons.Filled.Download,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tourTarget(VerseTourController.TARGET_DOWNLOAD_ALL),
                )
            }
            if (summary != null && !isDownloading) {
                // Dismissing a summary is not the hero's primary
                // action, so it stays neutral beside it.
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onDismissSummary,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            }
        }
    }
}

@Composable
fun DownloadProgressBar(
    progress: DownloadAllProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        // The bar lives in a Scaffold bottomBar pinned to the
        // physical bottom, so its content insets itself for the
        // navigation bar: without it Cancel's label sits under
        // the system nav bar on 3-button devices.
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(
                    horizontal = MaterialTheme.padding.medium,
                    vertical = MaterialTheme.padding.small,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
        ) {
            // The progress text was measured at its wrapped
            // width before Cancel, starving it (down to 4dp at
            // 320dp/fontScale 2.0, its label clipped away) and
            // squeezing the name to nothing. The split is now
            // measured from the real labels like the store
            // rows: Cancel keeps a full 58x48dp touch target
            // and the name column at least 140dp, side by side
            // only where the progress text fits two lines with
            // no word broken in what remains; everywhere else
            // the name and progress text take the full width
            // and Cancel sits below them. TalkBack order
            // (name, progress, Cancel) is the composition order
            // in both shapes. The "Preparing..." fallback shown
            // before anything is counted is informative text,
            // not a content name, so it goes through the same
            // measured plan and wraps whole instead of being
            // ellipsized into the 140dp name floor.
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isFallbackName = progress.currentName == null
                val nameText = progress.currentName
                    ?: stringResource(MR.strings.verse_sources_preparing)
                val progressText = if (progress.total > 0) {
                    when (progress.phase) {
                        DownloadAllProgress.Phase.ENABLING -> stringResource(
                            MR.strings.verse_sources_adding_stores,
                            progress.done,
                            progress.total,
                        )

                        DownloadAllProgress.Phase.INSTALLING -> stringResource(
                            MR.strings.verse_download_progress,
                            progress.done,
                            progress.total,
                            progress.percent,
                        )
                    }
                } else {
                    null
                }
                val cancelText = stringResource(MR.strings.action_cancel)
                val nameStyle = MaterialTheme.typography.bodyMedium
                val progressStyle = nameStyle.copy(fontWeight = FontWeight.SemiBold)
                val cancelStyle = MaterialTheme.typography.labelLarge
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val measurer = rememberTextMeasurer()
                val plan = remember(
                    progressText,
                    progressStyle,
                    cancelText,
                    cancelStyle,
                    nameText,
                    isFallbackName,
                    nameStyle,
                    maxWidth,
                    measurer,
                    density.density,
                    density.fontScale,
                    layoutDirection,
                ) {
                    downloadProgressPlan(
                        measurer = measurer,
                        density = density,
                        layoutDirection = layoutDirection,
                        progressText = progressText,
                        progressStyle = progressStyle,
                        cancelText = cancelText,
                        cancelStyle = cancelStyle,
                        fallbackNameText = nameText.takeIf { isFallbackName },
                        nameStyle = nameStyle,
                        rowWidth = maxWidth,
                    )
                }
                val nameLabel = @Composable { modifier: Modifier ->
                    if (isFallbackName) {
                        // Informative status text: wraps whole in
                        // whichever shape the plan picked, never
                        // ellipsized. Real content names keep the
                        // one-line ellipsis below.
                        Text(
                            text = nameText,
                            style = nameStyle,
                            modifier = modifier,
                        )
                    } else {
                        Text(
                            text = nameText,
                            style = nameStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = modifier,
                        )
                    }
                }
                val progressLabel = @Composable { modifier: Modifier ->
                    if (progressText != null) {
                        Text(
                            text = progressText,
                            style = progressStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = modifier,
                        )
                    }
                }
                // Cancel is not the primary action of this state;
                // gold stays on the hero's one primary alone.
                val cancelButton = @Composable {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        onClick = onCancel,
                        modifier = Modifier
                            .widthIn(min = 58.dp)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = cancelText)
                    }
                }
                if (plan.stacked) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(
                            MaterialTheme.padding.small,
                        ),
                    ) {
                        nameLabel(Modifier.fillMaxWidth())
                        progressLabel(Modifier.fillMaxWidth())
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            cancelButton()
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            MaterialTheme.padding.small,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        nameLabel(Modifier.weight(1f))
                        progressLabel(
                            Modifier.widthIn(max = plan.progressMaxWidth),
                        )
                        cancelButton()
                    }
                }
            }
            if (progress.total > 0) {
                LinearProgressIndicator(
                    progress = { progress.done.toFloat() / progress.total },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(VerseRadius.pill)),
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(VerseRadius.pill)),
                )
            }
        }
    }
}

/** How the download progress bar lays out: stacked, or side by side under a progress cap. */
private class DownloadProgressPlan(
    val stacked: Boolean,
    val progressMaxWidth: Dp,
)

/**
 * Measures the real progress and Cancel labels and picks the
 * shape where all stay intact, mirroring the store header's
 * plan: Cancel keeps at least 58dp wide (its label on one
 * line plus 24dp of button padding) and the name column at
 * least 140dp, side by side only where the progress text
 * fits two lines with no word broken in the space between
 * them; stacked otherwise, with the name and progress text
 * at full width and Cancel below. Without a progress text
 * (nothing counted yet) side by side only needs the name
 * column beside Cancel. The "Preparing..." fallback
 * ([fallbackNameText], shown while no name is current) is
 * measured too: side by side only where it fits whole —
 * one line beside Cancel with no progress text, two lines
 * in the name column the wrapped progress text leaves —
 * and stacked at full width everywhere else, so the status
 * string never loses glyphs to the name floor. An
 * unbounded row (no call site has one) keeps the
 * side-by-side shape.
 */
private fun downloadProgressPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    progressText: String?,
    progressStyle: TextStyle,
    cancelText: String,
    cancelStyle: TextStyle,
    fallbackNameText: String?,
    nameStyle: TextStyle,
    rowWidth: Dp,
): DownloadProgressPlan {
    if (!rowWidth.isFinite) {
        return DownloadProgressPlan(stacked = false, progressMaxWidth = Dp.Infinity)
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val nameMinPx = with(density) { 140.dp.roundToPx() }
    val cancelLabelPx = measurer.measure(
        text = AnnotatedString(cancelText),
        style = cancelStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val cancelPx = maxOf(
        with(density) { 58.dp.roundToPx() },
        cancelLabelPx + with(density) { 24.dp.roundToPx() },
    )
    if (progressText == null) {
        val nameAvailPx = rowPx - gapPx - cancelPx
        val fallbackFits = fallbackNameText == null ||
            headerTextFits(
                measurer,
                density,
                layoutDirection,
                fallbackNameText,
                nameStyle,
                nameAvailPx,
                1,
            )
        return DownloadProgressPlan(
            stacked = nameAvailPx < nameMinPx || !fallbackFits,
            progressMaxWidth = Dp.Infinity,
        )
    }
    // Name column + both 8dp gaps + Cancel are reserved; the
    // progress text gets what remains.
    val progressAvailPx = rowPx - nameMinPx - 2 * gapPx - cancelPx
    val progressFits = progressAvailPx > 0 &&
        headerTextFits(
            measurer,
            density,
            layoutDirection,
            progressText,
            progressStyle,
            progressAvailPx,
            2,
        )
    // With no current name the fallback takes the name
    // column the wrapped progress text actually leaves
    // (its widest line under the cap), not just the 140dp
    // floor the cap was reserved against.
    val fallbackFits = when {
        fallbackNameText == null -> true

        !progressFits -> false

        else -> {
            val progressWidestPx = measurer.measure(
                text = AnnotatedString(progressText),
                style = progressStyle,
                constraints = Constraints(maxWidth = progressAvailPx),
                layoutDirection = layoutDirection,
                density = density,
            ).size.width
            headerTextFits(
                measurer,
                density,
                layoutDirection,
                fallbackNameText,
                nameStyle,
                rowPx - 2 * gapPx - progressWidestPx - cancelPx,
                2,
            )
        }
    }
    return DownloadProgressPlan(
        stacked = !(progressFits && fallbackFits),
        progressMaxWidth = with(density) { progressAvailPx.coerceAtLeast(0).toDp() },
    )
}

@Composable
fun StoreCard(
    entry: CommunityStore,
    enabled: Boolean,
    installed: Boolean,
    installing: Boolean,
    choosing: Boolean,
    loading: Boolean,
    emptyFetch: Boolean,
    tierEmpty: Boolean,
    fetching: Boolean,
    downloadAllActive: Boolean,
    extensions: List<StoreExtensionItem>,
    curatedCount: CuratedStoreCount?,
    installingExtensionPkgs: Set<String>,
    plannedExtensionPkgs: Set<String>,
    failedExtensionPkgs: Set<String>,
    failure: EnableFailure?,
    onInstall: () -> Unit,
    onStop: () -> Unit,
    onChooseExtensions: () -> Unit,
    onInstallExtension: (String) -> Unit,
    onCancelExtension: (String) -> Unit,
    onRetryStore: () -> Unit,
    onOpenTierSettings: () -> Unit,
    onOpenMangaRepos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    var showDetails by rememberSaveable(entry.id) { mutableStateOf(false) }
    var extensionQuery by rememberSaveable(entry.id) { mutableStateOf("") }
    val isMirror = entry.id == DownloadAllManager.MIRROR_STORE_ID
    val hasHiddenInstalled = extensions.any { it.hiddenByTier }
    val installedCount = extensions.count { it.installed }
    val anyInstalling = installing || extensions.any { it.pkgName in installingExtensionPkgs }
    // A settled failure outranks Queued: failed packages never
    // count toward the queued state.
    val anyQueued = downloadAllActive &&
        !anyInstalling &&
        extensions.any {
            it.pkgName in plannedExtensionPkgs && it.pkgName !in failedExtensionPkgs
        }

    // Only the header row toggles expansion. Taps on extension
    // rows, pills or empty space inside the expanded content must
    // never collapse the card under the user's finger.
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.extraSmall,
            ),
        shape = RoundedCornerShape(VerseRadius.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            // The header pill was measured at full intrinsic
            // width before the weighted name column, starving it
            // (13dp at 320dp/fontScale 1.0 for the Greek backup
            // pill; the store name ellipsized to "…" and the
            // description broke mid-word). The split is now
            // measured like SectionHeader's: the pill is capped
            // at 45% of the space beside avatar and chevron so
            // the name column keeps at least 55%, side by side
            // survives only where the column stays at least
            // 140dp with the pill label whole in three lines
            // and the description whole in two, and everywhere
            // else the pill stacks below the name row with the
            // description at full width. The name leads TalkBack
            // traversal in both shapes (the chevron follows it
            // in the stacked shape, where it keeps the top
            // row's trailing edge); the whole header stays the
            // expand toggle.
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { expanded = !expanded },
            ) {
                val pillText = if (isMirror) {
                    stringResource(MR.strings.verse_store_backup_copy)
                } else {
                    stringResource(entry.contentTier.labelRes())
                }
                val pillStyle = if (isMirror) {
                    MaterialTheme.typography.labelLarge
                } else {
                    MaterialTheme.typography.labelMedium
                }
                val descriptionText = stringResource(entry.shortDescriptionRes())
                val descriptionStyle = MaterialTheme.typography.bodyMedium
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val measurer = rememberTextMeasurer()
                val plan = remember(
                    pillText,
                    pillStyle,
                    descriptionText,
                    descriptionStyle,
                    isMirror,
                    maxWidth,
                    measurer,
                    density.density,
                    density.fontScale,
                    layoutDirection,
                ) {
                    storeHeaderPlan(
                        measurer = measurer,
                        density = density,
                        layoutDirection = layoutDirection,
                        pillText = pillText,
                        pillStyle = pillStyle,
                        pillHorizontalPadding = if (isMirror) 24.dp else 20.dp,
                        descriptionText = descriptionText,
                        descriptionStyle = descriptionStyle,
                        rowWidth = maxWidth,
                    )
                }
                if (plan.stacked) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(
                            MaterialTheme.padding.small,
                        ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(
                                MaterialTheme.padding.small,
                            ),
                        ) {
                            StoreAvatar(name = entry.shortName())
                            StoreNameText(
                                name = entry.shortName(),
                                modifier = Modifier.weight(1f),
                            )
                            StoreExpandIcon(expanded = expanded)
                        }
                        StoreDescriptionText(text = descriptionText)
                        StoreHeaderPill(
                            isMirror = isMirror,
                            tier = entry.contentTier,
                            text = pillText,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            MaterialTheme.padding.small,
                        ),
                    ) {
                        StoreAvatar(name = entry.shortName())
                        Column(modifier = Modifier.weight(1f)) {
                            StoreNameText(name = entry.shortName())
                            StoreDescriptionText(text = descriptionText)
                        }
                        StoreHeaderPill(
                            isMirror = isMirror,
                            tier = entry.contentTier,
                            text = pillText,
                            modifier = Modifier.widthIn(max = plan.pillMaxWidth),
                        )
                        StoreExpandIcon(expanded = expanded)
                    }
                }
            }

            // Partial progress stays visible collapsed and counts
            // the recommended set, never the store's whole catalog:
            // "12 of 800 installed" is honest but reads unfinished
            // to a beginner. Once the set is complete the pill below
            // drops the numbers entirely.
            if (enabled && extensions.isNotEmpty() && !installed) {
                Text(
                    text = if (curatedCount != null && curatedCount.total > 0) {
                        stringResource(
                            MR.strings.verse_sources_installed_count,
                            curatedCount.installed,
                            curatedCount.total,
                        )
                    } else {
                        stringResource(
                            MR.strings.verse_sources_installed_count,
                            installedCount,
                            extensions.size,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (hasHiddenInstalled) {
                Text(
                    text = stringResource(MR.strings.verse_source_hidden_by_tier),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (failure != null && !installed) {
                Text(
                    text = stringResource(failure.plainMessageRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (tierEmpty) {
                Text(
                    text = stringResource(MR.strings.verse_store_tier_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (emptyFetch && !fetching) {
                Text(
                    text = stringResource(MR.strings.verse_store_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // One visible action per card. Recovery actions (Retry,
            // Change content setting) are that action, never hidden.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    // This store's own run is active: status
                    // plus its Stop, so a store install can be
                    // stopped like download-all. Cancel is not
                    // the primary action of this state; gold
                    // stays on the hero's one primary alone.
                    // The pill was measured at full intrinsic
                    // width before Cancel, starving it at narrow
                    // widths and large font scales (Cancel down
                    // to 34dp at 320dp/fontScale 1.0, its label
                    // broken mid-word), so the split is measured
                    // from the real labels like ExtensionRow's:
                    // Cancel keeps a full 58x48dp touch target
                    // and the pill is capped to what remains,
                    // side by side only where its label fits
                    // three lines with no word broken; everywhere
                    // else the pill stacks above Cancel on its
                    // own line. TalkBack order (status, Cancel)
                    // is the composition order in both shapes.
                    installing -> {
                        val installingText = stringResource(
                            MR.strings.verse_source_installing,
                        )
                        val cancelText = stringResource(MR.strings.action_cancel)
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val labelStyle = MaterialTheme.typography.labelLarge
                            val density = LocalDensity.current
                            val layoutDirection = LocalLayoutDirection.current
                            val measurer = rememberTextMeasurer()
                            val (sideBySide, pillMaxWidth) = remember(
                                installingText,
                                cancelText,
                                labelStyle,
                                maxWidth,
                                measurer,
                                density.density,
                                density.fontScale,
                                layoutDirection,
                            ) {
                                if (!maxWidth.isFinite) {
                                    true to Dp.Infinity
                                } else {
                                    fun labelWidth(text: String): Dp = with(density) {
                                        measurer.measure(
                                            text = AnnotatedString(text),
                                            style = labelStyle,
                                            softWrap = false,
                                            layoutDirection = layoutDirection,
                                            density = density,
                                        ).size.width.toDp()
                                    }
                                    // Cancel chrome: TextButton padding
                                    // 24dp, floored at 58dp wide. Pill
                                    // chrome 42dp: 24dp padding, the
                                    // 14dp spinner and its 4dp gap. The
                                    // gap between them is 8dp.
                                    val cancelWidth = maxOf(
                                        58.dp,
                                        labelWidth(cancelText) + 24.dp,
                                    )
                                    val pillTextWidth =
                                        maxWidth - 8.dp - cancelWidth - 42.dp
                                    val fits = pillTextWidth > 0.dp &&
                                        headerTextFits(
                                            measurer = measurer,
                                            density = density,
                                            layoutDirection = layoutDirection,
                                            text = installingText,
                                            style = labelStyle,
                                            maxWidthPx = with(density) {
                                                pillTextWidth.roundToPx()
                                            },
                                            maxLines = 3,
                                        )
                                    fits to (maxWidth - 8.dp - cancelWidth)
                                        .coerceAtLeast(0.dp)
                                }
                            }
                            val installingPill = @Composable { modifier: Modifier ->
                                StatusPill(
                                    text = installingText,
                                    showSpinner = true,
                                    modifier = modifier,
                                )
                            }
                            val cancelButton = @Composable {
                                TextButton(
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor =
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    onClick = onStop,
                                    modifier = Modifier
                                        .widthIn(min = 58.dp)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(text = cancelText)
                                }
                            }
                            if (sideBySide) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(
                                        MaterialTheme.padding.small,
                                        Alignment.End,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    installingPill(
                                        Modifier.widthIn(max = pillMaxWidth),
                                    )
                                    cancelButton()
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(
                                        MaterialTheme.padding.small,
                                    ),
                                ) {
                                    installingPill(Modifier)
                                    cancelButton()
                                }
                            }
                        }
                    }

                    anyInstalling -> StatusPill(
                        text = stringResource(MR.strings.verse_source_installing),
                        showSpinner = true,
                    )

                    anyQueued -> StatusPill(
                        text = stringResource(MR.strings.verse_source_queued),
                    )

                    tierEmpty -> VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_store_change_content_setting),
                        onClick = onOpenTierSettings,
                    )

                    emptyFetch && fetching -> StatusPill(
                        text = stringResource(MR.strings.verse_store_loading),
                        showSpinner = true,
                    )

                    emptyFetch -> VerseSecondaryButton(
                        text = stringResource(MR.strings.action_retry),
                        onClick = onRetryStore,
                    )

                    loading && enabled -> StatusPill(
                        text = stringResource(MR.strings.verse_store_loading),
                        showSpinner = true,
                    )

                    choosing -> StatusPill(
                        text = stringResource(MR.strings.verse_store_loading),
                        showSpinner = true,
                    )

                    installed && hasHiddenInstalled -> VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_store_change_content_setting),
                        onClick = onOpenTierSettings,
                    )

                    // Installed means the recommended set is
                    // complete; a plain "Installed" says that calmly
                    // without a catalog-sized denominator.
                    installed -> StatusPill(
                        text = stringResource(MR.strings.verse_source_installed),
                        showCheck = true,
                    )

                    entry.selfHosted -> VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_store_set_up),
                        onClick = onInstall,
                        enabled = !downloadAllActive,
                    )

                    else -> VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_source_install),
                        onClick = onInstall,
                        enabled = !downloadAllActive,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    if (entry.selfHosted && installed) {
                        Text(
                            text = stringResource(MR.strings.verse_store_self_hosted_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!enabled && !tierEmpty && !emptyFetch) {
                        VerseSecondaryButton(
                            text = stringResource(MR.strings.verse_sources_choose_extensions),
                            onClick = onChooseExtensions,
                            enabled = !downloadAllActive && !choosing,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (enabled && extensions.isNotEmpty()) {
                        val query = extensionQuery.trim()
                        val visibleExtensions = if (query.isEmpty()) {
                            extensions
                        } else {
                            extensions.filter { it.name.contains(query, ignoreCase = true) }
                        }
                        if (extensions.size > EXTENSIONS_SEARCH_THRESHOLD) {
                            val searchLabel = stringResource(MR.strings.verse_store_search_hint)
                            OutlinedTextField(
                                value = extensionQuery,
                                onValueChange = { extensionQuery = it },
                                placeholder = {
                                    Text(text = stringResource(MR.strings.verse_store_search_hint))
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = if (extensionQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { extensionQuery = "" }) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = stringResource(
                                                    MR.strings.verse_sources_clear_search,
                                                ),
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(VerseRadius.card),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { contentDescription = searchLabel },
                            )
                        }
                        if (visibleExtensions.isEmpty()) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_store_no_extension_match,
                                    extensionQuery,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 336.dp),
                                verticalArrangement = Arrangement.spacedBy(
                                    MaterialTheme.padding.extraSmall,
                                ),
                            ) {
                                items(visibleExtensions, key = { it.pkgName }) { extension ->
                                    ExtensionRow(
                                        extension = extension,
                                        installing = extension.pkgName in installingExtensionPkgs,
                                        queued = extension.pkgName in plannedExtensionPkgs,
                                        failed = extension.pkgName in failedExtensionPkgs,
                                        downloadAllActive = downloadAllActive,
                                        storeInstalling = installing,
                                        onInstall = { onInstallExtension(extension.pkgName) },
                                        onCancel = { onCancelExtension(extension.pkgName) },
                                    )
                                }
                            }
                        }
                    }

                    // Details is a quiet toggle, never a second
                    // gold primary beside the card's action.
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        onClick = { showDetails = !showDetails },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (showDetails) {
                                    MR.strings.verse_hide_details
                                } else {
                                    MR.strings.verse_details
                                },
                            ),
                        )
                        Icon(
                            imageVector = if (showDetails) {
                                Icons.Outlined.ExpandLess
                            } else {
                                Icons.Outlined.ExpandMore
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    AnimatedVisibility(visible = showDetails) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(
                                MaterialTheme.padding.extraSmall,
                            ),
                        ) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(entry.descriptionRes()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    MR.strings.communityStores_languages,
                                    entry.languages.joinToString(" · "),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (entry.hasVerifiedArabic) {
                                Text(
                                    text = stringResource(MR.strings.communityStores_arabicVerified),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = stringResource(
                                    MR.strings.communityStores_origin,
                                    originHost(entry.storeUrl),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            entry.signingKeyFingerprint?.let { fingerprint ->
                                Text(
                                    text = stringResource(
                                        MR.strings.communityStores_fingerprint,
                                        fingerprint.take(12) + "…",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (entry.selfHosted) {
                                Text(
                                    text = stringResource(MR.strings.communityStores_selfHostedNote),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (entry.requiresStoreUpgrade) {
                                Text(
                                    text = stringResource(MR.strings.communityStores_upgradeNote),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            (failure as? EnableFailure.Network)?.let { networkFailure ->
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_store_error_detail,
                                        networkFailure.message,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = stringResource(MR.strings.communityStores_thirdPartyWarning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            if (entry.id == "kavita") {
                                TextButton(
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    onClick = onOpenMangaRepos,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(text = stringResource(MR.strings.communityStores_openMangaRepos))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One extension row: art, name, and the state's trailing
 * action. The trailing content was measured at full intrinsic
 * width before the weighted name column, starving it — while
 * installing, the name column collapsed to 0dp at 320dp in
 * every locale and Cancel was squeezed out of reach, so the
 * user could neither tell which extension was installing nor
 * stop it. The split is now measured from the real labels:
 * side by side survives only where the name column keeps at
 * least 140dp beside the 40dp art; everywhere else the
 * trailing content stacks below the name row. A stacked
 * installing row puts Cancel on its own line under the pill
 * at a full 58x48dp touch target, never sharing a row the
 * pill can starve. TalkBack order (name, status, Cancel) is
 * the composition order in both shapes.
 */
@Composable
private fun ExtensionRow(
    extension: StoreExtensionItem,
    installing: Boolean,
    queued: Boolean,
    failed: Boolean,
    downloadAllActive: Boolean,
    storeInstalling: Boolean,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) {
        val labelStyle = MaterialTheme.typography.labelLarge
        val installedText = stringResource(MR.strings.verse_source_installed)
        val installingText = stringResource(MR.strings.verse_source_installing)
        val failedText = stringResource(MR.strings.verse_store_install_failed)
        val queuedText = stringResource(MR.strings.verse_source_queued)
        val installText = stringResource(MR.strings.verse_source_install)
        val cancelText = stringResource(MR.strings.action_cancel)
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val measurer = rememberTextMeasurer()
        val sideBySide = remember(
            extension.installed,
            installing,
            failed,
            downloadAllActive,
            queued,
            installedText,
            installingText,
            failedText,
            queuedText,
            installText,
            cancelText,
            labelStyle,
            maxWidth,
            measurer,
            density.density,
            density.fontScale,
            layoutDirection,
        ) {
            fun labelWidth(text: String): Dp = with(density) {
                measurer.measure(
                    text = AnnotatedString(text),
                    style = labelStyle,
                    softWrap = false,
                    layoutDirection = layoutDirection,
                    density = density,
                ).size.width.toDp()
            }
            // Trailing chrome: pill padding 24dp, plus the 16dp
            // check or the 14dp spinner and its gap; the Install
            // button carries 48dp of padding; Cancel at least
            // 58dp wide. The name column keeps 140dp beside the
            // 40dp art and both 8dp gaps the Row places around
            // it, so the predicate subtracts all 56dp.
            val trailingWidth = when {
                extension.installed -> 44.dp + labelWidth(installedText)

                installing ->
                    42.dp +
                        labelWidth(installingText) +
                        8.dp +
                        maxOf(58.dp, labelWidth(cancelText) + 24.dp)

                failed && downloadAllActive -> 24.dp + labelWidth(failedText)

                queued && !failed -> 24.dp + labelWidth(queuedText)

                else -> 48.dp + labelWidth(installText)
            }
            maxWidth - 56.dp - trailingWidth >= 140.dp
        }
        if (sideBySide) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                ExtensionArt(name = extension.name, iconUrl = extension.iconUrl)
                ExtensionNameColumn(
                    extension = extension,
                    failed = failed,
                    modifier = Modifier.weight(1f),
                )
                ExtensionTrailing(
                    extension = extension,
                    installing = installing,
                    queued = queued,
                    failed = failed,
                    downloadAllActive = downloadAllActive,
                    storeInstalling = storeInstalling,
                    stackedInstalling = false,
                    onInstall = onInstall,
                    onCancel = onCancel,
                )
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    ExtensionArt(name = extension.name, iconUrl = extension.iconUrl)
                    ExtensionNameColumn(
                        extension = extension,
                        failed = failed,
                        modifier = Modifier.weight(1f),
                    )
                }
                ExtensionTrailing(
                    extension = extension,
                    installing = installing,
                    queued = queued,
                    failed = failed,
                    downloadAllActive = downloadAllActive,
                    storeInstalling = storeInstalling,
                    stackedInstalling = true,
                    onInstall = onInstall,
                    onCancel = onCancel,
                )
            }
        }
    }
}

/** The extension's name and its one muted line, when it has one. */
@Composable
private fun ExtensionNameColumn(
    extension: StoreExtensionItem,
    failed: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = extension.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (extension.hiddenByTier) {
            // Informative text is never ellipsized: the line
            // explains why the source is hidden, so it wraps
            // to as many lines as it needs.
            Text(
                text = stringResource(MR.strings.verse_source_hidden_by_tier),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (failed && !extension.installed) {
            Text(
                text = stringResource(MR.strings.verse_store_install_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * The row state's trailing action. An installing row can be
 * stopped from here, through the same cancel path as a
 * management Cancel. Cancel is not the row's primary action;
 * gold stays on the hero's one primary alone. Stacked, the
 * installing pill and Cancel take separate lines so neither
 * can starve the other; side by side they share the row the
 * measured plan already proved wide enough.
 */
@Composable
private fun ExtensionTrailing(
    extension: StoreExtensionItem,
    installing: Boolean,
    queued: Boolean,
    failed: Boolean,
    downloadAllActive: Boolean,
    storeInstalling: Boolean,
    stackedInstalling: Boolean,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    when {
        extension.installed -> StatusPill(
            text = stringResource(MR.strings.verse_source_installed),
            showCheck = true,
        )

        installing -> {
            val installingPill = @Composable {
                StatusPill(
                    text = stringResource(MR.strings.verse_source_installing),
                    showSpinner = true,
                )
            }
            val cancelButton = @Composable {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    onClick = onCancel,
                    modifier = Modifier
                        .widthIn(min = 58.dp)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            }
            if (stackedInstalling) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    installingPill()
                    cancelButton()
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    installingPill()
                    cancelButton()
                }
            }
        }

        // A settled failure outranks Queued: during the run the
        // row reads as failed, never "Queued" over a failure.
        // After the run the Install button returns as the retry.
        failed && downloadAllActive -> StatusPill(
            text = stringResource(MR.strings.verse_store_install_failed),
        )

        queued && !failed -> StatusPill(
            text = stringResource(MR.strings.verse_source_queued),
        )

        // While this store's own install run is active its
        // pending targets stay disabled: tapping one would
        // only race the run already installing it.
        else -> VerseSecondaryButton(
            text = stringResource(MR.strings.verse_source_install),
            onClick = onInstall,
            enabled = !downloadAllActive && !storeInstalling,
        )
    }
}

/** Extension icon with an initial-letter tile until (or unless) it loads. */
@Composable
private fun ExtensionArt(name: String, iconUrl: String) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(VerseRadius.card))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.firstOrNull()?.uppercase() ?: "?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (iconUrl.isNotBlank()) {
            // Transparent placeholder/error keep the letter tile
            // visible until the real icon arrives.
            AsyncImage(
                model = iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(Color.Transparent),
                error = ColorPainter(Color.Transparent),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun StoreAvatar(name: String) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.firstOrNull()?.uppercase() ?: "?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** The store's short name; one line, ellipsized only past a readable column. */
@Composable
private fun StoreNameText(name: String, modifier: Modifier = Modifier) {
    Text(
        text = name,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * The store's one-line promise. Informative text is never
 * ellipsized: side by side the header plan only keeps this
 * shape where the description fits two lines whole, and
 * stacked it wraps at full width to as many lines as it
 * needs.
 */
@Composable
private fun StoreDescriptionText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The header pill: backup-copy for the mirror store, the tier pill otherwise. */
@Composable
private fun StoreHeaderPill(
    isMirror: Boolean,
    tier: CommunityStore.ContentTier,
    text: String,
    modifier: Modifier = Modifier,
) {
    if (isMirror) {
        StatusPill(text = text, modifier = modifier)
    } else {
        TierPill(tier = tier, modifier = modifier)
    }
}

/** The header chevron; names the toggle it sits in for screen readers. */
@Composable
private fun StoreExpandIcon(expanded: Boolean) {
    Icon(
        imageVector = if (expanded) {
            Icons.Outlined.ExpandLess
        } else {
            Icons.Outlined.ExpandMore
        },
        contentDescription = stringResource(
            if (expanded) MR.strings.verse_hide_details else MR.strings.verse_details,
        ),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(24.dp),
    )
}

/** How the store header lays out: stacked, or side by side under a pill cap. */
private class StoreHeaderPlan(
    val stacked: Boolean,
    val pillMaxWidth: Dp,
)

/**
 * Measures the real pill label and description and picks the
 * shape where all stay intact, mirroring SectionHeader's plan:
 * side by side with the pill capped at 45% of the space beside
 * the 44dp avatar and 24dp chevron (so the name column keeps
 * at least 55%) only where the column stays at least 140dp,
 * the pill label fits three lines with no word broken, and
 * the description fits two lines with no word broken in the
 * column; stacked otherwise. The description is informative
 * text and is never ellipsized, so its line count is part of
 * the predicate: stacked, it wraps at full width unbounded.
 * An unbounded row (no call site has one) keeps the
 * side-by-side shape.
 */
private fun storeHeaderPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    pillText: String,
    pillStyle: TextStyle,
    pillHorizontalPadding: Dp,
    descriptionText: String,
    descriptionStyle: TextStyle,
    rowWidth: Dp,
): StoreHeaderPlan {
    if (!rowWidth.isFinite) {
        return StoreHeaderPlan(stacked = false, pillMaxWidth = Dp.Infinity)
    }
    // Avatar 44dp + chevron 24dp + three 8dp gaps.
    val availablePx = with(density) { (rowWidth - 92.dp).roundToPx() }
    if (availablePx <= 0) {
        return StoreHeaderPlan(stacked = true, pillMaxWidth = Dp.Infinity)
    }
    val capPx = (availablePx * 0.45f).roundToInt()
    val paddingPx = with(density) { pillHorizontalPadding.roundToPx() }
    val intrinsicPx = measurer.measure(
        text = AnnotatedString(pillText),
        style = pillStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width +
        paddingPx
    val pillPx = if (intrinsicPx <= capPx) {
        intrinsicPx
    } else {
        measurer.measure(
            text = AnnotatedString(pillText),
            style = pillStyle,
            constraints = Constraints(maxWidth = (capPx - paddingPx).coerceAtLeast(0)),
            layoutDirection = layoutDirection,
            density = density,
        ).size.width +
            paddingPx
    }
    val columnPx = availablePx - pillPx
    val columnMinPx = with(density) { 140.dp.roundToPx() }
    val sideBySide = columnPx >= columnMinPx &&
        headerTextFits(measurer, density, layoutDirection, pillText, pillStyle, pillPx - paddingPx, 3) &&
        headerTextFits(measurer, density, layoutDirection, descriptionText, descriptionStyle, columnPx, 2)
    return StoreHeaderPlan(
        stacked = !sideBySide,
        pillMaxWidth = with(density) { capPx.toDp() },
    )
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines]
 * lines with no word broken: the wrapped line count covers
 * ellipsis, and the widest unbreakable segment covers the
 * mid-word breaks the line count hides. Scripts without
 * spaces read as one segment and fail safe toward stacking.
 */
private fun headerTextFits(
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
    return headerSegmentsFit(measurer, density, layoutDirection, text, style, maxWidthPx)
}

/** True when no unbreakable segment of [text] is wider than [maxWidthPx]. */
private fun headerSegmentsFit(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
): Boolean {
    if (maxWidthPx <= 0) return false
    return text.split(HEADER_SEGMENT_REGEX).all { segment ->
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
private val HEADER_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

@Composable
private fun TierPill(tier: CommunityStore.ContentTier, modifier: Modifier = Modifier) {
    val containerColor = when (tier) {
        CommunityStore.ContentTier.SAFE -> MaterialTheme.colorScheme.surfaceContainerHigh
        CommunityStore.ContentTier.MIXED -> MaterialTheme.colorScheme.surfaceContainerHigh
        CommunityStore.ContentTier.MIXED_18PLUS -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (tier) {
        CommunityStore.ContentTier.SAFE -> MaterialTheme.colorScheme.onSurfaceVariant
        CommunityStore.ContentTier.MIXED -> MaterialTheme.colorScheme.onSurfaceVariant
        CommunityStore.ContentTier.MIXED_18PLUS -> MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.pill),
        color = containerColor,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(tier.labelRes()),
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    showCheck: Boolean = false,
    showSpinner: Boolean = false,
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Surface(
        shape = RoundedCornerShape(VerseRadius.pill),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 36.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (showSpinner) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = contentColor,
                )
            }
            if (showCheck) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
            )
        }
    }
}

private fun originHost(url: String): String {
    return try {
        URI(url).host ?: url
    } catch (_: Exception) {
        url
    }
}

/** Short display name; the full catalog name stays in Details. */
private fun CommunityStore.shortName(): String {
    return when (id) {
        "secozzi" -> "Secozzi"
        "salmanbappi-anime" -> "AniZen"
        "amrkmn-x-anime" -> "Yūzōnō Anime"
        "kavita" -> "Kavita"
        "mhrepo" -> "MHRepo"
        "nyora" -> "Nyora"
        else -> name.substringBefore(" (")
    }
}

private fun CommunityStore.ContentTier.labelRes(): StringResource {
    return when (this) {
        CommunityStore.ContentTier.SAFE -> MR.strings.verse_tier_safe
        CommunityStore.ContentTier.MIXED -> MR.strings.verse_tier_mixed
        CommunityStore.ContentTier.MIXED_18PLUS -> MR.strings.verse_tier_some_18plus
    }
}

private fun CommunityStore.shortDescriptionRes(): StringResource {
    return when (id) {
        "yuzono-anime" -> MR.strings.verse_store_short_yuzono
        "secozzi" -> MR.strings.verse_store_short_secozzi
        "salmanbappi-anime" -> MR.strings.verse_store_short_salmanbappi
        "project-nox-anime" -> MR.strings.verse_store_short_project_nox
        "amrkmn-x-anime" -> MR.strings.verse_store_short_amrkmn
        "keiyoushi" -> MR.strings.verse_store_short_keiyoushi
        "bilalmesk" -> MR.strings.verse_store_short_bilalmesk
        "kavita" -> MR.strings.verse_store_short_kavita
        "mhrepo" -> MR.strings.verse_store_short_mhrepo
        "nyora" -> MR.strings.verse_store_short_nyora
        else -> MR.strings.verse_store_short_generic
    }
}

private fun CommunityStore.descriptionRes(): StringResource {
    return when (id) {
        "yuzono-anime" -> MR.strings.communityStores_descYuzonoAnime
        "secozzi" -> MR.strings.communityStores_descSecozzi
        "salmanbappi-anime" -> MR.strings.communityStores_descSalmanbappi
        "project-nox-anime" -> MR.strings.communityStores_descProjectNox
        "amrkmn-x-anime" -> MR.strings.communityStores_descAmrkmn
        "keiyoushi" -> MR.strings.communityStores_descKeiyoushi
        "bilalmesk" -> MR.strings.communityStores_descBilalmesk
        "kavita" -> MR.strings.communityStores_descKavita
        "mhrepo" -> MR.strings.communityStores_descMhrepo
        "nyora" -> MR.strings.communityStores_descNyora
        else -> MR.strings.communityStores_descGeneric
    }
}

private fun EnableFailure.plainMessageRes(): StringResource {
    return when (this) {
        is EnableFailure.Network -> MR.strings.verse_store_error_plain
        EnableFailure.InstallFailed -> MR.strings.verse_store_install_failed
    }
}
