package eu.kanade.tachiyomi.ui.recap

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreenModel
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.ai.VerseRecapLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_recap_boundary_episode
import tachiyomi.i18n.verse_recap_card_body
import tachiyomi.i18n.verse_recap_insufficient_title
import tachiyomi.i18n.verse_recap_title
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * "Previously on" entry card on the work detail page (manga + anime).
 * Renders only once the user finished at least one chapter/episode;
 * explicit hentai hides it below ALL, mature/unknown works show it.
 * Self-contained: tapping opens [RecapSheet], so detail
 * integration is one item per layout.
 */
@Composable
fun RecapEntryCard(
    state: MangaScreenModel.State.Success,
    modifier: Modifier = Modifier,
) {
    val input = remember(state.manga.id, state.chapters, state.metadata) {
        recapInputFromDetail(state, sourceIsNsfw = isNsfwSource(state.manga.source))
    }
    RecapEntryCard(input = input, modifier = modifier)
}

/** Anime detail entry; episodes use the same boundary math. */
@Composable
fun RecapEntryCard(
    state: AnimeScreenModel.State.Success,
    modifier: Modifier = Modifier,
) {
    val input = remember(state.anime.id, state.episodes, state.metadata) {
        recapInputFromAnimeDetail(state, sourceIsNsfw = isNsfwSource(state.anime.source))
    }
    RecapEntryCard(input = input, modifier = modifier)
}

@Composable
private fun RecapEntryCard(
    input: RecapWorkInput,
    modifier: Modifier = Modifier,
) {
    val showAdult = rememberShowAdultContent()
    val boundary = VerseRecapLogic.defaultBoundary(input.chapters)
    // Unnumbered library: chapters were read but no numbered boundary
    // exists. The card still shows and the sheet explains the honest
    // insufficient state instead of fabricating a chapter number.
    val unnumberedRead = boundary == null &&
        VerseRecapLogic.availableNumbers(input.chapters).isEmpty()
    // Explicit hentai only hides the card below ALL.
    if (input.readCount < 1 ||
        (boundary == null && !unnumberedRead) ||
        input.adultBlocked(showAdult)
    ) {
        return
    }

    var showSheet by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.sm)
            .clickable { showSheet = true },
    ) {
        Row(
            modifier = Modifier.padding(VerseSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.width(VerseSpacing.md))
                Column {
                    Text(
                        text = stringResource(MR.strings.verse_recap_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (boundary == null) {
                            stringResource(MR.strings.verse_recap_insufficient_title)
                        } else {
                            stringResource(
                                if (input.boundaryKind == "episode") {
                                    MR.strings.verse_recap_boundary_episode
                                } else {
                                    MR.strings.verse_recap_card_body
                                },
                                VerseRecapLogic.formatBoundary(boundary),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showSheet) {
        RecapSheet(input = input, onDismissRequest = { showSheet = false })
    }
}

/**
 * True when [sourceId] belongs to an extension declared NSFW. Alone
 * this never blocks recap; it only feeds the explicit-hentai
 * combination (confirmed metadata isAdult + NSFW source).
 */
private fun isNsfwSource(sourceId: Long): Boolean = try {
    val mangaNsfw = Injekt.get<MangaExtensionManager>()
        .installedExtensionsFlow.value.any { extension ->
            extension.contentWarning == MangaContentWarning.NSFW &&
                extension.sources.any { source ->
                    runCatching { source.id }.getOrNull() == sourceId
                }
        }
    mangaNsfw || Injekt.get<AnimeExtensionManager>()
        .installedExtensionsFlow.value.any { extension ->
            extension.contentWarning == MangaContentWarning.NSFW &&
                extension.sources.any { source ->
                    runCatching { source.id }.getOrNull() == sourceId
                }
        }
} catch (_: Exception) {
    false
}
