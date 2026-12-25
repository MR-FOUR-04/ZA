package eu.kanade.presentation.more.settings.screen.about

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.mikepenz.aboutlibraries.ui.compose.util.htmlReadyLicenseContent
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.MR
import tachiyomi.i18n.licenses
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

class OpenSourceLicensesScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.licenses),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            val libraries by produceLibraries(R.raw.aboutlibraries)
            val context = LocalContext.current
            // Model weights are downloaded, not bundled, so AboutLibraries
            // cannot see them: surface the shipped notice asset here.
            val enhanceNotice = remember {
                runCatching {
                    context.assets.open("licenses/verse-enhance-licenses.txt")
                        .bufferedReader().use { it.readText() }
                }.getOrDefault("")
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                if (enhanceNotice.isNotEmpty()) {
                    ListItem(
                        headlineContent = {
                            Text("Verse Enhance — DDColor / Real-ESRGAN / ONNX Runtime")
                        },
                        supportingContent = {
                            Text("Apache-2.0 / BSD-3-Clause / MIT")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                navigator.push(
                                    OpenSourceLibraryLicenseScreen(
                                        name = "Verse Enhance",
                                        license = "<pre>" + enhanceNotice + "</pre>",
                                    ),
                                )
                            }
                            .padding(horizontal = 8.dp),
                    )
                }
                LibrariesContainer(
                    libraries = libraries,
                    modifier = Modifier
                        .fillMaxSize(),
                    onLibraryClick = {
                        navigator.push(
                            OpenSourceLibraryLicenseScreen(
                                name = it.name,
                                license = it.licenses.firstOrNull()
                                    ?.htmlReadyLicenseContent.orEmpty(),
                            ),
                        )
                        true
                    },
                )
            }
        }
    }
}
