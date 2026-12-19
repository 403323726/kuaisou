package com.meadow.tools

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.meadow.tools.ui.AppRoot
import com.meadow.tools.ui.theme.MeadowTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // Theme mode/palette apply to the in-app UI only; overlay windows use
            // MeadowTheme() defaults so they keep following the system.
            val settings by AppGraph.settings.settings.collectAsState()
            MeadowTheme(
                themeMode = settings.themeMode,
                palette = settings.themePalette
            ) {
                AppRoot()
            }
        }
    }
}
