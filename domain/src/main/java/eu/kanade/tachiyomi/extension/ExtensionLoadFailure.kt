package eu.kanade.tachiyomi.extension

/**
 * Why an installed extension could not be loaded. Surfaced in
 * plain words in the extensions list so a broken extension is
 * visible and removable instead of silently missing.
 */
enum class ExtensionLoadFailure {
    /** Declared library version is outside the supported range. */
    UNSUPPORTED_LIB,

    /** Package has no readable signing certificate. */
    UNSIGNED,

    /** Malformed package or its source classes failed to load. */
    BROKEN,
}
