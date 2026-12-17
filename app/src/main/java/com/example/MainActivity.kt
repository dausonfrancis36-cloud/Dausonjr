package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.preferences.StudioSettings
import com.example.ui.navigation.DausonAppRoot
import com.example.ui.theme.DausonStudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )

        val appContainer = (application as DausonStudioApplication).appContainer

        setContent {
            val settings by appContainer.preferencesRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = StudioSettings())

            DausonStudioTheme(darkTheme = settings.darkThemeEnabled) {
                DausonAppRoot(appContainer = appContainer)
            }
        }
    }
}
