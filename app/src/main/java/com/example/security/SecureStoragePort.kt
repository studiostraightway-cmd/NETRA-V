package com.example.security

/**
 * Narrow encryption boundary used by repositories.
 *
 * Production injects SecureStorage (Android Keystore AES-GCM). Tests can inject an
 * isolated deterministic fake without weakening or bypassing production storage.
 */
interface SecureStoragePort {
    fun encrypt(plaintext: String): String
    fun decrypt(stored: String): String
    fun isEncryptedValue(stored: String): Boolean
}
