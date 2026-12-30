package com.worktimer.pomo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Чаша-гхатика: водяные часы, которые наполняются по мере того, как идёт время.
 * Уровень воды считается по объёму (чаша — половина эллипсоида), как у настоящей гхатики:
 * снизу вода поднимается быстрее, у края — медленнее.
 */
class BowlView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val dp = resources.displayMetrics.density

    private var target = 0f       // доля прошедшего времени 0..1
    private var shown = 0f        // плавно догоняет target
    private var color = Color.GRAY
    private var flowing = false   // вода колышется (таймер идёт)
    private var pulse = false     // доработка — чаша полная и мягко «дышит»
    private var phase = 0f
    private var lastFrame = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val brass = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val brassFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shaderFor = -1f
    private val bowlPath = Path()
    private val wave = Path()
    private val oval = RectF()

    fun setState(progress: Float, color: Int, flowing: Boolean, pulse: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        val changed = abs(p - target) > 0.0005f || color != this.color ||
            flowing != this.flowing || pulse != this.pulse
        target = p
        this.color = color
        this.flowing = flowing
        this.pulse = pulse
        if (changed) invalidate()
    }

    /** Уровень (доля высоты) по доле объёма для половины эллипсоида. */
    private fun heightForVolume(v: Float): Float {
        if (v <= 0f) return 0f
        if (v >= 1f) return 1f
        var lo = 0f
        var hi = 1f
        repeat(24) {
            val t = (lo + hi) / 2
            if (t * t * (3 - t) / 2 < v) lo = t else hi = t
        }
        return (lo + hi) / 2
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceAtMost(0.1f)
        lastFrame = now

        // плавное движение уровня
        val diff = target - shown
        shown = if (abs(diff) < 0.001f) target else shown + diff * min(1f, dt * 4f)
        if (flowing || pulse) phase += dt * 2.2f

        val w = width.toFloat()
        val h = height.toFloat()
        val stroke = 3f * dp
        val bh = h * 0.80f                                  // глубина чаши
        val rx = min(w / 2f - 10f * dp, bh * 1.35f)          // полуширина
        val cx = w / 2f
        val top = h * 0.12f                                  // линия края

        bowlPath.reset()
        oval.set(cx - rx, top - bh, cx + rx, top + bh)
        bowlPath.arcTo(oval, 0f, 180f, true)
        bowlPath.close()

        // латунный блеск: тень — блик — тень слева направо
        if (shaderFor != rx * 10000 + h) {
            shaderFor = rx * 10000 + h
            val cols = intArrayOf(BRASS_DARK, BRASS_MID, BRASS_LIGHT, BRASS_MID, BRASS_DARK)
            val pos = floatArrayOf(0f, 0.22f, 0.42f, 0.7f, 1f)
            brass.shader = LinearGradient(cx - rx, 0f, cx + rx, 0f, cols, pos, Shader.TileMode.CLAMP)
            brassFill.shader = LinearGradient(cx - rx, 0f, cx + rx, 0f, cols, pos, Shader.TileMode.CLAMP)
            brassFill.alpha = 34
        }

        // внутренность чаши — тусклая латунь
        canvas.drawPath(bowlPath, brassFill)

        // вода
        val t = heightForVolume(shown)
        if (t > 0.001f) {
            val waterTop = top + bh - t * bh
            val amp = if (flowing || pulse) 2.6f * dp * min(1f, t * 6f) else 1.2f * dp
            canvas.save()
            canvas.clipPath(bowlPath)
            drawWave(canvas, cx - rx, cx + rx, waterTop, top + bh, amp, phase * 1.3f + 1.7f,
                withAlpha(color, 0.30f))
            val front = if (pulse) 0.62f + 0.18f * sin(phase * 1.4f) else 0.62f
            drawWave(canvas, cx - rx, cx + rx, waterTop + 1.5f * dp, top + bh, amp, phase,
                withAlpha(color, front))
            canvas.restore()
        }

        // латунный контур и край
        brass.strokeWidth = stroke * 1.3f
        canvas.drawPath(bowlPath, brass)
        brass.strokeWidth = stroke * 2.2f
        canvas.drawLine(cx - rx - 7f * dp, top, cx + rx + 7f * dp, top, brass)

        if (abs(target - shown) > 0.001f || flowing || pulse) postInvalidateOnAnimation()
        else lastFrame = 0L
    }

    private fun drawWave(
        c: Canvas, x0: Float, x1: Float, y: Float, bottom: Float,
        amp: Float, ph: Float, col: Int,
    ) {
        wave.reset()
        val len = (x1 - x0)
        val k = (2 * PI / (len / 1.6f)).toFloat()
        wave.moveTo(x0, bottom)
        var x = x0
        while (x <= x1) {
            wave.lineTo(x, y + amp * sin(k * (x - x0) + ph))
            x += 4f * dp
        }
        wave.lineTo(x1, y + amp * sin(k * len + ph))
        wave.lineTo(x1, bottom)
        wave.close()
        fill.color = col
        c.drawPath(wave, fill)
    }

    companion object {
        private val BRASS_DARK = Color.parseColor("#7A5A26")
        private val BRASS_MID = Color.parseColor("#B8914A")
        private val BRASS_LIGHT = Color.parseColor("#F1D58C")
    }

    private fun withAlpha(c: Int, a: Float): Int =
        Color.argb((Color.alpha(c) * a).toInt(), Color.red(c), Color.green(c), Color.blue(c))
}
