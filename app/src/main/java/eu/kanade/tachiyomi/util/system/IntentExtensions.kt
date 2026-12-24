package eu.kanade.tachiyomi.util.system

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.IntentCompat
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_share
import java.io.Serializable

fun Uri.toShareIntent(context: Context, type: String = "image/*", message: String? = null): Intent {
    val uri = this

    val isWebUrl = uri.scheme == "http" || uri.scheme == "https"
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        if (isWebUrl) {
            putExtra(Intent.EXTRA_TEXT, message ?: uri.toString())
        } else {
            // content:// and file:// both share as a stream;
            // file:// previously fell through with no payload
            // at all, producing an empty share sheet.
            message?.let { putExtra(Intent.EXTRA_TEXT, it) }
            putExtra(Intent.EXTRA_STREAM, uri)
        }
        clipData = ClipData.newRawUri(null, uri)
        // A web URL is text whatever the caller defaulted to;
        // typing it image/* hid every text-capable target.
        setType(if (isWebUrl) "text/plain" else type)
        flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
    }

    return Intent.createChooser(shareIntent, context.stringResource(MR.strings.action_share)).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
    }
}

inline fun <reified T> Intent.getParcelableExtraCompat(name: String): T? {
    return IntentCompat.getParcelableExtra(this, name, T::class.java)
}

inline fun <reified T : Serializable> Intent.getSerializableExtraCompat(name: String): T? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getSerializableExtra(name, T::class.java)
    } else {
        @Suppress("DEPRECATION")
        getSerializableExtra(name) as? T
    }
}
