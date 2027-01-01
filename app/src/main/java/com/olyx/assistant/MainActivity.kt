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
import android.view.WindowManager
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

    private lateinit var liveDot: View
    private lateinit var orbView: OlyxOrbView
    private lateinit var orbStatusText: TextView
    private lateinit var voiceSubText: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var chatContainer: LinearLayout
    private lateinit var inputBox: EditText
    private lateinit var micBtn: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private var voicePlayer: OlyxVoicePlayer? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isRecording = false
    private var isLiveLoop = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateSubStatus()
        if (OlyxPrefs.isWakeEnabled(this) && hasMicPermission()) {
            OlyxWakeService.start(this)
        }
    }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isLiveLoop) return
            when (intent?.action) {
                OlyxWakeService.BROADCAST_STATE -> {
                    val stateStr = intent.getStringExtra(OlyxWakeService.EXTRA_STATE) ?: "IDLE"
                    val label = intent.getStringExtra(OlyxWakeService.EXTRA_LABEL) ?: "Say “Hey Olyx”"
                    applyOrbState(stateStr, label)
                }
                OlyxWakeService.BROADCAST_CHAT -> {
                    val role = intent.getStringExtra(OlyxWakeService.EXTRA_ROLE) ?: "assistant"
                    val content = intent.getStringExtra(OlyxWakeService.EXTRA_CONTENT) ?: return
                    addMessage(role, content)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Siri-style wake over lockscreen when triggered by "Hey Olyx"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        if (!OlyxPrefs.isLoggedIn(this)) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        window.statusBarColor = Color.parseColor("#0A0D14")
        window.navigationBarColor = Color.parseColor("#0A0D14")

        voicePlayer = OlyxVoicePlayer(this)

        buildCleanUi()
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
            this, serviceReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        updateSubStatus()
    }

    override fun onPause() {
        runCatching { unregisterReceiver(serviceReceiver) }
        super.onPause()
    }

    override fun onDestroy() {
        isLiveLoop = false
        stopLocalSpeechRecognizer()
        voicePlayer?.shutdown()
        super.onDestroy()
    }

    @SuppressLint("SetTextI18n")
    private fun buildCleanUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D14"))
        }

        // Minimal Top Header (Olyx + Tasks + Menu)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(18), dp(10))
        }

        liveDot = View(this).apply {
            background = circleDrawable("#34D399")
        }
        topBar.addView(liveDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
            rightMargin = dp(10)
        })

        val brand = TextView(this).apply {
            text = "Olyx"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.parseColor("#F8FAFC"))
        }
        topBar.addView(brand, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val tasksBtn = TextView(this).apply {
            text = "Tasks"
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            background = pillDrawable("#161B28", "#22293A", dp(18).toFloat())
            setPadding(dp(13), dp(6), dp(13), dp(6))
            setOnClickListener { showTasksDialog() }
        }
        topBar.addView(tasksBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { rightMargin = dp(8) })

        val menuBtn = TextView(this).apply {
            text = "≡"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#E2E8F0"))
            background = pillDrawable("#161B28", "#22293A", dp(20).toFloat())
            setOnClickListener { showSettingsSheet() }
        }
        topBar.addView(menuBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addView(topBar)

        // Calm Centerpiece Orb Stage
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(10), dp(20), dp(14))
        }

        orbView = OlyxOrbView(this).apply {
            setState(OlyxOrbView.OrbState.IDLE)
            setOnClickListener {
                voicePlayer?.stop()
                toggleLiveLoop()
            }
        }
        hero.addView(orbView, LinearLayout.LayoutParams(dp(156), dp(156)))

        orbStatusText = TextView(this).apply {
            text = "Say “Hey Olyx”"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, dp(4), 0, dp(2))
        }
        hero.addView(orbStatusText)

        voiceSubText = TextView(this).apply {
            text = "Fast local • HD Voice"
            textSize = 11.5f
            setTextColor(Color.parseColor("#64748B"))
        }
        hero.addView(voiceSubText)
        root.addView(hero)

        // Spacious Clean Transcript
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(Color.parseColor("#0A0D14"))
        }
        chatContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(12))
        }
        chatScroll.addView(chatContainer)
        root.addView(chatScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // Floating Minimal Input Pill Bar
        val inputWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable("#141925", "#242C3D", dp(28).toFloat())
            setPadding(dp(18), dp(6), dp(8), dp(6))
        }

        inputBox = EditText(this).apply {
            hint = "Message Olyx"
            textSize = 14f
            setTextColor(Color.parseColor("#F8FAFC"))
            setHintTextColor(Color.parseColor("#64748B"))
            background = null
            maxLines = 3
            setPadding(0, dp(8), dp(8), dp(8))
        }
        inputWrap.addView(inputBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        micBtn = TextView(this).apply {
            text = "Mic"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = circleDrawable("#222A3B")
            setOnClickListener { toggleLiveLoop() }
        }
        inputWrap.addView(micBtn, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            rightMargin = dp(6)
        })

        val sendBtn = TextView(this).apply {
            text = "↑"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#0A0D14"))
            background = circleDrawable("#38BDF8")
            setOnClickListener {
                val txt = inputBox.text.toString().trim()
                if (txt.isNotEmpty()) {
                    inputBox.setText("")
                    handleCandidates(listOf(txt), resumeLoop = false)
                }
            }
        }
        inputWrap.addView(sendBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        val bottomPad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D14"))
            setPadding(dp(18), dp(8), dp(18), dp(18))
        }
        bottomPad.addView(inputWrap)
        root.addView(bottomPad)

        setContentView(root)
    }

    private fun handleCandidates(candidates: List<String>, resumeLoop: Boolean) {
        val text = candidates.firstOrNull()?.trim().orEmpty()
        if (text.isEmpty()) return

        voicePlayer?.stop()
        addMessage("user", text)

        // 1. Instant local router fast-path (< 0.3s!)
        val local = OlyxLocalRouter.routeAny(candidates)
        if (local != null) {
            addMessage("assistant", local.spokenReply)
            OlyxActionExecutor.execute(this, local.action)
            applyOrbState("SPEAKING", "Speaking…")
            voicePlayer?.speak(
                text = local.spokenReply,
                onDone = {
                    if (resumeLoop && isLiveLoop) {
                        mainHandler.postDelayed({ if (isLiveLoop) startLocalSpeechRecognizer() }, 350L)
                    } else {
                        applyOrbState("IDLE", idleLabel())
                    }
                }
            )
            return
        }

        // 2. Render AI backend for general queries
        applyOrbState("THINKING", "Thinking…")
        lifecycleScope.launch {
            val res = OlyxApi.chat(this@MainActivity, text)
            res.onSuccess { chatRes ->
                addMessage("assistant", chatRes.reply)
                if (chatRes.actions.isNotEmpty()) {
                    OlyxActionExecutor.executeAll(this@MainActivity, chatRes.actions)
                }
                applyOrbState("SPEAKING", "Speaking…")
                voicePlayer?.speak(
                    text = chatRes.reply,
                    onDone = {
                        if (resumeLoop && isLiveLoop) {
                            mainHandler.postDelayed({ if (isLiveLoop) startLocalSpeechRecognizer() }, 350L)
                        } else {
                            applyOrbState("IDLE", idleLabel())
                        }
                    }
                )
            }.onFailure { err ->
                addMessage("assistant", err.message ?: "Connection issue.")
                applyOrbState("IDLE", idleLabel())
            }
        }
    }

    private fun addMessage(role: String, content: String) {
        val isUser = role.lowercase() == "user"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, dp(6), 0, dp(6))
        }
        val tv = TextView(this).apply {
            text = content
            textSize = if (isUser) 13.5f else 14.5f
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setTextColor(if (isUser) Color.WHITE else Color.parseColor("#E2E8F0"))
            maxWidth = (resources.displayMetrics.widthPixels * 0.82).toInt()
            if (isUser) {
                background = pillDrawable("#1E2534", "#283145", dp(18).toFloat())
                setPadding(dp(15), dp(10), dp(15), dp(10))
            }
        }
        row.addView(tv)
        chatContainer.addView(row)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun loadInitialHistory() {
        lifecycleScope.launch {
            val items = OlyxApi.getHistory(this@MainActivity)
            chatContainer.removeAllViews()
            if (items.isEmpty()) {
                addMessage("assistant", "Hi ${OlyxPrefs.getDisplayName(this@MainActivity)}. What should I do?")
            } else {
                items.takeLast(14).forEach { addMessage(it.role, it.content) }
            }
        }
    }

    private fun toggleLiveLoop() {
        if (!hasMicPermission()) {
            requestNeededPermissions()
            return
        }
        isLiveLoop = !isLiveLoop
        micBtn.background = circleDrawable(if (isLiveLoop) "#34D399" else "#222A3B")
        micBtn.setTextColor(if (isLiveLoop) Color.parseColor("#0A0D14") else Color.WHITE)
        micBtn.text = if (isLiveLoop) "■" else "Mic"

        if (isLiveLoop) {
            runCatching { OlyxWakeService.stop(this) }
            voicePlayer?.stop()
            startLocalSpeechRecognizer()
        } else {
            stopLocalSpeechRecognizer()
            voicePlayer?.stop()
            applyOrbState("IDLE", idleLabel())
            if (OlyxPrefs.isWakeEnabled(this) && hasMicPermission()) {
                OlyxWakeService.start(this)
            }
        }
    }

    private fun startLocalSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return
        stopLocalSpeechRecognizer()
        isRecording = true
        applyOrbState("LISTENING", "Listening…")

        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                applyOrbState("THINKING", "Thinking…")
            }

            override fun onError(error: Int) {
                isRecording = false
                if (isLiveLoop) {
                    mainHandler.postDelayed({ if (isLiveLoop) startLocalSpeechRecognizer() }, 600L)
                } else {
                    applyOrbState("IDLE", idleLabel())
                }
            }

            override fun onResults(results: Bundle?) {
                isRecording = false
                val candidates = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
                if (candidates.isNotEmpty()) {
                    handleCandidates(candidates, resumeLoop = isLiveLoop)
                } else if (isLiveLoop) {
                    mainHandler.postDelayed({ if (isLiveLoop) startLocalSpeechRecognizer() }, 400L)
                } else {
                    applyOrbState("IDLE", idleLabel())
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("en", "IN"))
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        runCatching { sr.startListening(intent) }
    }

    private fun stopLocalSpeechRecognizer() {
        isRecording = false
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun showSettingsSheet() {
        val wakeOn = OlyxPrefs.isWakeEnabled(this)
        val vmOn = OlyxPrefs.isVoiceMatchEnabled(this)
        val hdOn = OlyxPrefs.isServerTtsEnabled(this)
        val accessOn = OlyxAccessibilityService.isEnabled()

        val items = arrayOf(
            "Siri-Style Always Listening: ${if (wakeOn) "ON" else "OFF"}",
            "Voice Match: ${if (vmOn) "ON" else "OFF"}",
            "Enroll My Voice (3 samples)",
            "Voice Engine: ${if (hdOn) "HD Server" else "Local Google"}",
            "Accessibility Control: ${if (accessOn) "ON" else "Tap to Enable"}",
            "Log Out"
        )

        AlertDialog.Builder(this)
            .setTitle("Olyx Settings")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val next = !wakeOn
                        OlyxPrefs.setWakeEnabled(this, next)
                        if (next && hasMicPermission()) OlyxWakeService.start(this)
                        else runCatching { OlyxWakeService.stop(this) }
                        updateSubStatus()
                    }
                    1 -> {
                        if (!vmOn && !OlyxPrefs.hasVoiceProfile(this)) {
                            showVoiceEnrollDialog()
                        } else {
                            OlyxPrefs.setVoiceMatchEnabled(this, !vmOn)
                            updateSubStatus()
                        }
                    }
                    2 -> showVoiceEnrollDialog()
                    3 -> {
                        OlyxPrefs.setServerTtsEnabled(this, !hdOn)
                        updateSubStatus()
                    }
                    4 -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    5 -> {
                        isLiveLoop = false
                        runCatching { OlyxWakeService.stop(this) }
                        voicePlayer?.stop()
                        OlyxPrefs.clearSession(this)
                        startActivity(Intent(this, LoginActivity::class.java))
                        finish()
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showVoiceEnrollDialog() {
        if (!hasMicPermission()) {
            requestNeededPermissions()
            return
        }
        val samples = mutableListOf<FloatArray>()
        val statusTv = TextView(this).apply {
            text = "Say “Hey Olyx” clearly when you tap Record (Sample 1 of 3)."
            textSize = 14f
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Train Voice Match")
            .setView(statusTv)
            .setPositiveButton("Record", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            val btn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            btn.setOnClickListener {
                btn.isEnabled = false
                statusTv.text = "Listening… say “Hey Olyx” now"
                runCatching { OlyxWakeService.stop(this) }
                lifecycleScope.launch {
                    val vec = OlyxVoiceMatch.recordSampleVector(1700L)
                    btn.isEnabled = true
                    if (vec == null) {
                        statusTv.text = "Too quiet. Please speak clearly and tap Record again."
                    } else {
                        samples.add(vec)
                        if (samples.size < 3) {
                            statusTv.text = "Captured ${samples.size}/3! Tap Record for sample ${samples.size + 1}."
                        } else {
                            OlyxVoiceMatch.averageAndSave(this@MainActivity, samples)
                            Toast.makeText(this@MainActivity, "Voice Match enabled!", Toast.LENGTH_SHORT).show()
                            updateSubStatus()
                            if (OlyxPrefs.isWakeEnabled(this@MainActivity)) {
                                OlyxWakeService.start(this@MainActivity)
                            }
                            dialog.dismiss()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showTasksDialog() {
        lifecycleScope.launch {
            val tasks = OlyxApi.getTasks(this@MainActivity)
            val wrap = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(10))
            }
            val addRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val input = EditText(this@MainActivity).apply { hint = "New task…" }
            val addBtn = Button(this@MainActivity).apply { text = "Add"; isAllCaps = false }
            addRow.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addRow.addView(addBtn)
            wrap.addView(addRow)

            val listText = TextView(this@MainActivity).apply {
                text = if (tasks.isEmpty()) "No pending tasks."
                else tasks.joinToString("\n") { "${if (it.done) "✓" else "○"}  ${it.title}" }
                textSize = 14f
                setPadding(0, dp(12), 0, dp(6))
            }
            wrap.addView(listText)

            val dialog = AlertDialog.Builder(this@MainActivity)
                .setTitle("Tasks")
                .setView(wrap)
                .setPositiveButton("Close", null)
                .create()
            addBtn.setOnClickListener {
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) {
                    lifecycleScope.launch {
                        OlyxApi.addTask(this@MainActivity, t)
                        dialog.dismiss()
                        showTasksDialog()
                    }
                }
            }
            dialog.show()
        }
    }

    private fun idleLabel(): String =
        if (OlyxPrefs.isWakeEnabled(this)) "Say “Hey Olyx”" else "Tap to speak"

    private fun applyOrbState(state: String, label: String) {
        val mapped = when (state.uppercase()) {
            "LISTENING" -> OlyxOrbView.OrbState.LISTENING
            "THINKING" -> OlyxOrbView.OrbState.THINKING
            "SPEAKING" -> OlyxOrbView.OrbState.SPEAKING
            else -> OlyxOrbView.OrbState.IDLE
        }
        orbView.setState(mapped)
        orbStatusText.text = label
        liveDot.background = circleDrawable(
            when (mapped) {
                OlyxOrbView.OrbState.LISTENING -> "#34D399"
                OlyxOrbView.OrbState.THINKING -> "#A78BFA"
                OlyxOrbView.OrbState.SPEAKING -> "#38BDF8"
                OlyxOrbView.OrbState.IDLE -> if (OlyxPrefs.isWakeEnabled(this)) "#34D399" else "#475569"
            }
        )
    }

    private fun updateSubStatus() {
        val vm = if (OlyxPrefs.isVoiceMatchEnabled(this)) "Voice Match ON" else "Fast local"
        val voice = if (OlyxPrefs.isServerTtsEnabled(this)) "HD Voice" else "Local Voice"
        voiceSubText.text = "$vm • $voice"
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
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                )
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun pillDrawable(fill: String, stroke: String, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(fill))
            setStroke(dp(1), Color.parseColor(stroke))
            cornerRadius = radius
        }

    private fun circleDrawable(fill: String): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(fill))
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
