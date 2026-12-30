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
    private var glass = false
    private val glassPath = Path()
    private val sandPath = Path()
    private val brassSolid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val stream = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var glassShaderFor = -1f
    private val bowlPath = Path()
    private val wave = Path()
    private val oval = RectF()

    /** hourglass = true — песочные часы (перерыв) вместо чаши. */
    fun setState(progress: Float, color: Int, flowing: Boolean, pulse: Boolean, hourglass: Boolean = false) {
        val p = progress.coerceIn(0f, 1f)
        val changed = abs(p - target) > 0.0005f || color != this.color ||
            flowing != this.flowing || pulse != this.pulse || hourglass != glass
        if (hourglass != glass) {
            glass = hourglass
            shown = p   // при смене вида не «переливаем» уровень
        }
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
        if (glass) {
            drawHourglass(canvas, w, h)
            if (abs(target - shown) > 0.001f || flowing || pulse) postInvalidateOnAnimation()
            else lastFrame = 0L
            return
        }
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

        glassShaderFor = -1f // у песочных часов свой градиент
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

    /** Песочные часы в латунной оправе: песок сверху убывает, внизу растёт горка. */
    private fun drawHourglass(c: Canvas, w: Float, h: Float) {
        val cx = w / 2f
        val y0 = h * 0.03f
        val y1 = h * 0.97f
        val plate = 5f * dp
        val gTop = y0 + plate + 2f * dp
        val gBot = y1 - plate - 2f * dp
        val ym = (gTop + gBot) / 2f
        val gh = (gBot - gTop) / 2f
        val bw = min(gh * 0.72f, w / 2f - 22f * dp)
        val neck = 2.5f * dp
        val frameW = bw + 12f * dp

        // латунь для оправы
        val key = frameW * 10000 + h
        if (glassShaderFor != key) {
            glassShaderFor = key
            val cols = intArrayOf(BRASS_DARK, BRASS_MID, BRASS_LIGHT, BRASS_MID, BRASS_DARK)
            val pos = floatArrayOf(0f, 0.22f, 0.42f, 0.7f, 1f)
            val sh = LinearGradient(cx - frameW, 0f, cx + frameW, 0f, cols, pos, Shader.TileMode.CLAMP)
            brassSolid.shader = sh
            brass.shader = LinearGradient(cx - frameW, 0f, cx + frameW, 0f, cols, pos, Shader.TileMode.CLAMP)
        }

        // колба
        glassPath.reset()
        glassPath.moveTo(cx - bw, gTop)
        glassPath.cubicTo(cx - bw, gTop + gh * 0.55f, cx - neck, ym - gh * 0.28f, cx - neck, ym)
        glassPath.cubicTo(cx - neck, ym + gh * 0.28f, cx - bw, gBot - gh * 0.55f, cx - bw, gBot)
        glassPath.lineTo(cx + bw, gBot)
        glassPath.cubicTo(cx + bw, gBot - gh * 0.55f, cx + neck, ym + gh * 0.28f, cx + neck, ym)
        glassPath.cubicTo(cx + neck, ym - gh * 0.28f, cx + bw, gTop + gh * 0.55f, cx + bw, gTop)
        glassPath.close()

        val sandAlpha = if (pulse) 0.72f + 0.18f * sin(phase * 1.4f) else 0.85f
        fill.color = withAlpha(color, sandAlpha)

        // песок сверху: площадь у горлышка растёт как квадрат высоты
        val r = 1f - shown
        c.save()
        c.clipPath(glassPath)
        if (r > 0.001f) {
            val yTop = gh * kotlin.math.sqrt(r)
            c.drawRect(cx - bw, ym - yTop, cx + bw, ym, fill)
        }
        // горка внизу
        val p = shown
        var pileTop = gBot
        if (p > 0.001f) {
            val y = gh * (1f - kotlin.math.sqrt(1f - p))
            val peak = min(7f * dp, y * 0.45f + 1f * dp)
            pileTop = gBot - y - peak
            sandPath.reset()
            sandPath.moveTo(cx - bw - 2f, gBot + 2f)
            sandPath.lineTo(cx - bw - 2f, gBot - y * 0.85f)
            sandPath.quadTo(cx - bw * 0.35f, gBot - y - peak * 0.2f, cx, pileTop)
            sandPath.quadTo(cx + bw * 0.35f, gBot - y - peak * 0.2f, cx + bw + 2f, gBot - y * 0.85f)
            sandPath.lineTo(cx + bw + 2f, gBot + 2f)
            sandPath.close()
            c.drawPath(sandPath, fill)
        }
        c.restore()

        // струйка песка
        if (flowing && r > 0.001f) {
            stream.color = withAlpha(color, 0.9f)
            stream.strokeWidth = 1.4f * dp
            c.drawLine(cx, ym, cx, pileTop, stream)
            stream.strokeWidth = 2.2f * dp
            val len = pileTop - ym
            if (len > 4f * dp) {
                for (i in 0 until 3) {
                    val yy = ym + ((phase * 40f * dp + i * len / 3f) % len)
                    c.drawPoint(cx, yy, stream)
                }
            }
        }

        // стекло
        glassLine.color = withAlpha(color, 0.5f)
        glassLine.strokeWidth = 1.5f * dp
        c.drawPath(glassPath, glassLine)

        // латунная оправа: верх, низ и две стойки
        oval.set(cx - frameW, y0, cx + frameW, y0 + plate)
        c.drawRoundRect(oval, 2f * dp, 2f * dp, brassSolid)
        oval.set(cx - frameW, y1 - plate, cx + frameW, y1)
        c.drawRoundRect(oval, 2f * dp, 2f * dp, brassSolid)
        brass.strokeWidth = 2.6f * dp
        c.drawLine(cx - frameW + 4f * dp, y0 + plate, cx - frameW + 4f * dp, y1 - plate, brass)
        c.drawLine(cx + frameW - 4f * dp, y0 + plate, cx + frameW - 4f * dp, y1 - plate, brass)
        shaderFor = -1f // у чаши свой градиент — пересчитать при возврате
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
