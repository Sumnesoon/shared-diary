package com.ShareDiary.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

/**
 * 登录会话的本地存储。
 *
 * access_token / refresh_token 属于凭据，优先写进 EncryptedSharedPreferences；
 * 个别机型缺少 Keystore 提供方时会抛异常，此时降级到普通私有 SharedPreferences
 * （仍受应用沙箱保护），保证登录不会因为存储层崩掉而无法使用。
 */
class SessionStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
        EncryptedSharedPreferences.create(
            "session_enc",
            masterKeyAlias,
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Throwable) {
        context.getSharedPreferences("session_plain", Context.MODE_PRIVATE)
    }

    var accessToken: String
        get() = prefs.getString(KEY_ACCESS, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_ACCESS, value).apply() }

    var refreshToken: String
        get() = prefs.getString(KEY_REFRESH, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_REFRESH, value).apply() }

    var expiresAt: Long
        get() = prefs.getLong(KEY_EXPIRES, 0L)
        set(value) { prefs.edit().putLong(KEY_EXPIRES, value).apply() }

    var uid: String
        get() = prefs.getString(KEY_UID, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_UID, value).apply() }

    var email: String
        get() = prefs.getString(KEY_EMAIL, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_EMAIL, value).apply() }

    val isLoggedIn: Boolean
        get() = uid.isNotEmpty() && (accessToken.isNotEmpty() || refreshToken.isNotEmpty())

    /** token 快到期（或已过期）时需要先刷新 */
    fun needsRefresh(now: Long = System.currentTimeMillis()): Boolean {
        if (refreshToken.isEmpty()) return false
        return expiresAt == 0L || expiresAt - now < 60_000L
    }

    fun saveSession(access: String, refresh: String, expiresInSeconds: Long, userId: String, mail: String) {
        prefs.edit()
            .putString(KEY_ACCESS, access)
            .putString(KEY_REFRESH, refresh)
            .putLong(KEY_EXPIRES, if (expiresInSeconds > 0) System.currentTimeMillis() + expiresInSeconds * 1000 else 0L)
            .putString(KEY_UID, userId)
            .putString(KEY_EMAIL, mail)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EXPIRES = "expires_at"
        const val KEY_UID = "uid"
        const val KEY_EMAIL = "email"
    }
}
