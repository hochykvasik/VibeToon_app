package com.vibetoon.domain.ui

import com.vibetoon.domain.perf.DeviceTier

/**
 * 0.8.36: единый контракт «матового стекла» для всех поверхностей интерфейса.
 *
 * Два вида поверхностей:
 *  - ОКНА (диалоги AdaptiveDialog / AlertDialog, выпадающие окна): размытие делает система при компоновке окон
 *    (FLAG_BLUR_BEHIND, API 31+) - холст под окном не перерисовывается; заливка [Preset.fillAlpha] поверх размытия;
 *  - ПАНЕЛИ внутри окна (нижнее окно слоёв/свойств в портрете, плавающая панель 2D-контроллера на холсте, «Рисование без
 *    панелей»): системного размытия у них нет (оно бывает только у отдельного окна). Размывать живой GL-холст под панелью
 *    средствами Compose (RenderEffect) - лишний полноэкранный проход на каждый кадр Play и штриха, на 3K-экране как раз
 *    то, что тормозит. Поэтому панель - то же стекло без размытия: плотная заливка темы с той же альфой, тонкая рамка,
 *    цвет содержимого onSurface. Плотность панели растёт вместе с радиусом размытия, выбранным пользователем
 *    ([panelAlpha]): чем сильнее размытие окон, тем спокойнее (плотнее) панели.
 *
 * Цвет текста любой поверхности - onSurface / onSurfaceVariant (см. [Glass.worstContrast]), не LocalContentColor снаружи.
 *
 * Автоотключение ([Auto]): при перегреве, энергосбережении, слабом профиле или долгом падении частоты кадров стекло
 * окон выключается (плотные окна темы) - с гистерезисом, без «дребезга», и с одним уведомлением на переход.
 * Ручное переопределение - настройка [PREF_AUTO] («Отключать стекло при нагрузке»).
 */
object GlassSurfacePolicy {
    const val PREF_AUTO = "glass_auto_off"

    enum class Preset(val fillAlpha: Float, val window: Boolean) {
        /** Окна-диалоги и выпадающие окна (системное размытие). */
        DIALOG(Glass.GLASS_ALPHA, true),
        /** Нижнее окно слоёв/свойств/эффектов в портрете: спокойнее и плотнее диалога. */
        BOTTOM_INSPECTOR(0.95f, false),
        /** Плавающие панели на холсте (2D-контроллер, «Рисование без панелей»). */
        FLOATING_PANEL(0.93f, false)
    }

    /**
     * Непрозрачность заливки панели [p] при радиусе размытия окон [radius] (настройка пользователя): от альфы пресета
     * при малом радиусе до 0,98 при наибольшем. Стекло выключено или отключено автоматически - 1 (плотная тема).
     */
    fun panelAlpha(p: Preset, radius: Int, glassActive: Boolean): Float {
        if (!glassActive) return Glass.SOLID_ALPHA
        if (p.window) return p.fillAlpha
        val t = ((radius - Glass.MIN_RADIUS).toFloat() / (Glass.MAX_RADIUS - Glass.MIN_RADIUS)).coerceIn(0f, 1f)
        return p.fillAlpha + (0.98f - p.fillAlpha) * t
    }

    /** Включено ли стекло: настройка [userOn], автоотключение разрешено [autoAllowed] и состояние [degraded]. */
    fun active(userOn: Boolean, autoAllowed: Boolean, degraded: Boolean): Boolean = userOn && !(autoAllowed && degraded)

    /** Почему стекло отключено автоматически. */
    enum class Reason { NONE, THERMAL, POWER_SAVE, LOW_TIER, SLOW_FRAMES }

    /**
     * Автоотключение с гистерезисом. Входы: тепловое состояние ([PowerManager.getCurrentThermalStatus]: 0 - нет,
     * 1 - лёгкое, 2 - умеренное, 3 - сильное, 4+ - критическое), энергосбережение, профиль устройства и длительности
     * отрисованных кадров (FrameMetrics). Чистый Kotlin: время передаёт вызывающий.
     *
     * Инварианты: (1) отключение - сразу по причине, включение - только когда все причины ушли и прошло [HOLD_MS] с
     * последнего переключения (нет «дребезга»); (2) тепловой порог с гистерезисом: выкл. при ≥ [THERMAL_OFF], обратно
     * при ≤ [THERMAL_ON]; (3) частота кадров - по скользящему среднему за окно, выкл. при среднем > [SLOW_MS] дольше
     * [SLOW_FOR_MS], обратно при < [FAST_MS]; простой без кадров (статичный экран) среднее не меняет.
     */
    class Auto(private val tier: DeviceTier.Tier) {
        var degraded = false; private set
        var reason = Reason.NONE; private set
        private var lastSwitchAt = Long.MIN_VALUE / 2
        private var thermal = 0
        private var powerSave = false
        private var ema = 0f
        private var samples = 0
        private var slowSince = -1L
        private var slow = false

        companion object {
            const val THERMAL_OFF = 3
            const val THERMAL_ON = 1
            const val SLOW_MS = 28f
            const val FAST_MS = 20f
            const val SLOW_FOR_MS = 3_000L
            const val HOLD_MS = 15_000L
            /** Сглаживание среднего (≈ 30 кадров). */
            const val EMA_K = 1f / 30f
            const val MIN_SAMPLES = 30
            /** Кадр длиннее - пауза или переход экрана, в среднее не идёт. */
            const val MAX_FRAME_MS = 250f
        }

        /** Длительность отрисованного кадра [ms] в момент [nowMs] (размытое окно на экране). */
        fun onFrame(ms: Float, nowMs: Long): Boolean = onFrame(ms, nowMs, true)

        /**
         * 0.8.37: [glassOnScreen] - сейчас открыто окно с системным размытием. Медленные кадры без такого окна - нагрузка
         * холста или интерфейса, а не стекла: они не выключают стекло (панели и так плотные, без размытия), а уже
         * выключенное из-за кадров стекло возвращается (через [HOLD_MS]). Тепло, энергосбережение и профиль - как раньше.
         */
        fun onFrame(ms: Float, nowMs: Long, glassOnScreen: Boolean): Boolean {
            if (!ms.isFinite() || ms <= 0f || ms > MAX_FRAME_MS) return false
            if (!glassOnScreen) { slowSince = -1L; slow = false; return update(nowMs) }
            ema = if (samples == 0) ms else ema + EMA_K * (ms - ema)
            samples++
            if (samples < MIN_SAMPLES) return false
            if (ema > SLOW_MS) { if (slowSince < 0) slowSince = nowMs; if (nowMs - slowSince >= SLOW_FOR_MS) slow = true }
            else { slowSince = -1L; if (ema < FAST_MS) slow = false }
            return update(nowMs)
        }

        /** Тепловое состояние и энергосбережение (опрос раз в несколько секунд). */
        fun onSystem(thermalStatus: Int, powerSaveMode: Boolean, nowMs: Long): Boolean {
            thermal = thermalStatus; powerSave = powerSaveMode
            return update(nowMs)
        }

        val averageFrameMs: Float get() = ema

        private fun wanted(): Reason = when {
            thermal >= THERMAL_OFF || (degraded && reason == Reason.THERMAL && thermal > THERMAL_ON) -> Reason.THERMAL
            powerSave -> Reason.POWER_SAVE
            tier == DeviceTier.Tier.LOW -> Reason.LOW_TIER
            slow -> Reason.SLOW_FRAMES
            else -> Reason.NONE
        }

        /** true - состояние [degraded] изменилось. */
        private fun update(nowMs: Long): Boolean {
            val w = wanted()
            if (w != Reason.NONE) {
                if (!degraded) { degraded = true; reason = w; lastSwitchAt = nowMs; return true }
                reason = w
                return false
            }
            if (degraded && nowMs - lastSwitchAt >= HOLD_MS) { degraded = false; reason = Reason.NONE; lastSwitchAt = nowMs; return true }
            return false
        }
    }

    /**
     * Уведомление об автоотключении: один раз за сессию на каждую причину и только при переходе «включено -> отключено»
     * (не на каждый кадр и не при каждом опросе). [shown] - причины, о которых уже сказали в этой сессии.
     */
    fun noticeDue(changed: Boolean, degraded: Boolean, reason: Reason, autoAllowed: Boolean, userOn: Boolean, shown: Set<Reason>): Boolean =
        changed && degraded && autoAllowed && userOn && reason != Reason.NONE && reason !in shown

    /** Текст уведомления (RU - ключ перевода). */
    fun noticeText(reason: Reason): String = when (reason) {
        Reason.THERMAL -> "Устройство нагрелось - размытие окон временно отключено для плавности. Изменить можно в Настройках"
        Reason.POWER_SAVE -> "Включено энергосбережение - размытие окон временно отключено. Изменить можно в Настройках"
        else -> "Устройство работает в упрощённом режиме - размытие окон временно отключено для плавности. Изменить можно в Настройках"
    }
}
