package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.preferences.StudioSettings
import com.example.ui.navigation.VoiceStickerNavApp
import com.example.ui.theme.VoiceStickerStudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as VoiceStickerApp).container

        setContent {
            val settings by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(
                initialValue = StudioSettings()
            )
            VoiceStickerStudioTheme(
                themeMode = settings.themeMode,
                themePalette = settings.themePalette
            ) {
                VoiceStickerNavApp(container = container)
            }
        }
    }
}
