package eu.kanade.presentation.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Western digits (0-9) in every language, including Arabic:
// chapter and episode numbers never render as ١٣٧.
private val formatter = DecimalFormat(
    "#.###",
    DecimalFormatSymbols(Locale.US).apply { decimalSeparator = '.' },
)

fun formatChapterNumber(chapterNumber: Double): String {
    return formatter.format(chapterNumber)
}

fun formatEpisodeNumber(episodeNumber: Double): String {
    return formatter.format(episodeNumber)
}
