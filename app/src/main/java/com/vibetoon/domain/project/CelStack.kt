package com.vibetoon.domain.project

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 0.9.0 (Блок 2): слой внутри одного кадра покадровой анимации.
 *
 * Слой [BASE_ID] (0) - сам рисунок кадра ([FrameCell.file]); его [file] не хранится и всегда берётся из кадра,
 * поэтому замена рисунка (FrameMath.replaceActive), Undo и Redo не расходятся со стеком. Слои 1.. - отдельные PNG
 * того же размера, что и рисунок кадра.
 */
data class CelLayer(
    val id: Int,
    val file: String = "",
    val blend: Int = BlendMode.NORMAL,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    /** Обтравка: слой виден только там, где непрозрачен слой под ним (как «Clipping Mask»). */
    val clip: Boolean = false,
    val name: String = "",
    val group: Int = 0,
    val warp: List<Float> = emptyList(),
    val perspective: List<Float> = emptyList(),
    val groupName: String = "",
    /** Excludes this cel from frame/track effect aliases while keeping its pixels visible. */
    val skipEffects: Boolean = false
)

/** Режимы наложения слоя кадра. Значения - то, что пишется в .tsproj; новые значения добавлять только в конец. */
object BlendMode {
    const val NORMAL = 0
    const val MULTIPLY = 1
    const val SCREEN = 2
    const val OVERLAY = 3
    const val COLOR_BURN = 4
    const val DARKEN = 5
    const val LIGHTEN = 6
    const val COUNT = 7

    fun coerce(v: Int): Int = v.coerceIn(NORMAL, COUNT - 1)

    /** Пары для интерфейса: индекс = значение режима. Названия переводятся через I18n по ключу. */
    val NAMES = listOf("Обычный", "Умножение", "Экранирование", "Наложение", "Затемнение основы", "Затемнение", "Осветление")

    /** Смешивание одного канала: [cb] - нижний слой, [cs] - верхний, оба 0..1. */
    fun channel(mode: Int, cb: Float, cs: Float): Float = when (mode) {
        MULTIPLY -> cb * cs
        SCREEN -> screen(cb, cs)
        OVERLAY -> hardLight(cs, cb)
        COLOR_BURN -> when {
            cb >= 1f -> 1f
            cs <= 0f -> 0f
            else -> 1f - min(1f, (1f - cb) / cs)
        }
        DARKEN -> min(cb, cs)
        LIGHTEN -> max(cb, cs)
        else -> cs
    }

    private fun screen(b: Float, s: Float): Float = b + s - b * s

    private fun hardLight(b: Float, s: Float): Float =
        if (s <= 0.5f) b * 2f * s else screen(b, 2f * s - 1f)
}

/**
 * Стек слоёв кадра: порядок, видимость, непрозрачность, режим, обтравка, миграция и композит.
 *
 * Миграция без изменения файлов: кадр без [FrameCell.layers] - это ровно один слой 0 с рисунком кадра. Первая правка
 * стека явно добавляет слой 0 в список ([materialized]); пиксели, длительность, [FrameCell.hold] и файл не меняются.
 * Технический потолок [MAX_LAYERS] - для памяти и композита, не продуктовое ограничение.
 */
object CelStack {
    const val BASE_ID = 0
    const val MAX_LAYERS = 64
    /** Верхняя граница локального id: 128..255 заняты общими слоями трека (CelTrackStack), 256+ не влезают в CelRender.SLOT. */
    const val MAX_LOCAL_ID = 127
    /** Имя поля в .tsproj; пишется только если стек непустой - старые файлы не меняются. */
    const val JSON_KEY = "ls"

    /** Ключ CPU/GPU-композита кадра. Трансформации живого рига сюда намеренно не входят. */
    data class CompositeCacheKey(val trackId: Int, val frameId: Int, val celStackHash: Long, val renderScale: Int)

    fun compositeKey(trackId: Int, frameId: Int, cell: FrameCell, renderScale: Float): CompositeCacheKey =
        CompositeCacheKey(trackId, frameId, hash(cell), (renderScale.coerceAtLeast(0f) * 1000f).roundToInt())

    /** Слои кадра снизу вверх; файлы разрешены: у слоя 0 - файл самого кадра. */
    fun effective(cell: FrameCell): List<CelLayer> {
        val src = when {
            cell.layers.isEmpty() -> listOf(CelLayer(BASE_ID))
            cell.layers.any { it.id == BASE_ID } -> cell.layers
            else -> normalized(cell.layers).ifEmpty { listOf(CelLayer(BASE_ID)) }
        }
        return src.map { if (it.id == BASE_ID) it.copy(file = cell.file) else it }
    }

    /** Кадр без стека (однослойный, как до 0.9.0). */
    fun isLegacy(cell: FrameCell): Boolean = cell.layers.isEmpty()

    /** Количество слоёв кадра, включая слой 0. */
    fun count(cell: FrameCell): Int = max(1, cell.layers.size)

    /** Список с явным слоем 0 (миграция при первой правке стека). */
    private fun materialized(cell: FrameCell): List<CelLayer> =
        if (cell.layers.isEmpty()) listOf(CelLayer(BASE_ID)) else cell.layers

    /** Наименьший свободный id дополнительного слоя: id малые, они входят в id копий для сцены ([CelRender]). */
    fun nextId(layers: List<CelLayer>): Int {
        val used = layers.mapTo(HashSet()) { it.id }
        var id = BASE_ID + 1
        while (id in used && id < MAX_LOCAL_ID) id++
        return id
    }

    /** Добавить слой с файлом [file] сверху стека (Normal, 100%, видим). Файл пустой или лимит - кадр без изменений. */
    fun added(cell: FrameCell, file: String, name: String = ""): FrameCell {
        val list = materialized(cell)
        if (file.isEmpty() || list.size >= MAX_LAYERS) return cell
        return cell.copy(layers = normalized(list + CelLayer(nextId(list), file, name = name)))
    }

    /**
     * Удалить дополнительный слой. Слой 0 (рисунок кадра) не удаляется - его можно только скрыть: иначе пропадёт
     * файл самого кадра.
     */
    fun removed(cell: FrameCell, id: Int): FrameCell {
        if (id == BASE_ID) return cell
        val list = materialized(cell)
        if (list.none { it.id == id }) return cell
        return cell.copy(layers = normalized(list.filter { it.id != id }))
    }

    /** Поменять параметры слоя [id]; значения приводятся к допустимым. */
    fun updated(cell: FrameCell, id: Int, change: (CelLayer) -> CelLayer): FrameCell {
        val list = materialized(cell)
        if (list.none { it.id == id }) return cell
        return cell.copy(layers = normalized(list.map { if (it.id == id) change(it) else it }))
    }

    /** Сдвинуть дополнительный слой на одну позицию вверх или вниз. Слой 0 всегда внизу. */
    fun moved(cell: FrameCell, id: Int, up: Boolean): FrameCell {
        if (id == BASE_ID) return cell
        val list = materialized(cell).toMutableList()
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return cell
        val j = if (up) i + 1 else i - 1
        if (j < 1 || j >= list.size) return cell
        java.util.Collections.swap(list, i, j)
        return cell.copy(layers = normalized(list))
    }

    /**
     * Глубокое копирование стека для дубля кадра: файлы дополнительных слоёв переименовываются через [mapFile]
     * (вызывающий копирует PNG). Слой 0 получает файл нового кадра отдельно, через сам кадр.
     */
    fun remapped(layers: List<CelLayer>, mapFile: (String) -> String): List<CelLayer> =
        layers.map { if (it.id == BASE_ID || it.file.isEmpty()) it else it.copy(file = mapFile(it.file)) }

    /** Привести список к инварианту: слой 0 первым, id уникальны, значения в допустимых пределах, лимит. */
    fun rekeyDuplicate(layers: List<CelLayer>): List<CelLayer> {
        val used = layers.mapTo(hashSetOf()) { it.id }
        val free = (1..127).filterNot { it in used }.iterator()
        return layers.map { l -> if (l.id == BASE_ID) l else l.copy(id = free.next()) }
    }

    fun belowBase(cell: FrameCell, id: Int): Boolean {
        for (layer in cell.layers) {
            if (layer.id == BASE_ID) return false
            if (layer.id == id) return true
        }
        return false
    }

    fun normalized(layers: List<CelLayer>): List<CelLayer> {
        val seen = HashSet<Int>()
        val out = ArrayList<CelLayer>()
        val base = layers.firstOrNull { it.id == BASE_ID }
        out += sanitize(base ?: CelLayer(BASE_ID)).copy(file = "")
        seen += BASE_ID
        for (l in layers) {
            // id > MAX_LOCAL_ID не допускаем: >= COMMON_BASE_ID слой прочитается как общий, >= SLOT выпадет из экспорта.
            if (l.id == BASE_ID || l.id !in 1..MAX_LOCAL_ID || !seen.add(l.id)) continue
            if (l.file.isEmpty() || out.size >= MAX_LAYERS) continue
            out += sanitize(l)
        }
        if (base != null) {
            val position = layers.takeWhile { it.id != BASE_ID }
                .filter { it.file.isNotEmpty() && it.id in seen }.distinctBy { it.id }.size
            if (position > 0) out.add(position, out.removeAt(0))
        }
        // Только слой 0 с настройками по умолчанию означает однослойный кадр: стек не пишем.
        return if (out.size == 1 && out[0] == CelLayer(BASE_ID)) emptyList() else out
    }

    fun offsets(raw: List<*>, size: Int): List<Float> {
        if (raw.size != size) return emptyList()
        return raw.map { ((it as? Number)?.toFloat()?.takeIf { n -> n.isFinite() } ?: 0f).coerceIn(-1.5f, 1.5f) }
    }

    fun sanitize(l: CelLayer): CelLayer = l.copy(
        blend = BlendMode.coerce(l.blend),
        opacity = if (l.opacity.isFinite()) l.opacity.coerceIn(0f, 1f) else 1f,
        name = l.name.take(40), group = l.group.coerceAtLeast(0),
        warp = offsets(l.warp, 32), perspective = offsets(l.perspective, 8)
    )

    /**
     * Хэш стека для ключа кэша композита (trackId, frameId, celStackHash, renderScale). Меняется при любой правке
     * слоя или его файла, но не зависит от движения костей, контроллеров и физики - те не входят в стек.
     */
    fun hash(cell: FrameCell): Long {
        var h = -3750763034362895579L
        for (l in effective(cell)) {
            h = mix(h, l.id.toLong())
            for (ch in l.file) h = mix(h, ch.code.toLong())
            for (x in l.warp) h = mix(h, x.toRawBits().toLong())
            for (x in l.perspective) h = mix(h, x.toRawBits().toLong())
            h = mix(h, l.blend.toLong())
            h = mix(h, l.opacity.toRawBits().toLong())
            h = mix(h, if (l.visible) 1L else 0L)
            h = mix(h, if (l.clip) 1L else 0L)
            h = mix(h, if (l.skipEffects) 1L else 0L)
        }
        return h
    }

    private fun mix(h: Long, v: Long): Long = (h xor v) * 1099511628211L

    /**
     * Смешать один пиксель [src] поверх [dst] (ARGB, не premultiplied) по режиму [mode] и непрозрачности [opacity].
     * Формула W3C compositing: результат - по альфа-каналу слоя и подложки.
     */
    fun blendPixel(dst: Int, src: Int, mode: Int, opacity: Float): Int {
        val sa = ((src ushr 24) and 0xFF) / 255f * opacity.coerceIn(0f, 1f)
        if (sa <= 0f) return dst
        val da = ((dst ushr 24) and 0xFF) / 255f
        val ra = sa + da - sa * da
        if (ra <= 0f) return 0
        val r = channel(dst, src, 16, mode, sa, da, ra)
        val g = channel(dst, src, 8, mode, sa, da, ra)
        val b = channel(dst, src, 0, mode, sa, da, ra)
        val a = (ra * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun channel(dst: Int, src: Int, shift: Int, mode: Int, sa: Float, da: Float, ra: Float): Int {
        val cb = ((dst ushr shift) and 0xFF) / 255f
        val cs = ((src ushr shift) and 0xFF) / 255f
        val blended = BlendMode.channel(mode, cb, cs)
        val pre = (1f - sa) * da * cb + sa * ((1f - da) * cs + da * blended)
        return ((pre / ra) * 255f).roundToInt().coerceIn(0, 255)
    }

    /**
     * Композит слоёв кадра [layers] (снизу вверх) над прозрачным холстом [width] x [height].
     * Пиксели - ARGB без premultiplied. Скрытые слои пропускаются. Обтравка берёт альфу слоя под ним.
     * Размеры пиксельных массивов обязаны совпадать с холстом; несовпадающие слои пропускаются.
     */
    fun compose(width: Int, height: Int, layers: List<Pair<CelLayer, IntArray>>): IntArray {
        val n = width * height
        val out = IntArray(n)
        var below: IntArray? = null
        for ((layer, px) in layers) {
            if (!layer.visible || layer.opacity <= 0f || px.size != n) continue
            // обтравка без слоя под ним: слой невидим (как в Clipping Mask без основы)
            val clipTo: IntArray? = if (layer.clip) (below ?: continue) else null
            val src = if (clipTo == null) px else IntArray(n) { i ->
                val a = (clipTo[i] ushr 24) and 0xFF
                val s = px[i]
                if (a == 0) 0 else (((s ushr 24) and 0xFF) * a / 255 shl 24) or (s and 0x00FFFFFF)
            }
            for (i in 0 until n) out[i] = blendPixel(out[i], src[i], layer.blend, layer.opacity)
            below = px
        }
        return out
    }

    /** Чтение слоёв из .tsproj: битые записи пропускаются, порядок и инварианты восстанавливаются. */
    fun parse(raw: List<*>): List<CelLayer> = normalized(raw.mapNotNull { item ->
        val m = item as? Map<*, *> ?: return@mapNotNull null
        val id = (m["id"] as? Number)?.toInt() ?: return@mapNotNull null
        val file = m["f"] as? String ?: ""
        CelLayer(
            id = id, file = file,
            blend = BlendMode.coerce((m["b"] as? Number)?.toInt() ?: BlendMode.NORMAL),
            opacity = (m["o"] as? Number)?.toFloat() ?: 1f,
            visible = m["v"] != false,
            clip = m["c"] == true,
            name = m["n"] as? String ?: "",
            group = (m["g"] as? Number)?.toInt() ?: 0,
            groupName = (m["gn"] as? String).orEmpty().take(40),
            warp = offsets((m["w"] as? List<*>).orEmpty(), 32),
            perspective = offsets((m["p"] as? List<*>).orEmpty(), 8),
            skipEffects = m["fx"] == false
        )
    })

    /** Запись одного слоя в .tsproj: значения по умолчанию не пишутся. */
    fun toMap(l: CelLayer): LinkedHashMap<String, Any?> {
        val o = linkedMapOf<String, Any?>("id" to l.id)
        if (l.id != BASE_ID) o["f"] = l.file
        if (l.blend != BlendMode.NORMAL) o["b"] = l.blend
        if (l.opacity != 1f) o["o"] = l.opacity.toDouble()
        if (!l.visible) o["v"] = false
        if (l.clip) o["c"] = true
        if (l.name.isNotEmpty()) o["n"] = l.name
        if (l.group > 0) o["g"] = l.group
        if (l.group > 0 && l.groupName.isNotBlank()) o["gn"] = l.groupName
        if (l.warp.isNotEmpty()) o["w"] = l.warp.map { it.toDouble() }
        if (l.perspective.isNotEmpty()) o["p"] = l.perspective.map { it.toDouble() }
        if (l.skipEffects) o["fx"] = false
        return o
    }
}
