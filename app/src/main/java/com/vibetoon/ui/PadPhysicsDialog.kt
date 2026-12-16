package com.vibetoon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PadTimeline
import com.vibetoon.domain.anim.ParamPad
import com.vibetoon.domain.anim.ParamPadRig
import com.vibetoon.domain.anim.PhysEdit
import com.vibetoon.domain.anim.PhysGroup
import com.vibetoon.domain.anim.PhysIo
import com.vibetoon.domain.anim.PhysLive
import com.vibetoon.domain.anim.PhysMath
import com.vibetoon.domain.anim.PhysOut
import com.vibetoon.domain.anim.PhysSeg
import com.vibetoon.domain.ui.CurveEditorLayout
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text
import com.vibetoon.ui.shell.AdaptiveDialog
import com.vibetoon.ui.shell.coachTarget

/**
 * 0.8.25 (Бета): окно «Физика» 2D-контроллеров - на весь экран, как редактор графиков (AdaptiveDialog 1040 dp,
 * раскладка CurveEditorLayout: широкий экран - мини-холст и таймлайн слева, настройки справа; узкий - друг под другом).
 *  - мини-холст: слои контроллеров группы своими сетками с физикой + схема цепочки (корень и звенья);
 *  - «Таймлайн»: упрощённый таймлайн - только ключи осей контроллеров группы, протяжка и Play (свой кадр окна, основной
 *    холст не перестраивается); «Проба пальцем»: точку входа тянут на схеме, звенья качаются в реальном времени;
 *  - настройки: группы, вход и веса осей, звенья (жёсткость, затухание, влияние, отклик), выходы на оси контроллеров.
 * В кадре отрисовки нет выделений памяти: вершины, запись осей и состояние качания - в заранее выделенных буферах.
 */
@Composable
fun PadPhysicsDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val groups by vm.padPhys.collectAsStateWithLifecycle()
    val pads by vm.pads.collectAsStateWithLifecycle()
    val anim by vm.animation.collectAsStateWithLifecycle()
    val fps = anim.settings.fps.coerceAtLeast(1)
    val dur = anim.settings.durationFrames.coerceAtLeast(1)
    var selId by remember { mutableIntStateOf(groups.firstOrNull()?.id ?: -1) }
    val g = groups.firstOrNull { it.id == selId } ?: groups.firstOrNull()
    if (g != null && g.id != selId) selId = g.id
    var frame by remember { mutableIntStateOf(vm.frame.value.coerceIn(0, dur - 1)) }
    var playing by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    var wire by remember { mutableStateOf(false) }
    var liveU by remember { mutableFloatStateOf(0.5f) }
    var liveV by remember { mutableFloatStateOf(0.5f) }
    var tick by remember { mutableIntStateOf(0) }
    val rig = remember { ParamPadRig() }
    val drive = remember { PadDrive() }
    val phys = remember { PhysLive() }
    val input = g?.let { gg -> pads.firstOrNull { it.id == gg.input } }
    // мини-холст пересобирается при смене группы, её входа или выходов (набор слоёв), не на каждом кадре
    val preview = remember(g?.id, g?.input, g?.outs?.map { it.pad }, pads.size) { g?.let { vm.padPhysPreview(it.id) } }
    val thumbs = remember { mutableStateMapOf<Int, android.graphics.Bitmap>() }
    val thumbSize = 256
    LaunchedEffect(preview) {
        preview?.layers?.forEach { l ->
            l.texFor(thumbSize)
            if (!thumbs.containsKey(l.id)) vm.padPhysThumb(l.id, thumbSize) { b -> if (b != null) thumbs[l.id] = b }
        }
    }
    // кисти с миниатюрами - по номеру слоя мини-холста (массив, без поиска по id и упаковки чисел в кадре)
    val paints = remember(thumbs.size, preview) {
        Array(preview?.layers?.size ?: 0) { i ->
            thumbs[preview!!.layers[i].id]?.let { b ->
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                    shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                }
            }
        }
    }
    val anyPaint = paints.any { it != null }
    // живое качание: состояние с покоя при входе в режим и смене группы; настройки звеньев - без сброса качания
    LaunchedEffect(live, g?.id) {
        if (live && g != null && input != null) {
            liveU = input.x.valueAt(frame.toFloat()); liveV = input.y.valueAt(frame.toFloat())
            phys.reset(g, liveU, liveV)
        }
    }
    LaunchedEffect(g) { if (g != null && live) phys.retune(g) }
    // Play окна: кадр по часам (fps проекта), по кругу; физика - из кэша расчёта (скачок кадра не даёт большого dt)
    LaunchedEffect(playing, live) {
        if (!playing || live) return@LaunchedEffect
        var t0 = -1L; val f0 = frame
        while (true) {
            withFrameNanos { t ->
                if (t0 < 0) t0 = t
                frame = ((f0 + ((t - t0) / 1_000_000_000.0 * fps).toLong()) % dur).toInt()
            }
        }
    }
    // «Проба пальцем»: шаг физики на каждом кадре экрана; dt ограничен, пауза пропускается (PhysLive.tick)
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        var last = -1L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last < 0) 0f else ((t - last) / 1_000_000_000.0).toFloat()
                last = t
                phys.tick(liveU, liveV, dt)
                tick++
            }
        }
    }
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val dimInk = MaterialTheme.colorScheme.onSurfaceVariant

    AdaptiveDialog(
        onDismissRequest = onDismiss, title = "Физика", maxWidth = 1040.dp, scrollable = false,
        buttons = { TextButton(onClick = onDismiss) { Text("Готово") } }
    ) {
        val canvasView = @Composable { m: Modifier ->
            Box(m.clip(RoundedCornerShape(12.dp)).background(surface.copy(alpha = 0.35f))) {
                Canvas(Modifier.fillMaxSize()) {
                    @Suppress("UNUSED_VARIABLE") val redraw = tick
                    val p = preview
                    val ff = frame.toFloat()
                    // запись осей: таймлайн - кэш расчёта (все группы); проба - вход под пальцем + качание группы
                    if (live && g != null && input != null) {
                        drive.clear(); drive.put(input.id, liveU, liveV); phys.drive(pads, ff, drive)
                    } else if (!vm.padPhysDriveAt(frame, drive)) drive.clear()
                    if (p != null) {
                        p.layout(size.width, size.height)
                        p.update(pads, rig, ff, if (drive.size > 0) drive else null)
                        drawIntoCanvas { c ->
                            for (li in p.layers.indices) {
                                val l = p.layers[li]
                                val paint = paints.getOrNull(li) ?: continue
                                c.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, l.count * 2, l.pos, 0, l.tex, 0,
                                    null, 0, l.idx, 0, l.idx.size, paint)
                            }
                        }
                        if (wire || !anyPaint) for (li in p.layers.indices) {
                            val l = p.layers[li]
                            val ix = l.idx
                            var t = 0
                            while (t + 2 < ix.size) {
                                for (e in 0 until 3) {
                                    val a = ix[t + e].toInt(); val b = ix[t + (e + 1) % 3].toInt()
                                    drawLine(accent.copy(alpha = 0.55f), Offset(l.pos[a * 2], l.pos[a * 2 + 1]), Offset(l.pos[b * 2], l.pos[b * 2 + 1]), 1f)
                                }
                                t += 3
                            }
                        }
                    }
                }
                if (preview == null) Text(if (g == null) "Создайте группу физики справа" else "Нет слоёв с сеткой у контроллеров группы",
                    fontSize = 12.sp, color = dimInk, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                // схема цепочки (как маятники Live2D): корень - точка входа, звенья висят ниже; в «Пробе» её тянут пальцем
                if (g != null && input != null) ChainView(g, input, frame, live, phys, vm, tick, accent, ink, dimInk,
                    Modifier.align(Alignment.BottomStart).padding(8.dp).size(132.dp)) { u, v -> liveU = u; liveV = v }
            }
        }
        val timeline = @Composable { m: Modifier ->
            Column(m) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ frame = 0 }, enabled = !live) { Icon(Icons.Default.SkipPrevious, L("К началу")) }
                    IconButton({ playing = !playing }, enabled = !live, modifier = Modifier.coachTarget("phys:play")) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, L(if (playing) "Пауза" else "Проиграть"))
                    }
                    Text("${frame + 1} / $dur", fontSize = 12.sp, color = dimInk)
                    Spacer(Modifier.weight(1f))
                    TextButton({ live = false }) { Text("Таймлайн", color = if (!live) accent else dimInk, fontSize = 12.sp) }
                    TextButton({ playing = false; live = true }) { Text("Проба пальцем", color = if (live) accent else dimInk, fontSize = 12.sp) }
                    TextButton({ wire = !wire }) { Text("Сетка", color = if (wire) accent else dimInk, fontSize = 12.sp) }
                }
                if (g != null) KeyStrip(g, pads, frame, dur, !live, accent, ink, dimInk) { f -> playing = false; frame = f }
            }
        }
        val settings = @Composable { m: Modifier ->
            Column(m.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GroupBar(vm, groups, g, pads) { selId = it }
                if (g != null) GroupSettings(vm, g, pads)
                else Text("Группа физики связывает входной контроллер (например «Голова») с выходами (например «Волосы X/Y»): " +
                    "при движении входа звенья отстают и раскачиваются", fontSize = 12.sp, color = dimInk)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val plan = CurveEditorLayout.plan(maxWidth.value, maxHeight.value)
            if (plan.mode == CurveEditorLayout.Mode.SIDE) Row(horizontalArrangement = Arrangement.spacedBy(CurveEditorLayout.GAP_DP.dp)) {
                Column(Modifier.width(plan.graphWidthDp.dp)) {
                    canvasView(Modifier.fillMaxWidth().height((plan.graphHeightDp - 112f).coerceAtLeast(140f).dp))
                    timeline(Modifier.fillMaxWidth())
                }
                settings(Modifier.width(plan.panelWidthDp.dp).height(plan.graphHeightDp.dp))
            } else Column {
                canvasView(Modifier.fillMaxWidth().height((plan.graphHeightDp * 0.8f).coerceAtLeast(160f).dp))
                timeline(Modifier.fillMaxWidth())
                settings(Modifier.fillMaxWidth().height(plan.panelHeightDp.coerceAtLeast(180f).dp))
            }
        }
    }
}

/** Схема цепочки: квадрат площадки входа (верх = +Y), корень и звенья. В «Пробе» касание двигает точку входа. */
@Composable
private fun ChainView(
    g: PhysGroup, input: ParamPad, frame: Int, live: Boolean, phys: PhysLive, vm: MainViewModel, tick: Int,
    accent: Color, ink: Color, dim: Color, modifier: Modifier, onMove: (Float, Float) -> Unit
) {
    val n = g.segs.size.coerceIn(1, PhysMath.MAX_SEGS)
    Canvas(modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.18f)).pointerInput(live) {
        if (!live) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            fun put(x: Float, y: Float) {
                // как PadArea: v = 1 - верх площадки
                onMove((x / size.width).coerceIn(0f, 1f), (1f - y / size.height).coerceIn(0f, 1f))
            }
            put(down.position.x, down.position.y); down.consume()
            while (true) {
                val ev = awaitPointerEvent()
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                put(c.position.x, c.position.y); c.consume()
            }
        }
    }) {
        @Suppress("UNUSED_VARIABLE") val redraw = tick
        val w = size.width; val h = size.height
        drawRect(dim.copy(alpha = 0.6f), style = Stroke(1f))
        drawLine(dim.copy(alpha = 0.3f), Offset(w / 2, 0f), Offset(w / 2, h), 1f)
        drawLine(dim.copy(alpha = 0.3f), Offset(0f, h / 2), Offset(w, h / 2), 1f)
        // корень в долях полуоси (−1..1), звенья - корень + отставание; висят ниже корня на постоянный шаг (вид)
        val ext = maxOf(1f, kotlin.math.abs(g.inX), kotlin.math.abs(g.inY)) * 1.25f
        val ff = frame.toFloat()
        val rx = if (live) phys.rootX else PhysMath.root(input.x.valueAt(ff), g.inX)
        val ry = if (live) phys.rootY else PhysMath.root(input.y.valueAt(ff), g.inY)
        fun sx(x: Float) = w / 2 + x / ext * (w / 2)
        fun sy(y: Float) = h / 2 - y / ext * (h / 2)   // +Y - вверх, как на площадке контроллера
        val gap = h * 0.12f
        var px = sx(rx); var py = sy(ry)
        drawCircle(ink, 5f, Offset(px, py))
        for (s in 0 until n) {
            val lx = if (live) phys.lag(s, 0) else vm.padPhysLagAt(frame, g.id, s, 0)
            val ly = if (live) phys.lag(s, 1) else vm.padPhysLagAt(frame, g.id, s, 1)
            val qx = sx(rx + lx); val qy = sy(ry + ly) + gap * (s + 1)
            drawLine(accent, Offset(px, py), Offset(qx, qy), 2f)
            drawCircle(accent, 4.5f, Offset(qx, qy))
            px = qx; py = qy
        }
    }
}

/** Упрощённый таймлайн: строка на контроллер группы (вход и выходы) с ключами его осей; касание и протяжка - кадр. */
@Composable
private fun KeyStrip(g: PhysGroup, pads: List<ParamPad>, frame: Int, dur: Int, enabled: Boolean, accent: Color, ink: Color, dim: Color, onFrame: (Int) -> Unit) {
    val ids = remember(g.input, g.outs) { (listOf(g.input) + g.outs.map { it.pad }).distinct() }
    val rows = ids.mapNotNull { id -> pads.firstOrNull { it.id == id } }
    val keys = remember(rows) { rows.map { PadTimeline.frames(pads, it.id) } }
    val rowH = 20.dp
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(84.dp)) {
            for ((i, p) in rows.withIndex()) Text((if (i == 0) "→ " else "← ") + p.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (i == 0) ink else dim, modifier = Modifier.height(rowH).padding(top = 3.dp))
        }
        Canvas(Modifier.weight(1f).height(rowH * rows.size.coerceAtLeast(1)).pointerInput(dur, enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                fun at(x: Float) = ((x / size.width) * (dur - 1)).toInt().coerceIn(0, dur - 1)
                onFrame(at(down.position.x)); down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    onFrame(at(c.position.x)); c.consume()
                }
            }
        }) {
            val w = size.width
            val rh = rowH.toPx()
            fun fx(f: Int) = if (dur <= 1) 0f else f.toFloat() / (dur - 1) * w
            for (i in rows.indices) {
                val cy = rh * i + rh / 2
                drawLine(dim.copy(alpha = 0.25f), Offset(0f, cy), Offset(w, cy), 1f)
                for (f in keys[i]) {
                    val x = fx(f); val r = rh * 0.26f
                    // ромб ключа (как на таймлайне 2D): 4 линии, без Path - без выделений в кадре
                    val c = if (i == 0) accent else ink
                    drawLine(c, Offset(x, cy - r), Offset(x + r, cy), 2f); drawLine(c, Offset(x + r, cy), Offset(x, cy + r), 2f)
                    drawLine(c, Offset(x, cy + r), Offset(x - r, cy), 2f); drawLine(c, Offset(x - r, cy), Offset(x, cy - r), 2f)
                }
            }
            val x = fx(frame)
            drawLine(Color(0xFFFF7043), Offset(x, 0f), Offset(x, size.height), 2f)
        }
    }
}

/** Строка групп: выбор, новая группа. */
@Composable
private fun GroupBar(vm: MainViewModel, groups: List<PhysGroup>, g: PhysGroup?, pads: List<ParamPad>, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        for (gr in groups) TextButton({ onSelect(gr.id) }) {
            Text(gr.name, fontSize = 12.sp, maxLines = 1, color = if (gr.id == g?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton({
            val inp = vm.padActiveNow()?.id ?: pads.firstOrNull()?.id ?: return@OutlinedButton
            val target = pads.firstOrNull { it.id != inp }?.id ?: -1
            val id = vm.padPhysAdd(inp, target)
            if (id >= 0) onSelect(id)
        }, enabled = pads.isNotEmpty() && groups.size < PhysMath.MAX_GROUPS, modifier = Modifier.coachTarget("phys:add")) {
            Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text("Группа", fontSize = 12.sp)
        }
    }
}

/** Ползунок с подписью и значением (быстрые изменения одного поля сливаются в одну запись Undo - см. padPhysEdit). */
@Composable
private fun PhysSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, Modifier.weight(1f).height(32.dp), valueRange = range)
        Text("%.2f".format(value), fontSize = 11.sp, modifier = Modifier.width(40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Выбор контроллера из списка. */
@Composable
private fun PadPick(label: String, pads: List<ParamPad>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Box {
            OutlinedButton({ open = true }) { Text(pads.firstOrNull { it.id == selected }?.name ?: "(нет)", fontSize = 12.sp, maxLines = 1) }
            DropdownMenu(open, { open = false }) {
                for (p in pads) DropdownMenuItem(text = { Text(p.name, fontSize = 13.sp) }, onClick = { open = false; onPick(p.id) })
            }
        }
    }
}

/** Вкладка-кнопка («Вход» / «Выход»), как вкладки Input settings / Output settings в Live2D. */
@Composable
private fun PhysTab(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(10.dp), modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    ) { Text(label, fontSize = 13.sp, maxLines = 1, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}

/** Строка таблицы: «Влияние» (ползунок, %) и «Отражение» (флажок) - как столбцы Effect / Reflect в Live2D. */
@Composable
private fun EffectRow(label: String, effect: Float, max: Float, reflect: Boolean, onEffect: (Float) -> Unit, onReflect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(88.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(effect.coerceIn(0f, max), onEffect, Modifier.weight(1f).height(32.dp), valueRange = 0f..max)
        Text("${Math.round(effect * 100)}%", fontSize = 11.sp, modifier = Modifier.width(44.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.material3.Checkbox(reflect, onReflect)
    }
}

/** Группа выбора (несколько вариантов в ряд), выбранный - цветом. */
@Composable
private fun ChoiceRow(label: String, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, modifier = Modifier.width(88.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        for ((k, it) in items.withIndex()) TextButton({ onPick(k) }) {
            Text(it, fontSize = 12.sp, maxLines = 1, color = if (k == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 0.8.26: настройки группы как Live2D Physics Settings - явные вкладки «Вход» (какой контроллер и какие его оси
 * раскачивают цепочку: влияние и отражение по осям) и «Выход» (какую ось какого контроллера двигает звено), ниже -
 * «Маятник» (звенья). Сверху - связка «вход → звенья → выходы» и подсказка, если физике что-то мешает.
 */
@Composable
private fun GroupSettings(vm: MainViewModel, g: PhysGroup, pads: List<ParamPad>) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    fun edit(key: String, merge: Boolean, f: (PhysGroup) -> PhysGroup) = vm.padPhysEdit(g.id, key, merge, f)
    var tab by remember { mutableIntStateOf(PhysIo.TAB_IN) }
    var segSel by remember(g.id) { mutableIntStateOf(0) }
    val inp = pads.firstOrNull { it.id == g.input }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(g.name, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Вкл.", fontSize = 12.sp)
        Switch(g.enabled, { on -> edit("on", false) { it.copy(enabled = on) } }, Modifier.padding(horizontal = 4.dp))
        IconButton({ vm.padPhysDelete(g.id) }) { Icon(Icons.Default.Delete, L("Удалить группу физики")) }
    }
    // связка: Вход (оси) → N звеньев → выходы (контроллер: ось)
    val inAxes = buildList {
        if (inp != null && PhysIo.inEffect(g, 0) > 0f) add(inp.x.name)
        if (inp != null && PhysIo.inputAxes(inp) == 2 && PhysIo.inEffect(g, 1) > 0f) add(inp.y.name)
    }
    val outText = g.outs.mapNotNull { o -> pads.firstOrNull { it.id == o.pad }?.let { p -> p.name + ": " + (if (o.axis == 1) p.y.name else p.x.name) } }
    Text((inp?.name ?: L("(нет)")) + (if (inAxes.isEmpty()) "" else " (" + inAxes.joinToString(", ") + ")") + "  →  " + L("Звеньев") + ": ${g.segs.size}  →  " +
        (if (outText.isEmpty()) L("(нет)") else outText.joinToString(", ")), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
    when (PhysIo.issue(g, pads)) {
        PhysIo.NO_INPUT -> Text("Выберите контроллер входа на вкладке «Вход»", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.NO_OUTPUT -> Text("Добавьте выход на вкладке «Выход»: без выхода физика ничего не двигает", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.NO_EFFECT -> Text("У входа нулевое влияние по всем осям: цепочка не раскачивается", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.SAME_AXIS -> Text("Выход пишет в контроллер входа: лучше выбрать другой контроллер (например волосы)", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        else -> {}
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PhysTab(L("Вход"), tab == PhysIo.TAB_IN, Modifier.weight(1f).coachTarget("phys:in")) { tab = PhysIo.TAB_IN }
        PhysTab(L("Выход") + " (${g.outs.size})", tab == PhysIo.TAB_OUT, Modifier.weight(1f).coachTarget("phys:out")) { tab = PhysIo.TAB_OUT }
    }
    if (tab == PhysIo.TAB_IN) {
        Text("Что раскачивает цепочку: контроллер и его оси", fontSize = 11.sp, color = dim)
        PadPick("Контроллер", pads, g.input) { id -> edit("in", false) { it.copy(input = id) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Ось", fontSize = 11.sp, color = dim, modifier = Modifier.width(88.dp))
            Text("Влияние", fontSize = 11.sp, color = dim, modifier = Modifier.weight(1f))
            Text("Отражение", fontSize = 11.sp, color = dim)
        }
        if (inp != null) {
            EffectRow(inp.x.name + " ↔", PhysIo.inEffect(g, 0), PhysMath.MAX_IN, PhysIo.inReflect(g, 0),
                { v -> edit("ix", true) { PhysIo.withIn(it, 0, v, PhysIo.inReflect(it, 0)) } }, { r -> edit("ixr", false) { PhysIo.withIn(it, 0, PhysIo.inEffect(it, 0), r) } })
            if (PhysIo.inputAxes(inp) == 2) EffectRow(inp.y.name + " ↕", PhysIo.inEffect(g, 1), PhysMath.MAX_IN, PhysIo.inReflect(g, 1),
                { v -> edit("iy", true) { PhysIo.withIn(it, 1, v, PhysIo.inReflect(it, 1)) } }, { r -> edit("iyr", false) { PhysIo.withIn(it, 1, PhysIo.inEffect(it, 1), r) } })
            else Text("У контроллера одна ось", fontSize = 11.sp, color = dim)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Что двигает цепочка: ось контроллера (например волосы)", fontSize = 11.sp, color = dim, modifier = Modifier.weight(1f))
            TextButton({
                val t = pads.firstOrNull { it.id != g.input } ?: pads.first()
                edit("out+", false) { PhysEdit.addOut(it, PhysOut(t.id, 0, 0)) }
            }, enabled = g.outs.size < PhysMath.MAX_OUTS && pads.isNotEmpty()) { Text("+ выход", fontSize = 12.sp) }
        }
        if (g.outs.isEmpty()) Text("Выходов нет", fontSize = 12.sp, color = dim)
        for ((i, o) in g.outs.withIndex()) {
            val tp = pads.firstOrNull { it.id == o.pad }
            fun set(merge: Boolean, k: String, f: (PhysOut) -> PhysOut) = edit("o$i$k", merge) { PhysEdit.setOut(it, i, PhysIo.fixOut(f(it.outs[i]), pads)) }
            androidx.compose.material3.Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                Column(Modifier.padding(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(L("Выход") + " ${i + 1}", fontSize = 12.sp, modifier = Modifier.weight(1f), color = dim)
                        IconButton({ edit("out-", false) { PhysEdit.removeOut(it, i) } }) { Icon(Icons.Default.Delete, L("Удалить выход")) }
                    }
                    PadPick("Контроллер", pads, o.pad) { id -> set(false, "p") { it.copy(pad = id) } }
                    ChoiceRow(L("Ось"), listOfNotNull(tp?.x?.name ?: "X", tp?.y?.takeIf { it.divisions > 0 }?.name), o.axis) { a -> set(false, "a") { it.copy(axis = a) } }
                    ChoiceRow(L("Тип"), listOf(L("влево-вправо"), L("вверх-вниз")), o.comp) { c -> set(false, "c") { it.copy(comp = c) } }
                    if (g.segs.size > 1) ChoiceRow(L("Звено"), g.segs.indices.map { "${it + 1}" }, PhysMath.segOf(o, g.segs.size)) { k ->
                        set(false, "s") { it.copy(seg = if (k == g.segs.size - 1) -1 else k) }
                    }
                    EffectRow(L("Влияние"), PhysIo.outEffect(o), PhysMath.MAX_SCALE, PhysIo.outReflect(o),
                        { v -> set(true, "m") { PhysIo.withOut(it, v, PhysIo.outReflect(it)) } }, { r -> set(false, "mr") { PhysIo.withOut(it, PhysIo.outEffect(it), r) } })
                }
            }
        }
    }
    HorizontalDivider()
    // Маятник (Pendulum settings): звенья цепочки - выбор звена и его настройки, готовые наборы
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Маятник", fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton({ edit("seg+", false) { PhysEdit.addSeg(it) }; segSel = (g.segs.size).coerceAtMost(PhysMath.MAX_SEGS - 1) },
            enabled = g.segs.size < PhysMath.MAX_SEGS) { Text("+ звено", fontSize = 12.sp) }
    }
    ChoiceRow(L("Набор"), listOf(L("Мягко"), L("Упруго"), L("Тяжело")), -1) { k -> edit("pre", false) { PhysEdit.preset(it, k) }; segSel = 0 }
    val si = segSel.coerceIn(0, g.segs.size - 1)
    ChoiceRow(L("Звено"), g.segs.indices.map { "${it + 1}" }, si) { segSel = it }
    if (g.segs.size > 1) TextButton({ edit("seg-", false) { PhysEdit.removeSeg(it, si) }; segSel = 0 }) { Text(L("Убрать звено") + " ${si + 1}", fontSize = 12.sp) }
    val s = g.segs[si]
    fun setSeg(k: String, f: (PhysSeg) -> PhysSeg) = edit("s$si$k", true) { gg -> PhysEdit.setSeg(gg, si, f(gg.segs[si.coerceIn(0, gg.segs.size - 1)])) }
    PhysSlider(L("Жёсткость"), s.stiffness, 0f..1f) { v -> setSeg("k") { it.copy(stiffness = v) } }
    PhysSlider(L("Затухание"), s.damping, 0f..1f) { v -> setSeg("d") { it.copy(damping = v) } }
    PhysSlider(L("Влияние"), s.influence, 0f..PhysMath.MAX_INFLUENCE) { v -> setSeg("g") { it.copy(influence = v) } }
    PhysSlider(L("Отклик"), s.response, 0f..1f) { v -> setSeg("r") { it.copy(response = v) } }
}
