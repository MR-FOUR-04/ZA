package eu.kanade.tachiyomi.data.backup

import android.net.Uri
import tachiyomi.core.common.storage.extension
import tachiyomi.domain.storage.service.StorageManager

/**
 * One automatic backup file found in a known autobackup
 * folder, with the metadata the restore lists show.
 */
data class AutomaticBackupFile(
    val uri: Uri,
    val name: String,
    val lastModified: Long,
    val sizeBytes: Long,
)

/**
 * Every automatic backup Verse can still reach, newest
 * first: the current folder's, the app-folder fallback's
 * (where backups land while the chosen folder is
 * unreachable), and previous locations'. Listing them in
 * the restore flow is what makes a fallback backup
 * restorable at all — the manual file picker cannot
 * browse the app folder on Android 11+, during the outage
 * or after it. The URIs feed the existing restore path
 * unchanged: SAF document URIs ride the persisted tree
 * grant, and app-folder file URIs need no grant, exactly
 * as when BackupCreator validates the file it just wrote.
 * A folder whose grant was revoked, or that vanished,
 * contributes nothing instead of failing the listing.
 */
fun StorageManager.knownAutomaticBackupFiles(): List<AutomaticBackupFile> {
    return getKnownAutomaticBackupsDirectories()
        .flatMap { dir ->
            runCatching { dir.listFiles() }.getOrNull().orEmpty().toList()
        }
        .mapNotNull { file ->
            runCatching {
                if (!file.isFile || !file.extension.equals(BACKUP_EXTENSION, ignoreCase = true)) {
                    return@runCatching null
                }
                AutomaticBackupFile(
                    uri = file.uri,
                    name = file.name ?: return@runCatching null,
                    lastModified = file.lastModified(),
                    sizeBytes = file.length(),
                )
            }.getOrNull()
        }
        .distinctBy { it.uri.toString() }
        .sortedWith(
            compareByDescending<AutomaticBackupFile> { it.lastModified }
                .thenByDescending { it.name },
        )
}

private const val BACKUP_EXTENSION = "tachibk"
