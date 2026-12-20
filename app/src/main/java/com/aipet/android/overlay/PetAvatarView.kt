package com.aipet.android.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.ViewCompat
import coil.imageLoader
import coil.request.Disposable
import coil.request.ImageRequest
import com.aipet.android.skin.PetSkinItem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * 悬浮桌宠复合容器视图：
 * - 底层 `avatarBodyContainer`：按预留安全边距居中承载桌宠主体（内置 Q 版小人 / 静态 PNG / 动态 GIF·WebP）；
 * - 顶层 `effectOverlay`（`PetEffectOverlay`）：独立透明特效层，绝不拦截触摸，为所有立绘统一渲染：
 *   - `think`（大脑思考 / 语音合成）：头顶波浪跳动三小点点（• • •）；
 *   - `happy`（开心）：金色/亮色飘浮闪烁小星星 ✨ + 欢快微弹跳；
 *   - `tease`（调侃/搞怪）：右上角俏皮小音符 ♪ + 轻微歪头摆动；
 *   - `shock`（震惊）：右上角二次元红/橙色感叹号 ！+ 触发瞬间短促轻抖震颤；
 *   - `talk`（说话）：柔和节奏微弹跳 + 右侧克制微声波。
 * - 触摸反馈（解耦通道，不与情绪动作冲突）：
 *   - 按下 / 拖动时无背景光圈，执行柔和 Q 弹的左右摇晃（-7° ↔ +7°）与轻微弹性缩放，松手弹性回正。
 */
class PetAvatarView(context: Context) : FrameLayout(context) {

    companion object {
        // Safe transparent margin ratios inside the 106dp x 108dp overlay window
        const val TOP_EFFECT_MARGIN_RATIO = 0.21f
        const val SIDE_EFFECT_MARGIN_RATIO = 0.12f
        const val BOTTOM_EFFECT_MARGIN_RATIO = 0.04f
    }

    enum class TouchInteractionState {
        IDLE,
        PRESSED,
        DRAGGING
    }

    private val avatarBodyContainer = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
    }
    private val defaultCanvasView = DefaultPetCanvasView(context)
    private val customImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        adjustViewBounds = false
        visibility = View.GONE
    }
    private val effectOverlay = PetEffectOverlay(context)

    private var currentSkin: PetSkinItem = PetSkinItem.BUILT_IN
    private var currentMood: String = "idle"
    private var coilDisposable: Disposable? = null

    private var topInsetPx: Int = 0
    private var sideInsetPx: Int = 0
    private var bottomInsetPx: Int = 0

    // Static PNG idle breathing animation (runs only on static custom images)
    private var staticBreathPhase = 0f
    private var staticBreathAnimator: ValueAnimator? = null

    // Tap quick bounce scale
    private var tapBounceScale = 1f
    private var tapBounceAnimator: ValueAnimator? = null

    // Channel A: Touch press/drag wobble & scale (decoupled from mood animations)
    private var touchState: TouchInteractionState = TouchInteractionState.IDLE
    private var touchScale = 1f
    private var touchWobbleDeg = 0f
    private var touchScaleAnimator: ValueAnimator? = null
    private var touchWobbleAnimator: ValueAnimator? = null
    private var touchResetRotAnimator: ValueAnimator? = null

    // Channel B: Mood body motion (applies uniformly to built-in, PNG, and GIF/WebP)
    private var moodBounceY = 0f
    private var moodTiltDeg = 0f
    private var moodShakeX = 0f
    private var moodLoopAnimator: ValueAnimator? = null
    private var shockShakeAnimator: ValueAnimator? = null
    private var moodResetAnimator: ValueAnimator? = null

    private var isSpeakingState = false

    init {
        clipChildren = false
        clipToPadding = false
        contentDescription = "AIpet 悬浮桌宠"

        avatarBodyContainer.addView(
            defaultCanvasView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
        )
        avatarBodyContainer.addView(
            customImageView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
        )

        addView(
            avatarBodyContainer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
        addView(
            effectOverlay,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
    }

    fun getTopEffectInsetPx(): Int = topInsetPx

    fun getSideEffectInsetPx(): Int = sideInsetPx

    fun getBottomEffectInsetPx(): Int = bottomInsetPx

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateSystemGestureExclusion(right - left, bottom - top)
    }

    /**
     * Android 10+ (API 29+) 侧滑返回防误触排除区：
     * 仅将小人可视主体区域设为排除区，且高度严格限制 <= 190dp（规避系统 200dp 单侧硬上限）。
     */
    private fun updateSystemGestureExclusion(w: Int, h: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (w <= 0 || h <= 0) return

        val bodyLeft = sideInsetPx.coerceIn(0, w)
        val bodyRight = (w - sideInsetPx).coerceIn(bodyLeft, w)
        val bodyTop = topInsetPx.coerceIn(0, h)
        val bodyBottom = (h - bottomInsetPx).coerceIn(bodyTop, h)
        if (bodyRight <= bodyLeft || bodyBottom <= bodyTop) return

        val maxExclHeightPx = (190f * resources.displayMetrics.density).roundToInt()
        val bodyH = bodyBottom - bodyTop
        val exclTop: Int
        val exclBottom: Int
        if (bodyH <= maxExclHeightPx) {
            exclTop = bodyTop
            exclBottom = bodyBottom
        } else {
            val centerY = (bodyTop + bodyBottom) / 2
            exclTop = (centerY - maxExclHeightPx / 2).coerceAtLeast(bodyTop)
            exclBottom = (exclTop + maxExclHeightPx).coerceAtMost(bodyBottom)
        }

        ViewCompat.setSystemGestureExclusionRects(
            this,
            listOf(Rect(bodyLeft, exclTop, bodyRight, exclBottom))
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        topInsetPx = (h * TOP_EFFECT_MARGIN_RATIO).roundToInt().coerceAtLeast(8)
        sideInsetPx = (w * SIDE_EFFECT_MARGIN_RATIO).roundToInt().coerceAtLeast(6)
        bottomInsetPx = (h * BOTTOM_EFFECT_MARGIN_RATIO).roundToInt().coerceAtLeast(2)

        val bodyLp = avatarBodyContainer.layoutParams as MarginLayoutParams
        if (bodyLp.leftMargin != sideInsetPx ||
            bodyLp.topMargin != topInsetPx ||
            bodyLp.rightMargin != sideInsetPx ||
            bodyLp.bottomMargin != bottomInsetPx
        ) {
            bodyLp.setMargins(sideInsetPx, topInsetPx, sideInsetPx, bottomInsetPx)
            avatarBodyContainer.layoutParams = bodyLp
        }

        val bodyW = (w - sideInsetPx * 2).coerceAtLeast(1)
        val bodyH = (h - topInsetPx - bottomInsetPx).coerceAtLeast(1)
        avatarBodyContainer.pivotX = bodyW * 0.5f
        avatarBodyContainer.pivotY = bodyH * 0.62f

        effectOverlay.setBodyInsets(topInset = topInsetPx, sideInset = sideInsetPx)
    }

    fun setDarkTheme(dark: Boolean) {
        defaultCanvasView.setDarkTheme(dark)
        effectOverlay.setDarkTheme(dark)
    }

    fun setSkin(skin: PetSkinItem) {
        val imageModel = skin.toImageModelOrNull()
        val effectiveSkin = if (skin.usesBuiltInCanvas || imageModel == null) PetSkinItem.BUILT_IN else skin

        if (currentSkin.id == effectiveSkin.id &&
            currentSkin.filePath == effectiveSkin.filePath &&
            currentSkin.assetPath == effectiveSkin.assetPath
        ) {
            if (!effectiveSkin.usesBuiltInCanvas && effectiveSkin.isAnimated) {
                (customImageView.drawable as? Animatable)?.start()
            }
            return
        }

        currentSkin = effectiveSkin
        coilDisposable?.dispose()
        coilDisposable = null

        if (effectiveSkin.usesBuiltInCanvas || imageModel == null) {
            stopStaticBreathAnimation()
            (customImageView.drawable as? Animatable)?.stop()
            customImageView.setImageDrawable(null)
            customImageView.visibility = View.GONE
            defaultCanvasView.visibility = View.VISIBLE
            defaultCanvasView.setSpeaking(isSpeakingState)
        } else {
            defaultCanvasView.visibility = View.GONE
            customImageView.visibility = View.VISIBLE
            customImageView.translationY = 0f

            val request = ImageRequest.Builder(context)
                .data(imageModel)
                .target(
                    onSuccess = { drawable ->
                        customImageView.setImageDrawable(drawable)
                        if (drawable is Animatable) {
                            drawable.start()
                        }
                    },
                    onError = {
                        customImageView.visibility = View.GONE
                        defaultCanvasView.visibility = View.VISIBLE
                    }
                )
                .build()
            coilDisposable = context.imageLoader.enqueue(request)

            if (!effectiveSkin.isAnimated) {
                startStaticBreathAnimation()
            } else {
                stopStaticBreathAnimation()
            }
        }
    }

    fun setSpeaking(speaking: Boolean) {
        isSpeakingState = speaking
        if (currentSkin.usesBuiltInCanvas) {
            defaultCanvasView.setSpeaking(speaking)
        }
        if (speaking && currentMood == "idle") {
            setMood("talk")
        } else if (!speaking && currentMood != "think") {
            setMood("idle")
        }
    }

    fun setMood(mood: String) {
        val normalized = when (mood.lowercase()) {
            "think", "talk", "happy", "tease", "shock" -> mood.lowercase()
            else -> "idle"
        }
        val changed = currentMood != normalized
        currentMood = normalized

        // 1. Update independent effect overlay (works on built-in, PNG, and GIF/WebP)
        effectOverlay.setMood(normalized)

        // 2. Update built-in canvas mouth & antenna orb
        defaultCanvasView.setMood(normalized)

        // 3. Update uniform body motion channel
        isSpeakingState = normalized in setOf("talk", "happy", "tease", "shock")
        if (changed) {
            updateMoodBodyMotion(normalized)
        }
    }

    fun setTouchInteractionState(newState: TouchInteractionState) {
        if (touchState == newState) return
        touchState = newState

        touchScaleAnimator?.cancel()
        touchResetRotAnimator?.cancel()

        when (newState) {
            TouchInteractionState.PRESSED -> {
                animateTouchScale(target = 0.94f, durationMs = 95L, overshoot = false)
                startTouchWobble(amplitudeDeg = 5.2f, periodMs = 420L)
            }

            TouchInteractionState.DRAGGING -> {
                animateTouchScale(target = 1.03f, durationMs = 135L, overshoot = true)
                startTouchWobble(amplitudeDeg = 7.0f, periodMs = 460L)
            }

            TouchInteractionState.IDLE -> {
                stopTouchWobbleAndSpringBack()
                animateTouchScale(target = 1.0f, durationMs = 240L, overshoot = true)
            }
        }
    }

    fun triggerBounce() {
        tapBounceAnimator?.cancel()
        tapBounceAnimator = ValueAnimator.ofFloat(1f, 1.08f, 0.95f, 1.02f, 1f).apply {
            duration = 290L
            addUpdateListener {
                tapBounceScale = it.animatedValue as Float
                applyBodyTransforms()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!currentSkin.usesBuiltInCanvas) {
            if (currentSkin.isAnimated) {
                (customImageView.drawable as? Animatable)?.start()
            } else {
                startStaticBreathAnimation()
            }
        }
        if (currentMood != "idle") {
            updateMoodBodyMotion(currentMood)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        coilDisposable?.dispose()
        coilDisposable = null
        (customImageView.drawable as? Animatable)?.stop()
        stopStaticBreathAnimation()
        tapBounceAnimator?.cancel()
        tapBounceAnimator = null
        touchScaleAnimator?.cancel()
        touchScaleAnimator = null
        touchWobbleAnimator?.cancel()
        touchWobbleAnimator = null
        touchResetRotAnimator?.cancel()
        touchResetRotAnimator = null
        moodLoopAnimator?.cancel()
        moodLoopAnimator = null
        shockShakeAnimator?.cancel()
        shockShakeAnimator = null
        moodResetAnimator?.cancel()
        moodResetAnimator = null
    }

    // ---------------------- Touch Wobble Channel ----------------------

    private fun animateTouchScale(target: Float, durationMs: Long, overshoot: Boolean) {
        touchScaleAnimator?.cancel()
        touchScaleAnimator = ValueAnimator.ofFloat(touchScale, target).apply {
            duration = durationMs
            interpolator = if (overshoot) OvershootInterpolator(1.9f) else DecelerateInterpolator()
            addUpdateListener {
                touchScale = it.animatedValue as Float
                applyBodyTransforms()
            }
            start()
        }
    }

    private fun startTouchWobble(amplitudeDeg: Float, periodMs: Long) {
        touchWobbleAnimator?.cancel()
        touchResetRotAnimator?.cancel()
        touchWobbleAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = periodMs
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val phase = it.animatedValue as Float
                touchWobbleDeg = sin(phase) * amplitudeDeg
                applyBodyTransforms()
            }
            start()
        }
    }

    private fun stopTouchWobbleAndSpringBack() {
        touchWobbleAnimator?.cancel()
        touchWobbleAnimator = null
        touchResetRotAnimator?.cancel()
        val startDeg = touchWobbleDeg
        if (abs(startDeg) < 0.05f) {
            touchWobbleDeg = 0f
            applyBodyTransforms()
            return
        }
        touchResetRotAnimator = ValueAnimator.ofFloat(startDeg, 0f).apply {
            duration = 260L
            interpolator = OvershootInterpolator(2.2f)
            addUpdateListener {
                touchWobbleDeg = it.animatedValue as Float
                applyBodyTransforms()
            }
            start()
        }
    }

    // ---------------------- Mood Body Motion Channel ----------------------

    private fun updateMoodBodyMotion(mood: String) {
        moodLoopAnimator?.cancel()
        moodLoopAnimator = null
        shockShakeAnimator?.cancel()
        shockShakeAnimator = null
        moodResetAnimator?.cancel()
        moodResetAnimator = null

        val bodyDim = maxOf(1, minOf(avatarBodyContainer.width, avatarBodyContainer.height)).toFloat()
            .takeIf { it > 1f } ?: (resources.displayMetrics.density * 80f)

        when (mood) {
            "happy" -> {
                moodShakeX = 0f
                moodTiltDeg = 0f
                moodLoopAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
                    duration = 520L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val p = it.animatedValue as Float
                        moodBounceY = -abs(sin(p)) * (bodyDim * 0.058f)
                        applyBodyTransforms()
                    }
                    start()
                }
            }

            "tease" -> {
                moodShakeX = 0f
                moodBounceY = 0f
                moodLoopAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
                    duration = 760L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val p = it.animatedValue as Float
                        moodTiltDeg = sin(p) * 4.8f
                        moodBounceY = -abs(sin(p)) * (bodyDim * 0.022f)
                        applyBodyTransforms()
                    }
                    start()
                }
            }

            "shock" -> {
                moodBounceY = 0f
                moodTiltDeg = 0f
                // One-shot punchy damped tremor (~380ms), while `！` stays on PetEffectOverlay until idle
                val maxAmp = bodyDim * 0.052f
                shockShakeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 380L
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val t = it.animatedValue as Float
                        val damp = (1f - t).coerceAtLeast(0f)
                        moodShakeX = sin(t * 6.0 * PI).toFloat() * maxAmp * damp
                        applyBodyTransforms()
                    }
                    start()
                }
            }

            "talk" -> {
                moodShakeX = 0f
                moodTiltDeg = 0f
                moodLoopAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
                    duration = 460L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        val p = it.animatedValue as Float
                        moodBounceY = -abs(sin(p)) * (bodyDim * 0.032f)
                        applyBodyTransforms()
                    }
                    start()
                }
            }

            else -> {
                // Smoothly settle back to neutral when idle or thinking
                val startY = moodBounceY
                val startTilt = moodTiltDeg
                val startX = moodShakeX
                if (abs(startY) < 0.1f && abs(startTilt) < 0.1f && abs(startX) < 0.1f) {
                    moodBounceY = 0f
                    moodTiltDeg = 0f
                    moodShakeX = 0f
                    applyBodyTransforms()
                } else {
                    moodResetAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                        duration = 180L
                        interpolator = DecelerateInterpolator()
                        addUpdateListener {
                            val k = it.animatedValue as Float
                            moodBounceY = startY * k
                            moodTiltDeg = startTilt * k
                            moodShakeX = startX * k
                            applyBodyTransforms()
                        }
                        start()
                    }
                }
            }
        }
    }

    private fun applyBodyTransforms() {
        val combinedScale = touchScale * tapBounceScale
        avatarBodyContainer.scaleX = combinedScale
        avatarBodyContainer.scaleY = combinedScale
        avatarBodyContainer.rotation = touchWobbleDeg + moodTiltDeg
        avatarBodyContainer.translationX = moodShakeX
        avatarBodyContainer.translationY = moodBounceY
    }

    // ---------------------- Static PNG Idle Breathing ----------------------

    private fun startStaticBreathAnimation() {
        if (staticBreathAnimator?.isRunning == true) return
        staticBreathAnimator?.cancel()
        staticBreathAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                staticBreathPhase = it.animatedValue as Float
                val maxFloatPx = (minOf(avatarBodyContainer.width, avatarBodyContainer.height) * 0.036f)
                    .coerceAtLeast(2.5f)
                customImageView.translationY = sin(staticBreathPhase) * maxFloatPx
            }
            start()
        }
    }

    private fun stopStaticBreathAnimation() {
        staticBreathAnimator?.cancel()
        staticBreathAnimator = null
        staticBreathPhase = 0f
        customImageView.translationY = 0f
    }
}

/**
 * 内置代码自绘 Q 版靛蓝动态小人（所有笔画与五官尺寸严格按视图宽高自适应，支持 50%~200% 无损缩放）。
 */
internal class DefaultPetCanvasView(context: Context) : View(context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var breathPhase = 0f
    private var blinkProgress = 0f // 0 = open, 1 = closed
    private var talkPhase = 0f
    private var isSpeakingState = false
    private var isThinkingState = false
    private var isDarkMode = false

    private var breathAnimator: ValueAnimator? = null
    private var blinkAnimator: ValueAnimator? = null
    private var talkAnimator: ValueAnimator? = null

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bodyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val earInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A5B4FC")
    }
    private val visorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#312E81")
    }
    private val eyeHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
    }
    private val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 244, 114, 182)
    }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4F46E5")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val mouthFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4F46E5")
        style = Paint.Style.FILL
    }
    private val antennaStemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6366F1")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val bodyRect = RectF()
    private val visorRect = RectF()
    private val leftEarPath = Path()
    private val rightEarPath = Path()
    private val leftEarInnerPath = Path()
    private val rightEarInnerPath = Path()
    private val mouthPath = Path()
    private val shadowRect = RectF()

    private val blinkScheduler = object : Runnable {
        override fun run() {
            triggerBlink()
            val nextDelay = Random.nextLong(2600L, 4800L)
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun setDarkTheme(dark: Boolean) {
        if (isDarkMode != dark) {
            isDarkMode = dark
            invalidate()
        }
    }

    fun setSpeaking(speaking: Boolean) {
        if (isSpeakingState == speaking) return
        isSpeakingState = speaking
        if (speaking) {
            isThinkingState = false
            startTalkAnimation()
        } else {
            stopTalkAnimation()
        }
        invalidate()
    }

    fun setMood(mood: String) {
        when (mood.lowercase()) {
            "think" -> {
                isThinkingState = true
                setSpeaking(false)
                invalidate()
            }
            "talk", "happy", "tease", "shock" -> {
                isThinkingState = false
                setSpeaking(true)
            }
            else -> {
                isThinkingState = false
                setSpeaking(false)
                invalidate()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startBreathAnimation()
        mainHandler.removeCallbacks(blinkScheduler)
        mainHandler.postDelayed(blinkScheduler, 1800L)
        if (isSpeakingState) {
            startTalkAnimation()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        mainHandler.removeCallbacks(blinkScheduler)
        breathAnimator?.cancel()
        blinkAnimator?.cancel()
        talkAnimator?.cancel()
        breathAnimator = null
        blinkAnimator = null
        talkAnimator = null
    }

    private fun startBreathAnimation() {
        breathAnimator?.cancel()
        breathAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                breathPhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun triggerBlink() {
        blinkAnimator?.cancel()
        blinkAnimator = ValueAnimator.ofFloat(0f, 1f, 0f).apply {
            duration = 160L
            addUpdateListener {
                blinkProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startTalkAnimation() {
        talkAnimator?.cancel()
        talkAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
            duration = 380L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                talkPhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopTalkAnimation() {
        talkAnimator?.cancel()
        talkAnimator = null
        talkPhase = 0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Scale unit proportional to view size (baseline 78dp)
        val minDim = minOf(w, h)
        val u = minDim / 78f

        bodyStrokePaint.strokeWidth = 2.0f * u
        mouthPaint.strokeWidth = 2.4f * u
        antennaStemPaint.strokeWidth = 2.6f * u

        val cx = w * 0.5f
        val floatOffset = sin(breathPhase) * 3.1f * u
        val bodyRadius = minDim * 0.30f
        val bodyCy = h * 0.56f + floatOffset

        // Soft ground shadow
        val shadowScale = 1f - (sin(breathPhase) * 0.08f)
        val shadowW = bodyRadius * 1.15f * shadowScale
        val shadowH = 5.0f * u * shadowScale
        val shadowCy = h * 0.90f
        shadowRect.set(cx - shadowW, shadowCy - shadowH, cx + shadowW, shadowCy + shadowH)
        shadowPaint.color = if (isDarkMode) Color.argb(90, 15, 23, 42) else Color.argb(48, 79, 70, 229)
        canvas.drawOval(shadowRect, shadowPaint)

        // Top little AI antenna + glowing orb
        val antennaBaseY = bodyCy - bodyRadius * 0.92f
        val antennaTipY = bodyCy - bodyRadius * 1.36f
        canvas.drawLine(cx, antennaBaseY, cx, antennaTipY, antennaStemPaint)
        val orbColor = when {
            isThinkingState -> Color.parseColor("#F59E0B")
            isSpeakingState -> Color.parseColor("#38BDF8")
            else -> Color.parseColor("#60A5FA")
        }
        orbPaint.color = orbColor
        canvas.drawCircle(cx, antennaTipY, 4.2f * u, orbPaint)
        canvas.drawCircle(cx - 1.2f * u, antennaTipY - 1.2f * u, 1.4f * u, eyeHighlightPaint)

        // Cute cat ears
        bodyPaint.shader = LinearGradient(
            cx - bodyRadius,
            bodyCy - bodyRadius,
            cx + bodyRadius,
            bodyCy + bodyRadius,
            Color.parseColor("#4F46E5"),
            Color.parseColor("#3B82F6"),
            Shader.TileMode.CLAMP
        )

        leftEarPath.reset()
        leftEarPath.moveTo(cx - bodyRadius * 0.80f, bodyCy - bodyRadius * 0.35f)
        leftEarPath.lineTo(cx - bodyRadius * 0.62f, bodyCy - bodyRadius * 1.18f)
        leftEarPath.lineTo(cx - bodyRadius * 0.16f, bodyCy - bodyRadius * 0.78f)
        leftEarPath.close()
        canvas.drawPath(leftEarPath, bodyPaint)

        rightEarPath.reset()
        rightEarPath.moveTo(cx + bodyRadius * 0.80f, bodyCy - bodyRadius * 0.35f)
        rightEarPath.lineTo(cx + bodyRadius * 0.62f, bodyCy - bodyRadius * 1.18f)
        rightEarPath.lineTo(cx + bodyRadius * 0.16f, bodyCy - bodyRadius * 0.78f)
        rightEarPath.close()
        canvas.drawPath(rightEarPath, bodyPaint)

        leftEarInnerPath.reset()
        leftEarInnerPath.moveTo(cx - bodyRadius * 0.68f, bodyCy - bodyRadius * 0.45f)
        leftEarInnerPath.lineTo(cx - bodyRadius * 0.57f, bodyCy - bodyRadius * 0.96f)
        leftEarInnerPath.lineTo(cx - bodyRadius * 0.28f, bodyCy - bodyRadius * 0.72f)
        leftEarInnerPath.close()
        canvas.drawPath(leftEarInnerPath, earInnerPaint)

        rightEarInnerPath.reset()
        rightEarInnerPath.moveTo(cx + bodyRadius * 0.68f, bodyCy - bodyRadius * 0.45f)
        rightEarInnerPath.lineTo(cx + bodyRadius * 0.57f, bodyCy - bodyRadius * 0.96f)
        rightEarInnerPath.lineTo(cx + bodyRadius * 0.28f, bodyCy - bodyRadius * 0.72f)
        rightEarInnerPath.close()
        canvas.drawPath(rightEarInnerPath, earInnerPaint)

        // Rounded Q-body / head
        val bodyW = bodyRadius * 1.08f
        val bodyH = bodyRadius * 0.96f
        bodyRect.set(cx - bodyW, bodyCy - bodyH, cx + bodyW, bodyCy + bodyH)
        canvas.drawRoundRect(bodyRect, bodyRadius * 0.72f, bodyRadius * 0.72f, bodyPaint)

        bodyStrokePaint.color = if (isDarkMode) Color.argb(180, 199, 210, 254) else Color.argb(210, 255, 255, 255)
        canvas.drawRoundRect(bodyRect, bodyRadius * 0.72f, bodyRadius * 0.72f, bodyStrokePaint)

        // Inner light faceplate / visor
        val visorW = bodyW * 0.78f
        val visorH = bodyH * 0.66f
        val visorCy = bodyCy + bodyH * 0.08f
        visorRect.set(cx - visorW, visorCy - visorH, cx + visorW, visorCy + visorH)
        visorPaint.color = Color.parseColor("#F8FAFC")
        canvas.drawRoundRect(visorRect, bodyRadius * 0.50f, bodyRadius * 0.50f, visorPaint)

        // Rosy cheeks
        val cheekOffsetX = visorW * 0.56f
        val cheekY = visorCy + visorH * 0.16f
        canvas.drawOval(
            cx - cheekOffsetX - 4.4f * u,
            cheekY - 2.5f * u,
            cx - cheekOffsetX + 4.4f * u,
            cheekY + 2.5f * u,
            blushPaint
        )
        canvas.drawOval(
            cx + cheekOffsetX - 4.4f * u,
            cheekY - 2.5f * u,
            cx + cheekOffsetX + 4.4f * u,
            cheekY + 2.5f * u,
            blushPaint
        )

        // Eyes with blinking
        val eyeOffsetX = visorW * 0.34f
        val eyeY = visorCy - visorH * 0.08f
        val eyeRadiusX = 4.1f * u
        val eyeRadiusY = (4.6f * u * (1f - blinkProgress * 0.88f)).coerceAtLeast(1.1f * u)

        drawEye(canvas, cx - eyeOffsetX, eyeY, eyeRadiusX, eyeRadiusY, u)
        drawEye(canvas, cx + eyeOffsetX, eyeY, eyeRadiusX, eyeRadiusY, u)

        // Mouth
        val mouthY = visorCy + visorH * 0.25f
        if (isSpeakingState) {
            val openH = (2.0f + 3.3f * abs(sin(talkPhase))) * u
            canvas.drawOval(
                cx - 4.3f * u,
                mouthY - openH * 0.55f,
                cx + 4.3f * u,
                mouthY + openH * 0.75f,
                mouthFillPaint
            )
        } else {
            mouthPath.reset()
            mouthPath.moveTo(cx - 5.1f * u, mouthY - 0.5f * u)
            mouthPath.quadTo(cx, mouthY + 4.4f * u, cx + 5.1f * u, mouthY - 0.5f * u)
            canvas.drawPath(mouthPath, mouthPaint)
        }
    }

    private fun drawEye(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, u: Float) {
        canvas.drawOval(x - rx, y - ry, x + rx, y + ry, eyePaint)
        if (blinkProgress < 0.45f) {
            canvas.drawCircle(x - rx * 0.32f, y - ry * 0.34f, 1.45f * u, eyeHighlightPaint)
        }
    }
}
