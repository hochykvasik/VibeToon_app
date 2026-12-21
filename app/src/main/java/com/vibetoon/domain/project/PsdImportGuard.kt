package com.vibetoon.domain.project

/**
 * 0.8.37: защита проекта при импорте PSD.
 *
 * Было: «Действия» → «PSD-файл» в открытом проекте ЗАМЕНЯЛ PSD проекта. Файл `assets/source.psd` перезаписывался ещё до
 * разбора, история Undo очищалась, ключи трансформаций слоёв прежнего PSD (id < [MEDIA_ID_BASE]) удалялись, а записи,
 * привязанные к id слоя, но лежащие в других таблицах, оставались: дорожки вершин сеток, пинов, точек Warp/Perspective
 * (их id ≥ [MEDIA_ID_BASE], фильтр их не трогал), сами сетки и пины, привязки 2D-контроллеров, родители, свойства слоёв.
 * Id слоёв PSD - это номера записей файла (у разных PSD одни и те же 1, 2, 3...), поэтому слои нового PSD с совпавшим
 * номером получали сетки, пины и формы контроллеров прежнего PSD, а прежний PSD и его анимация пропадали без отката.
 *
 * Стало: заменить PSD проекта можно только в пустом проекте (нет PSD, слоёв, ключей и 2D-контроллеров). В любом другом
 * случае PSD вставляется изолированно, как «PSD в текущий проект»: новые слои медиа со свежими id из
 * [MediaIdAllocator], своя группа, один шаг Undo; прежние слои, ключи, сетки и привязки не меняются.
 */
object PsdImportGuard {
    enum class Action { REPLACE, INSERT }

    /** Что сделать с PSD: [hasPsd] - у проекта уже есть PSD, [layers] - слоёв медиа, [tracks] - дорожек, [pads] - контроллеров. */
    fun action(hasPsd: Boolean, layers: Int, tracks: Int, pads: Int): Action =
        if (!hasPsd && layers <= 0 && tracks <= 0 && pads <= 0) Action.REPLACE else Action.INSERT

    fun replaceAllowed(hasPsd: Boolean, layers: Int, tracks: Int, pads: Int): Boolean =
        action(hasPsd, layers, tracks, pads) == Action.REPLACE
}
