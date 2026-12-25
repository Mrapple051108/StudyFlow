package com.studyflow.app.data.prefs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class TokenVault(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _hasTokenFlow = MutableStateFlow(hasTokenInternal())
    val hasTokenFlow: StateFlow<Boolean> = _hasTokenFlow.asStateFlow()

    @Synchronized
    fun saveToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            clearToken()
            return
        }
        try {
            val secretKey = getOrCreateKey() ?: return
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))

            val payload = ByteArray(1 + iv.size + ciphertext.size)
            payload[0] = iv.size.toByte()
            System.arraycopy(iv, 0, payload, 1, iv.size)
            System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)

            val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
            prefs.edit().putString(KEY_TOKEN_BLOB, encoded).apply()
            _hasTokenFlow.value = true
        } catch (_: Exception) {
            // Gracefully ignore keystore errors without crashing the app
        }
    }

    @Synchronized
    fun getToken(): String {
        val encoded = prefs.getString(KEY_TOKEN_BLOB, null) ?: return ""
        if (encoded.isEmpty()) return ""
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size < 2) return ""
            val ivLength = payload[0].toInt() and 0xFF
            if (ivLength <= 0 || payload.size <= 1 + ivLength) return ""

            val iv = payload.copyOfRange(1, 1 + ivLength)
            val ciphertext = payload.copyOfRange(1 + ivLength, payload.size)

            val secretKey = getExistingKey() ?: return ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    @Synchronized
    fun clearToken() {
        try {
            prefs.edit().remove(KEY_TOKEN_BLOB).apply()
        } catch (_: Exception) {
            // Ignore SharedPreferences errors
        } finally {
            _hasTokenFlow.value = false
        }
    }

    @Synchronized
    fun hasToken(): Boolean = hasTokenInternal()

    private fun hasTokenInternal(): Boolean {
        return !prefs.getString(KEY_TOKEN_BLOB, null).isNullOrEmpty() && getToken().isNotEmpty()
    }

    private fun getExistingKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateKey(): SecretKey? {
        getExistingKey()?.let { return it }
        return try {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(KEY_SIZE_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "studyflow_sync_token_key"
        private const val PREFS_NAME = "studyflow_secure_vault"
        private const val KEY_TOKEN_BLOB = "encrypted_github_token"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val GCM_TAG_BITS = 128
    }
}
