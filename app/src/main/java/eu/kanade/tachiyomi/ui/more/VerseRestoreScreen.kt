package eu.kanade.tachiyomi.ui.more

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.work.WorkInfo
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.hippo.unifile.UniFile
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.restore.PendingRestore
import eu.kanade.tachiyomi.data.backup.restore.PendingRestoreResumer
import eu.kanade.tachiyomi.data.backup.restore.PendingRestoreStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_restore
import tachiyomi.i18n.pref_restore_backup
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_library_done
import tachiyomi.i18n.verse_profile_retry
import tachiyomi.i18n.verse_restore_background
import tachiyomi.i18n.verse_restore_cancelled
import tachiyomi.i18n.verse_restore_checking
import tachiyomi.i18n.verse_restore_chosen_file
import tachiyomi.i18n.verse_restore_done
import tachiyomi.i18n.verse_restore_done_tier_note
import tachiyomi.i18n.verse_restore_failed
import tachiyomi.i18n.verse_restore_foreign_running
import tachiyomi.i18n.verse_restore_invalid_file
import tachiyomi.i18n.verse_restore_missing_note
import tachiyomi.i18n.verse_restore_pick_other
import tachiyomi.i18n.verse_restore_sentence
import tachiyomi.i18n.verse_restore_unnamed_file
import tachiyomi.i18n.verse_restore_waiting
import tachiyomi.i18n.verse_restore_working
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import java.util.UUID

/**
 * Restore in plain words: one sentence, the file the user picked,
 * and one Restore button. What gets restored is decided by the app
 * (the same defaults the legacy screen starts with); the technical
 * checkboxes stay on the legacy screen under Advanced. Every state
 * speaks plainly — no file addresses, no error codes.
 */
class VerseRestoreScreen(
    private val uri: String,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val model = rememberScreenModel { VerseRestoreScreenModel(context, uri) }
        val state by model.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.pref_restore_backup),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                            modifier = Modifier.padding(VerseSpacing.lg),
                        ) {
                            Text(
                                text = stringResource(MR.strings.verse_restore_sentence),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            // The name line waits for the
                            // off-main resolve in every phase:
                            // before it lands the file is not
                            // "unnamed", it is unresolved, and
                            // flashing the unnamed fallback
                            // (fresh Checking did) reads as a
                            // broken screen. Once the resolve
                            // settles the line shows — the
                            // real name, or the unnamed
                            // fallback when the provider
                            // truly has none — so Done,
                            // Failed and Invalid name the
                            // file exactly when the name is
                            // known, never before. The card
                            // grows once when the line lands;
                            // that pop-in is the accepted
                            // price of never lying about the
                            // name, and resolving on the main
                            // thread could stall entry on a
                            // slow provider.
                            if (state.nameResolved) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_restore_chosen_file,
                                        state.fileName ?: stringResource(
                                            MR.strings.verse_restore_unnamed_file,
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when (state.phase) {
                                VerseRestoreScreenModel.Phase.Checking -> {
                                    RestoreProgressRow(
                                        text = stringResource(MR.strings.verse_restore_checking),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Invalid -> {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_restore_invalid_file,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    VersePrimaryButton(
                                        text = stringResource(
                                            MR.strings.verse_restore_pick_other,
                                        ),
                                        onClick = navigator::pop,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Ready -> {
                                    if (state.missingNote) {
                                        Text(
                                            text = stringResource(
                                                MR.strings.verse_restore_missing_note,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    VersePrimaryButton(
                                        text = stringResource(MR.strings.action_restore),
                                        onClick = model::startRestore,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    VerseSecondaryButton(
                                        text = stringResource(MR.strings.verse_cancel),
                                        onClick = navigator::pop,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Waiting -> {
                                    RestoreProgressRow(
                                        text = stringResource(
                                            if (state.queued) {
                                                MR.strings.verse_restore_waiting
                                            } else {
                                                MR.strings.verse_restore_foreign_running
                                            },
                                        ),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Restoring -> {
                                    RestoreProgressRow(
                                        text = stringResource(MR.strings.verse_restore_working),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Background -> {
                                    RestoreProgressRow(
                                        text = stringResource(
                                            MR.strings.verse_restore_background,
                                        ),
                                    )
                                    VersePrimaryButton(
                                        text = stringResource(MR.strings.verse_library_done),
                                        onClick = navigator::pop,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Done -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(
                                            VerseSpacing.sm,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = verseGoldTextColor(),
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Text(
                                            text = stringResource(MR.strings.verse_restore_done),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (state.tierWriteFailed) {
                                        Text(
                                            text = stringResource(
                                                MR.strings.verse_restore_done_tier_note,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                        )
                                    }
                                    VersePrimaryButton(
                                        text = stringResource(MR.strings.verse_library_done),
                                        onClick = navigator::pop,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }

                                VerseRestoreScreenModel.Phase.Failed -> {
                                    Text(
                                        text = stringResource(
                                            if (state.cancelled) {
                                                MR.strings.verse_restore_cancelled
                                            } else {
                                                MR.strings.verse_restore_failed
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    // A verdict-free Failed can
                                    // stand while this file's
                                    // check is still running,
                                    // and startRestore waits
                                    // for that check: say so
                                    // and disable Retry instead
                                    // of letting the tap die
                                    // silently. The check lands
                                    // Invalid over this Failed,
                                    // or valid and Retry wakes.
                                    val retryWaitingForCheck =
                                        state.failedWithoutVerdict &&
                                            !state.checkCompleted
                                    if (retryWaitingForCheck) {
                                        RestoreProgressRow(
                                            text = stringResource(
                                                MR.strings.verse_restore_checking,
                                            ),
                                        )
                                    }
                                    VersePrimaryButton(
                                        text = stringResource(MR.strings.verse_profile_retry),
                                        onClick = model::startRestore,
                                        enabled = !retryWaitingForCheck,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    VerseSecondaryButton(
                                        text = stringResource(MR.strings.verse_cancel),
                                        onClick = navigator::pop,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }
}

@Composable
private fun RestoreProgressRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

private class VerseRestoreScreenModel(
    context: Context,
    private val uriString: String,
) : StateScreenModel<VerseRestoreScreenModel.State>(State()) {

    private val appContext = context.applicationContext
    private val uri = uriString.toUri()

    @Volatile
    private var observeJob: Job? = null

    /**
     * This file's pending record has been seen (init seed,
     * [startRestore] save, or an observation poll). A record
     * that then vanishes — the resumer's terminal or unseen
     * clear landing before this loop's own bounds — must
     * still settle from the retained work id instead of
     * polling forever behind a spinner.
     */
    @Volatile
    private var sawOurRecord = false

    /** Last work id our record carried; resolves a vanished record. */
    @Volatile
    private var lastKnownWorkId: UUID? = null

    init {
        // Seed the opening phase synchronously from the
        // pending record before any async work launches:
        // when this file already has a restore queued or
        // in flight, observation owns the outcome from the
        // first frame, so a fast file check can never win
        // Invalid over a restore WorkManager is running
        // (or already finished unseen). A record for a
        // different file seeds nothing: this file's check
        // proceeds normally and observation handles the
        // foreign record as housekeeping.
        val seeded = PendingRestoreStore.load(appContext)
            ?.takeIf { it.uri == uriString }
        if (seeded != null) {
            // Phase seeds synchronously; the display name
            // resolves off-main in checkFile and publishes
            // the moment it lands. Resolving it here would
            // run a provider query on the main thread at
            // entry, and the seeded frame hides the name
            // line until the resolve lands instead of
            // flashing "unnamed" (see Content).
            sawOurRecord = true
            lastKnownWorkId = seeded.workId
            mutableState.update {
                it.copy(
                    phase = if (seeded.workId == null) {
                        Phase.Waiting
                    } else {
                        Phase.Restoring
                    },
                    queued = seeded.workId == null,
                )
            }
        }
        checkFile()
        // Resume any pending restore first (app start also does
        // this), then observe: a restore already in flight —
        // ours from before a process death, or a foreign one —
        // decides the opening state, never a fresh Restore offer.
        PendingRestoreResumer.resume(appContext)
        observeRestore()
    }

    /**
     * The file is checked before anything is offered: a file that
     * cannot be read as a backup gets one plain sentence, never
     * the raw failure. Missing sources or trackers do not block
     * the restore; they earn one plain note.
     */
    private fun checkFile() {
        screenModelScope.launchIO {
            val fileName = try {
                UniFile.fromUri(appContext, uri)?.name?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
            // Publish the resolve as soon as it settles,
            // before validation: every phase hides the
            // name line until this lands, and waiting out
            // the zip validation would leave it missing
            // for the whole check. An empty resolve still
            // publishes — nameResolved is what makes the
            // unnamed fallback truthful.
            mutableState.update {
                it.copy(
                    fileName = fileName ?: it.fileName,
                    nameResolved = true,
                )
            }
            val results = try {
                BackupFileValidator(appContext).validate(uri)
            } catch (_: Exception) {
                null
            }
            // The verdict and checkCompleted publish in
            // this one state update: the foreign-finish
            // Ready gate reads checkCompleted inside its
            // own update, so Ready can never publish
            // ahead of the verdict it relies on. (Setting
            // a separate flag first opened a sliver where
            // Ready published, a tap saved the record,
            // and the landing Invalid was then blocked
            // by that record.)
            mutableState.update { state ->
                // Read inside the update so the check and
                // the publish are atomic against
                // observation clearing the record on a
                // terminal verdict.
                val ours = PendingRestoreStore.load(appContext)
                    ?.takeIf { it.uri == uriString }
                state.copy(
                    checkCompleted = true,
                    nameResolved = true,
                    // Keep a name an earlier publish
                    // landed when this resolve came back
                    // empty: blanking it would flash the
                    // unnamed copy again.
                    fileName = fileName ?: state.fileName,
                    // An invalid file wins only before a
                    // restore starts, and never while this
                    // file has a pending record: with a
                    // record present, observation owns the
                    // outcome and the work's own result
                    // decides Done/Failed even if the file
                    // became unreadable mid-restore. While
                    // this file's own restore is in flight
                    // (Waiting queued, Restoring,
                    // Background) or already decided
                    // (Done/Failed), a late Invalid must
                    // not replace it either. A foreign
                    // Waiting (not queued) is different:
                    // observation usually publishes it
                    // before this zip validation finishes,
                    // and discarding the invalid verdict
                    // there would offer Restore for a file
                    // already known unreadable once the
                    // foreign restore ends — so Invalid
                    // wins over foreign Waiting too. The
                    // ours read above already protects
                    // this file's own queued or in-flight
                    // restore, which always has a record.
                    // The Ready arm is reachable:
                    // observation can move a foreign
                    // Waiting to Ready while this check is
                    // still validating, and an invalid
                    // file must still win over that Ready
                    // once no restore is running. A valid
                    // file only leaves Checking. The
                    // Failed arm covers only a Failed with
                    // no work verdict behind it (poll
                    // failures, a vanished record with no
                    // work to judge): a work-verdict
                    // Failed implies this check already
                    // landed valid before the restore
                    // started, so it can never meet a
                    // pending check — and where no verdict
                    // exists, Invalid is the actionable
                    // truth and stops a doomed Retry.
                    phase = when {
                        results == null &&
                            ours == null &&
                            (
                                state.phase == Phase.Checking ||
                                    state.phase == Phase.Ready ||
                                    (
                                        state.phase == Phase.Waiting &&
                                            !state.queued
                                        ) ||
                                    (
                                        state.phase == Phase.Failed &&
                                            state.failedWithoutVerdict
                                        )
                                ) -> Phase.Invalid

                        results != null && state.phase == Phase.Checking -> Phase.Ready

                        else -> state.phase
                    },
                    missingNote = results != null &&
                        (
                            results.missingSources.isNotEmpty() ||
                                results.missingTrackers.isNotEmpty()
                            ),
                )
            }
        }
    }

    /**
     * Queues this file's restore durably, then observes it. The
     * pending record is written (committed) before any waiting,
     * and the wait-then-enqueue orchestration runs app-scoped in
     * [PendingRestoreResumer], so leaving this screen — or the
     * process dying — cannot abandon the restore.
     */
    fun startRestore() {
        val current = state.value
        val phase = current.phase
        if (phase == Phase.Waiting ||
            phase == Phase.Restoring ||
            phase == Phase.Background ||
            phase == Phase.Done ||
            phase == Phase.Checking ||
            phase == Phase.Invalid
        ) {
            return
        }
        // A verdict-free Failed (poll failures) can stand
        // while this file's check is still in flight: a
        // Retry tap then would save a record that blocks
        // the landing Invalid and enqueue doomed work.
        // Wait for the check — the Failed UI disables
        // Retry and says the file is being checked until
        // it lands Invalid over this Failed, or valid
        // and the next tap proceeds.
        if (phase == Phase.Failed &&
            current.failedWithoutVerdict &&
            !current.checkCompleted
        ) {
            return
        }
        PendingRestoreStore.save(
            appContext,
            PendingRestore(uri = uriString, requestedAtMs = System.currentTimeMillis()),
        )
        // The record exists by construction now: observation
        // must settle from it (or its retained work id) even
        // if it vanishes before the first poll reads it.
        sawOurRecord = true
        lastKnownWorkId = null
        PendingRestoreResumer.resume(appContext)
        // The record is saved before this publish (durability
        // first), and the publish itself is precedence-
        // checked inside the update: only the two phases
        // this tap is reachable from — a Ready offer or a
        // Failed retry — move to Waiting. Ready implies the
        // file check already landed valid: the verdict and
        // State.checkCompleted publish in one state update,
        // and the foreign-finish Ready gate reads
        // checkCompleted inside its own update, so Ready
        // can never publish ahead of the verdict it relies
        // on and no Invalid can be in flight against this
        // publish; a phase changed by a racing tap or
        // verdict stands, and observation owns the saved
        // record either way.
        mutableState.update { current ->
            if (current.phase == Phase.Ready || current.phase == Phase.Failed) {
                current.copy(
                    phase = Phase.Waiting,
                    queued = true,
                    cancelled = false,
                    tierWriteFailed = false,
                    failedWithoutVerdict = false,
                )
            } else {
                current
            }
        }
        observeRestore()
    }

    /**
     * Observation only: this loop never enqueues anything, so
     * the screen popping (and cancelling it) cannot lose a
     * restore. Verdicts attach to exactly our work id, read from
     * the pending record — never to foreign work by exclusion.
     */
    private fun observeRestore() {
        if (observeJob?.isActive == true) return
        observeJob = screenModelScope.launchIO {
            var pollFailures = 0
            var unseenPolls = 0
            var otherUnseenPolls = 0
            var otherWorkId: UUID? = null
            var waitingMs = 0L
            var restoringMs = 0L
            while (true) {
                if (state.value.phase == Phase.Invalid) {
                    // Invalid is only reachable with no
                    // pending record for this file; if
                    // one exists, the restore owns the
                    // outcome and observation attaches
                    // instead of abandoning it.
                    val ours = PendingRestoreStore.load(appContext)
                        ?.takeIf { it.uri == uriString }
                    if (ours == null) break
                    // Re-enter at the phase the record
                    // already proves, mirroring the init
                    // seed: work already enqueued is
                    // Restoring, not a queued Waiting the
                    // next poll would have to correct.
                    sawOurRecord = true
                    lastKnownWorkId = ours.workId
                    mutableState.update {
                        it.copy(
                            phase = if (ours.workId == null) {
                                Phase.Waiting
                            } else {
                                Phase.Restoring
                            },
                            queued = ours.workId == null,
                        )
                    }
                }
                val infos = try {
                    BackupRestoreJob.restoreWorkInfos(appContext)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A poll failure is a state, not a crash or a
                    // stuck spinner: bounded retries, then Failed
                    // with Retry. The publish is precedence-
                    // checked inside the update: an Invalid
                    // landing during the failing fetch survives
                    // (and a standing Done is never masked).
                    // Invalid with a record present re-enters
                    // observation instead of settling — the
                    // restore owns the outcome and the resumed
                    // loop gets a fresh failure budget.
                    pollFailures++
                    if (pollFailures > MAX_POLL_FAILURES) {
                        var settled = false
                        mutableState.update { current ->
                            when (current.phase) {
                                Phase.Done -> {
                                    settled = true
                                    current
                                }

                                Phase.Invalid -> {
                                    val ours = PendingRestoreStore
                                        .load(appContext)
                                        ?.takeIf { it.uri == uriString }
                                    if (ours == null) {
                                        settled = true
                                        current
                                    } else {
                                        sawOurRecord = true
                                        lastKnownWorkId = ours.workId
                                        current.copy(
                                            phase = if (ours.workId == null) {
                                                Phase.Waiting
                                            } else {
                                                Phase.Restoring
                                            },
                                            queued = ours.workId == null,
                                        )
                                    }
                                }

                                else -> {
                                    settled = true
                                    current.copy(
                                        phase = Phase.Failed,
                                        queued = false,
                                        cancelled = false,
                                        failedWithoutVerdict = true,
                                    )
                                }
                            }
                        }
                        if (settled) break
                        pollFailures = 0
                    }
                    delay(POLL_INTERVAL_MS)
                    continue
                }
                pollFailures = 0
                val record = PendingRestoreStore.load(appContext)
                val ours = record?.takeIf { it.uri == uriString }
                if (ours != null) {
                    sawOurRecord = true
                    lastKnownWorkId = ours.workId
                    val workId = ours.workId
                    if (workId == null) {
                        // Queued: the orchestrator waits out
                        // foreign work, then enqueues ours.
                        PendingRestoreResumer.resume(appContext)
                        mutableState.update {
                            it.copy(phase = Phase.Waiting, queued = true)
                        }
                        waitingMs += POLL_INTERVAL_MS
                        if (waitingMs >= MAX_WAIT_MS) {
                            PendingRestoreStore.clear(appContext)
                            mutableState.update {
                                it.copy(
                                    phase = Phase.Failed,
                                    queued = false,
                                    failedWithoutVerdict = true,
                                )
                            }
                            break
                        }
                    } else {
                        val info = infos.firstOrNull { it.id == workId }
                        if (info == null) {
                            if (ours.tierWriteFailed) {
                                // The work finished partial and
                                // WorkManager already pruned it:
                                // the record kept the outcome.
                                PendingRestoreStore.clear(appContext)
                                mutableState.update {
                                    it.copy(
                                        phase = Phase.Done,
                                        queued = false,
                                        tierWriteFailed = true,
                                    )
                                }
                                break
                            }
                            // Enqueued but not visible yet counts
                            // as still starting, with a generous
                            // bound — never a quick false Failed.
                            unseenPolls++
                            if (unseenPolls > MAX_UNSEEN_POLLS) {
                                PendingRestoreStore.clear(appContext)
                                mutableState.update {
                                    it.copy(
                                        phase = Phase.Failed,
                                        queued = false,
                                        failedWithoutVerdict = true,
                                    )
                                }
                                break
                            }
                        } else {
                            unseenPolls = 0
                            when (info.state) {
                                WorkInfo.State.SUCCEEDED -> {
                                    PendingRestoreStore.clear(appContext)
                                    mutableState.update {
                                        it.copy(
                                            phase = Phase.Done,
                                            queued = false,
                                            tierWriteFailed = ours.tierWriteFailed ||
                                                info.outputData.getBoolean(
                                                    BackupRestoreJob
                                                        .TIER_WRITE_FAILED_KEY,
                                                    false,
                                                ),
                                        )
                                    }
                                    break
                                }

                                WorkInfo.State.FAILED -> {
                                    PendingRestoreStore.clear(appContext)
                                    mutableState.update {
                                        it.copy(
                                            phase = Phase.Failed,
                                            queued = false,
                                            cancelled = false,
                                            failedWithoutVerdict = false,
                                        )
                                    }
                                    break
                                }

                                WorkInfo.State.CANCELLED -> {
                                    PendingRestoreStore.clear(appContext)
                                    mutableState.update {
                                        it.copy(
                                            phase = Phase.Failed,
                                            queued = false,
                                            cancelled = true,
                                            failedWithoutVerdict = false,
                                        )
                                    }
                                    break
                                }

                                else -> {
                                    mutableState.update {
                                        it.copy(phase = Phase.Restoring, queued = false)
                                    }
                                    restoringMs += POLL_INTERVAL_MS
                                    if (restoringMs >= MAX_RESTORE_MS) {
                                        // WorkManager owns this
                                        // restore; the screen stops
                                        // polling and says so. The
                                        // record stays, so coming
                                        // back re-attaches by id.
                                        mutableState.update {
                                            it.copy(phase = Phase.Background)
                                        }
                                        break
                                    }
                                }
                            }
                        }
                    }
                } else if (sawOurRecord || state.value.phase == Phase.Restoring) {
                    // Our record vanished: the resumer cleared
                    // it (a terminal verdict, or its unseen
                    // deadline — two minutes of wall clock,
                    // well before this loop's 240 unseen
                    // polls) while this screen still shows
                    // Waiting or Restoring. Resolve the outcome
                    // from the retained work id instead of
                    // polling forever: the fetched infos carry
                    // the verdict, or the work is gone and the
                    // restore is over with nothing to judge.
                    // A foreign record in the store is never
                    // cleared here — it belongs to its own
                    // file's screen.
                    val vanishedWorkId = lastKnownWorkId
                    val vanishedInfo = vanishedWorkId?.let { id ->
                        infos.firstOrNull { it.id == id }
                    }
                    if (vanishedInfo != null && !vanishedInfo.state.isFinished) {
                        // Record gone but the work itself is
                        // still running: keep observing it by
                        // id under the same restore bound.
                        mutableState.update { current ->
                            if (current.phase == Phase.Done ||
                                current.phase == Phase.Failed
                            ) {
                                current
                            } else {
                                current.copy(phase = Phase.Restoring, queued = false)
                            }
                        }
                        restoringMs += POLL_INTERVAL_MS
                        if (restoringMs >= MAX_RESTORE_MS) {
                            mutableState.update { current ->
                                if (current.phase == Phase.Done ||
                                    current.phase == Phase.Failed
                                ) {
                                    current
                                } else {
                                    current.copy(phase = Phase.Background)
                                }
                            }
                            break
                        }
                    } else {
                        // Terminal settle. A work verdict
                        // (Done, Failed, Cancelled) owns the
                        // outcome over any Invalid that landed
                        // in the vanish window — the restore
                        // ran and its result is the truth.
                        // With no verdict (work absent, or the
                        // record vanished while still queued),
                        // a standing Invalid keeps the screen:
                        // no verdict exists to overrule it.
                        // Done/Failed already standing are
                        // never overwritten.
                        mutableState.update { current ->
                            when {
                                current.phase == Phase.Done ||
                                    current.phase == Phase.Failed -> current

                                vanishedInfo?.state ==
                                    WorkInfo.State.SUCCEEDED -> current.copy(
                                    phase = Phase.Done,
                                    queued = false,
                                    tierWriteFailed = vanishedInfo.outputData
                                        .getBoolean(
                                            BackupRestoreJob
                                                .TIER_WRITE_FAILED_KEY,
                                            false,
                                        ),
                                )

                                vanishedInfo?.state ==
                                    WorkInfo.State.FAILED -> current.copy(
                                    phase = Phase.Failed,
                                    queued = false,
                                    cancelled = false,
                                    failedWithoutVerdict = false,
                                )

                                vanishedInfo?.state ==
                                    WorkInfo.State.CANCELLED -> current.copy(
                                    phase = Phase.Failed,
                                    queued = false,
                                    cancelled = true,
                                    failedWithoutVerdict = false,
                                )

                                current.phase == Phase.Invalid -> current

                                else -> current.copy(
                                    phase = Phase.Failed,
                                    queued = false,
                                    cancelled = false,
                                    failedWithoutVerdict = true,
                                )
                            }
                        }
                        break
                    }
                } else {
                    // Housekeeping for a finished restore queued
                    // from another file's screen. Missing work
                    // becomes terminal after the same unseen
                    // bound as our own branch: WorkManager
                    // prunes finished work, and a pruned id
                    // must not wedge this screen in Waiting
                    // forever — clearing the record offers
                    // Restore again below. A tierWriteFailed
                    // record is exempt, exactly as in the
                    // resumer: its partial outcome belongs to
                    // its own file's screen and survives
                    // pruning until that screen reads it or
                    // the retention bound — 7 days from the
                    // restore request — passes. The finished
                    // restore itself no longer blocks this
                    // file's offer; only an explicit new
                    // Restore tap supersedes the record.
                    var recordCleared = false
                    if (record?.workId != null) {
                        val other = infos.firstOrNull { it.id == record.workId }
                        val otherTierFailed = record.tierWriteFailed ||
                            (
                                other != null &&
                                    other.state == WorkInfo.State.SUCCEEDED &&
                                    other.outputData.getBoolean(
                                        BackupRestoreJob.TIER_WRITE_FAILED_KEY,
                                        false,
                                    )
                                )
                        if (otherTierFailed) {
                            if (PendingRestoreResumer.tierFailedRetentionExpired(
                                    record,
                                )
                            ) {
                                PendingRestoreStore.clear(appContext)
                            } else if (!record.tierWriteFailed) {
                                PendingRestoreStore.save(
                                    appContext,
                                    record.copy(tierWriteFailed = true),
                                )
                            }
                            recordCleared = true
                            otherUnseenPolls = 0
                            otherWorkId = null
                        } else if (other != null && other.state.isFinished) {
                            PendingRestoreStore.clear(appContext)
                            recordCleared = true
                            otherUnseenPolls = 0
                            otherWorkId = null
                        } else if (other == null) {
                            if (otherWorkId != record.workId) {
                                otherWorkId = record.workId
                                otherUnseenPolls = 0
                            }
                            otherUnseenPolls++
                            if (otherUnseenPolls > MAX_UNSEEN_POLLS) {
                                PendingRestoreStore.clear(appContext)
                                recordCleared = true
                                otherUnseenPolls = 0
                                otherWorkId = null
                            }
                        } else {
                            otherUnseenPolls = 0
                            otherWorkId = record.workId
                        }
                    } else {
                        otherUnseenPolls = 0
                        otherWorkId = null
                    }
                    val foreignRunning = infos.any { !it.state.isFinished } ||
                        (record != null && !recordCleared)
                    if (foreignRunning) {
                        // A restore is in flight that is not this
                        // file's queued ask: no fresh Restore is
                        // offered until it finishes. The
                        // precedence check runs inside the
                        // update, so check and publish are
                        // atomic: an Invalid verdict landing
                        // between an outside read and this
                        // publish survives instead of being
                        // overwritten by Waiting, and a
                        // decided Done/Failed is never masked.
                        mutableState.update { current ->
                            if (current.phase == Phase.Invalid ||
                                current.phase == Phase.Done ||
                                current.phase == Phase.Failed
                            ) {
                                current
                            } else {
                                current.copy(phase = Phase.Waiting, queued = false)
                            }
                        }
                    } else {
                        // The foreign restore finished; this
                        // file can be restored now — but only
                        // from a Waiting that still stands
                        // inside the update, and only once
                        // this file's check has landed. An
                        // Invalid landing between the
                        // foreign-finish read and this publish
                        // keeps the screen Invalid (the loop
                        // top then settles it), never a Ready
                        // offer for a file known unreadable.
                        // While validation is still in flight
                        // the screen stays Waiting: a valid
                        // landing sets its note and the next
                        // poll publishes Ready, an invalid
                        // landing publishes Invalid — and no
                        // Restore tap can discard either.
                        // checkCompleted rides the verdict's
                        // own state update and is read here
                        // inside this update, so the gate
                        // and the verdict it relies on can
                        // never be observed out of order.
                        var readyPublished = false
                        mutableState.update { current ->
                            if (current.phase == Phase.Waiting &&
                                current.checkCompleted
                            ) {
                                readyPublished = true
                                current.copy(phase = Phase.Ready, queued = false)
                            } else {
                                current
                            }
                        }
                        if (readyPublished || state.value.phase == Phase.Ready) {
                            break
                        }
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    enum class Phase {
        Checking,
        Invalid,
        Ready,
        Waiting,
        Restoring,
        Background,
        Done,
        Failed,
    }

    @Immutable
    data class State(
        val phase: Phase = Phase.Checking,
        val fileName: String? = null,
        /**
         * The off-main name resolve has settled: only
         * then may the name line show (the real name, or
         * the unnamed fallback when the provider has
         * none). Before that the name is unresolved, not
         * unnamed, in every phase.
         */
        val nameResolved: Boolean = false,
        /**
         * [checkFile]'s verdict has published. It rides
         * the verdict's own state update, and the
         * foreign-finish Ready gate reads it inside its
         * own update: offering Restore while validation
         * is still in flight would let a tap discard a
         * landing Invalid (the record save blocks it)
         * and enqueue work for a file already known
         * unreadable. With the gate, Ready implies the
         * check landed valid: an invalid landing
         * publishes Invalid from Checking, Ready or
         * foreign Waiting before any Ready offer. The
         * verdict-free Failed UI also reads it to keep
         * Retry honestly disabled while the check runs.
         */
        val checkCompleted: Boolean = false,
        val missingNote: Boolean = false,
        /** Waiting because this file's restore is queued, not foreign work. */
        val queued: Boolean = false,
        /** The last restore was cancelled before it finished. */
        val cancelled: Boolean = false,
        /**
         * Failed with no work verdict behind it (poll
         * failures, a vanished record with no work to
         * judge): a file check still in flight may still
         * land Invalid over it.
         */
        val failedWithoutVerdict: Boolean = false,
        /** The content setting could not be restored; Done says so. */
        val tierWriteFailed: Boolean = false,
    )

    private companion object {
        const val POLL_INTERVAL_MS = 500L
        const val MAX_UNSEEN_POLLS = 240
        const val MAX_POLL_FAILURES = 20
        const val MAX_WAIT_MS = 12 * 60 * 1000L
        const val MAX_RESTORE_MS = 30 * 60 * 1000L
    }
}
