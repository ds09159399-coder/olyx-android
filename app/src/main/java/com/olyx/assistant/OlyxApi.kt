package com.olyx.assistant

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class OlyxAction(val type: String, val target: String, val message: String)
data class OlyxResponse(val reply: String, val actions: List<OlyxAction>, val provider: String)

class OlyxApi(private val prefs: OlyxPrefs) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(40, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun postJson(url: String, body: JSONObject, auth: Boolean = true): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(jsonType))
        if (auth && prefs.token.isNotEmpty()) {
            builder.addHeader("Authorization", "Bearer ${prefs.token}")
        }
        client.newCall(builder.build()).execute().use { resp ->
            return Pair(resp.code, resp.body?.string() ?: "{}")
        }
    }

    fun register(url: String, username: String, displayName: String, pin: String): Result<Unit> = runCatching {
        val clean = url.trim().trimEnd('/')
        val body = JSONObject()
            .put("username", username.trim())
            .put("display_name", displayName.trim())
            .put("password", pin.trim())
        val (code, text) = postJson("$clean/auth/register", body, auth = false)
        val json = JSONObject(text)
        if (code != 200) throw Exception(json.optString("detail", "Registration failed ($code)"))
        prefs.baseUrl = clean
        prefs.token = json.getString("access_token")
        val u = json.getJSONObject("user")
        prefs.displayName = u.getString("display_name")
        prefs.username = u.getString("username")
    }

    fun login(url: String, username: String, pin: String): Result<Unit> = runCatching {
        val clean = url.trim().trimEnd('/')
        val body = JSONObject()
            .put("username", username.trim())
            .put("password", pin.trim())
        val (code, text) = postJson("$clean/auth/login", body, auth = false)
        val json = JSONObject(text)
        if (code != 200) throw Exception(json.optString("detail", "Login failed ($code)"))
        prefs.baseUrl = clean
        prefs.token = json.getString("access_token")
        val u = json.getJSONObject("user")
        prefs.displayName = u.getString("display_name")
        prefs.username = u.getString("username")
    }

    fun chat(message: String): Result<OlyxResponse> = runCatching {
        val body = JSONObject().put("message", message)
        val (code, text) = postJson("${prefs.baseUrl}/chat", body, auth = true)
        val json = JSONObject(text)
        if (code != 200) throw Exception(json.optString("detail", "Server error ($code)"))
        val reply = json.optString("reply", "")
        val provider = json.optString("provider", "")
        val arr = json.optJSONArray("actions") ?: JSONArray()
        val actions = mutableListOf<OlyxAction>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            actions.add(
                OlyxAction(
                    type = obj.optString("type", ""),
                    target = obj.optString("target", ""),
                    message = obj.optString("message", "")
                )
            )
        }
        OlyxResponse(reply, actions, provider)
    }
}
