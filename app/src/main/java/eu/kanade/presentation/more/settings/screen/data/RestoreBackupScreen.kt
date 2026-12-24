package eu.kanade.presentation.more.settings.screen.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.core.net.toUri
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.AutomaticBackupFile
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
import eu.kanade.tachiyomi.data.backup.knownAutomaticBackupFiles
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_restore
import tachiyomi.i18n.backup_restore_content_full
import tachiyomi.i18n.backup_restore_missing_sources
import tachiyomi.i18n.backup_restore_missing_trackers
import tachiyomi.i18n.file_null_uri_error
import tachiyomi.i18n.file_picker_uri_permission_unsupported
import tachiyomi.i18n.file_select_backup
import tachiyomi.i18n.invalid_backup_file
import tachiyomi.i18n.invalid_backup_file_error
import tachiyomi.i18n.pref_restore_backup
import tachiyomi.i18n.restore_miui_warning
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.components.LazyColumnWithAction
import tachiyomi.presentation.core.components.SectionCard
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

/**
 * Restore from a backup file. [uri] is the file the
 * manual picker already chose, or blank when the screen
 * opens first: either way the automatic backups Verse
 * can still reach are listed for direct selection,
 * because the picker cannot browse the app folder where
 * fallback backups land while the chosen storage folder
 * is unreachable. Selecting any file — listed or picked —
 * runs the same validation, and Restore feeds the same
 * restore job.
 */
class RestoreBackupScreen(
    private val uri: String,
) : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val model = rememberScreenModel { RestoreBackupScreenModel(context, uri) }
        val state by model.state.collectAsState()

        // OpenDocument (not GetContent): the restore runs later in
        // WorkManager from the persisted URI, so the grant must be
        // persistable to survive a reboot in between.
        val chooseBackup = rememberLauncherForActivityResult(
            object : ActivityResultContracts.OpenDocument() {
                override fun createIntent(context: Context, input: Array<String>): Intent {
                    val intent = super.createIntent(context, input)
                    return Intent.createChooser(intent, context.stringResource(MR.strings.file_select_backup))
                }
            },
        ) { picked ->
            if (picked == null) {
                context.toast(MR.strings.file_null_uri_error)
                return@rememberLauncherForActivityResult
            }
            try {
                context.contentResolver.takePersistableUriPermission(
                    picked,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (e: SecurityException) {
                logcat(LogPriority.ERROR, e)
                context.toast(MR.strings.file_picker_uri_permission_unsupported)
            }
            model.selectBackup(picked.toString())
        }

        Scaffold(
            topBar = {
                AppBar(
                    title = stringResource(MR.strings.pref_restore_backup),
                    navigateUp = navigator::pop,
                    scrollBehavior = it,
                )
            },
        ) { contentPadding ->
            LazyColumnWithAction(
                contentPadding = contentPadding,
                actionLabel = stringResource(MR.strings.action_restore),
                actionEnabled = state.canRestore && state.options.canRestore(),
                onClickAction = {
                    model.startRestore()
                    navigator.pop()
                },
            ) {
                if (DeviceUtil.isMiui && DeviceUtil.isMiuiOptimizationDisabled()) {
                    item {
                        WarningBanner(MR.strings.restore_miui_warning)
                    }
                }

                item {
                    SectionCard(titleRes = MR.strings.pref_restore_backup) {
                        if (state.isLoadingBackups) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(MaterialTheme.padding.medium),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                        state.automaticBackups.forEach { backup ->
                            AutomaticBackupRow(
                                backup = backup,
                                selected = backup.uri.toString() == state.selectedUri,
                                onClick = { model.selectBackup(backup.uri.toString()) },
                            )
                        }
                        TextButton(
                            onClick = { chooseBackup.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(MR.strings.file_select_backup))
                        }
                    }
                }

                if (state.isValidating) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(MaterialTheme.padding.large),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                if (state.canRestore) {
                    item {
                        SectionCard {
                            RestoreOptions.options.forEach { option ->
                                LabeledCheckbox(
                                    label = stringResource(option.label),
                                    checked = option.getter(state.options),
                                    onCheckedChange = {
                                        model.toggle(option.setter, it)
                                    },
                                )
                            }
                        }
                    }
                }

                if (state.error != null) {
                    errorMessageItem(state.error)
                }
            }
        }
    }

    @Composable
    private fun AutomaticBackupRow(
        backup: AutomaticBackupFile,
        selected: Boolean,
        onClick: () -> Unit,
    ) {
        val context = LocalContext.current
        val details = listOfNotNull(
            backup.lastModified.takeIf { it > 0L }?.let {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
            },
            Formatter.formatFileSize(context, backup.sizeBytes),
        ).joinToString(" · ")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = MaterialTheme.padding.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = backup.name,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    private fun LazyListScope.errorMessageItem(
        error: Any?,
    ) {
        item {
            SectionCard {
                Column(
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    val msg = buildAnnotatedString {
                        when (error) {
                            is MissingRestoreComponents -> {
                                appendLine(stringResource(MR.strings.backup_restore_content_full))
                                if (error.sources.isNotEmpty()) {
                                    appendLine()
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                        appendLine(stringResource(MR.strings.backup_restore_missing_sources))
                                    }
                                    error.sources.joinTo(
                                        this,
                                        separator = "\n- ",
                                        prefix = "- ",
                                    )
                                }
                                if (error.trackers.isNotEmpty()) {
                                    appendLine()
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                        appendLine(stringResource(MR.strings.backup_restore_missing_trackers))
                                    }
                                    error.trackers.joinTo(
                                        this,
                                        separator = "\n- ",
                                        prefix = "- ",
                                    )
                                }
                            }

                            is InvalidRestore -> {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    appendLine(stringResource(MR.strings.invalid_backup_file))
                                }
                                appendLine(error.uri.toString())

                                appendLine()

                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                    appendLine(stringResource(MR.strings.invalid_backup_file_error))
                                }
                                appendLine(error.message)
                            }

                            else -> {
                                appendLine(error.toString())
                            }
                        }
                    }

                    SelectionContainer {
                        Text(text = msg)
                    }
                }
            }
        }
    }
}

private class RestoreBackupScreenModel(
    private val context: Context,
    initialUri: String,
    private val storageManager: StorageManager = Injekt.get(),
) : StateScreenModel<RestoreBackupScreenModel.State>(
    State(
        selectedUri = initialUri.takeIf { it.isNotBlank() },
        isValidating = initialUri.isNotBlank(),
    ),
) {

    init {
        screenModelScope.launchIO {
            val backups = runCatching { storageManager.knownAutomaticBackupFiles() }
                .getOrDefault(emptyList())
            mutableState.update {
                it.copy(
                    automaticBackups = backups,
                    isLoadingBackups = false,
                )
            }
        }
        if (initialUri.isNotBlank()) {
            // Validation fully decodes the backup (SAF read + gzip +
            // protobuf decode, bounded at 128 MB decompressed). Running it
            // synchronously here blocked the main thread during
            // composition and could ANR on large backups; decode on IO
            // behind the loading state instead.
            screenModelScope.launchIO {
                validate(initialUri)
            }
        }
    }

    fun selectBackup(uriString: String) {
        mutableState.update {
            it.copy(
                selectedUri = uriString,
                error = null,
                canRestore = false,
                isValidating = true,
            )
        }
        screenModelScope.launchIO {
            validate(uriString)
        }
    }

    fun toggle(setter: (RestoreOptions, Boolean) -> RestoreOptions, enabled: Boolean) {
        mutableState.update {
            it.copy(
                options = setter(it.options, enabled),
            )
        }
    }

    fun startRestore() {
        val target = state.value.selectedUri ?: return
        BackupRestoreJob.start(
            context = context,
            uri = target.toUri(),
            options = state.value.options,
        )
    }

    private fun validate(uriString: String) {
        val uri = uriString.toUri()
        val results = try {
            BackupFileValidator(context).validate(uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setError(
                uriString = uriString,
                error = InvalidRestore(uri, e.message.toString()),
                canRestore = false,
            )
            return
        }

        if (results.missingSources.isNotEmpty() || results.missingTrackers.isNotEmpty()) {
            setError(
                uriString = uriString,
                error = MissingRestoreComponents(uri, results.missingSources, results.missingTrackers),
                canRestore = true,
            )
            return
        }

        setError(uriString = uriString, error = null, canRestore = true)
    }

    private fun setError(uriString: String, error: Any?, canRestore: Boolean) {
        mutableState.update {
            // A slower validation for a file the user has
            // since replaced must not overwrite the newer
            // selection's state.
            if (it.selectedUri != uriString) {
                it
            } else {
                it.copy(
                    error = error,
                    canRestore = canRestore,
                    isValidating = false,
                )
            }
        }
    }

    @Immutable
    data class State(
        val selectedUri: String? = null,
        val automaticBackups: List<AutomaticBackupFile> = emptyList(),
        val isLoadingBackups: Boolean = true,
        val error: Any? = null,
        val canRestore: Boolean = false,
        val isValidating: Boolean = false,
        val options: RestoreOptions = RestoreOptions(),
    )
}

private data class MissingRestoreComponents(
    val uri: Uri,
    val sources: List<String>,
    val trackers: List<String>,
)

private data class InvalidRestore(
    val uri: Uri? = null,
    val message: String,
)
