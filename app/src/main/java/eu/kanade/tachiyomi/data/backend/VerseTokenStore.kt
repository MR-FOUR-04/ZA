package eu.kanade.tachiyomi.data.backend

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.backend.model.VerseUser
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Persisted Verse session. Tokens never leave encrypted storage in plain text. */
@Serializable
data class StoredVerseSession(
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAtMs: Long,
    val user: VerseUser,
)

/**
 * Stores the Verse session encrypted with an Android Keystore AES-GCM key.
 * The ciphertext lives in a private SharedPreferences file; the key never
 * leaves the Keystore. Any decryption failure clears the session (the user
 * simply signs in again) instead of crashing.
 */
class VerseTokenStore(
    context: Context,
    private val json: Json,
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): StoredVerseSession? {
        val encoded = prefs.getString(KEY_SESSION, null) ?: return null
        return try {
            val plain = decrypt(Base64.decode(encoded, Base64.NO_WRAP))
            json.decodeFromString<StoredVerseSession>(plain)
        } catch (_: Exception) {
            clear()
            null
        }
    }

    fun save(session: StoredVerseSession) {
        val plain = json.encodeToString(StoredVerseSession.serializer(), session)
        val encoded = Base64.encodeToString(encrypt(plain), Base64.NO_WRAP)
        prefs.edit().putString(KEY_SESSION, encoded).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    private fun encrypt(plain: String): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return iv + cipherText
    }

    private fun decrypt(payload: ByteArray): String {
        val iv = payload.copyOfRange(0, GCM_IV_BYTES)
        val cipherText = payload.copyOfRange(GCM_IV_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "verse_backend_session"
        const val KEY_SESSION = "session_v1"
        const val KEY_ALIAS = "verse_backend_tokens"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}
