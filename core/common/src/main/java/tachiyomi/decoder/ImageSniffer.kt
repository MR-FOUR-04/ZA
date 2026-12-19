package tachiyomi.decoder

/**
 * Magic-byte format detection replacing the old native `findType`, which sniffed the same
 * leading bytes of the stream. Only the formats the old library reported are detected;
 * TIFF/JP2 (decodable by the new library) intentionally stay unreported so image
 * detection behaviour does not change.
 */
internal fun sniffImageType(bytes: ByteArray, length: Int): ImageType? {
    if (length < 3) return null

    return when {
        isJpeg(bytes) -> ImageType(Format.Jpeg, isAnimated = false)
        isPng(bytes, length) -> ImageType(Format.Png, isAnimated = isAnimatedPng(bytes, length))
        isGif(bytes) -> ImageType(Format.Gif, isAnimated = true)
        isWebp(bytes, length) -> ImageType(Format.Webp, isAnimated = isAnimatedWebp(bytes, length))
        isJxl(bytes, length) -> ImageType(Format.Jxl, isAnimated = false)
        else -> sniffIsoBmff(bytes, length)
    }
}

private fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xFF

private fun ByteArray.u32be(offset: Int): Long =
    (u8(offset).toLong() shl 24) or (u8(offset + 1).toLong() shl 16) or
        (u8(offset + 2).toLong() shl 8) or u8(offset + 3).toLong()

private fun ByteArray.u32le(offset: Int): Long =
    u8(offset).toLong() or (u8(offset + 1).toLong() shl 8) or
        (u8(offset + 2).toLong() shl 16) or (u8(offset + 3).toLong() shl 24)

private fun ByteArray.matches(offset: Int, vararg expected: Int): Boolean {
    if (offset + expected.size > size) return false
    return expected.indices.all { u8(offset + it) == expected[it] }
}

private fun ByteArray.fourcc(offset: Int): String =
    String(this, offset, 4, Charsets.US_ASCII)

private fun isJpeg(bytes: ByteArray): Boolean = bytes.matches(0, 0xFF, 0xD8, 0xFF)

private fun isPng(bytes: ByteArray, length: Int): Boolean =
    length >= 8 && bytes.matches(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

private fun isAnimatedPng(bytes: ByteArray, length: Int): Boolean {
    var offset = 8
    while (offset + 8 <= length) {
        val chunkLength = bytes.u32be(offset)
        when (bytes.fourcc(offset + 4)) {
            "acTL" -> return true
            "IDAT" -> return false
        }
        val next = offset + 12 + chunkLength
        if (next <= offset || next > length) return false
        offset = next.toInt()
    }
    return false
}

private fun isGif(bytes: ByteArray): Boolean =
    bytes.matches(0, 0x47, 0x49, 0x46, 0x38) // "GIF8"

private fun isWebp(bytes: ByteArray, length: Int): Boolean =
    length >= 12 && bytes.fourcc(0) == "RIFF" && bytes.fourcc(8) == "WEBP"

private fun isAnimatedWebp(bytes: ByteArray, length: Int): Boolean {
    if (length < 16 || bytes.fourcc(12) != "VP8X") return false
    // VP8X feature flags: bit 0x02 marks an animated WebP.
    if (length > 20 && bytes.u8(20) and 0x02 != 0) return true

    var offset = 12
    while (offset + 8 <= length) {
        if (bytes.fourcc(offset) == "ANIM") return true
        // RIFF chunk sizes are little-endian (unlike PNG/ISOBMFF box sizes above).
        val chunkLength = bytes.u32le(offset + 4)
        val next = offset + 8 + chunkLength + (chunkLength % 2)
        if (next <= offset || next > length) return false
        offset = next.toInt()
    }
    return false
}

private fun isJxl(bytes: ByteArray, length: Int): Boolean {
    // Raw codestream signature, or the ISOBMFF container signature "....JXL \r\n\x87\n".
    if (bytes.matches(0, 0xFF, 0x0A)) return true
    return length >= 12 &&
        bytes.matches(0, 0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87, 0x0A)
}

private val AVIF_BRANDS = setOf("avif", "avis")
private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs", "mif1", "mif2", "msf1")
private val SEQUENCE_BRANDS = setOf("avis", "msf1", "heim", "heis", "hevm", "hevs")

private fun sniffIsoBmff(bytes: ByteArray, length: Int): ImageType? {
    if (length < 12 || bytes.fourcc(4) != "ftyp") return null

    val boxSize = bytes.u32be(0)
    val brandsEnd = when {
        boxSize in 16..length.toLong() -> boxSize.toInt()
        boxSize == 0L -> length
        else -> length
    }

    val brands = mutableSetOf(bytes.fourcc(8))
    var offset = 16
    while (offset + 4 <= brandsEnd) {
        brands += bytes.fourcc(offset)
        offset += 4
    }

    val isAnimated = brands.any { it in SEQUENCE_BRANDS }
    return when {
        brands.any { it in AVIF_BRANDS } -> ImageType(Format.Avif, isAnimated)

        // Parity with the old native sniffer: HEIF is never reported as animated, even
        // for sequence brands (msf1/heim/heis/hevm/hevs). Routing animated HEIF to the
        // platform animated path is unproven, so HEIF stays on the static decode path
        // exactly as before the migration.
        brands.any { it in HEIF_BRANDS } -> ImageType(Format.Heif, isAnimated = false)

        else -> null
    }
}
