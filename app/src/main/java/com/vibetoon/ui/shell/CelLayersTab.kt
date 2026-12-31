package com.vibetoon.ui.shell

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.project.BlendMode
import com.vibetoon.domain.project.CelLayer
import com.vibetoon.domain.project.CelStack
import com.vibetoon.domain.project.CelTrackStack
import com.vibetoon.ui.MainViewModel
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text

@Composable
private fun PreviewTile(vm: MainViewModel, owner: Int, start: Int, rows: List<CelLayer>, playing: Boolean, modifier: Modifier) {
    val revision by vm.frameThumbVersion.collectAsState()
    val scrubbing by vm.scrubbing.collectAsState()
    Box(modifier.drawBehind {
        val step = size.width / 8
        for (i in 0 until 8) for (j in 0 until 8)
            drawRect(if ((i+j)%2 == 0) Color.White else Color(0xffdedede),
                Offset(i*step,j*step), Size(step+1,step+1))
    }) {
        for (row in rows) {
            if (rows.size > 1 && !row.visible) continue
            // Только файл + его ревизия: слот текстуры переиспользуется между кадрами, и его живая миниатюра
            // могла остаться от соседнего файла. Композиция ничего не регистрирует и не запрашивает.
            val fileRevision = vm.celFileRevision(row.file)
            val candidate = remember(revision, fileRevision, start, owner, row.file, playing) {
                vm.celFileThumbExact(row.file)
            }
            // Во время протяжки плитка заморожена на снимке начала жеста: версии live/disk не меняются под пальцем,
            // обновление - один раз после settle (иначе миниатюры ленты прыгают между версиями при скраббе).
            // Ключ снимка - строка (row.id), не файл кадра: у плиток строк файл меняется каждый кадр скрабба, и
            // снимок сбрасывался в null - покрас на миниатюрах строк пропадал при протяжке по таймлайну.
            var frozen by remember(owner, row.id) { mutableStateOf(candidate) }
            SideEffect { if (!scrubbing) frozen = candidate }
            val bitmap = if (scrubbing) frozen else candidate
            if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), alpha = if (rows.size > 1) row.opacity else 1f)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CelLayersTab(vm: MainViewModel, cel: MainViewModel.CelPanelState) {
    val playing by vm.playing.collectAsState()
    val picked by vm.celSelection.collectAsState()
    val index = cel.frames.indexOfFirst { it.start == cel.frame }
    if (index < 0) return
    val strip = rememberLazyListState()
    val shared = cel.sharedLayers.map { it.asLayer() }
    val rows = cel.layers.asReversed() + shared.asReversed()
    val active = rows.find { it.id == picked.lastOrNull() }
    LaunchedEffect(cel.layerId, cel.frame, playing) {
        if (!playing && picked.isEmpty()) vm.focusCel(0)
        if (!playing && strip.layoutInfo.visibleItemsInfo.none { it.index == index }) strip.scrollToItem(index)
    }
    var multi by remember(cel.layerId, cel.frame, playing) { mutableStateOf(false) }
    var actions by remember(cel.layerId, cel.frame, playing) { mutableStateOf<Int?>(null) }
    var rename by remember(cel.layerId, cel.frame) { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var folded by remember(cel.layerId, cel.frame) { mutableStateOf(emptySet<Pair<Boolean, Int>>()) }
    var folderMenu by remember(cel.layerId, cel.frame) { mutableStateOf<Int?>(null) }
    fun folderKey(l: CelLayer) = (l.id >= CelTrackStack.COMMON_BASE_ID) to l.group
    val folders = rows.filter { it.group > 0 }.groupBy(::folderKey)
    val entries = buildList<Pair<CelLayer, Boolean>> {
        for (row in rows) {
            val key = folderKey(row)
            if (folders[key]?.first() == row) add(row to true)
            if (key !in folded) add(row to false)
        }
    }
    val cellPick by vm.cellPick.collectAsState()
    val destinations = cellPick?.takeIf { it.first == cel.layerId }?.second.orEmpty() - cel.frame
    rename?.let { (id, folder) ->
        rows.find { it.id == id }?.let { row ->
            CelNameDialog(if (folder) row.groupName else row.name, { rename = null }) {
                vm.renameCel(id, folder, it)
                rename = null
            }
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(40.dp)) {
            IconButton({ vm.setFrame(cel.frames[index-1].start) }, Modifier.size(36.dp), !playing && index > 0) {
                Icon(Icons.Default.ArrowBack, L("Предыдущий кадр"))
            }
            Text("${index+1}/${cel.frames.size}", fontSize = 12.sp)
            IconButton({ vm.setFrame(cel.frames[index+1].start) }, Modifier.size(36.dp), !playing && index < cel.frames.lastIndex) {
                Icon(Icons.Default.ArrowForward, L("Следующий кадр"))
            }
            IconButton({ vm.duplicateCurrentCel() }, Modifier.size(36.dp), !playing) {
                Icon(Icons.Default.ContentCopy, L("Дублировать кадр"))
            }
            LazyRow(Modifier.weight(1f), state = strip, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(cel.frames, key = { _, frame -> frame.start }) { i, frame ->
                    PreviewTile(vm, cel.layerId, frame.start, shared + CelStack.effective(frame), playing,
                        Modifier.size(36.dp).clickable(!playing) { vm.setFrame(frame.start) }
                            .border(2.dp, if (i == index) accent else Color.Transparent).padding(2.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).height(40.dp)) {
                    TextButton({ vm.celAddLayer() }, modifier = Modifier.coachTarget("cel:add"), enabled = !playing) { Text("+ Слой на кадр", fontSize = 12.sp) }
                    TextButton({ vm.celAddSharedLayer() }, enabled = !playing) { Text("+ Общий слой трека", fontSize = 12.sp) }
                    if (multi && picked.size > 1) TextButton({ vm.celGroup(picked) }, enabled = !playing) { Text("Группа") }
                    if (multi && picked.isNotEmpty()) TextButton({ vm.clearCelSelectionInPanel() }, enabled = !playing) { Text("✕ Снять выделение", fontSize = 12.sp) }
                }
            IconToggleButton(checked = multi, onCheckedChange = {
                multi = it
                if (!it) vm.focusCel(active?.id ?: 0)
            }, enabled = !playing, modifier = Modifier.size(40.dp).coachTarget("cel:multi")) {
                Icon(Icons.Default.Checklist, L("Мультивыбор"), tint = if (multi) accent else MaterialTheme.colorScheme.onSurface)
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(entries, key = { _, e -> if (e.second) -1 - e.first.id else e.first.id }) { index, (row, folder) ->
                val key = folderKey(row)
                val members = folders[key].orEmpty().mapTo(linkedSetOf()) { it.id }
                if (row == shared.lastOrNull() && (folder || row.group == 0)) Text("Общие слои трека", fontSize = 12.sp, color = accent)
                if (folder) {
                    val checked = picked.containsAll(members)
                    fun pickFolder() {
                        multi = true
                        members.forEach { vm.selectCelLayer(it, !checked) }
                    }
                    Box {
                        Row(Modifier.fillMaxWidth().height(48.dp)
                            .background(if (checked) accent.copy(alpha = .18f) else Color.Transparent)
                            .combinedClickable(enabled = !playing, onClick = { pickFolder() },
                                onLongClick = { folderMenu = row.id }), verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ folded = if (key in folded) folded - key else folded + key }, Modifier.size(40.dp)) {
                                Icon(if (key in folded) Icons.Default.ChevronRight else Icons.Default.ExpandMore, L("Группа"))
                            }
                            if (multi) Checkbox(checked, { pickFolder() }, Modifier.size(34.dp), !playing)
                            Icon(Icons.Default.Folder, null)
                            Text(row.groupName.ifEmpty { L("Группа") + " " + row.group }, Modifier.weight(1f), maxLines = 1)
                            val visible = folders[key].orEmpty().any { it.visible }
                            IconButton({ vm.celGroupVisible(row.id, row.group, !visible) }, Modifier.size(40.dp), !playing) {
                                Icon(if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff, L("Видимость"))
                            }
                        }
                        DropdownMenu(folderMenu == row.id && !playing, { folderMenu = null }) {
                            DropdownMenuItem(text = { Text("Переименовать") }, onClick = { folderMenu = null; rename = row.id to true })
                            DropdownMenuItem(text = { Text("Разгруппировать") }, onClick = { folderMenu = null; vm.celGroup(members, true) })
                        }
                    }
                    return@itemsIndexed
                }
                var dragY by remember(cel.layerId, cel.frame, playing) { mutableFloatStateOf(0f) }
                Box(Modifier.zIndex(if (dragY == 0f) 0f else 1f).graphicsLayer { translationY = dragY }) {
                Row(Modifier.fillMaxWidth().padding(start = if (row.group > 0) 18.dp else 0.dp).height(48.dp)
                    .background(if (row.id in picked) accent.copy(alpha = if (row == active) .27f else .12f) else Color.Transparent)
                    .combinedClickable(enabled = !playing, onClick = {
                        if (multi) vm.selectCelLayer(row.id, row.id !in picked) else vm.focusCel(row.id)
                    }, onLongClick = {
                        if (!multi || row.id !in picked) vm.focusCel(row.id)
                        actions = row.id
                    }), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DragHandle, L("Двигать"), Modifier.size(36.dp)
                        .pointerInput(cel.layerId, cel.frame, row.id, playing, entries) {
                            if (playing) return@pointerInput
                            val step = 48.dp.toPx()
                            detectVerticalDragGestures(
                                onDragStart = { dragY = 0f; vm.focusCel(row.id) },
                                onDragCancel = { dragY = 0f },
                                onDragEnd = {
                                    val delta = (-dragY / step).roundToInt()
                                    dragY = 0f
                                    if (delta != 0) {
                                        val dest = entries.getOrNull(index - delta)?.takeIf { (it.first.id >= CelTrackStack.COMMON_BASE_ID) == key.first }
                                        vm.dropCel(row.id, dest?.first?.id, delta > 0, dest?.second == true)
                                    }
                                },
                                onVerticalDrag = { change, dy -> change.consume(); dragY += dy }
                            )
                        })
                    if (multi) Checkbox(row.id in picked, { vm.selectCelLayer(row.id, it) }, Modifier.size(34.dp), !playing)
                    PreviewTile(vm, cel.layerId, cel.frame, listOf(row), playing, Modifier.size(40.dp))
                    Column(Modifier.weight(1f).padding(start = 5.dp)) {
                        val label = if (row.name.isNotEmpty()) row.name else if (row.id == 0) L("Рисунок кадра") else L("Слой") + " " + row.id
                        Text((if (row.clip) "↳ " else "") + label, maxLines = 1, fontSize = 13.sp)
                        Text("${(row.opacity * 100).toInt()}%  " + L(BlendMode.NAMES[row.blend]), maxLines = 1, fontSize = 11.sp)
                    }
                    IconButton({ vm.celSetLayer(row.id, visible = !row.visible) }, Modifier.size(36.dp), !playing) {
                        Icon(if (row.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff, L("Видимость"))
                    }
                }
                DropdownMenu(actions == row.id && !playing, { actions = null }) {
                    DropdownMenuItem(text = { Text("Переименовать") }, onClick = { actions = null; rename = row.id to false })
                    if (row.id < CelTrackStack.COMMON_BASE_ID && destinations.isNotEmpty()) DropdownMenuItem(
                        text = { Text("Копировать слои на выбранные кадры") },
                        onClick = { actions = null; vm.copyCelLayersToFrames(picked, destinations) })
                    DropdownMenuItem(text = { Text("Выбрать несколько") }, onClick = {
                        multi = true
                        actions = null
                    })
                        DropdownMenuItem(text = { Text(if (row.clip) "Обтравка: вкл" else "Обтравка: выкл") },
                            onClick = { if (row.id >= CelTrackStack.COMMON_BASE_ID) vm.celSetSharedLayer(row.id - CelTrackStack.COMMON_BASE_ID, clip = !row.clip) else vm.celSetLayer(row.id, clip = !row.clip); actions = null })
                    DropdownMenuItem(text = { Text(if (row.skipEffects) "Применять эффекты" else "Не применять эффекты") },
                        onClick = { if (row.id >= CelTrackStack.COMMON_BASE_ID) vm.celSetSharedLayerEffects(row.id - CelTrackStack.COMMON_BASE_ID, !row.skipEffects) else vm.celSetLayer(row.id, skipEffects = !row.skipEffects); actions = null })
                        DropdownMenuItem(text = { Text("Группа") }, enabled = picked.size > 1,
                            onClick = { vm.celGroup(picked); actions = null })
                        DropdownMenuItem(text = { Text("Разгруппировать") }, enabled = row.group > 0,
                            onClick = { vm.celGroup(picked, true); actions = null })
                        DropdownMenuItem(text = { Text("Дублировать") }, enabled = picked.size == 1,
                            onClick = { vm.celCopyOrMerge(picked, true); actions = null })
                        DropdownMenuItem(text = { Text(if (picked.size == 1) "Объединить вниз" else "Объединить слои") },
                            onClick = { vm.celCopyOrMerge(picked, false); actions = null })
                    DropdownMenuItem(text = { Text("Удалить") }, enabled = picked.any { it != 0 },
                        onClick = { vm.celDelete(picked); actions = null })
                }
                }
            }
        }
        if (active != null) {
            var menu by remember(active.id, cel.frame) { mutableStateOf(false) }
            Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    TextButton({ menu = true }, enabled = !playing, modifier = Modifier.widthIn(max = 112.dp)) {
                        Text(BlendMode.NAMES[active.blend], fontSize = 12.sp, maxLines = 1)
                    }
                    DropdownMenu(menu, { menu = false }) {
                        for (mode in 0 until BlendMode.COUNT) DropdownMenuItem(
                            text = { Text(BlendMode.NAMES[mode]) },
                            onClick = { vm.celSetLayer(active.id, blend = mode); menu = false })
                    }
                }
                Slider(active.opacity, { vm.celSetLayer(active.id, opacity = it) }, Modifier.weight(1f), enabled = !playing)
                IconButton({ vm.celMoveLayer(active.id, true) }, Modifier.size(32.dp), !playing) { Icon(Icons.Default.ArrowUpward, L("Выше")) }
                IconButton({ vm.celMoveLayer(active.id, false) }, Modifier.size(32.dp), !playing) { Icon(Icons.Default.ArrowDownward, L("Ниже")) }
                IconButton({ vm.celDelete(picked) }, Modifier.size(32.dp), !playing && picked.any { it != 0 }) { Icon(Icons.Default.Delete, L("Удалить")) }
            }
        }
    }
}

@Composable
internal fun CelNameDialog(initial: String, dismiss: () -> Unit, save: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Переименовать") },
        text = { OutlinedTextField(value, { value = it.take(40) }, singleLine = true) },
        confirmButton = { TextButton({ save(value.trim()) }, enabled = value.isNotBlank()) { Text("Готово") } },
        dismissButton = { TextButton(dismiss) { Text("Отмена") } })
}
