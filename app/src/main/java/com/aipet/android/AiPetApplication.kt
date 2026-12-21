package com.aipet.android

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.aipet.android.brain.BrainClient
import com.aipet.android.capture.ScreenCaptureEngine
import com.aipet.android.data.SettingsRepository
import com.aipet.android.monitor.AppLogger
import com.aipet.android.monitor.TokenTracker
import com.aipet.android.network.UpdateChecker
import com.aipet.android.pet.PetRuntimeState
import com.aipet.android.pet.PetWatchCoordinator
import com.aipet.android.skin.SkinManager
import com.aipet.android.tts.TtsManager
import com.aipet.android.ui.i18n.AppI18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AiPetApplication : Application(), ImageLoaderFactory {

    companion object {
        const val LAST_CRASH_FILE_NAME = "last_crash.txt"
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var tokenTracker: TokenTracker
        private set

    lateinit var skinManager: SkinManager
        private set

    lateinit var petRuntimeState: PetRuntimeState
        private set

    lateinit var ttsManager: TtsManager
        private set

    lateinit var brainClient: BrainClient
        private set

    lateinit var screenCaptureEngine: ScreenCaptureEngine
        private set

    lateinit var watchCoordinator: PetWatchCoordinator
        private set

    lateinit var updateChecker: UpdateChecker
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashRecorder()
        AppLogger.i("AIpet v${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE}) 启动初始化中...")

        settingsRepository = SettingsRepository(this)
        tokenTracker = TokenTracker(settingsRepository)
        skinManager = SkinManager(this)
        petRuntimeState = PetRuntimeState()
        ttsManager = TtsManager(this)
        brainClient = BrainClient()
        screenCaptureEngine = ScreenCaptureEngine(this)
        updateChecker = UpdateChecker()
        watchCoordinator = PetWatchCoordinator(
            context = this,
            settingsRepository = settingsRepository,
            runtimeState = petRuntimeState,
            brainClient = brainClient,
            screenCaptureEngine = screenCaptureEngine,
            ttsManager = ttsManager,
            tokenTracker = tokenTracker
        )

        // Log previous uncaught crash hint (if any) without blocking cold start
        appScope.launch {
            reportPreviousCrashIfPresent()
        }

        appScope.launch {
            try {
                val saved = settingsRepository.settingsFlow.first()
                AppI18n.updateLanguage(saved.language)
                watchCoordinator.refreshLocalizedState()
                ttsManager.updateVoiceSettings(saved.voice)
                ttsManager.initialize(
                    preferredEnginePackage = saved.voice.systemEnginePackage,
                    preferredVoiceName = saved.voice.systemVoiceName,
                    speechRate = saved.voice.systemSpeechRate,
                    volume = saved.voice.volume
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("启动期配置/TTS 初始化异常，已降级继续：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }

        // Keep TtsManager & global language synced with settings changes
        appScope.launch {
            try {
                settingsRepository.settingsFlow.collect { saved ->
                    if (AppI18n.updateLanguage(saved.language)) {
                        watchCoordinator.refreshLocalizedState()
                    }
                    ttsManager.updateVoiceSettings(saved.voice)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("配置监听协程异常：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }

        // Silent cold-start update check (primary mirror -> GitHub fallback, never disturbs user on network error)
        appScope.launch {
            try {
                updateChecker.checkForUpdate(isManual = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AppLogger.w("启动静默检查更新异常，已忽略：${e.localizedMessage ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun resolveCrashLogFile(): File {
        val baseDir = getExternalFilesDir(null) ?: filesDir
        return File(baseDir, LAST_CRASH_FILE_NAME)
    }

    private fun installCrashRecorder() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val target = resolveCrashLogFile()
                target.parentFile?.let { if (!it.exists()) it.mkdirs() }
                val sw = StringWriter()
                PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                val report = buildString {
                    appendLine("AIpet Android v${BuildConfig.VERSION_NAME} (code=${BuildConfig.VERSION_CODE})")
                    appendLine("Time: $timestamp")
                    appendLine("Thread: ${thread.name} (id=${thread.id})")
                    appendLine("Android: SDK ${Build.VERSION.SDK_INT} (${Build.MANUFACTURER} ${Build.MODEL})")
                    appendLine()
                    append(sw.toString())
                }
                target.writeText(report, Charsets.UTF_8)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private suspend fun reportPreviousCrashIfPresent() {
        runCatching {
            val summary = withContext(Dispatchers.IO) {
                val file = resolveCrashLogFile()
                if (!file.exists() || file.length() <= 0L) return@withContext null
                val lines = file.readLines(Charsets.UTF_8)
                val firstErr = lines.firstOrNull { line ->
                    line.contains("Exception") || line.contains("Error")
                } ?: lines.firstOrNull().orEmpty()
                Triple(file.absolutePath, firstErr.take(180), lines.firstOrNull { it.startsWith("Time:") }.orEmpty())
            }
            if (summary != null) {
                AppLogger.w("检测到上次崩溃日志 (${summary.third})，已保存至 ${summary.first}：${summary.second}")
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(false)
            .build()
    }

    override fun onTerminate() {
        super.onTerminate()
        watchCoordinator.stopAllAndReset(keepMemory = true)
        screenCaptureEngine.stopProjection()
        ttsManager.release()
    }
}
