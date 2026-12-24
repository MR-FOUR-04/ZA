package eu.kanade.tachiyomi.util.system

import android.content.Context
import androidx.core.os.LocaleListCompat
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.last_used_source
import tachiyomi.i18n.multi_lang
import tachiyomi.i18n.other_source
import tachiyomi.i18n.pinned_sources
import java.util.Locale

/**
 * Utility class to change the application's language in runtime.
 */
object LocaleHelper {

    /**
     * Verse always renders Western digits (0-9), including in
     * Arabic: the Arabic app locale carries the Unicode
     * numbering-system extension `nu-latn` (ar-u-nu-latn), so
     * counts, dates, percentages and formatted strings use
     * 123 instead of ١٢٣. Other languages keep their digits.
     */
    fun withLatinDigitsForArabic(tag: String): String {
        if (tag.isBlank()) return tag
        val locale = Locale.forLanguageTag(tag)
        if (locale.language != "ar") return tag
        return Locale.Builder()
            .setLocale(locale)
            .setUnicodeLocaleKeyword("nu", "latn")
            .build()
            .toLanguageTag()
    }

    /** Inverse of [withLatinDigitsForArabic] for language-picker comparisons. */
    fun withoutLatinDigitsExtension(tag: String): String {
        return tag.replace("-u-nu-latn", "", ignoreCase = true)
    }

    /**
     * Sorts by display name, except keeps the "all" (displayed as "Multi") locale at the top.
     */
    val comparator = { a: String, b: String ->
        if (a.trim() == "all") {
            -1
        } else if (b.trim() == "all") {
            1
        } else {
            getLocalizedDisplayName(a).compareTo(getLocalizedDisplayName(b))
        }
    }

    /**
     * Returns display name of a string language code.
     */
    fun getSourceDisplayName(lang: String?, context: Context): String {
        // Trimmed here so raw callers passing a padded
        // code ("all ", "en ") still name the same
        // language instead of falling through to a
        // garbled locale tag.
        val trimmed = lang?.trim()
        return when (trimmed) {
            LAST_USED_KEY -> context.stringResource(MR.strings.last_used_source)
            PINNED_KEY -> context.stringResource(MR.strings.pinned_sources)
            "other" -> context.stringResource(MR.strings.other_source)
            "all" -> context.stringResource(MR.strings.multi_lang)
            else -> getLocalizedDisplayName(trimmed)
        }
    }

    fun getDisplayName(lang: String): String {
        val trimmed = lang.trim()
        val normalizedLang = when (trimmed) {
            "zh-CN" -> "zh-Hans"
            "zh-TW" -> "zh-Hant"
            else -> trimmed
        }

        return Locale.forLanguageTag(normalizedLang).displayName
    }

    /**
     * Returns display name of a string language code.
     *
     * @param lang empty for system language
     */
    fun getLocalizedDisplayName(lang: String?): String {
        if (lang == null) {
            return ""
        }

        val trimmed = lang.trim()
        val locale = when (trimmed) {
            "" -> LocaleListCompat.getAdjustedDefault()[0]
            "zh-CN" -> Locale.forLanguageTag("zh-Hans")
            "zh-TW" -> Locale.forLanguageTag("zh-Hant")
            else -> Locale.forLanguageTag(trimmed)
        }
        return locale!!.getDisplayName(locale).replaceFirstChar { it.uppercase(locale) }
    }

    /**
     * Return the default languages enabled for the sources.
     */
    fun getDefaultEnabledLanguages(): Set<String> {
        return setOf("all", "en", Locale.getDefault().language)
    }

    /**
     * Return English display string from string language code
     */
    fun getSimpleLocaleDisplayName(): String {
        return LocaleListCompat.getDefault()[0]!!.displayLanguage
    }
}

internal const val PINNED_KEY = "pinned"
internal const val LAST_USED_KEY = "last_used"
