package com.example.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import com.example.data.model.OrbVisualMode
import kotlin.math.sin

class JarvisFloatingOrbView(context: Context) : View(context) {

    private var mode: OrbVisualMode = OrbVisualMode.IDLE
    private var spinDeg: Float = 0f
    private var pulsePhase: Float = 0f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#ECF4FF")
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val innerArcRect = RectF()

    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            spinDeg = anim.animatedValue as Float
            pulsePhase = (pulsePhase + 0.09f) % (2f * Math.PI.toFloat())
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    fun setMode(newMode: OrbVisualMode) {
        if (mode != newMode) {
            mode = newMode
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val minDim = width.coerceAtMost(height).toFloat()
        if (minDim <= 0f) return

        val density = resources.displayMetrics.density
        val primaryColor = when (mode) {
            OrbVisualMode.IDLE -> Color.parseColor("#00E5FF")
            OrbVisualMode.LISTENING -> Color.parseColor("#2EE6A6")
            OrbVisualMode.THINKING -> Color.parseColor("#FFB020")
            OrbVisualMode.SPEAKING -> Color.parseColor("#4F8BFF")
            OrbVisualMode.MUTED -> Color.parseColor("#64748B")
            OrbVisualMode.INCOMING_CALL -> Color.parseColor("#2EE6A6")
        }

        val pulseSpeed = when (mode) {
            OrbVisualMode.LISTENING, OrbVisualMode.SPEAKING, OrbVisualMode.INCOMING_CALL -> 2.2f
            OrbVisualMode.THINKING -> 1.7f
            OrbVisualMode.IDLE -> 1.0f
            OrbVisualMode.MUTED -> 0.4f
        }
        val amp = 0.5f + 0.5f * sin(pulsePhase * pulseSpeed)
        val outerR = minDim * (0.42f + amp * 0.045f)

        // Ambient halo glow
        haloPaint.shader = RadialGradient(
            cx,
            cy,
            minDim * 0.5f,
            intArrayOf(
                Color.argb((120 + (amp * 65)).toInt(), Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.argb(28, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, minDim * 0.5f, haloPaint)

        // Core obsidian sphere
        val coreR = minDim * 0.31f
        corePaint.shader = RadialGradient(
            cx,
            cy,
            coreR,
            intArrayOf(
                Color.argb(140, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)),
                Color.parseColor("#0C1930"),
                Color.parseColor("#060B16")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, coreR, corePaint)

        borderPaint.strokeWidth = 1.6f * density
        borderPaint.color = primaryColor
        canvas.drawCircle(cx, cy, coreR, borderPaint)

        // Outer rotating arc segments
        val speedFactor = when (mode) {
            OrbVisualMode.THINKING -> 2.2f
            OrbVisualMode.LISTENING, OrbVisualMode.SPEAKING -> 1.6f
            OrbVisualMode.IDLE -> 1.0f
            OrbVisualMode.MUTED -> 0.25f
            OrbVisualMode.INCOMING_CALL -> 2.0f
        }
        val rot = (spinDeg * speedFactor) % 360f
        ringPaint.strokeWidth = 2.6f * density
        ringPaint.color = primaryColor
        arcRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        for (i in 0 until 3) {
            canvas.drawArc(arcRect, rot + i * 120f + 12f, 72f, false, ringPaint)
        }

        // Inner counter-rotating arc ring
        val innerR = minDim * 0.36f
        innerRingPaint.strokeWidth = 1.6f * density
        innerRingPaint.color = Color.parseColor("#AAECF4FF")
        innerArcRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        for (i in 0 until 2) {
            canvas.drawArc(innerArcRect, -rot * 1.4f + i * 180f, 95f, false, innerRingPaint)
        }

        // Center Jarvis core waveform / bars
        wavePaint.strokeWidth = 2.2f * density
        val barOffsets = floatArrayOf(-6f, 0f, 6f)
        barOffsets.forEachIndexed { idx, ox ->
            val xPos = cx + ox * density
            val h = when (mode) {
                OrbVisualMode.LISTENING, OrbVisualMode.SPEAKING ->
                    (4.5f + 5.5f * ((sin(pulsePhase * 2.5f + idx * 1.2f) + 1f) * 0.5f)) * density
                OrbVisualMode.THINKING ->
                    (5f + 3f * ((sin(pulsePhase * 1.8f + idx) + 1f) * 0.5f)) * density
                OrbVisualMode.MUTED -> 3.5f * density
                else -> if (idx == 1) 7.5f * density else 4.5f * density
            }
            canvas.drawLine(xPos, cy - h, xPos, cy + h, wavePaint)
        }

        // Muted indicator slash if muted
        if (mode == OrbVisualMode.MUTED) {
            badgePaint.color = Color.parseColor("#FF5370")
            canvas.drawCircle(cx + coreR * 0.65f, cy - coreR * 0.65f, 4.2f * density, badgePaint)
        }
    }
}
