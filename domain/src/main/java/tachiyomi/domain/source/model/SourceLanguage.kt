package tachiyomi.domain.source.model

/**
 * The language code the app filters and groups by for a BCP-47 [language]:
 * `"mul"` (multiple) becomes `"all"` and `"und"` (undetermined) becomes
 * `"other"`, matching the legacy `lang` values used across Verse.
 */
fun legacyLangOf(language: String): String = when (language) {
    "mul" -> "all"
    "und" -> "other"
    else -> language
}
