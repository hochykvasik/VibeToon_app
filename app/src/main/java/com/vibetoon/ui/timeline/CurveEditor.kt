package com.vibetoon.ui.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.vibetoon.ui.motion.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.vibetoon.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.anim.Curve
import com.vibetoon.domain.anim.CurveHit
import com.vibetoon.domain.anim.UserCurves
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton

private const val Y_MIN = -0.6f
private const val Y_MAX = 1.6f
private const val HIT_DP = 26f
/** Спринт 67: касание внутри видимого жёлтого круга выбранного узла - всегда сам узел, а не его усик. */
private const val CORE_DP = 12f
private const val G_CANCEL = 0
private const val G_UP = 1
private const val G_DRAG = 2
private const val G_LONG = 3

/**
 * Редактор кривой плавности (как в Alight Motion): график «время (x) - значение (y)», на кривой несколько узлов.
 * Узел тянется пальцем; у выбранного узла два усика Безье (In красный, Out синий) тоже тянутся. Двойной тап по
 * линии добавляет узел, долгий тап по узлу удаляет его (первый и последний нельзя). Список пресетов и поля
 * X / Y для выбранного узла. Изменения применяются сразу ко всем ключам на текущем кадре; [onChange] получает
 * кривую и признак «начало жеста» (точка отмены).
 */
@Composable
fun CurveEditorDialog(
    initial: Curve, onChange: (Curve, Boolean) -> Unit, title: String = "Кривая плавности", note: String? = null,
    // спринт 49: буфер обмена кривой и свои кривые (общие для всех проектов)
    clipboard: List<Float>? = null, onCopy: ((Curve) -> Unit)? = null,
    userCurves: List<UserCurves.Saved> = emptyList(), onSaveUser: ((String, Curve) -> Unit)? = null, onDeleteUser: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var curve by remember { mutableStateOf(initial) }
    var sel by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var saveOpen by remember { mutableStateOf(false) }
    var deleteName by remember { mutableStateOf<String?>(null) }
    val pasted = remember(clipboard) { com.vibetoon.domain.anim.CurveClipboard.valid(clipboard) }
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val ink = MaterialTheme.colorScheme.onSurface

    fun push(c: Curve, first: Boolean) { curve = c; onChange(c, first) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // спринт 44: «Кривая ключа» - какой ключ правится (остальные не меняются)
                if (note != null) Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        OutlinedButton(onClick = { menu = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp), modifier = Modifier.height(34.dp)) {
                            com.vibetoon.ui.DropText("Пресеты")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            for ((title, make) in Curve.PRESETS) DropdownMenuItem(text = { Text(title) }, onClick = { menu = false; sel = 0; push(make(), true) })
                            // спринт 49: свои кривые - выбрать заново или удалить
                            if (userCurves.isNotEmpty()) {
                                HorizontalDivider()
                                Text("Мои кривые", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                for (u in userCurves) {
                                    val c = u.curve
                                    if (c != null) DropdownMenuItem(
                                        // имя пользователя показывается как есть (без перевода)
                                        text = { androidx.compose.material3.Text(u.name, maxLines = 1) },
                                        leadingIcon = { CurvePreview(c, line) },
                                        trailingIcon = {
                                            if (onDeleteUser != null) IconButton(onClick = { menu = false; deleteName = u.name }, modifier = Modifier.size(32.dp)) {
                                                Icon(Icons.Default.Delete, com.vibetoon.ui.i18n.L("Удалить"), Modifier.size(18.dp))
                                            }
                                        },
                                        onClick = { menu = false; sel = 0; push(c, true) }
                                    )
                                }
                            }
                        }
                    }
                    Text("Узлов: ${curve.nodes.size}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                }
                // спринт 49: копировать / вставить кривую (в другой ключ или набор ключей), сохранить свою кривую
                if (onCopy != null || onSaveUser != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val small = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    if (onCopy != null) {
                        OutlinedButton(onClick = { onCopy(curve) }, contentPadding = small, modifier = Modifier.height(32.dp)) { Text("Копировать", fontSize = 12.sp, maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = { pasted?.let { sel = 0; push(it, true) } }, enabled = pasted != null, contentPadding = small, modifier = Modifier.height(32.dp)) { Text("Вставить", fontSize = 12.sp, maxLines = 1, softWrap = false) }
                    }
                    if (onSaveUser != null) OutlinedButton(onClick = { saveOpen = true }, contentPadding = small, modifier = Modifier.height(32.dp)) { Text("Сохранить…", fontSize = 12.sp, maxLines = 1, softWrap = false) }
                }
                Canvas(
                    Modifier.size(width = 330.dp, height = 140.dp)
                        // спринт 67: ОДИН обработчик на весь жест - цель (узел / усик In / усик Out) выбирается один раз при
                        // касании (ближайшая точка, жёлтый круг - всегда узел) и держится до отпускания, соседние точки не
                        // двигаются. Тап - выбрать узел, двойной тап по линии - новый узел, долгое нажатие по узлу БЕЗ движения
                        // и отпускание - удалить (удержание перед перетягиванием больше не удаляет узел).
                        .pointerInput(Unit) {
                            val pad = 18.dp.toPx()
                            val reach = HIT_DP.dp.toPx()
                            val core = CORE_DP.dp.toPx()
                            val doubleReach = 32.dp.toPx()
                            fun px(x: Float) = pad + x * (size.width - pad * 2)
                            fun py(y: Float) = pad + (1f - (y - Y_MIN) / (Y_MAX - Y_MIN)) * (size.height - pad * 2)
                            fun gx(p: Float) = (p - pad) / (size.width - pad * 2).coerceAtLeast(1f)
                            fun gy(p: Float) = Y_MIN + (1f - (p - pad) / (size.height - pad * 2).coerceAtLeast(1f)) * (Y_MAX - Y_MIN)
                            fun pts(c: Curve) = c.nodes.map { CurveHit.P(px(it.x), py(it.y)) }
                            var lastTapAt = 0L
                            var lastTapPos = Offset.Zero
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val c0 = curve
                                if (c0.nodes.isEmpty()) return@awaitEachGesture
                                val s0 = sel.coerceIn(0, c0.nodes.size - 1)
                                val n0 = c0.nodes[s0]
                                val touch = CurveHit.P(down.position.x, down.position.y)
                                val hit = CurveHit.pick(
                                    pts(c0), s0,
                                    if (s0 > 0) CurveHit.P(px(n0.x + n0.inX), py(n0.y + n0.inY)) else null,
                                    if (s0 < c0.nodes.size - 1) CurveHit.P(px(n0.x + n0.outX), py(n0.y + n0.outY)) else null,
                                    touch, reach, core
                                )
                                val slop = viewConfiguration.touchSlop
                                var upAt = -1L
                                var phase = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    var r = G_CANCEL
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (ev.changes.count { it.pressed } > 1) break
                                        if (!ch.pressed) { upAt = ch.uptimeMillis; r = G_UP; break }
                                        if ((ch.position - down.position).getDistance() > slop) {
                                            // мимо точек - жест отдаётся прокрутке окна
                                            if (hit != null) { ch.consume(); r = G_DRAG }
                                            break
                                        }
                                    }
                                    r
                                } ?: G_LONG
                                if (phase == G_LONG) {
                                    // долгое нажатие: удалить узел, только если палец так и не поехал
                                    var r = G_CANCEL
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (ev.changes.count { it.pressed } > 1) break
                                        if (!ch.pressed) { r = G_LONG; break }
                                        if ((ch.position - down.position).getDistance() > slop) { if (hit != null) { ch.consume(); r = G_DRAG }; break }
                                    }
                                    phase = r
                                    if (phase == G_LONG) {
                                        val i = CurveHit.nodeAt(pts(c0), touch, reach)
                                        if (curve === c0 && hit != null && hit.kind == CurveHit.Kind.NODE && i == hit.index && i > 0 && i < c0.nodes.size - 1) {
                                            sel = (i - 1).coerceAtLeast(0); push(c0.without(i), true)
                                        }
                                        return@awaitEachGesture
                                    }
                                }
                                if (phase == G_UP) {
                                    val dbl = upAt - lastTapAt <= viewConfiguration.doubleTapTimeoutMillis &&
                                        (down.position - lastTapPos).getDistance() <= doubleReach
                                    if (dbl) {
                                        lastTapAt = 0L
                                        val added = c0.insertAt(gx(down.position.x))
                                        if (added !== c0) {
                                            val idx = added.nodes.indexOfFirst { n -> c0.nodes.none { it === n } }
                                            if (idx >= 0) sel = idx
                                            push(added, true)
                                        }
                                    } else {
                                        lastTapAt = upAt; lastTapPos = down.position
                                        if (hit != null && hit.kind == CurveHit.Kind.NODE) sel = hit.index
                                    }
                                    return@awaitEachGesture
                                }
                                if (phase != G_DRAG || hit == null) return@awaitEachGesture
                                // перетаскивание: цель зафиксирована; сдвиг от точки захвата (точка не прыгает под палец)
                                val at = CurveHit.positionOf(c0, hit) ?: return@awaitEachGesture
                                val grab = down.position - Offset(px(at.first), py(at.second))
                                sel = hit.index
                                onChange(c0, true)
                                var mine = c0
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed || ev.changes.count { it.pressed } > 1) break
                                    // спринт 54: кривую заменили во время жеста (пресет, вставка, Undo) - жест закончен
                                    if (curve !== mine) break
                                    ch.consume()
                                    val p = ch.position - grab
                                    val updated = CurveHit.drag(mine, hit, gx(p.x), gy(p.y))
                                    if (updated !== mine) { mine = updated; curve = updated; onChange(updated, false) }
                                }
                            }
                        }
                ) {
                    val pad = 18.dp.toPx()
                    val w = size.width - pad * 2; val h = size.height - pad * 2
                    fun px(x: Float) = pad + x * w
                    fun py(y: Float) = pad + (1f - (y - Y_MIN) / (Y_MAX - Y_MIN)) * h
                    for (i in 0..8) {
                        val x = px(i / 8f); drawLine(grid, Offset(x, py(Y_MIN)), Offset(x, py(Y_MAX)), 1.dp.toPx())
                    }
                    for (v in listOf(0f, 0.5f, 1f)) drawLine(if (v == 0f || v == 1f) ink.copy(alpha = 0.45f) else grid, Offset(px(0f), py(v)), Offset(px(1f), py(v)), 1.dp.toPx())
                    drawLine(ink, Offset(px(0f), py(Y_MIN)), Offset(px(0f), py(Y_MAX)), 1.5.dp.toPx())
                    drawLine(ink, Offset(px(1f) - 10.dp.toPx(), py(Y_MIN) - 5.dp.toPx()), Offset(px(1f), py(Y_MIN)), 1.5.dp.toPx())
                    drawLine(ink, Offset(px(1f) - 10.dp.toPx(), py(Y_MIN) + 5.dp.toPx()), Offset(px(1f), py(Y_MIN)), 1.5.dp.toPx())
                    drawLine(ink, Offset(px(0f) - 5.dp.toPx(), py(Y_MAX) + 10.dp.toPx()), Offset(px(0f), py(Y_MAX)), 1.5.dp.toPx())
                    drawLine(ink, Offset(px(0f) + 5.dp.toPx(), py(Y_MAX) + 10.dp.toPx()), Offset(px(0f), py(Y_MAX)), 1.5.dp.toPx())
                    val path = Path()
                    for (i in 0..120) {
                        val t = i / 120f
                        val o = Offset(px(t), py(curve.eval(t)))
                        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                    }
                    drawPath(path, line, style = Stroke(3.dp.toPx()))
                    val s = sel.coerceIn(0, curve.nodes.size - 1)
                    for ((i, n) in curve.nodes.withIndex()) {
                        val c = Offset(px(n.x), py(n.y))
                        if (i == s) {
                            if (i > 0) {
                                val hi = Offset(px(n.x + n.inX), py(n.y + n.inY))
                                drawLine(Color(0xFFE53935), c, hi, 2.dp.toPx())
                                drawCircle(Color.White, 9.dp.toPx(), hi); drawCircle(Color(0xFFE53935), 6.5f.dp.toPx(), hi)
                            }
                            if (i < curve.nodes.size - 1) {
                                val ho = Offset(px(n.x + n.outX), py(n.y + n.outY))
                                drawLine(Color(0xFF1E88E5), c, ho, 2.dp.toPx())
                                drawCircle(Color.White, 9.dp.toPx(), ho); drawCircle(Color(0xFF1E88E5), 6.5f.dp.toPx(), ho)
                            }
                            drawCircle(Color(0xFFFFA726), 11.dp.toPx(), c); drawCircle(Color.White, 5.dp.toPx(), c)
                        } else {
                            drawCircle(Color.White, 8.dp.toPx(), c); drawCircle(line, 5.5f.dp.toPx(), c)
                        }
                    }
                }
                // точные значения выбранного узла
                val s = sel.coerceIn(0, curve.nodes.size - 1)
                val n = curve.nodes[s]
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Узел ${s + 1}", fontSize = 12.sp)
                    val inner = s > 0 && s < curve.nodes.size - 1
                    NumField("X", n.x, inner) { v ->
                        val lo = curve.nodes[s - 1].x + 0.01f; val hi = curve.nodes[s + 1].x - 0.01f
                        push(curve.withNode(s, n.copy(x = v.coerceIn(lo, hi))), true)
                    }
                    NumField("Y", n.y, inner) { v -> push(curve.withNode(s, n.copy(y = v.coerceIn(-1f, 2f))), true) }
                }
                Text(
                    "Палец берёт ближайшую точку и до отпускания двигает только её. Двойной тап по линии — новый узел, долгое нажатие на узел без движения — удалить. Тяните узел и красный (In) / синий (Out) усики: так делают S-образные кривые, пружины и затухание. Время → вправо, значение ↑ вверх.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
        }
    )
    if (saveOpen && onSaveUser != null) SaveCurveDialog(userCurves, onDismiss = { saveOpen = false }) { name -> saveOpen = false; onSaveUser(name, curve) }
    deleteName?.let { name ->
        AlertDialog(
            onDismissRequest = { deleteName = null },
            confirmButton = { TextButton(onClick = { deleteName = null; onDeleteUser?.invoke(name) }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleteName = null }) { Text("Отмена") } },
            title = { Text("Удалить кривую «$name»?") },
            text = { Text("Кривая пропадёт из «Моих кривых». Ключи, которым она уже назначена, не изменятся.") }
        )
    }
}

/** Спринт 49: имя своей кривой; такое же имя перезаписывает прежнюю кривую (с предупреждением). */
@Composable
private fun SaveCurveDialog(list: List<UserCurves.Saved>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val base = com.vibetoon.ui.i18n.L(UserCurves.DEFAULT_NAME)
    var name by remember { mutableStateOf(UserCurves.uniqueName(list, base)) }
    val clean = UserCurves.sanitize(name)
    val overwrite = clean != null && UserCurves.exists(list, clean)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { clean?.let(onSave) }, enabled = clean != null) { Text(if (overwrite) "Перезаписать" else "Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        title = { Text("Сохранить кривую") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(UserCurves.NAME_MAX) }, singleLine = true,
                    label = { Text("Название", fontSize = 11.sp) }
                )
                Text(
                    if (overwrite) "Кривая с таким названием уже есть - она будет перезаписана" else "Кривая появится в «Пресетах» → «Мои кривые» во всех проектах",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }
        }
    )
}

/** Маленький график кривой для списка «Мои кривые». */
@Composable
private fun CurvePreview(c: Curve, color: Color) {
    Canvas(Modifier.size(width = 34.dp, height = 22.dp)) {
        val path = Path()
        for (i in 0..32) {
            val t = i / 32f
            val x = t * size.width
            val y = size.height * (1f - (c.eval(t) - Y_MIN) / (Y_MAX - Y_MIN))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun NumField(label: String, value: Float, enabled: Boolean, onValue: (Float) -> Unit) {
    var text by remember(value) { mutableStateOf("%.3f".format(value)) }
    OutlinedTextField(
        value = text, onValueChange = { t -> text = t; t.replace(',', '.').toFloatOrNull()?.let(onValue) },
        label = { Text(label, fontSize = 11.sp) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(110.dp),
        textStyle = TextStyle(fontSize = 13.sp)
    )
}
