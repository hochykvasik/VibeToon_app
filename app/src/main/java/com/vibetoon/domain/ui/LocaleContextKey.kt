package com.vibetoon.domain.ui

/**
 * 0.8.35: когда пересобирать контекст языка приложения (localizedContext в MainActivity).
 *
 * Причина задержки при повороте (портрет <-> ландшафт) даже на планшете: Activity не пересоздаётся (configChanges в
 * манифесте), но контекст языка был запомнен по ВСЕЙ конфигурации системы: `remember(lang, LocalConfiguration.current)`.
 * Поворот меняет ориентацию и размеры экрана - создавался новый Resources (createConfigurationContext) и новый объект
 * LocalContext для всего дерева Compose. Всё, что читает LocalContext (настройки, ресурсы строк, remember(ctx) у
 * таймлайна, окна и панели), перекомпоновывалось и пересоздавало запомненное за один кадр поворота.
 *
 * Строки и ресурсы приложения не зависят от ориентации и размеров (папок values-land/-sw нет) - контекст языка
 * зависит только от языка, ночного режима, масштаба шрифта и плотности. Размеры окна для раскладок по-прежнему
 * приходят через LocalConfiguration (они обязаны меняться при повороте).
 */
object LocaleContextKey {
    /** Маска ночного режима в Configuration.uiMode (UI_MODE_NIGHT_MASK). */
    const val UI_MODE_NIGHT_MASK = 0x30

    data class Key(val lang: String, val locales: String, val night: Int, val fontScaleMilli: Int, val densityDpi: Int)

    /**
     * Ключ контекста языка: [lang] приложения, локали системы ([locales] - строка списка локалей), [uiMode], масштаб
     * шрифта и плотность. Ориентация, размеры экрана в dp, клавиатура и навигация в ключ НЕ входят.
     */
    fun of(lang: String, locales: String, uiMode: Int, fontScale: Float, densityDpi: Int): Key =
        Key(lang, locales, uiMode and UI_MODE_NIGHT_MASK, if (fontScale.isFinite()) Math.round(fontScale * 1000f) else 1000, densityDpi)
}
