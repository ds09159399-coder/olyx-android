package com.olyx.assistant

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class OlyxAction(
    val type: String,
    val target: String,
    val message: String
)

data class ChatResponse(
    val reply: String,
    val actions: List<OlyxAction>,
    val provider: String
)

data class ChatEntry(
    val role: String,
    val content: String,
    val provider: String = ""
)

data class TaskItem(
    val id: String,
    val title: String,
    val done: Boolean
)

data class AuthResult(
    val ok: Boolean,
    val token: String = "",
    val username: String = "",
    val displayName: String = "",
    val error: String = ""
)

object OlyxApi {
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(35, TimeUnit.SECONDS)
        .readTimeout(55, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun baseUrl(ctx: Context): String = OlyxPrefs.getBackendUrl(ctx)

    private fun authRequest(ctx: Context, path: String): Request.Builder {
        val builder = Request.Builder().url("${baseUrl(ctx)}$path")
        val token = OlyxPrefs.getToken(ctx)
        if (token.isNotBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder
    }

    private fun parseError(body: String, code: Int): String {
        return runCatching {
            val obj = JSONObject(body)
            obj.optString("detail")
                .ifBlank { obj.optString("error") }
                .ifBlank { "Server error ($code)" }
        }.getOrElse {
            if (body.isNotBlank()) body.take(180) else "Server error ($code)"
        }
    }

    private fun executeWithRetry(request: Request, retries: Int = 1): Pair<Int, String> {
        var lastException: Exception? = null
        repeat(retries + 1) { attempt ->
            try {
                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code in 502..504 && attempt < retries) {
                        Thread.sleep(1200)
                        return@repeat
                    }
                    return resp.code to body
                }
            } catch (e: IOException) {
                lastException = e
                if (attempt < retries) Thread.sleep(1000)
            }
        }
        throw lastException ?: IOException("Network request failed")
    }

    suspend fun login(ctx: Context, username: String, password: String): AuthResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject()
                    .put("username", username.trim())
                    .put("password", password)
                val req = Request.Builder()
                    .url("${baseUrl(ctx)}/auth/login")
                    .post(payload.toString().toRequestBody(JSON_TYPE))
                    .build()
                val (code, body) = executeWithRetry(req)
                if (code !in 200..299) {
                    return@runCatching AuthResult(ok = false, error = parseError(body, code))
                }
                val obj = JSONObject(body)
                val token = obj.optString("access_token").ifBlank { obj.optString("token") }
                val userObj = obj.optJSONObject("user")
                val uName = userObj?.optString("username").orEmpty().ifBlank { username.trim() }
                val dName = userObj?.optString("display_name").orEmpty()
                    .ifBlank { obj.optString("display_name") }
                    .ifBlank { uName }
                if (token.isBlank()) {
                    AuthResult(ok = false, error = "Invalid server response: missing token")
                } else {
                    AuthResult(ok = true, token = token, username = uName, displayName = dName)
                }
            }.getOrElse { e ->
                AuthResult(ok = false, error = e.message ?: "Connection failed")
            }
        }

    suspend fun register(
        ctx: Context,
        username: String,
        displayName: String,
        password: String
    ): AuthResult = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("username", username.trim())
                .put("display_name", displayName.trim().ifBlank { username.trim() })
                .put("password", password)
            val req = Request.Builder()
                .url("${baseUrl(ctx)}/auth/register")
                .post(payload.toString().toRequestBody(JSON_TYPE))
                .build()
            val (code, body) = executeWithRetry(req)
            if (code !in 200..299) {
                return@runCatching AuthResult(ok = false, error = parseError(body, code))
            }
            val obj = JSONObject(body)
            val token = obj.optString("access_token").ifBlank { obj.optString("token") }
            if (token.isNotBlank()) {
                val userObj = obj.optJSONObject("user")
                val uName = userObj?.optString("username").orEmpty().ifBlank { username.trim() }
                val dName = userObj?.optString("display_name").orEmpty()
                    .ifBlank { displayName.trim() }
                    .ifBlank { uName }
                AuthResult(ok = true, token = token, username = uName, displayName = dName)
            } else {
                login(ctx, username, password)
            }
        }.getOrElse { e ->
            AuthResult(ok = false, error = e.message ?: "Registration failed")
        }
    }

    suspend fun chat(ctx: Context, message: String): Result<ChatResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().put("message", message.trim())
                val req = authRequest(ctx, "/chat")
                    .post(payload.toString().toRequestBody(JSON_TYPE))
                    .build()
                val (code, body) = executeWithRetry(req)
                if (code !in 200..299) {
                    error(parseError(body, code))
                }
                val obj = JSONObject(body)
                var reply = obj.optString("reply").trim()
                val provider = obj.optString("provider").ifBlank { "olyx" }
                val actions = mutableListOf<OlyxAction>()

                // 1. Standard actions array from backend
                val actionsArr = obj.optJSONArray("actions") ?: JSONArray()
                for (i in 0 until actionsArr.length()) {
                    val a = actionsArr.optJSONObject(i) ?: continue
                    val type = a.optString("type").ifBlank { a.optString("action") }.trim()
                    if (type.isNotEmpty()) {
                        actions.add(
                            OlyxAction(
                                type = type,
                                target = a.optString("target").trim(),
                                message = a.optString("message").trim()
                            )
                        )
                    }
                }

                // 2. Direct single intent-router JSON object (call / send_message / open_app / adjust_volume)
                if (actions.isEmpty() && obj.has("action")) {
                    val type = obj.optString("action").trim()
                    if (type.isNotEmpty()) {
                        actions.add(
                            OlyxAction(
                                type = type,
                                target = obj.optString("target").trim(),
                                message = obj.optString("message").trim()
                            )
                        )
                    }
                }

                // 3. Intent-router JSON embedded inside reply text
                if (actions.isEmpty() && reply.contains("{") && reply.contains("\"action\"")) {
                    val start = reply.indexOf('{')
                    val end = reply.lastIndexOf('}')
                    if (end > start) {
                        runCatching {
                            val embedded = JSONObject(reply.substring(start, end + 1))
                            val type = embedded.optString("action").trim()
                            val target = embedded.optString("target").trim()
                            val msg = embedded.optString("message").trim()
                            if (type.isNotEmpty()) {
                                actions.add(OlyxAction(type, target, msg))
                                reply = when (type.lowercase()) {
                                    "call" -> "Calling $target."
                                    "send_message", "whatsapp", "sms" -> "Sending message to $target."
                                    "open_app", "launch_app" -> "Opening $target."
                                    "adjust_volume" -> "Volume $target."
                                    else -> "Done."
                                }
                            }
                        }
                    }
                }

                ChatResponse(
                    reply = reply.ifBlank { "Done." },
                    actions = actions,
                    provider = provider
                )
            }
        }

    suspend fun fetchTtsAudio(ctx: Context, text: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val cleaned = text.trim()
                .replace(Regex("[*#`~_]+"), " ")
                .replace(Regex("\\s+"), " ")
                .take(700)
            if (cleaned.isBlank()) return@withContext null
            runCatching {
                val payload = JSONObject().put("text", cleaned)
                val req = authRequest(ctx, "/tts")
                    .post(payload.toString().toRequestBody(JSON_TYPE))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.size > 512) bytes else null
                }
            }.getOrNull()
        }

    suspend fun getHistory(ctx: Context): List<ChatEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val req = authRequest(ctx, "/history").get().build()
            val (code, body) = executeWithRetry(req, retries = 0)
            if (code !in 200..299) return@runCatching emptyList()
            val arr = if (body.trimStart().startsWith("[")) {
                JSONArray(body)
            } else {
                val obj = JSONObject(body)
                obj.optJSONArray("history") ?: obj.optJSONArray("messages") ?: JSONArray()
            }
            val list = mutableListOf<ChatEntry>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val role = item.optString("role").ifBlank { "assistant" }
                val content = item.optString("content")
                    .ifBlank { item.optString("message") }
                    .ifBlank { item.optString("text") }
                if (content.isNotBlank()) {
                    list.add(ChatEntry(role = role, content = content, provider = item.optString("provider")))
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    suspend fun getTasks(ctx: Context): List<TaskItem> = withContext(Dispatchers.IO) {
        runCatching {
            val req = authRequest(ctx, "/tasks").get().build()
            val (code, body) = executeWithRetry(req, retries = 0)
            if (code !in 200..299) return@runCatching emptyList()
            val arr = if (body.trimStart().startsWith("[")) {
                JSONArray(body)
            } else {
                JSONObject(body).optJSONArray("tasks") ?: JSONArray()
            }
            val list = mutableListOf<TaskItem>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id").ifBlank { item.optInt("id", i).toString() }
                val title = item.optString("title").ifBlank { item.optString("text") }
                val done = item.optBoolean("done", item.optBoolean("completed", false))
                if (title.isNotBlank()) list.add(TaskItem(id = id, title = title, done = done))
            }
            list
        }.getOrDefault(emptyList())
    }

    suspend fun addTask(ctx: Context, title: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().put("title", title.trim())
            val req = authRequest(ctx, "/tasks")
                .post(payload.toString().toRequestBody(JSON_TYPE))
                .build()
            val (code, _) = executeWithRetry(req, retries = 0)
            code in 200..299
        }.getOrDefault(false)
    }

    suspend fun completeTask(ctx: Context, id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = authRequest(ctx, "/tasks/$id/complete")
                .post("{}".toRequestBody(JSON_TYPE))
                .build()
            val (code, _) = executeWithRetry(req, retries = 0)
            if (code in 200..299) true else {
                val patchReq = authRequest(ctx, "/tasks/$id")
                    .patch(JSONObject().put("done", true).toString().toRequestBody(JSON_TYPE))
                    .build()
                val (pCode, _) = executeWithRetry(patchReq, retries = 0)
                pCode in 200..299
            }
        }.getOrDefault(false)
    }
}
