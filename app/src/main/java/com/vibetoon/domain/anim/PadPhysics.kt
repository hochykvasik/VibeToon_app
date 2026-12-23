package com.vibetoon.domain.anim

/**
 * 0.8.25 (Бета): упрощённая физика в стиле Live2D поверх 2D-контроллеров.
 *
 * Группа физики ([PhysGroup]) связывает ВХОДНОЙ контроллер (например «Голова»: X - поворот, Y - наклон) с цепочкой из
 * 1-3 звеньев-маятников ([PhysSeg]) и ВЫХОДАМИ ([PhysOut]) на оси других контроллеров (например «Волосы X», «Волосы Y»).
 * Когда точка входного контроллера движется (по ключам таймлайна), звенья отстают, раскачиваются и успокаиваются; их
 * отставание добавляется к значению выходных осей - и уже эти контроллеры двигают свои сетки и трансформации.
 *
 * Модель (одна на обе оси, вектор (x, y); +Y - ВВЕРХ, как на площадке контроллера, где v = 1 - верх):
 *  - вход R = ((u − 0.5)·2·[PhysGroup.inX], (v − 0.5)·2·[PhysGroup.inY]) - положение «корня» (головы);
 *  - звено i следует за родителем A (корень или предыдущее звено): сначала через запаздывание «Отклик» (фильтр первого
 *    порядка с τ = (1 − response)·[PhysMath.TAU_MAX]), затем пружина с затуханием в системе родителя:
 *    x'' = −ω²·x − 2ζω·x' − g·A''  (x - отставание звена от родителя, ω - «Жёсткость», ζ - «Затухание», g - «Влияние»);
 *  - выход звена k - его отставание от корня L = (A_k + x_k) − R, в покое ноль; к оси цели прибавляется 0.5·scale·L.
 * Система линейна и одинакова по осям, поэтому диагональ (X + Y) - точно сумма движений по осям, знак Y не меняется.
 *
 * Шаг интегрирования фиксированный - [PhysMath.DT] (60 Гц, как «Calculate FPS: 60» в Live2D): кадр проекта делится на
 * равные подшаги (не больше [PhysMath.MAX_SUB]), вход берётся на дробном кадре. На таймлайне расчёт детерминирован:
 * кадр N всегда = последовательный расчёт с кадра 0 ([PhysEval] хранит отставания всех посчитанных кадров - перемотка
 * назад читает готовое, вперёд досчитывает; большого dt при скачке плейхеда не бывает). Живой предпросмотр
 * ([PhysLive]) ограничивает dt и пропускает паузы. Всё в этом файле - чистый Kotlin без Android.
 */
data class PhysSeg(
    /** 0..1 - собственная частота качания [PhysMath.F_MIN]..[PhysMath.F_MAX] Гц (мягкая длинная прядь - низкая). */
    val stiffness: Float = 0.45f,
    /** 0..1 - доля критического затухания (0 - качается долго, 1 - без перелёта). */
    val damping: Float = 0.3f,
    /** 0..[PhysMath.MAX_INFLUENCE] - насколько движение родителя раскачивает звено (размах). */
    val influence: Float = 1f,
    /** 0..1 - как быстро звено замечает движение (1 - сразу, 0 - запаздывание [PhysMath.TAU_MAX] с). */
    val response: Float = 1f
) {
    fun clean(): PhysSeg = PhysSeg(PhysMath.c01(stiffness, 0.45f), PhysMath.c01(damping, 0.3f),
        PhysMath.clampF(influence, 0f, PhysMath.MAX_INFLUENCE, 1f), PhysMath.c01(response, 1f))
}

/**
 * Выход: отставание звена [seg] (−1 - последнего) по компоненте [comp] (0 - X, 1 - Y) прибавляется к оси [axis]
 * (0 - X, 1 - Y) контроллера [pad] с множителем [scale] (минус - отражение).
 */
data class PhysOut(val pad: Int, val axis: Int, val comp: Int, val seg: Int = -1, val scale: Float = 1f) {
    fun clean(): PhysOut = PhysOut(pad, if (axis == 1) 1 else 0, if (comp == 1) 1 else 0, seg.coerceIn(-1, PhysMath.MAX_SEGS - 1),
        PhysMath.clampF(scale, -PhysMath.MAX_SCALE, PhysMath.MAX_SCALE, 1f))
}

/** Группа физики: вход (контроллер [input] с весами осей), цепочка [segs] и выходы [outs]. */
data class PhysGroup(
    val id: Int,
    val name: String,
    val input: Int,
    val segs: List<PhysSeg> = listOf(PhysSeg()),
    val outs: List<PhysOut> = emptyList(),
    /** Вес входа по X и по Y (−2..2; 0 - ось не раскачивает). */
    val inX: Float = 1f,
    val inY: Float = 1f,
    val enabled: Boolean = true,
    /**
     * 0.8.27: «Тип» оси входа (как столбец Type входа в Live2D): куда ось качает корень - 0 «влево-вправо» (X цепочки),
     * 1 «вверх-вниз» (Y цепочки). По умолчанию X оси -> X цепочки, Y -> Y (как в 0.8.25). Ползунку можно задать
     * «вверх-вниз» - тогда его движение раскачивает цепочку по вертикали.
     */
    val inXDir: Int = 0,
    val inYDir: Int = 1,
    /**
     * 0.8.27: вход «Дыхание» (как Breath в Live2D): плавный цикл sin, сам, без ключей. [breath] - размах (доли полуоси,
     * минус - отражение; 0 - выключено), [breathDir] - тип (0 «влево-вправо», 1 «вверх-вниз»), [breathRate] - скорость,
     * циклов в минуту ([PhysMath.BREATH_MIN]..[PhysMath.BREATH_MAX]). Дыхание приходит на выходы целиком (а не только
     * отставанием, как движение контроллера): своего вида у дыхания нет - выход и есть «вдох-выдох».
     */
    val breath: Float = 0f,
    val breathDir: Int = 0,
    val breathRate: Float = PhysMath.BREATH_DEF,
    /**
     * 0.8.30: «Без шва на стыке цикла»: скорость «Дыхания» подгоняется к целому числу циклов за длину анимации
     * ([PhysMath.breathRateFor]), а цепочка на кадре 0 уже качается так, как в конце цикла (разгон
     * [PhysMath.PREROLL_SEC] до кадра 0) - при повторе Play и в зацикленном экспорте нет скачка дыхания и звеньев.
     * Новые группы - вкл.; группы из проектов 0.8.27-0.8.29 - выкл. (как раньше).
     */
    val breathLoop: Boolean = false
) {
    /** Расчёт движения тот же (вход, веса, типы, дыхание, звенья, вкл.) - отличаются только выходы или имя: кэш годен. */
    fun sameDynamics(o: PhysGroup): Boolean = input == o.input && inX == o.inX && inY == o.inY && enabled == o.enabled && segs == o.segs &&
        inXDir == o.inXDir && inYDir == o.inYDir && breath == o.breath && breathDir == o.breathDir && breathRate == o.breathRate &&
        breathLoop == o.breathLoop

    fun clean(): PhysGroup = PhysGroup(id, name.take(PhysMath.MAX_NAME), input,
        segs.take(PhysMath.MAX_SEGS).map { it.clean() }.ifEmpty { listOf(PhysSeg()) },
        outs.take(PhysMath.MAX_OUTS).map { it.clean() },
        PhysMath.clampF(inX, -PhysMath.MAX_IN, PhysMath.MAX_IN, 1f), PhysMath.clampF(inY, -PhysMath.MAX_IN, PhysMath.MAX_IN, 1f), enabled,
        if (inXDir == 1) 1 else 0, if (inYDir == 0) 0 else 1,
        PhysMath.clampF(breath, -PhysMath.MAX_IN, PhysMath.MAX_IN, 0f), if (breathDir == 1) 1 else 0,
        PhysMath.clampF(breathRate, PhysMath.BREATH_MIN, PhysMath.BREATH_MAX, PhysMath.BREATH_DEF), breathLoop)

    /** Есть вход «Дыхание». */
    val breathing: Boolean get() = breath != 0f
}

object PhysMath {
    const val DT = 1f / 60f
    const val MAX_SUB = 8
    /**
     * 0.8.29: подшагов на кадр таймлайна не больше 60 (fps 1): шаг расчёта всегда не длиннее [DT]. Раньше при fps ниже
     * 8 подшагов было 8 и шаг доходил до 1/8 с - у жёсткого звена (ω ≈ 25 рад/с) ω·dt > 2, полунеявный Эйлер терял
     * устойчивость, и цепочка «взрывалась» до упора [LAG_MAX].
     */
    const val MAX_SUB_TIMELINE = 60
    /** 0.8.29: предел устойчивости шага (ω·dt) полунеявного Эйлера с запасом - проверяется тестами. */
    const val STABLE_WDT = 1.2f
    const val F_MIN = 0.4f
    const val F_MAX = 4f
    const val TAU_MAX = 0.25f
    const val ZETA_MIN = 0.02f
    /** Предел отставания (доли полуоси входа): защита от «улёта» при сбое; обычное движение до него не доходит. */
    const val LAG_MAX = 4f
    const val MAX_INFLUENCE = 2f
    const val MAX_SCALE = 3f
    const val MAX_IN = 2f
    /** 0.8.30: групп физики до 32 (было 16): 20+ групп выбираются вертикальным списком окна «Физика». 0.8.32: до 50. */
    const val MAX_GROUPS = 50
    const val MAX_SEGS = 3
    /**
     * 0.8.32: время (с), на которое растягивается толчок звену от излома скорости корня (стык линейных ключей). 0.045 -
     * рывок на стыке линейных ключей вдвое меньше (0.064 -> 0.029 по второй разности), запаздывание звеньев цепочки сохраняется.
     */
    const val KICK_T = 0.045f
    /**
     * 0.8.35: предел толчка звену, единиц корня в с² (ускорение от изменения скорости родителя). Остаточная «пружинность»
     * по X на резких разворотах: разворот (влево -> вправо за доли секунды) меняет скорость корня вдвое сильнее обычного
     * движения - звено получало весь этот толчок и долго качалось. Толчок теперь не больше [KICK_MAX_ACC]·dt за подшаг:
     * на развороте -1 -> +1 -> -1 за 0.5 с пик отставания меньше примерно на четверть (0.75 -> 0.54), плавные движения
     * и линейные ключи за 1 с не меняются (их толчок в разы меньше предела). Обе оси, редактор и экспорт - одно ядро.
     */
    const val KICK_MAX_ACC = 120f
    /**
     * 0.8.33: полуширина окна сглаживания корня по ключам таймлайна, с. Линейные ключи дают излом скорости входа на
     * каждом ключе (лево -> центр -> право): отставание звеньев (положение относительно корня) получало излом той же
     * величины - волосы «дёргались» на ключах. Корень для звеньев и для отсчёта отставания - среднее входа по окну
     * +-KEY_SMOOTH_SEC: излом скорости растягивается на 2*KEY_SMOOTH_SEC, как у плавного движения пальцем в «Пробе пальцем».
     * Удержание (ключ без движения) не меняется: среднее постоянного входа - тот же вход.
     */
    const val KEY_SMOOTH_SEC = 0.125f
    /** Отсчётов входа в окне сглаживания (без выделений памяти). */
    const val KEY_SMOOTH_TAPS = 8
    const val MAX_OUTS = 8
    const val MAX_NAME = 40
    /** 0.8.27: скорость «Дыхания», циклов в минуту: медленно 4 (15 с на цикл) .. быстро 60 (1 с); по умолчанию 15 (4 с). */
    const val BREATH_MIN = 4f
    const val BREATH_MAX = 60f
    const val BREATH_DEF = 15f
    /** Кадров в кэше расчёта не больше (дальше - последний посчитанный кадр). */
    const val MAX_FRAMES = 100_000
    /**
     * Чисел в кэше отставаний не больше (~12,8 МБ): много групп - меньше кадров в кэше (см. [maxFrames]). 0.8.32: было 2 млн
     * (~8 МБ) при 32 группах; при 50 группах кэш держит те же ~10 600 кадров (7 минут при 24 fps), растёт по мере расчёта.
     */
    const val MAX_CACHE_FLOATS = 3_200_000

    /** Предел кадров кэша для [stride] чисел на кадр. */
    fun maxFrames(stride: Int): Int = if (stride <= 0) MAX_FRAMES else minOf(MAX_FRAMES, MAX_CACHE_FLOATS / stride - 1).coerceAtLeast(1)
    /** Живой предпросмотр: шаг больше - укорачивается; пауза дольше [LIVE_GAP] - пропускается (без рывка). */
    const val LIVE_MAX_DT = 1f / 15f
    const val LIVE_GAP = 0.25f

    /** Чисел состояния на звено: Af(2), Aprev(2), скорость родителя(2), x(2), v(2). */
    const val SEG_STRIDE = 10
    /** Чисел состояния на группу: прошлый корень (2) + звенья. */
    const val GROUP_STRIDE = 2 + SEG_STRIDE * MAX_SEGS
    /** Коэффициентов на звено: ω, ζ, g, τ. */
    const val COEF = 4

    fun c01(v: Float, def: Float): Float = clampF(v, 0f, 1f, def)
    fun clampF(v: Float, lo: Float, hi: Float, def: Float): Float = if (!v.isFinite()) def else if (v < lo) lo else if (v > hi) hi else v

    /** Собственная частота звена, рад/с. */
    fun omega(s: PhysSeg): Float = (2.0 * Math.PI).toFloat() * (F_MIN + c01(s.stiffness, 0.45f) * (F_MAX - F_MIN))
    fun zeta(s: PhysSeg): Float = ZETA_MIN + c01(s.damping, 0.3f) * (1f - ZETA_MIN)
    fun tau(s: PhysSeg): Float = (1f - c01(s.response, 1f)) * TAU_MAX

    /** Вход на оси (значение оси 0..1) -> положение корня: центр оси - 0, края - ±вес. +Y (v -> 1) - вверх. */
    fun root(axisValue: Float, weight: Float): Float = (ParamPadMath.clamp01(axisValue) - 0.5f) * 2f * weight

    /**
     * 0.8.27: корень от контроллера по компоненте [comp] цепочки (0 - X, 1 - Y): оси входа складываются по своим «Типам».
     * [hasY] - у контроллера есть ось Y (у ползунка нет: его Y не качает цепочку).
     */
    fun ctrlRoot(g: PhysGroup, u: Float, v: Float, hasY: Boolean, comp: Int): Float {
        var r = 0f
        if (g.inXDir == comp) r += root(u, g.inX)
        if (hasY && g.inYDir == comp) r += root(v, g.inY)
        return r
    }

    /** 0.8.27: «Дыхание» по компоненте [comp] в момент [tSec] (секунды от кадра 0): размах·sin(2π·скорость/60·t). */
    fun breathAt(g: PhysGroup, tSec: Float, comp: Int): Float = breathAtRate(g, g.breathRate, tSec.toDouble(), comp)

    /** Скорость «Дыхания» по компоненте (производная) - старт цепочки без толчка. */
    fun breathVel(g: PhysGroup, tSec: Float, comp: Int): Float = breathVelRate(g, g.breathRate, tSec.toDouble(), comp)

    /** 0.8.30: «Дыхание» со скоростью [rate] (циклов в минуту) в момент [tSec] (double: без дрейфа на долгом Play). */
    fun breathAtRate(g: PhysGroup, rate: Float, tSec: Double, comp: Int): Float {
        if (g.breath == 0f || g.breathDir != comp || !tSec.isFinite() || !(rate > 0f)) return 0f
        return g.breath * kotlin.math.sin(breathPhase(rate, tSec))
    }

    fun breathVelRate(g: PhysGroup, rate: Float, tSec: Double, comp: Int): Float {
        if (g.breath == 0f || g.breathDir != comp || !tSec.isFinite() || !(rate > 0f)) return 0f
        val w = (2.0 * Math.PI).toFloat() * rate / 60f
        return g.breath * w * kotlin.math.cos(breathPhase(rate, tSec))
    }

    /** Фаза в пределах одного цикла (точно и на больших t: без потери точности float; отрицательное t - тоже). */
    private fun breathPhase(rate: Float, tSec: Double): Float {
        val cycles = tSec * rate / 60.0
        return ((cycles - kotlin.math.floor(cycles)) * 2.0 * Math.PI).toFloat()
    }

    /** Секунд в цикле «Дыхания». */
    fun breathPeriod(g: PhysGroup): Float = 60f / clampF(g.breathRate, BREATH_MIN, BREATH_MAX, BREATH_DEF)

    // ---- 0.8.30: «Дыхание» без шва на стыке цикла анимации

    /** Разгон цепочки до кадра 0 не короче (с) - кадр 0 качается как конец цикла. */
    const val PREROLL_SEC = 8f
    /** Разгон не длиннее (с): правка ползунка с 32 дышащими группами - не больше ~70 тыс. шагов звеньев. */
    const val PREROLL_MAX_SEC = 30f

    /** Циклов «Дыхания» за длину анимации [loopSec] при «Без шва»: ближайшее целое к скорости, не меньше 1. */
    fun breathCycles(g: PhysGroup, loopSec: Float): Int {
        if (!(loopSec > 0f) || !loopSec.isFinite()) return 0
        val r = clampF(g.breathRate, BREATH_MIN, BREATH_MAX, BREATH_DEF)
        return kotlin.math.round(r * loopSec / 60f).toInt().coerceAtLeast(1)
    }

    /**
     * Скорость «Дыхания» на таймлайне (циклов в минуту): с «Без шва» и известной длиной анимации [loopSec] - ровно
     * [breathCycles] циклов за анимацию (кадр «длина» = кадр 0, повтор Play без скачка); иначе - как задано.
     */
    fun breathRateFor(g: PhysGroup, loopSec: Float): Float {
        val r = clampF(g.breathRate, BREATH_MIN, BREATH_MAX, BREATH_DEF)
        if (!g.breathLoop) return r
        val n = breathCycles(g, loopSec)
        return if (n <= 0) r else n * 60f / loopSec
    }

    /** Секунд в цикле с учётом подгонки к анимации. */
    fun breathPeriodFor(g: PhysGroup, loopSec: Float): Float = 60f / breathRateFor(g, loopSec)

    /** Подшагов на кадр при [fps]: шаг не больше [DT] (0.8.29: до [MAX_SUB_TIMELINE] подшагов - и при fps 1). */
    fun substeps(fps: Int): Int {
        val f = fps.coerceIn(1, 240)
        val n = kotlin.math.ceil((1f / f) / DT - 1e-4f).toInt()
        return n.coerceIn(1, MAX_SUB_TIMELINE)
    }

    // ---- 0.8.29: что значат ползунки звена в понятных числах (строка под ползунками окна «Физика»)

    /** Частота качания звена, Гц («Жёсткость»). */
    fun freqHz(s: PhysSeg): Float = F_MIN + c01(s.stiffness, 0.45f) * (F_MAX - F_MIN)

    /** За сколько секунд размах качания падает до 5 % («Затухание» и «Жёсткость»): ln 20 / (ζω). */
    fun settleSec(s: PhysSeg): Float = (kotlin.math.ln(20.0).toFloat() / (zeta(s) * omega(s))).coerceAtMost(SETTLE_MAX)
    const val SETTLE_MAX = 60f

    /** Запаздывание звена, с («Отклик»: 1 - сразу). */
    fun delaySec(s: PhysSeg): Float = tau(s)

    /** Выходная ось: значение оси + добавка физики, в 0..1 (у края - мягко, см. [softAdd]). */
    fun output(base: Float, lag: Float, scale: Float): Float = softAdd(base, 0.5f * scale * (if (lag.isFinite()) lag else 0f))

    /** Доля запаса до края оси, которую добавка проходит как есть; дальше - плавное приближение к краю. */
    const val SOFT_KNEE = 0.7f

    /**
     * 0.8.27: значение оси [base] + добавка физики [d] в 0..1 без ступеньки у края. Пока добавка меньше [SOFT_KNEE] запаса
     * до края - как есть; дальше плавно (экспонента, без излома) подходит к краю и не пересекает его. Покой (d = 0) не
     * меняется. Раньше большой размах (влияние 178 %) упирался в край ступенькой - прядь «прилипала» и дёргалась.
     */
    fun softAdd(base: Float, d: Float): Float {
        val b = ParamPadMath.clamp01(base)
        if (!d.isFinite() || d == 0f) return b
        val h = if (d > 0f) 1f - b else b           // запас до края в сторону добавки
        if (h <= 1e-6f) return b
        val a = kotlin.math.abs(d)
        val knee = SOFT_KNEE * h
        if (a > knee && a - knee > 16f * (h - knee)) return if (d > 0f) 1f else 0f   // упор: ровно край
        val m = if (a <= knee) a else knee + (h - knee) * (1f - kotlin.math.exp(-(a - knee) / (h - knee)))
        return ParamPadMath.clamp01(if (d > 0f) b + m else b - m)
    }

    /**
     * 0.8.40: плавное насыщение отставания звена перед пределом ±[lim] ([LAG_MAX]): до колена [SOFT_KNEE]·[lim] идёт
     * линейно 1:1 (обычные движения не меняются вообще), дальше плавно тормозит по экспоненте без жёсткого удара в упор,
     * чтобы следующее звено цепочки не получало ступеньку ускорения.
     */
    fun softLag(v: Float, lim: Float = LAG_MAX): Float {
        if (!v.isFinite()) return 0f
        if (lim <= 0f) return 0f
        val a = kotlin.math.abs(v)
        val knee = SOFT_KNEE * lim
        if (a <= knee) return v
        val span = lim - knee
        val m = if (a - knee > 16f * span) lim else knee + span * (1f - kotlin.math.exp(-(a - knee) / span))
        return if (v >= 0f) m else -m
    }

    /** Номер звена выхода: −1 или за краем - последнее. */
    fun segOf(o: PhysOut, n: Int): Int = if (o.seg < 0 || o.seg >= n) n - 1 else o.seg

    /** Группа может действовать: включена, есть вход (контроллер или «Дыхание»), звенья и выходы. */
    fun active(g: PhysGroup, pads: List<ParamPad>): Boolean = g.enabled && g.segs.isNotEmpty() && g.outs.isNotEmpty() && (g.breathing || pads.any { it.id == g.input })

    /**
     * Новая группа: вход [input], одно звено, выходы X и Y на [target] (если у цели одна ось - только X). 0.8.27: выход Y
     * берёт «вверх-вниз», только если у входа есть ось Y ([inputHasY]); иначе он «влево-вправо» (иначе стоял бы).
     */
    fun create(id: Int, name: String, input: Int, target: ParamPad?, inputHasY: Boolean = true): PhysGroup {
        val outs = if (target == null) emptyList() else listOfNotNull(PhysOut(target.id, 0, 0),
            if (target.y.divisions > 0 && inputHasY) PhysOut(target.id, 1, 1) else null)
        // 0.8.30: новые группы - «Дыхание» без шва на стыке цикла (вступает в силу, когда дыхание включат)
        return PhysGroup(id, name, input, listOf(PhysSeg()), outs, breathLoop = true)
    }
}

/**
 * Ядро шага без выделений памяти: состояние группы в [st] с [base], коэффициенты звеньев в [cf] с [cbase].
 * Используется таймлайном ([PhysEval]), живым предпросмотром ([PhysLive]) и тестами.
 */
object PhysCore {
    fun coef(segs: List<PhysSeg>, cf: FloatArray, cbase: Int) {
        for (i in 0 until minOf(segs.size, PhysMath.MAX_SEGS)) {
            val s = segs[i]; val o = cbase + i * PhysMath.COEF
            cf[o] = PhysMath.omega(s); cf[o + 1] = PhysMath.zeta(s); cf[o + 2] = PhysMath.clampF(s.influence, 0f, PhysMath.MAX_INFLUENCE, 1f); cf[o + 3] = PhysMath.tau(s)
        }
    }

    /**
     * Покой: все звенья на корне ([rx], [ry]), отставания - ноль. [vx], [vy] - скорость корня в этот момент (0.8.27:
     * «Дыхание» с кадра 0 уже движется - звенья стартуют вместе с ним, без толчка на первом шаге).
     */
    fun reset(st: FloatArray, base: Int, n: Int, rx: Float, ry: Float, vx: Float = 0f, vy: Float = 0f) {
        st[base] = rx; st[base + 1] = ry
        for (i in 0 until n) {
            val o = base + 2 + i * PhysMath.SEG_STRIDE
            st[o] = rx; st[o + 1] = ry; st[o + 2] = rx; st[o + 3] = ry
            for (k in 4 until PhysMath.SEG_STRIDE) st[o + k] = 0f
            st[o + 4] = vx; st[o + 5] = vy
        }
    }

    /**
     * 0.8.29: длина цепочки изменилась с [nOld] на [nNew] звеньев без сброса качания: первые звенья качаются дальше, новые
     * появляются в покое там, где сейчас висит последнее (без отставания и толчка). Раньше «+ звено», «Убрать» и наборы с
     * другим числом звеньев сбрасывали всю цепочку в покой - качание обрывалось рывком.
     */
    fun resize(st: FloatArray, base: Int, nOld: Int, nNew: Int) {
        val a = nOld.coerceIn(0, PhysMath.MAX_SEGS); val b = nNew.coerceIn(0, PhysMath.MAX_SEGS)
        if (b <= a) return
        var ax = st[base]; var ay = st[base + 1]
        if (a > 0) { val o = base + 2 + (a - 1) * PhysMath.SEG_STRIDE; ax = st[o] + st[o + 6]; ay = st[o + 1] + st[o + 7] }
        if (!ax.isFinite() || !ay.isFinite()) { ax = 0f; ay = 0f }
        for (i in a until b) {
            val o = base + 2 + i * PhysMath.SEG_STRIDE
            st[o] = ax; st[o + 1] = ay; st[o + 2] = ax; st[o + 3] = ay
            for (k in 4 until PhysMath.SEG_STRIDE) st[o + k] = 0f
        }
    }

    /** Один подшаг длиной [dt] с корнем в ([rx], [ry]) на конце шага. */
    fun step(st: FloatArray, base: Int, cf: FloatArray, cbase: Int, n: Int, rx: Float, ry: Float, dt: Float) {
        if (!(dt > 0f)) return
        var ax = if (rx.isFinite()) rx else 0f; var ay = if (ry.isFinite()) ry else 0f
        for (i in 0 until n) {
            val o = base + 2 + i * PhysMath.SEG_STRIDE
            val c = cbase + i * PhysMath.COEF
            val w = cf[c]; val z = cf[c + 1]; val g = cf[c + 2]; val tau = cf[c + 3]
            // «Отклик»: запаздывание родителя (точный фильтр первого порядка, не зависит от длины шага)
            var fx = st[o]; var fy = st[o + 1]
            // 0.8.29: испорченное состояние фильтра (NaN снаружи) - с родителя, без «улёта» скорости родителя
            if (!(fx.isFinite() && fy.isFinite() && st[o + 2].isFinite() && st[o + 3].isFinite())) { fx = ax; fy = ay; st[o + 2] = ax; st[o + 3] = ay; st[o + 4] = 0f; st[o + 5] = 0f }
            if (tau > 1e-5f) {
                val a = 1f - kotlin.math.exp(-dt / tau)
                fx += a * (ax - fx); fy += a * (ay - fy)
            } else { fx = ax; fy = ay }
            st[o] = fx; st[o + 1] = fy
            // скорость родителя и её изменение (ускорение): толчок звену в системе родителя
            var pvx = (fx - st[o + 2]) / dt; var pvy = (fy - st[o + 3]) / dt
            if (!pvx.isFinite()) pvx = 0f; if (!pvy.isFinite()) pvy = 0f
            // 0.8.32: излом скорости корня на ключе (линейные ключи: влево -> центр -> вправо) раньше давал звену весь толчок
            // за один подшаг - на стыке ключей волосы дёргались. Толчок тот же по величине, но растянут на [PhysMath.KICK_T]:
            // скорость родителя для толчка сглажена точным фильтром первого порядка (не зависит от длины шага).
            val ka = 1f - kotlin.math.exp(-dt / PhysMath.KICK_T)
            val spx = st[o + 4] + ka * (pvx - st[o + 4]); val spy = st[o + 5] + ka * (pvy - st[o + 5])
            // 0.8.35: толчок ограничен ([PhysMath.KICK_MAX_ACC]) - резкий разворот не раскачивает звено сверх меры
            val kcap = PhysMath.KICK_MAX_ACC * dt
            val ix = (-g * (spx - st[o + 4])).let { if (it.isFinite()) it.coerceIn(-kcap, kcap) else 0f }
            val iy = (-g * (spy - st[o + 5])).let { if (it.isFinite()) it.coerceIn(-kcap, kcap) else 0f }
            var vx = st[o + 8] + ix; var vy = st[o + 9] + iy
            pvx = if (spx.isFinite()) spx else 0f; pvy = if (spy.isFinite()) spy else 0f
            var x = st[o + 6]; var y = st[o + 7]
            // пружина с затуханием (полунеявный Эйлер: устойчив при ω·dt < 2; ω ≤ 25 рад/с, dt ≤ 1/60)
            vx += (-w * w * x - 2f * z * w * vx) * dt
            vy += (-w * w * y - 2f * z * w * vy) * dt
            x += vx * dt; y += vy * dt
            if (!(x.isFinite() && y.isFinite() && vx.isFinite() && vy.isFinite())) { x = 0f; y = 0f; vx = 0f; vy = 0f }
            val lim = PhysMath.LAG_MAX
            val knee = PhysMath.SOFT_KNEE * lim
            if (kotlin.math.abs(x) > knee) {
                val sx = PhysMath.softLag(x, lim)
                if (x > 0f && vx > 0f) vx *= ((lim - sx) / (lim - knee)).coerceIn(0f, 1f)
                else if (x < 0f && vx < 0f) vx *= ((lim + sx) / (lim - knee)).coerceIn(0f, 1f)
                x = sx
            }
            if (kotlin.math.abs(y) > knee) {
                val sy = PhysMath.softLag(y, lim)
                if (y > 0f && vy > 0f) vy *= ((lim - sy) / (lim - knee)).coerceIn(0f, 1f)
                else if (y < 0f && vy < 0f) vy *= ((lim + sy) / (lim - knee)).coerceIn(0f, 1f)
                y = sy
            }
            st[o + 2] = fx; st[o + 3] = fy; st[o + 4] = pvx; st[o + 5] = pvy
            st[o + 6] = x; st[o + 7] = y; st[o + 8] = vx; st[o + 9] = vy
            // видимое положение звена - родитель следующего
            ax = fx + x; ay = fy + y
        }
    }

    /**
     * Пауза или скачок без расчёта: цепочка переносится к новому корню ([rx], [ry]) целиком - качание звеньев
     * относительно родителя (x, v) сохраняется, скорость родителя - ноль. Иначе следующий шаг увидел бы скачок корня
     * как огромную скорость и дёрнул бы звенья.
     */
    fun reseat(st: FloatArray, base: Int, n: Int, rx: Float, ry: Float) {
        st[base] = rx; st[base + 1] = ry
        var ax = rx; var ay = ry
        for (i in 0 until n) {
            val o = base + 2 + i * PhysMath.SEG_STRIDE
            st[o] = ax; st[o + 1] = ay; st[o + 2] = ax; st[o + 3] = ay; st[o + 4] = 0f; st[o + 5] = 0f
            ax += st[o + 6]; ay += st[o + 7]
        }
    }

    /** Отставание звена [seg] от корня ([rx], [ry]) по компоненте [comp]. */
    fun lag(st: FloatArray, base: Int, seg: Int, comp: Int, rx: Float, ry: Float): Float {
        val o = base + 2 + seg * PhysMath.SEG_STRIDE
        return if (comp == 0) st[o] + st[o + 6] - rx else st[o + 1] + st[o + 7] - ry
    }

    /** Видимое положение звена [seg] (для схемы цепочки): x или y. */
    fun pos(st: FloatArray, base: Int, seg: Int, comp: Int): Float {
        val o = base + 2 + seg * PhysMath.SEG_STRIDE
        return if (comp == 0) st[o] + st[o + 6] else st[o + 1] + st[o + 7]
    }
}

/**
 * Значения осей контроллеров на кадре с добавкой физики. Контроллер без записи - как есть ([ParamPad.x] valueAt).
 * Буферы растут один раз и переиспользуются: [clear] + [put]/[add] без выделений памяти.
 */
class PadDrive {
    private var ids = IntArray(8)
    private var us = FloatArray(8)
    private var vs = FloatArray(8)
    // 0.8.27: значения осей до добавки физики - мягкий край считается от них (PhysMath.softAdd)
    private var bu = FloatArray(8)
    private var bv = FloatArray(8)
    private var added = BooleanArray(8)
    var size = 0
        private set

    fun clear() { size = 0 }

    private fun slot(id: Int): Int { for (i in 0 until size) if (ids[i] == id) return i; return -1 }

    /** Записать значения осей контроллера [id] (перекрывают ключи). */
    fun put(id: Int, u: Float, v: Float) {
        var i = slot(id)
        if (i < 0) {
            if (size == ids.size) {
                val n = size * 2
                ids = ids.copyOf(n); us = us.copyOf(n); vs = vs.copyOf(n); bu = bu.copyOf(n); bv = bv.copyOf(n); added = added.copyOf(n)
            }
            i = size++; ids[i] = id
        }
        us[i] = u; vs[i] = v; bu[i] = u; bv[i] = v; added[i] = false
    }

    /** Прибавить [d] к оси [axis] контроллера [p] (первое касание - от его значения на кадре [frame]). */
    fun add(p: ParamPad, axis: Int, d: Float, frame: Float) {
        var i = slot(p.id)
        if (i < 0) { put(p.id, p.x.valueAt(frame), p.y.valueAt(frame)); i = size - 1 }
        if (axis == 0) us[i] += d else vs[i] += d
        added[i] = true
    }

    /** Все оси - в 0..1; оси с добавкой физики - мягко у края (без ступеньки, покой не меняется). */
    fun clamp() {
        for (i in 0 until size) {
            if (added[i]) { us[i] = PhysMath.softAdd(bu[i], us[i] - bu[i]); vs[i] = PhysMath.softAdd(bv[i], vs[i] - bv[i]) }
            else { us[i] = ParamPadMath.clamp01(us[i]); vs[i] = ParamPadMath.clamp01(vs[i]) }
        }
    }

    fun has(id: Int): Boolean = slot(id) >= 0

    /** Убрать запись контроллера [id] (его оси - снова по ключам). */
    fun remove(id: Int) {
        val i = slot(id); if (i < 0) return
        val last = size - 1
        ids[i] = ids[last]; us[i] = us[last]; vs[i] = vs[last]; bu[i] = bu[last]; bv[i] = bv[last]; added[i] = added[last]; size = last
    }

    /** Скопировать записи из [o] (без выделений, если ёмкости хватает). */
    fun copyFrom(o: PadDrive) {
        clear()
        for (i in 0 until o.size) { put(o.ids[i], o.us[i], o.vs[i]); bu[size - 1] = o.bu[i]; bv[size - 1] = o.bv[i]; added[size - 1] = o.added[i] }
    }
    fun u(p: ParamPad, frame: Float): Float { val i = slot(p.id); return if (i >= 0) us[i] else p.x.valueAt(frame) }
    fun v(p: ParamPad, frame: Float): Float { val i = slot(p.id); return if (i >= 0) vs[i] else p.y.valueAt(frame) }

    companion object {
        fun u(d: PadDrive?, p: ParamPad, frame: Float): Float = d?.u(p, frame) ?: p.x.valueAt(frame)
        fun v(d: PadDrive?, p: ParamPad, frame: Float): Float = d?.v(p, frame) ?: p.y.valueAt(frame)
    }
}

/**
 * Физика на таймлайне: кадр N - всегда последовательный расчёт с кадра 0 по ключам входных контроллеров, поэтому холст,
 * Play и экспорт дают одно и то же. Отставания звеньев всех посчитанных кадров хранятся: перемотка назад и повтор кадра
 * читают готовое, шаг вперёд досчитывает только новые кадры. Кэш сбрасывается, только если изменилось движение:
 * группы (вход, веса, звенья, вкл.), ОСИ входных контроллеров (ключи, значение) или fps. Правка форм, выходов и
 * имени кэш не сбрасывает. Экземпляр - на один поток (холст и экспорт держат свои); методы синхронизированы.
 */
class PhysEval {
    private var groups: List<PhysGroup>? = null
    private var dyn: Array<PhysGroup?> = arrayOfNulls(0)
    private var axes: Array<Any?> = arrayOfNulls(0)
    private var fps = -1
    private var active = IntArray(0)          // номера активных групп в [groups]
    private var nAct = 0
    private val cf = FloatArray(PhysMath.MAX_GROUPS * PhysMath.MAX_SEGS * PhysMath.COEF)
    private val st = FloatArray(PhysMath.MAX_GROUPS * PhysMath.GROUP_STRIDE)
    private var stride = 0                    // чисел на кадр в [lags]
    private var lags = FloatArray(0)
    private var cur = -1                      // последний посчитанный кадр
    private val inPads = arrayOfNulls<ParamPad>(PhysMath.MAX_GROUPS)   // null - только «Дыхание»
    private val hasY = BooleanArray(PhysMath.MAX_GROUPS)
    /** 0.8.30: скорость «Дыхания» активной группы на таймлайне (с подгонкой к циклу, [PhysMath.breathRateFor]). */
    private val brate = FloatArray(PhysMath.MAX_GROUPS)
    /**
     * 0.8.30: длина анимации в кадрах (0 - неизвестна): для «Дыхания» без шва на стыке цикла. Смена - пересчёт кэша.
     * Задаёт владелец перед [drive] / [lagAt] (VM - длительность проекта, экспорт - длительность экспорта).
     */
    @Volatile var loopFrames = 0
    private var loopUsed = -1
    /**
     * 0.8.30: номера контроллеров входа и выходов в списке [pads] - ищутся один раз на новый список контроллеров или групп,
     * не на каждом кадре (20-32 группы по 8 выходов: раньше поиск по всем контроллерам на каждый выход в каждом кадре).
     */
    private val outIdx = IntArray(PhysMath.MAX_GROUPS * PhysMath.MAX_OUTS)
    private var padsBound: List<ParamPad>? = null
    private var listBound: List<PhysGroup>? = null
    /** Привязок к спискам (тесты: на повторе кадра - ни одной). */
    var binds = 0L
        private set
    /** Посчитано кадров с последнего сброса (для тестов «повтор и перемотка назад не считают заново»). */
    var framesComputed = 0L
        private set
    /** Сбросов кэша (для тестов). */
    var resets = 0L
        private set

    private fun padOf(pads: List<ParamPad>, id: Int): ParamPad? { for (i in pads.indices) if (pads[i].id == id) return pads[i]; return null }

    /** Совпадает ли движение с кэшем; при несовпадении - сброс. Возвращает число активных групп. */
    private fun prepare(pads: List<ParamPad>, list: List<PhysGroup>, fps: Int): Int {
        val n = minOf(list.size, PhysMath.MAX_GROUPS)
        // 0.8.30: те же списки групп и контроллеров (повтор кадра, Play) - без проверок по всем группам
        if (list === groups && pads === padsBound && list === listBound && fps == this.fps && loopFrames == loopUsed && dyn.size == n) return nAct
        var same = fps == this.fps && dyn.size == n && loopFrames == loopUsed
        if (same && list !== groups) for (i in 0 until n) { val d = dyn[i]; if (d == null || !d.sameDynamics(list[i])) { same = false; break } }
        if (same) for (i in 0 until n) {
            val g = list[i]
            val p = padOf(pads, g.input)
            if (p == null) { if (axes[i * 2] != null) { same = false; break }; continue }
            if (axes[i * 2] !== p.x || axes[i * 2 + 1] !== p.y) { same = false; break }
        }
        groups = list
        if (same) {
            if (pads !== padsBound || list !== listBound) bind(pads, list)
            return nAct
        }
        resets++
        this.fps = fps
        loopUsed = loopFrames
        dyn = Array(n) { list[it] }
        axes = arrayOfNulls(n * 2)
        if (active.size < n) active = IntArray(n)
        nAct = 0
        for (i in 0 until n) {
            val g = list[i]
            val p = padOf(pads, g.input)
            axes[i * 2] = p?.x; axes[i * 2 + 1] = p?.y
            if ((p == null && !g.breathing) || !g.enabled || g.segs.isEmpty() || g.outs.isEmpty()) continue
            active[nAct] = i; inPads[nAct] = p; hasY[nAct] = p != null && p.y.divisions > 0
            brate[nAct] = PhysMath.breathRateFor(g, loopSec())
            PhysCore.coef(g.segs, cf, nAct * PhysMath.MAX_SEGS * PhysMath.COEF)
            nAct++
        }
        stride = nAct * PhysMath.MAX_SEGS * 2
        cur = -1
        framesComputed = 0
        bind(pads, list)
        return nAct
    }

    /** Контроллеры входа и выходов активных групп - по номеру в [pads] (-1 - нет такого). */
    private fun bind(pads: List<ParamPad>, list: List<PhysGroup>) {
        for (k in 0 until nAct) {
            val g = list[active[k]]
            val p = padOf(pads, g.input); inPads[k] = p; hasY[k] = p != null && p.y.divisions > 0
            val no = minOf(g.outs.size, PhysMath.MAX_OUTS)
            for (j in 0 until no) {
                var idx = -1
                val id = g.outs[j].pad
                for (i in pads.indices) if (pads[i].id == id) { idx = i; break }
                outIdx[k * PhysMath.MAX_OUTS + j] = idx
            }
        }
        padsBound = pads; listBound = list
        binds++
    }

    /** Корень от контроллера (без «Дыхания») - от него считается отставание выходов. */
    private fun ctrl(k: Int, f: Float, comp: Int): Float {
        val p = inPads[k] ?: return 0f
        return PhysMath.ctrlRoot(dyn[active[k]]!!, p.x.valueAt(f), p.y.valueAt(f), hasY[k], comp)
    }
    /**
     * 0.8.33: корень контроллера для звеньев - среднее входа по окну +-[PhysMath.KEY_SMOOTH_SEC] вокруг кадра [f]
     * (с «Без шва» - по кругу анимации длиной [loop]). Без ключей и на удержании - тот же вход.
     */
    private fun sctrl(k: Int, f: Float, comp: Int, loop: Int = 0): Float {
        val p = inPads[k] ?: return 0f
        if (p.x.keys.size < 2 && p.y.keys.size < 2) return ctrl(k, if (loop > 0) wrap(f, loop) else f, comp)
        val h = PhysMath.KEY_SMOOTH_SEC * fps.coerceIn(1, 240)
        val n = PhysMath.KEY_SMOOTH_TAPS
        var s = 0f
        for (i in 0 until n) {
            val t = f - h + 2f * h * (i + 0.5f) / n
            s += ctrl(k, if (loop > 0) wrap(t, loop) else t, comp)
        }
        return s / n
    }
    /** 0.8.30: секунды в double - фаза «Дыхания» без дрейфа и на длинной анимации. */
    private fun sec(f: Float): Double = f.toDouble() / fps.coerceIn(1, 240)
    private fun loopSec(): Float = if (loopUsed > 0) loopUsed.toFloat() / fps.coerceIn(1, 240) else 0f
    /** Полный корень: контроллер + «Дыхание» на (дробном) кадре [f]. */
    private fun rootX(k: Int, f: Float): Float = sctrl(k, f, 0, loopOf(k)) + PhysMath.breathAtRate(dyn[active[k]]!!, brate[k], sec(f), 0)
    private fun rootY(k: Int, f: Float): Float = sctrl(k, f, 1, loopOf(k)) + PhysMath.breathAtRate(dyn[active[k]]!!, brate[k], sec(f), 1)
    /** 0.8.33: круг анимации для окна сглаживания: только у группы «Без шва» (иначе 0 - без круга). */
    private fun loopOf(k: Int): Int { val g = dyn[active[k]]!!; return if (g.breathLoop && g.breathing && loopUsed > 0) loopUsed else 0 }

    /**
     * 0.8.30: разгон группы [k] с «Без шва»: цепочка считается тем же шагом, что таймлайн, с кадра -P до кадра 0, вход
     * контроллера и «Дыхание» - по кругу анимации (кадр f -> f mod длина). P - не меньше [PhysMath.PREROLL_SEC] и времени,
     * за которое стихает самое медленное звено, но не больше [PhysMath.PREROLL_MAX_SEC]. Цепочка приходит на кадр 0 в
     * установившемся качании - том же, что в конце цикла, поэтому повтор Play и зацикленный экспорт без скачка звеньев.
     * Без выделений памяти: только массивы состояния.
     */
    private fun preroll(k: Int, sub: Int, dt: Float) {
        val g = dyn[active[k]]!!
        val loop = loopUsed
        if (loop <= 0) return
        val fpsF = fps.coerceIn(1, 240).toFloat()
        val n = g.segs.size.coerceAtMost(PhysMath.MAX_SEGS)
        var settle = PhysMath.PREROLL_SEC
        for (i in 0 until n) settle = maxOf(settle, PhysMath.settleSec(g.segs[i]))
        val frames = kotlin.math.ceil(minOf(settle, PhysMath.PREROLL_MAX_SEC) * fpsF).toInt().coerceAtLeast(1)
        val base = k * PhysMath.GROUP_STRIDE
        val cfo = k * PhysMath.MAX_SEGS * PhysMath.COEF
        val f0 = -frames.toFloat()
        PhysCore.reset(st, base, n, loopRootX(k, f0, loop), loopRootY(k, f0, loop),
            PhysMath.breathVelRate(g, brate[k], sec(f0), 0), PhysMath.breathVelRate(g, brate[k], sec(f0), 1))
        for (f in -frames until 0) {
            for (s in 1..sub) {
                val t = f + s.toFloat() / sub
                PhysCore.step(st, base, cf, cfo, n, loopRootX(k, t, loop), loopRootY(k, t, loop), dt)
            }
        }
        prerolled++
    }
    /** Кадр [f] (может быть < 0) по кругу анимации длиной [loop] кадров. */
    private fun wrap(f: Float, loop: Int): Float { val l = loop.toFloat(); val r = f % l; return if (r < 0f) r + l else r }
    private fun loopRootX(k: Int, f: Float, loop: Int): Float = sctrl(k, f, 0, loop) + PhysMath.breathAtRate(dyn[active[k]]!!, brate[k], sec(f), 0)
    private fun loopRootY(k: Int, f: Float, loop: Int): Float = sctrl(k, f, 1, loop) + PhysMath.breathAtRate(dyn[active[k]]!!, brate[k], sec(f), 1)
    /** Разгонов «Без шва» (тесты). */
    var prerolled = 0L
        private set

    private fun store(frame: Int) {
        val need = (frame + 1) * stride
        // ёмкость растёт вдвое (не меньше 64 кадров): амортизированно без копирования на каждом кадре
        if (lags.size < need) lags = lags.copyOf(maxOf(need, minOf(maxOf(lags.size * 2, 64 * stride), (PhysMath.maxFrames(stride) + 1) * stride)))
        val f = frame.toFloat()
        for (k in 0 until nAct) {
            // выход - положение звена относительно корня КОНТРОЛЛЕРА: его движение приходит отставанием (свой вид у него
            // уже есть - формы контроллера), «Дыхание» - целиком (своего вида у дыхания нет)
            // 0.8.33: отсчёт - от того же сглаженного корня, что ведёт звенья (иначе излом линейного ключа - в отставании)
            val lp = loopOf(k)
            val rx = sctrl(k, f, 0, lp); val ry = sctrl(k, f, 1, lp)
            val n = dyn[active[k]]!!.segs.size.coerceAtMost(PhysMath.MAX_SEGS)
            val base = k * PhysMath.GROUP_STRIDE
            val o = frame * stride + k * PhysMath.MAX_SEGS * 2
            for (s in 0 until n) { lags[o + s * 2] = PhysCore.lag(st, base, s, 0, rx, ry); lags[o + s * 2 + 1] = PhysCore.lag(st, base, s, 1, rx, ry) }
        }
    }

    /** Досчитать до кадра [frame] (не дальше [PhysMath.MAX_FRAMES]). */
    private fun ensure(frame: Int) {
        if (frame <= cur) return
        val sub = PhysMath.substeps(fps)
        val dt = 1f / fps.coerceIn(1, 240) / sub
        if (cur < 0) {
            for (k in 0 until nAct) {
                val g = dyn[active[k]]!!
                if (g.breathLoop && g.breathing && loopUsed > 0) { preroll(k, sub, dt); continue }
                PhysCore.reset(st, k * PhysMath.GROUP_STRIDE, g.segs.size.coerceAtMost(PhysMath.MAX_SEGS), rootX(k, 0f), rootY(k, 0f),
                    PhysMath.breathVelRate(g, brate[k], 0.0, 0), PhysMath.breathVelRate(g, brate[k], 0.0, 1))
            }
            cur = 0; framesComputed++; store(0)
        }
        while (cur < frame) {
            val f0 = cur
            for (s in 1..sub) {
                val t = f0 + s.toFloat() / sub
                for (k in 0 until nAct) {
                    val n = dyn[active[k]]!!.segs.size.coerceAtMost(PhysMath.MAX_SEGS)
                    PhysCore.step(st, k * PhysMath.GROUP_STRIDE, cf, k * PhysMath.MAX_SEGS * PhysMath.COEF, n, rootX(k, t), rootY(k, t), dt)
                }
            }
            cur = f0 + 1
            framesComputed++
            store(cur)
        }
    }

    /**
     * Заполнить [out] значениями осей с добавкой физики на кадре [frame]; false - физика ни на что не действует
     * ([out] пуст). Входы берутся БЕЗ физики (ключи и значения осей): выход одной группы не раскачивает другую,
     * петель нет.
     */
    @Synchronized
    fun drive(pads: List<ParamPad>, list: List<PhysGroup>, fps: Int, frame: Int, out: PadDrive): Boolean {
        out.clear()
        if (list.isEmpty() || pads.isEmpty()) return false
        if (prepare(pads, list, fps) == 0) return false
        val f = frame.coerceIn(0, PhysMath.maxFrames(stride))
        ensure(f)
        val ff = f.toFloat()
        for (k in 0 until nAct) {
            val g = dyn[active[k]]!!
            val outs = list[active[k]].outs
            val n = g.segs.size.coerceAtMost(PhysMath.MAX_SEGS)
            val o = f * stride + k * PhysMath.MAX_SEGS * 2
            val no = minOf(outs.size, PhysMath.MAX_OUTS)
            for (j in 0 until no) {
                val po = outs[j]
                val pi = outIdx[k * PhysMath.MAX_OUTS + j]
                if (pi < 0 || pi >= pads.size) continue
                val p = pads[pi]
                if (po.axis == 1 && p.y.divisions <= 0) continue
                val lag = lags[o + PhysMath.segOf(po, n) * 2 + (if (po.comp == 1) 1 else 0)]
                out.add(p, po.axis, 0.5f * po.scale * lag, ff)
            }
        }
        out.clamp()
        return out.size > 0
    }

    /** Отставание звена [seg] группы [groupIndex] (номер в списке) на кадре (схема цепочки); 0 - нет расчёта. */
    @Synchronized
    fun lagAt(pads: List<ParamPad>, list: List<PhysGroup>, fps: Int, frame: Int, groupIndex: Int, seg: Int, comp: Int): Float {
        if (prepare(pads, list, fps) == 0) return 0f
        var k = -1
        for (i in 0 until nAct) if (active[i] == groupIndex) { k = i; break }
        if (k < 0) return 0f
        val f = frame.coerceIn(0, PhysMath.maxFrames(stride))
        ensure(f)
        val n = dyn[active[k]]!!.segs.size.coerceAtMost(PhysMath.MAX_SEGS)
        return lags[f * stride + k * PhysMath.MAX_SEGS * 2 + seg.coerceIn(0, n - 1) * 2 + (if (comp == 1) 1 else 0)]
    }

    /** Забыть кэш (закрыт проект). */
    @Synchronized
    fun clear() { groups = null; dyn = arrayOfNulls(0); axes = arrayOfNulls(0); fps = -1; nAct = 0; cur = -1; lags = FloatArray(0); padsBound = null; listBound = null }
}

/**
 * Живой предпросмотр одной группы в окне физики: точку входа тянут пальцем, звенья качаются в реальном времени.
 * dt ограничен [PhysMath.LIVE_MAX_DT]; пауза дольше [PhysMath.LIVE_GAP] (окно свернули, кадр не рисовался) пропускается
 * без рывка. Без выделений памяти в [tick].
 */
class PhysLive {
    private val st = FloatArray(PhysMath.GROUP_STRIDE)
    private val cf = FloatArray(PhysMath.MAX_SEGS * PhysMath.COEF)
    private var group: PhysGroup? = null
    private var n = 0
    private var rx = 0f
    private var ry = 0f
    // 0.8.27: корень от контроллера (без «Дыхания») - от него отставание выходов; время пробы для «Дыхания»
    private var cx = 0f
    private var cy = 0f
    private var hasY = true
    // 0.8.30: время пробы - double (фаза «Дыхания» без дрейфа на долгой пробе); скорость дыхания - как на таймлайне
    private var t = 0.0
    private var lrate = PhysMath.BREATH_DEF
    /** 0.8.30: длина анимации, с (0 - неизвестна): «Дыхание» без шва идёт с той же скоростью, что на таймлайне. */
    var loopSec = 0f
    /** Подшагов с начала (тесты). */
    var steps = 0L
        private set

    /** Начать с покоя: группа [g], вход в точке (u, v); [inputHasY] - у контроллера входа есть ось Y. */
    fun reset(g: PhysGroup, u: Float, v: Float, inputHasY: Boolean = true) {
        group = g; n = g.segs.size.coerceIn(1, PhysMath.MAX_SEGS); hasY = inputHasY; t = 0.0; lrate = PhysMath.breathRateFor(g, loopSec)
        PhysCore.coef(g.segs, cf, 0)
        cx = PhysMath.ctrlRoot(g, u, v, hasY, 0); cy = PhysMath.ctrlRoot(g, u, v, hasY, 1)
        rx = cx + PhysMath.breathAtRate(g, lrate, 0.0, 0); ry = cy + PhysMath.breathAtRate(g, lrate, 0.0, 1)
        PhysCore.reset(st, 0, n, rx, ry, PhysMath.breathVelRate(g, lrate, 0.0, 0), PhysMath.breathVelRate(g, lrate, 0.0, 1))
        lu = u; lv = v
    }
    private var lu = 0.5f
    private var lv = 0.5f

    /**
     * Новые настройки группы - без сброса качания (ползунки в окне). 0.8.29: другая группа - с покоя; другое число
     * звеньев - [PhysCore.resize] (качание первых звеньев сохраняется); другие веса, «Типы» осей входа или «Дыхание» -
     * цепочка переносится к новому корню ([PhysCore.reseat]): раньше смена веса входа давала скачок корня на следующем
     * шаге, и звенья дёргались при каждом шаге ползунка «Влияние» входа.
     */
    fun retune(g: PhysGroup) {
        val old = group
        if (old == null || old.id != g.id) { reset(g, lu, lv, hasY); return }
        val nn = g.segs.size.coerceIn(1, PhysMath.MAX_SEGS)
        if (nn != n) { PhysCore.resize(st, 0, n, nn); n = nn }
        group = g; PhysCore.coef(g.segs, cf, 0); lrate = PhysMath.breathRateFor(g, loopSec)
        val ncx = PhysMath.ctrlRoot(g, lu, lv, hasY, 0); val ncy = PhysMath.ctrlRoot(g, lu, lv, hasY, 1)
        val nrx = ncx + PhysMath.breathAtRate(g, lrate, t, 0); val nry = ncy + PhysMath.breathAtRate(g, lrate, t, 1)
        if (ncx != cx || ncy != cy || nrx != rx || nry != ry) { cx = ncx; cy = ncy; rx = nrx; ry = nry; PhysCore.reseat(st, 0, n, rx, ry) }
    }

    /** Прошло [dtSec] секунд, вход сейчас в точке (u, v). Возвращает число подшагов. */
    fun tick(u0: Float, v0: Float, dtSec: Float): Int {
        val g = group ?: return 0
        // 0.8.29: вход NaN/бесконечность (сбой касания) - прежняя точка, без «улёта» корня
        val u = if (u0.isFinite()) u0 else lu; val v = if (v0.isFinite()) v0 else lv
        lu = u; lv = v
        val ncx = PhysMath.ctrlRoot(g, u, v, hasY, 0); val ncy = PhysMath.ctrlRoot(g, u, v, hasY, 1)
        if (!(dtSec > 0f) || dtSec > PhysMath.LIVE_GAP || !dtSec.isFinite()) {
            // пауза (окно свёрнуто, кадр не рисовался) или неверный dt: цепочка - к новому корню без толчка
            cx = ncx; cy = ncy
            rx = cx + PhysMath.breathAtRate(g, lrate, t, 0); ry = cy + PhysMath.breathAtRate(g, lrate, t, 1)
            PhysCore.reseat(st, 0, n, rx, ry)
            return 0
        }
        val dt = minOf(dtSec, PhysMath.LIVE_MAX_DT)
        val sub = kotlin.math.ceil(dt / PhysMath.DT - 1e-4f).toInt().coerceIn(1, PhysMath.MAX_SUB)
        val h = dt / sub
        val x0 = cx; val y0 = cy; val t0 = t
        for (s in 1..sub) {
            val a = s.toFloat() / sub
            val ts = t0 + h * s
            PhysCore.step(st, 0, cf, 0, n, x0 + (ncx - x0) * a + PhysMath.breathAtRate(g, lrate, ts, 0), y0 + (ncy - y0) * a + PhysMath.breathAtRate(g, lrate, ts, 1), h)
        }
        t = t0 + dt
        cx = ncx; cy = ncy
        rx = cx + PhysMath.breathAtRate(g, lrate, t, 0); ry = cy + PhysMath.breathAtRate(g, lrate, t, 1)
        steps += sub
        return sub
    }

    /** Выход звена: положение относительно корня контроллера (движение контроллера - отставанием, «Дыхание» - целиком). */
    fun lag(seg: Int, comp: Int): Float = if (group == null) 0f else PhysCore.lag(st, 0, seg.coerceIn(0, n - 1), comp, cx, cy)
    fun pos(seg: Int, comp: Int): Float = if (group == null) 0f else PhysCore.pos(st, 0, seg.coerceIn(0, n - 1), comp)
    /** Корень сейчас (контроллер + «Дыхание»). */
    val rootX: Float get() = rx
    val rootY: Float get() = ry
    /** 0.8.27: корень от контроллера (без «Дыхания») - от него отставание (схема цепочки). */
    val ctrlX: Float get() = cx
    val ctrlY: Float get() = cy
    val segments: Int get() = n
    /** Секунд пробы (для «Дыхания»). */
    val time: Float get() = t.toFloat()

    /** Выходы группы на текущем шаге -> [out] (значения целей на кадре [frame] + добавка). */
    fun drive(pads: List<ParamPad>, frame: Float, out: PadDrive) {
        val g = group ?: return
        val outs = g.outs
        for (j in outs.indices) {
            val po = outs[j]
            var p: ParamPad? = null
            for (i in pads.indices) if (pads[i].id == po.pad) { p = pads[i]; break }
            if (p == null || (po.axis == 1 && p.y.divisions <= 0)) continue
            out.add(p, po.axis, 0.5f * po.scale * lag(PhysMath.segOf(po, n), po.comp), frame)
        }
        out.clamp()
    }
}

/**
 * Физика для холста: одна запись [PadDrive] на кадр. Повторный запрос того же кадра с теми же контроллерами и группами
 * (каждый слой сцены спрашивает отдельно) отдаёт готовый буфер без пересчёта. [skip] - контроллер, на который физика
 * сейчас не действует (форма открытого в панели контроллера правится в точных значениях осей).
 */
class PhysFrames(val eval: PhysEval = PhysEval()) {
    private val buf = PadDrive()
    private var frame = Int.MIN_VALUE
    private var pads: List<ParamPad>? = null
    private var groups: List<PhysGroup>? = null
    private var fps = -1
    private var skip = Int.MIN_VALUE
    private var loop = -1
    private var has = false
    /** Пересчётов записи (тесты «повтор кадра - без пересчёта»). */
    var builds = 0L
        private set

    @Synchronized
    fun at(pads: List<ParamPad>, groups: List<PhysGroup>, fps: Int, frame: Int, skip: Int = Int.MIN_VALUE): PadDrive? {
        if (groups.isEmpty() || pads.isEmpty()) return null
        if (frame != this.frame || pads !== this.pads || groups !== this.groups || fps != this.fps || skip != this.skip || eval.loopFrames != loop) {
            this.frame = frame; this.pads = pads; this.groups = groups; this.fps = fps; this.skip = skip; loop = eval.loopFrames
            builds++
            has = eval.drive(pads, groups, fps, frame, buf)
            if (has && skip != Int.MIN_VALUE) { buf.remove(skip); has = buf.size > 0 }
        }
        return if (has) buf else null
    }

    /** Новая запись (экспорт и другие потоки: буфер не делится). */
    fun fresh(pads: List<ParamPad>, groups: List<PhysGroup>, fps: Int, frame: Int): PadDrive? {
        if (groups.isEmpty() || pads.isEmpty()) return null
        val d = PadDrive()
        return if (eval.drive(pads, groups, fps, frame, d)) d else null
    }

    @Synchronized
    fun clear() { eval.clear(); frame = Int.MIN_VALUE; pads = null; groups = null; has = false; buf.clear() }
}

/** 0.8.25: правки списка групп физики (чистые функции; VM оборачивает их в Undo). */
object PhysEdit {
    fun nextId(groups: List<PhysGroup>): Int = (groups.maxOfOrNull { it.id } ?: 0) + 1

    /** Новая группа (null - лимит групп или нет входа). */
    fun add(groups: List<PhysGroup>, pads: List<ParamPad>, input: Int, target: Int, name: String): List<PhysGroup>? {
        if (groups.size >= PhysMath.MAX_GROUPS) return null
        val inp = pads.firstOrNull { it.id == input } ?: return null
        return groups + PhysMath.create(nextId(groups), name, input, pads.firstOrNull { it.id == target && it.id != input }, inp.y.divisions > 0)
    }

    fun update(groups: List<PhysGroup>, id: Int, f: (PhysGroup) -> PhysGroup): List<PhysGroup> {
        var changed = false
        val out = groups.map { g -> if (g.id != id) g else f(g).clean().copy(id = id).also { n -> if (n != g) changed = true } }
        return if (changed) out else groups
    }

    fun remove(groups: List<PhysGroup>, id: Int): List<PhysGroup> = if (groups.none { it.id == id }) groups else groups.filter { it.id != id }

    /**
     * 0.8.30: имя группы из поля ввода: переводы строк и табуляция - пробел, пробелы по краям убраны, не длиннее
     * [PhysMath.MAX_NAME]; null - пустое имя (переименование не выполняется).
     */
    fun cleanName(raw: String): String? {
        val one = buildString(raw.length) { for (c in raw) append(if (c == '\n' || c == '\r' || c == '\t') ' ' else c) }.trim()
        if (one.isEmpty()) return null
        return one.take(PhysMath.MAX_NAME).trimEnd()
    }

    /** 0.8.30: переименовать группу [id]; пустое имя, нет группы или то же имя - тот же список (без записи Undo). */
    fun rename(groups: List<PhysGroup>, id: Int, raw: String): List<PhysGroup> {
        val name = cleanName(raw) ?: return groups
        return update(groups, id) { if (it.name == name) it else it.copy(name = name) }
    }

    /**
     * 0.8.30: группа после удаления [id] - соседняя в списке (следующая, у последней - предыдущая); -1 - групп не осталось.
     * Окно «Физика» переключается на неё, а не прыгает к первой.
     */
    fun neighborAfterRemove(groups: List<PhysGroup>, id: Int): Int {
        val i = groups.indexOfFirst { it.id == id }
        if (i < 0) return groups.firstOrNull()?.id ?: -1
        return groups.getOrNull(i + 1)?.id ?: groups.getOrNull(i - 1)?.id ?: -1
    }

    /** Контроллеры удалены: группы без входа уходят, выходы на удалённые контроллеры - тоже. Без изменений - тот же список. */
    fun prune(groups: List<PhysGroup>, padIds: Set<Int>): List<PhysGroup> {
        if (groups.isEmpty()) return groups
        var changed = false
        val out = ArrayList<PhysGroup>(groups.size)
        for (g in groups) {
            // 0.8.27: группа с «Дыханием» без контроллера входа остаётся (дыхание - тоже вход)
            val noInput = g.input !in padIds
            if (noInput && !g.breathing) { changed = true; continue }
            val outs = g.outs.filter { it.pad in padIds }
            if (outs.size != g.outs.size || (noInput && g.input != PhysIo.NO_PAD)) { changed = true; out += g.copy(input = if (noInput) PhysIo.NO_PAD else g.input, outs = outs) } else out += g
        }
        return if (changed) out else groups
    }

    fun setSeg(g: PhysGroup, i: Int, s: PhysSeg): PhysGroup = if (i !in g.segs.indices) g else g.copy(segs = g.segs.toMutableList().also { it[i] = s.clean() })
    /** Ещё звено (копия последнего, до [PhysMath.MAX_SEGS]). */
    fun addSeg(g: PhysGroup): PhysGroup = if (g.segs.size >= PhysMath.MAX_SEGS) g else g.copy(segs = g.segs + (g.segs.lastOrNull() ?: PhysSeg()))
    /** Убрать звено (одно остаётся всегда); выходы на него переходят на последнее. */
    fun removeSeg(g: PhysGroup, i: Int): PhysGroup {
        if (g.segs.size <= 1 || i !in g.segs.indices) return g
        val segs = g.segs.filterIndexed { k, _ -> k != i }
        return g.copy(segs = segs, outs = g.outs.map { o -> when { o.seg == i -> o.copy(seg = -1); o.seg > i -> o.copy(seg = o.seg - 1); else -> o } })
    }
    fun addOut(g: PhysGroup, o: PhysOut): PhysGroup = if (g.outs.size >= PhysMath.MAX_OUTS) g else g.copy(outs = g.outs + o.clean())
    fun setOut(g: PhysGroup, i: Int, o: PhysOut): PhysGroup = if (i !in g.outs.indices) g else g.copy(outs = g.outs.toMutableList().also { it[i] = o.clean() })
    fun removeOut(g: PhysGroup, i: Int): PhysGroup = if (i !in g.outs.indices) g else g.copy(outs = g.outs.filterIndexed { k, _ -> k != i })

    /**
     * Готовые настройки (как пресеты Live2D): 0 - мягкая длинная прядь (2 звена), 1 - упругая короткая (1 звено),
     * 2 - тяжёлая (медленный отклик, 3 звена). Выходы и вход не меняются.
     */
    fun preset(g: PhysGroup, kind: Int): PhysGroup = when (kind) {
        0 -> g.copy(segs = listOf(PhysSeg(0.30f, 0.25f, 1f, 1f), PhysSeg(0.22f, 0.25f, 1.2f, 0.85f)))
        1 -> g.copy(segs = listOf(PhysSeg(0.70f, 0.45f, 0.8f, 1f)))
        // 0.8.40: прогрессивный 3-звенный каскад «Тяжёлая» (от корня к кончику: мягче жёсткость и плавное затухание без раскачки)
        else -> g.copy(segs = listOf(PhysSeg(0.26f, 0.52f, 0.85f, 0.80f), PhysSeg(0.21f, 0.48f, 0.90f, 0.72f), PhysSeg(0.17f, 0.45f, 0.95f, 0.65f)))
    }.clean()
}

/**
 * 0.8.26 (Бета): окно «Физика» в виде Live2D Physics Settings - явные вкладки «Вход» и «Выход». Вес оси входа и
 * множитель выхода показываются как «Влияние» (модуль) + «Отражение» (знак), как столбцы Effect / Reflect в Live2D;
 * модель группы не меняется (те же inX/inY и scale), поэтому старые проекты открываются как есть.
 */
object PhysIo {
    const val TAB_IN = 0
    const val TAB_OUT = 1
    /** 0.8.27: разделы «Маятник» и «Дыхание». */
    const val TAB_SEG = 2
    const val TAB_BREATH = 3

    /** 0.8.28: порядок разделов окна: «Маятник» первым (открывается сразу), «Вход» и «Выход» рядом, затем «Дыхание». */
    val TAB_ORDER = intArrayOf(TAB_SEG, TAB_IN, TAB_OUT, TAB_BREATH)
    const val TAB_FIRST = TAB_SEG

    /** 0.8.28: заголовок таблицы выхода: номер - только когда выходов несколько (один выход - без лишнего «1»). */
    fun outTitle(word: String, index: Int, count: Int, padName: String?): String =
        word + (if (count > 1) " ${index + 1}" else "") + (padName?.let { " · $it" } ?: "")

    /** 0.8.27: размах «Дыхания» при включении (половина полуоси - заметно, но без упора в край). */
    const val BREATH_ON = 0.5f
    /** 0.8.27: темпы «Медленно / Обычно / Быстро», циклов в минуту. */
    val BREATH_PACES = floatArrayOf(8f, 15f, 30f)
    /** Номер темпа для скорости [rate] или -1 (своя скорость). */
    fun breathPace(rate: Float): Int { for (i in BREATH_PACES.indices) if (kotlin.math.abs(BREATH_PACES[i] - rate) < 0.25f) return i; return -1 }

    /** Состояние связки «вход → выход» для подсказки окна (не мёртвые настройки, а что мешает физике работать). */
    const val OK = 0
    const val NO_INPUT = 1
    const val NO_OUTPUT = 2
    const val NO_EFFECT = 3
    const val SAME_AXIS = 4
    /** 0.8.27: выход берёт компоненту цепочки, которую ничто не качает (ползунок «влево-вправо», выход «вверх-вниз»). */
    const val DEAD_OUT = 5

    /** 0.8.27: вход без контроллера (только «Дыхание»). */
    const val NO_PAD = -1

    /** 0.8.27: «Тип» оси входа [axis]: 0 «влево-вправо», 1 «вверх-вниз». */
    fun inType(g: PhysGroup, axis: Int): Int = if (axis == 1) g.inYDir else g.inXDir
    fun withInType(g: PhysGroup, axis: Int, type: Int): PhysGroup = (if (axis == 1) g.copy(inYDir = type) else g.copy(inXDir = type)).clean()

    /** 0.8.27: «Дыхание»: влияние (размах), отражение, тип, скорость (циклов в минуту). */
    fun breathEffect(g: PhysGroup): Float = kotlin.math.abs(g.breath)
    fun breathReflect(g: PhysGroup): Boolean = g.breath < 0f
    fun withBreath(g: PhysGroup, effect: Float, reflect: Boolean): PhysGroup {
        val e = PhysMath.clampF(effect, 0f, PhysMath.MAX_IN, 0f)
        return g.copy(breath = if (reflect) -e else e).clean()
    }
    fun withBreathType(g: PhysGroup, type: Int): PhysGroup = g.copy(breathDir = type).clean()
    fun withBreathRate(g: PhysGroup, rate: Float): PhysGroup = g.copy(breathRate = rate).clean()

    /** Компоненту [comp] цепочки что-то качает: ось контроллера своим «Типом» или «Дыхание». */
    fun driven(g: PhysGroup, inp: ParamPad?, comp: Int): Boolean {
        val axes = inputAxes(inp)
        if (axes >= 1 && g.inX != 0f && g.inXDir == comp) return true
        if (axes >= 2 && g.inY != 0f && g.inYDir == comp) return true
        return g.breath != 0f && g.breathDir == comp
    }

    /** Выходы на неподвижную компоненту - на другую (если её что-то качает). Без изменений - тот же объект. */
    fun fixDead(g: PhysGroup, pads: List<ParamPad>): PhysGroup {
        val inp = pads.firstOrNull { it.id == g.input }
        var changed = false
        val outs = g.outs.map { o ->
            if (!driven(g, inp, o.comp) && driven(g, inp, 1 - o.comp)) { changed = true; o.copy(comp = 1 - o.comp) } else o
        }
        return if (changed) g.copy(outs = outs) else g
    }

    private fun w(g: PhysGroup, axis: Int): Float = if (axis == 1) g.inY else g.inX

    /** Влияние оси входа [axis] (0 - X, 1 - Y): 0..[PhysMath.MAX_IN]. */
    fun inEffect(g: PhysGroup, axis: Int): Float = kotlin.math.abs(w(g, axis))

    /** Отражение оси входа (вес со знаком минус). */
    fun inReflect(g: PhysGroup, axis: Int): Boolean = w(g, axis) < 0f

    /** Новое влияние/отражение оси входа; остальное без изменений. */
    fun withIn(g: PhysGroup, axis: Int, effect: Float, reflect: Boolean): PhysGroup {
        val e = PhysMath.clampF(effect, 0f, PhysMath.MAX_IN, 0f)
        val v = if (reflect) -e else e
        return (if (axis == 1) g.copy(inY = v) else g.copy(inX = v)).clean()
    }

    /** Число осей контроллера входа (0 - контроллера нет; ползунок - одна ось X). */
    fun inputAxes(pad: ParamPad?): Int = when { pad == null -> 0; pad.y.divisions > 0 -> 2; else -> 1 }

    /** Влияние выхода 0..[PhysMath.MAX_SCALE] (модуль множителя). */
    fun outEffect(o: PhysOut): Float = kotlin.math.abs(o.scale)

    /** Отражение выхода (множитель со знаком минус). */
    fun outReflect(o: PhysOut): Boolean = o.scale < 0f

    fun withOut(o: PhysOut, effect: Float, reflect: Boolean): PhysOut {
        val e = PhysMath.clampF(effect, 0f, PhysMath.MAX_SCALE, 1f)
        return o.copy(scale = if (reflect) -e else e).clean()
    }

    /** Число осей контроллера выхода: ось Y выхода у ползунка не действует - выход переводится на X. */
    fun fixOut(o: PhysOut, pads: List<ParamPad>): PhysOut {
        val p = pads.firstOrNull { it.id == o.pad } ?: return o
        return if (o.axis == 1 && p.y.divisions == 0) o.copy(axis = 0) else o
    }

    /**
     * Что мешает группе работать: нет контроллера входа, нет выходов, у входа нулевое влияние по всем его осям, выход
     * пишет в ту же ось, что и вход (вход берётся по ключам - такой выход только сдвигает вход, путает).
     */
    fun issue(g: PhysGroup, pads: List<ParamPad>): Int {
        val inp = pads.firstOrNull { it.id == g.input }
        if (inp == null && !g.breathing) return NO_INPUT
        if (g.outs.none { o -> pads.any { it.id == o.pad } }) return NO_OUTPUT
        val axes = inputAxes(inp)
        if (!g.breathing && inEffect(g, 0) == 0f && (axes < 2 || inEffect(g, 1) == 0f)) return NO_EFFECT
        if (g.outs.any { o -> pads.any { it.id == o.pad } && !driven(g, inp, o.comp) }) return DEAD_OUT
        if (inp != null && g.outs.any { it.pad == g.input }) return SAME_AXIS
        return OK
    }

    /** 0.8.27: выход [o] стоит - его компоненту ничто не качает. */
    fun deadOut(g: PhysGroup, o: PhysOut, pads: List<ParamPad>): Boolean = !driven(g, pads.firstOrNull { it.id == g.input }, o.comp)

    /** Звено выхода по номеру для показа (1..n). */
    fun segNumber(o: PhysOut, n: Int): Int = PhysMath.segOf(o, n.coerceAtLeast(1)) + 1
}
