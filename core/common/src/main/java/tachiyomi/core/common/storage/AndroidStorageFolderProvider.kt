package tachiyomi.core.common.storage

import android.content.Context
import androidx.core.net.toUri
import java.io.File

/**
 * Default storage location: the app-specific external files directory
 * (Android/data/<package>/files). It needs no permission or folder picker,
 * so a fresh install can download and back up immediately. Users can still
 * pick any other folder later in Settings > Data & storage.
 */
class AndroidStorageFolderProvider(
    private val context: Context,
) : FolderProvider {

    override fun directory(): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    override fun path(): String {
        return directory().toUri().toString()
    }
}
