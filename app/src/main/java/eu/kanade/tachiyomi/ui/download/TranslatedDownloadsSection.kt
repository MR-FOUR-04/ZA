package eu.kanade.tachiyomi.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.ui.reader.translate.TranslateQueueManager
import eu.kanade.tachiyomi.ui.reader.translate.TranslatedOfflineReaderActivity
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_panel_adult_gate
import tachiyomi.i18n.verse_translate_delete_download
import tachiyomi.i18n.verse_translate_downloaded_empty
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * "Translated" tab of Downloads: chapters downloaded for offline
 * translated reading. Deleting here only frees the downloaded pages
 * (deleteDownloaded); the chapter stays in the work's Translated tab.
 */
@Composable
fun TranslatedDownloadsContent(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val queueManager = remember { Injekt.get<TranslateQueueManager>() }
    val snapshot by queueManager.snapshot.collectAsState()
    val showAdult = rememberShowAdultContent()
    // Re-derive whenever the queue snapshot changes (e.g. after delete).
    val records = remember(snapshot) { queueManager.downloadedRecords() }

    if (records.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize().padding(contentPadding).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(MR.strings.verse_translate_downloaded_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        items(records, key = { it.registryKey }) { record ->
            // Explicit hentai only: masked + unopenable below ALL;
            // mature/unknown records render and open normally.
            // Delete stays available either way.
            val masked = record.isAdult && !showAdult
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !masked) {
                            val dirPath = record.localPath
                            if (!dirPath.isNullOrBlank()) {
                                context.startActivity(
                                    TranslatedOfflineReaderActivity.newIntent(
                                        context = context,
                                        dirPath = dirPath,
                                        title = record.workTitle,
                                        chapterName = record.chapterName,
                                    ),
                                )
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (masked) {
                                stringResource(MR.strings.verse_panel_adult_gate)
                            } else {
                                record.workTitle
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = if (masked) "" else record.chapterName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = Formatter.formatShortFileSize(
                                context,
                                record.sizeBytes.toLong(),
                            ) + " • " + DateFormat.getDateInstance(DateFormat.MEDIUM)
                                .format(Date(record.translatedAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AssistChip(
                        onClick = {},
                        label = { Text(languageDisplayName(record.targetLang)) },
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { queueManager.deleteDownloaded(record) }) {
                        Text(stringResource(MR.strings.verse_translate_delete_download))
                    }
                }
            }
        }
    }
}

private fun languageDisplayName(code: String): String {
    val locale = Locale.forLanguageTag(code)
    return locale.getDisplayLanguage(locale)
        .replaceFirstChar { it.titlecase(locale) }
        .ifBlank { code }
}
