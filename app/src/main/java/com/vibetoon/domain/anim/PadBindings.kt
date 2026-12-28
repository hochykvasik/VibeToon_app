package com.vibetoon.domain.anim

/**
 * Дубль слоя (и PSD-копия, и копия папки): привязка слоя к 2D-контроллерам переходит на копию.
 *
 * Формы, трансформации и деформации узлов ([PadTarget.shapes], [PadTarget.xforms], [PadTarget.defs]) копируются как есть:
 * ΔV задаётся долями слоя, а копия получает ту же сетку (MeshScope переносит сетку вместе с рисунком). Если сетка у копии
 * другая, [PadTarget.fits] отсекает формы сам - ничего не ломается. Трансформации и деформации (xforms, defs) не зависят
 * от сетки и действуют на копии сразу.
 *
 * Чистый Kotlin без Android: проверяется юнит-тестами. Вызывающий сохраняет порядок контроллеров и их ключи.
 */
object PadBindings {

    /** Контроллеры [pads], где слой [from] привязан, с добавленной привязкой слоя [to] (та же запись, новый id слоя). */
    fun cloned(pads: List<ParamPad>, from: Int, to: Int): List<ParamPad> {
        if (from == to || from < 0 || to < 0) return pads
        if (pads.none { it.target(from) != null && it.target(to) == null }) return pads
        return pads.map { p ->
            val t = p.target(from)
            if (t == null || p.target(to) != null) p
            else p.copy(targets = p.targets + PadTarget(to, t.vertexCount, t.shapes, t.xforms, t.defs))
        }
    }
}
