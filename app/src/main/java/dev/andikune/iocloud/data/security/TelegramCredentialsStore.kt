package dev.andikune.iocloud.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Telegram API credentials locally, encrypted with an Android Keystore AES-256 key.
 * Phone numbers, login codes and 2FA passwords are deliberately never persisted here.
 */
class TelegramCredentialsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "iocloud_telegram_credentials", Context.MODE_PRIVATE
    )

    data class Credentials(val apiId: String, val apiHash: String)

    fun load(): Credentials? {
        val encoded = preferences.getString(KEY_CREDENTIALS, null) ?: return null
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > 13) { "Data kredensial rusak." }
            val ivSize = payload[0].toInt() and 0xff
            require(ivSize in 12..16 && payload.size > ivSize + 1) { "Format kredensial tidak valid." }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getExistingKey(),
                GCMParameterSpec(128, payload.copyOfRange(1, 1 + ivSize))
            )
            val json = JSONObject(
                String(cipher.doFinal(payload.copyOfRange(1 + ivSize, payload.size)), StandardCharsets.UTF_8)
            )
            Credentials(json.getString("api_id"), json.getString("api_hash"))
        } catch (error: Exception) {
            throw IllegalStateException(
                "Kredensial Telegram tidak dapat dibuka. Data tidak dihapus dan kunci tidak diganti otomatis.",
                error
            )
        }
    }

    fun save(apiId: String, apiHash: String) {
        require(apiId.toLongOrNull()?.let { it > 0L } == true) {
            "API ID harus berupa angka positif."
        }
        require(apiHash.matches(Regex("^[A-Fa-f0-9]{32}$"))) {
            "API Hash harus terdiri dari 32 karakter heksadesimal."
        }
        val json = JSONObject().put("api_id", apiId).put("api_hash", apiHash)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json.toString().toByteArray(StandardCharsets.UTF_8))
        val payload = byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + encrypted
        check(
            preferences.edit()
                .putString(KEY_CREDENTIALS, Base64.encodeToString(payload, Base64.NO_WRAP))
                .commit()
        ) { "Gagal menyimpan kredensial Telegram." }
    }

    fun clear() {
        check(preferences.edit().remove(KEY_CREDENTIALS).commit()) {
            "Gagal menghapus kredensial Telegram."
        }
    }

    private fun getExistingKey(): java.security.Key {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null)
            ?: throw IllegalStateException("Kunci Android Keystore tidak ditemukan.")
    }

    private fun getOrCreateKey(): java.security.Key = runCatching { getExistingKey() }.getOrElse {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "iocloud_telegram_credentials_v1"
        const val KEY_CREDENTIALS = "encrypted_credentials"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}