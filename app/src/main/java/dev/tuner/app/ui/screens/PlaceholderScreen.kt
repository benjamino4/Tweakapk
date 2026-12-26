package dev.tuner.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.components.MonoText
import dev.tuner.app.ui.components.Panel
import dev.tuner.app.ui.components.SectionHeader
import dev.tuner.app.ui.theme.TunerColors
import dev.tuner.app.ui.theme.TunerType

@Composable
fun PlaceholderScreen(
    title: String,
    moduleTag: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TunerColors.bg)
            .padding(16.dp)
            .testTag("screen_${title.lowercase()}"),
        contentAlignment = Alignment.Center,
    ) {
        Panel(
            backgroundColor = TunerColors.surface,
            borderColor = TunerColors.line,
            cornerRadius = 2.dp,
            contentPadding = 16.dp,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionHeader(title = moduleTag)
                MonoText(
                    text = title.uppercase(),
                    style = TunerType.value14,
                    color = TunerColors.textPrimary,
                )
            }
        }
    }
}
