package io.github.adrianss31.apphub.data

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
 * Stores AppHub settings and encrypts sensitive values (GitHub PAT, saved backup passphrase)
 * using an Android Keystore AES-256-GCM key.
 */
class SecurePrefs(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var githubUsername: String
        get() = prefs.getString(KEY_GITHUB_USER, DEFAULT_GITHUB_USER) ?: DEFAULT_GITHUB_USER
        set(value) {
            prefs.edit().putString(KEY_GITHUB_USER, value.trim().ifEmpty { DEFAULT_GITHUB_USER }).apply()
        }

    var githubToken: String
        get() = decryptSecret(KEY_GITHUB_PAT).orEmpty()
        set(value) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) {
                prefs.edit().remove(KEY_GITHUB_PAT).apply()
            } else {
                encryptSecret(KEY_GITHUB_PAT, trimmed)
            }
        }

    var savedPassphrase: String?
        get() = decryptSecret(KEY_SAVED_PASSPHRASE)
        set(value) {
            if (value.isNullOrEmpty()) {
                prefs.edit().remove(KEY_SAVED_PASSPHRASE).apply()
            } else {
                encryptSecret(KEY_SAVED_PASSPHRASE, value)
            }
        }

    var autoBackupTreeUri: String?
        get() = prefs.getString(KEY_AUTO_BACKUP_TREE_URI, null)
        set(value) {
            prefs.edit().putString(KEY_AUTO_BACKUP_TREE_URI, value).apply()
        }

    var autoBackupEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BACKUP_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, value).apply()
        }

    var autoBackupIntervalHours: Int
        get() = prefs.getInt(KEY_AUTO_BACKUP_INTERVAL_HOURS, 24)
        set(value) {
            prefs.edit().putInt(KEY_AUTO_BACKUP_INTERVAL_HOURS, value.coerceAtLeast(12)).apply()
        }

    var autoBackupKeepCount: Int
        get() = prefs.getInt(KEY_AUTO_BACKUP_KEEP_COUNT, 2)
        set(value) {
            prefs.edit().putInt(KEY_AUTO_BACKUP_KEEP_COUNT, value.coerceIn(1, 30)).apply()
        }

    var autoBackupHour: Int
        get() = prefs.getInt(KEY_AUTO_BACKUP_HOUR, 3).coerceIn(0, 23)
        set(value) {
            prefs.edit().putInt(KEY_AUTO_BACKUP_HOUR, value.coerceIn(0, 23)).apply()
        }

    var autoBackupMinute: Int
        get() = prefs.getInt(KEY_AUTO_BACKUP_MINUTE, 0).coerceIn(0, 59)
        set(value) {
            prefs.edit().putInt(KEY_AUTO_BACKUP_MINUTE, value.coerceIn(0, 59)).apply()
        }

    var autoBackupRequiresCharging: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BACKUP_REQUIRES_CHARGING, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_BACKUP_REQUIRES_CHARGING, value).apply()
        }

    private fun encryptSecret(key: String, plaintext: String) {
        val secretKey = getOrCreateKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(key, encoded).apply()
    }

    private fun decryptSecret(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        val parts = raw.split(':', limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "apphub_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "apphub_secrets_v1"
        private const val DEFAULT_GITHUB_USER = "Adrianss31"

        private const val KEY_GITHUB_USER = "github_user"
        private const val KEY_GITHUB_PAT = "github_pat_enc"
        private const val KEY_SAVED_PASSPHRASE = "saved_passphrase_enc"
        private const val KEY_AUTO_BACKUP_TREE_URI = "auto_backup_tree_uri"
        private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
        private const val KEY_AUTO_BACKUP_INTERVAL_HOURS = "auto_backup_interval_hours"
        private const val KEY_AUTO_BACKUP_KEEP_COUNT = "auto_backup_keep_count"
        private const val KEY_AUTO_BACKUP_HOUR = "auto_backup_hour"
        private const val KEY_AUTO_BACKUP_MINUTE = "auto_backup_minute"
        private const val KEY_AUTO_BACKUP_REQUIRES_CHARGING = "auto_backup_requires_charging"
    }
}
