package com.aipet.android.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
        /**
         * 纯气泡静音模式阅读友好停留时长：clamp(3.5s + 字数 * 0.12s, 4s, 10s)
         */
        fun computeBubbleReadingDurationMs(text: String): Long {
            val len = text.trim().length
            return (3500L + len * 120L).coerceIn(4000L, 10000L)
        }
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val openAiClient = OpenAiTtsClient()

    private var tts: TextToSpeech? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private var pendingVoiceName: String = ""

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

    private var activeMediaPlayer: MediaPlayer? = null
    private var activeTempFile: File? = null
    private var activeOpenAiJob: Job? = null
    private var activeSilentJob: Job? = null
    private var activeOnComplete: (() -> Unit)? = null
    private val sessionSeq = AtomicLong(0L)

    private data class SpeakCallbacks(
        val onStart: (() -> Unit)?,
        val onComplete: (() -> Unit)?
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
        volume: Float = 1.0f
    ) {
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

        shutdownNativeTtsInternal()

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
                    _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                    utteranceId?.let { callbacksMap.remove(it)?.onComplete?.invoke() }
                }
            }

            @Deprecated("Deprecated in Android API")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                    utteranceId?.let { callbacksMap.remove(it)?.onComplete?.invoke() }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.post {
                    AppLogger.w("系统 TTS 朗读出错（code=$errorCode）")
                    _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                    utteranceId?.let { callbacksMap.remove(it)?.onComplete?.invoke() }
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                mainHandler.post {
                    _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }
                    utteranceId?.let { callbacksMap.remove(it) }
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
        onStart: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            mainHandler.post { onComplete?.invoke() }
            return false
        }

        // Stop any previous playback / synthesis cleanly (and remove old temp file)
        stopSpeakingInternal(notifyPreviousComplete = false)

        val cfg = voiceConfigOverride ?: latestVoiceSettings
        val mySeq = sessionSeq.incrementAndGet()

        // 1. Silent mode (TTS disabled)
        if (!cfg.ttsEnabled) {
            val readMs = computeBubbleReadingDurationMs(cleanText)
            AppLogger.tts("纯气泡静音模式：跳过语音合成，直接弹出气泡（${cleanText.length} 字，停留 ${String.format(Locale.US, "%.1f", readMs / 1000.0)}s）")
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != mySeq) return@launch
                onStart?.invoke()
                delay(readMs)
                if (sessionSeq.get() == mySeq) {
                    onComplete?.invoke()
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
                onStart = onStart,
                onComplete = onComplete,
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
            onStart = onStart,
            onComplete = onComplete
        )
    }

    private fun speakWithSystemTts(
        seq: Long,
        cleanText: String,
        volume: Float,
        speechRate: Float,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?
    ): Boolean {
        val instance = tts
        val cur = _state.value
        if (instance == null || !cur.isReady) {
            AppLogger.w("系统离线 TTS 未就绪，仅以气泡展示台词")
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != seq) return@launch
                onStart?.invoke()
                val fallbackDurationMs = (cleanText.length * 160L).coerceIn(1600L, 5000L)
                delay(fallbackDurationMs)
                if (sessionSeq.get() == seq) {
                    onComplete?.invoke()
                }
            }
            return false
        }

        val utteranceId = UUID.randomUUID().toString()
        callbacksMap[utteranceId] = SpeakCallbacks(onStart, onComplete)

        instance.setSpeechRate(speechRate)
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
            AppLogger.e("系统 TTS speak() 返回 ERROR，已降级为气泡展示")
            activeSilentJob = scope.launch {
                if (sessionSeq.get() != seq) return@launch
                onStart?.invoke()
                val fallbackDurationMs = (cleanText.length * 160L).coerceIn(1600L, 5000L)
                delay(fallbackDurationMs)
                if (sessionSeq.get() == seq) {
                    onComplete?.invoke()
                }
            }
            return false
        }
        return true
    }

    private fun speakWithOpenAi(
        seq: Long,
        text: String,
        emotion: String,
        cfg: VoiceSettings,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?,
        onError: ((String) -> Unit)?
    ) {
        activeOnComplete = onComplete
        _state.update { it.copy(isSynthesizing = true, isSpeaking = false) }

        val reqConfig = OpenAiTtsRequestConfig(
            baseUrl = cfg.openAiBaseUrl,
            apiKey = cfg.openAiApiKey,
            model = cfg.openAiModel,
            voice = cfg.openAiVoice,
            speed = cfg.openAiSpeed,
            responseFormat = cfg.openAiFormat,
            instructionsTemplate = cfg.openAiInstructions,
            readTimeoutSec = 120L
        )

        val resolvedInstr = OpenAiTtsClient.resolveInstructions(cfg.openAiInstructions, emotion)
        AppLogger.tts(
            "OpenAI TTS 开始合成：model=${reqConfig.model}, voice=${reqConfig.voice}, " +
                "format=${reqConfig.responseFormat}, speed=${String.format(Locale.US, "%.2f", reqConfig.speed)}" +
                if (resolvedInstr.isNotEmpty()) ", instructions=\"$resolvedInstr\"" else ""
        )

        activeOpenAiJob = scope.launch {
            try {
                val res = openAiClient.synthesizeToTempFile(
                    context = appContext,
                    text = text,
                    emotion = emotion,
                    config = reqConfig
                )

                if (sessionSeq.get() != seq) {
                    deleteFileQuietly(res.audioFile)
                    return@launch
                }

                AppLogger.tts(
                    "OpenAI TTS 合成完成：耗时 ${String.format(Locale.US, "%.2f", res.elapsedSec)}s，" +
                        "音频 ${String.format(Locale.US, "%.1f", res.byteSize / 1024.0)} KB，开始同步播放与冒泡"
                )

                playTempAudioFile(
                    seq = seq,
                    audioFile = res.audioFile,
                    volume = latestVoiceSettings.volume.coerceIn(0f, 1f),
                    onStart = onStart,
                    onComplete = onComplete,
                    onError = onError
                )
            } catch (e: CancellationException) {
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                throw e
            } catch (e: Exception) {
                if (sessionSeq.get() != seq) return@launch
                val errMsg = e.localizedMessage ?: e.javaClass.simpleName
                AppLogger.e("OpenAI TTS 合成失败：$errMsg")
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                onError?.invoke(errMsg)

                // Still display bubble briefly so user sees the pet's line & busy lock never stalls
                onStart?.invoke()
                val readMs = (text.length * 140L).coerceIn(1500L, 4000L)
                delay(readMs)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }
        }
    }

    private fun playTempAudioFile(
        seq: Long,
        audioFile: File,
        volume: Float,
        onStart: (() -> Unit)?,
        onComplete: (() -> Unit)?,
        onError: ((String) -> Unit)?
    ) {
        releaseMediaPlayerAndDeleteFile()
        activeTempFile = audioFile

        val mp = MediaPlayer()
        activeMediaPlayer = mp

        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(audioFile.absolutePath)
            mp.setVolume(volume, volume)

            mp.setOnPreparedListener { player ->
                if (sessionSeq.get() != seq || activeMediaPlayer !== player) {
                    runCatching { player.release() }
                    deleteFileQuietly(audioFile)
                    return@setOnPreparedListener
                }
                val liveVol = latestVoiceSettings.volume.coerceIn(0f, 1f)
                runCatching { player.setVolume(liveVol, liveVol) }
                _state.update { it.copy(isSynthesizing = false, isSpeaking = true) }
                onStart?.invoke()
                runCatching { player.start() }.onFailure { startErr ->
                    AppLogger.e("MediaPlayer 启动播放失败：${startErr.localizedMessage}")
                    releaseMediaPlayerAndDeleteFile()
                    _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                    onError?.invoke("音频播放失败：${startErr.localizedMessage}")
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }

            mp.setOnCompletionListener { player ->
                if (activeMediaPlayer === player) {
                    releaseMediaPlayerAndDeleteFile()
                } else {
                    runCatching { player.release() }
                    deleteFileQuietly(audioFile)
                }
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }

            mp.setOnErrorListener { player, what, extra ->
                AppLogger.e("MediaPlayer 播放错误（what=$what, extra=$extra）")
                if (activeMediaPlayer === player) {
                    releaseMediaPlayerAndDeleteFile()
                } else {
                    runCatching { player.release() }
                    deleteFileQuietly(audioFile)
                }
                _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                onError?.invoke("音频解码或播放失败（code=$what/$extra）")
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
                true
            }

            mp.prepareAsync()
        } catch (e: Exception) {
            AppLogger.e("MediaPlayer 初始化音频失败：${e.localizedMessage ?: e.javaClass.simpleName}")
            releaseMediaPlayerAndDeleteFile()
            _state.update { it.copy(isSynthesizing = false, isSpeaking = false) }
            onError?.invoke("无法加载音频文件：${e.localizedMessage ?: "格式不支持"}")
            onStart?.invoke()
            activeSilentJob = scope.launch {
                delay(1800L)
                if (sessionSeq.get() == seq) {
                    activeOnComplete = null
                    onComplete?.invoke()
                }
            }
        }
    }

    fun stopSpeaking() {
        stopSpeakingInternal(notifyPreviousComplete = false)
    }

    private fun stopSpeakingInternal(notifyPreviousComplete: Boolean) {
        sessionSeq.incrementAndGet()
        activeOpenAiJob?.cancel()
        activeOpenAiJob = null
        activeSilentJob?.cancel()
        activeSilentJob = null

        releaseMediaPlayerAndDeleteFile()

        runCatching { tts?.stop() }
        callbacksMap.clear()

        val prevComplete = activeOnComplete
        activeOnComplete = null
        _state.update { it.copy(isSpeaking = false, isSynthesizing = false) }

        if (notifyPreviousComplete) {
            prevComplete?.invoke()
        }
    }

    private fun releaseMediaPlayerAndDeleteFile() {
        val player = activeMediaPlayer
        activeMediaPlayer = null
        if (player != null) {
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.reset() }
            runCatching { player.release() }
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

    private fun shutdownNativeTtsInternal() {
        callbacksMap.clear()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    fun release() {
        stopSpeakingInternal(notifyPreviousComplete = false)
        shutdownNativeTtsInternal()
        cleanupStaleTempFiles()
        scope.cancel()
    }
}
