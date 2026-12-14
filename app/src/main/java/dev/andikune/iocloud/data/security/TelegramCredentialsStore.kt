package dev.andikune.iocloud.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Telegram API credentials and the stable TDLib database key locally,
 * encrypted with an Android Keystore AES-256 key.
 * Phone numbers, login codes and 2FA passwords are never persisted here.
 */
class TelegramCredentialsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "iocloud_telegram_credentials", Context.MODE_PRIVATE
    )

    data class Credentials(val apiId: String, val apiHash: String)

    fun load(): Credentials? {
        val encoded = preferences.getString(KEY_CREDENTIALS, null) ?: return null
        return try {
            val json = JSONObject(String(decrypt(encoded), StandardCharsets.UTF_8))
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
        storeEncrypted(KEY_CREDENTIALS, json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    fun loadOrCreateDatabaseEncryptionKey(allowCreate: Boolean = true): ByteArray {
        val existing = preferences.getString(KEY_DATABASE_KEY, null)
        if (existing != null) {
            val key = decrypt(existing)
            require(key.size == 32) { "Kunci database Telegram tersimpan tidak valid." }
            return key
        }
        check(allowCreate) {
            "Database Telegram ditemukan tetapi kunci enkripsinya tidak ada. Kunci baru tidak dibuat agar sesi lama tidak rusak."
        }
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        storeEncrypted(KEY_DATABASE_KEY, key)
        return key
    }

    fun saveIocloudChannelId(chatId: Long) {
        require(chatId != 0L) { "Identitas channel iOCLOUD tidak valid." }
        check(preferences.edit().putLong(KEY_IOCLOUD_CHANNEL_ID, chatId).commit()) {
            "Gagal menyimpan identitas channel iOCLOUD."
        }
    }

    fun loadIocloudChannelId(): Long? =
        preferences.getLong(KEY_IOCLOUD_CHANNEL_ID, 0L).takeIf { it != 0L }

    fun hasLoginHistory(): Boolean = preferences.getBoolean(KEY_LOGIN_HISTORY, false)

    fun markLoginHistory() {
        check(preferences.edit().putBoolean(KEY_LOGIN_HISTORY, true).commit()) {
            "Riwayat login Telegram gagal disimpan."
        }
    }

    fun clearLoginHistory() {
        check(preferences.edit().remove(KEY_LOGIN_HISTORY).commit()) {
            "Riwayat login Telegram gagal dihapus."
        }
    }

    fun clearIocloudChannelId() {
        check(preferences.edit().remove(KEY_IOCLOUD_CHANNEL_ID).commit()) {
            "Gagal menghapus identitas channel iOCLOUD."
        }
    }

    fun clear() {
        check(preferences.edit().remove(KEY_CREDENTIALS).commit()) {
            "Gagal menghapus kredensial Telegram."
        }
    }

    private fun storeEncrypted(preferenceKey: String, plainText: ByteArray) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText)
        val payload = byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + encrypted
        check(
            preferences.edit()
                .putString(preferenceKey, Base64.encodeToString(payload, Base64.NO_WRAP))
                .commit()
        ) { "Gagal menyimpan data keamanan Telegram." }
    }

    private fun decrypt(encoded: String): ByteArray {
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        require(payload.size > 13) { "Data terenkripsi tidak valid." }
        val ivSize = payload[0].toInt() and 0xff
        require(ivSize in 12..16 && payload.size > ivSize + 1) { "Format data terenkripsi tidak valid." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getExistingKey(),
            GCMParameterSpec(128, payload.copyOfRange(1, 1 + ivSize))
        )
        return cipher.doFinal(payload.copyOfRange(1 + ivSize, payload.size))
    }

    private fun getExistingKey(): java.security.Key {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null)
            ?: throw IllegalStateException("Kunci Android Keystore tidak ditemukan.")
    }

    private fun getOrCreateKey(): java.security.Key {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return keyStore.getKey(KEY_ALIAS, null)
                ?: throw IllegalStateException("Kunci Android Keystore ada tetapi tidak dapat dibaca. Kunci tidak akan diganti otomatis.")
        }
        check(!preferences.contains(KEY_CREDENTIALS) && !preferences.contains(KEY_DATABASE_KEY)) {
            "Kunci Android Keystore hilang sementara data terenkripsi masih ada. Kunci baru tidak dibuat agar data dan sesi lama tidak rusak."
        }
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
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "iocloud_telegram_credentials_v1"
        const val KEY_CREDENTIALS = "encrypted_credentials"
        const val KEY_DATABASE_KEY = "encrypted_tdlib_database_key"
        const val KEY_IOCLOUD_CHANNEL_ID = "iocloud_channel_id"
        const val KEY_LOGIN_HISTORY = "telegram_login_history"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
