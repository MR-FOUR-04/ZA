package eu.kanade.tachiyomi.ui.updates.calendar

import android.app.Application
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.calendar.CalendarPreferences
import eu.kanade.tachiyomi.data.calendar.ReleaseCalendarRepository
import eu.kanade.tachiyomi.data.calendar.ReleaseReminderWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.domain.calendar.CalendarItem
import tachiyomi.domain.calendar.ReleaseKind
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

enum class CalendarFilter {
    ALL,
    ANIME,
    MANGA,
}

class CalendarScreenModel(
    private val repository: ReleaseCalendarRepository = ReleaseCalendarRepository(),
    private val preferences: CalendarPreferences = CalendarPreferences(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val app: Application = Injekt.get(),
) : StateScreenModel<CalendarScreenModel.State>(State()) {

    data class State(
        val isLoading: Boolean = true,
        val items: List<CalendarItem> = emptyList(),
        val onBreak: List<CalendarItem> = emptyList(),
        val unlinkedAnime: Int = 0,
        /** Not-explicit-hentai subset shown in the hint below ALL. */
        val unlinkedAnimeNonAdult: Int = 0,
        val insufficientManga: Int = 0,
        /** Not-explicit-hentai subset shown in the hint below ALL. */
        val insufficientMangaNonAdult: Int = 0,
        val airingStale: Boolean = false,
        val filter: CalendarFilter = CalendarFilter.ALL,
        val weekOffset: Int = 0,
        val airingReminders: Boolean = false,
        val mangaDigest: Boolean = false,
        val hideAdultTitles: Boolean = true,
        val quietStartMinute: Int = 23 * 60,
        val quietEndMinute: Int = 8 * 60,
        val autoUpdateOff: Boolean = false,
        val loadFailed: Boolean = false,
    ) {
        /** Adult works only appear at the ALL content tier. */
        fun visibleItems(adultVisible: Boolean): List<CalendarItem> = items.filter { item ->
            (adultVisible || !item.isAdult) &&
                when (filter) {
                    CalendarFilter.ALL -> true
                    CalendarFilter.ANIME -> item.kind == ReleaseKind.ANIME
                    CalendarFilter.MANGA -> item.kind == ReleaseKind.MANGA
                }
        }

        fun visibleOnBreak(adultVisible: Boolean): List<CalendarItem> =
            onBreak.filter { item ->
                (adultVisible || !item.isAdult) &&
                    when (filter) {
                        CalendarFilter.ALL -> true
                        CalendarFilter.ANIME -> item.kind == ReleaseKind.ANIME
                        CalendarFilter.MANGA -> item.kind == ReleaseKind.MANGA
                    }
            }
    }

    val adultVisible: Boolean
        get() = sourcePreferences.mangaContentTier() == MangaContentTier.ALL

    private var loadJob: Job? = null

    init {
        refreshSettings()
        load()
    }

    fun load(forceRefresh: Boolean = false) {
        // A refresh tap cancels the in-flight load instead of
        // stacking a second full library scan behind it; the
        // cancelled load's CancellationException is rethrown and
        // never lands as a failure state.
        loadJob?.cancel()
        loadJob = screenModelScope.launch {
            mutableState.update { it.copy(isLoading = true, loadFailed = false) }
            try {
                val data = repository.load(forceRefresh)
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        items = data.items,
                        onBreak = data.onBreak,
                        unlinkedAnime = data.unlinkedAnime,
                        unlinkedAnimeNonAdult = data.unlinkedAnimeNonAdult,
                        insufficientManga = data.insufficientManga,
                        insufficientMangaNonAdult = data.insufficientMangaNonAdult,
                        airingStale = data.airingStale,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(isLoading = false, loadFailed = true) }
            }
        }
    }

    fun setFilter(filter: CalendarFilter) {
        mutableState.update { it.copy(filter = filter) }
    }

    fun setWeekOffset(offset: Int) {
        mutableState.update { it.copy(weekOffset = offset.coerceIn(-1, MAX_WEEK_OFFSET)) }
    }

    fun setAiringReminders(enabled: Boolean) {
        preferences.airingReminders().set(enabled)
        refreshSettings()
        ReleaseReminderWorker.setup(app, runSoon = true)
    }

    fun setMangaDigest(enabled: Boolean) {
        preferences.mangaDigest().set(enabled)
        refreshSettings()
        ReleaseReminderWorker.setup(app, runSoon = true)
    }

    fun setHideAdultTitles(enabled: Boolean) {
        preferences.hideAdultTitles().set(enabled)
        refreshSettings()
    }

    fun setQuietStartMinute(minute: Int) {
        preferences.quietStartMinute().set(minute.mod(24 * 60))
        refreshSettings()
        ReleaseReminderWorker.setup(app, runSoon = true)
    }

    fun setQuietEndMinute(minute: Int) {
        preferences.quietEndMinute().set(minute.mod(24 * 60))
        refreshSettings()
        ReleaseReminderWorker.setup(app, runSoon = true)
    }

    /** Mute/unmute one work; applies to every reminder type. */
    fun setMuted(item: CalendarItem, muted: Boolean) {
        preferences.setMuted(item.workKey, muted)
        mutableState.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.workKey == item.workKey) it.copy(muted = muted) else it
                },
                onBreak = state.onBreak.map {
                    if (it.workKey == item.workKey) it.copy(muted = muted) else it
                },
            )
        }
        ReleaseReminderWorker.setup(app, runSoon = true)
    }

    private fun refreshSettings() {
        mutableState.update {
            it.copy(
                airingReminders = preferences.airingReminders().get(),
                mangaDigest = preferences.mangaDigest().get(),
                hideAdultTitles = preferences.hideAdultTitles().get(),
                quietStartMinute = preferences.quietStartMinute().get(),
                quietEndMinute = preferences.quietEndMinute().get(),
                autoUpdateOff = libraryPreferences.autoUpdateInterval().get() == 0,
            )
        }
    }

    companion object {
        const val MAX_WEEK_OFFSET = 4
    }
}
