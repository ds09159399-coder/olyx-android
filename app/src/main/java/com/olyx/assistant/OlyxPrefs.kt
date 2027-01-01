package com.olyx.assistant

import android.content.Context

object OlyxPrefs {
    private const val PREF_NAME = "olyx_pro_prefs"

    const val DEFAULT_BACKEND_URL = "https://kai-backend-4d16.onrender.com"

    private const val KEY_BACKEND_URL = "backend_url"
    private const val KEY_TOKEN = "jwt_token"
    private const val KEY_USERNAME = "username"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_WAKE_ENABLED = "wake_enabled"
    private const val KEY_SERVER_TTS = "server_tts"
    private const val KEY_VOICE_MATCH_ENABLED = "voice_match_enabled"
    private const val KEY_VOICE_PROFILE = "voice_profile_vec"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getBackendUrl(ctx: Context): String {
        val raw = prefs(ctx).getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL)?.trim().orEmpty()
        return if (raw.isEmpty()) DEFAULT_BACKEND_URL else raw.trimEnd('/')
    }

    fun setBackendUrl(ctx: Context, url: String) {
        val cleaned = url.trim().trimEnd('/').ifEmpty { DEFAULT_BACKEND_URL }
        prefs(ctx).edit().putString(KEY_BACKEND_URL, cleaned).apply()
    }

    fun getToken(ctx: Context): String = prefs(ctx).getString(KEY_TOKEN, "") ?: ""
    fun getUsername(ctx: Context): String = prefs(ctx).getString(KEY_USERNAME, "") ?: ""
    fun getDisplayName(ctx: Context): String = prefs(ctx).getString(KEY_DISPLAY_NAME, "") ?: ""
    fun isLoggedIn(ctx: Context): Boolean = getToken(ctx).isNotBlank()

    fun saveSession(ctx: Context, token: String, username: String, displayName: String) {
        prefs(ctx).edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USERNAME, username)
            .putString(KEY_DISPLAY_NAME, displayName.ifBlank { username })
            .apply()
    }

    fun clearSession(ctx: Context) {
        prefs(ctx).edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USERNAME)
            .remove(KEY_DISPLAY_NAME)
            .apply()
    }

    fun isWakeEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WAKE_ENABLED, true)
    fun setWakeEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_WAKE_ENABLED, enabled).apply()
    }

    fun isServerTtsEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SERVER_TTS, true)
    fun setServerTtsEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SERVER_TTS, enabled).apply()
    }

    fun isVoiceMatchEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_VOICE_MATCH_ENABLED, false)
    fun setVoiceMatchEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_VOICE_MATCH_ENABLED, enabled).apply()
    }

    fun getVoiceProfile(ctx: Context): String = prefs(ctx).getString(KEY_VOICE_PROFILE, "") ?: ""
    fun saveVoiceProfile(ctx: Context, encoded: String) {
        prefs(ctx).edit()
            .putString(KEY_VOICE_PROFILE, encoded)
            .putBoolean(KEY_VOICE_MATCH_ENABLED, encoded.isNotBlank())
            .apply()
    }
    fun hasVoiceProfile(ctx: Context): Boolean = getVoiceProfile(ctx).isNotBlank()
}
