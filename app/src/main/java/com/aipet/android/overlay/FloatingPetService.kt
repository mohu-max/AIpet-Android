package com.aipet.android.overlay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.aipet.android.AiPetApplication
import com.aipet.android.MainActivity
import com.aipet.android.R
import com.aipet.android.capture.ScreenCapturePermissionActivity
import com.aipet.android.data.AppSettings
import com.aipet.android.data.TtsBackend
import com.aipet.android.monitor.AppLogger
import com.aipet.android.pet.PetWatchCoordinator
import com.aipet.android.skin.PetSkinItem
import com.aipet.android.ui.i18n.AppI18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

class FloatingPetService : Service(), PetWatchCoordinator.OverlayDelegate {

    companion object {
        const val ACTION_START = "com.aipet.android.action.START_PET"
        const val ACTION_STOP = "com.aipet.android.action.STOP_PET"
        const val ACTION_TOGGLE_VISIBILITY = "com.aipet.android.action.TOGGLE_VISIBILITY"
        const val ACTION_SHOW_PET = "com.aipet.android.action.SHOW_PET"
        const val ACTION_HIDE_PET = "com.aipet.android.action.HIDE_PET"
        const val ACTION_RESET_POSITION = "com.aipet.android.action.RESET_POSITION"
        const val ACTION_SPEAK_AND_BUBBLE = "com.aipet.android.action.SPEAK_AND_BUBBLE"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"
        const val EXTRA_SPEAK_EMOTION = "extra_speak_emotion"

        // Phase 2A actions
        const val ACTION_GRANT_MEDIA_PROJECTION = "com.aipet.android.action.GRANT_MEDIA_PROJECTION"
        const val EXTRA_PROJECTION_RESULT_CODE = "extra_projection_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"
        const val ACTION_SET_AUTO_WATCH = "com.aipet.android.action.SET_AUTO_WATCH"
        const val ACTION_TOGGLE_AUTO_WATCH = "com.aipet.android.action.TOGGLE_AUTO_WATCH"
        const val EXTRA_AUTO_WATCH_ENABLED = "extra_auto_watch_enabled"
        const val ACTION_ROAST_NOW = "com.aipet.android.action.ROAST_NOW"
        const val ACTION_TEST_VISION = "com.aipet.android.action.TEST_VISION"
        const val ACTION_USER_CHAT = "com.aipet.android.action.USER_CHAT"
        const val EXTRA_CHAT_TEXT = "extra_chat_text"
        const val EXTRA_ATTACH_SCREENSHOT = "extra_attach_screenshot"

        private const val SUSPEND_REASON_CAPSULE_MENU = "capsule_menu"

        private const val NOTIFICATION_CHANNEL_ID = "aipet_floating_service_channel"
        private const val ALERT_CHANNEL_ID = "aipet_alert_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_ID = 1002
        private const val DOUBLE_TAP_TIMEOUT_MS = 230L
        private const val BUBBLE_AUTO_HIDE_DELAY_MS = 2000L
        // Window 1: Opaque avatar body render window (NO FLAG_NOT_TOUCHABLE, alpha = 1.0f).
        // Tightly wraps the ~80dp x 80dp visual body with minimal wobble/bounce margins
        // (8dp top, 6dp sides, 4dp bottom) — no permanent 21% top dead zone blocking underlying apps.
        private const val BASE_OVERLAY_W_DP = 92
        private const val BASE_OVERLAY_H_DP = 92
        // Window 2: Independent on-demand effect overlay (FLAG_NOT_TOUCHABLE; addView on demand, removeViewImmediate while idle).
        // Extends outward around the 92dp x 92dp body window to match the original 106dp x 107dp effect zone.
        private const val EFFECT_EXTRA_TOP_DP = 15
        private const val EFFECT_EXTRA_SIDE_DP = 7
        // Window 3: Compact transparent touch hitbox window (~90% of visual ~80dp body, min floor 48dp)
        // so surrounding transparent areas pass touches cleanly through to underlying apps.
        private const val BASE_TOUCH_W_DP = 72
        private const val BASE_TOUCH_H_DP = 74
        private const val MIN_TOUCH_SIZE_DP = 48
    }

    private lateinit var app: AiPetApplication
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var petView: PetAvatarView? = null
    private var petParams: WindowManager.LayoutParams? = null

    private var effectView: PetEffectOverlay? = null
    private var effectParams: WindowManager.LayoutParams? = null
    private var isEffectWindowAttached: Boolean = false

    private var touchView: PetTouchHitboxView? = null
    private var touchParams: WindowManager.LayoutParams? = null

    // 1x1 transparent pass-through keep-alive micro-anchor (attached ONLY during hidden stealth watch/busy)
    // NEVER added to getExcludeRects(), immediately removed when idle & auto-watch stopped or pet shown.
    private var keepAliveAnchorView: View? = null
    private var keepAliveAnchorParams: WindowManager.LayoutParams? = null

    private var currentMood: String = "idle"
    private var hiddenTtsErrorBanner: String? = null
    private val pendingAttachLayoutListeners = java.util.WeakHashMap<View, View.OnAttachStateChangeListener>()

    private var menuView: View? = null
    private var menuParams: WindowManager.LayoutParams? = null

    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var tipView: TextView? = null
    private var tipParams: WindowManager.LayoutParams? = null

    private var simpleSpeakSeq = 0L

    private var isPetVisible = true
    private var isDarkTheme = false
    private var currentLanguageCode = "zh"
    private var isTtsEnabled = true
    private var isOpenAiTtsBackend = false
    private var currentPetScale = 1.0f
    private var savedPosXRatio: Float? = null
    private var savedPosYRatio: Float? = null
    private var hasAppliedInitialSavedPos = false
    private var currentSkin: PetSkinItem = PetSkinItem.BUILT_IN
    private var hasMediaProjectionFgs = false
    private var screenReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    app.watchCoordinator.onScreenOff()
                }
                Intent.ACTION_USER_PRESENT -> {
                    app.watchCoordinator.onScreenUnlocked()
                }
                Intent.ACTION_SCREEN_ON -> {
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    if (km == null || !km.isKeyguardLocked) {
                        app.watchCoordinator.onScreenUnlocked()
                    }
                }
            }
        }
    }

    private var lastTapUpTime = 0L
    private var pendingSingleTapRunnable: Runnable? = null
    private var pendingBubbleHideRunnable: Runnable? = null
    private var pendingTipHideRunnable: Runnable? = null

    private val density: Float
        get() = resources.displayMetrics.density

    private fun dp(value: Int): Int = (value * density).roundToInt()

    override fun onCreate() {
        super.onCreate()
        app = application as AiPetApplication
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels()
        registerScreenStateReceiver()

        // Synchronously hydrate persisted settings BEFORE onStartCommand() can attach overlays,
        // ensuring Frame 0 uses the real saved petScale, position, skin, theme, and language.
        val initial = app.settingsRepository.getSnapshotBlocking()
        isDarkTheme = initial.isDarkTheme
        currentLanguageCode = initial.language
        AppI18n.updateLanguage(initial.language)
        isTtsEnabled = initial.voice.ttsEnabled
        isOpenAiTtsBackend = initial.voice.backend == TtsBackend.OPENAI
        savedPosXRatio = initial.petPosXRatio
        savedPosYRatio = initial.petPosYRatio
        hasAppliedInitialSavedPos = true
        currentSkin = app.skinManager.resolveSkinById(initial.activeSkinId)
        currentPetScale = initial.petScale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)

        app.watchCoordinator.attachDelegate(this)

        serviceScope.launch {
            app.settingsRepository.settingsFlow.collect { settings ->
                val themeChanged = isDarkTheme != settings.isDarkTheme
                val languageChanged = currentLanguageCode != settings.language
                isDarkTheme = settings.isDarkTheme
                currentLanguageCode = settings.language
                AppI18n.updateLanguage(settings.language)
                isTtsEnabled = settings.voice.ttsEnabled
                isOpenAiTtsBackend = settings.voice.backend == TtsBackend.OPENAI
                savedPosXRatio = settings.petPosXRatio
                savedPosYRatio = settings.petPosYRatio
                petView?.setDarkTheme(isDarkTheme)
                effectView?.setDarkTheme(isDarkTheme)

                // Restore persisted position if overlay attached before saved position was available
                if (!hasAppliedInitialSavedPos) {
                    hasAppliedInitialSavedPos = true
                    val pView = petView
                    val pParams = petParams
                    val rx = savedPosXRatio
                    val ry = savedPosYRatio
                    if (pView != null && pParams != null && rx != null && ry != null) {
                        val full = getFullScreenBounds()
                        pParams.x = (rx * full.width() - pParams.width * 0.5f).roundToInt()
                        pParams.y = (ry * full.height() - pParams.height * 0.5f).roundToInt()
                        clampPetPosition(updateWindow = true)
                    }
                }
                if (themeChanged && menuView != null) {
                    hideQuickMenu()
                }
                if (themeChanged) {
                    bubbleView?.let { applyBubbleStyle(it) }
                }
                if (languageChanged) {
                    updateNotification()
                    if (menuView != null) {
                        showQuickMenu()
                    }
                }

                // Hot-swap custom skin
                val resolvedSkin = app.skinManager.resolveSkinById(settings.activeSkinId)
                currentSkin = resolvedSkin
                petView?.setSkin(resolvedSkin)

                // Live smooth pet resize (50% ~ 400%)
                val clampedScale = settings.petScale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
                val scaleChanged = kotlin.math.abs(clampedScale - currentPetScale) > 0.001f
                currentPetScale = clampedScale
                val pParams = petParams
                if (pParams != null) {
                    val (expectedW, expectedH) = computeOverlaySizePx(clampedScale)
                    if (scaleChanged || pParams.width != expectedW || pParams.height != expectedH) {
                        applyPetScaleToOverlay(clampedScale)
                    }
                }
            }
        }
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenReceiverRegistered = true
        }
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching {
            unregisterReceiver(screenStateReceiver)
        }
        screenReceiverRegistered = false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopPetService()
                return START_NOT_STICKY
            }

            ACTION_GRANT_MEDIA_PROJECTION -> {
                handleGrantMediaProjection(intent)
            }

            ACTION_SET_AUTO_WATCH -> {
                val enable = intent.getBooleanExtra(EXTRA_AUTO_WATCH_ENABLED, false)
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = true)) {
                    app.watchCoordinator.setAutoWatch(enable)
                }
            }

            ACTION_TOGGLE_AUTO_WATCH -> {
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = false)) {
                    val currentlyEnabled = app.watchCoordinator.isAutoWatchEnabled()
                    if (currentlyEnabled) {
                        app.watchCoordinator.setAutoWatch(false)
                    } else if (app.screenCaptureEngine.isActive()) {
                        if (!isPetVisible && !isTtsEnabled) {
                            showPetFromNotification()
                        }
                        app.watchCoordinator.setAutoWatch(true)
                    } else {
                        startActivity(
                            ScreenCapturePermissionActivity.createIntent(
                                context = this,
                                pendingAction = ScreenCapturePermissionActivity.PENDING_ENABLE_AUTO_WATCH
                            )
                        )
                    }
                }
            }

            ACTION_ROAST_NOW -> {
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = true)) {
                    app.watchCoordinator.triggerManualRoast()
                }
            }

            ACTION_TEST_VISION -> {
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = false)) {
                    app.watchCoordinator.runTestVision()
                }
            }

            ACTION_USER_CHAT -> {
                val text = intent.getStringExtra(EXTRA_CHAT_TEXT).orEmpty()
                val attach = intent.getBooleanExtra(EXTRA_ATTACH_SCREENSHOT, false)
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = true)) {
                    app.watchCoordinator.submitUserChat(text, attach)
                }
            }

            ACTION_TOGGLE_VISIBILITY -> {
                if (petView == null) {
                    if (!ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = true)) {
                        return START_NOT_STICKY
                    }
                }
                if (isPetVisible) hidePetToNotification() else showPetFromNotification()
            }

            ACTION_HIDE_PET -> {
                hidePetToNotification()
            }

            ACTION_SHOW_PET -> {
                if (ensureForegroundRunning(withMediaProjection = hasMediaProjectionFgs, attachOverlayIfPermitted = true)) {
                    showPetFromNotification()
                }
            }

            ACTION_RESET_POSITION -> {
                resetPetToDefaultPosition()
            }

            ACTION_SPEAK_AND_BUBBLE -> {
                val text = intent.getStringExtra(EXTRA_SPEAK_TEXT).orEmpty()
                val emotion = intent.getStringExtra(EXTRA_SPEAK_EMOTION).orEmpty()
                val draftOverride = app.ttsManager.consumePendingTestDraft()
                if (text.isNotBlank()) {
                    if (petView != null && isPetVisible) {
                        triggerSimpleBubbleAndSpeak(text, emotion, draftOverride)
                    } else {
                        app.ttsManager.speak(
                            text = text,
                            emotion = emotion,
                            voiceConfigOverride = draftOverride,
                            onError = { err ->
                                app.petRuntimeState.postNotice(AppI18n.current.noticeTtsTestErrorFmt(err.take(70)))
                            }
                        )
                    }
                }
            }

            else -> {
                // ACTION_START or system restart: ALWAYS start with SPECIAL_USE only
                if (!Settings.canDrawOverlays(this)) {
                    app.petRuntimeState.setServiceRunning(false)
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (ensureForegroundRunning(withMediaProjection = false, attachOverlayIfPermitted = true)) {
                    showPetFromNotification()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = petView
        val params = petParams
        if (view != null && params != null) {
            val rx = savedPosXRatio
            val ry = savedPosYRatio
            if (rx != null && ry != null) {
                val full = getFullScreenBounds()
                params.x = (rx * full.width() - params.width * 0.5f).roundToInt()
                params.y = (ry * full.height() - params.height * 0.5f).roundToInt()
            }
            clampPetPosition(updateWindow = true)
        }
        app.screenCaptureEngine.onDisplayConfigurationChanged()
        if (bubbleView != null) {
            repositionBubble()
        }
        if (menuView != null) {
            hideQuickMenu()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterScreenStateReceiver()
        cancelPendingCallbacks()
        app.watchCoordinator.detachDelegate()
        app.screenCaptureEngine.stopProjection()
        app.ttsManager.stopSpeaking()
        removeAllOverlays()
        hasMediaProjectionFgs = false
        app.petRuntimeState.setServiceRunning(false)
        serviceScope.cancel()
    }

    // ---------------------- MediaProjection Compliant Upgrade ----------------------

    private fun handleGrantMediaProjection(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_PROJECTION_RESULT_CODE, Activity.RESULT_CANCELED)
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }
        val pendingAction = intent.getStringExtra(ScreenCapturePermissionActivity.EXTRA_PENDING_ACTION)
            ?: ScreenCapturePermissionActivity.PENDING_ENABLE_AUTO_WATCH
        val pendingChatText = intent.getStringExtra(ScreenCapturePermissionActivity.EXTRA_CHAT_TEXT).orEmpty()

        if (resultCode != Activity.RESULT_OK || data == null) {
            app.petRuntimeState.postNotice(AppI18n.current.noticeProjectionDenied)
            return
        }

        // Step 1 (CRITICAL Android 14/15 rule):
        // Upgrade foreground service to SPECIAL_USE | MEDIA_PROJECTION BEFORE calling getMediaProjection()
        val attachOverlay = pendingAction != ScreenCapturePermissionActivity.PENDING_TEST_VISION ||
            petView != null
        val fgsOk = ensureForegroundRunning(
            withMediaProjection = true,
            attachOverlayIfPermitted = attachOverlay
        )
        if (!fgsOk) {
            app.petRuntimeState.postNotice(AppI18n.current.noticeFgsUpgradeFailed)
            return
        }

        // Step 2: Obtain MediaProjection & register Callback BEFORE createVirtualDisplay()
        try {
            val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpManager.getMediaProjection(resultCode, data)
            if (projection == null) {
                app.petRuntimeState.postNotice(AppI18n.current.noticeProjectionHandleFailed)
                return
            }

            app.screenCaptureEngine.startProjection(projection) {
                mainHandler.post {
                    onMediaProjectionStoppedBySystem()
                }
            }
            hasMediaProjectionFgs = true
            app.petRuntimeState.setScreenCapturePermission(true)
            updateNotification()
        } catch (e: Exception) {
            hasMediaProjectionFgs = false
            app.petRuntimeState.setScreenCapturePermission(false)
            app.petRuntimeState.postNotice(AppI18n.current.noticeCaptureStartFailedFmt(e.localizedMessage ?: "Unknown"))
            return
        }

        // Step 3: Dispatch the action that triggered permission request
        when (pendingAction) {
            ScreenCapturePermissionActivity.PENDING_ENABLE_AUTO_WATCH -> {
                app.watchCoordinator.setAutoWatch(true)
            }
            ScreenCapturePermissionActivity.PENDING_ROAST_NOW -> {
                app.watchCoordinator.triggerManualRoast()
            }
            ScreenCapturePermissionActivity.PENDING_TEST_VISION -> {
                app.watchCoordinator.runTestVision()
            }
            ScreenCapturePermissionActivity.PENDING_CHAT_WITH_SCREEN -> {
                if (pendingChatText.isNotBlank()) {
                    app.watchCoordinator.submitUserChat(pendingChatText, attachScreenshot = true)
                }
            }
        }
    }

    private fun onMediaProjectionStoppedBySystem() {
        hasMediaProjectionFgs = false
        app.watchCoordinator.onScreenProjectionStopped()
        if (petView != null) {
            // Downgrade foreground service back to SPECIAL_USE while keeping pet alive
            ensureForegroundRunning(withMediaProjection = false, attachOverlayIfPermitted = false)
            updateNotification()
        } else {
            // Service was only started temporarily for vision test without overlay
            stopPetService()
        }
    }

    private fun ensureForegroundRunning(
        withMediaProjection: Boolean,
        attachOverlayIfPermitted: Boolean
    ): Boolean {
        val notification = buildNotification(isVisible = isPetVisible)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (withMediaProjection) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (withMediaProjection) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                }
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            if (!withMediaProjection) {
                app.petRuntimeState.setServiceRunning(false)
                stopSelf()
            }
            return false
        }

        if (attachOverlayIfPermitted && Settings.canDrawOverlays(this) && petView == null) {
            createAndAttachPetView()
        }

        app.petRuntimeState.setServiceRunning(
            running = true,
            visible = petView != null && isPetVisible
        )
        return true
    }

    private fun stopPetService() {
        AppLogger.i("正在关闭悬浮桌宠前台服务")
        cancelPendingCallbacks()
        hiddenTtsErrorBanner = null
        app.watchCoordinator.stopAllAndReset(keepMemory = true)
        app.screenCaptureEngine.stopProjection()
        app.ttsManager.stopSpeaking()
        removeAllOverlays()
        hasMediaProjectionFgs = false
        app.petRuntimeState.setServiceRunning(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun hidePetToNotification() {
        isPetVisible = false
        hideQuickMenu()
        hideBubbleImmediate()
        hideTipImmediate()
        petView?.visibility = View.GONE
        effectView?.resetToIdleImmediate()
        detachEffectWindow()
        touchView?.visibility = View.GONE
        app.watchCoordinator.onPetHidden()
        app.petRuntimeState.setPetVisible(false)
        syncKeepAliveAnchor()
        updateNotification()
    }

    private fun showPetFromNotification() {
        if (!Settings.canDrawOverlays(this)) return
        if (petView == null || touchView == null) {
            createAndAttachPetView()
        }
        isPetVisible = true
        hiddenTtsErrorBanner = null
        detachKeepAliveAnchor()
        petView?.visibility = View.VISIBLE
        touchView?.visibility = View.VISIBLE
        clampPetPosition(updateWindow = true)
        if (currentMood != "idle") {
            attachOrUpdateEffectWindow()
            effectView?.setMood(currentMood)
        } else {
            detachEffectWindow()
        }
        app.petRuntimeState.setPetVisible(true)
        app.watchCoordinator.onPetShown()
        syncKeepAliveAnchor()
        updateNotification()
    }

    /**
     * 隐藏看屏保活 1×1 px 透明穿透微锚点：
     * - 仅在 `!isPetVisible && (autoWatchEnabled || isBusy)` 期间挂载，维持系统 `hasOverlayUi = true` 防冻结；
     * - alpha = 0.01f、完全穿透不可点击、绝不加入 getExcludeRects()；
     * - 一旦小人恢复显示或停止看屏且待机，立即 removeViewImmediate 卸载。
     */
    private fun syncKeepAliveAnchor() {
        val shouldKeepAlive = !isPetVisible &&
            Settings.canDrawOverlays(this) &&
            (app.watchCoordinator.isAutoWatchEnabled() || app.watchCoordinator.isBusy())
        if (shouldKeepAlive) {
            attachKeepAliveAnchor()
        } else {
            detachKeepAliveAnchor()
        }
    }

    private fun attachKeepAliveAnchor() {
        if (keepAliveAnchorView != null) return
        if (!Settings.canDrawOverlays(this)) return
        val anchor = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = false
            isFocusable = false
        }
        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            alpha = 0.01f
        }
        try {
            windowManager.addView(anchor, params)
            keepAliveAnchorView = anchor
            keepAliveAnchorParams = params
            AppLogger.i("已挂载隐身看屏 1×1 透明穿透保活微锚点（防止后台切出后进程被冻结）")
        } catch (e: Exception) {
            AppLogger.w("挂载保活微锚点失败：${e.localizedMessage ?: e.javaClass.simpleName}")
            keepAliveAnchorView = null
            keepAliveAnchorParams = null
        }
    }

    private fun detachKeepAliveAnchor() {
        val anchor = keepAliveAnchorView ?: return
        keepAliveAnchorView = null
        keepAliveAnchorParams = null
        safeRemoveView(anchor)
        AppLogger.i("已卸载隐身看屏保活微锚点")
    }

    // ---------------------- OverlayDelegate Callbacks ----------------------

    override fun getExcludeRects(): List<Rect> {
        val rects = mutableListOf<Rect>()
        val pView = petView
        val pParams = petParams
        if (pView != null && pParams != null && pView.visibility == View.VISIBLE) {
            val w = maxOf(pView.width, pParams.width)
            val h = maxOf(pView.height, pParams.height)
            rects.add(Rect(pParams.x, pParams.y, pParams.x + w, pParams.y + h))
        }
        val eView = effectView
        val eParams = effectParams
        if (isEffectWindowAttached && eView != null && eParams != null &&
            eView.isAttachedToWindow && eView.visibility == View.VISIBLE
        ) {
            val w = maxOf(eView.width, eParams.width)
            val h = maxOf(eView.height, eParams.height)
            if (w > 0 && h > 0) {
                rects.add(Rect(eParams.x, eParams.y, eParams.x + w, eParams.y + h))
            }
        }
        val bView = bubbleView
        val bParams = bubbleParams
        if (bView != null && bParams != null && bView.visibility == View.VISIBLE) {
            val w = if (bView.width > 0) bView.width else bView.measuredWidth
            val h = if (bView.height > 0) bView.height else bView.measuredHeight
            if (w > 0 && h > 0) {
                rects.add(Rect(bParams.x, bParams.y, bParams.x + w, bParams.y + h))
            }
        }
        val mView = menuView
        val mParams = menuParams
        if (mView != null && mParams != null && mView.visibility == View.VISIBLE) {
            val w = if (mView.width > 0) mView.width else mView.measuredWidth
            val h = if (mView.height > 0) mView.height else mView.measuredHeight
            if (w > 0 && h > 0) {
                rects.add(Rect(mParams.x, mParams.y, mParams.x + w, mParams.y + h))
            }
        }
        return rects
    }

    override fun isPetVisible(): Boolean = petView != null && isPetVisible

    override fun onPetMoodChanged(mood: String) {
        applyPetMood(mood)
    }

    private fun applyPetMood(mood: String) {
        val normalized = when (mood.lowercase()) {
            "think", "talk", "happy", "tease", "shock" -> mood.lowercase()
            else -> "idle"
        }
        currentMood = normalized
        petView?.setMood(normalized)

        if (normalized != "idle") {
            if (isPetVisible && petView != null && petParams != null) {
                attachOrUpdateEffectWindow()
                effectView?.setMood(normalized)
            }
        } else {
            val eView = effectView
            if (isEffectWindowAttached && eView != null && eView.isAttachedToWindow) {
                eView.setMood("idle")
            } else {
                eView?.resetToIdleImmediate()
                detachEffectWindow()
            }
        }
    }

    override fun showBubbleText(text: String) {
        showBubble(text)
    }

    override fun showTransientTip(text: String, durationMs: Long) {
        showTipOverlay(text, durationMs)
    }

    override fun scheduleBubbleAutoHide() {
        scheduleBubbleAutoHideInternal()
    }

    override fun fadeOutBubbleNow() {
        fadeOutBubbleImmediateInternal()
    }

    override fun onWatchStateUpdated() {
        syncKeepAliveAnchor()
        updateNotification()
    }

    override fun onHiddenTtsError(shortMessage: String) {
        val clean = shortMessage.trim().take(60)
        if (clean.isEmpty()) return
        hiddenTtsErrorBanner = clean
        updateNotification()
    }

    override fun clearHiddenTtsError() {
        if (hiddenTtsErrorBanner != null) {
            hiddenTtsErrorBanner = null
            updateNotification()
        }
    }

    override fun showCircuitBreakerAlert(message: String) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            201,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alert = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pet_notification)
            .setContentTitle(AppI18n.current.notifCircuitBreakerTitle)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .build()
        runCatching {
            notificationManager.notify(ALERT_NOTIFICATION_ID, alert)
        }
    }

    // ---------------------- Notifications ----------------------

    private fun ensureNotificationChannels() {
        val serviceChannel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        val alertChannel = NotificationChannel(
            ALERT_CHANNEL_ID,
            "AIpet 状态与熔断提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "当自动看屏连续报错触发防风控熔断时提醒用户"
        }
        notificationManager.createNotificationChannel(serviceChannel)
        notificationManager.createNotificationChannel(alertChannel)
    }

    private fun updateNotification() {
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(isVisible = isPetVisible))
        }
    }

    private fun buildNotification(isVisible: Boolean): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openAppPending = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = Intent(this, FloatingPetService::class.java).apply {
            action = ACTION_TOGGLE_VISIBILITY
        }
        val togglePending = PendingIntent.getService(
            this,
            101,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleWatchIntent = Intent(this, FloatingPetService::class.java).apply {
            action = ACTION_TOGGLE_AUTO_WATCH
        }
        val toggleWatchPending = PendingIntent.getService(
            this,
            103,
            toggleWatchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingPetService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val s = AppI18n.current
        val runtime = app.petRuntimeState.state.value
        val toggleLabel = if (isVisible) s.notifActionHide else s.notifActionShow
        val watchActionLabel = if (runtime.autoWatchEnabled) {
            s.notifActionPauseWatch
        } else {
            s.notifActionResumeWatch
        }
        val hiddenErr = hiddenTtsErrorBanner
        val statusText = when {
            !isVisible && runtime.circuitBreakerTripped -> "⚠️ ${runtime.watchStatusDetail}"
            !isVisible && runtime.autoWatchEnabled && !hiddenErr.isNullOrBlank() ->
                s.notifHiddenWatchingWithErrorFmt(hiddenErr)
            !isVisible && runtime.autoWatchEnabled -> s.notifHiddenWatchingText
            !isVisible && !hiddenErr.isNullOrBlank() -> s.notifHiddenTtsErrorFmt(hiddenErr)
            !isVisible -> s.notifHiddenText
            runtime.circuitBreakerTripped -> "⚠️ ${runtime.watchStatusDetail}"
            runtime.autoWatchEnabled -> "👀 ${runtime.watchStatusDetail}"
            else -> s.notifReadyText
        }

        val builder = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pet_notification)
            .setContentTitle(s.notifTitle)
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending)
            .addAction(0, toggleLabel, togglePending)
            .addAction(0, watchActionLabel, toggleWatchPending)
            .addAction(0, s.notifActionStop, stopPending)

        if (!hiddenErr.isNullOrBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
        }
        return builder.build()
    }

    // ---------------------- Floating Pet Window & Gestures ----------------------

    private fun effectiveOverlayScale(): Float {
        val baseW = dp(BASE_OVERLAY_W_DP).coerceAtLeast(1)
        val curW = petParams?.width ?: 0
        return if (curW > 0) {
            (curW.toFloat() / baseW.toFloat()).coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        } else {
            currentPetScale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        }
    }

    private fun computeOverlaySizePx(scale: Float): Pair<Int, Int> {
        val clamped = scale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        val rawW = (dp(BASE_OVERLAY_W_DP) * clamped).roundToInt()
        val rawH = (dp(BASE_OVERLAY_H_DP) * clamped).roundToInt()
        val full = getFullScreenBounds()
        // Allow up to 400% scaling (width may approach/slightly exceed narrow phone screen width),
        // while still capping against pathological extreme dimensions to avoid WindowManager OOM.
        val maxAllowedW = (full.width() * 1.15f).roundToInt().coerceAtLeast(dp(56))
        val maxAllowedH = (full.height() * 0.90f).roundToInt().coerceAtLeast(dp(56))
        val outW = rawW.coerceIn(dp(52), maxAllowedW)
        val outH = rawH.coerceIn(dp(54), maxAllowedH)
        return Pair(outW, outH)
    }

    /**
     * 计算独立透明触控热区窗尺寸：
     * - 基线 72dp × 74dp × scale（约为可视身体 80dp 的 ~90%），外围透明边距 100% 穿透给底层 App；
     * - 缩放小时保底不低于 48dp，且不超过当前可视主体宽高，确保拖拽、单击、双击始终顺手。
     */
    private fun computeTouchSizePx(scale: Float, overlayW: Int, overlayH: Int): Pair<Int, Int> {
        val clamped = scale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        val sideInset = (overlayW * PetAvatarView.SIDE_BODY_MARGIN_RATIO).roundToInt()
        val topInset = (overlayH * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt()
        val bottomInset = (overlayH * PetAvatarView.BOTTOM_BODY_MARGIN_RATIO).roundToInt()
        val minFloor = dp(MIN_TOUCH_SIZE_DP)
        val bodyW = (overlayW - sideInset * 2).coerceAtLeast(minFloor)
        val bodyH = (overlayH - topInset - bottomInset).coerceAtLeast(minFloor)

        val maxTouchW = bodyW.coerceAtMost(overlayW).coerceAtLeast(minFloor)
        val maxTouchH = bodyH.coerceAtMost(overlayH).coerceAtLeast(minFloor)
        val rawW = (dp(BASE_TOUCH_W_DP) * clamped).roundToInt()
        val rawH = (dp(BASE_TOUCH_H_DP) * clamped).roundToInt()
        val outW = rawW.coerceIn(minFloor, maxTouchW)
        val outH = rawH.coerceIn(minFloor, maxTouchH)
        return Pair(outW, outH)
    }

    /**
     * 按需挂载或更新独立透明特效窗（••• / 星星 / 音符 / 感叹号 / 声波）：
     * 每次挂载前严格依据最新 petParams 与 currentPetScale 计算 effectParams，
     * 再调用 addView / updateViewLayout，彻底杜绝 SurfaceFlinger 旧坐标首帧闪现。
     */
    private fun attachOrUpdateEffectWindow() {
        if (!isPetVisible || petView == null || petParams == null) return
        if (!Settings.canDrawOverlays(this)) return

        val eView = effectView ?: PetEffectOverlay(this).apply {
            setDarkTheme(isDarkTheme)
            onIdleReached = {
                if (effectView === this && currentMood == "idle") {
                    detachEffectWindow()
                }
            }
        }.also { effectView = it }

        val eParams = effectParams ?: WindowManager.LayoutParams(
            0,
            0,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
        }.also { effectParams = it }

        syncEffectWindowToPet(updateWindow = false)
        eView.visibility = View.VISIBLE

        if (isEffectWindowAttached && eView.isAttachedToWindow) {
            safeUpdateViewLayout(eView, eParams)
        } else {
            isEffectWindowAttached = false
            try {
                windowManager.addView(eView, eParams)
                isEffectWindowAttached = true
            } catch (_: Exception) {
                isEffectWindowAttached = false
            }
        }
    }

    /**
     * 安全卸载独立特效窗：待机（idle）或隐藏小人时释放 WindowManager 窗口，零残留死区。
     */
    private fun detachEffectWindow() {
        val eView = effectView
        if (eView == null) {
            isEffectWindowAttached = false
            return
        }
        if (!isEffectWindowAttached && !eView.isAttachedToWindow) return
        runCatching {
            if (eView.isAttachedToWindow) {
                windowManager.removeViewImmediate(eView)
            }
        }
        isEffectWindowAttached = false
    }

    /**
     * 将独立透明特效窗（••• / 星星 / 音符 / 感叹号 / 声波）锚定到小人本体窗外围：
     * 仅在已挂载显示时调用 updateViewLayout 实时跟手/跟缩放/跟旋屏；待机卸载后不占窗口。
     */
    private fun syncEffectWindowToPet(updateWindow: Boolean) {
        val pParams = petParams ?: return
        val eView = effectView ?: return
        val eParams = effectParams ?: return

        val clamped = effectiveOverlayScale()
        val extraTop = (dp(EFFECT_EXTRA_TOP_DP) * clamped).roundToInt()
        val extraSide = (dp(EFFECT_EXTRA_SIDE_DP) * clamped).roundToInt()
        val bodyTopInset = (pParams.height * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt().coerceAtLeast(2)
        val bodySideInset = (pParams.width * PetAvatarView.SIDE_BODY_MARGIN_RATIO).roundToInt().coerceAtLeast(2)

        eParams.width = pParams.width + extraSide * 2
        eParams.height = pParams.height + extraTop
        eParams.x = pParams.x - extraSide
        eParams.y = pParams.y - extraTop

        eView.setBodyInsets(
            topInset = extraTop + bodyTopInset,
            sideInset = extraSide + bodySideInset
        )

        if (updateWindow && isEffectWindowAttached && eView.isAttachedToWindow) {
            safeUpdateViewLayout(eView, eParams)
        }
    }

    /**
     * 将透明触控热区窗实时锚定到视觉渲染窗的小人可视身体中心，杜绝两窗错位。
     */
    private fun syncTouchWindowToPet(updateWindow: Boolean) {
        val pView = petView ?: return
        val pParams = petParams ?: return
        val tView = touchView ?: return
        val tParams = touchParams ?: return

        val (tw, th) = computeTouchSizePx(currentPetScale, pParams.width, pParams.height)
        val topInset = pView.getTopEffectInsetPx().takeIf { it > 0 }
            ?: (pParams.height * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt()
        val bottomInset = pView.getBottomEffectInsetPx().takeIf { it > 0 }
            ?: (pParams.height * PetAvatarView.BOTTOM_BODY_MARGIN_RATIO).roundToInt()

        val bodyCenterX = pParams.width / 2
        val bodyCenterY = (topInset + (pParams.height - bottomInset)) / 2

        tParams.width = tw
        tParams.height = th
        tParams.x = pParams.x + bodyCenterX - tw / 2
        tParams.y = pParams.y + bodyCenterY - th / 2

        if (updateWindow) {
            safeUpdateViewLayout(tView, tParams)
        }
    }

    private fun applyPetScaleToOverlay(scale: Float) {
        val view = petView ?: return
        val params = petParams ?: return
        val (newW, newH) = computeOverlaySizePx(scale)
        if (params.width == newW && params.height == newH) return

        val oldCenterX = params.x + params.width / 2
        val oldCenterY = params.y + params.height / 2
        params.width = newW
        params.height = newH
        params.x = oldCenterX - newW / 2
        params.y = oldCenterY - newH / 2

        clampPetPosition(updateWindow = false)
        safeUpdateViewLayout(view, params)
        syncEffectWindowToPet(updateWindow = true)
        syncTouchWindowToPet(updateWindow = true)
        persistPetPosition(params)
        if (bubbleView != null) {
            repositionBubble()
        }
        if (menuView != null) {
            hideQuickMenu()
        }
    }

    private fun resetPetToDefaultPosition() {
        hasAppliedInitialSavedPos = true
        savedPosXRatio = null
        savedPosYRatio = null
        serviceScope.launch {
            app.settingsRepository.resetPetPosition()
        }
        val view = petView ?: return
        val params = petParams ?: return
        val (defX, defY) = computeDefaultPetPosition(params.width, params.height)
        params.x = defX
        params.y = defY
        clampPetPosition(updateWindow = true)
        if (bubbleView != null) {
            repositionBubble()
        }
        if (menuView != null) {
            hideQuickMenu()
        }
        AppLogger.i("已将悬浮小人复位至屏幕默认位置")
    }

    private fun computeDefaultPetPosition(overlayW: Int, overlayH: Int): Pair<Int, Int> {
        val safeBounds = getSafeScreenBounds()
        val approxSideInset = (overlayW * PetAvatarView.SIDE_BODY_MARGIN_RATIO).roundToInt()
        val defX = if (overlayW >= safeBounds.width()) {
            safeBounds.left + (safeBounds.width() - overlayW) / 2
        } else {
            (safeBounds.right - overlayW + approxSideInset / 2 - dp(6)).coerceAtLeast(safeBounds.left)
        }
        val defY = safeBounds.top + ((safeBounds.height() - overlayH) * 0.40f).roundToInt()
        return Pair(defX, defY)
    }

    private fun persistPetPosition(params: WindowManager.LayoutParams) {
        hasAppliedInitialSavedPos = true
        val full = getFullScreenBounds()
        if (full.width() <= 0 || full.height() <= 0) return
        val xRatio = (params.x + params.width * 0.5f) / full.width().toFloat()
        val yRatio = (params.y + params.height * 0.5f) / full.height().toFloat()
        savedPosXRatio = xRatio
        savedPosYRatio = yRatio
        serviceScope.launch {
            app.settingsRepository.setPetPositionRatio(xRatio, yRatio)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createAndAttachPetView() {
        // Clean up any partial state before attaching the paired windows
        touchView?.let { safeRemoveView(it) }
        touchView = null
        touchParams = null
        effectView?.resetToIdleImmediate()
        detachEffectWindow()
        effectView = null
        effectParams = null
        petView?.let { safeRemoveView(it) }
        petView = null
        petParams = null

        val (overlayW, overlayH) = computeOverlaySizePx(currentPetScale)
        val fullBounds = getFullScreenBounds()
        val rx = savedPosXRatio
        val ry = savedPosYRatio
        val (initX, initY) = if (rx != null && ry != null) {
            Pair(
                (rx * fullBounds.width() - overlayW * 0.5f).roundToInt(),
                (ry * fullBounds.height() - overlayH * 0.5f).roundToInt()
            )
        } else {
            computeDefaultPetPosition(overlayW, overlayH)
        }

        // Window 1: Opaque Avatar Body Window (alpha = 1.0f, tightly fits ~80dp body, NO FLAG_NOT_TOUCHABLE)
        val visualParams = WindowManager.LayoutParams(
            overlayW,
            overlayH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
            x = initX
            y = initY
        }

        val visualView = PetAvatarView(this).apply {
            alpha = 1.0f
            setDarkTheme(isDarkTheme)
            setSkin(currentSkin)
        }

        // Window 2: On-demand Pass-Through Effect Overlay (••• / sparkles / notes / shock / waves)
        // Attached via addView only while non-idle & visible, detached via removeViewImmediate on idle.
        val clampedScale = currentPetScale.coerceIn(AppSettings.MIN_PET_SCALE, AppSettings.MAX_PET_SCALE)
        val extraTop = (dp(EFFECT_EXTRA_TOP_DP) * clampedScale).roundToInt()
        val extraSide = (dp(EFFECT_EXTRA_SIDE_DP) * clampedScale).roundToInt()
        val fxParams = WindowManager.LayoutParams(
            overlayW + extraSide * 2,
            overlayH + extraTop,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
            x = initX - extraSide
            y = initY - extraTop
        }

        val fxView = PetEffectOverlay(this).apply {
            setDarkTheme(isDarkTheme)
            onIdleReached = {
                if (effectView === this && currentMood == "idle") {
                    detachEffectWindow()
                }
            }
        }

        // Window 3: Compact Transparent Touch Hitbox Window (~90% of visual body, min 48dp)
        val (touchW, touchH) = computeTouchSizePx(currentPetScale, overlayW, overlayH)
        val hitboxParams = WindowManager.LayoutParams(
            touchW,
            touchH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1.0f
            x = initX + (overlayW - touchW) / 2
            y = initY + (overlayH - touchH) / 2
        }

        val hitboxView = PetTouchHitboxView(this)

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startPetX = 0
        var startPetY = 0
        var touchDownRawX = 0f
        var touchDownRawY = 0f
        var isDragging = false

        hitboxView.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startPetX = visualParams.x
                    startPetY = visualParams.y
                    touchDownRawX = event.rawX
                    touchDownRawY = event.rawY
                    isDragging = false
                    triggerTouchHaptic(v)
                    visualView.setTouchInteractionState(PetAvatarView.TouchInteractionState.PRESSED)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchDownRawX
                    val dy = event.rawY - touchDownRawY
                    if (!isDragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        isDragging = true
                        cancelPendingSingleTap()
                        hideQuickMenu()
                        visualView.setTouchInteractionState(PetAvatarView.TouchInteractionState.DRAGGING)
                    }
                    if (isDragging) {
                        visualParams.x = (startPetX + dx).roundToInt()
                        visualParams.y = (startPetY + dy).roundToInt()
                        clampPetPosition(updateWindow = false)
                        safeUpdateViewLayout(visualView, visualParams)
                        syncEffectWindowToPet(updateWindow = true)
                        syncTouchWindowToPet(updateWindow = true)
                        if (bubbleView != null) {
                            repositionBubble()
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    visualView.setTouchInteractionState(PetAvatarView.TouchInteractionState.IDLE)
                    if (isDragging) {
                        clampPetPosition(updateWindow = true)
                        persistPetPosition(visualParams)
                        if (bubbleView != null) {
                            repositionBubble()
                        }
                    } else {
                        handlePetTap()
                    }
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    visualView.setTouchInteractionState(PetAvatarView.TouchInteractionState.IDLE)
                    if (isDragging) {
                        clampPetPosition(updateWindow = true)
                        persistPetPosition(visualParams)
                    }
                    isDragging = false
                    true
                }

                else -> false
            }
        }

        petView = visualView
        petParams = visualParams
        effectView = fxView
        effectParams = fxParams
        isEffectWindowAttached = false
        touchView = hitboxView
        touchParams = hitboxParams
        clampPetPosition(updateWindow = false)
        syncEffectWindowToPet(updateWindow = false)
        syncTouchWindowToPet(updateWindow = false)
        try {
            windowManager.addView(visualView, visualParams)
            windowManager.addView(hitboxView, hitboxParams)
            if (isPetVisible && currentMood != "idle") {
                attachOrUpdateEffectWindow()
                visualView.setMood(currentMood)
                fxView.setMood(currentMood)
            }
        } catch (_: Exception) {
            safeRemoveView(hitboxView)
            detachEffectWindow()
            safeRemoveView(visualView)
            petView = null
            petParams = null
            effectView = null
            effectParams = null
            touchView = null
            touchParams = null
        }
    }

    private fun triggerTouchHaptic(view: View) {
        val performed = runCatching {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }.getOrDefault(false)

        if (!performed) {
            runCatching {
                val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator?.hasVibrator() == true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                    } else {
                        vibrator.vibrate(VibrationEffect.createOneShot(15L, VibrationEffect.DEFAULT_AMPLITUDE))
                    }
                }
            }
        }
    }

    private fun handlePetTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapUpTime <= DOUBLE_TAP_TIMEOUT_MS) {
            // Double tap -> immediate screen roast!
            cancelPendingSingleTap()
            lastTapUpTime = 0L
            hideQuickMenu()
            petView?.triggerBounce()
            triggerImmediateRoastFlow()
        } else {
            lastTapUpTime = now
            cancelPendingSingleTap()
            val runnable = Runnable {
                pendingSingleTapRunnable = null
                petView?.triggerBounce()
                toggleQuickMenu()
            }
            pendingSingleTapRunnable = runnable
            mainHandler.postDelayed(runnable, DOUBLE_TAP_TIMEOUT_MS)
        }
    }

    private fun triggerImmediateRoastFlow() {
        if (app.screenCaptureEngine.isActive()) {
            app.watchCoordinator.triggerManualRoast()
        } else {
            startActivity(
                ScreenCapturePermissionActivity.createIntent(
                    context = this,
                    pendingAction = ScreenCapturePermissionActivity.PENDING_ROAST_NOW
                )
            )
        }
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTapRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSingleTapRunnable = null
    }

    private fun toggleQuickMenu() {
        if (menuView != null) {
            hideQuickMenu()
        } else {
            showQuickMenu()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showQuickMenu() {
        val pParams = petParams ?: return
        if (!isPetVisible) return
        hideQuickMenu()

        // Temporarily suspend auto-watch while capsule menu is visible
        app.watchCoordinator.setSuspendReason(SUSPEND_REASON_CAPSULE_MENU, true)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(8)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(if (isDarkTheme) Color.parseColor("#EE1E293B") else Color.parseColor("#FAFFFFFF"))
                setStroke(
                    dp(1),
                    if (isDarkTheme) Color.parseColor("#4F46E5") else Color.parseColor("#C7D2FE")
                )
            }
            elevation = dp(8).toFloat()
        }

        val s = AppI18n.current
        val isAutoWatching = app.watchCoordinator.isAutoWatchEnabled()
        val isBusyNow = app.watchCoordinator.isBusy()
        val pauseOrResumeLabel = when {
            isAutoWatching -> s.menuPauseWatch
            isBusyNow -> s.menuStopBusy
            else -> s.menuStartWatch
        }
        val voiceToggleLabel = if (isTtsEnabled) s.menuVoiceOn else s.menuBubbleOnly

        val items = listOf(
            s.menuChat to {
                hideQuickMenu()
                startActivity(QuickChatActivity.createIntent(this))
            },
            s.menuRoast to {
                hideQuickMenu()
                triggerImmediateRoastFlow()
            },
            pauseOrResumeLabel to {
                when {
                    isAutoWatching -> {
                        app.watchCoordinator.setAutoWatch(false)
                        hideQuickMenu()
                    }
                    isBusyNow -> {
                        app.watchCoordinator.cancelActiveTaskForUser("胶囊菜单手动停止任务")
                        hideQuickMenu()
                    }
                    else -> {
                        hideQuickMenu()
                        app.petRuntimeState.requestAutoWatchToggle(this, true)
                    }
                }
            },
            voiceToggleLabel to {
                val nextEnabled = !isTtsEnabled
                isTtsEnabled = nextEnabled
                if (!nextEnabled) {
                    app.ttsManager.stopSpeaking()
                }
                serviceScope.launch {
                    app.settingsRepository.setTtsEnabled(nextEnabled)
                }
                val cur = AppI18n.current
                val modeTip = if (nextEnabled) cur.modeVoiceOnNotice else cur.modeBubbleOnlyNotice
                AppLogger.tts("胶囊菜单切换：${if (nextEnabled) "已开启语音播报模式" else "已切换为仅气泡静音模式"}")
                app.petRuntimeState.postNotice(modeTip)
                hideQuickMenu()
            },
            s.menuOpenApp to {
                hideQuickMenu()
                val intent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(intent)
            },
            s.menuHideToNotif to {
                hidePetToNotification()
            }
        )

        items.forEachIndexed { idx, (label, action) ->
            val btn = TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(if (isDarkTheme) Color.parseColor("#F1F5F9") else Color.parseColor("#1E293B"))
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(if (isDarkTheme) Color.parseColor("#334155") else Color.parseColor("#EEF2FF"))
                }
                setOnClickListener { action() }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (idx > 0) topMargin = dp(6)
            }
            container.addView(btn, lp)
        }

        val maxMenuWidthDp = if (AppI18n.currentLanguage.isEnglish) 215 else 190
        container.measure(
            View.MeasureSpec.makeMeasureSpec(dp(maxMenuWidthDp), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dp(420), View.MeasureSpec.AT_MOST)
        )
        val menuW = container.measuredWidth
        val menuH = container.measuredHeight
        val safe = getSafeScreenBounds()
        val gap = dp(6)
        val sideInset = petView?.getSideEffectInsetPx()?.takeIf { it > 0 }
            ?: (pParams.width * PetAvatarView.SIDE_BODY_MARGIN_RATIO).roundToInt()
        // Clamp visible pet body edges to safe screen bounds so menu stays cleanly inside screen when pet is tucked off-edge
        val visibleBodyLeft = (pParams.x + sideInset).coerceIn(safe.left, safe.right)
        val visibleBodyRight = (pParams.x + pParams.width - sideInset).coerceIn(safe.left, safe.right)

        val petCenterX = (pParams.x + pParams.width / 2).coerceIn(safe.left, safe.right)
        val preferLeft = petCenterX > (safe.left + safe.right) / 2
        var targetX = if (preferLeft) {
            visibleBodyLeft - menuW - gap
        } else {
            visibleBodyRight + gap
        }
        if (targetX < safe.left) {
            targetX = visibleBodyRight + gap
        } else if (targetX + menuW > safe.right) {
            targetX = visibleBodyLeft - menuW - gap
        }
        targetX = targetX.coerceIn(safe.left, (safe.right - menuW).coerceAtLeast(safe.left))

        val visibleCenterY = (pParams.y + pParams.height / 2).coerceIn(safe.top, safe.bottom)
        val targetY = (visibleCenterY - menuH / 2)
            .coerceIn(safe.top, (safe.bottom - menuH).coerceAtLeast(safe.top))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = targetX
            y = targetY
        }

        container.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                hideQuickMenu()
                true
            } else {
                false
            }
        }

        container.alpha = 0f
        container.scaleX = 0.92f
        container.scaleY = 0.92f

        menuView = container
        menuParams = params
        try {
            windowManager.addView(container, params)
            container.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .start()
        } catch (_: Exception) {
            menuView = null
            menuParams = null
            app.watchCoordinator.setSuspendReason(SUSPEND_REASON_CAPSULE_MENU, false)
        }
    }

    private fun hideQuickMenu() {
        val view = menuView ?: return
        menuView = null
        menuParams = null
        safeRemoveView(view)
        app.watchCoordinator.setSuspendReason(SUSPEND_REASON_CAPSULE_MENU, false)
    }

    // ---------------------- Simple TTS Test Bubble & Shared Bubble Engine ----------------------

    private fun triggerSimpleBubbleAndSpeak(
        text: String,
        emotion: String = "",
        voiceOverride: com.aipet.android.data.VoiceSettings? = null
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        val effectiveTtsEnabled = voiceOverride?.ttsEnabled ?: isTtsEnabled
        val effectiveIsOpenAi = (voiceOverride?.backend == TtsBackend.OPENAI) ||
            (voiceOverride == null && isOpenAiTtsBackend)
        val mySpeakToken = ++simpleSpeakSeq

        cancelPendingBubbleHide()

        app.ttsManager.speak(
            text = cleanText,
            emotion = emotion,
            voiceConfigOverride = voiceOverride,
            onStart = {
                if (simpleSpeakSeq != mySpeakToken) return@speak
                app.petRuntimeState.setLastBubbleText(cleanText)
                showBubble(cleanText)
                applyPetMood("talk")
                app.petRuntimeState.setSpeaking(effectiveTtsEnabled)
            },
            onComplete = {
                if (simpleSpeakSeq != mySpeakToken) return@speak
                applyPetMood("idle")
                app.petRuntimeState.setSpeaking(false)
                if (effectiveTtsEnabled) {
                    scheduleBubbleAutoHideInternal()
                } else {
                    fadeOutBubbleImmediateInternal()
                }
            },
            onError = { err ->
                if (simpleSpeakSeq != mySpeakToken) return@speak
                applyPetMood("idle")
                app.petRuntimeState.postNotice(AppI18n.current.noticeTtsTestFallbackFmt(err.take(70)))
            }
        )

        // Show bouncing • • • thinking/synthesizing indicator while waiting for remote OpenAI TTS
        if (effectiveTtsEnabled && effectiveIsOpenAi && app.ttsManager.state.value.isSynthesizing) {
            applyPetMood("think")
        }
    }

    private fun showBubble(text: String) {
        if (!isPetVisible || petParams == null) return
        cancelPendingBubbleHide()

        val view = bubbleView ?: TextView(this).also { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            tv.setLineSpacing(dp(2).toFloat(), 1.0f)
            tv.setPadding(dp(14), dp(10), dp(14), dp(10))
            tv.elevation = dp(6).toFloat()
            applyBubbleStyle(tv)
        }

        applyBubbleStyle(view)
        view.text = text
        view.animate().cancel()

        val safe = getSafeScreenBounds()
        val maxBubbleWidth = minOf(dp(248), (safe.width() - dp(16)).coerceAtLeast(dp(120)))
        view.maxWidth = maxBubbleWidth

        val (bx, by) = computeBubblePosition(view, maxBubbleWidth, safe)

        if (bubbleView == null) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = bx
                y = by
            }
            view.alpha = 0f
            bubbleView = view
            bubbleParams = params
            try {
                windowManager.addView(view, params)
                view.animate().alpha(1f).setDuration(180L).start()
            } catch (_: Exception) {
                bubbleView = null
                bubbleParams = null
            }
        } else {
            val params = bubbleParams ?: return
            params.x = bx
            params.y = by
            view.alpha = 1f
            safeUpdateViewLayout(view, params)
        }
    }

    private fun applyBubbleStyle(tv: TextView) {
        tv.setTextColor(if (isDarkTheme) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A"))
        tv.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(if (isDarkTheme) Color.parseColor("#F21E293B") else Color.parseColor("#FAFFFFFF"))
            setStroke(
                dp(1),
                if (isDarkTheme) Color.parseColor("#6366F1") else Color.parseColor("#A5B4FC")
            )
        }
    }

    private fun repositionBubble() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val safe = getSafeScreenBounds()
        val maxBubbleWidth = minOf(dp(248), (safe.width() - dp(16)).coerceAtLeast(dp(120)))
        val (bx, by) = computeBubblePosition(view, maxBubbleWidth, safe)
        params.x = bx
        params.y = by
        safeUpdateViewLayout(view, params)
    }

    private fun computeBubblePosition(
        tv: TextView,
        maxBubbleWidth: Int,
        safe: Rect
    ): Pair<Int, Int> {
        val pParams = petParams ?: return Pair(safe.left, safe.top)
        tv.measure(
            View.MeasureSpec.makeMeasureSpec(maxBubbleWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dp(260), View.MeasureSpec.AT_MOST)
        )
        val bw = tv.measuredWidth.coerceAtMost(maxBubbleWidth)
        val bh = tv.measuredHeight
        val gap = dp(6)
        val topInset = petView?.getTopEffectInsetPx()?.takeIf { it > 0 }
            ?: (pParams.height * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt()
        val extraTopPx = (dp(EFFECT_EXTRA_TOP_DP) * effectiveOverlayScale()).roundToInt()

        // Clamp horizontal anchor to visible screen so bubble stays cleanly flush against edge when pet hides off-screen
        val visibleAnchorX = (pParams.x + pParams.width / 2).coerceIn(safe.left, safe.right)
        val desiredX = visibleAnchorX - bw / 2
        val clampedX = desiredX.coerceIn(safe.left, (safe.right - bw).coerceAtLeast(safe.left))

        // Anchor bubble cleanly above the pet's visible head & effect zone, strictly inside safe visible bounds
        val headAnchorY = (pParams.y + topInset - (extraTopPx * 0.65f).roundToInt()).coerceIn(safe.top, safe.bottom)
        val bodyBottomY = (pParams.y + pParams.height).coerceIn(safe.top, safe.bottom)
        val aboveY = headAnchorY - bh - gap
        val belowY = bodyBottomY + gap
        val chosenY = when {
            aboveY >= safe.top -> aboveY
            belowY + bh <= safe.bottom -> belowY
            else -> aboveY.coerceIn(safe.top, (safe.bottom - bh).coerceAtLeast(safe.top))
        }

        return Pair(clampedX, chosenY)
    }

    private fun scheduleBubbleAutoHideInternal() {
        cancelPendingBubbleHide()
        val runnable = Runnable {
            pendingBubbleHideRunnable = null
            fadeOutBubbleImmediateInternal()
        }
        pendingBubbleHideRunnable = runnable
        mainHandler.postDelayed(runnable, BUBBLE_AUTO_HIDE_DELAY_MS)
    }

    private fun fadeOutBubbleImmediateInternal() {
        cancelPendingBubbleHide()
        val view = bubbleView ?: return
        view.animate()
            .alpha(0f)
            .setDuration(300L)
            .withEndAction {
                if (bubbleView === view) {
                    hideBubbleImmediate()
                }
            }
            .start()
    }

    private fun cancelPendingBubbleHide() {
        pendingBubbleHideRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingBubbleHideRunnable = null
    }

    private fun hideBubbleImmediate() {
        cancelPendingBubbleHide()
        val view = bubbleView ?: return
        view.animate().cancel()
        bubbleView = null
        bubbleParams = null
        safeRemoveView(view)
    }

    /**
     * 在桌宠头顶（或当前台词气泡上方）弹出轻量短时提示气泡（默认 1.5s），
     * 不覆盖正在阅读的台词气泡；若悬浮小人不可见则回退系统 Toast，保证在任何 App 外都有明确反馈。
     */
    private fun showTipOverlay(text: String, durationMs: Long) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!isPetVisible || petParams == null) {
            runCatching {
                Toast.makeText(applicationContext, clean, Toast.LENGTH_SHORT).show()
            }
            return
        }

        cancelPendingTipHide()

        val view = tipView ?: TextView(this).also { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            tv.setPadding(dp(12), dp(7), dp(12), dp(7))
            tv.elevation = dp(7).toFloat()
            tv.setTextColor(Color.WHITE)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor("#E61E293B"))
                setStroke(dp(1), Color.parseColor("#806366F1"))
            }
        }

        view.text = clean
        view.animate().cancel()

        val safe = getSafeScreenBounds()
        val maxTipW = minOf(dp(260), (safe.width() - dp(20)).coerceAtLeast(dp(120)))
        view.maxWidth = maxTipW
        view.measure(
            View.MeasureSpec.makeMeasureSpec(maxTipW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dp(80), View.MeasureSpec.AT_MOST)
        )
        val tw = view.measuredWidth.coerceAtMost(maxTipW)
        val th = view.measuredHeight
        val gap = dp(6)

        val pParams = petParams ?: return
        val topInset = petView?.getTopEffectInsetPx()?.takeIf { it > 0 }
            ?: (pParams.height * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt()
        val extraTopPx = (dp(EFFECT_EXTRA_TOP_DP) * effectiveOverlayScale()).roundToInt()

        val bView = bubbleView
        val bParams = bubbleParams
        val hasVisibleBubble = bView != null && bParams != null && bView.visibility == View.VISIBLE
        val anchorCenterX = if (hasVisibleBubble) {
            bParams!!.x + maxOf(bView!!.width, bView.measuredWidth) / 2
        } else {
            pParams.x + pParams.width / 2
        }.coerceIn(safe.left, safe.right)

        val tx = (anchorCenterX - tw / 2).coerceIn(safe.left, (safe.right - tw).coerceAtLeast(safe.left))
        val desiredAboveY = if (hasVisibleBubble) {
            bParams!!.y - th - gap
        } else {
            (pParams.y + topInset - (extraTopPx * 0.65f).roundToInt()) - th - gap
        }
        val belowPetY = pParams.y + pParams.height + gap
        val ty = when {
            desiredAboveY >= safe.top -> desiredAboveY
            belowPetY + th <= safe.bottom -> belowPetY
            else -> safe.top + dp(8)
        }.coerceIn(safe.top, (safe.bottom - th).coerceAtLeast(safe.top))

        var attachedOk = true
        if (tipView == null) {
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = tx
                y = ty
            }
            view.alpha = 0f
            tipView = view
            tipParams = params
            try {
                windowManager.addView(view, params)
                view.animate().alpha(1f).setDuration(120L).start()
            } catch (_: Exception) {
                tipView = null
                tipParams = null
                attachedOk = false
            }
        } else {
            val params = tipParams ?: return
            params.x = tx
            params.y = ty
            view.alpha = 1f
            safeUpdateViewLayout(view, params)
        }

        if (!attachedOk) {
            runCatching {
                Toast.makeText(applicationContext, clean, Toast.LENGTH_SHORT).show()
            }
            return
        }

        val hideRunnable = Runnable {
            pendingTipHideRunnable = null
            val tv = tipView ?: return@Runnable
            tv.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction {
                    if (tipView === tv) {
                        hideTipImmediate()
                    }
                }
                .start()
        }
        pendingTipHideRunnable = hideRunnable
        mainHandler.postDelayed(hideRunnable, durationMs.coerceIn(800L, 4000L))
    }

    private fun cancelPendingTipHide() {
        pendingTipHideRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTipHideRunnable = null
    }

    private fun hideTipImmediate() {
        cancelPendingTipHide()
        val view = tipView ?: return
        view.animate().cancel()
        tipView = null
        tipParams = null
        safeRemoveView(view)
    }

    /**
     * 放宽出界拖拽范围（配合 FLAG_LAYOUT_NO_LIMITS）：
     * - 左右与底部：最多允许小人可视身体藏出屏幕外 65%，强制保留 >= 35% 且 >= 40dp 在屏内，绝不拖丢；
     * - 顶部：保持克制（仅允许透明特效区及极小部分头顶探入状态栏），避免与系统下拉通知栏手势冲突。
     */
    private fun clampPetPosition(updateWindow: Boolean) {
        val view = petView ?: return
        val params = petParams ?: return
        val full = getFullScreenBounds()
        val safe = getSafeScreenBounds()

        val w = params.width
        val h = params.height
        val sideInset = view.getSideEffectInsetPx().takeIf { it > 0 }
            ?: (w * PetAvatarView.SIDE_BODY_MARGIN_RATIO).roundToInt()
        val topInset = view.getTopEffectInsetPx().takeIf { it > 0 }
            ?: (h * PetAvatarView.TOP_BODY_MARGIN_RATIO).roundToInt()
        val bottomInset = view.getBottomEffectInsetPx().takeIf { it > 0 }
            ?: (h * PetAvatarView.BOTTOM_BODY_MARGIN_RATIO).roundToInt()

        val bodyW = (w - sideInset * 2).coerceAtLeast(dp(36))
        val bodyH = (h - topInset - bottomInset).coerceAtLeast(dp(36))
        val screenW = full.width().coerceAtLeast(1)
        val screenH = full.height().coerceAtLeast(1)

        // Left / Right: keep at least max(35% of bodyW, 40dp) inside visible screen [0, screenW],
        // capped to screenW so 300%~400% oversized avatars never invert minX > maxX.
        val minVisibleW = maxOf((bodyW * 0.35f).roundToInt(), dp(40))
            .coerceAtMost(minOf(bodyW, screenW))
        val rawMinX = full.left + minVisibleW - (w - sideInset)
        val rawMaxX = full.right - minVisibleW - sideInset
        val minX = minOf(rawMinX, rawMaxX)
        val maxX = maxOf(rawMinX, rawMaxX)

        // Top: conservative to avoid fighting Android notification shade pull-down
        val minBodyTop = maxOf(dp(8), safe.top - (bodyH * 0.15f).roundToInt())
        val rawMinY = minBodyTop - topInset

        // Bottom: allow hiding up to 65% of bodyH off bottom, keep at least max(35%, 40dp) inside screen
        val minVisibleH = maxOf((bodyH * 0.35f).roundToInt(), dp(40))
            .coerceAtMost(minOf(bodyH, screenH))
        val rawMaxY = full.bottom - minVisibleH - topInset
        val minY = minOf(rawMinY, rawMaxY)
        val maxY = maxOf(rawMinY, rawMaxY)

        params.x = params.x.coerceIn(minX, maxX)
        params.y = params.y.coerceIn(minY, maxY)
        if (updateWindow) {
            safeUpdateViewLayout(view, params)
            syncEffectWindowToPet(updateWindow = true)
            syncTouchWindowToPet(updateWindow = true)
        } else {
            syncEffectWindowToPet(updateWindow = false)
            syncTouchWindowToPet(updateWindow = false)
        }
    }

    private fun getFullScreenBounds(): Rect {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect(windowManager.currentWindowMetrics.bounds)
        } else {
            val dm = resources.displayMetrics
            Rect(0, 0, dm.widthPixels.coerceAtLeast(1), dm.heightPixels.coerceAtLeast(1))
        }
    }

    private fun getSafeScreenBounds(): Rect {
        val margin = dp(8)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            Rect(
                bounds.left + insets.left + margin,
                bounds.top + insets.top + margin,
                bounds.right - insets.right - margin,
                bounds.bottom - insets.bottom - margin
            )
        } else {
            val dm = resources.displayMetrics
            val statusBarHeight = getFallbackStatusBarHeight()
            val navBarHeight = getFallbackNavBarHeight()
            Rect(
                margin,
                statusBarHeight + margin,
                dm.widthPixels - margin,
                dm.heightPixels - navBarHeight - margin
            )
        }
    }

    private fun getFallbackStatusBarHeight(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else dp(28)
    }

    private fun getFallbackNavBarHeight(): Int {
        val resId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else dp(24)
    }

    private fun cancelPendingCallbacks() {
        cancelPendingSingleTap()
        cancelPendingBubbleHide()
        cancelPendingTipHide()
    }

    private fun removeAllOverlays() {
        detachKeepAliveAnchor()
        hideQuickMenu()
        hideTipImmediate()
        hideBubbleImmediate()
        touchView?.let { safeRemoveView(it) }
        touchView = null
        touchParams = null
        effectView?.resetToIdleImmediate()
        detachEffectWindow()
        effectView = null
        effectParams = null
        petView?.let { safeRemoveView(it) }
        petView = null
        petParams = null
        pendingAttachLayoutListeners.clear()
    }

    private fun safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams) {
        if (view.isAttachedToWindow) {
            pendingAttachLayoutListeners.remove(view)?.let { oldListener ->
                runCatching { view.removeOnAttachStateChangeListener(oldListener) }
            }
            runCatching {
                windowManager.updateViewLayout(view, params)
            }
            return
        }

        // Guard against addView() -> immediate layout update before first ViewRootImpl traversal finishes attach:
        // defer updateViewLayout to onViewAttachedToWindow so updates are NEVER silently dropped.
        pendingAttachLayoutListeners.remove(view)?.let { oldListener ->
            runCatching { view.removeOnAttachStateChangeListener(oldListener) }
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                pendingAttachLayoutListeners.remove(v)
                runCatching {
                    windowManager.updateViewLayout(v, params)
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                v.removeOnAttachStateChangeListener(this)
                pendingAttachLayoutListeners.remove(v)
            }
        }
        pendingAttachLayoutListeners[view] = listener
        view.addOnAttachStateChangeListener(listener)
    }

    private fun safeRemoveView(view: View) {
        pendingAttachLayoutListeners.remove(view)?.let { oldListener ->
            runCatching { view.removeOnAttachStateChangeListener(oldListener) }
        }
        runCatching {
            if (view.isAttachedToWindow) {
                windowManager.removeViewImmediate(view)
            }
        }
    }

    /**
     * 独立透明触控热区视图：
     * - 仅覆盖小人可视身体中央 ~90% 区域（保底 >= 48dp），外围空白完全交给底层 App；
     * - Android 10+ (API 29+) 自动申报侧滑返回防误触排除区（高度上限 <= 190dp 规避系统 200dp 限制）。
     */
    private class PetTouchHitboxView(context: Context) : View(context) {
        init {
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "AIpet"
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
            val w = right - left
            val h = bottom - top
            if (w <= 0 || h <= 0) return

            val maxExclHeightPx = (190f * resources.displayMetrics.density).roundToInt()
            val exclTop: Int
            val exclBottom: Int
            if (h <= maxExclHeightPx) {
                exclTop = 0
                exclBottom = h
            } else {
                val centerY = h / 2
                exclTop = (centerY - maxExclHeightPx / 2).coerceAtLeast(0)
                exclBottom = (exclTop + maxExclHeightPx).coerceAtMost(h)
            }
            ViewCompat.setSystemGestureExclusionRects(
                this,
                listOf(Rect(0, exclTop, w, exclBottom))
            )
        }
    }
}
