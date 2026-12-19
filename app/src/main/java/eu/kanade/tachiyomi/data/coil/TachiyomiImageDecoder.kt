package eu.kanade.tachiyomi.data.coil

import android.graphics.Bitmap
import ca.mpreg.imagedecoder.ImageDecoder
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.bitmapConfig
import okio.BufferedSource
import tachiyomi.core.common.util.system.ImageUtil

/**
 * A [Decoder] that uses built-in [ImageDecoder] to decode images that is not supported by the system.
 */
class TachiyomiImageDecoder(private val resources: ImageSource, private val options: Options) : Decoder {

    override suspend fun decode(): DecodeResult {
        val bufferedSource = resources.sourceOrNull()
        check(bufferedSource != null) { "Failed to initialize decoder" }

        var sampleSize = 1
        var bitmap = bufferedSource.use { source ->
            val decoder = try {
                ImageDecoder.open(source.inputStream(), complete = true)
            } catch (e: Exception) {
                throw IllegalStateException("Failed to initialize decoder", e)
            }

            decoder.use {
                check(it.width > 0 && it.height > 0) { "Failed to initialize decoder" }

                val dstWidth = options.size.widthPx(options.scale) { it.width }
                val dstHeight = options.size.heightPx(options.scale) { it.height }

                sampleSize = DecodeUtils.calculateInSampleSize(
                    srcWidth = it.width,
                    srcHeight = it.height,
                    dstWidth = dstWidth,
                    dstHeight = dstHeight,
                    scale = options.scale,
                )

                try {
                    it.decodeToBitmap(sampleSize = sampleSize)
                } catch (e: ImageDecoder.DecodeException) {
                    throw IllegalStateException("Failed to decode image", e)
                }
            }
        }

        if (options.cropBorders) {
            bitmap = ImageUtil.cropBorders(bitmap)
        }

        if (options.bitmapConfig == Bitmap.Config.HARDWARE && ImageUtil.canUseHardwareBitmap(bitmap)) {
            val hwBitmap = bitmap.copy(Bitmap.Config.HARDWARE, false)
            if (hwBitmap != null) {
                bitmap.recycle()
                bitmap = hwBitmap
            }
        }

        return DecodeResult(
            image = bitmap.asImage(),
            isSampled = sampleSize > 1,
        )
    }

    class Factory : Decoder.Factory {

        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            return if (options.customDecoder || isApplicable(result.source.source())) {
                TachiyomiImageDecoder(result.source, options)
            } else {
                null
            }
        }

        private fun isApplicable(source: BufferedSource): Boolean {
            val type = source.peek().inputStream().use {
                ImageUtil.findImageType(it)
            }
            return when (type) {
                ImageUtil.ImageType.AVIF, ImageUtil.ImageType.JXL, ImageUtil.ImageType.HEIF -> true
                else -> false
            }
        }

        override fun equals(other: Any?) = other is Factory

        override fun hashCode() = javaClass.hashCode()
    }

    companion object {
        /**
         * User-selected display ICC profile. The previous decoder applied it as the output
         * colour profile, but `ca.mpreg:imagedecoder` exposes no output-profile API (it
         * converts to sRGB, or RGBA_F16 for HDR images), so this value is currently kept
         * only to preserve the settings plumbing and is not applied during decoding.
         */
        var displayProfile: ByteArray? = null
    }
}
