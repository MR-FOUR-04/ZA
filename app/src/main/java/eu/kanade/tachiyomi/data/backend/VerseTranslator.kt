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
     * Returns null on network or server failure.
     */
    suspend fun translateToAppLanguage(text: String): String? = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext null
        val targetLang = currentAppLanguageTag()
        val key = "$targetLang|${trimmed.hashCode()}|${trimmed.length}"
        cache[key]?.let { return@withContext it }

        runCatching {
            val payload = JSONObject()
                .put("text", trimmed.take(4000))
                .put("targetLang", targetLang)
                .toString()
            val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("content-type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                if (!json.optBoolean("ok", false)) return@runCatching null
                val translated = json.optString("translatedText", "").trim()
                if (translated.isNotEmpty()) {
                    cache[key] = translated
                    translated
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
