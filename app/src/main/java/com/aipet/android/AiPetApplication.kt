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
import com.aipet.android.pet.PetRuntimeState
import com.aipet.android.pet.PetWatchCoordinator
import com.aipet.android.skin.SkinManager
import com.aipet.android.tts.TtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AiPetApplication : Application(), ImageLoaderFactory {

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

    override fun onCreate() {
        super.onCreate()
        AppLogger.i("AIpet 启动初始化中...")

        settingsRepository = SettingsRepository(this)
        tokenTracker = TokenTracker(settingsRepository)
        skinManager = SkinManager(this)
        petRuntimeState = PetRuntimeState()
        ttsManager = TtsManager(this)
        brainClient = BrainClient()
        screenCaptureEngine = ScreenCaptureEngine(this)
        watchCoordinator = PetWatchCoordinator(
            context = this,
            settingsRepository = settingsRepository,
            runtimeState = petRuntimeState,
            brainClient = brainClient,
            screenCaptureEngine = screenCaptureEngine,
            ttsManager = ttsManager,
            tokenTracker = tokenTracker
        )

        appScope.launch {
            val saved = settingsRepository.settingsFlow.first()
            ttsManager.updateVoiceSettings(saved.voice)
            ttsManager.initialize(
                preferredEnginePackage = saved.voice.systemEnginePackage,
                preferredVoiceName = saved.voice.systemVoiceName,
                speechRate = saved.voice.systemSpeechRate,
                volume = saved.voice.volume
            )
        }

        // Keep TtsManager synced with voice settings changes
        appScope.launch {
            settingsRepository.settingsFlow.collect { saved ->
                ttsManager.updateVoiceSettings(saved.voice)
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
        watchCoordinator.stopAllAndReset()
        screenCaptureEngine.stopProjection()
        ttsManager.release()
    }
}
