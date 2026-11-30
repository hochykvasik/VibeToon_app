package com.vibetoon.domain.paint

/**
 * 0.3.0: конструктор своих кистей - операции со списком (создать, дублировать, переименовать, удалить, сохранить
 * черновик) с проверками лимитов. Чистые функции: список и текстуры на входе, новый список (или ошибка) на выходе;
 * ViewModel только сохраняет результат. Ошибка - русский текст (переводится i18n), список при ошибке не меняется.
 */
object BrushStudio {
    class Result(val list: List<BrushPreset>, val textures: Map<String, BrushTexture>, val error: String? = null, val selected: String? = null) {
        val ok: Boolean get() = error == null
    }

    const val ERR_FULL = "Своих кистей уже 100: удалите ненужные"
    const val ERR_MISSING = "Кисть не найдена"

    /** Новая кисть из настроек [p] (цвет не хранится) - в конец списка. */
    fun create(list: List<BrushPreset>, textures: Map<String, BrushTexture>, p: BrushParams): Result {
        if (list.size >= BrushExchange.MAX_BRUSHES) return Result(list, textures, ERR_FULL)
        val b = BrushExchange.fromCurrent(p, BrushExchange.suggestName(p, list), list.map { it.id }.toSet())
        return Result(list + b, textures, selected = b.id)
    }

    /** Копия кисти (те же текстуры) сразу после оригинала. */
    fun duplicate(list: List<BrushPreset>, textures: Map<String, BrushTexture>, id: String): Result {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return Result(list, textures, ERR_MISSING)
        if (list.size >= BrushExchange.MAX_BRUSHES) return Result(list, textures, ERR_FULL)
        val src = list[i]
        val nid = BrushExchange.freshId(list.map { it.id }.toSet() + BrushPresets.all().map { it.id })
        val copy = BrushPreset(nid, BrushExchange.cleanTitle("${src.title.take(BrushExchange.MAX_TITLE - 9)} (копия)", src.title), src.params.copy(presetId = nid))
        return Result(list.subList(0, i + 1) + copy + list.subList(i + 1, list.size), textures, selected = nid)
    }

    /** Новое имя: управляющие символы убираются, пустое имя оставляет прежнее. */
    fun rename(list: List<BrushPreset>, textures: Map<String, BrushTexture>, id: String, title: String): Result {
        if (list.none { it.id == id }) return Result(list, textures, ERR_MISSING)
        return Result(list.map { if (it.id == id) it.copy(title = BrushExchange.cleanTitle(title, it.title)) else it }, textures, selected = id)
    }

    /** Удаление; текстуры, на которые больше никто не ссылается, тоже уходят. */
    fun delete(list: List<BrushPreset>, textures: Map<String, BrushTexture>, id: String): Result {
        if (list.none { it.id == id }) return Result(list, textures, ERR_MISSING)
        val out = list.filter { it.id != id }
        return Result(out, prune(out, textures), selected = out.firstOrNull()?.id)
    }

    /**
     * Сохранение черновика [draft] (новая или существующая кисть) с текстурами черновика [draftTextures]: параметры
     * проверяются ([BrushExtras.sanitize]), кончик/узор без текстуры выключаются, бюджет текстур - [BrushTextures.BUDGET_BYTES].
     */
    fun save(list: List<BrushPreset>, textures: Map<String, BrushTexture>, draft: BrushPreset, draftTextures: Map<String, BrushTexture>): Result {
        val exists = list.any { it.id == draft.id }
        if (!exists && list.size >= BrushExchange.MAX_BRUSHES) return Result(list, textures, ERR_FULL)
        val all = textures + draftTextures
        var e = BrushExtras.sanitize(draft.params.ext, SpeedThickness.maxFor(draft.params))
        if (e.tipId != null && all[e.tipId] == null) e = e.copy(tipId = null)
        if (e.patternId != null && all[e.patternId] == null) e = e.copy(patternId = null)
        val id = if (BrushExchange.isCustom(draft.id) && draft.id != BrushExchange.ID_PREFIX) draft.id else BrushExchange.freshId(list.map { it.id }.toSet() + BrushPresets.all().map { it.id })
        val fixed = BrushPreset(id, BrushExchange.cleanTitle(draft.title, BrushExchange.suggestName(draft.params, list)),
            draft.params.copy(presetId = id, color = BrushParams().color, ext = e))
        val out = if (list.any { it.id == id }) list.map { if (it.id == id) fixed else it } else list + fixed
        val tex = prune(out, all)
        if (BrushTextures.encodedSize(tex.values) > BrushTextures.BUDGET_BYTES) return Result(list, textures, TextureError.BUDGET.ru)
        return Result(out, tex, selected = id)
    }

    /** «Сбросить кисть»: все расширенные параметры по умолчанию (штрих как у обычной кисти 0.2). */
    fun reset(p: BrushParams): BrushParams = p.copy(ext = BrushExtras.DEFAULT)

    /** Только используемые текстуры. */
    fun prune(list: List<BrushPreset>, textures: Map<String, BrushTexture>): Map<String, BrushTexture> {
        val used = BrushExchange.referencedTextures(list)
        return textures.filterKeys { it in used }
    }
}

/**
 * Песочница конструктора: штампы пробных мазков копятся здесь (не в проекте) и рисуются во временную цель GPU.
 * Предел [maxDabs] - защита памяти: переполненная песочница не принимает новые штампы, пока её не очистят.
 */
class BrushSandbox(val width: Int = 640, val height: Int = 360, private val maxDabs: Int = 40000) {
    private var data = FloatArray(DabStroker.STRIDE * 1024)
    var count = 0
        private set
    val full: Boolean get() = count >= maxDabs

    /** Добавляет штампы; false - песочница заполнена (лишнее отброшено). */
    fun add(dabs: FloatArray): Boolean {
        val n = dabs.size / DabStroker.STRIDE
        if (n == 0) return true
        val room = maxDabs - count
        val take = minOf(n, room.coerceAtLeast(0))
        if (take > 0) {
            val need = (count + take) * DabStroker.STRIDE
            if (need > data.size) data = data.copyOf(maxOf(need, data.size * 2))
            System.arraycopy(dabs, 0, data, count * DabStroker.STRIDE, take * DabStroker.STRIDE)
            count += take
        }
        return take == n
    }

    fun clear() { count = 0 }

    fun snapshot(): FloatArray = data.copyOf(count * DabStroker.STRIDE)

    /**
     * Точка касания в области [viewW] x [viewH] (картинка песочницы вписана с сохранением пропорций и по центру) ->
     * пиксели песочницы; null - мимо картинки или неверный размер области.
     */
    fun toSandbox(x: Float, y: Float, viewW: Float, viewH: Float): Pair<Float, Float>? {
        if (!(viewW > 0f && viewH > 0f) || !x.isFinite() || !y.isFinite()) return null
        val k = minOf(viewW / width, viewH / height)
        val ox = (viewW - width * k) / 2f; val oy = (viewH - height * k) / 2f
        val sx = (x - ox) / k; val sy = (y - oy) / k
        if (sx < -1f || sy < -1f || sx > width + 1f || sy > height + 1f) return null
        return sx.coerceIn(0f, width.toFloat()) to sy.coerceIn(0f, height.toFloat())
    }

    /** Экранных px в пикселе песочницы (для единицы скорости). */
    fun scale(viewW: Float, viewH: Float): Float = if (viewW > 0f && viewH > 0f) minOf(viewW / width, viewH / height) else 1f
}
