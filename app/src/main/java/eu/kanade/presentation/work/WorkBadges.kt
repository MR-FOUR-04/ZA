package eu.kanade.presentation.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseRadius
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.work_type_anime
import tachiyomi.i18n.work_type_manga
import tachiyomi.i18n.work_type_manhua
import tachiyomi.i18n.work_type_manhwa
import tachiyomi.i18n.work_type_novel
import tachiyomi.i18n.work_type_other
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Type badge shown on unified surfaces: Anime / Manga / Manhwa / Manhua /
 * Novel. Neutral Raised pill: type is information, not an action, so
 * gold stays reserved for action/active/rating/progress (DESIGN.md §8).
 */
@Composable
fun WorkTypeBadge(
    type: WorkType,
    modifier: Modifier = Modifier,
) {
    Text(
        text = workTypeLabel(type),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(VerseRadius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 6.dp, vertical = 3.dp),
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
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .clip(RoundedCornerShape(VerseRadius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 6.dp, vertical = 3.dp),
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
