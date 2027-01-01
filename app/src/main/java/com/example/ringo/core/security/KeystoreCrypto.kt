package com.example.ringo.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts and decrypts user-supplied Gemini API keys using Android Keystore AES-256-GCM.
 * Never logs plaintext keys. Includes deterministic fallback only when AndroidKeyStore is
 * unavailable (e.g. JVM unit tests).
 */
class KeystoreCrypto(private val context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "ringo_api_key_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_LENGTH_BITS = 128
        private const val IV_LENGTH_BYTES = 12

        fun maskLast4(rawKey: String): String {
            val trimmed = rawKey.trim()
            return if (trimmed.length <= 4) "••••" else "•••• ${trimmed.takeLast(4)}"
        }

        fun scrubSecrets(message: String, knownKeys: Collection<String> = emptyList()): String {
            var scrubbed = message
            for (k in knownKeys) {
                if (k.length >= 6) {
                    scrubbed = scrubbed.replace(k, "[REDACTED_KEY]")
                }
            }
            scrubbed = scrubbed.replace(Regex("AIza[0-9A-Za-z_-]{10,}"), "[REDACTED_KEY]")
            scrubbed = scrubbed.replace(Regex("([?&]key=)[^&\\s]+"), "$1[REDACTED]")
            return scrubbed
        }
    }

    private fun getOrCreateKey(): SecretKey {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (_: Throwable) {
            // Fallback for non-Android JVM environments (e.g., Robolectric without TEE Keystore)
            val seed = "${context.packageName}:ringo_local_fallback_v1".toByteArray(StandardCharsets.UTF_8)
            val digest = MessageDigest.getInstance("SHA-256").digest(seed)
            SecretKeySpec(digest, "AES")
        }
    }

    fun encrypt(plaintext: String): String {
        val secretKey = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(encodedBlob: String): String {
        val raw = Base64.decode(encodedBlob, Base64.NO_WRAP)
        require(raw.size > IV_LENGTH_BYTES) { "Invalid encrypted blob" }
        val iv = raw.copyOfRange(0, IV_LENGTH_BYTES)
        val ciphertext = raw.copyOfRange(IV_LENGTH_BYTES, raw.size)
        val secretKey = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val plainBytes = cipher.doFinal(ciphertext)
        return String(plainBytes, StandardCharsets.UTF_8)
    }
}
