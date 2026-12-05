package com.seyro.vpn

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp

@Composable
internal fun PowerButtonLabel(label: String) {
    val style = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = with(LocalDensity.current) { maxWidth.roundToPx() }
        var size = style.fontSize.value.takeIf { it.isFinite() && it > 0 } ?: 14f
        while (size > 1f && measurer.measure(
                AnnotatedString(label), style.copy(fontSize = size.sp),
                softWrap = false, maxLines = 1
            ).size.width > width) {
            size = (size - 0.5f).coerceAtLeast(1f)
        }
        Text(label, modifier = Modifier.fillMaxWidth(), style = style.copy(fontSize = size.sp),
            maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}
