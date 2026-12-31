package com.olyx.assistant

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private var isRegisterMode = false

    private lateinit var orbView: OlyxOrbView
    private lateinit var titleText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var displayNameInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var serverInput: EditText
    private lateinit var submitBtn: Button
    private lateinit var toggleModeText: TextView
    private lateinit var errorText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (OlyxPrefs.isLoggedIn(this)) {
            openMain()
            return
        }

        window.statusBarColor = Color.parseColor("#050811")
        window.navigationBarColor = Color.parseColor("#050811")

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#050811"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(32))
        }

        orbView = OlyxOrbView(this).apply {
            setState(OlyxOrbView.OrbState.IDLE)
        }
        root.addView(orbView, LinearLayout.LayoutParams(dp(136), dp(136)).apply {
            bottomMargin = dp(8)
        })

        titleText = TextView(this).apply {
            text = "OLYX"
            textSize = 28f
            letterSpacing = 0.22f
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(titleText)

        subtitleText = TextView(this).apply {
            text = "Personal Voice AI • Private Multi-User"
            textSize = 13f
            setTextColor(Color.parseColor("#7DD3FC"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(24))
        }
        root.addView(subtitleText)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard("#0D1321", "#22304A", dp(24).toFloat())
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }

        displayNameInput = styledInput("Display Name (e.g. Dev)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS).apply {
            visibility = View.GONE
        }
        card.addView(displayNameInput, inputLp())

        usernameInput = styledInput("Username", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        card.addView(usernameInput, inputLp())

        passwordInput = styledInput("Password / PIN", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        card.addView(passwordInput, inputLp())

        serverInput = styledInput("Backend URL", InputType.TYPE_TEXT_VARIATION_URI).apply {
            setText(OlyxPrefs.getBackendUrl(this@LoginActivity))
            textSize = 12f
        }
        card.addView(serverInput, inputLp(dp(16)))

        errorText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#FB7185"))
            visibility = View.GONE
            setPadding(dp(4), 0, dp(4), dp(10))
        }
        card.addView(errorText)

        submitBtn = Button(this).apply {
            text = "Sign In to Olyx"
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#0EA5E9"), Color.parseColor("#4F46E5"))
            ).apply {
                cornerRadius = dp(16).toFloat()
            }
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { handleSubmit() }
        }
        card.addView(submitBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        toggleModeText = TextView(this).apply {
            text = "New user? Create account (max 5)"
            textSize = 13f
            setTextColor(Color.parseColor("#93C5FD"))
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(2))
            setOnClickListener { toggleMode() }
        }
        card.addView(toggleModeText)

        root.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val footer = TextView(this).apply {
            text = "Powered by Groq • Gemini • OpenRouter • Free Offline Wake Word"
            textSize = 11f
            setTextColor(Color.parseColor("#475569"))
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        }
        root.addView(footer)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun toggleMode() {
        isRegisterMode = !isRegisterMode
        errorText.visibility = View.GONE
        if (isRegisterMode) {
            displayNameInput.visibility = View.VISIBLE
            submitBtn.text = "Create Account"
            toggleModeText.text = "Already have an account? Sign In"
        } else {
            displayNameInput.visibility = View.GONE
            submitBtn.text = "Sign In to Olyx"
            toggleModeText.text = "New user? Create account (max 5)"
        }
    }

    private fun handleSubmit() {
        val u = usernameInput.text.toString().trim()
        val p = passwordInput.text.toString()
        val d = displayNameInput.text.toString().trim()
        val url = serverInput.text.toString().trim()

        if (u.isEmpty() || p.isEmpty()) {
            showError("Enter username and password.")
            return
        }

        OlyxPrefs.setBackendUrl(this, url)
        errorText.visibility = View.GONE
        submitBtn.isEnabled = false
        submitBtn.text = "Connecting…"
        orbView.setState(OlyxOrbView.OrbState.THINKING)

        lifecycleScope.launch {
            val result = if (isRegisterMode) {
                OlyxApi.register(this@LoginActivity, u, d, p)
            } else {
                OlyxApi.login(this@LoginActivity, u, p)
            }
            submitBtn.isEnabled = true
            submitBtn.text = if (isRegisterMode) "Create Account" else "Sign In to Olyx"
            if (result.ok) {
                OlyxPrefs.saveSession(this@LoginActivity, result.token, result.username, result.displayName)
                Toast.makeText(this@LoginActivity, "Welcome, ${result.displayName}!", Toast.LENGTH_SHORT).show()
                openMain()
            } else {
                orbView.setState(OlyxOrbView.OrbState.IDLE)
                showError(result.error)
            }
        }
    }

    private fun showError(msg: String) {
        errorText.text = msg
        errorText.visibility = View.VISIBLE
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun styledInput(hintText: String, type: Int): EditText = EditText(this).apply {
        hint = hintText
        inputType = type
        textSize = 14f
        setTextColor(Color.parseColor("#F1F5F9"))
        setHintTextColor(Color.parseColor("#64748B"))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = glassCard("#090E1A", "#1E293B", dp(14).toFloat())
        isSingleLine = true
    }

    private fun inputLp(bottom: Int = dp(12)) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = bottom }

    private fun glassCard(fillHex: String, strokeHex: String, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = radius
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
