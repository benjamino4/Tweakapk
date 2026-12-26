package dev.tuner.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.tuner.app.ui.theme.TunerColors

@Composable
fun HairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = TunerColors.line,
    vertical: Boolean = false,
) {
    if (vertical) {
        Box(
            modifier = modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(color),
        )
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(color),
        )
    }
}
