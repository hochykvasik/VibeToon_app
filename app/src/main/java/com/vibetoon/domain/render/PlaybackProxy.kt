package com.vibetoon.domain.render

/**
 * 0.5.0: «Разрешение при Play» (proxy-масштаб воспроизведения). Чистые правила - без Android и GL, проверяются JVM-тестами.
 *
 * Что уменьшается ТОЛЬКО во время Play (и никогда на паузе, при рисовании, правке и экспорте):
 *  1. Буфер сцены ([sceneScale]): рендерер рисует кадр в уменьшенный FBO и растягивает его на окно одним blit на GPU
 *     (PlaybackScalePolicy.h). Без копий в память.
 *  2. Рисунки покадровых слоёв ([PlayCellTextures]): каждый рисунок диапазона Play один раз загружается в свою текстуру
 *     (при нужде уменьшенную, [cellScale]) и дальше показывается без декодирования и загрузки на каждом кадре.
 *  3. Формы символов, которые приходится снимать прямо во время Play ([formFactor]): черновой снимок меньшего размера
 *     вместо 2x-суперсэмплинга. На паузе экземпляр сразу заказывает форму полного качества, черновая - только запасная.
 *
 * Режимы: «Выкл.» - всё в 100% (кэш рисунков на GPU работает, если помещается в 100%); «Авто» - уменьшение, только
 * когда нужно (рисунки - самый крупный масштаб, при котором все рисунки диапазона помещаются в бюджет; сцена -
 * по отставанию Play, см. [AutoScale]); «75%» и «50%» - фиксированный масштаб.
 */
object PlaybackProxy {
    /** Ключ в настройках (vt_app) - попадает в «Резервную копию вручную» вместе со всеми настройками. */
    const val PREF = "play_proxy"

    enum class Mode(val code: String, val fixed: Float?) {
        OFF("off", 1f), AUTO("auto", null), P75("75", 0.75f), P50("50", 0.5f);

        companion object {
            /** Неизвестное или пустое значение - «Авто» (по умолчанию). */
            fun of(code: String?): Mode = entries.firstOrNull { it.code == code } ?: AUTO
        }
    }

    val DEFAULT = Mode.AUTO

    /** Ступени «Авто» по убыванию качества. */
    val AUTO_STEPS = floatArrayOf(1f, 0.75f, 0.5f)
    const val MIN_SCALE = 0.5f

    /**
     * 0.5.2: ступени масштаба РИСУНКОВ Play (не буфера сцены): после 50% - последняя 37.5%. На планшете с 4 ГБ (Redmi Pad SE)
     * под рисунки Play ~120 МБ: длинная покадровая из нескольких слоёв не помещалась даже в 50%, и Play шёл прежним путём
     * (рисунок в текстуру слоя на каждом кадре - те самые лаги). Мягче только во время Play; пауза, рисование и экспорт - 100%.
     */
    val CELL_STEPS = floatArrayOf(1f, 0.75f, 0.5f, 0.375f)

    /**
     * Действует ли уменьшение прямо сейчас. Полное качество гарантировано: пауза, штрих/правка и экспорт - всегда 100%.
     */
    fun active(playing: Boolean, painting: Boolean, exporting: Boolean): Boolean = playing && !painting && !exporting

    /** Масштаб буфера сцены в Play: фиксированный режим - его значение, «Авто» - текущая ступень [autoScale]. */
    fun sceneScale(mode: Mode, autoScale: Float): Float = (mode.fixed ?: autoScale).coerceIn(MIN_SCALE, 1f)

    /**
     * 0.5.5 (аудит): подсказка о тяжёлом Play - один раз за открытый проект, когда «Авто» дошло до последней ступени
     * буфера сцены ([MIN_SCALE]) и всё равно снизило масштаб. Показ не мешает Play (обычное сообщение), качество паузы и
     * экспорта не меняется. [shownFor] - проект, в котором подсказка уже была; [project] - текущий.
     */
    fun loadHintDue(scale: Float, project: String?, shownFor: String?): Boolean =
        project != null && project != shownFor && scale <= MIN_SCALE + 1e-3f

    /** Начальная ступень «Авто»: огромный экран (планшет > 3.5 Мп) сразу 75%, иначе 100%. */
    fun autoStart(viewW: Int, viewH: Int): Float =
        if (viewW.toLong().coerceAtLeast(0) * viewH.toLong().coerceAtLeast(0) > 3_500_000L) 0.75f else 1f

    /** Байты текстуры рисунка [w]x[h] в масштабе [scale], с mip-уровнями (как считает рендерер). */
    fun cellBytes(w: Int, h: Int, scale: Float): Long {
        val sw = scaledSide(w, scale).toLong(); val sh = scaledSide(h, scale).toLong()
        return sw * sh * 4L * 4L / 3L
    }

    /** Сторона уменьшенного рисунка: не меньше 1 пикселя. */
    fun scaledSide(px: Int, scale: Float): Int = maxOf(1, (px.coerceAtLeast(1) * scale.coerceIn(0.01f, 1f) + 0.5f).toInt())

    /**
     * Масштаб текстур рисунков на время Play или null - кэш рисунков на GPU не используется (прежний путь: рисунок
     * кадра грузится в текстуру слоя на каждом кадре). [cells] - размеры (w, h) всех РАЗНЫХ рисунков диапазона Play.
     * Частичный кэш не берётся: в цикле LRU выбрасывал бы ровно тот рисунок, который нужен следующим.
     */
    fun cellScale(mode: Mode, cells: List<Pair<Int, Int>>, budgetBytes: Long): Float? {
        if (cells.isEmpty() || budgetBytes <= 0L) return null
        fun fits(s: Float) = cells.sumOf { (w, h) -> cellBytes(w, h, s) } <= budgetBytes
        val fixed = mode.fixed
        if (fixed != null) {
            if (fits(fixed)) return fixed
            // 0.5.2: «75%»/«50%» - если все рисунки не помещаются, они хранятся мельче (50%, 37.5%); раньше - прежний путь с
            // загрузкой рисунка в текстуру слоя на каждом кадре, т. е. «75%» играл тяжелее «Авто». «Выкл» - строго полный размер.
            if (mode == Mode.OFF) return null
            return CELL_STEPS.firstOrNull { it < fixed - 1e-3f && fits(it) }
        }
        return CELL_STEPS.firstOrNull { fits(it) }
    }

    /**
     * Множитель размера холста для черновых снимков форм символов во время Play или null - черновые формы не нужны
     * («Выкл.»: формы снимаются как обычно, 2x). «Авто» - 1x холста (вчетверо меньше пикселей, чем 2x).
     */
    fun formFactor(mode: Mode): Float? = when (mode) {
        Mode.OFF -> null
        Mode.AUTO -> 1f
        Mode.P75 -> 0.75f
        Mode.P50 -> 0.5f
    }

    /**
     * Рисунки слоя, видимые в диапазоне кадров [first]..[last] (FrameMath.active: рисунок до первого начала - первый).
     * Возвращает имена файлов без повторов в порядке появления.
     */
    fun cellsInRange(cells: List<com.vibetoon.domain.project.FrameCell>, first: Int, last: Int): List<String> {
        if (cells.isEmpty() || last < first) return emptyList()
        val sorted = cells.sortedBy { it.start }
        val out = LinkedHashSet<String>()
        for ((i, c) in sorted.withIndex()) {
            val nextStart = if (i + 1 < sorted.size) sorted[i + 1].start else Int.MAX_VALUE
            val from = if (i == 0) Int.MIN_VALUE else c.start   // до первого начала держится первый рисунок
            if (from <= last && nextStart > first) out += c.file
        }
        return out.toList()
    }

    /** Размер снимка формы: [factor] от холста, не больше [maxSide] по длинной стороне (предел FBO). */
    fun formDims(canvasW: Int, canvasH: Int, factor: Float, maxSide: Int = 8192): Pair<Int, Int> {
        val cw = canvasW.coerceAtLeast(1); val ch = canvasH.coerceAtLeast(1)
        val k = minOf(factor, maxSide.toFloat() / maxOf(cw, ch))
        return maxOf(1, (cw * k).toInt()) to maxOf(1, (ch * k).toInt())
    }

    /**
     * «Авто» для буфера сцены: следит за отставанием Play от часов (кадры, которые не успели показать) и ступенчато
     * снижает масштаб 100% -> 75% -> 50%. Обратно в пределах одного Play не поднимается (без мигания качества);
     * каждый новый Play начинается заново. Первые [GRACE_TICKS] вызовов после старта/ступени не считаются (разогрев,
     * первая загрузка рисунков на GPU).
     * 0.5.2: [refreshHz] - частота экрана. Разогрев и окно заданы для 60 Гц; на 90/120/144 Гц (Redmi Pad SE, K60 Ultra)
     * вызовов в секунду больше, и раньше то же окно длилось в 1.5-2.4 раза меньше времени: «Авто» могло снизить качество
     * второй раз, пока Play ещё догонял прошлое отставание. Теперь разогрев и окно - одинаковые по времени на любом экране.
     */
    class AutoScale(start: Float = 1f, refreshHz: Float = 60f) {
        var scale: Float = start.coerceIn(MIN_SCALE, 1f)
            private set
        private val graceTicks = ticksFor(GRACE_TICKS, refreshHz)
        private val windowTicks = ticksFor(WINDOW, refreshHz)
        private var ticks = 0
        private var late = 0
        private var grace = graceTicks

        /** Один vsync Play: [behind] - на сколько кадров показ отстаёт от часов. Возвращает true, если масштаб снижен. */
        fun onTick(behind: Int): Boolean {
            if (grace > 0) { grace--; return false }
            ticks++
            if (behind >= LATE_FRAMES) late++
            if (ticks < windowTicks) return false
            val step = late * 100 >= ticks * LATE_PERCENT
            ticks = 0; late = 0
            if (!step) return false
            val next = AUTO_STEPS.firstOrNull { it < scale - 1e-3f } ?: return false
            scale = next
            grace = graceTicks
            return true
        }

        companion object {
            const val GRACE_TICKS = 30
            const val WINDOW = 45
            const val LATE_FRAMES = 2
            const val LATE_PERCENT = 30
            /** Частота экрана, под которую заданы [GRACE_TICKS] и [WINDOW]. */
            const val BASE_HZ = 60f

            /**
             * 0.5.2: число вызовов на частоте [hz] с той же длительностью, что [base] вызовов на 60 Гц. Не меньше [base]
             * (на 30-60 Гц - как раньше); неизвестная или странная частота - как 60 Гц; выше 240 Гц не растёт.
             */
            fun ticksFor(base: Int, hz: Float): Int {
                if (!hz.isFinite() || hz <= BASE_HZ) return base
                return maxOf(base, (base * hz.coerceAtMost(240f) / BASE_HZ + 0.5f).toInt())
            }
        }
    }
}

/**
 * 0.5.0: рисунки покадровых слоёв на GPU на время Play. Раньше на КАЖДОМ кадре Play рисунок кадра декодировался (или
 * брался из кэша), копировался через JNI в очередь GL и целиком записывался в текстуру слоя с пересчётом mip-уровней
 * (2048x2048 - 16 МБ на слой за кадр), а смена текстуры сбрасывала кэш эффектов слоя и кэш его группы. Поэтому слой
 * с одним рисунком играл плавно, а добавление хотя бы одного кадра включало этот путь на каждом кадре. Теперь каждый
 * разный рисунок диапазона Play один раз ложится в свою текстуру (id из своего диапазона), и сцена кадра просто
 * ссылается на неё через таблицу псевдонимов (как формы символов) - без декодирования, копий и загрузок.
 *
 * Только учёт и политика: текстуры создаёт и удаляет вызывающий. LRU с бюджетом байтов; id не переиспользуются
 * (поздняя загрузка удалённого id отбрасывается рендерером).
 */
class PlayCellTextures(budgetBytes: Long, private val idBase: Int = ID_BASE) {
    var budgetBytes: Long = budgetBytes
        set(v) { field = v.coerceAtLeast(1L) }

    /** Рисунок [file] слоя [layer] в масштабе [scale] (масштаб - в процентах, чтобы ключ был точным). */
    data class Key(val layer: Int, val file: String, val scalePercent: Int)

    enum class State { LOADING, READY, FAILED }

    class Entry(val texId: Int, var state: State, var bytes: Long, var path: String? = null, var stamp: Long = 0L, var length: Long = -1L)

    private val map = LinkedHashMap<Key, Entry>(32, 0.75f, true)
    private var nextId = idBase
    var bytes = 0L
        private set
    val size: Int get() = map.size

    fun key(layer: Int, file: String, scale: Float): Key = Key(layer, file, (scale * 100f + 0.5f).toInt().coerceIn(1, 100))

    fun get(key: Key): Entry? = map[key]

    /** Текстура готова или уже грузится (сцену можно ссылать на неё: показ ждёт загрузку барьером кадра). */
    fun usable(key: Key): Entry? = map[key]?.takeIf { it.state != State.FAILED }

    fun isReady(key: Key): Boolean = map[key]?.state == State.READY

    /** Начать загрузку: новый id (или null - уже есть/грузится/не удалось). */
    fun begin(key: Key): Entry? {
        if (map.containsKey(key)) return null
        val e = Entry(nextId++, State.LOADING, 0L)
        map[key] = e
        return e
    }

    /**
     * Загрузка поставлена в очередь GL: [bytes] байт, файл [path] с отметкой времени [stamp] и длиной [length]
     * (для проверки на следующем Play). Возвращает id текстур, которые надо удалить (вытеснены по бюджету, кроме [pinned]).
     */
    fun ready(key: Key, bytes: Long, path: String?, stamp: Long, length: Long, pinned: Set<Key> = emptySet()): List<Int> {
        val e = map[key] ?: return emptyList()
        if (e.state == State.READY) this.bytes -= e.bytes
        e.state = State.READY; e.bytes = bytes.coerceAtLeast(0L); e.path = path; e.stamp = stamp; e.length = length
        this.bytes += e.bytes
        return evict(setOf(key) + pinned)
    }

    /** Загрузка не удалась: слой на этом рисунке идёт прежним путём (текстура слоя). Возвращает id для удаления. */
    fun fail(key: Key): Int? {
        val e = map[key] ?: return null
        if (e.state == State.READY) bytes -= e.bytes
        e.state = State.FAILED; e.bytes = 0L
        return e.texId
    }

    private fun evict(keep: Set<Key>): List<Int> {
        if (bytes <= budgetBytes) return emptyList()
        val out = ArrayList<Int>()
        val it = map.entries.iterator()
        while (bytes > budgetBytes && it.hasNext()) {
            val e = it.next()
            if (e.key in keep || e.value.state != State.READY) continue
            bytes -= e.value.bytes; out += e.value.texId; it.remove()
        }
        return out
    }

    /** Рендерер отклонил текстуру [texId] (нет памяти): рисунок до конца Play идёт прежним путём. */
    fun failTex(texId: Int): Key? {
        val e = map.entries.firstOrNull { it.value.texId == texId } ?: return null
        if (e.value.state == State.READY) bytes -= e.value.bytes
        e.value.state = State.FAILED; e.value.bytes = 0L
        return e.key
    }

    /** Пути файлов готовых текстур (проверка «файл не менялся» перед Play). */
    fun paths(): List<String> = map.values.mapNotNull { if (it.state == State.READY) it.path else null }.distinct()

    /** Рендерер вытеснил/отклонил текстуру [texId]: запись удаляется (при нужде загрузится заново с новым id). */
    fun removeTex(texId: Int): Key? {
        val e = map.entries.firstOrNull { it.value.texId == texId } ?: return null
        if (e.value.state == State.READY) bytes -= e.value.bytes
        map.remove(e.key)
        return e.key
    }

    /** Файл рисунка перезаписан (сохранение кисти): все его текстуры устарели. Возвращает id для удаления. */
    fun invalidatePath(path: String): List<Int> = removeWhere { it.value.path == path }

    /** Записи, файл которых изменился с момента загрузки ([stat] - текущие время изменения и длина, или null - файла нет). */
    fun stale(stat: (String) -> Pair<Long, Long>?): List<Int> =
        removeWhere { e -> val p = e.value.path; e.value.state == State.READY && p != null && stat(p).let { it == null || it.first != e.value.stamp || it.second != e.value.length } }

    /** Неудачные попытки забываются (на следующем Play - новая попытка). */
    fun clearFailed(): List<Int> = removeWhere { it.value.state == State.FAILED }

    /** id готовых и грузящихся текстур (кандидаты на вытеснение рендерером). */
    fun texIds(): List<Int> = map.values.filter { it.state != State.FAILED }.map { it.texId }

    fun owns(texId: Int): Boolean = texId >= idBase && texId < idBase + ID_SPAN

    /** Все id (закрытие проекта, потеря контекста); учёт пустеет. */
    fun clear(): List<Int> { val ids = map.values.map { it.texId }; map.clear(); bytes = 0L; return ids }

    private fun removeWhere(pred: (Map.Entry<Key, Entry>) -> Boolean): List<Int> {
        val out = ArrayList<Int>()
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (!pred(e)) continue
            if (e.value.state == State.READY) bytes -= e.value.bytes
            out += e.value.texId; it.remove()
        }
        return out
    }

    companion object {
        /** id текстур рисунков Play: ниже форм символов (1_500_000_000), не пересекаются с id слоёв и призраков. */
        const val ID_BASE = 1_400_000_000
        const val ID_SPAN = 100_000_000

        /** Доля бюджета текстур под рисунки Play: четверть, в пределах 32-256 МБ. */
        fun budget(textureBudget: Long): Long = (textureBudget / 4L).coerceIn(32L * TextureBudget.MIB, 256L * TextureBudget.MIB)
    }
}

/**
 * 0.5.0: очередь снимков форм символов без повторов. Раньше `key !in ArrayDeque` проверял всю очередь на каждый вызов,
 * а во время Play сцена каждого кадра заказывала ~19 форм упреждения на каждый экземпляр - O(n) на каждый заказ.
 */
class UniqueQueue<T : Any> {
    private val deque = ArrayDeque<T>()
    private val set = HashSet<T>()
    val size: Int get() = deque.size
    fun isEmpty(): Boolean = deque.isEmpty()
    fun isNotEmpty(): Boolean = deque.isNotEmpty()
    operator fun contains(v: T): Boolean = v in set
    /** В конец, если ещё нет. */
    fun addLast(v: T): Boolean { if (!set.add(v)) return false; deque.addLast(v); return true }
    /** В начало; если уже есть - переносится в начало. */
    fun addFirst(v: T) { if (deque.firstOrNull() == v) return; if (!set.add(v)) deque.remove(v); deque.addFirst(v) }
    fun remove(v: T): Boolean { if (!set.remove(v)) return false; deque.remove(v); return true }
    fun removeFirstOrNull(): T? { val v = deque.removeFirstOrNull() ?: return null; set.remove(v); return v }
    fun clear() { deque.clear(); set.clear() }
    fun toList(): List<T> = deque.toList()
}

/** 0.5.0: итог загрузки рисунка Play с потока декодирования (см. PlayCellTextures.ready). */
data class PlayCellUpload(val uploaded: Boolean, val bytes: Long, val stamp: Long, val length: Long)
