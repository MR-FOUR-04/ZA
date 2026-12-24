package tachiyomi.presentation.widget.entries.manga

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.LifecycleCoroutineScope
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.updates.manga.interactor.GetMangaUpdates

class MangaWidgetManager(
    private val getUpdates: GetMangaUpdates,
    private val securityPreferences: SecurityPreferences,
) {

    fun Context.init(scope: LifecycleCoroutineScope) {
        combine(
            getUpdates.subscribe(
                read = false,
                after = BaseMangaUpdatesGridGlanceWidget.DateLimit.toEpochMilli(),
            ),
            securityPreferences.useAuthenticator().changes(),
            transform = { a, b -> a to b },
        )
            .distinctUntilChanged { old, new ->
                old.second == new.second &&
                    old.first.map { it.chapterId to it.coverData.url }.toSet() ==
                    new.first.map { it.chapterId to it.coverData.url }.toSet()
            }
            .onEach {
                try {
                    MangaUpdatesGridGlanceWidget().updateAll(this)
                    MangaUpdatesGridCoverScreenGlanceWidget().updateAll(this)
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to update widget" }
                }
            }
            // Upstream failures (updates subscription,
            // distinct derivation) end the widget watch
            // quietly instead of reaching the app scope's
            // uncaught handler.
            .catch { e ->
                logcat(LogPriority.ERROR, e) { "Manga widget updates flow failed" }
            }
            .flowOn(Dispatchers.Default)
            .launchIn(scope)
    }
}
