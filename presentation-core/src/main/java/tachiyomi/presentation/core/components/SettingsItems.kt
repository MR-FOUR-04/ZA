package tachiyomi.presentation.core.components

import android.view.MotionEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.AddCircle
import androidx.compose.material.icons.outlined.RemoveCircle
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.DisabledByDefault
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import dev.icerock.moko.resources.StringResource
import kotlinx.coroutines.delay
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.toggle
import tachiyomi.i18n.MR
import tachiyomi.i18n.not_selected
import tachiyomi.i18n.selected
import tachiyomi.i18n.sort_direction_ascending
import tachiyomi.i18n.sort_direction_descending
import tachiyomi.i18n.verse_work_filter_exclude
import tachiyomi.i18n.verse_work_filter_include
import tachiyomi.presentation.core.components.material.DISABLED_ALPHA
import tachiyomi.presentation.core.components.material.Slider
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.theme.header
import tachiyomi.presentation.core.util.collectAsState

object SettingsItemsPaddings {
    val Horizontal = 24.dp
    val Vertical = 10.dp
}

@Composable
fun HeadingItem(
    labelRes: StringResource,
) {
    HeadingItem(stringResource(labelRes))
}

@Composable
fun HeadingItem(
    text: String,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.header,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SettingsItemsPaddings.Horizontal,
                vertical = SettingsItemsPaddings.Vertical,
            ),
    )
}

@Composable
fun IconItem(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    BaseSettingsItem(
        label = label,
        widget = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        onClick = onClick,
    )
}

@Composable
fun SortItem(
    label: String,
    sortDescending: Boolean?,
    onClick: () -> Unit,
) {
    val arrowIcon = when (sortDescending) {
        true -> Icons.Default.ArrowDownward
        false -> Icons.Default.ArrowUpward
        null -> null
    }
    // The arrow alone cannot tell a TalkBack user ascending
    // from descending from not sorted, so the row carries
    // the direction in words; the icon stays decorative.
    val stateText = stringResource(
        when (sortDescending) {
            true -> MR.strings.sort_direction_descending
            false -> MR.strings.sort_direction_ascending
            null -> MR.strings.not_selected
        },
    )

    BaseSortItem(
        label = label,
        icon = arrowIcon,
        onClick = onClick,
        stateDescription = stateText,
    )
}

@Composable
fun BaseSortItem(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    stateDescription: String? = null,
) {
    // Direct callers (the library Random row) show state by
    // icon presence alone, so default to Selected/Not
    // selected words; SortItem passes its direction words.
    val stateText = stateDescription ?: stringResource(
        if (icon != null) MR.strings.selected else MR.strings.not_selected,
    )
    BaseSettingsItem(
        label = label,
        widget = {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                Spacer(modifier = Modifier.size(24.dp))
            }
        },
        onClick = onClick,
        stateSemantics = { this.stateDescription = stateText },
    )
}

@Composable
fun CheckboxItem(
    label: String,
    pref: Preference<Boolean>,
) {
    val checked by pref.collectAsState()
    CheckboxItem(
        label = label,
        checked = checked,
        onClick = { pref.toggle() },
    )
}

@Composable
fun CheckboxItem(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    BaseSettingsItem(
        label = label,
        widget = {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
            )
        },
        onClick = onClick,
        // The checkbox itself takes no callback (the row owns
        // the click), so the row states the checked state
        // explicitly for TalkBack instead of relying on the
        // widget's null-callback semantics surviving the merge.
        role = Role.Checkbox,
        stateSemantics = { toggleableState = ToggleableState(checked) },
    )
}

@Composable
fun RadioItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    BaseSettingsItem(
        label = label,
        widget = {
            RadioButton(
                selected = selected,
                onClick = null,
            )
        },
        onClick = onClick,
        // Same null-callback shape as CheckboxItem: the row
        // states the selected state explicitly for TalkBack.
        role = Role.RadioButton,
        stateSemantics = { this.selected = selected },
    )
}

@Composable
fun SliderItem(
    value: Int,
    valueRange: IntProgression,
    label: String,
    onChange: (Int) -> Unit,
    steps: Int = with(valueRange) { (last - first) - 1 },
    valueText: String = value.toString(),
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    pillColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    BaseSliderItem(
        value = value,
        valueRange = valueRange,
        steps = steps,
        label = label,
        valueText = valueText,
        onChange = onChange,
        labelStyle = labelStyle,
        pillColor = pillColor,
        modifier = Modifier.padding(
            horizontal = SettingsItemsPaddings.Horizontal,
            vertical = SettingsItemsPaddings.Vertical,
        ),
    )
}

@Composable
fun BaseSliderItem(
    value: Int,
    valueRange: IntProgression,
    label: String,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = with(valueRange) { (last - first) - 1 },
    valueText: String = value.toString(),
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    pillColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        // The pill text is measured against the real row:
        // uncapped beside the weighted label, a long value
        // ("10 pages" in some locales) was squeezed into
        // what the row left it and clipped glyphs on its
        // single capped line. The plan keeps the pill whole
        // beside a label column of at least 140dp, capping
        // the pill so its text wraps, and stacks the pill
        // under the label where even the capped split
        // breaks a word. TalkBack order is label, then
        // pill, in both shapes.
        BoxWithConstraints {
            val pillStyle = MaterialTheme.typography.bodyMedium
            val density = LocalDensity.current
            val layoutDirection = LocalLayoutDirection.current
            val measurer = rememberTextMeasurer()
            val plan = remember(
                label,
                valueText,
                labelStyle,
                pillStyle,
                maxWidth,
                measurer,
                density.density,
                density.fontScale,
                layoutDirection,
            ) {
                sliderHeaderPlan(
                    measurer = measurer,
                    density = density,
                    layoutDirection = layoutDirection,
                    label = label,
                    labelStyle = labelStyle,
                    valueText = valueText,
                    pillStyle = pillStyle,
                    rowWidth = maxWidth,
                )
            }
            if (plan.stacked) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = label,
                        style = labelStyle,
                    )
                    Pill(
                        text = valueText,
                        modifier = Modifier.widthIn(max = plan.pillMaxWidth),
                        style = pillStyle,
                        color = pillColor,
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    Text(
                        text = label,
                        style = labelStyle,
                        modifier = Modifier.weight(1f),
                    )
                    Pill(
                        text = valueText,
                        modifier = Modifier.widthIn(max = plan.pillMaxWidth),
                        style = pillStyle,
                        color = pillColor,
                    )
                }
            }
        }

        Slider(
            value = value,
            onValueChange = f@{
                if (it == value) return@f
                onChange(it)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            },
            valueRange = valueRange,
            steps = steps,
        )
    }
}

/** How a slider header lays out: stacked, or side by side under a pill cap. */
private class SliderHeaderPlan(
    val stacked: Boolean,
    val pillMaxWidth: Dp,
)

/**
 * Measures the real label and pill text and picks the
 * shape where both stay intact: side by side with the
 * pill at natural width when the label still fits whole
 * beside it, side by side with the pill capped so the
 * label keeps a 140dp column when the capped split keeps
 * both whole, stacked otherwise. The pill wraps under
 * its cap, so no glyph is clipped in any shape; an
 * unbounded row (no call site has one) keeps the old
 * uncapped shape.
 */
private fun sliderHeaderPlan(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    label: String,
    labelStyle: TextStyle,
    valueText: String,
    pillStyle: TextStyle,
    rowWidth: Dp,
): SliderHeaderPlan {
    if (!rowWidth.isFinite) {
        return SliderHeaderPlan(stacked = false, pillMaxWidth = Dp.Infinity)
    }
    val rowPx = with(density) { rowWidth.roundToPx() }
    val spacingPx = with(density) { 8.dp.roundToPx() }
    // Pill chrome around its text: the 4dp start padding
    // plus 6dp of box padding on both sides.
    val chromePx = with(density) { 16.dp.roundToPx() }
    val labelFloorPx = with(density) { 140.dp.roundToPx() }
    val pillTextPx = measurer.measure(
        text = AnnotatedString(valueText),
        style = pillStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val labelPx = measurer.measure(
        text = AnnotatedString(label),
        style = labelStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    fun fits(text: String, style: TextStyle, widthPx: Int): Boolean {
        return sliderTextFits(measurer, density, layoutDirection, text, style, widthPx, 3)
    }

    // A label that fits on one line needs no floor: the
    // floor only guards a label forced to wrap.
    fun labelFits(widthPx: Int): Boolean {
        val floorOk = widthPx >= labelFloorPx || labelPx <= widthPx
        return floorOk && fits(label, labelStyle, widthPx)
    }
    val naturalLabelPx = rowPx - spacingPx - (pillTextPx + chromePx)
    if (naturalLabelPx > 0 && labelFits(naturalLabelPx)) {
        return SliderHeaderPlan(stacked = false, pillMaxWidth = Dp.Infinity)
    }
    val capPx = rowPx - spacingPx - labelFloorPx
    val cappedFits = capPx > chromePx &&
        fits(valueText, pillStyle, capPx - chromePx) &&
        labelFits(labelFloorPx)
    return if (cappedFits) {
        SliderHeaderPlan(
            stacked = false,
            pillMaxWidth = with(density) { capPx.toDp() },
        )
    } else {
        SliderHeaderPlan(stacked = true, pillMaxWidth = rowWidth)
    }
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines]
 * lines with no word broken: the wrapped line count covers
 * overflow, and the widest unbreakable segment (split after
 * spaces, hyphens and slashes, where line breaking may
 * split) covers mid-word breaks the line count hides.
 * Scripts without spaces read as one segment and fail safe
 * toward stacking.
 */
private fun sliderTextFits(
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
    return text.split(SLIDER_SEGMENT_REGEX).all { segment ->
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
private val SLIDER_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

@Composable
@PreviewLightDark
fun SliderItemPreview() {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        var value by remember { mutableIntStateOf(0) }
        Surface {
            SliderItem(
                value = value,
                valueRange = 0..10,
                label = "Item per row",
                valueText = if (value == 0) "Auto" else value.toString(),
                onChange = { value = it },
            )
        }
    }
}

@Composable
fun SelectItem(
    label: String,
    options: Array<out Any?>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .padding(
                    horizontal = SettingsItemsPaddings.Horizontal,
                    vertical = SettingsItemsPaddings.Vertical,
                ),
            label = { Text(text = label) },
            value = options[selectedIndex].toString(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(
                    expanded = expanded,
                )
            },
            colors = ExposedDropdownMenuDefaults.textFieldColors(),
        )

        ExposedDropdownMenu(
            modifier = Modifier.exposedDropdownSize(),
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEachIndexed { index, text ->
                DropdownMenuItem(
                    text = { Text(text.toString()) },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
fun TriStateItem(
    label: String,
    state: TriState,
    enabled: Boolean = true,
    onClick: ((TriState) -> Unit)?,
) {
    // The icon alone cannot tell a TalkBack user include from
    // exclude from off, so the row carries the state in words:
    // the same Include/Exclude/Not selected triad the
    // TriStateListDialog rows announce.
    val stateText = stringResource(
        when (state) {
            TriState.DISABLED -> MR.strings.not_selected
            TriState.ENABLED_IS -> MR.strings.verse_work_filter_include
            TriState.ENABLED_NOT -> MR.strings.verse_work_filter_exclude
        },
    )
    Row(
        modifier = Modifier
            .triStateToggleable(
                state = when (state) {
                    TriState.DISABLED -> ToggleableState.Off
                    TriState.ENABLED_IS -> ToggleableState.On
                    TriState.ENABLED_NOT -> ToggleableState.Indeterminate
                },
                enabled = enabled && onClick != null,
                role = Role.Checkbox,
                onClick = {
                    when (state) {
                        TriState.DISABLED -> onClick?.invoke(TriState.ENABLED_IS)
                        TriState.ENABLED_IS -> onClick?.invoke(TriState.ENABLED_NOT)
                        TriState.ENABLED_NOT -> onClick?.invoke(TriState.DISABLED)
                    }
                },
            )
            .semantics { stateDescription = stateText }
            .fillMaxWidth()
            // Floor at the 48dp touch target: icon + one
            // 21dp line + padding measured only 44dp.
            .heightIn(min = 48.dp)
            .padding(
                horizontal = SettingsItemsPaddings.Horizontal,
                vertical = SettingsItemsPaddings.Vertical,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.large),
    ) {
        val stateAlpha = if (enabled && onClick != null) 1f else DISABLED_ALPHA

        Icon(
            imageVector = when (state) {
                TriState.DISABLED -> Icons.Rounded.CheckBoxOutlineBlank
                TriState.ENABLED_IS -> Icons.Rounded.CheckBox
                TriState.ENABLED_NOT -> Icons.Rounded.DisabledByDefault
            },
            contentDescription = null,
            tint = if (!enabled || state == TriState.DISABLED) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = stateAlpha)
            } else {
                when (onClick) {
                    null -> MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
                    else -> MaterialTheme.colorScheme.primary
                }
            },
        )
        // Weighted so the label wraps inside the width the
        // icon leaves it instead of painting past the row
        // edge and losing glyphs in filter dialogs.
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = stateAlpha),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun <T> SelectItem(
    label: String,
    options: Array<T>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
    toString: (T) -> String = { it.toString() },
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        modifier = modifier,
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .padding(
                    horizontal = SettingsItemsPaddings.Horizontal,
                    vertical = SettingsItemsPaddings.Vertical,
                ),
            label = { Text(text = label) },
            value = toString(options[selectedIndex]),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(
                    expanded = expanded,
                )
            },
            colors = ExposedDropdownMenuDefaults.textFieldColors(),
        )

        ExposedDropdownMenu(
            modifier = Modifier.exposedDropdownSize(),
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(toString(option)) },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
fun RepeatingIconButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    maxDelayMillis: Long = 750,
    minDelayMillis: Long = 5,
    delayDecayFactor: Float = .25f,
    content: @Composable () -> Unit,
) {
    val currentClickListener by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }

    IconButton(
        modifier = modifier.pointerInteropFilter {
            pressed = when (it.action) {
                MotionEvent.ACTION_DOWN -> true
                else -> false
            }

            true
        },
        onClick = {},
        enabled = enabled,
        interactionSource = interactionSource,
        content = content,
    )

    LaunchedEffect(pressed, enabled) {
        var currentDelayMillis = maxDelayMillis

        while (enabled && pressed) {
            currentClickListener()
            delay(currentDelayMillis)
            currentDelayMillis =
                (currentDelayMillis - (currentDelayMillis * delayDecayFactor))
                    .toLong().coerceAtLeast(minDelayMillis)
        }
    }
}

@Composable
fun OutlinedNumericChooser(
    label: String,
    placeholder: String,
    suffix: String,
    value: Int,
    step: Int,
    min: Int? = null,
    onValueChanged: (Int) -> Unit,
) {
    var currentValue = value

    val updateValue: (Boolean) -> Unit = {
        currentValue += if (it) step else -step

        if (min != null) currentValue = if (currentValue < min) min else currentValue

        onValueChanged(currentValue)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        RepeatingIconButton(
            onClick = { updateValue(false) },
        ) { Icon(imageVector = Icons.Outlined.RemoveCircle, contentDescription = null) }

        OutlinedTextField(
            value = "%d".format(currentValue),
            modifier = Modifier.widthIn(min = 140.dp),

            onValueChange = {
                // Don't allow multiple decimal points, non-numeric characters, or leading zeros
                currentValue = it.trim().replace(Regex("[^-\\d.]"), "").toIntOrNull()
                    ?: currentValue
                onValueChanged(currentValue)
            },

            label = { Text(text = label) },
            placeholder = { Text(text = placeholder) },
            suffix = { Text(text = suffix) },

            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )

        RepeatingIconButton(
            onClick = { updateValue(true) },
        ) { Icon(imageVector = Icons.Outlined.AddCircle, contentDescription = null) }
    }
}

@Composable
fun TextItem(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SettingsItemsPaddings.Horizontal, vertical = 4.dp),
        label = { Text(text = label) },
        value = value,
        onValueChange = onChange,
        singleLine = true,
    )
}

@Composable
fun SettingsChipRow(
    labelRes: StringResource,
    content: @Composable FlowRowScope.() -> Unit,
) {
    Column {
        HeadingItem(labelRes)
        FlowRow(
            modifier = Modifier.padding(
                start = SettingsItemsPaddings.Horizontal,
                top = 0.dp,
                end = SettingsItemsPaddings.Horizontal,
                bottom = SettingsItemsPaddings.Vertical,
            ),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            content = content,
        )
    }
}

@Composable
fun SettingsIconGrid(labelRes: StringResource, content: LazyGridScope.() -> Unit) {
    Column {
        HeadingItem(labelRes)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(128.dp),
            modifier = Modifier.padding(
                start = SettingsItemsPaddings.Horizontal,
                end = SettingsItemsPaddings.Horizontal,
                bottom = SettingsItemsPaddings.Vertical,
            ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.extraSmall),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
            content = content,
        )
    }
}

@Composable
private fun BaseSettingsItem(
    label: String,
    widget: @Composable RowScope.() -> Unit,
    onClick: () -> Unit,
    role: Role? = null,
    stateSemantics: (SemanticsPropertyReceiver.() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .then(
                if (stateSemantics != null) {
                    Modifier.semantics(mergeDescendants = true, properties = stateSemantics)
                } else {
                    Modifier
                },
            )
            .clickable(role = role, onClick = onClick)
            .fillMaxWidth()
            // Floor at the 48dp touch target: a 24dp icon
            // widget + one 21dp line + padding measured
            // only 44dp (Checkbox/Radio widgets are 48dp
            // and already pass).
            .heightIn(min = 48.dp)
            .padding(
                horizontal = SettingsItemsPaddings.Horizontal,
                vertical = SettingsItemsPaddings.Vertical,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        widget(this)
        // Weighted so the label wraps inside the width the
        // widget leaves it. Unweighted, it was measured at
        // the full row width and painted past the row edge,
        // losing glyphs at the dialog edge on long labels.
        // The row grows instead; every host scrolls or fits
        // the taller row.
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
    }
}
