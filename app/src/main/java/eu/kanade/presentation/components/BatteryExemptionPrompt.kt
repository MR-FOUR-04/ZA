package eu.kanade.presentation.components

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.tachiyomi.util.system.powerManager
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.i18n.MR
import tachiyomi.i18n.battery_optimization_setting_activity_not_found
import tachiyomi.i18n.pref_disable_battery_optimization
import tachiyomi.i18n.pref_disable_battery_optimization_summary
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource

/**
 * In-context battery-exemption prompt for periodic background work
 * (library updates, auto-backups). OEM battery managers (MIUI
 * autostart, Samsung sleeping apps) silently defer that work; when
 * the last successful run is stale beyond twice the configured
 * interval and the app is not exempt, surface the exemption request
 * where the staleness is visible instead of burying it in Settings.
 */
@Composable
fun BatteryExemptionPrompt(
    lastRunTimestamp: Long,
    intervalHours: Int,
    modifier: Modifier = Modifier,
) {
    if (intervalHours <= 0 || lastRunTimestamp <= 0L) {
        return
    }
    val staleAfterMs = 2L * intervalHours * 60L * 60L * 1000L
    if (System.currentTimeMillis() - lastRunTimestamp <= staleAfterMs) {
        return
    }

    val context = LocalContext.current
    if (context.powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
        return
    }

    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
            modifier = Modifier.padding(VerseSpacing.md),
        ) {
            Text(
                text = stringResource(MR.strings.pref_disable_battery_optimization),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = stringResource(MR.strings.pref_disable_battery_optimization_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = {
                    try {
                        @SuppressLint("BatteryLife")
                        val intent = Intent().apply {
                            action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                            data = "package:${context.packageName}".toUri()
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (e: ActivityNotFoundException) {
                        context.toast(MR.strings.battery_optimization_setting_activity_not_found)
                    }
                },
            ) {
                Text(text = stringResource(MR.strings.pref_disable_battery_optimization))
            }
        }
    }
}
