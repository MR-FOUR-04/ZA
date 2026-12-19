package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.ThemeMode
import tachiyomi.i18n.MR
import tachiyomi.i18n.theme_dark
import tachiyomi.i18n.theme_light
import tachiyomi.i18n.theme_system
import tachiyomi.presentation.core.i18n.stringResource

private val options = mapOf(
    ThemeMode.SYSTEM to MR.strings.theme_system,
    ThemeMode.LIGHT to MR.strings.theme_light,
    ThemeMode.DARK to MR.strings.theme_dark,
)

@Composable
internal fun AppThemeModePreferenceWidget(
    value: ThemeMode,
    onItemClick: (ThemeMode) -> Unit,
) {
    BasePreferenceWidget(
        subcomponent = {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PrefsHorizontalPadding),
            ) {
                val labels = options.mapValues { stringResource(it.value) }
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.labelLarge
                val density = LocalDensity.current
                // Checked segment text width: segment minus content padding
                // (12dp x2) and the checkmark slot (18dp icon + 8dp spacing).
                val stacked = remember(maxWidth, labels, style, density) {
                    val availPx = with(density) {
                        (maxWidth / options.size - 50.dp).roundToPx()
                    }
                    labels.values.any { label ->
                        measurer.measure(
                            text = AnnotatedString(label),
                            style = style,
                            constraints = Constraints(maxWidth = availPx),
                        ).lineCount > 2
                    }
                }
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.onEach { (mode, _) ->
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SegmentedButton(
                                    selected = mode == value,
                                    onClick = { onItemClick(mode) },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(labels.getValue(mode))
                                }
                            }
                        }
                    }
                } else {
                    MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        options.onEachIndexed { index, (mode, _) ->
                            SegmentedButton(
                                checked = mode == value,
                                onCheckedChange = { onItemClick(mode) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index,
                                    options.size,
                                ),
                            ) {
                                Text(labels.getValue(mode))
                            }
                        }
                    }
                }
            }
        },
    )
}
