package eu.kanade.presentation.more.settings.screen.about

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BusinessCenter
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.LocalBackPress
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.data.updater.DownloadedAppUpdate
import eu.kanade.tachiyomi.data.updater.RELEASE_URL
import eu.kanade.tachiyomi.ui.more.NewUpdateScreen
import eu.kanade.tachiyomi.util.CrashLogUtil
import eu.kanade.tachiyomi.util.lang.toDateTimestampString
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.updaterEnabled
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.i18n.MR
import tachiyomi.i18n.about_verse_title
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.check_for_updates
import tachiyomi.i18n.licenses
import tachiyomi.i18n.pref_category_about
import tachiyomi.i18n.unknown_error
import tachiyomi.i18n.update_check_eol
import tachiyomi.i18n.update_check_no_new_updates
import tachiyomi.i18n.verse_about_partnerships
import tachiyomi.i18n.verse_about_support
import tachiyomi.i18n.verse_copied
import tachiyomi.i18n.verse_profile_about_anilist_credit
import tachiyomi.i18n.verse_profile_copy_debug
import tachiyomi.i18n.verse_profile_github
import tachiyomi.i18n.verse_update_available_title
import tachiyomi.i18n.verse_update_blocked_tamper
import tachiyomi.i18n.verse_update_verify_failed_message
import tachiyomi.i18n.verse_update_verify_failed_title
import tachiyomi.i18n.website
import tachiyomi.i18n.whats_new
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.icons.CustomIcons
import tachiyomi.presentation.core.icons.Github
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * About Verse: name, version, one credit line for AniList metadata (the
 * only place that credit appears in the app), and labeled link rows.
 */
object AboutScreen : Screen() {

    @Composable
    override fun Content() {
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val handleBack = LocalBackPress.current
        val navigator = LocalNavigator.currentOrThrow
        var isCheckingUpdates by remember { mutableStateOf(false) }
        // A downloaded update stays installable from here even when
        // its install notification was never delivered.
        var downloadedUpdate by remember { mutableStateOf<DownloadedAppUpdate?>(null) }
        var verifyFailed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            downloadedUpdate = withIOContext {
                AppUpdateDownloadJob.downloadedUpdate(context)
            }
        }

        if (verifyFailed) {
            AlertDialog(
                onDismissRequest = { verifyFailed = false },
                title = {
                    Text(text = stringResource(MR.strings.verse_update_verify_failed_title))
                },
                text = {
                    Text(text = stringResource(MR.strings.verse_update_verify_failed_message))
                },
                confirmButton = {
                    TextButton(
                        colors = ButtonDefaults.textButtonColors(contentColor = verseAccentTextColor()),
                        onClick = { verifyFailed = false },
                    ) {
                        Text(text = stringResource(MR.strings.action_ok))
                    }
                },
            )
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.pref_category_about),
                    navigateUp = handleBack ?: {
                        navigator.pop()
                        Unit
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = VerseSpacing.xl),
                    ) {
                        Image(
                            painter = painterResource(R.mipmap.ic_launcher),
                            contentDescription = null,
                            modifier = Modifier.size(72.dp),
                        )
                        Text(
                            text = stringResource(MR.strings.about_verse_title),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = getVersionName(withBuildDate = false),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(MR.strings.verse_profile_about_anilist_credit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            AboutRow(
                                icon = Icons.Outlined.ContentCopy,
                                label = stringResource(MR.strings.verse_profile_copy_debug),
                                value = getVersionName(withBuildDate = true),
                                showChevron = false,
                                onClick = {
                                    val deviceInfo = CrashLogUtil(context).getDebugInfo()
                                    context.copyToClipboard("Debug information", deviceInfo)
                                    context.toast(MR.strings.verse_copied)
                                },
                            )
                            if (updaterEnabled) {
                                downloadedUpdate?.let { update ->
                                    AboutRow(
                                        icon = Icons.Outlined.SystemUpdate,
                                        label = stringResource(
                                            MR.strings.verse_update_available_title,
                                        ),
                                        value = update.versionName,
                                        onClick = {
                                            scope.launch {
                                                when (AppUpdateDownloadJob.install(context, update)) {
                                                    AppUpdateDownloadJob.InstallResult.STARTED -> Unit

                                                    AppUpdateDownloadJob.InstallResult.FAILED ->
                                                        context.toast(MR.strings.unknown_error)

                                                    AppUpdateDownloadJob.InstallResult.BLOCKED_TAMPERED ->
                                                        context.toast(MR.strings.verse_update_blocked_tamper)

                                                    AppUpdateDownloadJob.InstallResult.VERIFICATION_FAILED -> {
                                                        downloadedUpdate = null
                                                        verifyFailed = true
                                                    }
                                                }
                                            }
                                        },
                                    )
                                }
                                AboutRow(
                                    icon = Icons.Outlined.SystemUpdate,
                                    label = stringResource(MR.strings.check_for_updates),
                                    trailing = {
                                        AnimatedVisibility(visible = isCheckingUpdates) {
                                            CircularProgressIndicator(
                                                color = verseAccentTextColor(),
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 3.dp,
                                            )
                                        }
                                    },
                                    onClick = {
                                        if (!isCheckingUpdates) {
                                            scope.launch {
                                                isCheckingUpdates = true
                                                checkVersion(
                                                    context = context,
                                                    onAvailableUpdate = { result ->
                                                        val updateScreen = NewUpdateScreen(
                                                            versionName = result.release.version,
                                                            changelogInfo = result.release.info,
                                                            releaseLink = result.release.releaseLink,
                                                            downloadLink = result.release.downloadLink,
                                                        )
                                                        navigator.push(updateScreen)
                                                    },
                                                    onFinish = {
                                                        isCheckingUpdates = false
                                                    },
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            if (!BuildConfig.DEBUG) {
                                AboutRow(
                                    icon = Icons.Outlined.NewReleases,
                                    label = stringResource(MR.strings.whats_new),
                                    onClick = { uriHandler.openUri(RELEASE_URL) },
                                )
                            }
                            AboutRow(
                                icon = Icons.Outlined.Public,
                                label = stringResource(MR.strings.website),
                                value = "asgardverse.com",
                                onClick = { uriHandler.openUri("https://asgardverse.com") },
                            )
                            AboutRow(
                                icon = Icons.Outlined.Email,
                                label = stringResource(MR.strings.verse_about_support),
                                value = SUPPORT_EMAIL,
                                onClick = { openEmail(context, uriHandler, SUPPORT_EMAIL) },
                            )
                            AboutRow(
                                icon = Icons.Outlined.BusinessCenter,
                                label = stringResource(MR.strings.verse_about_partnerships),
                                value = BUSINESS_EMAIL,
                                onClick = { openEmail(context, uriHandler, BUSINESS_EMAIL) },
                            )
                            AboutRow(
                                icon = CustomIcons.Github,
                                label = stringResource(MR.strings.verse_profile_github),
                                value = "github.com/MR-FOUR-04/ZA",
                                onClick = {
                                    uriHandler.openUri("https://github.com/MR-FOUR-04/ZA")
                                },
                            )
                            AboutRow(
                                icon = Icons.Outlined.Code,
                                label = stringResource(MR.strings.licenses),
                                onClick = { navigator.push(OpenSourceLicensesScreen()) },
                                showDivider = false,
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }
    }

    private fun openEmail(
        context: Context,
        uriHandler: UriHandler,
        email: String,
    ) {
        val opened = runCatching {
            uriHandler.openUri("mailto:$email")
        }.isSuccess
        if (!opened) {
            context.copyToClipboard(email, email)
            context.toast(MR.strings.verse_copied)
        }
    }

    private const val SUPPORT_EMAIL = "contact@asgardverse.com"
    private const val BUSINESS_EMAIL = "business@asgardverse.com"

    @Composable
    private fun AboutRow(
        icon: ImageVector,
        label: String,
        onClick: () -> Unit,
        value: String? = null,
        trailing: (@Composable () -> Unit)? = null,
        showDivider: Boolean = true,
        showChevron: Boolean = true,
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(modifier = Modifier.size(VerseSpacing.md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (value != null) {
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (trailing != null) {
                    trailing()
                    Spacer(modifier = Modifier.size(VerseSpacing.sm))
                }
                if (showChevron) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showDivider) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = VerseSpacing.lg + 40.dp + VerseSpacing.md,
                            end = VerseSpacing.lg,
                        )
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
    }

    /**
     * Checks version and shows a user prompt if an update is available.
     */
    private suspend fun checkVersion(
        context: Context,
        onAvailableUpdate: (GetApplicationRelease.Result.NewUpdate) -> Unit,
        onFinish: () -> Unit,
    ) {
        val updateChecker = AppUpdateChecker()
        withUIContext {
            try {
                when (
                    val result = withIOContext {
                        updateChecker.checkForUpdate(
                            context,
                            forceCheck = true,
                        )
                    }
                ) {
                    is GetApplicationRelease.Result.NewUpdate -> {
                        onAvailableUpdate(result)
                    }

                    is GetApplicationRelease.Result.NoNewUpdate -> {
                        context.toast(MR.strings.update_check_no_new_updates)
                    }

                    is GetApplicationRelease.Result.OsTooOld -> {
                        context.toast(MR.strings.update_check_eol)
                    }

                    else -> {}
                }
            } catch (e: Exception) {
                context.toast(e.message)
                logcat(LogPriority.ERROR, e)
            } finally {
                onFinish()
            }
        }
    }

    fun getVersionName(withBuildDate: Boolean): String {
        return when {
            BuildConfig.DEBUG -> {
                "Debug ${BuildConfig.COMMIT_SHA}".let {
                    if (withBuildDate) {
                        "$it (${getFormattedBuildTime()})"
                    } else {
                        it
                    }
                }
            }

            isPreviewBuildType -> {
                "Preview r${BuildConfig.COMMIT_COUNT}".let {
                    if (withBuildDate) {
                        "$it (${BuildConfig.COMMIT_SHA}, ${getFormattedBuildTime()})"
                    } else {
                        "$it (${BuildConfig.COMMIT_SHA})"
                    }
                }
            }

            else -> {
                "Stable ${BuildConfig.VERSION_NAME}".let {
                    if (withBuildDate) {
                        "$it (${getFormattedBuildTime()})"
                    } else {
                        it
                    }
                }
            }
        }
    }

    internal fun getFormattedBuildTime(): String {
        return try {
            LocalDateTime.ofInstant(
                Instant.parse(BuildConfig.BUILD_TIME),
                ZoneId.systemDefault(),
            )
                .toDateTimestampString(
                    UiPreferences.dateFormat(
                        Injekt.get<UiPreferences>().dateFormat().get(),
                    ),
                )
        } catch (e: Exception) {
            BuildConfig.BUILD_TIME
        }
    }
}
