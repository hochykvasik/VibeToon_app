package com.vibetoon.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.paint.BrushBlend
import com.vibetoon.domain.paint.BrushExtras
import com.vibetoon.domain.paint.BrushMath
import com.vibetoon.domain.paint.BrushParams
import com.vibetoon.domain.paint.BrushPreset
import com.vibetoon.domain.paint.BrushStudio
import com.vibetoon.domain.paint.BrushTexture
import com.vibetoon.domain.paint.BrushType
import com.vibetoon.domain.paint.PatternMode
import com.vibetoon.domain.paint.SpeedThickness
import com.vibetoon.ui.MainViewModel
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text
import kotlin.math.roundToInt

/**
 * 0.3.0: конструктор своих кистей (как в ibisPaint): список своих кистей (создать, дублировать, удалить, импорт и
 * экспорт пакета .vtbrush), редактор черновика по группам параметров и песочница - пробный холст во временной
 * цели GPU. Черновик сохраняется только кнопкой «Сохранить»; песочница не трогает проект и очищается кнопкой.
 */
@Composable
fun BrushStudioDialog(vm: MainViewModel) {
    val own by vm.customBrushes.collectAsState()
    val stored by vm.customTextures.collectAsState()
    val image by vm.sandboxImage.collectAsState()
    var selectedId by remember { mutableStateOf(own.firstOrNull()?.id) }
    var draft by remember { mutableStateOf(own.firstOrNull()) }
    var draftTex by remember { mutableStateOf<Map<String, BrushTexture>>(emptyMap()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickTarget by remember { mutableStateOf(0) }   // 1 - кончик, 2 - узор
    var invert by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf(0) }

    fun select(id: String?) {
        selectedId = id
        draft = own.firstOrNull { it.id == id } ?: vm.customBrushes.value.firstOrNull { it.id == id }
        draftTex = emptyMap()
        vm.sandboxClear()
    }
    fun edit(f: (BrushParams) -> BrushParams) { draft = draft?.let { it.copy(params = f(it.params)) } }
    fun ext(f: (BrushExtras) -> BrushExtras) = edit { it.copy(ext = f(it.ext)) }
    val textures = stored + draftTex

    val texIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val target = pickTarget
        if (uri != null && target != 0) vm.studioLoadTexture(uri, invert) { r ->
            val t = r.texture ?: return@studioLoadTexture
            draftTex = draftTex + (t.id to t)
            if (target == 1) ext { it.copy(tipId = t.id) } else ext { it.copy(patternId = t.id) }
        }
    }
    val pkgOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBrushPackageTo(uri, setOfNotNull(selectedId))
    }
    val allOut = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBrushPackageTo(uri)
    }
    val pkgIn = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBrushesFrom(uri)
    }

    if (confirmDelete) com.vibetoon.ui.motion.AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Удалить кисть?") },
        text = { Text(draft?.title ?: "") },
        confirmButton = { TextButton({ confirmDelete = false; selectedId?.let { select(vm.studioDelete(it)) } }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Отмена") } }
    )

    AdaptiveDialog(
        onDismissRequest = { vm.closeBrushStudio() }, title = "Конструктор кистей", maxWidth = 720.dp, scrollable = false,
        buttons = { TextButton({ vm.closeBrushStudio() }) { Text("Готово") } }
    ) {
        // список своих кистей и действия
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ select(vm.studioCreate()) }) { Text("Новая", fontSize = 12.sp) }
            OutlinedButton({ selectedId?.let { select(vm.studioDuplicate(it)) } }, enabled = selectedId != null) { Text("Дублировать", fontSize = 12.sp) }
            OutlinedButton({ confirmDelete = true }, enabled = selectedId != null) { Text("Удалить", fontSize = 12.sp) }
            OutlinedButton({ pkgIn.launch(arrayOf("application/zip", "application/json", "application/octet-stream", "text/plain")) }) { Text("Импорт…", fontSize = 12.sp) }
            OutlinedButton({ pkgOut.launch("${draft?.title ?: "brush"}.vtbrush") }, enabled = selectedId != null) { Text("Экспорт кисти…", fontSize = 12.sp) }
            OutlinedButton({ allOut.launch("vibetoon-brushes.vtbrush") }, enabled = own.isNotEmpty()) { Text("Экспорт всех…", fontSize = 12.sp) }
        }
        if (own.isEmpty()) Text("Своих кистей пока нет: «Новая» создаёт кисть из текущих настроек", fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (b in own) FilterChip(selected = b.id == selectedId, onClick = { select(b.id) }, label = { Text(b.title, fontSize = 12.sp, maxLines = 1) })
        }
        val d = draft
        if (d != null) {

        // песочница: пробные мазки (проект не меняется)
        var box by remember { mutableStateOf(IntSize.Zero) }
        val sandboxDesc = L("Песочница: пробный холст")
        val cur by androidx.compose.runtime.rememberUpdatedState(d)
        val curTex by androidx.compose.runtime.rememberUpdatedState(textures)
        Box(
            Modifier.fillMaxWidth().aspectRatio(vm.sandboxSize[0].toFloat() / vm.sandboxSize[1]).heightIn(max = 220.dp)
                .clip(RoundedCornerShape(8.dp)).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .onSizeChanged { box = it }
                .semantics { contentDescription = sandboxDesc }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val stylus = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                        vm.sandboxDown(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat(), down.pressure, stylus, cur.params, curTex)
                        down.consume()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            vm.sandboxMove(ch.position.x, ch.position.y, size.width.toFloat(), size.height.toFloat(), ch.pressure, stylus)
                            ch.consume()
                        }
                        vm.sandboxUp()
                    }
                }
        ) {
            val img = image
            if (img != null) androidx.compose.foundation.Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else Text("Проведите здесь, чтобы попробовать кисть", fontSize = 12.sp, color = Color(0xFF888888), modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton({ vm.sandboxClear() }) { Text("Очистить", fontSize = 12.sp) }
            Box(Modifier.weight(1f))
            TextButton({ edit { BrushStudio.reset(it) } }) { Text("Сбросить кисть", fontSize = 12.sp) }
            OutlinedButton({ vm.studioSave(d, draftTex)?.let { id -> selectedId = id; draft = vm.customBrushes.value.firstOrNull { it.id == id } ?: d; draftTex = emptyMap() } }) { Text("Сохранить", fontSize = 12.sp) }
        }

        // группы параметров
        val groups = listOf("Основные", "Форма", "Разброс", "Тип кисти", "Текстура узора", "Динамика", "Настройки")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEachIndexed { i, g -> FilterChip(selected = group == i, onClick = { group = i }, label = { Text(g, fontSize = 12.sp) }) }
        }
        val p = d.params
        val e = p.ext
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 4.dp)) {
            when (group) {
                0 -> {
                    OutlinedTextField(d.title, { t -> draft = d.copy(title = t.take(com.vibetoon.domain.paint.BrushExchange.MAX_TITLE)) },
                        label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Param("Толщина", BrushMath.sliderFromSize(p.size), 0f..1f, "${p.size.roundToInt()} px") { v -> edit { it.copy(size = BrushMath.sizeFromSlider(v)) } }
                    Param("Непрозрачность", p.opacity, 0.01f..1f, pct(p.opacity)) { v -> edit { it.copy(opacity = v) } }
                    Param("Толщина в начале", e.startThickness, 0f..1f, pct(e.startThickness)) { v -> ext { it.copy(startThickness = v) } }
                    Param("Толщина в конце", e.endThickness, 0f..1f, pct(e.endThickness)) { v -> ext { it.copy(endThickness = v) } }
                    Param("Непрозрачность в начале", e.startOpacity, 0f..1f, pct(e.startOpacity)) { v -> ext { it.copy(startOpacity = v) } }
                    Param("Непрозрачность в конце", e.endOpacity, 0f..1f, pct(e.endOpacity)) { v -> ext { it.copy(endOpacity = v) } }
                    Param("Длина начала", e.startLengthPx, 0f..BrushExtras.MAX_TAPER_PX, "${e.startLengthPx.roundToInt()} px") { v -> ext { it.copy(startLengthPx = v) } }
                    Param("Длина конца", e.endLengthPx, 0f..BrushExtras.MAX_END_TAPER_PX, "${e.endLengthPx.roundToInt()} px") { v -> ext { it.copy(endLengthPx = v) } }
                    Toggle("Принудительное сужение", e.forcedTaper) { v -> ext { it.copy(forcedTaper = v) } }
                    Hint("Без него концы сужаются только у пальца; у пера толщину задаёт нажим")
                    Param("Размытие", e.blur, 0f..1f, pct(e.blur)) { v -> ext { it.copy(blur = v) } }
                }
                1 -> {
                    TextureRow("Кончик", e.tipId, textures, onPick = { pickTarget = 1; texIn.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }, onClear = { ext { it.copy(tipId = null) } })
                    Toggle("Инвертировать картинку", invert) { invert = it }
                    Param("Сила кончика", e.tipStrength, 0f..1f, pct(e.tipStrength)) { v -> ext { it.copy(tipStrength = v) } }
                    Param("Начальный угол", e.initialAngleDeg, -180f..180f, "${e.initialAngleDeg.roundToInt()}°") { v -> ext { it.copy(initialAngleDeg = v) } }
                    Param("Поворот по штриху", e.rotationFollow, 0f..1f, pct(e.rotationFollow)) { v -> ext { it.copy(rotationFollow = v) } }
                    Param("Соотношение сторон", p.roundness, 0.05f..1f, pct(p.roundness)) { v -> edit { it.copy(roundness = v) } }
                    Param("Сглаживание формы", e.shapeSmoothing, 0f..1f, pct(e.shapeSmoothing)) { v -> ext { it.copy(shapeSmoothing = v) } }
                    Param("Жёсткость", p.hardness, 0f..1f, pct(p.hardness)) { v -> edit { it.copy(hardness = v) } }
                    Param("Интервал", p.spacing, 0.02f..2f, pct(p.spacing)) { v -> edit { it.copy(spacing = v) } }
                }
                2 -> {
                    Param("Положение поперёк", e.jitterVertical, 0f..2f, pct(e.jitterVertical)) { v -> ext { it.copy(jitterVertical = v) } }
                    Toggle("Не дальше толщины кисти", e.jitterVerticalLimit) { v -> ext { it.copy(jitterVerticalLimit = v) } }
                    Param("Толщина", e.jitterSize, 0f..1f, pct(e.jitterSize)) { v -> ext { it.copy(jitterSize = v) } }
                    Param("Непрозрачность", e.jitterOpacity, 0f..1f, pct(e.jitterOpacity)) { v -> ext { it.copy(jitterOpacity = v) } }
                    Param("Интервал", e.jitterSpacing, 0f..1f, pct(e.jitterSpacing)) { v -> ext { it.copy(jitterSpacing = v) } }
                    Param("Угол", e.jitterAngle, 0f..1f, pct(e.jitterAngle)) { v -> ext { it.copy(jitterAngle = v) } }
                    Param("Оттенок", e.jitterHue, 0f..1f, pct(e.jitterHue)) { v -> ext { it.copy(jitterHue = v) } }
                    Param("Насыщенность", e.jitterSaturation, 0f..1f, pct(e.jitterSaturation)) { v -> ext { it.copy(jitterSaturation = v) } }
                    Param("Яркость", e.jitterBrightness, 0f..1f, pct(e.jitterBrightness)) { v -> ext { it.copy(jitterBrightness = v) } }
                }
                3 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in BrushType.values()) FilterChip(selected = e.type == t, onClick = { ext { it.copy(type = t) } }, label = { Text(typeTitle(t), fontSize = 12.sp) })
                    }
                    Hint(when (e.type) {
                        BrushType.MONO -> "Обычный штамп одним цветом"
                        BrushType.WATERCOLOR -> "Края темнее середины, мазки накапливаются, как акварель"
                        BrushType.DUAL -> "Вторая кисть: текстура узора проступает внутри каждого штампа (нужен узор)"
                    })
                }
                4 -> {
                    TextureRow("Узор", e.patternId, textures, onPick = { pickTarget = 2; texIn.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }, onClear = { ext { it.copy(patternId = null) } })
                    Toggle("Инвертировать картинку", invert) { invert = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = e.patternMode == PatternMode.CANVAS, onClick = { ext { it.copy(patternMode = PatternMode.CANVAS) } }, label = { Text("По холсту", fontSize = 12.sp) })
                        FilterChip(selected = e.patternMode == PatternMode.DAB, onClick = { ext { it.copy(patternMode = PatternMode.DAB) } }, label = { Text("По штампу", fontSize = 12.sp) })
                    }
                    Param("Непрозрачность узора", e.patternStrength, 0f..1f, pct(e.patternStrength)) { v -> ext { it.copy(patternStrength = v) } }
                    Param("Нижний предел", e.patternLower, 0f..1f, pct(e.patternLower)) { v -> ext { it.copy(patternLower = v) } }
                    Param("Масштаб", e.patternScale, 0.1f..10f, pct(e.patternScale)) { v -> ext { it.copy(patternScale = v) } }
                    Param("Угол", e.patternAngleDeg, -180f..180f, "${e.patternAngleDeg.roundToInt()}°") { v -> ext { it.copy(patternAngleDeg = v) } }
                    Param("Смещение X", e.patternOffsetX, -512f..512f, "${e.patternOffsetX.roundToInt()} px") { v -> ext { it.copy(patternOffsetX = v) } }
                    Param("Смещение Y", e.patternOffsetY, -512f..512f, "${e.patternOffsetY.roundToInt()} px") { v -> ext { it.copy(patternOffsetY = v) } }
                    Param("Сглаживание узора", e.patternSmoothing, 0f..1f, pct(e.patternSmoothing)) { v -> ext { it.copy(patternSmoothing = v) } }
                }
                5 -> {
                    val speedMax = SpeedThickness.maxFor(p).toFloat()
                    Param("Скорость → толщина", e.speedSize.toFloat(), SpeedThickness.MIN.toFloat()..speedMax, "${e.speedSize}") { v -> ext { it.copy(speedSize = v.roundToInt()) } }
                    Hint("100 - как в общей настройке пера. Меньше 100 - быстрый штрих тоньше, больше - толще")
                    Param("Скорость → непрозрачность", e.speedOpacity.toFloat(), SpeedThickness.MIN.toFloat()..SpeedThickness.SLIDER_MAX.toFloat(), "${e.speedOpacity}") { v -> ext { it.copy(speedOpacity = v.roundToInt()) } }
                    Param("Скорость → размытие", e.speedBlur, 0f..1f, pct(e.speedBlur)) { v -> ext { it.copy(speedBlur = v) } }
                    Param("Нажим → толщина", 1f - p.minSizePercent, 0f..1f, pct(1f - p.minSizePercent)) { v -> edit { it.copy(minSizePercent = 1f - v) } }
                    Param("Нажим → непрозрачность", e.pressureOpacity, 0f..1f, pct(e.pressureOpacity)) { v -> ext { it.copy(pressureOpacity = v) } }
                    Param("Нажим → размытие", e.pressureBlur, 0f..1f, pct(e.pressureBlur)) { v -> ext { it.copy(pressureBlur = v) } }
                    Param("Подстройка нажима", e.pressureGamma, 0.2f..5f, "%.2f".format(java.util.Locale.ROOT, e.pressureGamma)) { v -> ext { it.copy(pressureGamma = v) } }
                }
                else -> {
                    Param("Мин. толщина", BrushMath.sliderFromSize(e.minSizePx), 0f..1f, "${e.minSizePx.roundToInt()} px") { v -> ext { it.copy(minSizePx = BrushMath.sizeFromSlider(v)) } }
                    Param("Макс. толщина", BrushMath.sliderFromSize(e.maxSizePx), 0f..1f, "${e.maxSizePx.roundToInt()} px") { v -> ext { it.copy(maxSizePx = BrushMath.sizeFromSlider(v)) } }
                    Text("Режим смешивания", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (b in BrushBlend.values()) FilterChip(selected = e.blend == b, onClick = { ext { it.copy(blend = b) } }, label = { Text(blendTitle(b), fontSize = 12.sp) })
                    }
                    Hint("Ластик всегда стирает обычным способом")
                }
            }
        }
        }
    }
}

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

private fun typeTitle(t: BrushType) = when (t) { BrushType.MONO -> "Моно"; BrushType.WATERCOLOR -> "Акварель"; BrushType.DUAL -> "Двойная" }

private fun blendTitle(b: BrushBlend) = when (b) { BrushBlend.NORMAL -> "Обычный"; BrushBlend.ADD -> "Сложение"; BrushBlend.SCREEN -> "Экран (смешивание)"; BrushBlend.BEHIND -> "Позади" }

@Composable
private fun Param(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, onChange: (Float) -> Unit) {
    val desc = L(label)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.Text(shown, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = desc })
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Текстура кончика/узора: миниатюра, «Выбрать картинку…» и «Убрать». */
@Composable
private fun TextureRow(label: String, id: String?, textures: Map<String, BrushTexture>, onPick: () -> Unit, onClear: () -> Unit) {
    val t = id?.let { textures[it] }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 13.sp, modifier = Modifier.widthIn(min = 64.dp))
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))) {
            if (t != null) {
                val bmp = remember(t) {
                    val px = IntArray(t.w * t.h) { i -> val a = t.gray[i].toInt() and 0xFF; (a shl 24) }
                    android.graphics.Bitmap.createBitmap(px, t.w, t.h, android.graphics.Bitmap.Config.ARGB_8888)
                }
                androidx.compose.foundation.Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        OutlinedButton(onPick) { Text("Выбрать картинку…", fontSize = 12.sp) }
        if (id != null) TextButton(onClear) { Text("Убрать", fontSize = 12.sp) }
    }
    if (id != null && t == null) Hint("Текстура не найдена: кисть рисует без неё")
}
