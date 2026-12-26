package eu.kanade.tachiyomi.ui.updates

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.domain.ui.model.NavStyle
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.firstrun.VerseTourController
import eu.kanade.tachiyomi.ui.firstrun.tourTarget
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.updates.anime.animeUpdatesTab
import eu.kanade.tachiyomi.ui.updates.calendar.CalendarScreen
import eu.kanade.tachiyomi.ui.updates.manga.mangaUpdatesTab
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.label_recent_updates
import tachiyomi.i18n.verse_calendar_segment_calendar
import tachiyomi.i18n.verse_calendar_segment_updates
import tachiyomi.presentation.core.i18n.stringResource

data object UpdatesTab : Tab {

    /**
     * Segment requested from outside composition (release-reminder
     * notification tap via MainActivity). Hoisted here because the
     * tab may not be composed yet when the intent arrives; Content
     * consumes and clears it, so it can never stick.
     */
    private var requestedSegment by mutableStateOf<Int?>(null)

    /** Land on the Calendar segment next time this tab shows. */
    fun requestCalendar() {
        requestedSegment = SEGMENT_CALENDAR
    }

    /** Land on the Updates segment next time this tab shows. */
    fun requestUpdates() {
        requestedSegment = SEGMENT_UPDATES
    }

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_updates_enter)
            val index: UShort = when (currentNavigationStyle()) {
                NavStyle.VERSE -> 5u
                NavStyle.MOVE_UPDATES_TO_MORE -> 5u
                NavStyle.MOVE_HISTORY_TO_MORE -> 2u
                NavStyle.MOVE_BROWSE_TO_MORE -> 2u
                NavStyle.MOVE_MANGA_TO_MORE -> 1u
            }
            return TabOptions(
                index = index,
                title = stringResource(MR.strings.label_recent_updates),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }
    override suspend fun onReselect(navigator: Navigator) {
        navigator.push(DownloadsTab)
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val fromMore = true // Verse reaches Updates from More

        // Updates | Calendar segment: recent updates keep their
        // anime/manga tabs; the release calendar lives beside them
        // instead of taking a new bottom-nav slot.
        var segment by rememberSaveable {
            mutableIntStateOf(requestedSegment ?: SEGMENT_UPDATES)
        }
        LaunchedEffect(requestedSegment) {
            requestedSegment?.let { requested ->
                segment = requested
                requestedSegment = null
            }
        }
        Column(modifier = Modifier.fillMaxSize()) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .tourTarget(VerseTourController.TARGET_UPDATES),
            ) {
                SegmentedButton(
                    selected = segment == SEGMENT_UPDATES,
                    onClick = { segment = SEGMENT_UPDATES },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text(stringResource(MR.strings.verse_calendar_segment_updates))
                }
                SegmentedButton(
                    selected = segment == SEGMENT_CALENDAR,
                    onClick = { segment = SEGMENT_CALENDAR },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) {
                    Text(stringResource(MR.strings.verse_calendar_segment_calendar))
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                if (segment == SEGMENT_CALENDAR) {
                    CalendarScreen(contentPadding = PaddingValues(0.dp))
                } else {
                    // The Updates/Calendar segment already names this
                    // screen; the app bar keeps back + refresh actions
                    // without repeating "Recent updates" under it.
                    TabbedScreen(
                        titleRes = MR.strings.label_recent_updates,
                        showTitle = false,
                        tabs = persistentListOf(
                            animeUpdatesTab(context, fromMore),
                            mangaUpdatesTab(context, fromMore),
                        ),
                    )
                }
            }
        }

        LaunchedEffect(Unit) {
            (context as? MainActivity)?.ready = true
        }
    }
}

private const val SEGMENT_UPDATES = 0
private const val SEGMENT_CALENDAR = 1
private const val TAB_ANIME = 0
private const val TAB_MANGA = 1
