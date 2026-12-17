package eu.kanade.presentation.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** Type badge shown on unified surfaces: Anime / Manga / Manhwa / Manhua / Novel. */
@Composable
fun WorkTypeBadge(
    type: WorkType,
    modifier: Modifier = Modifier,
) {
    Text(
        text = workTypeLabel(type),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

/** Source language badge (AR, EN, ...) shown on search result covers. */
@Composable
fun WorkLanguageBadge(
    lang: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = lang.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
fun workTypeLabel(type: WorkType): String = when (type) {
    WorkType.ANIME -> stringResource(MR.strings.work_type_anime)
    WorkType.MANGA -> stringResource(MR.strings.work_type_manga)
    WorkType.MANHWA -> stringResource(MR.strings.work_type_manhwa)
    WorkType.MANHUA -> stringResource(MR.strings.work_type_manhua)
    WorkType.NOVEL -> stringResource(MR.strings.work_type_novel)
    WorkType.OTHER -> stringResource(MR.strings.work_type_other)
}
