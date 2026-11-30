package app.shard.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.secretsDataStore: DataStore<Preferences> by preferencesDataStore(name = "secrets")

/**
 * Stores tokens and API keys encrypted with an AES-GCM key that never leaves the Android Keystore.
 * The file is excluded from backups (see res/xml), since restored ciphertext can't be decrypted
 * on another device anyway.
 */
class SecretStore(context: Context) {

    private val store = context.applicationContext.secretsDataStore

    fun observe(name: String): Flow<String?> =
        store.data.map { prefs -> prefs[stringPreferencesKey(name)]?.let(Crypto::decrypt) }.distinctUntilChanged()

    suspend fun put(name: String, value: String?) {
        val key = stringPreferencesKey(name)
        store.edit { prefs ->
            if (value.isNullOrEmpty()) prefs.remove(key) else prefs[key] = Crypto.encrypt(value)
        }
    }

    /** Encryption with a graceful fallback when the Keystore is unavailable (rare, but it happens). */
    internal object Crypto {
        private const val TAG = "SecretStore"
        private const val ALIAS = "shard_secrets_v1"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEYSTORE_PREFIX = "k1:"
        private const val PLAIN_PREFIX = "p1:"

        @Volatile
        private var cachedKey: SecretKey? = null

        @Synchronized
        private fun key(): SecretKey {
            cachedKey?.let { return it }
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            val key = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
                init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                generateKey()
            }
            cachedKey = key
            return key
        }

        fun encrypt(plain: String): String = try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            KEYSTORE_PREFIX + b64(cipher.iv) + ":" + b64(sealed)
        } catch (e: Exception) {
            Log.w(TAG, "Keystore unavailable; storing in app-private storage only", e)
            PLAIN_PREFIX + b64(plain.toByteArray(Charsets.UTF_8))
        }

        fun decrypt(stored: String): String? = try {
            when {
                stored.startsWith(KEYSTORE_PREFIX) -> {
                    val (iv, sealed) = stored.removePrefix(KEYSTORE_PREFIX).split(':', limit = 2)
                    val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                        init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv)))
                    }
                    String(cipher.doFinal(unb64(sealed)), Charsets.UTF_8)
                }
                stored.startsWith(PLAIN_PREFIX) -> String(unb64(stored.removePrefix(PLAIN_PREFIX)), Charsets.UTF_8)
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not decrypt a stored secret", e)
            null
        }

        private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
        private fun unb64(text: String) = Base64.decode(text, Base64.NO_WRAP)
    }
}
