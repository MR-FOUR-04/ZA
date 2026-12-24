package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import eu.kanade.presentation.theme.verseGoldTextColor
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.action_ok
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun EditTextPreferenceWidget(
    title: String,
    subtitle: String?,
    dialogSubtitle: String? = null,
    icon: ImageVector?,
    value: String,
    onConfirm: suspend (String) -> Boolean,
    singleLine: Boolean = true,
    canBeBlank: Boolean = false,
    formatSubtitle: Boolean = true,
    validate: (String) -> Boolean = { true },
    errorMessage: @Composable ((String) -> String)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    var isDialogShown by remember { mutableStateOf(false) }

    TextPreferenceWidget(
        title = title,
        subtitle = if (formatSubtitle) subtitle?.format(value) else subtitle,
        icon = icon,
        onPreferenceClick = { isDialogShown = true },
    )

    if (isDialogShown) {
        val scope = rememberCoroutineScope()
        val onDismissRequest = { isDialogShown = false }
        var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(value))
        }
        AlertDialog(
            onDismissRequest = onDismissRequest,
            text = {
                // The title scrolls with the field instead of
                // sitting in the dialog's title slot: at short
                // heights and large font scales the fixed chrome
                // (the capped title box plus stacked buttons)
                // squeezed the text slot to nothing and clipped
                // the buttons. With the title as the first scroll
                // item the buttons stay pinned and fully visible,
                // and the whole title stays reachable; when
                // everything fits there is no scroll range.
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (dialogSubtitle != null) {
                        Text(
                            text = dialogSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                    OutlinedTextField(
                        value = textFieldValue,
                        onValueChange = { textFieldValue = it },
                        trailingIcon = {
                            if ((textFieldValue.text.isBlank() && !canBeBlank) || !validate(textFieldValue.text)) {
                                Icon(imageVector = Icons.Filled.Error, contentDescription = null)
                            } else {
                                IconButton(onClick = { textFieldValue = TextFieldValue("") }) {
                                    Icon(imageVector = Icons.Filled.Cancel, contentDescription = null)
                                }
                            }
                        },
                        supportingText = {
                            if (!validate(textFieldValue.text) && errorMessage != null) {
                                Text(errorMessage(textFieldValue.text))
                            }
                        },
                        keyboardOptions = keyboardOptions,
                        isError = (textFieldValue.text.isBlank() && !canBeBlank) || !validate(textFieldValue.text),
                        singleLine = singleLine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            properties = DialogProperties(
                usePlatformDefaultWidth = true,
            ),
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    enabled =
                    textFieldValue.text != value &&
                        (textFieldValue.text.isNotBlank() || canBeBlank) &&
                        validate(textFieldValue.text),
                    onClick = {
                        scope.launch {
                            if (onConfirm(textFieldValue.text)) {
                                onDismissRequest()
                            }
                        }
                    },
                ) {
                    Text(text = stringResource(MR.strings.action_ok))
                }
            },
            dismissButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                    onClick = onDismissRequest,
                ) {
                    Text(text = stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}
