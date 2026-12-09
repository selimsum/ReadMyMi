package com.example.readmymi.mqtt

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.readmymi.AppLogger
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MqttCredentialStore(context: Context) {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "readmymi_mqtt_creds_v1"
        private const val PREFS_NAME = "ReadMyMiMqttSecrets"
        private const val KEY_USERNAME = "enc_username"
        private const val KEY_PASSWORD = "enc_password"
        private const val KEY_CUSTOM_CA_PEM = "enc_custom_ca_pem"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCredentials(): MqttCredentials {
        return MqttCredentials(
            username = decryptString(KEY_USERNAME),
            password = decryptString(KEY_PASSWORD)
        )
    }

    fun saveCredentials(username: String, password: String) {
        encryptAndSave(KEY_USERNAME, username.trim())
        encryptAndSave(KEY_PASSWORD, password)
    }

    fun clearCredentials() {
        prefs.edit()
            .remove(KEY_USERNAME)
            .remove(KEY_PASSWORD)
            .apply()
    }

    fun loadCustomCaPem(): String {
        return decryptString(KEY_CUSTOM_CA_PEM)
    }

    fun saveCustomCaPem(pem: String) {
        encryptAndSave(KEY_CUSTOM_CA_PEM, pem.trim())
    }

    private fun encryptAndSave(prefKey: String, plaintext: String) {
        if (plaintext.isEmpty()) {
            prefs.edit().remove(prefKey).apply()
            return
        }
        try {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + ciphertext.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
            prefs.edit().putString(prefKey, encoded).apply()
        } catch (e: GeneralSecurityException) {
            AppLogger.log("MQTT", "Failed to encrypt stored value (${e.javaClass.simpleName}).")
        }
    }

    private fun decryptString(prefKey: String): String {
        val encoded = prefs.getString(prefKey, null) ?: return ""
        if (encoded.isEmpty()) return ""
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen <= 0 || combined.size <= 1 + ivLen) return ""
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            AppLogger.log("MQTT", "Stored credentials could not be decrypted; please re-enter.")
            ""
        } catch (e: IllegalArgumentException) {
            AppLogger.log("MQTT", "Stored credentials could not be decoded; please re-enter.")
            ""
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
