package com.vibetoon.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.vibetoon.ui.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Спринт 41: окно, которое всегда помещается на экран телефона и планшета. Стандартный AlertDialog берёт ширину
 * платформы и обрезал нижний ряд пресетов FPS и карточки библиотеки эффектов. Здесь ширина - до [maxWidth], но не
 * больше экрана за вычетом системных панелей и выреза камеры; высота - не больше экрана; содержимое прокручивается,
 * а заголовок и кнопки остаются на месте. Тап вне окна закрывает его.
 */
@Composable
fun AdaptiveDialog(
    onDismissRequest: () -> Unit,
    title: String,
    maxWidth: Dp = 560.dp,
    buttons: (@Composable RowScope.() -> Unit)? = null,
    scrollable: Boolean = true,
    /** 0.3.2: кнопки справа от заголовка (экономят строку кнопок внизу на низком экране). */
    headerActions: (@Composable RowScope.() -> Unit)? = null,
    /** 0.3.2: слой поверх всего окна диалога (подсказки урока: у диалога своё окно, подсветка редактора его не видит). */
    overlay: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest, properties = fullWindowDialogProperties()) {
        FullWindowDialogSetup()
        val glass = rememberGlassSpec()
        GlassWindowSetup(glass)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismissRequest)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp,
                // 0.8.33: со стеклом - полупрозрачная заливка темы поверх размытия (текст и значки - резкие, в самом окне)
                color = MaterialTheme.colorScheme.surface.copy(alpha = glass.fillAlpha),
                // 0.8.35: цвет содержимого - явно onSurface. Заливка с альфой - не цвет схемы, и contentColorFor отдавал
                // LocalContentColor снаружи (по умолчанию чёрный): чёрный текст на тёмном стекле (см. Glass)
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(max = minOf(maxWidth, this.maxWidth)).fillMaxWidth()
                    .heightIn(max = this.maxHeight)
                    // тап по самому окну не закрывает его
                    .clickable(remember { MutableInteractionSource() }, indication = null) { }
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)) {
                    if (headerActions == null) Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
                    else Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, modifier = Modifier.weight(1f))
                        headerActions()
                    }
                    val body = Modifier.weight(1f, fill = false).fillMaxWidth()
                    Column(if (scrollable) body.verticalScroll(rememberScrollState()) else body, verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
                    if (buttons != null) Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically
                    ) { buttons() }
                }
            }
        }
        overlay?.invoke()
        GlassNoticeHost()   // 0.8.38: уведомление о стекле - поверх этого окна, если оно верхнее
        }
    }
}

/** Свойства окна-диалога на весь экран (вставки системных панелей и выреза учитывает содержимое). */
fun fullWindowDialogProperties(dismissOnBackPress: Boolean = true, dismissOnClickOutside: Boolean = true) =
    DialogProperties(dismissOnBackPress = dismissOnBackPress, dismissOnClickOutside = dismissOnClickOutside,
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/**
 * Спринт 41: окно диалога - ровно на весь экран, как окно приложения (edge-to-edge, режим выреза ALWAYS/SHORT_EDGES).
 * Иначе на планшете окно диалога сдвигалось на ширину выреза/панели, а содержимое мерилось по всему экрану - правый
 * край карточек «Библиотеки эффектов» уходил за экран. Вызывать первой строкой содержимого Dialog; отступы от
 * системных панелей и выреза даёт windowInsetsPadding(WindowInsets.safeDrawing).
 */
@Composable
fun FullWindowDialogSetup() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val w = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val mode = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (w.attributes.layoutInDisplayCutoutMode != mode) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = mode }
        }
    }
}

/**
 * 0.8.33: параметры «матового стекла» окна ([com.vibetoon.domain.ui.Glass]): настройка, версия Android и разрешение
 * системы на размытие окон (энергосбережение может его выключить - тогда прежнее плотное окно).
 */
@Composable
fun rememberGlassSpec(): com.vibetoon.domain.ui.Glass.Spec {
    val st = com.vibetoon.ui.theme.LocalAppSettings.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 0.8.36: стекло отключается автоматически при нагрузке (GlassSurfacePolicy.Auto), если это разрешено в настройках
    val on = com.vibetoon.domain.ui.GlassSurfacePolicy.active(st?.glassOn ?: true, st?.glassAuto ?: true, GlassRuntime.degraded)
    val radius = st?.glassRadius ?: com.vibetoon.domain.ui.Glass.DEF_RADIUS
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { radius.dp.roundToPx() }
    return remember(on, px) {
        val sdk = android.os.Build.VERSION.SDK_INT
        val cross = sdk >= com.vibetoon.domain.ui.Glass.MIN_API && runCatching {
            ctx.getSystemService(android.view.WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }.getOrDefault(false)
        com.vibetoon.domain.ui.Glass.spec(on, sdk, cross, px.coerceAtLeast(1))
    }
}

/**
 * 0.8.33: размытие за окном диалога делает система при компоновке окон (FLAG_BLUR_BEHIND, API 31+): холст под окном
 * не перерисовывается и не пересчитывается на каждый штрих. Атрибуты окна меняются только при изменении параметров.
 */
@Composable
fun GlassWindowSetup(spec: com.vibetoon.domain.ui.Glass.Spec) {
    val view = androidx.compose.ui.platform.LocalView.current
    // 0.8.37: окно с размытием на экране - монитор стекла учитывает длительность кадров только при таких окнах
    androidx.compose.runtime.DisposableEffect(spec.blurred) {
        if (spec.blurred) GlassRuntime.blurredWindows.incrementAndGet()
        onDispose { if (spec.blurred) GlassRuntime.blurredWindows.decrementAndGet() }
    }
    androidx.compose.runtime.SideEffect {
        val w = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@SideEffect
        val a = w.attributes
        val applied = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) a.blurBehindRadius else 0
        if (!com.vibetoon.domain.ui.Glass.needsApply(applied, a.dimAmount, spec)) return@SideEffect
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            if (spec.blurred) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.attributes = w.attributes.apply { blurBehindRadius = spec.blurRadius; dimAmount = spec.dim }
        } else w.setDimAmount(spec.dim)
    }
}
