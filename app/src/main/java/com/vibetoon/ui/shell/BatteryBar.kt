package com.vibetoon.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.ui.BatterySlider

/**
 * 0.8.33: ползунок «батарейкой» ([BatterySlider]) - заливка по значению 0..1 (0.8.35: цветом акцента темы),
 * подпись - тёмная или светлая по контрасту с заливкой. Тап или протяжка ставят значение по месту касания.
 */
@Composable
fun BatteryBar(kind: BatterySlider.Kind, value: Float, text: String, onValue: (Float) -> Unit, modifier: Modifier = Modifier, onFinished: () -> Unit = {}) {
    val t = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    // 0.8.35: заливка - акцент темы поверх дорожки (выбор пользователя), подпись - контрастная к тому, что под ней
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fillArgb = BatterySlider.accentFill(MaterialTheme.colorScheme.primary.toArgb(), track.toArgb(), t)
    val fill = Color(fillArgb)
    val textColor = if (t >= 0.5f) Color(BatterySlider.textOn(fillArgb)) else MaterialTheme.colorScheme.onSurface
    val set by rememberUpdatedState(onValue)
    val done by rememberUpdatedState(onFinished)
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.height(28.dp).clip(shape)
            .background(track)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), shape)
            .pointerInput(Unit) { detectTapGestures { o -> if (size.width > 0) { set((o.x / size.width).coerceIn(0f, 1f)); done() } } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragEnd = { done() }, onDragCancel = { done() }) { ch, _ ->
                    ch.consume()
                    if (size.width > 0) set((ch.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth(t).fillMaxHeight().background(fill))
        Text(text, fontSize = 11.sp, maxLines = 1, softWrap = false, color = textColor, modifier = Modifier.align(Alignment.Center))
    }
}
