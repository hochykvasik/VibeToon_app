package com.vibetoon.domain.anim

import com.vibetoon.domain.project.BONE_ID_BASE
import com.vibetoon.domain.project.Clip
import com.vibetoon.domain.project.MEDIA_ID_BASE
import com.vibetoon.nativebridge.LayerKind

/**
 * 0.8.34: ножницы по слою PSD.
 *
 * Было: «Разрезать» отказывал слоям PSD («слои PSD - позже»): у проекта один PSD-источник, и второй экземпляр слоя PSD
 * с тем же id завести нельзя. Стало: левая часть - сам слой PSD (источник, его правки кистью и Liquify остаются на
 * месте), правая - новый слой-картинка с текущими пикселями слоя (тот же путь, что «Дублировать» слой PSD: перевод
 * координат PSD -> холст, ключи, деформеры, эффекты, свойства, группа, место в стопке над исходным). Плашки - половины
 * [com.vibetoon.domain.project.TimelineSplit.clipsInside]; всё вместе с остальными выделенными плашками - одна запись
 * Undo. Пиксели читаются асинхронно; если за это время плашки слоёв изменились, разрезание не применяется.
 *
 * Обрезка краёв плашки слоя PSD (тянуть край) запретов не имела и не меняется. Чистая логика - unit-тесты (Release0834Test).
 */
object PsdSplit {
    /** Узел - слой PSD с пикселями (не группа, не медиа-слой, не кость). */
    fun isPsdLeaf(id: Int, isMedia: Boolean, kind: LayerKind?): Boolean =
        id in 0 until MEDIA_ID_BASE && id < BONE_ID_BASE && !isMedia && kind == LayerKind.LAYER

    /** Плашки слоёв не изменились, пока читались пиксели (иначе половины посчитаны для другой плашки). */
    fun unchanged(before: Map<Int, Clip>, now: Map<Int, Clip>): Boolean = before == now
}
