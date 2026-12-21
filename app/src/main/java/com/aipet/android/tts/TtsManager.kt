package com.aipet.android.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.aipet.android.data.OpenAiTtsChannel
import com.aipet.android.data.TtsBackend
import com.aipet.android.data.VoiceSettings
import com.aipet.android.monitor.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.EOFException
import java.io.File
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class TtsEngineItem(
    val packageName: String,
    val label: String,
    val isDefault: Boolean = false
)

data class TtsVoiceItem(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isOffline: Boolean
)

data class TtsUiState(
    val isReady: Boolean = false,
    val isInitializing: Boolean = true,
    val statusMessage: String = "正在初始化系统语音引擎...",
    val engines: List<TtsEngineItem> = emptyList(),
    val selectedEnginePackage: String = "",
    val voices: List<TtsVoiceItem> = emptyList(),
    val selectedVoiceName: String = "",
    val speechRate: Float = 1.0f,
    val volume: Float = 1.0f,
    val isSpeaking: Boolean = false,
    val isSynthesizing: Boolean = false
)

/**
 * 统一语音合成与播放管理器（支持 Android 系统原生离线 TTS 与 OpenAI 兼容 TTS API 共存）：
 * - 全局语音开关关闭时进入静音模式：跳过合成，气泡立弹后按阅读时长回调完成；
 * - 独立音量滑块（0%~100%）同时作用于原生 TTS 与 OpenAI TTS 的 MediaPlayer 播放；
 * - OpenAI TTS 合成写入 cacheDir 临时文件，播完/出错/停止/暂停时立刻 release() 并删除临时文件（零垃圾残留）。
 */
class TtsManager(private val context: Context) {

    companion object {
        private const val MEDIA_PREPARE_TIMEOUT_MS = 15_000L
        private const val MEDIA_PLAY_SAFETY_BUFFER_MS = 15_000L
        private const val MEDIA_PLAY_MAX_TIMEOUT_MS = 180_000L
        private const val SYSTEM_TTS_SAFETY_BUFFER_MS = 20_000L
        private const val SYSTEM_TTS_MAX_TIMEOUT_MS = 90_000L
        private const val TTS_RECONNECT_COOLDOWN_MS = 10_000L

        /**
         * 纯气泡静音模式阅读友好停留时长：clamp(3.5s + 字数 * 0.12s, 4s, 10s)
         */
        fun computeBubbleReadingDurationMs(text: String): Long {
            val len = text.trim().length
            return (3500L + len * 120L).coerceIn(4000L, 10000L)
        }

        /**
         * 系统原生 TTS 等待回调硬超时：按字数与语速估算时长 + 20 秒缓冲，上限 90 秒。
         */
        fun computeSystemTtsTimeoutMs(text: String, speechRate: Float): Long {
            val charsPerSec = 3.5f * speechRate.coerceIn(0.5f, 2.0f)
            val estimatedMs = ((text.trim().length / charsPerSec) * 1000f).toLong()
            return (estimatedMs + SYSTEM_TTS_SAFETY_BUFFER_MS).coerceIn(25_000L, SYSTEM_TTS_MAX_TIMEOUT_MS)
        }

        /**
         * MediaPlayer 播放等待硬超时：音频时长 + 15 秒缓冲，上限 180 秒。
         */
        fun computeMediaPlayTimeoutMs(durationMs: Int, fallbackText: String): Long {
            val baseMs = if (durationMs > 0) {
                durationMs.toLong()
            } else {
                fallbackText.trim().length * 350L
            }
            return (baseMs + MEDIA_PLAY_SAFETY_BUFFER_MS).coerceIn(20_000L, MEDIA_PLAY_MAX_TIMEOUT_MS)
        }
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val openAiClient = OpenAiTtsClient()

    private val audioFocusLock = Any()
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var hasLegacyAudioFocus = false
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener {
        // Transient duck playback: no-op on transient focus changes
    }

    private var tts: TextToSpeech? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var pendingVoiceName: String = ""
    private var lastRequestedEnginePackage: String = ""
    private var lastReconnectAttemptMs: Long = 0L

    @Volatile
    private var latestVoiceSettings: VoiceSettings = VoiceSettings()

    @Volatile
    private var pendingTestDraft: VoiceSettings? = null

    fun setPendingTestDraft(draft: VoiceSettings?) {
        pendingTestDraft = draft
    }

    fun consumePendingTestDraft(): VoiceSettings? {
        val d = pendingTestDraft
        pendingTestDraft = null
        return d
    }

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null
    @Volatile
    private var activeTempFile: File? = null
    private var activeOpenAiJob: Job? = null
    private var activeSilentJob: Job? = null
    private var activeSystemTimeoutJob: Job? = null
    private var activeMediaTimeoutJob: Job? = null
    private var activeOnComplete: (() -> Unit)? = null
    private val sessionSeq = AtomicLong(0L)

    private data class SpeakCallbacks(
        val onStart: (() -> Unit)?,
        val onComplete: (() -> Unit)?,
        val onError: ((String) -> Unit)? = null
    )

    private val callbacksMap = ConcurrentHashMap<String, SpeakCallbacks>()

    private val _state = MutableStateFlow(TtsUiState())
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    init {
        cleanupStaleTempFiles()
    }

    fun updateVoiceSettings(voiceSettings: VoiceSettings) {
        latestVoiceSettings = voiceSettings
        val clampedVol = voiceSettings.volume.coerceIn(0.0f, 1.0f)
        _state.update {
            it.copy(
                volume = clampedVol,
                speechRate = voiceSettings.systemSpeechRate.coerceIn(0.5f, 2.0f)
            )
        }
        runCatching {
            activeMediaPlayer?.setVolume(clampedVol, clampedVol)
        }
    }

    fun initialize(
        preferredEnginePackage: String = "",
        preferredVoiceName: String = "",
        speechRate: Float = 1.0f,
        volume: Float = 1.0f,
        notifyPendingOnReset: Boolean = true
    ) {
        lastRequestedEnginePackage = preferredEnginePackage
        pendingVoiceName = preferredVoiceName
        _state.update {
            it.copy(
                isInitializing = true,
                isReady = false,
                selectedEnginePackage = preferredEnginePackage,
                selectedVoiceName = preferredVoiceName,
                speechRate = speechRate.coerceIn(0.5f, 2.0f),
                volume = volume.coerceIn(0.0f, 1.0f),
                statusMessage = "正在连接语音引擎..."
            )
        }

        shutdownNativeTtsInternal(notifyPendingComplete = notifyPendingOnReset)

        val listener = TextToSpeech.OnInitListener { status ->
            mainHandler.post {
                onTtsInitialized(status, preferredEnginePackage)
            }
        }

        tts = try {
            if (preferredEnginePackage.isNotBlank()) {
                TextToSpeech(appContext, listener, preferredEnginePackage)
            } else {
                TextToSpeech(appContext, listener)
            }
        } catch (e: Exception) {
            AppLogger.e("系统 TTS 初始化异常：${e.localizedMessage ?: e.javaClass.simpleName}")
            _state.update {
                it.copy(
                    isReady = false,
                    isInitializing = false,
                    statusMessage = "语音引擎初始化异常：${e.localizedMessage ?: "未知错误"}"
                )
            }
            null
        }
    }

    private fun tryReconnectSystemTts(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastReconnectAttemptMs < TTS_RECONNECT_COOLDOWN_MS) {
            AppLogger.w("系统 TTS 异常（$reason），但距离上次重连不足 ${TTS_RECONNECT_COOLDOWN_MS / 1000}s，暂跳过重复初始化")
            return
        }
        lastReconnectAttemptMs = now
        val cur = _state.value
        val enginePkg = lastRequestedEnginePackage.ifBlank { cur.selectedEnginePackage }
        val voiceName = pendingVoiceName.ifBlank { cur.selectedVoiceName }
        AppLogger.w("检测到系统 TTS 异常（$reason），正在自动重新初始化引擎...")
        initialize(
            preferredEnginePackage = enginePkg,
            preferredVoiceName = voiceName,
            speechRate = cur.speechRate,
            volume = cur.volume,
            notifyPendingOnReset = false
        )
    }

    private fun onTtsInitialized(status: Int, requestedEngine: String) {
        val instance = tts ?: return

        val defaultPkg = runCatching { instance.defaultEngine }.getOrNull().orEmpty()
        val rawEngines = runCatching { instance.engines }.getOrDefault(emptyList())
        val engineItems = rawEngines
            .map { info ->
                TtsEngineItem(
                    packageName = info.name,
                    label = info.label.ifBlank { info.name },
                    isDefault = info.name == defaultPkg
                )
            }
            .sortedWith(compareByDescending<TtsEngineItem> { it.isDefault }.thenBy { it.label })

        val activeEngine = requestedEngine.ifBlank { defaultPkg }

        if (status != TextToSpeech.SUCCESS) {
            AppLogger.w("系统离线 TTS 引擎初始化失败（status=$status）")
            _state.update {
                it.copy(
                    isReady = false,
                    isInitializing = false,
                    engines = engineItems,
                    selectedEnginePackage = activeEngine,
                    voices = emptyList(),
                    statusMessage = "当前语音引擎不可用，请切换其他离线引擎或在系统设置中安装语音包"
                )
            }
            return
        }

        instance.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post {
                    _state.update { it.copy(isSpeaking = true, isSynthesizing = false) }
                    utteranceId?.let { callbacksMap[it]?.onStart?.invoke() }
                }
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    val cb = utteranceId?.let { callbacksMap.remove(it) }
                    if (cb != null) {
                        cancelSystemTimeoutJob()
                        activeOnComplete = null
                        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                        cb.onComplete?.invoke()
                    }
                }
            }

            @Deprecated("Deprecated in Android API")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    val cb = utteranceId?.let { callbacksMap.remove(it) }
                    if (cb != null) {
                        cancelSystemTimeoutJob()
                        activeOnComplete = null
                        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                        cb.onError?.invoke("系统 TTS 朗读异常")
                        cb.onComplete?.invoke()
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.post {
                    AppLogger.w("系统 TTS 朗读出错（code=$errorCode）")
                    val cb = utteranceId?.let { callbacksMap.remove(it) }
                    if (cb != null) {
                        cancelSystemTimeoutJob()
                        activeOnComplete = null
                        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                        cb.onError?.invoke("系统 TTS 朗读出错（code=$errorCode）")
                        cb.onComplete?.invoke()
                    }
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                mainHandler.post {
                    val cb = utteranceId?.let { callbacksMap.remove(it) }
                    if (cb != null) {
                        cancelSystemTimeoutJob()
                        activeOnComplete = null
                        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                        cb.onComplete?.invoke()
                    }
                }
            }
        })

        val zhResult = runCatching { instance.setLanguage(Locale.SIMPLIFIED_CHINESE) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (zhResult == TextToSpeech.LANG_MISSING_DATA || zhResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { instance.setLanguage(Locale.getDefault()) }
        }

        val rawVoices = runCatching { instance.voices }.getOrNull().orEmpty()
        voiceMap = rawVoices.associateBy { it.name }

        val sortedVoices = rawVoices
            .filter { it.locale != null }
            .sortedWith(
                compareByDescending<Voice> { it.locale.language.equals("zh", ignoreCase = true) }
                    .thenByDescending { !it.isNetworkConnectionRequired }
                    .thenBy { it.locale.displayName }
                    .thenBy { it.name }
            )
            .map { voice ->
                val locale = voice.locale
                val langLabel = locale.getDisplayName(Locale.SIMPLIFIED_CHINESE).ifBlank { locale.toLanguageTag() }
                val shortId = voice.name.substringAfterLast('#').substringAfterLast('-').take(24)
                val tag = if (voice.isNetworkConnectionRequired) "在线" else "离线"
                TtsVoiceItem(
                    name = voice.name,
                    displayLabel = "$langLabel · $shortId ($tag)",
                    localeTag = locale.toLanguageTag(),
                    isOffline = !voice.isNetworkConnectionRequired
                )
            }

        val chosenVoiceName = when {
            pendingVoiceName.isNotBlank() && voiceMap.containsKey(pendingVoiceName) -> pendingVoiceName
            else -> {
                val bestZhOffline = sortedVoices.firstOrNull {
                    it.localeTag.startsWith("zh", ignoreCase = true) && it.isOffline
                }
                bestZhOffline?.name ?: runCatching { instance.voice?.name }.getOrNull().orEmpty()
            }
        }

        if (chosenVoiceName.isNotBlank()) {
            voiceMap[chosenVoiceName]?.let { v ->
                runCatching { instance.voice = v }
            }
        }

        instance.setSpeechRate(_state.value.speechRate)

        val activeEngineLabel = engineItems.firstOrNull { it.packageName == activeEngine }?.label
            ?: activeEngine.ifBlank { "系统默认引擎" }

        AppLogger.tts("系统离线 TTS 就绪：$activeEngineLabel（${sortedVoices.size} 个音色）")

        _state.update {
            it.copy(
                isReady = true,
                isInitializing = false,
                engines = engineItems,
                selectedEnginePackage = activeEngine,
                voices = sortedVoices,
                selectedVoiceName = chosenVoiceName,
                statusMessage = "已就绪 · $activeEngineLabel（检测到 ${sortedVoices.size} 个音色）"
            )
        }
    }

    fun switchEngine(enginePackage: String) {
        initialize(
            preferredEnginePackage = enginePackage,
            preferredVoiceName = "",
            speechRate = _state.value.speechRate,
            volume = _state.value.volume
        )
    }

    fun selectVoice(voiceName: String) {
        pendingVoiceName = voiceName
        val voice = voiceMap[voiceName]
        if (voice != null) {
            runCatching { tts?.voice = voice }
        }
        _state.update { it.copy(selectedVoiceName = voiceName) }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.5f, 2.0f)
        runCatching { tts?.setSpeechRate(clamped) }
        _state.update { it.copy(speechRate = clamped) }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0.0f, 1.0f)
        latestVoiceSettings = latestVoiceSettings.copy(volume = clamped)
        runCatching { activeMediaPlayer?.setVolume(clamped, clamped) }
        _state.update { it.copy(volume = clamped) }
    }

    fun refresh() {
        val cur = _state.value
        initialize(
            preferredEnginePackage = cur.selectedEnginePackage,
            preferredVoiceName = cur.selectedVoiceName,
            speechRate = cur.speechRate,
            volume = cur.volume
        )
    }

    /**
     * 统一朗读入口：
     * - 静音模式（ttsEnabled=false）：跳过语音合成，立刻回调 onStart 弹出气泡，等待阅读时长后回调 onComplete；
     * - 系统原生离线 TTS：使用 TextToSpeech 朗读；
     * - OpenAI 兼容 TTS：先调用 /audio/speech 合成临时音频，音频就绪开始播放的瞬间回调 onStart（气泡与声音严格同步），
     *   播完/出错/中断立刻 release() 并删除 cacheDir 临时文件。
     */
    fun speak(
        text: String,
        emotion: String = "",
        voiceConfigOverride: VoiceSettings? = null,
        hiddenMode: Boolean = false,
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            mainHandler.post { onComplete?.invoke() }
            return false
        }

        // Stop any previous playback / synthesis cleanly & release any waiting caller so busy lock never deadlocks
        stopSpeakingInternal(notifyPreviousComplete = true)

        val started = AtomicBoolean(false)
        val safeOnStart: (() -> Unit)? = if (onStart != null) {
            {
                if (started.compareAndSet(false, true)) {
                    onStart()
                }
            }
        } else null

        val completed = AtomicBoolean(false)
        val safeOnComplete: (() -> Unit)? = if (onComplete != null) {
            {
                if (completed.compareAndSet(false, true)) {
                    onComplete()
                }
            }
        } else null

        val cfg = voiceConfigOverride ?: latestVoiceSettings
        val mySeq = sessionSeq.incrementAndGet()
        activeOnComplete = safeOnComplete

        // 1. Silent mode (TTS disabled)
        if (!cfg.ttsEnabled) {
            val readMs = computeBubbleReadingDurationMs(cleanText)
            AppLogger.tts("纯气泡静音模式：跳过语音合成，直接弹出气泡（${cleanText.length} 字，停留 ${String.format(Locale.US, "%.1f", readMs / 1000.0)}s）")
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != mySeq) return@launch
                safeOnStart?.invoke()
                delay(readMs)
                if (sessionSeq.get() == mySeq) {
                    activeOnComplete = null
                    safeOnComplete?.invoke()
                }
            }
            return true
        }

        // 2. OpenAI-compatible TTS backend
        if (cfg.backend == TtsBackend.OPENAI) {
            speakWithOpenAi(
                seq = mySeq,
                text = cleanText,
                emotion = emotion,
                cfg = cfg,
                hiddenMode = hiddenMode,
                onStart = safeOnStart,
                onComplete = safeOnComplete,
                onError = onError
            )
            return true
        }

        // 3. System native offline TTS backend
        return speakWithSystemTts(
            seq = mySeq,
            cleanText = cleanText,
            volume = cfg.volume.coerceIn(0f, 1f),
            speechRate = cfg.systemSpeechRate.coerceIn(0.5f, 2.0f),
            hiddenMode = hiddenMode,
            onStart = safeOnStart,
            onComplete = safeOnComplete,
            onError = onError
        )
    }

    private fun speakWithSystemTts(
        seq: Long,
        cleanText: String,
        volume: Float,
        speechRate: Float,
        hiddenMode: Boolean,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?,
        onError: ((String) -> Unit)?
    ): Boolean {
        val instance = tts
        val cur = _state.value
        if (instance == null || !cur.isReady) {
            val msg = "系统离线 TTS 未就绪"
            if (hiddenMode) {
                AppLogger.e("隐藏模式系统离线 TTS 不可用，禁止气泡假成功兜底")
            } else {
                AppLogger.w("系统离线 TTS 未就绪，仅以气泡展示台词")
            }
            if (!cur.isInitializing) {
                tryReconnectSystemTts("引擎未就绪或已断连")
            }
            if (hiddenMode) {
                onError?.invoke(msg)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                }
                mainHandler.post { onComplete?.invoke() }
                return false
            }
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != seq) return@launch
                onStart?.invoke()
                val fallbackDurationMs = (cleanText.length * 160L).coerceIn(1600L, 5000L)
                delay(fallbackDurationMs)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }
            return false
        }

        val utteranceId = UUID.randomUUID().toString()
        callbacksMap[utteranceId] = SpeakCallbacks(onStart, onComplete, onError)

        runCatching { instance.setSpeechRate(speechRate) }
        if (cur.selectedVoiceName.isNotBlank()) {
            voiceMap[cur.selectedVoiceName]?.let { v ->
                runCatching { instance.voice = v }
            }
        }

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }

        AppLogger.tts("系统原生 TTS 朗读（语速 ${String.format(Locale.US, "%.2fx", speechRate)}，音量 ${(volume * 100).toInt()}%）")
        val result = runCatching {
            instance.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)

        if (result == TextToSpeech.ERROR) {
            callbacksMap.remove(utteranceId)
            AppLogger.e("系统 TTS speak() 返回 ERROR，已触发自动重连${if (hiddenMode) "（隐藏模式不上报假成功）" else "并降级为气泡展示"}")
            tryReconnectSystemTts("speak() 返回 ERROR")
            if (hiddenMode) {
                onError?.invoke("系统 TTS 调用失败（ERROR）")
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                }
                mainHandler.post { onComplete?.invoke() }
                return false
            }
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != seq) return@launch
                onStart?.invoke()
                val fallbackDurationMs = (cleanText.length * 160L).coerceIn(1600L, 5000L)
                delay(fallbackDurationMs)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }
            return false
        }

        val hardTimeoutMs = computeSystemTtsTimeoutMs(cleanText, speechRate)
        cancelSystemTimeoutJob()
        activeSystemTimeoutJob = scope.launch {
            delay(hardTimeoutMs)
            val cb = callbacksMap.remove(utteranceId) ?: return@launch
            if (sessionSeq.get() != seq) {
                cb.onComplete?.invoke()
                return@launch
            }
            AppLogger.w("系统 TTS 等待 UtteranceProgressListener 回调超时（>${hardTimeoutMs / 1000}s），强制释放播报锁并尝试重连引擎")
            runCatching { tts?.stop() }
            activeOnComplete = null
            _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
            tryReconnectSystemTts("UtteranceProgressListener 等待超时")
            if (hiddenMode) {
                cb.onError?.invoke("系统 TTS 朗读超时")
            } else {
                cb.onStart?.invoke()
            }
            cb.onComplete?.invoke()
        }
        return true
    }

    private fun classifyTtsError(e: Throwable): String {
        var cur: Throwable? = e
        while (cur != null) {
            when (cur) {
                is SocketTimeoutException -> return "请求超时"
                is ConnectException -> return "连接被拒绝/服务未启动"
                is UnknownHostException -> return "域名或主机不可达"
                is SocketException, is EOFException -> return "网络连接中断"
            }
            cur = cur.cause
        }
        val msg = e.localizedMessage.orEmpty()
        return when {
            "HTTP 401" in msg || "HTTP 403" in msg -> "鉴权失败"
            "HTTP 404" in msg -> "接口路径不存在"
            "HTTP 5" in msg -> "服务端内部错误"
            else -> e.javaClass.simpleName
        }
    }

    private fun speakWithOpenAi(
        seq: Long,
        text: String,
        emotion: String,
        cfg: VoiceSettings,
        hiddenMode: Boolean,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?,
        onError: ((String) -> Unit)?
    ) {
        activeOnComplete = onComplete
        _state.update { it.copy(isSynthesizing = true, isSpeaking = false) }

        val effectiveTimeoutSec = cfg.openAiTimeoutSec
            .coerceIn(OpenAiTtsChannel.MIN_TIMEOUT_SEC, OpenAiTtsChannel.MAX_TIMEOUT_SEC)
            .toLong()
        val reqConfig = OpenAiTtsRequestConfig(
            baseUrl = cfg.openAiBaseUrl,
            apiKey = cfg.openAiApiKey,
            model = cfg.openAiModel,
            voice = cfg.openAiVoice,
            speed = cfg.openAiSpeed,
            responseFormat = cfg.openAiFormat,
            instructionsTemplate = cfg.openAiInstructions,
            readTimeoutSec = effectiveTimeoutSec
        )

        val resolvedInstr = OpenAiTtsClient.resolveInstructions(cfg.openAiInstructions, emotion)
        AppLogger.tts(
            "OpenAI TTS 开始合成：model=${reqConfig.model}, voice=${reqConfig.voice}, " +
                "format=${reqConfig.responseFormat}, speed=${String.format(Locale.US, "%.2f", reqConfig.speed)}, " +
                "timeout=${effectiveTimeoutSec}s" +
                if (resolvedInstr.isNotEmpty()) ", instructions=\"$resolvedInstr\"" else ""
        )

        activeOpenAiJob = scope.launch {
            var synthesizedFile: File? = null
            try {
                val res = openAiClient.synthesizeToTempFile(
                    context = appContext,
                    text = text,
                    emotion = emotion,
                    config = reqConfig
                )
                synthesizedFile = res.audioFile

                if (sessionSeq.get() != seq) {
                    deleteFileQuietly(res.audioFile)
                    onComplete?.invoke()
                    return@launch
                }

                AppLogger.tts(
                    "OpenAI TTS 合成完成：耗时 ${String.format(Locale.US, "%.2f", res.elapsedSec)}s，" +
                        "音频 ${String.format(Locale.US, "%.1f", res.byteSize / 1024.0)} KB，开始同步播放与冒泡"
                )

                val fileToPlay = res.audioFile
                synthesizedFile = null // ownership handed to playTempAudioFile
                playTempAudioFile(
                    seq = seq,
                    audioFile = fileToPlay,
                    fallbackText = text,
                    volume = latestVoiceSettings.volume.coerceIn(0f, 1f),
                    hiddenMode = hiddenMode,
                    onStart = onStart,
                    onComplete = onComplete,
                    onError = onError
                )
            } catch (e: CancellationException) {
                synthesizedFile?.let { deleteFileQuietly(it) }
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                throw e
            } catch (e: Throwable) {
                synthesizedFile?.let { deleteFileQuietly(it) }
                if (sessionSeq.get() != seq) {
                    onComplete?.invoke()
                    return@launch
                }
                val category = classifyTtsError(e)
                val errMsg = e.localizedMessage ?: e.javaClass.simpleName
                val fullErr = "[$category] $errMsg"
                AppLogger.e("OpenAI TTS 合成失败（$category${if (hiddenMode) " · 隐身模式" else ""}）：$errMsg")
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                onError?.invoke(fullErr)

                if (hiddenMode) {
                    // Hidden mode: NEVER fake bubble success; return immediately so coordinator counts failure & trips circuit breaker
                    if (sessionSeq.get() == seq) {
                        activeOnComplete = null
                    }
                    onComplete?.invoke()
                } else {
                    // Visible pet mode: still display bubble briefly so user sees the pet's line & busy lock never stalls
                    try {
                        onStart?.invoke()
                        val readMs = (text.length * 140L).coerceIn(1500L, 4000L)
                        delay(readMs)
                    } finally {
                        if (sessionSeq.get() == seq) {
                            activeOnComplete = null
                        }
                        onComplete?.invoke()
                    }
                }
            }
        }
    }

    private fun requestTransientAudioFocus(audioAttrs: AudioAttributes) {
        val am = audioManager ?: return
        synchronized(audioFocusLock) {
            abandonAudioFocusLocked()
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(audioAttrs)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(audioFocusChangeListener)
                        .build()
                    val granted = am.requestAudioFocus(req)
                    if (granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
                        granted == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
                    ) {
                        activeAudioFocusRequest = req
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val granted = am.requestAudioFocus(
                        audioFocusChangeListener,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                    )
                    if (granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        hasLegacyAudioFocus = true
                    }
                }
            }
        }
    }

    private fun abandonAudioFocus() {
        synchronized(audioFocusLock) {
            abandonAudioFocusLocked()
        }
    }

    private fun abandonAudioFocusLocked() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = activeAudioFocusRequest
            activeAudioFocusRequest = null
            if (req != null) {
                runCatching { am.abandonAudioFocusRequest(req) }
            }
        }
        if (hasLegacyAudioFocus) {
            hasLegacyAudioFocus = false
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(audioFocusChangeListener) }
        }
    }

    private fun playTempAudioFile(
        seq: Long,
        audioFile: File,
        fallbackText: String,
        volume: Float,
        hiddenMode: Boolean,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?,
        onError: ((String) -> Unit)?
    ) {
        releaseMediaPlayerAndDeleteFile()
        cancelMediaTimeoutJob()
        activeTempFile = audioFile

        val mp = MediaPlayer()
        activeMediaPlayer = mp
        val finished = AtomicBoolean(false)

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        fun finishMedia(player: MediaPlayer) {
            if (!finished.compareAndSet(false, true)) return
            cancelMediaTimeoutJob()
            try {
                if (activeMediaPlayer === player) {
                    releaseMediaPlayerAndDeleteFile()
                } else {
                    runCatching { if (player.isPlaying) player.stop() }
                    runCatching { player.reset() }
                    runCatching { player.release() }
                    deleteFileQuietly(audioFile)
                }
            } finally {
                // Unconditionally release transient audio focus in finally block
                abandonAudioFocus()
                deleteFileQuietly(audioFile)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                }
                onComplete?.invoke()
            }
        }

        // Phase 1 hard timeout: guard prepareAsync() against hanging MediaServer / corrupted file
        activeMediaTimeoutJob = scope.launch {
            delay(MEDIA_PREPARE_TIMEOUT_MS)
            if (finished.get()) return@launch
            AppLogger.e("MediaPlayer prepareAsync 超过 ${MEDIA_PREPARE_TIMEOUT_MS / 1000}s 未就绪，强制释放资源并解除忙碌锁")
            onError?.invoke("音频解码准备超时")
            finishMedia(mp)
        }

        try {
            mp.setAudioAttributes(audioAttrs)
            runCatching { mp.setWakeMode(appContext, PowerManager.PARTIAL_WAKE_LOCK) }
            mp.setDataSource(audioFile.absolutePath)
            mp.setVolume(volume, volume)

            mp.setOnPreparedListener { player ->
                if (sessionSeq.get() != seq || activeMediaPlayer !== player || finished.get()) {
                    finishMedia(player)
                    return@setOnPreparedListener
                }
                cancelMediaTimeoutJob()

                val durationMs = runCatching { player.duration }.getOrDefault(0)
                val playTimeoutMs = computeMediaPlayTimeoutMs(durationMs, fallbackText)
                // Phase 2 hard timeout: audio duration + 15s (capped at 180s)
                activeMediaTimeoutJob = scope.launch {
                    delay(playTimeoutMs)
                    if (finished.get()) return@launch
                    AppLogger.e("MediaPlayer 播放等待超过 ${playTimeoutMs / 1000}s（音频时长 ${durationMs / 1000}s），强制释放资源并解除忙碌锁")
                    onError?.invoke("音频播放超时，已自动跳过")
                    finishMedia(player)
                }

                val liveVol = latestVoiceSettings.volume.coerceIn(0f, 1f)
                runCatching { player.setVolume(liveVol, liveVol) }
                requestTransientAudioFocus(audioAttrs)
                _state.update { it.copy(isSynthesizing = false, isSpeaking = true) }
                onStart?.invoke()
                runCatching { player.start() }.onFailure { startErr ->
                    AppLogger.e("MediaPlayer 启动播放失败：${startErr.localizedMessage}")
                    onError?.invoke("音频播放失败：${startErr.localizedMessage}")
                    finishMedia(player)
                }
            }

            mp.setOnCompletionListener { player ->
                finishMedia(player)
            }

            mp.setOnErrorListener { player, what, extra ->
                AppLogger.e("MediaPlayer 播放错误（what=$what, extra=$extra）")
                onError?.invoke("音频解码或播放失败（code=$what/$extra）")
                finishMedia(player)
                true
            }

            mp.prepareAsync()
        } catch (e: Exception) {
            AppLogger.e("MediaPlayer 初始化音频失败：${e.localizedMessage ?: e.javaClass.simpleName}")
            cancelMediaTimeoutJob()
            if (finished.compareAndSet(false, true)) {
                try {
                    releaseMediaPlayerAndDeleteFile()
                } finally {
                    abandonAudioFocus()
                    deleteFileQuietly(audioFile)
                }
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                onError?.invoke("无法加载音频文件：${e.localizedMessage ?: "格式不支持"}")
                if (hiddenMode) {
                    if (sessionSeq.get() == seq) {
                        activeOnComplete = null
                    }
                    onComplete?.invoke()
                } else {
                    onStart?.invoke()
                    activeSilentJob = scope.launch {
                        try {
                            delay(1800L)
                        } finally {
                            if (sessionSeq.get() == seq) {
                                activeOnComplete = null
                            }
                            onComplete?.invoke()
                        }
                    }
                }
            }
        }
    }

    fun stopSpeaking() {
        stopSpeakingInternal(notifyPreviousComplete = true)
    }

    private fun cancelSystemTimeoutJob() {
        activeSystemTimeoutJob?.cancel()
        activeSystemTimeoutJob = null
    }

    private fun cancelMediaTimeoutJob() {
        activeMediaTimeoutJob?.cancel()
        activeMediaTimeoutJob = null
    }

    private fun stopSpeakingInternal(notifyPreviousComplete: Boolean) {
        sessionSeq.incrementAndGet()
        activeOpenAiJob?.cancel()
        activeOpenAiJob = null
        activeSilentJob?.cancel()
        activeSilentJob = null
        cancelSystemTimeoutJob()
        cancelMediaTimeoutJob()

        releaseMediaPlayerAndDeleteFile()

        runCatching { tts?.stop() }

        val pendingCallbacks = mutableListOf<() -> Unit>()
        callbacksMap.values.forEach { cb ->
            cb.onComplete?.let { pendingCallbacks.add(it) }
        }
        callbacksMap.clear()

        val prevComplete = activeOnComplete
        activeOnComplete = null
        if (prevComplete != null) {
            pendingCallbacks.add(prevComplete)
        }

        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }

        if (notifyPreviousComplete) {
            pendingCallbacks.forEach { cb ->
                runCatching { cb.invoke() }
            }
        }
    }

    private fun releaseMediaPlayerAndDeleteFile() {
        val player = activeMediaPlayer
        activeMediaPlayer = null
        try {
            if (player != null) {
                runCatching {
                    if (player.isPlaying) {
                        player.stop()
                    }
                }
                runCatching { player.reset() }
                runCatching { player.release() }
            }
        } finally {
            abandonAudioFocus()
        }

        val file = activeTempFile
        activeTempFile = null
        if (file != null) {
            deleteFileQuietly(file)
        }
    }

    private fun deleteFileQuietly(file: File) {
        runCatching {
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private fun cleanupStaleTempFiles() {
        runCatching {
            appContext.cacheDir
                ?.listFiles { f -> f.isFile && f.name.startsWith(OpenAiTtsClient.TEMP_FILE_PREFIX) }
                ?.forEach { it.delete() }
        }
    }

    private fun shutdownNativeTtsInternal(notifyPendingComplete: Boolean = false) {
        cancelSystemTimeoutJob()
        val pending = if (notifyPendingComplete) {
            callbacksMap.values.mapNotNull { it.onComplete }
        } else {
            emptyList()
        }
        callbacksMap.clear()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        pending.forEach { cb -> runCatching { cb.invoke() } }
    }

    fun release() {
        stopSpeakingInternal(notifyPreviousComplete = false)
        shutdownNativeTtsInternal(notifyPendingComplete = false)
        cleanupStaleTempFiles()
        scope.cancel()
    }
}
