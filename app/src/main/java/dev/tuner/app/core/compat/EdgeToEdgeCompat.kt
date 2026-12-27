package dev.tuner.app.core.compat

import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

object EdgeToEdgeCompat {

    fun usesWindowInsets(apiLevel: Int = Build.VERSION.SDK_INT): Boolean =
        apiLevel >= Build.VERSION_CODES.R

    /**
     * Applies safe-drawing WindowInsets on API 30+; no-op below.
     */
    @Composable
    fun applyInsets(modifier: Modifier, apiLevel: Int = Build.VERSION.SDK_INT): Modifier {
        return if (usesWindowInsets(apiLevel)) {
            modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        } else {
            modifier
        }
    }
}

@Composable
fun Modifier.safeSystemBars(): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        this.windowInsetsPadding(WindowInsets.systemBars)
    } else {
        this
    }
