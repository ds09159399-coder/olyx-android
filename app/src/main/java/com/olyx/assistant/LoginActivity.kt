package com.olyx.assistant

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : AppCompatActivity() {

    private lateinit var prefs: OlyxPrefs
    private lateinit var api: OlyxApi
    private var isRegister = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = OlyxPrefs(this)
        api = OlyxApi(prefs)

        if (prefs.isLoggedIn) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(56, 72, 56, 72)
        }

        val title = TextView(this).apply {
            text = "OLYX"
            textSize = 40f
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Fast 3-AI Co-Pilot • 5 Isolated Users"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 40)
        }

        val urlInput = makeInput("Cloud Server URL", prefs.baseUrl)
        val userInput = makeInput("Username (unique)", "")
        val nameInput = makeInput("Your Name", "").apply { visibility = android.view.View.GONE }
        val pinInput = makeInput("PIN / Password", "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val errText = TextView(this).apply {
            setTextColor(Color.parseColor("#EF4444"))
            textSize = 13f
            setPadding(0, 14, 0, 14)
        }

        val submitBtn = Button(this).apply {
            text = "Sign In"
            setBackgroundColor(Color.parseColor("#0284C7"))
            setTextColor(Color.WHITE)
        }
        val toggleBtn = Button(this).apply {
            text = "New user? Create Account"
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.parseColor("#38BDF8"))
        }

        toggleBtn.setOnClickListener {
            isRegister = !isRegister
            nameInput.visibility = if (isRegister) android.view.View.VISIBLE else android.view.View.GONE
            submitBtn.text = if (isRegister) "Create Account" else "Sign In"
            toggleBtn.text = if (isRegister) "Already registered? Sign In" else "New user? Create Account"
        }

        submitBtn.setOnClickListener {
            errText.text = "Connecting to Olyx…"
            submitBtn.isEnabled = false
            CoroutineScope(Dispatchers.IO).launch {
                val res = if (isRegister) {
                    api.register(urlInput.text.toString(), userInput.text.toString(), nameInput.text.toString(), pinInput.text.toString())
                } else {
                    api.login(urlInput.text.toString(), userInput.text.toString(), pinInput.text.toString())
                }
                withContext(Dispatchers.Main) {
                    submitBtn.isEnabled = true
                    res.onSuccess {
                        startActivity(Intent(this@LoginActivity, MainActivity::class.java))
                        finish()
                    }.onFailure { err ->
                        errText.text = err.message ?: "Login failed"
                    }
                }
            }
        }

        listOf(title, subtitle, urlInput, userInput, nameInput, pinInput, errText, submitBtn, toggleBtn).forEach {
            root.addView(it)
        }

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
            addView(root)
        })
    }

    private fun makeInput(hintText: String, initial: String): EditText = EditText(this).apply {
        hint = hintText
        setText(initial)
        setHintTextColor(Color.parseColor("#64748B"))
        setTextColor(Color.WHITE)
        setPadding(24, 24, 24, 24)
    }
}
