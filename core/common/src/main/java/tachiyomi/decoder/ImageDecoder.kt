package tachiyomi.decoder

import android.graphics.Bitmap
import android.graphics.Rect
import tachiyomi.core.common.util.system.ImageUtil
import java.io.InputStream
import ca.mpreg.imagedecoder.ImageDecoder as MpregImageDecoder

/**
 * Compatibility shim for the retired `com.github.tachiyomiorg:image-decoder` library, kept
 * only because the subsampling-scale-image-view AAR links against this API. Decoding is
 * delegated to `ca.mpreg:imagedecoder`. New code should use that library directly.
 *
 * Differences from the old native implementation:
 * - [displayProfile] is accepted but ignored: the new decoder has no output-profile API
 *   and performs its own colour conversion (sRGB, or RGBA_F16 for HDR images).
 * - Border cropping is computed in Kotlin (see [ImageUtil.findCropRect]) instead of
 *   natively, and now also applies to JXL/GIF, which the old native cropper skipped.
 * - HDR images decode to [Bitmap.Config.RGBA_F16] instead of always ARGB_8888.
 */
class ImageDecoder private constructor(
    private val decoder: MpregImageDecoder,
    private val cropLeft: Int,
    private val cropTop: Int,
    val width: Int,
    val height: Int,
) {

    // Guards decode()/recycle(): the underlying decoder is not safe to close while a
    // decode is in flight, so both run under this lock and recycle() waits for any
    // in-flight decodeToBitmap to finish before closing.
    private val lock = Any()

    @Volatile
    var isRecycled: Boolean = false
        private set

    fun decode(region: Rect = Rect(0, 0, width, height), sampleSize: Int = 1): Bitmap? {
        checkValidInput(region, sampleSize)
        synchronized(lock) {
            require(!isRecycled) { "The decoder has been recycled" }

            val offsetRegion = Rect(
                region.left + cropLeft,
                region.top + cropTop,
                region.right + cropLeft,
                region.bottom + cropTop,
            )
            return try {
                decoder.decodeToBitmap(offsetRegion, sampleSize)
            } catch (e: MpregImageDecoder.DecodeException) {
                null
            }
        }
    }

    fun recycle() {
        synchronized(lock) {
            if (!isRecycled) {
                isRecycled = true
                decoder.close()
            }
        }
    }

    protected fun finalize() {
        recycle()
    }

    private fun checkValidInput(region: Rect, sampleSize: Int) {
        val x = region.left
        val y = region.top
        val regionWidth = region.width()
        val regionHeight = region.height()
        if (x < 0 ||
            x > width ||
            y < 0 ||
            y > height ||
            regionWidth <= 0 ||
            x + regionWidth > width ||
            regionHeight <= 0 ||
            y + regionHeight > height
        ) {
            throw IllegalStateException("Requested region is invalid")
        }
        if (sampleSize <= 0 || Integer.bitCount(sampleSize) != 1) {
            throw IllegalStateException("Sample size must be a power of 2 but got$sampleSize")
        }
    }

    companion object {

        fun newInstance(
            stream: InputStream,
            cropBorders: Boolean = false,
            displayProfile: ByteArray? = null,
        ): ImageDecoder? {
            return stream.use {
                val decoder = try {
                    MpregImageDecoder.open(it, complete = true)
                } catch (e: Exception) {
                    return@use null
                }

                var cropLeft = 0
                var cropTop = 0
                var width = decoder.width
                var height = decoder.height
                if (cropBorders) {
                    var probe: Bitmap? = null
                    try {
                        probe = decoder.decodeToBitmap()
                        val cropRect = ImageUtil.findCropRect(probe)
                        cropLeft = cropRect.left
                        cropTop = cropRect.top
                        width = cropRect.width()
                        height = cropRect.height()
                    } catch (e: Exception) {
                        // Like the old native cropper, fall back to the uncropped image.
                    } finally {
                        probe?.recycle()
                    }
                }

                ImageDecoder(decoder, cropLeft, cropTop, width, height)
            }
        }

        fun findType(bytes: ByteArray): ImageType? = sniffImageType(bytes, bytes.size)
    }
}
