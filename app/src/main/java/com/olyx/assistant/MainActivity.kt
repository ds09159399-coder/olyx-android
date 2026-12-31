package com.olyx.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var prefs: OlyxPrefs
    private lateinit var api: OlyxApi
    private var tts: TextToSpeech? = null
    private lateinit var statusView: TextView
    private lateinit var logView: TextView

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val spoken = res.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) sendCommand(spoken)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = OlyxPrefs(this)
        api = OlyxApi(prefs)
        tts = TextToSpeech(this, this)

        requestRuntimePermissions()
        startBackgroundService()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(36, 48, 36, 48)
        }

        val header = TextView(this).apply {
            text = "OLYX • ${prefs.displayName}"
            textSize = 24f
            setTextColor(Color.parseColor("#38BDF8"))
        }

        statusView = TextView(this).apply {
            text = "Ready • Offline Instant Voice (0ms TTS)"
            textSize = 13f
            setTextColor(Color.parseColor("#10B981"))
            setPadding(0, 6, 0, 22)
        }

        val commandInput = EditText(this).apply {
            hint = "Ask Olyx (e.g. torch on, Instagram kholo, alarm 6:30)"
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
        }

        val sendBtn = Button(this).apply {
            text = "Send Command"
            setBackgroundColor(Color.parseColor("#0284C7"))
            setTextColor(Color.WHITE)
        }
        val talkBtn = Button(this).apply {
            text = "🎤 Speak to Olyx"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.WHITE)
        }

        logView = TextView(this).apply {
            text = "Olyx is ready! Pull down notifications anytime and tap 'Speak'.\n\nTry:\n• \"Torch on karo\"\n• \"Instagram kholo\"\n• \"Subah 6:30 ka alarm laga do\"\n• \"YouTube pe Lo-fi chalao\"\n• \"Scroll down\" / \"Go home\"\n"
            textSize = 14f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 24, 0, 24)
        }

        val accessBtn = Button(this).apply {
            text = "Enable Accessibility (Full Phone Control)"
            setBackgroundColor(Color.parseColor("#334155"))
            setTextColor(Color.WHITE)
        }
        val logoutBtn = Button(this).apply {
            text = "Logout"
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.parseColor("#EF4444"))
        }

        sendBtn.setOnClickListener {
            val txt = commandInput.text.toString().trim()
            if (txt.isNotEmpty()) {
                commandInput.setText("")
                sendCommand(txt)
            }
        }
        talkBtn.setOnClickListener { triggerVoiceInput() }
        accessBtn.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        logoutBtn.setOnClickListener {
            stopService(Intent(this, OlyxBackgroundService::class.java))
            prefs.logout()
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }

        listOf(header, statusView, commandInput, sendBtn, talkBtn, logView, accessBtn, logoutBtn).forEach {
            root.addView(it)
        }

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
            addView(root)
        })

        if (intent?.getBooleanExtra("AUTO_LISTEN", false) == true) {
            triggerVoiceInput()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("AUTO_LISTEN", false)) {
            triggerVoiceInput()
        }
    }

    override fun onResume() {
        super.onResume()
        val acc = if (OlyxAccessibilityService.isConnected) "ON" else "OFF"
        statusView.text = "24/7 Active • Accessibility: $acc • Instant Offline TTS"
    }

    private fun startBackgroundService() {
        if (prefs.bgEnabled) {
            ContextCompat.startForegroundService(this, Intent(this, OlyxBackgroundService::class.java))
        }
    }

    private fun triggerVoiceInput() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Olyx…")
        }
        voiceLauncher.launch(i)
    }

    private fun sendCommand(text: String) {
        statusView.text = "Thinking…"
        logView.append("\nYou: $text\n")
        CoroutineScope(Dispatchers.IO).launch {
            val res = api.chat(text)
            withContext(Dispatchers.Main) {
                res.onSuccess { olyx ->
                    val tag = if (olyx.provider.isNotEmpty()) " (${olyx.provider})" else ""
                    statusView.text = "Ready$tag"
                    logView.append("Olyx$tag: ${olyx.reply}\n")
                    if (olyx.actions.isNotEmpty()) {
                        OlyxActionExecutor.executeAll(this@MainActivity, olyx.actions)
                    }
                    // Instant offline TTS (0ms download wait!)
                    tts?.speak(olyx.reply.replace(Regex("[*_#>`~]"), ""), TextToSpeech.QUEUE_FLUSH, null, "olyx_tts")
                }.onFailure { err ->
                    statusView.text = "Error"
                    logView.append("Error: ${err.message}\n")
                }
            }
        }
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("en", "IN")
            tts?.setSpeechRate(1.05f)
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
