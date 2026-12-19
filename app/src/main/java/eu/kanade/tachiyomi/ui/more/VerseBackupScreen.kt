package eu.kanade.tachiyomi.ui.more

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date

/**
 * Backup in plain words: one sentence, when the last backup happened,
 * and two actions. What a backup contains, how often it runs on its
 * own, cache and library export are decided by the app and live under
 * Advanced (the legacy data screen) for people who go looking.
 */
class VerseBackupScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }
        val backupPreferences = remember { Injekt.get<BackupPreferences>() }

        val lastAutoBackup by backupPreferences.lastAutoBackupTimestamp().collectAsState()
        val lastManualBackup by backupPreferences.lastManualBackupTimestamp().collectAsState()
        val lastBackup = maxOf(lastAutoBackup, lastManualBackup)
        val backupStartedText = stringResource(MR.strings.verse_backup_started)

        val createBackupFile = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("application/*"),
        ) { uri ->
            if (uri != null) {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                BackupCreateJob.startNow(context, uri, BackupOptions())
                scope.launch { snackbarHostState.showSnackbar(backupStartedText) }
            }
        }

        val chooseBackupFile = rememberLauncherForActivityResult(
            object : ActivityResultContracts.GetContent() {
                override fun createIntent(context: Context, input: String): Intent {
                    val intent = super.createIntent(context, input)
                    return Intent.createChooser(
                        intent,
                        context.stringResource(MR.strings.file_select_backup),
                    )
                }
            },
        ) { uri ->
            if (uri == null) {
                context.toast(MR.strings.file_null_uri_error)
            } else {
                // The plain restore screen: one sentence, the
                // picked file, one Restore button. The technical
                // legacy screen stays reachable under Advanced.
                navigator.push(VerseRestoreScreen(uri.toString()))
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.label_backup),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                                text = stringResource(MR.strings.verse_backup_sentence),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = if (lastBackup > 0L) {
                                    stringResource(
                                        MR.strings.verse_backup_last,
                                        DateFormat.getDateTimeInstance(
                                            DateFormat.SHORT,
                                            DateFormat.SHORT,
                                        ).format(Date(lastBackup)),
                                    )
                                } else {
                                    stringResource(MR.strings.verse_backup_never)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            VersePrimaryButton(
                                text = stringResource(MR.strings.verse_backup_now),
                                onClick = {
                                    if (BackupCreateJob.isManualJobRunning(context)) {
                                        context.toast(MR.strings.backup_in_progress)
                                    } else {
                                        try {
                                            createBackupFile.launch(BackupCreator.getFilename())
                                        } catch (_: ActivityNotFoundException) {
                                            context.toast(MR.strings.file_picker_error)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            VerseSecondaryButton(
                                text = stringResource(MR.strings.pref_restore_backup),
                                onClick = {
                                    if (BackupRestoreJob.isRunning(context)) {
                                        context.toast(MR.strings.restore_in_progress)
                                    } else {
                                        if (DeviceUtil.isMiui &&
                                            DeviceUtil.isMiuiOptimizationDisabled()
                                        ) {
                                            context.toast(MR.strings.restore_miui_warning)
                                        }
                                        try {
                                            chooseBackupFile.launch("*/*")
                                        } catch (_: ActivityNotFoundException) {
                                            context.toast(MR.strings.file_picker_error)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }
}
