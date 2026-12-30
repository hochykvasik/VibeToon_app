package com.vibetoon.ui.inspector

import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import com.vibetoon.ui.shell.StudioMenuItem
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vibetoon.ui.motion.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.vibetoon.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.vibetoon.domain.paint.ColorPalette
import com.vibetoon.domain.paint.ColorModels
import com.vibetoon.domain.paint.ColorMemory
import com.vibetoon.domain.paint.PaletteExchange
import com.vibetoon.domain.paint.UserPalette
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.vibetoon.domain.paint.ColorPickerLayout
import com.vibetoon.domain.paint.ColorWheelGeom
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.min

/**
 * Выбор цвета: круг HSV (угол - оттенок, радиус - насыщенность; яркость затемняет весь круг), палитра с «⋮»,
 * образцы, пипетка, превью [старый | новый], HEX, вкладки HSV / RGB / HSB и три ползунка с полями чисел.
 * 0.3.1: раскладка зависит от ширины окна ([ColorPickerLayout]) - в портрете телефона ничего не обрезается.
 * Каждое изменение сразу уходит в [onColor] (цвет виден на холсте).
 */
@Composable
fun ColorPickerDialog(
    initial: Long,
    onColor: (Long) -> Unit,
    onEyedropper: () -> Unit,
    onDismiss: () -> Unit,
    /** 0.8.22: содержимое без диалога - для плавающего окна цвета ([com.vibetoon.ui.ColorWindowOverlay]). */
    asWindow: Boolean = false,
    /** 0.8.22: кнопка «В окно» - открепить круг цвета в плавающее окно (null - кнопки нет). */
    onDetach: (() -> Unit)? = null,
    /** 0.8.32: непрозрачность цвета 0..1 (кисть) и её запись; null - строки «Непрозрачность» нет. */
    opacity: Float? = null,
    onOpacity: ((Float) -> Unit)? = null
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = ctx.getSharedPreferences("vt_colors", android.content.Context.MODE_PRIVATE)
    // Спринт 62: окно помнит оттенок, насыщенность и яркость до обнуления (ColorMemory) - открытое на чёрном,
    // оно ставит маркер круга туда, где он был, а яркость 0 → 100 % возвращает прежний цвет, а не серый
    val hsv = remember { ColorMemory.open(initial, ColorMemory.decode(prefs.getString(ColorMemory.PREF_KEY, null))) }
    var hue by remember { mutableFloatStateOf(hsv.h) }
    var sat by remember { mutableFloatStateOf(hsv.s) }
    var value by remember { mutableFloatStateOf(hsv.v) }
    var lit by remember { mutableFloatStateOf(hsv.lit) }
    var hex by remember { mutableStateOf(hexOf(initial)) }
    // Спринт 37: режим «Круг / RGB / HSB» запоминается между открытиями окна
    var mode by remember { mutableStateOf(prefs.getInt("mode", ColorModels.MODE_WHEEL).takeIf { it in ColorModels.MODES } ?: ColorModels.MODE_WHEEL) }
    var palette by remember { mutableStateOf(ColorPalette.decode(prefs.getString("recent", null))) }
    fun saveColor(c: Long) {
        palette = ColorPalette.add(palette, c)
        prefs.edit().putString("recent", ColorPalette.encode(palette)).apply()
    }
    // Спринт 39: свои палитры (в «vt_app» - попадают в резервную копию настроек), импорт/экспорт файлом
    val appPrefs = ctx.getSharedPreferences("vt_app", android.content.Context.MODE_PRIVATE)
    var palettes by remember { mutableStateOf(PaletteExchange.load(appPrefs.getString(PaletteExchange.PREF_KEY, null))) }
    var palIndex by remember { mutableStateOf(-1) }   // -1 - последние цвета
    var palMenu by remember { mutableStateOf(false) }
    var palMore by remember { mutableStateOf(false) }
    val appSt = com.vibetoon.ui.theme.LocalAppSettings.current
    fun notify(ru: String) {
        android.widget.Toast.makeText(ctx, com.vibetoon.ui.i18n.translate(ctx, appSt?.effectiveLang, ru), android.widget.Toast.LENGTH_LONG).show()
    }
    fun storePalettes(list: List<UserPalette>) {
        palettes = list
        appPrefs.edit().putString(PaletteExchange.PREF_KEY, PaletteExchange.encode(list)).apply()
    }
    val palOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val list = palettes.ifEmpty { listOf(UserPalette(com.vibetoon.ui.i18n.translate(ctx, appSt?.effectiveLang, "Последние цвета"), palette)) }
            val ok = list.any { it.colors.isNotEmpty() } && runCatching { ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(PaletteExchange.encode(list).toByteArray()) } != null }.getOrDefault(false)
            notify(if (ok) "Палитры экспортированы: ${list.size}" else "Не удалось сохранить файл палитры")
        }
    }
    val palIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { com.vibetoon.domain.paint.BrushExchange.readLimited(it) ?: "\u0000too-big" } }.getOrNull()
            when {
                text == null -> notify("Не удалось открыть файл")
                text == "\u0000too-big" -> notify(com.vibetoon.domain.paint.ExchangeError.TOO_BIG.ru)
                else -> {
                    val r = PaletteExchange.decode(text, com.vibetoon.ui.i18n.translate(ctx, appSt?.effectiveLang, "Палитра"))
                    if (r.ok) {
                        val before = palettes.size
                        val merged = PaletteExchange.merge(palettes, r.items)
                        storePalettes(merged)
                        if (merged.size > before) palIndex = before   // сразу показываем первую импортированную палитру
                        val added = merged.size - before
                        notify(if (added < r.items.size) "Импортировано палитр: $added, не поместилось: ${r.items.size - added} (не больше 50)" else PaletteExchange.report(r))
                    } else notify(PaletteExchange.report(r))
                }
            }
        }
    }
    val shownColors = palettes.getOrNull(palIndex)?.colors ?: palette

    fun current(): Long = ColorModels.argb(hue.coerceIn(0f, 360f), sat.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
    fun memo(): ColorMemory.Memo = ColorMemory.Memo(current(), hue, sat, value, lit)
    fun applyMemo(m: ColorMemory.Memo) { hue = m.h; sat = m.s; value = m.v; lit = m.lit }
    /** Готовый цвет (палитра, HEX, RGB): оттенок серого/чёрного не сбрасывается в 0. */
    fun setArgb(c: Long) = applyMemo(ColorMemory.withArgb(memo(), c))
    /** Яркость (круг: ползунок, HSB: B): оттенок и насыщенность стоят, яркость до обнуления запоминается. */
    fun setValue(v: Float) = applyMemo(ColorMemory.withValue(memo(), v))
    // запись уходит в настройки при любом закрытии окна (Готово, мимо окна, пипетка)
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { prefs.edit().putString(ColorMemory.PREF_KEY, ColorMemory.encode(memo())).apply() }
    }
    fun push() {
        val c = current()
        hex = hexOf(c)
        onColor(c)
    }
    fun close() { saveColor(current()); onDismiss() }
    // 0.8.22: окно открыто долго - цвет, взятый пипеткой или из панели, приходит снаружи; окно встаёт на него
    // (оттенок чёрного/серого сохраняется, как у палитры). Свой же цвет (только что выбранный) ничего не сбрасывает.
    if (asWindow) androidx.compose.runtime.LaunchedEffect(initial) {
        if ((initial and 0xFFFFFFL) != (current() and 0xFFFFFFL)) { setArgb(initial); hex = hexOf(current()) }
    }

    // 0.8.32: окно в духе ibisPaint - кольцо оттенка, внутри ромб насыщенности/яркости (ColorWheelGeom). Касание кольца
    // меняет только оттенок, касание ромба - насыщенность и яркость; протяжка продолжает то, с чего началась.
    @Composable
    fun Wheel(sizeDp: Float) {
        var zone by remember { mutableStateOf(ColorWheelGeom.Zone.NONE) }
        fun pick(o: Offset, w: Float, h: Float, z: ColorWheelGeom.Zone) {
            val side = min(w, h)
            val dx = o.x - w / 2f; val dy = o.y - h / 2f
            when (z) {
                ColorWheelGeom.Zone.RING -> { applyMemo(ColorMemory.pickWheel(memo(), ColorWheelGeom.hueAt(dx, dy), sat)); push() }   // чёрный: яркость до обнуления (спринт 62)
                ColorWheelGeom.Zone.SQUARE -> { val (sv, vv) = ColorWheelGeom.svAt(dx, dy, side); applyMemo(ColorMemory.withValue(ColorMemory.withSat(memo(), sv), vv)); push() }
                ColorWheelGeom.Zone.NONE -> Unit
            }
        }
        Canvas(
            Modifier
                .size(sizeDp.dp)
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        pick(o, w, h, ColorWheelGeom.zone(o.x - w / 2f, o.y - h / 2f, min(w, h)))
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(onDragStart = { o ->
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        zone = ColorWheelGeom.zone(o.x - w / 2f, o.y - h / 2f, min(w, h))
                        pick(o, w, h, zone)
                    }, onDragEnd = { zone = ColorWheelGeom.Zone.NONE }) { change, _ ->
                        if (zone != ColorWheelGeom.Zone.NONE) { change.consume(); pick(change.position, size.width.toFloat(), size.height.toFloat(), zone) }
                    }
                }
        ) {
            val c = center
            val side = size.minDimension
            val ro = ColorWheelGeom.outerR(side); val ri = ColorWheelGeom.innerR(side)
            val hues = (0..6).map { Color.hsv((it * 60f) % 360f, 1f, 1f) }
            drawCircle(Brush.sweepGradient(hues, c), (ro + ri) / 2f, c, style = Stroke(ro - ri))
            val sq = ColorWheelGeom.side(side)
            val tl = Offset(c.x - sq / 2f, c.y - sq / 2f)
            val box = androidx.compose.ui.geometry.Size(sq, sq)
            rotate(45f, c) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue.coerceIn(0f, 359.99f), 1f, 1f)), tl.x, tl.x + sq), tl, box)
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), tl.y, tl.y + sq), tl, box)
            }
            val (hx, hy) = ColorWheelGeom.ringPoint(hue, side)
            val mr = (ro - ri) * 0.42f
            drawCircle(Color.White, mr, Offset(c.x + hx, c.y + hy), style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black, mr + 1.5.dp.toPx(), Offset(c.x + hx, c.y + hy), style = Stroke(1.dp.toPx()))
            val (sx, sy) = ColorWheelGeom.svPoint(sat, value, side)
            val p = Offset(c.x + sx, c.y + sy)
            drawCircle(Color.White, 8.dp.toPx(), p, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black, 8.dp.toPx() + 1.5.dp.toPx(), p, style = Stroke(1.dp.toPx()))
        }
    }

    /** Вкладки «Палитра / RGB / HSB» внизу окна: равные доли ширины, без прокрутки; выбор запоминается (спринт 37). */
    @Composable
    fun ModeTabs() {
        val shape = RoundedCornerShape(10.dp)
        Row(Modifier.fillMaxWidth().clip(shape).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape)) {
            for (m in ColorWheelGeom.TABS) {
                val on = mode == m
                Box(
                    Modifier.weight(1f).height(36.dp)
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab, onClick = { mode = m; prefs.edit().putInt("mode", m).apply() }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(ColorWheelGeom.tabLabel(m), fontSize = 13.sp, maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Bold else null,
                        color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    /** Ползунки вкладки RGB или HSB (с кнопками −/+ и полями чисел); на вкладке «Палитра» - палитра и образцы. */
    @Composable
    fun Sliders(fieldDp: Float) {
        val ch = ColorPickerLayout.channels(mode)
        when (mode) {
            ColorModels.MODE_RGB -> {
                val rgb = ColorModels.rgbOf(current())
                ChannelSlider("R", rgb.r, 255, ch[0].suffix, listOf(Color(0, rgb.g, rgb.b), Color(255, rgb.g, rgb.b)), fieldDp) { setArgb(ColorModels.argb(rgb.copy(r = it))); push() }
                ChannelSlider("G", rgb.g, 255, ch[1].suffix, listOf(Color(rgb.r, 0, rgb.b), Color(rgb.r, 255, rgb.b)), fieldDp) { setArgb(ColorModels.argb(rgb.copy(g = it))); push() }
                ChannelSlider("B", rgb.b, 255, ch[2].suffix, listOf(Color(rgb.r, rgb.g, 0), Color(rgb.r, rgb.g, 255)), fieldDp) { setArgb(ColorModels.argb(rgb.copy(b = it))); push() }
            }
            ColorModels.MODE_HSB -> {
                val (hi, si, bi) = ColorModels.hsbInts(ColorModels.Hsb(hue, sat, value))
                ChannelSlider("H", hi, 360, "°", (0..6).map { Color.hsv((it * 60f) % 360f, 1f, 1f) }, fieldDp) { hue = it.toFloat().coerceIn(0f, 360f); if (value < ColorMemory.DARK && sat > 0f) value = lit; push() }
                ChannelSlider("S", si, 100, "%", listOf(Color.hsv(hue % 360f, 0f, value), Color.hsv(hue % 360f, 1f, value)), fieldDp) { sat = it / 100f; push() }
                ChannelSlider("B", bi, 100, "%", listOf(Color.Black, Color.hsv(hue % 360f, sat, 1f)), fieldDp) { setValue(it / 100f); push() }
            }
            else -> Unit   // вкладка «Палитра» - см. TabContent
        }
    }

    /** 0.8.32: «Непрозрачность» в % - только там, где у цвета есть непрозрачность (кисть); иначе строки нет. */
    @Composable
    fun OpacityRow(fieldDp: Float) {
        val o = opacity ?: return
        val set = onOpacity ?: return
        val pct = ColorWheelGeom.opacityPercent(o)
        ChannelSlider("α", pct, 100, "%", listOf(Color(current().toInt()).copy(alpha = 0f), Color(current().toInt())), fieldDp) { set(ColorWheelGeom.opacityOf(it)) }
    }

    /** Превью [прежний | текущий] - справа сверху. */
    @Composable
    fun Preview() {
        Row(Modifier.clip(RoundedCornerShape(10.dp)).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(10.dp))) {
            Box(Modifier.size(width = 34.dp, height = 40.dp).background(Color(initial.toInt() or 0xFF000000.toInt()))
                .pointerInput(initial) { detectTapGestures { setArgb(initial); push() } })
            Box(Modifier.size(width = 34.dp, height = 40.dp).background(Color(current().toInt())))
        }
    }

    @Composable
    fun HexField(modifier: Modifier) {
        OutlinedTextField(
            value = hex,
            onValueChange = { v ->
                val clean = v.uppercase().filter { it.isDigit() || it in 'A'..'F' || it == '#' }.take(7)
                hex = clean
                // 6 знаков или короткая запись #RGB (спринт 37)
                val argb = if (clean.removePrefix("#").length == 6 || clean.removePrefix("#").length == 3) ColorModels.parseHex(clean) else null
                if (argb != null) {
                    setArgb(argb)
                    onColor(argb)
                }
            },
            singleLine = true,
            label = { Text("HEX") },
            modifier = modifier
        )
    }

    /** Пипетка: в компактной раскладке - кнопка-значок рядом с текущим цветом, в широкой - кнопка с подписью. */
    @Composable
    fun EyedropperIcon() {
        androidx.compose.material3.OutlinedIconButton(onClick = { onEyedropper(); if (!asWindow) onDismiss() }, modifier = Modifier.size(40.dp)) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Colorize, com.vibetoon.ui.i18n.L("Пипетка"))
        }
    }

    // спринт 39: выбор палитры (последние цвета или своя) и меню «Импорт / Экспорт»
    @Composable
    fun PaletteRow() {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { palMenu = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(40.dp).fillMaxWidth()) {
                    com.vibetoon.ui.DropText(palettes.getOrNull(palIndex)?.name ?: "Последние цвета", 12.sp)
                }
                com.vibetoon.ui.motion.DropdownMenu(expanded = palMenu, onDismissRequest = { palMenu = false }) {
                    StudioMenuItem("Последние цвета", selected = palIndex < 0, onClick = { palMenu = false; palIndex = -1 })
                    for ((i, pal) in palettes.withIndex())
                        StudioMenuItem("${pal.name} (${pal.colors.size})", selected = palIndex == i, onClick = { palMenu = false; palIndex = i })
                }
            }
            Box {
                androidx.compose.material3.IconButton(onClick = { palMore = true }, modifier = Modifier.size(40.dp)) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.MoreVert, com.vibetoon.ui.i18n.L("Палитры"))
                }
                com.vibetoon.ui.motion.DropdownMenu(expanded = palMore, onDismissRequest = { palMore = false }) {
                    StudioMenuItem("Новая палитра из последних цветов", icon = androidx.compose.material.icons.Icons.Default.Add, enabled = palette.isNotEmpty() && palettes.size < PaletteExchange.MAX_PALETTES, onClick = {
                        palMore = false
                        val name = com.vibetoon.ui.i18n.translate(ctx, appSt?.effectiveLang, "Палитра") + " ${palettes.size + 1}"
                        storePalettes(PaletteExchange.merge(palettes, listOf(UserPalette(name, palette))))
                        palIndex = palettes.size - 1
                        notify("Палитра сохранена")
                    })
                    androidx.compose.material3.HorizontalDivider()
                    StudioMenuItem("Импорт палитры…", icon = androidx.compose.material.icons.Icons.Default.FileDownload, onClick = { palMore = false; palIn.launch(arrayOf("*/*")) })
                    StudioMenuItem("Экспорт палитр…", icon = androidx.compose.material.icons.Icons.Default.FileUpload, onClick = { palMore = false; palOut.launch("vibetoon-palettes.json") })
                    if (palIndex >= 0) {
                        androidx.compose.material3.HorizontalDivider()
                        StudioMenuItem("Удалить палитру", icon = androidx.compose.material.icons.Icons.Default.Delete, destructive = true, onClick = {
                        palMore = false
                        storePalettes(palettes.filterIndexed { i, _ -> i != palIndex })
                        palIndex = -1
                        notify("Палитра удалена")
                        })
                    }
                }
            }
        }
    }

    @Composable
    fun Swatches() {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                val pal = palettes.getOrNull(palIndex)
                if (pal == null) saveColor(current())
                else if (pal.colors.size >= PaletteExchange.MAX_COLORS) notify("В палитре уже 64 цвета")
                else storePalettes(palettes.mapIndexed { i, p -> if (i == palIndex) p.copy(colors = (p.colors + (current() and 0xFFFFFFFFL)).distinct()) else p })
            }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(28.dp)) { Text("+") }
            for (c in shownColors) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(Color(c.toInt() or 0xFF000000.toInt()))
                        .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape)
                        .pointerInput(c) {
                            detectTapGestures { setArgb(c); push() }
                        }
                )
            }
        }
    }

    /** 0.8.32: содержимое вкладки: «Палитра» - палитра и образцы, RGB / HSB - ползунки. */
    @Composable
    fun TabContent(fieldDp: Float) {
        if (mode == ColorWheelGeom.TAB_PALETTE) { PaletteRow(); Swatches() } else Sliders(fieldDp)
    }

    /** 0.8.32: верхняя строка - пипетка слева, пара образцов «прежний | текущий» справа. */
    @Composable
    fun TopRow() {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            EyedropperIcon()
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            Preview()
        }
    }

    if (asWindow) {
        // 0.8.22: плавающее окно - компактно; 0.8.32: то же окно в духе ibisPaint - круг | образцы и HEX, ниже
        // непрозрачность, содержимое вкладки и вкладки «Палитра / RGB / HSB»
        // 0.8.23: круг по ширине окна (узкий экран - окно уже, круг меньше, правая колонка не обрезается)
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wheelDp = ColorPickerLayout.windowWheelDp(maxWidth.value - 16f)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding8(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Wheel(wheelDp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        EyedropperIcon()
                        Preview()
                    }
                    Text(hex.ifEmpty { hexOf(current()) }, fontSize = 13.sp)
                }
            }
            OpacityRow(ColorPickerLayout.WINDOW_FIELD_DP)
            TabContent(ColorPickerLayout.WINDOW_FIELD_DP)
            ModeTabs()
        }
        }
        return
    }
    AlertDialog(
        onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 720.dp),
        text = {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val spec = ColorPickerLayout.spec(maxWidth.value)
                val wheelDp = ColorWheelGeom.dialogWheelDp(maxWidth.value, spec.wide)
                if (!spec.wide) {
                    // компактная (телефон, портрет): пипетка | прежний-текущий; круг с ромбом; HEX; непрозрачность;
                    // содержимое вкладки; вкладки «Палитра / RGB / HSB» внизу
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TopRow()
                        Wheel(wheelDp)
                        HexField(Modifier.width(150.dp))
                        OpacityRow(spec.fieldDp)
                        TabContent(spec.fieldDp)
                        ModeTabs()
                    }
                } else {
                    // широкая (планшет, ландшафт): круг и HEX слева; образцы, непрозрачность, вкладка и вкладки справа
                    Row(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(ColorPickerLayout.GAP_DP.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(Modifier.width(wheelDp.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Wheel(wheelDp)
                            HexField(Modifier.fillMaxWidth())
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TopRow()
                            OpacityRow(spec.fieldDp)
                            TabContent(spec.fieldDp)
                            ModeTabs()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(::close) { Text("Готово") } },
        // 0.8.22: круг цвета - в плавающее окно (пока оно открыто, кружка на верхней панели нет)
        dismissButton = onDetach?.let { detach -> { TextButton({ saveColor(current()); detach() }) { Text("В окно") } } }
    )
}

private fun Modifier.padding8(): Modifier = this.then(Modifier.padding(horizontal = 8.dp, vertical = 6.dp))

private fun hexOf(argb: Long) = ColorModels.hex(argb)

/**
 * Спринт 37: ползунок канала цвета - подпись, полоса-градиент (касание и протяжка ставят значение там, где палец) и
 * поле для точного числа 0..[max]. Ввод больше [max] обрезается, пустое поле значение не меняет.
 */
@Composable
private fun ChannelSlider(label: String, value: Int, max: Int, suffix: String, track: List<Color>, fieldDp: Float = 72f, onValue: (Int) -> Unit) {
    val out by rememberUpdatedState(onValue)
    var text by remember(value) { mutableStateOf(value.toString()) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.width(16.dp))
        // 0.8.32: кнопки −/+ - точный шаг 1 (как в ibisPaint)
        StepButton("−", com.vibetoon.ui.i18n.L("Меньше")) { out(ColorWheelGeom.step(value, -1, max)) }
        Canvas(
            Modifier.weight(1f).height(26.dp)
                .pointerInput(max) {
                    detectTapGestures { o -> out(Math.round(o.x / size.width.coerceAtLeast(1) * max).coerceIn(0, max)) }
                }
                .pointerInput(max) {
                    detectDragGestures(onDragStart = { o -> out(Math.round(o.x / size.width.coerceAtLeast(1) * max).coerceIn(0, max)) }) { change, _ ->
                        change.consume(); out(Math.round(change.position.x / size.width.coerceAtLeast(1) * max).coerceIn(0, max))
                    }
                }
        ) {
            val h = size.height
            val r = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
            drawRoundRect(Brush.horizontalGradient(track), topLeft = Offset(0f, h * 0.2f), size = androidx.compose.ui.geometry.Size(size.width, h * 0.6f), cornerRadius = r)
            val x = (value.toFloat() / max).coerceIn(0f, 1f) * size.width
            drawCircle(Color.White, h * 0.42f, Offset(x, h / 2f), style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black, h * 0.42f + 1.5.dp.toPx(), Offset(x, h / 2f), style = Stroke(1.dp.toPx()))
        }
        StepButton("+", com.vibetoon.ui.i18n.L("Больше")) { out(ColorWheelGeom.step(value, 1, max)) }
        OutlinedTextField(
            value = text,
            onValueChange = { v ->
                val digits = v.filter { it.isDigit() }.take(3)
                text = digits
                ColorModels.parseChannel(digits, max)?.let { out(it) }
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = Modifier.width(fieldDp.dp)
        )
        Text(suffix, fontSize = 12.sp, modifier = Modifier.width(14.dp))
    }
}

/** 0.8.32: кнопка шага у ползунка канала (− / +). */
@Composable
private fun StepButton(sign: String, desc: String, onClick: () -> Unit) {
    val click by rememberUpdatedState(onClick)   // шаг - от текущего значения (жест создаётся один раз)
    Box(
        Modifier.size(26.dp).clip(CircleShape).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape)
            .stepSemantics(desc)
            .pointerInput(Unit) { detectTapGestures { click() } },
        contentAlignment = Alignment.Center
    ) { androidx.compose.material3.Text(sign, fontSize = 15.sp) }
}

private fun Modifier.stepSemantics(desc: String): Modifier =
    this.then(Modifier.semantics { contentDescription = desc; role = Role.Button })
