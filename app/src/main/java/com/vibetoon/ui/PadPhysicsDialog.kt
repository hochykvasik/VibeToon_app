package com.vibetoon.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List as ListIcon
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibetoon.domain.anim.PadDrive
import com.vibetoon.domain.anim.PhysDemo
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
import com.vibetoon.domain.ui.PhysDialogLayout
import com.vibetoon.domain.ui.PhysGroupList
import com.vibetoon.domain.ui.PhysView
import com.vibetoon.domain.ui.ResizeLook
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text
import com.vibetoon.ui.shell.AdaptiveDialog
import com.vibetoon.ui.shell.coachTarget

/**
 * 0.8.25 (Бета): окно «Физика» 2D-контроллеров - на весь экран, как редактор графиков (AdaptiveDialog 1040 dp,
 * раскладка CurveEditorLayout: широкий экран - мини-холст и таймлайн слева, настройки справа; узкий - друг под другом).
 *  - мини-холст: слои контроллеров группы с физикой + схема цепочки (корень и звенья);
 *  - «Таймлайн»: упрощённый таймлайн - только ключи осей контроллеров группы, протяжка и Play (свой кадр окна, основной
 *    холст не перестраивается); «Проба пальцем»: точку входа тянут на схеме, звенья качаются в реальном времени;
 *  - настройки: группы, вход, звенья, выходы, «Дыхание».
 * В кадре отрисовки нет выделений памяти: вершины, запись осей и состояние качания - в заранее выделенных буферах.
 *
 * 0.8.27: мини-холст повторяет холст целиком (трансформации и Warp/Perspective контроллеров у слоёв и групп, пины,
 * слои внутри привязанных групп); разделы «Вход», «Маятник», «Выход», «Дыхание» - скруглённые таблицы с рамкой и
 * разделителями (как таблицы Live2D); раскладка без наложений в портрете и ландшафте телефона («Готово» - в заголовке,
 * настройки занимают остаток высоты); точка входа на схеме - под пальцем.
 *
 * 0.8.29: мини-холст - щипок двумя пальцами (масштаб [PhysView]), протяжка - сдвиг, двойной тап и «1:1» - сброс;
 * масштаб и сдвиг - свойства слоя рисования (graphicsLayer): кадр мини-холста при этом не перерисовывается, сцена
 * редактора не пересчитывается. Под мини-холстом в узком окне - ручка высоты (цвет темы, как хват таймлайна).
 * Схема цепочки читает кадр, такт и точку входа в фазе рисования - Play и «Проба пальцем» не перекомпоновывают окно.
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
    // 0.8.29: масштаб и сдвиг мини-холста (только вид окна)
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    val zoomed by remember { derivedStateOf { zoom > PhysView.ZOOMED } }
    val userCanvasH by vm.padPhysCanvasH.collectAsStateWithLifecycle()
    var dragCanvasH by remember { mutableFloatStateOf(-1f) }
    val rig = remember { ParamPadRig() }
    val drive = remember { PadDrive() }
    val phys = remember { PhysLive() }
    phys.loopSec = dur.toFloat() / fps   // 0.8.30: «Дыхание» в пробе - с той же скоростью, что на таймлайне
    val input = g?.let { gg -> pads.firstOrNull { it.id == gg.input } }
    val inputHasY = input != null && input.y.divisions > 0
    // мини-холст пересобирается при смене группы, её входа или выходов (набор слоёв), не на каждом кадре
    // 0.8.27: и при новых ключах форм/трансформаций контроллеров группы (targets меняются только при ADD KEY)
    val previewTargets = g?.let { gg -> pads.filter { p -> p.id == gg.input || gg.outs.any { it.pad == p.id } }.map { it.targets } }
    val preview = remember(g?.id, g?.input, g?.outs?.map { it.pad }, pads.size, previewTargets) { g?.let { vm.padPhysPreview(it.id) } }
    val thumbs = remember { mutableStateMapOf<Int, android.graphics.Bitmap>() }
    LaunchedEffect(preview) {
        preview?.layers?.forEach { l ->
            val sz = l.recommendedThumbSize()
            l.texFor(sz)
            val cur = thumbs[l.id]
            if (cur == null || cur.width != sz) vm.padPhysThumb(l.id, sz) { b -> if (b != null) thumbs[l.id] = b }
        }
    }
    // кисти с миниатюрами - по номеру слоя мини-холста (массив, без поиска по id и упаковки чисел в кадре)
    val paints = remember(thumbs.size, preview) {
        Array(preview?.layers?.size ?: 0) { i ->
            thumbs[preview!!.layers[i].id]?.let { b ->
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
                    shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                    // 0.8.28: прозрачность слоя и обтравка по основе - как на холсте
                    val l = preview!!.layers[i]
                    alpha = (l.alpha.coerceIn(0f, 1f) * 255f).toInt()
                    if (l.clipped) xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
                }
            }
        }
    }
    val anyPaint = paints.any { it != null }
    // живое качание: состояние с покоя при входе в режим и смене группы; настройки звеньев - без сброса качания
    LaunchedEffect(live, g?.id) {
        if (live && g != null) {
            liveU = input?.x?.valueAt(frame.toFloat()) ?: 0.5f; liveV = input?.y?.valueAt(frame.toFloat()) ?: 0.5f
            phys.reset(g, liveU, liveV, inputHasY)
        }
    }
    LaunchedEffect(g) { if (g != null && live) phys.retune(g) }
    // 0.8.28 / 0.8.39: пробный толчок после правки входов, звеньев, выходов или дыхания (PhysDemo)
    var demoTimer by remember { mutableStateOf(false) }
    val segsKey = g?.let { listOf(it.inX, it.inY, it.inXDir, it.inYDir, it.segs, it.outs, it.breath, it.breathDir, it.breathRate) }
    var segsSeen by remember(g?.id) { mutableStateOf(segsKey) }
    LaunchedEffect(segsKey) {
        val gg = g
        if (gg == null || live || segsKey == segsSeen) return@LaunchedEffect
        segsSeen = segsKey
        kotlinx.coroutines.delay(PhysDemo.DEBOUNCE_MS)
        val u0 = input?.x?.valueAt(frame.toFloat()) ?: 0.5f
        val v0 = if (inputHasY) input?.y?.valueAt(frame.toFloat()) ?: 0.5f else 0.5f
        val useY = inputHasY && PhysIo.inEffect(gg, 0) <= 0f
        val dir = PhysDemo.dir(if (useY) v0 else u0)
        playing = false
        phys.reset(gg, u0, v0, inputHasY)
        liveU = u0; liveV = v0; demoTimer = true
        try {
            var t0 = -1L; var last = -1L
            while (true) {
                val done = withFrameNanos { t ->
                    if (t0 < 0) { t0 = t; last = t }
                    val ts = ((t - t0) / 1_000_000_000.0).toFloat(); val dt = ((t - last) / 1_000_000_000.0).toFloat()
                    last = t
                    val off = dir * PhysDemo.offset(ts)
                    if (useY) liveV = v0 + off else liveU = u0 + off
                    phys.tick(liveU, liveV, dt)
                    tick++
                    ts >= PhysDemo.SECONDS
                }
                if (done || live) break
            }
        } finally { demoTimer = false }
    }
    // 0.8.39: если на входном контроллере ещё нет ключей движения (<2) и не включено «Дыхание», Play качает вход плавной волной
    val hasInputKeys = input != null && (input.x.keys.size >= 2 || input.y.keys.size >= 2)
    val autoWavePlay = playing && !live && g != null && !hasInputKeys && g.breath == 0f
    val demo = demoTimer || autoWavePlay
    // Play окна: кадр по часам (fps проекта), по кругу; при отсутствии ключей входа — живое пробное качание
    LaunchedEffect(playing, live, autoWavePlay, g?.id) {
        if (!playing || live) return@LaunchedEffect
        val gg = g
        val u0 = input?.x?.valueAt(frame.toFloat()) ?: 0.5f
        val v0 = if (inputHasY) input?.y?.valueAt(frame.toFloat()) ?: 0.5f else 0.5f
        val useY = gg != null && inputHasY && PhysIo.inEffect(gg, 0) <= 0f
        if (autoWavePlay && gg != null) {
            phys.reset(gg, u0, v0, inputHasY)
            liveU = u0; liveV = v0
        }
        var t0 = -1L; var last = -1L; val f0 = frame
        while (true) {
            withFrameNanos { t ->
                if (t0 < 0) { t0 = t; last = t }
                val ts = ((t - t0) / 1_000_000_000.0).toFloat()
                val dt = ((t - last) / 1_000_000_000.0).toFloat()
                last = t
                frame = ((f0 + (ts * fps).toLong()) % dur).toInt()
                if (autoWavePlay && gg != null) {
                    val wave = 0.22f * kotlin.math.sin(ts * (2.0 * Math.PI / 1.6)).toFloat()
                    if (useY) { liveU = u0; liveV = (v0 + wave).coerceIn(0f, 1f) }
                    else { liveU = (u0 + wave).coerceIn(0f, 1f); liveV = v0 }
                    phys.tick(liveU, liveV, dt)
                    tick++
                }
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
        // 0.8.27: «Готово» - в заголовке: на низком экране (ландшафт телефона) строка кнопок съедала мини-холст
        headerActions = { TextButton(onClick = onDismiss) { Text("Готово") } },
        // 0.8.28: подсказки урока «Физика 2D-контроллера» видны поверх окна
        overlay = { if (com.vibetoon.ui.shell.Coach.session != null) com.vibetoon.ui.shell.CoachOverlay(dialog = true) }
    ) {
        val canvasView = @Composable { m: Modifier ->
            BoxWithConstraints(m.clip(RoundedCornerShape(14.dp)).background(surface.copy(alpha = 0.35f))
                // 0.8.29: щипок - масштаб вокруг центра пальцев, протяжка - сдвиг (в пределах картинки); схема цепочки в
                // «Пробе пальцем» забирает касание себе (событие уже поглощено - щипок не начинается)
                .pointerInput(Unit) {
                    detectTransformGestures { c, pan, z, _ ->
                        val z0 = zoom; val z1 = PhysView.zoom(z0 * z)
                        panX = PhysView.pinch(panX, c.x, z0, z1, pan.x, size.width.toFloat())
                        panY = PhysView.pinch(panY, c.y, z0, z1, pan.y, size.height.toFloat())
                        zoom = z1
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { c ->
                        if (zoom > PhysView.ZOOMED) { zoom = 1f; panX = 0f; panY = 0f }
                        else {
                            panX = PhysView.pinch(0f, c.x, 1f, PhysView.TAP_ZOOM, 0f, size.width.toFloat())
                            panY = PhysView.pinch(0f, c.y, 1f, PhysView.TAP_ZOOM, 0f, size.height.toFloat())
                            zoom = PhysView.TAP_ZOOM
                        }
                    })
                }) {
                // схема входа - крупнее на большом мини-холсте (пальцу удобнее), но не больше половины меньшей стороны
                val chainDp = PhysDialogLayout.chainDp(maxWidth.value, maxHeight.value)
                Canvas(Modifier.fillMaxSize().graphicsLayer {
                    // 0.8.29: масштаб и сдвиг читаются здесь (фаза слоя): щипок меняет матрицу слоя, кадр не перерисовывается
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = zoom; scaleY = zoom; translationX = panX; translationY = panY
                }) {
                    @Suppress("UNUSED_VARIABLE") val redraw = tick
                    val p = preview
                    val ff = frame.toFloat()
                    // запись осей: таймлайн - кэш расчёта (все группы); проба или автокачание Play без ключей - живой шаг
                    if ((live || demo) && g != null) {
                        drive.clear(); if (input != null) drive.put(input.id, liveU, liveV); phys.drive(pads, ff, drive)
                    } else if (!vm.padPhysDriveAt(frame, drive)) drive.clear()
                    if (p != null) {
                        p.layout(size.width, size.height)
                        p.update(pads, rig, ff, if (drive.size > 0) drive else null)
                        drawIntoCanvas { c ->
                            // 0.8.28: основа с обтравочными слоями - в отдельном слое холста, обтравка рисуется только поверх
                            // основы (SRC_ATOP); обтравочный слой без основы на мини-холсте не рисуется
                            val nc = c.nativeCanvas
                            var clipOpen = false
                            for (li in p.layers.indices) {
                                val l = p.layers[li]
                                if (!l.clipped) {
                                    if (clipOpen) { nc.restore(); clipOpen = false }
                                    if (p.layers.getOrNull(li + 1)?.clipped == true) { nc.saveLayer(null as android.graphics.RectF?, null); clipOpen = true }
                                } else if (!clipOpen) continue
                                val paint = paints.getOrNull(li) ?: continue
                                nc.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, l.count * 2, l.pos, 0, l.tex, 0,
                                    null, 0, l.idx, 0, l.idx.size, paint)
                            }
                            if (clipOpen) nc.restore()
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
                if (preview == null) Text(if (g == null) "Создайте группу физики" else "Нет слоёв у контроллеров группы",
                    fontSize = 12.sp, color = dimInk, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                if (live) Text("Ведите пальцем по схеме", fontSize = 11.sp, color = accent,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                else if (demoTimer) Text("Пробное качание с новыми настройками", fontSize = 11.sp, color = accent,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                else if (autoWavePlay) Text("Пробное качание (на входе нет ключей движения)", fontSize = 11.sp, color = accent,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                else if (!zoomed && preview != null) Text("Два пальца - масштаб, двойной тап - сброс", fontSize = 10.sp, color = dimInk.copy(alpha = 0.8f),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
                // 0.8.29: сброс масштаба мини-холста
                val resetDesc = L("Сбросить масштаб")
                if (zoomed) ModeChip("1:1", true, Modifier.align(Alignment.TopEnd).padding(6.dp).semantics { contentDescription = resetDesc }) {
                    zoom = 1f; panX = 0f; panY = 0f
                }
                // схема цепочки: площадка входа, звенья висят ниже; в «Пробе» точку входа ведут пальцем
                // 0.8.29: кадр, такт и точка входа - лямбдами (читаются при рисовании схемы, без перекомпоновки окна)
                if (g != null) ChainView(g, input, { frame }, live, demo, { liveU }, { liveV }, phys, vm, { tick }, accent, ink, dimInk,
                    Modifier.align(Alignment.BottomStart).padding(8.dp).size(chainDp.dp)) { u, v -> liveU = u; liveV = v }
            }
        }
        val timeline = @Composable { m: Modifier ->
            Column(m) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ frame = 0 }, enabled = !live, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.SkipPrevious, L("К началу")) }
                    IconButton({ playing = !playing }, enabled = !live, modifier = Modifier.size(40.dp).coachTarget("phys:play")) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, L(if (playing) "Пауза" else "Проиграть"))
                    }
                    Text("${frame + 1} / $dur", fontSize = 12.sp, color = dimInk, maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        ModeChip("Таймлайн", !live) { live = false }
                        ModeChip("Проба пальцем", live) { playing = false; live = true }
                        ModeChip("Сетка", wire) { wire = !wire }
                    }
                }
                if (g != null) KeyStrip(g, pads, frame, dur, !live, accent, ink, dimInk) { f -> playing = false; frame = f }
            }
        }
        val settings = @Composable { m: Modifier ->
            Column(m.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupBar(vm, groups, g, pads) { selId = it }
                if (g != null) GroupSettings(vm, g, pads, dur.toFloat() / fps)
                else Text("Группа физики связывает входной контроллер (например «Голова») с выходами (например «Волосы X/Y»): " +
                    "при движении входа звенья отстают и раскачиваются", fontSize = 12.sp, color = dimInk)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val plan = CurveEditorLayout.plan(maxWidth.value, maxHeight.value)
            val boxH = maxHeight
            // 0.8.27: высоты не складываются сверх окна: мини-холст - остаток после таймлайна (слева) или доля высоты,
            // настройки - весь остаток (раньше в портрете телефона 0.8·график + таймлайн + настройки выходили за окно)
            if (plan.mode == CurveEditorLayout.Mode.SIDE) Row(Modifier.height(maxHeight), horizontalArrangement = Arrangement.spacedBy(CurveEditorLayout.GAP_DP.dp)) {
                Column(Modifier.width(plan.graphWidthDp.dp).fillMaxSize()) {
                    canvasView(Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp))
                    timeline(Modifier.fillMaxWidth())
                }
                settings(Modifier.width(plan.panelWidthDp.dp).fillMaxSize())
            } else Column(Modifier.height(maxHeight)) {
                // 0.8.29: высота мини-холста - ручкой под ним (портрет телефона); двойной тап по ручке - как было
                val autoH = PhysDialogLayout.canvasHeight(userCanvasH, plan.graphHeightDp, boxH.value)
                val canvasH = if (dragCanvasH >= 0f) dragCanvasH else autoH
                canvasView(Modifier.fillMaxWidth().height(canvasH.dp))
                var h0 by remember { mutableFloatStateOf(0f) }
                CanvasHeightHandle(
                    onStart = { h0 = canvasH },
                    onDrag = { dy -> dragCanvasH = PhysDialogLayout.dragCanvas(h0, dy, boxH.value) },
                    onEnd = { if (dragCanvasH >= 0f) { vm.padSetPhysCanvasH(dragCanvasH); dragCanvasH = -1f } },
                    onReset = { dragCanvasH = -1f; vm.padSetPhysCanvasH(PhysDialogLayout.AUTO) })
                timeline(Modifier.fillMaxWidth())
                settings(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/** Режим таймлайна/пробы/сетки: подсвеченный выбранный, скруглённый, как чипы приложения. */
@Composable
private fun ModeChip(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(16.dp), modifier = modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        color = if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        border = BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    ) { Text(label, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant) }
}

/**
 * 0.8.29: ручка высоты мини-холста - полоска цвета темы, как хват над нижним таймлайном ([ResizeLook]). Протяжка вверх -
 * ниже мини-холст (больше места настройкам), вниз - выше; [onDrag] получает сдвиг от начала протяжки в dp. Двойной тап -
 * высота по раскладке. Взятая ручка - цвет `primary`.
 */
@Composable
private fun CanvasHeightHandle(onStart: () -> Unit, onDrag: (Float) -> Unit, onEnd: () -> Unit, onReset: () -> Unit) {
    val density = LocalDensity.current.density
    val desc = L("Высота мини-холста: потяните вверх или вниз, двойной тап - как было")
    var held by remember { mutableStateOf(false) }
    val tone = if (held) MaterialTheme.colorScheme.primary.copy(alpha = ResizeLook.ACTIVE_ALPHA) else MaterialTheme.colorScheme.outline.copy(alpha = ResizeLook.IDLE_ALPHA)
    // жесты живут дольше одной перекомпоновки: свежие обработчики (текущая высота мини-холста и окна) - через rememberUpdatedState
    val start by androidx.compose.runtime.rememberUpdatedState(onStart)
    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val end by androidx.compose.runtime.rememberUpdatedState(onEnd)
    val reset by androidx.compose.runtime.rememberUpdatedState(onReset)
    Box(Modifier.fillMaxWidth().height(PhysDialogLayout.HANDLE_DP.dp).semantics { contentDescription = desc }
        .pointerInput(Unit) {
            var acc = 0f
            detectVerticalDragGestures(onDragStart = { acc = 0f; held = true; start() }, onDragEnd = { held = false; end() },
                onDragCancel = { held = false; end() }) { ch, dy -> ch.consume(); acc += dy / density; drag(acc) }
        }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset() }) },
        contentAlignment = Alignment.Center) {
        Box(Modifier.width(ResizeLook.BAR_LEN_DP.dp).height(ResizeLook.BAR_THICK_DP.dp).clip(RoundedCornerShape(2.dp)).background(tone))
    }
}

/**
 * Схема цепочки: квадрат площадки входа (верх = +Y) - точка входа там же, где на площадке контроллера (в «Пробе» -
 * под пальцем); звенья висят ниже точки, отставание - в долях полуоси. «Дыхание» качает звенья и без входа.
 */
@Composable
private fun ChainView(
    g: PhysGroup, input: ParamPad?, frameOf: () -> Int, live: Boolean, demo: Boolean, demoU: () -> Float, demoV: () -> Float, phys: PhysLive, vm: MainViewModel, tickOf: () -> Int,
    accent: Color, ink: Color, dim: Color, modifier: Modifier, onMove: (Float, Float) -> Unit
) {
    val n = g.segs.size.coerceIn(1, PhysMath.MAX_SEGS)
    var fingerU by remember { mutableFloatStateOf(-1f) }
    var fingerV by remember { mutableFloatStateOf(-1f) }
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.18f)).pointerInput(live) {
        if (!live) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            fun put(x: Float, y: Float) {
                // как PadArea: v = 1 - верх площадки
                val u = (x / size.width).coerceIn(0f, 1f); val v = (1f - y / size.height).coerceIn(0f, 1f)
                fingerU = u; fingerV = v
                onMove(u, v)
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
        @Suppress("UNUSED_VARIABLE") val redraw = tickOf()
        val frame = frameOf()
        val w = size.width; val h = size.height
        drawRect(dim.copy(alpha = 0.6f), style = Stroke(1f))
        drawLine(dim.copy(alpha = 0.3f), Offset(w / 2, 0f), Offset(w / 2, h), 1f)
        drawLine(dim.copy(alpha = 0.3f), Offset(0f, h / 2), Offset(w, h / 2), 1f)
        val ff = frame.toFloat()
        // точка входа на площадке (0..1 по осям); без контроллера - центр
        val u = if (live && fingerU >= 0f) fingerU else if (demo) demoU() else input?.x?.valueAt(ff) ?: 0.5f
        val v = if (live && fingerV >= 0f) fingerV else if (demo) demoV() else (if (input != null && input.y.divisions > 0) input.y.valueAt(ff) else 0.5f)
        val sim = live || demo
        var px = u * w; var py = (1f - v) * h
        drawCircle(ink, 6f, Offset(px, py))
        // отставание звеньев (доли полуоси) -> пиксели площадки; звенья висят ниже точки на постоянный шаг (вид)
        val ext = maxOf(1f, kotlin.math.abs(g.inX), kotlin.math.abs(g.inY), kotlin.math.abs(g.breath)) * 1.25f
        val kx = w / 2 / ext; val ky = h / 2 / ext
        // 0.8.28: длина звена - от «Жёсткости» (мягкое длиннее), толщина - от «Влияния» (PhysDemo)
        val x0 = px; val y0 = py
        var hang = 0f
        for (s in 0 until n) {
            val sg = g.segs[s.coerceAtMost(g.segs.size - 1)]
            hang += h * PhysDemo.segGap(sg.stiffness)
            val lx = if (sim) phys.lag(s, 0) else vm.padPhysLagAt(frame, g.id, s, 0)
            val ly = if (sim) phys.lag(s, 1) else vm.padPhysLagAt(frame, g.id, s, 1)
            val qx = x0 + lx * kx; val qy = y0 - ly * ky + hang
            drawLine(accent, Offset(px, py), Offset(qx, qy), 2f * PhysDemo.segWidth(sg.influence))
            drawCircle(accent, 4.5f, Offset(qx, qy))
            px = qx; py = qy
        }
    }
}

/** Упрощённый таймлайн: строка на контроллер группы (вход и выходы) с ключами его осей; касание и протяжка - кадр. */
@Composable
private fun KeyStrip(g: PhysGroup, pads: List<ParamPad>, frame: Int, dur: Int, enabled: Boolean, accent: Color, ink: Color, dim: Color, onFrame: (Int) -> Unit) {
    val ids = remember(g.input, g.outs) { (listOf(g.input) + g.outs.map { it.pad }).distinct() }
    // 0.8.27: не больше 3 строк (низкий экран): остальные выходы видны в разделе «Выход»
    // 0.8.29: строки и ключи - по тому же списку контроллеров (на Play кадр меняется, а списки и ключи не пересобираются)
    val rows = remember(ids, pads) { ids.mapNotNull { id -> pads.firstOrNull { it.id == id } }.take(3) }
    val keys = remember(rows) { rows.map { PadTimeline.frames(pads, it.id) } }
    val rowH = 18.dp
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(84.dp)) {
            for ((i, p) in rows.withIndex()) Text((if (i == 0 && p.id == g.input) "→ " else "← ") + p.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (i == 0) ink else dim, modifier = Modifier.height(rowH).padding(top = 2.dp))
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

/**
 * Строка групп: выбор, новая группа. 0.8.30: до [PhysGroupList.CHIPS_MAX] групп - чипы и кнопка списка рядом, больше -
 * кнопка с именем активной группы и счётчиком (открывает вертикальный список, [GroupListDialog]). Долгое нажатие на
 * группу - меню «Переименовать» / «Удалить» ([GroupMenu]).
 */
@Composable
private fun GroupBar(vm: MainViewModel, groups: List<PhysGroup>, g: PhysGroup?, pads: List<ParamPad>, onSelect: (Int) -> Unit) {
    var menuFor by remember { mutableIntStateOf(-1) }
    var renameFor by remember { mutableIntStateOf(-1) }
    var deleteFor by remember { mutableIntStateOf(-1) }
    var listOpen by remember { mutableStateOf(false) }
    val chips = PhysGroupList.showChips(groups.size)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (!chips) {
            // много групп: кнопка «активная группа ▾ 3 / 20» вместо длинной строки чипов
            val listDesc = L("Список групп физики")
            OutlinedButton({ listOpen = true }, shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).coachTarget("phys:groups").semantics { contentDescription = listDesc }) {
                Icon(Icons.AutoMirrored.Filled.ListIcon, null, Modifier.size(16.dp))
                Text(g?.name ?: "", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                Text(PhysGroupList.counter(groups, g?.id ?: -1), fontSize = 11.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
            }
        } else {
            if (PhysGroupList.showListButton(groups.size)) IconButton({ listOpen = true }, Modifier.size(36.dp).coachTarget("phys:groups")) {
                Icon(Icons.AutoMirrored.Filled.ListIcon, L("Список групп физики"), Modifier.size(20.dp))
            }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for (gr in groups) Box {
                    GroupChip(gr.name, gr.id == g?.id, gr.enabled, { onSelect(gr.id) }) { menuFor = gr.id }
                    GroupMenu(menuFor == gr.id, { menuFor = -1 }, { menuFor = -1; renameFor = gr.id }, { menuFor = -1; deleteFor = gr.id })
                }
            }
        }
        OutlinedButton({
            val inp = vm.padActiveNow()?.id ?: pads.firstOrNull()?.id ?: return@OutlinedButton
            val target = pads.firstOrNull { it.id != inp }?.id ?: -1
            val id = vm.padPhysAdd(inp, target)
            if (id >= 0) onSelect(id)
        }, enabled = pads.isNotEmpty() && groups.size < PhysMath.MAX_GROUPS, modifier = Modifier.padding(start = 4.dp).coachTarget("phys:add")) {
            Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Text("Группа", fontSize = 12.sp)
        }
    }
    if (listOpen) GroupListDialog(groups, g?.id ?: -1, pads, { listOpen = false }, { id -> listOpen = false; onSelect(id) },
        { id -> renameFor = id }, { id -> deleteFor = id })
    groups.firstOrNull { it.id == renameFor }?.let { gr ->
        GroupNameDialog(gr.name, { renameFor = -1 }) { name -> if (vm.padPhysRename(gr.id, name) || PhysEdit.cleanName(name) == gr.name) renameFor = -1 }
    }
    groups.firstOrNull { it.id == deleteFor }?.let { gr ->
        com.vibetoon.ui.motion.AlertDialog(
            onDismissRequest = { deleteFor = -1 },
            title = { Text("Удалить группу физики?") },
            text = {
                Column {
                    Text(gr.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Звенья, выходы и «Дыхание» группы будут удалены. Отменить можно через Undo.", fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton({
                val next = PhysEdit.neighborAfterRemove(groups, gr.id)
                deleteFor = -1
                vm.padPhysDelete(gr.id)
                if (gr.id == g?.id && next >= 0) onSelect(next)
            }) { Text("Удалить") } },
            dismissButton = { TextButton({ deleteFor = -1 }) { Text("Отмена") } }
        )
    }
}

/** 0.8.30: чип группы: касание - выбор, долгое нажатие - меню; выключенная группа - приглушённой подписью. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupChip(label: String, on: Boolean, enabled: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLong),
        color = if (on) cs.primaryContainer else Color.Transparent,
        border = BorderStroke(1.dp, if (on) cs.primary else cs.outlineVariant)
    ) { Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp).padding(horizontal = 10.dp, vertical = 5.dp),
        color = (if (on) cs.onPrimaryContainer else cs.onSurfaceVariant).copy(alpha = if (enabled) 1f else 0.5f)) }
}

/** 0.8.30: меню группы (долгое нажатие): «Переименовать», «Удалить». */
@Composable
private fun GroupMenu(open: Boolean, onDismiss: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    DropdownMenu(open, onDismiss) {
        DropdownMenuItem(text = { Text("Переименовать", fontSize = 13.sp) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = onRename)
        DropdownMenuItem(text = { Text("Удалить", fontSize = 13.sp) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = onDelete)
    }
}

/** 0.8.30: имя группы физики (пустое не принимается, не длиннее [PhysMath.MAX_NAME]). */
@Composable
private fun GroupNameDialog(initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Имя группы физики") },
        text = { androidx.compose.material3.OutlinedTextField(text, { text = it.take(PhysMath.MAX_NAME) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ onOk(text) }, enabled = PhysEdit.cleanName(text) != null) { Text("Готово") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } }
    )
}

/**
 * 0.8.30: список групп с вертикальной прокруткой: активная подсвечена, список открывается прокрученным к ней; касание -
 * выбрать и закрыть, долгое нажатие или «⋮» - меню группы. Строки одной высоты ([PhysGroupList.ROW_DP]) - без
 * перекомпоновки соседних при прокрутке.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GroupListDialog(groups: List<PhysGroup>, activeId: Int, pads: List<ParamPad>, onDismiss: () -> Unit, onPick: (Int) -> Unit,
                            onRename: (Int) -> Unit, onDelete: (Int) -> Unit) {
    val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat()
    val listH = PhysGroupList.listHeightDp(groups.size, screenH)
    val active = groups.indexOfFirst { it.id == activeId }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(
        PhysGroupList.firstVisible(active, groups.size, PhysGroupList.visibleRows(listH)))
    var menuFor by remember { mutableIntStateOf(-1) }
    val cs = MaterialTheme.colorScheme
    com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Группы физики") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(listH.dp), state = state) {
                items(groups.size, key = { groups[it].id }) { i ->
                    val gr = groups[i]
                    val on = gr.id == activeId
                    val d = PhysGroupList.details(gr)
                    val inp = pads.firstOrNull { it.id == gr.input }?.name
                    Box {
                        Row(Modifier.fillMaxWidth().height(PhysGroupList.ROW_DP.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (on) cs.primaryContainer else Color.Transparent)
                            .combinedClickable(onClick = { onPick(gr.id) }, onLongClick = { menuFor = gr.id })
                            .padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(gr.name, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (on) cs.onPrimaryContainer else cs.onSurface)
                                Text((inp ?: L("(нет)")) + (if (d.breathing) " + " + L("Дыхание") else "") + "  →  " + L("Звеньев") + ": ${d.segs} · " +
                                    L("Выходов") + ": ${d.outs}" + (if (d.enabled) "" else " · " + L("выкл.")),
                                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
                            }
                            IconButton({ menuFor = gr.id }, Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, L("Меню группы")) }
                        }
                        GroupMenu(menuFor == gr.id, { menuFor = -1 }, { menuFor = -1; onRename(gr.id) }, { menuFor = -1; onDelete(gr.id) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Готово") } }
    )
}

/**
 * 0.8.27: таблица раздела - скруглённая рамка, заголовок раздела на подложке, подпись для новичков, строка заголовков
 * столбцов и строки через разделители (как таблицы настроек физики Live2D, в скруглённом стиле приложения).
 */
@Composable
private fun PhysTable(title: String, hint: String? = null, columns: List<Pair<String, Float>>? = null, action: (@Composable () -> Unit)? = null,
                      content: @Composable ColumnScope.() -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    androidx.compose.material3.Surface(shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, line),
        color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(start = 12.dp, end = 4.dp).heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                action?.invoke()
            }
            HorizontalDivider(color = line)
            if (hint != null) {
                Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                HorizontalDivider(color = line)
            }
            if (columns != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    for ((c, wgt) in columns) Text(c, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(wgt))
                }
                HorizontalDivider(color = line)
            }
            content()
        }
    }
}

/** Строка таблицы (отступы как у заголовков столбцов); [divider] - разделитель под строкой. */
@Composable
private fun TRow(divider: Boolean = true, highlight: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    var m = Modifier.fillMaxWidth()
    if (highlight) m = m.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Row(m.padding(horizontal = 12.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    if (divider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
}

/** Ползунок с подписью и значением (быстрые изменения одного поля сливаются в одну запись Undo - см. padPhysEdit). */
@Composable
private fun androidx.compose.foundation.layout.RowScope.PhysSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String = "%.2f".format(value), onChange: (Float) -> Unit) {
    Text(label, fontSize = 12.sp, modifier = Modifier.width(92.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Slider(value.coerceIn(range.start, range.endInclusive), onChange, Modifier.weight(1f).height(32.dp), valueRange = range)
    Text(text, fontSize = 11.sp, modifier = Modifier.width(52.dp), textAlign = TextAlign.End, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * 0.8.29: строка под ползунками звена: частота качания («Жёсткость»), за сколько стихает («Затухание»), запаздывание
 * («Отклик») и размах («Влияние») - числа меняются вместе с ползунком, до пробного качания.
 */
@Composable
private fun SegInfo(s: PhysSeg) {
    val delay = PhysMath.delaySec(s)
    val text = L("Качание") + " ≈ " + "%.1f".format(PhysMath.freqHz(s)) + " " + L("Гц") + " · " + L("стихает за") + " ≈ " +
        "%.1f".format(PhysMath.settleSec(s)) + " " + L("с") + " · " +
        (if (delay < 0.005f) L("без запаздывания") else L("запаздывание") + " " + "%.2f".format(delay) + " " + L("с")) + " · " +
        L("размах") + " ×" + "%.2f".format(s.influence)
    Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 4.dp))
}

/** Выбор контроллера из списка. */
@Composable
private fun PadPick(pads: List<ParamPad>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, shape = RoundedCornerShape(10.dp)) { Text(pads.firstOrNull { it.id == selected }?.name ?: "(нет)", fontSize = 12.sp, maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            for (p in pads) DropdownMenuItem(text = { Text(p.name, fontSize = 13.sp) }, onClick = { open = false; onPick(p.id) })
        }
    }
}

/** Вкладка-кнопка раздела («Вход» / «Маятник» / «Выход» / «Дыхание»), как вкладки Input / Output settings в Live2D. */
@Composable
private fun PhysTab(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        shape = RoundedCornerShape(10.dp), modifier = modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    ) { Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 2.dp), textAlign = TextAlign.Center) }
}

/** «Влияние» (ползунок, %) и «Отражение» (флажок) в строке таблицы - как столбцы Effect / Reflect в Live2D. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.EffectRow(effect: Float, max: Float, reflect: Boolean, onEffect: (Float) -> Unit, onReflect: (Boolean) -> Unit) {
    Slider(effect.coerceIn(0f, max), onEffect, Modifier.weight(1f).height(32.dp), valueRange = 0f..max)
    Text("${Math.round(effect * 100)}%", fontSize = 11.sp, modifier = Modifier.width(44.dp), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
    androidx.compose.material3.Checkbox(reflect, onReflect)
}

/** Выбор из нескольких вариантов в строке таблицы, выбранный - подсвеченным чипом. */
@Composable
private fun ChoiceRow(label: String, items: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Text(label, fontSize = 12.sp, modifier = Modifier.width(92.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        for ((k, it) in items.withIndex()) ModeChip(it, k == selected) { onPick(k) }
    }
}

/** «Тип» оси: ↔ влево-вправо / ↕ вверх-вниз (касание - переключить). */
@Composable
private fun TypeToggle(type: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    Box(modifier) { ModeChip(if (type == 1) "↕" else "↔", true) { onPick(1 - type) } }
}

/**
 * 0.8.26: настройки группы как Live2D Physics Settings. 0.8.27: четыре раздела-таблицы: «Вход» (контроллер, его оси -
 * тип, влияние, отражение), «Маятник» (звенья: таблица № / жёсткость / затухание / влияние / отклик и ползунки
 * выбранного звена), «Выход» (какую ось какого контроллера двигает звено), «Дыхание» (сам по себе цикл со скоростью).
 * Сверху - связка «вход → звенья → выходы» и подсказка, если физике что-то мешает.
 */
@Composable
private fun GroupSettings(vm: MainViewModel, g: PhysGroup, pads: List<ParamPad>, loopSec: Float) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    fun edit(key: String, merge: Boolean, f: (PhysGroup) -> PhysGroup) = vm.padPhysEdit(g.id, key, merge, f)
    var tab by remember { mutableIntStateOf(PhysIo.TAB_FIRST) }   // 0.8.28: «Маятник» - первым
    // 0.8.38: урок «Физика 2D-контроллера» сам открывает раздел шага, чтобы подсвеченная вкладка и её поля были на экране
    val coachTargets = com.vibetoon.ui.shell.Coach.session?.steps?.getOrNull(com.vibetoon.ui.shell.Coach.index)?.targets
    androidx.compose.runtime.LaunchedEffect(coachTargets) { com.vibetoon.domain.tutorial.CoachWindows.physTabFor(coachTargets)?.let { tab = it } }
    var segSel by remember(g.id) { mutableIntStateOf(0) }
    val inp = pads.firstOrNull { it.id == g.input }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(g.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("Вкл.", fontSize = 12.sp)
        Switch(g.enabled, { on -> edit("on", false) { it.copy(enabled = on) } }, Modifier.padding(horizontal = 4.dp))
        IconButton({ vm.padPhysDelete(g.id) }) { Icon(Icons.Default.Delete, L("Удалить группу физики")) }
    }
    // связка: Вход (оси, дыхание) → N звеньев → выходы (контроллер: ось)
    val inAxes = buildList {
        if (inp != null && PhysIo.inEffect(g, 0) > 0f) add(inp.x.name)
        if (inp != null && PhysIo.inputAxes(inp) == 2 && PhysIo.inEffect(g, 1) > 0f) add(inp.y.name)
    }
    val outText = g.outs.mapNotNull { o -> pads.firstOrNull { it.id == o.pad }?.let { p -> p.name + ": " + (if (o.axis == 1) p.y.name else p.x.name) } }
    Text((inp?.name ?: L("(нет)")) + (if (inAxes.isEmpty()) "" else " (" + inAxes.joinToString(", ") + ")") + (if (g.breathing) " + " + L("Дыхание") else "") +
        "  →  " + L("Звеньев") + ": ${g.segs.size}  →  " + (if (outText.isEmpty()) L("(нет)") else outText.joinToString(", ")),
        fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
    when (PhysIo.issue(g, pads)) {
        PhysIo.NO_INPUT -> Text("Выберите контроллер входа на вкладке «Вход»", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.NO_OUTPUT -> Text("Добавьте выход на вкладке «Выход»: без выхода физика ничего не двигает", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.NO_EFFECT -> Text("У входа нулевое влияние по всем осям: цепочка не раскачивается", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        PhysIo.DEAD_OUT -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Выход стоит: эту сторону цепочки ничто не качает", fontSize = 11.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton({ edit("fix", false) { PhysIo.fixDead(it, pads) } }) { Text("Исправить", fontSize = 12.sp) }
        }
        PhysIo.SAME_AXIS -> Text("Выход пишет в контроллер входа: лучше выбрать другой контроллер (например волосы)", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        else -> {}
    }
    // 0.8.28: порядок PhysIo.TAB_ORDER - «Маятник», затем «Вход» и «Выход» рядом, «Дыхание»; у «Выход» без счётчика
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PhysTab(L("Маятник"), tab == PhysIo.TAB_SEG, Modifier.weight(1f).coachTarget("phys:seg")) { tab = PhysIo.TAB_SEG }
        PhysTab(L("Вход"), tab == PhysIo.TAB_IN, Modifier.weight(1f).coachTarget("phys:in")) { tab = PhysIo.TAB_IN }
        PhysTab(L("Выход"), tab == PhysIo.TAB_OUT, Modifier.weight(1f).coachTarget("phys:out")) { tab = PhysIo.TAB_OUT }
        PhysTab(L("Дыхание"), tab == PhysIo.TAB_BREATH, Modifier.weight(1f).coachTarget("phys:breath")) { tab = PhysIo.TAB_BREATH }
    }
    when (tab) {
        PhysIo.TAB_IN -> PhysTable("Вход", "Что раскачивает цепочку: контроллер и его оси",
            listOf(L("Ось") to 1f, L("Тип") to 0.6f, L("Влияние") to 1.6f, L("Отражение") to 0.9f)) {
            TRow {
                Text("Контроллер", fontSize = 12.sp, modifier = Modifier.width(92.dp))
                PadPick(pads, g.input) { id -> edit("in", false) { PhysIo.fixDead(it.copy(input = id), pads) } }
            }
            if (inp != null) {
                TRow {
                    Text(inp.x.name, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TypeToggle(PhysIo.inType(g, 0), Modifier.weight(0.6f)) { t -> edit("ixd", false) { PhysIo.withInType(it, 0, t) } }
                    Row(Modifier.weight(2.5f), verticalAlignment = Alignment.CenterVertically) {
                        EffectRow(PhysIo.inEffect(g, 0), PhysMath.MAX_IN, PhysIo.inReflect(g, 0),
                            { v -> edit("ix", true) { PhysIo.withIn(it, 0, v, PhysIo.inReflect(it, 0)) } }, { r -> edit("ixr", false) { PhysIo.withIn(it, 0, PhysIo.inEffect(it, 0), r) } })
                    }
                }
                if (PhysIo.inputAxes(inp) == 2) TRow {
                    Text(inp.y.name, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TypeToggle(PhysIo.inType(g, 1), Modifier.weight(0.6f)) { t -> edit("iyd", false) { PhysIo.withInType(it, 1, t) } }
                    Row(Modifier.weight(2.5f), verticalAlignment = Alignment.CenterVertically) {
                        EffectRow(PhysIo.inEffect(g, 1), PhysMath.MAX_IN, PhysIo.inReflect(g, 1),
                            { v -> edit("iy", true) { PhysIo.withIn(it, 1, v, PhysIo.inReflect(it, 1)) } }, { r -> edit("iyr", false) { PhysIo.withIn(it, 1, PhysIo.inEffect(it, 1), r) } })
                    }
                } else TRow { Text("У контроллера одна ось", fontSize = 11.sp, color = dim) }
            }
            // «Дыхание» - тоже вход (как в Live2D); настраивается в своём разделе
            TRow(divider = false, onClick = { tab = PhysIo.TAB_BREATH }) {
                Text("Дыхание", fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(if (g.breathing) "${Math.round(PhysIo.breathEffect(g) * 100)}% · " + "%.0f".format(g.breathRate) + " " + L("цикл/мин") else L("выкл."),
                    fontSize = 11.sp, color = dim)
            }
        }
        PhysIo.TAB_SEG -> {
            PhysTable("Маятник", "Звенья цепочки: каждое следующее отстаёт от предыдущего",
                listOf("№" to 0.5f, L("Жёсткость") to 1f, L("Затухание") to 1f, L("Влияние") to 1f, L("Отклик") to 1f),
                action = { TextButton({ edit("seg+", false) { PhysEdit.addSeg(it) }; segSel = (g.segs.size).coerceAtMost(PhysMath.MAX_SEGS - 1) },
                    enabled = g.segs.size < PhysMath.MAX_SEGS) { Text("+ звено", fontSize = 12.sp) } }) {
                val si = segSel.coerceIn(0, g.segs.size - 1)
                for ((k, sg) in g.segs.withIndex()) TRow(divider = k < g.segs.size - 1, highlight = k == si, onClick = { segSel = k }) {
                    Text("${k + 1}", fontSize = 12.sp, modifier = Modifier.weight(0.5f))
                    for (x in floatArrayOf(sg.stiffness, sg.damping, sg.influence, sg.response))
                        Text("%.2f".format(x), fontSize = 12.sp, modifier = Modifier.weight(1f))
                }
            }
            val si = segSel.coerceIn(0, g.segs.size - 1)
            val s = g.segs[si]
            fun setSeg(k: String, f: (PhysSeg) -> PhysSeg) = edit("s$si$k", true) { gg -> PhysEdit.setSeg(gg, si, f(gg.segs[si.coerceIn(0, gg.segs.size - 1)])) }
            val removeSeg: (@Composable () -> Unit)? = if (g.segs.size > 1) {
                { TextButton({ edit("seg-", false) { PhysEdit.removeSeg(it, si) }; segSel = 0 }) { Text("Убрать", fontSize = 12.sp) } }
            } else null
            PhysTable(L("Звено") + " ${si + 1}", action = removeSeg) {
                TRow { PhysSlider(L("Жёсткость"), s.stiffness, 0f..1f) { v -> setSeg("k") { it.copy(stiffness = v) } } }
                TRow { PhysSlider(L("Затухание"), s.damping, 0f..1f) { v -> setSeg("d") { it.copy(damping = v) } } }
                TRow { PhysSlider(L("Влияние"), s.influence, 0f..PhysMath.MAX_INFLUENCE) { v -> setSeg("g") { it.copy(influence = v) } } }
                TRow { PhysSlider(L("Отклик"), s.response, 0f..1f) { v -> setSeg("r") { it.copy(response = v) } } }
                // 0.8.29: что значат ползунки - в понятных числах, сразу при движении ползунка
                TRow { SegInfo(s) }
                TRow(divider = false) { ChoiceRow(L("Набор"), listOf(L("Мягко"), L("Упруго"), L("Тяжело")), -1) { k -> edit("pre", false) { PhysEdit.preset(it, k) }; segSel = 0 } }
            }
        }
        PhysIo.TAB_OUT -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Что двигает цепочка: ось контроллера (например волосы)", fontSize = 11.sp, color = dim, modifier = Modifier.weight(1f))
                TextButton({
                    val t = pads.firstOrNull { it.id != g.input } ?: pads.first()
                    edit("out+", false) { PhysEdit.addOut(it, PhysOut(t.id, 0, if (PhysIo.driven(it, inp, 0)) 0 else 1)) }
                }, enabled = g.outs.size < PhysMath.MAX_OUTS && pads.isNotEmpty()) { Text("+ выход", fontSize = 12.sp) }
            }
            if (g.outs.isEmpty()) Text("Выходов нет", fontSize = 12.sp, color = dim)
            for ((i, o) in g.outs.withIndex()) {
                val tp = pads.firstOrNull { it.id == o.pad }
                fun set(merge: Boolean, k: String, f: (PhysOut) -> PhysOut) = edit("o$i$k", merge) { gg -> gg.outs.getOrNull(i)?.let { PhysEdit.setOut(gg, i, PhysIo.fixOut(f(it), pads)) } ?: gg }
                PhysTable(PhysIo.outTitle(L("Выход"), i, g.outs.size, tp?.name),
                    action = { IconButton({ edit("out-", false) { PhysEdit.removeOut(it, i) } }) { Icon(Icons.Default.Delete, L("Удалить выход")) } }) {
                    TRow {
                        Text("Контроллер", fontSize = 12.sp, modifier = Modifier.width(92.dp))
                        PadPick(pads, o.pad) { id -> set(false, "p") { it.copy(pad = id) } }
                    }
                    TRow { ChoiceRow(L("Ось"), listOfNotNull(tp?.x?.name ?: "X", tp?.y?.takeIf { it.divisions > 0 }?.name), o.axis) { a -> set(false, "a") { it.copy(axis = a) } } }
                    TRow { ChoiceRow(L("Тип"), listOf(L("влево-вправо"), L("вверх-вниз")), o.comp) { c -> set(false, "c") { it.copy(comp = c) } } }
                    if (PhysIo.deadOut(g, o, pads)) TRow { Text("Эту сторону цепочки ничто не качает: смените «Тип»", fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                    if (g.segs.size > 1) TRow { ChoiceRow(L("Звено"), g.segs.indices.map { "${it + 1}" }, PhysMath.segOf(o, g.segs.size)) { k ->
                        set(false, "s") { it.copy(seg = if (k == g.segs.size - 1) -1 else k) }
                    } }
                    TRow(divider = false) {
                        Text("Влияние", fontSize = 12.sp, modifier = Modifier.width(92.dp))
                        EffectRow(PhysIo.outEffect(o), PhysMath.MAX_SCALE, PhysIo.outReflect(o),
                            { v -> set(true, "m") { PhysIo.withOut(it, v, PhysIo.outReflect(it)) } }, { r -> set(false, "mr") { PhysIo.withOut(it, PhysIo.outEffect(it), r) } })
                    }
                }
            }
            Text("Отражение - выход в обратную сторону", fontSize = 11.sp, color = dim)
        }
        else -> PhysTable("Дыхание", "Плавный цикл вдох-выдох сам по себе, без ключей",
            action = { Switch(g.breathing, { on -> edit("b", false) { PhysIo.fixDead(PhysIo.withBreath(it, if (on) PhysIo.BREATH_ON else 0f, false), pads) } },
                Modifier.padding(end = 6.dp)) }) {
            TRow {
                Text("Влияние", fontSize = 12.sp, modifier = Modifier.width(92.dp))
                EffectRow(PhysIo.breathEffect(g), PhysMath.MAX_IN, PhysIo.breathReflect(g),
                    { v -> edit("bm", true) { PhysIo.withBreath(it, v, PhysIo.breathReflect(it)) } }, { r -> edit("bmr", false) { PhysIo.withBreath(it, PhysIo.breathEffect(it), r) } })
            }
            TRow { ChoiceRow(L("Тип"), listOf(L("влево-вправо"), L("вверх-вниз")), g.breathDir) { t -> edit("bd", false) { PhysIo.fixDead(PhysIo.withBreathType(it, t), pads) } } }
            TRow {
                // 0.8.30: период - тот, что на таймлайне (с «Без шва» - подогнан к длине анимации)
                PhysSlider(L("Скорость"), g.breathRate, PhysMath.BREATH_MIN..PhysMath.BREATH_MAX, "%.1f".format(PhysMath.breathPeriodFor(g, loopSec)) + " " + L("с")) { v ->
                    edit("br", true) { PhysIo.withBreathRate(it, v) }
                }
            }
            TRow {
                ChoiceRow(L("Темп"), listOf(L("Медленно"), L("Обычно"), L("Быстро")), PhysIo.breathPace(g.breathRate)) { k ->
                    edit("brp", false) { PhysIo.withBreathRate(it, PhysIo.BREATH_PACES[k]) }
                }
            }
            // 0.8.30: целое число циклов за длину анимации и разгон цепочки до кадра 0 - повтор Play без скачка
            TRow(divider = false) {
                Column(Modifier.weight(1f)) {
                    Text("Без шва на стыке цикла", fontSize = 12.sp)
                    Text(if (g.breathLoop && loopSec > 0f) L("Циклов за анимацию") + ": ${PhysMath.breathCycles(g, loopSec)}" else L("Скорость - как задана"),
                        fontSize = 11.sp, color = dim)
                }
                Switch(g.breathLoop, { on -> edit("bl", false) { it.copy(breathLoop = on) } }, Modifier.padding(start = 6.dp))
            }
        }
    }
}
