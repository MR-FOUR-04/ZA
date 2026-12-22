package eu.kanade.tachiyomi.ui.ai

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseBrickRed
import eu.kanade.presentation.theme.VerseBrickRedDeep
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseAuthState
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseSignInResult
import eu.kanade.tachiyomi.ui.home.HomeScreen
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_ai_ready_body
import tachiyomi.i18n.verse_ai_sign_in_body
import tachiyomi.i18n.verse_ai_title
import tachiyomi.i18n.verse_generic_error
import tachiyomi.i18n.verse_library_discover_titles
import tachiyomi.i18n.verse_nav_ai
import tachiyomi.i18n.verse_profile_sign_in_unavailable
import tachiyomi.i18n.verse_profile_signing_in
import tachiyomi.i18n.verse_sign_in_google
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Center bottom-navigation destination for Verse AI.
 *
 * Requires Google sign-in; signed-out users see a focused sign-in gate
 * without fake local replies or visible usage counters.
 */
data object VerseAiTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 5u,
            title = stringResource(MR.strings.verse_nav_ai),
            icon = rememberVectorPainter(Icons.Outlined.AutoAwesome),
        )

    @Composable
    override fun Content() {
        val authManager = remember { Injekt.get<VerseAuthManager>() }
        val backendConfig = remember { Injekt.get<VerseBackendConfig>() }
        val authState by authManager.state.collectAsState()
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        var isSigningIn by remember { mutableStateOf(false) }
        var signInError by remember { mutableStateOf<String?>(null) }

        val unavailableError = stringResource(MR.strings.verse_profile_sign_in_unavailable)
        val genericError = stringResource(MR.strings.verse_generic_error)

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.verse_ai_title),
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                VerseAiEmblem()
                Spacer(modifier = Modifier.height(VerseSpacing.xl))
                Text(
                    text = stringResource(MR.strings.verse_ai_title),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(VerseSpacing.sm))

                when (authState) {
                    is VerseAuthState.SignedOut -> {
                        Text(
                            text = stringResource(MR.strings.verse_ai_sign_in_body),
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
                                    val activity = context.findActivity()
                                    if (activity == null || !backendConfig.isSignInConfigured) {
                                        signInError = unavailableError
                                        return@VersePrimaryButton
                                    }
                                    signInError = null
                                    isSigningIn = true
                                    scope.launch {
                                        val result = try {
                                            authManager.signIn(activity)
                                        } finally {
                                            isSigningIn = false
                                        }
                                        when (result) {
                                            is VerseSignInResult.Success -> signInError = null

                                            VerseSignInResult.Cancelled -> Unit

                                            is VerseSignInResult.Failure -> {
                                                signInError = if (result.errorCode == "sign_in_not_configured") {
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

                    is VerseAuthState.SignedIn -> {
                        Text(
                            text = stringResource(MR.strings.verse_ai_ready_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(VerseSpacing.xl))
                        VerseSecondaryButton(
                            text = stringResource(MR.strings.verse_library_discover_titles),
                            icon = Icons.Outlined.Explore,
                            onClick = { scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse()) } },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerseAiEmblem() {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(VerseBrickRed, VerseBrickRedDeep),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(36.dp),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
