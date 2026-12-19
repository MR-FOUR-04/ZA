package tachiyomi.domain.storage.service

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class StorageManager(
    private val context: Context,
    private val storagePreferences: StoragePreferences,
) {

    // SupervisorJob: a failure in one child (the preference
    // collector below, or the shared changes flow) must not
    // cancel the scope and take the other child down with
    // it — the collector is the only path that applies a
    // folder re-pick, so losing it would freeze storage on
    // the old folder until process restart.
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * The live base folder and whether it is the app-folder
     * fallback, published as ONE snapshot. The pair must
     * never live in two separate fields: adoption and
     * recovery update folder and flag together, and a
     * reader straddling two fields can pair the fallback
     * folder with a stale "not fallback" flag (a backup
     * lands in the fallback with no fallback notice) or
     * the recovered folder with a stale "fallback" flag
     * (a false notice). A single volatile holder makes
     * every read observe a pair that was simultaneously
     * true. Invariant: isFallback is true only for the
     * fallback folder — the publishers below only ever
     * pair true with it.
     */
    @Volatile
    private var baseState: ResolvedBaseDir = ResolvedBaseDir(
        getBaseDir(storagePreferences.baseStorageDirectory().get()),
        false,
    )

    /**
     * Serializes publishing so the fallback flip
     * is detected against the latest published state:
     * exactly one publisher emits the change per
     * transition, and the fallback flow can never be left
     * describing an older state than [baseState]. Held
     * only around the publish itself — nothing inside it
     * calls back into resolution, so it cannot deadlock.
     * The guarded publish re-reads the stored preference
     * inside it; that is a plain preference read, which
     * never calls back into resolution either.
     * Declared above init alongside [baseState]: the
     * preference flow launched from init publishes
     * through it, so both fields must already exist when
     * the init block runs.
     */
    private val baseStateLock = Any()

    private val _usingFallbackStorage = MutableStateFlow(false)

    /**
     * True while the chosen storage folder is unreachable and
     * the app-specific folder is standing in for it. Updated
     * whenever [resolveBaseDir] re-evaluates the folder, so
     * the UI can say so instead of silently relocating
     * downloads and backups.
     */
    val usingFallbackStorage: StateFlow<Boolean> = _usingFallbackStorage.asStateFlow()

    /**
     * Publishes [dir] and its fallback flag as one atomic
     * snapshot (see [baseState]), but only while the
     * stored preference still holds [prefAtStart] — the
     * value the resolving pass derived [dir] from. A re-pick
     * landing mid-pass makes the preference flow publish the
     * new folder; an unguarded publish from the stale pass
     * would then overwrite it, leaving storage on the old
     * folder while Settings shows the new one until the old
     * folder dies or is re-picked. The preference is
     * re-read inside [baseStateLock], the same lock the
     * flow publishes through, so the check and the publish
     * are atomic against the flow's publish: whichever
     * lands second sees the other's result. Returns whether
     * the pair was published; false means the preference
     * moved and the caller must re-derive instead of
     * reporting the stale pair.
     */
    private fun publishBaseStateIfPrefCurrent(
        dir: UniFile?,
        isFallback: Boolean,
        prefAtStart: String,
    ): Boolean {
        synchronized(baseStateLock) {
            if (storagePreferences.baseStorageDirectory().get() != prefAtStart) {
                return false
            }
            publishBaseStateLocked(dir, isFallback)
            return true
        }
    }

    /**
     * The publish itself, for callers already holding
     * [baseStateLock]: stores the pair as one snapshot and
     * emits the change when the fallback state flips —
     * adoption and recovery both relocate where downloads
     * and backups live, so caches are invalidated now
     * instead of at their next periodic refresh. Callers
     * remember the folder BEFORE publishing, so caches
     * invalidated by the flip already see it in the
     * remembered set. trySend on the unlimited channel
     * never blocks the caller, whatever thread resolved
     * the folder. Flip-only emission is also what makes a
     * duplicate publish of the same pair harmless.
     */
    private fun publishBaseStateLocked(dir: UniFile?, isFallback: Boolean) {
        val flipped = baseState.isFallback != isFallback
        baseState = ResolvedBaseDir(dir, isFallback)
        _usingFallbackStorage.value = isFallback
        if (flipped) {
            _changes.trySend(Unit)
        }
    }

    /**
     * Re-evaluates the storage folder and reports whether the
     * app-specific fallback folder is currently in use.
     */
    fun isUsingFallbackStorage(): Boolean {
        // Single resolution pass: reading the flag in a
        // second step could describe a different folder
        // than the one the pass just resolved.
        return resolveBaseDirWithFallback().isFallback
    }

    private val _changes: Channel<Unit> = Channel(Channel.UNLIMITED)
    val changes = _changes.receiveAsFlow()
        .shareIn(scope, SharingStarted.Lazily, 1)

    /**
     * Guards the remembered-folders read-modify-write.
     * rememberBaseDir is reached from init, the preference
     * flow, and resolveBaseDir on arbitrary threads, and
     * two unguarded passes can each read the old set and
     * write back only their own addition, silently losing
     * the other folder. synchronized (not a coroutine
     * Mutex) because several callers are not suspend
     * functions. The lock is held only around the
     * preference access itself — nothing inside it calls
     * back into resolution, so it cannot deadlock.
     * Declared above init: init calls rememberBaseDir,
     * which synchronizes on this lock, so the field must
     * already exist when the init block runs.
     */
    private val knownDirsLock = Any()

    init {
        // Remember every base folder downloads have lived in, so
        // downloads orphaned by a location change stay countable
        // and deletable instead of vanishing from the totals.
        rememberBaseDir(storagePreferences.baseStorageDirectory().get())
        // No distinctUntilChanged here: changes() ends in
        // conflate(), which sits upstream of where distinct
        // would run, so a value conflated away while onEach
        // is busy never updates distinct's last-seen value.
        // A guarded resolve publish can then move baseState
        // to a folder distinct has never seen, and a later
        // re-pick back to distinct's last value is
        // suppressed permanently — storage stays on the
        // wrong folder while Settings shows the re-picked
        // one. Duplicate emissions are harmless instead:
        // the publish emits only on a fallback flip,
        // rememberBaseDir dedupes, and createDirectory is
        // already called on every getter access below.
        storagePreferences.baseStorageDirectory().changes()
            .drop(1)
            .onEach { uri ->
                try {
                    // Remember the emitted pick and the live
                    // preference (usually the same): a pick
                    // conflated away upstream never reaches
                    // this collector, but any pick that does
                    // is remembered before publishing, so its
                    // downloads stay countable.
                    rememberBaseDir(uri)
                    // Re-read the preference instead of
                    // trusting the emission: the emission was
                    // read when the change fired, and a newer
                    // pick may have landed while this pass
                    // was queued behind a slow SAF call.
                    // Publishing the stale emission would
                    // move storage backwards; publishing the
                    // live preference (guarded, so a pick
                    // landing mid-pass declines and its own
                    // emission publishes instead) always
                    // lands on the folder Settings shows.
                    val currentPref = storagePreferences.baseStorageDirectory().get()
                    rememberBaseDir(currentPref)
                    val newDir = getBaseDir(currentPref)
                    // Publish folder and flag as one snapshot: a
                    // resolve landing mid-update must never pair
                    // the old fallback folder with the cleared
                    // flag, nor the new folder with the stale one.
                    if (publishBaseStateIfPrefCurrent(newDir, false, currentPref)) {
                        newDir?.let { parent ->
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
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One SAF failure must not kill the
                    // collector: it is the only path that
                    // applies a re-pick, and a dead collector
                    // freezes storage on the old folder until
                    // process restart. The next emission (or
                    // the next resolve's self-heal) retries.
                    logcat(LogPriority.ERROR, e)
                } finally {
                    // Notify in finally, not after the
                    // createDirectory chain: a SAF throw there,
                    // after a successful publish, would otherwise
                    // skip the notification and leave caches
                    // describing the old folder until their
                    // periodic refresh. trySend on the unlimited
                    // channel never suspends, so it is safe while
                    // unwinding, including cancellation;
                    // consumers only re-resolve, which is
                    // idempotent, so the extra send alongside a
                    // flip's own trySend in the locked publish is
                    // harmless. Sending even when the publish
                    // declined or an earlier step threw is
                    // likewise safe: the re-resolve self-heals to
                    // the live preference.
                    _changes.trySend(Unit)
                }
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

    /**
     * The live base directory. A folder whose SAF grant was revoked,
     * whose SD card was removed, or that was deleted makes the folder
     * cached in [baseState] dead: re-resolve it from the stored
     * preference (which
     * recovers in-process when the folder returns), and if it is still
     * unreachable fall back to the app-specific folder so backups and
     * downloads keep working instead of failing silently forever.
     */
    private fun resolveBaseDir(): UniFile? {
        return resolveBaseDirWithFallback().dir
    }

    /**
     * One resolution pass reporting the folder and whether
     * it is the fallback together: a caller that writes to
     * the folder and reports the fallback state must read
     * both from the same pass, or a recovery landing
     * between two resolutions makes the report describe a
     * different folder than the one written to.
     */
    private fun resolveBaseDirWithFallback(): ResolvedBaseDir {
        // One volatile read: folder and flag always come
        // from the same published snapshot, so every pair
        // returned below was simultaneously true.
        val snapshot = baseState
        val current = snapshot.dir
        if (current != null && current.exists() && !snapshot.isFallback) {
            // Self-heal: the snapshot must still be the
            // folder the preference names. A publish path
            // that moved baseState without the preference
            // flow's correcting publish landing (a conflated
            // emission, a declined guard) would otherwise
            // strand storage on a folder Settings no longer
            // shows, forever, because this fast path kept
            // returning it. On mismatch, fall through to
            // the slow path, which re-derives from the
            // preference: it returns an existing snapshot
            // only when that snapshot is verified current
            // for the attempt (a fallback adoption already
            // landed, or a canonical match with the
            // preference the attempt started from), and
            // otherwise guarded-publishes the resolved
            // folder or adopts the fallback.
            // The canonical key collapses URI spellings of
            // one folder (tree vs document, path spellings)
            // so a mere respelling does not churn the slow
            // path; for content URIs it is pure URI parsing,
            // cheaper than the exists() probe above. The
            // fallback snapshot needs no such check: it
            // never fast-returns (the condition requires
            // !isFallback), so every resolve while on the
            // fallback already re-probes the chosen folder
            // in the slow path and recovers the moment it
            // returns.
            val prefNow = storagePreferences.baseStorageDirectory().get()
            if (canonicalDirKey(current.uri) == canonicalDirKey(prefNow.toUri())) {
                return ResolvedBaseDir(current, false)
            }
        }
        // Slow path. A re-pick can land while a pass is
        // resolving: the preference flow publishes the new
        // folder, and this pass must not overwrite it with a
        // pair derived from the old preference (storage would
        // stay on the old folder while Settings shows the
        // new one). Publishes are therefore guarded on the
        // preference still holding the value the attempt
        // started from; when it moved, the pass re-derives
        // once from the new value. Bounded: after one retry
        // the latest published snapshot stands, so a
        // preference flapping mid-pass still terminates with
        // a coherent pair.
        var retried = false
        while (true) {
            val prefAtStart = storagePreferences.baseStorageDirectory().get()
            val resolved = getBaseDir(prefAtStart)
            if (resolved != null) {
                // Remember the chosen folder before
                // publishing, mirroring the preference flow:
                // a pick whose flow emission was conflated
                // away is published only from here, and
                // without remembering, downloads written to
                // it would drop out of the known-dirs
                // accounting after the next pick. Inert if
                // the guarded publish declines — the folder
                // was genuinely picked, and remembering only
                // ever adds to the accounting set.
                rememberBaseDir(prefAtStart)
                if (publishBaseStateIfPrefCurrent(resolved, false, prefAtStart)) {
                    return ResolvedBaseDir(resolved, false)
                }
            } else {
                // The chosen folder is unreachable. Re-read the
                // snapshot: a concurrent adoption or recovery may
                // have published a live folder while this pass was
                // resolving. Return it only when it is verified
                // current for this attempt — a fallback adoption
                // already landed, or the snapshot is the very
                // folder this attempt's preference names (the
                // flow just published it, and this pass's probe
                // raced a transient SAF failure). A live snapshot
                // of a PREVIOUS pick is not current: the flow's
                // publish for the new pick may have thrown before
                // publishing, or its emission may have been
                // conflated away, leaving the old folder in
                // baseState while Settings shows the new,
                // now-dead one. Returning the old folder here
                // would strand downloads on it silently, forever
                // — no fallback adoption, no fallback notice.
                // Fall through to the guarded fallback adoption
                // below instead; if the preference moved
                // mid-attempt, the adoption's guarded publish
                // declines and the tail below returns the flow's
                // newer snapshot.
                val latest = baseState
                val latestDir = latest.dir
                if (latestDir != null &&
                    latestDir.exists() &&
                    (
                        latest.isFallback ||
                            canonicalDirKey(latestDir.uri) == canonicalDirKey(prefAtStart.toUri())
                        )
                ) {
                    return ResolvedBaseDir(latestDir, latest.isFallback)
                }
                val fallback = fallbackBaseDir()
                if (fallback != null) {
                    // The fallback is a real downloads location now:
                    // remember it so downloads saved during the outage
                    // stay indexed, sized, and deletable after the
                    // chosen folder returns, instead of vanishing.
                    // Remembered before the publish below flips the
                    // fallback state and emits the change, so caches
                    // invalidated by the flip already see the fallback
                    // in the remembered set. The publish is atomic:
                    // no concurrent resolve can observe the fallback
                    // folder paired with a stale "not fallback" flag.
                    rememberBaseDir(fallback.uri.toString())
                    if (publishBaseStateIfPrefCurrent(fallback, true, prefAtStart)) {
                        return ResolvedBaseDir(fallback, true)
                    }
                } else if (storagePreferences.baseStorageDirectory().get() == prefAtStart) {
                    // The chosen folder is unreachable and no
                    // fallback exists, for the preference this
                    // attempt started from, which is still
                    // current: nothing is reachable.
                    return ResolvedBaseDir(null, false)
                }
            }
            // The preference moved mid-attempt and the guarded
            // publish declined (or there was no fallback to
            // publish for a preference that is no longer
            // current), so no stale pair was published. If the
            // flow already published the new folder, its
            // snapshot is the coherent answer; the match goes
            // through the canonical key because one folder can
            // be named by two URI forms (tree vs document,
            // file path spellings). Otherwise loop once to
            // re-derive from the new preference.
            val latest = baseState
            val latestDir = latest.dir
            val prefNow = storagePreferences.baseStorageDirectory().get()
            if (!latest.isFallback &&
                latestDir != null &&
                latestDir.exists() &&
                canonicalDirKey(latestDir.uri) == canonicalDirKey(prefNow.toUri())
            ) {
                return ResolvedBaseDir(latestDir, false)
            }
            if (retried) {
                // The preference kept moving through the retry:
                // return the latest published pair if its folder
                // is still live, rather than publish a stale
                // one. The pair was simultaneously true, and
                // the flow's publish for the newest pick lands
                // independently.
                return if (latestDir != null && latestDir.exists()) {
                    ResolvedBaseDir(latestDir, latest.isFallback)
                } else {
                    ResolvedBaseDir(null, false)
                }
            }
            retried = true
        }
    }

    /**
     * A base folder paired with whether it is the
     * app-folder fallback. The published [baseState]
     * snapshot and one resolution pass's result share
     * this shape so the pair is never split across
     * separately updated fields.
     */
    private data class ResolvedBaseDir(
        val dir: UniFile?,
        val isFallback: Boolean,
    )

    private fun fallbackBaseDir(): UniFile? {
        val fallbackDir = context.getExternalFilesDir(null) ?: context.filesDir
        return UniFile.fromFile(fallbackDir)?.takeIf { it.exists() }
    }

    fun getAutomaticBackupsDirectory(): UniFile? {
        return resolveBaseDir()?.createDirectory(AUTOMATIC_BACKUPS_PATH)
    }

    /**
     * The automatic-backup folder and whether it is the
     * app-folder fallback, from a single resolution pass.
     * Null when no folder is reachable at all.
     */
    fun getAutomaticBackupLocation(): AutomaticBackupLocation? {
        val resolved = resolveBaseDirWithFallback()
        val dir = resolved.dir?.createDirectory(AUTOMATIC_BACKUPS_PATH) ?: return null
        return AutomaticBackupLocation(dir.uri, resolved.isFallback)
    }

    /**
     * Automatic-backup folders of every remembered base
     * location: the current one first (created if needed),
     * then the app-folder fallback's, then previous
     * locations whose autobackup folder still exists. The
     * fallback folder is named explicitly, not only through
     * the remembered set, so backups written there during
     * an outage stay findable — and restorable — even if
     * its remembered entry was ever lost.
     */
    fun getKnownAutomaticBackupsDirectories(): List<UniFile> {
        val current = getAutomaticBackupsDirectory()
        val fallback = fallbackBaseDir()
            ?.findFile(AUTOMATIC_BACKUPS_PATH)
            ?.takeIf { it.exists() && it.isDirectory }
        val previous = knownBaseDirs()
            .mapNotNull { uri -> getBaseDir(uri)?.findFile(AUTOMATIC_BACKUPS_PATH) }
            .filter { dir -> dir.exists() && dir.isDirectory }
        return (listOfNotNull(current, fallback) + previous)
            .distinctBy { dir -> canonicalDirKey(dir.uri) }
    }

    fun getDownloadsDirectory(): UniFile? {
        return resolveBaseDir()?.createDirectory(DOWNLOADS_PATH)
    }

    /**
     * Downloads folders of every remembered base location: the
     * current one first (created if needed), then the
     * app-folder fallback's, then previous locations whose
     * downloads folder still exists. Size and delete-all
     * accounting use this so a location change never orphans
     * downloads invisibly. The fallback folder is named
     * explicitly, not only through the remembered set, so
     * downloads saved there during an outage stay countable
     * and deletable even if its remembered entry was ever
     * lost before its apply() reached disk.
     */
    fun getKnownDownloadsDirectories(): List<UniFile> {
        val current = getDownloadsDirectory()
        val fallback = fallbackBaseDir()
            ?.findFile(DOWNLOADS_PATH)
            ?.takeIf { it.exists() && it.isDirectory }
        val previous = knownBaseDirs()
            .mapNotNull { uri -> getBaseDir(uri)?.findFile(DOWNLOADS_PATH) }
            .filter { dir -> dir.exists() }
        // The same folder can be remembered under two URI
        // forms (tree vs document URI, percent-encoded vs
        // decoded segments, a trailing slash): dedupe on the
        // canonical key so its bytes are never counted — or
        // swept — twice. The current folder wins its key.
        return (listOfNotNull(current, fallback) + previous)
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
                    // canonicalPath throws IOException on
                    // paths the filesystem cannot resolve;
                    // dedupe must degrade to the absolute
                    // path, never crash the caller.
                    "file://" +
                        runCatching { java.io.File(path).canonicalPath }
                            .getOrElse { java.io.File(path).absolutePath }
                } else {
                    normalizedUriString(uri)
                }
            }

            else -> normalizedUriString(uri)
        }
    }

    private fun normalizedUriString(uri: Uri): String {
        // pathSegments are already percent-decoded by the
        // platform, so decoding again would merge distinct
        // names ("a%20b" vs "a b") into one key and throw
        // on a segment ending in a bare %.
        val decodedPath = uri.pathSegments.joinToString("/")
        val authority = uri.authority?.lowercase().orEmpty()
        return "${uri.scheme?.lowercase()}://$authority/$decodedPath".trimEnd('/')
    }

    private fun knownBaseDirs(): List<String> {
        val snapshot = synchronized(knownDirsLock) {
            context.getSharedPreferences(KNOWN_DIRS_PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_KNOWN_BASE_DIRS, emptySet())
                .orEmpty()
                .toList()
        }
        return snapshot.distinctBy { uri -> canonicalDirKey(uri.toUri()) }
    }

    private fun rememberBaseDir(uri: String) {
        if (uri.isBlank()) return
        synchronized(knownDirsLock) {
            val prefs = context.getSharedPreferences(KNOWN_DIRS_PREFS, Context.MODE_PRIVATE)
            val known = prefs.getStringSet(KEY_KNOWN_BASE_DIRS, emptySet()).orEmpty()
            if (uri !in known) {
                prefs.edit().putStringSet(KEY_KNOWN_BASE_DIRS, known + uri).apply()
            }
        }
    }

    fun getLocalMangaSourceDirectory(): UniFile? {
        return resolveBaseDir()?.createDirectory(LOCAL_SOURCE_PATH)
    }

    fun getLocalAnimeSourceDirectory(): UniFile? {
        return resolveBaseDir()?.createDirectory(LOCAL_ANIMESOURCE_PATH)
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
        return resolveBaseDir()?.createDirectory(MPV_CONFIG_PATH)
    }
}

/**
 * An automatic-backup folder resolved together with
 * whether it is the app-folder fallback standing in for
 * an unreachable chosen folder.
 */
data class AutomaticBackupLocation(
    val uri: Uri,
    val isFallback: Boolean,
)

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
