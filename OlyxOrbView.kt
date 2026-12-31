package com.olyx.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class OlyxOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class OrbState {
        IDLE,
        LISTENING,
        THINKING,
        SPEAKING
    }

    private var state: OrbState = OrbState.IDLE
    private var phase: Float = 0f
    private var lastFrameMs: Long = System.currentTimeMillis()

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val arcRect = RectF()

    fun setState(newState: OrbState) {
        if (state != newState) {
            state = newState
            invalidate()
        }
    }

    fun getState(): OrbState = state

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(1L, 50L)) / 1000f
        lastFrameMs = now

        val speed = when (state) {
            OrbState.IDLE -> 1.1f
            OrbState.LISTENING -> 2.8f
            OrbState.THINKING -> 4.2f
            OrbState.SPEAKING -> 3.6f
        }
        phase += dt * speed

        val cx = w / 2f
        val cy = h / 2f
        val baseRadius = min(w, h) * 0.25f

        val (primary, secondary, accent) = when (state) {
            OrbState.IDLE -> Triple(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#1D4ED8"),
                Color.parseColor("#0EA5E9")
            )
            OrbState.LISTENING -> Triple(
                Color.parseColor("#34D399"),
                Color.parseColor("#059669"),
                Color.parseColor("#6EE7B7")
            )
            OrbState.THINKING -> Triple(
                Color.parseColor("#C084FC"),
                Color.parseColor("#7C3AED"),
                Color.parseColor("#F59E0B")
            )
            OrbState.SPEAKING -> Triple(
                Color.parseColor("#818CF8"),
                Color.parseColor("#2563EB"),
                Color.parseColor("#38BDF8")
            )
        }

        val pulseAmp = when (state) {
            OrbState.IDLE -> 0.05f
            OrbState.LISTENING -> 0.14f
            OrbState.THINKING -> 0.09f
            OrbState.SPEAKING -> 0.18f
        }
        val pulse = 1f + sin(phase * 2.0f) * pulseAmp
        val coreR = baseRadius * pulse

        // Outer ambient halo
        val haloR = baseRadius * (1.88f + sin(phase * 1.3f) * 0.12f)
        glowPaint.shader = RadialGradient(
            cx, cy, haloR,
            intArrayOf(
                Color.argb(120, Color.red(primary), Color.green(primary), Color.blue(primary)),
                Color.argb(42, Color.red(secondary), Color.green(secondary), Color.blue(secondary)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.0f, 0.5f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, haloR, glowPaint)

        // Concentric pulse rings while active
        if (state != OrbState.IDLE) {
            val rippleCount = 2
            for (i in 0 until rippleCount) {
                val p = ((phase * 0.45f + i * 0.5f) % 1f)
                val r = baseRadius * (1.05f + p * 0.85f)
                val alpha = ((1f - p) * 140f).toInt().coerceIn(0, 255)
                wavePaint.color = Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent))
                wavePaint.strokeWidth = 3f * (1f - p * 0.5f)
                canvas.drawCircle(cx, cy, r, wavePaint)
            }
        }

        // Rotating orbital arc
        val orbitR = baseRadius * 1.32f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        val deg = (phase * 57.2958f) % 360f
        ringPaint.strokeWidth = baseRadius * 0.085f
        ringPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb(210, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.argb(255, Color.red(primary), Color.green(primary), Color.blue(primary)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.0f, 0.45f, 0.72f, 1.0f)
        )
        canvas.save()
        canvas.rotate(deg, cx, cy)
        canvas.drawArc(arcRect, 0f, 240f, false, ringPaint)
        canvas.restore()

        // Counter-rotating faint inner ring
        val innerOrbitR = baseRadius * 1.18f
        arcRect.set(cx - innerOrbitR, cy - innerOrbitR, cx + innerOrbitR, cy + innerOrbitR)
        ringPaint.shader = null
        ringPaint.strokeWidth = baseRadius * 0.03f
        ringPaint.color = Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.save()
        canvas.rotate(-deg * 1.4f, cx, cy)
        canvas.drawArc(arcRect, 0f, 95f, false, ringPaint)
        canvas.drawArc(arcRect, 180f, 95f, false, ringPaint)
        canvas.restore()

        // Main glossy orb core
        val highlightX = cx - coreR * 0.28f + cos(phase * 0.7f) * (coreR * 0.08f)
        val highlightY = cy - coreR * 0.28f + sin(phase * 0.9f) * (coreR * 0.08f)
        corePaint.shader = RadialGradient(
            highlightX, highlightY, coreR * 1.25f,
            intArrayOf(
                Color.argb(245, 240, 249, 255),
                primary,
                secondary,
                Color.parseColor("#0B1120")
            ),
            floatArrayOf(0.0f, 0.34f, 0.78f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, coreR, corePaint)

        // Subtle orbiting shimmer dot
        val dotAngle = phase.toDouble() * 1.65
        val dx = cx + (orbitR * cos(dotAngle)).toFloat()
        val dy = cy + (orbitR * sin(dotAngle)).toFloat()
        corePaint.shader = null
        corePaint.color = Color.WHITE
        canvas.drawCircle(dx, dy, (baseRadius * 0.06f).coerceAtLeast(3f), corePaint)

        // Opposite shimmer dot when thinking/speaking
        if (state == OrbState.THINKING || state == OrbState.SPEAKING) {
            val dot2Angle = dotAngle + PI
            val d2x = cx + (orbitR * cos(dot2Angle)).toFloat()
            val d2y = cy + (orbitR * sin(dot2Angle)).toFloat()
            corePaint.color = accent
            canvas.drawCircle(d2x, d2y, (baseRadius * 0.05f).coerceAtLeast(2.5f), corePaint)
        }

        postInvalidateOnAnimation()
    }
}
