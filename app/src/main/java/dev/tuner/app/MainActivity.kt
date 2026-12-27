package dev.tuner.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tuner.app.di.AppGraph
import dev.tuner.app.ui.AppScaffold
import dev.tuner.app.ui.theme.TunerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#07080A")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#07080A")),
        )
        setContent {
            val prefs by AppGraph.appSettings.settings.collectAsStateWithLifecycle()
            TunerTheme(lowRamMode = prefs.lowRamMode) {
                AppScaffold()
            }
        }
    }
}
