package com.smartstudy.ai.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Small secrets (API tokens, the database key) encrypted with an AES-256 key that lives in the
 * Android Keystore and never leaves it.
 */
@Singleton
class SecureStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "secure_store",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    var accessToken: String?
        get() = prefs.getString(ACCESS, null)
        set(v) = prefs.edit { putString(ACCESS, v) }

    var refreshToken: String?
        get() = prefs.getString(REFRESH, null)
        set(v) = prefs.edit { putString(REFRESH, v) }

    fun clearTokens() = prefs.edit { remove(ACCESS); remove(REFRESH) }

    /** 32 random bytes for SQLCipher, created on first use and kept for the life of the install. */
    @Synchronized
    fun databasePassphrase(): ByteArray {
        prefs.getString(DB_KEY, null)?.let { return Base64.decode(it, Base64.NO_WRAP) }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit(commit = true) { putString(DB_KEY, Base64.encodeToString(key, Base64.NO_WRAP)) }
        return key
    }

    /** Used by "Delete all my data": the database key goes too, so old data cannot be opened. */
    fun wipe() = prefs.edit(commit = true) { clear() }

    private companion object {
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
        const val DB_KEY = "db_key"
    }
}
