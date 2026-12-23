package com.vibetoon.domain.anim

/**
 * 0.8.15 (Бета): ключи 2D-контроллеров на таймлайне по полным правилам ключей - выделение (один, несколько), удаление,
 * перенос по кадрам, кривые перехода; цвета меток контроллеров и папки (как в Live2D). Чистый Kotlin без Android:
 * всё проверяется юнит-тестами, ViewModel только вызывает эти функции (одна запись Undo на действие).
 */

/** Ключ оси контроллера на таймлайне: контроллер [pad], ось [axis] (0 - X, 1 - Y), кадр [frame]. */
data class PadKeyRef(val pad: Int, val axis: Int, val frame: Int)

/** 0.8.15: папка контроллеров (например «Глаза»): имя и цветная метка. Входит в Undo и «.tsproj» («paramFolders»). */
data class ParamFolder(val id: Int, val name: String, val color: Int = 0)

/** 0.8.15: палитра меток контроллеров (ключи на таймлайне, точка у имени, папки). */
object PadColors {
    const val PURPLE = 0xFF8E24AA.toInt()
    const val TEAL = 0xFF00897B.toInt()
    const val BLUE = 0xFF1E88E5.toInt()
    const val ORANGE = 0xFFF4511E.toInt()
    const val RED = 0xFFE53935.toInt()
    const val GREEN = 0xFF43A047.toInt()
    const val AMBER = 0xFFFFB300.toInt()
    const val PINK = 0xFFD81B60.toInt()
    const val BROWN = 0xFF6D4C41.toInt()
    const val GREY = 0xFF757575.toInt()

    val PALETTE: IntArray = intArrayOf(PURPLE, BLUE, TEAL, ORANGE, RED, GREEN, AMBER, PINK, BROWN, GREY)

    /** Цвет набора: рот и гласные - фиолетовый (как в Live2D), глаз - синий, ползунок - оранжевый, свой 2D - бирюзовый. */
    fun forPreset(p: PadPreset): Int = when (p) {
        PadPreset.MOUTH, PadPreset.VOWELS -> PURPLE
        PadPreset.EYEBALL -> BLUE
        PadPreset.SLIDER, PadPreset.SLIDER_CENTER -> ORANGE
        PadPreset.CUSTOM -> TEAL
    }

    /** Цвет контроллера: свой или (у старых проектов, цвет 0) из палитры по номеру - у соседних разные цвета. */
    fun of(p: ParamPad): Int = if (p.color != 0) p.color else PALETTE[Math.floorMod(p.id, PALETTE.size)]

    /** Только непрозрачные цвета палитры или 0 (повреждённый файл не даёт прозрачных меток). */
    fun clean(c: Int): Int = if (c == 0) 0 else c or 0xFF000000.toInt()
}

object PadKeyEdit {
    /** Ключи контроллера [pad] на кадре [frame]: [axis] -1 - обе оси (строка контроллера), 0/1 - одна ось. */
    fun refsAt(pads: List<ParamPad>, pad: Int, frame: Int, axis: Int = -1): Set<PadKeyRef> {
        val p = pads.firstOrNull { it.id == pad } ?: return emptySet()
        val out = LinkedHashSet<PadKeyRef>(2)
        if (axis != 1 && p.x.keyAt(frame) != null) out += PadKeyRef(pad, 0, frame)
        if (axis != 0 && p.y.divisions > 0 && p.y.keyAt(frame) != null) out += PadKeyRef(pad, 1, frame)
        return out
    }

    /** Все ключи контроллера (или одной оси) - «Выбрать все ключи контроллера». */
    fun allOf(p: ParamPad, axis: Int = -1): Set<PadKeyRef> {
        val out = LinkedHashSet<PadKeyRef>()
        if (axis != 1) for (k in p.x.keys) out += PadKeyRef(p.id, 0, k.frame)
        if (axis != 0 && p.y.divisions > 0) for (k in p.y.keys) out += PadKeyRef(p.id, 1, k.frame)
        return out
    }

    /**
     * 0.8.35: «Все ключи контроллера» - все ключи контроллеров, чьи ключи сейчас выделены ([sel]); выделения нет - активного
     * ([active]). Раньше кнопка брала только АКТИВНЫЙ контроллер: долгое нажатие на ключ другого контроллера выделяло
     * его ключ, но не делало его активным - кнопка выбирала ключи чужого контроллера, а у контроллера без ключей
     * выделение становилось пустым и строка действий 2D пропадала (выглядело как «окно таймлайна закрылось»).
     * Выделенные ключи всегда остаются в результате: с одного ключа выделение только растёт, но не пустеет.
     */
    fun allOfSelection(pads: List<ParamPad>, sel: Set<PadKeyRef>, active: Int): Set<PadKeyRef> {
        val ids = LinkedHashSet<Int>()
        for (r in sel) ids += r.pad
        if (ids.isEmpty()) ids += active
        val out = LinkedHashSet<PadKeyRef>(sel)
        for (id in ids) pads.firstOrNull { it.id == id }?.let { out += allOf(it) }
        return prune(pads, out)
    }

    /** Только существующие ключи (после Undo, удаления контроллера, смены осей выделение не указывает в пустоту). */
    fun prune(pads: List<ParamPad>, sel: Set<PadKeyRef>): Set<PadKeyRef> {
        if (sel.isEmpty()) return sel
        val keep = sel.filterTo(LinkedHashSet()) { r -> axisOf(pads, r)?.keyAt(r.frame) != null }
        return if (keep.size == sel.size) sel else keep
    }

    private fun axisOf(pads: List<ParamPad>, r: PadKeyRef): PadAxis? {
        val p = pads.firstOrNull { it.id == r.pad } ?: return null
        return if (r.axis == 0) p.x else if (r.axis == 1 && p.y.divisions > 0) p.y else null
    }

    /**
     * Тап по ключу строки: [hit] - ключи под пальцем (одна ось или обе), [additive] - режим «Несколько» (добавить или
     * снять); иначе выбирается только [hit], а повторный тап по уже выделенному снимает выделение.
     */
    fun tap(sel: Set<PadKeyRef>, hit: Set<PadKeyRef>, additive: Boolean): Set<PadKeyRef> {
        if (hit.isEmpty()) return if (additive) sel else emptySet()
        val all = sel.containsAll(hit)
        return when {
            additive && all -> sel - hit
            additive -> sel + hit
            all && sel.size == hit.size -> emptySet()
            else -> hit
        }
    }

    /**
     * 0.8.40: долгое нажатие по ключу на главной строке «2D», строке контроллера или дочерней строке оси X / Y:
     * аддитивно добавляет [hit] к текущему множеству выделенных ключей [sel], не сбрасывая ранее выделенные ключи
     * других кадров, осей или контроллеров (позволяет набирать группу долгими нажатиями и сдвигать/копировать/циклить).
     */
    fun longPress(sel: Set<PadKeyRef>, hit: Set<PadKeyRef>): Set<PadKeyRef> {
        if (hit.isEmpty() || sel.containsAll(hit)) return sel
        return LinkedHashSet<PadKeyRef>(sel.size + hit.size).apply { addAll(sel); addAll(hit) }
    }

    /**
     * Удалить ключи [refs]. Ось, у которой не осталось ключей, получает значение, которое было на кадре [frame] (картинка
     * на плейхеде не прыгает). Ничего не удалено - тот же список.
     */
    fun delete(pads: List<ParamPad>, refs: Set<PadKeyRef>, frame: Int): List<ParamPad> {
        if (refs.isEmpty()) return pads
        var changed = false
        val out = pads.map { p ->
            val mine = refs.filter { it.pad == p.id }
            if (mine.isEmpty()) return@map p
            fun edit(a: PadAxis, axis: Int): PadAxis {
                val frames = mine.filter { it.axis == axis }.mapTo(HashSet()) { it.frame }
                if (frames.isEmpty() || a.keys.none { it.frame in frames }) return a
                val cur = a.valueAt(frame.toFloat())
                val left = a.keys.filter { it.frame !in frames }
                return if (left.isEmpty()) a.copy(keys = left, value = cur) else a.copy(keys = left)
            }
            val nx = edit(p.x, 0); val ny = edit(p.y, 1)
            if (nx === p.x && ny === p.y) p else { changed = true; p.copy(x = nx, y = ny) }
        }
        return if (changed) out else pads
    }

    /**
     * Сдвиг выделенных ключей на [dx] кадров (одна запись Undo). Сдвиг зажимается так, чтобы ключи остались в
     * 0..[maxFrame]; перенесённый ключ заменяет невыделенный ключ на том же кадре (как у обычных ключей). Возвращает
     * новые контроллеры и новое выделение; сдвига нет - null.
     */
    fun move(pads: List<ParamPad>, refs: Set<PadKeyRef>, dx: Int, maxFrame: Int): Pair<List<ParamPad>, Set<PadKeyRef>>? {
        val live = prune(pads, refs)
        if (live.isEmpty() || dx == 0) return null
        val lo = live.minOf { it.frame }; val hi = live.maxOf { it.frame }
        val d = dx.coerceIn(-lo, (maxFrame - hi).coerceAtLeast(-lo))
        if (d == 0) return null
        val out = pads.map { p ->
            val mine = live.filter { it.pad == p.id }
            if (mine.isEmpty()) return@map p
            fun edit(a: PadAxis, axis: Int): PadAxis {
                val frames = mine.filter { it.axis == axis }.mapTo(HashSet()) { it.frame }
                if (frames.isEmpty()) return a
                val moved = a.keys.filter { it.frame in frames }.map { it.copy(frame = it.frame + d) }
                val movedAt = moved.mapTo(HashSet()) { it.frame }
                val stay = a.keys.filter { it.frame !in frames && it.frame !in movedAt }
                return a.copy(keys = (stay + moved).sortedBy { it.frame })
            }
            p.copy(x = edit(p.x, 0), y = edit(p.y, 1))
        }
        return out to live.mapTo(LinkedHashSet()) { it.copy(frame = it.frame + d) }
    }

    /** Переход выделенных ключей к следующему ключу: пресет [ease] или своя кривая [curve] ([PadEase.CUSTOM]). */
    fun setEase(pads: List<ParamPad>, refs: Set<PadKeyRef>, ease: Int, curve: List<Float>? = null): List<ParamPad> {
        if (refs.isEmpty() || !PadEase.valid(ease)) return pads
        val c = if (ease == PadEase.CUSTOM) curve else null
        var changed = false
        val out = pads.map { p ->
            val mine = refs.filter { it.pad == p.id }
            if (mine.isEmpty()) return@map p
            fun edit(a: PadAxis, axis: Int): PadAxis {
                val frames = mine.filter { it.axis == axis }.mapTo(HashSet()) { it.frame }
                if (frames.isEmpty()) return a
                var hit = false
                val ks = a.keys.map { k -> if (k.frame in frames && (k.ease != ease || k.curve != c)) { hit = true; k.copy(ease = ease, curve = c) } else k }
                return if (hit) a.copy(keys = ks) else a
            }
            val nx = edit(p.x, 0); val ny = edit(p.y, 1)
            if (nx === p.x && ny === p.y) p else { changed = true; p.copy(x = nx, y = ny) }
        }
        return if (changed) out else pads
    }

    /** Переход первого (по кадру) выделенного ключа - подсветка кнопки и кривая редактора; нет ключей - null. */
    fun firstKey(pads: List<ParamPad>, refs: Set<PadKeyRef>): PadKey? {
        val r = prune(pads, refs).minWithOrNull(compareBy({ it.frame }, { it.pad }, { it.axis })) ?: return null
        return axisOf(pads, r)?.keyAt(r.frame)
    }

    /** Общий переход выделенных ключей или -1, если у них разные переходы. */
    fun commonEase(pads: List<ParamPad>, refs: Set<PadKeyRef>): Int {
        var e = -2
        for (r in refs) {
            val k = axisOf(pads, r)?.keyAt(r.frame) ?: continue
            if (e == -2) e = k.ease else if (e != k.ease) return -1
        }
        return if (e == -2) -1 else e
    }

    /**
     * Первый ключ формы без правки сетки (раньше кнопка ADD KEY включалась, только когда сетку уже деформировали): у
     * контроллера нет привязанного слоя с сеткой на этом рисунке ([liveMesh]) - привязываются выделенные слои с сеткой
     * [sel] (слой -> число вершин); ADD KEY запишет их исходный вид в узел точки. Привязка уже есть - тот же объект.
     */
    fun bindForFirstKey(p: ParamPad, liveMesh: Set<Int>, sel: List<Pair<Int, Int>>): ParamPad {
        if (p.layers.any { it in liveMesh }) return p
        var n = p
        for ((l, c) in sel) if (c > 0) n = n.withRestLayer(l, c)
        return n
    }

    /**
     * Ключ на текущем кадре с ТЕКУЩИМИ значениями осей (кнопка «+◆» строки таймлайна и «◆ Кадр» панели): ставит или
     * обновляет, никогда не снимает. Раньше повтор нажатия снимал ключ, только что поставленный автоключом при
     * перетаскивании точки, - и точка возвращалась в нейтраль (глаз «вверх» сбрасывался в центр). [axis] -1 - обе оси.
     */
    fun keyNow(p: ParamPad, frame: Int, axis: Int = -1): ParamPad {
        val ff = frame.toFloat()
        val useX = axis != 1; val useY = axis != 0 && p.y.divisions > 0
        val nx = if (useX) p.x.withKey(frame, p.x.valueAt(ff)) else p.x
        val ny = if (useY) p.y.withKey(frame, p.y.valueAt(ff)) else p.y
        return p.copy(x = nx, y = ny)
    }

    /** 0.8.39: буфер обмена ключей 2D-контроллеров (сохраняет значения, сдвиги кадров и кривые переходов). */
    data class ClipEntry(val pad: Int, val axis: Int, val offset: Int, val key: PadKey)
    data class Clip(val entries: List<ClipEntry>) {
        val isEmpty: Boolean get() = entries.isEmpty()
        val size: Int get() = entries.size
        val span: Int get() = if (entries.isEmpty()) 0 else (entries.maxOf { it.offset } - entries.minOf { it.offset })
    }

    /** Скопировать выделенные ключи 2D-контроллеров (относительно самого раннего кадра выделения). */
    fun copy(pads: List<ParamPad>, refs: Set<PadKeyRef>): Clip? {
        val live = prune(pads, refs)
        if (live.isEmpty()) return null
        val baseFrame = live.minOf { it.frame }
        val list = ArrayList<ClipEntry>(live.size)
        for (r in live.sortedWith(compareBy({ it.pad }, { it.axis }, { it.frame }))) {
            val k = axisOf(pads, r)?.keyAt(r.frame) ?: continue
            list += ClipEntry(r.pad, r.axis, r.frame - baseFrame, k)
        }
        return if (list.isEmpty()) null else Clip(list)
    }

    /**
     * Вставить буфер [clip] начиная с кадра [atFrame] (одна запись Undo). Если скопирован один контроллер, а в сцене
     * выбран другой существующий [activePadId], и исходного контроллера уже нет — вставляет в активный; иначе по своим ID.
     */
    fun paste(pads: List<ParamPad>, clip: Clip?, atFrame: Int, maxFrame: Int, activePadId: Int = -1): Pair<List<ParamPad>, Set<PadKeyRef>>? {
        if (clip == null || clip.entries.isEmpty()) return null
        val start = atFrame.coerceAtLeast(0)
        val known = pads.mapTo(HashSet()) { it.id }
        val srcPads = clip.entries.mapTo(HashSet()) { it.pad }
        val remapTo = if (srcPads.size == 1 && srcPads.first() !in known && activePadId in known) activePadId else -1
        val byPad = HashMap<Int, MutableList<ClipEntry>>()
        val picked = LinkedHashSet<PadKeyRef>()
        for (e in clip.entries) {
            val pid = if (remapTo >= 0) remapTo else e.pad
            if (pid !in known) continue
            val f = start + e.offset
            if (f !in 0..maxFrame) return null
            byPad.getOrPut(pid) { ArrayList() }.add(e.copy(pad = pid, key = e.key.copy(frame = f)))
            picked += PadKeyRef(pid, e.axis, f)
        }
        if (picked.isEmpty()) return null
        val out = pads.map { p ->
            val mine = byPad[p.id] ?: return@map p
            fun put(a: PadAxis, axis: Int): PadAxis {
                val add = mine.filter { it.axis == axis && (axis == 0 || p.y.divisions > 0) }.map { it.key }
                if (add.isEmpty()) return a
                val replaceAt = add.mapTo(HashSet()) { it.frame }
                return a.copy(keys = (a.keys.filter { it.frame !in replaceAt } + add).sortedBy { it.frame })
            }
            p.copy(x = put(p.x, 0), y = put(p.y, 1))
        }
        return out to picked
    }

    /**
     * 0.8.39: дублирование выделенных ключей 2D (1 ключ, пара или цикл из 3+ ключей) [copies] раз подряд без порчи буфера.
     * Замкнутый цикл (первый и последний ключ каждой оси с >=2 ключами совпадают по значению, например A -> B -> A на
     * 0, 6, 12) укладывается встык с шагом `span` (12, 18, 24...) и сохраняет исходящую кривую первого ключа на стыке —
     * без двойного кадра-паузы. Разомкнутый набор укладывается сразу после последнего ключа с шагом минимального интервала.
     */
    fun duplicate(pads: List<ParamPad>, refs: Set<PadKeyRef>, maxFrame: Int, copies: Int = 1): Pair<List<ParamPad>, Set<PadKeyRef>>? {
        if (copies <= 0) return null
        val clip = copy(pads, refs) ?: return null
        val live = prune(pads, refs)
        val lo = live.minOf { it.frame }; val hi = live.maxOf { it.frame }
        val span = hi - lo
        val byAxis = clip.entries.groupBy { it.pad to it.axis }
        val hasMulti = byAxis.values.any { it.size >= 2 }
        val closedLoop = span > 0 && hasMulti && byAxis.values.all { es ->
            es.size < 2 || kotlin.math.abs(es.first().key.value - es.last().key.value) <= 1e-4f
        }
        val gap = if (span == 0) 1 else byAxis.values.flatMap { es ->
            es.zipWithNext { a, b -> (b.offset - a.offset).coerceAtLeast(1) }
        }.minOrNull() ?: 1
        val step = when {
            span == 0 -> 1
            closedLoop -> span
            else -> span + gap
        }
        val lastNeeded = lo + copies * step + span
        if (lastNeeded > maxFrame) return null
        var curPads = pads
        val allNew = LinkedHashSet<PadKeyRef>()
        for (c in 1..copies) {
            val start = lo + c * step
            val res = paste(curPads, clip, start, maxFrame) ?: return null
            curPads = res.first
            allNew += res.second
        }
        return curPads to allNew
    }

    /** Потребный последний кадр для [duplicate], чтобы таймлайн при авто-длине мог расшириться в один Undo. */
    fun duplicateLastFrame(pads: List<ParamPad>, refs: Set<PadKeyRef>, copies: Int = 1): Int? {
        if (copies <= 0) return null
        val clip = copy(pads, refs) ?: return null
        val live = prune(pads, refs)
        val lo = live.minOf { it.frame }; val hi = live.maxOf { it.frame }
        val span = hi - lo
        val byAxis = clip.entries.groupBy { it.pad to it.axis }
        val hasMulti = byAxis.values.any { it.size >= 2 }
        val closedLoop = span > 0 && hasMulti && byAxis.values.all { es ->
            es.size < 2 || kotlin.math.abs(es.first().key.value - es.last().key.value) <= 1e-4f
        }
        val gap = if (span == 0) 1 else byAxis.values.flatMap { es ->
            es.zipWithNext { a, b -> (b.offset - a.offset).coerceAtLeast(1) }
        }.minOrNull() ?: 1
        val step = if (span == 0) 1 else if (closedLoop) span else span + gap
        return lo + copies * step + span
    }
}

/**
 * 0.8.15: строки группы «2D» на таймлайне: заголовок группы (свёртывается), папки, строка каждого контроллера и (у
 * развёрнутого контроллера) строки его осей - ключи ставятся и на отдельный ползунок. Только вид: свёртка не входит в
 * Undo и «.tsproj», ключи не меняются. Кадры строк считаются один раз на изменение контроллеров (remember в UI).
 */
class PadTlRow(
    /** 0 - заголовок группы «2D», 1 - папка, 2 - контроллер, 3 - ось контроллера. */
    val kind: Int,
    val pad: Int,
    val axis: Int,
    val folder: Int,
    val label: String,
    val color: Int,
    /** Кадры ключей строки по возрастанию (у заголовка и папки - всех вложенных контроллеров). */
    val frames: IntArray,
    /** Строка свёрнута (стрелка ▸). */
    val folded: Boolean = false
) {
    companion object {
        const val GROUP = 0
        const val FOLDER = 1
        const val PAD = 2
        const val AXIS = 3
    }
}

object PadTlRows {
    /** Идентификатор свёртки заголовка «2D» и папок в общем наборе свёрнутых строк таймлайна (только вид). */
    const val GROUP_ID = Int.MIN_VALUE
    fun folderKey(id: Int): Int = -1000 - id

    /**
     * Строки группы: [folded] - свёрнутые строки (GROUP_ID, folderKey(id)), [axesOpen] - контроллеры с открытыми
     * строками осей. Порядок: папки в порядке [folders] со своими контроллерами, затем контроллеры без папки.
     */
    fun rows(pads: List<ParamPad>, folders: List<ParamFolder>, folded: Set<Int>, axesOpen: Set<Int>): List<PadTlRow> {
        if (pads.isEmpty()) return emptyList()
        val out = ArrayList<PadTlRow>()
        val groupFolded = GROUP_ID in folded
        out += PadTlRow(PadTlRow.GROUP, -1, -1, -1, "2D", PadColors.TEAL, PadTimeline.frames(pads), groupFolded)
        if (groupFolded) return out
        val known = folders.mapTo(HashSet()) { it.id }
        fun addPad(p: ParamPad) {
            val c = PadColors.of(p)
            val open = p.id in axesOpen
            out += PadTlRow(PadTlRow.PAD, p.id, -1, p.folder, p.name, c, PadTimeline.frames(pads, p.id), !open)
            if (open) {
                out += PadTlRow(PadTlRow.AXIS, p.id, 0, p.folder, p.x.name, c, framesOf(p.x))
                if (p.y.divisions > 0) out += PadTlRow(PadTlRow.AXIS, p.id, 1, p.folder, p.y.name, c, framesOf(p.y))
            }
        }
        for (f in folders) {
            val inside = pads.filter { it.folder == f.id }
            val fFolded = folderKey(f.id) in folded
            val frames = PadTimeline.frames(inside)
            out += PadTlRow(PadTlRow.FOLDER, -1, -1, f.id, f.name, if (f.color != 0) f.color else PadColors.GREY, frames, fFolded)
            if (!fFolded) for (p in inside) addPad(p)
        }
        for (p in pads) if (p.folder !in known) addPad(p)
        return out
    }

    fun framesOf(a: PadAxis): IntArray = IntArray(a.keys.size) { a.keys[it].frame }

    /**
     * Ключи под пальцем в строке [row] на кадре [frame]: у контроллера - обе оси, у оси - одна; у заголовка и папки -
     * ключи всех вложенных контроллеров на этом кадре (выделить разом рот и глаз на кадре).
     */
    fun refs(row: PadTlRow, pads: List<ParamPad>, frame: Int): Set<PadKeyRef> = when (row.kind) {
        PadTlRow.PAD -> PadKeyEdit.refsAt(pads, row.pad, frame)
        PadTlRow.AXIS -> PadKeyEdit.refsAt(pads, row.pad, frame, row.axis)
        PadTlRow.FOLDER -> pads.filter { it.folder == row.folder }.flatMapTo(LinkedHashSet()) { PadKeyEdit.refsAt(pads, it.id, frame) }
        else -> pads.flatMapTo(LinkedHashSet()) { PadKeyEdit.refsAt(pads, it.id, frame) }
    }

    /** Выделен ли (хотя бы частично) ключ строки на кадре - для обводки метки. */
    fun selectedAt(row: PadTlRow, sel: Set<PadKeyRef>, frame: Int, pads: List<ParamPad> = emptyList()): Boolean {
        if (sel.isEmpty()) return false
        for (r in sel) {
            if (r.frame != frame) continue
            when (row.kind) {
                PadTlRow.PAD -> if (r.pad == row.pad) return true
                PadTlRow.AXIS -> if (r.pad == row.pad && r.axis == row.axis) return true
                PadTlRow.FOLDER -> if (pads.isEmpty() || pads.any { it.id == r.pad && it.folder == row.folder }) return true
                else -> return true
            }
        }
        return false
    }

    /**
     * 0.8.16: цвета меток на кадрах строки [row] (по индексу [PadTlRow.frames]): у заголовка «2D» и папки - цвета
     * контроллеров, у которых на этом кадре есть ключ (рот фиолетовый, глаз синий - метка делится на доли), у строки
     * контроллера и оси - один цвет строки. Считается один раз на изменение контроллеров (remember в UI), не в отрисовке.
     */
    fun frameColors(row: PadTlRow, pads: List<ParamPad>): Array<IntArray> {
        val n = row.frames.size
        if (row.kind == PadTlRow.PAD || row.kind == PadTlRow.AXIS) { val one = intArrayOf(row.color); return Array(n) { one } }
        val inside = if (row.kind == PadTlRow.FOLDER) pads.filter { it.folder == row.folder } else pads
        val sets = inside.map { p -> HashSet<Int>(p.x.keys.size + p.y.keys.size).also { s -> for (k in p.x.keys) s += k.frame; for (k in p.y.keys) s += k.frame } }
        val colors = IntArray(inside.size) { PadColors.of(inside[it]) }
        val fallback = intArrayOf(row.color)
        return Array(n) { i ->
            val f = row.frames[i]
            var c = 0
            for (j in sets.indices) if (f in sets[j]) c++
            if (c == 0) fallback else {
                val out = IntArray(c); var w = 0
                for (j in sets.indices) if (f in sets[j]) out[w++] = colors[j]
                out
            }
        }
    }

    /** Свернуть/развернуть строку (заголовок, папка): только вид. */
    fun toggle(folded: Set<Int>, key: Int): Set<Int> = if (key in folded) folded - key else folded + key
}

/**
 * 0.8.15: несколько открытых контроллеров в окне 2D (раньше открывался только один - выбор другого закрывал прежний).
 * Список - по давности (последний открытый в конце); сверх лимита (3 на планшете, 2 на телефоне) закрывается самый
 * давний. Только вид: не Undo и не «.tsproj».
 */
object PadOpen {
    const val PHONE = 2
    const val TABLET = 3

    /** Лимит по наименьшей стороне экрана в dp (как в Android: планшет от 600 dp). */
    fun limit(smallestWidthDp: Int): Int = if (smallestWidthDp >= 600) TABLET else PHONE

    fun open(list: List<Int>, id: Int, limit: Int): List<Int> {
        val l = limit.coerceAtLeast(1)
        if (list.lastOrNull() == id && list.size <= l) return list
        val out = ArrayList<Int>(list.size + 1)
        for (x in list) if (x != id) out += x
        out += id
        while (out.size > l) out.removeAt(0)
        return out
    }

    fun close(list: List<Int>, id: Int): List<Int> = if (id in list) list.filter { it != id } else list

    fun toggle(list: List<Int>, id: Int, limit: Int): List<Int> = if (id in list) close(list, id) else open(list, id, limit)

    /** Убрать удалённые контроллеры и лишние после смены лимита (поворот экрана); ничего не изменилось - тот же список. */
    fun prune(list: List<Int>, pads: List<ParamPad>, limit: Int): List<Int> {
        val ids = pads.mapTo(HashSet()) { it.id }
        val keep = list.filter { it in ids }.takeLast(limit.coerceAtLeast(1))
        return if (keep == list) list else keep
    }
}

/**
 * 0.8.15: окно 2D-контроллера у края экрана: перетащите шапку за край - окно прячется в узкую вкладку у этого края
 * (холст свободен), тап по вкладке возвращает окно. Свёрнутое окно - одна шапка. Только вид.
 */
object PadDock {
    const val NONE = 0
    const val LEFT = 1
    const val RIGHT = 2
    /** Какая доля ширины окна должна уйти за край, чтобы окно спряталось. */
    const val PUSH = 0.35f

    /** Край, к которому прячется окно с левым краем [x] и шириной [w] в области [areaW]; NONE - остаётся на месте. */
    fun edge(x: Float, w: Float, areaW: Float): Int {
        if (!(w > 0f) || !(areaW > 0f) || x.isNaN()) return NONE
        return when {
            x < -w * PUSH -> LEFT
            x + w > areaW + w * PUSH -> RIGHT
            else -> NONE
        }
    }

    /** Левый край окна, вернувшегося от края [edge]: прижато к этому краю и целиком в области. */
    fun restoreX(edge: Int, w: Float, areaW: Float, margin: Float): Float = when (edge) {
        LEFT -> margin
        RIGHT -> (areaW - w - margin).coerceAtLeast(0f)
        else -> margin
    }
}

/**
 * 0.8.15: ползунок одной оси в стиле Live2D: главная точка в центре оси (нейтраль), деления и ключи формы по обе
 * стороны. Геометрия без Android: положение узла, значение под пальцем, центральный узел.
 */
object PadSlider {
    /** Центральный узел оси (у чётного числа делений - середина, у нечётного - нет: -1). */
    fun centerNode(div: Int): Int = if (div > 0 && div % 2 == 0) div / 2 else -1

    /** X узла [i] на дорожке шириной [width] с полями [pad]. */
    fun nodeX(i: Int, div: Int, width: Float, pad: Float): Float =
        pad + (width - 2 * pad).coerceAtLeast(0f) * (if (div <= 0) 0f else i.toFloat() / div)

    /** Значение оси 0..1 под пальцем в точке [x]. */
    fun valueAt(x: Float, width: Float, pad: Float): Float {
        val w = (width - 2 * pad).coerceAtLeast(1f)
        return ParamPadMath.clamp01((x - pad) / w)
    }

    /** Значение в подписи: у оси с центральным узлом -1..1 (как параметры Live2D), иначе 0..1. */
    fun shown(v: Float, div: Int): Float = if (centerNode(div) >= 0) ParamPadMath.clamp01(v) * 2f - 1f else ParamPadMath.clamp01(v)
}

/** 0.8.16: размер окна 2D-контроллера - слегка меньше или больше (текст и сетка остаются удобными). Только вид. */
object PadWin {
    const val MIN = 0.8f
    const val MAX = 1.3f

    /** Масштаб, зажатый в [MIN]..[MAX] и округлённый до 5 % (шаги ±10 % не накапливают погрешность). */
    fun scale(v: Float): Float {
        if (v.isNaN()) return 1f
        val c = if (v < MIN) MIN else if (v > MAX) MAX else v
        return kotlin.math.round(c * 20f) / 20f
    }

    /** Ширина окна 2D-контроллера при масштабе 1 (dp). */
    const val BASE_W = 252f
    const val MARGIN = 8f

    /**
     * 0.8.23: масштаб, при котором окно помещается в область шириной [areaW] (узкий телефон, разделённый экран):
     * выбранный масштаб, но не шире области с полями. Сохранённый масштаб не меняется - на широком экране окно снова
     * станет прежним. Совсем узкая область - окно не меньше [MIN] (содержимое не мельчает до нечитаемого).
     */
    fun fit(scale: Float, areaW: Float): Float {
        val s = scale(scale)
        if (!areaW.isFinite() || areaW <= 0f) return s
        return minOf(s, maxOf(MIN, (areaW - 2 * MARGIN) / BASE_W))
    }

    /**
     * 0.8.23: место окна после поворота экрана или смены области: левый край - так, чтобы окно шириной [w] было
     * целиком видно, верх - чтобы шапка оставалась на экране. Раньше окно оставалось на старых координатах и после
     * поворота в портрет уходило за правый край.
     */
    fun refit(x: Float, y: Float, w: Float, areaW: Float, areaH: Float): Pair<Float, Float> {
        val sx = if (x.isFinite()) x else MARGIN
        val sy = if (y.isFinite()) y else 0f
        return sx.coerceIn(0f, (areaW - w).coerceAtLeast(0f)) to sy.coerceIn(0f, (areaH - 40f).coerceAtLeast(0f))
    }

    // ---- 0.8.28: размер окна - ручками (0.8.29: цвет темы) на углу и краях (вместо строки «Размер окна − 100 % +» в меню)

    /** Высота окна «по содержимому» (ручку низа ещё не тянули или вернули вниз до конца). */
    const val AUTO_H = 0f
    /** Меньшая высота окна (dp): шапка и один контроллер-ползунок - компактный режим. */
    const val MIN_H = 110f
    /** Отпущенное ниже этой высоты (dp) окно сворачивается в шапку - без диалогов. */
    const val COLLAPSE_H = 70f
    /** Толщина зоны касания ручки (dp) - пальцу удобно, рисунок ручки тоньше. */
    const val GRIP_DP = 18f

    /**
     * Масштаб после протяжки правой ручки на [dxDp] от ширины [startW] (dp) при масштабе [start]: ширина окна идёт за
     * пальцем, содержимое масштабируется вместе с ней (раскладка внутри не меняется).
     */
    fun dragScale(start: Float, startW: Float, dxDp: Float): Float {
        if (!startW.isFinite() || startW <= 1f || !dxDp.isFinite()) return scale(start)
        return scale(start * (startW + dxDp) / startW)
    }

    /**
     * Высота во время протяжки нижней ручки: [startH] + [dyDp], не меньше [COLLAPSE_H] (ниже - знак «свернётся») и не
     * больше [maxH] (до низа области). Дотянутое до [maxH] окно снова «по содержимому» ([AUTO_H]).
     */
    fun dragHeight(startH: Float, dyDp: Float, maxH: Float): Float {
        val top = if (maxH.isFinite()) maxOf(MIN_H, maxH) else Float.MAX_VALUE
        val h = (if (startH.isFinite()) startH else MIN_H) + (if (dyDp.isFinite()) dyDp else 0f)
        return if (h >= top) AUTO_H else maxOf(COLLAPSE_H, h)
    }

    /** Отпущено так низко, что окно надо свернуть в шапку. */
    fun collapses(h: Float): Boolean = h != AUTO_H && h < MIN_H

    /** Высота, которую хранить после отпускания: свёрнутое - прежняя, иначе не меньше [MIN_H]. */
    fun settle(h: Float, before: Float): Float = if (collapses(h)) before else if (h == AUTO_H) AUTO_H else maxOf(MIN_H, h)

    /** Высота окна на экране: [h] (или по содержимому), не ниже низа области. */
    fun shown(h: Float, areaH: Float, y: Float): Float? {
        if (h == AUTO_H || !h.isFinite()) return null
        val room = (areaH - y).coerceAtLeast(COLLAPSE_H)
        return minOf(maxOf(COLLAPSE_H, h), room)
    }
}
