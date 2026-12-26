package eu.kanade.presentation.more.settings.screen.data

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.icerock.moko.resources.StringResource
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.importer.AniListFetchError
import eu.kanade.tachiyomi.data.backup.importer.AniListPublicListClient
import eu.kanade.tachiyomi.data.backup.importer.ImportConflictPolicy
import eu.kanade.tachiyomi.data.backup.importer.ImportFailure
import eu.kanade.tachiyomi.data.backup.importer.ImportFailureReason
import eu.kanade.tachiyomi.data.backup.importer.ImportPreview
import eu.kanade.tachiyomi.data.backup.importer.ImportReport
import eu.kanade.tachiyomi.data.backup.importer.LibraryImporter
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.file_null_uri_error
import tachiyomi.i18n.verse_import_anilist
import tachiyomi.i18n.verse_import_anilist_hint
import tachiyomi.i18n.verse_import_anilist_info
import tachiyomi.i18n.verse_import_anilist_partial
import tachiyomi.i18n.verse_import_another
import tachiyomi.i18n.verse_import_cancel
import tachiyomi.i18n.verse_import_cancelled
import tachiyomi.i18n.verse_import_choose_file
import tachiyomi.i18n.verse_import_done
import tachiyomi.i18n.verse_import_duplicates
import tachiyomi.i18n.verse_import_empty
import tachiyomi.i18n.verse_import_error_file
import tachiyomi.i18n.verse_import_error_network
import tachiyomi.i18n.verse_import_error_preview
import tachiyomi.i18n.verse_import_error_private_list
import tachiyomi.i18n.verse_import_error_rate_limited
import tachiyomi.i18n.verse_import_error_server
import tachiyomi.i18n.verse_import_error_user_not_found
import tachiyomi.i18n.verse_import_failed_title
import tachiyomi.i18n.verse_import_failure_categories
import tachiyomi.i18n.verse_import_failure_generic
import tachiyomi.i18n.verse_import_failure_orphan_season
import tachiyomi.i18n.verse_import_fetch
import tachiyomi.i18n.verse_import_from_file
import tachiyomi.i18n.verse_import_from_file_info
import tachiyomi.i18n.verse_import_loading
import tachiyomi.i18n.verse_import_matched
import tachiyomi.i18n.verse_import_needs_source
import tachiyomi.i18n.verse_import_needs_source_info
import tachiyomi.i18n.verse_import_needs_source_title
import tachiyomi.i18n.verse_import_policy_merge
import tachiyomi.i18n.verse_import_policy_merge_info
import tachiyomi.i18n.verse_import_policy_skip
import tachiyomi.i18n.verse_import_policy_skip_info
import tachiyomi.i18n.verse_import_preview
import tachiyomi.i18n.verse_import_preview_detail
import tachiyomi.i18n.verse_import_preview_merged
import tachiyomi.i18n.verse_import_preview_orphan_seasons
import tachiyomi.i18n.verse_import_preview_seasons
import tachiyomi.i18n.verse_import_preview_works
import tachiyomi.i18n.verse_import_progress
import tachiyomi.i18n.verse_import_report
import tachiyomi.i18n.verse_import_report_merged
import tachiyomi.i18n.verse_import_search
import tachiyomi.i18n.verse_import_start
import tachiyomi.i18n.verse_import_subtitle
import tachiyomi.i18n.verse_import_title
import tachiyomi.i18n.verse_import_truncated_info
import tachiyomi.i18n.verse_import_truncated_title
import tachiyomi.presentation.core.components.SectionCard
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource

/**
 * One-tap library import: a Mihon / Tachiyomi / Aniyomi / Komikku
 * backup file, or a public AniList list by username. Both go
 * through preview (matched / needs-source / duplicates), a
 * conflict-policy choice, foreground import with progress and
 * cancel, and a final report whose needs-source works open
 * unified search in one tap.
 */
class ImportLibraryScreen : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { ImportLibraryScreenModel(context) }
        val state by model.state.collectAsState()
        var username by remember { mutableStateOf("") }

        val chooseBackup = rememberLauncherForActivityResult(
            object : ActivityResultContracts.OpenDocument() {
                override fun createIntent(context: Context, input: Array<String>): Intent {
                    val intent = super.createIntent(context, input)
                    return Intent.createChooser(
                        intent,
                        context.stringResource(MR.strings.verse_import_choose_file),
                    )
                }
            },
        ) { picked ->
            if (picked == null) {
                context.toast(MR.strings.file_null_uri_error)
            } else {
                model.loadBackupFile(picked)
            }
        }

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.verse_import_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = it,
                )
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = MaterialTheme.padding.medium),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
            ) {
                item {
                    Text(
                        text = stringResource(MR.strings.verse_import_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                when (val current = state) {
                    is ImportLibraryScreenModel.State.Idle,
                    is ImportLibraryScreenModel.State.Error,
                    -> {
                        item {
                            SectionCard(titleRes = MR.strings.verse_import_from_file) {
                                Text(
                                    text = stringResource(MR.strings.verse_import_from_file_info),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Button(
                                    onClick = { chooseBackup.launch(arrayOf("*/*")) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tourTarget(VerseTourController.TARGET_IMPORT),
                                ) {
                                    Text(stringResource(MR.strings.verse_import_choose_file))
                                }
                            }
                        }
                        item {
                            SectionCard(titleRes = MR.strings.verse_import_anilist) {
                                Text(
                                    text = stringResource(MR.strings.verse_import_anilist_info),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = {
                                        Text(stringResource(MR.strings.verse_import_anilist_hint))
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = { model.loadAniList(username) },
                                    enabled = username.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(MR.strings.verse_import_fetch))
                                }
                            }
                        }
                        if (current is ImportLibraryScreenModel.State.Error) {
                            item {
                                Text(
                                    text = stringResource(current.messageRes),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }

                    ImportLibraryScreenModel.State.Loading -> item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
                        ) {
                            CircularProgressIndicator()
                            Text(stringResource(MR.strings.verse_import_loading))
                        }
                    }

                    is ImportLibraryScreenModel.State.Preview -> {
                        if (current.warningRes != null) {
                            item {
                                Text(
                                    text = stringResource(current.warningRes),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        item { PreviewCard(current.preview) }
                        item {
                            SectionCard {
                                PolicyRow(
                                    title = stringResource(MR.strings.verse_import_policy_merge),
                                    info = stringResource(
                                        MR.strings.verse_import_policy_merge_info,
                                    ),
                                    selected = current.policy ==
                                        ImportConflictPolicy.MERGE_FURTHEST,
                                    onClick = {
                                        model.setPolicy(ImportConflictPolicy.MERGE_FURTHEST)
                                    },
                                )
                                PolicyRow(
                                    title = stringResource(MR.strings.verse_import_policy_skip),
                                    info = stringResource(
                                        MR.strings.verse_import_policy_skip_info,
                                    ),
                                    selected = current.policy ==
                                        ImportConflictPolicy.SKIP_EXISTING,
                                    onClick = {
                                        model.setPolicy(ImportConflictPolicy.SKIP_EXISTING)
                                    },
                                )
                            }
                        }
                        item {
                            Button(
                                onClick = model::startImport,
                                enabled = current.preview.importableCount(current.policy) > 0,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(
                                        MR.strings.verse_import_start,
                                        current.preview.importableCount(current.policy),
                                    ),
                                )
                            }
                        }
                    }

                    is ImportLibraryScreenModel.State.Importing -> item {
                        SectionCard(titleRes = MR.strings.verse_import_title) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_import_progress,
                                    current.done,
                                    current.total,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            LinearProgressIndicator(
                                progress = {
                                    if (current.total == 0) {
                                        0f
                                    } else {
                                        current.done.toFloat() / current.total
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (current.currentTitle.isNotBlank()) {
                                Text(
                                    text = current.currentTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            OutlinedButton(
                                onClick = model::cancelImport,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(MR.strings.verse_import_cancel))
                            }
                        }
                    }

                    is ImportLibraryScreenModel.State.Done -> {
                        item { ReportCard(current.report) }
                        item {
                            OutlinedButton(
                                onClick = model::reset,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(MR.strings.verse_import_another))
                            }
                        }
                        if (current.report.truncatedProgress.isNotEmpty()) {
                            item {
                                SectionCard(
                                    titleRes = MR.strings.verse_import_truncated_title,
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_import_truncated_info,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    current.report.truncatedProgress.forEach { title ->
                                        Text(
                                            text = title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        if (current.report.needsSource.isNotEmpty()) {
                            item {
                                SectionCard(
                                    titleRes = MR.strings.verse_import_needs_source_title,
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_import_needs_source_info,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            items(
                                current.report.needsSource,
                                key = { "${it.kind}-${it.sourceId}-${it.url}" },
                            ) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = MaterialTheme.padding.small),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                        )
                                        if (item.sourceName.isNotBlank()) {
                                            Text(
                                                text = item.sourceName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            navigator.push(
                                                UnifiedSearchScreen(
                                                    initialQuery = item.title,
                                                    autoOpenSingleExact = true,
                                                ),
                                            )
                                        },
                                    ) {
                                        Text(stringResource(MR.strings.verse_import_search))
                                    }
                                }
                            }
                        }
                        if (current.report.failures.isNotEmpty()) {
                            item {
                                SectionCard(titleRes = MR.strings.verse_import_failed_title) {
                                    current.report.failures.forEach { failure ->
                                        Text(
                                            text = failureText(failure),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item { Box(modifier = Modifier.padding(MaterialTheme.padding.medium)) }
            }
        }
    }

    @Composable
    private fun LazyItemScope.PreviewCard(preview: ImportPreview) {
        SectionCard(titleRes = MR.strings.verse_import_preview) {
            Text(
                text = stringResource(
                    MR.strings.verse_import_preview_works,
                    preview.workCount,
                    preview.readCount,
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(
                    MR.strings.verse_import_preview_detail,
                    preview.mangaCount,
                    preview.animeCount,
                    preview.categoryCount,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(MR.strings.verse_import_matched, preview.matchedCount),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (preview.needsSourceCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_needs_source,
                        preview.needsSourceCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (preview.duplicateCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_duplicates,
                        preview.duplicateCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (preview.seasonCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_preview_seasons,
                        preview.seasonCount,
                        preview.totalCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (preview.mergedIntoExistingCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_preview_merged,
                        preview.mergedIntoExistingCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (preview.orphanSeasonCount > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_preview_orphan_seasons,
                        preview.orphanSeasonCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    @Composable
    private fun failureText(failure: ImportFailure): String {
        val reason = stringResource(
            when (failure.reason) {
                ImportFailureReason.GENERIC -> MR.strings.verse_import_failure_generic

                ImportFailureReason.MANGA_CATEGORIES,
                ImportFailureReason.ANIME_CATEGORIES,
                -> MR.strings.verse_import_failure_categories

                ImportFailureReason.ORPHAN_SEASON ->
                    MR.strings.verse_import_failure_orphan_season
            },
        )
        return if (failure.title.isBlank()) reason else "${failure.title} — $reason"
    }

    @Composable
    private fun LazyItemScope.ReportCard(report: ImportReport) {
        SectionCard(
            titleRes = if (report.cancelled) {
                MR.strings.verse_import_cancelled
            } else {
                MR.strings.verse_import_done
            },
        ) {
            Text(
                text = stringResource(
                    MR.strings.verse_import_report,
                    report.imported,
                    report.skippedExisting + report.skippedFileDuplicates,
                    report.failed,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (report.mergedIntoExisting > 0) {
                Text(
                    text = stringResource(
                        MR.strings.verse_import_report_merged,
                        report.mergedIntoExisting,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    @Composable
    private fun PolicyRow(
        title: String,
        info: String,
        selected: Boolean,
        onClick: () -> Unit,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

class ImportLibraryScreenModel(
    private val context: Context,
) : StateScreenModel<ImportLibraryScreenModel.State>(State.Idle) {

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data class Error(val messageRes: StringResource) : State
        data class Preview(
            val preview: ImportPreview,
            val policy: ImportConflictPolicy = ImportConflictPolicy.MERGE_FURTHEST,
            val warningRes: StringResource? = null,
        ) : State
        data class Importing(val done: Int, val total: Int, val currentTitle: String) : State
        data class Done(val report: ImportReport) : State
    }

    private val importer = LibraryImporter(context)
    private val aniListClient = AniListPublicListClient()
    private var backup: Backup? = null
    private var importJob: Job? = null

    fun loadBackupFile(uri: android.net.Uri) {
        mutableState.value = State.Loading
        screenModelScope.launch {
            try {
                val loaded = importer.loadBackup(uri)
                showPreview(loaded)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.value = State.Error(MR.strings.verse_import_error_file)
            }
        }
    }

    fun loadAniList(username: String) {
        mutableState.value = State.Loading
        screenModelScope.launch {
            try {
                when (val result = aniListClient.fetch(username)) {
                    is AniListPublicListClient.Result.Success -> showPreview(
                        result.backup,
                        // Name the failed side's real error in the
                        // partial warning instead of a generic note.
                        warningRes = when (result.partialError) {
                            AniListFetchError.USER_NOT_FOUND ->
                                MR.strings.verse_import_error_user_not_found

                            AniListFetchError.PRIVATE_LIST ->
                                MR.strings.verse_import_error_private_list

                            AniListFetchError.RATE_LIMITED ->
                                MR.strings.verse_import_error_rate_limited

                            AniListFetchError.SERVER ->
                                MR.strings.verse_import_error_server

                            AniListFetchError.NETWORK ->
                                MR.strings.verse_import_error_network

                            null -> if (result.partial) {
                                MR.strings.verse_import_anilist_partial
                            } else {
                                null
                            }
                        },
                    )

                    AniListPublicListClient.Result.UserNotFound ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_error_user_not_found)

                    AniListPublicListClient.Result.PrivateList ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_error_private_list)

                    AniListPublicListClient.Result.EmptyList ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_empty)

                    AniListPublicListClient.Result.RateLimited ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_error_rate_limited)

                    AniListPublicListClient.Result.ServerError ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_error_server)

                    AniListPublicListClient.Result.NetworkError ->
                        mutableState.value =
                            State.Error(MR.strings.verse_import_error_network)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.value = State.Error(MR.strings.verse_import_error_network)
            }
        }
    }

    private suspend fun showPreview(loaded: Backup, warningRes: StringResource? = null) {
        val preview = try {
            importer.preview(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableState.value = State.Error(MR.strings.verse_import_error_preview)
            return
        }
        if (preview.workCount == 0 && preview.orphanSeasonCount == 0) {
            mutableState.value = State.Error(MR.strings.verse_import_empty)
            return
        }
        backup = loaded
        mutableState.value = State.Preview(preview, warningRes = warningRes)
    }

    fun reset() {
        backup = null
        mutableState.value = State.Idle
    }

    fun setPolicy(policy: ImportConflictPolicy) {
        mutableState.update { state ->
            if (state is State.Preview) state.copy(policy = policy) else state
        }
    }

    fun startImport() {
        val current = state.value as? State.Preview ?: return
        val loaded = backup ?: return
        if (importJob?.isActive == true) return
        mutableState.value = State.Importing(0, current.preview.workCount, "")
        importJob = screenModelScope.launch {
            try {
                // importer.import returns its cancelled report
                // normally, so Done is reached with honest counts.
                val report = importer.import(
                    loaded,
                    current.preview,
                    current.policy,
                ) { done, total, title ->
                    mutableState.value = State.Importing(done, total, title)
                }
                mutableState.value = State.Done(report)
            } catch (e: CancellationException) {
                // Belt and braces: a cancellation must never
                // freeze the screen on Importing.
                mutableState.value = State.Done(
                    ImportReport(
                        imported = 0,
                        skippedExisting = 0,
                        skippedFileDuplicates = 0,
                        cancelled = true,
                        failures = emptyList(),
                        needsSource = emptyList(),
                    ),
                )
            } finally {
                importJob = null
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
    }
}
