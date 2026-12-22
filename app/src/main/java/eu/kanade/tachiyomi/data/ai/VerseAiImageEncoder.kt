package eu.kanade.tachiyomi.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import tachiyomi.core.common.util.lang.withIOContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Validates and compresses user-picked images on-device for Verse AI messages.
 * Videos are explicitly rejected so the UI can show a clean notice.
 */
object VerseAiImageEncoder {

    private const val MAX_DIMENSION_PX = 1024
    private const val JPEG_QUALITY = 78

    sealed interface Result {
        data class Encoded(val dataUrl: String) : Result
        data object VideoNotSupported : Result
        data object Failed : Result
    }

    suspend fun encode(context: Context, uri: Uri): Result = withIOContext {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty().lowercase(java.util.Locale.ROOT)
        if (mime.startsWith("video/")) {
            return@withIOContext Result.VideoNotSupported
        }
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return@withIOContext Result.Failed
            }
            var sampleSize = 1
            val longest = max(bounds.outWidth, bounds.outHeight)
            while (longest / (sampleSize * 2) >= MAX_DIMENSION_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return@withIOContext Result.Failed

            val scaled = scaleDownIfNeeded(decoded)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()

            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            Result.Encoded("data:image/jpeg;base64,$b64")
        } catch (_: Exception) {
            Result.Failed
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= MAX_DIMENSION_PX) return bitmap
        val ratio = MAX_DIMENSION_PX.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
