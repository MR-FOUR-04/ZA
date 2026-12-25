package eu.kanade.tachiyomi.ui.reader.translate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.verse_translate_remaining_today
import tachiyomi.i18n.verse_translate_style_dialect
import tachiyomi.i18n.verse_translate_style_formal
import tachiyomi.i18n.verse_translate_title
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

@Composable
fun TranslateLanguageDialog(
    config: ReaderTranslateConfig,
    chaptersRemaining: Int? = null,
    onSelectLanguage: (String) -> Unit,
    onSelectStyle: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(MR.strings.verse_translate_title)) },
        text = {
            Column {
                if (chaptersRemaining != null) {
                    Text(
                        text = stringResource(
                            MR.strings.verse_translate_remaining_today,
                            chaptersRemaining,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(TranslateLogic.offeredLanguages) { lang ->
                        val locale = Locale.forLanguageTag(lang)
                        val displayName = locale.getDisplayLanguage(locale)
                            .replaceFirstChar { it.titlecase(locale) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectLanguage(lang) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = config.targetLang == lang,
                                onClick = { onSelectLanguage(lang) },
                            )
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
                if (config.targetLang == "ar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectStyle("formal") }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = config.style == "formal",
                            onClick = { onSelectStyle("formal") },
                        )
                        Text(
                            text = stringResource(MR.strings.verse_translate_style_formal),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectStyle("dialect") }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = config.style == "dialect",
                            onClick = { onSelectStyle("dialect") },
                        )
                        Text(
                            text = stringResource(MR.strings.verse_translate_style_dialect),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(MR.strings.action_cancel))
            }
        },
    )
}
