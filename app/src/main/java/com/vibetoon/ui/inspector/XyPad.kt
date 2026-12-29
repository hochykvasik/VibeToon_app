package com.vibetoon.ui.inspector

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.ui.XyPadMath
import com.vibetoon.ui.i18n.L

/** Semantic axis-link color remains distinct from scale locking in both brightness modes. */
internal fun xyPadAccent(surface: Color): Color =
    if (surface.luminance() < 0.5f) Color(0xFF65D8CC) else Color(0xFF00665E)

/**
 * 0.8.40: кнопка-цепочка связки осей X и Y между полями X и Y. Оформлена отдельно от замка пропорций Scale («Пропорции»):
 * капсула с бирюзовым акцентом и явной подписью «X↔Y» (вкл.) / «X·Y» (раздельно), чтобы не путать со связкой масштаба.
 */
@Composable
fun XyAxisChainButton(
    linked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val desc = L("Связь осей X–Y")
    val teal = xyPadAccent(MaterialTheme.colorScheme.surface)
    val border = if (linked) teal else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val bg = if (linked) teal.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val fg = if (linked) teal else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onToggle)
            .semantics { contentDescription = desc },
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(if (linked) 1.5.dp else 1.dp, border)
    ) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = if (linked) "⛓ X↔Y" else "X · Y",
                fontSize = 11.sp,
                fontWeight = if (linked) FontWeight.Bold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 0.8.40: переиспользуемая сенсорная площадка X–Y с прицелом, угловыми скобками, привязкой/ограничением осей и
 * подсказкой по образцу Move & Transform (`image-315.png`). Не хранит собственных координат X/Y: отдаёт экранные
 * дельты в [onDragDelta] с номером жеста (единая запись Undo/Redo и ключи анимации).
 */
@Composable
fun XyPad(
    enabled: Boolean,
    linkedXY: Boolean,
    onDragDelta: (dx: Float, dy: Float, strokeId: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val teal = xyPadAccent(MaterialTheme.colorScheme.surface)
    var axisMode by remember { mutableStateOf(XyPadMath.AxisMode.SNAP) }
    var dragging by remember { mutableStateOf(false) }
    var accumX by remember { mutableFloatStateOf(0f) }
    var accumY by remember { mutableFloatStateOf(0f) }
    var snappedAxis by remember { mutableIntStateOf(0) }
    var strokeSeq by remember { mutableIntStateOf(0) }

    val enabledNow = rememberUpdatedState(enabled)
    val linkedNow = rememberUpdatedState(linkedXY)
    val modeNow = rememberUpdatedState(axisMode)
    val onDragNow = rememberUpdatedState(onDragDelta)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val modes = listOf(
                XyPadMath.AxisMode.SNAP to "Привязка осей",
                XyPadMath.AxisMode.FREE to "Свободно",
                XyPadMath.AxisMode.X_ONLY to "Только X",
                XyPadMath.AxisMode.Y_ONLY to "Только Y"
            )
            for ((m, label) in modes) {
                val sel = axisMode == m
                FilterChip(
                    selected = sel,
                    enabled = enabled,
                    onClick = { axisMode = m },
                    label = { Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                    modifier = Modifier.height(28.dp)
                )
            }
        }

        val shape = RoundedCornerShape(12.dp)
        val frameBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
        val frameBorder = if (dragging) teal.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        val guideIdle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
        val bracketColor = if (dragging) teal else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
        val hintColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.58f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp)
                .clip(shape)
                .background(frameBg)
                .border(1.dp, frameBorder, shape)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!enabledNow.value) return@awaitEachGesture
                        down.consume()
                        val sid = ++strokeSeq
                        dragging = true
                        accumX = 0f
                        accumY = 0f
                        snappedAxis = 0
                        var totalX = 0f
                        var totalY = 0f
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) {
                                    ch.consume()
                                    break
                                }
                                val d = ch.positionChange()
                                if (d != Offset.Zero) {
                                    ch.consume()
                                    totalX += d.x
                                    totalY += d.y
                                    val (cdx, cdy, snap) = XyPadMath.constrainDelta(
                                        rawDx = d.x,
                                        rawDy = d.y,
                                        linked = linkedNow.value,
                                        mode = modeNow.value,
                                        totalDx = totalX,
                                        totalDy = totalY
                                    )
                                    snappedAxis = snap
                                    accumX += cdx
                                    accumY += cdy
                                    if (cdx != 0f || cdy != 0f) onDragNow.value(cdx, cdy, sid)
                                }
                            }
                        } finally {
                            dragging = false
                            accumX = 0f
                            accumY = 0f
                            snappedAxis = 0
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val cy = h * 0.5f
                val pad = 12.dp.toPx()
                val arm = 14.dp.toPx()
                val bracketStroke = 2.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()), 0f)

                // Осевые направляющие (подсвечиваются бирюзовым при прилипании к X или Y)
                val xGuide = if (dragging && (snappedAxis == 1 || linkedXY)) teal.copy(alpha = 0.72f) else guideIdle
                val yGuide = if (dragging && (snappedAxis == 2 || linkedXY)) teal.copy(alpha = 0.72f) else guideIdle
                drawLine(xGuide, Offset(pad, cy), Offset(w - pad, cy), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)
                drawLine(yGuide, Offset(cx, pad), Offset(cx, h - pad), strokeWidth = 1.2.dp.toPx(), pathEffect = dash)

                // Угловые скобки ⌜ ⌝ ⌞ ⌟ по референсу Move & Transform
                val corners = arrayOf(
                    floatArrayOf(pad, pad, 1f, 1f),
                    floatArrayOf(w - pad, pad, -1f, 1f),
                    floatArrayOf(pad, h - pad, 1f, -1f),
                    floatArrayOf(w - pad, h - pad, -1f, -1f)
                )
                for (c in corners) {
                    val x0 = c[0]; val y0 = c[1]; val sx = c[2]; val sy = c[3]
                    drawLine(bracketColor, Offset(x0, y0), Offset(x0 + sx * arm, y0), strokeWidth = bracketStroke, cap = StrokeCap.Round)
                    drawLine(bracketColor, Offset(x0, y0), Offset(x0, y0 + sy * arm), strokeWidth = bracketStroke, cap = StrokeCap.Round)
                }

                // Центральное перекрестие + живой прицел во время ведения пальцем
                val crossArm = 9.dp.toPx()
                drawLine(bracketColor.copy(alpha = 0.5f), Offset(cx - crossArm, cy), Offset(cx + crossArm, cy), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(bracketColor.copy(alpha = 0.5f), Offset(cx, cy - crossArm), Offset(cx, cy + crossArm), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)

                if (dragging) {
                    val maxR = (minOf(w, h) * 0.36f).coerceAtLeast(16f)
                    val (rx, ry) = XyPadMath.reticleOffset(accumX, accumY, maxR)
                    val target = Offset(cx + rx, cy + ry)
                    drawLine(teal.copy(alpha = 0.45f), Offset(cx, cy), target, strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(teal.copy(alpha = 0.22f), radius = 13.dp.toPx(), center = target)
                    drawCircle(teal, radius = 6.dp.toPx(), center = target, style = Stroke(width = 2.dp.toPx()))
                    drawCircle(teal, radius = 2.5.dp.toPx(), center = target)
                }
            }

            if (!dragging) {
                Text(
                    text = "Проведите здесь, чтобы переместить слой",
                    fontSize = 12.sp,
                    color = hintColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
                )
            }
        }
    }
}
