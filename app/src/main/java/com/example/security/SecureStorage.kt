package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureStorageUnavailableException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * Hardware/AndroidKeystore-backed AES-256-GCM encryption utility for storing
 * subscription tokens, sensitive node credentials, and raw YAML configurations at rest.
 * New writes fail closed when Android Keystore is unavailable; legacy reversible values remain
 * readable only so repositories can migrate them to encryption before use.
 */
class SecureStorage(context: Context) : SecureStoragePort {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyAlias = "yalda_vpn_master_aes_key_v2"

    sealed class StorageStatus {
        data object KeystoreBacked : StorageStatus()
        data class Unavailable(val reason: String) : StorageStatus()
    }

    fun checkStatus(): StorageStatus {
        return try {
            getOrCreateKey()
            StorageStatus.KeystoreBacked
        } catch (t: Throwable) {
            StorageStatus.Unavailable(t.javaClass.simpleName + ": " + (t.message ?: "Keystore unavailable"))
        }
    }

    override fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        try {
            val key = getOrCreateKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val ctB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            return "$PREFIX_ENC$ivB64:$ctB64"
        } catch (t: Exception) {
            // Fail closed: Base64 is reversible encoding, not encryption.
            // Never persist sensitive configuration unless Android Keystore AES-GCM succeeds.
            throw SecureStorageUnavailableException(
                "Android Keystore encryption failed; sensitive data was not stored.",
                t
            )
        }
    }

    override fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        return when {
            stored.startsWith(PREFIX_ENC) -> {
                val payload = stored.removePrefix(PREFIX_ENC)
                val parts = payload.split(":", limit = 2)
                if (parts.size != 2) return ""
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val ct = Base64.decode(parts[1], Base64.NO_WRAP)
                val key = getOrCreateKey()
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            }
            stored.startsWith(PREFIX_PLAIN) -> {
                String(Base64.decode(stored.removePrefix(PREFIX_PLAIN), Base64.NO_WRAP), Charsets.UTF_8)
            }
            else -> stored
        }
    }

    fun putSecret(key: String, value: String) {
        prefs.edit { putString(key, encrypt(value)) }
    }

    fun getSecret(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { decrypt(raw) }.getOrNull()
    }

    fun removeSecret(key: String) {
        prefs.edit { remove(key) }
    }

    override fun isEncryptedValue(stored: String): Boolean = stored.startsWith(PREFIX_ENC)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "yalda_secure_store_v2"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_ENC = "enc_v2:"
        private const val PREFIX_PLAIN = "b64_fallback:"
    }
}
