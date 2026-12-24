package eu.kanade.tachiyomi.data.backend

import androidx.appcompat.app.AppCompatDelegate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Free, zero-config synopsis translator backed by Verse's D1-cached
 * `/translate` endpoint. Automatically translates into the user's current
 * app language with no picker needed, and caches results in memory so
 * toggling between Original and Translated is instantaneous.
 */
object VerseTranslator {

    private const val ENDPOINT = "https://verse-backend.priyasharma123150.workers.dev/translate"
    private val cache = ConcurrentHashMap<String, String>()

    /** Current app language tag (e.g. "ar", "fr", "es", "zh-CN"). */
    fun currentAppLanguageTag(): String {
        val appLocale = AppCompatDelegate.getApplicationLocales()
        val locale = if (!appLocale.isEmpty) appLocale.get(0) else Locale.getDefault()
        return locale?.toLanguageTag()?.ifBlank { locale.language } ?: Locale.getDefault().language
    }

    /**
     * Returns true when offering a Translate button makes sense for [text]
     * given the current app language (hides it when app is English and text
     * is predominantly Latin ASCII).
     */
    fun shouldShowTranslateButton(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 10) return false
        val lang = currentAppLanguageTag().lowercase(Locale.ROOT)
        if (!lang.startsWith("en")) return true
        // When app is English, only show if text contains non-Latin characters.
        return trimmed.any { ch -> ch.code > 0x024F && !ch.isWhitespace() }
    }

    /**
     * Translates [text] into the user's current app language.
     * Tries Verse's global D1-cached endpoint first, then falls back directly
     * to free on-device Google Translate endpoints so translations never fail
     * even when shared server IPs are rate-limited.
     */
    suspend fun translateToAppLanguage(text: String): String? {
        return translate(text, currentAppLanguageTag())
    }

    /**
     * Translates [text] into [targetLang] (e.g. "en" or "ar"),
     * same cached worker/Google chain as [translateToAppLanguage].
     * Used by unified search to try the other catalogue language's
     * spelling of a title when the typed query finds nothing.
     */
    suspend fun translate(text: String, targetLang: String): String? = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext null
        val key = "$targetLang|${trimmed.hashCode()}|${trimmed.length}"
        cache[key]?.let { return@withContext it }

        val sample = trimmed.take(4000)
        val translated = translateViaWorker(sample, targetLang)
            ?: translateViaGoogleGtxDirect(sample, targetLang)
            ?: translateViaGoogleDictDirect(sample, targetLang)

        if (!translated.isNullOrBlank()) {
            cache[key] = translated
            translated
        } else {
            null
        }
    }

    private fun normalizeLangForGoogle(raw: String): String {
        val clean = raw.trim().replace('_', '-')
        val lower = clean.lowercase(Locale.ROOT)
        return when (lower) {
            "zh-rcn", "zh-cn", "zh-hans" -> "zh-CN"
            "zh-rtw", "zh-tw", "zh-hant" -> "zh-TW"
            "pt-br", "pt-pt" -> "pt"
            "he" -> "iw"
            "in" -> "id"
            "fil" -> "tl"
            "nb", "nn" -> "no"
            else -> lower.substringBefore('-').ifBlank { "en" }
        }
    }

    private fun translateViaWorker(text: String, targetLang: String): String? = runCatching {
        val payload = JSONObject()
            .put("text", text)
            .put("targetLang", targetLang)
            .toString()
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("content-type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            if (!json.optBoolean("ok", false)) return@runCatching null
            json.optString("translatedText", "").trim().takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun translateViaGoogleGtxDirect(text: String, targetLang: String): String? = runCatching {
        val tl = java.net.URLEncoder.encode(normalizeLangForGoogle(targetLang), "UTF-8")
        val q = java.net.URLEncoder.encode(text, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t&q=$q"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = org.json.JSONArray(body)
            val sentences = root.optJSONArray(0) ?: return@runCatching null
            buildString {
                for (i in 0 until sentences.length()) {
                    val part = sentences.optJSONArray(i)
                    val piece = part?.optString(0, "").orEmpty()
                    append(piece)
                }
            }.trim().takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun translateViaGoogleDictDirect(text: String, targetLang: String): String? = runCatching {
        val tl = java.net.URLEncoder.encode(normalizeLangForGoogle(targetLang), "UTF-8")
        val q = java.net.URLEncoder.encode(text, "UTF-8")
        val url = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=$tl&q=$q"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = org.json.JSONArray(body)
            val first = root.opt(0)
            val out = when (first) {
                is String -> first
                is org.json.JSONArray -> first.optString(0, "")
                else -> ""
            }
            out.trim().takeIf { it.isNotEmpty() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
