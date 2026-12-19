package tachiyomi.decoder

/**
 * Compatibility shim for the retired `com.github.tachiyomiorg:image-decoder` library.
 *
 * The subsampling-scale-image-view AAR still links against `tachiyomi.decoder.*`, so these
 * types keep the exact names and signatures of the old library while the actual decoding is
 * done by `ca.mpreg:imagedecoder` (16KB-page aligned). New code should use
 * `ca.mpreg.imagedecoder.ImageDecoder` directly.
 */
enum class Format {
    Jpeg,
    Png,
    Webp,
    Gif,
    Heif,
    Avif,
    Jxl,
    ;

    companion object {
        fun from(code: Int): Format = when (code) {
            0 -> Jpeg
            1 -> Png
            2 -> Webp
            3 -> Gif
            4 -> Heif
            5 -> Avif
            6 -> Jxl
            else -> error("Invalid format code")
        }
    }
}

data class ImageType(val format: Format, val isAnimated: Boolean) {

    constructor(code: Int, isAnimated: Boolean) : this(Format.from(code), isAnimated)
}
