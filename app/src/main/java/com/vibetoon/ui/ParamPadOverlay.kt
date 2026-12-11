package com.vibetoon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibetoon.domain.anim.PadAxis
import com.vibetoon.domain.anim.PadFold
import com.vibetoon.domain.anim.PadPreset
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadMath
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text

/**
 * 0.8.8 (Бета): плавающая панель 2D-контроллера параметров (как в Live2D / Keyflow). Видна, только когда в настройках
 * включена «Бета» и панель открыта кнопкой «2D-контроллер» в режиме Mesh. Касания по панели не доходят до холста.
 *  - связанные оси (цепочка): 2D-площадка с узлами; развязанные - два ползунка, каждый двигает только свою ось;
 *  - узлы с ключом формы залиты, узел под точкой обведён, промежуточное положение - свободная красная точка;
 *  - ADD KEY записывает форму узла (правка сетки инструментами Mesh переносится в ключ), повтор - обновляет её;
 *  - ◆ - ключ таймлайна значения оси на текущем кадре (полоска под осью показывает ключи, тап - к ключу).
 */
@Composable
fun ParamPadOverlay(vm: MainViewModel) {
    val beta by vm.padBeta.collectAsStateWithLifecycle()
    val open by vm.padPanel.collectAsStateWithLifecycle()
    if (!beta || !open) return
    val pads by vm.pads.collectAsStateWithLifecycle()
    val activeId by vm.padActive.collectAsStateWithLifecycle()
    val frame by vm.frame.collectAsStateWithLifecycle()
    val anim by vm.animation.collectAsStateWithLifecycle()
    // подсказка зависит от слоёв и сеток: перечитывается после любой сборки сцены и смены сетки
    val rev by vm.sceneRev.collectAsStateWithLifecycle()
    val meshOv by vm.meshOverlay.collectAsStateWithLifecycle()
    val selLayer by vm.selected.collectAsStateWithLifecycle()   // 0.8.9: какой привязанный слой сейчас правится
    val p = pads.firstOrNull { it.id == activeId }
    val status = remember(p, rev, meshOv, pads.size) { vm.padStatus(p) }
    val ready = remember(p, rev, meshOv) { vm.padReady(p) }
    var pos by remember { mutableStateOf(Offset(12f, 120f)) }
    var dialog by remember { mutableStateOf(0) }   // 1 имя, 2 оси, 3 слой, 4 удалить контроллер, 5 новый (набор), 6 подпись узла
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val areaW = maxWidth.value; val areaH = maxHeight.value
        val w = 252f
        val x = pos.x.coerceIn(0f, (areaW - w).coerceAtLeast(0f)); val y = pos.y.coerceIn(0f, (areaH - 80f).coerceAtLeast(0f))
        val density = LocalDensity.current.density
        val cur by rememberUpdatedState(Offset(x, y))
        Surface(
            modifier = Modifier.offset(x.dp, y.dp).width(w.dp).heightIn(max = (areaH - y).coerceAtLeast(120f).dp),
            shape = RoundedCornerShape(10.dp), tonalElevation = 6.dp, shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                // шапка: ×, перетаскивание, имя (выбор контроллера), цепочка, меню
                Row(
                    Modifier.fillMaxWidth().height(34.dp).background(MaterialTheme.colorScheme.surfaceVariant)
                        .pointerInput(areaW, areaH) {
                            var o = cur
                            detectDragGestures(onDragStart = { o = cur }) { ch, d ->
                                ch.consume()
                                o = Offset(o.x + d.x / density, o.y + d.y / density); pos = o
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton({ vm.setPadPanel(false) }, Modifier.size(30.dp)) { Icon(Icons.Default.Close, L("Закрыть 2D-контроллер"), Modifier.size(18.dp)) }
                    Icon(Icons.Default.DragIndicator, L("Перетащите, чтобы передвинуть окно"), modifier = Modifier.size(16.dp))
                    var pick by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        Text(p?.name ?: "2D-контроллер", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { pick = true }.padding(horizontal = 4.dp, vertical = 6.dp))
                        DropdownMenu(pick, { pick = false }) {
                            for (q in pads) DropdownMenuItem(text = { Text((if (q.id == activeId) "● " else "") + q.name, fontSize = 13.sp) }, onClick = { pick = false; vm.padSelect(q.id) })
                            DropdownMenuItem(text = { Text("Новый контроллер…", fontSize = 13.sp) }, onClick = { pick = false; dialog = 5 })
                        }
                    }
                    if (p != null) IconButton({ vm.padToggleLink(p.id) }, Modifier.size(30.dp)) {
                        Icon(if (p.linked) Icons.Default.Link else Icons.Default.LinkOff, L(if (p.linked) "Оси связаны: 2D-площадка" else "Оси развязаны: два ползунка"),
                            Modifier.size(18.dp), tint = if (p.linked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }, Modifier.size(30.dp)) { Icon(Icons.Default.Menu, L("Меню контроллера"), Modifier.size(18.dp)) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Новый контроллер…", fontSize = 13.sp) }, onClick = { menu = false; dialog = 5 })
                            // 0.8.11: порядок в длинном списке (рот, глаза, гласные): свернуть остальные / развернуть все
                            if (pads.size > 1) {
                                DropdownMenuItem(text = { Text("Свернуть остальные", fontSize = 13.sp) }, onClick = { menu = false; vm.padFoldOthers() })
                                DropdownMenuItem(text = { Text("Развернуть все", fontSize = 13.sp) }, onClick = { menu = false; vm.padUnfoldAll() })
                            }
                            if (p != null) {
                                DropdownMenuItem(text = { Text("Переименовать…", fontSize = 13.sp) }, onClick = { menu = false; dialog = 1 })
                                DropdownMenuItem(text = { Text("Оси и деления…", fontSize = 13.sp) }, onClick = { menu = false; dialog = 2 })
                                val node = vm.padNodeNow(p)
                                DropdownMenuItem(text = { Text("Подпись узла…", fontSize = 13.sp) }, enabled = node >= 0, onClick = { menu = false; dialog = 6 })
                                DropdownMenuItem(text = { Text("Слои с сеткой…", fontSize = 13.sp) }, onClick = { menu = false; dialog = 3 })
                                // 0.8.9: ключ только для выбранного слоя - поправить одну сетку, не трогая формы остальных
                                val only = selLayer?.takeIf { p.targets.size > 1 && p.target(it) != null }
                                if (only != null) DropdownMenuItem(text = { Text(L("ADD KEY только для слоя") + " «" + vm.layerName(only) + "»", fontSize = 13.sp) },
                                    enabled = ready, onClick = { menu = false; vm.padAddKey(only) })
                                DropdownMenuItem(text = { Text("Удалить ключ", fontSize = 13.sp) }, enabled = node >= 0 && p.isKeyed(node), onClick = { menu = false; vm.padDeleteShape() })
                                DropdownMenuItem(text = { Text("Удалить контроллер", fontSize = 13.sp) }, onClick = { menu = false; dialog = 4 })
                            }
                        }
                    }
                }
                Text(status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                // 0.8.11: список контроллеров со стрелками ▸/▾ (как группы параметров в Live2D). Тело - только у активного
                // развёрнутого контроллера; свёртка - только вид (не Undo, не кадр). Тело активного - сразу под его строкой
                val folded by vm.padFolded.collectAsStateWithLifecycle()
                for (q in pads) {
                    PadRow(vm, q, q.id == activeId, folded, frame)
                    if (p != null && q.id == p.id && PadFold.bodyVisible(folded, activeId, p.id)) {
                        val ff = frame.toFloat()
                        val u = p.x.valueAt(ff); val v = p.y.valueAt(ff)
                        val node = ParamPadMath.nodeAt(p, u, v)
                        val dur = anim.settings.durationFrames.coerceAtLeast(1)
                        if (p.linked && p.y.divisions > 0) {
                            // 0.8.9: тап по имени оси - переименовать оси и узлы
                            Text(p.y.name + " ↑", fontSize = 11.sp, modifier = Modifier.padding(start = 10.dp).clickable { dialog = 2 })
                            PadArea(vm, p, u, v, node)
                            Text("→ " + p.x.name, fontSize = 11.sp, modifier = Modifier.align(Alignment.End).padding(end = 10.dp).clickable { dialog = 2 })
                            KeyStrip(vm, p.x, frame, dur)
                            KeyStrip(vm, p.y, frame, dur)
                        } else {
                            AxisSlider(vm, p, 0, u, frame, dur)
                            if (p.y.divisions > 0) AxisSlider(vm, p, 1, v, frame, dur)
                        }
                        // подпись узла под точкой
                        // 0.8.10: между узлами ADD KEY добавит узел на оси (полуоткрыт = 0.5) или запишет в ближайший
                        val nodeText = if (node < 0) L("между узлами") + " · " + L("ADD KEY добавит узел") else {
                            val ix = node % p.x.nodes; val iy = node / p.x.nodes
                            listOfNotNull(p.x.name + ": " + p.x.label(ix).ifEmpty { (ix + 1).toString() },
                                if (p.y.divisions > 0) p.y.name + ": " + p.y.label(iy).ifEmpty { (iy + 1).toString() } else null).joinToString(" · ")
                        }
                        Text(nodeText + if (node >= 0 && p.isKeyed(node)) "  ● " + p.layersKeyedAt(node) + "/" + p.targets.size else "", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
                        // 0.8.9: «Править слой» - привязанные слои; тап выбирает слой для инструментов Mesh и пинов
                        if (p.targets.size > 1) LayerChips(vm, p, selLayer, node)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (p.linked && p.y.divisions > 0) {
                                val keyed = p.x.keyAt(frame) != null && p.y.keyAt(frame) != null
                                OutlinedButton(onClick = { vm.padKeyFrame(2) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                                    Text(if (keyed) "◆ Кадр" else "◇ Кадр", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { vm.padAddKey() }, enabled = ready, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp), modifier = Modifier.height(32.dp)) {
                                Text("ADD KEY", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
    val p0 = p
    if (p0 != null) when (dialog) {
        1 -> RenameDialog(p0.name, { dialog = 0 }) { vm.padRename(p0.id, it); dialog = 0 }
        2 -> AxesDialog(vm, p0) { dialog = 0 }
        3 -> LayerDialog(vm, p0) { dialog = 0 }
        6 -> NodeLabelDialog(vm, p0) { dialog = 0 }
        4 -> com.vibetoon.ui.motion.AlertDialog(
            onDismissRequest = { dialog = 0 },
            title = { Text("Удалить контроллер?") },
            text = { Text("Ключи форм и ключи таймлайна контроллера будут удалены. Отменить можно через Undo.", fontSize = 13.sp) },
            confirmButton = { TextButton({ vm.padDelete(p0.id); dialog = 0 }) { Text("Удалить") } },
            dismissButton = { TextButton({ dialog = 0 }) { Text("Отмена") } }
        )
        else -> Unit
    }
    if (dialog == 5) PresetDialog({ dialog = 0 }) { vm.padCreate(it); dialog = 0 }
}

/**
 * 0.8.11: строка контроллера в списке: стрелка ▸/▾ сворачивает и разворачивает (развёрнутый становится активным), тап
 * по строке - выбрать контроллер (свёрнутый заодно разворачивается). ● n - узлов с ключами; у развёрнутого неактивного -
 * значения осей на кадре. Без пересчёта форм: только чтение значений осей.
 */
@Composable
private fun PadRow(vm: MainViewModel, q: ParamPad, active: Boolean, folded: Set<Int>, frame: Int) {
    val open = PadFold.expanded(folded, q.id)
    val desc = L(if (open) "Свернуть контроллер" else "Развернуть контроллер")
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth()
            .background(if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
            .clickable { vm.padSelect(q.id); if (!open) vm.padToggleFold(q.id) }
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(30.dp).clickable { vm.padToggleFold(q.id) }.semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
            Text(PadFold.chevron(folded, q.id), fontSize = 15.sp, color = if (active) primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(q.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (open && !active) {
            val ff = frame.toFloat()
            fun r2(x: Float) = (kotlin.math.round(x * 100f) / 100f).toString()
            Text(if (q.y.divisions > 0) r2(q.x.valueAt(ff)) + " · " + r2(q.y.valueAt(ff)) else r2(q.x.valueAt(ff)), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
        }
        if (q.keyedCount > 0) Text("● " + q.keyedCount, fontSize = 11.sp, color = primary, maxLines = 1)
    }
}

/** 2D-площадка: узлы сетки, ключи форм, узел под точкой и сама точка; тап и перетаскивание двигают обе оси. */
@Composable
private fun PadArea(vm: MainViewModel, p: ParamPad, u: Float, v: Float, node: Int) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val ring = MaterialTheme.colorScheme.tertiary
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val nx = p.x.divisions; val ny = p.y.divisions
    val desc = L("2D-площадка контроллера")
    Canvas(
        Modifier.padding(horizontal = 10.dp, vertical = 2.dp).fillMaxWidth().height(180.dp)
            .pointerInput(p.id, nx, ny) {
                val pad = 14.dp.toPx()
                fun uv(o: Offset): Pair<Float, Float> {
                    val ww = (size.width - 2 * pad).coerceAtLeast(1f); val hh = (size.height - 2 * pad).coerceAtLeast(1f)
                    return ParamPadMath.clamp01((o.x - pad) / ww) to ParamPadMath.clamp01(1f - (o.y - pad) / hh)
                }
                detectTapGestures { o -> val (a, b) = uv(o); vm.padDrag(a, b, true) }
            }
            .pointerInput(p.id, nx, ny) {
                val pad = 14.dp.toPx()
                fun uv(o: Offset): Pair<Float, Float> {
                    val ww = (size.width - 2 * pad).coerceAtLeast(1f); val hh = (size.height - 2 * pad).coerceAtLeast(1f)
                    return ParamPadMath.clamp01((o.x - pad) / ww) to ParamPadMath.clamp01(1f - (o.y - pad) / hh)
                }
                var last = Offset.Zero
                detectDragGestures(
                    onDragStart = { o -> last = o; val (a, b) = uv(o); vm.padDrag(a, b, false) },
                    onDragEnd = { val (a, b) = uv(last); vm.padDrag(a, b, true) },
                    onDragCancel = { val (a, b) = uv(last); vm.padDrag(a, b, true) }
                ) { ch, _ -> ch.consume(); last = ch.position; val (a, b) = uv(last); vm.padDrag(a, b, false) }
            }
            .semantics { contentDescription = desc }
    ) {
        val pad = 14.dp.toPx()
        val ww = size.width - 2 * pad; val hh = size.height - 2 * pad
        drawRect(bg, topLeft = Offset(pad, pad), size = androidx.compose.ui.geometry.Size(ww, hh))
        fun px(ix: Int) = pad + ww * ix / nx
        fun py(iy: Int) = pad + hh - hh * iy / ny
        for (i in 0..nx) drawLine(outline.copy(alpha = 0.5f), Offset(px(i), pad), Offset(px(i), pad + hh), 1.dp.toPx())
        for (j in 0..ny) drawLine(outline.copy(alpha = 0.5f), Offset(pad, py(j)), Offset(pad + ww, py(j)), 1.dp.toPx())
        // 0.8.9: узлы с ключом хорошо видны: крупный залитый круг с белой каймой; ключ не у всех слоёв - половина
        // заливки; пустой узел - маленькое кольцо. Узел под точкой - толстое кольцо, сама точка - красная с перекрестьем.
        val r = 7.dp.toPx()
        val border = 2.dp.toPx()
        for (j in 0..ny) for (i in 0..nx) {
            val c = Offset(px(i), py(j))
            val n = p.node(i, j)
            val k = p.layersKeyedAt(n)
            when {
                k == 0 -> drawCircle(outline, 4.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                k < p.targets.size -> {
                    drawCircle(Color.White, r + border, c)
                    drawCircle(primary, r, c, style = Stroke(2.dp.toPx()))
                    drawArc(primary, 90f, 180f, true, Offset(c.x - r, c.y - r), androidx.compose.ui.geometry.Size(r * 2, r * 2))
                }
                else -> { drawCircle(Color.White, r + border, c); drawCircle(primary, r, c) }
            }
        }
        if (node >= 0) {
            val i = node % p.x.nodes; val j = node / p.x.nodes
            drawCircle(ring, 12.dp.toPx(), Offset(px(i), py(j)), style = Stroke(3.dp.toPx()))
        }
        val m = Offset(pad + ww * u, pad + hh - hh * v)
        val red = Color(0xFFE53935)
        drawLine(red.copy(alpha = 0.45f), Offset(pad, m.y), Offset(pad + ww, m.y), 1.dp.toPx())
        drawLine(red.copy(alpha = 0.45f), Offset(m.x, pad), Offset(m.x, pad + hh), 1.dp.toPx())
        drawCircle(Color.White, 8.dp.toPx(), m)
        drawCircle(red, 6.dp.toPx(), m)
    }
}

/** 0.8.9: «Править слой»: привязанные слои контроллера; выбранный подсвечен, ● - у слоя есть форма в узле под точкой. */
@Composable
private fun LayerChips(vm: MainViewModel, p: ParamPad, sel: Int?, node: Int) {
    Text("Править слой:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (t in p.targets) {
            val on = t.layer == sel
            val keyedHere = node >= 0 && t.isKeyed(node)   // 0.8.12: форма сетки или трансформация слоя в узле
            val name = vm.layerNameOrNull(t.layer) ?: L("Слой удалён")
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable { vm.padEditLayer(t.layer) }
            ) {
                Text((if (keyedHere) "● " else "") + (if (t.xfCount > 0) "⤢ " else "") + name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp).padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}

/** 0.8.9: новый контроллер - готовый набор параметров (как в Live2D) или свой 2D. Имена потом свободно меняются. */
@Composable
private fun PresetDialog(onDismiss: () -> Unit, onPick: (PadPreset) -> Unit) {
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый контроллер") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Выделенные слои с сеткой привяжутся к контроллеру. Имена осей и узлов можно поменять позже.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (pr in PadPreset.values()) {
                    Text(pr.title, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { onPick(pr) }.padding(vertical = 10.dp))
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

/** 0.8.9: подпись узла под точкой (имя формы): по X и по Y, например «0» и «open». Пусто - номер узла. */
@Composable
private fun NodeLabelDialog(vm: MainViewModel, p: ParamPad, onDismiss: () -> Unit) {
    val node = vm.padNodeNow(p)
    if (node < 0) { androidx.compose.runtime.SideEffect { onDismiss() }; return }
    val ix = node % p.x.nodes; val iy = node / p.x.nodes
    var xl by remember { mutableStateOf(p.x.label(ix)) }
    var yl by remember { mutableStateOf(p.y.label(iy)) }
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подпись узла") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(xl, { xl = it.take(40) }, singleLine = true, label = { Text(p.x.name) }, modifier = Modifier.fillMaxWidth())
                if (p.y.divisions > 0) OutlinedTextField(yl, { yl = it.take(40) }, singleLine = true, label = { Text(p.y.name) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ if (vm.padRenameNode(p.id, node, xl, yl)) onDismiss() }) { Text("Готово") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

/**
 * Ползунок одной оси (развязанный вид): двигает только свою ось; точки под ползунком - узлы оси (залиты, если в узле
 * есть ключ формы при текущем положении другой оси), ◆ - ключ таймлайна этой оси на текущем кадре.
 */
@Composable
private fun AxisSlider(vm: MainViewModel, p: ParamPad, axis: Int, value: Float, frame: Int, dur: Int) {
    val a = if (axis == 0) p.x else p.y
    val other = if (axis == 0) p.y else p.x
    val otherNode = ParamPadMath.nodeOnAxis(other.valueAt(frame.toFloat()), other.divisions)
    var last by remember { mutableStateOf(value) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(a.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(54.dp))
        Column(Modifier.weight(1f)) {
            Slider(
                value = value, valueRange = 0f..1f,
                onValueChange = { nv -> last = nv; if (axis == 0) vm.padDrag(nv, null, false) else vm.padDrag(null, nv, false) },
                onValueChangeFinished = { if (axis == 0) vm.padDrag(last, null, true) else vm.padDrag(null, last, true) },
                modifier = Modifier.height(30.dp)
            )
            val primary = MaterialTheme.colorScheme.primary
            val outline = MaterialTheme.colorScheme.outline
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val padX = 10.dp.toPx()
                val ww = size.width - 2 * padX
                for (i in 0..a.divisions) {
                    val keyed = if (otherNode >= 0) p.isKeyed(if (axis == 0) p.node(i, otherNode) else p.node(otherNode, i))
                        else (0 until other.nodes).any { j -> p.isKeyed(if (axis == 0) p.node(i, j) else p.node(j, i)) }
                    val c = Offset(padX + ww * i / a.divisions.coerceAtLeast(1), size.height / 2)
                    if (keyed) drawCircle(primary, 3.5.dp.toPx(), c) else drawCircle(outline, 3.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                }
            }
        }
        val keyed = a.keyAt(frame) != null
        IconButton({ vm.padKeyFrame(axis) }, Modifier.size(30.dp)) {
            Text(if (keyed) "◆" else "◇", fontSize = 15.sp, color = if (keyed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    KeyStrip(vm, a, frame, dur)
}

/** Полоска ключей таймлайна оси: ромбы на кадрах ключей, линия - текущий кадр; тап рядом с ромбом - перейти к ключу. */
@Composable
private fun KeyStrip(vm: MainViewModel, a: PadAxis, frame: Int, dur: Int) {
    if (a.keys.isEmpty()) return
    val primary = MaterialTheme.colorScheme.primary
    val cursor = MaterialTheme.colorScheme.tertiary
    val line = MaterialTheme.colorScheme.outline
    val keys by rememberUpdatedState(a.keys)
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(a.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(54.dp))
        Canvas(
            Modifier.weight(1f).height(16.dp).pointerInput(dur) {
                detectTapGestures { o ->
                    val ww = size.width.toFloat().coerceAtLeast(1f)
                    val best = keys.minByOrNull { kotlin.math.abs(ww * it.frame / dur - o.x) } ?: return@detectTapGestures
                    if (kotlin.math.abs(ww * best.frame / dur - o.x) < 24.dp.toPx()) vm.setFrame(best.frame)
                }
            }
        ) {
            val cy = size.height / 2
            drawLine(line, Offset(0f, cy), Offset(size.width, cy), 1.dp.toPx())
            val r = 4.dp.toPx()
            for (k in a.keys) {
                val cx = size.width * k.frame / dur
                val path = Path().apply { moveTo(cx, cy - r); lineTo(cx + r, cy); lineTo(cx, cy + r); lineTo(cx - r, cy); close() }
                drawPath(path, primary)
            }
            val fx = size.width * frame / dur
            drawLine(cursor, Offset(fx, 0f), Offset(fx, size.height), 1.5.dp.toPx())
        }
    }
}

@Composable
private fun RenameDialog(name: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(name) }
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Имя контроллера") },
        text = { OutlinedTextField(text, { text = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ onOk(text) }) { Text("Готово") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

/** Имена осей, число делений (узлов = делений + 1) и подписи узлов; у оси Y 0 делений - одна ось (ползунок). */
@Composable
private fun AxesDialog(vm: MainViewModel, p: ParamPad, onDismiss: () -> Unit) {
    var xName by remember { mutableStateOf(p.x.name) }
    var yName by remember { mutableStateOf(p.y.name) }
    var xDiv by remember { mutableStateOf(p.x.divisions) }
    var yDiv by remember { mutableStateOf(p.y.divisions) }
    val xl = remember { mutableStateListOf<String>().apply { repeat(ParamPad.MAX_DIV + 1) { add(p.x.label(it)) } } }
    val yl = remember { mutableStateListOf<String>().apply { repeat(ParamPad.MAX_DIV + 1) { add(p.y.label(it)) } } }
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Оси и деления") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AxisFields("Ось X (по горизонтали)", xName, { xName = it }, xDiv, 1, { xDiv = it }, xl)
                AxisFields("Ось Y (по вертикали)", yName, { yName = it }, yDiv, 0, { yDiv = it }, yl)
                Text("Ключи форм остаются в узлах с тем же положением. Подписи узлов - например «закрыт», «полуоткрыт», «открыт».", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton({ if (vm.padSetAxes(p.id, xName, xDiv, xl.take(xDiv + 1), yName, yDiv, yl.take(yDiv + 1))) onDismiss() }) { Text("Готово") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun AxisFields(title: String, name: String, onName: (String) -> Unit, div: Int, minDiv: Int, onDiv: (Int) -> Unit, labels: MutableList<String>) {
    Text(title, fontSize = 13.sp)
    OutlinedTextField(name, { onName(it.take(40)) }, singleLine = true, label = { Text("Имя оси") }, modifier = Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Деления", fontSize = 12.sp)
        OutlinedButton({ onDiv((div - 1).coerceAtLeast(minDiv)) }, enabled = div > minDiv, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(32.dp)) { Text("−") }
        Text(if (div == 0) "—" else div.toString(), fontSize = 13.sp)
        OutlinedButton({ onDiv((div + 1).coerceAtMost(ParamPad.MAX_DIV)) }, enabled = div < ParamPad.MAX_DIV, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(32.dp)) { Text("+") }
        if (div == 0) Text("одна ось", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (div > 0) for (i in 0..div) OutlinedTextField(labels[i], { labels[i] = it.take(40) }, singleLine = true,
        label = { Text(L("Узел") + " " + (i + 1)) }, modifier = Modifier.fillMaxWidth())
}

/**
 * «Слои с сеткой»: какие слои меняет контроллер (рот: губы, зубы, кожа, внутренняя часть...). Один ключ узла хранит
 * формы всех отмеченных слоёв. Снятие отметки удаляет формы слоя (Undo вернёт). Удалённые слои и слои без сетки
 * показаны отдельно - их можно отвязать.
 */
@Composable
private fun LayerDialog(vm: MainViewModel, p0: ParamPad, onDismiss: () -> Unit) {
    val pads by vm.pads.collectAsStateWithLifecycle()
    val p = pads.firstOrNull { it.id == p0.id } ?: p0
    val list = remember { vm.padMeshLayers() }
    val bound = vm.padBoundLayers(p)
    val meshIds = remember(list) { list.mapTo(HashSet()) { it.first } }
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Слои с сеткой") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("Отметьте слои, которые меняет этот контроллер: один ключ узла записывает формы всех отмеченных слоёв.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Сдвиг, масштаб и поворот слоя инструментом «Трансформация» при открытом контроллере тоже записываются в ключ (слой привяжется сам, сетка не нужна).", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (list.isEmpty()) Text("В проекте нет слоёв с сеткой: выберите слой, включите режим Mesh и нажмите «Авто-сетка» (или «Кисть сетки», «Точки и линии»).", fontSize = 13.sp)
                for ((id, name) in list) {
                    val on = p.target(id) != null
                    Row(Modifier.fillMaxWidth().clickable { vm.padToggleLayer(p.id, id) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = { vm.padToggleLayer(p.id, id) })
                        Text(name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
                // привязанные слои, которых нет среди слоёв с сеткой: удалены или без сетки - не действуют
                for ((id, name, _) in bound) if (id !in meshIds) {
                    // 0.8.12: слой без сетки с трансформациями в ключах действует (сдвиг, масштаб, поворот)
                    val xfOnly = name != null && (p.target(id)?.xfCount ?: 0) > 0
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((name ?: L("Слой удалён")) + " — " + (if (xfOnly) L("только трансформация") else L("не действует")), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (xfOnly) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        TextButton({ vm.padToggleLayer(p.id, id) }) { Text("Отвязать") }
                    }
                }
                if (p.keyedCount > 0) Text("Снятие отметки удаляет формы этого слоя (Undo вернёт). Новый слой получает формы при следующем ADD KEY.", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Готово") } },
        dismissButton = { TextButton({ vm.padBindSelection(p.id) }) { Text("Привязать выделенные") } }
    )
}
