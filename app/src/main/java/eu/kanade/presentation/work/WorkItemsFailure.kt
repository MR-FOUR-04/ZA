package eu.kanade.presentation.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.tachiyomi.network.HttpException
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.verse_work_find_other_sources
import tachiyomi.i18n.verse_work_items_empty_chapters
import tachiyomi.i18n.verse_work_items_empty_episodes
import tachiyomi.i18n.verse_work_items_load_failed_chapters
import tachiyomi.i18n.verse_work_items_load_failed_episodes
import tachiyomi.i18n.verse_work_source_blocked
import tachiyomi.i18n.verse_work_source_incompatible
import tachiyomi.i18n.verse_work_verify_in_source
import tachiyomi.presentation.core.i18n.stringResource
import java.io.IOException

/**
 * Why a chapter/episode fetch produced nothing usable. Stored in
 * detail state so the list itself can explain the failure with
 * actions, instead of a transient toast over an empty page (the
 * exact state users reported: "فشل في تجاوز Cloudflare" and no
 * chapters, no way forward).
 */
enum class WorkItemsFetchError {
    /** Source is behind a verification check (Cloudflare-style 403/503). */
    SOURCE_BLOCKED,

    /** Transport failure: offline, timeout, DNS, connection reset. */
    NETWORK,

    /** Fetch succeeded but the source returned zero chapters/episodes. */
    EMPTY,

    /** Source changed its page protection; installed extension cannot read it yet. */
    SOURCE_INCOMPATIBLE,

    /** Anything else the source/extension threw. */
    GENERIC,
}

/**
 * Classifies a chapter/episode fetch failure. Walks the cause chain
 * because the Cloudflare interceptor wraps its failure in an
 * [IOException] whose message is the localized bypass-failure text,
 * and extensions often wrap again.
 */
fun classifyWorkItemsFetchError(error: Throwable): WorkItemsFetchError {
    var current: Throwable? = error
    var sawNetwork = false
    while (current != null) {
        val name = current.javaClass.simpleName
        val message = current.message.orEmpty()
        when {
            name == "NoChaptersException" || name == "NoEpisodesException" ||
                name == "NoSeasonsException" -> return WorkItemsFetchError.EMPTY

            message.contains("encryption protocol", ignoreCase = true) ||
                message.contains("chapter encryption", ignoreCase = true) ||
                message.contains("unsupported encryption", ignoreCase = true) -> {
                return WorkItemsFetchError.SOURCE_INCOMPATIBLE
            }

            message.contains("cloudflare", ignoreCase = true) -> {
                return WorkItemsFetchError.SOURCE_BLOCKED
            }

            current is HttpException && current.code in listOf(403, 503) -> {
                return WorkItemsFetchError.SOURCE_BLOCKED
            }

            current is IOException -> sawNetwork = true
        }
        current = current.cause
    }
    return if (sawNetwork) WorkItemsFetchError.NETWORK else WorkItemsFetchError.GENERIC
}

/**
 * In-list failure/empty state for chapters and episodes: plain-words
 * explanation, Retry, optional user-completed verification in the
 * in-app WebView (only for [WorkItemsFetchError.SOURCE_BLOCKED] when
 * the caller can open the source page), and find-in-other-sources.
 * The verification is always completed by the user themselves; the
 * app never solves challenges for them.
 */
@Composable
fun WorkItemsFailureState(
    error: WorkItemsFetchError,
    isManga: Boolean,
    isRefreshing: Boolean,
    onRetry: () -> Unit,
    onFindInOtherSources: () -> Unit,
    onVerifyInSource: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val message = when (error) {
        WorkItemsFetchError.SOURCE_BLOCKED -> stringResource(MR.strings.verse_work_source_blocked)

        WorkItemsFetchError.SOURCE_INCOMPATIBLE ->
            stringResource(MR.strings.verse_work_source_incompatible)

        WorkItemsFetchError.EMPTY -> stringResource(
            if (isManga) {
                MR.strings.verse_work_items_empty_chapters
            } else {
                MR.strings.verse_work_items_empty_episodes
            },
        )

        WorkItemsFetchError.NETWORK, WorkItemsFetchError.GENERIC -> stringResource(
            if (isManga) {
                MR.strings.verse_work_items_load_failed_chapters
            } else {
                MR.strings.verse_work_items_load_failed_episodes
            },
        )
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (error == WorkItemsFetchError.SOURCE_BLOCKED && onVerifyInSource != null) {
            VerseSecondaryButton(
                text = stringResource(MR.strings.verse_work_verify_in_source),
                onClick = onVerifyInSource,
                icon = Icons.Outlined.VerifiedUser,
                enabled = !isRefreshing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VerseSecondaryButton(
            text = stringResource(MR.strings.action_retry),
            onClick = onRetry,
            icon = Icons.Filled.Refresh,
            enabled = !isRefreshing,
            modifier = Modifier.fillMaxWidth(),
        )
        VerseSecondaryButton(
            text = stringResource(MR.strings.verse_work_find_other_sources),
            onClick = onFindInOtherSources,
            icon = Icons.Filled.Search,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
