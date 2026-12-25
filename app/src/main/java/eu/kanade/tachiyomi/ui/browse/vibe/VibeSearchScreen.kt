package eu.kanade.tachiyomi.ui.browse.vibe

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.SkeletonRow
import eu.kanade.presentation.theme.components.VerseFilterChip
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.components.formatVerseRating
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.presentation.work.workProviderStatusLabel
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import tachiyomi.domain.ai.VerseAiParser
import tachiyomi.domain.ai.VerseVibeSearch
import tachiyomi.domain.entries.anime.model.AnimeCover
import tachiyomi.domain.entries.manga.model.MangaCover
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_ai_error_daily_limit
import tachiyomi.i18n.verse_ai_search_in_sources
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_profile_sign_in_unavailable
import tachiyomi.i18n.verse_profile_signing_in
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.i18n.verse_vibe_clear_recent
import tachiyomi.i18n.verse_vibe_cover_identified
import tachiyomi.i18n.verse_vibe_cover_image_error
import tachiyomi.i18n.verse_vibe_cover_loading
import tachiyomi.i18n.verse_vibe_cover_open
import tachiyomi.i18n.verse_vibe_cover_pick
import tachiyomi.i18n.verse_vibe_cover_subtitle
import tachiyomi.i18n.verse_vibe_cover_title
import tachiyomi.i18n.verse_vibe_cover_unknown
import tachiyomi.i18n.verse_vibe_entry
import tachiyomi.i18n.verse_vibe_entry_subtitle
import tachiyomi.i18n.verse_vibe_error
import tachiyomi.i18n.verse_vibe_hint
import tachiyomi.i18n.verse_vibe_loading
import tachiyomi.i18n.verse_vibe_mood_comedy
import tachiyomi.i18n.verse_vibe_mood_cozy
import tachiyomi.i18n.verse_vibe_mood_dark
import tachiyomi.i18n.verse_vibe_mood_dungeon
import tachiyomi.i18n.verse_vibe_mood_murim
import tachiyomi.i18n.verse_vibe_mood_regression
import tachiyomi.i18n.verse_vibe_mood_revenge
import tachiyomi.i18n.verse_vibe_mood_romance
import tachiyomi.i18n.verse_vibe_mood_villainess
import tachiyomi.i18n.verse_vibe_mood_weak_to_strong
import tachiyomi.i18n.verse_vibe_moods
import tachiyomi.i18n.verse_vibe_no_results
import tachiyomi.i18n.verse_vibe_recent
import tachiyomi.i18n.verse_vibe_results
import tachiyomi.i18n.verse_vibe_retry_after_reset
import tachiyomi.i18n.verse_vibe_search_action
import tachiyomi.i18n.verse_vibe_sign_in_body
import tachiyomi.i18n.verse_vibe_title
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Vibe search: describe the mood/plot in any language (or tap a mood
 * chip) and Verse AI returns ranked picks — candidate cards from the
 * user's own sources/library first, known works beyond them as search
 * picks enriched with AniList cover/score. Cover search identifies a
 * picked cover/panel image and hands the title to unified search.
 */
data class VibeSearchScreen(val coverFirst: Boolean = false) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { VibeSearchScreenModel() }
        val state by screenModel.state.collectAsState()
        val authState by screenModel.authManager.state.collectAsState()
        val context = LocalContext.current
        val isBusy = state.phase == VibeSearchScreenModel.Phase.LOADING ||
            state.coverPhase == VibeSearchScreenModel.CoverPhase.LOADING

        val coverPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri != null) screenModel.identifyCover(context, uri)
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.verse_vibe_title),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            // Gate on auth state alone: after a successful sign-in the
            // phase may still hold SIGN_IN_REQUIRED from the attempt that
            // triggered the gate, and must not keep the user locked out.
            if (authState is VerseAuthState.SignedOut) {
                VibeSignInGate(
                    screenModel = screenModel,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                )
                return@Scaffold
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .imePadding(),
                contentPadding = PaddingValues(bottom = VerseSpacing.xxl),
            ) {
                item(key = "vibe_header") {
                    Column(
                        modifier = Modifier.padding(
                            horizontal = VerseSpacing.screen,
                            vertical = VerseSpacing.md,
                        ),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    ) {
                        Text(
                            text = stringResource(MR.strings.verse_vibe_entry),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(MR.strings.verse_vibe_entry_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = screenModel::updateQuery,
                            placeholder = {
                                Text(stringResource(MR.strings.verse_vibe_hint))
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = verseAccentTextColor(),
                                )
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { screenModel.searchVibe(state.query) },
                            ),
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        VersePrimaryButton(
                            text = stringResource(MR.strings.verse_vibe_search_action),
                            icon = Icons.Outlined.Search,
                            enabled = state.query.isNotBlank() && !isBusy,
                            onClick = { screenModel.searchVibe(state.query) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (coverFirst) {
                    item(key = "vibe_cover_first") {
                        CoverSearchSection(
                            state = state,
                            pickEnabled = !isBusy,
                            onPickImage = {
                                coverPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            },
                            onOpenIdentified = { identified ->
                                navigator.push(
                                    UnifiedSearchScreen(
                                        initialQuery = identified.title,
                                        // Novels/other have no source
                                        // section to auto-open into; land
                                        // on results instead of guessing.
                                        autoOpenSingleExact = identified.type in
                                            setOf("anime", "manga", "manhwa", "manhua"),
                                    ),
                                )
                            },
                        )
                    }
                }

                item(key = "vibe_moods") {
                    MoodChips(
                        enabled = !isBusy,
                        onMoodClick = { mood, label ->
                            screenModel.updateQuery(label)
                            screenModel.searchVibe(mood.query, rememberLabel = label)
                        },
                    )
                }

                if (state.recents.isNotEmpty() &&
                    state.phase != VibeSearchScreenModel.Phase.LOADING
                ) {
                    item(key = "vibe_recents") {
                        RecentsRow(
                            recents = state.recents,
                            enabled = !isBusy,
                            onRecentClick = { recent ->
                                screenModel.updateQuery(recent.label)
                                screenModel.searchVibe(
                                    recent.query,
                                    rememberLabel = recent.label,
                                )
                            },
                            onClear = screenModel::clearRecents,
                        )
                    }
                }

                if (!coverFirst) {
                    item(key = "vibe_cover") {
                        CoverSearchSection(
                            state = state,
                            pickEnabled = !isBusy,
                            onPickImage = {
                                coverPicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            },
                            onOpenIdentified = { identified ->
                                navigator.push(
                                    UnifiedSearchScreen(
                                        initialQuery = identified.title,
                                        // Novels/other have no source
                                        // section to auto-open into; land
                                        // on results instead of guessing.
                                        autoOpenSingleExact = identified.type in
                                            setOf("anime", "manga", "manhwa", "manhua"),
                                    ),
                                )
                            },
                        )
                    }
                }

                when (state.phase) {
                    VibeSearchScreenModel.Phase.LOADING -> {
                        item(key = "vibe_loading") {
                            Column {
                                SectionHeader(
                                    title = stringResource(MR.strings.verse_vibe_loading),
                                )
                                SkeletonRow()
                            }
                        }
                    }

                    VibeSearchScreenModel.Phase.RESULTS -> {
                        item(key = "vibe_results_header") {
                            SectionHeader(
                                title = stringResource(MR.strings.verse_vibe_results),
                            )
                        }
                        items(state.picks, key = { it.key }) { pick ->
                            VibePickCard(
                                pick = pick,
                                onClick = {
                                    val card = pick.card
                                    val localId = card?.localId
                                    when {
                                        localId != null &&
                                            card.type.equals("anime", ignoreCase = true) ->
                                            navigator.push(AnimeScreen(localId))

                                        localId != null ->
                                            navigator.push(MangaScreen(localId))

                                        else -> navigator.push(
                                            UnifiedSearchScreen(
                                                initialQuery = pick.title,
                                                autoOpenSingleExact = true,
                                            ),
                                        )
                                    }
                                },
                                modifier = Modifier.padding(
                                    horizontal = VerseSpacing.screen,
                                    vertical = VerseSpacing.xs,
                                ),
                            )
                        }
                    }

                    VibeSearchScreenModel.Phase.NO_RESULTS -> {
                        item(key = "vibe_no_results") {
                            ErrorState(
                                message = stringResource(MR.strings.verse_vibe_no_results),
                                onRetry = screenModel::retryVibe,
                            )
                        }
                    }

                    VibeSearchScreenModel.Phase.ERROR -> {
                        item(key = "vibe_error") {
                            ErrorState(
                                message = stringResource(MR.strings.verse_vibe_error),
                                onRetry = screenModel::retryVibe,
                            )
                        }
                    }

                    VibeSearchScreenModel.Phase.DAILY_LIMIT -> {
                        item(key = "vibe_daily_limit") {
                            // No immediate retry against the daily
                            // limit: show the reset time and a disabled
                            // retry that only re-arms after it (the
                            // model guards the same rule).
                            var nowMs by remember(state.errorResetAtMs) {
                                mutableLongStateOf(System.currentTimeMillis())
                            }
                            LaunchedEffect(state.errorResetAtMs) {
                                val waitMs = state.errorResetAtMs -
                                    System.currentTimeMillis()
                                if (waitMs > 0) {
                                    delay(waitMs)
                                    nowMs = System.currentTimeMillis()
                                }
                            }
                            val resetPassed = nowMs >= state.errorResetAtMs
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = VerseSpacing.xl,
                                        vertical = VerseSpacing.xxl,
                                    ),
                            ) {
                                Text(
                                    text = stringResource(
                                        MR.strings.verse_ai_error_daily_limit,
                                        VerseAiParser.formatResetTimeLocal(
                                            state.errorResetAtMs,
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                VerseSecondaryButton(
                                    text = stringResource(
                                        MR.strings.verse_vibe_retry_after_reset,
                                    ),
                                    enabled = resetPassed && !isBusy,
                                    onClick = screenModel::retryVibe,
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoodChips(
    enabled: Boolean,
    onMoodClick: (VerseVibeSearch.Mood, String) -> Unit,
) {
    Column {
        SectionHeader(title = stringResource(MR.strings.verse_vibe_moods))
        FlowRow(
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            VerseVibeSearch.Mood.entries.forEach { mood ->
                val label = moodLabel(mood)
                VerseFilterChip(
                    label = label,
                    selected = false,
                    onClick = { onMoodClick(mood, label) },
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun moodLabel(mood: VerseVibeSearch.Mood): String = stringResource(
    when (mood) {
        VerseVibeSearch.Mood.REVENGE -> MR.strings.verse_vibe_mood_revenge
        VerseVibeSearch.Mood.WEAK_TO_STRONG -> MR.strings.verse_vibe_mood_weak_to_strong
        VerseVibeSearch.Mood.REGRESSION -> MR.strings.verse_vibe_mood_regression
        VerseVibeSearch.Mood.VILLAINESS -> MR.strings.verse_vibe_mood_villainess
        VerseVibeSearch.Mood.COZY -> MR.strings.verse_vibe_mood_cozy
        VerseVibeSearch.Mood.DARK -> MR.strings.verse_vibe_mood_dark
        VerseVibeSearch.Mood.COMEDY -> MR.strings.verse_vibe_mood_comedy
        VerseVibeSearch.Mood.ROMANCE -> MR.strings.verse_vibe_mood_romance
        VerseVibeSearch.Mood.DUNGEON -> MR.strings.verse_vibe_mood_dungeon
        VerseVibeSearch.Mood.MURIM -> MR.strings.verse_vibe_mood_murim
    },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentsRow(
    recents: List<VerseVibeSearch.RecentSearch>,
    enabled: Boolean,
    onRecentClick: (VerseVibeSearch.RecentSearch) -> Unit,
    onClear: () -> Unit,
) {
    Column {
        SectionHeader(
            title = stringResource(MR.strings.verse_vibe_recent),
            actionLabel = stringResource(MR.strings.verse_vibe_clear_recent),
            onAction = onClear,
        )
        FlowRow(
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            recents.forEach { recent ->
                VerseFilterChip(
                    label = recent.label,
                    selected = false,
                    onClick = { onRecentClick(recent) },
                    enabled = enabled,
                )
            }
        }
    }
}

@Composable
private fun CoverSearchSection(
    state: VibeSearchScreenModel.State,
    pickEnabled: Boolean,
    onPickImage: () -> Unit,
    onOpenIdentified: (VerseVibeSearch.IdentifiedWork) -> Unit,
) {
    // Re-picking respects the same daily-limit gate as vibe retry:
    // the button stays disabled until the reset, then re-arms itself
    // (the model guards the same rule).
    var nowMs by remember(state.coverErrorResetAtMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(state.coverErrorResetAtMs) {
        val waitMs = state.coverErrorResetAtMs - System.currentTimeMillis()
        if (waitMs > 0) {
            delay(waitMs)
            nowMs = System.currentTimeMillis()
        }
    }
    val coverLimitActive =
        state.coverPhase == VibeSearchScreenModel.CoverPhase.DAILY_LIMIT &&
            nowMs < state.coverErrorResetAtMs
    Column {
        SectionHeader(title = stringResource(MR.strings.verse_vibe_cover_title))
        Surface(
            shape = RoundedCornerShape(VerseRadius.card),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen),
        ) {
            Column(
                modifier = Modifier.padding(VerseSpacing.md),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_vibe_cover_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
                ) {
                    if (state.coverImageUri != null) {
                        AsyncImage(
                            model = state.coverImageUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(56.dp)
                                .height(76.dp)
                                .clip(RoundedCornerShape(VerseRadius.cover)),
                        )
                    }
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.verse_vibe_cover_pick),
                        icon = Icons.Outlined.ImageSearch,
                        enabled = pickEnabled && !coverLimitActive,
                        onClick = onPickImage,
                        modifier = Modifier.weight(1f),
                    )
                }
                when (state.coverPhase) {
                    VibeSearchScreenModel.CoverPhase.LOADING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        ) {
                            CircularProgressIndicator(
                                color = verseAccentTextColor(),
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = stringResource(MR.strings.verse_vibe_cover_loading),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }

                    VibeSearchScreenModel.CoverPhase.IDENTIFIED -> {
                        val identified = state.identified
                        // Post-identification explicit gate: a literal
                        // hentai identification is masked below ALL
                        // (no title, no open action). Unknown/failed
                        // metadata renders normally — mature and
                        // unknown works are allowed.
                        val coverShowAdult = rememberShowAdultContent()
                        // null = verdict still out: below ALL the
                        // title waits, so an explicit identification
                        // never flashes before the mask lands.
                        val coverExplicit by produceState<Boolean?>(
                            initialValue = null,
                            key1 = identified?.title,
                            key2 = identified?.type,
                        ) {
                            val work = identified ?: return@produceState
                            val meta = withContext(Dispatchers.IO) {
                                try {
                                    Injekt.get<WorkMetadataService>().getMetadata(
                                        work.title,
                                        isAnime = work.type.equals(
                                            "anime",
                                            ignoreCase = true,
                                        ),
                                        anilistId = null,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            value = meta != null && AdultPolicy.isExplicitHentai(
                                metadataGenres = meta.genres,
                                metadataIsAdult = meta.isAdult,
                                metadataConfidence = meta.matchConfidence,
                            )
                        }
                        if (identified != null && coverExplicit == null &&
                            !coverShowAdult
                        ) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_vibe_cover_loading,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (identified != null &&
                            coverExplicit == true && !coverShowAdult
                        ) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_vibe_cover_unknown,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (identified != null) {
                            Text(
                                text = stringResource(
                                    MR.strings.verse_vibe_cover_identified,
                                    identified.title,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val identifiedType = WorkType.entries.firstOrNull {
                                it.name.equals(identified.type, ignoreCase = true)
                            }
                            if (identifiedType != null) {
                                Text(
                                    text = workTypeLabel(identifiedType),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = verseAccentTextColor(),
                                )
                            }
                            if (identified.why.isNotBlank()) {
                                Text(
                                    text = identified.why,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            VersePrimaryButton(
                                text = stringResource(MR.strings.verse_vibe_cover_open),
                                icon = Icons.Outlined.Search,
                                onClick = { onOpenIdentified(identified) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    VibeSearchScreenModel.CoverPhase.UNKNOWN -> {
                        Text(
                            text = stringResource(MR.strings.verse_vibe_cover_unknown),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    VibeSearchScreenModel.CoverPhase.IMAGE_ERROR -> {
                        Text(
                            text = stringResource(
                                MR.strings.verse_vibe_cover_image_error,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    VibeSearchScreenModel.CoverPhase.ERROR -> {
                        Text(
                            text = stringResource(MR.strings.verse_vibe_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    VibeSearchScreenModel.CoverPhase.DAILY_LIMIT -> {
                        Text(
                            text = stringResource(
                                MR.strings.verse_ai_error_daily_limit,
                                VerseAiParser.formatResetTimeLocal(
                                    state.coverErrorResetAtMs,
                                ),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    VibeSearchScreenModel.CoverPhase.IDLE -> Unit
                }
            }
        }
    }
}

/** Bounds AniList enrichment across all visible vibe pick cards. */
private val metadataSemaphore = Semaphore(4)

/**
 * Metadata verdict for one pick, explicit-hentai only (owner
 * policy): mature/ecchi/unknown works render below ALL. CARD picks
 * already passed the explicit pool filter, so they render at once
 * and metadata only enriches (a confidence-3 explicit verdict
 * still removes the card below ALL). SEARCH picks have no pool
 * filter, so they wait for the verdict; a failed lookup renders
 * (unknown is allowed), a confirmed explicit pick renders nothing.
 */
private sealed interface VibePickVerdict {
    data object Loading : VibePickVerdict
    data class Loaded(val meta: WorkMetadata) : VibePickVerdict
    data object Failed : VibePickVerdict
}

/**
 * One ranked pick. Candidate cards keep their source cover (loaded
 * with source headers via MangaCover/AnimeCover) and every pick is
 * enriched with AniList metadata for rating/year/type and a cover
 * fallback when it lands.
 */
@Composable
private fun VibePickCard(
    pick: VerseVibeSearch.VibePick,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val card = pick.card
    val showAdult = rememberShowAdultContent()
    val verdict by produceState<VibePickVerdict>(
        initialValue = VibePickVerdict.Loading,
        key1 = pick.key,
        key2 = card?.type,
    ) {
        val service = Injekt.get<WorkMetadataService>()
        val meta = withContext(Dispatchers.IO) {
            // Cap concurrent enrichment: a results page must not fire
            // twenty AniList lookups at once.
            metadataSemaphore.withPermit {
                try {
                    val preferAnime = card?.type.equals("anime", ignoreCase = true)
                    service.getMetadata(pick.title, isAnime = preferAnime, anilistId = null)
                        ?.takeIf { !it.coverUrl.isNullOrBlank() || it.averageScore != null }
                        ?: service.getMetadata(
                            pick.title,
                            isAnime = !preferAnime,
                            anilistId = null,
                        )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
        value = meta?.let(VibePickVerdict::Loaded) ?: VibePickVerdict.Failed
    }

    val loadedMeta = (verdict as? VibePickVerdict.Loaded)?.meta
    val explicit = loadedMeta != null && AdultPolicy.isExplicitHentai(
        metadataGenres = loadedMeta.genres,
        metadataIsAdult = loadedMeta.isAdult,
        metadataConfidence = loadedMeta.matchConfidence,
    )
    if (explicit && !showAdult) return
    if (verdict == VibePickVerdict.Loading && card == null) {
        // SEARCH pick: no pool filter ran, wait for the verdict.
        VibePickPlaceholder(modifier = modifier)
        return
    }
    val meta = loadedMeta

    var sourceCoverFailed by remember(pick.key) { mutableStateOf(false) }
    val hasSourceCover = !card?.thumbnailUrl.isNullOrBlank() && !sourceCoverFailed

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier
                .fillMaxWidth()
                .padding(VerseSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(VerseRadius.cover))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(20.dp),
                )
                when {
                    hasSourceCover && card != null -> {
                        val model: Any = if (card.type.equals("anime", ignoreCase = true)) {
                            AnimeCover(
                                animeId = card.localId ?: -1L,
                                sourceId = card.sourceId,
                                isAnimeFavorite = false,
                                url = card.thumbnailUrl,
                                lastModified = 0L,
                            )
                        } else {
                            MangaCover(
                                mangaId = card.localId ?: -1L,
                                sourceId = card.sourceId,
                                isMangaFavorite = false,
                                url = card.thumbnailUrl,
                                lastModified = 0L,
                            )
                        }
                        AsyncImage(
                            model = model,
                            contentDescription = pick.title,
                            contentScale = ContentScale.Crop,
                            onError = { sourceCoverFailed = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    !meta?.coverUrl.isNullOrBlank() -> {
                        AsyncImage(
                            model = meta?.coverUrl,
                            contentDescription = pick.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = pick.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val typeLabel = meta?.type?.let { workTypeLabel(it) }
                    ?: WorkType.entries.firstOrNull {
                        it.name.equals(card?.type, ignoreCase = true)
                    }?.let { workTypeLabel(it) }
                val rating = formatVerseRating(meta?.averageScore)
                val metaLine = listOfNotNull(
                    rating?.let { "★ $it" },
                    typeLabel,
                    meta?.year?.toString(),
                    // Candidate status arrives as raw English
                    // ("Ongoing"); render the localized label.
                    workProviderStatusLabel(card?.status),
                ).joinToString(" · ")
                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (pick.why.isNotBlank()) {
                    Text(
                        text = pick.why,
                        style = MaterialTheme.typography.bodySmall,
                        color = verseAccentTextColor(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (card == null) {
                    Text(
                        text = stringResource(MR.strings.verse_ai_search_in_sources),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = verseAccentTextColor(),
            )
        }
    }
}

/**
 * Neutral stand-in while a pick's metadata verdict is out (and if it
 * never lands): same footprint as a real card, but no cover, title,
 * why-line or click target — nothing that identifies the work.
 */
@Composable
private fun VibePickPlaceholder(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier
                .fillMaxWidth()
                .padding(VerseSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(VerseRadius.cover))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
        }
    }
}

/** Same sign-in gate contract as the AI tab, scoped to vibe search. */
@Composable
private fun VibeSignInGate(
    screenModel: VibeSearchScreenModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backendConfig = remember { Injekt.get<VerseBackendConfig>() }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }
    val unavailableError = stringResource(MR.strings.verse_profile_sign_in_unavailable)
    val genericError = stringResource(MR.strings.verse_generic_error)

    Column(
        modifier = modifier.padding(
            horizontal = VerseSpacing.xl,
            vertical = VerseSpacing.xxl,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = verseAccentTextColor(),
            modifier = Modifier.size(56.dp),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.lg))
        Text(
            text = stringResource(MR.strings.verse_vibe_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Text(
            text = stringResource(MR.strings.verse_vibe_sign_in_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (signInError != null) {
            Spacer(modifier = Modifier.height(VerseSpacing.md))
            Text(
                text = signInError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(VerseSpacing.xl))
        if (isSigningIn) {
            CircularProgressIndicator(
                color = verseAccentTextColor(),
                modifier = Modifier.size(32.dp),
                strokeWidth = 3.dp,
            )
            Spacer(modifier = Modifier.height(VerseSpacing.sm))
            Text(
                text = stringResource(MR.strings.verse_profile_signing_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            VersePrimaryButton(
                text = stringResource(MR.strings.verse_sign_in_google),
                icon = Icons.Outlined.Login,
                enabled = backendConfig.isSignInConfigured,
                onClick = {
                    val activity = context.findVibeActivity()
                    if (activity == null || !backendConfig.isSignInConfigured) {
                        signInError = unavailableError
                        return@VersePrimaryButton
                    }
                    signInError = null
                    isSigningIn = true
                    scope.launch {
                        val result = try {
                            screenModel.authManager.signIn(activity)
                        } finally {
                            isSigningIn = false
                        }
                        when (result) {
                            is VerseSignInResult.Success -> signInError = null

                            VerseSignInResult.Cancelled -> Unit

                            is VerseSignInResult.Failure -> {
                                signInError =
                                    if (result.errorCode == "sign_in_not_configured") {
                                        unavailableError
                                    } else {
                                        genericError
                                    }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!backendConfig.isSignInConfigured) {
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                Text(
                    text = unavailableError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private tailrec fun Context.findVibeActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findVibeActivity()
    else -> null
}
