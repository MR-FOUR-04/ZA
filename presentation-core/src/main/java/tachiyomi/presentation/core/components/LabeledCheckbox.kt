package tachiyomi.presentation.core.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import tachiyomi.presentation.core.components.material.padding

@Composable
fun LabeledCheckbox(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // The checkbox itself takes no callback (the row
            // owns the click), so merge the row into one
            // TalkBack stop that states the checked state
            // explicitly instead of leaving the state on a
            // separate widget node.
            .semantics(mergeDescendants = true) {
                toggleableState = ToggleableState(checked)
            }
            .clickable(
                enabled = enabled,
                role = Role.Checkbox,
                onClick = { onCheckedChange(!checked) },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )

        // Weighted so the label wraps inside the width the
        // checkbox leaves it. Unweighted, it was measured at
        // the full row width and painted past the row edge,
        // losing glyphs at the dialog or screen edge on long
        // labels (the MultiSelect dialog rows clipped up to
        // 32dp of text). The row grows instead; every host
        // scrolls or fits the taller row.
        Text(
            text = label,
            modifier = Modifier.weight(1f),
        )
    }
}
