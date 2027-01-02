package com.agam.pixelhub.university

import android.content.Context
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The saved Amizone login and what the refreshes must remember between runs. The password is
 * encrypted with a key that never leaves Android Keystore. The file ("amizone.xml") is left out of
 * backups: the key wouldn't come along, and the login shouldn't.
 */
internal class AmizoneCredentials(context: Context) {
    private val prefs = context.getSharedPreferences("amizone", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    /** The saved ID, or null when not connected. Call it first: it also reads the file off the main thread. */
    suspend fun userId(): String? = withContext(Dispatchers.IO) { prefs.getString(USER_ID, null) }

    suspend fun save(userId: String, password: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key() ?: createKey()) }
        val encrypted = cipher.doFinal(password.toByteArray())
        prefs.edit(commit = true) {
            putString(USER_ID, userId)
            putString(PASSWORD, encode(encrypted))
            putString(PASSWORD_IV, encode(cipher.iv))
        }
    }

    /** The password, or null when it can't be decrypted (the key is gone). Read it only to fill in the form. */
    suspend fun password(): String? = withContext(Dispatchers.IO) {
        try {
            val key = key() ?: return@withContext null
            val encrypted = decode(prefs.getString(PASSWORD, null)) ?: return@withContext null
            val iv = decode(prefs.getString(PASSWORD_IV, null)) ?: return@withContext null
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
            String(cipher.doFinal(encrypted))
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    /** The refresh time last given to AlarmManager, epoch millis; null when there is none. */
    var armedFor: Long?
        get() = prefs.getLong(ARMED_FOR, 0L).takeIf { it > 0 }
        set(value) = prefs.edit { if (value == null) remove(ARMED_FOR) else putLong(ARMED_FOR, value) }

    /**
     * True once the "needs a tap" notification was posted, until it is answered or a refresh gets in
     * again. Kept as the boot it was posted in: a restart clears the notification, so it ends this too.
     */
    var needsUserNotified: Boolean
        get() = prefs.getInt(NOTIFIED, -1) == bootCount
        set(value) = prefs.edit { if (value) putInt(NOTIFIED, bootCount) else remove(NOTIFIED) }

    private val bootCount: Int get() = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)

    /** Forgets everything, the key included. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        prefs.edit(commit = true) { clear() }
        keyStore().deleteEntry(KEY_ALIAS)
    }

    private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun key(): SecretKey? = keyStore().getKey(KEY_ALIAS, null) as? SecretKey

    /** No fingerprint needed to use it: the login page is filled in as soon as it opens. */
    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String?): ByteArray? = text?.let { Base64.decode(it, Base64.NO_WRAP) }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "amizone_password"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val USER_ID = "userId"
        const val PASSWORD = "password"
        const val PASSWORD_IV = "passwordIv"
        const val ARMED_FOR = "armedFor"
        const val NOTIFIED = "needsUserNotifiedInBoot"
    }
}
