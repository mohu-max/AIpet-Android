package com.aipet.android.pet

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Rect
import android.os.PowerManager
import com.aipet.android.brain.BrainClient
import com.aipet.android.brain.BrainResult
import com.aipet.android.capture.ScreenCaptureEngine
import com.aipet.android.data.BrainSettings
import com.aipet.android.data.MemoryEntry
import com.aipet.android.data.SettingsRepository
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.WatchPhase
import com.aipet.android.monitor.AppLogger
import com.aipet.android.monitor.TokenTracker
import com.aipet.android.monitor.TokenUsage
import com.aipet.android.tts.TtsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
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
    }

    interface OverlayDelegate {
        fun getExcludeRects(): List<Rect>
        fun isPetVisible(): Boolean
        fun onPetMoodChanged(mood: String) // "idle" | "think" | "talk" | "happy" | "tease" | "shock"
        fun showBubbleText(text: String)
        fun scheduleBubbleAutoHide()
        fun fadeOutBubbleNow()
        fun onWatchStateUpdated()
        fun showCircuitBreakerAlert(message: String)
    }

    private data class QueuedChat(
        val userText: String,
        val attachScreenshot: Boolean
    )

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var delegate: OverlayDelegate? = null
    private var latestBrainSettings: BrainSettings = BrainSettings()

    private var autoWatchEnabled: Boolean = false
    private var autoWatchBeforeHide: Boolean? = null
    private var isBusy: Boolean = false
    private var currentTaskIsAutoWatch: Boolean = false
    private var consecutiveAutoErrors: Int = 0
    private var circuitBreakerTripped: Boolean = false

    private val suspendReasons: MutableSet<String> = mutableSetOf()
    private val memoryQueue: ArrayDeque<MemoryEntry> = ArrayDeque()
    private val pendingChats: ArrayDeque<QueuedChat> = ArrayDeque()

    private var timerJob: Job? = null
    private var activeTaskJob: Job? = null
    private var visionTestJob: Job? = null
    private var pendingVisionDraft: BrainSettings? = null

    fun setPendingVisionDraft(draft: BrainSettings?) {
        pendingVisionDraft = draft
    }

    init {
        scope.launch {
            settingsRepository.settingsFlow.collect { appSettings ->
                val prevInterval = latestBrainSettings.intervalSec
                latestBrainSettings = appSettings.brain
                syncMemoryBadge()
                if (autoWatchEnabled && !isBusy && prevInterval != appSettings.brain.intervalSec) {
                    scheduleNextTick()
                }
            }
        }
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
     * 手机熄屏：立即挂起自动看屏并取消在途自动看屏任务，杜绝熄屏截黑屏浪费 Token。
     */
    fun onScreenOff() {
        val newlyAdded = suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
        cancelTimer()
        if (isBusy && currentTaskIsAutoWatch) {
            activeTaskJob?.cancel()
            activeTaskJob = null
            ttsManager.stopSpeaking()
            isBusy = false
            currentTaskIsAutoWatch = false
            delegate?.onPetMoodChanged("idle")
        }
        if (newlyAdded && autoWatchEnabled) {
            AppLogger.i("屏幕已熄灭，自动看屏已暂停（亮屏解锁后自动恢复）")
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
        autoWatchBeforeHide = autoWatchEnabled
        if (autoWatchEnabled) {
            autoWatchEnabled = false
            cancelTimer()
        }
        activeTaskJob?.cancel()
        activeTaskJob = null
        ttsManager.stopSpeaking()
        isBusy = false
        currentTaskIsAutoWatch = false
        AppLogger.i("悬浮小人已隐藏进通知栏，当前播报与自动看屏已暂停")
        syncUiState()
    }

    fun onPetShown() {
        val prev = autoWatchBeforeHide
        autoWatchBeforeHide = null
        if (prev == true && screenCaptureEngine.isActive() && latestBrainSettings.apiKey.isNotBlank()) {
            autoWatchEnabled = true
            consecutiveAutoErrors = 0
            circuitBreakerTripped = false
            scheduleNextTick()
            AppLogger.i("悬浮小人已恢复显示，自动看屏已恢复")
        } else {
            AppLogger.i("悬浮小人已恢复显示")
        }
        syncUiState()
    }

    fun onScreenProjectionStopped() {
        autoWatchEnabled = false
        autoWatchBeforeHide = null
        cancelTimer()
        activeTaskJob?.cancel()
        activeTaskJob = null
        ttsManager.stopSpeaking()
        isBusy = false
        currentTaskIsAutoWatch = false
        runtimeState.setScreenCapturePermission(false)
        AppLogger.w("系统屏幕共享已停止，自动看屏已安全关闭")
        runtimeState.postNotice("系统屏幕共享已停止，自动看屏已安全关闭。")
        syncUiState(customDetail = "屏幕共享已停止")
    }

    fun setAutoWatch(enabled: Boolean) {
        if (enabled) {
            if (!screenCaptureEngine.isActive()) {
                runtimeState.postNotice("尚未获取屏幕共享授权，无法开启自动看屏。")
                syncUiState()
                return
            }
            if (latestBrainSettings.apiKey.isBlank()) {
                runtimeState.postNotice("请先在「大脑」页面填写 API Key 后再开启自动看屏。")
                syncUiState(customDetail = "待填写 API Key")
                return
            }
            autoWatchEnabled = true
            consecutiveAutoErrors = 0
            circuitBreakerTripped = false
            screenCaptureEngine.resetDiffHistory()
            if (isScreenInteractiveAndUnlocked()) {
                suspendReasons.remove(SUSPEND_REASON_SCREEN_OFF)
            } else {
                suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
            }
            scheduleNextTick()
            AppLogger.i("已开启自动看屏（间隔 ${latestBrainSettings.intervalSec}s，阈值 ${latestBrainSettings.diffThreshold}%）")
            runtimeState.postNotice("已开启自动看屏（每 ${latestBrainSettings.intervalSec} 秒检测一次）")
        } else {
            autoWatchEnabled = false
            circuitBreakerTripped = false
            cancelTimer()
            if (isBusy) {
                activeTaskJob?.cancel()
                activeTaskJob = null
                ttsManager.stopSpeaking()
                isBusy = false
                currentTaskIsAutoWatch = false
                delegate?.onPetMoodChanged("idle")
            }
            AppLogger.i("已暂停自动看屏")
            runtimeState.postNotice("已暂停自动看屏")
        }
        syncUiState()
    }

    fun triggerManualRoast() {
        if (!screenCaptureEngine.isActive()) {
            runtimeState.postNotice("尚未获取屏幕共享授权，无法看屏吐槽。")
            return
        }
        if (latestBrainSettings.apiKey.isBlank()) {
            runtimeState.postNotice("请先在「大脑」页面填写 API Key。")
            return
        }
        if (isBusy) {
            runtimeState.postNotice("桌宠正在思考或说话中，请稍候再试~")
            return
        }
        startRoastCycle(force = true)
    }

    fun submitUserChat(userText: String, attachScreenshot: Boolean) {
        val clean = userText.trim()
        if (clean.isEmpty()) return
        if (latestBrainSettings.apiKey.isBlank()) {
            runtimeState.postNotice("请先在「大脑」页面填写 API Key 才能对话。")
            return
        }
        val canAttach = attachScreenshot && screenCaptureEngine.isActive()
        cancelTimer()

        AppLogger.chat("用户${if (canAttach) "（附带截屏）" else "（纯文本）"}：$clean")
        if (isBusy) {
            pendingChats.addLast(QueuedChat(clean, canAttach))
            runtimeState.postNotice("桌宠正忙，已将你的消息加入优先回复队列（第 ${pendingChats.size} 条）")
            return
        }
        startChatCycle(QueuedChat(clean, canAttach))
    }

    fun clearMemory() {
        memoryQueue.clear()
        syncMemoryBadge()
        AppLogger.i("已清空短期交互记忆队列")
        runtimeState.postNotice("已清空短期交互记忆，接下来将开启全新话题。")
    }

    fun runTestVision(draftOverride: BrainSettings? = null) {
        if (visionTestJob?.isActive == true) return
        if (!screenCaptureEngine.isActive()) {
            runtimeState.updateVisionTest(
                VisionTestUiState(
                    isRunning = false,
                    summary = "测试失败：尚未授予屏幕共享权限。",
                    isError = true
                )
            )
            return
        }

        visionTestJob = scope.launch {
            runtimeState.updateVisionTest(
                VisionTestUiState(isRunning = true, summary = "正在截取当前屏幕并请求大模型识图...", isError = false)
            )
            try {
                val cfg = draftOverride ?: pendingVisionDraft ?: settingsRepository.getSnapshot().brain
                pendingVisionDraft = null
                if (cfg.apiKey.isBlank()) {
                    throw IllegalArgumentException("请先填写 API Key。")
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: e.javaClass.simpleName
                AppLogger.e("测试识图失败：$msg")
                runtimeState.updateVisionTest(
                    VisionTestUiState(
                        isRunning = false,
                        summary = "测试识图失败：$msg",
                        isError = true
                    )
                )
            }
        }
    }

    fun stopAllAndReset(keepMemory: Boolean = false) {
        cancelTimer()
        activeTaskJob?.cancel()
        activeTaskJob = null
        visionTestJob?.cancel()
        visionTestJob = null
        ttsManager.stopSpeaking()
        pendingChats.clear()
        suspendReasons.clear()
        autoWatchEnabled = false
        autoWatchBeforeHide = null
        isBusy = false
        currentTaskIsAutoWatch = false
        consecutiveAutoErrors = 0
        circuitBreakerTripped = false
        if (!keepMemory) {
            memoryQueue.clear()
            syncMemoryBadge()
        }
    }

    // ---------------------- Core Pipeline Implementations ----------------------

    private fun startRoastCycle(force: Boolean) {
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
        isBusy = true
        currentTaskIsAutoWatch = isAuto

        activeTaskJob = scope.launch {
            var completedSuccessfully = false
            var failedErrorMsg: String? = null

            try {
                if (isAuto && !isScreenInteractiveAndUnlocked()) {
                    suspendReasons.add(SUSPEND_REASON_SCREEN_OFF)
                    return@launch
                }

                val cfg = settingsRepository.getSnapshot().brain
                latestBrainSettings = cfg

                syncUiState(
                    overridePhase = WatchPhase.CAPTURING,
                    customDetail = if (force) "正在看屏截屏..." else "正在检测画面变化..."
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
                    customDetail = "大脑识图思考中..."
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedErrorMsg = e.localizedMessage ?: e.javaClass.simpleName
                AppLogger.e("${if (force) "手动看屏" else "自动看屏"}失败：$failedErrorMsg")
                if (!isAuto) {
                    val shortMsg = failedErrorMsg.lines().firstOrNull().orEmpty().take(90)
                    runtimeState.postNotice("看屏吐槽失败：$shortMsg")
                    delegate?.showBubbleText("呜哇，刚刚脑子卡壳啦：$shortMsg")
                    delegate?.scheduleBubbleAutoHide()
                }
            } finally {
                isBusy = false
                currentTaskIsAutoWatch = false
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

    private fun startChatCycle(chat: QueuedChat) {
        if (isBusy) return
        cancelTimer()
        isBusy = true
        currentTaskIsAutoWatch = false

        activeTaskJob = scope.launch {
            try {
                val cfg = settingsRepository.getSnapshot().brain
                latestBrainSettings = cfg

                var imgB64: String? = null
                if (chat.attachScreenshot && screenCaptureEngine.isActive()) {
                    syncUiState(
                        overridePhase = WatchPhase.CAPTURING,
                        customDetail = "正在附带当前屏幕截图..."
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
                    customDetail = "桌宠思考回复中..."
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: e.javaClass.simpleName
                val shortMsg = msg.lines().firstOrNull().orEmpty().take(90)
                AppLogger.e("主动对话失败：$msg")
                runtimeState.postNotice("主动对话失败：$shortMsg")
                delegate?.showBubbleText("回复出错啦：$shortMsg")
                delegate?.scheduleBubbleAutoHide()
            } finally {
                isBusy = false
                currentTaskIsAutoWatch = false
                delegate?.onPetMoodChanged("idle")
                if (!maybeDispatchNextChat()) {
                    syncUiState()
                    scheduleNextTick()
                }
            }
        }
    }

    private suspend fun speakResultAndWait(result: BrainResult) {
        val text = result.text.trim()
        if (text.isEmpty()) return

        val voiceCfg = settingsRepository.getSnapshot().voice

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
                customDetail = "纯气泡展示中（静音）"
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
                customDetail = "语音合成中..."
            )
        }

        try {
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation {
                    ttsManager.stopSpeaking()
                }
                ttsManager.speak(
                    text = text,
                    emotion = result.emotion,
                    voiceConfigOverride = voiceCfg,
                    onStart = {
                        runtimeState.setLastBubbleText(text)
                        runtimeState.setSpeaking(true)
                        delegate?.onPetMoodChanged(result.action)
                        delegate?.showBubbleText(text)
                        syncUiState(
                            overridePhase = WatchPhase.SPEAKING,
                            customDetail = "语音播报中..."
                        )
                    },
                    onComplete = {
                        if (cont.isActive) {
                            cont.resume(Unit)
                        }
                    },
                    onError = { errMsg ->
                        runtimeState.postNotice("语音合成异常（已降级展示气泡）：${errMsg.take(70)}")
                    }
                )
            }
        } finally {
            runtimeState.setSpeaking(false)
            delegate?.onPetMoodChanged("idle")
            delegate?.scheduleBubbleAutoHide()
        }
    }

    private fun handleAutoWatchError(errorMsg: String) {
        consecutiveAutoErrors++
        val limit = latestBrainSettings.maxConsecutiveErrors.coerceAtLeast(1)
        val shortErr = errorMsg.lines().firstOrNull().orEmpty().take(80)

        if (consecutiveAutoErrors < limit) {
            val warnText = "自动看屏连续失败 $consecutiveAutoErrors/$limit 次（满 $limit 次将自动熔断暂停）：$shortErr"
            AppLogger.w(warnText)
            runtimeState.postNotice(warnText)
            return
        }

        autoWatchEnabled = false
        circuitBreakerTripped = true
        cancelTimer()

        val alertMsg = "自动看屏连续报错 $limit 次，已自动熔断暂停以防风控（$shortErr）"
        AppLogger.w(alertMsg)
        runtimeState.postNotice(alertMsg)
        delegate?.showBubbleText("⚠️ 连续报错 $limit 次，我先暂停看屏休息一下哦~")
        delegate?.scheduleBubbleAutoHide()
        delegate?.showCircuitBreakerAlert(alertMsg)
        syncUiState(
            overridePhase = WatchPhase.CIRCUIT_BROKEN,
            customDetail = "连错 $limit 次已熔断暂停"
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

    private fun appendMemory(entry: MemoryEntry) {
        if (entry.assistantText.isBlank()) return
        memoryQueue.addLast(entry)
        syncMemoryBadge()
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
        val phase = overridePhase ?: when {
            isBusy -> WatchPhase.THINKING
            circuitBreakerTripped -> WatchPhase.CIRCUIT_BROKEN
            autoWatchEnabled && suspendReasons.isNotEmpty() -> WatchPhase.PAUSED
            autoWatchEnabled -> WatchPhase.WATCHING
            screenCaptureEngine.isActive() -> WatchPhase.PAUSED
            else -> WatchPhase.IDLE
        }

        val detail = customDetail ?: when (phase) {
            WatchPhase.WATCHING -> "自动看屏中 · 每 ${latestBrainSettings.intervalSec}s 检测"
            WatchPhase.CAPTURING -> "正在截屏检测..."
            WatchPhase.THINKING -> "大脑思考中..."
            WatchPhase.SPEAKING -> "语音播报中..."
            WatchPhase.CIRCUIT_BROKEN -> "连续报错 ${latestBrainSettings.maxConsecutiveErrors} 次已熔断暂停"
            WatchPhase.PAUSED -> when {
                SUSPEND_REASON_SCREEN_OFF in suspendReasons -> "熄屏/锁屏中已暂停（解锁自动恢复）"
                suspendReasons.isNotEmpty() -> "交互中临时挂起（关闭弹窗自动恢复）"
                else -> "自动看屏已暂停"
            }
            WatchPhase.IDLE -> if (runtimeState.state.value.isServiceRunning) {
                "桌宠待机中（未开启自动看屏）"
            } else {
                "悬浮桌宠未启动"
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
