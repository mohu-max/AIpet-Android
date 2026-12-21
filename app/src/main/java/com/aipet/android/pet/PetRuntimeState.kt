package com.aipet.android.pet

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.aipet.android.capture.ScreenCapturePermissionActivity
import com.aipet.android.data.WatchPhase
import com.aipet.android.overlay.FloatingPetService
import com.aipet.android.ui.i18n.AppI18n
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class VisionTestUiState(
    val isRunning: Boolean = false,
    val summary: String = "",
    val isError: Boolean = false
)

data class PetUiRuntimeState(
    val isServiceRunning: Boolean = false,
    val isPetVisible: Boolean = false,
    val isSpeaking: Boolean = false,
    val lastBubbleText: String = "",
    // Phase 2A Watch & Brain runtime states
    val hasScreenCapturePermission: Boolean = false,
    val autoWatchEnabled: Boolean = false,
    val watchPhase: WatchPhase = WatchPhase.IDLE,
    val watchStatusDetail: String = "未启动自动看屏",
    val isBusy: Boolean = false,
    val memoryCount: Int = 0,
    val memoryLimit: Int = 8,
    val memoryUnlimited: Boolean = false,
    val consecutiveErrors: Int = 0,
    val circuitBreakerTripped: Boolean = false,
    val lastNotice: String = "",
    val lastNoticeId: Long = 0L,
    val visionTest: VisionTestUiState = VisionTestUiState()
)

class PetRuntimeState {
    private val _state = MutableStateFlow(PetUiRuntimeState())
    val state: StateFlow<PetUiRuntimeState> = _state.asStateFlow()

    fun setServiceRunning(running: Boolean, visible: Boolean = running) {
        _state.update {
            if (running) {
                it.copy(
                    isServiceRunning = true,
                    isPetVisible = visible
                )
            } else {
                it.copy(
                    isServiceRunning = false,
                    isPetVisible = false,
                    isSpeaking = false,
                    hasScreenCapturePermission = false,
                    autoWatchEnabled = false,
                    watchPhase = WatchPhase.IDLE,
                    watchStatusDetail = AppI18n.current.watchDetailIdleStopped,
                    isBusy = false,
                    consecutiveErrors = 0,
                    circuitBreakerTripped = false
                )
            }
        }
    }

    fun setPetVisible(visible: Boolean) {
        _state.update { it.copy(isPetVisible = visible) }
    }

    fun setSpeaking(speaking: Boolean) {
        _state.update { it.copy(isSpeaking = speaking) }
    }

    fun setLastBubbleText(text: String) {
        _state.update { it.copy(lastBubbleText = text) }
    }

    fun setScreenCapturePermission(granted: Boolean) {
        _state.update { it.copy(hasScreenCapturePermission = granted) }
    }

    fun updateWatchRuntime(
        autoWatchEnabled: Boolean,
        phase: WatchPhase,
        detail: String,
        isBusy: Boolean,
        consecutiveErrors: Int,
        circuitBreakerTripped: Boolean
    ) {
        _state.update {
            it.copy(
                autoWatchEnabled = autoWatchEnabled,
                watchPhase = phase,
                watchStatusDetail = detail,
                isBusy = isBusy,
                consecutiveErrors = consecutiveErrors,
                circuitBreakerTripped = circuitBreakerTripped
            )
        }
    }

    fun updateMemoryCount(count: Int, limit: Int, unlimited: Boolean = false) {
        _state.update { it.copy(memoryCount = count, memoryLimit = limit, memoryUnlimited = unlimited) }
    }

    fun updateVisionTest(state: VisionTestUiState) {
        _state.update { it.copy(visionTest = state) }
    }

    fun postNotice(message: String) {
        if (message.isBlank()) return
        _state.update {
            it.copy(
                lastNotice = message,
                lastNoticeId = System.nanoTime()
            )
        }
    }

    fun startFloatingPet(context: Context) {
        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopFloatingPet(context: Context) {
        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun togglePetVisibility(context: Context) {
        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_TOGGLE_VISIBILITY
        }
        context.startService(intent)
    }

    fun resetPetPosition(context: Context) {
        if (!_state.value.isServiceRunning) return
        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_RESET_POSITION
        }
        context.startService(intent)
    }

    fun speakAndBubble(context: Context, text: String, emotion: String = "") {
        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_SPEAK_AND_BUBBLE
            putExtra(FloatingPetService.EXTRA_SPEAK_TEXT, text)
            putExtra(FloatingPetService.EXTRA_SPEAK_EMOTION, emotion)
        }
        context.startService(intent)
    }

    fun requestAutoWatchToggle(context: Context, enable: Boolean) {
        if (!enable) {
            val intent = Intent(context, FloatingPetService::class.java).apply {
                action = FloatingPetService.ACTION_SET_AUTO_WATCH
                putExtra(FloatingPetService.EXTRA_AUTO_WATCH_ENABLED, false)
            }
            if (_state.value.isServiceRunning) {
                context.startService(intent)
            }
            return
        }

        if (_state.value.hasScreenCapturePermission && _state.value.isServiceRunning) {
            val intent = Intent(context, FloatingPetService::class.java).apply {
                action = FloatingPetService.ACTION_SET_AUTO_WATCH
                putExtra(FloatingPetService.EXTRA_AUTO_WATCH_ENABLED, true)
            }
            context.startService(intent)
        } else {
            context.startActivity(
                ScreenCapturePermissionActivity.createIntent(
                    context = context,
                    pendingAction = ScreenCapturePermissionActivity.PENDING_ENABLE_AUTO_WATCH
                )
            )
        }
    }

    fun requestManualRoast(context: Context) {
        if (_state.value.hasScreenCapturePermission && _state.value.isServiceRunning) {
            val intent = Intent(context, FloatingPetService::class.java).apply {
                action = FloatingPetService.ACTION_ROAST_NOW
            }
            context.startService(intent)
        } else {
            context.startActivity(
                ScreenCapturePermissionActivity.createIntent(
                    context = context,
                    pendingAction = ScreenCapturePermissionActivity.PENDING_ROAST_NOW
                )
            )
        }
    }

    fun requestTestVision(context: Context) {
        if (_state.value.hasScreenCapturePermission && _state.value.isServiceRunning) {
            val intent = Intent(context, FloatingPetService::class.java).apply {
                action = FloatingPetService.ACTION_TEST_VISION
            }
            context.startService(intent)
        } else {
            context.startActivity(
                ScreenCapturePermissionActivity.createIntent(
                    context = context,
                    pendingAction = ScreenCapturePermissionActivity.PENDING_TEST_VISION
                )
            )
        }
    }

    fun requestUserChat(context: Context, userText: String, attachScreenshot: Boolean) {
        val clean = userText.trim()
        if (clean.isEmpty()) return

        if (attachScreenshot && !_state.value.hasScreenCapturePermission) {
            context.startActivity(
                ScreenCapturePermissionActivity.createIntent(
                    context = context,
                    pendingAction = ScreenCapturePermissionActivity.PENDING_CHAT_WITH_SCREEN,
                    chatText = clean
                )
            )
            return
        }

        val intent = Intent(context, FloatingPetService::class.java).apply {
            action = FloatingPetService.ACTION_USER_CHAT
            putExtra(FloatingPetService.EXTRA_CHAT_TEXT, clean)
            putExtra(FloatingPetService.EXTRA_ATTACH_SCREENSHOT, attachScreenshot)
        }
        if (_state.value.isServiceRunning) {
            context.startService(intent)
        } else {
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
