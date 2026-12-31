package com.olyx.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var orbView: OlyxOrbView
    private lateinit var statusPill: TextView
    private lateinit var wakeTogglePill: TextView
    private lateinit var ttsTogglePill: TextView
    private lateinit var accessDot: TextView
    private lateinit var handsFreeBtn: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var inputBox: EditText
    private lateinit var micBtn: TextView
    private lateinit var sendBtn: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private var voicePlayer: OlyxVoicePlayer? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isRecording = false
    private var isHandsFreeLoop = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateStatusIndicators()
        if (OlyxPrefs.isWakeEnabled(this) && hasMicPermission()) {
            OlyxWakeService.start(this)
        }
    }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isHandsFreeLoop) return
            when (intent?.action) {
                OlyxWakeService.BROADCAST_STATE -> {
                    val stateStr = intent.getStringExtra(OlyxWakeService.EXTRA_STATE) ?: "IDLE"
                    val label = intent.getStringExtra(OlyxWakeService.EXTRA_LABEL) ?: "Ready"
                    applyOrbState(stateStr, label)
                }
                OlyxWakeService.BROADCAST_CHAT -> {
                    val role = intent.getStringExtra(OlyxWakeService.EXTRA_ROLE) ?: "assistant"
                    val content = intent.getStringExtra(OlyxWakeService.EXTRA_CONTENT) ?: return
                    val provider = intent.getStringExtra(OlyxWakeService.EXTRA_PROVIDER) ?: ""
                    addBubble(role, content, provider)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!OlyxPrefs.isLoggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        window.statusBarColor = Color.parseColor("#050811")
        window.navigationBarColor = Color.parseColor("#070B16")

        voicePlayer = OlyxVoicePlayer(this)

        buildUi()
        requestNeededPermissions()
        requestBatteryOptimizationExemption()
        loadInitialHistory()

        if (OlyxPrefs.isWakeEnabled(this) && hasMicPermission()) {
            OlyxWakeService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter().apply {
            addAction(OlyxWakeService.BROADCAST_STATE)
            addAction(OlyxWakeService.BROADCAST_CHAT)
        }
        ContextCompat.registerReceiver(
            this,
            serviceReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        updateStatusIndicators()
    }

    override fun onPause() {
        runCatching { unregisterReceiver(serviceReceiver) }
        super.onPause()
    }

    override fun onDestroy() {
        isHandsFreeLoop = false
        stopLocalSpeechRecognizer()
        voicePlayer?.shutdown()
        super.onDestroy()
    }

    @SuppressLint("SetTextI18n")
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050811"))
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(10))
        }

        val brandCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val brandTitle = TextView(this).apply {
            text = "OLYX"
            textSize = 18f
            letterSpacing = 0.2f
            setTextColor(Color.parseColor("#F8FAFC"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val userSub = TextView(this).apply {
            text = "Hi, ${OlyxPrefs.getDisplayName(this@MainActivity)}"
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
        }
        brandCol.addView(brandTitle)
        brandCol.addView(userSub)
        topBar.addView(brandCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        wakeTogglePill = smallPill("Wake ON") { toggleWakeWord() }
        topBar.addView(wakeTogglePill, pillLp())

        ttsTogglePill = smallPill("HD Voice") { toggleTtsMode() }
        topBar.addView(ttsTogglePill, pillLp())

        val tasksBtn = smallPill("Tasks") { showTasksDialog() }
        topBar.addView(tasksBtn, pillLp())

        val logoutBtn = smallPill("Exit") { confirmLogout() }
        topBar.addView(logoutBtn)

        root.addView(topBar)

        // Hero Orb Stage
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(2), dp(16), dp(8))
        }

        orbView = OlyxOrbView(this).apply {
            setState(OlyxOrbView.OrbState.IDLE)
            setOnClickListener {
                voicePlayer?.stop()
                toggleHandsFreeMode()
            }
        }
        hero.addView(orbView, LinearLayout.LayoutParams(dp(132), dp(132)))

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }

        statusPill = TextView(this).apply {
            text = "Say \"Hey Olyx\" • Active"
            textSize = 12f
            setTextColor(Color.parseColor("#BAE6FD"))
            background = glassCard("#0D182D", "#1E3A5F", dp(20).toFloat())
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        statusRow.addView(statusPill)

        handsFreeBtn = TextView(this).apply {
            text = "Live Talk"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.parseColor("#34D399"))
            background = glassCard("#07201B", "#059669", dp(16).toFloat())
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { toggleHandsFreeMode() }
        }
        statusRow.addView(handsFreeBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })

        accessDot = TextView(this).apply {
            text = "● Access"
            textSize = 11f
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        statusRow.addView(accessDot, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(4) })

        hero.addView(statusRow)
        root.addView(hero)

        // Quick Action Chips
        val chipsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(2), dp(12), dp(8))
        }
        listOf(
            "Flashlight on" to "Turn on flashlight",
            "Open YouTube" to "Open YouTube",
            "My tasks" to "List my pending tasks",
            "Weather" to "What is the weather right now?"
        ).forEach { (label, cmd) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 11f
                setTextColor(Color.parseColor("#CBD5E1"))
                background = glassCard("#0C1322", "#22304A", dp(16).toFloat())
                setPadding(dp(10), dp(5), dp(10), dp(5))
                setOnClickListener { sendMessage(cmd, resumeLoop = false) }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) })
        }
        root.addView(chipsRow)

        // Chat Feed
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#050811"))
        }
        chatContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(14))
        }
        chatScroll.addView(chatContainer)
        root.addView(chatScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // Floating Pill Input Bar
        val inputWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassCard("#0B1220", "#1E2E4A", dp(28).toFloat())
            setPadding(dp(14), dp(6), dp(8), dp(6))
        }

        inputBox = EditText(this).apply {
            hint = "Ask Olyx or tap Live Talk…"
            textSize = 14f
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = null
            maxLines = 3
            setPadding(dp(4), dp(8), dp(8), dp(8))
        }
        inputWrap.addView(inputBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        micBtn = TextView(this).apply {
            text = "MIC"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.parseColor("#34D399"))
            gravity = Gravity.CENTER
            background = glassCard("#082420", "#059669", dp(22).toFloat())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { toggleVoiceInputOnce() }
        }
        inputWrap.addView(micBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(6) })

        sendBtn = TextView(this).apply {
            text = "SEND"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#0EA5E9"), Color.parseColor("#4F46E5"))
            ).apply { cornerRadius = dp(22).toFloat() }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener {
                val txt = inputBox.text.toString().trim()
                if (txt.isNotEmpty()) {
                    inputBox.setText("")
                    sendMessage(txt, resumeLoop = false)
                }
            }
        }
        inputWrap.addView(sendBtn)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#070B16"))
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        bottomBar.addView(inputWrap)
        root.addView(bottomBar)

        setContentView(root)
    }

    private fun toggleHandsFreeMode() {
        if (!hasMicPermission()) {
            requestNeededPermissions()
            return
        }
        isHandsFreeLoop = !isHandsFreeLoop
        updateHandsFreeUi()
        if (isHandsFreeLoop) {
            // Pause background wake service while Live Talk owns the mic
            runCatching { OlyxWakeService.stop(this) }
            voicePlayer?.stop()
            startLocalSpeechRecognizer()
        } else {
            stopLocalSpeechRecognizer()
            voicePlayer?.stop()
            applyOrbState("IDLE", "Ready")
            if (OlyxPrefs.isWakeEnabled(this) && hasMicPermission()) {
                OlyxWakeService.start(this)
            }
        }
    }

    private fun updateHandsFreeUi() {
        handsFreeBtn.text = if (isHandsFreeLoop) "Stop Live" else "Live Talk"
        handsFreeBtn.setTextColor(
            if (isHandsFreeLoop) Color.parseColor("#FB7185") else Color.parseColor("#34D399")
        )
        handsFreeBtn.background = glassCard(
            if (isHandsFreeLoop) "#2C0E17" else "#07201B",
            if (isHandsFreeLoop) "#E11D48" else "#059669",
            dp(16).toFloat()
        )
    }

    private fun sendMessage(text: String, resumeLoop: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        voicePlayer?.stop()
        addBubble("user", clean, "")
        applyOrbState("THINKING", "Thinking…")

        lifecycleScope.launch {
            val res = OlyxApi.chat(this@MainActivity, clean)
            res.onSuccess { chatRes ->
                addBubble("assistant", chatRes.reply, chatRes.provider)
                if (chatRes.actions.isNotEmpty()) {
                    OlyxActionExecutor.executeAll(this@MainActivity, chatRes.actions)
                }
                applyOrbState("SPEAKING", "Speaking…")
                voicePlayer?.speak(
                    text = chatRes.reply,
                    onStart = {
                        val src = voicePlayer?.lastSourceLabel ?: "HD Voice"
                        applyOrbState("SPEAKING", "Speaking ($src)…")
                    },
                    onDone = {
                        if (resumeLoop && isHandsFreeLoop) {
                            mainHandler.postDelayed({
                                if (isHandsFreeLoop) startLocalSpeechRecognizer()
                            }, 350L)
                        } else {
                            val idleMsg = if (OlyxPrefs.isWakeEnabled(this@MainActivity)) {
                                "Say \"Hey Olyx\" • Active"
                            } else {
                                "Ready • Tap Live Talk"
                            }
                            applyOrbState("IDLE", idleMsg)
                        }
                    }
                )
            }.onFailure { err ->
                addBubble("assistant", "Connection issue: ${err.message}", "error")
                if (resumeLoop && isHandsFreeLoop) {
                    mainHandler.postDelayed({
                        if (isHandsFreeLoop) startLocalSpeechRecognizer()
                    }, 1200L)
                } else {
                    applyOrbState("IDLE", "Ready • Retry")
                }
            }
        }
    }

    private fun addBubble(role: String, content: String, provider: String) {
        val isUser = role.lowercase() == "user"

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, dp(4), 0, dp(4))
        }

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (isUser) {
                GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor("#0284C7"), Color.parseColor("#4338CA"))
                ).apply { cornerRadius = dp(18).toFloat() }
            } else {
                glassCard("#0F172A", "#25344E", dp(18).toFloat())
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val msgView = TextView(this).apply {
            text = content
            textSize = 14f
            setLineSpacing(dp(2).toFloat(), 1.0f)
            setTextColor(if (isUser) Color.WHITE else Color.parseColor("#E2E8F0"))
        }
        bubble.addView(msgView)

        if (!isUser && provider.isNotBlank()) {
            val badge = TextView(this).apply {
                text = provider.uppercase()
                textSize = 9.5f
                letterSpacing = 0.08f
                setTextColor(
                    if (provider == "error") Color.parseColor("#FB7185")
                    else Color.parseColor("#38BDF8")
                )
                setPadding(0, dp(4), 0, 0)
            }
            bubble.addView(badge)
        }

        val maxW = (resources.displayMetrics.widthPixels * 0.80).toInt()
        row.addView(bubble, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            if (isUser) leftMargin = dp(48) else rightMargin = dp(48)
        })
        msgView.maxWidth = maxW

        chatContainer.addView(row)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun loadInitialHistory() {
        lifecycleScope.launch {
            val items = OlyxApi.getHistory(this@MainActivity)
            chatContainer.removeAllViews()
            if (items.isEmpty()) {
                addBubble(
                    "assistant",
                    "Ready, ${OlyxPrefs.getDisplayName(this@MainActivity)}! Tap the glowing orb or Live Talk for hands-free voice chat, or say \"Hey Olyx\".",
                    "olyx"
                )
            } else {
                items.takeLast(20).forEach { addBubble(it.role, it.content, it.provider) }
            }
        }
    }

    private fun toggleVoiceInputOnce() {
        if (!hasMicPermission()) {
            requestNeededPermissions()
            return
        }
        if (isRecording) {
            isHandsFreeLoop = false
            updateHandsFreeUi()
            stopLocalSpeechRecognizer()
            applyOrbState("IDLE", "Ready")
            return
        }
        voicePlayer?.stop()
        startLocalSpeechRecognizer()
    }

    private fun startLocalSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        stopLocalSpeechRecognizer()
        isRecording = true
        micBtn.text = "STOP"
        applyOrbState("LISTENING", if (isHandsFreeLoop) "Live • Listening…" else "Listening… speak now")

        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                applyOrbState("THINKING", "Processing…")
            }

            override fun onError(error: Int) {
                isRecording = false
                micBtn.text = "MIC"
                if (isHandsFreeLoop) {
                    mainHandler.postDelayed({
                        if (isHandsFreeLoop) startLocalSpeechRecognizer()
                    }, 600L)
                } else {
                    applyOrbState("IDLE", "Ready • Tap Live Talk")
                }
            }

            override fun onResults(results: Bundle?) {
                isRecording = false
                micBtn.text = "MIC"
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (spoken.isNotEmpty()) {
                    sendMessage(spoken, resumeLoop = isHandsFreeLoop)
                } else if (isHandsFreeLoop) {
                    mainHandler.postDelayed({
                        if (isHandsFreeLoop) startLocalSpeechRecognizer()
                    }, 450L)
                } else {
                    applyOrbState("IDLE", "Ready")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN"))
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            isRecording = false
            micBtn.text = "MIC"
        }
    }

    private fun stopLocalSpeechRecognizer() {
        isRecording = false
        micBtn.text = "MIC"
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun toggleWakeWord() {
        val next = !OlyxPrefs.isWakeEnabled(this)
        OlyxPrefs.setWakeEnabled(this, next)
        if (next && hasMicPermission() && !isHandsFreeLoop) {
            OlyxWakeService.start(this)
            applyOrbState("IDLE", "Say \"Hey Olyx\" • Active")
        } else {
            runCatching { OlyxWakeService.stop(this) }
            applyOrbState("IDLE", "Wake word paused")
        }
        updateStatusIndicators()
    }

    private fun toggleTtsMode() {
        val next = !OlyxPrefs.isServerTtsEnabled(this)
        OlyxPrefs.setServerTtsEnabled(this, next)
        updateStatusIndicators()
        Toast.makeText(
            this,
            if (next) "HD natural voice enabled" else "Local neural voice enabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showTasksDialog() {
        lifecycleScope.launch {
            val tasks = OlyxApi.getTasks(this@MainActivity)
            val wrap = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(10))
                setBackgroundColor(Color.parseColor("#0D1321"))
            }

            val addRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val input = EditText(this@MainActivity).apply {
                hint = "New task…"
                textSize = 14f
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#64748B"))
                background = glassCard("#090E1A", "#1E293B", dp(12).toFloat())
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val addBtn = Button(this@MainActivity).apply {
                text = "Add"
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = glassCard("#0284C7", "#38BDF8", dp(12).toFloat())
            }
            addRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addRow.addView(addBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })
            wrap.addView(addRow)

            val listText = if (tasks.isEmpty()) {
                TextView(this@MainActivity).apply {
                    text = "No pending tasks."
                    setTextColor(Color.parseColor("#94A3B8"))
                    setPadding(dp(4), dp(14), dp(4), dp(6))
                }
            } else {
                TextView(this@MainActivity).apply {
                    text = tasks.joinToString("\n") {
                        "${if (it.done) "✓" else "○"}  ${it.title}"
                    }
                    textSize = 14f
                    setLineSpacing(dp(6).toFloat(), 1f)
                    setTextColor(Color.parseColor("#E2E8F0"))
                    setPadding(dp(4), dp(14), dp(4), dp(8))
                }
            }
            wrap.addView(listText)

            val dialog = AlertDialog.Builder(this@MainActivity)
                .setTitle("My Tasks")
                .setView(wrap)
                .setPositiveButton("Close", null)
                .create()

            addBtn.setOnClickListener {
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) {
                    lifecycleScope.launch {
                        OlyxApi.addTask(this@MainActivity, title)
                        dialog.dismiss()
                        showTasksDialog()
                    }
                }
            }
            dialog.show()
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Log out")
            .setMessage("Switch account on Olyx?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Log out") { _, _ ->
                isHandsFreeLoop = false
                runCatching { OlyxWakeService.stop(this) }
                voicePlayer?.stop()
                OlyxPrefs.clearSession(this)
                startActivity(Intent(this, LoginActivity::class.java))
                finish()
            }
            .show()
    }

    private fun applyOrbState(state: String, label: String) {
        val mapped = when (state.uppercase()) {
            "LISTENING" -> OlyxOrbView.OrbState.LISTENING
            "THINKING" -> OlyxOrbView.OrbState.THINKING
            "SPEAKING" -> OlyxOrbView.OrbState.SPEAKING
            else -> OlyxOrbView.OrbState.IDLE
        }
        orbView.setState(mapped)
        statusPill.text = label
    }

    private fun updateStatusIndicators() {
        val wakeOn = OlyxPrefs.isWakeEnabled(this)
        wakeTogglePill.text = if (wakeOn) "Wake ON" else "Wake OFF"
        wakeTogglePill.setTextColor(
            if (wakeOn) Color.parseColor("#34D399") else Color.parseColor("#94A3B8")
        )
        wakeTogglePill.background = glassCard(
            if (wakeOn) "#07201B" else "#101727",
            if (wakeOn) "#059669" else "#26334A",
            dp(14).toFloat()
        )

        val hdVoice = OlyxPrefs.isServerTtsEnabled(this)
        ttsTogglePill.text = if (hdVoice) "HD Voice" else "Local TTS"
        ttsTogglePill.setTextColor(
            if (hdVoice) Color.parseColor("#7DD3FC") else Color.parseColor("#94A3B8")
        )

        val accessOn = OlyxAccessibilityService.isEnabled()
        accessDot.text = if (accessOn) "● ON" else "● Access"
        accessDot.setTextColor(
            if (accessOn) Color.parseColor("#34D399") else Color.parseColor("#F59E0B")
        )
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }


    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun smallPill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 10.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(Color.parseColor("#CBD5E1"))
        background = glassCard("#0D1526", "#23334E", dp(14).toFloat())
        setPadding(dp(9), dp(5), dp(9), dp(5))
        setOnClickListener { onClick() }
    }

    private fun pillLp() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { rightMargin = dp(5) }

    private fun glassCard(fillHex: String, strokeHex: String, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
            cornerRadius = radius
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
