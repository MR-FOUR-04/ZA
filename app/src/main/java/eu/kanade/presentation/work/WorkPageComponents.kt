package eu.kanade.presentation.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.Size
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseShimmerProvider
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.CoverCard
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.SkeletonRow
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.tachiyomi.data.backend.VerseTranslator
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.ui.browse.verse.VerseGenres
import kotlinx.coroutines.launch
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.WorkCharacter
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_download
import tachiyomi.i18n.action_retry
import tachiyomi.i18n.action_webview_refresh
import tachiyomi.i18n.add_to_library
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.upcoming
import tachiyomi.i18n.cancelled
import tachiyomi.i18n.completed
import tachiyomi.i18n.dropped
import tachiyomi.i18n.label_upcoming
import tachiyomi.i18n.licensed
import tachiyomi.i18n.on_hiatus
import tachiyomi.i18n.ongoing
import tachiyomi.i18n.publishing_finished
import tachiyomi.i18n.status
import tachiyomi.i18n.verse_work_about
import tachiyomi.i18n.verse_work_average_rating
import tachiyomi.i18n.verse_work_details
import tachiyomi.i18n.verse_work_find_other_sources
import tachiyomi.i18n.verse_work_format_doujinshi
import tachiyomi.i18n.verse_work_format_light_novel
import tachiyomi.i18n.verse_work_format_manga
import tachiyomi.i18n.verse_work_format_manhua
import tachiyomi.i18n.verse_work_format_manhwa
import tachiyomi.i18n.verse_work_format_movie
import tachiyomi.i18n.verse_work_format_music
import tachiyomi.i18n.verse_work_format_novel
import tachiyomi.i18n.verse_work_format_ona
import tachiyomi.i18n.verse_work_format_one_shot
import tachiyomi.i18n.verse_work_format_ova
import tachiyomi.i18n.verse_work_format_special
import tachiyomi.i18n.verse_work_format_tv
import tachiyomi.i18n.verse_work_format_tv_short
import tachiyomi.i18n.verse_work_load_error
import tachiyomi.i18n.verse_work_more
import tachiyomi.i18n.verse_work_no_description
import tachiyomi.i18n.verse_work_rating_anilist
import tachiyomi.i18n.verse_work_rating_mal
import tachiyomi.i18n.verse_work_read_less
import tachiyomi.i18n.verse_work_read_more
import tachiyomi.i18n.verse_work_remove_from_library
import tachiyomi.i18n.verse_work_role_background
import tachiyomi.i18n.verse_work_role_main
import tachiyomi.i18n.verse_work_role_supporting
import tachiyomi.i18n.verse_work_show_original
import tachiyomi.i18n.verse_work_source
import tachiyomi.i18n.verse_work_translate
import tachiyomi.i18n.verse_work_translate_error
import tachiyomi.i18n.verse_work_translating
import tachiyomi.i18n.verse_work_upcoming
import tachiyomi.i18n.verse_work_view_cover
import tachiyomi.i18n.verse_work_year
import tachiyomi.i18n.verse_work_you_are_here
import tachiyomi.i18n.work_also_available_as
import tachiyomi.i18n.work_characters
import tachiyomi.i18n.work_franchise_order
import tachiyomi.i18n.work_related
import tachiyomi.i18n.work_relation_adaptation
import tachiyomi.i18n.work_relation_alternative
import tachiyomi.i18n.work_relation_character
import tachiyomi.i18n.work_relation_other
import tachiyomi.i18n.work_relation_parent
import tachiyomi.i18n.work_relation_prequel
import tachiyomi.i18n.work_relation_sequel
import tachiyomi.i18n.work_relation_side_story
import tachiyomi.i18n.work_relation_spin_off
import tachiyomi.i18n.work_relation_summary
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Shared building blocks for every Verse work page (source manga/anime
 * details and metadata-only works), built on the DESIGN.md system:
 * covers supply the color, gold marks only action/active/rating, every
 * control carries a text label, and no section is ever an empty void.
 * Spacing, radius, and type come from the Verse tokens and theme.
 */

@Composable
fun WorkSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    SectionHeader(
        title = title,
        modifier = modifier,
        actionLabel = actionText,
        onAction = onAction,
    )
}

/**
 * Premium hero: the work's own cover fills the whole top of the page
 * large (owner-approved look), with a functional scrim from the canvas
 * color, cover card, title, rating, and one metadata line. The cover
 * is preferred over the wide banner artwork: a banner in this tall
 * frame reads as a thin cropped strip, while the portrait cover fills
 * it with far less cropping. The banner is only the fallback when no
 * cover exists. The top app bar overlays the artwork, so
 * [appBarPadding] is added to the height.
 */
@Composable
fun WorkHeroHeader(
    title: String,
    type: WorkType?,
    coverModel: Any?,
    bannerModel: Any?,
    /**
     * Metadata (AniList/Jikan) cover used when the source cover
     * is missing or fails to load, so the hero never shows an
     * empty box. Callers gate it by match confidence/tier.
     */
    fallbackCoverModel: Any? = null,
    rating: Double?,
    year: Int?,
    statusText: String?,
    formatText: String?,
    countText: String?,
    onCoverClick: (() -> Unit)?,
    appBarPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
    /** Provenance of [rating] ("Verse" / "AniList" / "MyAnimeList"), shown beside the number. */
    ratingLabel: String? = null,
    /**
     * Tier-hidden state: no banner area and no placeholder cover,
     * just a compact header with the neutral title. A 292dp void
     * over a hidden work tells the user nothing; the tier card
     * below it carries the state and its action.
     */
    compact: Boolean = false,
) {
    if (compact) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = appBarPadding)
                .padding(
                    start = VerseSpacing.screen,
                    top = VerseSpacing.screen,
                    end = VerseSpacing.screen,
                ),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            HeroBadgeRow(type = type, statusText = statusText)
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    val canvas = MaterialTheme.colorScheme.background
    // Tall backdrop: ~58% of the first screen (clamped so small
    // phones still show the title block and tablets do not turn the
    // hero into a poster wall). Minimum height only: at large font
    // scales the title block grows the hero instead of clipping
    // against a fixed height.
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val heroMinHeight = (screenHeightDp * 0.58f).coerceIn(420.dp, 560.dp) + appBarPadding
    // Same cover, large: the portrait cover fills this frame; the
    // wide banner would crop into a thin strip, so it is only the
    // fallback when the work has no cover at all.
    val primaryBackdropModel = coverModel ?: bannerModel
    // If the source artwork fails (dead CDN, hotlink block),
    // fall back to the metadata cover instead of a blank hero.
    var backdropFailed by remember(primaryBackdropModel, fallbackCoverModel) {
        mutableStateOf(false)
    }
    val backdropModel = if (backdropFailed) fallbackCoverModel else primaryBackdropModel
    // Light enhancement: ask CDNs for their highest-resolution
    // variant of a string URL, decode large with high filter
    // quality and full color (the app-wide RGB565 default bands
    // gradients at this size), and fall back to the original URL
    // if an upgraded variant does not exist.
    val upgradedBackdrop = remember(backdropModel) {
        (backdropModel as? String)?.let(::upgradeCoverUrl)
    }
    var upgradeFailed by remember(backdropModel) { mutableStateOf(false) }
    val effectiveBackdrop = if (upgradeFailed) backdropModel else upgradedBackdrop ?: backdropModel
    val context = LocalContext.current
    val backdropRequest = remember(context, effectiveBackdrop) {
        effectiveBackdrop?.let { model ->
            ImageRequest.Builder(context)
                .data(model)
                // Decode cap well above phone width so enlarging
                // stays sharp, without decoding a giant source
                // cover at full size into memory.
                .size(Size(1200, 1800))
                .crossfade(300)
                .allowRgb565(false)
                .build()
        }
    }
    val layoutDirection = LocalLayoutDirection.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = heroMinHeight)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        AsyncImage(
            model = backdropRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // Anchor the crop on the upper third, where cover
            // faces live, instead of center-cropping heads off.
            alignment = BiasAlignment(horizontalBias = 0f, verticalBias = -0.35f),
            filterQuality = FilterQuality.High,
            // Subtle saturation/contrast lift so an upscaled
            // cover does not look washed out; kept mild enough
            // to never look filtered.
            colorFilter = remember { ColorFilter.colorMatrix(heroEnhanceMatrix()) },
            onError = {
                if (upgradedBackdrop != null && effectiveBackdrop == upgradedBackdrop) {
                    upgradeFailed = true
                } else if (!backdropFailed && fallbackCoverModel != null &&
                    fallbackCoverModel != primaryBackdropModel
                ) {
                    backdropFailed = true
                    upgradeFailed = false
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        // Legibility scrim only: a protective band at the top for
        // the overlaid app bar, artwork left clear through the
        // middle, canvas color fading in hard at the bottom where
        // the cover card and title sit.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to canvas.copy(alpha = 0.45f),
                            0.18f to canvas.copy(alpha = 0.08f),
                            0.5f to canvas.copy(alpha = 0.3f),
                            0.78f to canvas.copy(alpha = 0.92f),
                            1f to canvas,
                        ),
                    ),
                ),
        )
        // Side scrim from the title's start edge (flips with RTL)
        // so bright artwork never washes out the title block.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colorStops = if (layoutDirection == LayoutDirection.Rtl) {
                            arrayOf(
                                0f to Color.Transparent,
                                0.45f to Color.Transparent,
                                1f to canvas.copy(alpha = 0.5f),
                            )
                        } else {
                            arrayOf(
                                0f to canvas.copy(alpha = 0.5f),
                                0.55f to Color.Transparent,
                                1f to Color.Transparent,
                            )
                        },
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(VerseSpacing.screen),
            verticalAlignment = Alignment.Bottom,
        ) {
            // TalkBack: the title Text beside the cover already
            // names the work, so the cover image itself is
            // decorative. When the cover opens full-screen, cover
            // and zoom chip merge into one button stop labeled
            // "View cover" instead of two stops, one of which
            // repeated the title.
            val viewCoverLabel = stringResource(MR.strings.verse_work_view_cover)
            Box(
                modifier = if (onCoverClick != null) {
                    Modifier.semantics(mergeDescendants = true) {
                        contentDescription = viewCoverLabel
                    }
                } else {
                    Modifier
                },
            ) {
                // Source cover first, metadata cover on failure,
                // then a titled placeholder — never the empty
                // navy box users reported when a source cover
                // URL was dead or blocked.
                var coverFailed by remember(coverModel, fallbackCoverModel) {
                    mutableStateOf(false)
                }
                val smallCoverModel = when {
                    coverModel != null && !coverFailed -> coverModel

                    fallbackCoverModel != null && !coverFailed -> fallbackCoverModel

                    coverModel != null && fallbackCoverModel != null &&
                        coverModel != fallbackCoverModel -> fallbackCoverModel

                    else -> null
                }
                var fallbackFailed by remember(coverModel, fallbackCoverModel) {
                    mutableStateOf(false)
                }
                val effectiveSmallCover = if (fallbackFailed) null else smallCoverModel
                Box(
                    modifier = Modifier
                        .width(104.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(VerseRadius.cover))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(VerseRadius.cover),
                        )
                        .then(
                            if (onCoverClick != null) {
                                Modifier.clickable(role = Role.Button, onClick = onCoverClick)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (effectiveSmallCover != null) {
                        AsyncImage(
                            model = effectiveSmallCover,
                            contentDescription = "",
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (!coverFailed && coverModel != null &&
                                    fallbackCoverModel != null &&
                                    coverModel != fallbackCoverModel
                                ) {
                                    coverFailed = true
                                } else {
                                    fallbackFailed = true
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = title.trim().firstOrNull()?.uppercase() ?: "?",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (onCoverClick != null) {
                    // Visible cue that the cover opens full-screen. The
                    // dark scrim chip matches the on-artwork rating chips.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ZoomIn,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(VerseSpacing.screen))
            Column(modifier = Modifier.weight(1f)) {
                HeroBadgeRow(type = type, statusText = statusText)
                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                // White title over busy cover art was unreadable
                // (owner field report): the same text is drawn
                // first as a thick black stroke, then filled
                // white with a soft shadow on top, so every
                // glyph carries its own dark outline whatever
                // the artwork behind it looks like.
                Box {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            drawStyle = Stroke(width = 7f),
                        ),
                        color = Color.Black.copy(alpha = 0.9f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics {},
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.85f),
                                offset = Offset(0f, 2f),
                                blurRadius = 6f,
                            ),
                        ),
                        color = Color.White,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Rating, year, format, and chapter/episode count
                // no longer ride on the artwork: callers show them
                // in the clean WorkStatsRow cards right below the
                // hero. The parameters stay for call-site
                // compatibility and as the stats row's data.
            }
        }
    }
}

/**
 * Highest-resolution variant of a known CDN cover URL, or the URL
 * unchanged. Only patterns whose larger variant is certain are
 * rewritten; the hero falls back to the original URL on load error,
 * so a variant that does not exist costs one failed request, never
 * a blank backdrop.
 */
private fun upgradeCoverUrl(url: String): String {
    val trimmed = url.trim()
    // AniList CDN: .../cover/{small|medium|large}/ -> extraLarge.
    ANILIST_COVER_SIZE_REGEX.find(trimmed)?.let { match ->
        return trimmed.replaceRange(match.range, "/cover/extraLarge/")
    }
    // MyAnimeList CDN thumbnails: /r/{w}x{h}/ prefix is the resize
    // proxy; the bare path is the full image, and a trailing "l"
    // before the extension is MAL's large variant.
    if (trimmed.contains("cdn.myanimelist.net")) {
        var upgraded = MAL_RESIZE_REGEX.replace(trimmed, "/")
        upgraded = MAL_LARGE_REGEX.replace(upgraded) { match ->
            "${match.groupValues[1]}l.${match.groupValues[2]}"
        }
        return upgraded
    }
    // Google user-content size suffix: =s200 / =w200-h300 -> =s0
    // (original size).
    if (trimmed.contains("googleusercontent.com")) {
        return GOOGLE_SIZE_REGEX.replace(trimmed, "=s0")
    }
    // WordPress-style generated thumbnails: name-150x225.jpg is a
    // resized copy of name.jpg.
    return WP_THUMB_REGEX.replace(trimmed) { match ->
        ".${match.groupValues[1]}"
    }
}

private val ANILIST_COVER_SIZE_REGEX = Regex("/cover/(?:small|medium|large)/")
private val MAL_RESIZE_REGEX = Regex("""/r/\d+x\d+/""")
private val MAL_LARGE_REGEX = Regex("""(/images/(?:anime|manga)/\d+/\d+)(?<!l)\.(jpe?g|webp)$""")
private val GOOGLE_SIZE_REGEX = Regex("""=[swh]\d+(?:-h\d+)?(?:-[a-z]+)*$""")
private val WP_THUMB_REGEX = Regex("""-\d+x\d+\.(jpe?g|png|webp)$""", RegexOption.IGNORE_CASE)

/**
 * Mild saturation + contrast lift for the enlarged backdrop
 * (saturation 1.06, contrast 1.04 around mid-gray). Deliberately
 * subtle: it counters the washed-out look of upscaling without
 * shifting skin tones or looking like a filter.
 */
private fun heroEnhanceMatrix(): ColorMatrix {
    val saturation = 1.06f
    val contrast = 1.04f
    val invSat = 1f - saturation
    val r = 0.213f * invSat
    val g = 0.715f * invSat
    val b = 0.072f * invSat
    val translate = (1f - contrast) * 0.5f
    return ColorMatrix(
        floatArrayOf(
            contrast * (r + saturation), contrast * g, contrast * b, 0f, translate,
            contrast * r, contrast * (g + saturation), contrast * b, 0f, translate,
            contrast * r, contrast * g, contrast * (b + saturation), 0f, translate,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/** Type badge plus status chip: the hero's one metadata row. */
@Composable
private fun HeroBadgeRow(
    type: WorkType?,
    statusText: String?,
) {
    if (type == null && statusText.isNullOrBlank()) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (type != null) {
            WorkTypeBadge(type = type)
        }
        if (!statusText.isNullOrBlank()) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(VerseRadius.pill))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = VerseSpacing.sm, vertical = VerseSpacing.xs),
            )
        }
    }
}

@Composable
fun WorkGenreChips(
    genres: List<String>,
    onGenreClick: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (genres.isEmpty()) return
    // Dedupe by the DISPLAYED label, not the raw source text:
    // "Action" from the provider and "أكشن" from the source are
    // different raw strings that render as the same chip twice.
    val labeled = buildList {
        for (genre in genres) {
            val label = VerseGenres.labelResForRaw(genre)
                ?.let { stringResource(it) }
                ?: genre.trim()
            if (label.isNotEmpty()) add(genre to label)
        }
    }.distinctBy { (_, label) ->
        label.trim().lowercase().replace(WHITESPACE_REGEX, " ")
    }
    if (labeled.isEmpty()) return
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        items(labeled, key = { it.second }) { (genre, label) ->
            // One pill look everywhere; tappable only where a genre search
            // actually runs, so the affordance never lies.
            val chipModifier = Modifier.heightIn(min = 48.dp)
            if (onGenreClick != null) {
                Surface(
                    onClick = { onGenreClick(genre) },
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(VerseRadius.pill),
                    modifier = chipModifier,
                ) {
                    GenreChipText(label)
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(VerseRadius.pill),
                    modifier = chipModifier,
                ) {
                    GenreChipText(label)
                }
            }
        }
    }
}

@Composable
private fun GenreChipText(label: String) {
    // Label already localized/deduped by WorkGenreChips: known
    // genres show in the UI language, unknown names as written.
    Box(contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
        )
    }
}

private val WHITESPACE_REGEX = Regex("\\s+")

/**
 * Clean stat cards directly under the hero (owner-approved
 * Anime-Witcher-style row): rating, chapter/episode count, and
 * status/year as equal cards on a calm surface instead of small
 * text lost on the cover artwork. A card hides when its data is
 * absent and the row adapts; with no data at all nothing renders.
 */
@Composable
fun WorkStatsRow(
    rating: Double?,
    ratingLabel: String?,
    countValue: String?,
    countLabel: String?,
    statusText: String?,
    year: Int?,
    formatText: String? = null,
    modifier: Modifier = Modifier,
) {
    val hasRating = rating != null
    val hasCount = !countValue.isNullOrBlank()
    val hasStatusYear = year != null || !statusText.isNullOrBlank()
    if (!hasRating && !hasCount && !hasStatusYear) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        if (hasRating) {
            WorkStatCard(
                value = formatWorkRating(rating!!),
                label = ratingLabel?.takeIf { it.isNotBlank() }
                    ?: stringResource(MR.strings.verse_work_average_rating),
                showStar = true,
                modifier = Modifier.weight(1f),
            )
        }
        if (hasCount) {
            WorkStatCard(
                value = countValue!!,
                label = countLabel.orEmpty(),
                modifier = Modifier.weight(1f),
            )
        }
        if (hasStatusYear) {
            // Year is the big value with status/format under it;
            // without a year the status word itself is the value.
            val subLabel = listOfNotNull(
                statusText?.takeIf { it.isNotBlank() && year != null },
                formatText?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            WorkStatCard(
                value = year?.toString() ?: statusText.orEmpty(),
                label = subLabel.ifBlank {
                    if (year != null) {
                        stringResource(MR.strings.verse_work_year)
                    } else {
                        stringResource(MR.strings.status)
                    }
                },
                valueIsWord = year == null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun WorkStatCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    showStar: Boolean = false,
    valueIsWord: Boolean = false,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.heightIn(min = 78.dp),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = VerseSpacing.sm,
                vertical = VerseSpacing.md,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (showStar) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(
                            MR.strings.verse_work_average_rating,
                        ),
                        tint = verseGoldTextColor(),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = value,
                    style = if (valueIsWord) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            if (label.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * Bounded inner-scroll "belt" for the chapter/episode list: about
 * ten compact rows visible inside a framed container that scrolls
 * on its own, so a 581-chapter work no longer dumps every row
 * into the page scroll and the sections below stay reachable.
 * The belt shrinks to fit short lists instead of leaving a void,
 * and caps at 62% of the screen (max 640dp) on small phones.
 * [content] is the caller's own lazy list, which must fill the
 * belt (Modifier.fillMaxSize()).
 */
@Composable
fun WorkItemsBelt(
    itemCount: Int,
    estimatedRowHeight: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val maxBeltHeight = minOf(640.dp, screenHeightDp * 0.62f)
    val beltHeight = (estimatedRowHeight * itemCount + VerseSpacing.md)
        .coerceAtMost(maxBeltHeight)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen)
            .height(beltHeight)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(20.dp),
            ),
    ) {
        content()
    }
}

data class WorkMenuItem(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * Small source pill for a work page: the one place the source name
 * shows on the detail screen ("Source: Azora \u2022 AR"), with the
 * find-in-other-sources affordance on the same 48dp tap target.
 * Home and Discover stay source-free; changing source starts here.
 */
@Composable
fun SourcePill(
    sourceName: String,
    sourceLang: String,
    onFindInOtherSources: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * False when the primary button already says "Find in other
     * sources" (no chapters/episodes): the pill then only names
     * the source, instead of duplicating the same CTA twice.
     */
    showFindAction: Boolean = true,
) {
    val findLabel = stringResource(MR.strings.verse_work_find_other_sources)
    // Pseudo-languages ("all" / "other", e.g. the local source)
    // are not a language to print beside the name.
    val langCode = sourceLang.trim().uppercase()
        .takeIf { it.isNotBlank() && it != "ALL" && it != "OTHER" }
    val sourceText = buildString {
        append(stringResource(MR.strings.verse_work_source))
        append(": ")
        append(sourceName)
        if (langCode != null) {
            append(" \u2022 ")
            append(langCode)
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(VerseRadius.pill),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen)
            .heightIn(min = 48.dp)
            .then(
                if (showFindAction) {
                    Modifier.clickable(role = Role.Button, onClick = onFindInOtherSources)
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = if (showFindAction) "$sourceText. $findLabel" else sourceText
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            modifier = Modifier.padding(
                horizontal = VerseSpacing.lg,
                vertical = VerseSpacing.sm,
            ),
        ) {
            Icon(
                imageVector = Icons.Outlined.Explore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = sourceText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showFindAction) {
                Text(
                    text = findLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * One gold primary action (DESIGN.md §4), then the library toggle and a
 * labeled "More" menu as secondary/ghost actions. Every control carries
 * text a beginner can read; three choices at this decision point.
 *
 * The toggle/"More" pair is measured, not guessed (the SectionHeader
 * pattern): side by side the toggle takes the remainder beside "More"
 * at its intrinsic width, which starved the toggle's uncapped label to
 * 21 lines inside 22dp (Greek remove-from-library, 360dp/fontScale
 * 1.6) and below zero in the widest cells. Side by side survives only
 * where both labels fit three lines with no word broken; everywhere
 * else the toggle stacks full-width above "More" full-width, where
 * both get the whole row. TalkBack order (toggle, then "More"), the
 * toggle's in-library states, and the 48dp floors are the same in
 * both shapes.
 */
@Composable
fun WorkPrimaryActions(
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    inLibrary: Boolean?,
    onToggleLibrary: (() -> Unit)?,
    moreItems: List<WorkMenuItem>,
    modifier: Modifier = Modifier,
    primaryEnabled: Boolean = true,
    onDownloadClick: (() -> Unit)? = null,
    downloadedCount: Int = 0,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
    ) {
        if (onDownloadClick != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                VersePrimaryButton(
                    text = primaryLabel,
                    onClick = onPrimary,
                    icon = primaryIcon,
                    enabled = primaryEnabled,
                    modifier = Modifier.weight(1f),
                )
                WorkDownloadActionButton(
                    downloadedCount = downloadedCount,
                    onClick = onDownloadClick,
                )
            }
        } else {
            VersePrimaryButton(
                text = primaryLabel,
                onClick = onPrimary,
                icon = primaryIcon,
                enabled = primaryEnabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (onToggleLibrary != null || moreItems.isNotEmpty()) {
            // Action-oriented toggle label: it says what tapping
            // does. The filled heart marks the in-library state.
            val toggleLabel = if (onToggleLibrary != null) {
                stringResource(
                    if (inLibrary == true) {
                        MR.strings.verse_work_remove_from_library
                    } else {
                        MR.strings.add_to_library
                    },
                )
            } else {
                null
            }
            val moreLabel = if (moreItems.isNotEmpty()) {
                stringResource(MR.strings.verse_work_more)
            } else {
                null
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val labelStyle = MaterialTheme.typography.labelLarge
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val measurer = rememberTextMeasurer()
                val stacked = remember(
                    toggleLabel,
                    moreLabel,
                    maxWidth,
                    measurer,
                    density.density,
                    density.fontScale,
                    layoutDirection,
                    labelStyle,
                ) {
                    workActionsStacked(
                        measurer = measurer,
                        density = density,
                        layoutDirection = layoutDirection,
                        labelStyle = labelStyle,
                        toggleLabel = toggleLabel,
                        moreLabel = moreLabel,
                        rowWidth = maxWidth,
                    )
                }
                if (stacked) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                    ) {
                        if (toggleLabel != null && onToggleLibrary != null) {
                            WorkLibraryToggleButton(
                                label = toggleLabel,
                                inLibrary = inLibrary == true,
                                onClick = onToggleLibrary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (moreLabel != null) {
                            WorkMoreButton(
                                label = moreLabel,
                                items = moreItems,
                                fillWidth = true,
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (toggleLabel != null && onToggleLibrary != null) {
                            WorkLibraryToggleButton(
                                label = toggleLabel,
                                inLibrary = inLibrary == true,
                                onClick = onToggleLibrary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (moreLabel != null) {
                            WorkMoreButton(
                                label = moreLabel,
                                items = moreItems,
                                fillWidth = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Download pill button placed beside the Read/Watch primary action. */
@Composable
private fun WorkDownloadActionButton(
    downloadedCount: Int,
    onClick: () -> Unit,
) {
    val label = stringResource(MR.strings.action_download)
    Surface(
        shape = RoundedCornerShape(VerseRadius.pill),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .sizeIn(minWidth = 52.dp, minHeight = 52.dp)
            .clip(RoundedCornerShape(VerseRadius.pill))
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = verseAccentTextColor(),
                modifier = Modifier.size(22.dp),
            )
            if (downloadedCount > 0) {
                Text(
                    text = if (downloadedCount > 999) "999+" else downloadedCount.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** The library toggle: action label plus the state heart. */
@Composable
private fun WorkLibraryToggleButton(
    label: String,
    inLibrary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VerseSecondaryButton(
        text = label,
        onClick = onClick,
        icon = if (inLibrary) {
            Icons.Filled.Favorite
        } else {
            Icons.Outlined.FavoriteBorder
        },
        modifier = modifier,
    )
}

/** The labeled "More" menu anchor; the menu itself is unchanged. */
@Composable
private fun WorkMoreButton(
    label: String,
    items: List<WorkMenuItem>,
    fillWidth: Boolean,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier) {
        VerseSecondaryButton(
            text = label,
            onClick = { menuExpanded = true },
            icon = Icons.Filled.MoreVert,
            modifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier,
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Text(text = item.label) },
                    leadingIcon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        item.onClick()
                    },
                )
            }
        }
    }
}

/**
 * True when the toggle/"More" pair stacks. "More" is measured at
 * its intrinsic width (capped by the row, as Compose measures the
 * unweighted child first) and the toggle gets the remainder minus
 * the gap; side by side survives only where both labels fit three
 * lines with no word broken at those widths. "More" alone keeps
 * its intrinsic width while its label fits whole inside the row
 * cap, and goes full-width where the cap would break it; the
 * toggle alone already spans the row. An unbounded row (no call
 * site has one) keeps the side-by-side shape.
 */
private fun workActionsStacked(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    labelStyle: TextStyle,
    toggleLabel: String?,
    moreLabel: String?,
    rowWidth: Dp,
): Boolean {
    if (!rowWidth.isFinite) return false
    val rowPx = with(density) { rowWidth.roundToPx() }
    // VerseSecondaryButton chrome around the label: M3 horizontal
    // padding on both sides, the 20dp icon, and its spacer.
    val chromePx = with(density) { (24.dp * 2 + 20.dp + VerseSpacing.sm).roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    fun fits(text: String, widthPx: Int): Boolean {
        return workLabelFits(measurer, density, layoutDirection, text, labelStyle, widthPx, 3)
    }
    if (toggleLabel == null) {
        if (moreLabel == null) return false
        val ownPx = measurer.measure(
            text = AnnotatedString(moreLabel),
            style = labelStyle,
            softWrap = false,
            layoutDirection = layoutDirection,
            density = density,
        ).size.width
        return !fits(moreLabel, minOf(ownPx, rowPx - chromePx))
    }
    if (moreLabel == null) return false
    val moreTextPx = measurer.measure(
        text = AnnotatedString(moreLabel),
        style = labelStyle,
        softWrap = false,
        layoutDirection = layoutDirection,
        density = density,
    ).size.width
    val moreButtonPx = minOf(moreTextPx + chromePx, rowPx)
    val toggleAvailPx = rowPx - gapPx - moreButtonPx - chromePx
    val moreAvailPx = moreButtonPx - chromePx
    return !(fits(toggleLabel, toggleAvailPx) && fits(moreLabel, moreAvailPx))
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines] lines
 * with no word broken: the wrapped line count bounds the height,
 * and the widest unbreakable segment (split after spaces, hyphens
 * and slashes, where line breaking may split) covers mid-word
 * breaks the line count hides. Scripts without spaces read as one
 * segment and fail safe toward stacking.
 */
private fun workLabelFits(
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
    return text.split(WORK_SEGMENT_REGEX).all { segment ->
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
private val WORK_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

/** Short synopsis with a labeled "Read more" expander. Never a text wall. */
@Composable
fun WorkSynopsis(
    description: String?,
    onRefresh: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.verse_work_about))
        val text = description?.trim().orEmpty()
        if (text.isEmpty()) {
            Column(
                modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            ) {
                Text(
                    text = stringResource(MR.strings.verse_work_no_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onRefresh != null) {
                    VerseSecondaryButton(
                        text = stringResource(MR.strings.action_webview_refresh),
                        onClick = onRefresh,
                        icon = Icons.Filled.Refresh,
                    )
                }
            }
            return@Column
        }
        var expanded by rememberSaveable(text) { mutableStateOf(false) }
        var hasOverflow by remember(text) { mutableStateOf(false) }
        var translatedText by rememberSaveable(text) { mutableStateOf<String?>(null) }
        var showTranslated by rememberSaveable(text) { mutableStateOf(false) }
        var isTranslating by remember(text) { mutableStateOf(false) }
        var translateError by remember(text) { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val canTranslate = remember(text) { VerseTranslator.shouldShowTranslateButton(text) }
        val displayedText = if (showTranslated && !translatedText.isNullOrBlank()) {
            translatedText!!
        } else {
            text
        }
        Text(
            text = displayedText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) hasOverflow = result.hasVisualOverflow
            },
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
        )
        if (hasOverflow || expanded || canTranslate) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
                modifier = Modifier.padding(horizontal = VerseSpacing.sm),
            ) {
                if (hasOverflow || expanded) {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        onClick = { expanded = !expanded },
                    ) {
                        Text(
                            text = stringResource(
                                if (expanded) MR.strings.verse_work_read_less else MR.strings.verse_work_read_more,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (canTranslate) {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseGoldTextColor()),
                        enabled = !isTranslating,
                        onClick = {
                            if (showTranslated) {
                                showTranslated = false
                                translateError = false
                            } else if (!translatedText.isNullOrBlank()) {
                                showTranslated = true
                                translateError = false
                            } else {
                                isTranslating = true
                                translateError = false
                                scope.launch {
                                    val result = VerseTranslator.translateToAppLanguage(text)
                                    isTranslating = false
                                    if (result != null) {
                                        translatedText = result
                                        showTranslated = true
                                    } else {
                                        translateError = true
                                    }
                                }
                            }
                        },
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = verseGoldTextColor(),
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Translate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(VerseSpacing.xs))
                        Text(
                            text = stringResource(
                                when {
                                    isTranslating -> MR.strings.verse_work_translating
                                    showTranslated -> MR.strings.verse_work_show_original
                                    else -> MR.strings.verse_work_translate
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        if (translateError) {
            Text(
                text = stringResource(MR.strings.verse_work_translate_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = VerseSpacing.screen),
            )
        }
    }
}

data class WorkFact(
    val label: String,
    val value: String,
    val onClick: (() -> Unit)? = null,
)

/** Labeled facts (author, status, source…) in one calm Navy card. */
@Composable
fun WorkFactsCard(
    facts: List<WorkFact>,
    modifier: Modifier = Modifier,
) {
    if (facts.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.verse_work_details))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(VerseRadius.card),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen),
        ) {
            Column(
                modifier = Modifier.padding(VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.xs),
            ) {
                facts.forEach { fact ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (fact.onClick != null) {
                            // Whole row is the tap target, at least 48dp tall.
                            Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button, onClick = fact.onClick)
                        } else {
                            Modifier.heightIn(min = 32.dp)
                        },
                    ) {
                        Text(
                            text = fact.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(0.35f),
                        )
                        Text(
                            text = fact.value,
                            style = MaterialTheme.typography.bodyMedium,
                            // Tappable values read bolder; the chevron
                            // carries the affordance (gold stays reserved).
                            fontWeight = if (fact.onClick != null) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(0.65f),
                        )
                        if (fact.onClick != null) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One stop on the franchise chain; [related] is null for the current work. */
data class WorkFranchiseItem(
    val title: String,
    val coverUrl: String?,
    val year: Int?,
    val type: tachiyomi.domain.work.model.WorkType,
    val related: RelatedWork?,
)

/**
 * The franchise as one honest chain: anime and manga/manhwa/novel
 * entries together, numbered 1, 2, 3... in watch/read order, this
 * work marked "you are here" (not tappable) in its place. No part
 * labels, no separate section per medium. Tap opens that entry's
 * work page.
 */
@Composable
fun WorkFranchiseStrip(
    items: List<WorkFranchiseItem>,
    onClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.size < 2) return
    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.work_franchise_order))
        LazyRow(
            contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
        ) {
            itemsIndexed(items) { index, item ->
                val related = item.related
                val isSelf = related == null
                val isUpcoming = related?.status == "NOT_YET_RELEASED"
                val upcomingLabel = if (isUpcoming) stringResource(MR.strings.verse_work_upcoming) else null
                val typeLabel = workTypeLabel(item.type)
                // One tile everywhere: the 104dp CoverCard. Every entry —
                // anime, manga, manhwa, novel — carries its order number
                // as the badge (Western digits); the medium rides the
                // subtitle so no entry looks like a separate section.
                CoverCard(
                    coverData = item.coverUrl,
                    title = item.title,
                    onClick = related?.let { { onClick(it) } },
                    badge = (index + 1).toString(),
                    subtitle = buildString {
                        if (isSelf) {
                            append(stringResource(MR.strings.verse_work_you_are_here))
                            append(" · ")
                        }
                        append(typeLabel)
                        if (upcomingLabel != null) {
                            append(" · $upcomingLabel")
                        } else {
                            item.year?.let { append(" · $it") }
                        }
                    },
                    width = VerseCover.rowWidth,
                )
            }
        }
    }
}

@Composable
fun WorkCharactersRow(
    characters: List<WorkCharacter>,
    modifier: Modifier = Modifier,
) {
    if (characters.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.work_characters))
        LazyRow(
            contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
        ) {
            items(characters) { character ->
                // Informational only: kept visually quieter than the tappable
                // cover rows so it never reads as a button.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(72.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        val initial = character.name.trim().firstOrNull()?.uppercase() ?: "?"
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val validUrl = character.imageUrl?.takeIf { url ->
                            url.isNotBlank() && !url.contains("default.jpg", ignoreCase = true)
                        }
                        if (validUrl != null) {
                            AsyncImage(
                                model = validUrl,
                                // The name Text directly below carries
                                // the character's name; the portrait is
                                // decorative so TalkBack does not stop
                                // on it twice.
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Text(
                        text = character.name,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = VerseSpacing.xs),
                    )
                    workCharacterRoleLabel(character.role)?.let { role ->
                        Text(
                            text = role,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WorkRelatedRow(
    related: List<RelatedWork>,
    onClick: (RelatedWork) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (related.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        WorkSectionHeader(title = stringResource(MR.strings.work_related))
        LazyRow(
            contentPadding = PaddingValues(horizontal = VerseSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
        ) {
            items(related) { item ->
                val isUpcoming = item.status == "NOT_YET_RELEASED"
                val upcomingLabel = if (isUpcoming) stringResource(MR.strings.verse_work_upcoming) else null
                // One metadata line: relation (+ upcoming status if unreleased) and year;
                // the type rides the cover badge, matching the app-wide cover card.
                CoverCard(
                    coverData = item.coverUrl,
                    title = item.title,
                    onClick = { onClick(item) },
                    badge = workTypeLabel(item.type),
                    subtitle = buildString {
                        append(workRelationLabel(item.relation))
                        if (upcomingLabel != null) {
                            append(" · $upcomingLabel")
                        } else {
                            item.year?.let { append(" · $it") }
                        }
                    },
                    width = VerseCover.rowWidth,
                )
            }
        }
    }
}

/** "Also available as Anime/Manga" jump card. */
@Composable
fun WorkAdaptationBanner(
    adaptation: RelatedWork,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isUpcoming = adaptation.status == "NOT_YET_RELEASED"
    val adaptationLabel = if (isUpcoming) {
        "${workTypeLabel(adaptation.type)} (${stringResource(MR.strings.verse_work_upcoming)})"
    } else {
        workTypeLabel(adaptation.type)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(VerseRadius.card),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(VerseSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ItemCover.Book(
                data = adaptation.coverUrl,
                // The adaptation title Text beside the cover
                // names it inside the same button; the cover is
                // decorative so it is not a second TalkBack stop.
                contentDescription = "",
                shape = RoundedCornerShape(VerseRadius.cover),
                modifier = Modifier.width(44.dp),
            )
            Spacer(modifier = Modifier.width(VerseSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        MR.strings.work_also_available_as,
                        adaptationLabel,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = adaptation.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Skeleton placeholder: hero, primary action, and cover rows while loading. */
@Composable
fun WorkSkeleton(modifier: Modifier = Modifier) {
    VerseShimmerProvider { WorkSkeletonContent(modifier) }
}

@Composable
private fun WorkSkeletonContent(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(292.dp)
                .verseShimmer(),
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(VerseSpacing.screen),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(
                    modifier = Modifier
                        .width(104.dp)
                        .aspectRatio(VerseCover.ASPECT_RATIO)
                        .clip(RoundedCornerShape(VerseRadius.cover))
                        .verseShimmer(),
                )
                Spacer(modifier = Modifier.width(VerseSpacing.screen))
                Column(verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm)) {
                    SkeletonLine(width = 180.dp, height = 22.dp)
                    SkeletonLine(width = 120.dp, height = 14.dp)
                    SkeletonLine(width = 90.dp, height = 14.dp)
                }
            }
        }
        Spacer(modifier = Modifier.height(VerseSpacing.screen))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.screen)
                .height(52.dp)
                .clip(RoundedCornerShape(VerseRadius.pill))
                .verseShimmer(),
        )
        SkeletonRow()
    }
}

@Composable
private fun SkeletonLine(
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .verseShimmer(),
    )
}

@Composable
fun WorkErrorState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * True when Retry is the screen's one primary action (the
     * tier-hidden failed-load state, where no Read/Watch primary
     * exists): the button takes the gold primary style instead of
     * the secondary one, so the recovery reads as the way out.
     */
    primaryRetry: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp),
        )
        Text(
            text = stringResource(MR.strings.verse_work_load_error),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Full width in both styles, matching every other primary
        // action on the work pages: a wrap-width gold Retry reads
        // as a lesser action than the primaries around it.
        if (primaryRetry) {
            VersePrimaryButton(
                text = stringResource(MR.strings.action_retry),
                onClick = onRetry,
                icon = Icons.Filled.Refresh,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            VerseSecondaryButton(
                text = stringResource(MR.strings.action_retry),
                onClick = onRetry,
                icon = Icons.Filled.Refresh,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Full-screen loading state: back bar plus skeleton, never a bare spinner. */
@Composable
fun WorkLoadingScreen(navigateUp: () -> Unit) {
    Scaffold(
        topBar = { scrollBehavior ->
            AppBar(
                title = null,
                navigateUp = navigateUp,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            WorkSkeleton()
        }
    }
}

/**
 * One plain sentence, one small icon, one action (DESIGN.md §4). The
 * action is secondary so the screen keeps a single gold primary,
 * unless [primaryAction] is set for a state where this action is
 * the screen's sole way forward (the proven tier-hidden page):
 * then it takes the gold primary style, full width like every
 * other primary. [centered] centers the block for terminal pages
 * whose whole content is this state.
 */
@Composable
fun WorkEmptyState(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    actionIcon: ImageVector = Icons.Filled.Refresh,
    actionEnabled: Boolean = true,
    icon: ImageVector = Icons.Outlined.Explore,
    primaryAction: Boolean = false,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.screen, vertical = VerseSpacing.lg),
        horizontalAlignment = if (centered) {
            Alignment.CenterHorizontally
        } else {
            Alignment.Start
        },
        verticalArrangement = Arrangement.spacedBy(VerseSpacing.md),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
        if (primaryAction) {
            VersePrimaryButton(
                text = actionLabel,
                onClick = onAction,
                icon = actionIcon,
                enabled = actionEnabled,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            VerseSecondaryButton(
                text = actionLabel,
                onClick = onAction,
                icon = actionIcon,
                enabled = actionEnabled,
            )
        }
    }
}

/**
 * Below-fold skeleton for pages whose hero is already real: section title
 * and cover-row placeholders only, never a second hero.
 */
@Composable
fun WorkSectionSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        SkeletonRow()
        Spacer(modifier = Modifier.height(VerseSpacing.screen))
        SkeletonLine(
            width = 220.dp,
            height = 14.dp,
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        SkeletonLine(
            width = 160.dp,
            height = 14.dp,
            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
        )
    }
}

/**
 * Source status label, or null when the status is unknown — an "Unknown"
 * chip tells the user nothing, so the UI hides it instead. Status codes
 * 7/8 differ per kind: manga DROPPED=7/UPCOMING=8, anime UPCOMING=7.
 */
@Composable
fun workStatusLabel(status: Long, isAnime: Boolean): String? {
    return when (status) {
        SManga.ONGOING.toLong() -> stringResource(MR.strings.ongoing)

        SManga.COMPLETED.toLong() -> stringResource(MR.strings.completed)

        SManga.LICENSED.toLong() -> stringResource(MR.strings.licensed)

        SManga.PUBLISHING_FINISHED.toLong() -> stringResource(MR.strings.publishing_finished)

        SManga.CANCELLED.toLong() -> stringResource(MR.strings.cancelled)

        SManga.ON_HIATUS.toLong() -> stringResource(MR.strings.on_hiatus)

        SManga.DROPPED.toLong() -> if (isAnime) {
            stringResource(AYMR.strings.upcoming)
        } else {
            stringResource(MR.strings.dropped)
        }

        SManga.UPCOMING.toLong() -> if (isAnime) {
            null
        } else {
            stringResource(MR.strings.label_upcoming)
        }

        else -> null
    }
}

/** Provider status (AniList or Jikan wording) as a localized label. */
@Composable
fun workProviderStatusLabel(rawStatus: String?): String? {
    val raw = rawStatus?.takeIf { it.isNotBlank() } ?: return null
    return when (raw.uppercase().replace('-', '_').replace(' ', '_')) {
        "RELEASING", "CURRENTLY_PUBLISHING", "CURRENTLY_AIRING", "PUBLISHING", "ONGOING" ->
            stringResource(MR.strings.ongoing)

        "FINISHED", "FINISHED_AIRING", "COMPLETED" -> stringResource(MR.strings.completed)

        "UPCOMING" -> stringResource(MR.strings.label_upcoming)

        "DROPPED" -> stringResource(MR.strings.dropped)

        "LICENSED" -> stringResource(MR.strings.licensed)

        "NOT_YET_RELEASED", "NOT_YET_AIRED", "NOT_YET_PUBLISHED" ->
            stringResource(MR.strings.label_upcoming)

        "CANCELLED", "DISCONTINUED" -> stringResource(MR.strings.cancelled)

        "HIATUS", "ON_HIATUS" -> stringResource(MR.strings.on_hiatus)

        else -> raw.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
}

/** Provider format (TV, MOVIE, ONE_SHOT, Manhwa…) as a localized label. */
@Composable
fun workFormatLabel(
    rawFormat: String?,
    workType: WorkType? = null,
): String? {
    val raw = rawFormat?.takeIf { it.isNotBlank() } ?: return null
    val normalized = raw.uppercase().replace('-', '_').replace(' ', '_')
    // AniList reports generic "MANGA" format for Korean manhwa and Chinese manhua;
    // omit it so the UI never contradicts the Manhwa / Manhua badge.
    if (normalized == "MANGA" && (workType == WorkType.MANHWA || workType == WorkType.MANHUA)) {
        return null
    }
    return when (normalized) {
        "TV" -> stringResource(MR.strings.verse_work_format_tv)
        "TV_SHORT" -> stringResource(MR.strings.verse_work_format_tv_short)
        "MOVIE" -> stringResource(MR.strings.verse_work_format_movie)
        "OVA" -> stringResource(MR.strings.verse_work_format_ova)
        "ONA" -> stringResource(MR.strings.verse_work_format_ona)
        "SPECIAL" -> stringResource(MR.strings.verse_work_format_special)
        "MUSIC" -> stringResource(MR.strings.verse_work_format_music)
        "MANGA" -> stringResource(MR.strings.verse_work_format_manga)
        "NOVEL" -> stringResource(MR.strings.verse_work_format_novel)
        "ONE_SHOT" -> stringResource(MR.strings.verse_work_format_one_shot)
        "MANHWA" -> stringResource(MR.strings.verse_work_format_manhwa)
        "MANHUA" -> stringResource(MR.strings.verse_work_format_manhua)
        "DOUJINSHI" -> stringResource(MR.strings.verse_work_format_doujinshi)
        "LIGHT_NOVEL" -> stringResource(MR.strings.verse_work_format_light_novel)
        else -> raw.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
}

/** Character role (MAIN/SUPPORTING/BACKGROUND) as a localized label. */
@Composable
fun workCharacterRoleLabel(rawRole: String?): String? {
    val raw = rawRole?.takeIf { it.isNotBlank() } ?: return null
    return when (raw.uppercase()) {
        "MAIN" -> stringResource(MR.strings.verse_work_role_main)
        "SUPPORTING" -> stringResource(MR.strings.verse_work_role_supporting)
        "BACKGROUND" -> stringResource(MR.strings.verse_work_role_background)
        else -> raw.lowercase().replaceFirstChar { it.uppercase() }
    }
}

fun formatWorkRating(average: Double): String =
    String.format(java.util.Locale.ROOT, "%.1f", average)

/**
 * The one rating precedence for every work page: the Verse average when
 * Verse users rated the work, else the provider average — always with
 * its provenance label, so the same work shows the same labeled number
 * from Home, Library, and source pages. The metadata score's label
 * follows its real source: AniList normally, MyAnimeList when the
 * identity is Jikan-only ([metadataScoreIsMal]); the backend AniList
 * stats fallback is AniList's by construction.
 */
@Composable
fun workHeroRating(
    ratingState: eu.kanade.tachiyomi.data.backend.VerseWorkRatingState?,
    metadataAverageScore: Int?,
    metadataScoreIsMal: Boolean = false,
): Pair<Double, String>? {
    val metadataAverage = metadataAverageScore?.let { it / 10.0 }
    if (metadataAverage != null) {
        return metadataAverage to stringResource(
            if (metadataScoreIsMal) {
                MR.strings.verse_work_rating_mal
            } else {
                MR.strings.verse_work_rating_anilist
            },
        )
    }
    val anilistAverage = ratingState?.anilistStats?.averageScore?.let { it / 10.0 }
    if (anilistAverage != null) {
        return anilistAverage to stringResource(MR.strings.verse_work_rating_anilist)
    }
    return null
}

/** True when most letters of [text] are Arabic-script. */
fun isArabicScriptText(text: String): Boolean {
    var arabic = 0
    var letters = 0
    for (char in text) {
        if (!char.isLetter()) continue
        letters++
        val code = char.code
        if (code in 0x0600..0x06FF ||
            code in 0x0750..0x077F ||
            code in 0x08A0..0x08FF ||
            code in 0xFB50..0xFDFF ||
            code in 0xFE70..0xFEFF
        ) {
            arabic++
        }
    }
    return letters > 0 && arabic * 2 >= letters
}

/** True when the UI locale is Arabic. */
@Composable
fun rememberArabicUiLocale(): Boolean {
    val locales = androidx.compose.ui.platform.LocalConfiguration.current.locales
    return !locales.isEmpty && locales[0].language == "ar"
}

@Composable
internal fun workRelationLabel(relation: RelationKind): String = when (relation) {
    RelationKind.SEQUEL -> stringResource(MR.strings.work_relation_sequel)
    RelationKind.PREQUEL -> stringResource(MR.strings.work_relation_prequel)
    RelationKind.ADAPTATION -> stringResource(MR.strings.work_relation_adaptation)
    RelationKind.SIDE_STORY -> stringResource(MR.strings.work_relation_side_story)
    RelationKind.SPIN_OFF -> stringResource(MR.strings.work_relation_spin_off)
    RelationKind.ALTERNATIVE -> stringResource(MR.strings.work_relation_alternative)
    RelationKind.PARENT -> stringResource(MR.strings.work_relation_parent)
    RelationKind.CHARACTER -> stringResource(MR.strings.work_relation_character)
    RelationKind.SUMMARY -> stringResource(MR.strings.work_relation_summary)
    RelationKind.OTHER -> stringResource(MR.strings.work_relation_other)
}
