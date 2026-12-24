package eu.kanade.tachiyomi.ui.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.authenticate
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.isAuthenticationSupported
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_cancel
import tachiyomi.i18n.pref_category_nsfw_content
import tachiyomi.i18n.pref_manga_content_tier
import tachiyomi.i18n.pref_manga_content_tier_all
import tachiyomi.i18n.pref_manga_content_tier_safe_only
import tachiyomi.i18n.verse_profile_content_tier_message
import tachiyomi.i18n.verse_tier_auth_failed
import tachiyomi.i18n.verse_tier_lock_needed
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * The one content-setting dialog, used everywhere the setting
 * matters (Settings hub, Sources room tier row, tier-empty store
 * cards). Raising the level keeps the device confirmation gate and
 * fails closed: no activity, no raise. Lowering is instant.
 */
@Composable
fun ContentTierDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sourcePreferences = remember { Injekt.get<SourcePreferences>() }
    val contentTier by sourcePreferences.mangaContentTierChanges()
        .collectAsState(initial = sourcePreferences.mangaContentTier())
    // Saveable so a rotation during the device prompt keeps the
    // dialog's state instead of silently closing it. The tier
    // itself only ever changes on a confirmed raise, so a
    // rotation can never half-apply one.
    var authInProgress by rememberSaveable { mutableStateOf(false) }
    var showLockNeeded by rememberSaveable { mutableStateOf(false) }
    var showAuthFailed by rememberSaveable { mutableStateOf(false) }

    // A recreated composition (rotation) has no authentication
    // running anymore: release the in-progress lock so Cancel
    // works again. The tier stays unchanged — fail closed.
    LaunchedEffect(Unit) {
        authInProgress = false
    }

    fun onTierSelected(tier: MangaContentTier) {
        if (authInProgress) return
        if (tier == contentTier) {
            onDismiss()
            return
        }
        if (tier.ordinal < contentTier.ordinal) {
            // Lowering is instant.
            sourcePreferences.setMangaContentTier(tier)
            onDismiss()
            return
        }
        // Raising keeps the device confirmation gate and fails
        // closed: no activity or no device lock, no raise. The
        // dialog stays open during authentication so the coroutine
        // is not cancelled by dismissal.
        val activity = context as? FragmentActivity
        if (activity == null || !context.isAuthenticationSupported()) {
            showLockNeeded = true
            return
        }
        showLockNeeded = false
        showAuthFailed = false
        authInProgress = true
        scope.launch {
            // A throwing prompt must never wedge the dialog with
            // authInProgress stuck on: any failure counts as denied
            // (fail closed) and the flag always resets.
            val allowed = try {
                activity.authenticate(
                    title = context.stringResource(MR.strings.pref_category_nsfw_content),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            } finally {
                authInProgress = false
            }
            if (allowed) {
                sourcePreferences.setMangaContentTier(tier)
                onDismiss()
            } else {
                // A denied or failed prompt says so plainly
                // instead of silently doing nothing.
                showAuthFailed = true
            }
        }
    }

    AlertDialog(
        // While the device confirmation is in flight the dialog
        // cannot vanish: dismiss requests (outside tap, back) are
        // ignored and Cancel is disabled, so the pre-prompt window
        // never silently drops the pending raise.
        onDismissRequest = { if (!authInProgress) onDismiss() },
        title = { Text(text = stringResource(MR.strings.pref_manga_content_tier)) },
        text = {
            // The M3 AlertDialog text slot does not scroll: at
            // large fontScale the radio rows below the fold were
            // clipped and the tier could not be raised at all.
            // The slot's height is finite, so a scrolling column
            // wraps when the content fits and scrolls when it
            // does not; every row stays reachable. Only the slot
            // container changes — selection, the device gate on
            // raise and fail-closed behavior are untouched.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text = stringResource(MR.strings.verse_profile_content_tier_message))
                if (showLockNeeded) {
                    Text(
                        text = stringResource(MR.strings.verse_tier_lock_needed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = VerseSpacing.sm),
                    )
                }
                if (showAuthFailed) {
                    Text(
                        text = stringResource(MR.strings.verse_tier_auth_failed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = VerseSpacing.sm),
                    )
                }
                // Two choices only (Rabah, 2026-12-18): Safe hides
                // explicit 18+ and shows mixed sources; the legacy
                // SAFE_AND_MIXED value has the same visibility and
                // reads as Safe selected. Tapping Safe from the
                // legacy value writes SAFE_ONLY (a lowering, so no
                // device gate); raising to All keeps the gate.
                listOf(MangaContentTier.SAFE_ONLY, MangaContentTier.ALL).forEach { tier ->
                    val tierLabel = stringResource(
                        when (tier) {
                            MangaContentTier.ALL ->
                                MR.strings.pref_manga_content_tier_all

                            else ->
                                MR.strings.pref_manga_content_tier_safe_only
                        },
                    )
                    val tierSelected = if (tier == MangaContentTier.ALL) {
                        contentTier == MangaContentTier.ALL
                    } else {
                        contentTier != MangaContentTier.ALL
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics(mergeDescendants = true) {
                                contentDescription = tierLabel
                                role = Role.RadioButton
                                selected = tierSelected
                            }
                            .clickable { onTierSelected(tier) }
                            .padding(vertical = VerseSpacing.xs),
                    ) {
                        // The row is the one radio stop; the
                        // button only shows state.
                        RadioButton(
                            selected = tierSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = verseGoldTextColor(),
                            ),
                        )
                        Text(text = tierLabel)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                // Cancel stays neutral: choosing a tier is the
                // action, cancelling never competes with it.
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = onDismiss,
                enabled = !authInProgress,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
    )
}
