package com.aipet.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aipet.android.ui.AiPetApp
import com.aipet.android.ui.MainViewModel
import com.aipet.android.ui.i18n.AppI18n
import com.aipet.android.ui.i18n.AppLanguage
import com.aipet.android.ui.i18n.LocalAppLanguage
import com.aipet.android.ui.i18n.LocalStrings
import com.aipet.android.ui.theme.AiPetTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            LaunchedEffect(settings.isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (settings.isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (settings.isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
            }

            val appLanguage = AppLanguage.fromCode(settings.language)
            val appStrings = AppI18n.stringsFor(appLanguage)

            CompositionLocalProvider(
                LocalAppLanguage provides appLanguage,
                LocalStrings provides appStrings
            ) {
                AiPetTheme(darkTheme = settings.isDarkTheme) {
                    AiPetApp(viewModel = viewModel)
                }
            }
        }
    }
}
