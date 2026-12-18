package com.example.camscanner.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores optional camera/NVR credentials encrypted with an Android Keystore AES-256-GCM key.
 * Plaintext passwords are never logged, never stored in Room entities, and never exported.
 */
class CredentialVault(private val context: Context) {

    data class StoredCredential(
        val username: String,
        val password: String
    )

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun saveCredential(deviceKey: String, username: String, password: String): Boolean {
        if (deviceKey.isBlank()) return false
        return runCatching {
            val cleanUser = username.trim()
            val payload = "$cleanUser\n$password"
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
            prefs.edit().putString(sanitizeKey(deviceKey), encoded).apply()
            true
        }.getOrDefault(false)
    }

    fun loadCredential(deviceKey: String): StoredCredential? {
        if (deviceKey.isBlank()) return null
        val encoded = prefs.getString(sanitizeKey(deviceKey), null) ?: return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivSize = combined[0].toInt() and 0xFF
            require(ivSize in 12..16 && combined.size > 1 + ivSize)
            val iv = combined.copyOfRange(1, 1 + ivSize)
            val ciphertext = combined.copyOfRange(1 + ivSize, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val plain = String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            val splitIdx = plain.indexOf('\n')
            if (splitIdx < 0) return@runCatching null
            StoredCredential(
                username = plain.substring(0, splitIdx),
                password = plain.substring(splitIdx + 1)
            )
        }.getOrNull()
    }

    fun deleteCredential(deviceKey: String) {
        if (deviceKey.isBlank()) return
        prefs.edit().remove(sanitizeKey(deviceKey)).apply()
    }

    fun hasCredential(deviceKey: String): Boolean =
        deviceKey.isNotBlank() && prefs.contains(sanitizeKey(deviceKey))

    private fun sanitizeKey(raw: String): String =
        "cred_" + raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").take(96)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "highway_eye_cam_vault_key_v1"
        private const val PREFS_NAME = "cam_scanner_secure_vault"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
