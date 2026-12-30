package com.vibetoon.ui.timeline

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Movie
import com.vibetoon.ui.motion.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibetoon.domain.anim.SceneRange
import com.vibetoon.domain.anim.TimeFormat
import com.vibetoon.ui.MainViewModel
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text

/** Имя сцены для показа: стандартное «Сцена N» переводится, пользовательское - как есть. */
@Composable
fun sceneDisplayName(name: String): String =
    Regex("^Сцена ([1-9][0-9]*)$").matchEntire(name)?.let { L("Сцена") + " " + it.groupValues[1] } ?: name

private val SCENE_COLORS = listOf(Color(0xFF7E57C2), Color(0xFF26A69A))

/**
 * Полоса сцен над линейкой (пакет 9): цветные отрезки с именами; тап по отрезку - переход в сцену.
 * Листается вместе с линейкой ([hScroll]), рисует только видимую часть.
 */
@Composable
fun SceneStrip(
    vm: MainViewModel, scenes: List<SceneRange>, current: SceneRange?, focused: Boolean, frameWPx: Float, contentW: Dp, nameW: Dp,
    hScroll: ScrollState, viewportPx: Int, onOpen: () -> Unit
) {
    val measurer = rememberTextMeasurer()
    val labels = scenes.map { sceneDisplayName(it.name) }
    val textColor = MaterialTheme.colorScheme.onSurface
    Row {
        Row(
            Modifier.width(nameW).height(18.dp).padding(start = 6.dp).pointerInput(Unit) { detectTapGestures { onOpen() } },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Movie, null, Modifier.size(13.dp), tint = SCENE_COLORS[0])
            Text(current?.let { sceneDisplayName(it.name) } ?: L("Вне сцен"), modifier = Modifier.padding(start = 3.dp), fontSize = 11.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.horizontalScroll(hScroll, enabled = false)) {
            Canvas(
                Modifier.width(contentW).height(18.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .pointerInput(scenes, frameWPx) {
                        detectTapGestures { pt ->
                            val f = (pt.x / frameWPx).toInt()
                            scenes.firstOrNull { f in it }?.let { vm.selectScene(it.id) }
                        }
                    }
            ) {
                val left = hScroll.value.toFloat()
                val right = left + viewportPx
                scenes.forEachIndexed { i, s ->
                    val x0 = s.start * frameWPx
                    val x1 = s.end * frameWPx
                    if (x1 < left || x0 > right) return@forEachIndexed
                    val col = SCENE_COLORS[i % SCENE_COLORS.size]
                    // открытая сцена ярче, остальные при открытой сцене притушены
                    drawRect(col.copy(alpha = if (s == current) 0.6f else if (focused) 0.12f else 0.25f), Offset(x0, 0f), Size(x1 - x0, size.height))
                    drawLine(col, Offset(x0, 0f), Offset(x0, size.height), strokeWidth = 2f)
                    // подпись в видимой части отрезка: имя не уезжает за край при прокрутке
                    val tx = maxOf(x0, left) + 4f
                    if (x1 - tx > 24f) {
                        val layout = measurer.measure(labels[i], TextStyle(fontSize = 10.sp, color = textColor), maxLines = 1,
                            constraints = androidx.compose.ui.unit.Constraints(maxWidth = (x1 - tx - 4f).toInt().coerceAtLeast(1)))
                        drawText(layout, topLeft = Offset(tx, (size.height - layout.size.height) / 2f))
                    }
                }
            }
        }
    }
}

/** Окно «Сцены»: список, переход, переименование, удаление, новая сцена, разрез, Play/экспорт только сцены. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ScenesDialog(vm: MainViewModel, scenes: List<SceneRange>, current: SceneRange?, focused: Boolean, fps: Int, playOnly: Boolean, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }
    var nameText by remember { mutableStateOf("") }
    var exportOnly by remember { mutableStateOf(vm.exportSceneOnly) }
    var canvasOf by remember { mutableStateOf<Int?>(null) }
    com.vibetoon.ui.shell.AdaptiveDialog(onDismissRequest = onDismiss, title = "Сцены", maxWidth = 680.dp,
        buttons = { androidx.compose.material3.Button(onClick = onDismiss) { Text("Готово") } }
    ) {
        com.vibetoon.ui.shell.StudioHint("Разделите анимацию на сцены, чтобы удобнее переходить между частями и экспортировать их отдельно.")
        if (scenes.isEmpty()) {
            com.vibetoon.ui.shell.StudioEmptyState(Icons.Default.Movie, "Первая сцена", "Новая сцена объединит текущий таймлайн. Рисунки и ключи сохранятся.")
        } else com.vibetoon.ui.shell.StudioSection("Сцены проекта") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                RadioButton(selected = !focused, onClick = vm::showAllScenes)
                Text("Весь таймлайн", Modifier.clickable(onClick = vm::showAllScenes), style = MaterialTheme.typography.bodyMedium)
            }
            for (s in scenes) {
                val active = focused && s.id == current?.id
                androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = active, onClick = { vm.selectScene(s.id) })
                        if (editing == s.id) {
                            OutlinedTextField(nameText, { nameText = it.take(com.vibetoon.domain.anim.SceneMath.MAX_NAME) },
                                singleLine = true, modifier = Modifier.weight(1f), label = { Text("Имя сцены") })
                            IconButton(onClick = { vm.renameScene(s.id, nameText); editing = null }) { Icon(Icons.Default.Check, L("Сохранить")) }
                        } else {
                            Column(Modifier.weight(1f).clickable { vm.selectScene(s.id) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(sceneDisplayName(s.name), fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text("${TimeFormat.format(s.start, fps)} – ${TimeFormat.format(s.end, fps)} · ${s.length} кадров",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                sceneCanvasSummary(s, scenes)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                            }
                            Box {
                                var menu by remember(s.id) { mutableStateOf(false) }
                                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, L("Действия")) }
                                com.vibetoon.ui.motion.DropdownMenu(menu, { menu = false }) {
                                    com.vibetoon.ui.shell.StudioMenuItem("Холст и переход сцены", icon = Icons.Default.Layers) { menu = false; canvasOf = s.id }
                                    com.vibetoon.ui.shell.StudioMenuItem("Переименовать сцену", icon = Icons.Default.Edit) { menu = false; editing = s.id; nameText = s.name }
                                    com.vibetoon.ui.shell.StudioMenuItem("Удалить сцену", icon = Icons.Default.Delete) { menu = false; vm.removeScene(s.id) }
                                }
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            androidx.compose.material3.Button(onClick = vm::addScene) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text("Новая сцена", Modifier.padding(start = 6.dp)) }
            OutlinedButton(onClick = vm::splitSceneAtPlayhead) { Text("Разрезать на плейхеде") }
            TextButton(onClick = vm::addSceneCleanCanvas) { Text("+ Сцена с чистым холстом") }
        }
        if (scenes.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { vm.stepScene(-1) }) { Text("◀ Предыдущая") }
                TextButton(onClick = { vm.stepScene(1) }) { Text("Следующая ▶") }
            }
        }
        com.vibetoon.ui.shell.StudioSection("Воспроизведение и экспорт") {
            com.vibetoon.ui.shell.StudioSwitchRow("Воспроизводить только текущую сцену", checked = playOnly, onCheckedChange = vm::setScenePlayOnly)
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            com.vibetoon.ui.shell.StudioSwitchRow("Экспорт только текущей сцены", checked = exportOnly, onCheckedChange = { exportOnly = it; vm.setExportSceneOnly(it) })
        }
    }
    val canvasScene = canvasOf?.let { id -> scenes.firstOrNull { it.id == id } }
    if (canvasScene != null) SceneCanvasDialog(vm, canvasScene, scenes, fps) { canvasOf = null }
}

/** Строка-сводка под сценой: переход, свой фон, свои слои (null - ничего не настроено). */
@Composable
private fun sceneCanvasSummary(s: SceneRange, scenes: List<SceneRange>): String? {
    val parts = ArrayList<String>()
    val i = scenes.indexOfFirst { it.id == s.id }
    val n = com.vibetoon.domain.anim.SceneCanvas.transitionLength(scenes, i)
    if (n > 0) parts += L(com.vibetoon.domain.anim.SceneTransition.of(s.transition).title) + " · " + n
    if (s.background != null) parts += L("свой фон")
    if (s.layers.isNotEmpty()) parts += L("своих слоёв") + ": " + s.layers.size
    return if (parts.isEmpty()) null else parts.joinToString("  ·  ")
}

private val SCENE_BG_SWATCHES = listOf(0xFFFFFFFF, 0xFF000000, 0xFF808080, 0xFFF5E6C8, 0xFF90CAF9, 0xFFA5D6A7, 0xFFFFAB91, 0xFFCE93D8).map { it.toInt() }

/**
 * Окно «Холст и переход» сцены (пакет 24): переход в сцену из предыдущей и его длина, свой фон, свои слои
 * (галочка - слой виден в этой сцене; общий слой виден во всех сценах). Каждое изменение - шаг Undo.
 */
@Composable
fun SceneCanvasDialog(vm: MainViewModel, scene: SceneRange, scenes: List<SceneRange>, fps: Int, onDismiss: () -> Unit) {
    val sub = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val index = scenes.indexOfFirst { it.id == scene.id }
    val prev = scenes.getOrNull(index - 1)
    val canTransition = prev != null && prev.end == scene.start
    val maxLen = if (prev == null) 1 else minOf(scene.length, prev.length, com.vibetoon.domain.anim.SceneCanvas.MAX_TRANSITION).coerceAtLeast(1)
    val type = com.vibetoon.domain.anim.SceneTransition.of(scene.transition)
    var len by remember(scene.id, scene.transitionFrames, maxLen) {
        mutableStateOf((if (scene.transitionFrames > 0) scene.transitionFrames else fps.coerceAtLeast(2) / 2).coerceIn(1, maxLen).toFloat())
    }
    val candidates = remember(scenes) { vm.sceneLayerCandidates() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Холст и переход") + ": " + sceneDisplayName(scene.name)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Переход в сцену", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (!canTransition) Text(if (prev == null) "У первой сцены нет перехода: он идёт из предыдущей сцены." else "Между этой и предыдущей сценой есть промежуток: переход возможен только у соседних сцен.",
                    fontSize = 12.sp, color = sub)
                else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        for (t in com.vibetoon.domain.anim.SceneTransition.entries) androidx.compose.material3.FilterChip(
                            selected = t == type, onClick = { vm.setSceneTransition(scene.id, t, len.toInt()) },
                            label = { Text(t.title, maxLines = 1, softWrap = false) }
                        )
                    }
                    if (type != com.vibetoon.domain.anim.SceneTransition.CUT) {
                        Text("${len.toInt()} кадров · ${TimeFormat.format(len.toInt(), fps)}", fontSize = 12.sp)
                        if (maxLen > 1) androidx.compose.material3.Slider(
                            value = len, onValueChange = { len = it }, valueRange = 1f..maxLen.toFloat(),
                            onValueChangeFinished = { vm.setSceneTransition(scene.id, type, len.toInt()) }
                        )
                        Text("Переход занимает поровну последние кадры предыдущей сцены и первые кадры этой. Растворение и сдвиг меняют только свои слои сцен; через чёрный/белый - весь кадр.",
                            fontSize = 11.sp, color = sub)
                    }
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Фон сцены", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    androidx.compose.material3.FilterChip(selected = scene.background == null, onClick = { vm.setSceneBackground(scene.id, null) },
                        label = { Text("Как у проекта", maxLines = 1, softWrap = false) })
                    for (c in SCENE_BG_SWATCHES) Box(
                        Modifier.size(30.dp)
                            .background(MaterialTheme.colorScheme.outline, androidx.compose.foundation.shape.CircleShape)
                            .padding(if (scene.background == c) 3.dp else 1.dp)
                            .background(Color(c), androidx.compose.foundation.shape.CircleShape)
                            .pointerInput(c) { detectTapGestures { vm.setSceneBackground(scene.id, c) } }
                    )
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Слои сцены", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Галочка - слой виден в этой сцене. Снятая галочка у общего слоя делает его своим для остальных сцен. Свои слои других сцен здесь скрыты.",
                    fontSize = 11.sp, color = sub)
                if (candidates.isEmpty()) Text("В проекте пока нет слоёв.", fontSize = 12.sp, color = sub)
                for ((id, name) in candidates) {
                    val shared = scenes.none { id in it.layers }
                    val on = shared || id in scene.layers
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = { vm.setSceneLayer(scene.id, id, it) })
                        Column(Modifier.weight(1f)) {
                            Text(name, fontSize = 13.sp, maxLines = 1)
                            Text(if (shared) L("во всех сценах") else L("сцен") + ": " + scenes.count { id in it.layers }, fontSize = 11.sp, color = sub, maxLines = 1)
                        }
                        if (!shared) TextButton(onClick = { vm.shareSceneLayer(id) }) { Text("Во всех сценах", maxLines = 1, softWrap = false) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

/** Меню переключения сцен у кнопки сцены на панели воспроизведения (пакет 10). [onClose] (true - открыть окно «Сцены»). */
@Composable
fun SceneMenu(vm: MainViewModel, expanded: Boolean, scenes: List<SceneRange>, active: SceneRange?, playing: Boolean, onClose: (Boolean) -> Unit) {
    com.vibetoon.ui.motion.DropdownMenu(expanded = expanded, onDismissRequest = { onClose(false) }) {
        com.vibetoon.ui.shell.StudioMenuHeading("Сцены")
        if (scenes.isNotEmpty()) {
            com.vibetoon.ui.shell.StudioMenuItem("Весь таймлайн", icon = Icons.Default.Movie, selected = active == null) { vm.showAllScenes(); onClose(false) }
            for (s in scenes) com.vibetoon.ui.shell.StudioMenuItem(sceneDisplayName(s.name), icon = Icons.Default.Movie, selected = active?.id == s.id) {
                vm.selectScene(s.id); onClose(false)
            }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
        }
        com.vibetoon.ui.shell.StudioMenuItem("Новая сцена", icon = Icons.Default.Add, enabled = !playing) { vm.addScene(); onClose(false) }
        com.vibetoon.ui.shell.StudioMenuItem("Разрезать на плейхеде", icon = Icons.Default.ContentCut, enabled = !playing) { vm.splitSceneAtPlayhead(); onClose(false) }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
        com.vibetoon.ui.shell.StudioMenuItem("Управление сценами…", icon = Icons.Default.Settings) { onClose(true) }
    }
}

/**
 * Окно «Иерархия трансформаций» (пакет 10): дерево привязок (кто кого ведёт), для выбранного слоя - его родитель
 * (выбор из списка, «Отвязать»), цепочка привязок и групп, через которые он получает трансформацию.
 */
@Composable
fun TransformHierarchyDialog(vm: MainViewModel, selected: Int?, onDismiss: () -> Unit) {
    val links by vm.links.collectAsStateWithLifecycle()
    var pickParent by remember { mutableStateOf(false) }
    val rows = remember(links) { com.vibetoon.domain.anim.TransformHierarchy.tree(links, vm.hierarchyOrder()) }
    com.vibetoon.ui.shell.AdaptiveDialog(
        onDismissRequest = onDismiss, title = "Иерархия трансформаций", maxWidth = 680.dp,
        buttons = { androidx.compose.material3.Button(onClick = onDismiss) { Text("Готово") } }
    ) {
        com.vibetoon.ui.shell.StudioHint("Дочерний слой повторяет движение, поворот и масштаб родителя. Его собственную анимацию можно менять отдельно.")
        if (selected != null && selected < com.vibetoon.domain.project.BONE_ID_BASE) {
            com.vibetoon.ui.shell.StudioSection("Выбран слой") {
                Text(vm.layerName(selected), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val parent = links[selected]
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Родитель", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(parent?.let { vm.layerName(it) } ?: L("нет"), style = MaterialTheme.typography.bodyMedium)
                    }
                    Box {
                        OutlinedButton(onClick = { pickParent = true }) { Text("Выбрать…") }
                        com.vibetoon.ui.motion.DropdownMenu(expanded = pickParent, onDismissRequest = { pickParent = false }) {
                            val candidates = vm.parentCandidatesOf(selected)
                            if (candidates.isEmpty()) com.vibetoon.ui.shell.StudioMenuItem("Нет доступных слоёв", enabled = false) {}
                            for ((id, name) in candidates) com.vibetoon.ui.shell.StudioMenuItem(name, icon = Icons.Default.Layers, selected = parent == id) {
                                vm.setParentOf(selected, id); pickParent = false
                            }
                        }
                    }
                }
                if (parent != null) TextButton(onClick = { vm.setParentOf(selected, null) }) {
                    Icon(Icons.Default.LinkOff, null, Modifier.size(18.dp))
                    Text("Отвязать", Modifier.padding(start = 8.dp))
                }
                val chain = com.vibetoon.domain.anim.TransformHierarchy.chain(selected, links)
                if (chain.isNotEmpty()) com.vibetoon.ui.shell.StudioHint(L("Цепочка привязок") + ": " + chain.joinToString(" › ") { vm.layerName(it) })
                val groups = vm.groupChain(selected)
                if (groups.isNotEmpty()) com.vibetoon.ui.shell.StudioHint(L("Группы") + ": " + groups.joinToString(" › ") { vm.layerName(it) })
                val kids = com.vibetoon.domain.anim.TransformHierarchy.descendants(selected, links)
                if (kids.isNotEmpty()) Text(L("Ведёт слоёв") + ": " + kids.size, style = MaterialTheme.typography.labelMedium)
            }
        } else if (rows.isNotEmpty()) com.vibetoon.ui.shell.StudioHint("Выберите слой, чтобы назначить ему родителя.")
        if (rows.isEmpty()) {
            com.vibetoon.ui.shell.StudioEmptyState(Icons.Default.AccountTree, "Привязок пока нет.", "Выберите слой и укажите родителя, чтобы связать их движение.")
        } else com.vibetoon.ui.shell.StudioSection("Все привязки") {
            for (r in rows) androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                color = if (r.id == selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(enabled = r.id < com.vibetoon.domain.project.BONE_ID_BASE) { vm.selectLayer(r.id) }
                    .padding(start = 12.dp + (r.depth.coerceAtMost(10) * 16).dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (r.parent == null) Icons.Default.Layers else Icons.Default.AccountTree, null, Modifier.size(20.dp),
                        tint = if (r.id == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(vm.layerName(r.id), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        fontWeight = if (r.id == selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                    if (r.parent != null) IconButton(onClick = { vm.setParentOf(r.id, null) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.LinkOff, L("Отвязать"), Modifier.size(20.dp))
                    }
                }
            }
            TextButton(onClick = vm::unlinkAll) { Text("Отвязать всё", color = MaterialTheme.colorScheme.error) }
        }
    }
}
