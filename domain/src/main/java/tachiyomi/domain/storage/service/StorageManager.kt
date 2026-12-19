package tachiyomi.domain.storage.service

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn

class StorageManager(
    private val context: Context,
    storagePreferences: StoragePreferences,
) {

    private val scope = CoroutineScope(Dispatchers.IO)

    private var baseDir: UniFile? = getBaseDir(storagePreferences.baseStorageDirectory().get())

    private val _changes: Channel<Unit> = Channel(Channel.UNLIMITED)
    val changes = _changes.receiveAsFlow()
        .shareIn(scope, SharingStarted.Lazily, 1)

    init {
        // Remember every base folder downloads have lived in, so
        // downloads orphaned by a location change stay countable
        // and deletable instead of vanishing from the totals.
        rememberBaseDir(storagePreferences.baseStorageDirectory().get())
        storagePreferences.baseStorageDirectory().changes()
            .drop(1)
            .distinctUntilChanged()
            .onEach { uri ->
                rememberBaseDir(uri)
                baseDir = getBaseDir(uri)
                baseDir?.let { parent ->
                    parent.createDirectory(AUTOMATIC_BACKUPS_PATH)
                    parent.createDirectory(LOCAL_SOURCE_PATH)
                    parent.createDirectory(LOCAL_ANIMESOURCE_PATH)
                    parent.createDirectory(DOWNLOADS_PATH).also {
                        DiskUtil.createNoMediaFile(it, context)
                    }
                    parent.createDirectory(MPV_CONFIG_PATH)?.let { mpvDir ->
                        mpvDir.createDirectory(FONTS_PATH)
                        mpvDir.createDirectory(SCRIPTS_PATH)
                        mpvDir.createDirectory(SCRIPT_OPTS_PATH)
                        mpvDir.createDirectory(SHADERS_PATH)
                    }
                }
                _changes.send(Unit)
            }
            .launchIn(scope)
    }

    private fun getBaseDir(uri: String): UniFile? {
        val parsed = uri.toUri()
        // The app-specific default folder may not exist yet on first run;
        // create plain file paths so downloads work without a folder pick.
        if (parsed.scheme == "file") {
            parsed.path?.let { path ->
                runCatching { java.io.File(path).mkdirs() }
            }
        }
        return UniFile.fromUri(context, parsed)
            .takeIf { it?.exists() == true }
    }

    fun getAutomaticBackupsDirectory(): UniFile? {
        return baseDir?.createDirectory(AUTOMATIC_BACKUPS_PATH)
    }

    fun getDownloadsDirectory(): UniFile? {
        return baseDir?.createDirectory(DOWNLOADS_PATH)
    }

    /**
     * Downloads folders of every remembered base location: the
     * current one first (created if needed), then previous
     * locations whose downloads folder still exists. Size and
     * delete-all accounting use this so a location change never
     * orphans downloads invisibly.
     */
    fun getKnownDownloadsDirectories(): List<UniFile> {
        val current = getDownloadsDirectory()
        val previous = knownBaseDirs()
            .mapNotNull { uri -> getBaseDir(uri)?.findFile(DOWNLOADS_PATH) }
            .filter { dir -> dir.exists() }
        // The same folder can be remembered under two URI
        // forms (tree vs document URI, percent-encoded vs
        // decoded segments, a trailing slash): dedupe on the
        // canonical key so its bytes are never counted — or
        // swept — twice. The current folder wins its key.
        return (listOfNotNull(current) + previous)
            .distinctBy { dir -> canonicalDirKey(dir.uri) }
    }

    /**
     * Canonical identity of a directory URI for dedupe:
     * content URIs collapse to authority + document id (tree
     * and document forms of one folder share the id), file
     * URIs to their canonical path, and anything else to its
     * normalized string form (scheme and authority
     * lowercased, percent-escapes decoded, trailing slash
     * dropped).
     */
    private fun canonicalDirKey(uri: Uri): String {
        return when (uri.scheme?.lowercase()) {
            "content" -> {
                // Document id first: a tree-document URI
                // names the folder itself, while its tree id
                // names the picked root above it.
                val documentId = when {
                    DocumentsContract.isDocumentUri(context, uri) ->
                        DocumentsContract.getDocumentId(uri)
                    DocumentsContract.isTreeUri(uri) ->
                        DocumentsContract.getTreeDocumentId(uri)
                    else -> null
                }
                if (documentId != null) {
                    "content://${uri.authority}/$documentId"
                } else {
                    normalizedUriString(uri)
                }
            }
            "file" -> {
                val path = uri.path
                if (path != null) {
                    "file://" + java.io.File(path).canonicalPath
                } else {
                    normalizedUriString(uri)
                }
            }
            else -> normalizedUriString(uri)
        }
    }

    private fun normalizedUriString(uri: Uri): String {
        val decodedPath = uri.pathSegments.joinToString("/") { segment ->
            Uri.decode(segment)
        }
        val authority = uri.authority?.lowercase().orEmpty()
        return "${uri.scheme?.lowercase()}://$authority/$decodedPath".trimEnd('/')
    }

    private fun knownBaseDirs(): List<String> {
        return context.getSharedPreferences(KNOWN_DIRS_PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_KNOWN_BASE_DIRS, emptySet())
            .orEmpty()
            .distinctBy { uri -> canonicalDirKey(uri.toUri()) }
    }

    private fun rememberBaseDir(uri: String) {
        if (uri.isBlank()) return
        val prefs = context.getSharedPreferences(KNOWN_DIRS_PREFS, Context.MODE_PRIVATE)
        val known = prefs.getStringSet(KEY_KNOWN_BASE_DIRS, emptySet()).orEmpty()
        if (uri !in known) {
            prefs.edit().putStringSet(KEY_KNOWN_BASE_DIRS, known + uri).apply()
        }
    }

    fun getLocalMangaSourceDirectory(): UniFile? {
        return baseDir?.createDirectory(LOCAL_SOURCE_PATH)
    }

    fun getLocalAnimeSourceDirectory(): UniFile? {
        return baseDir?.createDirectory(LOCAL_ANIMESOURCE_PATH)
    }

    fun getFontsDirectory(): UniFile? {
        return getMPVConfigDirectory()?.createDirectory(FONTS_PATH)
    }

    fun getScriptsDirectory(): UniFile? {
        return getMPVConfigDirectory()?.createDirectory(SCRIPTS_PATH)
    }

    fun getScriptOptsDirectory(): UniFile? {
        return getMPVConfigDirectory()?.createDirectory(SCRIPT_OPTS_PATH)
    }

    fun getShadersDirectory(): UniFile? {
        return getMPVConfigDirectory()?.createDirectory(SHADERS_PATH)
    }

    fun getMPVConfigDirectory(): UniFile? {
        return baseDir?.createDirectory(MPV_CONFIG_PATH)
    }
}

private const val KNOWN_DIRS_PREFS = "verse_known_storage_dirs"
private const val KEY_KNOWN_BASE_DIRS = "known_base_dirs"

private const val AUTOMATIC_BACKUPS_PATH = "autobackup"
private const val DOWNLOADS_PATH = "downloads"
private const val LOCAL_SOURCE_PATH = "local"
private const val LOCAL_ANIMESOURCE_PATH = "localanime"
private const val MPV_CONFIG_PATH = "mpv-config"
private const val FONTS_PATH = "fonts"
const val SCRIPTS_PATH = "scripts"
const val SCRIPT_OPTS_PATH = "script-opts"
private const val SHADERS_PATH = "shaders"
