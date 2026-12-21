package com.aipet.android.pet

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Rect
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.aipet.android.brain.BrainClient
import com.aipet.android.brain.BrainResult
import com.aipet.android.capture.ScreenCaptureEngine
import com.aipet.android.data.BrainChannel
import com.aipet.android.data.BrainSettings
import com.aipet.android.data.MemoryEntry
import com.aipet.android.data.MemoryStorage
import com.aipet.android.data.OpenAiTtsChannel
import com.aipet.android.data.SettingsRepository
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.VoiceSettings
import com.aipet.android.data.WatchPhase
import com.aipet.android.monitor.AppLogger
import com.aipet.android.monitor.TokenTracker
import com.aipet.android.monitor.TokenUsage
import com.aipet.android.tts.TtsManager
import com.aipet.android.ui.i18n.AppI18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 完整复刻 Windows 版成熟看屏状态机：
 * - 忙碌锁（请求 VLM 或 TTS 合成/播放/纯气泡展示期间严禁并发/重叠加播，结束后再开启下一轮倒计时）；
 * - 连续报错 3 次自动防风控熔断（仅自动看屏计数，任意成功或手动重开清零）；
 * - suspendReasons 挂起集合（`"capsule_menu"` / `"chat_popup"` / `"screen_off"`），
 *   熄屏或弹窗时精确挂起，解锁/关闭后按用户原本的 autoWatchEnabled 精准恢复，绝不误恢复；
 * - 双向短期记忆队列（支持任意轮数或无限制完整会话历史）与高优先级主动对话排队；
 * - 纯气泡静音模式零延迟直出气泡并按字数动态停留阅读；
 * - 全链路 Token 消耗统计（自动看屏 / 主动对话 / 测试识图）与结构化实时日志。
 */
class PetWatchCoordinator(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val runtimeState: PetRuntimeState,
    private val brainClient: BrainClient,
    private val screenCaptureEngine: ScreenCaptureEngine,
    private val ttsManager: TtsManager,
    private val tokenTracker: TokenTracker
) {

    companion object {
        const val SUSPEND_REASON_SCREEN_OFF = "screen_off"
        const val MIN_WATCHDOG_TIMEOUT_MS = 180_000L
        const val MIN_SPEAK_HARD_TIMEOUT_MS = 180_000L
        const val BUSY_TIP_DURATION_MS = 1_500L
        const val BUSY_TIP_MESSAGE = "桌宠正在思考或说话中，请稍后再试~"
    }

    private class HiddenTtsFailureException(message: String) : RuntimeException(message)

    interface OverlayDelegate {
        fun getExcludeRects(): List<Rect>
        fun isPetVisible(): Boolean
        fun onPetMoodChanged(mood: String) // "idle" | "think" | "talk" | "happy" | "tease" | "shock"
        fun showBubbleText(text: String)
        fun showTransientTip(text: String, durationMs: Long = BUSY_TIP_DURATION_MS)
        fun scheduleBubbleAutoHide()
        fun fadeOutBubbleNow()
        fun onWatchStateUpdated()
        fun showCircuitBreakerAlert(message: String)
        fun onHiddenTtsError(shortMessage: String)
        fun clearHiddenTtsError()
    }

    private data class QueuedChat(
        val userText: String,
        val attachScreenshot: Boolean
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val memoryStorage = MemoryStorage(appContext)
    private val memoryLoaded = CompletableDeferred<Unit>()
    private var memoryClearedDuringLoad = false

    private val lockGuard = Any()
    private var taskWakeLock: PowerManager.WakeLock? = null
    private var taskWifiLock: WifiManager.WifiLock? = null

    private var delegate: OverlayDelegate? = null
    private var latestBrainSettings: BrainSettings = BrainSettings()
    private var latestVoiceSettings: VoiceSettings = VoiceSettings()

    private var autoWatchEnabled: Boolean = false
    private var autoWatchBeforeHide: Boolean? = null
    @Volatile
    private var isBusy: Boolean = false
    @Volatile
    private var busyStartedAtMs: Long = 0L
    @Volatile
    private var activeWatchdogTimeoutMs: Long = MIN_WATCHDOG_TIMEOUT_MS
    private var activeTaskToken: Long = 0L
    private var taskSeq: Long = 0L
    private var currentTaskIsAutoWatch: Boolean = false
    private var consecutiveAutoErrors: Int = 0
    private var circuitBreakerTripped: Boolean = false

    private val suspendReasons: MutableSet<String> = mutableSetOf()
    private val memoryQueue: ArrayDeque<MemoryEntry> = ArrayDeque()
    private val pendingChats: ArrayDeque<QueuedChat> = ArrayDeque()

    private var timerJob: Job? = null
    private var activeTaskJob: Job? = null
    private var watchdogJob: Job? = null
    private var visionTestJob: Job? = null
    private var pendingVisionDraft: BrainSettings? = null

    fun setPendingVisionDraft(draft: BrainSettings?) {
        pendingVisionDraft = draft
    }

    init {
        // Restore persisted memory history on startup before any writes can overwrite it
        scope.launch {
            try {
                val restored = memoryStorage.loadAll()
                if (!memoryClearedDuringLoad && restored.isNotEmpty()) {
                    if (memoryQueue.isEmpty()) {
                        memoryQueue.addAll(restored)
                    } else {
                        val addedEarly = memoryQueue.toList()
                        memoryQueue.clear()
                        memoryQueue.addAll(restored)
                        memoryQueue.addAll(addedEarly)
                    }
                    trimMemoryQueueToStorageCap()
                    AppLogger.i("已从 memory_history.json 恢复 ${memoryQueue.size} 轮历史记忆")
                    syncMemoryBadge()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("恢复历史记忆异常，已安全跳过：${e.localizedMessage ?: e.javaClass.simpleName}")
            } finally {
                if (!memoryLoaded.isCompleted) {
                    memoryLoaded.complete(Unit)
                }
            }
        }

        scope.launch {
            try {
                settingsRepository.settingsFlow.collect { appSettings ->
                    val prevInterval = latestBrainSettings.intervalSec
                    val prevTtsEnabled = latestVoiceSettings.ttsEnabled
                    latestBrainSettings = appSettings.brain
                    latestVoiceSettings = appSettings.voice
                    syncMemoryBadge()

                    // If user disables voice while pet is hidden in stealth watch mode, pause auto-watch safely
                    if (prevTtsEnabled && !appSettings.voice.ttsEnabled &&
                        delegate?.isPetVisible() == false && autoWatchEnabled
                    ) {
                        autoWatchBeforeHide = true
                        autoWatchEnabled = false
                        cancelTimer()
                        forceReleaseBusyState(resetMood = true)
                        AppLogger.i("小人隐藏期间关闭了语音播报，已自动暂停隐身看屏以防无声空转")
                        runtimeState.postNotice(AppI18n.current.noticeHiddenSilentPaused)
                        syncUiState()
                    } else if (autoWatchEnabled && !isBusy && prevInterval != appSettings.brain.intervalSec) {
                        scheduleNextTick()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("监听配置变化异常：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }
    }

    fun refreshLocalizedState() {
        syncUiState()
    }

    fun isScreenInteractiveAndUnlocked(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val interactive = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    fun attachDelegate(overlayDelegate: OverlayDelegate) {
        delegate = overlayDelegate
        if (!isScreenInteractiveAndUnlocked()) {
            suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
        } else {
            suspendReasons.remove(SUSPEND_REASON_SCREEN_OFF)
        }
        syncUiState()
    }

    fun detachDelegate() {
        stopAllAndReset(keepMemory = true)
        delegate = null
    }

    fun isAutoWatchEnabled(): Boolean = autoWatchEnabled

    fun isBusy(): Boolean = isBusy

    private fun computeDynamicWatchdogTimeoutMs(
        brainCfg: BrainSettings = latestBrainSettings,
        voiceCfg: VoiceSettings = latestVoiceSettings
    ): Long {
        val brainSec = brainCfg.timeoutSec
            .coerceIn(BrainChannel.MIN_TIMEOUT_SEC, BrainChannel.MAX_TIMEOUT_SEC)
            .toLong()
        val ttsSec = if (voiceCfg.ttsEnabled && voiceCfg.backend == TtsBackend.OPENAI) {
            voiceCfg.openAiTimeoutSec
                .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                .toLong()
        } else {
            60L
        }
        return maxOf(MIN_WATCHDOG_TIMEOUT_MS, (brainSec + ttsSec + 45L) * 1000L)
    }

    private fun computeSpeakHardTimeoutMs(voiceCfg: VoiceSettings): Long {
        val ttsSec = if (voiceCfg.backend == TtsBackend.OPENAI) {
            voiceCfg.openAiTimeoutSec
                .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
                .toLong()
        } else {
            90L
        }
        return maxOf(MIN_SPEAK_HARD_TIMEOUT_MS, (ttsSec + 60L) * 1000L)
    }

    private fun acquireTaskLocks(timeoutMs: Long) {
        synchronized(lockGuard) {
            runCatching {
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (pm != null) {
                    val wl = taskWakeLock ?: pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "AIpet:WatchTaskLock"
                    ).apply {
                        setReferenceCounted(false)
                        taskWakeLock = this
                    }
                    wl.acquire(timeoutMs.coerceAtLeast(MIN_WATCHDOG_TIMEOUT_MS))
                }
            }
            runCatching {
                val wm = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wm != null) {
                    val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    val lock = taskWifiLock ?: wm.createWifiLock(wifiMode, "AIpet:WatchWifiLock").apply {
                        setReferenceCounted(false)
                        taskWifiLock = this
                    }
                    if (!lock.isHeld) {
                        lock.acquire()
                    }
                }
            }
        }
    }

    private fun releaseTaskLocks() {
        synchronized(lockGuard) {
            runCatching {
                val wl = taskWakeLock
                if (wl != null && wl.isHeld) {
                    wl.release()
                }
            }
            runCatching {
                val lock = taskWifiLock
                if (lock != null && lock.isHeld) {
                    lock.release()
                }
            }
        }
    }

    /**
     * 看门狗自愈检查：若忙碌锁残留但任务协程已失活，或持续忙碌超过动态硬上限，
     * 立即强制取消旧任务、释放音视频与电源锁资源、重置 isBusy=false 与桌宠状态 idle，并打醒目 WARN 日志。
     */
    private fun checkAndHealStuckBusyState(triggerContext: String): Boolean {
        if (!isBusy) return false
        val job = activeTaskJob
        val now = System.currentTimeMillis()
        val elapsedMs = if (busyStartedAtMs > 0L) (now - busyStartedAtMs).coerceAtLeast(0L) else 0L
        val limitMs = activeWatchdogTimeoutMs.coerceAtLeast(MIN_WATCHDOG_TIMEOUT_MS)

        val stuckReason = when {
            job == null || !job.isActive -> "忙碌锁残留但任务协程已结束（isActive=${job?.isActive}）"
            busyStartedAtMs > 0L && elapsedMs >= limitMs ->
                "任务持续忙碌已达 ${String.format(Locale.US, "%.1f", elapsedMs / 1000.0)}s（超过 ${limitMs / 1000}s 动态上限）"
            else -> null
        } ?: return false

        AppLogger.w("⚠️ [看门狗自愈] 在「$triggerContext」检测到忙碌锁卡死：$stuckReason；正在强制取消旧任务、释放音视频资源并重置状态为 idle")
        forceReleaseBusyState(resetMood = true)
        syncUiState()
        return true
    }

    private fun startWatchdog(taskToken: Long, timeoutMs: Long) {
        activeWatchdogTimeoutMs = timeoutMs.coerceAtLeast(MIN_WATCHDOG_TIMEOUT_MS)
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            delay(activeWatchdogTimeoutMs)
            if (isBusy && activeTaskToken == taskToken) {
                if (checkAndHealStuckBusyState("后台看门狗超时检查")) {
                    if (!maybeDispatchNextChat()) {
                        syncUiState()
                        scheduleNextTick()
                    }
                }
            }
        }
    }

    private fun forceReleaseBusyState(resetMood: Boolean = true) {
        watchdogJob?.cancel()
        watchdogJob = null
        activeTaskToken = ++taskSeq
        val oldJob = activeTaskJob
        activeTaskJob = null
        oldJob?.cancel()
        runCatching { ttsManager.stopSpeaking() }
        releaseTaskLocks()
        isBusy = false
        busyStartedAtMs = 0L
        currentTaskIsAutoWatch = false
        runtimeState.setSpeaking(false)
        if (resetMood) {
            delegate?.onPetMoodChanged("idle")
        }
    }

    fun cancelActiveTaskForUser(reason: String = "用户手动打断当前任务") {
        val s = AppI18n.current
        if (!isBusy && activeTaskJob == null) {
            runtimeState.postNotice(s.noticeNoActiveTask)
            return
        }
        forceReleaseBusyState(resetMood = true)
        AppLogger.i("$reason，已强制取消旧任务并重置为待机")
        runtimeState.postNotice(s.noticeTaskCancelled)
        syncUiState()
        scheduleNextTick()
    }

    fun setSuspendReason(reason: String, active: Boolean) {
        if (active) {
            suspendReasons.add(reason)
            cancelTimer()
        } else {
            suspendReasons.remove(reason)
            if (suspendReasons.isEmpty()) {
                scheduleNextTick()
            }
        }
        syncUiState()
    }

    /**
     * 手机熄屏（防社死护栏）：立即停表并取消所有在途的 VLM 与 TTS 任务，避免锁屏放兜里突然出声。
     */
    fun onScreenOff() {
        val newlyAdded = suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
        cancelTimer()
        if (isBusy || activeTaskJob != null) {
            forceReleaseBusyState(resetMood = true)
        } else {
            runCatching { ttsManager.stopSpeaking() }
            checkAndHealStuckBusyState("熄屏状态检查")
        }
        if (newlyAdded && autoWatchEnabled) {
            AppLogger.i("屏幕已熄灭，已立即停表并取消在途 VLM/TTS 任务（亮屏解锁后自动恢复）")
        }
        syncUiState()
    }

    /**
     * 手机亮屏且已解锁：移除 "screen_off" 挂起标记，仅当用户原本开启了自动看屏时平滑恢复。
     */
    fun onScreenUnlocked() {
        if (!isScreenInteractiveAndUnlocked()) return
        val wasSuspended = suspendReasons.remove(SUSPEND_REASON_SCREEN_OFF)
        if (wasSuspended) {
            if (autoWatchEnabled && suspendReasons.isEmpty()) {
                AppLogger.i("屏幕已解锁，自动看屏已按原状态恢复")
                scheduleNextTick()
            }
            syncUiState()
        }
    }

    fun onPetHidden() {
        val voiceCfg = settingsRepository.cachedSettings?.voice ?: latestVoiceSettings
        latestVoiceSettings = voiceCfg

        if (voiceCfg.ttsEnabled) {
            // Voice enabled -> enter stealth voice auto-watch mode without disabling autoWatch or killing active tasks
            autoWatchBeforeHide = null
            if (autoWatchEnabled || isBusy) {
                AppLogger.i("悬浮小人已隐藏进通知栏（语音已开启），平滑保持后台隐身自动看屏与在途任务")
                runtimeState.postNotice(AppI18n.current.noticeHiddenVoiceStealth)
            } else {
                AppLogger.i("悬浮小人已隐藏进通知栏")
            }
            syncUiState()
            return
        }

        // Pure bubble silent mode (ttsEnabled == false): no window & no audio -> pause auto-watch safely
        autoWatchBeforeHide = autoWatchEnabled
        if (autoWatchEnabled) {
            autoWatchEnabled = false
            cancelTimer()
            runtimeState.postNotice(AppI18n.current.noticeHiddenSilentPaused)
        }
        forceReleaseBusyState(resetMood = true)
        AppLogger.i("悬浮小人已隐藏进通知栏（纯气泡静音模式），当前任务与自动看屏已安全暂停")
        syncUiState()
    }

    fun onPetShown() {
        delegate?.clearHiddenTtsError()
        val prev = autoWatchBeforeHide
        autoWatchBeforeHide = null
        if (prev == true && screenCaptureEngine.isActive() && latestBrainSettings.apiKey.isNotBlank()) {
            autoWatchEnabled = true
            consecutiveAutoErrors = 0
            circuitBreakerTripped = false
            scheduleNextTick()
            AppLogger.i("悬浮小人已恢复显示，自动看屏已恢复")
        } else if (autoWatchEnabled) {
            AppLogger.i("悬浮小人已恢复显示，后台隐身自动看屏无缝切回前台展示")
        } else {
            AppLogger.i("悬浮小人已恢复显示")
        }
        syncUiState()
    }

    fun onScreenProjectionStopped() {
        val s = AppI18n.current
        autoWatchEnabled = false
        autoWatchBeforeHide = null
        cancelTimer()
        forceReleaseBusyState(resetMood = true)
        runtimeState.setScreenCapturePermission(false)
        AppLogger.w("系统屏幕共享已停止，自动看屏已安全关闭")
        runtimeState.postNotice(s.noticeProjectionStopped)
        syncUiState(customDetail = s.watchDetailProjectionStopped)
    }

    fun setAutoWatch(enabled: Boolean) {
        val s = AppI18n.current
        if (enabled) {
            if (!screenCaptureEngine.isActive()) {
                runtimeState.postNotice(s.noticeNoScreenPermForAuto)
                syncUiState()
                return
            }
            if (latestBrainSettings.apiKey.isBlank()) {
                runtimeState.postNotice(s.noticeFillApiKeyForAuto)
                syncUiState(customDetail = s.watchDetailNoApiKey)
                return
            }
            autoWatchEnabled = true
            consecutiveAutoErrors = 0
            circuitBreakerTripped = false
            delegate?.clearHiddenTtsError()
            screenCaptureEngine.resetDiffHistory()
            if (isScreenInteractiveAndUnlocked()) {
                suspendReasons.remove(SUSPEND_REASON_SCREEN_OFF)
            } else {
                suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
            }
            scheduleNextTick()
            AppLogger.i("已开启自动看屏（间隔 ${latestBrainSettings.intervalSec}s，阈值 ${latestBrainSettings.diffThreshold}%）")
            runtimeState.postNotice(s.noticeAutoWatchStartedFmt(latestBrainSettings.intervalSec))
        } else {
            autoWatchEnabled = false
            circuitBreakerTripped = false
            delegate?.clearHiddenTtsError()
            cancelTimer()
            if (isBusy || activeTaskJob != null) {
                forceReleaseBusyState(resetMood = true)
            }
            AppLogger.i("已暂停自动看屏并取消当前进行中的任务")
            runtimeState.postNotice(s.noticeAutoWatchPaused)
        }
        syncUiState()
    }

    fun triggerManualRoast() {
        val s = AppI18n.current
        if (!screenCaptureEngine.isActive()) {
            runtimeState.postNotice(s.noticeNoScreenPermForRoast)
            delegate?.showTransientTip(s.tipGrantScreenFirst, BUSY_TIP_DURATION_MS)
            return
        }
        if (latestBrainSettings.apiKey.isBlank()) {
            runtimeState.postNotice(s.noticeFillApiKey)
            delegate?.showTransientTip(s.tipFillApiKey, BUSY_TIP_DURATION_MS)
            return
        }
        checkAndHealStuckBusyState("双击/手动看屏")
        if (isBusy) {
            val elapsedSec = if (busyStartedAtMs > 0L) {
                (System.currentTimeMillis() - busyStartedAtMs).coerceAtLeast(0L) / 1000.0
            } else {
                0.0
            }
            val busyTip = s.busyTipMessage
            AppLogger.i("双击看屏触发忙碌拦截（当前已忙碌 ${String.format(Locale.US, "%.1f", elapsedSec)}s）：$BUSY_TIP_MESSAGE")
            delegate?.showTransientTip(busyTip, BUSY_TIP_DURATION_MS)
            runtimeState.postNotice(busyTip)
            return
        }
        startRoastCycle(force = true)
    }

    fun submitUserChat(userText: String, attachScreenshot: Boolean) {
        val s = AppI18n.current
        val clean = userText.trim()
        if (clean.isEmpty()) return
        if (latestBrainSettings.apiKey.isBlank()) {
            runtimeState.postNotice(s.noticeFillApiKeyForChat)
            return
        }
        val canAttach = attachScreenshot && screenCaptureEngine.isActive()
        cancelTimer()
        checkAndHealStuckBusyState("主动对话")

        AppLogger.chat("用户${if (canAttach) "（附带截屏）" else "（纯文本）"}：$clean")
        if (isBusy) {
            pendingChats.addLast(QueuedChat(clean, canAttach))
            runtimeState.postNotice(s.noticeChatQueuedFmt(pendingChats.size))
            return
        }
        startChatCycle(QueuedChat(clean, canAttach))
    }

    fun clearMemory() {
        memoryClearedDuringLoad = true
        memoryQueue.clear()
        syncMemoryBadge()
        scope.launch {
            memoryStorage.clear()
        }
        AppLogger.i("已清空短期交互记忆队列及 memory_history.json")
        runtimeState.postNotice(AppI18n.current.noticeMemoryCleared)
    }

    fun runTestVision(draftOverride: BrainSettings? = null) {
        if (visionTestJob?.isActive == true) return
        val s0 = AppI18n.current
        if (!screenCaptureEngine.isActive()) {
            runtimeState.updateVisionTest(
                VisionTestUiState(
                    isRunning = false,
                    summary = s0.visionTestNoPerm,
                    isError = true
                )
            )
            return
        }

        visionTestJob = scope.launch {
            runtimeState.updateVisionTest(
                VisionTestUiState(isRunning = true, summary = AppI18n.current.visionTestRunning, isError = false)
            )
            try {
                val cfg = draftOverride ?: pendingVisionDraft ?: settingsRepository.getSnapshot().brain
                pendingVisionDraft = null
                if (cfg.apiKey.isBlank()) {
                    throw IllegalArgumentException(AppI18n.current.visionTestNeedKey)
                }
                val excludeRects = delegate?.getExcludeRects().orEmpty()
                val cap = screenCaptureEngine.captureAndCheck(
                    maxWidth = cfg.maxWidth,
                    jpegQuality = cfg.jpegQuality,
                    diffThreshold = 0f,
                    excludeRects = excludeRects,
                    force = true
                )
                AppLogger.vlm("测试识图：已截屏 ${cap.width}x${cap.height} (${String.format(Locale.US, "%.1f", cap.jpegKb)} KB)，正在请求 ${cfg.model}")

                val res = brainClient.analyzeScreen(
                    imageBase64 = cap.imageBase64.orEmpty(),
                    systemPrompt = cfg.activePresetPrompt,
                    recentHistory = getRecentMemory(cfg.memorySize, cfg.unlimitedMemory),
                    baseUrl = cfg.baseUrl,
                    apiKey = cfg.apiKey,
                    model = cfg.model,
                    temperature = cfg.temperature,
                    disableThinking = cfg.disableThinking,
                    reasoningEffort = cfg.reasoningEffort,
                    timeoutSec = cfg.timeoutSec,
                    appendFormatPrompt = cfg.appendFormatPrompt,
                    formatPromptText = cfg.formatPromptText
                )

                tokenTracker.recordUsage(res.usage)
                AppLogger.vlm(
                    "测试识图完成（${String.format(Locale.US, "%.2f", res.elapsedSec)}s${formatUsageTag(res.usage)}）：${res.text}"
                )

                val summary = buildString {
                    append("测试成功！（截屏 ${cap.width}x${cap.height} / ")
                    append(String.format(Locale.US, "%.1f KB", cap.jpegKb))
                    append("，模型耗时 ${String.format(Locale.US, "%.2f", res.elapsedSec)}s")
                    if (res.usage.hasAny) append("，Tokens ${res.usage.totalTokens}")
                    if (res.reasoningChars > 0) append("，思考 ${res.reasoningChars} 字")
                    if (res.usedFallback) append("，纯文本降级")
                    append("）\n")
                    if (res.warnings.isNotEmpty()) {
                        append("提示：${res.warnings.joinToString("；")}\n")
                    }
                    append("台词：${res.text}\n")
                    if (res.emotion.isNotBlank() || res.action.isNotBlank()) {
                        append("情绪：${res.emotion.ifBlank { "无" }}  |  动作：${res.action}\n")
                    }
                    append("原始返回：${res.rawResponse.trim()}")
                }
                runtimeState.updateVisionTest(
                    VisionTestUiState(isRunning = false, summary = summary, isError = false)
                )
            } catch (e: TimeoutCancellationException) {
                val msg = e.localizedMessage ?: "Timeout"
                AppLogger.e("测试识图超时：$msg")
                runtimeState.updateVisionTest(
                    VisionTestUiState(
                        isRunning = false,
                        summary = AppI18n.current.visionTestTimeoutFmt(msg),
                        isError = true
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: e.javaClass.simpleName
                AppLogger.e("测试识图失败：$msg")
                runtimeState.updateVisionTest(
                    VisionTestUiState(
                        isRunning = false,
                        summary = AppI18n.current.visionTestFailFmt(msg),
                        isError = true
                    )
                )
            }
        }
    }

    fun stopAllAndReset(keepMemory: Boolean = false) {
        cancelTimer()
        visionTestJob?.cancel()
        visionTestJob = null
        forceReleaseBusyState(resetMood = true)
        pendingChats.clear()
        suspendReasons.clear()
        autoWatchEnabled = false
        autoWatchBeforeHide = null
        consecutiveAutoErrors = 0
        circuitBreakerTripped = false
        if (!keepMemory) {
            memoryQueue.clear()
            syncMemoryBadge()
        }
    }

    // ---------------------- Core Pipeline Implementations ----------------------

    private fun startRoastCycle(force: Boolean) {
        checkAndHealStuckBusyState(if (force) "启动手动看屏" else "启动自动看屏")
        if (isBusy) return
        val isAuto = !force

        // Double guard before automatic capture: never capture while screen is off or locked
        if (isAuto && !isScreenInteractiveAndUnlocked()) {
            suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
            cancelTimer()
            syncUiState()
            return
        }

        cancelTimer()
        val myToken = ++taskSeq
        activeTaskToken = myToken
        isBusy = true
        busyStartedAtMs = System.currentTimeMillis()
        currentTaskIsAutoWatch = isAuto
        val initialTimeoutMs = computeDynamicWatchdogTimeoutMs()
        startWatchdog(myToken, initialTimeoutMs)
        acquireTaskLocks(initialTimeoutMs + 15_000L)

        val job = scope.launch(start = CoroutineStart.LAZY) {
            var completedSuccessfully = false
            var failedErrorMsg: String? = null

            try {
                if (isAuto && !isScreenInteractiveAndUnlocked()) {
                    suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
                    return@launch
                }

                val snapshot = settingsRepository.getSnapshot()
                val cfg = snapshot.brain
                val voiceCfg = snapshot.voice
                latestBrainSettings = cfg
                latestVoiceSettings = voiceCfg

                // Refresh watchdog & lock ceiling from exact snapshot timeouts
                val exactTimeoutMs = computeDynamicWatchdogTimeoutMs(cfg, voiceCfg)
                if (exactTimeoutMs != activeWatchdogTimeoutMs) {
                    startWatchdog(myToken, exactTimeoutMs)
                    acquireTaskLocks(exactTimeoutMs + 15_000L)
                }

                // Guard: if pet is hidden and voice is disabled, skip auto-watch to avoid silent token burn
                if (isAuto && delegate?.isPetVisible() == false && !voiceCfg.ttsEnabled) {
                    return@launch
                }

                syncUiState(
                    overridePhase = WatchPhase.CAPTURING,
                    customDetail = if (force) AppI18n.current.watchDetailCapturingRoast else AppI18n.current.watchDetailCheckingDiff
                )

                val excludeRects = delegate?.getExcludeRects().orEmpty()
                val cap = screenCaptureEngine.captureAndCheck(
                    maxWidth = cfg.maxWidth,
                    jpegQuality = cfg.jpegQuality,
                    diffThreshold = cfg.diffThreshold,
                    excludeRects = excludeRects,
                    force = force
                )

                if (!cap.changed || cap.imageBase64.isNullOrBlank()) {
                    return@launch
                }

                // Re-verify before paying VLM tokens in case screen turned off during capture
                if (isAuto && !isScreenInteractiveAndUnlocked()) {
                    suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
                    return@launch
                }

                AppLogger.vlm(
                    "${if (force) "手动看屏" else "自动看屏"}触发：变化率 ${String.format(Locale.US, "%.1f", cap.diffPercent)}%，" +
                        "截图 ${cap.width}x${cap.height} (${String.format(Locale.US, "%.1f", cap.jpegKb)} KB) -> ${cfg.model}"
                )

                delegate?.onPetMoodChanged("think")
                syncUiState(
                    overridePhase = WatchPhase.THINKING,
                    customDetail = AppI18n.current.watchDetailThinking
                )

                val result: BrainResult = brainClient.analyzeScreen(
                    imageBase64 = cap.imageBase64,
                    systemPrompt = cfg.activePresetPrompt,
                    recentHistory = getRecentMemory(cfg.memorySize, cfg.unlimitedMemory),
                    baseUrl = cfg.baseUrl,
                    apiKey = cfg.apiKey,
                    model = cfg.model,
                    temperature = cfg.temperature,
                    disableThinking = cfg.disableThinking,
                    reasoningEffort = cfg.reasoningEffort,
                    timeoutSec = cfg.timeoutSec,
                    appendFormatPrompt = cfg.appendFormatPrompt,
                    formatPromptText = cfg.formatPromptText
                )

                tokenTracker.recordUsage(result.usage)
                AppLogger.vlm(
                    "VLM 回复（${String.format(Locale.US, "%.2f", result.elapsedSec)}s${formatUsageTag(result.usage)}" +
                        (if (result.emotion.isNotBlank()) "，语气=${result.emotion}" else "") +
                        "）：${result.text}"
                )

                if (isAuto && !isScreenInteractiveAndUnlocked()) {
                    suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
                    return@launch
                }

                speakResultAndWait(result)

                appendMemory(MemoryEntry(kind = "watch", assistantText = result.text))
                completedSuccessfully = true
            } catch (e: HiddenTtsFailureException) {
                // Hidden-mode TTS error: must count toward 3-error circuit breaker (never fake success)
                failedErrorMsg = e.localizedMessage ?: "TTS 合成或播报失败"
                val shortMsg = failedErrorMsg.lines().firstOrNull().orEmpty().take(80)
                delegate?.onHiddenTtsError(shortMsg)
                if (!isAuto) {
                    runtimeState.postNotice(AppI18n.current.noticeTtsTestErrorFmt(shortMsg))
                }
            } catch (e: TimeoutCancellationException) {
                failedErrorMsg = e.localizedMessage ?: "Timeout"
                AppLogger.e("${if (force) "手动看屏" else "自动看屏"}超时：$failedErrorMsg")
                if (!isAuto) {
                    val shortMsg = failedErrorMsg.lines().firstOrNull().orEmpty().take(90)
                    val s = AppI18n.current
                    runtimeState.postNotice(s.noticeRoastTimeoutFmt(shortMsg))
                    delegate?.showBubbleText(s.bubbleRoastTimeoutFmt(shortMsg))
                    delegate?.scheduleBubbleAutoHide()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failedErrorMsg = e.localizedMessage ?: e.javaClass.simpleName
                AppLogger.e("${if (force) "手动看屏" else "自动看屏"}失败：$failedErrorMsg")
                if (!isAuto) {
                    val shortMsg = failedErrorMsg.lines().firstOrNull().orEmpty().take(90)
                    val s = AppI18n.current
                    runtimeState.postNotice(s.noticeRoastFailFmt(shortMsg))
                    delegate?.showBubbleText(s.bubbleRoastFailFmt(shortMsg))
                    delegate?.scheduleBubbleAutoHide()
                }
            } finally {
                if (activeTaskToken == myToken) {
                    watchdogJob?.cancel()
                    watchdogJob = null
                    activeTaskJob = null
                    releaseTaskLocks()
                    isBusy = false
                    busyStartedAtMs = 0L
                    currentTaskIsAutoWatch = false
                    runtimeState.setSpeaking(false)
                    delegate?.onPetMoodChanged("idle")

                    if (completedSuccessfully) {
                        consecutiveAutoErrors = 0
                    } else if (failedErrorMsg != null && isAuto && autoWatchEnabled) {
                        handleAutoWatchError(failedErrorMsg)
                    }

                    if (!maybeDispatchNextChat()) {
                        syncUiState()
                        scheduleNextTick()
                    }
                }
            }
        }
        activeTaskJob = job
        job.start()
    }

    private fun startChatCycle(chat: QueuedChat) {
        checkAndHealStuckBusyState("启动主动对话")
        if (isBusy) return
        cancelTimer()
        val myToken = ++taskSeq
        activeTaskToken = myToken
        isBusy = true
        busyStartedAtMs = System.currentTimeMillis()
        currentTaskIsAutoWatch = false
        val initialTimeoutMs = computeDynamicWatchdogTimeoutMs()
        startWatchdog(myToken, initialTimeoutMs)
        acquireTaskLocks(initialTimeoutMs + 15_000L)

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val snapshot = settingsRepository.getSnapshot()
                val cfg = snapshot.brain
                val voiceCfg = snapshot.voice
                latestBrainSettings = cfg
                latestVoiceSettings = voiceCfg

                val exactTimeoutMs = computeDynamicWatchdogTimeoutMs(cfg, voiceCfg)
                if (exactTimeoutMs != activeWatchdogTimeoutMs) {
                    startWatchdog(myToken, exactTimeoutMs)
                    acquireTaskLocks(exactTimeoutMs + 15_000L)
                }

                var imgB64: String? = null
                if (chat.attachScreenshot && screenCaptureEngine.isActive()) {
                    syncUiState(
                        overridePhase = WatchPhase.CAPTURING,
                        customDetail = AppI18n.current.watchDetailAttachingScreenshot
                    )
                    val excludeRects = delegate?.getExcludeRects().orEmpty()
                    val cap = screenCaptureEngine.captureAndCheck(
                        maxWidth = cfg.maxWidth,
                        jpegQuality = cfg.jpegQuality,
                        diffThreshold = 0f,
                        excludeRects = excludeRects,
                        force = true
                    )
                    imgB64 = cap.imageBase64
                }

                delegate?.onPetMoodChanged("think")
                syncUiState(
                    overridePhase = WatchPhase.THINKING,
                    customDetail = AppI18n.current.watchDetailThinkingReply
                )

                val result = brainClient.chatWithUser(
                    userText = chat.userText,
                    imageBase64 = imgB64,
                    systemPrompt = cfg.activePresetPrompt,
                    recentHistory = getRecentMemory(cfg.memorySize, cfg.unlimitedMemory),
                    baseUrl = cfg.baseUrl,
                    apiKey = cfg.apiKey,
                    model = cfg.model,
                    temperature = cfg.temperature,
                    disableThinking = cfg.disableThinking,
                    reasoningEffort = cfg.reasoningEffort,
                    timeoutSec = cfg.timeoutSec,
                    appendFormatPrompt = cfg.appendFormatPrompt,
                    formatPromptText = cfg.formatPromptText
                )

                tokenTracker.recordUsage(result.usage)
                AppLogger.chat(
                    "桌宠回复（${String.format(Locale.US, "%.2f", result.elapsedSec)}s${formatUsageTag(result.usage)}）：${result.text}"
                )

                speakResultAndWait(result)

                appendMemory(
                    MemoryEntry(
                        kind = "chat",
                        userText = chat.userText,
                        assistantText = result.text
                    )
                )
                consecutiveAutoErrors = 0
            } catch (e: HiddenTtsFailureException) {
                val msg = e.localizedMessage ?: "TTS 合成或播报失败"
                val shortMsg = msg.lines().firstOrNull().orEmpty().take(80)
                delegate?.onHiddenTtsError(shortMsg)
                runtimeState.postNotice(AppI18n.current.noticeChatFailFmt(shortMsg))
            } catch (e: TimeoutCancellationException) {
                val msg = e.localizedMessage ?: "Timeout"
                val shortMsg = msg.lines().firstOrNull().orEmpty().take(90)
                val s = AppI18n.current
                AppLogger.e("主动对话超时：$msg")
                runtimeState.postNotice(s.noticeChatTimeoutFmt(shortMsg))
                delegate?.showBubbleText(s.bubbleChatTimeoutFmt(shortMsg))
                delegate?.scheduleBubbleAutoHide()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val msg = e.localizedMessage ?: e.javaClass.simpleName
                val shortMsg = msg.lines().firstOrNull().orEmpty().take(90)
                val s = AppI18n.current
                AppLogger.e("主动对话失败：$msg")
                runtimeState.postNotice(s.noticeChatFailFmt(shortMsg))
                delegate?.showBubbleText(s.bubbleChatFailFmt(shortMsg))
                delegate?.scheduleBubbleAutoHide()
            } finally {
                if (activeTaskToken == myToken) {
                    watchdogJob?.cancel()
                    watchdogJob = null
                    activeTaskJob = null
                    releaseTaskLocks()
                    isBusy = false
                    busyStartedAtMs = 0L
                    currentTaskIsAutoWatch = false
                    runtimeState.setSpeaking(false)
                    delegate?.onPetMoodChanged("idle")
                    if (!maybeDispatchNextChat()) {
                        syncUiState()
                        scheduleNextTick()
                    }
                }
            }
        }
        activeTaskJob = job
        job.start()
    }

    private suspend fun speakResultAndWait(result: BrainResult) {
        val text = result.text.trim()
        if (text.isEmpty()) return

        val voiceCfg = settingsRepository.getSnapshot().voice
        latestVoiceSettings = voiceCfg

        // Pure Bubble Silent Mode: zero TTS dependency, zero synthesis latency, reading-friendly stay time
        if (!voiceCfg.ttsEnabled) {
            val stayMs = TtsManager.computeBubbleReadingDurationMs(text)
            AppLogger.tts(
                "仅气泡模式：跳过 TTS，立即展示气泡（${text.length} 字，阅读停留 ${String.format(Locale.US, "%.1f", stayMs / 1000.0)}s）"
            )
            runtimeState.setLastBubbleText(text)
            runtimeState.setSpeaking(false)
            delegate?.onPetMoodChanged(result.action)
            delegate?.showBubbleText(text)
            syncUiState(
                overridePhase = WatchPhase.SPEAKING,
                customDetail = AppI18n.current.watchDetailSilentBubble
            )
            try {
                delay(stayMs)
            } finally {
                runtimeState.setSpeaking(false)
                delegate?.onPetMoodChanged("idle")
                delegate?.fadeOutBubbleNow()
            }
            return
        }

        val isRemoteTts = voiceCfg.backend == TtsBackend.OPENAI
        if (isRemoteTts) {
            delegate?.onPetMoodChanged("think")
            syncUiState(
                overridePhase = WatchPhase.SPEAKING,
                customDetail = AppI18n.current.watchDetailSynthesizing
            )
        }

        val speakHardTimeoutMs = computeSpeakHardTimeoutMs(voiceCfg)
        val hiddenAtStart = delegate?.isPetVisible() == false
        var ttsErrorMsg: String? = null
        var timedOut = false

        try {
            withTimeout(speakHardTimeoutMs) {
                suspendCancellableCoroutine { cont ->
                    cont.invokeOnCancellation {
                        ttsManager.stopSpeaking()
                    }
                    ttsManager.speak(
                        text = text,
                        emotion = result.emotion,
                        voiceConfigOverride = voiceCfg,
                        hiddenMode = hiddenAtStart,
                        onStart = {
                            runtimeState.setLastBubbleText(text)
                            runtimeState.setSpeaking(true)
                            delegate?.onPetMoodChanged(result.action)
                            delegate?.showBubbleText(text)
                            syncUiState(
                                overridePhase = WatchPhase.SPEAKING,
                                customDetail = AppI18n.current.watchDetailSpeaking
                            )
                        },
                        onComplete = {
                            if (cont.isActive) {
                                cont.resume(Unit)
                            }
                        },
                        onError = { errMsg ->
                            ttsErrorMsg = errMsg
                            if (!hiddenAtStart && delegate?.isPetVisible() != false) {
                                runtimeState.postNotice(AppI18n.current.noticeTtsFallbackFmt(errMsg.take(70)))
                            }
                        }
                    )
                }
            }
        } catch (_: TimeoutCancellationException) {
            timedOut = true
            AppLogger.e("语音播报等待超过 ${speakHardTimeoutMs / 1000}s 动态硬超时，强制停止播放并释放忙碌锁")
            ttsManager.stopSpeaking()
            runtimeState.postNotice(AppI18n.current.noticeTtsTimeout)
        } finally {
            runtimeState.setSpeaking(false)
            delegate?.onPetMoodChanged("idle")
            delegate?.scheduleBubbleAutoHide()
        }

        val isHiddenNow = hiddenAtStart || delegate?.isPetVisible() == false
        if (timedOut && isHiddenNow) {
            throw HiddenTtsFailureException("后台语音合成或播报超时（>${speakHardTimeoutMs / 1000}s）")
        }
        val err = ttsErrorMsg
        if (err != null && isHiddenNow) {
            throw HiddenTtsFailureException(err)
        }
        if (err == null && !timedOut) {
            delegate?.clearHiddenTtsError()
        }
    }

    private fun handleAutoWatchError(errorMsg: String) {
        consecutiveAutoErrors++
        val limit = latestBrainSettings.maxConsecutiveErrors.coerceAtLeast(1)
        val shortErr = errorMsg.lines().firstOrNull().orEmpty().take(80)
        val s = AppI18n.current

        if (consecutiveAutoErrors < limit) {
            AppLogger.w("自动看屏连续失败 $consecutiveAutoErrors/$limit 次（满 $limit 次将自动熔断暂停）：$shortErr")
            runtimeState.postNotice(s.noticeAutoWatchErrorFmt(consecutiveAutoErrors, limit, shortErr))
            return
        }

        autoWatchEnabled = false
        circuitBreakerTripped = true
        cancelTimer()

        val alertMsg = s.noticeCircuitBreakerFmt(limit, shortErr)
        AppLogger.w("自动看屏连续报错 $limit 次，已自动熔断暂停以防风控（$shortErr）")
        runtimeState.postNotice(alertMsg)
        delegate?.showBubbleText(s.bubbleCircuitBreakerFmt(limit))
        delegate?.scheduleBubbleAutoHide()
        delegate?.showCircuitBreakerAlert(alertMsg)
        syncUiState(
            overridePhase = WatchPhase.CIRCUIT_BROKEN,
            customDetail = s.watchDetailCircuitBrokenFmt(limit)
        )
    }

    private fun formatUsageTag(usage: TokenUsage): String {
        if (!usage.hasAny) return ""
        return buildString {
            append("，Tokens=${usage.totalTokens} (入${usage.promptTokens}/出${usage.completionTokens}")
            if (usage.cacheHitTokens > 0) append("/缓存${usage.cacheHitTokens}")
            if (usage.reasoningTokens > 0) append("/思考${usage.reasoningTokens}")
            append(")")
        }
    }

    private fun maybeDispatchNextChat(): Boolean {
        if (isBusy) return false
        val next = pendingChats.removeFirstOrNull() ?: return false
        startChatCycle(next)
        return true
    }

    private fun scheduleNextTick() {
        cancelTimer()
        if (isBusy) {
            checkAndHealStuckBusyState("定时调度检查")
        }
        if (!autoWatchEnabled ||
            !screenCaptureEngine.isActive() ||
            suspendReasons.isNotEmpty() ||
            isBusy ||
            pendingChats.isNotEmpty()
        ) {
            return
        }
        val intervalMs = latestBrainSettings.intervalSec.coerceIn(5, 120) * 1000L
        timerJob = scope.launch {
            delay(intervalMs)
            checkAndHealStuckBusyState("定时器到期检查")
            if (autoWatchEnabled && suspendReasons.isEmpty() && !isBusy && pendingChats.isEmpty()) {
                if (isScreenInteractiveAndUnlocked()) {
                    startRoastCycle(force = false)
                } else {
                    suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
                    syncUiState()
                }
            }
        }
    }

    private fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun trimMemoryQueueToStorageCap() {
        while (memoryQueue.size > MemoryStorage.MAX_STORED_MEMORY) {
            memoryQueue.removeFirstOrNull()
        }
    }

    private fun appendMemory(entry: MemoryEntry) {
        if (entry.assistantText.isBlank()) return
        memoryQueue.addLast(entry)
        trimMemoryQueueToStorageCap()
        syncMemoryBadge()
        persistMemorySnapshot()
    }

    private fun persistMemorySnapshot() {
        scope.launch {
            try {
                memoryLoaded.await()
                val snapshot = memoryQueue.toList()
                memoryStorage.saveAll(snapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("异步写入历史记忆异常：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun getRecentMemory(limit: Int, unlimited: Boolean): List<MemoryEntry> {
        if (memoryQueue.isEmpty()) return emptyList()
        if (unlimited) return memoryQueue.toList()
        if (limit <= 0) return emptyList()
        return memoryQueue.takeLast(limit)
    }

    private fun syncMemoryBadge() {
        val unlimited = latestBrainSettings.unlimitedMemory
        val limit = latestBrainSettings.memorySize
        val activeCount = when {
            unlimited -> memoryQueue.size
            limit <= 0 -> 0
            else -> minOf(memoryQueue.size, limit)
        }
        runtimeState.updateMemoryCount(
            count = activeCount,
            limit = limit,
            unlimited = unlimited
        )
    }

    private fun syncUiState(
        overridePhase: WatchPhase? = null,
        customDetail: String? = null
    ) {
        val s = AppI18n.current
        val phase = overridePhase ?: when {
            isBusy -> WatchPhase.THINKING
            circuitBreakerTripped -> WatchPhase.CIRCUIT_BROKEN
            autoWatchEnabled && suspendReasons.isNotEmpty() -> WatchPhase.PAUSED
            autoWatchEnabled -> WatchPhase.WATCHING
            screenCaptureEngine.isActive() -> WatchPhase.PAUSED
            else -> WatchPhase.IDLE
        }

        val detail = customDetail ?: when (phase) {
            WatchPhase.WATCHING -> s.watchDetailWatchingFmt(latestBrainSettings.intervalSec)
            WatchPhase.CAPTURING -> s.watchDetailCapturing
            WatchPhase.THINKING -> s.watchDetailThinking
            WatchPhase.SPEAKING -> s.watchDetailSpeaking
            WatchPhase.CIRCUIT_BROKEN -> s.watchDetailCircuitBrokenFmt(latestBrainSettings.maxConsecutiveErrors)
            WatchPhase.PAUSED -> when {
                SUSPEND_REASON_SCREEN_OFF in suspendReasons -> s.watchDetailPausedScreenOff
                suspendReasons.isNotEmpty() -> s.watchDetailPausedInteractive
                else -> s.watchDetailPaused
            }
            WatchPhase.IDLE -> if (runtimeState.state.value.isServiceRunning) {
                s.watchDetailIdleRunning
            } else {
                s.watchDetailIdleStopped
            }
        }

        runtimeState.updateWatchRuntime(
            autoWatchEnabled = autoWatchEnabled,
            phase = phase,
            detail = detail,
            isBusy = isBusy,
            consecutiveErrors = consecutiveAutoErrors,
            circuitBreakerTripped = circuitBreakerTripped
        )
        delegate?.onWatchStateUpdated()
    }
}
