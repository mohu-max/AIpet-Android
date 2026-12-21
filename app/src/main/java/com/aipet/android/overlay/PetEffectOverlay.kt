package com.aipet.android.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 独立透明状态特效覆盖层（叠在桌宠形象之上，绝不拦截任何触摸手势）：
 * 无论当前使用内置占位小人还是相册导入的 PNG / GIF / WebP 立绘，均统一呈现：
 * - think：头顶居中胶囊底衬 + 三个循环波浪跳动小点点（• • •），适配深/浅壁纸高对比可见；
 * - happy：上方周围 3 颗闪烁上升的金色/亮色四角小星星 ✨；
 * - tease：右上角俏皮飘动的双色小音符 ♪ 与小闪波；
 * - shock：右上角二次元红/橙色醒目感叹号 ！+ 放射短线；
 * - talk：右侧克制柔和的微声波脉动（不遮挡头顶气泡）。
 */
class PetEffectOverlay(context: Context) : View(context) {

    private var activeMood: String = "idle"
    private var renderingMood: String = "idle"
    private var isDarkMode: Boolean = false

    private var effectPhase: Float = 0f
    private var effectAlpha: Float = 0f
    private var entranceProgress: Float = 1f

    private var loopAnimator: ValueAnimator? = null
    private var alphaAnimator: ValueAnimator? = null
    private var entranceAnimator: ValueAnimator? = null

    private var topInsetPx: Int = 0
    private var sideInsetPx: Int = 0

    var onIdleReached: (() -> Unit)? = null

    // Reusable paints & paths to avoid per-frame allocations
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }

    private val rectF = RectF()
    private val starPath = Path()
    private val noteFlagPath = Path()
    private val shockBarPath = Path()

    init {
        isClickable = false
        isFocusable = false
    }

    // Never consume touch events; let FloatingPetService handle drag / tap / double-tap cleanly
    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    fun setBodyInsets(topInset: Int, sideInset: Int) {
        if (topInsetPx != topInset || sideInsetPx != sideInset) {
            topInsetPx = topInset
            sideInsetPx = sideInset
            invalidate()
        }
    }

    fun setDarkTheme(dark: Boolean) {
        if (isDarkMode != dark) {
            isDarkMode = dark
            invalidate()
        }
    }

    fun hasActiveEffect(): Boolean = activeMood != "idle" || effectAlpha > 0.01f

    fun resetToIdleImmediate() {
        activeMood = "idle"
        renderingMood = "idle"
        effectAlpha = 0f
        entranceProgress = 1f
        loopAnimator?.cancel()
        alphaAnimator?.cancel()
        entranceAnimator?.cancel()
        loopAnimator = null
        alphaAnimator = null
        entranceAnimator = null
        invalidate()
    }

    fun setMood(mood: String) {
        val normalized = when (mood.lowercase()) {
            "think", "happy", "tease", "shock", "talk" -> mood.lowercase()
            else -> "idle"
        }
        if (activeMood == normalized) return
        activeMood = normalized

        if (normalized == "idle") {
            fadeOutAndStop()
        } else {
            renderingMood = normalized
            startLoopIfNeeded()
            triggerEntranceAndFadeIn()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (activeMood != "idle") {
            renderingMood = activeMood
            startLoopIfNeeded()
            if (effectAlpha < 0.99f && alphaAnimator?.isRunning != true) {
                triggerEntranceAndFadeIn()
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loopAnimator?.cancel()
        alphaAnimator?.cancel()
        entranceAnimator?.cancel()
        loopAnimator = null
        alphaAnimator = null
        entranceAnimator = null
    }

    private fun startLoopIfNeeded() {
        if (loopAnimator?.isRunning == true) return
        loopAnimator?.cancel()
        loopAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 1250L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                effectPhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun triggerEntranceAndFadeIn() {
        alphaAnimator?.cancel()
        alphaAnimator = ValueAnimator.ofFloat(effectAlpha, 1f).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                effectAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        entranceAnimator?.cancel()
        entranceAnimator = ValueAnimator.ofFloat(0.62f, 1.08f, 1.0f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                entranceProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun fadeOutAndStop() {
        alphaAnimator?.cancel()
        if (effectAlpha <= 0.01f) {
            effectAlpha = 0f
            renderingMood = "idle"
            loopAnimator?.cancel()
            loopAnimator = null
            invalidate()
            onIdleReached?.invoke()
            return
        }
        var wasCanceled = false
        alphaAnimator = ValueAnimator.ofFloat(effectAlpha, 0f).apply {
            duration = 230L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                effectAlpha = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    wasCanceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!wasCanceled && activeMood == "idle") {
                        effectAlpha = 0f
                        renderingMood = "idle"
                        loopAnimator?.cancel()
                        loopAnimator = null
                        invalidate()
                        onIdleReached?.invoke()
                    }
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (effectAlpha <= 0.01f || renderingMood == "idle") return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Scale unit relative to baseline 106dp overlay width
        val u = minOf(w, h) / 106f

        when (renderingMood) {
            "think" -> drawThinkingDots(canvas, w, u)
            "happy" -> drawHappySparkles(canvas, w, u)
            "tease" -> drawTeaseNotes(canvas, w, u)
            "shock" -> drawShockMark(canvas, w, u)
            "talk" -> drawSubtleTalkWaves(canvas, w, h, u)
        }
    }

    private fun applyAlpha(color: Int, factor: Float): Int {
        val baseA = Color.alpha(color)
        val outA = (baseA * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(outA, Color.red(color), Color.green(color), Color.blue(color))
    }

    /**
     * 思考中 / 语音合成中：头顶正上方半透明胶囊底衬 + 三个波浪弹跳小点点（• • •）
     */
    private fun drawThinkingDots(canvas: Canvas, w: Float, u: Float) {
        val cx = w * 0.5f
        val cy = max(12.5f * u, topInsetPx * 0.54f)

        val pillHalfW = 20.5f * u * entranceProgress
        val pillHalfH = 9.5f * u * entranceProgress
        rectF.set(cx - pillHalfW, cy - pillHalfH, cx + pillHalfW, cy + pillHalfH)

        // Crisp translucent capsule backdrop visible on both dark & bright wallpapers
        pillBgPaint.color = applyAlpha(
            if (isDarkMode) Color.argb(232, 30, 41, 59) else Color.argb(238, 255, 255, 255),
            effectAlpha
        )
        pillBorderPaint.strokeWidth = 1.4f * u
        pillBorderPaint.color = applyAlpha(
            if (isDarkMode) Color.parseColor("#818CF8") else Color.parseColor("#A5B4FC"),
            effectAlpha
        )
        canvas.drawRoundRect(rectF, pillHalfH, pillHalfH, pillBgPaint)
        canvas.drawRoundRect(rectF, pillHalfH, pillHalfH, pillBorderPaint)

        val dotColors = intArrayOf(
            if (isDarkMode) Color.parseColor("#A5B4FC") else Color.parseColor("#4F46E5"),
            if (isDarkMode) Color.parseColor("#818CF8") else Color.parseColor("#6366F1"),
            if (isDarkMode) Color.parseColor("#60A5FA") else Color.parseColor("#3B82F6")
        )
        val spacing = 9.6f * u
        val dotRadius = 2.75f * u

        for (i in 0 until 3) {
            val wave = sin(effectPhase - i * 0.95f)
            val lift = max(0f, wave) * 3.6f * u
            val scale = 0.88f + 0.24f * max(0f, wave)
            val dx = cx + (i - 1) * spacing
            val dy = cy + 0.9f * u - lift
            dotPaint.color = applyAlpha(dotColors[i], effectAlpha)
            canvas.drawCircle(dx, dy, dotRadius * scale, dotPaint)
        }
    }

    /**
     * happy（开心）：小人上方周围飘起 3 颗柔和闪烁上升的金色/亮色四角小星星 ✨
     */
    private fun drawHappySparkles(canvas: Canvas, w: Float, u: Float) {
        data class StarSpec(
            val xRatio: Float,
            val baseY: Float,
            val radius: Float,
            val phaseOffset: Float,
            val color: Int
        )

        val topAnchor = max(13f * u, topInsetPx * 0.72f)
        val specs = listOf(
            StarSpec(0.24f, topAnchor + 5f * u, 6.2f * u, 0.0f, Color.parseColor("#FBBF24")),
            StarSpec(0.52f, topAnchor - 1.5f * u, 7.6f * u, 2.1f, Color.parseColor("#F59E0B")),
            StarSpec(0.79f, topAnchor + 4.5f * u, 6.0f * u, 4.2f, Color.parseColor("#FDE047"))
        )

        for (spec in specs) {
            val cycle = ((effectPhase + spec.phaseOffset) % (2.0 * PI).toFloat()) / (2.0 * PI).toFloat()
            // Gentle upward float + smooth fade envelope
            val floatY = -cycle * 8.5f * u
            val twinkle = 0.65f + 0.35f * sin(cycle * PI.toFloat())
            val alphaEnvelope = sin(cycle * PI.toFloat()).coerceIn(0.22f, 1f) * effectAlpha
            val sx = w * spec.xRatio
            val sy = (spec.baseY + floatY).coerceAtLeast(spec.radius + 1.5f * u)
            val r = spec.radius * twinkle * entranceProgress

            drawFourPointStar(canvas, sx, sy, r, spec.color, alphaEnvelope, u)
        }
    }

    private fun drawFourPointStar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        alpha: Float,
        u: Float
    ) {
        val inner = radius * 0.34f
        starPath.reset()
        starPath.moveTo(cx, cy - radius)
        starPath.quadTo(cx + inner * 0.35f, cy - inner * 0.35f, cx + radius, cy)
        starPath.quadTo(cx + inner * 0.35f, cy + inner * 0.35f, cx, cy + radius)
        starPath.quadTo(cx - inner * 0.35f, cy + inner * 0.35f, cx - radius, cy)
        starPath.quadTo(cx - inner * 0.35f, cy - inner * 0.35f, cx, cy - radius)
        starPath.close()

        outlinePaint.strokeWidth = 2.1f * u
        outlinePaint.color = applyAlpha(
            if (isDarkMode) Color.parseColor("#1E1B4B") else Color.WHITE,
            alpha * 0.9f
        )
        canvas.drawPath(starPath, outlinePaint)

        fillPaint.color = applyAlpha(color, alpha)
        canvas.drawPath(starPath, fillPaint)

        // Bright tiny core glint
        fillPaint.color = applyAlpha(Color.WHITE, alpha * 0.85f)
        canvas.drawCircle(cx, cy, radius * 0.18f, fillPaint)
    }

    /**
     * tease（调侃/搞怪）：右上角飘出俏皮小音符 ♪ 与小闪光波纹
     */
    private fun drawTeaseNotes(canvas: Canvas, w: Float, u: Float) {
        val baseX = w - max(17f * u, sideInsetPx * 1.15f)
        val baseY = max(17f * u, topInsetPx * 0.86f)

        val bob1 = sin(effectPhase) * 3.4f * u
        val sway1 = cos(effectPhase) * 1.8f * u
        val note1X = baseX + sway1
        val note1Y = baseY + bob1

        drawVectorMusicNote(
            canvas = canvas,
            headX = note1X,
            headY = note1Y,
            scale = 1.05f * u * entranceProgress,
            color = Color.parseColor("#EC4899"),
            alpha = effectAlpha
        )

        // Second smaller trailing note slightly upper-left
        val bob2 = sin(effectPhase - 1.4f) * 3.0f * u
        val sway2 = cos(effectPhase - 1.4f) * 1.6f * u
        drawVectorMusicNote(
            canvas = canvas,
            headX = baseX - 13.5f * u + sway2,
            headY = baseY - 4.5f * u + bob2,
            scale = 0.78f * u * entranceProgress,
            color = if (isDarkMode) Color.parseColor("#A5B4FC") else Color.parseColor("#6366F1"),
            alpha = effectAlpha * 0.92f
        )
    }

    private fun drawVectorMusicNote(
        canvas: Canvas,
        headX: Float,
        headY: Float,
        scale: Float,
        color: Int,
        alpha: Float
    ) {
        val headRx = 3.4f * scale
        val headRy = 2.5f * scale
        val stemTopY = headY - 10.5f * scale
        val stemX = headX + headRx * 0.72f

        // Crisp white/dark outline halo for contrast on any wallpaper
        val haloColor = applyAlpha(if (isDarkMode) Color.parseColor("#0F172A") else Color.WHITE, alpha * 0.92f)

        noteFlagPath.reset()
        noteFlagPath.moveTo(stemX, headY)
        noteFlagPath.lineTo(stemX, stemTopY)
        noteFlagPath.cubicTo(
            stemX + 5.2f * scale, stemTopY + 1.2f * scale,
            stemX + 5.6f * scale, stemTopY + 5.6f * scale,
            stemX + 2.4f * scale, stemTopY + 7.2f * scale
        )

        outlinePaint.color = haloColor
        outlinePaint.strokeWidth = 4.2f * scale
        canvas.drawPath(noteFlagPath, outlinePaint)

        canvas.save()
        canvas.rotate(-18f, headX, headY)
        fillPaint.color = haloColor
        canvas.drawOval(
            headX - headRx - 1.3f * scale,
            headY - headRy - 1.3f * scale,
            headX + headRx + 1.3f * scale,
            headY + headRy + 1.3f * scale,
            fillPaint
        )
        canvas.restore()

        // Actual note stem & flag
        strokePaint.color = applyAlpha(color, alpha)
        strokePaint.strokeWidth = 2.1f * scale
        canvas.drawPath(noteFlagPath, strokePaint)

        // Tilted notehead
        canvas.save()
        canvas.rotate(-18f, headX, headY)
        fillPaint.color = applyAlpha(color, alpha)
        canvas.drawOval(headX - headRx, headY - headRy, headX + headRx, headY + headRy, fillPaint)
        canvas.restore()
    }

    /**
     * shock（震惊/惊讶）：右上角醒目二次元红/橙色感叹号 ！+ 轻度放射短线
     */
    private fun drawShockMark(canvas: Canvas, w: Float, u: Float) {
        val cx = w - max(16.5f * u, sideInsetPx * 1.12f)
        val cy = max(16f * u, topInsetPx * 0.85f)
        val pulse = (1f + 0.06f * abs(sin(effectPhase * 1.5f))) * entranceProgress

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(12f)
        canvas.scale(pulse, pulse)

        val mainColor = Color.parseColor("#EF4444")
        val accentColor = Color.parseColor("#F97316")
        val haloColor = applyAlpha(if (isDarkMode) Color.parseColor("#0F172A") else Color.WHITE, effectAlpha * 0.95f)

        // Tapered anime exclamation bar
        shockBarPath.reset()
        shockBarPath.moveTo(-2.6f * u, -10.5f * u)
        shockBarPath.lineTo(2.6f * u, -10.5f * u)
        shockBarPath.lineTo(1.5f * u, 1.2f * u)
        shockBarPath.lineTo(-1.5f * u, 1.2f * u)
        shockBarPath.close()

        // Outline for crisp visibility on any background
        outlinePaint.color = haloColor
        outlinePaint.strokeWidth = 3.2f * u
        canvas.drawPath(shockBarPath, outlinePaint)
        fillPaint.color = haloColor
        canvas.drawCircle(0f, 5.8f * u, 3.3f * u, fillPaint)

        // Fill exclamation mark
        fillPaint.color = applyAlpha(mainColor, effectAlpha)
        canvas.drawPath(shockBarPath, fillPaint)
        canvas.drawCircle(0f, 5.8f * u, 2.2f * u, fillPaint)

        // Short anime radial burst lines around the top-right of the exclamation mark
        strokePaint.color = applyAlpha(accentColor, effectAlpha * 0.92f)
        strokePaint.strokeWidth = 1.9f * u
        val rayOffsets = arrayOf(
            floatArrayOf(5.8f, -10.5f, 9.6f, -13.4f),
            floatArrayOf(7.2f, -5.2f, 11.4f, -6.2f),
            floatArrayOf(-6.2f, -9.8f, -9.6f, -12.6f)
        )
        for (ray in rayOffsets) {
            canvas.drawLine(ray[0] * u, ray[1] * u, ray[2] * u, ray[3] * u, strokePaint)
        }

        canvas.restore()
    }

    /**
     * talk（普通说话）：右侧克制柔和的微声波脉动，不遮挡头顶气泡
     */
    private fun drawSubtleTalkWaves(canvas: Canvas, w: Float, h: Float, u: Float) {
        val cx = w - max(13f * u, sideInsetPx * 0.92f)
        val cy = topInsetPx + (h - topInsetPx) * 0.30f

        val waveColor = if (isDarkMode) Color.parseColor("#93C5FD") else Color.parseColor("#6366F1")
        strokePaint.strokeWidth = 1.8f * u

        val pulse1 = 0.45f + 0.55f * abs(sin(effectPhase))
        val r1 = 5.0f * u
        rectF.set(cx - r1, cy - r1, cx + r1, cy + r1)
        strokePaint.color = applyAlpha(waveColor, effectAlpha * 0.65f * pulse1)
        canvas.drawArc(rectF, -38f, 76f, false, strokePaint)

        val pulse2 = 0.35f + 0.65f * abs(sin(effectPhase - 0.8f))
        val r2 = 8.6f * u
        rectF.set(cx - r2, cy - r2, cx + r2, cy + r2)
        strokePaint.color = applyAlpha(waveColor, effectAlpha * 0.48f * pulse2)
        canvas.drawArc(rectF, -34f, 68f, false, strokePaint)
    }
}
