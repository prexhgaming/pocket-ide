package com.pocketide.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Git access tokens encrypted with an AES-256-GCM key that lives in the Android
 * Keystore. Tokens never touch project files, Git configuration or logs.
 *
 * Format per entry: `base64(iv):base64(ciphertext)`. A failed decryption (for example after
 * a keystore reset) removes the entry and returns null instead of crashing.
 */
class SecureCredentialStore(context: Context) {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun saveToken(host: String, token: String): Boolean {
        if (host.isBlank() || token.isBlank()) return false
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val payload = "${Base64.encodeToString(cipher.iv, Base64.NO_WRAP)}:" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            preferences.edit().putString(keyFor(host), payload).commit()
        }.getOrDefault(false)
    }

    fun loadToken(host: String): String? {
        val payload = preferences.getString(keyFor(host), null) ?: return null
        return runCatching {
            val parts = payload.split(':')
            if (parts.size != 2) return@runCatching null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrElse {
            // Corrupted entry or invalidated key: drop it so the user can re-enter the token.
            preferences.edit().remove(keyFor(host)).apply()
            null
        }
    }

    fun hasToken(host: String): Boolean = preferences.contains(keyFor(host))

    fun clear(host: String) {
        preferences.edit().remove(keyFor(host)).apply()
    }

    fun clearAll() {
        preferences.edit().clear().apply()
    }

    /** Extracts a stable host key from an HTTPS remote URL. */
    fun hostFor(url: String): String {
        val withoutScheme = url.substringAfter("://", url)
        val authority = withoutScheme.substringBefore('/')
        return authority.substringAfter('@').substringBefore(':').lowercase()
    }

    private fun keyFor(host: String): String = "token_${host.lowercase()}"

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "pocketide_git_credentials"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_LENGTH_BITS = 128
        private const val PREFERENCES_NAME = "pocketide_credentials"
    }
}
