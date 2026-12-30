package com.vibetoon.domain.render

import com.vibetoon.domain.anim.Effect
import com.vibetoon.domain.anim.EffectMath
import com.vibetoon.domain.anim.FrameEcho

/**
 * 0.8.39: бюджет эффектов ПРЕВЬЮ во время Play (холст редактора). Экспорт, пауза, снимки символов и миниатюры его не
 * видят: финальный кадр - всегда полный бюджет.
 *
 * Причина (устройство пользователя, Xiaomi Pad 7 3K, проект на 64 слоя): «Отголоски кадров» + «Размытие движения» на
 * группе с сетками. Отголоски группы - N копий всего поддерева (сетки, скининг) в позе прошлых кадров, у каждой копии -
 * свой буфер наложения; размытие группы - проходы на весь экран 3K. Кэш групп такую группу не держит (поза копий меняется
 * каждый кадр), поэтому всё это - каждый кадр Play.
 *
 * Уровни: [FULL] - как в редакторе; [LIGHT] - отголосков не больше [ECHO_LIGHT], выборок размытия (Blur, Glow, Shadow,
 * обводки) не больше 48 (BlurTapPolicy.h); [HEAVY_OFF] - «Отголоски кадров», Gaussian/Motion/Zoom Blur на время Play не
 * рисуются, выборок размытия у остальных - не больше 32.
 *
 * Инварианты: (1) ключи, параметры, порядок и «глазик» эффектов не меняются - фильтр работает над картой для отрисовки
 * и возвращает новые списки только там, где что-то убрано (прочие списки - те же объекты: кэш записей 0.7.2 их узнаёт);
 * (2) дорожки параметров привязаны к слоту эффекта ([Effect.slot]), а не к позиции - удаление из списка ключи не сдвигает;
 * (3) на паузе уровень сбрасывается в [FULL]; (4) уровень растёт только при стойком отставании Play ([Controller]), не
 * дёргается туда-обратно внутри одного Play.
 */
object FxBudget {
    const val FULL = 0
    const val LIGHT = 1
    const val HEAVY_OFF = 2

    /** Копий «Отголосков кадров» на облегчённом уровне - не больше. */
    const val ECHO_LIGHT = 2

    /** Эффекты, которые [HEAVY_OFF] выключает на время Play (многовыборочные проходы и копии поддерева). */
    val HEAVY_OFF_TYPES: Set<Int> = setOf(EffectMath.FRAME_ECHO, EffectMath.BLUR, EffectMath.MOTION, EffectMath.ZOOM)

    /** Эффекты, цену которых бюджет снижает (размытие по спирали, копии поддерева). */
    val HEAVY_TYPES: Set<Int> = HEAVY_OFF_TYPES + setOf(EffectMath.GLOW, EffectMath.SHADOW, EffectMath.INNER_GLOW, EffectMath.EDGE_GLOW,
        EffectMath.CONTOUR_GRADIENT, EffectMath.STROKE_TAPER, EffectMath.PRECIPITATION)   // 0.9.0: осадки - 3 глубины x 9 ячеек на пиксель

    /** Есть ли среди включённых эффектов тяжёлые (иначе бюджет ничего не даёт - и уведомлять не о чем). */
    fun heavyIn(fx: Map<Int, List<Effect>>): Boolean = fx.values.any { l -> l.any { it.enabled && it.type in HEAVY_TYPES } }

    /** 0.8.40: есть ли среди включённых эффектов тяжёлый эффект ИМЕННО НА ГРУППЕ ([groupIds]). */
    fun heavyGroupIn(fx: Map<Int, List<Effect>>, groupIds: Set<Int>): Boolean =
        groupIds.isNotEmpty() && fx.any { (id, l) -> id in groupIds && l.any { it.enabled && it.type in HEAVY_TYPES } }

    /** Предел копий «Отголосков кадров» на уровне [level]. */
    fun echoMax(level: Int): Int = if (level >= LIGHT) ECHO_LIGHT else FrameEcho.MAX

    /**
     * Карта эффектов для отрисовки превью на уровне [level]. Ниже [HEAVY_OFF] - та же карта. Иначе убраны эффекты
     * [HEAVY_OFF_TYPES]; слой без оставшихся эффектов - без записи; списки без таких эффектов - те же объекты.
     */
    fun preview(fx: Map<Int, List<Effect>>, level: Int): Map<Int, List<Effect>> {
        if (level < HEAVY_OFF || fx.isEmpty()) return fx
        if (fx.values.none { l -> l.any { it.type in HEAVY_OFF_TYPES } }) return fx
        val out = LinkedHashMap<Int, List<Effect>>(fx.size)
        for ((id, l) in fx) {
            if (l.none { it.type in HEAVY_OFF_TYPES }) { out[id] = l; continue }
            val v = l.filter { it.type !in HEAVY_OFF_TYPES }
            if (v.isNotEmpty()) out[id] = v
        }
        return out
    }

    /** Уровень в начале Play: слабое устройство или перегрев - сразу облегчённый (только если тяжёлые эффекты есть). */
    fun startLevel(heavy: Boolean, lowTier: Boolean, thermalHot: Boolean): Int = if (heavy && (lowTier || thermalHot)) LIGHT else FULL

    /** Уведомление (RU - ключ перевода) при переходе на уровень [level]; null - не уведомлять. */
    fun noticeText(level: Int): String? = when (level) {
        LIGHT -> "Play тяжёлый для устройства: размытие и «Отголоски кадров» временно упрощены. Ключи и настройки эффектов не изменены, пауза и экспорт - в полном качестве"
        HEAVY_OFF -> "Play тяжёлый для устройства: размытие и «Отголоски кадров» временно скрыты на время Play. Ключи и настройки эффектов не изменены, пауза и экспорт - в полном качестве"
        else -> null
    }

    /** Уведомлять ли о переходе на [level]: один раз за проект на каждый уровень. */
    fun noticeDue(level: Int, shown: Set<Int>): Boolean = level > FULL && level !in shown

    /**
     * Рост уровня по отставанию Play (как «Авто» разрешения: окно vsync, доля опозданий). [onTick] - один vsync Play:
     * [behind] - отставание показа от часов в кадрах, [proxyAtMin] - «Разрешение при Play» уже на наименьшей ступени (или
     * задано вручную). [FULL] -> [LIGHT] - при первом окне с опозданиями; [LIGHT] -> [HEAVY_OFF] - только когда разрешение
     * снижать уже некуда (сначала дешёвые меры, потом выключение). После шага - разогрев.
     */
    class Controller(start: Int = FULL, refreshHz: Float = 60f) {
        var level: Int = start.coerceIn(FULL, HEAVY_OFF)
            private set
        private val graceTicks = PlaybackProxy.AutoScale.ticksFor(GRACE_TICKS, refreshHz)
        private val windowTicks = PlaybackProxy.AutoScale.ticksFor(WINDOW, refreshHz)
        private var grace = graceTicks
        private var ticks = 0
        private var late = 0

        /** true - уровень вырос. */
        fun onTick(behind: Int, proxyAtMin: Boolean): Boolean {
            if (level >= HEAVY_OFF) return false
            if (grace > 0) { grace--; return false }
            ticks++
            if (behind >= LATE_FRAMES) late++
            if (ticks < windowTicks) return false
            val slow = late * 100 >= ticks * LATE_PERCENT
            ticks = 0; late = 0
            if (!slow) return false
            if (level == LIGHT && !proxyAtMin) return false
            level++
            grace = graceTicks
            return true
        }

        companion object {
            const val GRACE_TICKS = 45
            const val WINDOW = 60
            const val LATE_FRAMES = 2
            const val LATE_PERCENT = 30
        }
    }
}
