package com.vibetoon.ui.projects

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibetoon.domain.element.ElementListMath
import com.vibetoon.domain.element.ElementSort
import com.vibetoon.domain.element.ElementStore
import com.vibetoon.domain.project.ProjectMeta
import com.vibetoon.ui.AppViewModel
import com.vibetoon.ui.ElementResult
import com.vibetoon.ui.i18n.L
import com.vibetoon.ui.i18n.Text
import com.vibetoon.ui.motion.AlertDialog
import com.vibetoon.ui.motion.DropdownMenu

/** Раздел «Элементы»: создать, импорт .vtelem, поиск, сортировка и карточки с меню. */
@Composable
internal fun ElementsPane(app: AppViewModel, projects: List<ProjectMeta>) {
    val all by app.elements.collectAsStateWithLifecycle()
    val loaded by app.elementsLoaded.collectAsStateWithLifecycle()
    val sort by app.elementSort.collectAsStateWithLifecycle()
    val busy by app.elementBusy.collectAsStateWithLifecycle()
    val result by app.elementResult.collectAsStateWithLifecycle()
    val share by app.shareFile.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleting by remember { mutableStateOf<ProjectMeta?>(null) }
    var inserting by remember { mutableStateOf<ProjectMeta?>(null) }
    var exportFor by remember { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lang = com.vibetoon.ui.theme.LocalAppSettings.current?.effectiveLang
    val shown = remember(all, query, sort, lang) {
        ElementListMath.visible(all, query, sort, { it.meta }, { it.bytes }) { com.vibetoon.ui.i18n.translate(ctx, lang, it) }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.importElement(uri)
    }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument(com.vibetoon.domain.element.ElementArchive.MIME)) { uri ->
        val id = exportFor
        if (uri != null && id != null) app.exportElement(id, uri)
        exportFor = null
    }
    // готовый .vtelem - системный выбор приложения («Поделиться»)
    LaunchedEffect(share) {
        val f = share ?: return@LaunchedEffect
        app.consumeShare()
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = com.vibetoon.domain.element.ElementArchive.MIME
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(android.content.Intent.createChooser(send, f.nameWithoutExtension))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 640.dp
        val gutter = when {
            maxWidth > 1000.dp -> maxWidth * 0.065f
            compact -> 16.dp
            else -> 28.dp
        }
        Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
            val actions: @Composable () -> Unit = {
                GalleryButton("Импорт", { importLauncher.launch(arrayOf("*/*")) }, primary = false, icon = Icons.Default.Download)
                GalleryButton("Создать элемент", { showNew = true }, icon = Icons.Default.Add)
            }
            if (compact) {
                Text("Библиотека элементов", Modifier.padding(top = 22.dp, bottom = 12.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions() }
            } else Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Библиотека элементов", Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                actions()
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                GallerySearch(query, { query = it }, Modifier.weight(1f), hint = "Поиск элементов")
                Box {
                    IconButton(onClick = { sortMenu = true }, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.SwapVert, L("Сортировка")) }
                    DropdownMenu(sortMenu, { sortMenu = false }, modifier = Modifier.widthIn(min = 240.dp, max = 300.dp)) {
                        com.vibetoon.ui.shell.StudioMenuHeading("Сортировка")
                        for (s in ElementSort.entries) com.vibetoon.ui.shell.StudioMenuItem(s.label, selected = sort == s) {
                            app.setElementSort(s); sortMenu = false
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (compact) 220.dp else 260.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.weight(1f)
            ) {
                if (!loaded) item(span = { GridItemSpan(maxLineSpan) }, key = "el_loading", contentType = "loading") {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                } else if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "el_empty", contentType = "empty") {
                    ElementLibraryEmptyState(
                        searching = query.isNotBlank(),
                        onClearSearch = { query = "" },
                        onCreate = { showNew = true }
                    )
                } else item(span = { GridItemSpan(maxLineSpan) }, key = "el_hint", contentType = "hint") {
                    com.vibetoon.ui.shell.StudioHint("Сохраняйте персонажей и объекты здесь, чтобы использовать их в разных проектах.")
                }
                items(shown, key = { it.meta.id }, contentType = { "element" }) { e ->
                    ElementCard(e, app, onEdit = { app.open(e.meta.id) }, onInsert = { inserting = e.meta },
                        onExport = { exportFor = e.meta.id; exportLauncher.launch(com.vibetoon.domain.element.ElementArchive.fileName(e.meta.name)) },
                        onShare = { app.shareElement(e.meta.id) }, onRename = { renaming = e.meta },
                        onDuplicate = { app.duplicateElement(e.meta.id) }, onDelete = { deleting = e.meta })
                }
            }
        }
    }

    busy?.let { b ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(b.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (b.progress < 0f) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { b.progress }, modifier = Modifier.fillMaxWidth())
                    Text("Работа идёт в фоне. Проекты и другие элементы не меняются.", fontSize = 13.sp)
                }
            },
            confirmButton = {}
        )
    }
    result?.let { r -> ElementResultDialog(r, app) }
    if (showNew) {
        NewProjectSheet(
            defaultName = L("Элемент") + " ${all.size + 1}",
            title = "Создать элемент",
            onDismiss = { showNew = false },
            onCreate = { spec -> showNew = false; app.createElement(spec) }
        )
    }
    renaming?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Переименовать элемент") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton({ app.renameElement(m.id, text.trim()); renaming = null }, enabled = text.isNotBlank()) { Text("Сохранить") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Отмена") } }
        )
    }
    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Удалить элемент?") },
            text = { Text(L("«${m.name}» будет удалён из библиотеки. Проекты, куда он уже вставлен, не изменятся.")) },
            confirmButton = { TextButton({ app.deleteElement(m.id); deleting = null }) { Text("Удалить", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Отмена") } }
        )
    }
    inserting?.let { m ->
        AlertDialog(
            onDismissRequest = { inserting = null },
            title = { Text("Вставить в проект") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (projects.isEmpty()) Text("Проектов пока нет", fontSize = 13.sp)
                    for (p in projects) TextButton({ inserting = null; app.insertElementInto(p.id, m.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text(p.name, Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ inserting = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun ElementLibraryEmptyState(searching: Boolean, onClearSearch: () -> Unit, onCreate: () -> Unit) {
    val title = if (searching) "Ничего не найдено" else "Элементов пока нет"
    val description = if (searching) {
        "Попробуйте изменить поисковый запрос."
    } else {
        "Сохраняйте персонажей и объекты здесь, чтобы использовать их в разных проектах."
    }
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            com.vibetoon.ui.shell.StudioEmptyState(Icons.Default.Layers, title, description)
            TextButton(onClick = if (searching) onClearSearch else onCreate) {
                Text(if (searching) "Сбросить поиск" else "Создать элемент")
            }
        }
    }
}

/** Итог «Сделать элементом» / импорта: состав и проверка целостности. Расхождения показываются полностью. */
@Composable
private fun ElementResultDialog(r: ElementResult, app: AppViewModel) {
    when (r) {
        is ElementResult.Failed -> AlertDialog(
            onDismissRequest = { app.dismissElementResult() },
            title = { Text("Операция не выполнена") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(L(r.message))
                    if (r.detail.isNotEmpty()) Text(r.detail.take(8).joinToString("\n") + if (r.detail.size > 8) "\n…" else "", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    Text("Проекты и библиотека не изменены.", fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton({ app.dismissElementResult() }) { Text("Закрыть") } }
        )
        is ElementResult.Made, is ElementResult.Imported -> {
            val made = r is ElementResult.Made
            val id = if (r is ElementResult.Made) r.id else (r as ElementResult.Imported).id
            val name = if (r is ElementResult.Made) r.name else (r as ElementResult.Imported).name
            val integrity = if (r is ElementResult.Made) r.integrity else (r as ElementResult.Imported).integrity
            val stats = if (r is ElementResult.Made) r.stats else (r as ElementResult.Imported).stats
            AlertDialog(
                onDismissRequest = { app.dismissElementResult() },
                title = { Text(if (made) "Элемент создан" else "Элемент импортирован") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text("«$name»", fontWeight = FontWeight.Bold)
                        if (made) Text("Исходный проект не изменён: элемент - его копия.", fontSize = 13.sp)
                        if (r is ElementResult.Imported && r.renamed) Text("Элемент с таким именем уже есть - импортированный назван по-другому.", fontSize = 13.sp)
                        val parts = ArrayList<String>()
                        for ((k, v) in stats.fields()) if (v > 0) parts += L(k) + ": " + v
                        Text(parts.joinToString(" · "), fontSize = 12.sp)
                        if (integrity.ok) Text("Проверка целостности пройдена: все слои, группы, сетки, контроллеры, группы физики и текстуры на месте.", fontSize = 13.sp)
                        else {
                            Text("Проверка целостности: есть расхождения", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            for (m in integrity.mismatches) Text(L(m.field) + ": " + L("ожидалось ${m.expected}, получено ${m.actual}"), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                            if (integrity.missingTextures.isNotEmpty()) {
                                Text(L("Нет текстур: ${integrity.missingTextures.size}"), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                Text(integrity.missingTextures.take(6).joinToString("\n") { it.substringAfterLast('/') } + if (integrity.missingTextures.size > 6) "\n…" else "",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                            }
                        }
                        if (r is ElementResult.Made && r.absent.isNotEmpty())
                            Text(L("В исходном проекте не было файлов: ${r.absent.size}. Эти слои пустые и в проекте."), fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f))
                    }
                },
                confirmButton = { TextButton({ app.dismissElementResult(); app.open(id) }) { Text("Редактировать") } },
                dismissButton = { TextButton({ app.dismissElementResult() }) { Text("Закрыть") } }
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ElementCard(
    e: ElementStore.Info, app: AppViewModel,
    onEdit: () -> Unit, onInsert: () -> Unit, onExport: () -> Unit, onShare: () -> Unit,
    onRename: () -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val thumb = rememberElementThumb(app, e.meta, e.previewStamp)
    val (layers, controllers, physics) = ElementListMath.summary(e.stats)
    val summary = L("Слоёв: $layers") + " · " + L("Контроллеров: $controllers") + " · " + L("Физики: $physics")
    val size = remember(e.bytes) { com.vibetoon.domain.project.ProjectListMath.sizeLabel(e.bytes) }
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onEdit, onLongClick = { menu = true }),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.19f))
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            if (thumb != null) Image(thumb, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Default.Layers, L("Нет превью"), Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(e.meta.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(summary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp)) { Icon(Icons.Default.MoreVert, L("Действия")) }
                DropdownMenu(menu, { menu = false }) {
                    com.vibetoon.ui.shell.StudioMenuItem("Редактировать", icon = Icons.Default.Edit) { menu = false; onEdit() }
                    com.vibetoon.ui.shell.StudioMenuItem("Вставить в проект", icon = Icons.Default.Add) { menu = false; onInsert() }
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    com.vibetoon.ui.shell.StudioMenuItem("Экспорт (.vtelem)", icon = Icons.Default.Upload) { menu = false; onExport() }
                    com.vibetoon.ui.shell.StudioMenuItem("Поделиться (.vtelem)", icon = Icons.Default.Share) { menu = false; onShare() }
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    com.vibetoon.ui.shell.StudioMenuItem("Переименовать", icon = Icons.Default.Edit) { menu = false; onRename() }
                    com.vibetoon.ui.shell.StudioMenuItem("Дублировать", icon = Icons.Default.ContentCopy) { menu = false; onDuplicate() }
                    com.vibetoon.ui.shell.StudioMenuItem("Удалить", icon = Icons.Default.Delete) { menu = false; onDelete() }
                }
            }
        }
    }
}

/** Превью элемента: декодируется на IO, кэш - общий с превью проектов. */
@Composable
internal fun rememberElementThumb(app: AppViewModel, m: ProjectMeta, previewStamp: Long = 0L): androidx.compose.ui.graphics.ImageBitmap? {
    // 0.8.32: в ключе - время файла превью: дорисованное в фоне превью сразу заменяет «Нет превью»
    val key = "${m.id}:${m.updatedAt}:$previewStamp:1"
    var thumbnail by remember(key, app) { mutableStateOf(app.cachedThumb(key)) }
    LaunchedEffect(key, app) {
        if (thumbnail != null) return@LaunchedEffect
        thumbnail = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val f = app.elementThumbFile(m.id)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.also { it.prepareToDraw() }?.asImageBitmap() else null
            }.getOrNull()
        }?.also { app.putThumb(key, it) }
    }
    return thumbnail
}
