package eu.kanade.tachiyomi.ui.download

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.ui.reader.translate.TranslateQueueManager
import eu.kanade.tachiyomi.ui.reader.translate.TranslatedOfflineReaderActivity
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_panel_adult_gate
import tachiyomi.i18n.verse_translate_delete_download
import tachiyomi.i18n.verse_translate_downloaded_empty
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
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
        EmptyScreen(
            stringRes = MR.strings.verse_translate_downloaded_empty,
            modifier = modifier.fillMaxSize().padding(contentPadding),
        )
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection) + VerseSpacing.screen,
            end = contentPadding.calculateEndPadding(layoutDirection) + VerseSpacing.screen,
            top = contentPadding.calculateTopPadding() + VerseSpacing.md,
            bottom = contentPadding.calculateBottomPadding() + VerseSpacing.lg,
        ),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        items(records, key = { it.registryKey }) { record ->
            // Explicit hentai only: masked + unopenable below ALL;
            // mature/unknown records render and open normally.
            // Delete stays available either way.
            val masked = record.isAdult && !showAdult
            Surface(
                shape = RoundedCornerShape(VerseRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainer,
                onClick = {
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
                enabled = !masked,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    modifier = Modifier.padding(
                        start = VerseSpacing.lg,
                        end = VerseSpacing.sm,
                        top = VerseSpacing.md,
                        bottom = VerseSpacing.md,
                    ),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (masked) {
                                stringResource(MR.strings.verse_panel_adult_gate)
                            } else {
                                record.workTitle
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!masked) {
                            Text(
                                text = record.chapterName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        ) {
                            Pill(
                                text = languageDisplayName(record.targetLang),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                style = MaterialTheme.typography.bodyMedium,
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
                    }
                    IconButton(onClick = { queueManager.deleteDownloaded(record) }) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(
                                MR.strings.verse_translate_delete_download,
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
