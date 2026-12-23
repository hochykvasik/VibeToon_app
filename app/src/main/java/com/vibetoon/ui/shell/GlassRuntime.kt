package com.vibetoon.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibetoon.domain.ui.GlassSurfacePolicy

/**
 * 0.8.36: состояние автоотключения стекла ([GlassSurfacePolicy.Auto]) на время жизни процесса: монитор в корне
 * приложения ([GlassAutoMonitor]) обновляет его, окна читают в [rememberGlassSpec], панели - в [glassPanelColor].
 */
object GlassRuntime {
    var degraded by mutableStateOf(false)
        internal set
    var reason by mutableStateOf(GlassSurfacePolicy.Reason.NONE)
        internal set
    /** 0.8.40: последняя причина автоотключения за сеанс (для строки диагностики в «Настройках»). */
    var lastReason by mutableStateOf(GlassSurfacePolicy.Reason.NONE)
        internal set
    /** 0.8.40: флаг активного Play / скраббинга на GL-холсте (чтобы нагрузка сцены не выключала размытие окон). */
    val canvasBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    internal var resetHook: (() -> Unit)? = null

    fun resetManual() {
        resetHook?.invoke()
    }
    /** Текст уведомления об автоотключении (null - не показывается). */
    var notice by mutableStateOf<String?>(null)
        internal set
    internal val shown = HashSet<GlassSurfacePolicy.Reason>()
    /** 0.8.37: открыто окон с системным размытием (порог кадров считается только при них). */
    internal val blurredWindows = java.util.concurrent.atomic.AtomicInteger(0)
    /**
     * 0.8.38: открытые окна-диалоги (графики, физика, настройки, окна 2D-контроллера, библиотека эффектов) в порядке
     * открытия. Уведомление о стекле рисуется в САМОМ ВЕРХНЕМ из них (у диалога своё окно поверх окна редактора -
     * баннер окна редактора под ним не виден); без окон - в окне редактора.
     */
    internal val noticeHosts = androidx.compose.runtime.mutableStateListOf<Any>()
    /** 0.8.39: уведомление - о стекле (кнопка «Оставить стекло») или другое (бюджет эффектов Play - только «Понятно»). */
    var noticeGlass by mutableStateOf(true)
        internal set

    /**
     * 0.8.39: показать уведомление поверх всех окон (то же место, что у уведомления о стекле: верхнее окно-диалог, без
     * окон - редактор). [glass] = false - без кнопки «Оставить стекло». Из любого потока.
     */
    fun showNotice(text: String, glass: Boolean) {
        val post = { noticeGlass = glass; notice = text }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) post()
        else android.os.Handler(android.os.Looper.getMainLooper()).post { post() }
    }
}

/** 0.8.38: место уведомления о стекле внутри окна-диалога (вызывать последним в корневом Box окна). */
@Composable
fun GlassNoticeHost() {
    val host = remember { Any() }
    DisposableEffect(host) {
        GlassRuntime.noticeHosts += host
        onDispose { GlassRuntime.noticeHosts.remove(host) }
    }
    if (GlassSurfacePolicy.noticeHere(GlassRuntime.noticeHosts.size, GlassRuntime.noticeHosts.indexOf(host))) GlassNoticeBanner(inWindow = true)
}

/** Стекло окон и панелей сейчас включено (настройка, автоотключение). */
@Composable
fun glassActive(): Boolean {
    val st = com.vibetoon.ui.theme.LocalAppSettings.current
    return GlassSurfacePolicy.active(st?.glassOn ?: true, st?.glassAuto ?: true, GlassRuntime.degraded)
}

/** Заливка панели-стекла внутри окна (без системного размытия): плотность по пресету и радиусу размытия пользователя. */
@Composable
fun glassPanelColor(preset: GlassSurfacePolicy.Preset): Color {
    val st = com.vibetoon.ui.theme.LocalAppSettings.current
    val a = GlassSurfacePolicy.panelAlpha(preset, st?.glassRadius ?: com.vibetoon.domain.ui.Glass.DEF_RADIUS, glassActive())
    return MaterialTheme.colorScheme.surface.copy(alpha = a)
}

/** Тонкая рамка панели-стекла. */
@Composable
fun glassPanelBorder(): BorderStroke = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

/**
 * Монитор нагрузки: длительности отрисованных кадров окна (FrameMetrics, только когда кадры реально рисуются - статичный
 * экран ничего не стоит), тепловое состояние и энергосбережение раз в 4 с. Профиль устройства - один раз.
 */
@Composable
fun GlassAutoMonitor(activity: android.app.Activity) {
    val auto = remember {
        val am = activity.getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { runCatching { am?.getMemoryInfo(it) } }
        GlassSurfacePolicy.Auto(com.vibetoon.domain.perf.DeviceTier.of(mi.totalMem / (1024L * 1024L), Runtime.getRuntime().availableProcessors(), am?.isLowRamDevice == true))
    }
    val st = com.vibetoon.ui.theme.LocalAppSettings.current
    val publish: (Boolean) -> Unit = remember(st) {
        { changed ->
            GlassRuntime.degraded = auto.degraded
            GlassRuntime.reason = auto.reason
            GlassRuntime.lastReason = auto.lastReason
            if (GlassSurfacePolicy.noticeDue(changed, auto.degraded, auto.reason, st?.glassAuto ?: true, st?.glassOn ?: true, GlassRuntime.shown)) {
                GlassRuntime.shown += auto.reason
                GlassRuntime.noticeGlass = true
                GlassRuntime.notice = GlassSurfacePolicy.noticeText(auto.reason)
                android.util.Log.i("VT/Glass", "glass auto off: ${auto.reason} (avg frame ${"%.1f".format(auto.averageFrameMs)} ms)")
            } else if (changed && !auto.degraded) android.util.Log.i("VT/Glass", "glass back on")
        }
    }
    DisposableEffect(activity) {
        GlassRuntime.resetHook = { auto.resetSlowLock(); publish(true) }
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val l = android.view.Window.OnFrameMetricsAvailableListener { _, fm, _ ->
            val ms = fm.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000f
            val canvasHeavy = GlassRuntime.canvasBusy.get() || com.vibetoon.render.RenderMetrics.drawMs > 14f
            if (auto.onFrame(ms, android.os.SystemClock.uptimeMillis(), GlassRuntime.blurredWindows.get() > 0, canvasHeavy)) publish(true)
        }
        runCatching { activity.window.addOnFrameMetricsAvailableListener(l, handler) }
        onDispose {
            if (GlassRuntime.resetHook != null) GlassRuntime.resetHook = null
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(l) }
        }
    }
    LaunchedEffect(activity) {
        val pm = activity.getSystemService(android.os.PowerManager::class.java)
        while (true) {
            val thermal = if (android.os.Build.VERSION.SDK_INT >= 29) runCatching { pm?.currentThermalStatus ?: 0 }.getOrDefault(0) else 0
            val save = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
            publish(auto.onSystem(thermal, save, android.os.SystemClock.uptimeMillis()))
            kotlinx.coroutines.delay(4_000)
        }
    }
}

/**
 * Небольшое уведомление об автоотключении стекла (внизу, 7 с): «Оставить стекло» выключает автоотключение (настройка
 * «Отключать стекло при нагрузке» в «Настройках» → «Внешний вид»).
 */
@Composable
fun GlassNoticeBanner(inWindow: Boolean = false) {
    val text = GlassRuntime.notice ?: return
    // 0.8.38: окно редактора показывает уведомление, только когда поверх него нет окон-диалогов
    if (!inWindow && !GlassSurfacePolicy.noticeHere(GlassRuntime.noticeHosts.size, -1)) return
    val st = com.vibetoon.ui.theme.LocalAppSettings.current
    LaunchedEffect(text) { kotlinx.coroutines.delay(7_000); if (GlassRuntime.notice == text) GlassRuntime.notice = null }
    Box(Modifier.fillMaxSize().padding(bottom = 24.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(
            shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 6.dp, border = glassPanelBorder(), modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 2.dp)) {
                Text(com.vibetoon.ui.i18n.L(text), fontSize = 13.sp)
                Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (st != null && GlassRuntime.noticeGlass) TextButton(onClick = { st.glassAuto = false; st.saveGlass(); GlassRuntime.notice = null }) { Text(com.vibetoon.ui.i18n.L("Оставить стекло")) }
                    TextButton(onClick = { GlassRuntime.notice = null }) { Text(com.vibetoon.ui.i18n.L("Понятно")) }
                }
            }
        }
    }
}
