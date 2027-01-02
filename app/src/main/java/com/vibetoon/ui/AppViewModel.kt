package com.vibetoon.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vibetoon.data.ProjectRepository
import com.vibetoon.domain.project.NewProjectSpec
import com.vibetoon.domain.project.ProjectMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Экраны приложения. Два экрана, поэтому обходимся простым состоянием без navigation-compose. */
sealed interface Screen {
    data object Projects : Screen
    /** [psd] - пакет 13: PSD из импорта на экране проектов, загружается сразу после открытия нового проекта. */
    data class Editor(val id: String, val psd: android.net.Uri? = null, val element: String? = null) : Screen
}

/** Пакет 13: состояние импорта проекта для окна на экране проектов. */
sealed interface ImportUi {
    data object Busy : ImportUi
    data class Done(
        val id: String, val name: String, val missing: List<String>, val fontsRestored: Int,
        val fontsMissing: List<String>, val renamed: Boolean, val sourceVersion: Int,
        /** Пакет 28: приложение-источник (пусто - VibeToon) и что не перенесено. */
        val app: String = "", val notes: List<String> = emptyList()
    ) : ImportUi
    data class Failed(val message: String) : ImportUi
}

/** 2-й этап: долгая операция библиотеки элементов (упаковка, распаковка, проверка) и её ход (-1 - неизвестен). */
data class ElementBusy(val title: String, val progress: Float = -1f)

/** 2-й этап: итог операции с элементом для окна на экране элементов. */
sealed interface ElementResult {
    /** «Сделать элементом»: создан элемент и итог проверки целостности (расхождения показываются, не скрываются). */
    data class Made(val id: String, val name: String, val integrity: com.vibetoon.domain.element.Integrity,
                    val stats: com.vibetoon.domain.element.ElementStats, val absent: List<String>) : ElementResult
    data class Imported(val id: String, val name: String, val integrity: com.vibetoon.domain.element.Integrity,
                        val stats: com.vibetoon.domain.element.ElementStats, val renamed: Boolean) : ElementResult
    data class Failed(val message: String, val detail: List<String> = emptyList()) : ElementResult
}

/** Спринт 52: бюджет кэша превью экрана проектов (~40 карточек 480 px). */
private const val THUMB_BUDGET = 24L * 1024 * 1024

/** Список проектов и переход между экранами. Редактор живёт в [MainViewModel]. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ProjectRepository(app)

    private val _screen = MutableStateFlow<Screen>(Screen.Projects)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _projects = MutableStateFlow<List<ProjectMeta>>(emptyList())
    val projects: StateFlow<List<ProjectMeta>> = _projects.asStateFlow()

    private val _import = MutableStateFlow<ImportUi?>(null)
    /** Пакет 13: окно импорта (идёт / готово / ошибка); null - окна нет. */
    val importState: StateFlow<ImportUi?> = _import.asStateFlow()

    private val prefs = app.getSharedPreferences("vt_manager", android.content.Context.MODE_PRIVATE)
    private val starterMutex = kotlinx.coroutines.sync.Mutex()
    private val _starterId = MutableStateFlow(prefs.getString("starter_id", null))
    val starterId: StateFlow<String?> = _starterId.asStateFlow()
    val needsStarterRecovery: Boolean get() = prefs.contains("starter_id") && !prefs.getBoolean("starter_created", false)
    private val _sizes = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Размер каждого проекта на диске (байты) для сортировки и подписи на карточке. */
    val sizes: StateFlow<Map<String, Long>> = _sizes.asStateFlow()
    private val _folders = MutableStateFlow(prefs.getStringSet("folders", emptySet()).orEmpty().toSet())
    /** Папки, созданные пользователем (в том числе пустые). */
    val folders: StateFlow<Set<String>> = _folders.asStateFlow()
    private val _note = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Короткие сообщения о результате (очистка, импорт, экспорт) для строки-уведомления экрана проектов. */
    val note: kotlinx.coroutines.flow.SharedFlow<String> = _note

    private val _loaded = MutableStateFlow(false)
    /** Спринт 46: список проектов уже прочитан (до этого экран не показывает «Проектов пока нет» и не прячет баннер). */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _sort = MutableStateFlow(com.vibetoon.domain.project.ProjectSort.of(prefs.getString("sort", null)))
    /** Спринт 46: сортировка библиотеки (сохраняется). */
    val sort: StateFlow<com.vibetoon.domain.project.ProjectSort> = _sort.asStateFlow()
    private val _projectsList = MutableStateFlow(prefs.getBoolean("projects_list", false))
    /** Спринт 68 (аудит «Документ/Сцены/Файлы/Импорт/Экспорт»): вид списка проектов - сетка или компактный список (сохраняется). */
    val projectsList: StateFlow<Boolean> = _projectsList.asStateFlow()
    private val _order = MutableStateFlow(com.vibetoon.domain.project.ProjectListMath.decodeOrder(prefs.getString("manual_order", null)))
    /** Спринт 46: свой порядок проектов (перетаскивание карточек), id сверху вниз. */
    val manualOrder: StateFlow<List<String>> = _order.asStateFlow()

    private var refreshJob: kotlinx.coroutines.Job? = null
    /** Спринт 52: записи на диск экрана проектов (перенос, имя, удаление) идут по очереди, без гонок одного проекта. */
    private val diskLock = kotlinx.coroutines.sync.Mutex()

    // ---------------------------------------------------------------- 2-й этап: глобальная библиотека «Элементы»
    private val elementRepo = com.vibetoon.data.ElementRepository(app)
    private val _mainTab = MutableStateFlow(com.vibetoon.domain.element.MainTabs.of(prefs.getInt("main_tab", 0)))
    /** Вкладка главного экрана: «Проекты» или «Элементы» (сохраняется). */
    val mainTab: StateFlow<Int> = _mainTab.asStateFlow()
    private val _elements = MutableStateFlow<List<com.vibetoon.domain.element.ElementStore.Info>>(emptyList())
    val elements: StateFlow<List<com.vibetoon.domain.element.ElementStore.Info>> = _elements.asStateFlow()
    private val _elementsLoaded = MutableStateFlow(false)
    val elementsLoaded: StateFlow<Boolean> = _elementsLoaded.asStateFlow()
    private val _elementSort = MutableStateFlow(com.vibetoon.domain.element.ElementSort.of(prefs.getString("element_sort", null)))
    val elementSort: StateFlow<com.vibetoon.domain.element.ElementSort> = _elementSort.asStateFlow()
    private val _elementBusy = MutableStateFlow<ElementBusy?>(null)
    val elementBusy: StateFlow<ElementBusy?> = _elementBusy.asStateFlow()
    private val _elementResult = MutableStateFlow<ElementResult?>(null)
    val elementResult: StateFlow<ElementResult?> = _elementResult.asStateFlow()
    private val _shareFile = MutableStateFlow<File?>(null)
    /** Готовый .vtelem для системного «Поделиться» (экран открывает выбор приложения и сбрасывает). */
    val shareFile: StateFlow<File?> = _shareFile.asStateFlow()
    private var elementJob: kotlinx.coroutines.Job? = null

    private val thumbs = com.vibetoon.domain.perf.BudgetLru<String, androidx.compose.ui.graphics.ImageBitmap>(THUMB_BUDGET, { it.width.toLong() * it.height * 4L })

    // Спринт 41: init стоит ПОСЛЕ всех полей. Раньше он был выше _sizes/_folders/prefs, и refresh(), успевший
    // завершиться до их инициализации (быстрый диск, Dispatchers.Main.immediate), падал с NPE на _sizes.value.
    init {
        repo.cleanStaleImports()   // пакет 13: остатки прерванного импорта
        refresh()
        viewModelScope.launch(Dispatchers.IO) { runCatching { elementRepo.store.cleanStale() } }   // 2-й этап
        refreshElements()
    }

    fun setSort(s: com.vibetoon.domain.project.ProjectSort) {
        _sort.value = s
        prefs.edit().putString("sort", s.name).apply()
    }

    /** Спринт 68 (аудит): вид списка проектов - сетка (false) или список (true), сохраняется как сортировка. */
    fun setProjectsList(list: Boolean) {
        _projectsList.value = list
        prefs.edit().putBoolean("projects_list", list).apply()
    }

    /**
     * Перетаскивание карточек: [visible] - новый порядок проектов этого вида (папки или корня). Остальные проекты
     * сохраняют места; сортировка становится «Свой порядок».
     */
    fun reorder(visible: List<String>) {
        val base = _order.value.ifEmpty {
            com.vibetoon.domain.project.ProjectListMath.sort(_projects.value, _sort.value, _sizes.value).map { it.id }
        }
        val next = com.vibetoon.domain.project.ProjectListMath.mergeOrder(base, visible)
        _order.value = next
        prefs.edit().putString("manual_order", com.vibetoon.domain.project.ProjectListMath.encodeOrder(next)).apply()
        if (_sort.value != com.vibetoon.domain.project.ProjectSort.MANUAL) setSort(com.vibetoon.domain.project.ProjectSort.MANUAL)
    }

    fun refresh() {
        // спринт 52: несколько обновлений подряд (перенос + выход из редактора) - работает только последнее
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // спринт 46: список публикуется сразу, размеры (обход папок) - следом; прежний список не сбрасывается
            val list = withContext(Dispatchers.IO) { repo.list() }
            _projects.value = list
            _loaded.value = true
            val alive = list.mapTo(HashSet()) { it.id }
            if (_order.value.any { it !in alive }) {
                _order.value = com.vibetoon.domain.project.ProjectListMath.pruneOrder(_order.value, alive)
                prefs.edit().putString("manual_order", com.vibetoon.domain.project.ProjectListMath.encodeOrder(_order.value)).apply()
            }
            // спринт 52: размеры - из кэша по штампу файлов; обходятся только изменившиеся проекты
            _sizes.value = withContext(Dispatchers.IO) { list.associate { it.id to repo.sizeOf(it.id) } }
            thumbs.removeIf { k -> k.substringBefore(':') !in alive }
        }
    }

    fun addFolder(name: String) {
        val n = com.vibetoon.domain.project.ProjectListMath.cleanFolderName(name)
        if (n.isEmpty()) return
        _folders.value = _folders.value + n
        prefs.edit().putStringSet("folders", _folders.value).apply()
    }

    fun deleteFolder(name: String) {
        _folders.value = _folders.value - name
        prefs.edit().putStringSet("folders", _folders.value).apply()
        val ids = _projects.value.filter { it.folder == name }.map { it.id }
        if (ids.isEmpty()) return
        _projects.value = com.vibetoon.domain.project.ProjectListMath.withFolder(_projects.value, ids, "")   // спринт 52: сразу на экране
        viewModelScope.launch {
            diskLock.withLock { withContext(Dispatchers.IO) { ids.forEach { runCatching { repo.moveToFolder(it, "") } } } }
            refresh()
        }
    }

    fun moveToFolder(id: String, folder: String) = moveToFolder(listOf(id), folder)

    /** Спринт 46: несколько проектов в папку (выделение долгим нажатием или перетаскивание на карточку папки). */
    fun moveToFolder(ids: Collection<String>, folder: String) {
        if (ids.isEmpty()) return
        if (folder.isNotBlank() && folder !in _folders.value) addFolder(folder)
        // спринт 52: карточки переезжают сразу (раньше экран ждал полного чтения и перезаписи project.json каждого
        // проекта, повторного разбора JSON для списка и обхода папок всех проектов для размеров)
        _projects.value = com.vibetoon.domain.project.ProjectListMath.withFolder(_projects.value, ids, folder)
        _note.tryEmit(if (folder.isBlank()) "Проектов перенесено из папки: ${ids.size}" else "Проектов перенесено в «$folder»: ${ids.size}")
        val todo = ids.toList()
        viewModelScope.launch {
            val failed = diskLock.withLock { withContext(Dispatchers.IO) { todo.count { runCatching { repo.moveToFolder(it, folder) }.getOrNull() == null } } }
            if (failed > 0) _note.tryEmit("Не удалось перенести проектов: $failed")
            refresh()   // заголовки и размеры уже в кэше репозитория - без повторного чтения
        }
    }

    /** Спринт 46: удаление выделенных проектов (после подтверждения на экране). */
    fun deleteMany(ids: Collection<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val failed = diskLock.withLock { withContext(Dispatchers.IO) { ids.count { runCatching { repo.delete(it) }.isFailure } } }
            refresh()
            _note.tryEmit("Удалено проектов: ${ids.size - failed}")
            if (failed > 0) _note.tryEmit("Не удалось удалить проектов: $failed")
        }
    }

    /** Очистка кэша (волны звука, временные файлы) и осиротевших ассетов всех проектов. */
    fun cleanUp() {
        viewModelScope.launch {
            val (cache, orph) = withContext(Dispatchers.IO) { repo.clearCache() to repo.deleteOrphans() }
            refresh()
            _note.tryEmit("Очищено: кэш ${com.vibetoon.domain.project.ProjectListMath.sizeLabel(cache)}, лишних файлов ${orph.first} (${com.vibetoon.domain.project.ProjectListMath.sizeLabel(orph.second)})")
        }
    }

    fun exportBackup(id: String, uri: android.net.Uri) {
        viewModelScope.launch {
            // спринт 63: оборванная запись (нет места, отказ провайдера) не оставляет битый .tsproj - файл удаляется
            val cr = getApplication<Application>().contentResolver
            val outcome = withContext(Dispatchers.IO) {
                com.vibetoon.domain.project.SafeFiles.writeDocument(
                    open = { com.vibetoon.data.DocumentOut.open(cr, uri) },
                    cleanup = { com.vibetoon.data.DocumentOut.discard(cr, uri) }
                ) { repo.exportBackup(id, it) }
            }
            if (outcome != com.vibetoon.domain.project.SafeFiles.Outcome.OK) android.util.Log.w("VT/Backup", "project backup failed: project=$id outcome=$outcome")
            _note.tryEmit(com.vibetoon.domain.project.SaveRecovery.backupNote(outcome == com.vibetoon.domain.project.SafeFiles.Outcome.OK, saved = true,
                noSpace = outcome == com.vibetoon.domain.project.SafeFiles.Outcome.NO_SPACE))
        }
    }

    /**
     * Пакет 13: импорт проекта (.tsproj, .zip, project.json, PSD). Новый проект добавляется рядом с существующими
     * (они не меняются); окно результата предлагает открыть его или отменить импорт.
     */
    fun importBackup(uri: android.net.Uri) {
        if (_import.value == ImportUi.Busy) return
        _import.value = ImportUi.Busy
        viewModelScope.launch {
            val cr = getApplication<Application>().contentResolver
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val names = repo.list().map { it.name }
                    repo.importProject({
                        cr.openInputStream(uri) ?: throw com.vibetoon.domain.project.ProjectArchive.ImportException(com.vibetoon.domain.project.ProjectArchive.Reason.READ_FAILED)
                    }, names, displayName(uri))
                }
            }
            refresh()
            result.onSuccess { r ->
                when (r) {
                    is ProjectRepository.Imported.Project -> {
                        val rep = r.report
                        if (rep.data.meta.folder.isNotBlank()) addFolder(rep.data.meta.folder)   // папка проекта появляется в менеджере
                        _import.value = ImportUi.Done(rep.data.meta.id, rep.data.meta.name, rep.missing, rep.fontsRestored, rep.fontsMissing, rep.renamed, rep.sourceVersion, rep.app, rep.notes)
                    }
                    is ProjectRepository.Imported.Psd -> {
                        // PSD: новый проект размером с PSD (не больше 4096 по длинной стороне), слои загрузятся в редакторе
                        val name = displayName(uri).substringBeforeLast('.').ifBlank { "PSD" }
                        val (w, h) = com.vibetoon.domain.project.ProjectArchive.psdCanvas(r.width, r.height)
                        val meta = withContext(Dispatchers.IO) {
                            repo.create(NewProjectSpec(com.vibetoon.domain.project.ProjectArchive.uniqueName(name, _projects.value.map { it.name }), w, h, 24, 0xFFFFFFFFL))
                        }
                        _import.value = null
                        _note.tryEmit("PSD откроется в новом проекте: слои загружаются")
                        _screen.value = Screen.Editor(meta.id, uri)
                    }
                }
            }.onFailure { t ->
                android.util.Log.w("VT/Import", "project import failed", t)
                val msg = (t as? com.vibetoon.domain.project.ProjectArchive.ImportException)?.text
                    ?: if (t is OutOfMemoryError) com.vibetoon.domain.project.ProjectArchive.Reason.TOO_LARGE.message
                    else com.vibetoon.domain.project.ProjectArchive.Reason.READ_FAILED.message
                _import.value = ImportUi.Failed(msg)
            }
        }
    }

    /** Открыть только что импортированный проект. */
    fun openImported(id: String) { _import.value = null; open(id) }

    /** Отменить импорт: импортированный проект удаляется целиком, остальные не затрагиваются. */
    fun undoImport(id: String) {
        _import.value = null
        viewModelScope.launch {
            // спринт 63: под общей блокировкой диска, ошибка удаления не роняет корутину
            diskLock.withLock { withContext(Dispatchers.IO) { runCatching { repo.delete(id) }.onFailure { android.util.Log.w("VT/Import", "undo import failed: project=$id", it) } } }
            refresh()
            _note.tryEmit("Импорт отменён: проект удалён")
        }
    }

    fun dismissImport() { if (_import.value != ImportUi.Busy) _import.value = null }

    private fun displayName(uri: android.net.Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "PSD"

    fun open(id: String) {
        // спринт 52: редактору - память; на экране проектов остаётся четверть кэша превью (последние карточки)
        thumbs.resize(THUMB_BUDGET / 4)
        // спринт 52: перенос в папку пишется в фоне - редактор читает проект, когда запись закончена (иначе его
        // сохранение вернуло бы прежнюю папку). Обычно очередь пуста, и проект открывается без ожидания.
        if (!diskLock.isLocked) { _screen.value = Screen.Editor(id); return }
        viewModelScope.launch {
            diskLock.withLock { }
            _screen.value = Screen.Editor(id)
        }
    }

    /** Спринт 56: открыть проект из уведомления/окна итога экспорта, если он ещё есть (могли удалить). */
    fun openIfExists(id: String) {
        if (_screen.value is Screen.Editor) return
        if (repo.thumbnailFile(id).parentFile?.isDirectory == true) open(id)
    }

    fun goProjects() {
        // превью закрытого проекта переснято при выходе - старое не показываем
        (_screen.value as? Screen.Editor)?.id?.let { id -> thumbs.removeIf { it.substringBefore(':') == id } }
        thumbs.resize(THUMB_BUDGET)
        _screen.value = Screen.Projects
        refresh()
        refreshElements()   // 2-й этап: превью и состав элемента после правки в редакторе
    }

    /**
     * Спринт 52: декодированные превью карточек и папок (ключ «id:updatedAt:sample»). Раньше превью декодировалось с диска
     * при каждом появлении карточки - перенос в папку и обратно, открытие папки, возврат из редактора.
     */
    fun cachedThumb(key: String): androidx.compose.ui.graphics.ImageBitmap? = thumbs.get(key)
    fun putThumb(key: String, bmp: androidx.compose.ui.graphics.ImageBitmap) { thumbs.put(key, bmp) }

    /** onTrimMemory: превью отдают память (фон или нехватка - всё, умеренная нехватка - половину). */
    fun onTrimMemory(level: Int) {
        thumbs.resize(com.vibetoon.domain.perf.CellCachePolicy.trimmedBudget(thumbs.budgetBytes, level))
    }

    /** Возврат на передний план: прежний бюджет превью. */
    fun restoreCaches() { if (_screen.value is Screen.Projects) thumbs.resize(THUMB_BUDGET) }

    /** Создаёт проект с заданными параметрами и сразу открывает рабочий экран. */
    fun create(spec: NewProjectSpec) {
        // 0.5.6: двойной «Создать» не создаёт два проекта; флаг снимается всегда (ошибка, отмена) - экран не залипает
        if (!creating.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val meta = withContext(Dispatchers.IO) { repo.create(spec) }
                open(meta.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                _note.tryEmit("Не удалось создать проект")
            } finally {
                creating.set(false)
            }
        }
    }
    private val creating = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Создание идемпотентно и сериализовано: повторный запуск не перезаписывает правки пользователя. */
    private suspend fun starterProject(): ProjectMeta = starterMutex.withLock {
        val id = prefs.getString("starter_id", null) ?: java.util.UUID.randomUUID().toString().take(8).also {
            prefs.edit().putString("starter_id", it).commit()
        }
        val meta = withContext(Dispatchers.IO) { repo.createStarter(id) }
        prefs.edit().putBoolean("starter_created", true).apply()
        _starterId.value = meta.id
        meta
    }

    fun ensureStarterProject() {
        viewModelScope.launch {
            runCatching { starterProject() }.onSuccess { refresh() }
                .onFailure { _note.tryEmit("Не удалось создать учебный проект") }
        }
    }

    /** Открывает существующий учебный проект и запускает подсказки; если он удалён, создаёт новый. */
    fun startLesson(session: com.vibetoon.ui.shell.Coach.Session) {
        viewModelScope.launch {
            runCatching { starterProject() }.onSuccess { meta ->
                com.vibetoon.ui.shell.Coach.start(session)
                open(meta.id)
            }.onFailure { _note.tryEmit("Не удалось создать учебный проект") }
        }
    }

    // спринт 61: ошибки диска (нет места, файл занят, повреждённый project.json) - сообщение, а не вылет приложения;
    // операции идут под тем же замком диска, что и перенос в папку (без гонки записи заголовка)
    fun rename(id: String, name: String) {
        val clean = com.vibetoon.domain.project.ProjectListMath.cleanProjectName(name)
        if (clean.isEmpty()) { _note.tryEmit("Имя проекта не может быть пустым"); return }
        viewModelScope.launch {
            val ok = diskLock.withLock { withContext(Dispatchers.IO) { runCatching { repo.rename(id, clean) }.isSuccess } }
            if (!ok) _note.tryEmit("Не удалось переименовать проект")
            refresh()
        }
    }

    fun duplicate(id: String) {
        viewModelScope.launch {
            val copy = diskLock.withLock { withContext(Dispatchers.IO) { runCatching { repo.duplicate(id) }.getOrNull() } }
            if (copy == null) _note.tryEmit("Не удалось создать копию проекта")
            refresh()
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val ok = diskLock.withLock { withContext(Dispatchers.IO) { runCatching { repo.delete(id) }.isSuccess } }
            if (!ok) _note.tryEmit("Не удалось удалить проект")
            refresh()
        }
    }

    fun thumbnailFile(id: String): File = repo.thumbnailFile(id)

    // ---------------------------------------------------------------- 2-й этап: библиотека «Элементы»

    fun setMainTab(tab: Int) {
        val t = com.vibetoon.domain.element.MainTabs.of(tab)
        _mainTab.value = t
        prefs.edit().putInt("main_tab", t).apply()
        if (t == com.vibetoon.domain.element.MainTabs.ELEMENTS) refreshElements()
    }

    fun setElementSort(s: com.vibetoon.domain.element.ElementSort) {
        _elementSort.value = s
        prefs.edit().putString("element_sort", s.name).apply()
    }

    fun refreshElements() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { elementRepo.store.list() }.getOrDefault(emptyList()) }
            _elements.value = list
            _elementsLoaded.value = true
            fillElementPreviews()
        }
    }

    /** 0.8.32: элементы без превью или с устаревшим превью - дорисовываются в фоне по одному (неудачная попытка - не чаще раза за запуск). */
    private val previewTried = java.util.Collections.synchronizedSet(HashSet<String>())
    private var previewJob: kotlinx.coroutines.Job? = null
    private fun fillElementPreviews() {
        if (previewJob?.isActive == true) return
        previewJob = viewModelScope.launch {
            val ids = withContext(Dispatchers.IO) { runCatching { elementRepo.store.staleIds() }.getOrDefault(emptyList()) }.filter { previewTried.add(it) }
            if (ids.isEmpty()) return@launch
            var any = false
            for (id in ids) {
                val ok = withContext(Dispatchers.IO) { runCatching { elementRepo.store.ensurePreview(id) }.getOrDefault(false) }
                any = any || ok
                if (ok) previewTried.remove(id)   // удалось - снова устаревшее (после правки) дорисуется; не удалось - не повторяем до перезапуска
            }
            if (any) _elements.value = withContext(Dispatchers.IO) { runCatching { elementRepo.store.list() }.getOrDefault(_elements.value) }
        }
    }

    fun dismissElementResult() { _elementResult.value = null }
    fun consumeShare() { _shareFile.value = null }

    private fun newElementId() = com.vibetoon.domain.element.ElementIds.newId(java.util.UUID.randomUUID().toString())

    /** Операция с ходом: одна за раз; ошибки - понятное сообщение (диск, повреждённый архив, версия). */
    private fun elementTask(title: String, block: suspend (com.vibetoon.domain.element.ElementProgress) -> Unit) {
        if (elementJob?.isActive == true) return
        _elementBusy.value = ElementBusy(title)
        elementJob = viewModelScope.launch {
            // ход публикуется не чаще чем на 1 % - без лишних перерисовок и объектов
            var last = -1
            val progress = com.vibetoon.domain.element.ElementProgress { done, total ->
                if (total > 0) {
                    val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                    if (pct != last) { last = pct; _elementBusy.value = ElementBusy(title, pct / 100f) }
                }
            }
            try {
                block(progress)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w("VT/Element", "element task failed: $title", t)
                val ee = t as? com.vibetoon.domain.element.ElementArchive.ElementException
                _elementResult.value = ElementResult.Failed(
                    ee?.reason?.message ?: if (t is OutOfMemoryError) com.vibetoon.domain.element.ElementArchive.Reason.TOO_LARGE.message
                        else com.vibetoon.domain.element.ElementArchive.Reason.READ_FAILED.message,
                    ee?.detail.orEmpty()
                )
            } finally {
                _elementBusy.value = null
                refreshElements()
            }
        }
    }

    /** Новый пустой элемент: холст, fps и фон - как у нового проекта; сразу открывается в редакторе. */
    fun createElement(spec: NewProjectSpec) {
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) {
                runCatching {
                    val now = System.currentTimeMillis()
                    val names = elementRepo.store.names()
                    elementRepo.store.create(ProjectMeta(id = newElementId(),
                        name = com.vibetoon.domain.project.ProjectArchive.uniqueName(spec.name.ifBlank { com.vibetoon.ui.i18n.defaultName(getApplication(), "Элемент") }, names),
                        width = spec.width, height = spec.height, fps = com.vibetoon.domain.anim.FrameRates.clamp(spec.fps),
                        background = spec.background, createdAt = now, updatedAt = now))
                }.getOrNull()
            }
            if (meta == null) _note.tryEmit("Не удалось создать элемент") else { refreshElements(); open(meta.id) }
        }
    }

    /** «Сделать элементом»: копия проекта в библиотеку; исходный проект не меняется. Итог - с проверкой целостности. */
    fun makeElement(projectId: String) {
        val name = _projects.value.firstOrNull { it.id == projectId }?.name ?: "Элемент"
        elementTask("Создание элемента…") {
            val (made, absent) = diskLock.withLock {
                withContext(Dispatchers.IO) {
                    val dir = repo.projectDir(projectId)
                    val absent = elementRepo.store.absentInProject(dir)
                    elementRepo.store.fromProject(dir, newElementId(), name, System.currentTimeMillis()) to absent
                }
            }
            _elementResult.value = ElementResult.Made(made.meta.id, made.meta.name, made.integrity, made.actual, absent)
        }
    }

    fun renameElement(id: String, name: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { elementRepo.store.rename(id, name) }.getOrNull() != null }
            if (!ok) _note.tryEmit("Не удалось переименовать элемент")
            refreshElements()
        }
    }

    fun duplicateElement(id: String) {
        elementTask("Копирование элемента…") {
            withContext(Dispatchers.IO) { elementRepo.store.duplicate(id, newElementId(), com.vibetoon.ui.i18n.defaultName(getApplication(), "(копия)")) }
        }
    }

    fun deleteElement(id: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { elementRepo.store.delete(id) }.isSuccess }
            if (!ok) _note.tryEmit("Не удалось удалить элемент")
            refreshElements()
        }
    }

    /** Экспорт .vtelem в выбранный файл (потоком, с ходом); оборванная запись не оставляет битый файл. */
    fun exportElement(id: String, uri: android.net.Uri) {
        val cr = getApplication<Application>().contentResolver
        elementTask("Упаковка элемента…") { progress ->
            val outcome = withContext(Dispatchers.IO) {
                com.vibetoon.domain.project.SafeFiles.writeDocument(
                    open = { com.vibetoon.data.DocumentOut.open(cr, uri) },
                    cleanup = { com.vibetoon.data.DocumentOut.discard(cr, uri) }
                ) { elementRepo.store.export(id, com.vibetoon.BuildConfig.VERSION_NAME, it, progress) }
            }
            _note.tryEmit(when (outcome) {
                com.vibetoon.domain.project.SafeFiles.Outcome.OK -> "Элемент сохранён (.vtelem)"
                com.vibetoon.domain.project.SafeFiles.Outcome.NO_SPACE -> com.vibetoon.domain.element.ElementArchive.Reason.NO_SPACE.message
                else -> "Не удалось сохранить элемент"
            })
        }
    }

    /** «Поделиться»: .vtelem во временной папке и системный выбор приложения. */
    fun shareElement(id: String) {
        val name = _elements.value.firstOrNull { it.meta.id == id }?.meta?.name ?: "element"
        elementTask("Упаковка элемента…") { progress ->
            val file = withContext(Dispatchers.IO) {
                val dir = File(getApplication<Application>().cacheDir, "elements_share").apply { deleteRecursively(); mkdirs() }
                val f = File(dir, com.vibetoon.domain.element.ElementArchive.fileName(name))
                try {
                    f.outputStream().use { elementRepo.store.export(id, com.vibetoon.BuildConfig.VERSION_NAME, it, progress) }
                } catch (t: Throwable) { f.delete(); throw t }
                f
            }
            _shareFile.value = file
        }
    }

    /** Импорт .vtelem (кнопка или открытие файла из другого приложения): копия во временный файл, проверка, распаковка. */
    fun importElement(uri: android.net.Uri) {
        setMainTab(com.vibetoon.domain.element.MainTabs.ELEMENTS)
        val cr = getApplication<Application>().contentResolver
        elementTask("Импорт элемента…") { progress ->
            val r = withContext(Dispatchers.IO) {
                val tmp = elementRepo.tempFile("import_${System.nanoTime()}.vtelem")
                try {
                    val input = runCatching { cr.openInputStream(uri) }.getOrNull()
                        ?: throw com.vibetoon.domain.element.ElementArchive.ElementException(com.vibetoon.domain.element.ElementArchive.Reason.READ_FAILED)
                    try {
                        input.use { i -> tmp.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                    } catch (e: java.io.IOException) {
                        throw com.vibetoon.domain.element.ElementArchive.ElementException(
                            if (com.vibetoon.domain.project.ProjectArchive.isNoSpace(e)) com.vibetoon.domain.element.ElementArchive.Reason.NO_SPACE
                            else com.vibetoon.domain.element.ElementArchive.Reason.READ_FAILED, e)
                    }
                    elementRepo.store.import(tmp, newElementId(), System.currentTimeMillis(), progress)
                } finally { tmp.delete() }
            }
            _elementResult.value = ElementResult.Imported(r.meta.id, r.meta.name, r.integrity, r.stats, r.renamed)
        }
    }

    /** «Вставить в проект» из библиотеки: проект открывается, элемент вставляется одной записью Undo. */
    fun insertElementInto(projectId: String, elementId: String) {
        thumbs.resize(THUMB_BUDGET / 4)
        _screen.value = Screen.Editor(projectId, element = elementId)
    }

    fun elementThumbFile(id: String): File = File(elementRepo.store.dir(id), "thumbnail.png")
}
