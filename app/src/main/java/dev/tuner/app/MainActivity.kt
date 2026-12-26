package dev.tuner.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.tuner.app.ui.AppScaffold
import dev.tuner.app.ui.theme.TunerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0C0E")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0C0E")),
        )
        setContent {
            TunerTheme {
                AppScaffold()
            }
        }
    }
}
