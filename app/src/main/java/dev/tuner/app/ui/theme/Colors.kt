package dev.tuner.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Liquid glass / frosted hacker tool palette tuned for 2GB RAM (no GPU blur).
 * Base matte #07080A, translucent layered panels #161B22 -> #0E1116, neon green #00FF9C.
 */
object TunerColors {
    val bg = Color(0xFF07080A)
    val surface = Color(0xD912161C)          // ~85% translucent glass
    val surfaceSolid = Color(0xFF12161C)     // LOW RAM solid fallback
    val surfaceRaised = Color(0xE6161B22)    // glass gradient top
    val surfaceBottom = Color(0xD90E1116)    // glass gradient bottom
    val surfaceRaisedSolid = Color(0xFF161B22)
    val line = Color(0xFF2A3340)             // top-left glass specular highlight
    val lineDark = Color(0xFF10141A)         // bottom-right glass edge shadow
    val textPrimary = Color(0xFFE6EDF3)
    val textMuted = Color(0xFF6B7280)
    val accent = Color(0xFF00FF9C)           // neon terminal green
    val warn = Color(0xFFFFB020)             // amber warning
    val danger = Color(0xFFFF3B30)           // danger red
    val graphGrid = Color(0xFF151C24)
    val graphGhost = Color(0xFF334155)
    val dotGrid = Color(0x09FFFFFF)          // ~3.5% subtle dot overlay
}
