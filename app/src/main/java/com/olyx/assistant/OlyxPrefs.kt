package com.olyx.assistant

import android.content.Context
import android.content.SharedPreferences

class OlyxPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("olyx_prefs", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString("base_url", "https://kai-backend-4d16.onrender.com") ?: ""
        set(value) = prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply()

    var token: String
        get() = prefs.getString("token", "") ?: ""
        set(value) = prefs.edit().putString("token", value).apply()

    var displayName: String
        get() = prefs.getString("display_name", "") ?: ""
        set(value) = prefs.edit().putString("display_name", value).apply()

    var username: String
        get() = prefs.getString("username", "") ?: ""
        set(value) = prefs.edit().putString("username", value).apply()

    var bgEnabled: Boolean
        get() = prefs.getBoolean("bg_enabled", true)
        set(value) = prefs.edit().putBoolean("bg_enabled", value).apply()

    val isLoggedIn: Boolean
        get() = token.isNotEmpty() && baseUrl.isNotEmpty()

    fun logout() {
        prefs.edit()
            .remove("token")
            .remove("display_name")
            .remove("username")
            .apply()
    }
}
